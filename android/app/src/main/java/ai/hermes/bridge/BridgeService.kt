package ai.hermes.bridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Foreground service holding the outbound WebSocket to the relay.
 * Connects to wss://<host>/phone with bearer authentication, reconnects with
 * backoff (5s..60s), dispatches {id, action, params} commands and replies
 * {id, ok, result|error} per PROTOCOL.md v1.
 */
class BridgeService : Service() {

    companion object {
        const val TAG = "BridgeService"
        const val CHANNEL_ID = "bridge"
        const val ACTION_CONNECT = "ai.hermes.bridge.CONNECT"
        const val ACTION_DISCONNECT = "ai.hermes.bridge.DISCONNECT"
        const val EXTRA_URL = "url"
        const val EXTRA_TOKEN = "token"

        @Volatile var isRunning = false
            private set

        fun sendToPhone(obj: JSONObject) {
            webSocket?.send(obj.toString())
        }

        /**
         * Sends a phone→agent chat message over the relay WebSocket as
         * {type:"phone_message", id, text, ts}. Not a command response — the
         * relay routes it by type into its phone-message queue. Returns false
         * when the socket is down so the caller can surface the failure.
         */
        fun sendPhoneMessage(text: String): Boolean {
            val ws = webSocket ?: return false
            val ctx=BridgeContextHolder.context ?: return false
            if(!isRunning || Prefs.connState(ctx)!="connected") return false
            val msg = JSONObject()
                .put("type", "phone_message")
                .put("id", java.util.UUID.randomUUID().toString())
                .put("text", text)
                .put("ts", System.currentTimeMillis())
            if(!RelayProgress.begin(msg.getString("id"))) return false
            val sent=ws.send(msg.toString())
            if(!sent) RelayProgress.end()
            return sent
        }

        /**
         * Phone→relay approval decision for a pending approval_request card:
         * WS {type:"approval_response", id, allowed}. The relay resolves its
         * in-memory approval Map so the agent's GET /approval poll unblocks.
         * Returns false when the socket is down (or id is blank) so the UI can
         * surface the failure instead of silently losing the decision.
         */
        fun sendApprovalResponse(id: String, allowed: Boolean): Boolean {
            if (id.isBlank()) return false
            val ws = webSocket ?: return false
            val msg = JSONObject()
                .put("type", "approval_response")
                .put("id", id)
                .put("allowed", allowed)
            return ws.send(msg.toString())
        }

        @Volatile private var webSocket: WebSocket? = null
    }

