package ai.hermes.bridge

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import ai.hermes.bridge.ui.screens.ProviderRow
import ai.hermes.bridge.ui.components.ThreadRow
import ai.hermes.bridge.ui.screens.*
import ai.hermes.bridge.ui.theme.HermesColor
import ai.hermes.bridge.ui.theme.HermesType
import ai.hermes.bridge.ui.theme.HermesTheme

/** Compose Chats list wired to ChatStore. */
class ComposeChatsActivity : ComponentActivity() {
    private var threads by mutableStateOf<List<ThreadRow>>(emptyList())
    private var query by mutableStateOf("")
    private var showSearch by mutableStateOf(false)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        J.loadFonts(this)
        reload()
        setContent {
            HermesTheme {
                if (showSearch) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { showSearch = false },
                        title = { androidx.compose.material3.Text("Search chats") },
                        text = { androidx.compose.material3.OutlinedTextField(query, { query = it }, singleLine = true) },
                        confirmButton = { androidx.compose.material3.TextButton(onClick = { showSearch = false }) { androidx.compose.material3.Text("Done") } },
                    )
                }
                ChatsScreen(
                    threads = threads.filter { query.isBlank() || it.title.contains(query, true) || it.preview.contains(query, true) },
                    relayLabel = if (AiProviders.getMode(this) == AiProviders.MODE_DIRECT) "Direct AI" else "Hermes · relay",
                    onOpenThread = { id -> startActivity(Intent(this, ComposeChatActivity::class.java).putExtra("thread", id)) },
                    onArchive = { id -> ChatStore.delete(this, id); reload() },
                    onDelete = { id -> ChatStore.delete(this, id); reload() },
                    onNewChat = {
                        val t = ChatStore.createThread(this, "New bot",
                            J.shapes.random(), "#%06X".format(0xFFFFFF and J.palette.random()))
                        startActivity(Intent(this, ComposeBotProfileActivity::class.java).putExtra("thread", t.id))
                    },
                    onSearch = { showSearch = true },
                    onOverflow = { startActivity(Intent(this, ComposeSettingsActivity::class.java)) },
                )
            }
        }
    }

    override fun onResume() { super.onResume(); reload() }

    private fun reload() {
        val rows = ChatStore.threads(this).map { t ->
            ThreadRow(
                id = t.id, title = t.title, shape = t.shape,
                color = Color(CharacterFace.parseColor(t.color)),
                preview = t.lastText.ifBlank { if (t.kind == ChatStore.KIND_RELAY) "Your agent on the relay" else "Say hello to start" },
                updated = J.relative(t.updated), unread = t.unread,
                liveState = if (PhoneAgent.running || BridgeRuntime.commandRunning) "running" else "idle",
            )
        }
        threads = rows
    }
}

/** Compose Settings wired to Prefs / AiProviders; deep flows delegate to the
 * existing pickers (provider editor, OAuth, model list) so nothing is faked. */
