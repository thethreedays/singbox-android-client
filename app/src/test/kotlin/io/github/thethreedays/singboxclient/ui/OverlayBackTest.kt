package io.github.thethreedays.singboxclient.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OverlayBackTest {
    @Test
    fun backClosesEditorBeforeSettings() {
        val afterEditor = OverlayBack.closeMain(showSettings = true, editingNode = "node-1")
        assertEquals(true, afterEditor.first)
        assertNull(afterEditor.second)

        val afterSettings = OverlayBack.closeMain(showSettings = true, editingNode = null)
        assertEquals(false, afterSettings.first)
        assertNull(afterSettings.second)
    }

    @Test
    fun backClosesMoreSubpage() {
        assertEquals("menu", OverlayBack.closeMore("logs"))
        assertEquals("menu", OverlayBack.closeMore("editor"))
        assertEquals("menu", OverlayBack.closeMore("menu"))
    }
}
