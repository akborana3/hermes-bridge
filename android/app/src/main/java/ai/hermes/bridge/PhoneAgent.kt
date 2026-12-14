package ai.hermes.bridge

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * v10 DIRECT mode: on-device agent loop. Reads the active provider/model straight
 * from the "ai_config" SharedPreferences (SHARED CONTRACT in V10_PLAN.md — no
 * dependency on AiProviders), calls any OpenAI-compatible /chat/completions with
 * PhoneTools schemas, executes tool_calls through CommandDispatcher and emits the
 * same v9 JauntyEvents broadcasts as the relay path so the UI works in both modes.
 *
 * Destructive tools (sms_send/call/file_delete) block on an approval card; the UI
 * resolves the wait via [resolveApproval]. Network runs on an IO thread; every UI
 * event is posted to the main thread.
 */
object PhoneAgent {

    private const val TAG = "PhoneAgent"
    private const val MAX_ITERS = 12
    private const val APPROVAL_TIMEOUT_S = 120L
    private const val HISTORY_CAP = 48
    private const val TOOL_RESULT_CAP = 12000

    private const val SYSTEM_PROMPT =
        "You control this Android phone via tools. Call observe before acting. Use act to tap/type. " +
        "Use find_nodes to locate/verify elements without clicking, wait after actions that trigger " +
        "loading or navigation (instead of guessing delays), and scroll to reveal more content. " +
        "Be concise. Confirm destructive actions. Destructive tools (sms_send, call, file_delete) " +
        "are gated by a user approval card — ask the user before calling them. When the task is " +
        "done, reply with a short final answer and no tool calls."

    /** True while a run is in flight (drives the chat-head "Working…" state). */
    @Volatile var running = false
        private set

    private val io = Executors.newCachedThreadPool()
    private val main = Handler(Looper.getMainLooper())
    private val dispatcher = CommandDispatcher()
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    /**
     * v11: in-memory conversation history kept across turns for the whole
     * session (object lives for the process lifetime). Trimmed + sanitized per
     * request so long tasks continue coherently from earlier turns.
     * v12: one history per chat thread, so each bot keeps its own context.
     */
    private val histories = HashMap<String, JSONArray>()

    private fun historyFor(thread: String): JSONArray = synchronized(histories) {
        histories.getOrPut(thread) { JSONArray() }
    }


    // Pending destructive-tool approvals: id -> latch, resolved by the UI card.
    private val pendingApprovals = ConcurrentHashMap<String, CountDownLatch>()
    private val decisions = ConcurrentHashMap<String, Boolean>()

    // ---------------- public API ----------------

    /**
     * Runs the agent loop for [userText] on an IO thread. [onFinish] (main thread)
     * fires when the run ends — success, error or denial — so the caller can clear
     * its sending flag. All UI output goes through JauntyEvents broadcasts.
     */
    fun run(userText: String, ctx: Context, onFinish: (() -> Unit)? = null) =
        runFor(ChatState.openThread ?: "relay", userText, ctx, onFinish)

