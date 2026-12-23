package io.github.thethreedays.singboxclient.desktop

import java.io.File

/** 敏感文件放在本机应用数据目录，不进漫游配置，也不进文档。 */
object DesktopPaths {
    fun dataDir(): File {
        val override = System.getProperty("hangxian.home") ?: System.getenv("HANGXIAN_HOME")
        if (!override.isNullOrBlank()) return File(override, "data").apply { mkdirs() }
        val os = System.getProperty("os.name").orEmpty()
        val root = if (os.contains("Windows", ignoreCase = true)) {
            System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home")
        } else {
            System.getProperty("user.home") + File.separator + ".local" + File.separator + "share"
        }
        return File(root, "Hangxian").apply { mkdirs() }
    }

    fun rulesDir(): File = File(dataDir(), "rulesets").apply { mkdirs() }

    fun runtimeDir(): File = File(dataDir(), "runtime").apply { mkdirs() }
}
