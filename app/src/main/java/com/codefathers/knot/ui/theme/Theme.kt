package com.codefathers.knot.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.codefathers.knot.R

object KnotColors {
    val Red = Color(0xFFC81E2C)
    val RedDark = Color(0xFFE5484D)
    val Saffron = Color(0xFFF2A51A)
    val Ink = Color(0xFF16171B)
    val Muted = Color(0xFF6B7280)
    val Paper = Color(0xFFF3F4F6)
    val Card = Color(0xFFFFFFFF)
    val Night = Color(0xFF101114)
    val NightCard = Color(0xFF1B1C21)
    val Untied = Color(0xFF1F8A4C)
}

private val LightScheme = lightColorScheme(
    primary = KnotColors.Red,
    onPrimary = Color.White,
    secondary = KnotColors.Saffron,
    onSecondary = KnotColors.Ink,
    background = KnotColors.Paper,
    onBackground = KnotColors.Ink,
    surface = KnotColors.Card,
    onSurface = KnotColors.Ink,
    surfaceVariant = Color(0xFFEDEEF1),
    onSurfaceVariant = KnotColors.Muted,
    outline = Color(0xFFD9DBE0),
)

private val DarkScheme = darkColorScheme(
    primary = KnotColors.RedDark,
    onPrimary = Color.White,
    secondary = KnotColors.Saffron,
    onSecondary = KnotColors.Ink,
    background = KnotColors.Night,
    onBackground = Color(0xFFF2F2F4),
    surface = KnotColors.NightCard,
    onSurface = Color(0xFFF2F2F4),
    surfaceVariant = Color(0xFF26272D),
    onSurfaceVariant = Color(0xFF9CA0AA),
    outline = Color(0xFF33353C),
)

// both fonts are variable fonts, so one file covers every weight
private fun bricolage(weight: Int) = Font(
    R.font.bricolage_grotesque,
    FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

private fun instrument(weight: Int) = Font(
    R.font.instrument_sans,
    FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val Bricolage = FontFamily(bricolage(500), bricolage(600), bricolage(700), bricolage(800))
val Instrument = FontFamily(instrument(400), instrument(500), instrument(600), instrument(700))

private val KnotType = Typography(
    displayLarge = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(800), fontSize = 56.sp, lineHeight = 58.sp, letterSpacing = (-1.5).sp),
    headlineLarge = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(700), fontSize = 32.sp, lineHeight = 36.sp, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(700), fontSize = 24.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(700), fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = Instrument, fontWeight = FontWeight(600), fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = Instrument, fontWeight = FontWeight(400), fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Instrument, fontWeight = FontWeight(400), fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = Instrument, fontWeight = FontWeight(400), fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = Instrument, fontWeight = FontWeight(600), fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Instrument, fontWeight = FontWeight(600), fontSize = 12.sp, lineHeight = 16.sp),
)

@Composable
fun KnotTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    // elder mode: every Knot screen gets bigger text, whatever the phone's own font size is
    val elder = com.codefathers.knot.ui.elder.Elder.state(androidx.compose.ui.platform.LocalContext.current).value
    val density = androidx.compose.ui.platform.LocalDensity.current
    val scaled = if (elder.on) androidx.compose.ui.unit.Density(density.density, (density.fontScale * elder.scale).coerceAtMost(maxOf(density.fontScale, 1.8f))) else density
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides scaled) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = KnotType,
            content = content,
        )
    }
}
