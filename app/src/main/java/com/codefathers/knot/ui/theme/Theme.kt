package com.codefathers.knot.ui.theme

import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codefathers.knot.R

/**
 * Brand colours. Knot never takes its colours from the wallpaper: kalava red, saffron and ink look the
 * same on every phone, so a knot reads the same on the M35, the iQOO 16 and in a screen recording.
 */
object KnotColors {
    val Red = Color(0xFFC81E2C)
    val RedDark = Color(0xFFF2676E)
    val Saffron = Color(0xFFF2A51A)
    val Ink = Color(0xFF1C1814)

    /** Green for untied knots, readable on both themes. */
    val Untied: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.tertiary
}

// Paper: warm off-white like a ledger page, ink text, hairline borders.
private val PaperLight = lightColorScheme(
    primary = Color(0xFFC81E2C), onPrimary = Color.White,
    primaryContainer = Color(0xFFFCE4E2), onPrimaryContainer = Color(0xFF6B0D15),
    inversePrimary = Color(0xFFFF8A8F),
    secondary = Color(0xFF8F5400), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFDEBC6), onSecondaryContainer = Color(0xFF4F3200),
    tertiary = Color(0xFF1E7A46), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDDF1E4), onTertiaryContainer = Color(0xFF0B3A1F),
    background = Color(0xFFF7F4EF), onBackground = Color(0xFF1C1814),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF1C1814),
    surfaceVariant = Color(0xFFF0EBE4), onSurfaceVariant = Color(0xFF655D55),
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFF2A2520), inverseOnSurface = Color(0xFFF5F0EA),
    error = Color(0xFFB42318), onError = Color.White,
    errorContainer = Color(0xFFFDE7E4), onErrorContainer = Color(0xFF5F0F0B),
    outline = Color(0xFFD6CEC3), outlineVariant = Color(0xFFE8E2D8),
    scrim = Color.Black,
    surfaceBright = Color(0xFFFFFFFF), surfaceDim = Color(0xFFE7E1D8),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFBF9F6),
    surfaceContainer = Color(0xFFF3EFE9), surfaceContainerHigh = Color(0xFFEDE8E1),
    surfaceContainerHighest = Color(0xFFE6E0D7),
)

private val PaperDark = darkColorScheme(
    primary = Color(0xFFF2676E), onPrimary = Color(0xFF2B0306),
    primaryContainer = Color(0xFF5A1419), onPrimaryContainer = Color(0xFFFFD9D7),
    inversePrimary = Color(0xFFC81E2C),
    secondary = Color(0xFFF2A51A), onSecondary = Color(0xFF2A1A00),
    secondaryContainer = Color(0xFF4A3410), onSecondaryContainer = Color(0xFFFFE2AE),
    tertiary = Color(0xFF6FD39A), onTertiary = Color(0xFF00391C),
    tertiaryContainer = Color(0xFF183D27), onTertiaryContainer = Color(0xFFC8F2D5),
    background = Color(0xFF12100E), onBackground = Color(0xFFF4EFE8),
    surface = Color(0xFF1C1915), onSurface = Color(0xFFF4EFE8),
    surfaceVariant = Color(0xFF29241F), onSurfaceVariant = Color(0xFFB4ABA0),
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFFF4EFE8), inverseOnSurface = Color(0xFF1C1814),
    error = Color(0xFFFFB4AB), onError = Color(0xFF5F0F0B),
    errorContainer = Color(0xFF4E1712), onErrorContainer = Color(0xFFFFDAD5),
    outline = Color(0xFF4A433B), outlineVariant = Color(0xFF38322C),
    scrim = Color.Black,
    surfaceBright = Color(0xFF3A342E), surfaceDim = Color(0xFF12100E),
    surfaceContainerLowest = Color(0xFF0D0B0A), surfaceContainerLow = Color(0xFF181512),
    surfaceContainer = Color(0xFF1F1B18), surfaceContainerHigh = Color(0xFF29241F),
    surfaceContainerHighest = Color(0xFF332D27),
)