class ComposeSettingsActivity : ComponentActivity() {
    private var showAdd by mutableStateOf(false)
    private var showModels by mutableStateOf(false)
    private var showGuide by mutableStateOf(false)
    private var preset by mutableStateOf<AiProviders.Preset?>(null)
    private var models by mutableStateOf<List<String>>(emptyList())
    private var modelError by mutableStateOf<String?>(null)
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor()
    // Context is not attached during the constructor: start with a literal and
    // build the real state in onCreate (same fix as ComposeHomeActivity).
    private var state by mutableStateOf(
        SettingsUiState("OFFLINE", "", "", "RELAY", emptyList(), null, true, true, emptyList(), "5.6")
    )

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        J.loadFonts(this)
        state = settingsState(Prefs.serverUrl(this).orEmpty())
        setContent {
            HermesTheme {
                SettingsScreen(
                    state = state,
                    onBack = { finish() },
                    onServerUrlChange = { state = state.copy(serverUrl=it.trim()) },
                    onUseProvider = { id ->
                        if (id != AiProviders.getActiveId(this)) {
                            AiProviders.setActiveId(this,id)
                            AiProviders.setActiveModel(this,"")
                        }
                        state = settingsState(state.serverUrl)
                        showModels = true
                        loadModels()
                    },
                    onSaveUrl = { Prefs.setServerUrl(this, state.serverUrl); state = settingsState(state.serverUrl) },
                    onConnect = { AiProviders.setMode(this,AiProviders.MODE_RELAY); Prefs.setServerUrl(this, state.serverUrl); BridgeUi.connect(this); state = settingsState(state.serverUrl) },
                    onDisconnect = { BridgeUi.disconnect(this); state = settingsState(state.serverUrl) },
                    onSetMode = { m ->
                        AiProviders.setMode(this, if (m == "DIRECT") AiProviders.MODE_DIRECT else AiProviders.MODE_RELAY)
                        state = settingsState(state.serverUrl)
                    },
                    onAddProvider = { showAdd = true },
                    onSignIn = { row -> signIn(row.id, false) },
                    onRemoveProvider = { row ->
                        android.app.AlertDialog.Builder(this).setTitle("Remove "+row.name+"?")
                            .setMessage("This removes the saved credential from this phone. Chats stay here. Revoke the key separately at your provider.")
                            .setNegativeButton("Cancel",null)
                            .setPositiveButton("Remove") { _,_ ->
                                if(PhoneAgent.running) J.toast(this,"Stop the current task first.")
                                else {
                                    AiProviders.delete(this,row.id)
                                    state=settingsState(state.serverUrl)
                                }
                            }.show()
                    },
                    onCopyAuthLink = { row -> signIn(row.id, true) },
                    onPickModel = { showModels = true; loadModels() },
                    onToggleSpeakReplies = { Prefs.setSpeakReplies(this, it); state = settingsState(state.serverUrl) },
                    onToggleStrictVoice = { Prefs.setStrictVoice(this, it); state = settingsState(state.serverUrl) },
                    onRequestPermission = { label -> openPermission(label) },
                    onCopyToken = {
                        copySecret("Hermes device token",Prefs.deviceToken(this))
                        J.toast(this, "Device token copied")
                    },
                    onOpenBotProfile = { startActivity(Intent(this, ComposeBotProfileActivity::class.java).putExtra("thread", "relay")) },
                    onOpenGuide = { showGuide = true },
                )
                if (showGuide) GuideDialog { showGuide = false }
                ProviderDialogs(
                    showAdd = showAdd, preset = preset, showModels = showModels,
                    models = models, modelError = modelError,
                    onClose = { showAdd = false; preset = null; showModels = false },
                    onPickPreset = { p -> preset = p; showAdd = false },
                    onSave = { name, url, key, client -> saveProvider(name, url, key, client) },
                    onPickModel = { m -> AiProviders.setActiveModel(this, m); showModels = false; state = settingsState(state.serverUrl) },
                )
            }
        }
    }

    private val tick = object : Runnable {
        override fun run() { state = settingsState(state.serverUrl); handler.postDelayed(this, 900) }
    }
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    override fun onResume() { super.onResume(); state = settingsState(state.serverUrl); handler.post(tick) }
    override fun onPause() { handler.removeCallbacks(tick); super.onPause() }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }

    private fun saveProvider(name: String, url: String, key: String, client: String) {
        val p = preset ?: return
        val base=PrivacyRules.providerBase(url.ifBlank { p.baseUrl })
        if(base==null) { J.toast(this,"Use an HTTPS base URL without credentials, query or fragment."); return }
        if(AiProviders.isOAuth(p.authType) && base!=p.baseUrl) { J.toast(this,"Use the original sign-in endpoint."); return }
        AiProviders.add(this, AiProviders.Provider(
            "","${name.ifBlank { p.label }}", base, key.trim(),
            p.authType, "", 0L, client,
        ))
        preset = null
        state = settingsState(state.serverUrl)
    }

    private fun signIn(id: String, copyLink: Boolean) {
        val p = AiProviders.get(this,id) ?: return
        OAuthEngine.startLogin(this, p, { r ->
            if (r.ok) state = settingsState(state.serverUrl)
            else J.toast(this, r.error ?: "Sign-in failed")
        }, { link ->
            if (copyLink) {
                copySecret("Hermes sign-in link",link)
                J.toast(this, "Sign-in link copied")
            }
        })
    }

    private fun loadModels() {
        models = emptyList()
        val p = AiProviders.getActive(this) ?: run { modelError="Add a provider first"; return }
        modelError = null
        io.execute {
            val r = ModelFetcher.fetch(p.baseUrl, p.apiKey)
            runOnUiThread { if (AiProviders.getActiveId(this) == p.id) { models = r.models.take(200); modelError = r.error } }
        }
    }

    private val permissionMap = linkedMapOf(
        "Contacts" to "READ_CONTACTS", "Outgoing calls" to "CALL_PHONE",
        "Answer calls" to "ANSWER_PHONE_CALLS", "Call history" to "READ_CALL_LOG",
        "Calendar" to "READ_CALENDAR", "Microphone" to "RECORD_AUDIO",
        "Camera & torch" to "CAMERA", "Approximate location" to "ACCESS_COARSE_LOCATION",
        "Read SMS" to "READ_SMS", "Send SMS" to "SEND_SMS"
    ).apply { if (android.os.Build.VERSION.SDK_INT>=33) put("Show alerts","POST_NOTIFICATIONS") }
    private fun openPermission(label: String) {
        try {
            val packageUri = Uri.parse("package:$packageName")
            when (label) {
                "Accessibility" -> PrivateAccess.SCREEN.explain(this)
                "Notifications" -> PrivateAccess.ALERTS.explain(this)
                "Overlay" -> PrivateAccess.OVERLAY.explain(this)
                else -> {
                    val permission = "android.permission."+permissionMap.getValue(label)
                    if (AssistantTools.allowed(this,permission)) startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,packageUri))
                    else requestPermissions(arrayOf(permission),303)
                }
            }
        } catch (_: Exception) { J.toast(this,"Open Hermes permissions in Android Settings.") }
    }

    private fun settingsState(url: String): SettingsUiState {
        val providers = AiProviders.load(this).map { p ->
            ProviderRow(p.name, when (p.authType) {
                AiProviders.AUTH_OAUTH_CODEX -> "codex_oauth"
                AiProviders.AUTH_OAUTH_NOUS -> "nous_oauth"
                else -> "apikey"
            }, OAuthEngine.isSignedIn(p), p.id, p.id == AiProviders.getActiveId(this))
        }
        return SettingsUiState(
            connection = when (if(BridgeService.isRunning) Prefs.connState(this) else "disconnected") {
                "connected" -> "CONNECTED"
                "waiting for relay" -> "WAITING"
                "disconnected" -> "OFFLINE"
                else -> "OFFLINE"
            },
            serverUrl = url,
            deviceToken = Prefs.deviceToken(this),
            mode = if (AiProviders.getMode(this) == AiProviders.MODE_DIRECT) "DIRECT" else "RELAY",
            providers = providers,
            activeModel = AiProviders.getActiveModel(this).ifBlank { null },
            speakRepliesAloud = Prefs.speakReplies(this),
            strictVoice = Prefs.strictVoice(this),
            permissions = listOf(
                "Accessibility" to BridgeAccessibilityService.isConnected(),
                "Notifications" to (android.provider.Settings.Secure.getString(contentResolver, "enabled_notification_listeners")?.contains(packageName) == true),
                "Overlay" to Settings.canDrawOverlays(this),
            ) + permissionMap.map { (label,perm) -> label to AssistantTools.allowed(this,"android.permission."+perm) },
            version = packageManager.getPackageInfo(packageName,0).versionName.orEmpty(),
            connectionDetail = buildString {
                append("Relay · ").append(if(BridgeService.isRunning) Prefs.connState(this@ComposeSettingsActivity) else "disconnected")
                if (BridgeService.isRunning) append(" · service running") else append(" · service stopped")
                val err = if(BridgeService.isRunning) Prefs.lastRelayError(this@ComposeSettingsActivity) else ""
                if (err.isNotBlank()) append("\nLast error: ").append(err)
            },
        )
    }
}

