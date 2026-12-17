package ai.hermes.bridge

import android.content.Context
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.widget.Toast
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Replies default to silent. Device playback uses Android TTS. Online speech
 * needs independent consent and only consults a paired host in Relay mode. */
object VoiceEngine {
    private const val TAG = "VoiceEngine"

    /** Voices exposed to the UI. Order is intentionally stable. */
    val VOICES: List<String> = listOf(
        "alloy", "echo", "fable", "onyx", "nova", "shimmer",
        "af_heart", "af_bella", "af_sarah", "am_adam", "am_michael"
    )
    const val DEFAULT_VOICE = "af_heart"

    private const val ENDPOINT = "https://monica.im/api/audio/speech"

    /** Relay path: POST /tts at the same host as the phone WebSocket. */
    private const val TTS_PATH = "/tts"

    /** Speech is capped at ~450 chars to avoid 1MB+ MP3 payloads. */
    private const val MAX_SPEECH_CHARS = 450

    /** LRU cache holds at most 20 text+voice -> mp3 entries. */
    private const val MAX_CACHE_ENTRIES = 20

    /** Rate-limit retries: 1.5s, 3s, 6s (max 3 retries after the first try). */
    private const val MAX_RETRIES = 3
    private val RETRY_DELAYS_MS = longArrayOf(1500L, 3000L, 6000L)

    /** Clear, user-facing message persisted after rate-limit retries exhaust. */
    private const val RATE_LIMIT_MESSAGE = "Rate limited by voice service — retry in a minute"

    /** True while a request is speaking (network MP3 or system fallback). */
    @Volatile var speaking: Boolean = false
        private set