    private lateinit var client: OkHttpClient
    private var promoted=false
    private var backoffMs = 5000L
    @Volatile private var shouldRun = false
    @Volatile private var connectionGeneration = 0L
    private val dispatcher = CommandDispatcher()
    private val commands = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)

    private inner class WsListener(private val generation: Long) : WebSocketListener() {
        @Volatile private var current: RelayCommand? = null

        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (generation != connectionGeneration || !shouldRun) {
                // Superseded/abandoned sockets must not linger: the relay would
                // keep them as "the phone" and reject the live connection (4409).
                try { webSocket.close(1000, "stale connection") } catch (_: Exception) {}
                return
            }
            backoffMs = 5000L
            Prefs.setLastRelayError(this@BridgeService, "")
            updateState("connected")
            isRunning = true
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            current?.cancel()
            if (generation != connectionGeneration || !shouldRun) return
            try { webSocket.cancel() } catch (_: Exception) {}
            Log.w(TAG, "relay connection failed")
            Prefs.setLastRelayError(this@BridgeService,when(response?.code) {
                401,403 -> "Check the device token and proxy authorization."
                else -> "Check host, TLS and network access."
            })
            updateState("waiting for relay")
            scheduleReconnect()
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            current?.cancel()
            if (generation != connectionGeneration || !shouldRun) return
            if(code==4410 || code==4401) {
                shouldRun=false
                updateState("disconnected")
                stopSelf()
            } else {
                updateState("waiting for relay")
                scheduleReconnect()
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            current?.cancel()
            webSocket.close(code, reason)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (generation != connectionGeneration || !shouldRun) return
            try {
                val msg = JSONObject(text)
                if (msg.optString("action")=="guest_request") return
                if (msg.optString("action")=="cancel") {
                    current?.cancel(msg.opt("id"))
                    return
                }
                // Inbound agent→phone push (not a command): broadcast for display
                // and optional TTS speak-back, no reply is sent.
                if (msg.optString("action") == "hermes_message") {
                    val text0 = msg.optJSONObject("params")?.optString("text") ?: msg.optString("text")
                    if (text0.isNotBlank()) {
                        if(msg.optJSONObject("params")?.has("schedule_id")!=true) RelayProgress.end(id=msg.optJSONObject("params")?.optString("reply_to").orEmpty())
                        onHermesMessage(text0)
                    }
                    return
                }
                // v9 Jaunty events: relay pushes {action:"hermes_event", params:{kind,…}}.
                // Route by params.kind to app-scoped broadcasts; no command reply.
                if (msg.optString("action") == "hermes_event") {
                    onHermesEvent(msg.optJSONObject("params") ?: JSONObject())
                    return
                }
                // Direct approval push (params may be nested or top-level fields).
                if (msg.optString("action") == "approval_request") {
                    broadcastJauntyEvent(JauntyEvents.ACTION_APPROVAL, msg.optJSONObject("params") ?: msg)
                    return
                }
                // Type-tagged messages from the relay are not command responses.
                if (msg.optString("type").isNotEmpty() && msg.optString("action").isEmpty()) return
                val wireId = msg.opt("id") ?: return
                val id = wireId.toString()
                val action = msg.optString("action", "")
                val params = msg.optJSONObject("params") ?: JSONObject()
                val ctx = this@BridgeService
                val wait = msg.optLong("timeout_ms", 30000).coerceIn(1000L,120000L)
                val until = android.os.SystemClock.elapsedRealtime() + wait - 400
                if (PhoneAgent.running || !busy.compareAndSet(false, true)) {
                    webSocket.send(JSONObject().put("id",msg.opt("id")).put("ok",false).put("error","Phone busy").toString())
                    return
                }
                val command = RelayCommand(wireId)
                current = command
                RelayProgress.progress("Working on phone…")
                commands.execute {
                    try {
                        val reply = try {
                            check(AiProviders.getMode(ctx) == AiProviders.MODE_RELAY) { "Relay disabled" }
                            check(ActionGate.authorize(ctx,"relay",action,params,true,wait / 1000,
                                onReview = { reviewId ->
                                    command.onReview { ActionGate.decide(reviewId, false) }
                                })) { "Not approved" }
                            check(generation == connectionGeneration && shouldRun && webSocket === Companion.webSocket &&
                                android.os.SystemClock.elapsedRealtime() < until && AiProviders.getMode(ctx) == AiProviders.MODE_RELAY) { "Expired" }
                            check(command.beginDispatch()) { "Cancelled" }
                            dispatcher.dispatch(id,action,params)
                        } catch (e: Exception) { JSONObject().put("ok",false).put("error",e.message ?: "Denied") }
                        reply.put("id",msg.opt("id"))
                        webSocket.send(reply.toString())
                    } finally {
                        current = null
                        busy.set(false)
                        RelayProgress.progress("Waiting for reply…")
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Invalid relay message")
            }
        }

        private fun onHermesMessage(text: String) {
            val ctx = this@BridgeService
            // Persist first: chat history must not depend on broadcast delivery.
            try { ChatRecorder.reply(ctx, "relay", text) } catch (e: Exception) { Log.w(TAG, "Chat storage failed") }
            Prefs.setLastHermesMessage(ctx, text)
            // Always expose the reply text to the UI so captions/orb render even
            // when audio is muted or the voice engine fails.
            BridgeRuntime.ttsText = text
            val intent = Intent(MainActivity.ACTION_HERMES_MESSAGE)
            intent.setPackage(packageName)
            intent.putExtra("text", text).putExtra("stored", true)
            sendBroadcast(intent)
            try {
                if (Prefs.speakReplies(ctx)) SpeechOutput.speak(text)
            } catch (e: Exception) {
                Log.w(TAG,"Voice playback unavailable")
            }
        }

        /** Routes a hermes_event params object to the matching Jaunty broadcast. */
        private fun onHermesEvent(params: JSONObject) {
            val action = when (params.optString(JauntyEvents.KEY_KIND)) {
                "progress" -> {
                    val id=params.optString("id")
                    if(id.isNotEmpty()) RelayProgress.progress(if(params.optString("status")=="working") "Working…" else "Thinking…",id)
                    return
                }
                JauntyEvents.KIND_TOOL_STEP -> JauntyEvents.ACTION_TOOL_STEP
                JauntyEvents.KIND_STREAM -> JauntyEvents.ACTION_STREAM
                JauntyEvents.KIND_APPROVAL_REQUEST -> JauntyEvents.ACTION_APPROVAL
                else -> {
                    Log.w(TAG, "Unknown relay event")
                    return
                }
            }
            broadcastJauntyEvent(action, params)
        }

        /** App-scoped broadcast carrying the params JSON verbatim as extra "data". */
        private fun broadcastJauntyEvent(action: String, params: JSONObject) {

            when(action) {
                JauntyEvents.ACTION_STREAM -> if(params.optBoolean(JauntyEvents.KEY_DONE)) RelayProgress.end()
                    else RelayProgress.progress("Typing…")
                JauntyEvents.ACTION_APPROVAL -> RelayProgress.progress("Waiting for approval")
                JauntyEvents.ACTION_TOOL_STEP -> RelayProgress.progress(if(params.optString("status")=="running") "Working…" else "Waiting for reply…")
            }
            params.put(JauntyEvents.EXTRA_THREAD, "relay")
            val intent = Intent(action)
            intent.setPackage(packageName)
            intent.putExtra(JauntyEvents.EXTRA_DATA, params.toString())
            sendBroadcast(intent)
        }
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    private fun scheduleReconnect() {
        if (!shouldRun) return
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ connect() }, backoffMs)
        backoffMs = (backoffMs * 2).coerceAtMost(60_000L)
    }

    private fun connect() {
        if (!shouldRun) return
        val url = Prefs.serverUrl(this)
        val token = Prefs.deviceToken(this)
        if (url.isNullOrBlank() || token.isNullOrBlank()) {
            updateState("not configured (server URL / token missing)")
            scheduleReconnect()
            return
        }
        connectionGeneration++
        webSocket?.cancel()
        updateState("waiting for relay")
        try {
            val base=requireNotNull(PrivacyRules.relayBase(url)).replaceFirst("https://","wss://")
            val request = Request.Builder().url("$base/phone").header("Authorization","Bearer $token").build()
            webSocket = client.newWebSocket(request, WsListener(connectionGeneration))
        } catch (_: Exception) { updateState("invalid relay URL"); scheduleReconnect() }
    }

    private fun updateState(state: String) {
        Prefs.setConnState(this, state)
        if(state!="connected") RelayProgress.end("Relay disconnected. Check the last request before resending.")
        val intent = Intent(MainActivity.ACTION_STATE)
        intent.setPackage(packageName)
        sendBroadcast(intent)
    }

    override fun onCreate() {
        super.onCreate()
        BridgeContextHolder.init(this)
        SpeechOutput.init()
        client = OkHttpClient.Builder()
            .followRedirects(false)
            .pingInterval(20, TimeUnit.SECONDS)
            .connectTimeout(15, TimeUnit.SECONDS)
            .build()
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Hermes Bridge", NotificationManager.IMPORTANCE_LOW)
        )
        val notif: Notification =
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Hermes Bridge")
                .setContentText("Relay link active")
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setOngoing(true)
                .build()
        try {
            startForeground(1,notif)
            promoted=true
        } catch (_:RuntimeException) {
            Prefs.setLastRelayError(this,"Android blocked background sync. Reconnect from Settings.")
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if(!promoted || AiProviders.getMode(this)!=AiProviders.MODE_RELAY) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                shouldRun = false
                webSocket?.close(1000, "bye")
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                intent?.getStringExtra(EXTRA_URL)?.let { Prefs.setServerUrl(this, it) }
                // Device token is generated locally, never supplied by an intent.
            }
        }
        shouldRun = true
        isRunning = true
        connect()
        return START_STICKY
    }

    override fun onTimeout(startId:Int,fgsType:Int) {
        shouldRun=false
        connectionGeneration++
        stopSelf()
    }

    override fun onDestroy() {
        shouldRun = false
        commands.shutdownNow()
        isRunning = false
        updateState("disconnected")
        handler.removeCallbacksAndMessages(null)
        webSocket?.cancel()
        webSocket=null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
