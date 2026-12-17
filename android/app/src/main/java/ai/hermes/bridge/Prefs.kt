package ai.hermes.bridge

import android.content.Context
import org.json.JSONObject

/** Tiny SharedPreferences wrapper for server URL, device token and connection state. */
object Prefs {
    private const val FILE = "bridge_prefs"

    private fun prefs(ctx: Context) = Vault.prefs(ctx, FILE)

    fun serverUrl(ctx: Context): String? = prefs(ctx).getString("server_url", null)
    fun setServerUrl(ctx: Context, v: String) = prefs(ctx).edit().putString("server_url", v).apply()

    @Synchronized fun deviceToken(ctx: Context): String {
        prefs(ctx).getString("device_token", null)?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }?.let { return it }
        val bytes = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val token = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
        check(prefs(ctx).edit().putString("device_token", token).commit()) { "Unable to persist device token" }
        return token
    }
    fun speakReplies(ctx:Context)=prefs(ctx).getBoolean("speak_replies",false)
    fun setSpeakReplies(ctx:Context,v:Boolean) {
        prefs(ctx).edit().putBoolean("speak_replies",v).apply()
        if(!v) SpeechOutput.stop()
    }

    // Separate consent on new installs and upgrades, independent of the read-aloud toggle.
    fun onlineVoice(ctx:Context)=prefs(ctx).getBoolean("online_voice_opt_in",false)
    fun setOnlineVoice(ctx:Context,v:Boolean) {
        prefs(ctx).edit().putBoolean("online_voice_opt_in",v).apply()
        if(!v) SpeechOutput.stop()
    }

    /** Selected TTS voice id. Defaults to ElevenLabs "af_heart". */
    fun voice(ctx: Context): String = prefs(ctx).getString("voice_id", VoiceEngine.DEFAULT_VOICE) ?: VoiceEngine.DEFAULT_VOICE
    fun setVoice(ctx: Context, v: String) = prefs(ctx).edit().putString("voice_id", v).apply()

    /**
     * Strict voice mode (default TRUE). When true the app NEVER silently
     * falls back to the platform TextToSpeech: a failed network voice request
     * is surfaced to the user and the speaking state is finished. System TTS
     * is only used when the user explicitly turns strict mode off.
     */
    fun strictVoice(ctx: Context): Boolean = prefs(ctx).getBoolean("strict_voice", true)
    fun setStrictVoice(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("strict_voice", v).apply()

    /** Last voice-engine error string, persisted so /cmd voice_status can report it. */
    fun lastVoiceError(ctx: Context): String = prefs(ctx).getString("last_voice_error", "") ?: ""
    fun setLastVoiceError(ctx: Context, v: String) = prefs(ctx).edit().putString("last_voice_error", v).apply()

    fun pairing(ctx: Context): String = when { connState(ctx) == "connected" -> "connected"; BridgeService.isRunning -> "waiting for relay"; else -> "token generated" }

    fun connState(ctx: Context): String = prefs(ctx).getString("conn_state", "idle") ?: "idle"
    fun setConnState(ctx: Context, v: String) = prefs(ctx).edit().putString("conn_state", v).apply()

    fun lastCmd(ctx: Context): String = prefs(ctx).getString("last_cmd", "") ?: ""
    fun setLastCmd(ctx: Context, v: String) = prefs(ctx).edit().putString("last_cmd", v).apply()

    fun lastHermesMessage(ctx: Context): String = prefs(ctx).getString("last_hermes_message", "") ?: ""
    fun setLastHermesMessage(ctx: Context, v: String) = prefs(ctx).edit().putString("last_hermes_message", v).apply()

    fun lastRelayError(ctx: Context): String = prefs(ctx).getString("last_relay_error", "") ?: ""
    fun setLastRelayError(ctx: Context, v: String) = prefs(ctx).edit().putString("last_relay_error", v).apply()

    fun accessibilityPaused(ctx: Context): Boolean = prefs(ctx).getBoolean("acc_paused", false)
    fun setAccessibilityPaused(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("acc_paused", v).apply()

    /** v9 MAKER bot identity: outline shape, default "circle" (8 shapes in Settings). */
    fun botShape(ctx: Context): String = prefs(ctx).getString("bot_shape", "circle") ?: "circle"
    fun setBotShape(ctx: Context, v: String) = prefs(ctx).edit().putString("bot_shape", v).apply()

    /** v9 MAKER bot identity: accent color hex, default "#FF355C". */
    fun botColor(ctx: Context): String = prefs(ctx).getString("bot_color", "#FF355C") ?: "#FF355C"
    fun setBotColor(ctx: Context, v: String) = prefs(ctx).edit().putString("bot_color", v).apply()
}
