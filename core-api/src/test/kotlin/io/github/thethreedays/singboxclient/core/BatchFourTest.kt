package io.github.thethreedays.singboxclient.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockdownAndIntegrityTest {
    @Test
    fun lockdownRequiresOurPackage() {
        val ours = VpnLockdown.assess("io.github.thethreedays.singboxclient", "1", "io.github.thethreedays.singboxclient")
        assertTrue(ours.alwaysOn)
        assertTrue(ours.blockWithoutVpn)
        val other = VpnLockdown.assess("com.other.vpn", "1", "io.github.thethreedays.singboxclient")
        assertFalse(other.alwaysOn)
        assertFalse(other.blockWithoutVpn)
        val unlocked = VpnLockdown.assess("io.github.thethreedays.singboxclient", "0", "io.github.thethreedays.singboxclient")
        assertTrue(unlocked.alwaysOn)
        assertFalse(unlocked.blockWithoutVpn)
    }

    @Test
    fun integrityWarnsAndDoesNotThrow() {
        assertTrue(Integrity.warnings(IntegrityEvidence()).isEmpty())
        val bad = Integrity.warnings(IntegrityEvidence(expectedCertSha256 = "aa", actualCertSha256 = "bb", mapsText = "frida-agent"))
        assertEquals(setOf("signature", "hook"), bad.map { it.code }.toSet())
        val root = Integrity.warnings(IntegrityEvidence(suPaths = listOf("/system/bin/su")))
        assertEquals("root", root.single().code)
    }

    @Test
    fun duressPinRoundTrip() {
        val salt = DuressPin.newSalt()
        val hash = DuressPin.hash("123456".toCharArray(), salt)
        assertTrue(DuressPin.matches("123456".toCharArray(), salt, hash))
        assertFalse(DuressPin.matches("123457".toCharArray(), salt, hash))
        assertFalse(DuressPin.acceptable("12345"))
        assertTrue(DuressPin.acceptable("123456"))
    }

    @Test
    fun wipeCoversSecretsAndPortalIsExplicit() {
        assertTrue(WipePlan.blobs.contains("profile.bin"))
        assertTrue(WipePlan.blobs.contains("panel.bin"))
        assertTrue(CaptivePortal.affected(setOf("INTERNET", "CAPTIVE_PORTAL")))
        assertFalse(CaptivePortal.affected(setOf("INTERNET")))
    }
}
