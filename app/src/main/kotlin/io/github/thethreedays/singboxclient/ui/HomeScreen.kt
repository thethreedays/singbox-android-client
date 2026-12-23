package io.github.thethreedays.singboxclient.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.session.AUTO_NODE_ID
import io.github.thethreedays.singboxclient.session.SessionUiState

@Composable
fun HomeScreen(
    state: SessionUiState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onSelect: (String) -> Unit = {},
    onGlobalMode: (Boolean) -> Unit = {},
    onTunEnabled: (Boolean) -> Unit = {},
    onShare: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val connected = state.status == EngineStatus.Started || state.status == EngineStatus.Starting
    val selected = state.nodes.firstOrNull { it.selected }
    val activeGroup = state.groups.firstOrNull { it.id == state.activeGroupId }
    val current = when {
        activeGroup != null -> activeGroup.name
        state.autoSelect -> tx("自动选择", "Auto") + (state.recommendedName?.let { " · $it" } ?: "")
        else -> selected?.name ?: tx("未选择节点", "No node")
    }
    val region = when {
        state.autoSelect -> state.nodes.firstOrNull { it.name == state.recommendedName }?.region
        else -> selected?.region
    }.orEmpty()
    val share = HomeShare.target(state)
    val context = LocalContext.current
    val action = if (connected) tx("断开", "Disconnect") else tx("连接", "Connect")
    val caption = state.statusDetail ?: if (connected) {
        current
    } else {
        tx("流量还在本机", "Traffic stays on this device")
    }
    // 内容不满一屏时居中，满了还能滚。只靠顶部对齐的话，下面会空出一大块。
    BoxWithConstraints(modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(phrase("航道"), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                StatusPill(statusLabel(state), connected)
            }
            Spacer(Modifier.height(18.dp))
            StatusMark(connected = connected, action = action) {
                if (connected) onDisconnect() else onConnect()
            }
            Spacer(Modifier.height(16.dp))
            Text(statusLabel(state), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(6.dp))
            Text(
                caption,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeChip(tx("规则模式", "Rule"), !state.globalMode, Modifier.weight(1f)) { onGlobalMode(false) }
                ModeChip(tx("全局模式", "Global"), state.globalMode, Modifier.weight(1f)) { onGlobalMode(true) }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeChip(tx("TUN 全隧道", "TUN tunnel"), state.tunEnabled, Modifier.weight(1f)) { onTunEnabled(true) }
                ModeChip(tx("本地代理", "Local proxy"), !state.tunEnabled, Modifier.weight(1f)) { onTunEnabled(false) }
            }
            if (connected && !state.tunEnabled) {
                Spacer(Modifier.height(12.dp))
                Notice(
                    tx(
                        "仅本地代理模式 · 部分应用和 DNS 不会自动走代理",
                        "Local proxy only · some apps and DNS will not use the proxy automatically",
                    ),
                    quiet = true,
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        state.proxyEndpoint.ifBlank { "127.0.0.1:7890" },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = {
                        val endpoint = state.proxyEndpoint.ifBlank { "127.0.0.1:7890" }
                        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("proxy", endpoint))
                    }) { Text(tx("复制", "Copy")) }
                }
            }
            Spacer(Modifier.height(14.dp))
            GroupCard {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RegionBadge(region.ifBlank { "·" })
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            tx("当前节点", "Current node"),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(current, style = MaterialTheme.typography.titleMedium)
                    }
                    TextButton(
                        onClick = { share.nodeId?.let(onShare) },
                        enabled = share.nodeId != null,
                    ) { Text(tx("分享", "Share")) }
                }
                val shareNote = share.blocked ?: share.caption
                if (shareNote != null) {
                    Text(
                        phrase(shareNote),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(tx("自动选择", "Auto select"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    HangxianSwitch(
                        checked = state.autoSelect,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                onSelect(AUTO_NODE_ID)
                            } else {
                                // 关掉自动选择时落到当前推荐或已选手动节点，选择逻辑仍走原来的 select。
                                val fallback = state.nodes.firstOrNull { it.name == state.recommendedName }?.id
                                    ?: selected?.id
                                    ?: state.nodes.firstOrNull()?.id
                                if (fallback != null) onSelect(fallback)
                            }
                        },
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            PrimaryButton(action, onClick = { if (connected) onDisconnect() else onConnect() })
            if (!state.libboxLinked) {
                Spacer(Modifier.height(12.dp))
                Notice(
                    tx(
                        "核心还没有链入。界面和解析可以先用，连接要等 libbox 构建完成。",
                        "The core is not linked yet. The screens and parsers work now. Connecting waits until libbox is built.",
                    ),
                    icon = HangxianIcons.Info,
                    quiet = true,
                )
            }
        }
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun RegionBadge(code: String) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Text(
            code.take(2).uppercase(),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/**
 * 首页的视觉中心。未连接时环是静止的，避免看起来像正在加载；
 * 连上之后才缓慢呼吸，表示隧道开着，而不是一个新的进度。
 */
@Composable
private fun StatusMark(connected: Boolean, action: String, onClick: () -> Unit) {
    val target = MaterialTheme.colorScheme.primary
    val color by animateColorAsState(target, tween(420), label = "status")
    val breathe by rememberInfiniteTransition(label = "breathe").animateFloat(
        initialValue = 0.35f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse),
        label = "glow",
    )
    val glow = if (connected) breathe else 0.18f
    val dark = MaterialTheme.colorScheme.background == Mist.Sea
    // 浅色用雾绿实心环；深色连上之后才把薄荷光铺开，避免未连接时也像在闪。
    val ring = if (dark) color else Mist.MistGreen
    Box(Modifier.size(212.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(212.dp)) {
            val radius = size.minDimension / 2f
            if (dark && connected) {
                drawCircle(color = color.copy(alpha = 0.10f + glow * 0.16f), radius = radius * 0.98f)
            }
            drawCircle(color = ring.copy(alpha = if (dark) 0.18f + glow * 0.22f else 0.55f), radius = radius * 0.98f)
            drawCircle(color = ring.copy(alpha = if (dark) 0.22f + glow * 0.20f else 0.72f), radius = radius * 0.78f)
            drawCircle(
                color = ring.copy(alpha = if (dark) 0.28f + glow * 0.18f else 0.90f),
                radius = radius * 0.78f,
                style = Stroke(width = 1.6.dp.toPx()),
            )
            drawCircle(color = ring.copy(alpha = if (dark) 0.30f + glow * 0.16f else 0.95f), radius = radius * 0.58f)
            drawCircle(
                color = color.copy(alpha = if (connected) 0.28f + glow * 0.20f else 0.16f),
                radius = radius * 0.58f,
                style = Stroke(width = 1.6.dp.toPx()),
            )
        }
        Surface(
            modifier = Modifier
                .size(92.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = action },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shadowElevation = 0.dp,
            tonalElevation = 0.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(HangxianIcons.Power, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
                Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun statusLabel(state: SessionUiState): String = when (state.status) {
    EngineStatus.Stopped -> phrase("未连接")
    EngineStatus.Starting -> phrase("正在连接")
    EngineStatus.Started -> phrase("已连接")
    EngineStatus.Stopping -> phrase("正在断开")
}
