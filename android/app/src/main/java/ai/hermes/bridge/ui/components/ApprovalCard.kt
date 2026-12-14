package ai.hermes.bridge.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.theme.HermesColor
import ai.hermes.bridge.ui.theme.HermesType

/** `Approval card: title, mono command block, Deny / Allow once` — DESIGN_SYSTEM.md Components. */
@Composable
fun ApprovalCard(
    title: String,
    detail: String,
    command: String,
    onDeny: () -> Unit,
    onAllow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(HermesColor.surfaceContainer, MaterialTheme.shapes.medium)
            .border(1.dp, HermesColor.needs.copy(alpha = 0.45f), MaterialTheme.shapes.medium)
            .padding(16.dp),
    ) {
        Text(title, style = HermesType.bodyMedium, color = HermesColor.ink)
        Spacer(Modifier.height(4.dp))
        Text(detail, style = HermesType.caption, color = HermesColor.mute)
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .background(HermesColor.bg, MaterialTheme.shapes.small)
                .padding(12.dp),
        ) {
            Text(command, style = HermesType.mono, color = HermesColor.lime)
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = onDeny,
                modifier = Modifier.weight(1f),
                shape = MaterialTheme.shapes.extraLarge,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = HermesColor.mute),
            ) { Text("Deny") }
            Button(
                onClick = onAllow,
                modifier = Modifier.weight(1f),
                shape = MaterialTheme.shapes.extraLarge,
                colors = ButtonDefaults.buttonColors(containerColor = HermesColor.accent, contentColor = HermesColor.bg),
            ) { Text("Allow once") }
        }
    }
}
