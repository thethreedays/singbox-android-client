package io.github.thethreedays.singboxclient.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Locale

val LocalLang = staticCompositionLocalOf { "zh" }

@Composable
fun tx(zh: String, en: String): String = UiText.render(LocalLang.current, zh, en)

/** 没有单独英文参数的旧文案，从目录取英语，再按当前语言渲染。 */
@Composable
fun phrase(zh: String): String = UiText.render(LocalLang.current, zh, UiText.english(zh))

fun tileLanguage(context: android.content.Context): String {
    val app = context.applicationContext as? io.github.thethreedays.singboxclient.HangxianApp
    return if (app?.sessionReady() == true) app.session.state.value.language else "system"
}

fun resolveLang(setting: String, locale: Locale = Locale.getDefault()): String {
    when (setting) {
        "en", "zh", "zh-TW", "ja" -> return setting
    }
    val language = locale.language
    val tag = locale.toLanguageTag()
    if (language.equals("ja", ignoreCase = true)) return "ja"
    if (language.equals("zh", ignoreCase = true)) {
        val traditional = locale.script.equals("Hant", ignoreCase = true) ||
            tag.contains("Hant", ignoreCase = true) ||
            locale.country.equals("TW", ignoreCase = true) ||
            locale.country.equals("HK", ignoreCase = true) ||
            locale.country.equals("MO", ignoreCase = true)
        return if (traditional) "zh-TW" else "zh"
    }
    return "en"
}
