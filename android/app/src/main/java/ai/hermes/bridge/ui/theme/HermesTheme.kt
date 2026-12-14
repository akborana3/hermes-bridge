package ai.hermes.bridge.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val HermesDarkScheme = darkColorScheme(
    primary = HermesColor.accent,
    onPrimary = HermesColor.bg,
    secondary = HermesColor.accent2,
    background = HermesColor.bg,
    surface = HermesColor.surface,
    surfaceVariant = HermesColor.surfaceContainer,
    onBackground = HermesColor.ink,
    onSurface = HermesColor.ink,
    onSurfaceVariant = HermesColor.mute,
    outline = HermesColor.line2,
    error = HermesColor.error,
)

private val HermesLightScheme = lightColorScheme(
    primary = HermesColor.accent,
    onPrimary = HermesColor.surfaceLight,
    secondary = HermesColor.accent2,
    background = HermesColor.bgLight,
    surface = HermesColor.surfaceLight,
    surfaceVariant = HermesColor.bgLight,
    onBackground = HermesColor.inkLight,
    onSurface = HermesColor.inkLight,
    onSurfaceVariant = HermesColor.muteLight,
    outline = HermesColor.lineLight,
    error = HermesColor.error,
)

/** radius 18–24 for cards, 999 (pill) for buttons/composer, 14–16 for inputs — per DESIGN_SYSTEM.md */
val HermesShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(999.dp),
)

@Composable
fun HermesTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) HermesDarkScheme else HermesLightScheme,
        typography = HermesTypography,
        shapes = HermesShapes,
        content = content,
    )
}
