package io.github.thethreedays.singboxclient.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Locale

val LocalLang = staticCompositionLocalOf { "zh" }

@Composable
fun tx(zh: String, en: String): String = if (LocalLang.current.startsWith("en")) en else zh

fun resolveLang(setting: String): String {
    if (setting == "en" || setting == "zh") return setting
    return if (Locale.getDefault().language.startsWith("zh")) "zh" else "en"
}
