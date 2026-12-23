package io.github.thethreedays.singboxclient.session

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
    val vpnGranted: Boolean,
    val alwaysOn: Boolean,
    val blockWithoutVpn: Boolean,
    /** 默认全隧道。关掉后诊断按仅本地代理报告，不把缺少 VPN 权限当成 TUN 故障。 */
    val tunEnabled: Boolean = true,
    val status: EngineStatus,
    val libboxLinked: Boolean,
    val nodeName: String?,
    val nodeServer: String?,
    val resolved: List<String>,
    val resolveError: String?,
    val latencyMs: Long?,
    val latencyError: String?,
    val leak: LeakProbe.Report?,
    val leakError: String?,
)

/**
 * 诊断清单只根据已经采到的结果下结论，不自己发请求。
 * 泄漏一步沿用 [LeakCheck] 的结论，避免再写一套探测。
 */
object ConnectionDiagnostics {
    fun evaluate(input: DiagInput): List<DiagStep> = listOf(
        permission(input),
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

    private fun permission(input: DiagInput): DiagStep {
        if (!input.tunEnabled) {
            return DiagStep("vpn", "捕获模式", DiagLevel.Warn, "当前是仅本地代理模式，不需要 VPN 权限。部分应用和 DNS 不会自动走代理。")
        }
        if (!input.vpnGranted) {
            return DiagStep("vpn", "系统 VPN 权限", DiagLevel.Fail, "还没有授予 VPN 权限。连接时系统会再询问。")
        }
        if (!input.alwaysOn || !input.blockWithoutVpn) {
            val missing = buildList {
                if (!input.alwaysOn) add("始终开启的 VPN 还没指向航道")
                if (!input.blockWithoutVpn) add("未连接时阻断还没打开")
            }.joinToString("；")
            return DiagStep("vpn", "系统 VPN 权限", DiagLevel.Warn, "VPN 权限已授予。$missing。")
        }
        return DiagStep("vpn", "系统 VPN 权限", DiagLevel.Pass, "VPN 权限已授予，始终开启和未连接阻断都已打开。")
    }

    private fun runtime(input: DiagInput): DiagStep {
        val core = if (input.libboxLinked) "已链入真实 libbox" else "当前是 stub，没有真实核心"
        val noun = if (input.tunEnabled) "隧道" else "本地代理"
        val state = when (input.status) {
            EngineStatus.Started -> "${noun}运行中"
            EngineStatus.Starting -> "${noun}正在启动"
            EngineStatus.Stopping -> "${noun}正在停止"
            EngineStatus.Stopped -> "${noun}已停止"
        }
        val level = when {
            !input.libboxLinked -> DiagLevel.Fail
            input.status == EngineStatus.Started -> DiagLevel.Pass
            else -> DiagLevel.Warn
        }
        return DiagStep("core", if (input.tunEnabled) "核心与隧道" else "核心与本地代理", level, "$state。$core。")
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
        val ms = input.latencyMs
        if (ms == null) {
            return DiagStep("latency", "节点连通", DiagLevel.Fail, input.latencyError ?: "节点端口没有响应。")
        }
        val level = if (ms > 800) DiagLevel.Warn else DiagLevel.Pass
        val reason = if (level == DiagLevel.Warn) "端口可达，延迟 ${ms} ms，偏高。" else "端口可达，延迟 ${ms} ms。"
        return DiagStep("latency", "节点连通", level, reason)
    }

    private fun leak(input: DiagInput): DiagStep {
        if (input.status != EngineStatus.Started) {
            val idle = if (input.tunEnabled) "隧道未连接，泄漏检查没有发出请求。" else "本地代理未连接，泄漏检查没有发出请求。"
            return DiagStep("leak", "出口与泄漏", DiagLevel.Warn, idle)
        }
        if (!input.tunEnabled) {
            // 仅本地代理不接管全机流量。探测结果只说明这台设备此刻的出口，不把它写成 TUN 故障。
            val report = input.leak
            val detail = when {
                input.leakError != null -> input.leakError
                report?.exit.isNullOrBlank() || report?.exit == "没有读到" -> "没有读到出口地址"
                else -> "已读到出口。仅本地代理不接管未配置代理的应用和 DNS。"
            }
            return DiagStep("leak", "出口与泄漏", DiagLevel.Warn, detail)
        }
        if (input.leakError != null) {
            return DiagStep("leak", "出口与泄漏", DiagLevel.Fail, input.leakError)
        }
        val report = input.leak ?: return DiagStep("leak", "出口与泄漏", DiagLevel.Fail, "泄漏检查没有结果。")
        val findings = listOf(report.dns, report.ipv6, report.stun)
        val bad = findings.filter { it.level != LeakCheck.Level.OK }
        if (bad.isEmpty() && !report.exit.isNullOrBlank() && report.exit != "没有读到") {
            return DiagStep("leak", "出口与泄漏", DiagLevel.Pass, "已读到出口。DNS、IPv6 和 WebRTC/STUN 未见泄漏。")
        }
        val detail = bad.joinToString("；") { it.summary }.ifBlank { "没有读到出口地址" }
        val level = if (findings.any { it.level == LeakCheck.Level.LEAK }) DiagLevel.Fail else DiagLevel.Warn
        return DiagStep("leak", "出口与泄漏", level, detail)
    }
}
