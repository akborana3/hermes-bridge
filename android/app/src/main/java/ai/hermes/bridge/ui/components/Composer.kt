package ai.hermes.bridge.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.theme.HermesColor
import ai.hermes.bridge.ui.theme.HermesType

/**
 * `Composer: glass pill, attach left, mic/send morphing FAB` — SCREEN_SPECS.md.
 * Stateless: caller owns the text value. Hooks: onAttach (opens the File/Location/
 * SMS-template sheet upstream), onMicToggle, onSend — none implemented here.
 */
@Composable
fun Composer(
    value: String,
    onValueChange: (String) -> Unit,
    onAttach: () -> Unit,
    onMicToggle: () -> Unit,
    onSend: () -> Unit,
    placeholder: String = "Ask Hermes anything…",
    modifier: Modifier = Modifier,
    listening:Boolean=false,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(HermesColor.surfaceContainer.copy(alpha = 0.9f), MaterialTheme.shapes.extraLarge)
            .border(1.2.dp, Brush.horizontalGradient(listOf(HermesColor.line2,
                HermesColor.pigment.copy(alpha=.42f))),MaterialTheme.shapes.extraLarge)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onAttach, modifier = Modifier.semantics { contentDescription = "Attach" }) {
            Icon(Icons.Filled.AttachFile, contentDescription = null, tint = HermesColor.mute)
        }
        Box(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            if (value.isEmpty()) {
                Text(placeholder, style = HermesType.body, color = HermesColor.dim)
            }
            BasicTextField(
                value = value,
                maxLines=4,
                onValueChange = onValueChange,
                textStyle = HermesType.body.copy(color = HermesColor.ink),
                cursorBrush = SolidColor(HermesColor.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        MorphingFab(hasText = value.isNotBlank(),listening=listening, onMicToggle = onMicToggle, onSend = onSend)
    }
}

@Composable
private fun MorphingFab(hasText: Boolean,listening:Boolean, onMicToggle: () -> Unit, onSend: () -> Unit) {
    Crossfade(targetState = hasText, label = "mic-send-fab") { showSend ->
        Box(
            modifier = Modifier
                .size(48.dp)
                .background(Brush.linearGradient(HermesColor.accentGradient), androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            IconButton(onClick = if (showSend) onSend else onMicToggle) {
                Icon(
                    imageVector = if (showSend) Icons.Filled.ArrowUpward else if(listening) Icons.Rounded.Stop else Icons.Filled.Mic,
                    contentDescription = if (showSend) "Send" else if(listening) "Stop voice input" else "Start voice input",
                    tint = HermesColor.bg,
                )
            }
        }
    }
}
