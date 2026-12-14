package ai.hermes.bridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight, dependency-free crash resilience for Hermes Bridge.
 *
 * Responsibilities:
 *  - Install a default uncaught-exception handler that persists the full stack
 *    trace (plus timestamp / app version / device info) to SharedPreferences
 *    and to a text file in filesDir, then delegates to the previous handler.
 *  - On the next cold start, copy the persisted report to the clipboard
 *    (best effort — Android 10+ restricts background clipboard access, so
 *    [maybeCopyToClipboard] is also safe to call from MainActivity.onResume).
 *  - Post a notification as a fallback when the clipboard copy fails.
 *  - Run a 5s heartbeat watchdog; a large gap on the next launch indicates the
 *    process was force-stopped / killed and is recorded for copying too.
 *  - Offer defensive Android 17 helpers: [safeForegroundStart],
 *    [safeMediaProjection], [copyToClipboard].
 *
 * All storage is kept separate from [Prefs] so it cannot interfere with the
 * bridge's operational state.
 */
object CrashReporter {
    private const val TAG = "CrashReporter"
    private const val PREFS = "hermes_crash_reporter"
    private const val KEY_LAST_CRASH = "last_crash"
    private const val KEY_CRASH_TS = "last_crash_ts"
    private const val KEY_HEARTBEAT = "last_heartbeat"
    private const val KEY_COPIED_TS = "clipboard_copied_ts"
    private const val KEY_NOTIFIED_TS = "notified_ts"
    private const val CRASH_FILE = "last_crash.txt"

    private const val WATCHDOG_INTERVAL_MS = 5_000L
    private const val WATCHDOG_GAP_MS = 30_000L      // 6 missed heartbeats => process was dead
    private const val RECENT_WINDOW_MS = 7L * 24 * 60 * 60 * 1000  // "recent" crash = within 7 days

    private const val CHANNEL_ID = "hermes_crash"
    private const val NOTIF_ID = 1001

    @Volatile private var appContext: Context? = null
    @Volatile private var installed = false
    @Volatile private var watchdog: Thread? = null

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ----------------------------------------------------------------------
    // Install / watchdog
    // ----------------------------------------------------------------------

    /** Call once from [HermesApp.onCreate]. Safe to call more than once. */
    @Synchronized
    fun install(app: android.app.Application) {
        if (installed) return
        installed = true
        val ctx = app.applicationContext
        appContext = ctx

        val p = prefs(ctx)
        val now = System.currentTimeMillis()

        // Detect a stop that happened while we were away. A heartbeat that is
        // too old means the process did not shut down cleanly. We do NOT
        // overwrite a genuine crash report recorded at/after the last beat.
        val lastBeat = p.getLong(KEY_HEARTBEAT, 0L)
        if (lastBeat > 0L && now - lastBeat > WATCHDOG_GAP_MS) {
            val crashTs = p.getLong(KEY_CRASH_TS, 0L)
            if (crashTs <= lastBeat) {
                persist(ctx, buildForceStopReport(ctx, now))
            }
        }

        // Fresh heartbeat for this process, then keep it alive.
        try { p.edit().putLong(KEY_HEARTBEAT, now).commit() } catch (_: Throwable) {}
        startWatchdog(ctx)

        // Uncaught exceptions -> persist before delegating to the old handler.
        installExceptionHandler(ctx)

        // Cold-start copy. At Application.onCreate the app is usually not yet
        // in the foreground, which Android 10+ may block; that path falls back
        // to a notification. MainActivity.onResume may call
        // [maybeCopyToClipboard] again for a guaranteed foreground attempt.
        try {
            Handler(Looper.getMainLooper()).postDelayed({ maybeCopyToClipboard(ctx) }, 1_500L)
        } catch (_: Throwable) {}
    }

    private fun startWatchdog(ctx: Context) {
        if (watchdog?.isAlive == true) return
        watchdog = Thread {
            while (!Thread.currentThread().isInterrupted) {
                try {
                    Thread.sleep(WATCHDOG_INTERVAL_MS)
                } catch (ie: InterruptedException) {
                    break
                }
                try {
                    prefs(ctx).edit().putLong(KEY_HEARTBEAT, System.currentTimeMillis()).commit()
                } catch (_: Throwable) {
                    // Storage may be unavailable (e.g. device being torn down);
                    // the next launch simply re-detects the gap.
                }
            }
        }.apply {
            name = "hermes-crash-watchdog"
            isDaemon = true
            start()
        }
    }

