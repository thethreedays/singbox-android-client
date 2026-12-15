package io.github.thethreedays.singboxclient.ui

import android.content.ClipboardManager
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
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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

@Composable
fun SubscriptionScreen(
    state: SessionUiState,
    session: SessionController,
    modifier: Modifier = Modifier,
) {
    var url by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    Column(modifier = modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("订阅", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("HTTPS 订阅链接") },
            singleLine = true,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { session.importUrl(url) }, enabled = !state.busy && url.isNotBlank()) {
                Text("导入链接")
            }
            Button(
                onClick = {
                    // 只有用户点了按钮才读剪贴板，不在页面出现时悄悄读。
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    val text = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                    if (text.isBlank()) return@Button
                    session.importText(text)
                    ClipboardHygiene.clear(clipboard)
                },
                enabled = !state.busy,
            ) {
                Text("从剪贴板导入")
            }
        }
        if (state.subscriptions.isEmpty()) {
            Text("还没有订阅。链接和剪贴板内容都会加密后存在本机。")
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.subscriptions, key = { it.id }, contentType = { "subscription" }) { item ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.name, style = MaterialTheme.typography.titleMedium)
                            Text(item.detail, style = MaterialTheme.typography.bodyMedium)
                            Row {
                                if (item.remote) {
                                    TextButton(onClick = { session.refresh(item.id) }) { Text("刷新") }
                                }
                                TextButton(onClick = { session.delete(item.id) }) { Text("删除") }
                            }
                        }
                    }
                }
            }
        }
    }
}
