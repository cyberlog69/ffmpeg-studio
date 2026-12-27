package com.praveen.ffmpegstudio.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.praveen.ffmpegstudio.core.AppController
import com.praveen.ffmpegstudio.core.ThemeMode

@Composable
expect fun platformDynamicColorScheme(dark: Boolean): ColorScheme?

/** Colors for the dark ink command, log and code blocks. Hard-coded rather than tonal so contrast stays predictable in both themes. */
data class CodeColors(
    val container: Color,
    val content: Color,
    val muted: Color,
    val accent: Color,
    val border: Color,
)

val LocalCodeColors = staticCompositionLocalOf {
    CodeColors(
        container = Color(0xFF2A2019),
        content = Color(0xFFF7EBDD),
        muted = Color(0xFFD8C5B3),
        accent = Color(0xFFFFB688),
        border = Color(0xFF4A3D35),
    )
}

val LightCodeColors = CodeColors(
    container = Color(0xFF2A2019),
    content = Color(0xFFF7EBDD),
    muted = Color(0xFFD8C5B3),
    accent = Color(0xFFFFB688),
    border = Color(0xFF4A3D35),
)

val DarkCodeColors = CodeColors(
    container = Color(0xFF120C08),
    content = Color(0xFFF2E4D7),
    muted = Color(0xFFC9B7A6),
    accent = Color(0xFFFFB688),
    border = Color(0xFF3E322B),
)

/** Monospace face for commands, logs and technical paths only. */
val StudioMono = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Normal,
    fontSize = 12.5.sp,
    lineHeight = 19.sp,
    letterSpacing = 0.sp,
)

private val Serif = FontFamily.Serif
private val Sans = FontFamily.SansSerif

val StudioTypography = Typography(
    displaySmall = TextStyle(fontFamily = Serif, fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 42.sp, letterSpacing = (-0.4).sp),
    headlineMedium = TextStyle(fontFamily = Serif, fontWeight = FontWeight.Bold, fontSize = 27.sp, lineHeight = 33.sp, letterSpacing = (-0.2).sp),
    headlineSmall = TextStyle(fontFamily = Serif, fontWeight = FontWeight.Bold, fontSize = 23.sp, lineHeight = 29.sp),
    titleLarge = TextStyle(fontFamily = Serif, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 25.sp),
    titleMedium = TextStyle(fontFamily = Serif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 12.5.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 11.5.sp, lineHeight = 15.sp),
)

val StudioShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
)

val StudioLightColors = lightColorScheme(
    primary = Color(0xFF8A4B1E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDCC4),
    onPrimaryContainer = Color(0xFF3B1A05),
    inversePrimary = Color(0xFFFFB688),
    secondary = Color(0xFF6B5748),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF3DED0),
    onSecondaryContainer = Color(0xFF2A1B10),
    tertiary = Color(0xFF3F5F4B),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC2E8CC),
    onTertiaryContainer = Color(0xFF0B2A17),
    background = Color(0xFFFBF5EA),
    onBackground = Color(0xFF251A12),
    surface = Color(0xFFFBF5EA),
    onSurface = Color(0xFF251A12),
    surfaceVariant = Color(0xFFEFE4D6),
    onSurfaceVariant = Color(0xFF4D443C),
    surfaceTint = Color(0xFF8A4B1E),
    inverseSurface = Color(0xFF382E27),
    inverseOnSurface = Color(0xFFFBEFE4),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    outline = Color(0xFF857567),
    outlineVariant = Color(0xFFD8C8B9),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFFF8F2),
    surfaceDim = Color(0xFFE0D5C7),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F0E5),
    surfaceContainer = Color(0xFFF2E9DD),
    surfaceContainerHigh = Color(0xFFECE2D5),
    surfaceContainerHighest = Color(0xFFE6DBCE),
)

val StudioDarkColors = darkColorScheme(
    primary = Color(0xFFFFB688),
    onPrimary = Color(0xFF4E2608),
    primaryContainer = Color(0xFF6E3A15),
    onPrimaryContainer = Color(0xFFFFDCC4),
    inversePrimary = Color(0xFF8A4B1E),
    secondary = Color(0xFFDCC3B1),
    onSecondary = Color(0xFF3E2D21),
    secondaryContainer = Color(0xFF574434),
    onSecondaryContainer = Color(0xFFF8E2D2),
    tertiary = Color(0xFFA7CCB1),
    onTertiary = Color(0xFF123524),
    tertiaryContainer = Color(0xFF2A4C3A),
    onTertiaryContainer = Color(0xFFC3E9CE),
    background = Color(0xFF1B130E),
    onBackground = Color(0xFFEFE0D3),
    surface = Color(0xFF1B130E),
    onSurface = Color(0xFFEFE0D3),
    surfaceVariant = Color(0xFF3E322B),
    onSurfaceVariant = Color(0xFFD1C3B7),
    surfaceTint = Color(0xFFFFB688),
    inverseSurface = Color(0xFFEFE0D3),
    inverseOnSurface = Color(0xFF382E27),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF9A8B7E),
    outlineVariant = Color(0xFF4A3D35),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF3A2F28),
    surfaceDim = Color(0xFF1B130E),
    surfaceContainerLowest = Color(0xFF150E0A),
    surfaceContainerLow = Color(0xFF241B15),
    surfaceContainer = Color(0xFF291F19),
    surfaceContainerHigh = Color(0xFF342922),
    surfaceContainerHighest = Color(0xFF3F342C),
)

@Composable
fun StudioTheme(controller: AppController, content: @Composable () -> Unit) {
    val state by controller.state.collectAsState()
    val dark = when (state.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val dynamic = if (state.dynamicColor) platformDynamicColorScheme(dark) else null
    val colors = dynamic ?: if (dark) StudioDarkColors else StudioLightColors
    MaterialTheme(colorScheme = colors, typography = StudioTypography, shapes = StudioShapes) {
        CompositionLocalProvider(LocalCodeColors provides if (dark) DarkCodeColors else LightCodeColors) {
            content()
        }
    }
}
