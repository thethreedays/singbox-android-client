package io.github.thethreedays.singboxclient.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/**
 * 航道统一视觉系统：浅色海雾纸、深色港湾板岩，单一主色深海松绿。
 * 页面不写自己的色值，全部经由 MaterialTheme 与 Mist 语义层获取。
 */
internal object Mist {
    val Paper = Color(0xFFF4F6F3)
    val Card = Color(0xFFFCFDFB)
    val MistGreen = Color(0xFFE3EEEA)
    val Pine = Color(0xFF265D53)
    val PineDeep = Color(0xFF1B453D)
    val Amber = Color(0xFFA66A1F)
    val AmberSoft = Color(0xFFF6E8D5)
    val Ink = Color(0xFF182420)
    val Mute = Color(0xFF566661)
    val Hairline = Color(0xFFE1E6E2)
    val Track = Color(0xFFE9EEEA)
    val Sea = Color(0xFF0F1615)
    val SeaCard = Color(0xFF151E1C)
    val SeaRaised = Color(0xFF1C2725)
    val Mint = Color(0xFF7CCBB5)
    val MintInk = Color(0xFF0C261F)
    val SeaMute = Color(0xFF93A6A0)
    val SeaHairline = Color(0xFF263430)
    val SeaMist = Color(0xFF1D342E)
}

internal val HangxianMono = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum",
    fontSize = 12.sp,
    lineHeight = 18.sp,
    fontWeight = FontWeight.Normal,
)

internal val HangxianMonoMedium = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum",
    fontSize = 13.sp,
    lineHeight = 18.sp,
    fontWeight = FontWeight.Medium,
)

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
    onTertiaryContainer = Color(0xFF6B4210),
    background = Mist.Paper,
    onBackground = Mist.Ink,
    surface = Mist.Paper,
    onSurface = Mist.Ink,
    surfaceVariant = Mist.Track,
    onSurfaceVariant = Mist.Mute,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Mist.Card,
    surfaceContainerLow = Color(0xFFECEFE9),
    surfaceContainer = Mist.MistGreen,
    surfaceContainerHigh = Color(0xFFD9E5DF),
    surfaceContainerHighest = Color(0xFFCCDBD3),
    outline = Color(0xFFC2CDC7),
    outlineVariant = Mist.Hairline,
    error = Color(0xFFC23B3B),
    onError = Color.White,
    errorContainer = Color(0xFFFCE8E8),
    onErrorContainer = Color(0xFF6B1515),
    inverseSurface = Mist.SeaCard,
    inverseOnSurface = Color(0xFFE8F0EC),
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
    tertiary = Color(0xFFDCA85B),
    onTertiary = Color(0xFF332106),
    tertiaryContainer = Color(0xFF3A2B16),
    onTertiaryContainer = Color(0xFFF3CFA0),
    background = Mist.Sea,
    onBackground = Color(0xFFE8F0EC),
    surface = Mist.Sea,
    onSurface = Color(0xFFE8F0EC),
    surfaceVariant = Mist.SeaRaised,
    onSurfaceVariant = Mist.SeaMute,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Mist.SeaCard,
    surfaceContainerLow = Color(0xFF0B1110),
    surfaceContainer = Mist.SeaMist,
    surfaceContainerHigh = Color(0xFF22302D),
    surfaceContainerHighest = Color(0xFF2B3C38),
    outline = Color(0xFF5D726B),
    outlineVariant = Mist.SeaHairline,
    error = Color(0xFFF07575),
    onError = Color(0xFF3D0C0C),
    errorContainer = Color(0xFF421A1A),
    onErrorContainer = Color(0xFFFFD6D6),
    inverseSurface = Color(0xFFE8F0EC),
    inverseOnSurface = Mist.Ink,
)

private val HangxianType = Typography(
    headlineLarge = TextStyle(fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
    titleLarge = TextStyle(fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp, fontFeatureSettings = "tnum"),
)

private val HangxianShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(18.dp),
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
            val window = (view.context as? Activity)?.window ?: return@SideEffect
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
