package io.github.thethreedays.singboxclient.ui

/**
 * 界面语言只在这里落地。简体是源文案；繁体和日语按源文案查找。
 * 带数字或名称的句子，源目录里留着占位，这里用同一组捕获填回去。
 */
object UiText {
    fun english(zh: String): String = lookup(zh, UiCatalog.english) ?: zh

    fun render(lang: String, zh: String, en: String): String = when {
        lang.startsWith("en") -> en
        lang == "zh-TW" -> lookup(zh, UiCatalog.hant) ?: zh
        lang == "ja" -> lookup(zh, UiCatalog.japanese) ?: en
        else -> zh
    }

    /** 会话提示仍以简体保存，显示前再翻译，测试看到的还是源文案。 */
    fun display(lang: String, zh: String): String = render(lang, zh, english(zh))

    private fun lookup(zh: String, table: Map<String, String>): String? {
        table[zh]?.let { return it }
        for ((template, translated) in table) {
            if ('$' !in template) continue
            val match = templateRegex(template).matchEntire(zh) ?: continue
            return fill(translated, match.groupValues.drop(1))
        }
        return null
    }

    private fun templateRegex(template: String): Regex {
        val out = StringBuilder("^")
        var i = 0
        while (i < template.length) {
            val c = template[i]
            if (c == '$' && i + 1 < template.length && template[i + 1] == '{') {
                val end = template.indexOf('}', i + 2)
                if (end > 0) {
                    out.append("(.+?)")
                    i = end + 1
                    continue
                }
            }
            if (c == '$' && i + 1 < template.length && (template[i + 1].isLetter() || template[i + 1] == '_')) {
                var j = i + 1
                while (j < template.length && (template[j].isLetterOrDigit() || template[j] == '_')) j++
                out.append("(.+?)")
                i = j
                continue
            }
            out.append(Regex.escape(c.toString()))
            i++
        }
        out.append("$")
        return Regex(out.toString())
    }

    private fun fill(template: String, groups: List<String>): String {
        val out = StringBuilder()
        var i = 0
        var g = 0
        while (i < template.length) {
            val c = template[i]
            if (c == '$' && i + 1 < template.length && template[i + 1] == '{') {
                val end = template.indexOf('}', i + 2)
                if (end > 0) {
                    out.append(groups.getOrElse(g++) { "" })
                    i = end + 1
                    continue
                }
            }
            if (c == '$' && i + 1 < template.length && (template[i + 1].isLetter() || template[i + 1] == '_')) {
                var j = i + 1
                while (j < template.length && (template[j].isLetterOrDigit() || template[j] == '_')) j++
                out.append(groups.getOrElse(g++) { "" })
                i = j
                continue
            }
            out.append(c)
            i++
        }
        return out.toString()
    }
}
