package ai.hermes.bridge.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.theme.HermesColor
import ai.hermes.bridge.ui.theme.HermesType

/** Any of: IDLE | LISTENING | THINKING | SPEAKING | PROCESSING | ERROR | CONNECTED | WAITING | OFFLINE */
enum class HermesStatus(val label: String, val dot: androidx.compose.ui.graphics.Color) {
    IDLE("Idle", HermesColor.presence),
    LISTENING("Listening", HermesColor.running),
    THINKING("Thinking", HermesColor.thinking),
    SPEAKING("Speaking", HermesColor.running),
    PROCESSING("Running", HermesColor.running),
    ERROR("Error", HermesColor.error),
    CONNECTED("Connected", HermesColor.presence),
    WAITING("Waiting", HermesColor.needs),
    OFFLINE("Offline", HermesColor.mute),
}

/** `Status chip: dot + label, colour by state` — DESIGN_SYSTEM.md Components. */
@Composable
fun StatusChip(status: HermesStatus, modifier: Modifier = Modifier, detail: String? = null) {
    Row(
        modifier = modifier
            .background(HermesColor.chip, MaterialTheme.shapes.extraLarge)
            .padding(PaddingValues(horizontal = 10.dp, vertical = 6.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(7.dp)
                .background(status.dot, CircleShape),
        )
        androidx.compose.foundation.layout.Spacer(Modifier.size(6.dp))
        Text(
            text = if (detail != null) "${status.label} \u00B7 $detail" else status.label,
            style = HermesType.label,
            color = HermesColor.ink,
        )
    }
}