    /** Runs the agent loop for one chat thread. */
    fun runFor(thread: String, userText: String, ctx: Context, onFinish: (() -> Unit)? = null) {
        val app = ctx.applicationContext
        if (running) { onFinish?.let { main.post(it) }; return }
        running = true
        ChatState.runThread = thread
        io.execute {
            try {
                loop(app, thread, userText)
            } catch (e: Exception) {
                Log.w(TAG, "agent run failed", e)
                finish(app, thread, "Direct AI error: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                running = false
                if (ChatState.runThread == thread) ChatState.runThread = null
                onFinish?.let { main.post(it) }
            }
        }
    }

    /**
     * Resolves a pending destructive-tool approval (approval card tap).
     * Returns false when no approval with this id is pending (e.g. relay-mode
     * card or an expired request) so the caller can fall back / surface it.
     */
    fun resolveApproval(id: String, allowed: Boolean): Boolean {
        val latch = pendingApprovals[id] ?: return false
        decisions[id] = allowed
        latch.countDown()
        return true
    }

    /** Whether ai_config has a usable active provider + model (presence dot in direct mode). */
    fun hasProvider(ctx: Context): Boolean {
        val p = activeProvider(ctx) ?: return false
        return p.optString("baseUrl").isNotBlank() &&
            !aiConfig(ctx).getString("active_model", "").isNullOrBlank()
    }

    /** v11: start a fresh conversation session (drops the in-memory history). */
    fun clearHistory(thread: String? = null) {
        synchronized(histories) {
            if (thread == null) histories.clear() else histories.remove(thread)
        }
    }

    // ---------------- config (direct SharedPreferences read, per contract) ----------------

    private fun aiConfig(ctx: Context) = ctx.getSharedPreferences("ai_config", Context.MODE_PRIVATE)

    private fun activeProvider(ctx: Context): JSONObject? {
        val sp = aiConfig(ctx)
        val id = sp.getString("active_provider_id", "") ?: ""
        if (id.isBlank()) return null
        val arr = try {
            JSONArray(sp.getString("providers", "[]") ?: "[]")
        } catch (e: Exception) { JSONArray() }
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == id) return o
        }
        return null
    }

    // ---------------- agent loop ----------------

    private fun loop(ctx: Context, thread: String, userText: String) {
        val history = historyFor(thread)
        val provider = activeProvider(ctx)
        val model = aiConfig(ctx).getString("active_model", "")?.trim() ?: ""
        if (provider == null || provider.optString("baseUrl").isBlank() || model.isBlank()) {
            finish(ctx, thread, "Direct AI is not configured. Open Settings → AI CONTROL, add a provider and pick a model.")
            return
        }
        val baseUrl = provider.optString("baseUrl").trim().trimEnd('/')
        val apiKey = provider.optString("apiKey").trim()

        // Seed from the persisted conversation so a fresh process still sees
        // the thread's earlier turns (bot threads keep their own context).
        if (history.length() == 0) {
            val past = ChatStore.messages(ctx, thread, 24)
            for (m in past) {
                when (m.role) {
                    ChatStore.ROLE_USER -> history.put(JSONObject().put("role", "user").put("content", m.text))
                    ChatStore.ROLE_BOT -> if (m.text.isNotBlank()) history.put(JSONObject().put("role", "assistant").put("content", m.text))
                }
            }
            trimHistory(history)
        }
        history.put(JSONObject().put("role", "user").put("content", userText))
        trimHistory(history)
        val streamId = "direct-" + UUID.randomUUID()

        for (iter in 1..MAX_ITERS) {
            val messages = JSONArray()
            messages.put(JSONObject().put("role", "system").put("content", SYSTEM_PROMPT))
            val hist = sanitizedHistory(history)
            for (i in 0 until hist.length()) messages.put(hist.getJSONObject(i))

            // v11: visible planning trace before every model turn.
            val planId = "plan-$streamId-$iter"
            emitToolStep(ctx, planId, "plan", "Planning…", JauntyEvents.STATUS_RUNNING, "")
            val resp = try {
                chatCompletion(baseUrl, apiKey, model, messages)
            } catch (e: Exception) {
                emitToolStep(ctx, planId, "plan", "Planning…", JauntyEvents.STATUS_ERROR, e.message ?: "request failed")
                throw e
            }
            val msg = resp.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
            if (msg == null) {
                emitToolStep(ctx, planId, "plan", "Planning…", JauntyEvents.STATUS_ERROR, "empty response")
                finish(ctx, thread, "The AI returned an empty response. Try again.", streamId)
                return
            }

            val toolCalls = msg.optJSONArray("tool_calls")
            if (toolCalls != null && toolCalls.length() > 0) {
                emitToolStep(ctx, planId, "plan", "Planning…", JauntyEvents.STATUS_DONE,
                    "${toolCalls.length()} tool call" + if (toolCalls.length() == 1) "" else "s")
                // v11: interim reasoning (content alongside tool_calls) is streamed
                // to the bubble as its own finalized chunk so progress is visible.
                val thought = msg.optString("content").trim()
                if (thought.isNotEmpty()) emitStream(ctx, "thought-" + UUID.randomUUID(), thought, true)
                // Keep the assistant tool_calls turn verbatim, then one tool msg per call.
                val assistant = JSONObject().put("role", "assistant")
                val content = msg.opt("content")
                assistant.put("content", if (content == null || content == JSONObject.NULL) JSONObject.NULL else content)
                assistant.put("tool_calls", toolCalls)
                history.put(assistant)

                // v11: sequential execution is parallel-safe (one accessibility
                // gesture at a time); every call emits running -> done/error steps.
                for (i in 0 until toolCalls.length()) {
                    val call = toolCalls.optJSONObject(i) ?: continue
                    val callId = call.optString("id").ifBlank { "call-$iter-$i" }
                    val fnObj = call.optJSONObject("function") ?: JSONObject()
                    val name = fnObj.optString("name")
                    val params = try {
                        JSONObject(fnObj.optString("arguments", "{}").ifBlank { "{}" })
                    } catch (e: Exception) { JSONObject() }
                    val label = label(name, params)

                    emitToolStep(ctx, callId, name, label, JauntyEvents.STATUS_RUNNING, "")

                    if (PhoneTools.isDestructive(name)) {
                        val allowed = awaitApproval(ctx, callId, name, label, params)
                        if (!allowed) {
                            emitToolStep(ctx, callId, name, label, JauntyEvents.STATUS_ERROR, "denied by user")
                            history.put(toolMsg(callId, JSONObject().put("ok", false).put("error", "denied by user").toString()))
                            continue
                        }
                    }

                    val reply = try {
                        dispatcher.dispatch(callId, name, params)
                    } catch (e: Exception) {
                        JSONObject().put("id", callId).put("ok", false).put("error", e.message ?: "dispatch failed")
                    }
                    val ok = reply.optBoolean("ok", false)
                    val detail = if (ok) brief(reply.optJSONObject("result")) else reply.optString("error", "failed")
                    emitToolStep(ctx, callId, name, label,
                        if (ok) JauntyEvents.STATUS_DONE else JauntyEvents.STATUS_ERROR, detail)
                    history.put(toolMsg(callId, truncate(reply.toString(), TOOL_RESULT_CAP)))
                }
                trimHistory(history)
                continue
            }

            // Final answer (no tool_calls): stream bubble + hermes message, then stop.
            val text = msg.optString("content").trim()
            emitToolStep(ctx, planId, "plan", "Planning…", JauntyEvents.STATUS_DONE, "final answer")
            if (text.isEmpty()) {
                finish(ctx, thread, "The AI returned no answer. Try rephrasing.", streamId)
                return
            }
            history.put(JSONObject().put("role", "assistant").put("content", text))
            trimHistory(history)
            finish(ctx, thread, text, streamId)
            return
        }
        // v11: max-iterations guard with a GRACEFUL summary — ask the model
        // (tools disabled) to summarize progress and what remains, instead of
        // a hard stop. Falls back to a static note if the summary call fails.
        val guardId = "guard-$streamId"
        emitToolStep(ctx, guardId, "plan", "Step limit reached", JauntyEvents.STATUS_RUNNING, "summarizing progress…")
        val summary = try {
            val msgs = JSONArray()
            msgs.put(JSONObject().put("role", "system").put("content", SYSTEM_PROMPT))
            val hist = sanitizedHistory(history)
            for (i in 0 until hist.length()) msgs.put(hist.getJSONObject(i))
            msgs.put(JSONObject().put("role", "user").put("content",
                "You have reached the $MAX_ITERS-step limit for this task. Do NOT call any tools. " +
                "In 2-4 sentences summarize what you accomplished so far and what remains, so the " +
                "user can ask you to continue."))
            chatCompletion(baseUrl, apiKey, model, msgs, withTools = false)
                .optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
                ?.optString("content")?.trim() ?: ""
        } catch (e: Exception) {
            Log.w(TAG, "guard summary failed: ${e.message}")
            ""
        }
        val finalText = summary.ifBlank {
            "I ran $MAX_ITERS tool steps and hit the step limit before finishing. " +
            "Ask me to continue and I'll pick up from the current screen."
        }
        emitToolStep(ctx, guardId, "plan", "Step limit reached", JauntyEvents.STATUS_DONE, "summary ready")
        history.put(JSONObject().put("role", "assistant").put("content", finalText))
        trimHistory(history)
        finish(ctx, thread, finalText, streamId)
    }

    private fun chatCompletion(baseUrl: String, apiKey: String, model: String, messages: JSONArray, withTools: Boolean = true): JSONObject {
        val url = if (baseUrl.endsWith("/chat/completions")) baseUrl else "$baseUrl/chat/completions"
        val body = JSONObject()
            .put("model", model)
            .put("messages", messages)
        if (withTools) {
            body.put("tools", PhoneTools.schemas)
            body.put("tool_choice", "auto")
        }
        val rb = Request.Builder().url(url)
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (apiKey.isNotBlank()) rb.header("Authorization", "Bearer $apiKey")
        client.newCall(rb.build()).execute().use { resp ->
            val txt = resp.body?.string() ?: ""
            if (!resp.isSuccessful) {
                val snippet = try {
                    JSONObject(txt).optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() } ?: txt.take(200)
                } catch (e: Exception) { txt.take(200) }
                throw IOException("HTTP ${resp.code}: $snippet")
            }
            return JSONObject(txt)
        }
    }

    // ---------------- approvals ----------------

    /** Emits the approval card and blocks this IO thread until the UI decides (or timeout). */
    private fun awaitApproval(ctx: Context, id: String, name: String, label: String, params: JSONObject): Boolean {
        val latch = CountDownLatch(1)
        pendingApprovals[id] = latch
        emit(ctx, JauntyEvents.ACTION_APPROVAL, JSONObject()
            .put(JauntyEvents.KEY_KIND, JauntyEvents.KIND_APPROVAL_REQUEST)
            .put(JauntyEvents.KEY_ID, id)
            .put(JauntyEvents.KEY_TITLE, "Allow $label?")
            .put(JauntyEvents.KEY_DETAIL, "Direct AI wants to run a destructive action")
            .put(JauntyEvents.KEY_COMMAND, "$name(${truncate(params.toString(), 200)})")
            .put(JauntyEvents.EXTRA_THREAD, ChatState.runThread ?: ChatState.openThread ?: "relay"))
        return try {
            val decided = latch.await(APPROVAL_TIMEOUT_S, TimeUnit.SECONDS)
            decided && decisions.remove(id) == true
        } catch (e: InterruptedException) {
            false
        } finally {
            pendingApprovals.remove(id)
            decisions.remove(id)
        }
    }

    // ---------------- history hygiene ----------------

    private fun toolMsg(callId: String, content: String): JSONObject =
        JSONObject().put("role", "tool").put("tool_call_id", callId).put("content", content)

    private fun trimHistory(history: JSONArray) {
        while (history.length() > HISTORY_CAP) history.remove(0)
    }

    /**
     * Trimming can orphan messages: a tool msg without its assistant tool_calls
     * turn (or vice versa) is rejected by OpenAI-compatible APIs. Keep only
     * complete assistant(tool_calls)+tool pairs and plain user/assistant turns.
     */
    private fun sanitizedHistory(history: JSONArray): JSONArray {
        val resultIds = HashSet<String>()
        for (i in 0 until history.length()) {
            val m = history.optJSONObject(i) ?: continue
            if (m.optString("role") == "tool") resultIds.add(m.optString("tool_call_id"))
        }
        val out = JSONArray()
        val keptCallIds = HashSet<String>()
        for (i in 0 until history.length()) {
            val m = history.optJSONObject(i) ?: continue
            when (m.optString("role")) {
                "assistant" -> {
                    val calls = m.optJSONArray("tool_calls")
                    if (calls == null || calls.length() == 0) { out.put(m); continue }
                    var complete = true
                    for (j in 0 until calls.length()) {
                        val cid = calls.optJSONObject(j)?.optString("id") ?: ""
                        if (cid !in resultIds) { complete = false; break }
                    }
                    if (complete) {
                        for (j in 0 until calls.length()) keptCallIds.add(calls.getJSONObject(j).optString("id"))
                        out.put(m)
                    }
                }
                "tool" -> if (m.optString("tool_call_id") in keptCallIds) out.put(m)
                else -> out.put(m)
            }
        }
        return out
    }

    // ---------------- UI events (main thread, same wire format as the relay) ----------------

    private fun emitToolStep(ctx: Context, id: String, tool: String, label: String, status: String, detail: String) {
        emit(ctx, JauntyEvents.ACTION_TOOL_STEP, JSONObject()
            .put(JauntyEvents.KEY_KIND, JauntyEvents.KIND_TOOL_STEP)
            .put(JauntyEvents.KEY_ID, id)
            .put(JauntyEvents.KEY_TOOL, tool)
            .put(JauntyEvents.KEY_LABEL, label)
            .put(JauntyEvents.KEY_STATUS, status)
            .put(JauntyEvents.KEY_DETAIL, detail)
            .put(JauntyEvents.EXTRA_THREAD, ChatState.runThread ?: ChatState.openThread ?: "relay"))
    }

    /** v11: stream chunk (bubble progress). done=true finalizes the bubble id. */
    private fun emitStream(ctx: Context, id: String, text: String, done: Boolean) {
        emit(ctx, JauntyEvents.ACTION_STREAM, JSONObject()
            .put(JauntyEvents.KEY_KIND, JauntyEvents.KIND_STREAM)
            .put(JauntyEvents.KEY_ID, id)
            .put(JauntyEvents.KEY_TEXT, text)
            .put(JauntyEvents.KEY_DONE, done)
            .put(JauntyEvents.EXTRA_THREAD, ChatState.runThread ?: ChatState.openThread ?: "relay"))
    }

    private fun emit(ctx: Context, action: String, payload: JSONObject) {
        payload.put(JauntyEvents.EXTRA_THREAD, ChatState.runThread ?: ChatState.openThread ?: "relay")
        main.post { broadcast(ctx, action, payload) }
    }

    private fun broadcast(ctx: Context, action: String, payload: JSONObject) {
        val intent = Intent(action).setPackage(ctx.packageName)
            .putExtra(JauntyEvents.EXTRA_DATA, payload.toString())
        ctx.sendBroadcast(intent)
    }

    /**
     * Final answer: stream bubble (typewriter) + ACTION_HERMES_MESSAGE, mirroring
     * BridgeService.onHermesMessage (persist + TTS) so captions/face behave the
     * same in both modes. Stream is sent first; showHermes dedupes against it.
     */
    private fun finish(ctx: Context, thread: String, text: String, streamId: String = "direct-" + UUID.randomUUID()) {
        main.post {
            try {
                Prefs.setLastHermesMessage(ctx, text)
                try { ChatRecorder.reply(ctx, thread, text) } catch (e: Exception) { Log.w(TAG, "chat persist failed: ${e.message}") }
                BridgeRuntime.ttsText = text
                broadcast(ctx, JauntyEvents.ACTION_STREAM, JSONObject()
                    .put(JauntyEvents.KEY_KIND, JauntyEvents.KIND_STREAM)
                    .put(JauntyEvents.KEY_ID, streamId)
                    .put(JauntyEvents.KEY_TEXT, text)
                    .put(JauntyEvents.KEY_DONE, true))
                ctx.sendBroadcast(Intent(MainActivity.ACTION_HERMES_MESSAGE)
                    .setPackage(ctx.packageName).putExtra("text", text))
                // v11: pass mute explicitly per call — never touch the shared
                // one-shot flag, so the relay reply path cannot race us over it.
                try {
                    SpeechOutput.speak(text, muted = !Prefs.speakReplies(ctx))
                } catch (e: Exception) {
                    Log.w(TAG, "tts on direct reply failed: ${e.message}")
                }
            } catch (e: Exception) {
                Log.w(TAG, "finish broadcast failed: ${e.message}")
            }
        }
    }

    // ---------------- small helpers ----------------

    private fun label(name: String, p: JSONObject): String = when (name) {
        "observe" -> "observe screen"
        "act" -> "act ${p.optString("type")}" +
            if (p.optString("type") == "tap") " (${p.optInt("x")},${p.optInt("y")})" else ""
        "open_app" -> "open ${p.optString("pkg")}"
        "open_url" -> "open URL"
        "tap_text" -> "tap “${truncate(p.optString("text"), 30)}”"
        "find_nodes" -> "find “${truncate(p.optString("text"), 30)}”"
        "wait" -> "wait for “${truncate(p.optString("text"), 30)}”"
        "screenshot" -> "screenshot"
        "sms_send" -> "SMS to ${p.optString("to")}"
        "call" -> "call ${p.optString("number")}"
        "file_delete" -> "delete ${p.optString("path").substringAfterLast('/')}"
        "clipboard_write" -> "copy text"
        "search_contacts" -> "search contacts"
        "press_key" -> "press ${p.optString("key")}"
        "scroll" -> "scroll ${p.optString("direction", "down")}"
        else -> name.replace('_', ' ')
    }

    private fun brief(result: JSONObject?): String {
        if (result == null) return "ok"
        result.optJSONArray("nodes")?.let { return "${it.length()} nodes" }
        return truncate(result.toString(), 90)
    }

    private fun truncate(s: String, n: Int): String =
        if (s.length <= n) s else s.take(n) + "…[truncated]"
}