    private fun installExceptionHandler(ctx: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                persist(ctx, buildCrashReport(ctx, "uncaught exception on thread '${thread.name}'", throwable))
            } catch (t: Throwable) {
                Log.e(TAG, "failed to persist crash: ${t.message}")
            }
            try {
                if (previous != null) {
                    previous.uncaughtException(thread, throwable)
                } else {
                    // No platform handler to delegate to: kill the process so a
                    // broken thread cannot leave a half-dead app running.
                    Runtime.getRuntime().exit(2)
                }
            } catch (_: Throwable) {
                Runtime.getRuntime().exit(2)
            }
        }
    }

    // ----------------------------------------------------------------------
    // Report building / persistence
    // ----------------------------------------------------------------------

    private fun persist(ctx: Context, text: String) {
        val now = System.currentTimeMillis()
        // commit() so the report is durable before a dying process is reaped.
        try {
            prefs(ctx).edit()
                .putString(KEY_LAST_CRASH, text)
                .putLong(KEY_CRASH_TS, now)
                .commit()
        } catch (t: Throwable) {
            Log.w(TAG, "crash prefs write failed: ${t.message}")
        }
        try {
            val file = File(ctx.filesDir, CRASH_FILE)
            val entry = "=== ${formatTime(now)} ===\n$text\n\n"
            // Keep the file bounded so a crash loop cannot fill the disk.
            if (file.exists() && file.length() > 1024L * 1024L) file.writeText(entry)
            else file.appendText(entry)
        } catch (t: Throwable) {
            Log.w(TAG, "crash file write failed: ${t.message}")
        }
    }

    private fun buildCrashReport(ctx: Context, reason: String, t: Throwable?): String {
        val sw = StringWriter()
        if (t != null) {
            val pw = PrintWriter(sw)
            t.printStackTrace(pw)
            pw.flush()
        }
        return buildString {
            append("=== Hermes Bridge crash report ===\n")
            append("timestamp: ").append(formatTime(System.currentTimeMillis())).append('\n')
            append(deviceInfo(ctx))
            append("thread: ").append(Thread.currentThread().name).append('\n')
            append("reason: ").append(reason).append('\n')
            if (t != null) {
                append("exception: ").append(t.javaClass.name).append(": ").append(t.message).append('\n')
            }
            append("--- stack trace ---\n")
            append(sw.toString())
        }
    }

    private fun buildForceStopReport(ctx: Context, now: Long): String {
        val whenStr = formatTime(now)
        return buildString {
            append("possible force-stop/kill detected at ").append(whenStr).append('\n')
            append("=== Hermes Bridge watchdog report ===\n")
            append("timestamp: ").append(whenStr).append('\n')
            append(deviceInfo(ctx))
            append("note: watchdog heartbeat stopped unexpectedly; the process was likely force-stopped or killed by the system.\n")
        }
    }

    private fun deviceInfo(ctx: Context): String = buildString {
        append("device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            .append(" [").append(Build.BRAND).append('/').append(Build.DEVICE)
            .append('/').append(Build.PRODUCT).append("]\n")
        append("android: ").append(Build.VERSION.RELEASE)
            .append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n")
        append("fingerprint: ").append(Build.FINGERPRINT).append('\n')
        val (vn, vc) = appVersion(ctx)
        append("app: ").append(vn).append(" (code ").append(vc).append(")\n")
    }

    private fun appVersion(ctx: Context): Pair<String, String> = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) {
            pi.longVersionCode.toString()
        } else {
            @Suppress("DEPRECATION") pi.versionCode.toString()
        }
        (pi.versionName ?: "unknown") to code
    } catch (_: Throwable) {
        "unknown" to "?"
    }

    private fun formatTime(ms: Long): String = try {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(ms))
    } catch (_: Throwable) {
        ms.toString()
    }

    // ----------------------------------------------------------------------
    // Public helpers
    // ----------------------------------------------------------------------

    /**
     * Record a non-fatal error (e.g. from a catch block) with the same report
     * format as a real crash. Uses the application context captured at install.
     */
    @JvmStatic
    fun report(tag: String, throwable: Throwable) {
        val ctx = appContext ?: return
        try {
            persist(ctx, buildCrashReport(ctx, "reported via $tag", throwable))
        } catch (t: Throwable) {
            Log.w(TAG, "report failed: ${t.message}")
        }
    }

    /** Last persisted crash report, or null when none exists. */
    @JvmStatic
    fun lastReport(ctx: Context?): String? {
        val c = ctx ?: appContext ?: return null
        val fromPrefs = prefs(c).getString(KEY_LAST_CRASH, null)
        if (!fromPrefs.isNullOrBlank()) return fromPrefs
        return try {
            val f = File(c.filesDir, CRASH_FILE)
            if (f.exists()) f.readText().takeIf { it.isNotBlank() } else null
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Best-effort clipboard write. Only succeeds reliably when the calling app
     * is in the foreground (Android 10+). Returns true on success.
     */
    @JvmStatic
    fun copyToClipboard(ctx: Context, label: String, text: String): Boolean {
        if (text.isBlank()) return false
        return try {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
            true
        } catch (t: Throwable) {
            Log.w(TAG, "clipboard copy failed: ${t.message}")
            false
        }
    }

    /**
     * Copy the most recent crash report to the clipboard, falling back
     * to a notification if the clipboard is unavailable or blocked. Safe to
     * call repeatedly (deduplicated by report timestamp); call from
     * MainActivity.onResume to get a guaranteed foreground clipboard attempt.
     */
    @JvmStatic
    fun maybeCopyToClipboard(ctx: Context): Boolean {
        val p = prefs(ctx)
        val text = p.getString(KEY_LAST_CRASH, null)
        if (text.isNullOrBlank()) return false
        val ts = p.getLong(KEY_CRASH_TS, 0L)
        if (ts <= 0L || System.currentTimeMillis() - ts > RECENT_WINDOW_MS) return false
        if (p.getLong(KEY_COPIED_TS, 0L) == ts) return true // already copied this report

        val ok = copyToClipboard(ctx, "Hermes Bridge crash report", text)
        if (ok) {
            try { p.edit().putLong(KEY_COPIED_TS, ts).apply() } catch (_: Throwable) {}
        } else {
            postFallbackNotification(ctx, text, ts)
        }
        return ok
    }

    private fun postFallbackNotification(ctx: Context, text: String, ts: Long) {
        val p = prefs(ctx)
        if (p.getLong(KEY_NOTIFIED_TS, 0L) == ts) return
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Hermes crash reports", NotificationManager.IMPORTANCE_DEFAULT)
            )
            val open = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val preview = text.lineSequence().firstOrNull { it.isNotBlank() }?.take(120)
                ?: "Hermes Bridge encountered an error"
            val notif = Notification.Builder(ctx, CHANNEL_ID)
                .setContentTitle("Hermes Bridge crash report")
                .setContentText(preview)
                .setStyle(Notification.BigTextStyle().bigText(text.take(4000)))
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            nm.notify(NOTIF_ID, notif)
            try { p.edit().putLong(KEY_NOTIFIED_TS, ts).apply() } catch (_: Throwable) {}
        } catch (t: Throwable) {
            Log.w(TAG, "fallback notification failed: ${t.message}")
        }
    }

    // ----------------------------------------------------------------------
    // Defensive Android 17 compatibility helpers
    // ----------------------------------------------------------------------

    /**
     * Wrapped startForeground that swallows the SecurityException /
     * IllegalStateException Android 12+ (and stricter later versions) throw
     * when a service is started from the background or without a valid type.
     * Returns true when foreground promotion succeeded.
     */
    @JvmStatic
    fun safeForegroundStart(service: Service, id: Int, notification: Notification): Boolean =
        safeForegroundStart(service, id, notification, 0)

    /** Variant with an explicit foreground-service type bitmask (API 29+). */
    @JvmStatic
    fun safeForegroundStart(service: Service, id: Int, notification: Notification, type: Int): Boolean = try {
        if (Build.VERSION.SDK_INT >= 29 && type != 0) {
            service.startForeground(id, notification, type)
        } else {
            service.startForeground(id, notification)
        }
        true
    } catch (e: SecurityException) {
        Log.w(TAG, "startForeground blocked (security): ${e.message}")
        false
    } catch (e: IllegalStateException) {
        Log.w(TAG, "startForeground blocked (state): ${e.message}")
        false
    } catch (t: Throwable) {
        Log.w(TAG, "startForeground failed: ${t.message}")
        false
    }

    /**
     * Safely obtain a MediaProjection from a consent Intent. Returns null on
     * Android 14+/17 when consent is stale, the caller is not foreground, or
     * the required foreground-service type is missing.
     */
    @JvmStatic
    fun safeMediaProjection(ctx: Context, resultCode: Int, data: Intent?): MediaProjection? {
        if (data == null) return null
        return try {
            val mgr = ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mgr.getMediaProjection(resultCode, data)
        } catch (e: SecurityException) {
            Log.w(TAG, "MediaProjection denied (security): ${e.message}")
            null
        } catch (e: IllegalStateException) {
            Log.w(TAG, "MediaProjection denied (state): ${e.message}")
            null
        } catch (t: Throwable) {
            Log.w(TAG, "MediaProjection failed: ${t.message}")
            null
        }
    }
}