    private val mainHandler = Handler(Looper.getMainLooper())
    private val gen = AtomicLong(0L)


    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS) // relay may spend ~10s retrying an upstream 429
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    // --- bounded in-memory LRU cache (text+voice -> mp3 File in cacheDir) ---
    private val cacheLock = Any()
    private val audioCache = object : LinkedHashMap<String, File>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, File>?): Boolean {
            return if (size > MAX_CACHE_ENTRIES) {
                try { eldest?.value?.delete() } catch (_: Exception) {}
                true
            } else {
                false
            }
        }
    }

    @Volatile private var mediaPlayer: MediaPlayer? = null
    private var systemTts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    @Volatile private var pendingFallback: Req? = null

    /** One in-flight request. */
    @Volatile private var current: Req? = null

    // --- queryable diagnostics (surfaced by lastStatus() over /cmd voice_status) ---
    @Volatile private var lastVoice: String = DEFAULT_VOICE
    @Volatile private var lastHttpCode: Int = -1
    @Volatile private var lastContentType: String = ""
    @Volatile private var lastByteCount: Int = -1
    @Volatile private var lastError: String = ""
    @Volatile private var lastEngine: String = "none" // "monica-mp3" | "system-tts" | "none"
    /** v6 public engine label: "relay" | "direct" | "system". */
    @Volatile private var currentEngine: String = "relay"
    @Volatile private var lastTs: Long = 0L
    @Volatile private var ttsUsed: Boolean = false
    /** v11: true when the last request fell back to system TTS after relay+direct failed. */
    @Volatile private var lastFallbackUsed: Boolean = false
    // v5.1 diagnostics
    @Volatile private var lastRateLimited: Boolean = false
    @Volatile private var lastCacheHit: Boolean = false
    @Volatile private var lastTruncated: Boolean = false
    @Volatile private var lastAttempts: Int = 0

    private class Req(
        val id: Long,
        val text: String,
        val ctx: Context,
        val onStart: (() -> Unit)?,
        val onDone: (() -> Unit)?,
        val onError: ((String) -> Unit)?,
        /** True when audio is intentionally muted (user disabled reply speech). */
        val muted: Boolean = false
    ) {
        @Volatile var started = false
        @Volatile var finished = false
        @Volatile var audioFile: File? = null
        /** True when audioFile is a managed cache file that must survive playback. */
        @Volatile var keepFile: Boolean = false
    }

    private fun isCurrent(r: Req) = current === r && r.id == gen.get()

    /**
     * Convert the WebSocket server URL (e.g. wss://host/phone or https://host)
     * into the relay's HTTP base URL for POST /tts. Returns null if unusable.
     */
    private fun relayTtsUrl(ctx: Context): String? =
        PrivacyRules.relayBase(Prefs.serverUrl(ctx))?.plus(TTS_PATH)

    // --- v11: engine-owned prefs (Prefs.kt/"bridge_prefs" is owned elsewhere) ---

    private fun voiceCfg(ctx: Context) =
        ctx.getSharedPreferences("voice_cfg", Context.MODE_PRIVATE)

    /**
     * v11 system-TTS fallback flag, default TRUE: when relay AND direct both
     * fail, audio still plays through the platform TextToSpeech. API-only
     * users can disable it (strictVoice error surfacing is preserved either
     * way). Lives in our own "voice_cfg" file so no other agent's prefs change.
     */
    fun systemFallbackEnabled(ctx: Context): Boolean = try {
        voiceCfg(ctx).getBoolean("system_fallback", true)
    } catch (_: Exception) { true }

    fun setSystemFallback(ctx: Context, enabled: Boolean) {
        try { voiceCfg(ctx).edit().putBoolean("system_fallback", enabled).apply() }
        catch (_: Exception) {}
    }

    /** Initialise the Android speech engine lazily on first audible playback. */
    fun init() = Unit

    fun speak(
        text: String,
        ctx: Context,
        onStart: (() -> Unit)? = null,
        onDone: (() -> Unit)? = null,
        onError: ((String) -> Unit)? = null,
        mutedOverride: Boolean? = null
    ) {
        val appCtx=ctx.applicationContext
        if (Looper.myLooper()!=Looper.getMainLooper()) {
            mainHandler.post { speak(text,appCtx,onStart,onDone,onError,mutedOverride) }
            return
        }
        val route=PrivacyRules.voice(mutedOverride==true,Prefs.onlineVoice(appCtx))
        if(route==PrivacyRules.Voice.SILENT) {
            onDone?.invoke()
            return
        }
        cancelCurrent(notifyDone=false)
        val r=Req(gen.incrementAndGet(),text,appCtx,onStart,onDone,onError)
        current=r
        onSpeechStart(r)
        if(route==PrivacyRules.Voice.DEVICE) {
            lastError=""
            lastAttempts=0
            startSystemFallback(r,primary=true)
            return
        }

        val voice = Prefs.voice(appCtx)
        lastVoice = voice
        currentEngine = "relay" // primary path; flips to "direct"/"system" on fallback

        // v5.1: truncate for synthesis only; captions are owned by the UI.
        val (wasTruncated, speechText) = truncateForSpeech(text)
        lastTruncated = wasTruncated
        lastRateLimited = false
        lastCacheHit = false
        lastAttempts = 0
        lastFallbackUsed = false
        Log.i(
            TAG,
            "request start id=${r.id} voice=$voice chars=${text.length} " +
                "speechChars=${speechText.length} truncated=$wasTruncated strict=${Prefs.strictVoice(appCtx)}"
        )

        boundCacheDir(appCtx)
        val key = cacheKey(speechText, voice)
        val cached = getFromCache(key)
        if (cached != null) {
            // Cache hit: skip the network entirely.
            Log.i(TAG, "cache hit id=${r.id} keyHash=${key.hashCode()} file=${cached.name}")
            r.audioFile = cached
            r.keepFile = true
            lastCacheHit = true
            lastRateLimited = false
            lastAttempts = 0
            lastHttpCode = -1
            lastContentType = "audio/mpeg (cache)"
            lastByteCount = cached.length().toInt()
            mainHandler.post {
                if (!isCurrent(r)) return@post
                onSuccess(r, "relay")
                onSpeechStart(r)
                playMp3(r, cached)
            }
            return
        }

        doRequest(r,speechText,voice,1,useRelay=AiProviders.getMode(appCtx)==AiProviders.MODE_RELAY && BridgeService.isRunning)
    }

    /** Build and enqueue one HTTP attempt (attempt is 1-based). */
    private fun doRequest(r: Req, speechText: String, voice: String, attempt: Int, useRelay: Boolean = false) {
        lastAttempts = attempt
        if (!isCurrent(r)) return
        if(!Prefs.onlineVoice(r.ctx)) { mainHandler.post { finishQuietly(r) }; return }
        val request: Request
        if (useRelay) {
            val url = relayTtsUrl(r.ctx)
            if (url == null) {
                onRelayFailure(r, speechText, voice, "no usable relay server URL")
                return
            }
            val payload = JSONObject()
                .put("text", speechText)
                .put("voice", voice)
                .toString()
            request = Request.Builder()
                .url(url)
                .header("User-Agent", "HermesBridge/6")
                .header("Authorization", "Bearer " + Prefs.deviceToken(r.ctx))
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()
        } else {
            currentEngine = "direct"
            val payload = JSONObject()
                .put("input", speechText)
                .put("model", "elevenlabs")
                .put("voice_id", voice)
                .toString()
            request = Request.Builder()
                .url(ENDPOINT)
                .header("User-Agent", "Mozilla/5.0")
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()
        }
        val via = if (useRelay) "relay" else "direct"
        Log.i(TAG, "request id=${r.id} attempt=$attempt via=$via voice=$voice speechChars=${speechText.length}")
        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!isCurrent(r)) return
                val reason = "network error: ${e.message ?: "unknown"}"
                if (useRelay) onRelayFailure(r, speechText, voice, reason)
                else onFailure(r, reason)
            }

            override fun onResponse(call: Call, response: Response) {
                val code: Int
                val ctype: String
                val data: ByteArray
                try {
                    code = response.code
                    ctype = response.header("Content-Type") ?: ""
                    val limit=4L*1024*1024
                    data=response.peekBody(limit+1).bytes()
                    require(data.size<=limit) { "Audio too large" }
                } catch (e: Exception) {
                    if (isCurrent(r)) {
                        val reason = "audio read failed: ${e.message ?: "unknown"}"
                        if (useRelay) onRelayFailure(r, speechText, voice, reason)
                        else onFailure(r, reason)
                    }
                    return
                } finally {
                    response.close()
                }
                if (!isCurrent(r)) return
                lastHttpCode = code
                lastContentType = ctype
                lastByteCount = data.size
                Log.i(TAG, "response id=${r.id} attempt=$attempt via=$via code=$code contentType=$ctype bytes=${data.size}")

                if (useRelay) {
                    // Relay owns its own retries; any non-MP3 response means
                    // use the direct monica.im path instead.
                    val relayOk = code in 200..299 && !isRateLimited(code, ctype, data) &&
                        ctype.contains("audio", ignoreCase = true) && data.isNotEmpty() && looksLikeMp3(data)
                    if (!relayOk) {
                        onRelayFailure(r, speechText, voice, "HTTP $code", code, ctype, data.size)
                        return
                    }
                } else {
                    // monica.im rate limiting looks like: HTTP 200 +
                    // Content-Type: application/json + {"code":429,"msg":"rate limit"}.
                    if (isRateLimited(code, ctype, data)) {
                        handleRateLimit(r, code, ctype, data, attempt, speechText, voice)
                        return
                    }
                    if (code < 200 || code >= 300) {
                        onFailure(r, "HTTP $code", code, ctype, data.size)
                        return
                    }
                    if (data.isEmpty()) {
                        onFailure(r, "empty audio response", code, ctype, data.size)
                        return
                    }
                    if (!ctype.contains("audio", ignoreCase = true)) {
                        onFailure(r, "Unexpected audio content type", code, ctype, data.size)
                        return
                    }
                    if (!looksLikeMp3(data)) {
                        onFailure(r, "audio payload is not MP3 (bad magic)", code, ctype, data.size)
                        return
                    }
                }

                val key = cacheKey(speechText, voice)
                val cacheWriteOk = try {
                    val file = cacheFileFor(r.ctx, key)
                    file.writeBytes(data)
                    putInCache(key, file)
                    r.audioFile = file
                    r.keepFile = true
                    true
                } catch (e: Exception) {
                    Log.w(TAG, "audio cache failed: ${e.message}")
                    false
                }
                if (!cacheWriteOk) {
                    onFailure(r, "audio cache failed", code, ctype, data.size)
                    return
                }
                boundCacheDir(r.ctx)
                val file = r.audioFile ?: return
                Log.i(TAG, "valid MP3 id=${r.id} bytes=${data.size} via=$via -> cache+play")
                mainHandler.post {
                    if (!isCurrent(r)) return@post
                    onSuccess(r, via)
                    onSpeechStart(r)
                    playMp3(r, file)
                }
            }
        })
    }

    /**
     * Relay failed: record the diagnostic and retry the same speech through the
     * direct monica.im endpoint (its own v5.1 backoff applies). This never
     * silently switches to system TTS — that remains gated by strict mode.
     */
    private fun onRelayFailure(
        r: Req,
        speechText: String,
        voice: String,
        reason: String,
        code: Int = -1,
        ctype: String = "",
        bytes: Int = -1
    ) {
        if (!isCurrent(r) || r.finished) return
        lastError = "relay: $reason"
        lastTs = System.currentTimeMillis()
        if (code >= 0) lastHttpCode = code
        if (ctype.isNotEmpty()) lastContentType = ctype
        if (bytes >= 0) lastByteCount = bytes
        Log.w(TAG, "relay /tts failed id=${r.id}: $reason -> direct monica.im fallback")
        doRequest(r, speechText, voice, 1, useRelay = false)
    }

    /** A valid network MP3 was received: reset error state, remember the engine. */
    private fun onSuccess(r: Req, engine: String = "relay") {
        if (r.finished) return
        lastError = ""
        lastRateLimited = false
        lastEngine = "monica-mp3" // legacy field; v6 label lives in currentEngine
        currentEngine = engine
        ttsUsed = false
        lastFallbackUsed = false
        lastTs = System.currentTimeMillis()
        try { Prefs.setLastVoiceError(r.ctx, "") } catch (_: Exception) {}
    }

    /** Detect a rate-limit response (HTTP 429 or a JSON body with code 429). */
    private fun isRateLimited(code: Int, ctype: String, data: ByteArray): Boolean {
        if (code == 429) return true
        if (!ctype.contains("audio", ignoreCase = true) || startsWithJson(data)) {
            return parseJsonCode(data) == 429
        }
        return false
    }

    /** True when [data] begins (after whitespace) with a JSON object. */
    private fun startsWithJson(data: ByteArray): Boolean {
        if (data.isEmpty()) return false
        val n = minOf(64, data.size)
        return String(data, 0, n, Charsets.UTF_8).trimStart().startsWith("{")
    }

    /** Parse an integer `code` field from a JSON error body, or null. */
    private fun parseJsonCode(data: ByteArray): Int? {
        if (data.isEmpty()) return null
        return try {
            val c = JSONObject(String(data, Charsets.UTF_8)).optInt("code", -1)
            if (c > 0) c else null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Retry a rate-limited request with exponential backoff (1.5s/3s/6s) on the
     * OkHttp callback thread, while the request is still current. After the
     * retries are exhausted, persist a clear user-facing error via onFailure;
     * in strict mode that never fakes success with system TTS.
     */
    private fun handleRateLimit(
        r: Req,
        code: Int,
        ctype: String,
        data: ByteArray,
        attempt: Int,
        speechText: String,
        voice: String
    ) {
        lastRateLimited = true
        lastAttempts = attempt
        lastHttpCode = code
        lastContentType = ctype
        lastByteCount = data.size
        lastTs = System.currentTimeMillis()
        if (attempt <= MAX_RETRIES) {
            val delayMs = RETRY_DELAYS_MS[minOf(attempt - 1, RETRY_DELAYS_MS.lastIndex)]
            lastError = "rate limited, retry $attempt/$MAX_RETRIES"
            Log.w(
                TAG,
                "rate limited id=${r.id} attempt=$attempt retry $attempt/$MAX_RETRIES " +
                    "in ${delayMs}ms"
            )
            try {
                Thread.sleep(delayMs)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            if (!isCurrent(r)) return
            doRequest(r, speechText, voice, attempt + 1)
        } else {
            Log.w(TAG, "rate limit retries exhausted id=${r.id} attempts=$attempt")
            onFailure(r, RATE_LIMIT_MESSAGE, code, ctype, data.size)
        }
    }

    /**
     * v11 robust playback: on a prepare/playback error the player is released
     * cleanly and playback is retried ONCE with a fresh MediaPlayer; a second
     * failure routes to [onFailure] (which may fall back to system TTS).
     */
    private fun playMp3(r: Req, file: File, attempt: Int = 0) {
        if (!isCurrent(r) || r.finished) return
        try {
            stopPlayerOnly()
            val player = MediaPlayer()
            mediaPlayer = player
            player.setDataSource(file.path)
            player.setOnPreparedListener { mp ->
                if (!isCurrent(r) || r.finished) { releasePlayer(mp); return@setOnPreparedListener }
                Log.i(TAG, "play id=${r.id} prepared, starting (attempt=$attempt)")
                onSpeechStart(r)
                if (r.muted) {
                    // Reply speech was explicitly disabled: keep playback so the
                    // caption/orb timeline and completion callbacks still fire,
                    // but silence the audio output.
                    mp.setVolume(0f, 0f)
                    Log.i(TAG, "play id=${r.id} audio muted (speakReplies=false)")
                }
                mp.start()
            }
            player.setOnCompletionListener {
                if (isCurrent(r)) onSpeechDone(r) else finishQuietly(r)
            }
            player.setOnErrorListener { mp, what, extra ->
                Log.w(TAG, "play id=${r.id} MediaPlayer error what=$what extra=$extra attempt=$attempt")
                releasePlayer(mp)
                if (!isCurrent(r) || r.finished) {
                    finishQuietly(r)
                } else if (attempt == 0) {
                    Log.i(TAG, "play id=${r.id} retrying playback once after error")
                    mainHandler.post { playMp3(r, file, 1) }
                } else {
                    onFailure(r, "MediaPlayer error ($what/$extra)")
                }
                true
            }
            player.prepareAsync()
        } catch (e: Exception) {
            // prepareAsync/setDataSource threw: release cleanly, retry once.
            releasePlayer(mediaPlayer)
            if (!isCurrent(r) || r.finished) {
                finishQuietly(r)
            } else if (attempt == 0) {
                Log.w(TAG, "play id=${r.id} prepare failed (${e.message}), retrying once")
                mainHandler.post { playMp3(r, file, 1) }
            } else {
                onFailure(r, "playback failed: ${e.message ?: "unknown"}")
            }
        }
    }

    /** Stop + release a player and clear the field if it is still the active one. */
    private fun releasePlayer(mp: MediaPlayer?) {
        if (mp == null) return
        try { if (mp.isPlaying) mp.stop() } catch (_: Exception) {}
        try { mp.release() } catch (_: Exception) {}
        if (mediaPlayer === mp) mediaPlayer = null
    }

    /** System fallback after online speech errors requires strict mode to be off. */
    private fun onFailure(
        r: Req,
        reason: String,
        httpCode: Int = -1,
        ctype: String = "",
        bytes: Int = -1
    ) {
        if (r.finished) return
        if (httpCode >= 0) lastHttpCode = httpCode
        if (ctype.isNotEmpty()) lastContentType = ctype
        if (bytes >= 0) lastByteCount = bytes
        lastError = reason
        lastTs = System.currentTimeMillis()
        try { Prefs.setLastVoiceError(r.ctx, reason) } catch (_: Exception) {}
        Log.w(TAG, "error id=${r.id} voice=${lastVoice} reason=$reason http=${lastHttpCode} ctype=$lastContentType bytes=$lastByteCount")
        r.onError?.invoke(reason)
        mainHandler.post {
            if (r.finished) return@post
            if (!Prefs.strictVoice(r.ctx) && systemFallbackEnabled(r.ctx)) {
                startSystemFallback(r)
            } else {
                // API-only: keep strictVoice semantics — surface + finish, no TTS.
                try { Toast.makeText(r.ctx, "Hermes voice failed: $reason", Toast.LENGTH_LONG).show() }
                catch (e: Exception) { Log.w(TAG, "toast failed: ${e.message}") }
                Log.w(TAG, "system_fallback OFF (API-only) -> finishing speaking state, no system TTS")
                lastEngine = "none"
                finishQuietly(r) // clears speaking so captions never hang
            }
        }
    }

    /** Route a failed request to the platform TTS (v11: gated by voice_cfg system_fallback). */
    private fun startSystemFallback(r: Req,primary:Boolean=false) {
        if (r.finished) return
        pendingFallback = r
        lastEngine = "system-tts"
        currentEngine = "system"
        ttsUsed = true
        lastFallbackUsed = !primary
        lastTs = System.currentTimeMillis()
        if (systemTts==null) {
            try {
                systemTts=TextToSpeech(r.ctx) { status ->
                    mainHandler.post {
                        ttsReady=status==TextToSpeech.SUCCESS
                        if(ttsReady) flushPendingFallback() else {
                            systemTts?.shutdown()
                            systemTts=null
                            pendingFallback?.let { finishQuietly(it) }
                            pendingFallback=null
                        }
                    }
                }
            } catch (_:Exception) {
                pendingFallback=null
                finishQuietly(r)
                return
            }
        } else if(ttsReady) flushPendingFallback()
        mainHandler.postDelayed({
            if(pendingFallback===r) {
                pendingFallback=null
                finishQuietly(r)
            }
        },8000)
    }

    private fun flushPendingFallback() {
        val r = pendingFallback ?: return
        pendingFallback = null
        if (r.finished || !isCurrent(r)) return
        // Speak the truncated text for consistency with the network path.
        val speechText = truncateForSpeech(r.text).second
        val tts = systemTts
        if (tts == null || !ttsReady) { finishQuietly(r); return }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { onSpeechStart(r) }
            override fun onDone(utteranceId: String?) { onSpeechDone(r) }
            @Deprecated("legacy callback")
            override fun onError(utteranceId: String?) { onSpeechDone(r) }
        })
        val params = Bundle()
        if (r.muted) params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 0f)
        val result = tts.speak(speechText, TextToSpeech.QUEUE_FLUSH, params, "hermes-fallback-${r.id}")
        if (result != TextToSpeech.SUCCESS) finishQuietly(r)
    }

    // --- shared state transitions (idempotent per request) ---

    private fun onSpeechStart(r: Req) {
        if (r.started) return
        r.started = true
        speaking = true
        r.onStart?.invoke()
    }

    private fun onSpeechDone(r: Req) {
        if (r.finished) return
        r.finished = true
        if (current === r) {
            speaking = false
            current = null
        }
        if (!r.keepFile) r.audioFile?.delete()
        r.audioFile = null
        r.onDone?.invoke()
    }

    /** Finish without invoking onDone (used for errors, stale/cancelled requests). */
    private fun finishQuietly(r: Req) {
        if (r.finished) return
        r.finished = true
        if (!r.keepFile) r.audioFile?.delete()
        r.audioFile = null
        if (current === r) {
            speaking = false
            current = null
        }
    }

    private fun stopPlayerOnly() {
        releasePlayer(mediaPlayer)
        mediaPlayer = null
    }

    private fun cancelCurrent(notifyDone: Boolean) {
        gen.incrementAndGet()
        pendingFallback = null
        val r = current
        stopPlayerOnly()
        try { systemTts?.stop() } catch (_: Exception) {}
        if (r != null && !r.finished) {
            if (notifyDone) onSpeechDone(r) else finishQuietly(r)
        }
        speaking = false
        current = null
    }

    /** Stop any playback and reset speaking state. */
    fun stop() {
        mainHandler.post { cancelCurrent(notifyDone = true) }
    }

    /** True when [bytes] begin with an ID3v2 tag or an MPEG-1/2 audio sync word. */
    private fun looksLikeMp3(bytes: ByteArray): Boolean {
        if (bytes.size >= 3 && bytes[0] == 0x49.toByte() && bytes[1] == 0x44.toByte() && bytes[2] == 0x33.toByte()) return true // "ID3"
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte()) {
            when (bytes[1].toInt() and 0xFF) {
                0xFB, 0xF3, 0xF2 -> return true
            }
        }
        return false
    }


    // --- v5.1: truncation + LRU cache helpers ---

    /**
     * If [text] exceeds ~450 chars, keep the first 450 chars at a word boundary
     * and append an ellipsis. Returns (wasTruncated, textToSpeak).
     */
    private fun truncateForSpeech(text: String): Pair<Boolean, String> {
        if (text.length <= MAX_SPEECH_CHARS) return Pair(false, text)
        val window = text.substring(0, MAX_SPEECH_CHARS)
        var cut = window.lastIndexOf(' ')
        if (cut <= 0) cut = MAX_SPEECH_CHARS
        val out = window.substring(0, cut).trimEnd() + "…"
        return Pair(true, out)
    }

    /** Stable cache key for a given speech text and voice. */
    private fun cacheKey(text: String, voice: String): String = "$voice\u0000$text"

    /** Deterministic cache file name for a key. */
    private fun cacheFileFor(ctx: Context, key: String): File {
        val name = "hermes_tts_" + Integer.toHexString(key.hashCode()) + "_" + key.length + ".mp3"
        return File(ctx.cacheDir, name)
    }

    /** Read a live cache entry, dropping it if the file vanished or is empty. */
    private fun getFromCache(key: String): File? = synchronized(cacheLock) {
        val f = audioCache[key] ?: return@synchronized null
        if (f.exists() && f.length() > 0) {
            f // access-order LRU touch happens on get above
        } else {
            audioCache.remove(key)
            try { f.delete() } catch (_: Exception) {}
            null
        }
    }

    /** Store an entry in the LRU; the eldest is evicted (and deleted) past 20. */
    private fun putInCache(key: String, file: File) {
        synchronized(cacheLock) { audioCache[key] = file }
    }

    /** Bound the on-disk cache: delete oldest stray hermes_tts_*.mp3 files. */
    private fun boundCacheDir(ctx: Context) {
        try {
            val all = ctx.cacheDir.listFiles { f ->
                f.isFile && f.name.startsWith("hermes_tts_") && f.name.endsWith(".mp3")
            } ?: return
            if (all.size <= MAX_CACHE_ENTRIES) return
            val inMemory = synchronized(cacheLock) { audioCache.values.toSet() }
            val removable = all.filter { it !in inMemory }.sortedBy { it.lastModified() }
            var excess = all.size - MAX_CACHE_ENTRIES
            for (f in removable) {
                if (excess <= 0) break
                try { f.delete() } catch (_: Exception) {}
                excess--
            }
        } catch (e: Exception) {
            Log.w(TAG, "boundCacheDir failed: ${e.message}")
        }
    }

    /**
     * Small JSONObject of diagnostic state for the `voice_status` action and
     * for the Settings UI. Never throws; all values are plain JSON scalars.
     */
    fun lastStatus(): JSONObject {
        val ctx = BridgeContextHolder.context
        val voice = ctx?.let { Prefs.voice(it) } ?: lastVoice
        val strict = ctx?.let { Prefs.strictVoice(it) } ?: true
        val persistedErr = ctx?.let { Prefs.lastVoiceError(it) } ?: ""
        val err = lastError.ifEmpty { persistedErr }
        return JSONObject()
            .put("voice", voice)
            .put("strict", strict)
            .put("replySpeakEnabled", ctx?.let { Prefs.speakReplies(it) } ?: true)
            .put("lastReplyText", ctx?.let { Prefs.lastHermesMessage(it) } ?: BridgeRuntime.ttsText)
            .put("lastSpeakError", err)
            .put("last_http_code", lastHttpCode)
            .put("last_content_type", lastContentType)
            .put("last_byte_count", lastByteCount)
            .put("last_error", err)
            .put("last_engine", lastEngine)
            .put("engine", currentEngine) // v6: relay | direct | system
            .put("fallbackUsed", lastFallbackUsed) // v11: system TTS took over after relay+direct failed
            .put("systemFallback", ctx?.let { systemFallbackEnabled(it) } ?: true) // voice_cfg flag
            .put("last_ts", lastTs)
            .put("tts_used", ttsUsed)
            .put("speaking", speaking)
            .put("rateLimited", lastRateLimited)
            .put("cacheHit", lastCacheHit)
            .put("truncated", lastTruncated)
            .put("attempts", lastAttempts)
    }
}
