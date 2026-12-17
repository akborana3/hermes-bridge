package ai.hermes.bridge

import android.app.Application
import android.content.Context
import android.os.Build
import java.io.File

/** Keep one bounded local diagnostic. No polling, clipboard writes, notifications or uploads. */
object CrashReporter {
    private const val LEGACY="hermes_crash_reporter"
    private const val STORE="local_diagnostic_v2"
    private var installed=false

    @Synchronized
    fun install(app: Application) {
        if(installed) return
        installed=true
        val previous=Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, failure ->
            try {
                val version=app.packageManager.getPackageInfo(app.packageName,0).versionName.orEmpty()
                val text=PrivacyRules.diagnostic(failure,Build.VERSION.SDK_INT,version)
                app.getSharedPreferences(STORE,Context.MODE_PRIVATE).edit()
                    .putString("summary",text).putLong("ts",System.currentTimeMillis()).commit()
            } catch (_: Throwable) {
                // Low memory or unavailable storage must never prevent Android handling the crash.
            } finally {
                if(previous!=null) previous.uncaughtException(thread,failure)
                else android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
        // Older builds kept unfiltered copies in two places. Only purge those legacy reports.
        runCatching {
            app.deleteSharedPreferences(LEGACY)
            File(app.filesDir,"last_crash.txt").delete()
        }
    }

    fun lastReport(ctx:Context):Pair<String,Long> {
        val p=ctx.getSharedPreferences(STORE,Context.MODE_PRIVATE)
        return p.getString("summary","").orEmpty() to p.getLong("ts",0L)
    }
}
