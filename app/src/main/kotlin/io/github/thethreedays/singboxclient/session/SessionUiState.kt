package io.github.thethreedays.singboxclient.session

import androidx.compose.runtime.Immutable
import io.github.thethreedays.singboxclient.core.EngineStatus

/**
 * 界面行是不可变的，而且不含密钥。列表用 [NodeRow.id] 做稳定 key，
 * 延迟数字变化时 Compose 只重组那一行，不会把整表当成新数据。
 * 不按延迟重排，避免测试过程中行的位置来回跳。
 */
@Immutable
data class NodeRow(
    val id: String,
    val name: String,
    val protocol: String,
    val endpoint: String,
    val latencyLabel: String,
    val selected: Boolean,
    val favorite: Boolean = false,
    val region: String = "",
    val latencyMs: Double? = null,
    val pinned: Boolean = false,
    val timedOut: Boolean = false,
    val subscription: String = "",
)

@Immutable
data class SubscriptionRow(
    val id: String,
    val name: String,
    val detail: String,
    val remote: Boolean,
    val usedBytes: Long = 0,
    val totalBytes: Long = 0,
    val expireEpochSec: Long? = null,
    val fetchMode: String = "",
)

@Immutable
data class RuleSetRow(
    val id: String,
    val title: String,
    val outbound: String,
    val detail: String,
)

@Immutable
data class ProfileRow(val id: String, val name: String, val active: Boolean)

@Immutable
data class GroupRow(val id: String, val name: String, val kind: String, val members: Int)

@Immutable
data class DayTraffic(val day: Long, val up: Long, val down: Long, val nodes: List<NodeTraffic>)

@Immutable
data class NodeTraffic(val nodeId: String, val name: String, val up: Long, val down: Long)

data class SessionUiState(
    val busy: Boolean = false,
    /** 第一次读配置册完成之前为 false。导入时的 busy 不能拿来挡引导页，否则每次刷新都会闪回启动页。 */
    val loaded: Boolean = false,
    val testing: Boolean = false,
    val message: String? = null,
    val libboxLinked: Boolean = false,
    val trafficAvailable: Boolean = false,
    val status: EngineStatus = EngineStatus.Stopped,
    val statusDetail: String? = null,
    val autoSelect: Boolean = false,
    val selectedNodeId: String? = null,
    val recommendedName: String? = null,
    val fakeIp: Boolean = false,
    val dnsRace: Boolean = true,
    val subscriptionUpdateHours: Int = 0,
    val appLock: Boolean = false,
    val secureScreen: Boolean = true,
    val theme: String = "system",
    val language: String = "system",
    val powerSaver: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val webContentBlocking: Boolean = false,
    val diagnosing: Boolean = false,
    val diagnostics: List<io.github.thethreedays.singboxclient.session.DiagStep> = emptyList(),
    val utlsFingerprint: String = "chrome",
    val ech: Boolean = false,
    val postQuantum: Boolean = true,
    val splitDns: Boolean = false,
    val tlsFragment: Boolean = false,
    val recordFragment: Boolean = false,
    val muxPadding: Boolean = false,
    val blockQuic: Boolean = false,
    val portHop: Boolean = false,
    val tcpFastOpen: Boolean = false,
    val multipathTcp: Boolean = false,
    val hysteriaUpMbps: Int = 0,
    val hysteriaDownMbps: Int = 0,
    val onboarded: Boolean = false,
    val autoConnectBoot: Boolean = false,
    val autoConnectUntrusted: Boolean = false,
    val useRawConfig: Boolean = false,
    val panelNotices: List<String> = emptyList(),
    val duressSet: Boolean = false,
    val alwaysOn: Boolean = false,
    val blockWithoutVpn: Boolean = false,
    val captivePortal: Boolean = false,
    val integrityWarnings: List<String> = emptyList(),
    val leakExitUrl: String = "https://1.1.1.1/cdn-cgi/trace",
    val leakStunHost: String = "stun.cloudflare.com",
    val leakStunPort: Int = 3478,
    val profiles: List<ProfileRow> = emptyList(),
    val chain: List<String> = emptyList(),
    val groups: List<GroupRow> = emptyList(),
    val nodes: List<NodeRow> = emptyList(),
    val subscriptions: List<SubscriptionRow> = emptyList(),
    val ruleSets: List<RuleSetRow> = emptyList(),
    val panelEmail: String? = null,
    val panelPlan: String? = null,
    val panelUsage: String? = null,
    val globalMode: Boolean = false,
    val shareLan: Boolean = false,
    val shareLanPort: Int = 10808,
    val subscriptionFetchMode: String = "auto",
    val subscriptionUserAgent: String = "default",
    val urlTestUrl: String = "https://www.gstatic.com/generate_204",
    val dnsUpstream: String = "https://1.1.1.1/dns-query",
    val activeGroupId: String? = null,
    val exitLooking: Boolean = false,
    val exitLookup: String? = null,
)
