package io.github.thethreedays.singboxclient.ui

import io.github.thethreedays.singboxclient.session.NodeRow
import io.github.thethreedays.singboxclient.session.SessionUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeShareTest {
    private val node = NodeRow(
        id = "n1",
        name = "东京",
        protocol = "vless",
        endpoint = "a.example:443",
        latencyLabel = "",
        selected = true,
    )

    @Test
    fun selectedNodeCanShare() {
        val target = HomeShare.target(SessionUiState(nodes = listOf(node), autoSelect = false))
        assertEquals("n1", target.nodeId)
        assertEquals("将分享当前节点", target.caption)
    }

    @Test
    fun autoSelectSharesResolvedNode() {
        val target = HomeShare.target(
            SessionUiState(
                nodes = listOf(node.copy(selected = false)),
                autoSelect = true,
                recommendedName = "东京",
            ),
        )
        assertEquals("n1", target.nodeId)
        assertEquals("将分享当前自动选择的节点", target.caption)
    }

    @Test
    fun chainAndGroupAreBlocked() {
        assertNull(HomeShare.target(SessionUiState(nodes = listOf(node), chain = listOf("n1", "n2"))).nodeId)
        assertNull(HomeShare.target(SessionUiState(nodes = listOf(node), activeGroupId = "g1")).nodeId)
    }
}
