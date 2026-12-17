package ai.hermes.bridge

import ai.hermes.bridge.ui.theme.HermesColor as JellyColors
import androidx.compose.ui.graphics.toArgb
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.*
import android.view.animation.PathInterpolator

/**
 * Jaunty design system, ported from jaunty.sunnydx.dev's app screens
 * (.chat-head / .chat-body / .composer / .approval in site.css) and the
 * native Jaunty component idioms. Pure-code Views, no XML layouts.
 */
object J {
    val bg get()=JellyColors.bg.toArgb()
    val bg2 get()=JellyColors.bg2.toArgb()
    val panel get()=JellyColors.surface.toArgb()
    val panel2 get()=JellyColors.surfaceContainer.toArgb()
    val raised get()=JellyColors.raised.toArgb()
    val stepBg get()=JellyColors.stepBg.toArgb()
    val bubble get()=JellyColors.bubble.toArgb()
    val ink get()=JellyColors.ink.toArgb()
    val body get()=JellyColors.body.toArgb()
    val mute get()=JellyColors.mute.toArgb()
    val dim get()=JellyColors.dim.toArgb()
    val line get()=JellyColors.line.toArgb()
    val line2 get()=JellyColors.line2.toArgb()
    val chip get()=JellyColors.chip.toArgb()
    val accent get()=JellyColors.accent.toArgb()
    val accent2 get()=JellyColors.accent2.toArgb()
    val warm get()=JellyColors.warm.toArgb()
    val lime get()=JellyColors.lime.toArgb()
    val done get()=JellyColors.success.toArgb()
    val needs get()=JellyColors.needs.toArgb()
    val working get()=JellyColors.running.toArgb()
    val thinking get()=JellyColors.thinking.toArgb()
    val error get()=JellyColors.error.toArgb()
    val presence get()=JellyColors.presence.toArgb()

    /** 15 colours from the maker section of the site. */
    val palette = intArrayOf(
        0xFFFF5A36.toInt(), 0xFFFF9F1C.toInt(), 0xFFFFD60A.toInt(), 0xFFD7F781.toInt(),
        0xFF5BE04A.toInt(), 0xFF2FBF63.toInt(), 0xFF32D8C4.toInt(), 0xFF2EA8FF.toInt(),
        0xFF2F7BFF.toInt(), 0xFF6FA8FF.toInt(), 0xFF9B7BFF.toInt(), 0xFFD96BFF.toInt(),
        0xFFFF6FB5.toInt(), 0xFFF4F4F6.toInt(), 0xFF8A8A93.toInt()
    )

    // Engine names (CharacterFace.FACE_CENTERS): every one of these morphs.
    val shapes = arrayOf("circle", "square", "drop", "heart", "diamond", "bubble", "shield", "flower")

    private var inter: Typeface? = null
    private var interMed: Typeface? = null
    private var mono: Typeface? = null

    fun loadFonts(ctx: Context) {
        if (inter != null) return
        inter = try {
            Typeface.createFromAsset(ctx.assets, "fonts/inter.woff2")
        } catch (e: Exception) { Typeface.create("sans-serif", Typeface.NORMAL) }
        interMed = try {
            Typeface.createFromAsset(ctx.assets, "fonts/inter.woff2")
        } catch (e: Exception) { Typeface.create("sans-serif-medium", Typeface.NORMAL) }
        mono = try {
            Typeface.createFromAsset(ctx.assets, "fonts/jetbrains-mono.woff2")
        } catch (e: Exception) { Typeface.MONOSPACE }
    }

    fun sans(): Typeface = inter ?: Typeface.create("sans-serif", Typeface.NORMAL)
    fun medium(): Typeface = interMed ?: Typeface.create("sans-serif-medium", Typeface.NORMAL)
    fun bold(): Typeface = Typeface.create(sans(), Typeface.BOLD)
    fun mono(): Typeface = mono ?: Typeface.MONOSPACE

    fun Context.dpi(v: Number): Int = Math.round(v.toFloat() * resources.displayMetrics.density)
    fun Context.dpf(v: Number): Float = v.toFloat() * resources.displayMetrics.density

    fun shape(color: Int, radiusDp: Float, ctx: Context, stroke: Int = 0, strokeColor: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = ctx.dpf(radiusDp)
            setColor(color)
            if (stroke > 0) setStroke(ctx.dpi(stroke), strokeColor)
        }

