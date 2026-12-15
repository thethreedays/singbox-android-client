package io.github.thethreedays.singboxclient.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
    Column(modifier = modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("节点", style = MaterialTheme.typography.headlineSmall)
            Button(onClick = onTest, enabled = state.nodes.isNotEmpty() && !state.testing) {
                Text(if (state.testing) "测试中" else "测试延迟")
            }
        }
        OutlinedTextField(query, { query = it }, label = { Text(tx("搜索", "Search")) }, modifier = Modifier.fillMaxWidth())
        TextButton(onClick = {
            sort = when (sort) {
                NodeCatalog.SORT_NAME -> NodeCatalog.SORT_LATENCY
                NodeCatalog.SORT_LATENCY -> NodeCatalog.SORT_FAVORITE
                else -> NodeCatalog.SORT_NAME
            }
        }) { Text(tx("排序 $sort", "Sort $sort")) }
        if (state.nodes.isEmpty()) {
            Text("导入订阅后，节点会出现在这里。")
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                item(key = AUTO_NODE_ID, contentType = "auto") {
                    NodeLine(
                        title = "自动选择",
                        subtitle = state.recommendedName?.let { "推荐 $it" } ?: "按平滑延迟选择，并避免来回切换",
                        latency = "",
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
private fun NodeLine(
    title: String,
    subtitle: String,
    latency: String,
    selected: Boolean,
    favorite: Boolean = false,
    onClick: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onFavorite: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp).semantics { contentDescription = title },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        if (onFavorite != null) TextButton(onClick = onFavorite) { Text(if (favorite) tx("已收藏", "Saved") else tx("收藏", "Save")) }
        if (onEdit != null) TextButton(onClick = onEdit) { Text(tx("编辑", "Edit")) }
        if (latency.isNotEmpty()) Text(latency, style = MaterialTheme.typography.bodyMedium)
    }
}
