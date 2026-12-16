package io.github.thethreedays.singboxclient.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.thethreedays.singboxclient.core.CatalogItem
import io.github.thethreedays.singboxclient.core.NodeCatalog
import io.github.thethreedays.singboxclient.session.AUTO_NODE_ID
import io.github.thethreedays.singboxclient.session.SessionUiState

@Composable
fun NodeScreen(
    state: SessionUiState,
    onSelect: (String) -> Unit,
    onTest: () -> Unit,
    onEdit: (String) -> Unit = {},
    onFavorite: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(NodeCatalog.SORT_NAME) }
    val shown = NodeCatalog.arrange(
        state.nodes.map { CatalogItem(it.id, it.name, it.endpoint, it.latencyMs, it.favorite) },
        query,
        sort,
    )
    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("节点", style = MaterialTheme.typography.headlineSmall)
            Button(onClick = onTest, enabled = state.nodes.isNotEmpty() && !state.testing) {
                Text(if (state.testing) "测试中" else "测试延迟")
            }
        }
        InputField(query, { query = it }, label = tx("搜索", "Search"), singleLine = true)
        TextButton(onClick = {
            sort = when (sort) {
                NodeCatalog.SORT_NAME -> NodeCatalog.SORT_LATENCY
                NodeCatalog.SORT_LATENCY -> NodeCatalog.SORT_FAVORITE
                else -> NodeCatalog.SORT_NAME
            }
        }) { Text(sortCaption(sort)) }
        if (state.nodes.isEmpty()) {
            SupportText("导入订阅后，节点会出现在这里。")
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = AUTO_NODE_ID, contentType = "auto") {
                    NodeLine(
                        title = "自动选择",
                        subtitle = state.recommendedName?.let { "推荐 $it" } ?: "按平滑延迟选择，并避免来回切换",
                        latency = "",
                        latencyMs = null,
                        selected = state.autoSelect,
                        onClick = { onSelect(AUTO_NODE_ID) },
                    )
                }
                items(shown, key = { it.id }, contentType = { "node" }) { item ->
                    val node = state.nodes.first { it.id == item.id }
                    val flag = NodeCatalog.flag(node.region)
                    NodeLine(
                        title = "$flag ${node.name}".trim(),
                        subtitle = "${node.region}  ${node.protocol}  ${node.endpoint}",
                        latency = node.latencyLabel,
                        latencyMs = node.latencyMs,
                        selected = node.selected,
                        favorite = node.favorite,
                        onClick = { onSelect(node.id) },
                        onEdit = { onEdit(node.id) },
                        onFavorite = { onFavorite(node.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun sortCaption(sort: String): String = when (sort) {
    NodeCatalog.SORT_LATENCY -> tx("排序 延迟", "Sort latency")
    NodeCatalog.SORT_FAVORITE -> tx("排序 收藏", "Sort saved")
    else -> tx("排序 名称", "Sort name")
}

@Composable
private fun NodeLine(
    title: String,
    subtitle: String,
    latency: String,
    latencyMs: Double?,
    selected: Boolean,
    favorite: Boolean = false,
    onClick: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onFavorite: (() -> Unit)? = null,
) {
    val border = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    val fill = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surfaceContainerLowest
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = title },
        shape = MaterialTheme.shapes.large,
        color = fill,
        border = BorderStroke(1.dp, border),
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected, onClick = onClick)
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (latency.isNotEmpty()) LatencyPill(latency, latencyMs)
            }
            if (onFavorite != null || onEdit != null) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (onFavorite != null) {
                        TextButton(onClick = onFavorite) { Text(if (favorite) tx("已收藏", "Saved") else tx("收藏", "Save")) }
                    }
                    if (onEdit != null) TextButton(onClick = onEdit) { Text(tx("编辑", "Edit")) }
                }
            }
        }
    }
}

@Composable
private fun LatencyPill(label: String, ms: Double?) {
    val color = when {
        ms == null -> MaterialTheme.colorScheme.onSurfaceVariant
        ms < 100 -> MaterialTheme.colorScheme.secondary
        ms < 200 -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.tertiary
    }
    Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(50), color = color.copy(alpha = 0.14f)) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = color,
        )
    }
}
