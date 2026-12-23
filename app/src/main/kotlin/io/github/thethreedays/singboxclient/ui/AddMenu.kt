package io.github.thethreedays.singboxclient.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 节点页和订阅页共用同一份添加菜单，避免入口散落在「更多」里。 */
@Composable
internal fun AddMenu(
    onScan: () -> Unit,
    onPaste: () -> Unit,
    onLink: () -> Unit,
    onFile: () -> Unit,
    onManual: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tx("添加", "Add")) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AddRow(tx("扫描二维码", "Scan QR"), onScan)
                AddRow(tx("从剪贴板导入", "Import from clipboard"), onPaste)
                AddRow(tx("输入订阅或节点链接", "Enter subscription or share link"), onLink)
                AddRow(tx("从文件导入", "Import from file"), onFile)
                AddRow(tx("手动添加节点", "Add node manually"), onManual)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(tx("取消", "Cancel")) }
        },
    )
}

@Composable
private fun AddRow(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label)
    }
}

@Composable
internal fun LinkImportDialog(
    value: String,
    onValueChange: (String) -> Unit,
    onImport: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tx("输入订阅或节点链接", "Enter subscription or share link")) },
        text = {
            InputField(value, onValueChange, label = tx("链接", "Link"), singleLine = true)
        },
        confirmButton = {
            TextButton(onClick = onImport, enabled = value.isNotBlank()) { Text(tx("导入", "Import")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tx("取消", "Cancel")) }
        },
    )
}
