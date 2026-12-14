package ai.hermes.bridge

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Native port of the Jaunty character rig (reference/jaunty/character.js +
 * character-rig.js + avatar-shapes.js). A soft ceramic bot: one closed
 * Catmull-Rom body outline sampled at 48 points, spring-morphed between 8
 * shapes, two dark 3D-projected eyes with gaze/blink, a state badge, and
 * gradient material with tint/alarm washes. Tap reactions escalate
 * (boop → annoyed → dizzy). Choreographer-driven; invalidate-free.
 *
 * State mapping (app → rig):
 *   disconnected        → offline (grey, eyes closed)
 *   connected idle      → idle (gentle bob, occasional glance)
 *   command running     → working (blue badge bars)
 *   TTS speaking        → working+thinking (eyes drift up, blue badge)
 *   reply finished      → done (green tick badge, 4.5s)
 *   listening (mic on)  → needs_you amber tint toward viewer
 */
class CharacterFace(context: Context) : View(context) {

    companion object {
        // Exact Jaunty palette.
        const val INK = 0xFFF4F4F6.toInt()
        const val BODY_INK = 0xFF0B0B0D.toInt()
        const val THINKING = 0xFF6FA8FF.toInt()
        const val WORKING = 0xFF2EA8FF.toInt()
        const val NEEDS = 0xFFFFB020.toInt()
        const val DONE = 0xFF5BE04A.toInt()
        const val OFFLINE = 0xFF8A8A93.toInt()
        const val IDENTITY = 0xFFFF5A36.toInt() // Hermes bot: Ember vermilion

        const val SAMPLES = 48
        private const val TAU = (Math.PI * 2).toFloat()

        // Spring constants from character.js.
        private const val SPRING_K = 175f
        private const val SPRING_D = 21f

        // Reaction durations (seconds) from character-rig.js.
        private val REACTION_SECONDS = mapOf(
            "none" to 0f, "hello" to 1.1f, "finished" to 2.6f, "boop" to 1.5f,
            "annoyed" to 1.7f, "dizzy" to 2.4f, "received" to 1.2f,
        )
        val BADGE_COLORS = mapOf("working" to WORKING, "needs" to NEEDS, "done" to DONE, "error" to 0xFFF0453A.toInt())

        // ---- avatar shapes (ported 1:1 from avatar-shapes.js) ----
        private fun cubic(a: FloatArray, b: FloatArray, c: FloatArray, d: FloatArray, t: Float): FloatArray {
            val u = 1f - t
            return floatArrayOf(
                u * u * u * a[0] + 3 * u * u * t * b[0] + 3 * u * t * t * c[0] + t * t * t * d[0],
                u * u * u * a[1] + 3 * u * u * t * b[1] + 3 * u * t * t * c[1] + t * t * t * d[1],
            )
        }

        private fun cross(a: FloatArray, b: FloatArray) = a[0] * b[1] - a[1] * b[0]

        private fun polygonRadius(dx: Float, dy: Float, vertices: Array<FloatArray>): Float {
            var radius = Float.POSITIVE_INFINITY
            for (i in vertices.indices) {
                val a = vertices[i]; val b = vertices[(i + 1) % vertices.size]
                val edge = floatArrayOf(b[0] - a[0], b[1] - a[1])
                val origin = floatArrayOf(50f - a[0], 50f - a[1])
                val divisor = cross(floatArrayOf(dx, dy), edge)
                if (abs(divisor) < 1e-9f) continue
                val distance = cross(origin, floatArrayOf(dx, dy)) / divisor
                val along = cross(origin, edge) / divisor
                if (distance > 0 && along >= 0 && along <= 1) radius = min(radius, distance)
            }
            return if (radius.isFinite()) radius else 40f
        }

        private fun radiusFor(shape: String, angle: Float): Float {
            val dx = cos(angle); val dy = sin(angle)
            return when (shape) {
                "circle" -> 43f
                "blob" -> 42f * (1 + 0.075f * sin(3 * angle + 0.8f) + 0.035f * cos(5 * angle - 0.4f))
                "square" -> {
                    val px = abs(dx).toDouble().pow(4.5) + abs(dy).toDouble().pow(4.5)
                    41f / px.pow(1.0 / 4.5).toFloat()
                }
                "pill" -> {
                    var low = 0f; var high = 60f
                    for (i in 0 until 18) {
                        val mid = (low + high) / 2f
                        val term = max(abs(mid * dx) - 18f, 0f)
                        if (term * term + (mid * dy) * (mid * dy) > 28f * 28f) high = mid else low = mid
                    }
                    (low + high) / 2f
                }
                "tri" -> polygonRadius(dx, dy, arrayOf(floatArrayOf(50f, 5f), floatArrayOf(93f, 88f), floatArrayOf(7f, 88f)))
                "hex" -> polygonRadius(dx, dy, arrayOf(
                    floatArrayOf(50f, 5f), floatArrayOf(90f, 28f), floatArrayOf(90f, 73f),
                    floatArrayOf(50f, 95f), floatArrayOf(10f, 73f), floatArrayOf(10f, 28f)))
                "diamond" -> polygonRadius(dx, dy, arrayOf(
                    floatArrayOf(50f, 4f), floatArrayOf(96f, 50f), floatArrayOf(50f, 96f), floatArrayOf(4f, 50f)))
                "heart" -> polygonRadius(dx, dy, arrayOf(
                    floatArrayOf(50f, 90f), floatArrayOf(22f, 62f), floatArrayOf(12f, 42f), floatArrayOf(18f, 26f),
                    floatArrayOf(32f, 18f), floatArrayOf(50f, 30f), floatArrayOf(68f, 18f), floatArrayOf(82f, 26f),
                    floatArrayOf(88f, 42f), floatArrayOf(78f, 62f)))
                "shield" -> polygonRadius(dx, dy, arrayOf(
                    floatArrayOf(50f, 5f), floatArrayOf(90f, 20f), floatArrayOf(84f, 62f), floatArrayOf(50f, 95f),
                    floatArrayOf(16f, 62f), floatArrayOf(10f, 20f)))
                "flower" -> 40f + 8f * cos(6f * angle)
                "bubble" -> radiusFor("blob", angle)
                "drop" -> {
                    val curves = arrayOf(
                        floatArrayOf(50f, 5f), floatArrayOf(60f, 21f), floatArrayOf(86f, 41f), floatArrayOf(86f, 63f),
                        floatArrayOf(86f, 63f), floatArrayOf(86f, 83f), floatArrayOf(70f, 94f), floatArrayOf(50f, 94f),
                        floatArrayOf(50f, 94f), floatArrayOf(30f, 94f), floatArrayOf(14f, 83f), floatArrayOf(14f, 63f),
                        floatArrayOf(14f, 63f), floatArrayOf(40f, 21f), floatArrayOf(40f, 21f).let { floatArrayOf(40f, 21f) }, floatArrayOf(50f, 5f),
                    )
                    // Build the 4 cubic segments properly.
                    val segs = arrayOf(
                        arrayOf(floatArrayOf(50f, 5f), floatArrayOf(60f, 21f), floatArrayOf(86f, 41f), floatArrayOf(86f, 63f)),
                        arrayOf(floatArrayOf(86f, 63f), floatArrayOf(86f, 83f), floatArrayOf(70f, 94f), floatArrayOf(50f, 94f)),
                        arrayOf(floatArrayOf(50f, 94f), floatArrayOf(30f, 94f), floatArrayOf(14f, 83f), floatArrayOf(14f, 63f)),
                        arrayOf(floatArrayOf(14f, 63f), floatArrayOf(14f, 41f), floatArrayOf(40f, 21f), floatArrayOf(50f, 5f)),
                    )
                    val poly = ArrayList<FloatArray>()
                    for (seg in segs) for (i in 0 until 32) poly.add(cubic(seg[0], seg[1], seg[2], seg[3], i / 32f))
                    polygonRadius(dx, dy, poly.toTypedArray())
                }
                "cloud" -> {
                    val circles = arrayOf(
                        floatArrayOf(31f, 61f, 24f), floatArrayOf(68f, 62f, 24f), floatArrayOf(31f, 40f, 20f),
                        floatArrayOf(54f, 31f, 24f), floatArrayOf(76f, 43f, 17f), floatArrayOf(50f, 66f, 23f),
                    )
                    var farthest = 0f
                    for ((x, y, r) in circles) {
                        val ox = 50f - x; val oy = 50f - y
                        val b = dx * ox + dy * oy
                        val disc = b * b - (ox * ox + oy * oy - r * r)
                        if (disc >= 0) farthest = max(farthest, -b + sqrt(disc))
                    }
                    farthest
                }
                else -> 43f
            }
        }

        /** Public outline access for mini previews (Settings MAKER). */
        fun shapeOutline(shape: String): FloatArray = makeOutline(shape)

        /** Trapezoid reaction envelope (character-rig.js clip()). */
        private fun clip(age: Float, start: Float, attack: Float, hold: Float, release: Float): Float =
            smooth((age - start) / attack) * (1f - smooth((age - start - attack - hold) / release))

        private fun makeOutline(shape: String): FloatArray {
            var points = Array(SAMPLES) { i ->
                val angle = i.toFloat() / SAMPLES * TAU - (Math.PI / 2).toFloat()
                val r = radiusFor(shape, angle)
                floatArrayOf(50f + cos(angle) * r, 50f + sin(angle) * r)
            }
            val passes = when (shape) { "tri", "hex" -> 2; "cloud", "drop" -> 1; else -> 0 }
            repeat(passes) {
                points = Array(points.size) { i ->
                    val p = points[i]
                    val prev = points[(i + points.size - 1) % points.size]
                    val next = points[(i + 1) % points.size]
                    floatArrayOf(p[0] * 0.6f + (prev[0] + next[0]) * 0.2f, p[1] * 0.6f + (prev[1] + next[1]) * 0.2f)
                }
            }
            return points.flatMap { listOf(it[0], it[1]) }.toFloatArray()
        }

        private fun hex(color: Int) = "#%06X".format(0xFFFFFF and color)

        private fun mixHex(a: Int, b: Int, t: Float): Int {
            fun ch(v: Int, shift: Int) = ((v shr shift) and 0xFF).toFloat()
            val r = ch(a, 16) + (ch(b, 16) - ch(a, 16)) * t
            val g = ch(a, 8) + (ch(b, 8) - ch(a, 8)) * t
            val bl = ch(a, 0) + (ch(b, 0) - ch(a, 0)) * t
            return Color.rgb(r.roundToInt(), g.roundToInt(), bl.roundToInt())
        }

        private fun clamp(v: Float, lo: Float, hi: Float) = min(hi, max(lo, v))
        private fun smooth(t: Float): Float { val c = clamp(t, 0f, 1f); return c * c * (3 - 2 * c) }
        /** Quintic smootherstep — gentler acceleration for color/badge easing. */
        private fun smoother(t: Float): Float { val c = clamp(t, 0f, 1f); return c * c * c * (c * (c * 6f - 15f) + 10f) }
        private fun settle(t: Float): Float = if (t >= 1f) 1f else sin(clamp(t, 0f, 1f) * Math.PI.toFloat() * 0.5f)

        /** Closed cubic Catmull-Rom path from a sampled outline (avatar-shapes.js outlinePath). */
        fun outlineToPath(points: FloatArray, scale: Float, cx: Float, cy: Float, path: Path) {
            val count = points.size / 2
            path.reset()
            path.moveTo(cx + (points[0] - 50f) * scale, cy + (points[1] - 50f) * scale)
            for (i in 0 until count) {
                val prev = (i + count - 1) % count
                val next = (i + 1) % count
                val after = (i + 2) % count
                val x1 = points[i * 2] + (points[next * 2] - points[prev * 2]) / 6f
                val y1 = points[i * 2 + 1] + (points[next * 2 + 1] - points[prev * 2 + 1]) / 6f
                val x2 = points[next * 2] - (points[after * 2] - points[i * 2]) / 6f
                val y2 = points[next * 2 + 1] - (points[after * 2 + 1] - points[i * 2 + 1]) / 6f
                path.cubicTo(
                    cx + (x1 - 50f) * scale, cy + (y1 - 50f) * scale,
                    cx + (x2 - 50f) * scale, cy + (y2 - 50f) * scale,
                    cx + (points[next * 2] - 50f) * scale, cy + (points[next * 2 + 1] - 50f) * scale,
                )
            }
            path.close()
        }

        /** Parse a maker color hex, falling back to the Ember identity. */
        fun parseColor(hex: String): Int = try { Color.parseColor(hex) } catch (e: Exception) { IDENTITY }

        // Face centers per shape (avatar-shapes.js).
        private val FACE_CENTERS = mapOf(
            "circle" to floatArrayOf(50f, 55f), "blob" to floatArrayOf(50f, 55f),
            "square" to floatArrayOf(50f, 53f), "pill" to floatArrayOf(50f, 51f),
            "tri" to floatArrayOf(50f, 66f), "hex" to floatArrayOf(50f, 54f),
            "cloud" to floatArrayOf(50f, 57f), "drop" to floatArrayOf(50f, 65f),
            "diamond" to floatArrayOf(50f, 50f), "heart" to floatArrayOf(50f, 55f),
            "shield" to floatArrayOf(50f, 52f), "flower" to floatArrayOf(50f, 52f),
            "bubble" to floatArrayOf(50f, 55f),
        )

        /** Rig ink + material (character-rig.js). */
        private fun rigMaterial(color: Int, dark: Boolean): Array<Int> {
            val identity = color
            val light = mixHex(identity, 0xFFFFF5E8.toInt(), if (dark) 0.32f else 0.24f)
            val shade = mixHex(identity, 0xFF25213D.toInt(), 0.06f)
            val tint = mixHex(identity, Color.WHITE, 0.08f)
            val alarm = mixHex(0xFFF0453A.toInt(), Color.WHITE, 0.3f)
            return arrayOf(light, shade, tint, alarm)
        }
    }

