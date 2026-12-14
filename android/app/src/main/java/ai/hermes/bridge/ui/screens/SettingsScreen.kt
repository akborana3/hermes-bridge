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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Cable
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.theme.HermesColor
import ai.hermes.bridge.ui.theme.HermesTheme
import ai.hermes.bridge.ui.theme.HermesType

data class ProviderRow(val name: String, val kind: String, val signedIn: Boolean) // kind: apikey | codex_oauth | nous_oauth

data class SettingsUiState(
    val connection: String,          // CONNECTED | WAITING | OFFLINE
    val serverUrl: String,
    val deviceToken: String,
    val mode: String,                // RELAY | DIRECT
    val providers: List<ProviderRow>,
    val activeModel: String?,
    val speakRepliesAloud: Boolean,
    val strictVoice: Boolean,
    val permissions: List<Pair<String, Boolean>>, // label -> granted
    val version: String,
    val connectionDetail: String = "",
)

/** SCREEN_SPECS.md §5 — six M3 ListItem groups: Connection, AI control, Voice, Bot, Permissions, About. */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onBack: () -> Unit,
    onServerUrlChange: (String) -> Unit,
    onSaveUrl: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onSetMode: (String) -> Unit,
    onAddProvider: () -> Unit,
    onSignIn: (ProviderRow) -> Unit,
    onCopyAuthLink: (ProviderRow) -> Unit,
    onPickModel: () -> Unit,
    onToggleSpeakReplies: (Boolean) -> Unit,
    onToggleStrictVoice: (Boolean) -> Unit,
    onRequestPermission: (String) -> Unit,
    onCopyToken: () -> Unit,
    onOpenBotProfile: () -> Unit,
    onOpenGuide: () -> Unit = {},
) {
    Scaffold(containerColor = HermesColor.bg) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.semantics { contentDescription = "Back" }) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = null, tint = HermesColor.ink)
                }
                Column {
                    Text("Settings", style = HermesType.title, color = HermesColor.ink)
                    Text("Connection, AI, voice", style = HermesType.caption, color = HermesColor.mute)
                }
            }
            Spacer(Modifier.height(8.dp))

            GroupHeader(Icons.Filled.Cable, "Connection")
            ConnectionSection(state, onServerUrlChange, onSaveUrl, onConnect, onDisconnect, onCopyToken)

            Spacer(Modifier.height(28.dp))
            GroupHeader(Icons.Filled.SmartToy, "AI control")
            AiControlSection(state, onSetMode, onAddProvider, onSignIn, onCopyAuthLink, onPickModel)

            Spacer(Modifier.height(28.dp))
            GroupHeader(Icons.Filled.RecordVoiceOver, "Voice")
            VoiceSection(state, onToggleSpeakReplies, onToggleStrictVoice)

            Spacer(Modifier.height(28.dp))
            GroupHeader(Icons.Filled.SmartToy, "Bot")
            GroupCard {
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onOpenBotProfile),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("Bot profile", style = HermesType.bodyMedium, color = HermesColor.ink)
                        Text("Name, shape, colour, voice", style = HermesType.caption, color = HermesColor.mute)
                    }
                    Text("Edit", style = HermesType.caption, color = HermesColor.accent)
                }
            }

            Spacer(Modifier.height(28.dp))
            GroupHeader(Icons.Filled.Lock, "Permissions")
            TextButton(onClick = onOpenGuide) { Text("Relay setup guide", color = HermesColor.accent2) }
            PermissionsSection(state.permissions, onRequestPermission)

            Spacer(Modifier.height(28.dp))
            GroupHeader(Icons.Filled.Info, "About")
            Text("Hermes \u00B7 v${state.version}", style = HermesType.body, color = HermesColor.mute)
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun GroupHeader(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
        Icon(icon, contentDescription = null, tint = HermesColor.accent, modifier = Modifier.height(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(title, style = HermesType.label, color = HermesColor.ink, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun GroupCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(HermesColor.surface, MaterialTheme.shapes.medium).padding(16.dp),
        content = content,
    )
}

private typealias ColumnScope = androidx.compose.foundation.layout.ColumnScope

@Composable
private fun ConnectionSection(
    state: SettingsUiState,
    onServerUrlChange: (String) -> Unit,
    onSaveUrl: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onCopyToken: () -> Unit,
) {
    var reveal by remember { mutableStateOf(false) }
    var tokenReveal by remember { mutableStateOf(false) }
    GroupCard {
        Text("Server URL", style = HermesType.caption, color = HermesColor.mute)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = if (reveal) state.serverUrl else maskMiddle(state.serverUrl),
            onValueChange = onServerUrlChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            trailingIcon = {
                IconButton(onClick = { reveal = !reveal }) {
                    Icon(if (reveal) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, contentDescription = if (reveal) "Hide URL" else "Reveal URL", tint = HermesColor.mute)
                }
            },
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onConnect,
                colors = ButtonDefaults.buttonColors(containerColor = HermesColor.accent, contentColor = HermesColor.bg),
                shape = MaterialTheme.shapes.extraLarge,
            ) { Text("Connect") }
            TextButton(onClick = onSaveUrl) { Text("Save", color = HermesColor.mute) }
            OutlinedButton(
                onClick = onDisconnect,
                enabled = state.connection == "CONNECTED",
                shape = MaterialTheme.shapes.extraLarge,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = HermesColor.error),
            ) { Text("Disconnect") }
        }
        if (state.connectionDetail.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            val tone = when (state.connection) {
                "CONNECTED" -> HermesColor.success
                "WAITING", "CONNECTING" -> HermesColor.accent2
                "ERROR" -> HermesColor.error
                else -> HermesColor.mute
            }
            Text(state.connectionDetail, style = HermesType.caption, color = tone)
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Device token", style = HermesType.caption, color = HermesColor.mute)
            Spacer(Modifier.width(8.dp))
            Text(
                if (tokenReveal) state.deviceToken else state.deviceToken.take(8) + "\u2026",
                style = HermesType.mono, color = HermesColor.ink, modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { tokenReveal = !tokenReveal }, modifier = Modifier.semantics { contentDescription = "Reveal token" }) {
                Icon(if (tokenReveal) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, contentDescription = null, tint = HermesColor.mute)
            }
            IconButton(onClick = onCopyToken, modifier = Modifier.semantics { contentDescription = "Copy token" }) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, tint = HermesColor.mute)
            }
        }
    }
}

