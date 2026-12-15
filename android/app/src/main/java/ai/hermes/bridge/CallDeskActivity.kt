package ai.hermes.bridge

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.theme.HermesColor as C
import ai.hermes.bridge.ui.theme.HermesType as T
import ai.hermes.bridge.ui.theme.HermesTheme
import kotlinx.coroutines.delay

class CallDeskActivity : ComponentActivity() {
    private lateinit var speaker:SpeakerSession
    private var revision by mutableIntStateOf(0)
    private var note by mutableStateOf("")
    override fun onCreate(b:Bundle?) {
        super.onCreate(b)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        speaker=SpeakerSession(this)
        setContent {
            HermesTheme {
                var voice by remember { mutableStateOf(false) }
                Surface(Modifier.fillMaxSize(),color=C.bg) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text("Phone calls",Modifier.weight(1f),style=T.display,color=C.ink)
                            TextButton(onClick={finish()}) { Text("Close",color=C.warm) }
                        }
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            FilterChip(!voice,{speaker.stop();voice=false},{Text("This phone")})
                            FilterChip(voice,{voice=true},{Text("Second phone")})
                        }
                        key(revision) { if(voice) speakerPanel() else calls() }
                    }
                }
            }
        }
    }
    @Composable
    private fun panel(name:String,content:@Composable ColumnScope.()->Unit) {
        Surface(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.large,color=C.stepBg) {
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text(name,style=T.title,color=C.ink)
                content()
            }
        }
    }
    @Composable private fun help(s:String) { Text(s,style=T.body,color=C.body) }
    @Suppress("DEPRECATION")
    @Composable private fun calls() {
        var target by remember { mutableStateOf("") }
        var channel by remember { mutableStateOf("SIM") }
        val direct=AiProviders.getMode(this)==AiProviders.MODE_DIRECT
        panel("Start a voice call") {
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp),modifier=Modifier.fillMaxWidth()) {
                listOf("SIM","WhatsApp","Telegram").forEach { name ->
                    FilterChip(channel==name,{channel=name},{Text(name,style=T.label)})
                }
            }
            val app=channel!="SIM"
            OutlinedTextField(target,{ target=it.take(100) },Modifier.fillMaxWidth(),singleLine=true,
                label={Text(if(app) "Exact chat name" else "Contact or phone number")})
            if(app) help("Hermes checks the chat title and taps a visible voice call button once. The app may ask you to confirm.")
            if(!direct) help("Switch to Direct on the home screen to use local commands.")
            if(app && !BridgeAccessibilityService.isConnected()) {
                TextButton(onClick={startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}) { Text("Enable Accessibility") }
            }
            Button(enabled=direct && target.isNotBlank(),onClick={
                val name=target.trim()
                val command=if(app) channel+" call "+name else "Call "+name
                val valid=if(app) NativeTask.parse(command)==NativeTask(channel.lowercase(),name)
                    else PersonalTask.parse(command)==PersonalTask(PersonalTask.Kind.CALL,name)
                if(valid) startActivity(Intent(this@CallDeskActivity,ComposeChatActivity::class.java).putExtra("local_command",command))
                else note="Enter one exact name or SIM number."
            }) { Text("Call via "+channel) }
            if(note.isNotBlank()) Text(note,color=C.warm,style=T.label)
        }
        panel("Incoming calls") {
            var answerNote by remember { mutableStateOf("") }
            if(!AssistantTools.allowed(this@CallDeskActivity,Manifest.permission.ANSWER_PHONE_CALLS)) {
                TextButton(onClick={requestPermissions(arrayOf(Manifest.permission.ANSWER_PHONE_CALLS),11)}) { Text("Enable SIM answering") }
            } else OutlinedButton(onClick={
                answerNote=runCatching {
                    check(!ActionGate.paused.value)
                    requireNotNull(getSystemService(android.telecom.TelecomManager::class.java)).acceptRingingCall()
                    "Answer requested. Check the phone app."
                }.getOrElse { "Use your phone’s call screen." }
            }) { Text("Answer ringing phone") }
            help("For app calls, allow notification access and select the app in Studio → App access. Answer appears only for a supported incoming call notification.")
            if(!NotificationCatcher.isConnected()) TextButton(onClick={startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))}) { Text("Notification access") }
            var incoming by remember { mutableStateOf(emptyMap<String,()->Boolean>()) }
            LaunchedEffect(Unit) {
                while(true) {
                    incoming=listOf("WhatsApp","Telegram").mapNotNull { app->
                        NotificationCatcher.answerButton(Integrations.packageFor(app))?.let { app to it }
                    }.toMap()
                    delay(1100)
                }
            }
            incoming.forEach { (app,answer) ->
                Button(onClick={answerNote=if(answer()) "Answer requested in "+app else "Call changed. Use the call screen."}) { Text("Answer "+app) }
            }
            if(answerNote.isNotBlank()) Text(answerNote,style=T.label,color=C.warm)
        }
        help("Android keeps live call audio in the calling app. For spoken replies, turn on speakerphone and open Second phone on another Android nearby.")
    }
    @Composable private fun speakerPanel() {
        val active=speaker.active
        val provider=AiProviders.getActive(this)
        val model=AiProviders.getActiveModel(this)
        val mic=AssistantTools.allowed(this,Manifest.permission.RECORD_AUDIO)
        var hindi by remember { mutableStateOf(true) }
        var goal by remember { mutableStateOf("") }
        panel("Speakerphone assistant") {
            help("Use this device beside a different phone on speaker. Keep this page open in a quiet room. Stop when the call ends.")
            if(!active) {
                help("Speech recognition may use an online service. Conversation text goes to your selected AI provider and may incur charges. No phone tools or chat history are shared.")
                Text((provider?.name ?: "Select a provider in Settings")+" · "+model,color=C.warm,style=T.label)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    FilterChip(hindi,{hindi=true},{ Text("हिन्दी") })
                    FilterChip(!hindi,{hindi=false},{ Text("English") })
                }
                OutlinedTextField(goal,{goal=it.take(280)},Modifier.fillMaxWidth(),label={Text("Purpose, e.g. arrange a meeting")})
                if(!mic) TextButton(onClick={requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),12)}) { Text("Allow microphone") }
            }
            Text(speaker.status,color=if(active) C.lime else C.warm,style=T.bodyMedium)
            if(speaker.last.isNotEmpty()) help(speaker.last)
            if(!active) Button(enabled=mic && provider!=null && model.isNotBlank(),onClick={speaker.introduce(hindi,goal)}) { Text("Introduce Hermes aloud") }
            if(speaker.awaiting) Button(onClick={speaker.begin()}) { Text("Caller agreed · start listening") }
            if(active) OutlinedButton(onClick={speaker.stop()}) { Text("Stop assistant",color=C.error) }
        }
        if(!active && speaker.request.isNotBlank()) panel("Caller request") {
            help("Check the caller’s words. Edit in chat before submitting.")
            help(speaker.request)
            TextButton(onClick={startActivity(Intent(this@CallDeskActivity,ComposeChatActivity::class.java).putExtra("suggestion",speaker.request))}) {Text("Review in chat")}
            TextButton(onClick={speaker.clear()}) {Text("Discard")}
        }
    }
    override fun onResume(){super.onResume();revision++}
    override fun onPause(){speaker.stop();super.onPause()}
    override fun onDestroy(){speaker.release();super.onDestroy()}
}
