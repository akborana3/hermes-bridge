package ai.hermes.bridge.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp

/**
 * INTEGRATION NOTE
 * ----------------
 * The kit shipped the two faces as .woff2 (web format), which the old View code
 * loaded with `Typeface.createFromAsset(ctx.assets, "fonts/inter.woff2")` inside
 * a try/catch that silently falls back to system sans-serif — i.e. on most
 * devices the custom type was probably never actually rendering.
 *
 * This upgrade converts both faces to .ttf (keeps the exact same font data,
 * just re-containerized) so they work as real Compose/Android font resources:
 *   res/font/hermes_inter.ttf
 *   res/font/hermes_jetbrains_mono.ttf
 * Drop those two files in `app/src/main/res/font/` and this file just works —
 * no asset-loading, no try/catch fallback needed.
 */
private val Inter = FontFamily(Font(ai.hermes.bridge.R.font.hermes_inter, FontWeight.Normal))
private val InterMedium = FontFamily(Font(ai.hermes.bridge.R.font.hermes_inter, FontWeight.Medium))
private val InterBold = FontFamily(Font(ai.hermes.bridge.R.font.hermes_inter, FontWeight.Bold))
private val JetBrainsMono = FontFamily(Font(ai.hermes.bridge.R.font.hermes_jetbrains_mono, FontWeight.Normal))

/** Scale from DESIGN_SYSTEM.md: display 28/34 · title 22/28 · body 15/22 · label 13/18 · caption 11.5/16 · mono-kicker 10.5/.16em */
object HermesType {
    val display = TextStyle(fontFamily = InterBold, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp)
    val title = TextStyle(fontFamily = InterBold, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp)
    val body = TextStyle(fontFamily = Inter, fontSize = 15.sp, lineHeight = 22.sp)
    val bodyMedium = TextStyle(fontFamily = InterMedium, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 22.sp)
    val label = TextStyle(fontFamily = InterMedium, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp)
    val caption = TextStyle(fontFamily = Inter, fontSize = 11.5.sp, lineHeight = 16.sp)
    val monoKicker = TextStyle(
        fontFamily = JetBrainsMono, fontSize = 10.5.sp, lineHeight = 14.sp,
        letterSpacing = 1.68.sp, textAlign = TextAlign.Start, // ~0.16em at 10.5sp
    )
    val mono = TextStyle(fontFamily = JetBrainsMono, fontSize = 13.sp, lineHeight = 19.sp)
}

val HermesTypography = Typography(
    displayLarge = HermesType.display,
    titleLarge = HermesType.title,
    bodyLarge = HermesType.body,
    bodyMedium = HermesType.bodyMedium,
    labelLarge = HermesType.label,
    labelSmall = HermesType.caption,
)