@Composable
private fun AiControlSection(
    state: SettingsUiState,
    onSetMode: (String) -> Unit,
    onAddProvider: () -> Unit,
    onSignIn: (ProviderRow) -> Unit,
    onCopyAuthLink: (ProviderRow) -> Unit,
    onPickModel: () -> Unit,
) {
    GroupCard {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = state.mode == "RELAY",
                onClick = { onSetMode("RELAY") },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
            ) { Text("Relay") }
            SegmentedButton(
                selected = state.mode == "DIRECT",
                onClick = { onSetMode("DIRECT") },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
            ) { Text("Direct") }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (state.mode == "RELAY") "Chats go to your Hermes agent over the relay." else "Chats go straight to the chosen AI provider.",
            style = HermesType.caption, color = HermesColor.mute,
        )
        Spacer(Modifier.height(14.dp))
        state.providers.forEach { provider -> ProviderCard(provider, onSignIn, onCopyAuthLink) }
        if (state.providers.isNotEmpty()) Spacer(Modifier.height(10.dp))
        Button(
            onClick = onAddProvider,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = HermesColor.accent, contentColor = HermesColor.bg),
            shape = MaterialTheme.shapes.extraLarge,
        ) { Text("Add provider") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onPickModel, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
            Text("Choose model")
        }
        Spacer(Modifier.height(10.dp))
        if (state.activeModel == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = HermesColor.needs, modifier = Modifier.height(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("No model selected \u2014 pick one to start chatting", style = HermesType.caption, color = HermesColor.needs)
            }
        } else {
            Text("Active model: ${state.activeModel}", style = HermesType.caption, color = HermesColor.mute)
        }
    }
}

