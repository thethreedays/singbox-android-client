package io.github.thethreedays.singboxclient.ui

import io.github.thethreedays.singboxclient.session.NodeRow
import io.github.thethreedays.singboxclient.session.SessionUiState
import io.github.thethreedays.singboxclient.subscription.Protocols

/** 首页分享只针对一个已经确定的节点。自动选择、策略组和代理链没有单一出口时先说明原因。 */
internal data class HomeShareTarget(
    val nodeId: String?,
    val nodeName: String?,
    val caption: String?,
    val blocked: String?,
)

internal object HomeShare {
    fun target(state: SessionUiState): HomeShareTarget {
        if (state.useRawConfig) {
            return HomeShareTarget(null, null, null, "原始自定义 JSON 不能生成二维码")
        }
        if (state.chain.isNotEmpty()) {
            return HomeShareTarget(null, null, null, "代理链不能生成单个节点的二维码")
        }
        if (state.activeGroupId != null) {
            return HomeShareTarget(null, null, null, "策略组没有固定的单个节点，不能分享二维码")
        }
        val node = resolve(state)
        if (node == null) {
            val reason = if (state.autoSelect) {
                "自动选择还没有给出当前节点，不能分享二维码"
            } else {
                "还没有选中节点，不能分享二维码"
            }
            return HomeShareTarget(null, null, null, reason)
        }
        if (node.protocol == Protocols.WIREGUARD) {
            return HomeShareTarget(null, node.name, null, "WireGuard 含私钥，不能生成二维码")
        }
        val caption = if (state.autoSelect) {
            "将分享当前自动选择的节点"
        } else {
            "将分享当前节点"
        }
        return HomeShareTarget(node.id, node.name, caption, null)
    }

    private fun resolve(state: SessionUiState): NodeRow? {
        if (state.autoSelect) {
            val recommended = state.recommendedName ?: return null
            return state.nodes.firstOrNull { it.name == recommended }
        }
        return state.nodes.firstOrNull { it.selected }
            ?: state.selectedNodeId?.let { id -> state.nodes.firstOrNull { it.id == id } }
    }
}