    // ---- public state (mapped by MainActivity) ----
    enum class State { OFFLINE, IDLE, WORKING, THINKING, NEEDS_YOU, FINISHED }

    private var state: State = State.OFFLINE
    private var doneUntil = 0f   // seconds remaining of the finished badge

    fun setState(s: State) {
        if (s == State.FINISHED) {
            // finished = idle posture with a green tick badge for 4.5s (site.js apply())
            state = State.IDLE
            doneUntil = 4.5f
        } else {
            state = s
            if (s != State.IDLE) doneUntil = 0f
        }
        targetSignals = signalsFor(state)
    }

    fun tap() {
        tapCount = if (performanceNow() - lastTap < 2200f) tapCount + 1 else 1
        lastTap = performanceNow()
        reaction = when (tapCount % 3) { 0 -> "dizzy"; 2 -> "annoyed"; else -> "boop" }
        reactionAge = 0f
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    // ---- v9 MAKER identity (character.js setShape/setColor/react) ----

    /** Spring-morph the body outline to one of the 8 avatar shapes. */
    fun setShape(name: String) {
        if (name == shapeName || name !in FACE_CENTERS) return
        shapeName = name
        outline.copyInto(outlineFrom)          // morph from the currently shown outline
        outlineTarget = makeOutline(name)
        morph = 0f; morphVel = 0f
    }

    /** Lerp the body paint to a maker color over ~0.42s (smoothstep blend). */
    fun setColor(hex: String) {
        val c = parseColor(hex)
        if (c == identityColor) return
        paintFrom = paintNow
        identityColor = c
        paintT = 0f
    }

    /** Play a rig reaction: hello / boop / annoyed / dizzy / finished / received. */
    fun react(name: String) {
        if (name == "none" || name !in REACTION_SECONDS) return
        reaction = name
        reactionAge = 0f
    }

    // ---- rig state ----
    private var time = 0f
    private var lastFrameNs = 0L
    private var seed = 424242L // avatarHash("Hermes") equivalent; stable per bot
    private var shapeName = "circle"
    private var outlineFrom = makeOutline("circle")
    private var outlineTarget = outlineFrom
    private val outline = outlineFrom.copyOf()
    private var morph = 1f
    private var morphVel = 0f
    private var identityColor = IDENTITY
    private var paintFrom = IDENTITY
    private var paintNow = IDENTITY
    private var paintT = 1f
    private var center = floatArrayOf(50f, 55f)
    private var centerVel = floatArrayOf(0f, 0f)
    private var signals = signalsFor(State.OFFLINE)
    private var targetSignals = signals
    private var reaction = "none"
    private var reactionAge = 99f
    private var tapCount = 0
    private var lastTap = 0f
    private var lookX = 0f
    private var lookY = 0f
    private var running = false
    private var lastDt = 0f
    private var badgeAlpha = 0f
    private var badgeShown = "none"

    init {
        // Persisted maker identity (Prefs.botShape / Prefs.botColor).
        val s = Prefs.botShape(context)
        if (s in FACE_CENTERS) {
            shapeName = s
            outlineFrom = makeOutline(s)
            outlineTarget = outlineFrom
            outlineFrom.copyInto(outline)
            center = FACE_CENTERS[s]!!.copyOf()
        }
        identityColor = parseColor(Prefs.botColor(context))
        paintFrom = identityColor
        paintNow = identityColor
    }

    private fun performanceNow() = System.nanoTime() / 1_000_000f

    private fun signalsFor(s: State): FloatArray {
        val busy = if (s == State.WORKING || s == State.THINKING) 1f else 0f
        val tool = if (s == State.WORKING) 1f else 0f
        val thinking = if (s == State.THINKING) 1f else 0f
        val needs = if (s == State.NEEDS_YOU) 1f else 0f
        val offline = if (s == State.OFFLINE) 1f else 0f
        return floatArrayOf(busy, tool, thinking, needs, offline, lookX, lookY)
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            if (lastFrameNs == 0L) lastFrameNs = frameTimeNanos
            val dt = ((frameTimeNanos - lastFrameNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastFrameNs = frameTimeNanos
            step(dt)
            invalidate()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        lastFrameNs = 0
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    override fun onDetachedFromWindow() {
        running = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        super.onDetachedFromWindow()
    }

    /**
     * When true the rig still boops on touch-down but does NOT consume the
     * gesture, so a parent click handler (the main "tap to talk" visual) fires.
     */
    var tapsForwarded = false

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) {
            tap()
            if (tapsForwarded) return super.onTouchEvent(event)
            return true
        }
        return super.onTouchEvent(event)
    }

    // ---- simulation ----
    private fun step(dt: Float) {
        time += dt
        lastDt = dt
        if (reaction != "none") {
            reactionAge += dt
            if (reactionAge > (REACTION_SECONDS[reaction] ?: 0f) + 0.2f) reaction = "none"
        }
        if (doneUntil > 0f) doneUntil = max(0f, doneUntil - dt)
        // outline spring-morph toward the target shape (character.js draw())
        if (morph < 0.99999f) {
            morphVel += (SPRING_K * (1f - morph) - SPRING_D * morphVel) * dt
            morph = min(1f, morph + morphVel * dt)
            for (i in outline.indices) outline[i] = outlineFrom[i] + (outlineTarget[i] - outlineFrom[i]) * morph
        }
        // paint lerp toward the maker color (~0.42s smootherstep, character.js)
        if (paintT < 1f) {
            paintT = min(1f, paintT + dt / 0.42f)
            paintNow = mixHex(paintFrom, identityColor, smoother(paintT))
        }
        // signals lerp toward targets (character.js draw())
        for (i in signals.indices) {
            val rate = if (i >= 5) 9f else 7f
            signals[i] += (targetSignals[i] - signals[i]) * (1 - exp(-dt * rate))
        }
        // face center spring toward shape center
        val faceCenter = FACE_CENTERS[shapeName] ?: FACE_CENTERS["circle"]!!
        for (i in 0..1) {
            val target = faceCenter[i]
            centerVel[i] += (SPRING_K * (target - center[i]) - SPRING_D * centerVel[i]) * dt
            center[i] += centerVel[i] * dt
        }
    }

    // ---- painting ----
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BODY_INK; style = Paint.Style.FILL }
    private val badgeDiscPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val badgeRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f }
    private val badgeInkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BODY_INK; style = Paint.Style.FILL }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.8f }
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bodyPath = Path()
    private val clipPath = Path()
    private val tintRect = RectF(-20f, 0f, 140f, 140f)
    private val flashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val size = min(w, h) * 0.72f
        val scale = size / 100f
        val cx = w / 2f
        val cy = h / 2f - size * 0.02f

        val awake = 1f - signals[4] // 1 - offline
        val busy = max(max(signals[0], signals[1]), signals[2])
        val bob = sin(time * Math.PI.toFloat() / 2.6f) * 2.2f * awake

        // ---- reaction pose (character-rig.js rigPose, 2D subset) ----
        var rScale = 1f; var rSx = 1f; var rSy = 1f; var rLift = 0f; var rShift = 0f
        var eyeWm = 1f; var eyeHm = 1f; var lid = 0f; var flash = 0f; var helloBlink = 0f
        if (reaction != "none" && reactionAge < (REACTION_SECONDS[reaction] ?: 0f) + 0.2f) {
            val age = reactionAge
            when (reaction) {
                "hello" -> {
                    rScale *= 0.55f + 0.45f * settle(age / 0.42f)      // pop in
                    val wide = clip(age, 0.1f, 0.14f, 0.25f, 0.35f)
                    eyeHm *= 1 + wide * 0.22f
                    rLift += wide * 2.4f
                    helloBlink = clip(age, 0.62f, 0.06f, 0.02f, 0.14f) // parting blink
                }
                "finished" -> {
                    val e = clip(age, 0f, 0.34f, 1.35f, 0.7f)          // contented squint
                    eyeWm *= 1 + e * 0.52f
                    eyeHm *= 1 - e * 0.76f
                    rLift += clip(age, 0f, 0.16f, 0.05f, 0.4f) * 4.5f
                }
                "boop" -> {
                    val hit = clip(age, 0f, 0.05f, 0.04f, 0.3f)
                    val wince = clip(age, 0.02f, 0.07f, 0.16f, 0.28f)
                    val recover = clip(age, 0.42f, 0.12f, 0.04f, 0.3f)
                    rSx += hit * 0.1f; rSy -= hit * 0.1f; rLift -= hit * 2.2f
                    eyeHm *= (1 - wince * 0.54f) * (1 + recover * 0.22f)
                    eyeWm *= 1 - wince * 0.26f
                    flash = clip(age, 0f, 0.04f, 0.1f, 0.5f)
                }
                "annoyed" -> {
                    val e = clip(age, 0f, 0.1f, 0.95f, 0.45f)
                    val shake = clip(age, 0.05f, 0.05f, 0.2f, 0.25f)
                    eyeWm *= 1 + e * 0.44f
                    eyeHm *= 1 - e * 0.33f
                    lid = e * 0.46f                                    // half-lidded glare
                    rShift += shake * sin(age * 58f) * 1.5f
                    flash = clip(age, 0f, 0.04f, 0.06f, 0.35f)
                }
                "dizzy" -> {
                    val e = clip(age, 0f, 0.14f, 1.35f, 0.7f)
                    val swell = clip(age, 0f, 0.12f, 0.2f, 0.6f)
                    rScale *= 1 + swell * 0.13f
                    eyeHm *= 1 - e * 0.45f
                    eyeWm *= 1 - e * 0.16f
                    flash = clip(age, 0f, 0.04f, 0.08f, 0.4f)
                }
                "received" -> {
                    val gulp = clip(age, 0f, 0.12f, 0.12f, 0.5f)
                    rSy += gulp * 0.07f; rSx -= gulp * 0.05f; rLift -= gulp * 1.5f
                }
            }
        }

        val lift = bob + (signals[2] * -2.0f) + rLift // thinking lifts the head slightly
        val tilt = signals[2] * 2.5f + (reaction.takeIf { it == "dizzy" }?.let { sin(reactionAge * 14f) * 6f } ?: 0f)
        val shiftX = signals[5] * 3f + signals[2] * 1.2f + rShift

        canvas.save()
        canvas.translate(cx + shiftX * scale * 0.6f, cy - lift * scale * 0.6f)
        canvas.rotate(tilt, 0f, 0f)
        canvas.scale(rSx * rScale, rSy * rScale)

        // body path from the spring-morphed outline
        outlineToPath(outline, scale, 0f, 0f, bodyPath)
        clipPath.set(bodyPath)

        // material gradient (rigMaterial): warm light top-left → cool shade bottom-right
        val (light, shade, tint, alarm) = rigMaterial(paintNow, dark = true)
        bodyPaint.shader = LinearGradient(-size * 0.25f, -size * 0.3f, size * 0.3f, size * 0.4f, light, shade, Shader.TileMode.CLAMP)
        canvas.drawPath(bodyPath, bodyPaint)

        // clipped interior: tint + alarm washes, eyes, flash
        canvas.save()
        canvas.clipPath(clipPath)
        val tintTop = 6f + (1f - busy * 0.4f) * 88f
        tintPaint.shader = LinearGradient(0f, tintTop * scale, 0f, 140f * scale, tint, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawRect(tintRect.left * scale, tintTop * scale, tintRect.right * scale, tintRect.bottom * scale, tintPaint)
        if (signals[3] > 0.02f) { // needs_you alarm wash
            tintPaint.shader = RadialGradient(0f, 0f, size * 0.8f, alarm, Color.TRANSPARENT, Shader.TileMode.CLAMP)
            canvas.drawRect(tintRect.left * scale, 0f, tintRect.right * scale, 140f * scale, tintPaint)
        }
        if (flash > 0.01f) { // reaction impact flash (boop/annoyed/dizzy)
            flashPaint.alpha = (flash * 110f).roundToInt().coerceIn(0, 255)
            canvas.drawRect(tintRect.left * scale, 0f, tintRect.right * scale, 140f * scale, flashPaint)
            flashPaint.alpha = 255
        }

        // ---- eyes (two rounded-rect pupils with gaze + blink + reactions) ----
        val blinkPhase = (time % 4.1f)
        var blink = if (blinkPhase < 0.14f) abs(blinkPhase / 0.14f * 2f - 1f) else 1f
        if (helloBlink > 0f) blink = min(blink, 1f - helloBlink)
        if (reaction == "annoyed" || reaction == "dizzy") blink = 1f // stare, no blinking
        val thinkingLift = signals[2] // eyes drift up and away while thinking
        val gap = 11.5f + lid * 3f
        val eyeW = 6.2f * eyeWm; val eyeH = max(0.9f, 9.5f * blink * eyeHm * (1f - lid * 0.6f))
        for (side in intArrayOf(-1, 1)) {
            val ex = (center[0] - 50f) * 0.4f + side * gap + signals[5] * 2.6f - shiftX * 0.2f
            val ey = (center[1] - 55f) * 0.4f - 6f + signals[6] * 2.2f - thinkingLift * 3.2f
            val rect = RectF(
                (ex - eyeW / 2f) * scale, (ey - eyeH / 2f) * scale,
                (ex + eyeW / 2f) * scale, (ey + eyeH / 2f) * scale,
            )
            canvas.drawRoundRect(rect, eyeW * scale / 2f, eyeH * scale / 2f, eyePaint)
        }
        canvas.restore()

        // rim highlight along the top edge (lit-bot drop-shadow feel)
        rimPaint.color = 0x33FFF6EA
        canvas.drawPath(bodyPath, rimPaint)
        canvas.restore()

        // ---- state badge (top-right) — fades/pops in and out, crisp rim ----
        val badgeKind = when {
            state == State.OFFLINE -> "none"
            state == State.NEEDS_YOU -> "needs"
            state == State.WORKING || state == State.THINKING -> "working"
            doneUntil > 0f -> "done"
            else -> "none"
        }
        if (badgeKind != "none") badgeShown = badgeKind
        val badgeTarget = when {
            badgeKind == "none" -> 0f
            badgeKind == "done" -> min(1f, doneUntil / 0.35f) // graceful exit with the tick
            else -> 1f
        }
        badgeAlpha += (badgeTarget - badgeAlpha) * (1 - exp(-lastDt * 12f))
        if (badgeAlpha > 0.02f && badgeShown != "none") {
            val color = BADGE_COLORS[badgeShown] ?: WORKING
            val bx = cx + size * 0.34f
            val by = cy - size * 0.34f - lift * scale * 0.6f
            val ringR = 11.4f * scale; val discR = 8.6f * scale
            val a = (badgeAlpha * 255f).roundToInt().coerceIn(0, 255)
            val pop = 0.85f + 0.15f * badgeAlpha
            canvas.save()
            canvas.translate(bx, by); canvas.scale(pop, pop); canvas.translate(-bx, -by)
            badgeDiscPaint.color = 0xFF050506.toInt()
            badgeDiscPaint.alpha = a
            canvas.drawCircle(bx, by, ringR, badgeDiscPaint)
            badgeRimPaint.color = 0x2EFFFFFF
            badgeRimPaint.alpha = a
            canvas.drawCircle(bx, by, ringR, badgeRimPaint)
            badgeDiscPaint.color = color
            canvas.drawCircle(bx, by, discR, badgeDiscPaint)
            badgeDiscPaint.alpha = 255
            badgeInkPaint.color = BODY_INK
            badgeInkPaint.alpha = a
            when (badgeShown) {
                "working" -> {
                    // three bars
                    val barW = 1.55f * scale; val gap = 4.4f * scale
                    val phase = (time * 3f) % 1f
                    for ((i, off) in listOf(-1f, 0f, 1f).withIndex()) {
                        val wave = 0.55f + 0.45f * sin((phase + i * 0.33f) * TAU)
                        val bh = 3.1f * scale * wave
                        val x = bx + off * gap - barW / 2f
                        canvas.drawRoundRect(RectF(x, by - bh / 2f, x + barW, by + bh / 2f), barW / 2f, barW / 2f, badgeInkPaint)
                    }
                }
                "done" -> {
                    // tick
                    val p = Path()
                    val s = scale
                    p.moveTo(bx - 4.2f * s, by + 0.2f * s)
                    p.lineTo(bx - 1.2f * s, by + 3.4f * s)
                    p.lineTo(bx + 4.4f * s, by - 3.2f * s)
                    badgeInkPaint.style = Paint.Style.STROKE
                    badgeInkPaint.strokeWidth = 2.2f * s
                    badgeInkPaint.strokeCap = Paint.Cap.ROUND
                    canvas.drawPath(p, badgeInkPaint)
                    badgeInkPaint.style = Paint.Style.FILL
                }
                "needs" -> {
                    // exclamation dot
                    canvas.drawCircle(bx, by - 1.8f * scale, 1.4f * scale, badgeInkPaint)
                    canvas.drawRoundRect(RectF(bx - 0.8f * scale, by + 0.6f * scale, bx + 0.8f * scale, by + 3.6f * scale), 0.8f * scale, 0.8f * scale, badgeInkPaint)
                }
            }
            badgeInkPaint.alpha = 255
            canvas.restore()
        }

        // offline dimming: grey wash over everything
        if (signals[4] > 0.01f) {
            overlayPaint.color = Color.argb((signals[4] * 140).roundToInt(), 5, 5, 6)
            canvas.drawRect(0f, 0f, w, h, overlayPaint)
        }
    }

    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
}

