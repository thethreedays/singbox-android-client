package io.github.thethreedays.singboxclient.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsabilityTest {
    @Test
    fun catalogFindsRegionAndSortsFavorites() {
        val items = listOf(
            CatalogItem("a", "东京 01", "a.example.jp:443", 80.0, false),
            CatalogItem("b", "香港 02", "b.example:443", 20.0, true),
        )
        assertEquals("JP", NodeCatalog.region("东京 01", "a.example.jp"))
        assertEquals("HK", NodeCatalog.region("香港 02", "b.example"))
        val favorites = NodeCatalog.arrange(items, "", NodeCatalog.SORT_FAVORITE)
        assertEquals("b", favorites.first().id)
        val searched = NodeCatalog.arrange(items, "东京", NodeCatalog.SORT_NAME)
        assertEquals(listOf("a"), searched.map { it.id })
    }

    @Test
    fun redactorAndShareSchemes() {
        val raw = "password=hunter2 Bearer abc.def https://user:pw@example.com/x"
        val clean = CrashRedactor.redact(raw)
        assertFalse(clean.contains("hunter2"))
        assertFalse(clean.contains("abc.def"))
        assertFalse(clean.contains("user:pw"))
        assertTrue(ShareImport.allowed("vless://uuid@example.com:443"))
        assertTrue(ShareImport.allowed("clash://install-config?url=https://example.com/a"))
        assertFalse(ShareImport.allowed("file:///sdcard/secret.txt"))
        assertFalse(ShareImport.allowed("javascript:alert(1)"))
    }

    @Test
    fun expiryAndWebDavBody() {
        val now = 1_700_000_000L
        assertNull(ExpiryReminder.message(now + 10 * 24 * 3600, now))
        assertEquals("套餐将在 1 天内到期", ExpiryReminder.message(now + 36 * 3600, now))
        assertFalse(WebDavPayload.urlAllowed("http://example.com/dav"))
        val marker = "node-secret-do-not-upload-plain"
        val body = WebDavPayload.ciphertext("correct horse".toCharArray(), marker.toByteArray())
        assertFalse(body.toString(Charsets.ISO_8859_1).contains(marker))
        assertTrue(body.size > marker.length)
    }
}