/** Compose bot profile wired to ChatStore. */
class ComposeBotProfileActivity : ComponentActivity() {
    private lateinit var threadId: String
    private var state by mutableStateOf(BotProfileUiState("", "circle", Color(0xFFFF5A36), null, null, true))

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        J.loadFonts(this)
        threadId = intent.getStringExtra("thread") ?: "relay"
        state = load()
        setContent {
            HermesTheme {
                var editing by remember { mutableStateOf(false) }
                if (editing) {
                    var model by remember { mutableStateOf(state.model.orEmpty()) }
                    AlertDialog(onDismissRequest = { editing = false },
                        title = { Text("Bot model") },
                        text = { OutlinedTextField(model, { model = it }, singleLine = true, label = { Text("Blank uses provider default") }) },
                        confirmButton = { TextButton(onClick = { state = state.copy(model = model.trim()); editing = false }) { Text("Apply") } })
                }
                BotProfileScreen(
                    state = state,
                    onNameChange = { state = state.copy(name = it.take(64)) },
                    onShapeChange = { state = state.copy(shape = it) },
                    onColorChange = { state = state.copy(color = it) },
                    onAccess = {
                        if(state.chatOnly) startActivity(Intent(this,ComposeChatActivity::class.java).putExtra("thread",threadId).putExtra("studio",true))
                        else startActivity(Intent(this,ComposeSettingsActivity::class.java).putExtra("section",2))
                    },
                    onPickModel = {
                        if(state.relay || state.provider==null)
                            startActivity(Intent(this,ComposeSettingsActivity::class.java).putExtra("section",if(state.relay) 3 else 0))
                        else editing=true
                    },
                    onToggleVoice = { Prefs.setSpeakReplies(this, it); state = state.copy(speakReplies = it) },
                    onSave = {
                        val t = ChatStore.thread(this, threadId) ?: ChatStore.ensureRelay(this)
                        val hex = "#%06X".format(0xFFFFFF and state.color.toArgb())
                        ChatStore.updateThread(this, t.copy(title = state.name.trim().ifBlank { t.title }, shape = state.shape, color = hex, model = state.model ?: t.model))
                        if (threadId == "relay") { Prefs.setBotShape(this, state.shape); Prefs.setBotColor(this, hex) }
                        J.toast(this, "Saved"); finish()
                    },
                    onTalk = { startActivity(Intent(this, ComposeHomeActivity::class.java)) },
                    onBack = { finish() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        state=load().copy(name=state.name,shape=state.shape,color=state.color,model=state.model)
    }

    private fun load(): BotProfileUiState {
        val t = ChatStore.thread(this, threadId) ?: ChatStore.ensureRelay(this)
        val model = t.model
        return BotProfileUiState(t.title, t.shape, Color(CharacterFace.parseColor(t.color)),
            model.ifBlank { null }, AiProviders.getActive(this)?.name, Prefs.speakReplies(this),
            relay=threadId=="relay" && AiProviders.getMode(this)!=AiProviders.MODE_DIRECT,
            connected=BridgeService.isRunning && Prefs.connState(this)=="connected",
            chatOnly=Vault.prefs(this,"controls").getBoolean("chatOnly:$threadId",false),
            access=BridgeAccessibilityService.isConnected() && !Prefs.accessibilityPaused(this),
            defaultModel=AiProviders.getActiveModel(this))
    }
}


/* ------------------------- Compose dialogs ------------------------- */

@Composable
private fun ProviderDialogs(
    showAdd: Boolean, preset: AiProviders.Preset?, showModels: Boolean,
    models: List<String>, modelError: String?,
    onClose: () -> Unit,
    onPickPreset: (AiProviders.Preset) -> Unit,
    onSave: (String, String, String, String) -> Unit,
    onPickModel: (String) -> Unit,
) {
    if (showAdd) {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text("Add provider") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AiProviders.presets.forEach { p ->
                        Text(p.label, Modifier.fillMaxWidth().padding(vertical = 10.dp).clickable { onPickPreset(p) })
                    }
                }
            },
            confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
            containerColor = HermesColor.surfaceContainer,
        )
    }
    if (preset != null) {
        var name by remember(preset) { mutableStateOf(preset.label) }
        var url by remember(preset) { mutableStateOf(preset.baseUrl) }
        var key by remember(preset) { mutableStateOf("") }
        var client by remember(preset) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = onClose,
            properties=androidx.compose.ui.window.DialogProperties(securePolicy=androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
            title = { Text(preset.label) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(url, { url = it }, label = { Text("Base URL") }, singleLine = true,readOnly=AiProviders.isOAuth(preset.authType))
                    if (preset.authType == AiProviders.AUTH_OAUTH_NOUS) {
                        OutlinedTextField(client, { client = it }, label = { Text("Portal client ID") }, singleLine = true)
                    } else if (preset.authType == AiProviders.AUTH_API_KEY) {
                        OutlinedTextField(key, { key = it }, label = { Text("API key") },
                            visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { onSave(name, url, key, client) }) { Text("Save") } },
            dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
            containerColor = HermesColor.surfaceContainer,
        )
    }
    if (showModels) {
        androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
            androidx.compose.material3.Surface(
                modifier = Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.86f),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                color = HermesColor.surfaceContainer,
            ) {
                Column(Modifier.padding(18.dp)) {
                    Text("Choose a model", style = HermesType.title, color = HermesColor.ink)
                    Spacer(Modifier.height(10.dp))
                    var q by remember { mutableStateOf("") }
                    OutlinedTextField(
                        value = q, onValueChange = { q = it },
                        placeholder = { Text("Search or type a model id", color = HermesColor.dim) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                    )
                    Spacer(Modifier.height(8.dp))
                    if (modelError != null) {
                        Text("Fetch failed: $modelError", color = HermesColor.error, style = HermesType.caption)
                    } else if (models.isEmpty()) {
                        Text("Fetching…", color = HermesColor.mute)
                    }
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                        val filtered = models.filter { q.isBlank() || it.contains(q, true) }
                        if (q.isNotBlank() && filtered.isEmpty()) {
                            item {
                                Text("Use custom model: $q", Modifier.fillMaxWidth().padding(vertical = 12.dp)
                                    .clickable { onPickModel(q) }, color = HermesColor.accent2)
                            }
                        }
                        items(filtered.size) { i ->
                            val m = filtered[i]
                            Text(m, Modifier.fillMaxWidth().padding(vertical = 10.dp).clickable { onPickModel(m) },
                                color = HermesColor.body, style = HermesType.body)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = onClose, modifier = Modifier.align(androidx.compose.ui.Alignment.End)) { Text("Close") }
                }
            }
        }
    }
}


