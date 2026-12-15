package ai.hermes.bridge.ui.screens

import ai.hermes.bridge.*
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

data class ProviderRow(val name: String, val kind: String, val signedIn: Boolean, val id: String = "", val active: Boolean = false) // kind: apikey | codex_oauth | nous_oauth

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
    onUseProvider: (String) -> Unit = {},
    onOpenGuide: () -> Unit = {},
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var section by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf((ctx as? android.app.Activity)?.intent?.getIntExtra("section",0) ?: 0)
    }
    val labels = listOf("Assistant","Inbox","Phone","Relay")
    Scaffold(containerColor = HermesColor.bg) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(horizontal=12.dp, vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick=onBack) { Icon(Icons.Filled.ArrowBack,"Back",tint=HermesColor.ink) }
                Column(Modifier.weight(1f)) {
                    Text("Settings",style=HermesType.title,color=HermesColor.ink)
                    Text("Hermes Personal  ·  v${state.version}",style=HermesType.caption,color=HermesColor.body)
                }
                Text(if(state.mode=="DIRECT") "Direct AI" else "Relay",style=HermesType.label,color=HermesColor.lime,
                    modifier=Modifier.background(HermesColor.raised,MaterialTheme.shapes.large).padding(horizontal=14.dp,vertical=8.dp))
            }
            androidx.compose.material3.ScrollableTabRow(selectedTabIndex=section,edgePadding=8.dp,containerColor=HermesColor.bg,contentColor=HermesColor.warm) {
                labels.forEachIndexed { i,label ->
                    androidx.compose.material3.Tab(selected=section==i,onClick={section=i},
                        selectedContentColor=HermesColor.warm,unselectedContentColor=HermesColor.mute,
                        text={ Text(label,style=HermesType.bodyMedium) })
                }
            }
            androidx.compose.runtime.key(section) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(18.dp),
                    verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    when(section) {
                        0 -> {
                            GroupCard {
                                Heading("What can I do?")
                                Hint("Speak or type a task. Find contacts, call someone, prepare a WhatsApp message or plan your day. Phone access is yours to choose.")
                                TextButton(onClick={section=2}) { Text("Set up phone tools  →",color=HermesColor.warm) }
                                TextButton(onClick={section=1}) { Text("Turn on proactive suggestions  →",color=HermesColor.warm) }
                            }
                            GroupHeader(Icons.Filled.SmartToy,"Assistant mode")
                            AiControlSection(state,onSetMode,onAddProvider,onSignIn,onCopyAuthLink,onPickModel,onUseProvider)
                            if(state.mode=="RELAY") Button(onClick={section=3},modifier=Modifier.fillMaxWidth()) { Text("Set up Hermes relay") }
                            GroupHeader(Icons.Filled.RecordVoiceOver,"Voice & appearance")
                            VoiceSection(state,onToggleSpeakReplies,onToggleStrictVoice)
                            OutlinedButton(onClick=onOpenBotProfile,modifier=Modifier.fillMaxWidth()) { Text("Edit name, face and voice") }
                        }
                        1 -> Inbox(state,onRequestPermission) { section=3 }
                        2 -> {
                            GroupCard {
                                Heading("App access")
                                Hint("Enable Accessibility for navigation. Studio can optionally limit which apps are available. For WhatsApp, enable Contacts and try “WhatsApp Alex: hello” in Direct.")
                                Button(onClick={ ctx.startActivity(android.content.Intent(ctx,ai.hermes.bridge.ComposeChatActivity::class.java).putExtra("studio",true)) }) { Text("Open Studio") }
                            }
                            GroupCard {
                                Heading("Task approvals")
                                Hint("Navigation and drafting run automatically. Enable Overlay to review sensitive actions over the current app. In a Direct chat, open ⋮ to approve the session for 15 minutes.")
                                OutlinedButton(onClick={onRequestPermission("Overlay")}) {
                                    Text(if(state.permissions.any { it.first=="Overlay" && it.second }) "Manage overlay" else "Enable approval pop-ups")
                                }
                            }
                            GroupHeader(Icons.Filled.Lock,"Phone access  ·  ${state.permissions.count { it.second }} of ${state.permissions.size}")
                            Hint("Grant only what you use. Screen text and tool results may go to your selected provider. Use Show alerts for reminders.")
                            PermissionsSection(state.permissions,onRequestPermission)
                            TerminalPanel()
                        }
                        3 -> {
                            GroupCard {
                                Heading("01   Start your relay")
                                Hint("Copy the setup prompt to Hermes on your computer. Keep the device token private. Enter it only on your relay host.")
                                TextButton(onClick=onOpenGuide) { Text("Relay setup guide",color=HermesColor.warm) }
                            }
                            ConnectionSection(state,onServerUrlChange,onSaveUrl,onConnect,onDisconnect,onCopyToken)
                            GroupCard {
                                Heading("03   Verify the connection")
                                Hint("Check for Connected above. Ask your desktop agent to run the skill’s ping test. A connected relay also needs a running agent to reply.")
                            }
                        }
                    }
                    if (section==0) {
                        Spacer(Modifier.height(4.dp))
                        GroupHeader(Icons.Filled.Info,"App updates")
                        Updates(state.version)
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text,style=HermesType.bodyMedium,color=HermesColor.ink,modifier=Modifier.padding(bottom=6.dp))
}

