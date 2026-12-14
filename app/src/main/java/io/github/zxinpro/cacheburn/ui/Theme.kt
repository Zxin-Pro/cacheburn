package io.github.zxinpro.cacheburn.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// ---- palette ---------------------------------------------------------------
val Bg0 = Color(0xFF05090D)
val Bg1 = Color(0xFF0A131B)
val PanelBg = Color(0xFF0D1821)
val PanelHi = Color(0xFF122230)
val LineCol = Color(0xFF1B2C3B)
val Mint = Color(0xFF3CF2C8)
val Cyan = Color(0xFF39C6F2)
val Amber = Color(0xFFFFB454)
val Rose = Color(0xFFFF5D73)
val Violet = Color(0xFF9B7BFF)
val TextHi = Color(0xFFE8F3F7)
val TextMid = Color(0xFF8FA5B5)
val TextLow = Color(0xFF56697A)

private val CacheBurnColors = darkColorScheme(
    primary = Mint,
    onPrimary = Color(0xFF00201A),
    primaryContainer = Color(0xFF0D3B33),
    onPrimaryContainer = Color(0xFFB4FFEA),
    secondary = Amber,
    onSecondary = Color(0xFF2A1800),
    secondaryContainer = Color(0xFF3A2A12),
    onSecondaryContainer = Color(0xFFFFDDB0),
    tertiary = Violet,
    onTertiary = Color(0xFF1A0E3D),
    background = Bg0,
    onBackground = TextHi,
    surface = PanelBg,
    onSurface = TextHi,
    surfaceVariant = PanelHi,
    onSurfaceVariant = TextMid,
    outline = LineCol,
    outlineVariant = Color(0xFF162633),
    error = Rose,
    onError = Color(0xFF2B0007),
    surfaceContainer = PanelBg,
    surfaceContainerLow = Bg1,
    surfaceContainerLowest = Bg0,
    surfaceContainerHigh = PanelHi,
    surfaceContainerHighest = PanelHi,
)

@Composable
fun CacheBurnTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CacheBurnColors,
        content = content,
    )
}
