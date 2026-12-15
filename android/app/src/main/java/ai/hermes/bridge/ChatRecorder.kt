package ai.hermes.bridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.CopyOnWriteArraySet

/** Which conversation the UI is looking at + a tiny change bus. */
object ChatState {
    /** Thread currently visible on screen (events for it don't bump unread). */
    @Volatile var openThread: String? = null

    /** Thread the in-flight agent run belongs to. */
    @Volatile var runThread: String? = null

    private val listeners = CopyOnWriteArraySet<(String) -> Unit>()

    fun watch(l: (String) -> Unit) { listeners.add(l) }
    fun unwatch(l: (String) -> Unit) { listeners.remove(l) }
    fun changed(thread: String) {
        for (l in listeners) {
            try { l(thread) } catch (_: Exception) {}
        }
    }
}

/**
 * App-lifetime recorder: turns the JauntyEvents broadcast stream (relay and
 * direct AI both emit it) into persisted messages, so history survives the
 * screen. Registered once from the Application.
 */
object ChatRecorder {
    private var registered = false
    private val streamMessages = HashMap<String, String>()   // stream id -> message id
    private val streamText = HashMap<String, StringBuilder>()
    private val toolMessages = HashMap<String, String>()     // tool step id -> message id
    private val lastFinished = HashMap<String, String>()     // thread -> last finished bot text

    private fun thread(): String = ChatState.runThread ?: ChatState.openThread ?: "relay"