@Composable
private fun Hint(text: String) {
    Text(text,style=HermesType.label,color=HermesColor.body,modifier=Modifier.padding(bottom=8.dp))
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
        Modifier.fillMaxWidth().background(HermesColor.surfaceContainer, MaterialTheme.shapes.large).padding(16.dp),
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
    val valid = runCatching {
        val url = java.net.URI(state.serverUrl)
        url.scheme=="wss" && !url.host.isNullOrBlank() && url.userInfo==null && url.query==null && url.fragment==null && url.path.endsWith("/phone")
    }.getOrDefault(false)
    var tokenReveal by remember { mutableStateOf(false) }
    GroupCard {
        Heading("02   Pair this phone")
        Hint("Enter the secure URL from your relay host.")
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = state.serverUrl,
            label = { Text("wss://your-host/phone") },
            onValueChange = onServerUrlChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            isError = state.serverUrl.isNotEmpty() && !valid,
        )
        Spacer(Modifier.height(10.dp))
        Button(onClick=onConnect,enabled=valid,modifier=Modifier.fillMaxWidth()) {
            Text(if (state.connection=="CONNECTED") "Reconnect" else "Save & connect")
        }
        Row {
            TextButton(onClick=onSaveUrl,enabled=valid) { Text("Save only") }
            TextButton(onClick=onDisconnect,enabled=state.connection!="OFFLINE") { Text("Disconnect",color=HermesColor.error) }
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
    onUseProvider: (String) -> Unit,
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
        if (state.mode == "RELAY") return@GroupCard
        state.providers.forEach { provider -> ProviderCard(provider, onSignIn, onCopyAuthLink,onUseProvider) }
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
private fun ProviderCard(provider: ProviderRow, onSignIn: (ProviderRow) -> Unit, onCopyAuthLink: (ProviderRow) -> Unit, onUseProvider: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(HermesColor.raised, MaterialTheme.shapes.small).padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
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
        if (provider.signedIn || provider.kind=="apikey") {
            TextButton(onClick={onUseProvider(provider.id)}) { Text(if(provider.active) "Active" else "Use",color=HermesColor.lime) }
        } else {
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
                Row(Modifier.weight(1f),verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Accessibility, contentDescription = null, tint = HermesColor.mute, modifier = Modifier.height(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(label, style = HermesType.body, color = HermesColor.ink)
                }
                Text(
                    if (granted) "Enabled" else "Grant",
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
                version = "8.0",
            ),
            onBack = {}, onServerUrlChange = {}, onSaveUrl = {}, onConnect = {}, onDisconnect = {},
            onSetMode = {}, onAddProvider = {}, onSignIn = {}, onCopyAuthLink = {}, onPickModel = {},
            onToggleSpeakReplies = {}, onToggleStrictVoice = {}, onRequestPermission = {}, onCopyToken = {},
            onOpenBotProfile = {},
        )
    }
}

@Composable
private fun Updates(version: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var release by remember { mutableStateOf<PersonalUpdates.Release?>(null) }
    var file by remember { mutableStateOf<java.io.File?>(null) }
    var status by remember { mutableStateOf("Personal · $version   /   Chats and providers stay on this phone during updates.") }
    var busy by remember { mutableStateOf(false) }
    fun work(block: suspend () -> Unit) {
        busy = true
        scope.launch {
            try { block() }
            catch(e: Exception) { status = e.message ?: "Try again later." }
            finally { busy=false }
        }
    }
    GroupCard {
        Hint(status)
        if (busy) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
        OutlinedButton(onClick={
            file=null; release=null; status="Checking GitHub…"
            work {
                release = withContext(Dispatchers.IO) { PersonalUpdates.latest(ctx) }
                status = release?.let { "Available  ·  ${it.tag}" } ?: "Up to date  ·  $version"
            }
        },enabled=!busy,modifier=Modifier.fillMaxWidth()) { Text("Check update") }
        Button(onClick={
            val target=release ?: return@Button
            status="Downloading and verifying…"
            work {
                file=withContext(Dispatchers.IO) { PersonalUpdates.download(ctx,target) }
                status="Verified  ·  ${target.tag}  ·  Ready to install"
            }
        },enabled=!busy && release!=null && file==null,modifier=Modifier.fillMaxWidth()) { Text("Download update") }
        Button(onClick={ work { status=PersonalUpdates.install(ctx,requireNotNull(file)) } },
            enabled=!busy && file!=null,modifier=Modifier.fillMaxWidth()) { Text("Install update") }
    }
}

@Composable
private fun TerminalPanel() {
    val scope=rememberCoroutineScope()
    var command by remember { mutableStateOf("uptime") }
    var output by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    GroupCard {
        Heading("Local terminal")
        Hint("Run read-only Android commands here, or type “terminal uptime” in Direct chat. No root or remote shell.")
        DiagnosticShell.commands.forEach { cmd ->
            Text(cmd,style=HermesType.mono,color=if(command==cmd) HermesColor.lime else HermesColor.body,
                modifier=Modifier.fillMaxWidth().clickable { command=cmd }.padding(vertical=9.dp))
        }
        OutlinedTextField(command,{command=it},label={Text("Command")},singleLine=true,modifier=Modifier.fillMaxWidth())
        Button(onClick={
            val selected = command
            running=true
            scope.launch {
                output=withContext(Dispatchers.IO) { runCatching { DiagnosticShell.run(selected) }.getOrElse { it.message ?: "Failed" } }
                running=false
            }
        },enabled=!running && command.trim() in DiagnosticShell.commands) { Text("Run command") }
        Text(output,style=HermesType.mono,color=HermesColor.lime)
    }
}

@Suppress("DEPRECATION")
@Composable
private fun Inbox(state: SettingsUiState, permission: (String)->Unit, relay: ()->Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Vault.prefs(ctx,"personal") }
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(prefs.getBoolean("briefs",false)) }
    var brief by remember { mutableStateOf("") }
    var request by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) {
        while(true) {
            brief = prefs.getString("brief","").orEmpty()
            request = prefs.getString("guest","").orEmpty()
            kotlinx.coroutines.delay(1800)
        }
    }
    fun start(intent: Intent) {
        try { ctx.startActivity(intent) } catch (_: Exception) { android.widget.Toast.makeText(ctx,"App unavailable",0).show() }
    }
    GroupCard {
        Heading("Look ahead")
        SettingsSwitchRow("Proactive suggestions","Check upcoming events, unread missed calls and storage locally about every 15 minutes. Timing depends on Android.",enabled) {
            enabled=it; AssistantTools.setBriefs(ctx,it)
        }
        if (enabled) {
            state.permissions.filter { it.first in setOf("Calendar","Call history","Show alerts") && !it.second }.forEach { item ->
                TextButton(onClick={permission(item.first)}) { Text("Enable "+item.first,color=HermesColor.warm) }
            }
            Hint(brief.ifBlank { "Nothing pending. Suggestions appear here after a scan." })
            if (brief.isNotBlank()) {
                if ("Coming up" in brief) TextButton(onClick={start(Intent(Intent.ACTION_VIEW,android.net.Uri.parse("content://com.android.calendar/time/"+System.currentTimeMillis())))}) { Text("View calendar") }
                if ("Missed calls" in brief) TextButton(onClick={start(Intent(Intent.ACTION_VIEW,android.provider.CallLog.Calls.CONTENT_URI))}) { Text("Review calls") }
                if ("1 GB" in brief) TextButton(onClick={start(Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS))}) { Text("Manage storage") }
            }
        }
    }
    GroupCard {
        Heading("Incoming SIM calls")
        Hint("Answer a ringing call yourself. Android controls the call audio. Hermes cannot talk to a SIM caller or record them.")
        if (!AssistantTools.allowed(ctx,android.Manifest.permission.ANSWER_PHONE_CALLS)) {
            TextButton(onClick={permission("Answer calls")}) { Text("Allow answering calls") }
        } else OutlinedButton(onClick={
            note=runCatching {
                requireNotNull(ctx.getSystemService(android.telecom.TelecomManager::class.java)).acceptRingingCall()
                "Answer requested. Check your phone app."
            }.getOrElse { "Use your system call screen on this device." }
        }) { Text("Answer ringing call") }
    }
    GroupCard {
        Heading("Browser voice inbox")
        Hint("No phone number needed. Share a private, one-use link valid for 10 minutes. The browser greets the caller and takes their request. Callers can opt into AI follow-ups on configured relays. Speech may use the browser’s online service. Only you can submit a task.")
        if (state.connection!="CONNECTED") TextButton(onClick=relay) { Text("Connect relay first") }
        else Button(enabled=!busy,onClick={
            busy=true
            scope.launch {
                invite=withContext(Dispatchers.IO) { runCatching { Integrations.invite(ctx) }.getOrDefault("") }
                busy=false
                note=if(invite.isEmpty()) "Check the relay version, URL and connection." else "Private link created. A new link replaces it."
            }
        }) { Text(if(busy) "Creating…" else "Create voice link") }
        if (invite.isNotEmpty()) TextButton(onClick={
            start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,invite),"Share privately"))
        }) { Text("Share link") }
        Hint(note)
        if (request.isNotEmpty()) {
            Heading("Caller request · unverified")
            Hint(request)
            TextButton(onClick={start(Intent(ctx,ComposeChatActivity::class.java).putExtra("suggestion",request))}) { Text("Review in chat") }
            TextButton(onClick={prefs.edit().remove("guest").apply(); request=""}) { Text("Dismiss") }
        }
    }
}
