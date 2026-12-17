package ai.hermes.bridge.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.theme.HermesColor
import ai.hermes.bridge.ui.theme.HermesType

/**
 * Asymmetric chat bubbles — DESIGN_SYSTEM.md: "speaker side 6dp, far corners 20dp".
 * User bubble sits right (warm accent-tinted glass), assistant sits left (neutral glass).
 */
@Composable
fun UserBubble(text: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Box(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .background(
                    androidx.compose.ui.graphics.Brush.linearGradient(listOf(HermesColor.raised,androidx.compose.ui.graphics.lerp(HermesColor.bg,HermesColor.pigment,.23f))),
                    RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp),
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(text, style = HermesType.body, color = HermesColor.ink)
        }
    }
}

@Composable
fun AssistantBubble(text: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        Box(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .background(
                    HermesColor.bubble,
                    RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 20.dp),
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            // NOTE: integrator should swap this Text for a Markdown renderer —
            // the contract says assistant text is "markdown for bot" (ui-models.json).
            Text(text, style = HermesType.body, color = HermesColor.body)
        }
    }
}

@Composable
fun SystemNote(text: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(text, style = HermesType.caption, color = HermesColor.dim)
    }
}
