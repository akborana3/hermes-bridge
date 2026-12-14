package ai.hermes.bridge.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Hermes colour tokens — ported 1:1 from DESIGN_SYSTEM.md / the current `J` object
 * in JauntyUi.kt, so every value here matches what's already shipping. Nothing
 * invented; dark is the existing palette, light is the "target" variant the
 * design doc specified but the app doesn't build yet.
 */
object HermesColor {

    // ---- Dark (current) ----
    val bg = Color(0xFF06070A)
    val bg2 = Color(0xFF0A0C11)
    val surface = Color(0xFF0E1014)
    val surfaceContainer = Color(0xFF141821)
    val raised = Color(0xFF1A1F29)
    val stepBg = Color(0xFF161A21)
    val bubble = Color(0xFF171B22)
    val ink = Color(0xFFEDEEF2)
    val body = Color(0xFFB9BDC8)
    val mute = Color(0xFF8A90A0)
    val dim = Color(0xFF6E7484)
    val line = Color(0x14FFFFFF)
    val line2 = Color(0x26FFFFFF)
    val chip = Color(0x0AFFFFFF)

    // ---- Light (target variant from DESIGN_SYSTEM.md) ----
    val bgLight = Color(0xFFFAF7F4)
    val surfaceLight = Color(0xFFFFFFFF)
    val inkLight = Color(0xFF17130F)
    val bodyLight = Color(0xFF4A4239)
    val muteLight = Color(0xFF736A5F)
    val lineLight = Color(0x1A000000)

    // ---- Brand + semantic (same in both themes) ----
    val accent = Color(0xFFFF5A36)       // vermilion — Hermes' heat
    val accent2 = Color(0xFFFFB020)      // amber edge of the aura
    val warm = Color(0xFFFFB27A)
    val lime = Color(0xFF9DE7B5)
    val success = Color(0xFF5BE04A)      // "done"
    val running = Color(0xFF2EA8FF)      // "working"
    val thinking = Color(0xFF6FA8FF)
    val needs = Color(0xFFFFB020)        // approval / warning
    val error = Color(0xFFFFACA1)
    val presence = Color(0xFF34C759)

    /** The 15-swatch maker palette used by the bot-profile colour grid. */
    val makerPalette = listOf(
        Color(0xFFFF5A36), Color(0xFFFF9F1C), Color(0xFFFFD60A), Color(0xFFD7F781),
        Color(0xFF5BE04A), Color(0xFF2FBF63), Color(0xFF32D8C4), Color(0xFF2EA8FF),
        Color(0xFF2F7BFF), Color(0xFF6FA8FF), Color(0xFF9B7BFF), Color(0xFFD96BFF),
        Color(0xFFFF6FB5), Color(0xFFF4F4F6), Color(0xFF8A8A93),
    )

    val accentGradient = listOf(accent, accent2)
}
