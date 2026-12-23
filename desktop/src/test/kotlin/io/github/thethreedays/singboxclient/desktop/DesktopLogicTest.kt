package io.github.thethreedays.singboxclient.desktop

import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.ui.resolveLang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Locale

class DesktopLogicTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun fileCipherRoundTripAndUnreadableIsNotEmptyInstall() {
        val dir = folder.newFolder("store")
        val cipher = FileKeyCipher(dir)
        val plain = "secret-profile".toByteArray()
        val blob = cipher.encrypt(plain)
        assertFalse(blob.contentEquals(plain))
        assertEquals("secret-profile", cipher.decrypt(blob).toString(Charsets.UTF_8))
        val broken = blob.copyOf().also { it[it.lastIndex] = (it.last() + 1).toByte() }
        val failed = runCatching { cipher.decrypt(broken) }
        assertTrue(failed.isFailure)
    }

    @Test
    fun clipboardTreatsSingleHttpsAsSubscription() {
        assertEquals("https://example.com/sub", ClipboardImport.subscriptionUrl(" https://example.com/sub "))
        assertEquals(null, ClipboardImport.subscriptionUrl("vless://example"))
        assertEquals(null, ClipboardImport.subscriptionUrl("https://example.com/a b"))
    }

    @Test
    fun diagnosticsRequireAdminForTunAndSkipLeakWhenDisconnected() {
        val steps = DesktopDiagnostics.evaluate(
            DiagInput(
                admin = false,
                captureMode = DesktopSettings.CAPTURE_TUN,
                corePresent = true,
                status = EngineStatus.Stopped,
                nodeName = "东京",
                nodeServer = "a.example",
                resolved = listOf("1.1.1.1"),
                resolveError = null,
                latencyMs = 40,
                latencyError = null,
                leak = null,
                leakError = null,
            ),
        )
        assertEquals(DiagLevel.Fail, steps.first { it.id == "priv" }.level)
        assertEquals(DiagLevel.Warn, steps.first { it.id == "leak" }.level)
        val summary = DesktopDiagnostics.summary(steps)
        assertTrue(summary.contains("航道连接诊断"))
        assertFalse(summary.contains("1.1.1.1"))
    }

    @Test
    fun languageFollowsSystemAndAcceptsTraditionalChinese() {
        assertEquals("zh", resolveLang("system", Locale.SIMPLIFIED_CHINESE))
        assertEquals("zh-TW", resolveLang("system", Locale.TRADITIONAL_CHINESE))
        assertEquals("ja", resolveLang("system", Locale.JAPAN))
        assertEquals("en", resolveLang("system", Locale.US))
        assertEquals("ja", resolveLang("ja", Locale.US))
    }

    @Test
    fun desktopSettingsDefaultToTun() {
        val encoded = DesktopSettingsCodec.encode(DesktopSettings())
        val decoded = DesktopSettingsCodec.decode(encoded)
        assertEquals(DesktopSettings.CAPTURE_TUN, decoded.captureMode)
        assertTrue(decoded.closeToTray)
    }
}
