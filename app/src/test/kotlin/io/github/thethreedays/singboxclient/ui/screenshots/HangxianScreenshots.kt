package io.github.thethreedays.singboxclient.ui.screenshots

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.LiveConnection
import io.github.thethreedays.singboxclient.core.LogLevel
import io.github.thethreedays.singboxclient.core.LogRecord
import io.github.thethreedays.singboxclient.core.TrafficLedger
import io.github.thethreedays.singboxclient.core.TrafficSample
import io.github.thethreedays.singboxclient.session.NodeRow
import io.github.thethreedays.singboxclient.session.SessionUiState
import io.github.thethreedays.singboxclient.session.SubscriptionRow
import io.github.thethreedays.singboxclient.ui.DailyPage
import io.github.thethreedays.singboxclient.ui.HangxianTheme
import io.github.thethreedays.singboxclient.ui.HistorySection
import io.github.thethreedays.singboxclient.ui.HomeScreen
import io.github.thethreedays.singboxclient.ui.LocalLang
import io.github.thethreedays.singboxclient.ui.LogPage
import io.github.thethreedays.singboxclient.ui.MoreMenu
import io.github.thethreedays.singboxclient.ui.NodeScreen
import io.github.thethreedays.singboxclient.ui.OnboardingPage
import io.github.thethreedays.singboxclient.ui.SecurityPage
import io.github.thethreedays.singboxclient.ui.SettingsScreen
import io.github.thethreedays.singboxclient.ui.SubscriptionPage
import io.github.thethreedays.singboxclient.ui.TabBar
import io.github.thethreedays.singboxclient.ui.TrafficPage
import org.junit.Rule
import org.junit.Test

/**
 * 用布局库把 11 个界面画出来。示例数据只用 example.test，不含真实订阅。
 */
class HangxianScreenshots {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(
            screenWidth = 1080,
            screenHeight = 2400,
            xdpi = 420,
            ydpi = 420,
            locale = "zh-rCN",
        ),
        theme = "android:Theme.Material.Light.NoActionBar",
        showSystemUi = false,
        useDeviceResolution = true,
    )

    @Test fun homeLight() = shot("01-home-light") {
        TabFrame(0) {
            HomeScreen(
                lightHome.copy(
                    autoSelect = false,
                    nodes = sampleNodes.map { it.copy(selected = it.id == "n1") },
                ),
                {},
                {},
                {},
                modifier = it,
            )
        }
    }

    @Test fun homeDark() = shot("02-home-dark", dark = true) { TabFrame(0) { HomeScreen(darkHome, {}, {}, {}, modifier = it) } }

    @Test fun nodes() = shot("03-nodes") {
        TabFrame(2) {
            NodeScreen(
                lightHome.copy(
                    autoSelect = false,
                    nodes = sampleNodes.map { it.copy(selected = it.id == "n1") },
                ),
                {},
                {},
                modifier = it,
            )
        }
    }

    @Test fun subscriptions() = shot("04-subscriptions") {
        TabFrame(1) {
            SubscriptionPage(sampleSubs, false, "https://example.test/sub", {}, {}, {}, {}, {}, it)
        }
    }

    @Test fun settings() = shot("05-settings") {
        SettingsScreen(
            state = lightHome,
            onInterval = {}, onAppLock = {}, onSecure = {},
            onTheme = {}, onLanguage = {}, onPower = {},
            onNotifications = {}, onRequestNotifications = {}, onAddTile = {}, tileHint = false,
            onOpenAdvanced = {}, onOpenDiagnostics = {}, onBack = {},
        )
    }

    @Test fun traffic() = shot("06-traffic") {
        TabFrame(3) {
            TrafficPage(
                traffic = TrafficSample(48_026, 820_019, 11_953_766, 96_049_562),
                connections = listOf(LiveConnection("1", "示例 · 东京 01", "tcp", "www.example.test:443")),
                trafficAvailable = true,
                onClose = {},
                modifier = it,
                history = {
                    HistorySection(
                        days = listOf(
                            20_340L to mapOf("n1" to TrafficLedger.Counter(1_153_434, 8_388_608)),
                        ),
                        nodes = sampleNodes,
                    )
                },
            )
        }
    }

    @Test fun logs() = shot("07-logs") {
        LogPage(sampleLogs, {}, {}, { _, _ -> })
    }

    @Test fun more() = shot("08-more") {
        TabFrame(4) {
            MoreMenu(
                groups = listOf(
                    "记录" to listOf("日志" to {}, "规则集" to {}),
                    "检查" to listOf("机场面板" to {}, "安全" to {}, "性能" to {}, "日常" to {}, "泄漏自检" to {}),
                    "配置" to listOf(
                        "链式代理" to {}, "策略组" to {}, "多配置" to {},
                        "手动添加节点" to {}, "扫描二维码" to {}, "加密备份" to {},
                    ),
                ),
                settings = "设置" to {},
                shareNames = emptyList(),
                onShare = {},
                modifier = it,
            )
        }
    }

    @Test fun security() = shot("09-security") {
        SecurityPage(lightHome, {}, {}, { _, _, _, _, _ -> }, {}, {}, {}, Modifier)
    }

    @Test fun daily() = shot("10-daily") {
        DailyPage(lightHome, {}, { _, _ -> }, {}, { _, _ -> }, { _, _ -> }, { _, _ -> }, {}, Modifier)
    }

    @Test fun firstRun() = shot("11-firstrun") { OnboardingPage {} }

    private fun shot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        paparazzi.snapshot(name) {
            HangxianTheme(if (dark) "dark" else "light") {
                CompositionLocalProvider(LocalLang provides "zh") {
                    content()
                }
            }
        }
    }
}