// Ink: cool greys, tonal cards, a dark summary banner. The alternative direction, kept for comparison.
private val InkLight = PaperLight.copy(
    background = Color(0xFFF1F2F4), onBackground = Color(0xFF15171B),
    surface = Color.White, onSurface = Color(0xFF15171B),
    surfaceVariant = Color(0xFFE7E9ED), onSurfaceVariant = Color(0xFF575D67),
    outline = Color(0xFFD3D6DC), outlineVariant = Color(0xFFE3E5E9),
    surfaceContainerLow = Color(0xFFF7F8F9), surfaceContainer = Color(0xFFEDEFF2),
    surfaceContainerHigh = Color(0xFFE7E9ED), surfaceContainerHighest = Color(0xFFDFE2E7),
    inverseSurface = Color(0xFF15171B), inverseOnSurface = Color(0xFFF1F2F4),
)
private val InkDark = PaperDark.copy(
    background = Color(0xFF0E0F12), onBackground = Color(0xFFF0F1F3),
    surface = Color(0xFF1A1B1F), onSurface = Color(0xFFF0F1F3),
    surfaceVariant = Color(0xFF25272C), onSurfaceVariant = Color(0xFFA7ABB4),
    outline = Color(0xFF3D4047), outlineVariant = Color(0xFF2E3036),
    surfaceContainerLow = Color(0xFF16171A), surfaceContainer = Color(0xFF1D1F23),
    surfaceContainerHigh = Color(0xFF25272C), surfaceContainerHighest = Color(0xFF2E3036),
    inverseSurface = Color(0xFF23252A), inverseOnSurface = Color(0xFFF0F1F3),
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

// Body line heights are 1.45-1.5x so Tamil, Devanagari and Malayalam (taller than Latin) never collide.
private val KnotType = Typography(
    displayLarge = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(800), fontSize = 56.sp, lineHeight = 58.sp, letterSpacing = (-1.5).sp),
    displaySmall = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(700), fontSize = 36.sp, lineHeight = 42.sp, letterSpacing = (-0.8).sp, fontFeatureSettings = "tnum"),
    headlineLarge = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(700), fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.6).sp),
    headlineMedium = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(700), fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.4).sp),
    headlineSmall = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(700), fontSize = 22.sp, lineHeight = 30.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(650), fontSize = 19.sp, lineHeight = 26.sp, letterSpacing = (-0.1).sp),
    titleMedium = TextStyle(fontFamily = Instrument, fontWeight = FontWeight(600), fontSize = 16.sp, lineHeight = 23.sp),
    titleSmall = TextStyle(fontFamily = Instrument, fontWeight = FontWeight(600), fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = Instrument, fontWeight = FontWeight(400), fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Instrument, fontWeight = FontWeight(400), fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = Instrument, fontWeight = FontWeight(400), fontSize = 13.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontFamily = Instrument, fontWeight = FontWeight(600), fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Instrument, fontWeight = FontWeight(600), fontSize = 13.sp, lineHeight = 18.sp),
    labelSmall = TextStyle(fontFamily = Instrument, fontWeight = FontWeight(600), fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.2.sp),
)

/** Money and counts: tabular figures so ₹1,249 and ₹300 line up in the ledger. */
val AmountStyle = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(700), fontSize = 17.sp, lineHeight = 22.sp, fontFeatureSettings = "tnum")

/**
 * Radii by role, not one radius for everything:
 * tag 8 (type tags, small badges), field 12 (chips, inputs, list rows), card 16 (cards, buttons), sheet 28 (bottom sheets).
 */
object Radii {
    val tag = RoundedCornerShape(8.dp)
    val field = RoundedCornerShape(12.dp)
    val card = RoundedCornerShape(16.dp)
    val button = RoundedCornerShape(16.dp)
    val sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
}

/** 4 dp grid. */
object Space {
    val xs: Dp = 4.dp
    val s: Dp = 8.dp
    val m: Dp = 12.dp
    val l: Dp = 16.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp
    /** screen edge */
    val edge: Dp = 20.dp
}

