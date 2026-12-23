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
        assertEquals("menu", OverlayBack.closeMore("diagnostics"))
        assertEquals("menu", OverlayBack.closeMore("share"))
        assertEquals("menu", OverlayBack.closeMore("menu"))
        assertEquals(null, OverlayBack.closeTabOverlay("node-1"))
        assertEquals(null, OverlayBack.closeTabOverlay(null))
    }

    @Test
    fun backClosesSettingsChildrenBeforeSettings() {
        assertEquals("settings", OverlayBack.closeSettings("advanced"))
        assertEquals("settings", OverlayBack.closeSettings("diagnostics"))
        assertEquals("advanced", OverlayBack.closeSettings("rules"))
        assertEquals("advanced", OverlayBack.closeSettings("security"))
        assertEquals("advanced", OverlayBack.closeSettings("chain"))
        assertEquals("advanced", OverlayBack.closeSettings("speed"))
        assertEquals(null, OverlayBack.closeSettings("settings"))
    }
}
