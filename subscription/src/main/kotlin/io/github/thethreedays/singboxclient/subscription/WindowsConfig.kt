package io.github.thethreedays.singboxclient.subscription

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * Windows 桌面在共享生成器之上再补两件事：本机 Clash API，以及可选的系统代理入站。
 * Clash API 只听回环，密钥每次连接现生成，不写进订阅文件。
 */
object WindowsConfig {
    const val CLASH_HOST = "127.0.0.1"
    const val CLASH_PORT = 19090
    const val SYSTEM_PROXY_PORT = 17890

    private val json = Json { ignoreUnknownKeys = true }

    fun injectClashApi(configJson: String, secret: String): String {
        require(secret.length >= 16) { "控制密钥太短" }
        val root = json.parseToJsonElement(configJson).jsonObject
        val experimental = root["experimental"]?.jsonObject ?: JsonObject(emptyMap())
        val nextExperimental = buildJsonObject {
            experimental.forEach { (key, value) -> put(key, value) }
            put("clash_api", buildJsonObject {
                put("external_controller", "$CLASH_HOST:$CLASH_PORT")
                put("secret", secret)
            })
        }
        return JsonObject(root + ("experimental" to nextExperimental)).toString()
    }

    /**
     * 系统代理只给无法提权的场景。它拦不住不走系统代理的程序，所以不是默认。
     * 改写时拿掉 TUN，只留本机 mixed，DNS 劫持仍由核心处理已经进来的查询。
     */
    fun asSystemProxy(configJson: String, port: Int = SYSTEM_PROXY_PORT): String {
        val safePort = port.takeIf { it in 1024..65535 } ?: SYSTEM_PROXY_PORT
        val root = json.parseToJsonElement(configJson).jsonObject
        val kept = root["inbounds"]?.jsonArray.orEmpty().filter { inbound ->
            inbound.jsonObject["type"]?.let { (it as? JsonPrimitive)?.content } != "tun"
        }
        val mixed = buildJsonObject {
            put("type", "mixed")
            put("tag", "mixed-system")
            put("listen", "127.0.0.1")
            put("listen_port", safePort)
        }
        val inbounds = buildJsonArray {
            add(mixed)
            kept.forEach { add(it) }
        }
        return JsonObject(root + ("inbounds" to inbounds)).toString()
    }
}
