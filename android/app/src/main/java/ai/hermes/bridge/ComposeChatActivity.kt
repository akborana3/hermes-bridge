package ai.hermes.bridge

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import ai.hermes.bridge.ui.components.ToolStep
import ai.hermes.bridge.ui.screens.ChatHeaderState
import ai.hermes.bridge.ui.screens.ChatMessage
import ai.hermes.bridge.ui.screens.ChatScreen
import ai.hermes.bridge.ui.theme.HermesTheme

/** Compose chat thread wired to ChatStore + the same send/approval pipeline. */
class ComposeChatActivity : ComponentActivity() {
    private lateinit var threadId: String
    private val handler = Handler(Looper.getMainLooper())
    private var messages by mutableStateOf<List<ChatMessage>>(emptyList())
    private var draft by mutableStateOf("")
    private var awaiting by mutableStateOf(false)
    private var awaitingSince by mutableStateOf(0L)
    private var recognizer: SpeechRecognizer? = null
    private var showRename by mutableStateOf(false)
    private var header by mutableStateOf(ChatHeaderState("Hermes", "circle", androidx.compose.ui.graphics.Color(0xFFFF5A36), "Offline"))
    private val watcher: (String) -> Unit = { if (it == threadId) handler.post { reload() } }
    private val tick = object : Runnable {
        override fun run() { updateHeader(); handler.postDelayed(this, 1200) }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        J.loadFonts(this)
        threadId = intent.getStringExtra("thread") ?: "relay"
        window.statusBarColor = J.bg
        window.navigationBarColor = J.bg
        reload()
        setContent {
            HermesTheme {
                if (showRename) {
                    var name by remember { mutableStateOf((ChatStore.thread(this, threadId)?.title) ?: "") }
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { showRename = false },
                        title = { androidx.compose.material3.Text("Rename chat") },
                        text = { androidx.compose.material3.OutlinedTextField(name, { name = it }, singleLine = true) },
                        confirmButton = { androidx.compose.material3.TextButton(onClick = {
                            ChatStore.rename(this, threadId, name.ifBlank { "Chat" }); showRename = false; reload()
                        }) { androidx.compose.material3.Text("Save") } },
                        dismissButton = { androidx.compose.material3.TextButton(onClick = { showRename = false }) { androidx.compose.material3.Text("Cancel") } },
                    )
                }
                ChatScreen(
                    header = header,
                    messages = messages,
                    draft = draft,
                    onDraftChange = { draft = it },
                    onSend = { text ->
                        if (text.isBlank()) return@ChatScreen
                        val body = text.trim()
                        draft = ""
                        ChatRecorder.user(this@ComposeChatActivity, threadId, body)
                        awaiting = true
                        awaitingSince = System.currentTimeMillis()
                        ChatState.runThread = threadId
                        // Single real tool-capable loop: relay mode does not silently
                        // send a one-shot string to Hermes' chat responder anymore.
                        // Both modes use the selected provider + native PhoneAgent tools.
                        val direct = AiProviders.getMode(this@ComposeChatActivity) == AiProviders.MODE_DIRECT
                        if (!PhoneAgent.hasProvider(this@ComposeChatActivity)) {
                            awaiting = false
                            ChatRecorder.note(this@ComposeChatActivity, threadId,
                                "Agent needs a provider + model. Open Settings → AI Control, select provider/model, then retry.")
                        } else {
                            if (!direct && !BridgeService.isRunning) BridgeUi.connect(this@ComposeChatActivity)
                            PhoneAgent.runFor(threadId, body, this@ComposeChatActivity) {
                                awaiting = false; ChatState.runThread = null; reload()
                            }
                        }
                        reload()
                    },
                    onAttach = { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 42) },
                    onMicToggle = { startVoice() },
                    onApprove = { id -> resolve(id, true) },
                    onDeny = { id -> resolve(id, false) },
                    onBack = { finish() },
                    onOpenProfile = { startActivity(Intent(this, ComposeBotProfileActivity::class.java).putExtra("thread", threadId)) },
                    onRename = { showRename = true },
                    onClear = { ChatStore.clear(this, threadId); reload() },
                    onToggleVoice = {
                        Prefs.setSpeakReplies(this, !Prefs.speakReplies(this)); updateHeader()
                    },
                    onOpenToolsHelp = { startActivity(Intent(this, ComposeSettingsActivity::class.java)) },
                )
            }
        }
    }

    private fun resolve(id: String, allow: Boolean) {
        val ok = PhoneAgent.resolveApproval(id, allow) || BridgeService.sendApprovalResponse(id, allow)
        if (ok) ChatStore.updateMessage(this, "a-$id", status = if (allow) "allowed" else "denied")
        reload()
    }

    private fun startVoice() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 12); return
        }
        if (recognizer == null) recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { r ->
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rms: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(e: Int) { J.toast(this@ComposeChatActivity, "Voice error") }
                override fun onResults(r: Bundle?) {
                    val t = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (t.isNotBlank()) draft = t
                }
                override fun onPartialResults(r: Bundle?) {}
                override fun onEvent(t: Int, p: Bundle?) {}
            })
        }
        recognizer!!.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
    }

    override fun onDestroy() { try { recognizer?.destroy() } catch (_: Exception) {}; super.onDestroy() }

    private fun updateHeader() {
        val t = ChatStore.thread(this, threadId) ?: return
        val connected = Prefs.connState(this) == "connected"
        val last = ChatStore.messages(this, threadId, 3).lastOrNull()
        if (awaiting && last != null && last.role == ChatStore.ROLE_USER && System.currentTimeMillis() - awaitingSince > 120_000L) {
            awaiting = false
            ChatRecorder.note(this, threadId, "Task timed out. Check relay connection, then retry.")
        } else if (last != null && (last.role == ChatStore.ROLE_BOT || last.role == ChatStore.ROLE_SYSTEM)) {
            awaiting = false
        }
        val working = PhoneAgent.running || BridgeRuntime.commandRunning || awaiting
        header = ChatHeaderState(
            name = t.title,
            shape = t.shape,
            color = androidx.compose.ui.graphics.Color(CharacterFace.parseColor(t.color)),
            liveStatus = when {
                working -> {
                    val latest = ChatStore.messages(this, threadId, 20).lastOrNull { it.role == ChatStore.ROLE_TOOL }
                    when {
                        !connected && AiProviders.getMode(this) != AiProviders.MODE_DIRECT -> "Relay offline · retry needed"
                        latest?.status == JauntyEvents.STATUS_RUNNING -> "Running · ${latest.text.ifBlank { latest.extra }}"
                        awaiting && System.currentTimeMillis() - awaitingSince < 5000 -> "Thinking…"
                        else -> "Working…"
                    }
                }
                !connected -> "Offline"
                AiProviders.getMode(this) == AiProviders.MODE_DIRECT -> if (AiProviders.getActiveModel(this).isBlank()) "No model" else "Online"
                connected -> "Online"
                else -> "Offline"
            },
        )
    }

    private fun reload() {
        updateHeader()
        val msgs = ChatStore.messages(this, threadId, 300)
        val out = ArrayList<ChatMessage>()
        var i = 0
        while (i < msgs.size) {
            val m = msgs[i]
            when {
                m.role == ChatStore.ROLE_TOOL -> {
                    val steps = ArrayList<ToolStep>()
                    var j = i
                    while (j < msgs.size && msgs[j].role == ChatStore.ROLE_TOOL) {
                        val s = msgs[j]
                        steps.add(ToolStep(s.id, s.extra.ifBlank { "tool" }, s.text.ifBlank { s.extra }, s.status.ifBlank { "done" }, s.detail))
                        j++
                    }
                    val status = when {
                        steps.any { it.status == "running" } -> "running"
                        steps.any { it.status == "error" } -> "error"
                        else -> "done"
                    }
                    val secs = ((msgs[j - 1].ts - msgs[i].ts) / 100.0)
                    out.add(ChatMessage.Task(msgs[i].id, steps, "%.1fs".format(secs.coerceAtLeast(0.1)), status))
                    i = j
                }
                m.kind == ChatStore.MSG_APPROVAL -> {
                    out.add(ChatMessage.Approval(m.id, m.text, m.detail, m.extra))
                    i++
                }
                m.role == ChatStore.ROLE_USER -> { out.add(ChatMessage.User(m.id, m.text)); i++ }
                m.role == ChatStore.ROLE_SYSTEM -> { out.add(ChatMessage.Note(m.id, m.text)); i++ }
                else -> { out.add(ChatMessage.Assistant(m.id, m.text)); i++ }
            }
        }
        messages = out
    }

    override fun onResume() { super.onResume(); ChatState.openThread = threadId; ChatStore.markRead(this, threadId); ChatState.watch(watcher); handler.post(tick); reload() }
    override fun onPause() {
        super.onPause(); ChatState.openThread = null; ChatState.unwatch(watcher); handler.removeCallbacks(tick)
    }

    @Deprecated("Activity result API")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code == 42 && result == RESULT_OK && data?.data != null) {
            var name = "Attachment"
            try {
                contentResolver.query(data.data!!, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) name = c.getString(0) ?: name
                }
            } catch (_: Exception) {}
            draft = (draft + "\n\n[attached: $name]").trim()
        }
    }
}