@Composable
private fun TabFrame(selected: Int, content: @Composable (Modifier) -> Unit) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = { TabBar(selected) {} },
    ) { padding ->
        content(Modifier.padding(padding).fillMaxSize())
    }
}

private val sampleNodes = listOf(
    NodeRow("n1", "示例 · 东京 01", "vless", "tokyo.example.test:443", "42 ms", selected = true, favorite = true, region = "JP", latencyMs = 42.0),
    NodeRow("n2", "示例 · 新加坡 03", "trojan", "singapore.example.test:443", "91 ms", selected = false, region = "SG", latencyMs = 91.0),
    NodeRow("n3", "示例 · 洛杉矶 04", "vmess", "losangeles.example.test:443", "180 ms", selected = false, region = "US", latencyMs = 180.0),
    NodeRow("n4", "示例 · 香港 02", "hysteria2", "hongkong.example.test:443", "68 ms", selected = false, region = "HK", latencyMs = 68.0),
)

private val sampleSubs = listOf(
    SubscriptionRow("s1", "示例机场 · 标准", "4 个节点 · 不访问网络", remote = true),
    SubscriptionRow("s2", "示例机场 · 备用", "本地示例 · 未设置自动更新", remote = false),
)

private val sampleLogs = listOf(
    LogRecord(1, 0, LogLevel.INFO, "界面", "已载入「示例机场 · 标准」"),
    LogRecord(2, 0, LogLevel.INFO, "核心", "配置已生成，隧道仍未建立"),
    LogRecord(3, 0, LogLevel.WARN, "订阅", "刷新失败时保留上一份节点"),
    LogRecord(4, 0, LogLevel.DEBUG, "网络", "只看传输类型，不读取网络名称"),
)

private val lightHome = SessionUiState(
    libboxLinked = false,
    status = EngineStatus.Stopped,
    autoSelect = true,
    recommendedName = "示例 · 东京 01",
    nodes = sampleNodes,
    subscriptions = sampleSubs,
    onboarded = true,
    theme = "light",
    language = "zh",
    secureScreen = true,
    powerSaver = true,
    fakeIp = false,
)

private val darkHome = lightHome.copy(
    libboxLinked = true,
    trafficAvailable = true,
    status = EngineStatus.Started,
    statusDetail = "示例数据，没有真实连接",
    theme = "dark",
)
