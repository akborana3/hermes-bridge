package ai.hermes.bridge

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Point
import android.graphics.Rect
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.WindowInsets
import android.view.animation.PathInterpolator
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * v11 floating activity bubble. A foreground service that keeps a small
 * draggable [BubbleView] overlay (TYPE_APPLICATION_OVERLAY) near a screen edge
 * WHILE the app is backgrounded AND the agent is active (tool steps, streams,
 * approvals, command running, TTS speaking). Tap reopens MainActivity; idle
 * auto-hides the bubble and eventually stops the service.
 *
 * Lifecycle contract with MainActivity (the only starter):
 *  - [start] when a task begins (send / first tool_step / stream / approval)
 *    and on pause while a task is active; [stop] when resumed and idle.
 *  - [appForeground] mirrors MainActivity resume/pause; the bubble is only
 *    visible when it is false.
 *  - Approvals arriving while backgrounded are parked in [offerApproval] and
 *    pulled by MainActivity.onResume via [consumePendingApproval] so the card
 *    is never lost while its receiver is unregistered.
 *
 * Manifest entries (SYSTEM_ALERT_WINDOW, FOREGROUND_SERVICE_SPECIAL_USE and
 * the <service> declaration with foregroundServiceType) are added by the
 * integrator; startForeground inherits the declared type.
 */
class FloatingBubbleService : Service() {

    companion object {
        const val CHANNEL_ID = "bridge_bubble"
        const val NOTIF_ID = 4 // 1=relay, 2=capture, 3=mic, 1001=crash reporter
        private const val PREFS = "bubble_cfg"
        private const val APPROVAL_TTL_MS = 180_000L

        /** Set by MainActivity.onResume/onPause. Bubble shows only when false. */
        @Volatile var appForeground = false

        @Volatile var isRunning = false
            private set

        private var pendingApproval: JSONObject? = null
        private var pendingApprovalAt = 0L

        /** Start the bubble service (no-op without overlay permission). */
        fun start(ctx: Context) {
            if (!Settings.canDrawOverlays(ctx)) return
            try {
                ctx.startForegroundService(Intent(ctx, FloatingBubbleService::class.java))
            } catch (_: Exception) {
                // Background-start restrictions (API 31+): the next foreground
                // task start will launch it; never crash the caller.
            }
        }

        fun stop(ctx: Context) {
            try { ctx.stopService(Intent(ctx, FloatingBubbleService::class.java)) } catch (_: Exception) {}
        }

        /** Park an approval that arrived while the UI was backgrounded. */
        fun offerApproval(o: JSONObject) {
            pendingApproval = o
            pendingApprovalAt = SystemClock.elapsedRealtime()
        }

        fun hasPendingApproval(): Boolean =
            pendingApproval != null && SystemClock.elapsedRealtime() - pendingApprovalAt < APPROVAL_TTL_MS

        /** MainActivity.onResume pulls the parked approval exactly once. */
        fun consumePendingApproval(): JSONObject? {
            val o = pendingApproval
            pendingApproval = null
            return o
        }
    }

    private lateinit var wm: WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var bubble: BubbleView? = null
    private var attached = false
    private var params: WindowManager.LayoutParams? = null
    private var snapAnimator: ValueAnimator? = null

    // Activity tracking from JauntyEvents + runtime polling.
    private val toolStatus = HashMap<String, String>()
    private val toolSeen = HashMap<String, Long>()
    private var toolRunning = 0
    private val streams = HashMap<String, Long>() // id -> last chunk time
    private var idleSince = SystemClock.elapsedRealtime()
    private var lastNotifText = ""
    private var lastActivity = BubbleView.Activity.IDLE

    private val touchSlop by lazy { ViewConfiguration.get(this).scaledTouchSlop }

    // ---------------- Jaunty event receivers ----------------

    private fun eventJson(i: Intent): JSONObject? = try {
        i.getStringExtra(JauntyEvents.EXTRA_DATA)?.let { JSONObject(it) }
    } catch (_: Exception) { null }