@Composable
private fun ProviderCard(provider: ProviderRow, onSignIn: (ProviderRow) -> Unit, onCopyAuthLink: (ProviderRow) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(HermesColor.raised, MaterialTheme.shapes.small).padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(provider.name, style = HermesType.bodyMedium, color = HermesColor.ink)
            Text(
                when {
                    provider.signedIn -> "Signed in"
                    provider.kind == "apikey" -> "API key"
                    provider.kind == "codex_oauth" -> "Codex OAuth"
                    else -> "Nous OAuth"
                },
                style = HermesType.caption, color = HermesColor.mute,
            )
        }
        if (!provider.signedIn && provider.kind != "apikey") {
            Row {
                TextButton(onClick = { onCopyAuthLink(provider) }) { Text("Copy link", color = HermesColor.mute) }
                Button(
                    onClick = { onSignIn(provider) },
                    colors = ButtonDefaults.buttonColors(containerColor = HermesColor.accent, contentColor = HermesColor.bg),
                    shape = MaterialTheme.shapes.extraLarge,
                ) { Text("Sign in") }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun VoiceSection(state: SettingsUiState, onToggleSpeakReplies: (Boolean) -> Unit, onToggleStrictVoice: (Boolean) -> Unit) {
    GroupCard {
        SettingsSwitchRow("Speak replies aloud", "Voice notes play in chat", state.speakRepliesAloud, onToggleSpeakReplies)
        Spacer(Modifier.height(10.dp))
        SettingsSwitchRow("Strict voice", "Never silently fall back to system TTS", state.strictVoice, onToggleStrictVoice)
    }
}

@Composable
private fun SettingsSwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = HermesType.bodyMedium, color = HermesColor.ink)
            Text(subtitle, style = HermesType.caption, color = HermesColor.mute)
        }
        Switch(checked = checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedTrackColor = HermesColor.accent))
    }
}

@Composable
private fun PermissionsSection(permissions: List<Pair<String, Boolean>>, onRequest: (String) -> Unit) {
    GroupCard {
        permissions.forEachIndexed { index, (label, granted) ->
            Row(
                Modifier.fillMaxWidth().clickable { onRequest(label) }.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Accessibility, contentDescription = null, tint = HermesColor.mute, modifier = Modifier.height(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(label, style = HermesType.body, color = HermesColor.ink)
                }
                Text(
                    if (granted) "Granted · manage" else "Grant",
                    style = HermesType.caption,
                    color = if (granted) HermesColor.success else HermesColor.accent,
                )
            }
            if (index != permissions.lastIndex) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(HermesColor.line))
            }
        }
    }
}

private fun maskMiddle(url: String): String {
    if (url.length <= 24) return url
    return url.take(14) + "\u2026" + url.takeLast(8)
}

@Preview(showBackground = true, backgroundColor = 0xFF06070A)
@Composable
private fun SettingsScreenPreview() {
    HermesTheme {
        SettingsScreen(
            state = SettingsUiState(
                connection = "CONNECTED",
                serverUrl = "wss://relay.example.com/phone",
                deviceToken = "0123456789abcdef",
                mode = "RELAY",
                providers = listOf(ProviderRow("OpenRouter", "apikey", true)),
                activeModel = null,
                speakRepliesAloud = true,
                strictVoice = true,
                permissions = listOf("Accessibility" to true, "Notifications" to true, "SMS / Call" to false, "Overlay" to false),
                version = "2.4.0",
            ),
            onBack = {}, onServerUrlChange = {}, onSaveUrl = {}, onConnect = {}, onDisconnect = {},
            onSetMode = {}, onAddProvider = {}, onSignIn = {}, onCopyAuthLink = {}, onPickModel = {},
            onToggleSpeakReplies = {}, onToggleStrictVoice = {}, onRequestPermission = {}, onCopyToken = {},
            onOpenBotProfile = {},
        )
    }
}
