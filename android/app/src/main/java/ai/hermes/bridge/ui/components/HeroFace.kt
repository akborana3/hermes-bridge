package ai.hermes.bridge.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.theme.HermesColor
import ai.hermes.bridge.ui.theme.ShapeOutline

/**
 * INTEGRATION NOTE — read before wiring
 * --------------------------------------
 * `CharacterFace` + `AuraOrbView` in ui_reference/ are a full procedural rig:
 * spring-physics shape morphing, blink/gaze, 5 badge states, tap reactions
 * (boop/annoyed/dizzy) — ~1,500 lines of Canvas + Choreographer. That is a
 * genuine animation *engine*, not a themeable UI component, and re-building it
 * in Compose is a separate project from a UI-kit redesign.
 *
 * Two honest options for the integrator:
 *  (a) Keep the exact existing CharacterFace/AuraOrbView Views and drop them
 *      into these new Compose screens with `AndroidView(factory = { CharacterFace(it) })`
 *      — zero visual regression, full animation fidelity kept.
 *  (b) Use this lightweight HeroFace below for now — same brand shape/colour
 *      identity (built on the *same* ShapeOutline math as the chip row, so a
 *      "drop"-shaped orange bot looks identical here and in the chat list),
 *      with a simple idle breathing loop, but WITHOUT blink/gaze/reactions.
 *
 * Nothing here invents new shape geometry or new states — it only decides how
 * much of the existing rig to re-render for a first pass.
 */
@Composable
fun HeroFace(
    shape: String,
    color: Color,
    state: String, // idle | listening | thinking | speaking | processing | error
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "hero-breathing")
    val breathe by transition.animateFloat(
        initialValue = 0.98f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(2800), repeatMode = RepeatMode.Reverse),
        label = "breathe",
    )
    val pulse by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200), repeatMode = RepeatMode.Reverse),
        label = "pulse",
    )
    val ringAlpha = when (state) {
        "listening" -> pulse
        "thinking" -> 0.6f
        "error" -> 1f
        else -> 0f
    }
    val ringColor = when (state) {
        "error" -> HermesColor.error
        "thinking" -> HermesColor.thinking
        else -> color
    }

    Box(modifier = modifier.size(size)) {
        Canvas(Modifier.size(size)) {
            val scaleFactor = if (state == "idle") breathe else 1f
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val r = this.size.minDimension / 100f * scaleFactor

            // Outer aura ring for active states.
            if (ringAlpha > 0f) {
                drawCircle(
                    brush = Brush.radialGradient(listOf(ringColor.copy(alpha = ringAlpha * 0.35f), Color.Transparent)),
                    radius = this.size.minDimension * 0.62f,
                    center = Offset(cx, cy),
                )
            }

            val path = ShapeOutline.path(shape, cx, cy, r)
            drawPath(path, brush = Brush.radialGradient(listOf(color, color.copy(alpha = 0.82f))))
            drawPath(path, color = Color.White.copy(alpha = 0.06f), style = Stroke(width = 1.5f))

            // Two dot eyes (static — the real blink/gaze lives in CharacterFace).
            val eyeY = cy - this.size.minDimension * 0.045f
            val eyeDx = this.size.minDimension * 0.11f
            val eyeR = this.size.minDimension * 0.04f
            drawCircle(HermesColor.bg, eyeR, Offset(cx - eyeDx, eyeY))
            drawCircle(HermesColor.bg, eyeR, Offset(cx + eyeDx, eyeY))
        }
    }
}
