package io.github.thethreedays.singboxclient.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopNavTest {
    @Test
    fun backReturnsToTheExactPreviousPage() {
        val backStack = mutableListOf<String>()
        DesktopNav.open(backStack, "settings")
        DesktopNav.open(backStack, "diagnostics")
        assertEquals("diagnostics", DesktopNav.current(backStack))

        DesktopNav.back(backStack)
        assertEquals("settings", DesktopNav.current(backStack))

        DesktopNav.back(backStack)
        assertNull(DesktopNav.current(backStack))
        assertTrue(backStack.isEmpty())
    }

    @Test
    fun moreAndNodesSubpagesPopToTheirOwnTab() {
        val backStack = mutableListOf<String>()
        DesktopNav.open(backStack, "rules")
        DesktopNav.back(backStack)
        assertTrue(backStack.isEmpty())

        DesktopNav.open(backStack, "manual")
        DesktopNav.back(backStack)
        assertTrue(backStack.isEmpty())
    }

    @Test
    fun selectingATabClearsTheBackStack() {
        val backStack = mutableListOf<String>()
        DesktopNav.open(backStack, "settings")
        DesktopNav.open(backStack, "logs")
        DesktopNav.selectTab(backStack)
        assertTrue(backStack.isEmpty())
        assertNull(DesktopNav.current(backStack))
    }

    @Test
    fun backOnAnEmptyStackDoesNothing() {
        val backStack = mutableListOf<String>()
        DesktopNav.back(backStack)
        assertTrue(backStack.isEmpty())
    }
}
