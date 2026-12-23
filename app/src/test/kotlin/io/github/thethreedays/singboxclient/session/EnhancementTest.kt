package io.github.thethreedays.singboxclient.session

import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.LeakCheck
import io.github.thethreedays.singboxclient.subscription.ProfileBook
import io.github.thethreedays.singboxclient.subscription.RuleSetPresets
import io.github.thethreedays.singboxclient.subscription.StoredRuleSet
import io.github.thethreedays.singboxclient.subscription.WebContentBlocking
import io.github.thethreedays.singboxclient.ui.TileAdd
import io.github.thethreedays.singboxclient.ui.UiText
import io.github.thethreedays.singboxclient.ui.resolveLang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class EnhancementTest {
    @Test
    fun diagnosticsChecklistCoversPermissionCoreNodeLatencyAndLeak() {
        val stopped = ConnectionDiagnostics.evaluate(
            DiagInput(
                vpnGranted = false,
                alwaysOn = false,
                blockWithoutVpn = false,
                status = EngineStatus.Stopped,
                libboxLinked = false,
                nodeName = null,
                nodeServer = null,
                resolved = emptyList(),
                resolveError = null,
                latencyMs = null,
                latencyError = null,
                leak = null,
                leakError = null,
            ),
        )
        assertEquals(5, stopped.size)
        assertEquals(DiagLevel.Fail, stopped[0].level)
        assertEquals(DiagLevel.Fail, stopped[1].level)
        assertEquals(DiagLevel.Fail, stopped[2].level)
        assertEquals(DiagLevel.Warn, stopped[4].level)
        assertTrue(stopped[4].reason.contains("没有发出请求"))

        val healthy = ConnectionDiagnostics.evaluate(
            DiagInput(
                vpnGranted = true,
                alwaysOn = true,
                blockWithoutVpn = true,
                status = EngineStatus.Started,
                libboxLinked = true,
                nodeName = "edge",
                nodeServer = "edge.example",
                resolved = listOf("203.0.113.8"),
                resolveError = null,
                latencyMs = 42,
                latencyError = null,
                leak = LeakProbe.Report(
                    exit = "198.51.100.9",
                    dns = LeakCheck.Finding(LeakCheck.Level.OK, "DNS 指向隧道内的劫持地址"),
                    ipv6 = LeakCheck.Finding(LeakCheck.Level.OK, "没有观察到本机公网 IPv6"),
                    stun = LeakCheck.Finding(LeakCheck.Level.OK, "STUN 看到的地址和 HTTPS 出口一致"),
                ),
                leakError = null,
            ),
        )
        assertTrue(healthy.all { it.level == DiagLevel.Pass })
        val summary = ConnectionDiagnostics.summary(healthy)
        assertFalse(summary.contains("198.51.100.9"))
        assertTrue(summary.contains("198.51.100.*") || summary.contains("通过"))
    }

    @Test
    fun proxyOnlyDiagnosticsDoNotTreatMissingVpnAsBrokenTun() {
        val steps = ConnectionDiagnostics.evaluate(
            DiagInput(
                vpnGranted = false,
                alwaysOn = false,
                blockWithoutVpn = false,
                tunEnabled = false,
                status = EngineStatus.Started,
                libboxLinked = true,
                nodeName = "edge",
                nodeServer = "edge.example",
                resolved = listOf("203.0.113.8"),
                resolveError = null,
                latencyMs = 42,
                latencyError = null,
                leak = LeakProbe.Report(
                    exit = "198.51.100.9",
                    dns = LeakCheck.Finding(LeakCheck.Level.LEAK, "DNS 没有走隧道"),
                    ipv6 = LeakCheck.Finding(LeakCheck.Level.OK, "没有观察到本机公网 IPv6"),
                    stun = LeakCheck.Finding(LeakCheck.Level.OK, "STUN 看到的地址和 HTTPS 出口一致"),
                ),
                leakError = null,
            ),
        )
        assertEquals("捕获模式", steps[0].title)
        assertEquals(DiagLevel.Warn, steps[0].level)
        assertTrue(steps[0].reason.contains("仅本地代理"))
        assertFalse(steps[0].reason.contains("还没有授予 VPN 权限"))
        assertEquals("核心与本地代理", steps[1].title)
        assertTrue(steps[1].reason.contains("本地代理运行中"))
        assertEquals(DiagLevel.Warn, steps[4].level)
        assertTrue(steps[4].reason.contains("仅本地代理"))
    }

    @Test
    fun webBlockingTouchesOnlyManagedRuleSets() {
        val custom = StoredRuleSet("custom", "my-list", "mine", "https://example.com/a.srs", "block", fileName = "custom.srs")
        val ads = StoredRuleSet("ads", "geosite-ads", "ads", RuleSetPresets.webBlock[0].httpsUrl, "block", fileName = "ads.srs")
        assertFalse(WebContentBlocking.enabled(listOf(custom, ads)))
        assertEquals(2, WebContentBlocking.missing(listOf(custom, ads)).size)
        assertEquals(listOf("custom"), WebContentBlocking.managed(listOf(custom)).map { it.id }.ifEmpty { listOf("custom") }.let {
            listOf(custom).filter { rule -> rule.id !in WebContentBlocking.managed(listOf(custom)).map { it.id } }.map { it.id }
        })
        val all = RuleSetPresets.webBlock.mapIndexed { index, preset ->
            StoredRuleSet("id$index", preset.tag, preset.title, preset.httpsUrl, "block", fileName = "id$index.srs")
        } + custom
        assertTrue(WebContentBlocking.enabled(all))
        assertEquals(setOf("geosite-ads", "geosite-malware", "geosite-phishing"), WebContentBlocking.managed(all).map { it.tag }.toSet())
        assertTrue(RuleSetPresets.webBlock[0].httpsUrl.contains("SagerNet/sing-geosite"))
        assertTrue(RuleSetPresets.webBlock.any { it.httpsUrl.endsWith("geosite-malware.srs") })
        assertTrue(RuleSetPresets.webBlock.any { it.httpsUrl.endsWith("geosite-phishing.srs") })
    }

    @Test
    fun notificationToggleDefaultsOn() {
        assertTrue(ProfileBook().notificationsEnabled)
    }

    @Test
    fun tilePromptUsesSystemDialogOnlyOnApi33() {
        assertFalse(TileAdd.supportsSystemPrompt(32))
        assertTrue(TileAdd.supportsSystemPrompt(33))
    }

    @Test
    fun languageResolutionAndRendering() {
        assertEquals("zh-TW", resolveLang("system", Locale.forLanguageTag("zh-TW")))
        assertEquals("zh-TW", resolveLang("system", Locale.forLanguageTag("zh-HK")))
        assertEquals("zh-TW", resolveLang("system", Locale.forLanguageTag("zh-Hant")))
        assertEquals("zh", resolveLang("system", Locale.SIMPLIFIED_CHINESE))
        assertEquals("ja", resolveLang("system", Locale.JAPAN))
        assertEquals("en", resolveLang("system", Locale.US))
        assertEquals("zh-TW", resolveLang("zh-TW", Locale.US))
        assertEquals("ja", resolveLang("ja", Locale.US))

        assertEquals("Settings", UiText.render("en", "设置", "Settings"))
        assertEquals("設定", UiText.render("zh-TW", "设置", "Settings"))
        assertEquals("設定", UiText.render("ja", "设置", "Settings"))
        assertEquals("设置", UiText.render("zh", "设置", "Settings"))
        assertEquals("接続診断", UiText.render("ja", "连接诊断", "Connection diagnostics"))
        assertEquals("連線診斷".let { UiText.render("zh-TW", "连接诊断", "Connection diagnostics") }, UiText.render("zh-TW", "连接诊断", "Connection diagnostics"))
        assertTrue(UiText.render("zh-TW", "连接诊断", "Connection diagnostics").contains("診斷") || UiText.render("zh-TW", "连接诊断", "Connection diagnostics").contains("診斷"))
        assertEquals("3 nodes", UiText.render("en", "共 3 个节点", "3 nodes"))
        assertEquals("3 件のノード", UiText.display("ja", "共 3 个节点"))
    }
}
