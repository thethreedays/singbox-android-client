package io.github.thethreedays.singboxclient.panel

import io.github.thethreedays.singboxclient.subscription.SubscriptionParseException
import io.github.thethreedays.singboxclient.subscription.SubscriptionUrl
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * 机场面板的合同。现在只有 V2Board / Xboard 这一类，后面加别的面板只实现这个接口，
 * 登录、存储和界面不用改。解析是纯函数，不发网络请求，方便用固定 JSON 做测试。
 */
interface PanelAdapter {
    val id: String
    val displayName: String

    fun parseLogin(body: String): PanelLogin

    fun parseAccount(body: String): PanelAccount
}

data class PanelLogin(
    /** 后续请求放进 Authorization 的值。可能是 JWT，也可能已经带 Bearer 前缀。 */
    val authData: String,
)

data class PanelAccount(
    val email: String,
    val planName: String,
    val uploadBytes: Long,
    val downloadBytes: Long,
    val totalBytes: Long,
    val expireAtEpochSec: Long?,
    /** 含令牌的订阅地址。只用来导入，不进日志，界面只显示主机名。 */
    val subscribeUrl: String,
    val notices: List<PanelNotice> = emptyList(),
)

data class PanelNotice(
    val title: String,
    val body: String,
)

class PanelParseException(message: String) : IllegalArgumentException(message)

/**
 * V2Board 和当前 Xboard 共用的用户端接口，前缀都是 `/api/v1`。
 *
 * - `POST /api/v1/passport/auth/login`，正文是 email 和 password。
 *   成功时 `data.auth_data` 是之后的鉴权材料。经典 V2Board 这里是 JWT；
 *   Xboard 的 Sanctum 令牌在这个字段里已经写成 `Bearer ...`。
 * - `GET /api/v1/user/getSubscribe`，请求头 `Authorization` 原样带上 `auth_data`。
 *   `data` 里有套餐、已用流量、到期时间和 `subscribe_url`。
 *
 * 两边都没有一个稳定、可共用的注销接口。注销只删本机令牌，服务端令牌可能要等到它自己过期。
 */
object V2BoardPanel : PanelAdapter {
    override val id: String = "v2board"
    override val displayName: String = "V2Board / Xboard"

    const val LOGIN_PATH: String = "/api/v1/passport/auth/login"
    const val SUBSCRIBE_PATH: String = "/api/v1/user/getSubscribe"

    override fun parseLogin(body: String): PanelLogin {
        val data = dataObject(body)
        val auth = data.string("auth_data")
        if (auth.isNullOrBlank()) throw PanelParseException("登录响应缺少 auth_data")
        return PanelLogin(authData = auth.trim())
    }

    override fun parseAccount(body: String): PanelAccount {
        val data = dataObject(body)
        val subscribe = data.string("subscribe_url")
            ?: throw PanelParseException("面板没有返回订阅地址")
        try {
            SubscriptionUrl.check(subscribe)
        } catch (error: SubscriptionParseException) {
            throw PanelParseException(error.message ?: "订阅地址不是 HTTPS")
        }
        val plan = data["plan"] as? JsonObject
        return PanelAccount(
            email = data.string("email").orEmpty(),
            planName = plan?.string("name").orEmpty().ifBlank { "未命名套餐" },
            uploadBytes = data.long("u"),
            downloadBytes = data.long("d"),
            totalBytes = data.long("transfer_enable"),
            expireAtEpochSec = data.longOrNull("expired_at"),
            subscribeUrl = subscribe,
            notices = notices(data),
        )
    }

    private fun notices(data: JsonObject): List<PanelNotice> {
        val found = ArrayList<PanelNotice>()
        for (key in listOf("announcements", "notices", "tickets")) {
            val array = data[key] as? kotlinx.serialization.json.JsonArray ?: continue
            array.forEach { element ->
                val item = element as? JsonObject ?: return@forEach
                val title = item.string("title").orEmpty().ifBlank { item.string("subject").orEmpty() }
                val body = item.string("content").orEmpty().ifBlank { item.string("body").orEmpty() }
                if (title.isNotBlank() || body.isNotBlank()) found += PanelNotice(title.ifBlank { "通知" }, body)
            }
        }
        return found
    }

    /**
     * 经典 V2Board 要的是 JWT 本身。Xboard 返回的 auth_data 已经包含 `Bearer `。
     * 两种都原样放进 Authorization，不再自己猜前缀，避免把一种面板的令牌改成另一种不认的样子。
     */
    fun authorizationHeader(authData: String): String = authData.trim()

    private fun dataObject(body: String): JsonObject {
        val root = try {
            kotlinx.serialization.json.Json.parseToJsonElement(body)
        } catch (_: Exception) {
            throw PanelParseException("面板返回的不是 JSON")
        }
        val objectRoot = root as? JsonObject ?: throw PanelParseException("面板返回的不是 JSON")
        val data = objectRoot["data"] ?: throw PanelParseException("面板响应缺少 data")
        if (data is JsonNull || data !is JsonObject) throw PanelParseException("面板响应缺少 data")
        return data
    }

    private fun JsonObject.string(key: String): String? {
        val value = this[key] ?: return null
        if (value is JsonNull || value !is JsonPrimitive) return null
        return value.contentOrNull
    }

    private fun JsonObject.long(key: String): Long = longOrNull(key) ?: 0L

    private fun JsonObject.longOrNull(key: String): Long? {
        val value = this[key] ?: return null
        if (value is JsonNull || value !is JsonPrimitive) return null
        return value.longOrNull ?: value.contentOrNull?.toLongOrNull()
    }
}

/** 给后面的面板留的注册表。按 id 查找，找不到就用 V2Board，因为这是目前唯一实现。 */
object PanelAdapters {
    private val all: List<PanelAdapter> = listOf(V2BoardPanel)

    fun byId(id: String): PanelAdapter = all.firstOrNull { it.id == id } ?: V2BoardPanel
}
