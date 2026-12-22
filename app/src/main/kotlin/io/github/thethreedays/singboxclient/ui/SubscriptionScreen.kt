package io.github.thethreedays.singboxclient.ui

import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.thethreedays.singboxclient.session.SessionController
import io.github.thethreedays.singboxclient.session.SessionUiState
import io.github.thethreedays.singboxclient.session.SubscriptionRow

@Composable
fun SubscriptionScreen(
    state: SessionUiState,
    session: SessionController,
    modifier: Modifier = Modifier,
) {
    var url by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    SubscriptionPage(
        subscriptions = state.subscriptions,
        busy = state.busy,
        url = url,
        onUrlChange = { url = it },
        onImport = { session.importUrl(url) },
        onPaste = {
            // 只有用户点了按钮才读剪贴板，不在页面出现时悄悄读。
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            val text = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
            if (text.isBlank()) return@SubscriptionPage
            session.importText(text)
            ClipboardHygiene.clear(clipboard)
        },
        onRefresh = session::refresh,
        onDelete = session::delete,
        modifier = modifier,
    )
}

@Composable
internal fun SubscriptionPage(
    subscriptions: List<SubscriptionRow>,
    busy: Boolean,
    url: String,
    onUrlChange: (String) -> Unit,
    onImport: () -> Unit,
    onPaste: () -> Unit,
    onRefresh: (String) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tx("订阅", "Subscriptions"), style = MaterialTheme.typography.headlineSmall)
        InputField(
            value = url,
            onValueChange = onUrlChange,
            label = tx("HTTPS 订阅链接", "HTTPS subscription URL"),
            singleLine = true,
            leadingIcon = HangxianIcons.Link,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TonalButton(
                text = tx("导入链接", "Import URL"),
                onClick = onImport,
                enabled = !busy && url.isNotBlank(),
                modifier = Modifier.weight(1f),
            )
            PrimaryButton(
                text = tx("从剪贴板导入", "Paste"),
                onClick = onPaste,
                enabled = !busy,
                modifier = Modifier.weight(1f),
            )
        }
        if (subscriptions.isEmpty()) {
            SupportText(tx("还没有订阅。链接和剪贴板内容都会加密后存在本机。", "No subscriptions yet. Links and clipboard text are stored encrypted on this device."))
        } else {
            Text(
                tx("已添加 ${subscriptions.size} 个", "${subscriptions.size} added"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(subscriptions, key = { it.id }, contentType = { "subscription" }) { item ->
                    GroupCard {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.name, style = MaterialTheme.typography.titleMedium)
                            Text(phrase(item.detail), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row {
                                if (item.remote) {
                                    TextButton(onClick = { onRefresh(item.id) }) { Text(tx("刷新", "Refresh")) }
                                }
                                TextButton(onClick = { onDelete(item.id) }) { Text(tx("删除", "Delete")) }
                            }
                        }
                    }
                }
            }
        }
    }
}
