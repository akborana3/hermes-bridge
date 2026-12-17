package ai.hermes.bridge

import android.content.Intent
import android.os.Bundle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import ai.hermes.bridge.ui.screens.JellyIntro
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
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
    private var foreground by mutableStateOf(false)
    // Count completed frames, including time in the GPU queue. A slow graphics
    // driver can miss deadlines even when the UI thread gets regular callbacks.
    private var reduceIdle by mutableStateOf(false)
    private var overBudget=0
    private val frameMonitor=android.view.Window.OnFrameMetricsAvailableListener { _,m,_ ->
        if(foreground && !reduceIdle && m.getMetric(android.view.FrameMetrics.FIRST_DRAW_FRAME)==0L) {
            val cost=m.getMetric(android.view.FrameMetrics.TOTAL_DURATION)
            overBudget=if(cost>35_000_000L) overBudget+1 else (overBudget-2).coerceAtLeast(0)
            if(overBudget>=10) reduceIdle=true
        }
    }
    private var revision by mutableStateOf(0)
    private val watcher:(String)->Unit={ id -> if(id=="relay") runOnUiThread { revision++ } }
    private companion object { var opened=false }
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

    // Text and speech use the same owner-only router and permission prompts as chat.
    private fun sendVoice(text:String) {
        if(text.isBlank()) return
        draft=""
        startActivity(Intent(this,ComposeChatActivity::class.java).putExtra("local_command",text.trim()))
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<String>, g: IntArray) {
        super.onRequestPermissionsResult(code, p, g)
        if (code == 11 && g.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) startVoice()
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        J.loadFonts(this)
        window.statusBarColor = J.bg
        window.navigationBarColor = J.bg
        try {
        setContent {
            HermesTheme {
                var intro by rememberSaveable { mutableStateOf(!opened) }
                var loaded by remember { mutableStateOf(false) }
                LaunchedEffect(foreground,revision) {
                    if(foreground) {
                        state=withContext(Dispatchers.IO) { homeState() }
                        loaded=true
                        // Chat changes are pushed. Only lightweight runtime flags need periodic refresh.
                        while(true) {
                            delay(750)
                            val connected=BridgeService.isRunning && Prefs.connState(this@ComposeHomeActivity)=="connected"
                            val connection=if(state.mode=="DIRECT") state.connection else if(connected) "CONNECTED" else "OFFLINE"
                            val action=runtimeState()
                            if(state.agentState!=action || state.connection!=connection)
                                state=state.copy(agentState=action,connection=connection)
                        }
                    }
                }
                if(intro) JellyIntro(loaded) { intro=false;opened=true }
                else HomeScreen(
                    foreground=foreground && !reduceIdle,
                    onStudio={startActivity(Intent(this,ComposeChatActivity::class.java)
                        .putExtra("thread","relay").putExtra("studio",true))},
                    state = if(listening) state.copy(agentState="LISTENING") else state,
                    draft = draft,
                    onLive = { startActivity(Intent(this,LiveActivity::class.java)) },
                    onCalls = { startActivity(Intent(this,CallDeskActivity::class.java)) },
                    onDraftChange = { draft = it },
                    onTapFace = { if (listening) { recognizer?.stopListening(); listening = false; state = state.copy(agentState = "IDLE") } else startVoice() },
                    onSend = { sendVoice(it) },
                    onOpenThread = { startActivity(Intent(this, ComposeChatActivity::class.java).putExtra("thread", "relay")) },
                    onOpenThreadLongPress = { startActivity(Intent(this, ComposeChatsActivity::class.java)) },
                    onSetMode = { m ->
                        AiProviders.setMode(this, if (m == "DIRECT") AiProviders.MODE_DIRECT else AiProviders.MODE_RELAY)
                        state=state.copy(mode=m)
                        revision++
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

    override fun onResume() {
        super.onResume()
        foreground=true
        overBudget=0
        window.addOnFrameMetricsAvailableListener(frameMonitor,android.os.Handler(mainLooper))
        revision++
        ChatState.watch(watcher)
    }
    override fun onPause() {
        foreground=false
        window.removeOnFrameMetricsAvailableListener(frameMonitor)
        listening=false
        ChatState.unwatch(watcher)
        try { recognizer?.cancel() } catch (_: Exception) {}
        super.onPause()
    }
    override fun onDestroy() { try { recognizer?.destroy() } catch (_: Exception) {}; super.onDestroy() }

    private fun runtimeState()=when {
        SpeechOutput.speaking -> "SPEAKING"
        PhoneAgent.running || BridgeRuntime.commandRunning || RelayProgress.pending -> "PROCESSING"
        BridgeRuntime.listening -> "LISTENING"
        else -> "IDLE"
    }

    private fun homeState(): HomeUiState {
        val agent=runtimeState()
        val hour = java.time.LocalTime.now().hour
        val greeting = when {
            hour < 5 -> "Hello, night owl"
            hour < 12 -> "Good morning"
            hour < 17 -> "Good afternoon"
            hour < 22 -> "Good evening"
            else -> "Good night"
        }
        val t = ChatStore.thread(this, "relay") ?: ChatStore.ensureRelay(this)
        return HomeUiState(
            mode = if (AiProviders.getMode(this) == AiProviders.MODE_DIRECT) "DIRECT" else "RELAY",
            connection = if (AiProviders.getMode(this)==AiProviders.MODE_DIRECT) { if (PhoneAgent.hasProvider(this)) "CONNECTED" else "OFFLINE" } else if(BridgeService.isRunning) Prefs.connState(this).uppercase() else "OFFLINE",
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