/**
 * Motion tokens. Enter slower than exit; emphasised easing for things the user caused (tie, untie),
 * standard easing for the rest. Compose already scales durations by the system animator scale, and
 * [Motion.reduced] lets decorative pauses (the tie moment) skip when animations are off.
 */
object Motion {
    const val fast = 150
    const val base = 240
    const val slow = 420
    val standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val emphasizedIn = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val emphasizedOut = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    fun reduced(context: android.content.Context): Boolean =
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}

/** Haptics: tie and untie confirm, destructive rejects. Silent when the phone has touch feedback off. */
object Haptics {
    fun tie(view: View) {
        view.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
    }

    fun untie(view: View) {
        view.performHapticFeedback(if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.TOGGLE_OFF else HapticFeedbackConstants.CONTEXT_CLICK)
        view.postDelayed({ tie(view) }, 90)
    }

    fun destructive(view: View) {
        view.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS)
    }

    fun tick(view: View) {
        view.performHapticFeedback(if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK)
    }
}

/** The two visual directions. Paper is the shipped one; Ink stays reachable for the comparison shots. */
enum class LookStyle { Paper, Ink }

@Immutable
data class KnotLook(
    val direction: LookStyle,
    /** the main action: brand red with white text in both themes (contrast >= 4.5:1) */
    val cta: Color,
    val onCta: Color,
    /** a promise still open */
    val thread: Color,
    /** due soon */
    val soon: Color,
    /** hairline around cards (Paper) */
    val hairline: Color,
    /** cards sit on hairlines (Paper) or tonal fills (Ink) */
    val outlinedCards: Boolean,
    /** ledger rows grouped in one surface with dividers (Paper) or one card each (Ink) */
    val groupedRows: Boolean,
    /** dark summary banner on the ledger (Ink) */
    val banner: Boolean,
    val dark: Boolean,
)

val LocalKnotLook = staticCompositionLocalOf {
    KnotLook(LookStyle.Paper, KnotColors.Red, Color.White, KnotColors.Red, Color(0xFF8F5400), Color(0xFFE8E2D8), true, true, false, false)
}

object Brand {
    val look: KnotLook
        @Composable @ReadOnlyComposable get() = LocalKnotLook.current
}

object LookPref {
    private const val KEY = "ux_direction"
    fun get(context: android.content.Context): LookStyle =
        if (context.getSharedPreferences("ux", 0).getString(KEY, null) == "ink") LookStyle.Ink else LookStyle.Paper

    fun set(context: android.content.Context, d: LookStyle) {
        context.getSharedPreferences("ux", 0).edit().putString(KEY, if (d == LookStyle.Ink) "ink" else "paper").apply()
    }
}

private fun lookFor(direction: LookStyle, dark: Boolean, scheme: ColorScheme) = KnotLook(
    direction = direction,
    cta = if (dark) Color(0xFFC42734) else KnotColors.Red,
    onCta = Color.White,
    thread = scheme.primary,
    soon = scheme.secondary,
    hairline = scheme.outlineVariant,
    outlinedCards = direction == LookStyle.Paper,
    groupedRows = direction == LookStyle.Paper,
    banner = direction == LookStyle.Ink,
    dark = dark,
)

private val KnotShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun KnotTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    // elder mode: every Knot screen gets bigger text, whatever the phone's own font size is
    val elder = com.codefathers.knot.ui.elder.Elder.state(context).value
    val density = LocalDensity.current
    val scaled = if (elder.on) Density(density.density, (density.fontScale * elder.scale).coerceAtMost(maxOf(density.fontScale, 1.8f))) else density
    val direction = LookPref.get(context)
    val scheme = when (direction) {
        LookStyle.Paper -> if (dark) PaperDark else PaperLight
        LookStyle.Ink -> if (dark) InkDark else InkLight
    }
    CompositionLocalProvider(LocalDensity provides scaled, LocalKnotLook provides lookFor(direction, dark, scheme)) {
        MaterialTheme(colorScheme = scheme, typography = KnotType, shapes = KnotShapes, content = content)
    }
}
