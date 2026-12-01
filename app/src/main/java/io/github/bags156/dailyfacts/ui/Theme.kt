package io.github.bags156.dailyfacts.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** A Nutrition Facts panel: white paper, black ink, heavy rules; tomato for calories, blue for water. */
data class Ink(
    val bg: Color,
    val ink: Color,
    val mute: Color,
    val soft: Color,
    val edge: Color,
    val cal: Color,
    val h2o: Color,
    /** Breakfast, lunch, dinner, snacks: sunrise yellow, midday aqua, sunset orange, night violet. Checked for color-blind separation on each surface. */
    val meals: List<Color>,
)

val LightInk = Ink(
    bg = Color(0xFFFFFFFF),
    ink = Color(0xFF111111),
    mute = Color(0xFF5A5A5A),
    soft = Color(0xFFF2F0EB),
    edge = Color(0xFFD9D6CF),
    cal = Color(0xFFD9381E),
    h2o = Color(0xFF1769C9),
    meals = listOf(Color(0xFFF2A600), Color(0xFF00B894), Color(0xFFF47230), Color(0xFF6A4CE2)),
)

val DarkInk = Ink(
    bg = Color(0xFF121315),
    ink = Color(0xFFF1F0EC),
    mute = Color(0xFFA5A49F),
    soft = Color(0xFF1E2023),
    edge = Color(0xFF34373C),
    cal = Color(0xFFFF6B4F),
    h2o = Color(0xFF5AA8FF),
    meals = listOf(Color(0xFFD28E05), Color(0xFF00A888), Color(0xFFE76624), Color(0xFF9887EF)),
)

val LocalInk = staticCompositionLocalOf { LightInk }

@Composable
fun DailyTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val c = if (dark) DarkInk else LightInk
    val scheme = if (dark) {
        darkColorScheme(
            primary = c.ink, onPrimary = c.bg, secondary = c.h2o, onSecondary = c.bg,
            background = c.bg, onBackground = c.ink, surface = c.bg, onSurface = c.ink,
            surfaceVariant = c.soft, onSurfaceVariant = c.mute, surfaceContainer = c.soft,
            outline = c.ink, outlineVariant = c.edge, error = c.cal,
        )
    } else {
        lightColorScheme(
            primary = c.ink, onPrimary = c.bg, secondary = c.h2o, onSecondary = c.bg,
            background = c.bg, onBackground = c.ink, surface = c.bg, onSurface = c.ink,
            surfaceVariant = c.soft, onSurfaceVariant = c.mute, surfaceContainer = c.soft,
            outline = c.ink, outlineVariant = c.edge, error = c.cal,
        )
    }
    CompositionLocalProvider(LocalInk provides c) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