@Composable
private fun GuideDialog(onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prompt = """
Set up my personal Hermes Bridge from https://github.com/akborana3/hermes-bridge using skills/hermes-bridge/SKILL.md. Inspect the existing relay first. Keep existing credentials. If needed let me enter the phone token privately on the host. Start the loopback relay, check authenticated status, use my approved HTTPS proxy and give me the wss:// address ending in /phone. Wait for pairing, verify ping, then connect my Hermes agent. Never print tokens or send a real message during testing.
""".trimIndent()
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.8f),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
            color = HermesColor.surfaceContainer,
        ) {
            Column(Modifier.padding(18.dp)) {
                Text("Relay setup guide", style = HermesType.title, color = HermesColor.ink)
                Spacer(Modifier.height(8.dp))
                androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f)) {
                    item { Text(prompt, style = HermesType.body, color = HermesColor.body) }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.Button(onClick = {
                        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("setup", prompt))
                    }) { Text("Copy prompt") }
                    androidx.compose.material3.TextButton(onClick = {
                        val i = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "text/plain"; putExtra(android.content.Intent.EXTRA_TEXT, prompt)
                        }
                        ctx.startActivity(android.content.Intent.createChooser(i, "Share setup"))
                    }) { Text("Share") }
                    androidx.compose.material3.TextButton(onClick = onClose) { Text("Close") }
                }
            }
        }
    }
}
