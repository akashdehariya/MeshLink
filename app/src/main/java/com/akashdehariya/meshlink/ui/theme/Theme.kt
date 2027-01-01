package com.akashdehariya.meshlink.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgObsidian = Color(0xFF060B12)
val BgSurface = Color(0xFF0D1624)
val BgCard = Color(0xFF101C2E)
val BorderHairline = Color(0x2694A3B8)
val TextPrimary = Color(0xFFEEF4FF)
val TextMuted = Color(0xFF8EA0B8)
val Emerald = Color(0xFF00E5A0)
val EmeraldDim = Color(0x2400E5A0)
val Cyan = Color(0xFF38BDF8)
val Amber = Color(0xFFF59E0B)
val Danger = Color(0xFFFF4D6D)

private val MeshColorScheme = darkColorScheme(
    primary = Emerald,
    onPrimary = Color(0xFF04130F),
    secondary = Cyan,
    onSecondary = Color(0xFF04111C),
    tertiary = Amber,
    background = BgObsidian,
    onBackground = TextPrimary,
    surface = BgSurface,
    onSurface = TextPrimary,
    surfaceVariant = BgCard,
    onSurfaceVariant = TextMuted,
    error = Danger,
    outline = BorderHairline
)

fun parseHexColor(hex: String, fallback: Color = Emerald): Color = try {
    Color(android.graphics.Color.parseColor(hex))
} catch (_: Exception) {
    fallback
}

@Composable
fun MeshLinkTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MeshColorScheme,
        content = content
    )
}