/**
 * v11 iris-style listening ring (shipnotes Iris: light fibres around a dark
 * centre). A subtle halo of 96 blue→pink fibres that fades in while the mic
 * is live, turns slowly, and breathes with [level] (mic amplitude). Drawn as
 * an overlay above [CharacterFace]; purely decorative, never intercepts touch.
 */
class IrisRingView(context: Context) : View(context) {

    /** Mic live flag — the ring fades in/out smoothly on changes. */
    var active = false
    /** Normalized mic amplitude 0..1 — fibres lengthen and brighten with voice. */
    var level = 0f

    private var weight = 0f
    private var smoothLevel = 0f
    private var lastFrame = 0L
    private val tau = (Math.PI * 2).toFloat()
    private val fibrePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val membranePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = SystemClock.elapsedRealtime()
        val dt = if (lastFrame > 0L) ((now - lastFrame) / 1000f).coerceAtMost(0.05f) else 0f
        lastFrame = now
        weight += ((if (active) 1f else 0f) - weight) * (1 - exp(-dt * 6f))
        smoothLevel += (level.coerceIn(0f, 1f) - smoothLevel) * (1 - exp(-dt * 12f))
        if (weight < 0.01f) {
            if (active) postInvalidateOnAnimation()
            return
        }
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val t = now / 1000f
        val unit = min(w, h)
        // match CharacterFace's centre (h/2 - size*0.02, size = unit*0.72)
        val cx = w / 2f
        val cy = h / 2f - unit * 0.0144f
        val r0 = unit * (0.375f + 0.01f * sin(t * 2.1f) + 0.025f * smoothLevel)

