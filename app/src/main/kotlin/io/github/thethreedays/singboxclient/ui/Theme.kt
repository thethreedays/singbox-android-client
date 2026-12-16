package io.github.thethreedays.singboxclient.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/**
 * 颜色、字体、圆角都收在这里，页面只引用 MaterialTheme，不各自写色值。
 *
 * 主色是航道蓝，用来做按钮、选中和强调。辅色是青绿，只表示「已经连上」，
 * 和主操作分开，避免整页只有一种蓝。不用下载字体：系统无衬线加上明确的字号阶梯就够，
 * 也避免为了外观再加资源或访问网络。
 */
private val Light = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDEE7FF),
    onPrimaryContainer = Color(0xFF0B1F66),
    inversePrimary = Color(0xFFB6C6FF),
    secondary = Color(0xFF0F766E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3F4EE),
    onSecondaryContainer = Color(0xFF04332F),
    tertiary = Color(0xFF9A6700),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE7B8),
    onTertiaryContainer = Color(0xFF3D2800),
    background = Color(0xFFF2F4F8),
    onBackground = Color(0xFF1B1E24),
    surface = Color(0xFFF2F4F8),
    onSurface = Color(0xFF1B1E24),
    surfaceVariant = Color(0xFFE4E8F0),
    onSurfaceVariant = Color(0xFF5A6270),
    surfaceTint = Color(0xFF1D4ED8),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F8FB),
    surfaceContainer = Color(0xFFEEF1F6),
    surfaceContainerHigh = Color(0xFFE6EAF1),
    surfaceContainerHighest = Color(0xFFDEE3EC),
    outline = Color(0xFFC5CDD8),
    outlineVariant = Color(0xFFE1E6EE),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    inverseSurface = Color(0xFF2E323A),
    inverseOnSurface = Color(0xFFF2F4F8),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFB6C6FF),
    onPrimary = Color(0xFF08225F),
    primaryContainer = Color(0xFF1E3A8A),
    onPrimaryContainer = Color(0xFFDEE7FF),
    inversePrimary = Color(0xFF1D4ED8),
    secondary = Color(0xFF7EE0D2),
    onSecondary = Color(0xFF05332F),
    secondaryContainer = Color(0xFF0F4F48),
    onSecondaryContainer = Color(0xFFD3F4EE),
    tertiary = Color(0xFFF5C16C),
    onTertiary = Color(0xFF3D2800),
    tertiaryContainer = Color(0xFF6A4A00),
    onTertiaryContainer = Color(0xFFFFE7B8),
    background = Color(0xFF0E1217),
    onBackground = Color(0xFFE6E8ED),
    surface = Color(0xFF0E1217),
    onSurface = Color(0xFFE6E8ED),
    surfaceVariant = Color(0xFF2A3140),
    onSurfaceVariant = Color(0xFFC2C8D4),
    surfaceTint = Color(0xFFB6C6FF),
    surfaceContainerLowest = Color(0xFF090C10),
    surfaceContainerLow = Color(0xFF161B22),
    surfaceContainer = Color(0xFF1C232D),
    surfaceContainerHigh = Color(0xFF262E3A),
    surfaceContainerHighest = Color(0xFF313A48),
    outline = Color(0xFF8B93A3),
    outlineVariant = Color(0xFF3A4352),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE6E8ED),
    inverseOnSurface = Color(0xFF2E323A),
)

private val HangxianType = Typography(
    headlineLarge = TextStyle(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
)

private val HangxianShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
)

@Composable
fun HangxianTheme(theme: String = "system", content: @Composable () -> Unit) {
    val dark = when (theme) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val scheme = if (dark) Dark else Light
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            // 系统栏跟着页面底色，深色时不会在顶上留一条白边。
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = scheme.background.toArgb()
            window.navigationBarColor = scheme.surfaceContainerLow.toArgb()
            if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = HangxianType,
        shapes = HangxianShapes,
        content = content,
    )
}
