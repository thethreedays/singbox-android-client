package io.github.thethreedays.singboxclient.desktop

import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.LeakCheck

enum class DiagLevel { Pass, Warn, Fail }

data class DiagStep(
    val id: String,
    val title: String,
    val level: DiagLevel,
    val reason: String,
)

data class DiagInput(
    val admin: Boolean,
    val captureMode: String,
    val corePresent: Boolean,
    val status: EngineStatus,
    val nodeName: String?,
    val nodeServer: String?,
    val resolved: List<String>,
    val resolveError: String?,
    val latencyMs: Long?,
    val latencyError: String?,
    val leak: LeakProbe.Report?,
    val leakError: String?,
)

/** 诊断只根据已经采到的结果下结论。Windows 没有 Android 的 VPN 授权框，对应项改成管理员和接管方式。 */
object DesktopDiagnostics {
    fun evaluate(input: DiagInput): List<DiagStep> = listOf(
        privilege(input),
        runtime(input),
        nodeAndDns(input),
        latency(input),
        leak(input),
    )

    fun summary(steps: List<DiagStep>): String = buildString {
        appendLine("航道连接诊断")
        steps.forEach { step ->
            append(step.title)
            append("：")
            append(
                when (step.level) {
                    DiagLevel.Pass -> "通过"
                    DiagLevel.Warn -> "注意"
                    DiagLevel.Fail -> "失败"
                },
            )
            append("。")
            appendLine(redact(step.reason))
        }
    }.trimEnd()

    fun redact(text: String): String {
        val ipv4 = Regex("""\b(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})\b""")
        val ipv6 = Regex("""\b(?:[0-9a-fA-F]{1,4}:){2,}[0-9a-fA-F:]{1,}\b""")
        return text.replace(ipv4, "$1.$2.$3.*").replace(ipv6, "[IPv6]")
    }

    private fun privilege(input: DiagInput): DiagStep {
        if (input.captureMode == DesktopSettings.CAPTURE_PROXY) {
            return DiagStep("priv", "接管方式", DiagLevel.Warn, "当前是系统代理。不走系统代理的程序仍可能直连。")
        }
        if (!input.admin) {
            return DiagStep("priv", "接管方式", DiagLevel.Fail, "TUN 全隧道需要以管理员身份运行。")
        }
        return DiagStep("priv", "接管方式", DiagLevel.Pass, "已是管理员，将使用 TUN 全隧道。")
    }

    private fun runtime(input: DiagInput): DiagStep {
        val core = if (input.corePresent) "已找到官方 sing-box" else "还没有官方核心"
        val state = when (input.status) {
            EngineStatus.Started -> "隧道运行中"
            EngineStatus.Starting -> "隧道正在启动"
            EngineStatus.Stopping -> "隧道正在停止"
            EngineStatus.Stopped -> "隧道已停止"
        }
        val level = when {
            !input.corePresent -> DiagLevel.Fail
            input.status == EngineStatus.Started -> DiagLevel.Pass
            else -> DiagLevel.Warn
        }
        return DiagStep("core", "核心与隧道", level, "$state。$core。")
    }

    private fun nodeAndDns(input: DiagInput): DiagStep {
        val server = input.nodeServer
        if (input.nodeName.isNullOrBlank() || server.isNullOrBlank()) {
            return DiagStep("dns", "当前节点与 DNS", DiagLevel.Fail, "还没有选中的节点。")
        }
        if (input.resolveError != null) {
            return DiagStep("dns", "当前节点与 DNS", DiagLevel.Fail, "节点 ${input.nodeName} 的域名无法解析。")
        }
        if (input.resolved.isEmpty()) {
            return DiagStep("dns", "当前节点与 DNS", DiagLevel.Fail, "节点 ${input.nodeName} 没有解析到地址。")
        }
        return DiagStep("dns", "当前节点与 DNS", DiagLevel.Pass, "节点 ${input.nodeName} 已解析到 ${input.resolved.size} 个地址。")
    }

    private fun latency(input: DiagInput): DiagStep {
        if (input.nodeServer.isNullOrBlank()) {
            return DiagStep("latency", "节点连通", DiagLevel.Fail, "没有可探测的节点。")
        }
        val ms = input.latencyMs ?: return DiagStep("latency", "节点连通", DiagLevel.Fail, input.latencyError ?: "节点端口没有响应。")
        val level = if (ms > 800) DiagLevel.Warn else DiagLevel.Pass
        val reason = if (level == DiagLevel.Warn) "端口可达，延迟 ${ms} ms，偏高。" else "端口可达，延迟 ${ms} ms。"
        return DiagStep("latency", "节点连通", level, reason)
    }

    private fun leak(input: DiagInput): DiagStep {
        if (input.status != EngineStatus.Started) {
            return DiagStep("leak", "出口与泄漏", DiagLevel.Warn, "隧道未连接，泄漏检查没有发出请求。")
        }
        if (input.leakError != null) return DiagStep("leak", "出口与泄漏", DiagLevel.Fail, input.leakError)
        val report = input.leak ?: return DiagStep("leak", "出口与泄漏", DiagLevel.Fail, "泄漏检查没有结果。")
        val findings = listOf(report.dns, report.ipv6, report.stun)
        val bad = findings.filter { it.level != LeakCheck.Level.OK }
        if (bad.isEmpty() && report.exit.isNotBlank() && report.exit != "没有读到") {
            return DiagStep("leak", "出口与泄漏", DiagLevel.Pass, "已读到出口。DNS、IPv6 和 WebRTC/STUN 未见泄漏。")
        }
        val detail = bad.joinToString("；") { it.summary }.ifBlank { "没有读到出口地址" }
        val level = if (findings.any { it.level == LeakCheck.Level.LEAK }) DiagLevel.Fail else DiagLevel.Warn
        return DiagStep("leak", "出口与泄漏", level, detail)
    }
}
