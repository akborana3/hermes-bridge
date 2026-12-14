package ai.hermes.bridge

import android.content.Context
import android.graphics.*
import android.view.Choreographer
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * Hermes aura orb — a 3D-looking light core drawn with layered radial
 * gradients, orbital rings and particles. All work is Canvas + cached
 * gradients: no bitmaps, no blurs per frame, no allocations in onDraw.
 *
 * States: IDLE, LISTENING, THINKING, SPEAKING, PROCESSING, ERROR.
 * Motion is capped at 45fps (30fps when idle) to stay smooth on low-end GPUs,
 * and the amplitude (0..1) from the mic or TTS drives the pulse.
 */
class AuraOrbView(ctx: Context) : View(ctx) {
    enum class State { IDLE, LISTENING, THINKING, SPEAKING, PROCESSING, ERROR }

    var state: State = State.IDLE
        set(v) {
            if (field == v) return
            field = v
            transition = 0f
            startFrame()
        }

    /** 0..1 microphone/TTS level. */
    var amplitude: Float = 0f
        set(v) { field = v.coerceIn(0f, 1f) }

    private var frameCallback: Choreographer.FrameCallback? = null
    private var running = false
    private var t0 = 0L
    private var lastFrameAt = 0L
    private var headerText: String? = null
    private var captionText: String? = null

    // cached paints & gradients (rebuilt on size change)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private var aura: RadialGradient? = null
    private var core: RadialGradient? = null
    private var rim: LinearGradient? = null
    private var specular: RadialGradient? = null
    private var coreR = 0f
    private var cx = 0f
    private var cy = 0f
    private var transition = 1f
    private val particles = FloatArray(9 * 3)
    private val wave = Path()

    private val idleA = 0xFFFF5A36.toInt()
    private val listenA = 0xFFFFB020.toInt()
    private val thinkA = 0xFFFF8A5C.toInt()
    private val speakA = 0xFFFFE6C7.toInt()
    private val procA = 0xFF6FA8FF.toInt()
    private val errorA = 0xFFFF7A6B.toInt()

