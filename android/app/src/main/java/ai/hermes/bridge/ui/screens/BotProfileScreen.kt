package ai.hermes.bridge.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.components.ColorSwatchGrid
import ai.hermes.bridge.ui.components.HeroFace
import ai.hermes.bridge.ui.components.ShapeChipRow
import ai.hermes.bridge.ui.theme.HermesColor
import ai.hermes.bridge.ui.theme.HermesTheme
import ai.hermes.bridge.ui.theme.HermesType

data class BotProfileUiState(
    val name: String,
    val shape: String,
    val color: Color,
    val model: String?,       // null = "No model selected"
    val provider: String?,
    val speakReplies: Boolean,
)

/**
 * SCREEN_SPECS.md §4.
 *
 * BUG FIX (preserve): "cleanTitle() prevents command text becoming a bot name
 * — keep." The old screen's Name field was observed pre-filled with the full
 * task/command string ("...hatsApp and search deep roommate and..."). This
 * composable never derives `name` from a task/command — it only ever shows
 * whatever `state.name` the integrator passes in, and that value must come
 * from the bot record (or empty string for a new bot), never from the last
 * command text. Make sure `cleanTitle()` (or equivalent) still runs upstream
 * before this value reaches here — this screen has no way to see or filter
 * a command string, by design, so the bug cannot reappear inside it.
 */
@Composable
fun BotProfileScreen(
    state: BotProfileUiState,
    onNameChange: (String) -> Unit,
    onShapeChange: (String) -> Unit,
    onColorChange: (Color) -> Unit,
    onTapFace: () -> Unit,
    onPickModel: () -> Unit,
    onToggleVoice: (Boolean) -> Unit,
    onSave: () -> Unit,
    onTalk: () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(containerColor = HermesColor.bg) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.semantics { contentDescription = "Back" }) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = null, tint = HermesColor.ink)
                }
                Text("Bot profile", style = HermesType.title, color = HermesColor.ink)
            }

            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                HeroFace(
                    shape = state.shape, color = state.color, state = "idle", size = 190.dp,
                    modifier = Modifier
                        .clickable(onClick = onTapFace)
                        .semantics { contentDescription = "Bot face, tap to react" },
                )
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Tap the face to say hi.", style = HermesType.caption, color = HermesColor.mute)
            }

            Spacer(Modifier.height(24.dp))
            SectionLabel("Name")
            OutlinedTextField(
                value = state.name,
                onValueChange = onNameChange,
                placeholder = { Text("Name your bot", color = HermesColor.dim) },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                singleLine = true,
            )

            Spacer(Modifier.height(24.dp))
            SectionLabel("Shape")
            ShapeChipRow(selected = state.shape, accentColor = state.color, onSelect = onShapeChange)

            Spacer(Modifier.height(24.dp))
            SectionLabel("Colour")
            ColorSwatchGrid(selected = state.color, onSelect = onColorChange)

            Spacer(Modifier.height(24.dp))
            SectionLabel("Model")
            ModelCard(model = state.model, provider = state.provider, onClick = onPickModel)

            Spacer(Modifier.height(24.dp))
            SectionLabel("Voice")
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(HermesColor.surface, MaterialTheme.shapes.small)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Speak replies", style = HermesType.bodyMedium, color = HermesColor.ink)
                    Text("Voice notes play aloud", style = HermesType.caption, color = HermesColor.mute)
                }
                Switch(
                    checked = state.speakReplies,
                    onCheckedChange = onToggleVoice,
                    colors = SwitchDefaults.colors(checkedTrackColor = HermesColor.accent),
                )
            }

            Spacer(Modifier.height(28.dp))
            Button(
                onClick = onSave,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = MaterialTheme.shapes.extraLarge,
                colors = ButtonDefaults.buttonColors(containerColor = HermesColor.accent, contentColor = HermesColor.bg),
            ) { Text("Save bot", fontWeight = FontWeight.Bold) }

            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onTalk,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = MaterialTheme.shapes.extraLarge,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = HermesColor.ink),
            ) { Text("Talk screen") }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = HermesType.label, color = HermesColor.mute, modifier = Modifier.padding(bottom = 10.dp))
}

@Composable
private fun ModelCard(model: String?, provider: String?, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(HermesColor.surface, MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(model ?: "No model selected", style = HermesType.bodyMedium, color = if (model == null) HermesColor.needs else HermesColor.ink)
            Text(
                if (provider != null) "Provider: $provider \u00B7 tap to change" else "Add a provider in Settings \u00B7 tap to change",
                style = HermesType.caption, color = HermesColor.mute,
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF06070A)
@Composable
private fun BotProfileScreenPreview() {
    var s by remember {
        mutableStateOf(
            BotProfileUiState(name = "", shape = "bubble", color = HermesColor.accent, model = null, provider = null, speakReplies = true),
        )
    }
    HermesTheme {
        BotProfileScreen(
            state = s,
            onNameChange = { s = s.copy(name = it) },
            onShapeChange = { s = s.copy(shape = it) },
            onColorChange = { s = s.copy(color = it) },
            onTapFace = {}, onPickModel = {}, onToggleVoice = { s = s.copy(speakReplies = it) },
            onSave = {}, onTalk = {}, onBack = {},
        )
    }
}