    fun circle(color: Int, ctx: Context, stroke: Int = 0, strokeColor: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            if (stroke > 0) setStroke(ctx.dpi(stroke), strokeColor)
        }

    /** Iris gradient used for primary actions and the aura. */
    fun gradient(w: Int, h: Int, a: Int = accent, b: Int = accent2, angle: Float = 0f): android.graphics.drawable.Drawable {
        val g = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(a, b))
        g.shape = android.graphics.drawable.GradientDrawable.RECTANGLE
        g.cornerRadius = h / 2f
        g.gradientType = android.graphics.drawable.GradientDrawable.LINEAR_GRADIENT
        return g
    }

    /** Chat bubble with per-corner radii (speaker side gets the small corner). */
    fun bubble(ctx: Context, color: Int, left: Boolean, stroke: Int = 0, strokeColor: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = if (left)
                floatArrayOf(ctx.dpf(6f), ctx.dpf(6f), ctx.dpf(20f), ctx.dpf(20f), ctx.dpf(20f), ctx.dpf(20f), ctx.dpf(20f), ctx.dpf(20f))
            else
                floatArrayOf(ctx.dpf(20f), ctx.dpf(20f), ctx.dpf(6f), ctx.dpf(6f), ctx.dpf(20f), ctx.dpf(20f), ctx.dpf(20f), ctx.dpf(20f))
            setColor(color)
            if (stroke > 0) setStroke(ctx.dpi(stroke), strokeColor)
        }

    /** Frosted panel: translucent fill + hairline top highlight + soft inner glow. */
    fun glass(ctx: Context, radiusDp: Float = 22f, fill: Int = 0xB30E1117.toInt()): android.graphics.drawable.Drawable {
        val fillD = shape(fill, radiusDp, ctx, 1, 0x1FFFFFFF)
        return fillD
    }

    /** Rounded surface + ripple feedback (site buttons use :active scale, we approximate). */
    fun surface(ctx: Context, v: View, color: Int, radiusDp: Float, tap: Boolean = false) {
        val d = shape(color, radiusDp, ctx)
        v.background = if (tap) RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), d, null) else d
    }

    fun accentButton(ctx: Context, text: String, primary: Boolean = true, onClick: () -> Unit): TextView {
        val t = TextView(ctx).apply {
            this.text = text
            textSize = 15f
            typeface = J.bold()
            gravity = Gravity.CENTER
            setTextColor(if (primary) 0xFF0B0C10.toInt() else ink)
            setPadding(ctx.dpi(16), ctx.dpi(9), ctx.dpi(16), ctx.dpi(9))
            minHeight = ctx.dpi(48)
            isClickable = true
            isFocusable = true
        }
        if (primary) t.background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(accent, accent2)).apply { cornerRadius = ctx.dpf(999f) }
        else surface(ctx, t, 0x1AFFFFFF, 999f, true)
        t.setOnClickListener { onClick() }
        return t
    }

    fun label(ctx: Context, text: String, size: Float = 13f, color: Int = mute): TextView =
        TextView(ctx).apply {
            this.text = text; textSize = size; setTextColor(color)
            typeface = J.sans(); includeFontPadding = false
        }

    fun heading(ctx: Context, text: String, size: Float = 24f, color: Int = ink): TextView =
        TextView(ctx).apply {
            this.text = text; textSize = size; setTextColor(color)
            typeface = J.bold(); includeFontPadding = false
            setLetterSpacing(-0.01f)
        }

    fun kicker(ctx: Context, text: String): TextView =
        TextView(ctx).apply {
            this.text = text.uppercase()
            textSize = 10.5f
            typeface = J.mono()
            setLetterSpacing(0.18f)
            setTextColor(mute)
            includeFontPadding = false
        }

    fun divider(ctx: Context): View = View(ctx).apply { setBackgroundColor(line) }

    fun space(ctx: Context, h: Int): View = View(ctx).apply { minimumHeight = ctx.dpi(h) }

    // Motion tokens (motion-design ladder): small 140ms, medium 240ms, large 320ms.
    const val T_SMALL = 140L
    const val T_MED = 240L
    const val T_LARGE = 320L
    val EASE_OUT = PathInterpolator(0.16f, 1f, 0.3f, 1f)
    val EASE_IN_OUT = PathInterpolator(0.65f, 0f, 0.35f, 1f)

    fun fadeIn(stagger: Boolean = true, vararg views: View) {
        views.forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationY = v.resources.displayMetrics.density * 6f
            v.animate().alpha(1f).translationY(0f)
                .setStartDelay(if (stagger) i * 24L else 0L)
                .setDuration(T_MED)
                .setInterpolator(PathInterpolator(0.16f, 1f, 0.3f, 1f))
                .start()
        }
    }

    /** Full-screen scaffold: black bg, header bar with optional back, then content. */
    class Screen(val activity: Activity) {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            fitsSystemWindows = true
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(activity.dpi(8), activity.dpi(6), activity.dpi(8), activity.dpi(6))
        }
        val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        var subtitle: TextView? = null
        var titleView: TextView? = null

        init {
            activity.setContentView(root)
            if (Build.VERSION.SDK_INT >= 21) {
                activity.window.statusBarColor = bg
                activity.window.navigationBarColor = bg
            }
            @Suppress("DEPRECATION")
            activity.window.decorView.systemUiVisibility = 0
            root.addView(header, LinearLayout.LayoutParams(-1, activity.dpi(62)))
            root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        }

        fun title(t: String, sub: String = "", back: (() -> Unit)? = null) {
            header.removeAllViews()
            if (back != null) header.addView(icon(activity, "back") { back() }, LinearLayout.LayoutParams(activity.dpi(44), activity.dpi(44)))
            val col = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            titleView = TextView(activity).apply {
                text = t
                textSize = if (back == null) 26f else 19f
                typeface = J.bold()
                setTextColor(ink)
                includeFontPadding = false
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setLetterSpacing(-0.02f)
            }
            col.addView(titleView)
            subtitle = TextView(activity).apply {
                text = sub
                textSize = 12f
                typeface = J.sans()
                setTextColor(mute)
                includeFontPadding = false
                maxLines = 1
                visibility = if (sub.isBlank()) View.GONE else View.VISIBLE
            }
            col.addView(subtitle)
            header.addView(col, LinearLayout.LayoutParams(0, -2, 1f).apply {
                leftMargin = activity.dpi(if (back == null) 12 else 4)
            })
        }

        fun action(name: String, fn: () -> Unit) {
            header.addView(icon(activity, name, onClick = fn), LinearLayout.LayoutParams(activity.dpi(44), activity.dpi(44)))
        }

        fun scroll(padX: Int = 18, padY: Int = 14): LinearLayout {
            val sc = ScrollView(activity).apply {
                isFillViewport = true
                clipToPadding = false
                background = null
            }
            val col = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(activity.dpi(padX), activity.dpi(padY), activity.dpi(padX), activity.dpi(padY))
            }
            sc.addView(col, LinearLayout.LayoutParams(-1, -2))
            body.addView(sc, LinearLayout.LayoutParams(-1, 0, 1f))
            return col
        }
    }

    /** Custom-drawn 24pt stroke glyphs, matching the site's icon set. */
    fun icon(ctx: Context, name: String, tint: Int = ink, onClick: (() -> Unit)? = null): View {
        val v = Glyph(ctx, name, tint)
        val lp = LinearLayout.LayoutParams(ctx.dpi(44), ctx.dpi(44))
        v.layoutParams = lp
        if (onClick != null) {
            v.isClickable = true
            v.isFocusable = true
            v.foreground = ripple(ctx)
            v.setOnClickListener { onClick() }
            v.contentDescription = name
        }
        return v
    }

    private fun ripple(ctx: Context): android.graphics.drawable.Drawable {
        val tv = TypedValue()
        ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
        return ctx.getDrawable(tv.resourceId) ?: GradientDrawable()
    }

    class Glyph(ctx: Context, val name: String, val tint: Int = ink) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: Canvas) {
            super.onDraw(c)
            val scale = width / 24f * (if (width > 0) 1f else 0f)
            c.save()
            c.translate((width - 24 * scale) / 2f, (height - 24 * scale) / 2f)
            c.scale(scale, scale)
            p.style = Paint.Style.STROKE
            p.color = tint
            p.strokeWidth = 1.8f
            p.strokeCap = Paint.Cap.ROUND
            p.strokeJoin = Paint.Join.ROUND
            fun line(vararg xy: Float) {
                val path = Path()
                path.moveTo(xy[0], xy[1])
                var i = 2
                while (i < xy.size) { path.lineTo(xy[i], xy[i + 1]); i += 2 }
                c.drawPath(path, p)
            }
            when (name) {
                "back" -> line(14f, 4f, 6f, 12f, 14f, 20f)
                "close" -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
                "search" -> { c.drawCircle(10f, 10f, 6.4f, p); line(15f, 15f, 21f, 21f) }
                "plus", "attach" -> { line(12f, 4f, 12f, 20f); line(4f, 12f, 20f, 12f) }
                "send" -> { p.color = tint; line(12f, 19f, 12f, 5f); line(5f, 12f, 12f, 5f, 19f, 12f) }
                "mic" -> {
                    c.drawRoundRect(9f, 2f, 15f, 14f, 3f, 3f, p)
                    line(5f, 10f, 5f, 12f)
                    c.drawArc(RectF(5f, 5f, 19f, 19f), 0f, 180f, false, p)
                    line(12f, 19f, 12f, 22f)
                }
                "monitor" -> {
                    c.drawRoundRect(2f, 3f, 22f, 17f, 2f, 2f, p)
                    line(8f, 21f, 16f, 21f); line(12f, 17f, 12f, 21f)
                }
                "more" -> { p.style = Paint.Style.FILL; for (i in 0..2) c.drawCircle(12f, 5f + i * 7, 1.7f, p) }
                "check" -> line(4f, 12.5f, 9f, 18f, 20f, 6f)
                "copy" -> {
                    c.drawRoundRect(8f, 8f, 20f, 20f, 2f, 2f, p)
                    line(16f, 8f, 16f, 4f, 4f, 4f, 4f, 16f, 8f, 16f)
                }
                "trash" -> {
                    line(4f, 7f, 20f, 7f); line(9f, 7f, 9f, 4f, 15f, 4f, 15f, 7f)
                    line(6f, 7f, 7f, 21f, 17f, 21f, 18f, 7f); line(10f, 11f, 10f, 17f); line(14f, 11f, 14f, 17f)
                }
                "settings" -> {
                    c.drawCircle(12f, 12f, 3.4f, p)
                    c.drawCircle(12f, 12f, 8.2f, p)
                }
                "spark" -> {
                    line(12f, 3f, 12f, 21f); line(3f, 12f, 21f, 12f)
                    line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f)
                }
                "bolt" -> line(13f, 2f, 6f, 14f, 11f, 14f, 10f, 22f, 18f, 10f, 13f, 10f, 13f, 2f)
                "pin" -> { line(12f, 3f, 12f, 15f); line(8f, 7f, 12f, 3f, 16f, 7f); line(6f, 21f, 18f, 21f) }
                "image" -> { c.drawRoundRect(3f, 4f, 21f, 20f, 2f, 2f, p); line(3f, 16f, 9f, 11f, 15f, 17f); c.drawCircle(16f, 9f, 1.4f, p) }
                "person" -> { c.drawCircle(12f, 8f, 4f, p); c.drawArc(RectF(4f, 12f, 20f, 26f), 180f, 180f, false, p) }
                "sliders" -> {
                    line(4f, 7f, 20f, 7f); line(4f, 12f, 20f, 12f); line(4f, 17f, 20f, 17f)
                    p.style = Paint.Style.FILL
                    c.drawCircle(9f, 7f, 2.2f, p); c.drawCircle(15f, 12f, 2.2f, p); c.drawCircle(8f, 17f, 2.2f, p)
                    p.style = Paint.Style.STROKE
                }
                "info" -> { c.drawCircle(12f, 12f, 8.5f, p); line(12f, 11f, 12f, 17f); p.style = Paint.Style.FILL; c.drawCircle(12f, 7.6f, 1.1f, p); p.style = Paint.Style.STROKE }
                else -> { p.style = Paint.Style.FILL; for (i in 0..2) c.drawCircle(12f, 5f + i * 7, 1.7f, p) }
            }
            c.restore()
        }
    }

    /** Avatar: the bot's procedural character face, in a clipped circle or tile. */
    fun avatar(ctx: Context, sizeDp: Int, colorHex: String, shape: String, state: CharacterFace.State = CharacterFace.State.IDLE): CharacterFace =
        CharacterFace(ctx).apply {
            setColor(colorHex)
            setShape(shape)
            setState(state)
            tapsForwarded = false
        }.also { it.setTag("avatar") }

    /** Presence dot overlay for avatars. */
    fun addPresence(parent: ViewGroup, ctx: Context, sizeDp: Int, dotDp: Int = 9) {
        val dot = View(ctx)
        dot.background = circle(presence, ctx, 2, bg)
        parent.addView(dot, FrameLayout.LayoutParams(ctx.dpi(dotDp), ctx.dpi(dotDp), Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = -ctx.dpi(1); bottomMargin = -ctx.dpi(1)
        })
        dot.tag = "presence"
    }

    /** Full-screen dark dialog, styled like the approval card. */
    fun dialog(ctx: Context, widthDp: Int = 340): Dialog {
        val d = Dialog(ctx, android.R.style.Theme_Translucent_NoTitleBar)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val dim = FrameLayout(ctx).apply { setBackgroundColor(0xCC000000.toInt()); isClickable = true }
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dpi(20), ctx.dpi(20), ctx.dpi(20), ctx.dpi(18))
            background = GradientDrawable().apply {
                cornerRadius = ctx.dpf(24f)
                setColor(0xFF141821.toInt())
                setStroke(ctx.dpi(1), line2)
            }
        }
        dim.addView(card, FrameLayout.LayoutParams(ctx.dpi(widthDp), -2, Gravity.CENTER).apply {
            marginStart = ctx.dpi(16); marginEnd = ctx.dpi(16)
        })
        dim.setOnClickListener { d.dismiss() }
        card.setOnClickListener { }
        card.tag = "card"
        d.setContentView(dim)
        d.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0x00000000))
        d.setOnShowListener {
            card.alpha = 0f
            card.translationY = ctx.dpf(12f)
            card.animate().alpha(1f).translationY(0f).setDuration(200)
                .setInterpolator(PathInterpolator(0.16f, 1f, 0.3f, 1f)).start()
        }
        return d
    }

    /** The card container inside a [dialog]. */
    fun cardOf(d: Dialog): LinearLayout = (d.window!!.decorView as ViewGroup).findViewWithTag("card")
        ?: LinearLayout(d.context).apply { orientation = LinearLayout.VERTICAL }

    /** A labelled input row used across settings/dialogs. */
    fun input(ctx: Context, hint: String, value: String = "", multi: Boolean = false): EditText =
        EditText(ctx).apply {
            setText(value)
            this.hint = hint
            setTextColor(ink)
            setHintTextColor(dim)
            textSize = 16f
            typeface = J.sans()
            setSingleLine(!multi)
            if (multi) minLines = 3
            setPadding(ctx.dpi(14), ctx.dpi(12), ctx.dpi(14), ctx.dpi(12))
            background = shape(panel2, 14f, ctx, 1, line2)
            setTextIsSelectable(true)
        }

    fun toast(ctx: Context, text: String) = Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()

    fun relative(ts: Long): String {
        val d = System.currentTimeMillis() - ts
        return when {
            d < 60_000 -> "now"
            d < 3_600_000 -> "${d / 60_000}m"
            d < 86_400_000 -> "${d / 3_600_000}h"
            d < 7 * 86_400_000L -> "${d / 86_400_000}d"
            else -> java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date(ts))
        }
    }

    /** Small h-scroll segmented control (mode switch, filters). */
    fun segment(ctx: Context, labels: Array<String>, selected: Int, onPick: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = shape(0xFF0F0F11.toInt(), 999f, ctx, 1, line)
            setPadding(ctx.dpi(3), ctx.dpi(3), ctx.dpi(3), ctx.dpi(3))
        }
        labels.forEachIndexed { i, l ->
            val t = TextView(ctx).apply {
                text = l
                textSize = 13f
                typeface = if (i == selected) J.bold() else J.sans()
                gravity = Gravity.CENTER
                setTextColor(if (i == selected) 0xFF0B0C10.toInt() else mute)
                setPadding(ctx.dpi(12), ctx.dpi(7), ctx.dpi(12), ctx.dpi(7))
                isClickable = true
                if (i == selected) background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(accent, accent2)).apply { cornerRadius = ctx.dpf(999f) }
            }
            t.setOnClickListener { onPick(i) }
            row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        }
        return row
    }
}