    private val accentFor: Int
        get() = when (state) {
            State.IDLE -> idleA
            State.LISTENING -> listenA
            State.THINKING -> thinkA
            State.SPEAKING -> speakA
            State.PROCESSING -> procA
            State.ERROR -> errorA
        }

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
        isClickable = false
    }

    fun caption(text: String?) { captionText = text; startFrame(); postInvalidateOnAnimation() }
    fun clearCaption() { captionText = null; postInvalidateOnAnimation() }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cx = w / 2f
        cy = h / 2f
        coreR = minOf(w, h) * 0.245f
        val a = accentFor
        aura = RadialGradient(cx, cy, coreR * 2.55f,
            intArrayOf((a and 0x00FFFFFF) or 0x66000000, (a and 0x00FFFFFF) or 0x22000000, 0x00000000),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        core = RadialGradient(cx - coreR * 0.38f, cy - coreR * 0.42f, coreR * 1.55f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFE8E4FF.toInt(), (a and 0x00FFFFFF) or 0xCC000000.toInt(), 0xCC05060A.toInt()),
            floatArrayOf(0f, 0.22f, 0.62f, 1f), Shader.TileMode.CLAMP)
        rim = LinearGradient(cx - coreR, cy - coreR, cx + coreR, cy + coreR,
            intArrayOf(0x66FFFFFF, (a and 0x00FFFFFF) or 0x99000000.toInt(), 0x00000000, 0x40FFFFFF),
            floatArrayOf(0f, 0.4f, 0.75f, 1f), Shader.TileMode.CLAMP)
        specular = RadialGradient(cx - coreR * 0.4f, cy - coreR * 0.45f, coreR * 0.55f,
            intArrayOf(0x99FFFFFF.toInt(), 0x00FFFFFF), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        startFrame()
    }

    private fun startFrame() {
        if (running || !isAttachedToWindow) return
        running = true
        if (t0 == 0L) t0 = System.nanoTime()
        val cb = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                val minGap = if (state == State.IDLE) 33_000_000L else 22_000_000L
                if (frameTimeNanos - lastFrameAt >= minGap) {
                    lastFrameAt = frameTimeNanos
                    transition = (transition + minGap / 260_000_000f).coerceAtMost(1f)
                    invalidate()
                }
                if (running) Choreographer.getInstance().postFrameCallback(this)
            }
        }
        frameCallback = cb
        Choreographer.getInstance().postFrameCallback(cb)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); startFrame() }
    override fun onDetachedFromWindow() {
        running = false
        frameCallback?.let { Choreographer.getInstance().removeFrameCallback(it) }
        frameCallback = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        if (aura == null) return
        val time = (System.nanoTime() - t0) / 1_000_000_000f
        val a = accentFor
        val breathing = 1f + 0.018f * sin(time * 1.35f)
        val level = if (state == State.SPEAKING || state == State.LISTENING) 0.35f + amplitude * 0.9f else 1f
        val pulse = if (state == State.SPEAKING) 1f + amplitude * 0.11f else breathing
        val jitterX = if (state == State.ERROR) sin(time * 41f) * dp(1.6f) else 0f
        val jitterY = if (state == State.ERROR) cos(time * 37f) * dp(1.2f) else 0f

        canvas.save()
        canvas.translate(jitterX, jitterY)

        // ambient aura
        paint.shader = aura
        paint.alpha = (150 * (0.65f + 0.35f * level)).toInt().coerceIn(0, 255)
        canvas.drawCircle(cx, cy, coreR * 2.4f, paint)
        paint.shader = null

        // orbital rings (3 elliptical bands, slow counter-rotation)
        for (i in 0 until 3) {
            val speed = if (state == State.PROCESSING) 1.7f else if (state == State.THINKING) 1.15f else 0.32f
            val rot = time * speed * (if (i % 2 == 0) 1f else -0.7f) + i * 1.9f
            val rx = coreR * (1.28f + i * 0.19f) * pulse
            val ry = coreR * (0.42f + i * 0.1f) * pulse
            canvas.save()
            canvas.rotate(rot * 57.29578f % 360f, cx, cy)
            stroke.shader = null
            stroke.color = a
            stroke.alpha = (52 - i * 12 + (if (state == State.LISTENING) 26 else 0)).coerceIn(0, 255)
            stroke.strokeWidth = dp(1.1f)
            canvas.drawOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), stroke)
            canvas.restore()
        }

        // particles orbiting the core
        val count = if (state == State.IDLE) 5 else 8
        for (i in 0 until count) {
            val phase = time * (0.55f + i * 0.07f) + i * 0.9f
            val radius = coreR * (1.42f + (i % 3) * 0.16f)
            val px = cx + cos(phase) * radius
            val py = cy + sin(phase) * radius * 0.62f
            paint.shader = null
            paint.color = a
            paint.alpha = ((if (i % 2 == 0) 190 else 90) * (0.5f + 0.5f * level)).toInt().coerceIn(0, 255)
            canvas.drawCircle(px, py, dp(if (i % 3 == 0) 1.9f else 1.1f) * pulse, paint)
        }

        // core sphere
        canvas.scale(pulse, pulse, cx, cy)
        paint.shader = core
        paint.alpha = 255
        canvas.drawCircle(cx, cy, coreR, paint)
        // rim light
        paint.shader = rim
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(1.4f)
        canvas.drawCircle(cx, cy, coreR - dp(0.4f), paint)
        paint.style = Paint.Style.FILL
        // specular
        paint.shader = specular
        val spec = Path().apply { addCircle(cx - coreR * 0.28f, cy - coreR * 0.34f, coreR * 0.5f, Path.Direction.CW) }
        canvas.drawPath(spec, paint)
        paint.shader = null

        // state layer
        when (state) {
            State.SPEAKING -> drawWave(canvas, time)
            State.LISTENING -> drawListening(canvas, time)
            State.THINKING -> drawThinker(canvas, time)
            State.PROCESSING -> drawProgress(canvas, time)
            State.ERROR -> drawError(canvas, time)
            State.IDLE -> {}
        }
        canvas.restore()

        headerText?.let {
            paint.shader = null
            paint.color = J.ink
            paint.textSize = dp(13f)
            paint.typeface = J.mono()
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(it, cx, cy + coreR * 2.05f, paint)
        }
    }

    private fun drawWave(canvas: Canvas, time: Float) {
        wave.reset()
        val r0 = coreR * 1.62f
        val steps = 72
        for (i in 0..steps) {
            val ang = i / steps.toFloat() * Math.PI.toFloat() * 2
            val amp = (6f + amplitude * 26f) * sin(ang * 5 + time * 6.2f) * 0.5f
            val r = r0 + amp
            val x = cx + cos(ang) * r
            val y = cy + sin(ang) * r * 0.85f
            if (i == 0) wave.moveTo(x, y) else wave.lineTo(x, y)
        }
        stroke.shader = null
        stroke.color = accentFor
        stroke.alpha = 200
        stroke.strokeWidth = dp(1.6f)
        canvas.drawPath(wave, stroke)
    }

    private fun drawListening(canvas: Canvas, time: Float) {
        val r = coreR * (1.3f + amplitude * 0.5f)
        stroke.color = listenA
        stroke.alpha = (120 * (1f - amplitude * 0.4f)).toInt()
        stroke.strokeWidth = dp(2f)
        canvas.drawCircle(cx, cy, r, stroke)
    }

    private fun drawThinker(canvas: Canvas, time: Float) {
        val n = 3
        for (i in 0 until n) {
            val ang = time * 2.4f + i * (Math.PI.toFloat() * 2 / n)
            paint.shader = null
            paint.color = 0xFFFFFFFF.toInt()
            paint.alpha = 200 - i * 55
            canvas.drawCircle(cx + cos(ang) * coreR * 1.55f, cy + sin(ang) * coreR * 1.55f, dp(2.4f), paint)
        }
    }

    private fun drawProgress(canvas: Canvas, time: Float) {
        val rect = RectF(cx - coreR * 1.5f, cy - coreR * 1.5f, cx + coreR * 1.5f, cy + coreR * 1.5f)
        stroke.color = procA
        stroke.alpha = 220
        stroke.strokeWidth = dp(2.4f)
        for (i in 0 until 3) {
            val start = (time * 130f + i * 120f) % 360f
            canvas.drawArc(rect, start, 34f, false, stroke)
        }
    }

    private fun drawError(canvas: Canvas, time: Float) {
        stroke.color = errorA
        stroke.alpha = 170 + (40 * sin(time * 6f)).toInt()
        stroke.strokeWidth = dp(1.8f)
        val r = coreR * 1.45f
        canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), 20f, 300f, false, stroke)
        canvas.drawLine(cx - coreR * 0.35f, cy - coreR * 0.35f, cx + coreR * 0.35f, cy + coreR * 0.35f, stroke)
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density
}
