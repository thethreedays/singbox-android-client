package io.github.thethreedays.singboxclient.ui

import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
    onPaste: (String) -> Unit = {},
    onStrategy: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(NodeCatalog.SORT_NAME) }
    var hideTimedOut by rememberSaveable { mutableStateOf(false) }
    var groupBy by rememberSaveable { mutableStateOf(NodeCatalog.GROUP_REGION) }
    var collapsed by rememberSaveable { mutableStateOf(setOf<String>()) }
    val context = LocalContext.current
    val shown = NodeCatalog.arrange(
        state.nodes.map {
            CatalogItem(it.id, it.name, it.endpoint, it.latencyMs, it.favorite, it.pinned, it.timedOut, it.subscription)
        },
        query,
        sort,
        hideTimedOut,
    )
    val sections = NodeCatalog.sections(shown, groupBy)
    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(tx("节点", "Nodes"), style = MaterialTheme.typography.headlineSmall)
            TonalButton(
                text = if (state.testing) tx("测试中", "Testing") else tx("测试延迟", "Test latency"),
                onClick = onTest,
                enabled = state.nodes.isNotEmpty() && !state.testing,
                fillMaxWidth = false,
            )
        }
        InputField(query, { query = it }, label = tx("搜索", "Search"), singleLine = true, leadingIcon = HangxianIcons.Search)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { sort = NodeCatalog.SORT_LATENCY }) { Text(tx("按延迟排序", "Sort by latency")) }
            TextButton(onClick = { hideTimedOut = !hideTimedOut }) {
                Text(if (hideTimedOut) tx("显示超时", "Show timed out") else tx("隐藏超时", "Hide timed out"))
            }
            TextButton(onClick = {
                sort = when (sort) {
                    NodeCatalog.SORT_NAME -> NodeCatalog.SORT_LATENCY
                    NodeCatalog.SORT_LATENCY -> NodeCatalog.SORT_FAVORITE
                    else -> NodeCatalog.SORT_NAME
                }
            }) { Text(sortCaption(sort)) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = {
                groupBy = if (groupBy == NodeCatalog.GROUP_REGION) NodeCatalog.GROUP_SUBSCRIPTION else NodeCatalog.GROUP_REGION
            }) {
                Text(if (groupBy == NodeCatalog.GROUP_REGION) tx("按地区分组", "Group by region") else tx("按订阅分组", "Group by subscription"))
            }
            TextButton(onClick = onDedupe, enabled = state.nodes.isNotEmpty()) { Text(tx("去重", "Remove duplicates")) }
            TextButton(onClick = {
                // 只有点了才读剪贴板。
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                val text = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                if (text.isNotBlank()) {
                    onPaste(text)
                    ClipboardHygiene.clear(clipboard)
                }
            }) { Text(tx("从剪贴板导入", "Paste")) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { onStrategy(PolicyGroup.URLTEST) }, enabled = state.nodes.isNotEmpty()) {
                Text(tx("自动最快", "Auto fastest"))
            }
            TextButton(onClick = { onStrategy(PolicyGroup.FALLBACK) }, enabled = state.nodes.isNotEmpty()) {
                Text(tx("自动故障转移", "Auto failover"))
            }
        }
        Text(
            tx("共 ${shown.size} 个节点", "${shown.size} nodes"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.nodes.isEmpty()) {
            SupportText(tx("导入订阅后，节点会出现在这里。", "Nodes appear here after you import a subscription."))
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = AUTO_NODE_ID, contentType = "auto") {
                    AutoSelectCard(
                        selected = state.autoSelect && state.activeGroupId == null,
                        subtitle = tx("按平滑延迟选择，并避免来回切换", "Picks by smoothed latency and avoids flapping"),
                        onClick = { onSelect(AUTO_NODE_ID) },
                    )
                }
                sections.forEach { (title, members) ->
                    item(key = "section-$title", contentType = "section") {
                        val closed = title in collapsed
                        GroupCard {
                            TextButton(onClick = {
                                collapsed = if (closed) collapsed - title else collapsed + title
                            }) {
                                Text((if (closed) "▸ " else "▾ ") + phrase(title) + " · ${members.size}")
                            }
                            if (!closed) {
                                members.forEachIndexed { index, item ->
                                    val node = state.nodes.first { it.id == item.id }
                                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
private fun sortCaption(sort: String): String = when (sort) {
    NodeCatalog.SORT_LATENCY -> tx("排序 · 延迟", "Sort · latency")
    NodeCatalog.SORT_FAVORITE -> tx("排序 · 收藏", "Sort · saved")
    else -> tx("排序 · 名称", "Sort · name")
}

@Composable
private fun AutoSelectCard(selected: Boolean, subtitle: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioMark(selected)
            Column(Modifier.padding(start = 12.dp)) {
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
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest)
            .clickable(onClick = onClick)
            .semantics { contentDescription = title }
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioMark(selected)
            Surface(
                modifier = Modifier.padding(start = 10.dp),
                shape = MaterialTheme.shapes.extraSmall,
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Text(
                    region.take(2).uppercase().ifBlank { "·" },
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (latency.isNotEmpty()) LatencyBadge(latency, latencyMs, timedOut)
        }
        Row(modifier = Modifier.fillMaxWidth().padding(start = 34.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onPin, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                Text(if (pinned) tx("已置顶", "Pinned") else tx("置顶", "Pin"))
            }
            TextButton(onClick = onFavorite, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                Text(if (favorite) tx("已收藏", "Saved") else tx("收藏", "Save"))
            }
            TextButton(onClick = onEdit, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                Text(tx("编辑", "Edit"))
            }
        }
    }
}

@Composable
private fun RadioMark(selected: Boolean) {
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest),
        contentAlignment = Alignment.Center,
    ) {
        if (!selected) {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
            Box(
                Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest),
            )
        } else {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onPrimary),
            )
        }
    }
}
