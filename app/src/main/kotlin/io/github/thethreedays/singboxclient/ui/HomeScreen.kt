package io.github.thethreedays.singboxclient.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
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
    val action = if (connected) "断开" else "连接"
    // 内容不满一屏时居中，满了还能滚。只靠顶部对齐的话，下面会空出一大块。
    BoxWithConstraints(modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .heightIn(min = maxHeight)
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "航道",
            modifier = Modifier.align(Alignment.Start),
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(Modifier.height(20.dp))
        StatusMark(connected)
        Spacer(Modifier.height(18.dp))
        Text(
            statusLabel(state),
            style = MaterialTheme.typography.headlineSmall,
            color = if (connected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
        )
        state.statusDetail?.let {
            Spacer(Modifier.height(6.dp))
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(22.dp))
        GroupCard {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "当前节点",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(current, style = MaterialTheme.typography.titleLarge)
                }
                // 开关用连接色，按钮仍用主色。两处都能连接或断开，颜色分开才不会看成同一个控件。
                Switch(
                    checked = connected,
                    onCheckedChange = { enabled -> if (enabled) onConnect() else onDisconnect() },
                    modifier = Modifier.semantics { contentDescription = action },
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = MaterialTheme.colorScheme.secondary,
                        checkedThumbColor = MaterialTheme.colorScheme.onSecondary,
                        checkedBorderColor = MaterialTheme.colorScheme.secondary,
                    ),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { if (connected) onDisconnect() else onConnect() },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = if (connected) {
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                )
            } else {
                ButtonDefaults.buttonColors()
            },
        ) {
            Text(action, style = MaterialTheme.typography.titleMedium)
        }
        if (!state.libboxLinked) {
            Spacer(Modifier.height(16.dp))
            Notice("核心还没有链入。界面和解析可以先用，连接要等 libbox 构建完成。")
        }
    }
    }
}

/**
 * 首页的视觉中心。未连接时环是静止的，避免看起来像正在加载；
 * 连上之后才缓慢呼吸，表示隧道开着，而不是一个新的进度。
 */
@Composable
private fun StatusMark(connected: Boolean) {
    val target = if (connected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
    val color by animateColorAsState(target, tween(420), label = "status")
    val breathe by rememberInfiniteTransition(label = "breathe").animateFloat(
        initialValue = 0.35f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse),
        label = "glow",
    )
    val glow = if (connected) breathe else 0.22f
    Canvas(Modifier.size(168.dp)) {
        val radius = size.minDimension / 2f
        val stroke = 10.dp.toPx()
        drawCircle(color = color.copy(alpha = glow * 0.22f), radius = radius * 0.96f)
        drawCircle(
            color = color,
            radius = radius * 0.72f,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        drawCircle(
            color = color.copy(alpha = if (connected) 0.95f else 0.28f),
            radius = radius * 0.16f,
        )
    }
}

private fun statusLabel(state: SessionUiState): String = when (state.status) {
    EngineStatus.Stopped -> "未连接"
    EngineStatus.Starting -> "正在连接"
    EngineStatus.Started -> "已连接"
    EngineStatus.Stopping -> "正在断开"
}
