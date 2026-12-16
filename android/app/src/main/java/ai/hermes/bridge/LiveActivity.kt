package ai.hermes.bridge

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.hermes.bridge.ui.theme.HermesColor as H
import ai.hermes.bridge.ui.theme.HermesTheme
import ai.hermes.bridge.ui.theme.HermesType as T
import kotlinx.coroutines.*
import org.json.*
import java.util.UUID

class LiveActivity:ComponentActivity() {
    private val thread by lazy { intent.getStringExtra("thread") ?: "relay" }
    private val prefs by lazy { Vault.prefs(this,"controls") }
    private val personal by lazy { Vault.prefs(this,"personal") }
    private var tick by mutableIntStateOf(0)
    private var tab by mutableIntStateOf(0)
    private fun toast(msg:String) = J.toast(this,msg)
    private fun direct()=thread!="relay" || AiProviders.getMode(this)==AiProviders.MODE_DIRECT
    override fun onCreate(b:Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        tab=intent.getIntExtra("tab",0).coerceIn(0,3)
        setContent {
            HermesTheme {
                LaunchedEffect(Unit) { while(true) { delay(1100); tick++ } }
                Surface(color=H.bg,modifier=Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().imePadding().padding(horizontal=16.dp)) {
                        Row(Modifier.fillMaxWidth().padding(vertical=14.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text("Live & tasks",Modifier.weight(1f),color=H.ink,style=T.display)
                            TextButton(onClick={finish()}) {Text("Done",color=H.warm)}
                        }
                        Row(Modifier.fillMaxWidth().background(H.surfaceContainer,RoundedCornerShape(16.dp)).padding(4.dp)) {
                            listOf("Live","Tasks","Teach","Setup").forEachIndexed { i,label ->
                                Box(Modifier.weight(1f).background(if(i==tab) H.raised else H.surfaceContainer,RoundedCornerShape(13.dp))
                                    .clickable {tab=i}.padding(vertical=12.dp),contentAlignment=Alignment.Center) {
                                    Text(label,color=if(tab==i) H.lime else H.body,style=T.label)
                                }
                            }
                        }
                        key(tab) {
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical=14.dp),
                                verticalArrangement=Arrangement.spacedBy(14.dp)) {
                                when(tab) {
                                    0 -> live()
                                    1 -> tasks()
                                    2 -> teach()
                                    else -> setup()
                                }
                                Spacer(Modifier.height(10.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    @Composable private fun panel(title:String,body:@Composable ColumnScope.()->Unit) {
        Column(Modifier.fillMaxWidth().background(H.surfaceContainer,RoundedCornerShape(22.dp)).padding(17.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(title,color=H.ink,fontSize=18.sp,fontWeight=FontWeight.SemiBold)
            body()
        }
    }
    @Composable private fun hint(msg:String) {Text(msg,color=H.body,style=T.body)}
    @Composable private fun chip(msg:String) { Text(msg,color=H.lime,style=T.label) }
    @Composable private fun control(label:String,enabled:Boolean=true,go:()->Unit) {
        Button(onClick=go,enabled=enabled,modifier=Modifier.fillMaxWidth(),
            colors=ButtonDefaults.buttonColors(containerColor=H.lime,contentColor=H.bg)) {Text(label)}
    }
    @Composable private fun link(label:String,enabled:Boolean=true,go:()->Unit) {
        TextButton(enabled=enabled,onClick=go) { Text(label,color=if(enabled) H.warm else H.mute) }
    }
    @Composable private fun toggle(label:String,value:Boolean,enabled:Boolean=true,change:(Boolean)->Unit) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(label,Modifier.weight(1f),style=T.body,color=H.ink)
            Switch(value,change,enabled=enabled)
        }
    }
    @Composable private fun running() {
        val paused=ActionGate.paused.value
        if(PhoneAgent.running || paused) panel(if(paused) "Paused" else "Running") {
            hint(ActionGate.activity.value)
            Row {
                link(if(paused) "Resume" else "Pause") {ActionGate.endSession();ActionGate.paused.value=!paused}
                link("Stop") {ActionGate.stop();LiveBubble.close()}
            }
        }
    }
    @Composable private fun live() {
        val pulse=tick
        val active=LiveBubble.active(thread)
        val access=BridgeAccessibilityService.isConnected() && !Prefs.accessibilityPaused(this)
        val chatOnly=prefs.getBoolean("chatOnly:$thread",false)
        running()
        panel("Control the app in front") {
            chip(if(active) "●  Live · on this phone" else if(access) "Accessibility connected" else "Accessibility required")
            hint("Start a 15-minute session, then open another app. Tap the floating button to give a command. Hold to speak, swipe sideways for tasks, or double-tap to stop.")
            hint("Screen text may go to your AI provider. Simple controls run locally. Locking the screen ends the bubble.")
            when {
                active -> control("End live session") { if(PhoneAgent.running) ActionGate.stop();LiveBubble.close();tick++ }
                !direct() -> hint("Switch to Direct on Home first.")
                chatOnly -> hint("Turn off Chat only in this chat’s Studio.")
                !access -> control("Open Accessibility") {startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}
                else -> control("Start live session",!ActionGate.paused.value) {
                    if(LiveBubble.start(this@LiveActivity,thread)) { tick++;moveTaskToBack(true) }
                    else toast("Could not start. Check Accessibility.")
                }
            }
        }
        if(access && !chatOnly && AiProviders.getMode(this)==AiProviders.MODE_DIRECT) panel("Hands-free · 2 minutes") {
            hint("Start only in a private place. Nearby voices can trigger commands. Say “Hermes” before each request. Android speech recognition may use online services unless on-device speech is selected.")
            hint("Try “Hermes scroll down” or “Hermes pause”. A supported app can open as you say “Hermes open Telegram and search …”. Other instructions appear for review. Say “stop” to end.")
            val required=mutableListOf(android.Manifest.permission.RECORD_AUDIO)
            if(android.os.Build.VERSION.SDK_INT>=33) required.add(android.Manifest.permission.POST_NOTIFICATIONS)
            val missing=required.filter { !AssistantTools.allowed(this@LiveActivity,it) }
            when {
                HandsFreeService.live() -> control("Stop listening") { HandsFreeService.end();tick++ }
                missing.isNotEmpty() -> control("Allow microphone and alerts") {requestPermissions(missing.toTypedArray(),62)}
                else -> control("Start hands-free",!ActionGate.paused.value && !PhoneAgent.running) {
                    ActionGate.endSession()
                    if(LiveBubble.start(this@LiveActivity,thread)) {
                        runCatching {
                            startForegroundService(Intent(this@LiveActivity,HandsFreeService::class.java).setAction("listen").putExtra("thread",thread))
                            moveTaskToBack(true)
                        }.onFailure {LiveBubble.close();toast("Voice service unavailable.")}
                    } else toast("Check Accessibility.")
                }
            }
        }
        panel("Try a command") {
            hint("“Scroll down” · “Back” · “Tap Search” · “Type hello”")
            hint("“Guide Search” highlights a unique visible button without tapping it. For a correction, tap Live while a task is running, then replace the instruction.")
            link("Open task queue") {tab=1}
        }
        val timing=remember(pulse) { prefs.getString("timing:$thread","").orEmpty() }
        panel("Recent performance") {
            hint(timing.ifBlank { "Run a command to see model requests and phone response times." })
            if(timing.isNotBlank()) link("Clear timings") {prefs.edit().remove("timing:$thread").apply();tick++}
        }
    }
    private fun chat() {startActivity(Intent(this,ComposeChatActivity::class.java).putExtra("thread",thread))}
    @Composable private fun tasks() {
        val pulse=tick
        val rows=remember(pulse) { TaskShelf.list(this,thread) }
        val pending=remember(pulse) {TaskShelf.active(this,thread)}
        val idle=!PhoneAgent.running && !ActionGate.paused.value && direct()
        var line by remember { mutableStateOf("") }
        running()
        panel("Task queue · "+rows.size) {
            hint("Save up to 40 instructions for this chat. Choose which one to run next. Other unfinished tasks keep their progress.")
            OutlinedTextField(line,{line=it.take(2000)},Modifier.fillMaxWidth(),label={Text("Instruction")},maxLines=5)
            control("Add to queue",line.isNotBlank()) {
                if(TaskShelf.add(this@LiveActivity,thread,line)) {line="";tick++}
                else toast("Use an original instruction or free a queue slot.")
            }
            if(!direct()) hint("Switch to Direct on Home to run queued tasks.")
            link("View chat history") {chat()}
        }
        if(pending!=null && !PhoneAgent.running) panel("Unfinished") {
            hint(pending.optString("original"))
            if(pending.optString("progress").isNotBlank()) chip(pending.optString("progress").takeLast(320))
            Row {
                link("Resume task",idle) {TaskShelf.dispatch(this@LiveActivity,thread,"retry");chat()}
                link("Dismiss",!PhoneAgent.running) {PendingTask.clear(this@LiveActivity,thread);tick++}
            }
        }
        rows.forEachIndexed { i,row ->
            panel((i+1).toString()+if(row.optBoolean("queued")) " · Queued" else " · Paused") {
                hint(row.optString("original"))
                if(row.optString("progress").isNotBlank()) chip(row.optString("progress").takeLast(320))
                Row {
                    link(if(row.optBoolean("queued")) "Run" else "Resume",idle) {
                        if(TaskShelf.pick(this@LiveActivity,thread,row.getString("id"))) {
                            ChatRecorder.user(this@LiveActivity,thread,row.getString("original"))
                            PhoneAgent.runFor(thread,"retry",this@LiveActivity)
                            chat()
                        }
                    }
                    link("Remove",!PhoneAgent.running) {TaskShelf.pick(this@LiveActivity,thread,row.getString("id"),true);tick++}
                }
            }
        }
    }
    @Composable private fun teach() {
        val pulse=tick
        val scratch="demo:"+thread
        val key="routines:"+thread
        val steps=remember(pulse) {JSONArray(prefs.getString(scratch,"[]"))}
        val saved=remember(pulse) {JSONArray(prefs.getString(key,"[]"))}
        var name by remember { mutableStateOf("") }
        panel("Teach a navigation path") {
            hint("Start Live and open an app. Tap Live → Teach one tap before each navigation button. Only labelled buttons in one app are supported. Review each step below.")
            hint("Text entry, private fields and actions like Send or Pay are excluded. A lesson can contain up to 10 taps.")
            if(steps.length()==0) link("Open Live") {tab=0}
            else {
                chip(steps.getJSONObject(0).getString("pkg"))
                for(i in 0 until steps.length()) hint((i+1).toString()+" · "+steps.getJSONObject(i).getString("label"))
                OutlinedTextField(name,{name=it.take(60)},label={Text("Lesson name")},singleLine=true)
                control("Save navigation",name.isNotBlank()) {
                    if((0 until steps.length()).any {steps.getJSONObject(it).getString("pkg")!=steps.getJSONObject(0).getString("pkg")}) toast("Use only one app per lesson.")
                    else {
                        saved.put(JSONObject().put("name",name).put("id",UUID.randomUUID().toString()).put("steps",steps))
                        prefs.edit().putString(key,saved.toString()).remove(scratch).apply()
                        name="";tick++
                    }
                }
                link("Discard steps") {prefs.edit().remove(scratch).apply();tick++}
            }
        }
        for(i in 0 until saved.length()) {
            val obj=saved.getJSONObject(i)
            val path=obj.getJSONArray("steps")
            panel(obj.getString("name")) {
                chip(path.getJSONObject(0).getString("pkg"))
                hint((0 until path.length()).joinToString(" → ") {path.getJSONObject(it).getString("label")})
                Row {
                    link("Replay",direct() && !PhoneAgent.running && !ActionGate.paused.value) {
                        TaskShelf.dispatch(this@LiveActivity,thread,"Play navigation #"+obj.getString("id"))
                    }
                    link("Delete") {saved.remove(i);prefs.edit().putString(key,saved.toString()).apply();tick++}
                }
            }
        }
    }
    @Composable private fun setup() {
        val pulse=tick
        val scope=rememberCoroutineScope()
        val provider=AiProviders.getActive(this)
        val model=Routing.model(ChatStore.thread(this,thread)?.model,AiProviders.getActiveModel(this))
        val supported=SpeechChoice.available(this)
        var local by remember { mutableStateOf(prefs.getBoolean("localVoice",false)) }
        var restricted by remember {mutableStateOf(prefs.getBoolean("restrictApps",false))}
        var notesApp by remember {mutableStateOf("com.whatsapp")}
        var test by remember {mutableStateOf("")}
        var testing by remember {mutableStateOf(false)}
        panel("Voice & privacy") {
            toggle("On-device speech only",local,supported || local) {
                local=it;prefs.edit().putBoolean("localVoice",it).apply()
            }
            hint(if(supported) "Applies to Direct voice commands and Live. Install a compatible offline language. Transcribed tasks may still use a model."
                else "Android has no on-device recognizer available here.")
            toggle("Only selected apps",restricted) {restricted=it;prefs.edit().putBoolean("restrictApps",it).apply()}
            hint("Restrict app navigation and screen reads to your Studio list. Notifications always require selection.")
            link("Choose apps in Studio") {startActivity(Intent(this@LiveActivity,ComposeChatActivity::class.java).putExtra("thread",thread).putExtra("studio",true))}
        }
        panel("Model checks") {
            if(provider==null || model.isBlank()) hint("Select a provider and model in Settings.")
            else {
                chip(provider.name+" · "+model)
                val id="fast:"+provider.id
                var fast by remember(id) {mutableStateOf(prefs.getString(id,"").orEmpty())}
                OutlinedTextField(fast,{fast=it.take(140);prefs.edit().putString(id,fast.trim()).apply()},
                    Modifier.fillMaxWidth(),label={Text("Optional fast model ID")},singleLine=true)
                hint("Short prompts can start on this model with the same provider. Longer requests and follow-up reasoning use the main model.")
                hint("Each test sends one synthetic request to the main model and may cost money. No device actions run.")
                listOf("Text","Tools","Vision","Streaming").chunked(2).forEach { names ->
                    Row { names.forEach { kind ->
                        link("Test "+kind,!testing) {
                            testing=true;test="Checking "+kind
                            scope.launch {
                                val result=withContext(Dispatchers.IO) {ProviderCheck.probe(provider,model,kind)}
                                test=kind+" · "+result;testing=false
                            }
                        }
                    } }
                }
                if(test.isNotBlank()) chip(test)
            }
        }
        panel("App preferences") {
            hint("Only sent to the model while the selected app is active and permitted. Local shortcuts keep their fixed behavior.")
            val choices=(Integrations.social.values+prefs.getStringSet("apps",emptySet()).orEmpty()).distinct()
            choices.forEach { pkg ->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    RadioButton(notesApp==pkg,{notesApp=pkg});Text(pkg,color=H.body,style=T.label)
                }
            }
            val id="appNote:"+notesApp
            var value by remember(id) {mutableStateOf(prefs.getString(id,"").orEmpty())}
            OutlinedTextField(value,{value=it.take(600);prefs.edit().putString(id,value).apply()},Modifier.fillMaxWidth(),
                minLines=2,label={Text("Preferences for this app")})
            link("Forget preference") {value="";prefs.edit().remove(id).apply()}
        }
        panel("Daily routine") {
            val existing=remember(pulse) {personal.getInt("dailyHour",-1)}
            var hour by remember {mutableStateOf(if(existing<0) "9" else existing.toString())}
            var task by remember {mutableStateOf(personal.getString("dailyTask","").orEmpty())}
            hint("Daily local battery, storage and optional calendar and message counts. Android may delay delivery. Add an optional task for review in the main Direct queue.")
            if(existing>=0) chip("Enabled · around "+existing+":00")
            OutlinedTextField(hour,{hour=it.filter { ch->ch.isDigit() }.take(2)},label={Text("Local hour · 0 to 23")})
            OutlinedTextField(task,{task=it.take(500)},label={Text("Optional daily instruction")})
            control("Save daily routine",(hour.toIntOrNull() ?: -1) in 0..23) {
                DailyRoutine.schedule(this@LiveActivity,hour.toInt(),task);tick++
            }
            if(existing>=0) link("Turn off") {DailyRoutine.disable(this@LiveActivity);tick++}
            personal.getString("dailyReport","")?.takeIf {it.isNotEmpty()}?.let {hint(it)}
        }
    }
}
