package io.github.thethreedays.singboxclient.core

/**
 * 运行时完整性只产生警告，不拒绝启动。
 * 误报会把正常用户挡在外面；真的被挂钩时，警告仍然让用户自己决定要不要继续。
 * 判断是纯函数：采集 su 路径、包名和 maps 文本在 Android 侧做，这里只分类。
 */
data class IntegrityEvidence(
    val expectedCertSha256: String = "",
    val actualCertSha256: String = "",
    val buildTags: String = "",
    val suPaths: List<String> = emptyList(),
    val installedPackages: List<String> = emptyList(),
    val mapsText: String = "",
)

data class IntegrityWarning(val code: String, val detail: String)

object Integrity {
    private val rootPackages = setOf(
        "com.topjohnwu.magisk",
        "eu.chainfire.supersu",
        "com.noshufou.android.su",
    )
    private val hookPackages = setOf(
        "de.robv.android.xposed.installer",
        "org.lsposed.manager",
        "io.github.vvb2060.magisk",
    )

    fun warnings(evidence: IntegrityEvidence): List<IntegrityWarning> {
        val found = ArrayList<IntegrityWarning>(4)
        val expected = evidence.expectedCertSha256.lowercase()
        val actual = evidence.actualCertSha256.lowercase()
        if (expected.isNotBlank() && actual.isNotBlank() && expected != actual) {
            found += IntegrityWarning("signature", "安装包签名和构建时不一致")
        }
        if ("test-keys" in evidence.buildTags || evidence.suPaths.isNotEmpty() || evidence.installedPackages.any { it in rootPackages }) {
            found += IntegrityWarning("root", "设备看起来有 root")
        }
        val maps = evidence.mapsText.lowercase()
        val hooked = evidence.installedPackages.any { it in hookPackages } ||
            "xposed" in maps || "lsposed" in maps || "frida" in maps || "gum-js" in maps
        if (hooked) found += IntegrityWarning("hook", "进程里可能有 Xposed 或 Frida")
        return found
    }
}
