package ai.hermes.bridge

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.*
import android.speech.*
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.theme.HermesColor as H
import ai.hermes.bridge.ui.theme.HermesTheme
import ai.hermes.bridge.ui.theme.HermesType as T

internal object SpeechChoice {
    fun available(ctx:Context)=Build.VERSION.SDK_INT>=31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)
    fun create(ctx:Context):SpeechRecognizer? {
        val offline=Vault.prefs(ctx,"controls").getBoolean("localVoice",false)
        val engine=runCatching {
            if(!offline) SpeechRecognizer.createSpeechRecognizer(ctx)
            else if(Build.VERSION.SDK_INT>=31 && available(ctx)) SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
            else null
        }.getOrNull()
        if(engine==null) J.toast(ctx,"Speech service unavailable. Check offline languages.")
        return engine
    }
}

/** The microphone belongs to this visible window. Returning to the other app ends capture. */
class LivePromptActivity:ComponentActivity(),RecognitionListener {
    private val thread by lazy { intent.getStringExtra("thread") ?: "relay" }
    private val pkg by lazy { intent.getStringExtra("target").orEmpty() }
    private var line by mutableStateOf("")
    private var listening by mutableStateOf(false)
    private var tip by mutableStateOf("")
    private var voice:SpeechRecognizer?=null
    private var wasRunning=false
    private var released=false
    private var wasPaused=false
    private var autocue=false
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        if(!LiveBubble.active(thread)) { finish();return }
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.WRAP_CONTENT)
        line=intent.getStringExtra("command").orEmpty()
        wasRunning=PhoneAgent.running && ChatState.runThread==thread
        wasPaused=ActionGate.paused.value
        if(wasRunning) ActionGate.paused.value=true
        setContent {
            HermesTheme {
                Surface(color=H.surface,shape=MaterialTheme.shapes.large) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        Text(if(wasRunning) "Task paused" else "Live command",style=T.title,color=H.ink)
                        Text(pkg.ifBlank { "Waiting for a visible app" },style=T.caption,color=H.mute)
                        OutlinedTextField(line,{line=it.take(2000)},modifier=Modifier.fillMaxWidth(),maxLines=4,label={Text("Command or button label")})
                        if(tip.isNotBlank()) Text(tip,style=T.label,color=H.lime)
                        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            Button(enabled=line.isNotBlank() && !listening,onClick={send(line)}) { Text(if(wasRunning) "Replace task" else "Run") }
                            TextButton(onClick={if(listening) voice?.stopListening() else startVoice()}) {Text(if(listening) "Finish" else "Speak")}
                            TextButton(onClick={finish()}) { Text(if(wasRunning) "Resume" else "Back") }
                        }
                        if(!wasRunning) {
                            Text("Guide highlights an exact label. Teach saves only the next navigation button you tap within 20 seconds. No typed text.",style=T.label,color=H.body)
                            Row {
                                TextButton(enabled=line.isNotBlank(),onClick={send("guide "+line)}) {Text("Guide")}
                                TextButton(onClick={
                                    if(LiveBubble.arm(this@LivePromptActivity,thread,pkg)) finish()
                                    else tip="Choose a permitted app first."
                                }) {Text("Teach one tap")}
                            }
                        }
                        TextButton(onClick={released=true;ActionGate.stop();LiveBubble.close();finish()}) {Text("Stop session",color=H.error)}
                    }
                }
            }
        }
        if(intent.getBooleanExtra("voice",false)) window.decorView.post { if(!isFinishing) startVoice() }
    }
    private fun send(command:String) {
        if(released || command.isBlank()) return
        val app=applicationContext
        val id=thread
        val target=pkg
        released=true
        if(EngineRules.isStop(command)) { ActionGate.stop();LiveBubble.close();finish();return }
        if(wasRunning) { ActionGate.stop() }
        val started=SystemClock.elapsedRealtime()
        val main=Handler(Looper.getMainLooper())
        finish()
        main.postDelayed(object:Runnable {
            override fun run() {
                if(!LiveBubble.active(id)) return
                if(PhoneAgent.running || BridgeAccessibilityService.foreground()!=target) {
                    if(SystemClock.elapsedRealtime()-started<4000) main.postDelayed(this,120)
                    else J.toast(app,"Screen changed or busy. Command cancelled.")
                    return
                }
                if(wasRunning || wasPaused) ActionGate.paused.value=false
                TaskShelf.dispatch(app,id,command.trim())
            }
        },350)
    }
    private fun startVoice() {
        if(!AssistantTools.allowed(this,Manifest.permission.RECORD_AUDIO)) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),44); return
        }
        voice?.destroy()
        val r=SpeechChoice.create(this) ?: return
        voice=r;r.setRecognitionListener(this)
        listening=true
        autocue=intent.getBooleanExtra("voice",false) && !wasRunning
        tip=if(autocue) "Listening · scroll, Back, Home and Guide run on final speech" else "Listening · review before running"
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true))
    }
    override fun onRequestPermissionsResult(code:Int,p:Array<String>,g:IntArray) {
        super.onRequestPermissionsResult(code,p,g)
        if(code==44 && AssistantTools.allowed(this,Manifest.permission.RECORD_AUDIO)) startVoice()
    }
    private fun heard(data:Bundle?)=data?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
    override fun onPartialResults(data:Bundle?) {
        if(!listening) return
        val s=heard(data)
        if(s.isBlank()) return
        line=s
        if(EngineRules.isStop(s)) { send("stop");return }
        val preview=EngineRules.speechPreview(s)
        if(preview.isNotEmpty()) tip="Preparing · "+preview
    }
    override fun onResults(data:Bundle?) {
        if(!listening) return
        listening=false;line=heard(data);tip="Review the command"
        if(EngineRules.isStop(line) || (autocue && Instant.parse(line)?.action in setOf("scroll","press_key","guide"))) send(line)
    }
    override fun onError(e:Int) { listening=false;tip="Voice unavailable ($e). Type instead." }
    override fun onReadyForSpeech(data:Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onBufferReceived(buffer:ByteArray?) {}
    override fun onRmsChanged(rms:Float) {}
    override fun onEndOfSpeech() {}
    override fun onEvent(eventType:Int,p:Bundle?) {}
    override fun onPause() { listening=false;voice?.cancel();super.onPause() }
    override fun onDestroy() {
        voice?.destroy()
        if(!released && wasRunning && !wasPaused && !PhoneAgent.cancelled && LiveBubble.active(thread)) ActionGate.paused.value=false
        super.onDestroy()
    }
}
