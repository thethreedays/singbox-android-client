package io.github.thethreedays.singboxclient.session

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 校验通过的 .srs 放在不会备份的目录。先写临时文件再改名，避免写到一半被核心读走。
 * 文件名只用我们生成的 id，不使用用户输入的路径。
 */
class RuleSetFiles(context: Context) {
    private val directory = File(context.noBackupFilesDir, "rulesets").apply { mkdirs() }

    fun file(name: String): File = File(directory, name)

    suspend fun write(name: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        require(!name.contains('/') && !name.contains("..")) { "规则集文件名不合法" }
        val target = file(name)
        val existingTotal = directory.listFiles()
            ?.filter { it.isFile && it.name != target.name && it.name != "$name.tmp" }
            ?.sumOf { it.length() } ?: 0L
        require(existingTotal + bytes.size <= io.github.thethreedays.singboxclient.core.CoreLimits.RULESET_TOTAL_MAX_BYTES) {
            "本地规则集总大小超出上限"
        }
        val temporary = File(directory, "$name.tmp")
        temporary.writeBytes(bytes)
        if (!temporary.renameTo(target)) {
            target.writeBytes(bytes)
            temporary.delete()
        }
    }

    fun clear() {
        directory.listFiles()?.forEach { it.delete() }
    }

    fun delete(name: String?) {
        if (name.isNullOrBlank()) return
        file(name).delete()
        File(directory, "$name.tmp").delete()
    }
}
