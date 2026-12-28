@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package io.github.muhammadhanzala103.sadaa.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.muhammadhanzala103.sadaa.R
import io.github.muhammadhanzala103.sadaa.data.AppTheme

private fun family(font: Int, weights: List<FontWeight>, vararg more: FontVariation.Setting) =
    FontFamily(weights.map { Font(font, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight), *more)) })

val Fraunces = family(
    R.font.fraunces, listOf(FontWeight.SemiBold),
    FontVariation.Setting("opsz", 48f), FontVariation.Setting("SOFT", 0f), FontVariation.Setting("WONK", 0f),
)
val Figtree = family(R.font.figtree, listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold))

/** Colours with a fixed meaning: red is only ever recording or too loud. */
@Immutable
data class Signals(val record: Color, val onRecord: Color, val good: Color, val warn: Color, val wave: Color, val waveRest: Color)

private val LightSignals = Signals(Color(0xFFCF3323), Color.White, Color(0xFF23794A), Color(0xFFA86A00), Color(0xFF0B5D66), Color(0xFFB4C4C3))
private val DarkSignals = Signals(Color(0xFFFF5A48), Color(0xFF2A0500), Color(0xFF5CCB8B), Color(0xFFF2B84B), Color(0xFF6FC7CF), Color(0xFF3C4F52))

val LocalSignals = staticCompositionLocalOf { LightSignals }

private val Light = lightColorScheme(
    primary = Color(0xFF0B5D66), onPrimary = Color.White,
    primaryContainer = Color(0xFFCFE6E7), onPrimaryContainer = Color(0xFF06363C),
    secondary = Color(0xFF4A5F61), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDE7E6), onSecondaryContainer = Color(0xFF14201F),
    background = Color(0xFFEDF1F0), onBackground = Color(0xFF14201F),
    surface = Color(0xFFEDF1F0), onSurface = Color(0xFF14201F),
    surfaceVariant = Color(0xFFDDE4E3), onSurfaceVariant = Color(0xFF4C5C5A),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFAFCFB), surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFF7FAF9), surfaceContainerHighest = Color(0xFFE3E9E8),
    outline = Color(0xFF7B8B89), outlineVariant = Color(0xFFCFD8D6),
    error = Color(0xFFB3261E), onError = Color.White,
)

private val Dark = darkColorScheme(
    primary = Color(0xFF6FC7CF), onPrimary = Color(0xFF00343A),
    primaryContainer = Color(0xFF124850), onPrimaryContainer = Color(0xFFC9EEF1),
    secondary = Color(0xFFAEC2C2), onSecondary = Color(0xFF1B2C2D),
    secondaryContainer = Color(0xFF263638), onSecondaryContainer = Color(0xFFE2ECEB),
    background = Color(0xFF0D1314), onBackground = Color(0xFFE6EDEC),
    surface = Color(0xFF0D1314), onSurface = Color(0xFFE6EDEC),
    surfaceVariant = Color(0xFF233032), onSurfaceVariant = Color(0xFFA3B4B2),
    surfaceContainerLowest = Color(0xFF0A0F10), surfaceContainerLow = Color(0xFF131B1C), surfaceContainer = Color(0xFF172021),
    surfaceContainerHigh = Color(0xFF1C2728), surfaceContainerHighest = Color(0xFF263335),
    outline = Color(0xFF738583), outlineVariant = Color(0xFF2C393B),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
)

private fun text(size: Int, line: Int, weight: FontWeight, family: FontFamily = Figtree) =
    TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

private val Letters = Typography(
    displayLarge = text(64, 68, FontWeight.SemiBold).copy(fontFeatureSettings = "tnum"),
    displayMedium = text(48, 52, FontWeight.SemiBold).copy(fontFeatureSettings = "tnum"),
    displaySmall = text(36, 42, FontWeight.SemiBold, Fraunces),
    headlineLarge = text(32, 38, FontWeight.SemiBold, Fraunces),
    headlineMedium = text(27, 33, FontWeight.SemiBold, Fraunces),
    headlineSmall = text(23, 29, FontWeight.SemiBold, Fraunces),
    titleLarge = text(20, 26, FontWeight.Bold),
    titleMedium = text(17, 23, FontWeight.Bold),
    titleSmall = text(15, 20, FontWeight.Bold),
    bodyLarge = text(17, 25, FontWeight.Normal),
    bodyMedium = text(15, 21, FontWeight.Normal),
    bodySmall = text(14, 19, FontWeight.Medium),
    labelLarge = text(16, 21, FontWeight.Bold),
    labelMedium = text(14, 18, FontWeight.SemiBold),
    labelSmall = text(13, 17, FontWeight.SemiBold),
)

@Composable
fun isDark(theme: AppTheme) = when (theme) {
    AppTheme.System -> isSystemInDarkTheme()
    AppTheme.Light -> false
    AppTheme.Dark -> true
}

@Composable
fun SadaaTheme(dark: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSignals provides if (dark) DarkSignals else LightSignals) {
        MaterialTheme(
            colorScheme = if (dark) Dark else Light,
            typography = Letters,
            shapes = Shapes(
                extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(14.dp),
                large = RoundedCornerShape(18.dp), extraLarge = RoundedCornerShape(26.dp),
            ),
            content = content,
        )
    }
}
