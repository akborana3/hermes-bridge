package ai.hermes.bridge

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CallLog
import androidx.work.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object AssistantTools {
    fun allowed(ctx: Context, name: String) = ctx.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

    fun agenda(ctx: Context, hours: Int): JSONArray {
        require(allowed(ctx,Manifest.permission.READ_CALENDAR)) { "Allow Calendar in Settings → Phone access." }
        val start = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uri,start)
        ContentUris.appendId(uri,start + hours.coerceIn(1,48)*3600000L)
        val list = JSONArray()
        ctx.contentResolver.query(uri.build(),arrayOf("title","begin","event_id","allDay"),
            "begin >= ? AND visible = 1 AND (eventStatus IS NULL OR eventStatus != 2)",arrayOf(start.toString()),"begin ASC")?.use { c ->
            while(c.moveToNext() && list.length()<20) {
                list.put(JSONObject().put("title",c.getString(0).orEmpty().take(100)).put("start",c.getLong(1))
                    .put("id",c.getLong(2)).put("allDay",c.getInt(3)==1))
            }
        }
        return list
    }

    fun launch(ctx: Context, action: String, p: JSONObject): JSONObject {
        val intent = when(action) {
            "map_search" -> Intent(Intent.ACTION_VIEW,Uri.parse("geo:0,0?q="+Uri.encode(p.getString("query").take(180))))
            "calendar_draft" -> {
                val whenMs = p.getLong("start")
                require(whenMs > System.currentTimeMillis()) { "Choose a future start time." }
                Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                    .putExtra(CalendarContract.Events.TITLE,p.getString("title").take(180))
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME,whenMs)
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME,whenMs+p.optInt("minutes",30).coerceIn(1,1440)*60000L)
            }
            else -> error("Unsupported action")
        }
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return JSONObject().put("status","Asked Android to open the app. Check the result and save any draft there.")
    }

    fun notify(ctx: Context,id: Int,title: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (!nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(NotificationChannel("briefs","Assistant inbox",NotificationManager.IMPORTANCE_DEFAULT))
        val open = Intent(ctx,ComposeSettingsActivity::class.java).putExtra("section",1)
        val pending = PendingIntent.getActivity(ctx,id,open,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(id,Notification.Builder(ctx,"briefs").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText("Open your private inbox to review.").setContentIntent(pending)
            .setAutoCancel(true).build())
    }
    fun setBriefs(ctx: Context, enabled: Boolean) {
        Vault.prefs(ctx,"personal").edit().putBoolean("briefs",enabled).apply()
        val wm = WorkManager.getInstance(ctx)
        if (enabled) wm.enqueueUniquePeriodicWork("personal-brief",ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<BriefWorker>(15,TimeUnit.MINUTES).build())
        else {
            wm.cancelUniqueWork("personal-brief")
            Vault.prefs(ctx,"personal").edit().remove("brief").apply()
            ctx.getSystemService(NotificationManager::class.java)?.cancel(810)
        }
    }
}

class BriefWorker(ctx: Context, params: WorkerParameters): Worker(ctx,params) {
    override fun doWork(): Result {
        val ctx = applicationContext
        val prefs = Vault.prefs(ctx,"personal")
        if (!prefs.getBoolean("briefs",false)) return Result.success()
        val items = mutableListOf<String>()
        val now = System.currentTimeMillis()
        if (AssistantTools.allowed(ctx,Manifest.permission.READ_CALENDAR)) runCatching {
            val e = AssistantTools.agenda(ctx,2).optJSONObject(0) ?: return@runCatching
            val time = android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(e.getLong("start")))
            items.add("Coming up at $time · "+e.getString("title")+"\nOpen Calendar to prepare.")
        }
        if (AssistantTools.allowed(ctx,Manifest.permission.READ_CALL_LOG)) runCatching {
            ctx.contentResolver.query(CallLog.Calls.CONTENT_URI,arrayOf("date"),"type = ? AND is_read = 0 AND date > ?",
                arrayOf(CallLog.Calls.MISSED_TYPE.toString(),(now-86400000L).toString()),"date DESC")?.use { c ->
                if (c.count>0) items.add("Missed calls · 24h · ${c.count}\nReview your recent calls.")
            }
        }
        val replies=NotificationCatcher.pendingMessages()
        if(replies>0) items.add("Message notifications · $replies\nCheck selected apps for replies.")
        if (android.os.StatFs(ctx.filesDir.path).availableBytes < 1024L*1024*1024)
            items.add("Less than 1 GB free · Review storage before your next update.")
        if (isStopped || !prefs.getBoolean("briefs",false)) return Result.success()
        val brief = items.joinToString("\n\n")
        prefs.edit().putString("brief",brief).putLong("checked",now).apply()
        if (brief.isNotEmpty() && brief!=prefs.getString("last","") && now-prefs.getLong("alert",0)>3600000L) {
            AssistantTools.notify(ctx,810,"Hermes has a suggestion")
            prefs.edit().putString("last",brief).putLong("alert",now).apply()
        }
        return Result.success()
    }
}
