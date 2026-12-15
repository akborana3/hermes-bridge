package ai.hermes.bridge

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import org.json.JSONObject
import java.io.File

/**
 * Dispatches {id, action, params} commands to the matching module and builds
 * {id, ok, result|error} responses. Every handler is wrapped so a failure
 * becomes an error JSON rather than killing the connection.
 */
class CommandDispatcher {

    fun dispatch(id: String, action: String, params: JSONObject): JSONObject {
        Prefs.setLastCmd(BridgeContextHolder.context!!, "$action @ ${System.currentTimeMillis()}")
        BridgeRuntime.commandRunning = true
        val reply = JSONObject()
        reply.put("id", id)
        try {
            ActionGate.checkTarget(BridgeContextHolder.context!!, action, params)
            ActionGate.verifyDispatch(action,params)
            val result: JSONObject = when (action) {
                "agenda" -> JSONObject().put("events",AssistantTools.agenda(BridgeContextHolder.context!!,params.optInt("hours",24)))
                "calendar_draft","map_search" -> AssistantTools.launch(BridgeContextHolder.context!!,action,params)
                "social_draft" -> Integrations.share(BridgeContextHolder.context!!, params)
                "ai_call" -> Integrations.call(BridgeContextHolder.context!!, params)
                "ping" -> ping()
                "observe" -> BridgeAccessibilityService.observe()
                "act" -> BridgeAccessibilityService.act(params)
                "notifications" -> NotificationCatcher.list()
                "notifications_action", "notif_action" -> NotificationCatcher.action(params)
                "sms_send" -> SmsModule.send(params)
                "sms_list" -> SmsModule.list(params)
                "call_log" -> CallModule.callLog(params)
                "call" -> CallModule.call(params)
                "open_url" -> openUrl(params)
                "open_app" -> openApp(params)
                "device_info" -> deviceInfo()
                "voice_status" -> VoiceEngine.lastStatus()
                "face_status" -> FaceFlowView.status(BridgeContextHolder.context!!)
                else -> ExtendedTools.dispatch(action, params)
            }
            reply.put("ok", true)
            reply.put("result", result)
        } catch (e: Exception) {
            reply.put("ok", false)
            reply.put("error", e.message ?: e.javaClass.simpleName)
        }
        BridgeRuntime.commandRunning = false
        return reply
    }

    /** Opens a URL in the user's default browser (Chrome in practice). */
    private fun openUrl(params: JSONObject): JSONObject {
        val ctx = BridgeContextHolder.context!!
        val url = params.optString("url", "").trim()
        require(url.isNotEmpty()) { "url is required" }
        val withScheme = if (!url.contains("://")) "https://$url" else url
        require(Uri.parse(withScheme).scheme == "https") { "Only HTTPS links are allowed" }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(withScheme))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
        return JSONObject().put("opened", withScheme)
    }

    /** Launches an app by package name (or resolves a friendly name like chrome). */
    private fun openApp(params: JSONObject): JSONObject {
        val ctx = BridgeContextHolder.context!!
        val pkg = params.optString("pkg", "").trim()
        require(pkg.isNotEmpty()) { "pkg is required" }
        val pm = ctx.packageManager
        val resolved = if (pkg.contains('.')) pkg else when (pkg.lowercase()) {
            in Integrations.social -> Integrations.packageFor(pkg)
            "chrome" -> "com.android.chrome"
            "youtube" -> "com.google.android.youtube"
            else -> throw IllegalArgumentException("unknown app alias: $pkg — pass a package name")
        }
        val intent = pm.getLaunchIntentForPackage(resolved)
            ?: throw IllegalStateException("app not installed: $resolved")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
        return JSONObject().put("opened", resolved)
    }

    private fun ping(): JSONObject {
        val ctx = BridgeContextHolder.context!!
        return JSONObject()
            .put("uptime_ms", SystemClock.elapsedRealtime())
            .put("battery_pct", BatteryReader.level(ctx))
            .put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
    }

    private fun deviceInfo(): JSONObject {
        val ctx = BridgeContextHolder.context!!
        val stat = StatFs(Environment.getDataDirectory().path)
        val freeGb = stat.availableBytes / (1024.0 * 1024 * 1024)
        val perms = JSONObject()
        for (p in arrayOf(
            android.Manifest.permission.SEND_SMS,
            android.Manifest.permission.READ_SMS,
            android.Manifest.permission.RECEIVE_SMS,
            android.Manifest.permission.CALL_PHONE,
            android.Manifest.permission.READ_CALL_LOG
        )) {
            perms.put(p.substringAfterLast('.'), ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED)
        }
        perms.put("accessibility", BridgeAccessibilityService.isConnected())
        perms.put("notifications", NotificationCatcher.isConnected())
        return JSONObject()
            .put("model", Build.MODEL)
            .put("android_ver", Build.VERSION.RELEASE)
            .put("battery", BatteryReader.level(ctx))
            .put("storage_free_gb", Math.round(freeGb * 10) / 10.0)
            .put("permissions", perms)
    }
}

/** Application-wide context so services can reach prefs/permissions without leaking activities. */
object BridgeContextHolder {
    @Volatile var context: Context? = null

    fun init(ctx: Context) {
        if (context == null) context = ctx.applicationContext
    }

    fun scheduleAgentToken(ctx: Context): String? {
        val token = Vault.prefs(ctx, "bridge_agent").getString("agent_token", null)
        return token?.takeIf { it.isNotBlank() }
    }
}