    fun register(ctx: Context) {
        if (registered) return
        registered = true
        val app = ctx.applicationContext
        val rec = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                try {
                    val raw = i.getStringExtra(JauntyEvents.EXTRA_DATA)
                    val o = if (raw.isNullOrBlank()) JSONObject() else try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
                    when (i.action) {
                        JauntyEvents.ACTION_STREAM -> onStream(app, o, o.optString(JauntyEvents.EXTRA_THREAD).ifBlank { thread() })
                        JauntyEvents.ACTION_TOOL_STEP -> onTool(app, o, o.optString(JauntyEvents.EXTRA_THREAD).ifBlank { thread() })
                        JauntyEvents.ACTION_APPROVAL -> onApproval(app, o, o.optString(JauntyEvents.EXTRA_THREAD).ifBlank { thread() })
                        MainActivity.ACTION_HERMES_MESSAGE -> if (!i.getBooleanExtra("stored",false)) onFinal(app, i.getStringExtra("text") ?: "")
                    }
                } catch (_: Exception) { }
            }
        }
        val f = IntentFilter().apply {
            addAction(JauntyEvents.ACTION_STREAM)
            addAction(JauntyEvents.ACTION_TOOL_STEP)
            addAction(JauntyEvents.ACTION_APPROVAL)
            addAction(MainActivity.ACTION_HERMES_MESSAGE)
        }
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(rec, f, Context.RECEIVER_NOT_EXPORTED)
        else androidx.core.content.ContextCompat.registerReceiver(app,rec,f,androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** Record the user's outgoing message in [threadId]. */
    fun user(ctx: Context, threadId: String, text: String): ChatStore.Message {
        lastFinished.remove(threadId)
        val t = ChatStore.thread(ctx, threadId)
        if (t != null && (t.lastText == "New conversation" || t.lastText.isBlank())) {
            val raw = text.replace('\n', ' ').trim()
            val title = if (raw.length <= 34) raw else raw.substring(0, 34).substringBeforeLast(' ') + "…"
            ChatStore.rename(ctx, threadId, title)
        }
        val m = ChatStore.add(ctx, ChatStore.Message(
            "m-" + UUID.randomUUID().toString().take(10), threadId, ChatStore.ROLE_USER,
            ChatStore.MSG_TEXT, text, "", "", System.currentTimeMillis(), ""
        ))
        ChatStore.setDraft(ctx, threadId, "")
        ChatState.changed(threadId)
        return m
    }

    /** Optimistic system/error note. */
    fun note(ctx: Context, threadId: String, text: String) {
        ChatStore.add(ctx, ChatStore.Message(
            "m-" + UUID.randomUUID().toString().take(10), threadId, ChatStore.ROLE_SYSTEM,
            ChatStore.MSG_ERROR, text, "", "", System.currentTimeMillis(), ""
        ))
        ChatState.changed(threadId)
    }

    /** Persist an agent reply directly (relay or direct), with dedupe. */
    fun reply(ctx: Context, thread: String, text: String, local: Boolean = false) {
        if (text.isBlank()) return
        val recent = ChatStore.messages(ctx, thread, 6).lastOrNull()
        if (recent != null && recent.role == ChatStore.ROLE_BOT && recent.text.trim() == text.trim()) {
            lastFinished[thread] = text
            return
        }
        lastFinished[thread] = text
        ChatStore.add(ctx, ChatStore.Message(
            "f-" + UUID.randomUUID().toString().take(10), thread, ChatStore.ROLE_BOT,
            ChatStore.MSG_TEXT, text, "", "done", System.currentTimeMillis(), if (local) "local_result" else ""
        ))
        ChatState.changed(thread)
    }

    /** Persist a Jaunty event without going through a broadcast. */
    fun handle(ctx: Context, action: String, o: JSONObject, thread: String) {
        when (action) {
            JauntyEvents.ACTION_STREAM -> onStream(ctx, o, thread)
            JauntyEvents.ACTION_TOOL_STEP -> onTool(ctx, o, thread)
            JauntyEvents.ACTION_APPROVAL -> onApproval(ctx, o, thread)
            MainActivity.ACTION_HERMES_MESSAGE -> reply(ctx, thread, o.optString("text"))
        }
    }

    private fun onStream(ctx: Context, o: JSONObject, thread: String = thread()) {
        val sid = o.optString(JauntyEvents.KEY_ID)
        val chunk = o.optString(JauntyEvents.KEY_TEXT)
        val done = o.optBoolean(JauntyEvents.KEY_DONE, false)
        if (sid.isBlank()) return
        var mid = streamMessages[sid]
        if (mid == null) {
            mid = "s-" + sid
            streamMessages[sid] = mid
            streamText[sid] = StringBuilder()
            ChatStore.add(ctx, ChatStore.Message(mid, thread, ChatStore.ROLE_BOT, ChatStore.MSG_TEXT, "", "", "streaming", System.currentTimeMillis(), ""))
        }
        if (chunk.isNotEmpty()) {
            streamText[sid]?.append(chunk)
            ChatStore.updateMessage(ctx, mid, text = streamText[sid].toString())
        }
        if (done) {
            val finalText = streamText[sid]?.toString() ?: ""
            ChatStore.updateMessage(ctx, mid, status = "done")
            if (finalText.isNotBlank()) lastFinished[thread] = finalText
            streamMessages.remove(sid)
            streamText.remove(sid)
        }
        ChatState.changed(thread)
    }

    private fun onTool(ctx: Context, o: JSONObject, thread: String = thread()) {
        val id = o.optString(JauntyEvents.KEY_ID); if (id.isBlank()) return
        val tool = o.optString(JauntyEvents.KEY_TOOL)
        val label = o.optString(JauntyEvents.KEY_LABEL).ifBlank { tool }
        val status = o.optString(JauntyEvents.KEY_STATUS, JauntyEvents.STATUS_RUNNING)
        val detail = o.optString(JauntyEvents.KEY_DETAIL)
        val mid = toolMessages[id]
        if (mid == null) {
            // planning traces are noise once the answer lands; still shown live
            val m = ChatStore.Message(
                "t-" + id, thread, ChatStore.ROLE_TOOL, ChatStore.MSG_TOOL,
                label, detail, status, System.currentTimeMillis(), tool
            )
            ChatStore.add(ctx, m)
            toolMessages[id] = m.id
        } else {
            val cur = ChatStore.message(ctx, mid)
            ChatStore.updateMessage(ctx, mid, text = if (status == JauntyEvents.STATUS_RUNNING) label else "Ran $label",
                detail = detail, status = status)
            if (cur == null) ChatStore.add(ctx, ChatStore.Message(mid, thread, ChatStore.ROLE_TOOL, ChatStore.MSG_TOOL, label, detail, status, System.currentTimeMillis(), tool))
        }
        ChatState.changed(thread)
    }

    private fun onApproval(ctx: Context, o: JSONObject, thread: String = thread()) {
        val id = o.optString(JauntyEvents.KEY_ID); if (id.isBlank()) return
        ChatStore.add(ctx, ChatStore.Message(
            "a-peer-" + id, thread, ChatStore.ROLE_APPROVAL, ChatStore.MSG_APPROVAL,
            o.optString(JauntyEvents.KEY_TITLE, "Allow this action?"),
            o.optString(JauntyEvents.KEY_DETAIL), "pending", System.currentTimeMillis(),
            o.optString(JauntyEvents.KEY_COMMAND)
        ))
        ChatState.changed(thread)
    }

    /** Final answer broadcast: skip when the stream already stored it. */
    private fun onFinal(ctx: Context, text: String) {
        if (text.isBlank()) return
        val thread = ChatState.runThread ?: ChatState.openThread ?: "relay"
        if (lastFinished[thread] == text) return
        lastFinished[thread] = text
        // if a completed stream message exists with the same text, leave it
        val recent = ChatStore.messages(ctx, thread, 6).lastOrNull()
        if (recent != null && recent.role == ChatStore.ROLE_BOT && recent.text.trim() == text.trim()) return
        ChatStore.add(ctx, ChatStore.Message(
            "f-" + UUID.randomUUID().toString().take(10), thread, ChatStore.ROLE_BOT,
            ChatStore.MSG_TEXT, text, "", "done", System.currentTimeMillis(), ""
        ))
        ChatState.changed(thread)
    }
}
