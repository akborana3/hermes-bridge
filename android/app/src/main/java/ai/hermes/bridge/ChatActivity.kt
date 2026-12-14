package ai.hermes.bridge

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.TextUtils
import android.text.method.LinkMovementMethod
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONObject

/** One conversation: markdown bubbles, tool steps, approval cards, streaming. */
class ChatActivity : android.app.Activity(), RecognitionListener {
    private lateinit var screen: J.Screen
    private lateinit var thread: ChatStore.Thread
    private lateinit var rv: RecyclerView
    private lateinit var adapter: MsgAdapter
    private lateinit var input: EditText
    private lateinit var sendBtn: View
    private lateinit var micBtn: View
    private lateinit var statusView: TextView
    private lateinit var avatarWrap: FrameLayout
    private lateinit var avatar: CharacterFace
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var attachName: String? = null
    private var attachText: String? = null
    private var pendingScroll = true
    private var lastRefresh = 0L
    private var awaitingReply = false
    private var awaitingSince = 0L
    private lateinit var strip: TextView
    private var stripAt = 0L
    private val stripHide = Runnable { if (::strip.isInitialized) strip.visibility = View.GONE }
    private val eventReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: android.content.Intent) {
            val raw = i.getStringExtra(JauntyEvents.EXTRA_DATA)
            if (raw != null) {
                try { showEvent(org.json.JSONObject(raw)) } catch (_: Exception) {}
            } else if (i.action == MainActivity.ACTION_HERMES_MESSAGE) {
                // relay/direct final answer landed
                awaitingReply = false
                strip.visibility = View.GONE
            }
            scheduleRefresh()
        }
    }

    private val listener: (String) -> Unit = { t ->
        if (t == thread.id) scheduleRefresh()
    }

    private val refresh = Runnable { refreshNow() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        J.loadFonts(this)
        val id = intent.getStringExtra("thread") ?: "relay"
        thread = ChatStore.thread(this, id) ?: ChatStore.ensureRelay(this)
        screen = J.Screen(this)
        buildHeader()
        buildList()
        buildComposer()
        adapter = MsgAdapter()
        rv.adapter = adapter
        rv.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        refreshNow()
        ChatState.openThread = thread.id
        ChatState.watch(listener)
        val f = android.content.IntentFilter().apply {
            addAction(JauntyEvents.ACTION_TOOL_STEP)
            addAction(JauntyEvents.ACTION_STREAM)
            addAction(JauntyEvents.ACTION_APPROVAL)
            addAction(MainActivity.ACTION_HERMES_MESSAGE)
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(eventReceiver, f, android.content.Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(eventReceiver, f)
        handler.post(statusTick)
    }

    private fun buildHeader() {
        screen.title(thread.title, if (thread.kind == ChatStore.KIND_RELAY) "Hermes" else "Bot", { finish() })
        avatarWrap = FrameLayout(this)
        avatar = J.avatar(this, 34, thread.color, thread.shape)
        avatarWrap.addView(avatar, FrameLayout.LayoutParams(dp(34), dp(34)))
        J.addPresence(avatarWrap, this, 34, 9)
        screen.header.addView(avatarWrap, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(8) })
        // move the title to the right of the avatar: rebuild header contents
        screen.header.removeAllViews()
        screen.header.addView(J.icon(this, "back") { finish() }, LinearLayout.LayoutParams(dp(44), dp(44)))
        screen.header.addView(avatarWrap, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(2) })
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
        col.addView(TextView(this).apply {
            text = thread.title; textSize = 15f; typeface = J.bold(); setTextColor(J.ink)
            includeFontPadding = false; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        statusView = TextView(this).apply {
            text = "Online"; textSize = 12f; typeface = J.sans(); setTextColor(0xFFA8A8B3.toInt()); includeFontPadding = false
        }
        col.addView(statusView)
        screen.header.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        avatarWrap.setOnClickListener { openProfile() }
        col.setOnClickListener { openProfile() }
        screen.header.addView(J.icon(this, "sliders") { menu() }, LinearLayout.LayoutParams(dp(44), dp(44)))
    }

    private fun buildList() {
        rv = RecyclerView(this).apply {
            setBackgroundColor(J.bg)
            clipToPadding = false
            setPadding(0, dp(6), 0, dp(8))
            itemAnimator = null
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(r: RecyclerView, dx: Int, dy: Int) {
                if (dy < 0) pendingScroll = false
            }
        })
        screen.body.addView(rv, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun buildComposer() {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        strip = TextView(this).apply {
            textSize = 12f; typeface = J.mono(); setTextColor(J.mute)
            setPadding(dp(16), dp(6), dp(16), dp(6))
            visibility = View.GONE
        }
        wrap.addView(strip, LinearLayout.LayoutParams(-1, -2))
        wrap.addView(J.divider(this), LinearLayout.LayoutParams(-1, dp(1)))
        val chipRow = LinearLayout(this)
        val chip = TextView(this).apply {
            textSize = 12.5f; setTextColor(J.lime); setPadding(dp(10), dp(4), dp(10), dp(4))
            background = J.shape(0xFF121214.toInt(), 999f, this@ChatActivity, 1, J.line)
            visibility = View.GONE
            setOnClickListener { attachName = null; attachText = null; visibility = View.GONE }
        }
        chipRow.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(14), dp(6), dp(14), 0) })
        wrap.addView(chipRow, LinearLayout.LayoutParams(-1, -2))
        attachChip = chip

        val compose = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(10))
        }
        val attach = J.icon(this, "attach", 0xFFEEEEEE.toInt()) { pickAttachment() }
        attach.background = J.shape(0xFF121214.toInt(), 999f, this, 1, 0xFF29292E.toInt())
        compose.addView(attach, LinearLayout.LayoutParams(dp(38), dp(38)))
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = J.shape(0xFF12141A.toInt(), 999f, this@ChatActivity, 1, 0x33FF5A36)
            setPadding(dp(12), dp(4), dp(5), dp(4))
        }
        input = EditText(this).apply {
            hint = "Message ${thread.title}…"
            setHintTextColor(J.dim); setTextColor(J.ink); textSize = 15f; typeface = J.sans()
            background = null; setPadding(0, dp(7), 0, dp(7))
            minHeight = dp(38); maxLines = 5
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { updateSend() }
                override fun afterTextChanged(s: android.text.Editable?) {
                    ChatStore.setDraft(this@ChatActivity, thread.id, s?.toString() ?: "")
                }
            })
        }
        pill.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        micBtn = J.icon(this, "mic", J.mute) { toggleVoice() }
        pill.addView(micBtn, LinearLayout.LayoutParams(dp(30), dp(30)))
        sendBtn = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(J.accent, J.accent2)).apply { shape = GradientDrawable.OVAL }
            addView(J.icon(this@ChatActivity, "send", 0xFF0A0A0A.toInt()), FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
            setOnClickListener { send() }
            visibility = View.INVISIBLE
        }
        pill.addView(sendBtn, LinearLayout.LayoutParams(dp(28), dp(28)))
        compose.addView(pill, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(6) })
        wrap.addView(compose, LinearLayout.LayoutParams(-1, -2))
        screen.body.addView(wrap, LinearLayout.LayoutParams(-1, -2))

        input.setText(thread.draft)
        input.setSelection(input.length())
        updateSend()
    }

    private lateinit var attachChip: TextView

    private fun updateSend() {
        if (!::sendBtn.isInitialized) return
        val has = input.text.toString().isNotBlank() || attachName != null
        sendBtn.visibility = if (has) View.VISIBLE else View.INVISIBLE
        micBtn.visibility = if (has) View.GONE else View.VISIBLE
    }

    private fun showEvent(o: org.json.JSONObject) {
        if (!::strip.isInitialized) return
        val kind = o.optString(JauntyEvents.KEY_KIND)
        val line = when (kind) {
            JauntyEvents.KIND_TOOL_STEP -> {
                val label = o.optString(JauntyEvents.KEY_LABEL).ifBlank { o.optString(JauntyEvents.KEY_TOOL) }
                when (o.optString(JauntyEvents.KEY_STATUS)) {
                    JauntyEvents.STATUS_RUNNING -> "⚙  $label"
                    JauntyEvents.STATUS_ERROR -> "✕  $label — failed"
                    else -> "✓  $label"
                }
            }
            JauntyEvents.KIND_STREAM -> "✎  typing…"
            JauntyEvents.KIND_APPROVAL_REQUEST -> "⚠  needs your approval"
            else -> return
        }
        strip.text = line
        strip.setTextColor(
            when (kind) {
                JauntyEvents.KIND_APPROVAL_REQUEST -> J.needs
                else -> if (line.startsWith("✕")) J.error else J.mute
            }
        )
        strip.visibility = View.VISIBLE
        stripAt = System.currentTimeMillis()
        handler.removeCallbacks(stripHide)
        handler.postDelayed(stripHide, 3500)
    }

    private val statusTick = object : Runnable {
        override fun run() {
            if (!::statusView.isInitialized) return
            val working = PhoneAgent.running || BridgeRuntime.commandRunning
            val connected = if (AiProviders.getMode(this@ChatActivity) == AiProviders.MODE_DIRECT)
                PhoneAgent.hasProvider(this@ChatActivity)
            else Prefs.connState(this@ChatActivity) == "connected"
            statusView.text = when {
                listening -> "Listening…"
                working -> "Working…"
                connected -> if (thread.model.isNotBlank()) thread.model else "Online"
                else -> "Offline"
            }
            val color = when {
                listening -> J.thinking
                working -> J.working
                connected -> 0xFFA8A8B3.toInt()
                else -> J.dim
            }
            statusView.setTextColor(color)
            if (::strip.isInitialized && strip.visibility != View.VISIBLE) {
                val since = System.currentTimeMillis() - stripAt
                if (working && since > 1200) {
                    strip.text = if (BridgeRuntime.commandRunning) "⚙  working on the phone…" else "✎  thinking…"
                    strip.setTextColor(J.mute)
                    strip.visibility = View.VISIBLE
                }
            }
            avatar.setState(
                when {
                    listening -> CharacterFace.State.NEEDS_YOU
                    working -> CharacterFace.State.WORKING
                    connected -> CharacterFace.State.IDLE
                    else -> CharacterFace.State.OFFLINE
                }
            )
            handler.postDelayed(this, 700)
        }
    }

    override fun onResume() {
        super.onResume()
        ChatState.openThread = thread.id
        ChatStore.markRead(this, thread.id)
        thread = ChatStore.thread(this, thread.id) ?: thread
        refreshNow()
    }

    override fun onPause() {
        super.onPause()
        ChatState.openThread = null
        stopVoice()
    }

    override fun onDestroy() {
        super.onDestroy()
        ChatState.unwatch(listener)
        try { unregisterReceiver(eventReceiver) } catch (_: Exception) {}
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy(); recognizer = null
    }

    private fun scheduleRefresh() {
        val now = System.currentTimeMillis()
        if (now - lastRefresh < 90) {
            handler.removeCallbacks(refresh)
            handler.postDelayed(refresh, 90)
            return
        }
        handler.removeCallbacks(refresh)
        handler.postDelayed(refresh, 60)
    }

    private fun refreshNow() {
        if (::rv.isInitialized && rv.isComputingLayout) { rv.post { refreshNow() }; return }
        lastRefresh = System.currentTimeMillis()
        val msgs = ChatStore.messages(this, thread.id, 300)
        val atEnd = adapter.isEmpty() || isNearBottom()
        adapter.submit(msgs)
        if (atEnd && pendingScroll) rv.scrollToPosition(adapter.itemCount - 1)
        thread = ChatStore.thread(this, thread.id) ?: thread
    }

    private fun isNearBottom(): Boolean {
        val lm = rv.layoutManager as? LinearLayoutManager ?: return true
        return lm.findLastVisibleItemPosition() >= adapter.itemCount - 3
    }

    private fun send() {
        val text = input.text.toString().trim()
        if (text.isBlank() && attachName == null) return
        if (PhoneAgent.running) { J.toast(this, "Wait for the current task to finish."); return }
        val body = buildString {
            append(text)
            if (attachText != null) { append("\n\n"); append(attachText) }
            else if (attachName != null) append("\n\n[attached: $attachName]")
        }.trim()
        input.setText("")
        attachName = null; attachText = null
        if (::attachChip.isInitialized) attachChip.visibility = View.GONE
        updateSend()
        pendingScroll = true
        thread = ChatStore.thread(this, thread.id) ?: thread
        ChatRecorder.user(this, thread.id, body)
        ChatState.runThread = thread.id
        // Bot threads always run the on-device agent (their own history/model),
        // independent of the global relay/direct switch.
        if (AiProviders.getMode(this) == AiProviders.MODE_DIRECT || thread.kind == ChatStore.KIND_BOT) {
            PhoneAgent.runFor(thread.id, body, this) { ChatState.runThread = null }
        } else {
            awaitingReply = true
            awaitingSince = System.currentTimeMillis()
            strip.text = "✎  typing…"; strip.setTextColor(J.mute); strip.visibility = View.VISIBLE
            if (thread.kind != ChatStore.KIND_RELAY) {
                ChatRecorder.note(this, thread.id, "Relay mode mein sirf Hermes thread chalta hai. Settings → AI CONTROL se Direct AI on karo.")
                ChatState.runThread = null
            } else if (!BridgeService.sendPhoneMessage(body)) {
                ChatRecorder.note(this, thread.id, "Relay not connected. Tap Settings → Connect.")
                ChatState.runThread = null
            }
        }
        refreshNow()
    }

    private fun showToolsHelp() {
        val d = J.dialog(this)
        val c = J.cardOf(d)
        c.addView(J.kicker(this, "Hermes"))
        c.addView(TextView(this).apply {
            text = "Phone tools"; textSize = 22f; typeface = J.bold(); setTextColor(J.ink)
            setPadding(0, dp(6), 0, dp(10))
        })
        val tools = listOf(
            "open <app> — launch any app",
            "search <name> → call / write — full flows",
            "screenshot · screen_hash · diff_screen",
            "observe · find_nodes · tap_text · describe_node",
            "type_text · press_key back/home/recents · scroll · swipe",
            "volume up/down/mute · media play/pause/next · vibrate",
            "open settings wifi/bluetooth/display/sound/battery",
            "share <text> · clipboard read/write · open_url",
            "sms_send · sms_list · call · call_log",
            "notifications · notif_action · device_info · ping",
        )
        val sc = ScrollView(this).apply { addView(LinearLayout(this@ChatActivity).apply {
            orientation = LinearLayout.VERTICAL
            tools.forEach { t ->
                addView(TextView(this@ChatActivity).apply {
                    text = "•  $t"; textSize = 13f; setTextColor(J.body)
                    setLineSpacing(dp(3).toFloat(), 1.35f); setPadding(0, dp(4), 0, dp(4))
                })
            }
        }) }
        c.addView(sc, LinearLayout.LayoutParams(-1, dp(300)))
        c.addView(J.accentButton(this, "Done") { d.dismiss() }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(12) })
        d.show()
    }

    private fun pickAttachment() {
        val d = J.dialog(this)
        val c = J.cardOf(d)
        c.addView(J.kicker(this, "Attach"))
        c.addView(TextView(this).apply {
            text = "Add to message"; textSize = 20f; typeface = J.bold(); setTextColor(J.ink)
            setPadding(0, dp(6), 0, dp(8))
        })
        fun opt(icon: String, title: String, detail: String, click: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(11), 0, dp(11)); isClickable = true
            }
            row.addView(J.icon(this, icon, J.body), LinearLayout.LayoutParams(dp(22), dp(22)))
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
            col.addView(TextView(this).apply { text = title; textSize = 15f; typeface = J.bold(); setTextColor(J.ink) })
            col.addView(TextView(this).apply { text = detail; textSize = 12.5f; setTextColor(J.mute) })
            row.addView(col)
            row.setOnClickListener { d.dismiss(); click() }
            c.addView(row, LinearLayout.LayoutParams(-1, -2))
            c.addView(J.divider(this), LinearLayout.LayoutParams(-1, 1))
        }
        opt("attach", "File", "Pick any document") { pickFile() }
        opt("image", "Location", "Insert your current location") {
            val lm = getSystemService(android.content.Context.LOCATION_SERVICE) as android.location.LocationManager
            val loc = try { lm.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER) ?: lm.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER) } catch (_: SecurityException) { null }
            if (loc == null) { J.toast(this, "Location unavailable — grant permission in Settings") }
            else {
                attachName = "location"
                attachText = "[location] https://maps.google.com/?q=${loc.latitude},${loc.longitude}"
                attachChip.text = "location  ×"; attachChip.visibility = View.VISIBLE
                updateSend()
            }
        }
        opt("bolt", "SMS draft", "Insert sms_send template") {
            attachName = null
            input.setText(input.text.toString() + "Send an SMS to <number> saying <text>")
            updateSend()
        }
        d.show()
    }

    private fun pickFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        startActivityForResult(i, 42)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 42 && resultCode == RESULT_OK && data?.data != null) {
            val uri = data.data!!
            var name = "Attachment"
            try {
                contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) name = c.getString(0) ?: name
                }
            } catch (_: Exception) {}
            attachName = name
            attachText = readText(uri, name)
            attachChip.text = "$name  ×"
            attachChip.visibility = View.VISIBLE
            updateSend()
        }
    }

    private fun readText(uri: Uri, name: String): String? {
        if (!(name.endsWith(".txt") || name.endsWith(".md") || name.endsWith(".json") || name.endsWith(".csv") || name.endsWith(".log") || name.endsWith(".kt") || name.endsWith(".py") || name.endsWith(".js")))
            return null
        return try {
            contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText().take(8000) }
                ?.let { "[file $name]\n```\n$it\n```" }
        } catch (e: Exception) { null }
    }

    // ---------------- voice ----------------

    private fun toggleVoice() {
        if (listening) { stopVoice(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 77); return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { J.toast(this, "Speech recognition unavailable."); return }
        SpeechOutput.stop()
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { it.setRecognitionListener(this) }
        }
        listening = true
        recognizer!!.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
    }

    private fun stopVoice() {
        listening = false
        recognizer?.cancel()
    }

    override fun onReadyForSpeech(p: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rms: Float) {}
    override fun onBufferReceived(b: ByteArray?) {}
    override fun onEndOfSpeech() { listening = false }
    override fun onError(error: Int) {
        listening = false
        J.toast(this, if (error == SpeechRecognizer.ERROR_NO_MATCH) "Didn't catch that." else "Voice error. Try again.")
    }
    override fun onResults(results: Bundle?) {
        listening = false
        val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        if (t.isNotBlank()) { input.setText(t); input.setSelection(input.length()); updateSend(); send() }
    }
    override fun onPartialResults(results: Bundle?) {
        val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
        if (t.isNotBlank()) input.setText(t)
    }
    override fun onEvent(type: Int, p: Bundle?) {}

    override fun onRequestPermissionsResult(code: Int, names: Array<String>, grants: IntArray) {
        super.onRequestPermissionsResult(code, names, grants)
        if (code == 77 && grants.firstOrNull() == PackageManager.PERMISSION_GRANTED) toggleVoice()
    }

    // ---------------- menus ----------------

    private fun openProfile() = startActivity(Intent(this, BotProfileActivity::class.java).putExtra("thread", thread.id))

    private fun menu() {
        val items = arrayOf("Bot profile", "Phone tools help", "Rename", "Clear messages", "Voice replies on/off", "Settings", "Talk screen")
        android.app.AlertDialog.Builder(this).setItems(items) { _, i ->
            when (i) {
                0 -> openProfile()
                1 -> showToolsHelp()
                2 -> rename()
                3 -> { ChatStore.clear(this, thread.id); refreshNow() }
                4 -> {
                    val next = !Prefs.speakReplies(this); Prefs.setSpeakReplies(this, next)
                    J.toast(this, if (next) "Voice replies on" else "Voice replies muted")
                }
                5 -> startActivity(Intent(this, SettingsActivity::class.java))
                6 -> startActivity(Intent(this, MainActivity::class.java))
            }
        }.show()
    }

    private fun rename() {
        val e = J.input(this, "Name", thread.title)
        android.app.AlertDialog.Builder(this)
            .setTitle("Rename chat").setView(e)
            .setPositiveButton("Save") { _, _ ->
                val n = e.text.toString().trim(); if (n.isNotEmpty()) {
                    ChatStore.rename(this, thread.id, n); thread = ChatStore.thread(this, thread.id) ?: thread
                    recreate()
                }
            }
            .setNegativeButton("Cancel", null).show()
    }

    // ---------------- adapter ----------------

    private sealed class Entry {
        data class One(val m: ChatStore.Message) : Entry()
        data class Group(val key: String, val steps: List<ChatStore.Message>) : Entry()
    }

    private inner class MsgAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private val entries = ArrayList<Entry>()
        private val expanded = HashSet<String>()

        fun isEmpty() = entries.isEmpty()

        fun submit(list: List<ChatStore.Message>) {
            entries.clear()
            var i = 0
            while (i < list.size) {
                val m = list[i]
                if (m.role == ChatStore.ROLE_TOOL) {
                    val steps = ArrayList<ChatStore.Message>()
                    var j = i
                    while (j < list.size && list[j].role == ChatStore.ROLE_TOOL) { steps.add(list[j]); j++ }
                    entries.add(Entry.Group(steps.first().id, steps))
                    i = j
                } else {
                    entries.add(Entry.One(m)); i++
                }
            }
            notifyDataSetChanged()
        }

        fun toggle(key: String): Boolean {
            return if (expanded.contains(key)) { expanded.remove(key); false } else { expanded.add(key); true }
        }
        fun isExpanded(key: String) = expanded.contains(key)

        override fun getItemCount() = entries.size

        override fun getItemViewType(position: Int): Int = when (val e = entries[position]) {
            is Entry.Group -> 1
            is Entry.One -> when {
                e.m.role == ChatStore.ROLE_USER -> 0
                e.m.kind == ChatStore.MSG_APPROVAL -> 2
                e.m.role == ChatStore.ROLE_SYSTEM -> 3
                else -> 4
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val holder = when (viewType) {
                0 -> UserHolder(LinearLayout(this@ChatActivity))
                1 -> TaskHolder(LinearLayout(this@ChatActivity))
                2 -> ApprovalHolder(LinearLayout(this@ChatActivity))
                3 -> NoteHolder(LinearLayout(this@ChatActivity))
                else -> BotHolder(LinearLayout(this@ChatActivity))
            }
            holder.itemView.layoutParams = RecyclerView.LayoutParams(-1, -2)
            return holder
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            when (val e = entries[position]) {
                is Entry.Group -> (h as TaskHolder).bind(e)
                is Entry.One -> when (h) {
                    is UserHolder -> h.bind(e.m)
                    is ApprovalHolder -> h.bind(e.m)
                    is NoteHolder -> h.bind(e.m)
                    is BotHolder -> h.bind(e.m)
                }
            }
        }
    }

    /** Tool timeline: one compact card per run of tool calls, expandable. */
    private inner class TaskHolder(val v: LinearLayout) : RecyclerView.ViewHolder(v) {
        fun bind(e: Entry.Group) {
            v.removeAllViews()
            v.setPadding(dp(14), dp(4), dp(14), dp(4))
            val steps = e.steps
            val running = steps.any { it.status == JauntyEvents.STATUS_RUNNING }
            val failed = steps.any { it.status == JauntyEvents.STATUS_ERROR }
            val secs = ((steps.last().ts - steps.first().ts) / 100.0).coerceAtLeast(0.1)
            val open = MsgAdapterExpanded(e.key)

            val card = LinearLayout(this@ChatActivity).apply {
                orientation = LinearLayout.VERTICAL
                background = J.shape(0x0DFFFFFF, 14f, this@ChatActivity, 1, J.line)
                setPadding(dp(12), dp(8), dp(10), dp(8))
            }
            val body = LinearLayout(this@ChatActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(15), dp(4), 0, 0)
                visibility = if (open) View.VISIBLE else View.GONE
            }
            val head = LinearLayout(this@ChatActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                isClickable = true
            }
            val dot = View(this@ChatActivity).apply {
                background = J.circle(if (failed) J.error else if (running) J.working else J.done, this@ChatActivity)
            }
            head.addView(dot, LinearLayout.LayoutParams(dp(7), dp(7)))
            head.addView(TextView(this@ChatActivity).apply {
                text = if (running) "Working…" else if (failed) "Task failed" else "Task complete"
                textSize = 13f; typeface = J.medium(); setTextColor(if (failed) J.error else J.body)
                setPadding(dp(8), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            head.addView(TextView(this@ChatActivity).apply {
                text = "${steps.size} steps · ${"%.1f".format(secs)}s"
                textSize = 11f; typeface = J.mono(); setTextColor(J.dim)
            })
            val chev = J.icon(this@ChatActivity, "back", J.dim)
            chev.rotation = if (open) 90f else -90f
            head.addView(chev, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(4) })
            head.setOnClickListener {
                val now = adapter.toggle(e.key)
                chev.animate().rotation(if (now) 90f else -90f).setDuration(J.T_SMALL).start()
                body.visibility = if (now) View.VISIBLE else View.GONE
            }
            card.addView(head, LinearLayout.LayoutParams(-1, -2))

            steps.forEach { st ->
                val row = LinearLayout(this@ChatActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(2), 0, dp(2))
                }
                row.addView(TextView(this@ChatActivity).apply {
                    text = when (st.status) {
                        JauntyEvents.STATUS_RUNNING -> "◌"
                        JauntyEvents.STATUS_ERROR -> "✕"
                        else -> "✓"
                    }
                    textSize = 10f; typeface = J.mono()
                    setTextColor(if (st.status == JauntyEvents.STATUS_ERROR) J.error else if (st.status == JauntyEvents.STATUS_RUNNING) J.working else J.done)
                }, LinearLayout.LayoutParams(dp(14), -2))
                row.addView(TextView(this@ChatActivity).apply {
                    text = st.text.ifBlank { st.extra }
                    textSize = 12f; setTextColor(J.mute)
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, -2, 1f))
                body.addView(row, LinearLayout.LayoutParams(-1, -2))
            }
            card.addView(body, LinearLayout.LayoutParams(-1, -2))
            v.addView(card, LinearLayout.LayoutParams(-1, -2))
        }

        private fun MsgAdapterExpanded(key: String) = adapter.isExpanded(key)
    }

    private fun wrap(params: LinearLayout.LayoutParams.() -> Unit): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(-2, -2).apply(params)

    private inner class UserHolder(val v: LinearLayout) : RecyclerView.ViewHolder(v) {
        fun bind(m: ChatStore.Message) {
            v.removeAllViews()
            v.gravity = Gravity.END
            v.setPadding(dp(56), dp(5), dp(16), dp(5))
            val t = TextView(this@ChatActivity).apply {
                text = m.text; textSize = 15f; setTextColor(J.ink); typeface = J.sans()
                setLineSpacing(0f, 1.3f); setTextIsSelectable(true)
                setPadding(dp(15), dp(11), dp(15), dp(11))
                background = J.bubble(this@ChatActivity, 0x33FF5A36, false, 1, 0x66FF5A36)
                maxWidth = (resources.displayMetrics.widthPixels * 0.78f).toInt()
            }
            v.addView(t)
        }
    }

    private inner class BotHolder(val v: LinearLayout) : RecyclerView.ViewHolder(v) {
        fun bind(m: ChatStore.Message) {
            v.removeAllViews()
            v.orientation = LinearLayout.HORIZONTAL
            v.setPadding(dp(12), dp(6), dp(34), dp(6))
            val av = J.avatar(this@ChatActivity, 26, thread.color, thread.shape)
            v.addView(av, LinearLayout.LayoutParams(dp(26), dp(26)).apply { topMargin = dp(2) })
            val col = LinearLayout(this@ChatActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(9), 0, 0, 0)
            }
            val blocks = Markdown.blocks(m.text)
            if (blocks.isEmpty() && m.status == "streaming") {
                blocksEmpty(col)
            } else {
                for (b in blocks) when (b) {
                    is Markdown.Block.Text -> {
                        val t = TextView(this@ChatActivity)
                        Markdown.render(t, b.span, b.heading)
                        t.setLineSpacing(dp(3).toFloat(), 1.25f)
                        col.addView(t)
                    }
                    is Markdown.Block.Code -> col.addView(codeBlock(b))
                }
            }
            if (m.status == "streaming") {
                val dot = TextView(this@ChatActivity).apply {
                    text = "▍"; textSize = 14f; setTextColor(J.mute)
                    setPadding(0, dp(2), 0, 0)
                }
                col.addView(dot)
            }
            col.background = J.bubble(this@ChatActivity, 0x0AFFFFFF, true, 1, J.line)
            col.setPadding(dp(12), dp(8), dp(12), dp(8))
            v.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        }

        private fun blocksEmpty(col: LinearLayout) {
            val row = LinearLayout(this@ChatActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            }
            val sp = ProgressBar(this@ChatActivity).apply { isIndeterminate = true }
            row.addView(sp, LinearLayout.LayoutParams(dp(14), dp(14)))
            row.addView(TextView(this@ChatActivity).apply {
                text = "  Thinking…"; textSize = 13f; setTextColor(J.mute)
            })
            col.addView(row)
        }

        private fun codeBlock(b: Markdown.Block.Code): View {
            val box = LinearLayout(this@ChatActivity).apply {
                orientation = LinearLayout.VERTICAL
                background = J.shape(0xFF111113.toInt(), 12f, this@ChatActivity, 1, J.line)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            val head = LinearLayout(this@ChatActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            }
            head.addView(TextView(this@ChatActivity).apply {
                text = b.lang.ifBlank { "code" }; textSize = 11f; typeface = J.mono(); setTextColor(J.mute)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            head.addView(TextView(this@ChatActivity).apply {
                text = "copy"; textSize = 11.5f; typeface = J.mono(); setTextColor(J.mute)
                setPadding(dp(8), dp(2), dp(2), dp(2))
                setOnClickListener {
                    val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("code", b.code))
                    J.toast(this@ChatActivity, "Copied")
                }
            })
            box.addView(head)
            box.addView(TextView(this@ChatActivity).apply {
                text = b.code; textSize = 12.5f; typeface = J.mono(); setTextColor(0xFFD7E4D0.toInt())
                setLineSpacing(0f, 1.35f); setTextIsSelectable(true)
                setPadding(0, dp(6), 0, 0)
            })
            return box
        }
    }

    private inner class ToolHolder(val v: LinearLayout) : RecyclerView.ViewHolder(v) {
        fun bind(m: ChatStore.Message) {
            v.removeAllViews()
            v.setPadding(dp(46), dp(3), dp(40), dp(3))
            val row = LinearLayout(this@ChatActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = J.shape(0xFF1A1A1A.toInt(), 999f, this@ChatActivity)
                setPadding(dp(12), dp(7), dp(12), dp(7))
            }
            val mark: View = if (m.status == JauntyEvents.STATUS_RUNNING) {
                ProgressBar(this@ChatActivity).apply { isIndeterminate = true }
            } else {
                J.icon(this@ChatActivity, if (m.status == JauntyEvents.STATUS_ERROR) "close" else "check",
                    tint = if (m.status == JauntyEvents.STATUS_ERROR) 0xFFF0453A.toInt() else J.done)
            }
            row.addView(mark, LinearLayout.LayoutParams(dp(14), dp(14)))
            val label = m.text.ifBlank { m.extra.ifBlank { "tool" } }
            row.addView(TextView(this@ChatActivity).apply {
                text = label + if (m.status == JauntyEvents.STATUS_RUNNING) "" else "  ·  ${m.detail}".take(60)
                textSize = 12.5f; setTextColor(J.mute); typeface = J.sans()
                setPadding(dp(7), 0, 0, 0); maxLines = 2
            })
            v.addView(row, wrap { })
        }
    }

    private inner class NoteHolder(val v: LinearLayout) : RecyclerView.ViewHolder(v) {
        fun bind(m: ChatStore.Message) {
            v.removeAllViews()
            v.setPadding(dp(46), dp(4), dp(30), dp(4))
            v.addView(TextView(this@ChatActivity).apply {
                text = m.text; textSize = 13f; setTextColor(J.error); typeface = J.sans()
                setLineSpacing(0f, 1.3f)
            })
        }
    }

    private inner class ApprovalHolder(val v: LinearLayout) : RecyclerView.ViewHolder(v) {
        fun bind(m: ChatStore.Message) {
            v.removeAllViews()
            v.orientation = LinearLayout.VERTICAL
            v.setPadding(dp(12), dp(6), dp(12), dp(6))
            val card = LinearLayout(this@ChatActivity).apply {
                orientation = LinearLayout.VERTICAL
                background = J.shape(0xF2111113.toInt(), 18f, this@ChatActivity, 1, J.line2)
                setPadding(dp(16), dp(16), dp(16), dp(14))
            }
            val who = LinearLayout(this@ChatActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            }
            who.addView(J.avatar(this@ChatActivity, 32, thread.color, thread.shape, CharacterFace.State.NEEDS_YOU), LinearLayout.LayoutParams(dp(32), dp(32)))
            val wi = LinearLayout(this@ChatActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(9), 0, 0, 0) }
            wi.addView(TextView(this@ChatActivity).apply { text = thread.title; textSize = 14f; typeface = J.bold(); setTextColor(J.ink) })
            wi.addView(TextView(this@ChatActivity).apply { text = m.detail.ifBlank { "wants your approval" }; textSize = 12.5f; setTextColor(J.mute) })
            who.addView(wi)
            card.addView(who)
            card.addView(TextView(this@ChatActivity).apply {
                text = m.text; textSize = 19f; typeface = J.bold(); setTextColor(J.ink); setLetterSpacing(-0.02f)
                setPadding(0, dp(12), 0, 0)
            })
            if (m.extra.isNotBlank()) card.addView(TextView(this@ChatActivity).apply {
                text = m.extra; textSize = 12.5f; typeface = J.mono(); setTextColor(J.ink)
                background = J.shape(0x0DFFFFFF, 10f, this@ChatActivity)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setTextIsSelectable(true)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

            if (m.status == "pending") {
                val actions = LinearLayout(this@ChatActivity).apply { orientation = LinearLayout.HORIZONTAL }
                val deny = J.accentButton(this@ChatActivity, "Deny", false) { resolve(m, false) }
                val allow = J.accentButton(this@ChatActivity, "Allow once", true) { resolve(m, true) }
                actions.addView(deny, LinearLayout.LayoutParams(0, dp(42), 1f))
                actions.addView(allow, LinearLayout.LayoutParams(0, dp(42), 1.6f).apply { marginStart = dp(10) })
                card.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
            } else {
                val row = LinearLayout(this@ChatActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                }
                row.addView(J.icon(this@ChatActivity, if (m.status == "allowed") "check" else "close",
                    tint = if (m.status == "allowed") J.done else J.mute), LinearLayout.LayoutParams(dp(18), dp(18)))
                row.addView(TextView(this@ChatActivity).apply {
                    text = if (m.status == "allowed") "Allowed once" else "Denied"
                    textSize = 14f; typeface = J.bold(); setTextColor(J.ink); setPadding(dp(8), 0, 0, 0)
                })
                card.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            }
            v.addView(card, LinearLayout.LayoutParams(-1, -2))
        }

        private fun resolve(m: ChatStore.Message, allowed: Boolean) {
            val id = m.id.removePrefix("a-")
            val ok = PhoneAgent.resolveApproval(id, allowed) || BridgeService.sendApprovalResponse(id, allowed)
            if (!ok) { J.toast(this@ChatActivity, "Approval expired."); return }
            ChatStore.updateMessage(this@ChatActivity, m.id, status = if (allowed) "allowed" else "denied")
            ChatState.changed(thread.id)
        }
    }

    private fun dp(v: Int) = Math.round(v * resources.displayMetrics.density)
}
