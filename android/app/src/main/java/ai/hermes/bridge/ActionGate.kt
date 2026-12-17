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
    private val session=mutableStateOf<ApprovalSession?>(null)
    private val main=android.os.Handler(android.os.Looper.getMainLooper())
    private val clear = Runnable { session.value=null }
    fun endSession(thread:String?=null) {
        if(thread==null || session.value?.thread==thread) {
            main.removeCallbacks(clear)
            session.value=null
        }
    }
    fun sessionOn(thread:String) = session.value?.active(thread,android.os.SystemClock.elapsedRealtime())==true
    fun setSession(thread:String,enabled:Boolean) {
        endSession()
        if(!enabled || paused.value) return
        session.value=ApprovalSession(thread,android.os.SystemClock.elapsedRealtime()+900000L)
        main.postDelayed(clear,900000L)
    }
    fun canGroup(id:String) = waiting[id]?.group==true
    private class Decision(val thread:String,val group:Boolean) {
        @Volatile var needsReturn = false
        val latch = CountDownLatch(1)
        @Volatile var allowed = false
    }
    private val waiting = ConcurrentHashMap<String, Decision>()
    fun returnToTarget(id: String) = waiting[id]?.needsReturn == true
    fun pending(id: String) = waiting.containsKey(id)
    fun decide(id: String, allow: Boolean, approveSession:Boolean=false): Boolean {
        val request = waiting.remove(id) ?: return false
        if (allow && approveSession && request.group) setSession(request.thread,true)
        request.allowed = allow
        request.latch.countDown()
        return true
    }
    fun stop() {
        endSession()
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
    private val screen = setOf("observe","act","tap_node","tap_text","scroll","find_nodes","press_key","screenshot",
        "long_press","drag","pinch","describe_node","screen_hash","diff_screen","current_app","wait")
    private val localOnly = setOf("telegram_draft","telegram_call","whatsapp_call","terminal","whatsapp_message","whatsapp_draft","dial","call_contact")
    private val remoteExtras = setOf("ping","voice_status","notif_action","speak_stop","mic_stop","screen_record_stop")
    private val known by lazy {
        (0 until PhoneTools.schemas.length()).map {
            PhoneTools.schemas.getJSONObject(it).getJSONObject("function").getString("name")
        }.toSet()
    }
    fun onLock() {
        LiveBubble.close()
        endSession()
        epoch.incrementAndGet()
        waiting.keys.toList().forEach { decide(it,false) }
        if(PhoneAgent.running) PhoneAgent.cancel()
    }
    fun appEnabled(ctx:Context,pkg:String,notification:Boolean=false):Boolean {
        if(ApprovalPolicy.protectedPackage(pkg,ctx.packageName)) return false
        val prefs=Vault.prefs(ctx,"controls")
        val listed=pkg in prefs.getStringSet("apps",emptySet()).orEmpty()
        if(notification || prefs.getBoolean("restrictApps",false)) return listed
        return listed || (BridgeAccessibilityService.isConnected() && !Prefs.accessibilityPaused(ctx))
    }

    private data class ScreenCheck(val pkg:String,val gesture:GestureTarget?)
    private val verified = ThreadLocal<ScreenCheck>()
    fun verifyDispatch(action:String,p:JSONObject) {
        if(action !in screen) return
        val before=verified.get() ?: error("Screen action was not reviewed")
        verified.remove()
        check(before.pkg==BridgeAccessibilityService.foreground() &&
            before.gesture==BridgeAccessibilityService.inspect(action,p)) {
            "Screen changed. Observe again before continuing."
        }
    }

    fun checkTarget(ctx: Context, action: String, p: JSONObject) {
        check(!paused.value) { "Paused" }
        require(action in known || action in remoteExtras || action in localOnly) { "Unsupported action" }
        val pkg = when {
            action in screen -> BridgeAccessibilityService.foreground() ?: error("No foreground app")
            action == "telegram_call" || action == "telegram_draft" -> "org.telegram.messenger"
            action in setOf("whatsapp_call","whatsapp_message","whatsapp_draft") -> "com.whatsapp"
            action == "social_draft" -> Integrations.packageFor(p.getString("app"))
            action == "open_app" -> when (val id = p.getString("pkg").lowercase()) {
                in Integrations.social -> Integrations.packageFor(id)
                "chrome" -> "com.android.chrome"
                "youtube" -> "com.google.android.youtube"
                else -> id
            }
            else -> return
        }
        require(appEnabled(ctx, pkg)) { "Check Accessibility or Studio restrictions for $pkg" }
    }

    // Scope approval to a locally identified chat and the on-device target.
    fun authorize(ctx: Context, thread: String, action: String, p: JSONObject,
                  remote: Boolean, seconds: Long = 120, source: String = "Relay",
                  onReview: ((String) -> Unit)? = null): Boolean {
        val stamp = epoch.get()
        checkTarget(ctx, action, p)
        if (Vault.prefs(ctx,"controls").getBoolean("chatOnly:$thread",false) && action != "ping") return false
        if (action in setOf("ping","speak_stop","mic_stop","screen_record_stop")) return true
        if (remote && (action == "ai_call" || action in localOnly)) return false
        if (ctx.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceLocked==true) {
            endSession()
            return false
        }
        verified.remove()
        val target=if (action in screen) requireNotNull(BridgeAccessibilityService.foreground()) else null
        val gesture=BridgeAccessibilityService.inspect(action,p)
        require(gesture==null || gesture.pkg==target) { "Foreground app changed" }
        if (target!=null) verified.set(ScreenCheck(target,gesture))
        val kind=if(action=="press_key") p.optString("key") else p.optString("type")
        val risk=ApprovalPolicy.risk(action,kind,gesture?.risk)
        if(risk==ApprovalPolicy.Risk.BLOCK) return false
        if(!remote && gesture!=null && action!="act" && LiveBubble.active(thread)) LiveBubble.point(gesture,false)
        if(!ApprovalPolicy.needsReview(risk,remote,sessionOn(thread))) return stamp==epoch.get() && !paused.value
        val id = "local-" + UUID.randomUUID()
        val d = Decision(thread,!remote && risk==ApprovalPolicy.Risk.REVIEW)
        synchronized(waiting) {
            if (waiting.isNotEmpty()) return false
            waiting[id] = d
        }
        val preview = JSONObject(p.toString())
        if (preview.has("base64")) preview.put("base64", "(binary, ${preview.optString("base64").length} encoded characters)")
        val detail = preview.toString()
        try {
            require(detail.length <= 4096) { "Action too large to review" }
            if (remote) onReview?.invoke(id)
            if (paused.value || stamp != epoch.get() || d.latch.count == 0L) return false
            d.needsReturn = target != null
            val title = when(action) {
                "ai_call" -> "Start a paid AI call?"
                "call" -> "Place this phone call?"
                "whatsapp_call" -> "Start a WhatsApp voice call?"
                "telegram_call" -> "Start a Telegram voice call?"
                "dial" -> "Open the dialer?"
                "whatsapp_message" -> "Open WhatsApp and send this message?"
                "whatsapp_draft" -> "Open a WhatsApp draft for manual sending?"
                "act","tap_text" -> "Allow this screen action?"
                "sms_send","notify_reply" -> "Send this message?"
                else -> "Allow ${action.replace('_',' ')}?"
            }
            val subtitle=source + (target?.let { " · $it" } ?: "")
            val body=if (!remote && action != "terminal" && (action in localOnly || action == "call"))
                listOf(p.optString("contact"),p.optString("number"),p.optString("message")).filter { it.isNotBlank() }.joinToString("\n")
                else listOfNotNull(gesture?.label?.take(120)?.takeIf { it.isNotBlank() },detail).joinToString("\n")
            ChatStore.add(ctx, ChatStore.Message("a-$id",thread,ChatStore.ROLE_APPROVAL,ChatStore.MSG_APPROVAL,
                title,subtitle,"pending",System.currentTimeMillis(),body))
            ReviewPopup.show(ctx,id,thread,title,subtitle,body,d.group)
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
            ReviewPopup.dismiss(ctx,id)
            ChatStore.updateMessage(ctx,"a-$id",status = if (d.allowed) "allowed" else if (d.latch.count == 0L) "denied" else "expired")
            ChatState.changed(thread)
            activity.value = "Ready"
        }
    }
}
