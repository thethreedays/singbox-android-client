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
 * 轻雾 MIST：纸白底、雾绿铺垫、墨绿只给主按钮和打开的开关。
 * 页面不写自己的色值。深色是同一套语义，底换成深海灰，连上之后主按钮改成浅薄荷。
 */
internal object Mist {
    val Paper = Color(0xFFF3F5F0)
    val Card = Color(0xFFFCFDFA)
    val MistGreen = Color(0xFFDFEBE5)
    val Pine = Color(0xFF32675C)
    val PineDeep = Color(0xFF274F47)
    val Amber = Color(0xFF8C5E25)
    val AmberSoft = Color(0xFFF3E6D0)
    val Ink = Color(0xFF1F2E2A)
    val Mute = Color(0xFF5C6B66)
    val Hairline = Color(0xFFE2E7E1)
    val Track = Color(0xFFE7EBE6)
    val Sea = Color(0xFF0D1614)
    val SeaCard = Color(0xFF15201D)
    val SeaRaised = Color(0xFF1C2A26)
    val Mint = Color(0xFFA8DCC9)
    val MintInk = Color(0xFF12352C)
    val SeaMute = Color(0xFF9AADA6)
    val SeaHairline = Color(0xFF2A3A35)
    val SeaMist = Color(0xFF243832)
}

private val Light = lightColorScheme(
    primary = Mist.Pine,
    onPrimary = Color.White,
    primaryContainer = Mist.MistGreen,
    onPrimaryContainer = Mist.PineDeep,
    inversePrimary = Mist.Mint,
    secondary = Mist.Pine,
    onSecondary = Color.White,
    secondaryContainer = Mist.MistGreen,
    onSecondaryContainer = Mist.PineDeep,
    tertiary = Mist.Amber,
    onTertiary = Color.White,
    tertiaryContainer = Mist.AmberSoft,
    onTertiaryContainer = Color(0xFF4A300C),
    background = Mist.Paper,
    onBackground = Mist.Ink,
    surface = Mist.Paper,
    onSurface = Mist.Ink,
    surfaceVariant = Mist.Track,
    onSurfaceVariant = Mist.Mute,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Mist.Card,
    surfaceContainerLow = Color(0xFFF7F8F4),
    surfaceContainer = Mist.MistGreen,
    surfaceContainerHigh = Color(0xFFD5E4DC),
    surfaceContainerHighest = Color(0xFFC9D9D1),
    outline = Color(0xFFC5D0C9),
    outlineVariant = Mist.Hairline,
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    inverseSurface = Mist.SeaCard,
    inverseOnSurface = Color(0xFFE7EEEA),
)

private val Dark = darkColorScheme(
    primary = Mist.Mint,
    onPrimary = Mist.MintInk,
    primaryContainer = Mist.SeaMist,
    onPrimaryContainer = Mist.Mint,
    inversePrimary = Mist.Pine,
    secondary = Mist.Mint,
    onSecondary = Mist.MintInk,
    secondaryContainer = Mist.SeaMist,
    onSecondaryContainer = Mist.Mint,
    tertiary = Color(0xFFE0B06A),
    onTertiary = Color(0xFF3D2800),
    tertiaryContainer = Color(0xFF5A3E14),
    onTertiaryContainer = Color(0xFFFFE7B8),
    background = Mist.Sea,
    onBackground = Color(0xFFE7EEEA),
    surface = Mist.Sea,
    onSurface = Color(0xFFE7EEEA),
    surfaceVariant = Mist.SeaRaised,
    onSurfaceVariant = Mist.SeaMute,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Mist.SeaCard,
    surfaceContainerLow = Color(0xFF121C1A),
    surfaceContainer = Mist.SeaMist,
    surfaceContainerHigh = Color(0xFF2C403A),
    surfaceContainerHighest = Color(0xFF354A44),
    outline = Color(0xFF6E827B),
    outlineVariant = Mist.SeaHairline,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE7EEEA),
    inverseOnSurface = Mist.Ink,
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
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(22.dp),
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
            // 系统栏跟着纸白或深海灰，避免顶上留一条对不上的边。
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
