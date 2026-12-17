package ai.hermes.bridge.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import ai.hermes.bridge.ui.theme.HermesColor as H

val HermesShapes = Shapes(
    extraSmall=RoundedCornerShape(12.dp),
    small=RoundedCornerShape(17.dp),
    medium=RoundedCornerShape(21.dp),
    large=RoundedCornerShape(26.dp),
    extraLarge=RoundedCornerShape(32.dp)
)

@Composable
fun HermesTheme(content:@Composable ()->Unit) {
    val dark=H.night
    val bg=H.bg
    val colors=remember(dark,bg) {
        val base=if(dark) darkColorScheme() else lightColorScheme()
        base.copy(primary=H.accent,onPrimary=bg,secondary=H.warm,onSecondary=bg,
            primaryContainer=H.raised,onPrimaryContainer=H.ink,
            secondaryContainer=H.raised,onSecondaryContainer=H.ink,
            tertiary=H.lime,onTertiary=bg,background=bg,onBackground=H.ink,
            surface=H.surface,onSurface=H.ink,surfaceVariant=H.stepBg,onSurfaceVariant=H.mute,
            surfaceContainer=H.surfaceContainer,surfaceContainerHigh=H.surfaceContainer,
            surfaceContainerHighest=H.raised,surfaceContainerLow=H.surface,
            surfaceTint=H.accent,outline=H.mute.copy(alpha=.64f),outlineVariant=H.line2,error=H.error)
    }
    val view=LocalView.current
    if(!view.isInEditMode) DisposableEffect(dark,bg,view) {
        (view.context as? Activity)?.window?.let { w ->
            w.statusBarColor=bg.toArgb()
            w.navigationBarColor=bg.toArgb()
            WindowCompat.getInsetsController(w,view).apply {
                isAppearanceLightStatusBars=!dark
                isAppearanceLightNavigationBars=!dark
            }
        }
        onDispose {}
    }
    MaterialTheme(colorScheme=colors,typography=HermesTypography,shapes=HermesShapes,content=content)
}
