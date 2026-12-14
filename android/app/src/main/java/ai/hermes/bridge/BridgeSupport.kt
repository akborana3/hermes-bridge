package ai.hermes.bridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.content.IntentFilter

/** Battery level helper (registered receiver, no extra permission needed). */
object BatteryReader {
    fun level(ctx: Context): Int {
        val intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (lvl < 0 || scale <= 0) return -1
        return lvl * 100 / scale
    }
}

/**
 * v9 Jaunty event contract (V9_PLAN.md WIRE PROTOCOL). BridgeService broadcasts
 * these app-scoped intents when the relay pushes {action:"hermes_event", params:{…}}
 * (or {action:"approval_request"}). The params JSON is carried verbatim as the
 * string extra [EXTRA_DATA]. UI receivers register on these exact action names
 * and parse keys via the constants below — no need to edit protocol files.
 *
 * Payloads by kind:
 * - tool_step:        {kind, id, tool, label, status:"running"|"done"|"error", detail}
 * - stream:           {kind, id, text, done:boolean}  (append text to bubble id; done finalizes)
 * - approval_request: {kind, id, title, detail, command}
 */
object JauntyEvents {
    // Broadcast actions (intent.setPackage is applied by the sender).
    const val ACTION_TOOL_STEP = "ai.hermes.bridge.TOOL_STEP"
    const val ACTION_STREAM = "ai.hermes.bridge.STREAM"
    const val ACTION_APPROVAL = "ai.hermes.bridge.APPROVAL"

    /** String extra on every event broadcast: the full params JSON. */
    const val EXTRA_DATA = "data"

    // params.kind discriminators.
    const val KIND_TOOL_STEP = "tool_step"
    const val KIND_STREAM = "stream"
    const val KIND_APPROVAL_REQUEST = "approval_request"

    // JSON keys shared across event payloads.
    const val KEY_KIND = "kind"
    const val KEY_ID = "id"
    const val KEY_TOOL = "tool"
    const val KEY_LABEL = "label"
    const val KEY_STATUS = "status"
    const val KEY_DETAIL = "detail"
    const val KEY_TEXT = "text"
    const val KEY_DONE = "done"
    const val KEY_TITLE = "title"
    const val KEY_COMMAND = "command"
    const val EXTRA_THREAD = "thread_id"
    const val KEY_ALLOWED = "allowed"
    const val KEY_TYPE = "type"

    // tool_step status values.
    const val STATUS_RUNNING = "running"
    const val STATUS_DONE = "done"
    const val STATUS_ERROR = "error"
}

/** Restarts the bridge service after boot so the relay link comes back on its own. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && AiProviders.getMode(context) == AiProviders.MODE_RELAY && !Prefs.serverUrl(context).isNullOrBlank()) {
            BridgeContextHolder.init(context)
            context.startForegroundService(
                Intent(context, BridgeService::class.java).setAction(BridgeService.ACTION_CONNECT)
            )
        }
    }
}
