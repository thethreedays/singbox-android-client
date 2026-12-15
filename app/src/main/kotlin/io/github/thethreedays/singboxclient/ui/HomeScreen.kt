package io.github.thethreedays.singboxclient.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.session.SessionUiState

@Composable
fun HomeScreen(
    state: SessionUiState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val connected = state.status == EngineStatus.Started || state.status == EngineStatus.Starting
    val current = when {
        state.autoSelect -> "自动选择" + (state.recommendedName?.let { " · $it" } ?: "")
        else -> state.nodes.firstOrNull { it.selected }?.name ?: "未选择节点"
    }
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("航道", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text(statusLabel(state), style = MaterialTheme.typography.titleMedium)
        state.statusDetail?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(24.dp))
        Text("当前节点", style = MaterialTheme.typography.labelLarge)
        Text(current, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(24.dp))
        Switch(
            checked = connected,
            onCheckedChange = { enabled -> if (enabled) onConnect() else onDisconnect() },
        )
        Spacer(Modifier.height(12.dp))
        Button(onClick = { if (connected) onDisconnect() else onConnect() }) {
            Text(if (connected) "断开" else "连接")
        }
        if (!state.libboxLinked) {
            Spacer(Modifier.height(24.dp))
            Text(
                "核心还没有链入。界面和解析可以先用，连接要等 libbox 构建完成。",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

private fun statusLabel(state: SessionUiState): String = when (state.status) {
    EngineStatus.Stopped -> "未连接"
    EngineStatus.Starting -> "正在连接"
    EngineStatus.Started -> "已连接"
    EngineStatus.Stopping -> "正在断开"
}
