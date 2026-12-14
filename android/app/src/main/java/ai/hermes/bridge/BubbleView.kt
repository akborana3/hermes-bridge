package ai.hermes.bridge

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.widget.FrameLayout
import kotlin.math.exp
import kotlin.math.sin

/**
 * v11 floating activity bubble: a mini Jaunty character inside a dark panel
 * disc, wrapped by an animated activity ring with a tiny mono label beneath.
 *
 * Ring language (Jaunty state colors):
 *   THINKING  #6FA8FF  slow orbiting arc
 *   WORKING   #2EA8FF  fast orbiting arc over a faint track
 *   SPEAKING  #6FA8FF  breathing pulse ring (voice is live)
 *   NEEDS     #FFB020  amber attention pulse (approval waiting)
 *
 * The owning [FloatingBubbleService] installs [gestureListener] and owns all
 * touch handling (drag / snap / tap); children never see touch events.
 * Public API: [face], [setActivity], [gestureListener].
 */
class BubbleView(context: Context) : FrameLayout(context) {

    enum class Activity { IDLE, THINKING, WORKING, SPEAKING, NEEDS }

    /** The mini Jaunty rig — same maker identity (shape/color) as the app. */
    val face: CharacterFace = CharacterFace(context)

    /** Service-side drag/tap handler. Every touch event is routed here. */
    var gestureListener: ((MotionEvent) -> Unit)? = null

    private var activity = Activity.IDLE
    private var label = ""
    private val ringColor = floatArrayOf(139f, 139f, 147f)
    private var targetColor = ringColor.copyOf()
    private var lastFrame = 0L

    private val d = resources.displayMetrics.density
    private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = maxOf(1f, d * 0.75f) }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9f * d
        typeface = Typeface.MONOSPACE
        letterSpacing = 0.14f
        textAlign = Paint.Align.CENTER
        isLinearText = true
    }
    private val ringRect = RectF()

    init {
        // 44dp rig centered in the 56dp disc (10dp inset inside the 64dp view).
        val faceSize = (44 * d).toInt()
        val margin = (10 * d).toInt()
        addView(face, LayoutParams(faceSize, faceSize).apply { leftMargin = margin; topMargin = margin })
        setWillNotDraw(false)
    }

    /** Drive the ring, label and the mini rig from one activity state. */
    fun setActivity(a: Activity) {
        activity = a
        targetColor = when (a) {
            Activity.THINKING -> floatArrayOf(111f, 168f, 255f)   // #6FA8FF
            Activity.WORKING -> floatArrayOf(46f, 168f, 255f)     // #2EA8FF
            Activity.SPEAKING -> floatArrayOf(111f, 168f, 255f)   // speaking shares the thinking blue
            Activity.NEEDS -> floatArrayOf(255f, 176f, 32f)       // #FFB020
            Activity.IDLE -> floatArrayOf(139f, 139f, 147f)       // mute
        }
        label = when (a) {
            Activity.THINKING -> "THINKING"
            Activity.WORKING -> "WORKING"
            Activity.SPEAKING -> "SPEAKING"
            Activity.NEEDS -> "NEEDS YOU"
            Activity.IDLE -> ""
        }
        face.setState(when (a) {
            Activity.IDLE -> CharacterFace.State.IDLE
            Activity.THINKING, Activity.SPEAKING -> CharacterFace.State.THINKING
            Activity.WORKING -> CharacterFace.State.WORKING
            Activity.NEEDS -> CharacterFace.State.NEEDS_YOU
        })
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        gestureListener?.invoke(ev)
        return true
    }

    /** Backdrop disc behind the rig (drawn before children). */
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = 32f * d
        val r = 28f * d
        discPaint.color = 0xF20C0C0F.toInt() // panel, slightly translucent over any wallpaper
        canvas.drawCircle(cx, cy, r, discPaint)
        rimPaint.color = 0x24FFFFFF
        canvas.drawCircle(cx, cy, r, rimPaint)
    }

    /** Ring + label above the rig; self-animating while attached. */
    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val now = SystemClock.elapsedRealtime()
        val dt = if (lastFrame > 0L) ((now - lastFrame) / 1000f).coerceAtMost(0.05f) else 0f
        lastFrame = now
        val k = 1f - exp(-dt * 8f)
        for (i in 0..2) ringColor[i] += (targetColor[i] - ringColor[i]) * k
        val cr = ringColor[0].toInt().coerceIn(0, 255)
        val cg = ringColor[1].toInt().coerceIn(0, 255)
        val cb = ringColor[2].toInt().coerceIn(0, 255)
        val t = now / 1000f
        val cx = width / 2f
        val cy = 32f * d
        val r = 28f * d
        ringRect.set(cx - r, cy - r, cx + r, cy + r)

        when (activity) {
            Activity.WORKING, Activity.THINKING -> {
                val working = activity == Activity.WORKING
                val start = (t * (if (working) 130f else 65f)) % 360f
                val sweep = if (working) 110f else 80f
                ringPaint.strokeWidth = 2.2f * d
                ringPaint.color = Color.argb(46, cr, cg, cb) // faint track
                canvas.drawCircle(cx, cy, r, ringPaint)
                glowPaint.strokeWidth = 5f * d
                glowPaint.color = Color.argb(56, cr, cg, cb)
                canvas.drawArc(ringRect, start, sweep, false, glowPaint)
                ringPaint.color = Color.argb(235, cr, cg, cb)
                canvas.drawArc(ringRect, start, sweep, false, ringPaint)
            }
            Activity.SPEAKING -> {
                val pulse = 0.5f + 0.5f * sin(t * 5.5f)
                ringPaint.strokeWidth = (1.8f + 1.4f * pulse) * d
                ringPaint.color = Color.argb((120 + 115 * pulse).toInt(), cr, cg, cb)
                canvas.drawCircle(cx, cy, r + pulse * 1.5f * d, ringPaint)
                ringPaint.strokeWidth = 1f * d
                ringPaint.color = Color.argb(40, cr, cg, cb)
                canvas.drawCircle(cx, cy, r + 4f * d, ringPaint)
            }
            Activity.NEEDS -> {
                val pulse = 0.5f + 0.5f * sin(t * 3f)
                ringPaint.strokeWidth = 2.2f * d
                ringPaint.color = Color.argb((140 + 90 * pulse).toInt(), cr, cg, cb)
                canvas.drawCircle(cx, cy, r, ringPaint)
            }
            Activity.IDLE -> {
                ringPaint.strokeWidth = 1.4f * d
                ringPaint.color = Color.argb(40, cr, cg, cb)
                canvas.drawCircle(cx, cy, r, ringPaint)
            }
        }

        if (label.isNotEmpty()) {
            labelPaint.color = Color.argb(230, cr, cg, cb)
            canvas.drawText(label, cx, 76f * d, labelPaint)
        }
        if (isAttachedToWindow) postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        lastFrame = 0L
        super.onDetachedFromWindow()
    }
}
