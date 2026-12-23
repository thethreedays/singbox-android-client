package io.github.thethreedays.singboxclient.session

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardedCallTest {
    @Test
    fun failuresBecomeFallback() {
        assertEquals("safe", GuardedCall.orElse("safe") { error("boom") })
    }

    @Test
    fun cancellationIsRethrown() {
        try {
            GuardedCall.orElse("safe") { throw CancellationException("stop") }
            throw AssertionError("cancellation must escape")
        } catch (cancelled: CancellationException) {
            assertEquals("stop", cancelled.message)
        }
    }

    @Test
    fun warningHidesSecrets() {
        val text = GuardedCall.warning("安全检查", IllegalStateException("https://user:secret@example.test/path"))
        assertTrue(text.startsWith("安全检查 没有完成："))
        assertTrue(!text.contains("secret"))
    }
}
