package io.github.thethreedays.singboxclient.session

/** 剪贴板只在用户点按钮后读取。单行 https 当订阅地址，其余交给原来的文本导入。 */
object ClipboardImport {
    fun subscriptionUrl(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.contains('\n') || trimmed.contains(' ')) return null
        if (!trimmed.startsWith("https://")) return null
        return trimmed
    }
}