    private val toolStepReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val o = eventJson(i) ?: return
            val id = o.optString(JauntyEvents.KEY_ID); if (id.isBlank()) return
            val status = o.optString(JauntyEvents.KEY_STATUS, JauntyEvents.STATUS_RUNNING)
            val prev = toolStatus[id]
            when (status) {
                JauntyEvents.STATUS_RUNNING -> if (prev == null) toolRunning++
                else -> if (prev == JauntyEvents.STATUS_RUNNING) toolRunning = maxOf(0, toolRunning - 1)
            }
            toolStatus[id] = status
            toolSeen[id] = SystemClock.elapsedRealtime()
            poke()
        }
    }
    private val streamReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val o = eventJson(i) ?: return
            val id = o.optString(JauntyEvents.KEY_ID); if (id.isBlank()) return
            if (o.optBoolean(JauntyEvents.KEY_DONE, false)) streams.remove(id)
            else streams[id] = SystemClock.elapsedRealtime()
            poke()
        }
    }
    private val approvalReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val o = eventJson(i) ?: return
            // Foreground: MainActivity's own receiver shows the card. Backgrounded:
            // park it so onResume can surface it, and light the bubble amber now.
            if (!appForeground) offerApproval(o)
            poke()
        }
    }

    private fun registerAppReceiver(r: BroadcastReceiver, f: IntentFilter) {
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(r, f)
    }

    /** Re-evaluate immediately after an event (debounced onto the main loop). */
    private fun poke() {
        handler.removeCallbacks(poll)
        handler.post(poll)
    }

    // ---------------- polling / state ----------------

    private val poll = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            // prune stale trackers so a dropped "done" can't pin the bubble forever
            streams.entries.removeAll { now - it.value > 20_000L }
            val staleTools = toolSeen.entries.filter { now - it.value > 120_000L }.map { it.key }
            for (id in staleTools) {
                if (toolStatus[id] == JauntyEvents.STATUS_RUNNING) toolRunning = maxOf(0, toolRunning - 1)
                toolStatus.remove(id); toolSeen.remove(id)
            }

            if (!Settings.canDrawOverlays(this@FloatingBubbleService)) { stopSelf(); return }

            val speaking = SpeechOutput.speaking
            val approval = hasPendingApproval()
            val working = BridgeRuntime.commandRunning || PhoneAgent.running || toolRunning > 0 || streams.isNotEmpty()
            val active = approval || speaking || working

            val activity = when {
                approval -> BubbleView.Activity.NEEDS
                speaking -> BubbleView.Activity.SPEAKING
                streams.isNotEmpty() -> BubbleView.Activity.THINKING
                working -> BubbleView.Activity.WORKING
                else -> BubbleView.Activity.IDLE
            }

            if (active) idleSince = now
            if (appForeground) {
                hideBubble()
                // Stay alive while a task runs so backgrounding shows the bubble
                // instantly; once idle in the foreground, shut down promptly.
                if (!active && now - idleSince > 4_000L) { stopSelf(); return }
            } else {
                if (active) {
                    showBubble()
                    if (activity != lastActivity) { bubble?.setActivity(activity); lastActivity = activity }
                } else {
                    hideBubble()
                    // Backgrounded and quiet for a while: release the overlay.
                    if (now - idleSince > 30_000L) { stopSelf(); return }
                }
            }
            updateNotification(when (activity) {
                BubbleView.Activity.NEEDS -> "Needs your approval"
                BubbleView.Activity.SPEAKING -> "Speaking…"
                BubbleView.Activity.THINKING -> "Thinking…"
                BubbleView.Activity.WORKING -> "Working…"
                BubbleView.Activity.IDLE -> if (appForeground) "Ready" else "Idle"
            })
            handler.postDelayed(this, 400)
        }
    }

    // ---------------- overlay window ----------------

    /** Usable screen rect minus system bars and cutouts (respect notches). */
    private fun safeBounds(): Rect {
        if (Build.VERSION.SDK_INT >= 30) {
            val m = wm.currentWindowMetrics
            val ins = m.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            return Rect(m.bounds.left + ins.left, m.bounds.top + ins.top, m.bounds.right - ins.right, m.bounds.bottom - ins.bottom)
        }
        val pt = Point()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealSize(pt)
        fun dimen(name: String): Int {
            val id = resources.getIdentifier(name, "dimen", "android")
            return if (id > 0) resources.getDimensionPixelSize(id) else 0
        }
        return Rect(0, dimen("status_bar_height"), pt.x, pt.y - dimen("navigation_bar_height"))
    }

    private fun clampParams() {
        val p = params ?: return
        val v = bubble ?: return
        val b = safeBounds()
        val margin = dp(4)
        val w = if (v.width > 0) v.width else dp(64)
        val h = if (v.height > 0) v.height else dp(86)
        p.x = p.x.coerceIn(b.left + margin, maxOf(b.left + margin, b.right - w - margin))
        p.y = p.y.coerceIn(b.top + margin, maxOf(b.top + margin, b.bottom - h - margin))
    }

    private fun showBubble() {
        if (attached) return
        val v = BubbleView(this)
        v.contentDescription = "Hermes activity bubble. Tap to open Hermes Bridge."
        v.gestureListener = { ev -> onBubbleTouch(ev) }
        val p = WindowManager.LayoutParams(
            dp(64), dp(86),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        val b = safeBounds()
        val saved = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.x = saved.getInt("x", b.right - dp(64) - dp(8))
        p.y = saved.getInt("y", b.top + ((b.bottom - b.top) * 0.28f).roundToInt())
        params = p
        bubble = v
        clampParams()
        try {
            wm.addView(v, p)
            attached = true
            v.alpha = 0f
            v.animate().alpha(1f).setDuration(200).start()
        } catch (_: Exception) {
            bubble = null; params = null
            stopSelf()
        }
    }

    private fun hideBubble() {
        if (!attached) return
        snapAnimator?.cancel(); snapAnimator = null
        try { bubble?.let { wm.removeViewImmediate(it) } } catch (_: Exception) {}
        attached = false
        bubble = null
        params = null
        lastActivity = BubbleView.Activity.IDLE
    }

    // ---------------- drag / snap / tap ----------------

    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0
    private var moved = false

    private fun onBubbleTouch(ev: MotionEvent) {
        val p = params ?: return
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                snapAnimator?.cancel()
                downRawX = ev.rawX; downRawY = ev.rawY
                startX = p.x; startY = p.y
                moved = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (!moved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) moved = true
                if (moved && attached) {
                    p.x = startX + dx.roundToInt()
                    p.y = startY + dy.roundToInt()
                    clampParams()
                    try { wm.updateViewLayout(bubble, p) } catch (_: Exception) {}
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!moved) {
                    bubble?.face?.tap() // boop before jumping back in
                    openApp()
                } else {
                    snapToEdge()
                }
            }
            MotionEvent.ACTION_CANCEL -> if (moved) snapToEdge()
        }
    }

    /** Glide to the nearest horizontal edge, then remember the spot. */
    private fun snapToEdge() {
        val p = params ?: return
        val v = bubble ?: return
        val b = safeBounds()
        val margin = dp(8)
        val w = if (v.width > 0) v.width else dp(64)
        val mid = (b.left + b.right) / 2f
        val target = if (p.x + w / 2f < mid) b.left + margin else b.right - w - margin
        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofInt(p.x, target).apply {
            duration = 240
            interpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)
            addUpdateListener {
                p.x = it.animatedValue as Int
                clampParams()
                if (attached) try { wm.updateViewLayout(bubble, p) } catch (_: Exception) {}
            }
            start()
        }
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("x", target).putInt("y", p.y).apply()
    }

    private fun openApp() {
        hideBubble()
        try {
            startActivity(Intent(this, ComposeHomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}
    }

    // ---------------- notification ----------------

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, ComposeHomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Hermes")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .build()
    }

    private fun updateNotification(text: String) {
        if (text == lastNotifText) return
        lastNotifText = text
        try {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, buildNotification(text))
        } catch (_: Exception) {}
    }

    // ---------------- service lifecycle ----------------

    override fun onCreate() {
        super.onCreate()
        BridgeContextHolder.init(this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Hermes activity bubble", NotificationManager.IMPORTANCE_LOW)
        )
        // Must go foreground immediately (startForegroundService contract);
        // the type comes from the manifest declaration added by the integrator.
        startForeground(NOTIF_ID, buildNotification("Ready"))
        lastNotifText = "Ready"
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        isRunning = true
        registerAppReceiver(toolStepReceiver, IntentFilter(JauntyEvents.ACTION_TOOL_STEP))
        registerAppReceiver(streamReceiver, IntentFilter(JauntyEvents.ACTION_STREAM))
        registerAppReceiver(approvalReceiver, IntentFilter(JauntyEvents.ACTION_APPROVAL))
        handler.post(poll)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Never resurrect on process death: MainActivity owns (re)starting.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacksAndMessages(null)
        try { unregisterReceiver(toolStepReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(streamReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(approvalReceiver) } catch (_: Exception) {}
        hideBubble()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun dp(px: Int): Int = (px * resources.displayMetrics.density).toInt()
}
