package io.github.thethreedays.singboxclient.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.thethreedays.singboxclient.session.ConnectionDiagnostics
import io.github.thethreedays.singboxclient.session.DiagLevel
import io.github.thethreedays.singboxclient.session.SessionController
import io.github.thethreedays.singboxclient.session.SessionUiState

@Composable
fun DiagnosticsScreen(
    state: SessionUiState,
    session: SessionController,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipLabel = tx("连接诊断", "Connection diagnostics")
    LaunchedEffect(Unit) {
        if (state.diagnostics.isEmpty()) session.runDiagnostics()
    }
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackButton(onBack)
        Text(tx("连接诊断", "Connection diagnostics"), style = MaterialTheme.typography.headlineSmall)
        SupportText(tx("按顺序检查权限、核心、节点、延迟和泄漏。泄漏检查复用已有的自检，未连接时不会发请求。", "Checks permission, core, node, latency and leaks in order. The leak step reuses the existing check and sends nothing while disconnected."))
        if (state.diagnosing) {
            SupportText(tx("正在检查", "Checking"))
        }
        state.diagnostics.forEach { step ->
            val mark = when (step.level) {
                DiagLevel.Pass -> tx("通过", "Pass")
                DiagLevel.Warn -> tx("注意", "Warn")
                DiagLevel.Fail -> tx("失败", "Fail")
            }
            GroupCard {
                Text("${phrase(step.title)} · $mark", style = MaterialTheme.typography.titleSmall)
                SupportText(phrase(step.reason))
            }
        }
        PrimaryButton(tx("重新检查", "Run again"), enabled = !state.diagnosing, onClick = session::runDiagnostics)
        TonalButton(tx("复制脱敏摘要", "Copy redacted summary"), enabled = state.diagnostics.isNotEmpty()) {
            val text = ConnectionDiagnostics.summary(state.diagnostics)
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText(clipLabel, text))
        }
    }
}
