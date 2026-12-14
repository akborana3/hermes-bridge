package ai.hermes.bridge.ui.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Ported 1:1 from `CharacterFace.shapeOutline` / `radiusFor` (which itself is a
 * native port of avatar-shapes.js). Same math, same 48-sample outline, same
 * Catmull-Rom smoothing — just framework-free (no android.graphics.Path) so it
 * can feed a Compose Path directly. Used by the bot-shape chip row and the
 * colour-swatch preview; NOT a replacement for the animated CharacterFace/
 * AuraOrbView rig (spring physics, blink, gaze, badge states) — that engine is
 * out of scope for a UI-only handoff and should stay wrapped via AndroidView
 * if the full animation is still wanted for the hero. See HeroFace.kt.
 */
object ShapeOutline {
    const val SAMPLES = 48
    private const val TAU = (Math.PI * 2).toFloat()

    val NAMES = listOf("circle", "square", "drop", "heart", "diamond", "bubble", "shield", "flower")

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
            if (distance > 0 && along in 0f..1f) radius = min(radius, distance)
        }
        return if (radius.isFinite()) radius else 40f
    }

    private fun radiusFor(shape: String, angle: Float): Float {
        val dx = cos(angle); val dy = sin(angle)
        return when (shape) {
            "circle" -> 43f
            "bubble" -> 42f * (1 + 0.075f * sin(3 * angle + 0.8f) + 0.035f * cos(5 * angle - 0.4f))
            "square" -> {
                val px = abs(dx).toDouble().pow(4.5) + abs(dy).toDouble().pow(4.5)
                41f / px.pow(1.0 / 4.5).toFloat()
            }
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
            "drop" -> {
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
            else -> 43f
        }
    }

    private fun makeOutline(shape: String): FloatArray {
        var points = Array(SAMPLES) { i ->
            val angle = i.toFloat() / SAMPLES * TAU - (Math.PI / 2).toFloat()
            val r = radiusFor(shape, angle)
            floatArrayOf(50f + cos(angle) * r, 50f + sin(angle) * r)
        }
        val passes = if (shape == "hex") 2 else if (shape == "drop") 1 else 0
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

    /** Raw 0..100 outline points (x0,y0,x1,y1,...), same contract as the old `shapeOutline()`. */
    fun outline(shape: String): FloatArray = makeOutline(if (shape in NAMES) shape else "circle")

    /** Closed cubic Catmull-Rom Compose Path, centered at (cx,cy), scaled from the 0..100 outline space. */
    fun path(shape: String, cx: Float, cy: Float, scale: Float): Path {
        val points = outline(shape)
        val count = points.size / 2
        val out = Path()
        fun pt(i: Int) = Offset(cx + (points[i * 2] - 50f) * scale, cy + (points[i * 2 + 1] - 50f) * scale)
        out.moveTo(pt(0).x, pt(0).y)
        for (i in 0 until count) {
            val prev = (i + count - 1) % count
            val next = (i + 1) % count
            val after = (i + 2) % count
            val x1 = points[i * 2] + (points[next * 2] - points[prev * 2]) / 6f
            val y1 = points[i * 2 + 1] + (points[next * 2 + 1] - points[prev * 2 + 1]) / 6f
            val x2 = points[next * 2] - (points[after * 2] - points[i * 2]) / 6f
            val y2 = points[next * 2 + 1] - (points[after * 2 + 1] - points[i * 2 + 1]) / 6f
            out.cubicTo(
                cx + (x1 - 50f) * scale, cy + (y1 - 50f) * scale,
                cx + (x2 - 50f) * scale, cy + (y2 - 50f) * scale,
                cx + (points[next * 2] - 50f) * scale, cy + (points[next * 2 + 1] - 50f) * scale,
            )
        }
        out.close()
        return out
    }
}
