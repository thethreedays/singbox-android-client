package io.github.thethreedays.singboxclient.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.thethreedays.singboxclient.core.CatalogItem
import io.github.thethreedays.singboxclient.core.NodeCatalog
import io.github.thethreedays.singboxclient.session.AUTO_NODE_ID
import io.github.thethreedays.singboxclient.session.SessionUiState
import io.github.thethreedays.singboxclient.subscription.PolicyGroup

@Composable
fun NodeScreen(
    state: SessionUiState,
    onSelect: (String) -> Unit,
    onTest: () -> Unit,
    onEdit: (String) -> Unit = {},
    onFavorite: (String) -> Unit = {},
    onPin: (String) -> Unit = {},
    onDedupe: () -> Unit = {},
    onStrategy: (String) -> Unit = {},
    onAdd: () -> Unit = {},
    onShare: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(NodeCatalog.SORT_NAME) }
    var hideTimedOut by rememberSaveable { mutableStateOf(false) }
    var groupBy by rememberSaveable { mutableStateOf(NodeCatalog.GROUP_REGION) }
    var collapsed by rememberSaveable { mutableStateOf(setOf<String>()) }
    val shown = NodeCatalog.arrange(
        state.nodes.map {
            CatalogItem(it.id, it.name, it.endpoint, it.latencyMs, it.favorite, it.pinned, it.timedOut, it.subscription)
        },
        query,
        sort,
        hideTimedOut,
    )
    val sections = NodeCatalog.sections(shown, groupBy)
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(tx("节点", "Nodes"), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            TonalButton(
                text = if (state.testing) tx("测试中", "Testing") else tx("测试延迟", "Test latency"),
                onClick = onTest,
                enabled = state.nodes.isNotEmpty() && !state.testing,
                fillMaxWidth = false,
            )
            Surface(
                onClick = onAdd,
                modifier = Modifier.size(46.dp),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("+", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        InputField(query, { query = it }, label = tx("搜索", "Search"), singleLine = true, leadingIcon = HangxianIcons.Search)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SoftChip(
                label = sortCaption(sort),
                selected = sort != NodeCatalog.SORT_NAME,
            ) {
                sort = when (sort) {
                    NodeCatalog.SORT_NAME -> NodeCatalog.SORT_LATENCY
                    NodeCatalog.SORT_LATENCY -> NodeCatalog.SORT_FAVORITE
                    else -> NodeCatalog.SORT_NAME
                }
            }
            SoftChip(
                label = if (hideTimedOut) tx("显示超时", "Show timed out") else tx("隐藏超时", "Hide timed out"),
                selected = hideTimedOut,
            ) { hideTimedOut = !hideTimedOut }
            SoftChip(
                label = if (groupBy == NodeCatalog.GROUP_REGION) tx("按地区", "Region") else tx("按订阅", "Sub"),
                selected = false,
            ) {
                groupBy = if (groupBy == NodeCatalog.GROUP_REGION) NodeCatalog.GROUP_SUBSCRIPTION else NodeCatalog.GROUP_REGION
            }
            SoftChip(
                label = tx("去重", "Dedupe"),
                selected = false,
            ) { if (state.nodes.isNotEmpty()) onDedupe() }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompactActionButton(
                label = tx("自动最快", "Auto fastest"),
                enabled = state.nodes.isNotEmpty(),
                modifier = Modifier.weight(1f),
            ) { onStrategy(PolicyGroup.URLTEST) }
            CompactActionButton(
                label = tx("故障转移", "Failover"),
                enabled = state.nodes.isNotEmpty(),
                modifier = Modifier.weight(1f),
            ) { onStrategy(PolicyGroup.FALLBACK) }
        }
        Text(
            tx("共 ${shown.size} 个节点", "${shown.size} nodes"),
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.nodes.isEmpty()) {
            SupportText(tx("导入订阅后，节点会出现在这里。", "Nodes appear here after you import a subscription."))
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = AUTO_NODE_ID, contentType = "auto") {
                    AutoSelectCard(
                        selected = state.autoSelect && state.activeGroupId == null,
                        subtitle = tx("按平滑延迟选择，避免频繁切换", "Picks by smoothed latency and avoids flapping"),
                        onClick = { onSelect(AUTO_NODE_ID) },
                    )
                }
                sections.forEach { (title, members) ->
                    item(key = "section-$title", contentType = "section") {
                        val closed = title in collapsed
                        GroupCard {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { collapsed = if (closed) collapsed - title else collapsed + title }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    (if (closed) "▸ " else "▾ ") + phrase(title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    members.size.toString(),
                                    style = HangxianMono,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (!closed) {
                                members.forEach { item ->
                                    val node = state.nodes.first { it.id == item.id }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    NodeLine(
                                        title = node.name,
                                        subtitle = "${node.protocol} · ${node.endpoint}",
                                        region = node.region.ifBlank { NodeCatalog.region(node.name, node.endpoint) },
                                        latency = phrase(node.latencyLabel),
                                        latencyMs = node.latencyMs,
                                        timedOut = node.timedOut,
                                        selected = node.selected && state.activeGroupId == null,
                                        favorite = node.favorite,
                                        pinned = node.pinned,
                                        onClick = { onSelect(node.id) },
                                        onEdit = { onEdit(node.id) },
                                        onFavorite = { onFavorite(node.id) },
                                        onPin = { onPin(node.id) },
                                        onShare = { onShare(node.id) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactActionButton(label: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(36.dp),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun sortCaption(sort: String): String = when (sort) {
    NodeCatalog.SORT_LATENCY -> tx("延迟优先", "Latency")
    NodeCatalog.SORT_FAVORITE -> tx("收藏优先", "Saved")
    else -> tx("名称排序", "Name")
}

@Composable
private fun AutoSelectCard(selected: Boolean, subtitle: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f) else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.3f) else MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioMark(selected)
            Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tx("自动选择", "Auto select"), style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun NodeLine(
    title: String,
    subtitle: String,
    region: String,
    latency: String,
    latencyMs: Double?,
    timedOut: Boolean,
    selected: Boolean,
    favorite: Boolean,
    pinned: Boolean,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onFavorite: () -> Unit,
    onPin: () -> Unit,
    onShare: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.surfaceContainerLowest,
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = title },
    ) {
        Box(
            Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent),
        )
        Column(
            modifier = Modifier.weight(1f).padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioMark(selected)
                Surface(
                    modifier = Modifier.padding(start = 12.dp),
                    shape = MaterialTheme.shapes.extraSmall,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        region.take(2).uppercase().ifBlank { "·" },
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = HangxianMono,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(subtitle, style = HangxianMono, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (latency.isNotEmpty()) LatencyBadge(latency, latencyMs, timedOut)
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                NodeAction(if (pinned) tx("已置顶", "Pinned") else tx("置顶", "Pin"), pinned, onPin)
                NodeAction(if (favorite) tx("已收藏", "Saved") else tx("收藏", "Save"), favorite, onFavorite)
                NodeAction(tx("编辑", "Edit"), false, onEdit)
                NodeAction(tx("分享二维码", "Share QR"), false, onShare)
            }
        }
    }
}

@Composable
private fun NodeAction(label: String, highlighted: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 32.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RadioMark(selected: Boolean) {
    Box(
        modifier = Modifier
            .size(18.dp)
            .clip(CircleShape)
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest),
        contentAlignment = Alignment.Center,
    ) {
        if (!selected) {
            Box(
                Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outline),
            )
            Box(
                Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest),
            )
        } else {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onPrimary),
            )
        }
    }
}
