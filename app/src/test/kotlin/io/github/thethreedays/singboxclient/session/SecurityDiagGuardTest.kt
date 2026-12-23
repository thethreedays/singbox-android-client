package io.github.thethreedays.singboxclient.session

import androidx.test.core.app.ApplicationProvider
import io.github.thethreedays.singboxclient.HangxianApp
import io.github.thethreedays.singboxclient.MemoryCipher
import io.github.thethreedays.singboxclient.MemoryHangxianApp
import io.github.thethreedays.singboxclient.pumpMain
import io.github.thethreedays.singboxclient.storage.SecureBlobStore
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = MemoryHangxianApp::class, sdk = [28])
class SecurityDiagGuardTest {
    @Test
    fun refreshSecurityFailureBecomesWarning() {
        val session = newSession()
        waitUntil { session.state.value.loaded }
        session.securityFaultForTest = SecurityException("always-on denied")
        session.refreshSecurity()
        assertTrue(session.state.value.integrityWarnings.any { it.contains("安全检查") })
        session.securityFaultForTest = null
    }

    @Test
    fun runDiagnosticsFailureBecomesWarningWithoutThrowing() {
        val session = newSession()
        waitUntil { session.state.value.loaded }
        session.diagnosticFaultForTest = IllegalStateException("diagnostics exploded")
        session.runDiagnostics()
        waitUntil { !session.state.value.diagnosing && session.state.value.diagnostics.isNotEmpty() }
        val step = session.state.value.diagnostics.single()
        assertTrue(step.level == DiagLevel.Warn)
        assertTrue(step.reason.contains("连接诊断"))
        session.diagnosticFaultForTest = null
    }

    private fun newSession(): SessionController {
        val app = ApplicationProvider.getApplicationContext<HangxianApp>()
        waitUntil { app.session.state.value.loaded }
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
