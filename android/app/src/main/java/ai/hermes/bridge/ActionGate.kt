package ai.hermes.bridge

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

object ActionGate {
    val paused = mutableStateOf(false)
    val activity = mutableStateOf("Ready")
    private val epoch = AtomicLong()
    private class Decision {
        @Volatile var needsReturn = false
        val latch = CountDownLatch(1)
        @Volatile var allowed = false
    }
    private val waiting = ConcurrentHashMap<String, Decision>()
    fun returnToTarget(id: String) = waiting[id]?.needsReturn == true
    fun pending(id: String) = waiting.containsKey(id)
    fun decide(id: String, allow: Boolean): Boolean {
        val request = waiting.remove(id) ?: return false
        request.allowed = allow
        request.latch.countDown()
        return true
    }
    fun stop() {
        epoch.incrementAndGet()
        paused.value = true
        waiting.keys.toList().forEach { decide(it, false) }
        PhoneAgent.cancel()
        SpeechOutput.stop()
        activity.value = "Stopped"
    }
    fun checkpoint() {
        while (paused.value && !PhoneAgent.cancelled) Thread.sleep(150)
        if (PhoneAgent.cancelled) throw InterruptedException("Stopped")
    }
    private val screen = setOf("observe","act","tap_text","scroll","find_nodes","press_key","screenshot",
        "long_press","drag","pinch","describe_node","screen_hash","diff_screen","current_app","wait")
    private val localOnly = setOf("terminal","whatsapp_message","whatsapp_draft","dial","call_contact")
    private val remoteExtras = setOf("ping","voice_status","notif_action","speak_stop","mic_stop","screen_record_stop")
    private val known by lazy {
        (0 until PhoneTools.schemas.length()).map {
            PhoneTools.schemas.getJSONObject(it).getJSONObject("function").getString("name")
        }.toSet()
    }
    fun appEnabled(ctx: Context, pkg: String) = pkg.isNotBlank() && pkg != ctx.packageName &&
        pkg !in setOf("com.android.settings", "com.android.systemui","com.google.android.permissioncontroller",
            "com.android.permissioncontroller","com.android.packageinstaller") &&
        pkg in Vault.prefs(ctx, "controls").getStringSet("apps", emptySet()).orEmpty()

    fun checkTarget(ctx: Context, action: String, p: JSONObject) {
        check(!paused.value) { "Paused" }
        require(action in known || action in remoteExtras || action in localOnly) { "Unsupported action" }
        val pkg = when {
            action in screen -> BridgeAccessibilityService.foreground() ?: error("No foreground app")
            action == "whatsapp_message" || action == "whatsapp_draft" -> "com.whatsapp"
            action == "social_draft" -> Integrations.packageFor(p.getString("app"))
            action == "open_app" -> when (val id = p.getString("pkg").lowercase()) {
                in Integrations.social -> Integrations.packageFor(id)
                "chrome" -> "com.android.chrome"
                "youtube" -> "com.google.android.youtube"
                else -> id
            }
            else -> return
        }
        require(appEnabled(ctx, pkg)) { "Enable $pkg in Studio first" }
    }

    // One local decision per invocation, independent of the model's or remote peer's id.
    fun authorize(ctx: Context, thread: String, action: String, p: JSONObject,
                  remote: Boolean, seconds: Long = 120, source: String = "Relay"): Boolean {
        val stamp = epoch.get()
        checkTarget(ctx, action, p)
        if (Vault.prefs(ctx,"controls").getBoolean("chatOnly:$thread",false) && action != "ping") return false
        if (action in setOf("ping","speak_stop","mic_stop","screen_record_stop")) return true
        if (!remote && action in setOf("health","device_info","timer","alarm","open_app","volume","media","torch")) return true
        if (!remote && action in setOf("observe","find_nodes","current_app","wait")) return true
        if (!remote && action == "scroll" && p.keys().asSequence().all { it in setOf("direction","durationMs") }
            && p.optString("direction","down") in setOf("up","down") && p.optLong("durationMs",400) in 100L..1200L) return true
        if (remote && (action == "ai_call" || action in localOnly)) return false
        if (waiting.isNotEmpty()) return false
        val id = "local-" + UUID.randomUUID()
        val d = Decision()
        waiting[id] = d
        val preview = JSONObject(p.toString())
        if (preview.has("base64")) preview.put("base64", "(binary, ${preview.optString("base64").length} encoded characters)")
        val detail = preview.toString()
        val target = if (action in screen) BridgeAccessibilityService.foreground() else null
        try {
            require(detail.length <= 4096) { "Action too large to review" }
            if (paused.value || stamp != epoch.get()) return false
            d.needsReturn = target != null
            val title = when(action) {
                "ai_call" -> "Start a paid AI call?"
                "call" -> "Place this phone call?"
                "dial" -> "Open the dialer?"
                "whatsapp_message" -> "Open WhatsApp and send this message?"
                "whatsapp_draft" -> "Open a WhatsApp draft for manual sending?"
                else -> "Allow $action once?"
            }
            ChatStore.add(ctx, ChatStore.Message("a-$id",thread,ChatStore.ROLE_APPROVAL,ChatStore.MSG_APPROVAL,
                title, source + (target?.let { " · $it" } ?: ""), "pending",System.currentTimeMillis(),
                if (!remote && action != "terminal" && (action in localOnly || action == "call")) listOf(p.optString("contact"),p.optString("number"),p.optString("message")).filter { it.isNotBlank() }.joinToString("\n") else detail))
            ChatState.changed(thread)
            activity.value = "Review · $action"
            if (!d.latch.await(seconds.coerceIn(1L,120L),TimeUnit.SECONDS) || !d.allowed) return false
            if (target != null) {
                val end = android.os.SystemClock.elapsedRealtime() + 2500
                while (BridgeAccessibilityService.foreground()!=target && android.os.SystemClock.elapsedRealtime()<end) Thread.sleep(80)
                check(BridgeAccessibilityService.foreground()==target) { "The target app changed" }
            }
            return stamp == epoch.get() && !paused.value
        } finally {
            waiting.remove(id)
            ChatStore.updateMessage(ctx,"a-$id",status = if (d.allowed) "allowed" else if (d.latch.count == 0L) "denied" else "expired")
            ChatState.changed(thread)
            activity.value = "Ready"
        }
    }
}
