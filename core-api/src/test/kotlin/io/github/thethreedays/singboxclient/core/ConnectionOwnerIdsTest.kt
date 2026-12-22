package io.github.thethreedays.singboxclient.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ConnectionOwnerIdsTest {
    @Test
    fun rejectsInvalidUid() {
        val error = assertThrows(IllegalStateException::class.java) {
            ConnectionOwnerIds.requireUid(ConnectionOwnerIds.INVALID_UID)
        }
        assertEquals("找不到连接归属", error.message)
        assertEquals(1000, ConnectionOwnerIds.requireUid(1000))
    }
}
