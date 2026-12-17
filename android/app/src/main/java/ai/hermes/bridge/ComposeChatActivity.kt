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
        override fun run() { updateHeader(); handler.postDelayed(this, if (header.busy) 450 else 1200) }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        // Keep the Compose root in screen coordinates, including on displays with a cutout.
        // The chat scaffold applies the system and keyboard insets together.
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window,false)
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode=android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        J.loadFonts(this)
        threadId = intent.getStringExtra("thread") ?: "relay"
        draft = intent.getStringExtra("suggestion").orEmpty()
        window.statusBarColor = J.bg
        window.navigationBarColor = J.bg
        if (intent.getBooleanExtra("attach",false) && b == null) pickFile()
        if (b == null) intent.getStringExtra("local_command")?.let { task ->
            intent.removeExtra("local_command")
            draft=task
            handler.post { if (!isFinishing && !isDestroyed) submit(task) }
        }
        reload()
        setContent {
            HermesTheme {
                var confirmClear by remember { mutableStateOf(false) }
                if(confirmClear) androidx.compose.material3.AlertDialog(
                    onDismissRequest={confirmClear=false},
                    title={androidx.compose.material3.Text("Clear this chat?")},
                    text={androidx.compose.material3.Text("Messages and pending tasks in this chat will be removed from this phone. Provider settings and other chats will stay.")},
                    confirmButton={androidx.compose.material3.TextButton(onClick={
                        confirmClear=false
                        if(PhoneAgent.running || RelayProgress.pending) J.toast(this,"Finish or stop the current task first.")
                        else { ActionGate.endSession(threadId); ChatStore.clear(this,threadId); reload() }
                    }) { androidx.compose.material3.Text("Clear") }},
                    dismissButton={androidx.compose.material3.TextButton(onClick={confirmClear=false}) { androidx.compose.material3.Text("Cancel") }}
                )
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
                var studio by remember { mutableStateOf(intent.getBooleanExtra("studio",false)) }
                if (studio) Studio(threadId, { studio = false }, {
                    studio = false
                    startActivity(Intent(this, ComposeSettingsActivity::class.java))
                }, { draft = it; studio = false })
                ChatScreen(
                    onCall = {
                        endVoice()
                        startActivity(Intent(this,ComposeHomeActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                    },
                    onStudio = { studio=true },
                    onTalk = { if (talking) endVoice() else beginVoice() },
                    talking = talking,
                    sessionThread = if (threadId!="relay" || AiProviders.getMode(this)==AiProviders.MODE_DIRECT) threadId else null,
                    onApproveSession = { id -> resolve(id,true,true) },
                    controls = {
                        val last=messages.lastOrNull() as? ChatMessage.Assistant
                        if (draft.isBlank() && attachment==null && !awaiting && last!=null && last.text.startsWith("Pending ·") &&
                            last.text.endsWith("Use Retry to resume this task.") &&
                            (threadId!="relay" || AiProviders.getMode(this)==AiProviders.MODE_DIRECT || localOwnerTask("retry"))) {
                            androidx.compose.material3.TextButton(onClick={submit("retry")}) { androidx.compose.material3.Text("Retry pending task") }
                        }
                        if (ActionGate.sessionOn(threadId)) androidx.compose.material3.TextButton(onClick={ActionGate.endSession(threadId)}) {
                            androidx.compose.material3.Text("Session approved  ·  End now",color=ai.hermes.bridge.ui.theme.HermesColor.warm)
                        }
                        if (attachment != null) androidx.compose.material3.TextButton(onClick={attachment = null; attachmentName = ""}) {
                            androidx.compose.material3.Text("Remove · $attachmentName",color=ai.hermes.bridge.ui.theme.HermesColor.warm)
                        }
                    },
                    header = header,
                    messages = messages,
                    draft = draft,
                    onDraftChange = { draft = it },
                    onSend = { submit(it) },
                    onAttach = { pickFile() },

                    onMicToggle = { startVoice() },
                    onApprove = { id -> resolve(id, true) },
                    onDeny = { id -> resolve(id, false) },
                    onBack = { finish() },
                    onOpenProfile = { startActivity(Intent(this, ComposeBotProfileActivity::class.java).putExtra("thread", threadId)) },
                    onRename = { showRename = true },
                    onClear = { confirmClear=true },
                    onToggleVoice = {
                        Prefs.setSpeakReplies(this, !Prefs.speakReplies(this)); updateHeader()
                    },
                    onOpenToolsHelp = { startActivity(Intent(this, ComposeSettingsActivity::class.java)) },
                )
            }
        }
    }

    private var deferredTask: String? = null
    private var attachment by mutableStateOf<android.net.Uri?>(null)
    private var attachmentName by mutableStateOf("")
    private var talking by mutableStateOf(false)
    private var tts: android.speech.tts.TextToSpeech? = null
    private fun pickFile() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,arrayOf("image/*","application/pdf")),42)
    }

    private fun localOwnerTask(text:String):Boolean {
        val previous=if(NativeTask.retry(text)) TaskShelf.active(this,threadId)?.optString("original") else null
        return OwnerCommand.phone(text,previous)
    }

    private fun submit(text: String, permissionChecked: Boolean = false) {
        if (text.isBlank()) return
        val relay = threadId=="relay" && AiProviders.getMode(this)!=AiProviders.MODE_DIRECT
        val ownerTask=attachment==null && localOwnerTask(text)
        val direct=!relay || ownerTask
        if(relay && !ownerTask && RelayProgress.pending) {
            J.toast(this,"Still waiting for Hermes. Your draft is here.")
            return
        }
        if (PhoneAgent.running || ActionGate.paused.value) {
            if(attachment==null && EngineRules.isStop(text)) { ActionGate.stop(); draft="" }
            else if(!relay && attachment==null && TaskShelf.add(this,threadId,text)) {
                draft=""; J.toast(this,"Queued · open Live & tasks")
            } else J.toast(this,"Busy or paused. Check your tasks.")
            endVoice()
            return
        }
        if (relay && attachment != null) { J.toast(this,"Select Direct AI for attachments"); return }
        val local = if (direct && attachment == null) PersonalTask.parse(text) else null
        val chatOnly = Vault.prefs(this,"controls").getBoolean("chatOnly:$threadId",false)
        val native = direct && attachment == null && NativeTask.parse(text)!=null
        if ((native || local != null || (relay && ownerTask)) && chatOnly) { J.toast(this,"Phone tools disabled. Open ⋮ → Studio and turn off Chat only."); return }
        if (local != null && !permissionChecked) {
            val needed = mutableListOf<String>()
            if (PersonalTask.number(local.who)==null) needed.add(android.Manifest.permission.READ_CONTACTS)
            if (local.kind == PersonalTask.Kind.CALL) needed.add(android.Manifest.permission.CALL_PHONE)
            val missing = needed.filter { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
            if (missing.isNotEmpty()) {
                deferredTask = text
                requestPermissions(missing.toTypedArray(), 15)
                return
            }
        }
        if (direct && !native && !NativeTask.retry(text) && !NativeTask.greeting(text) && Instant.parse(text)==null && local == null && (chatOnly || attachment != null || LocalShortcut.parse(text)==null) && !PhoneAgent.hasProvider(this,threadId)) {
            J.toast(this,"Select provider and model in Settings"); endVoice(); return
        }
        val body = text.trim()
        val file = attachment
        ChatRecorder.user(this,threadId,body)
        draft = ""; attachment = null; attachmentName = ""
        awaiting = direct
        awaitingSince = System.currentTimeMillis()
        if (!direct) {
            if (!BridgeService.sendPhoneMessage(body)) {
                awaiting = false
                ChatRecorder.note(this,threadId,"Relay offline. Connect in Settings.")
            }
        } else PhoneAgent.runFor(threadId,body,this,file) {
            awaiting = false; reload()
            if (talking) {
                val reply = ChatStore.messages(this,threadId,4).lastOrNull { it.role == ChatStore.ROLE_BOT && it.ts >= awaitingSince }
                if (reply == null || tts?.speak(reply.text.take(3800), android.speech.tts.TextToSpeech.QUEUE_FLUSH,null,"answer") != 0) endVoice()
            }
        }
        reload()
    }

    private fun resolve(row: String, allow: Boolean, session:Boolean=false) {
        val returnToApp = allow && ActionGate.returnToTarget(row.removePrefix("a-"))
        val decision = when {
            row.startsWith("a-local-") -> ActionGate.decide(Routing.localApproval(row)!!,allow,session)
            row.startsWith("a-peer-") -> BridgeService.sendApprovalResponse(Routing.remoteApproval(row)!!,allow)
            else -> false
        }
        if (decision) ChatStore.updateMessage(this,row,status=if (allow) "allowed" else "denied")
        else J.toast(this,"Request expired or disconnected")
        if (decision && returnToApp) moveTaskToBack(true)
        reload()
    }

    private fun endVoice() {
        talking=false; PhoneAgent.voiceSession=false
        recognizer?.cancel()
        tts?.stop(); tts?.shutdown(); tts=null
    }

    private fun beginVoice() {
        if (threadId == "relay" && AiProviders.getMode(this) != AiProviders.MODE_DIRECT) {
            J.toast(this,"Select Direct AI to talk"); return
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 13); return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this) || !PhoneAgent.hasProvider(this,threadId) || attachment != null) {
            J.toast(this,"Check speech recognition, model and attachments"); return
        }
        talking=true; PhoneAgent.voiceSession=true
        tts=android.speech.tts.TextToSpeech(this) { status ->
            handler.post {
                if (!talking) return@post
                if (status != 0) { endVoice(); J.toast(this,"Speech unavailable"); return@post }
                tts?.setOnUtteranceProgressListener(object: android.speech.tts.UtteranceProgressListener() {
                    override fun onStart(id:String?) {}
                    override fun onDone(id:String?) { handler.post { if(talking) startVoice() } }
                    override fun onError(id:String?) { handler.post { endVoice() } }
                })
                startVoice()
            }
        }
    }
    override fun onRequestPermissionsResult(code:Int, p:Array<String>, g:IntArray) {
        super.onRequestPermissionsResult(code,p,g)
        if (code==15) {
            val task = deferredTask
            deferredTask = null
            if (task != null) submit(task,permissionChecked=true)
            return
        }
        if (g.firstOrNull()==android.content.pm.PackageManager.PERMISSION_GRANTED) {
            if(code==13) beginVoice() else if(code==12) startVoice()
        }
    }

    private fun startVoice() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 12); return
        }
        recognizer?.destroy()
        recognizer = (SpeechChoice.create(this) ?: return).also { r ->
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rms: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(e: Int) { if(talking) endVoice(); J.toast(this@ComposeChatActivity, "Voice error") }
                override fun onResults(r: Bundle?) {
                    val t = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (t.isNotBlank()) { if (talking) submit(t) else draft = t } else endVoice()
                }
                override fun onPartialResults(r: Bundle?) {}
                override fun onEvent(t: Int, p: Bundle?) {}
            })
        }
        recognizer!!.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
    }

    override fun onDestroy() { if (isFinishing) ActionGate.endSession(threadId); try { recognizer?.destroy() } catch (_: Exception) {}; super.onDestroy() }

    private fun updateHeader() {
        val t = ChatStore.thread(this, threadId) ?: return
        val relay=threadId=="relay" && AiProviders.getMode(this)!=AiProviders.MODE_DIRECT
        val local=PhoneAgent.running && ChatState.runThread==threadId
        val remote=if(relay) RelayProgress.status() else null
        val working=local || awaiting || remote!=null || (relay && BridgeRuntime.commandRunning)
        val current=ActionGate.activity.value
        val latest=if(working) ChatStore.messages(this,threadId,1).lastOrNull() else null
        val status=when {
            ActionGate.paused.value -> "Paused · ⋮ to resume"
            working && latest?.role==ChatStore.ROLE_APPROVAL && latest.status=="pending" -> "Waiting for approval"
            local && current!="Ready" && current!="Stopped" -> current
            local || awaiting -> if(latest?.status=="streaming") "Typing…" else "Working…"
            remote!=null -> remote
            working -> "Working on phone…"
            talking -> "Voice active"
            Vault.prefs(this,"controls").getBoolean("chatOnly:$threadId",false) -> "Chat only · tools off"
            !relay -> if (!PhoneAgent.hasProvider(this,threadId)) "Local tools" else "Direct AI · Agent"
            BridgeService.isRunning && Prefs.connState(this)=="connected" -> "Relay online · Phone tools"
            else -> "Relay offline · Local tools"
        }
        header=ChatHeaderState(t.title,t.shape,androidx.compose.ui.graphics.Color(CharacterFace.parseColor(t.color)),
            status,working && !ActionGate.paused.value)
    }

    private fun reload() {
        updateHeader()
        val rows = ChatStore.messages(this, threadId, 300)
        // Keep review notes visible but fold all tool rows for one turn together.
        val msgs = mutableListOf<ChatStore.Message>()
        var insert = -1
        for (row in rows) {
            if (row.role==ChatStore.ROLE_USER || row.role==ChatStore.ROLE_BOT) insert=-1
            if (row.role==ChatStore.ROLE_TOOL) {
                if (row.extra=="plan") continue
                if (insert<0) insert=msgs.size
                msgs.add(insert++,row)
            } else msgs.add(row)
        }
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
                        steps.any { it.status == "running" } -> if(header.busy) "running" else "error"
                        steps.any { it.status == "error" } -> "error"
                        else -> "done"
                    }
                    val secs = ((msgs[j - 1].ts - msgs[i].ts) / 1000.0)
                    out.add(ChatMessage.Task(msgs[i].id, steps, "%.1fs".format(secs.coerceAtLeast(0.1)), status))
                    i = j
                }
                m.kind == ChatStore.MSG_APPROVAL -> {
                    val active = m.status=="pending" && (m.id.startsWith("a-peer-") ||
                        (m.id.startsWith("a-local-") && ActionGate.pending(m.id.removePrefix("a-"))))
                    if (active) out.add(ChatMessage.Approval(m.id,m.text,m.detail,m.extra))
                    else out.add(ChatMessage.Note(m.id,m.text + " · " + if(m.status=="pending") "expired" else m.status))
                    i++
                }

                m.role == ChatStore.ROLE_USER -> { out.add(ChatMessage.User(m.id, m.text)); i++ }
                m.role == ChatStore.ROLE_SYSTEM -> { out.add(ChatMessage.Note(m.id, m.text)); i++ }
                else -> { out.add(ChatMessage.Assistant(m.id, m.text)); i++ }
            }
        }
        messages = out
    }

    override fun onResume() { super.onResume(); if (!ActionGate.sessionOn(threadId)) ActionGate.endSession(); ChatState.openThread = threadId; ChatStore.markRead(this, threadId); ChatState.watch(watcher); handler.post(tick); reload() }
    override fun onPause() {
        endVoice()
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
            attachment = data.data
            attachmentName = name
            if (draft.isBlank()) draft = "Analyze this attachment"
        }
    }
}
