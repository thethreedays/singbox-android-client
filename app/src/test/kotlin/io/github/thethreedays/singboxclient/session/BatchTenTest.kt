package io.github.thethreedays.singboxclient.session

import androidx.test.core.app.ApplicationProvider
import io.github.thethreedays.singboxclient.HangxianApp
import io.github.thethreedays.singboxclient.MemoryCipher
import io.github.thethreedays.singboxclient.MemoryHangxianApp
import io.github.thethreedays.singboxclient.pumpMain
import io.github.thethreedays.singboxclient.storage.SecureBlobStore
import io.github.thethreedays.singboxclient.subscription.DnsUpstream
import io.github.thethreedays.singboxclient.subscription.FetchPolicy
import io.github.thethreedays.singboxclient.subscription.LatencyEndpoint
import io.github.thethreedays.singboxclient.ui.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = MemoryHangxianApp::class, sdk = [28])
class BatchTenTest {
    private val uuid = "11111111-1111-1111-1111-111111111111"

    @Test
    fun httpsAndEncryptedDnsValidationMessagesExist() {
        assertFalse(LatencyEndpoint.allowed("http://cp.cloudflare.com/generate_204"))
        assertFalse(DnsUpstream.allowed("udp://8.8.8.8"))
        assertEquals("Latency tests accept HTTPS URLs only", UiText.display("en", "延迟探测只接受 HTTPS 地址"))
        assertEquals("DNS 只接受 https:// 或 tls://", UiText.display("zh-TW", "DNS 只接受 https:// 或 tls://"))
        assertEquals("直接のみ", UiText.display("ja", "仅直连"))
        assertEquals("自动（直连失败改走代理）", UiText.display("zh", "自动（直连失败改走代理）"))
        assertEquals("Added a direct rule", UiText.display("en", "已加入直连规则"))
    }

    @Test
    fun sessionStoresFetchDnsAndProbeChoices() {
        val app = ApplicationProvider.getApplicationContext<HangxianApp>()
        waitUntil { app.session.state.value.loaded }
        val session = newSession(app)
        waitUntil { session.state.value.loaded }
        val link = "vless://$uuid@a.example:443?encryption=none&security=tls&sni=a.example#东京"
        session.importText(link)
        waitUntil { session.state.value.nodes.isNotEmpty() && !session.state.value.busy }

        session.setSubscriptionFetchMode(FetchPolicy.DIRECT)
        waitUntil { session.state.value.subscriptionFetchMode == FetchPolicy.DIRECT }
        session.setSubscriptionUserAgent(FetchPolicy.UA_CLASH)
        waitUntil { session.state.value.subscriptionUserAgent == FetchPolicy.UA_CLASH }
        session.setUrlTestUrl("http://example.com/generate_204")
        waitUntil { session.state.value.message == "延迟探测只接受 HTTPS 地址" }
        session.setUrlTestUrl(LatencyEndpoint.APPLE)
        waitUntil { session.state.value.urlTestUrl == LatencyEndpoint.APPLE }
        session.setDnsUpstream("1.1.1.1")
        waitUntil { session.state.value.message == "DNS 只接受 https:// 或 tls://" }
        session.setDnsUpstream("tls://9.9.9.9")
        waitUntil { session.state.value.dnsUpstream == "tls://9.9.9.9" }
        session.addConnectionRule("www.example.test:443", "direct")
        waitUntil { session.state.value.message == "已加入直连规则" }
        session.addConnectionRule("www.example.test:443", "direct")
        waitUntil { session.state.value.message == "这条规则已经在了" }
        session.addConnectionRule("localhost:443", "block")
        waitUntil { session.state.value.message == "这条连接没有可添加的域名或 IP" }
        assertTrue(session.state.value.urlTestUrl.startsWith("https://"))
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
