package ai.hermes.bridge

import android.content.Context
import androidx.work.*
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** Approximate local-time summary plus a queued owner task. No remote model or UI gestures in a worker. */
class DailyRoutine(ctx:Context,params:WorkerParameters):Worker(ctx,params) {
    companion object {
        fun schedule(ctx:Context,hour:Int,task:String) {
            require(hour in 0..23)
            val now=ZonedDateTime.now()
            var next=now.withHour(hour).withMinute(0).withSecond(0).withNano(0)
            if(!next.isAfter(now)) next=next.plusDays(1)
            Vault.prefs(ctx,"personal").edit().putInt("dailyHour",hour).putString("dailyTask",task).apply()
            val req=PeriodicWorkRequestBuilder<DailyRoutine>(24,TimeUnit.HOURS)
                .setInitialDelay(java.time.Duration.between(now,next).toMillis(),TimeUnit.MILLISECONDS).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("daily-owner",ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,req)
        }
        fun disable(ctx:Context) {
            Vault.prefs(ctx,"personal").edit().remove("dailyHour").remove("dailyTask").remove("dailyReport").apply()
            WorkManager.getInstance(ctx).cancelUniqueWork("daily-owner")
        }
    }
    override fun doWork():Result {
        val ctx=applicationContext
        val prefs=Vault.prefs(ctx,"personal")
        if(!prefs.contains("dailyHour")) return Result.success()
        val now=ZonedDateTime.now().toLocalDate().toString()
        if(prefs.getString("dailyDone",null)==now) return Result.success()
        val lines=mutableListOf(now)
        val battery=ctx.getSystemService(android.os.BatteryManager::class.java)?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if(battery!=null && battery in 0..100) lines.add("Battery "+battery+"%")
        lines.add("Free storage · "+android.text.format.Formatter.formatShortFileSize(ctx,ctx.filesDir.usableSpace))
        if(AssistantTools.allowed(ctx,android.Manifest.permission.READ_CALENDAR)) runCatching {
            lines.add("Calendar · "+AssistantTools.agenda(ctx,24).length()+" upcoming (up to 20)")
        }
        val count=NotificationCatcher.pendingMessages()
        if(count>0) lines.add("Message notifications · "+count)
        if(isStopped || !prefs.contains("dailyHour")) return Result.success()
        val line=prefs.getString("dailyTask","").orEmpty()
        if(line.isNotBlank()) lines.add(if(TaskShelf.add(ctx,"relay",line)) "Review your new task in Live & tasks." else "Task queue unavailable.")
        prefs.edit().putString("dailyReport",lines.joinToString("\n")).putString("dailyDone",now).apply()
        AssistantTools.notify(ctx,816,"Your daily summary is ready")
        return Result.success()
    }
}
