package io.github.thethreedays.singboxclient.session

import androidx.test.core.app.ApplicationProvider
import io.github.thethreedays.singboxclient.HangxianApp
import io.github.thethreedays.singboxclient.MemoryCipher
import io.github.thethreedays.singboxclient.MemoryHangxianApp
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.pumpMain
import io.github.thethreedays.singboxclient.storage.SecureBlobStore
import io.github.thethreedays.singboxclient.subscription.PolicyGroup
import io.github.thethreedays.singboxclient.subscription.StrategyTemplates
import io.github.thethreedays.singboxclient.ui.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = MemoryHangxianApp::class, sdk = [28])
class BatchNineTest {
    private val uuid = "11111111-1111-1111-1111-111111111111"

    @Test
    fun clipboardImportOnlyAcceptsSingleHttpsUrl() {
        assertEquals("https://example.test/sub", ClipboardImport.subscriptionUrl(" https://example.test/sub "))
        assertNull(ClipboardImport.subscriptionUrl("vless://$uuid@a.example:443"))
        assertNull(ClipboardImport.subscriptionUrl("https://example.test/sub\nmore"))
        assertNull(ClipboardImport.subscriptionUrl("http://example.test/sub"))
    }

    @Test
    fun exitLookupStaysManualAndParsesRegion() {
        assertFalse(ExitLookup.allowed(EngineStatus.Stopped))
        assertTrue(ExitLookup.allowed(EngineStatus.Started))
        assertEquals("198.51.100.9 · JP", ExitLookup.describe("ip=198.51.100.9\nloc=jp\n"))
    }

    @Test
    fun newStringsRenderInFourLanguages() {
        assertEquals("Sort by latency", UiText.render("en", "按延迟排序", "Sort by latency"))
        assertEquals("按延遲排序", UiText.render("zh-TW", "按延迟排序", "Sort by latency"))
        assertEquals("遅延で並べ替え", UiText.render("ja", "按延迟排序", "Sort by latency"))
        assertEquals("按延迟排序", UiText.render("zh", "按延迟排序", "Sort by latency"))
        assertEquals("規則模式", UiText.display("zh-TW", "规则模式"))
        assertEquals("グローバル", UiText.display("ja", "全局模式"))
        assertEquals("Removed 2 duplicate nodes", UiText.display("en", "已去掉 2 个重复节点"))
        assertEquals("Connect before looking up the exit", UiText.display("en", "连接后才能查询出口"))
    }

    @Test
    fun sessionPinsDedupesAndSwitchesModes() {
        val app = ApplicationProvider.getApplicationContext<HangxianApp>()
        waitUntil { app.session.state.value.loaded }
        val session = newSession(app)
        waitUntil { session.state.value.loaded }
        val link = "vless://$uuid@a.example:443?encryption=none&security=tls&sni=a.example#东京"
        val copy = "vless://$uuid@a.example:443?encryption=none&security=tls&sni=a.example#东京副本"
        session.importClipboard("$link\n$copy")
        waitUntil { session.state.value.nodes.isNotEmpty() && !session.state.value.busy }
        val id = session.state.value.nodes.first().id
        session.togglePin(id)
        waitUntil { session.state.value.nodes.any { it.pinned } }
        session.setGlobalMode(true)
        waitUntil { session.state.value.globalMode }
        session.setShareLan(true)
        waitUntil { session.state.value.shareLan }
        assertFalse(io.github.thethreedays.singboxclient.subscription.UserSettings().shareLan)
        session.activateStrategy(PolicyGroup.URLTEST)
        waitUntil { session.state.value.activeGroupId == StrategyTemplates.URLTEST_ID }
        session.lookupExit()
        waitUntil { session.state.value.message == "连接后才能查询出口" }
        session.dedupeNodes()
        waitUntil { session.state.value.message?.contains("重复") == true }
        assertTrue(session.state.value.nodes.size <= 2)
    }

    private fun newSession(app: HangxianApp): SessionController {
        val store = SecureBlobStore(app, MemoryCipher())
        return SessionController(
            appContext = app,
            repository = ProfileRepository(store),
            store = store,
            http = HttpsSubscriptionClient(),
            logs = LogHub(32),
            rules = RuleSetFiles(app),
            panelRepository = PanelRepository(store),
            panelHttp = PanelHttp(),
        )
    }

    private fun waitUntil(predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!predicate() && System.currentTimeMillis() < deadline) {
            pumpMain(20)
        }
        assertTrue(predicate())
    }
}
