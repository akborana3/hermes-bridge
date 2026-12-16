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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import ai.hermes.bridge.ui.screens.HomeScreen
import ai.hermes.bridge.ui.screens.HomeUiState
import ai.hermes.bridge.ui.theme.HermesColor
import ai.hermes.bridge.ui.theme.HermesTheme

/**
 * Compose home screen (new design). Bridges the stateless [HomeScreen] to the
 * existing relay/direct pipeline — no business logic lives here beyond mapping
 * state and forwarding actions to the same APIs the classic screen uses.
 */
class ComposeHomeActivity : ComponentActivity() {
    private val handler = Handler(Looper.getMainLooper())
    // NOTE: never touch Context in a property initializer — it runs before the
    // Activity is attached and Prefs would get a null Context (crash on launch).
    private var state by mutableStateOf(
        HomeUiState("RELAY", "OFFLINE", "IDLE", "", "circle",
            androidx.compose.ui.graphics.Color(0xFFFF5A36), "Hermes", "Your agent on the relay", 0)
    )
    private var draft by mutableStateOf("")
    private var recognizer: SpeechRecognizer? = null
    private var listening by mutableStateOf(false)

    private fun startVoice() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 11); return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { J.toast(this, "Speech recognition unavailable"); return }
        recognizer?.destroy()
        recognizer = (SpeechChoice.create(this) ?: return).also { r ->
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p: Bundle?) { listening = true; state = state.copy(agentState = "LISTENING") }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rms: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() { listening = false; state = state.copy(agentState = "IDLE") }
                override fun onError(e: Int) { listening = false; state = state.copy(agentState = "IDLE") }
                override fun onResults(r: Bundle?) {
                    listening = false; state = state.copy(agentState = "IDLE")
                    val t = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (t.isNotBlank()) { draft = t; /* auto-send like the classic screen */ sendVoice(t) }
                }
                override fun onPartialResults(r: Bundle?) {}
                override fun onEvent(t: Int, p: Bundle?) {}
            })
        }
        state = state.copy(agentState = "LISTENING")
        recognizer!!.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
    }

    private fun openLocalTask(text: String): Boolean {
        if(AiProviders.getMode(this)==AiProviders.MODE_DIRECT && (PhoneAgent.running || ActionGate.paused.value)) {
            if(EngineRules.isStop(text)) { ActionGate.stop(); draft="" }
            else if(TaskShelf.add(this,"relay",text)) { draft=""; J.toast(this,"Queued · open Live & tasks") }
            else J.toast(this,"Check your tasks")
            return true
        }
        if (AiProviders.getMode(this) != AiProviders.MODE_DIRECT || (Instant.parse(text)==null && NativeTask.parse(text)==null && !NativeTask.retry(text) && PersonalTask.parse(text)==null && LocalShortcut.parse(text)==null)) return false
        draft=""
        startActivity(Intent(this, ComposeChatActivity::class.java).putExtra("local_command",text))
        return true
    }

    private fun sendVoice(text: String) {
        if (openLocalTask(text)) return
        ChatRecorder.user(this, "relay", text)
        if (AiProviders.getMode(this) == AiProviders.MODE_DIRECT) PhoneAgent.runFor("relay", text, this)
        else if (!BridgeService.sendPhoneMessage(text)) ChatRecorder.note(this, "relay", "Relay not connected.")
        draft = ""
        openConversation()
    }

    private fun openConversation() { startActivity(Intent(this, ComposeChatActivity::class.java).putExtra("thread", "relay")) }

    override fun onRequestPermissionsResult(code: Int, p: Array<String>, g: IntArray) {
        super.onRequestPermissionsResult(code, p, g)
        if (code == 11 && g.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) startVoice()
    }

    private val tick = object : Runnable {
        override fun run() { state = homeState(); handler.postDelayed(this, 900) }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        J.loadFonts(this)
        state = homeState()
        window.statusBarColor = J.bg
        window.navigationBarColor = J.bg
        try {
        setContent {
            HermesTheme {
                HomeScreen(
                    state = state,
                    draft = draft,
                    onLive = { startActivity(Intent(this,LiveActivity::class.java)) },
                    onCalls = { startActivity(Intent(this,CallDeskActivity::class.java)) },
                    onDraftChange = { draft = it },
                    onTapFace = { if (listening) { recognizer?.stopListening(); listening = false; state = state.copy(agentState = "IDLE") } else startVoice() },
                    onSend = { text ->
                        if (text.isNotBlank() && !openLocalTask(text)) {
                            draft = ""
                            ChatRecorder.user(this, "relay", text.trim())
                            if (AiProviders.getMode(this) == AiProviders.MODE_DIRECT) {
                                PhoneAgent.runFor("relay", text.trim(), this)
                            } else if (!BridgeService.sendPhoneMessage(text.trim())) {
                                ChatRecorder.note(this, "relay", "Relay not connected. Open Settings → Connect.")
                            }
                            openConversation()
                        }
                    },
                    onOpenThread = { startActivity(Intent(this, ComposeChatActivity::class.java).putExtra("thread", "relay")) },
                    onOpenThreadLongPress = { startActivity(Intent(this, ComposeChatsActivity::class.java)) },
                    onSetMode = { m ->
                        AiProviders.setMode(this, if (m == "DIRECT") AiProviders.MODE_DIRECT else AiProviders.MODE_RELAY)
                        state = homeState()
                    },
                    onOpenSettings = { startActivity(Intent(this, ComposeSettingsActivity::class.java)) },
                    onOpenChats = { startActivity(Intent(this, ComposeChatsActivity::class.java)) },
                    onAttach = { startActivity(Intent(this, ComposeChatActivity::class.java).putExtra("attach",true)) },
                )
            }
        }
        } catch (t: Throwable) {
            // Never let the new home kill the app: fall back to the classic screen.
            ChatRecorder.note(this, "relay", "New home UI failed: ${t.javaClass.simpleName}: ${t.message}")
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }
    }

    override fun onResume() { super.onResume(); handler.post(tick) }
    override fun onPause() { handler.removeCallbacks(tick); try { recognizer?.cancel() } catch (_: Exception) {}; super.onPause() }
    override fun onDestroy() { try { recognizer?.destroy() } catch (_: Exception) {}; super.onDestroy() }

    private fun homeState(): HomeUiState {
        val connected = Prefs.connState(this) == "connected"
        val running = PhoneAgent.running || BridgeRuntime.commandRunning
        val agent = when {
            SpeechOutput.speaking -> "SPEAKING"
            running -> "PROCESSING"
            BridgeRuntime.listening -> "LISTENING"
            !connected && AiProviders.getMode(this) != AiProviders.MODE_DIRECT -> "ERROR"
            else -> "IDLE"
        }
        val hour = java.time.LocalTime.now().hour
        val greeting = when {
            hour < 5 -> "Late night"
            hour < 12 -> "Good morning"
            hour < 17 -> "Good afternoon"
            hour < 22 -> "Good evening"
            else -> "Good night"
        }
        val t = ChatStore.thread(this, "relay") ?: ChatStore.ensureRelay(this)
        return HomeUiState(
            mode = if (AiProviders.getMode(this) == AiProviders.MODE_DIRECT) "DIRECT" else "RELAY",
            connection = if (AiProviders.getMode(this)==AiProviders.MODE_DIRECT) { if (PhoneAgent.hasProvider(this)) "CONNECTED" else "OFFLINE" } else Prefs.connState(this).uppercase(),
            agentState = agent,
            greeting = greeting,
            botShape = t.shape,
            botColor = androidx.compose.ui.graphics.Color(CharacterFace.parseColor(t.color)),
            lastThreadTitle = t.title,
            lastThreadPreview = t.lastText.ifBlank { "Your agent on the relay" },
            lastThreadUnread = t.unread,
        )
    }
}
