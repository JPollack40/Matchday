package com.serena.matchday.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import com.serena.matchday.model.Side

object Palette {
    val amber = Color(0xFFFCA311)
    val navy = Color(0xFF14213D)
    val bg = Color(0xFF0B1220)
    val surface = Color(0xFF131C2E)
    val surfaceHigh = Color(0xFF1B2640)
    val text = Color(0xFFF2F4F8)
    val muted = Color(0xFFA6B0C3)
    val covered = Color(0xFF3DDC84)
    val maybe = Color(0xFFFCC24B)
    val notCovered = Color(0xFFFF7A6B)
}

private val scheme = darkColorScheme(
    primary = Palette.amber,
    onPrimary = Palette.navy,
    primaryContainer = Color(0xFF3A2E10),
    onPrimaryContainer = Palette.amber,
    secondary = Color(0xFF8FB3FF),
    onSecondary = Palette.navy,
    secondaryContainer = Palette.surfaceHigh,
    onSecondaryContainer = Palette.text,
    background = Palette.bg,
    onBackground = Palette.text,
    surface = Palette.bg,
    onSurface = Palette.text,
    surfaceVariant = Palette.surface,
    onSurfaceVariant = Palette.muted,
    surfaceContainerLowest = Palette.bg,
    surfaceContainerLow = Palette.surface,
    surfaceContainer = Palette.surface,
    surfaceContainerHigh = Palette.surfaceHigh,
    surfaceContainerHighest = Color(0xFF243150),
    outline = Color(0xFF3A4661),
    outlineVariant = Color(0xFF263049),
)

@Composable
fun MatchdayTheme(content: @Composable () -> Unit) {
    val base = Typography()
    val type = base.copy(
        headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Black),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Black),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.Bold),
        titleSmall = base.titleSmall.copy(fontWeight = FontWeight.Bold),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Bold),
    )
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}

fun parseHex(hex: String?): Color? = hex?.trim()?.removePrefix("#")?.takeIf { it.length == 6 }?.toLongOrNull(16)
    ?.let { Color(0xFF000000 or it) }

/**
 * A team color that shows up on the dark background. Team colors are only ever used for stripes and
 * logo backdrops, never behind text, so text contrast doesn't depend on them.
 */
fun teamAccent(side: Side): Color {
    val main = parseHex(side.color)
    val alt = parseHex(side.altColor)
    val candidates = listOfNotNull(main, alt)
    val visible = candidates.firstOrNull { it.luminance() > 0.06f }
    return visible ?: lighten(main ?: Palette.muted)
}

private fun lighten(c: Color): Color = Color(
    red = c.red + (1 - c.red) * 0.45f,
    green = c.green + (1 - c.green) * 0.45f,
    blue = c.blue + (1 - c.blue) * 0.45f,
)