        // thin membranes: cool inner, warm outer (iris "rest → listen" glow)
        membranePaint.strokeWidth = unit * 0.004f
        membranePaint.color = Color.argb((weight * 70).roundToInt().coerceIn(0, 255), 111, 168, 255)
        canvas.drawCircle(cx, cy, r0 - unit * 0.012f, membranePaint)
        membranePaint.color = Color.argb((weight * 30).roundToInt().coerceIn(0, 255), 255, 150, 214)
        canvas.drawCircle(cx, cy, r0 + unit * 0.02f, membranePaint)

        // 96 light fibres, blue #6FA8FF ↔ pink #FF96D6 around the circumference
        val n = 96
        fibrePaint.strokeWidth = unit * 0.006f
        for (i in 0 until n) {
            val a = i / n.toFloat() * tau + t * 0.18f
            val nz = 0.5f + 0.5f * sin(i * 12.9898f + t * (1.2f + (i % 5) * 0.13f))
            val len = unit * (0.018f + 0.03f * nz + 0.04f * smoothLevel * nz)
            val mix = 0.5f + 0.5f * sin(a * 2f + t * 0.5f)
            val r = (111 + (255 - 111) * mix).roundToInt()
            val g = (168 + (150 - 168) * mix).roundToInt()
            val b = (255 + (214 - 255) * mix).roundToInt()
            val alpha = (weight * (0.16f + 0.4f * nz + 0.35f * smoothLevel) * 255).roundToInt().coerceIn(0, 255)
            fibrePaint.color = Color.argb(alpha, r, g, b)
            val ca = cos(a); val sa = sin(a)
            canvas.drawLine(cx + ca * r0, cy + sa * r0, cx + ca * (r0 + len), cy + sa * (r0 + len), fibrePaint)
        }
        postInvalidateOnAnimation()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) { lastFrame = 0L; invalidate() }
    }
}
