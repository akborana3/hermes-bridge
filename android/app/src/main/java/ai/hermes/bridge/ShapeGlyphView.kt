package ai.hermes.bridge

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Tiny silhouette preview for the bot-shape picker (same outline engine as the face). */
class ShapeGlyphView(ctx: Context, private val shape: String) : View(ctx) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 1.2f
    }
    private val path = Path()
    var picked: Boolean = false
        set(v) { field = v; invalidate() }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) * 0.36f
        val pts = CharacterFace.shapeOutline(shape)
        path.reset()
        var i = 0
        while (i + 1 < pts.size) {
            val x = cx + (pts[i] / 100f - 0.5f) * r * 2.4f
            val y = cy + (pts[i + 1] / 100f - 0.5f) * r * 2.4f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            i += 2
        }
        path.close()
        if (picked) {
            fill.color = J.accent
            c.drawPath(path, fill)
            stroke.color = 0x66FFFFFF
            c.drawPath(path, stroke)
        } else {
            stroke.color = J.mute
            c.drawPath(path, stroke)
        }
    }
}
