package com.akashdehariya.meshlink.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgObsidian = Color(0xFF080D0F)
val BgSurface = Color(0xFF0D1F21)
val BgCard = Color(0xFF102427)
val BorderHairline = Color(0x2A94B8B4)
val TextPrimary = Color(0xFFEEF7F5)
val TextMuted = Color(0xFF8AA8A4)
val Emerald = Color(0xFF10B981)
val EmeraldDim = Color(0x2410B981)
val Cyan = Color(0xFF2DD4BF)
val Amber = Color(0xFFF59E0B)
val Danger = Color(0xFFE11D48)

private val MeshColorScheme = darkColorScheme(
    primary = Emerald,
    onPrimary = Color(0xFF031710),
    secondary = Cyan,
    onSecondary = Color(0xFF031516),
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
