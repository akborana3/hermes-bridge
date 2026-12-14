package ai.hermes.bridge

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import java.util.concurrent.Executors

/** Bot profile: the face, the name, the model, the voice. */
class BotProfileActivity : android.app.Activity() {
    private lateinit var thread: ChatStore.Thread
    private lateinit var face: CharacterFace
    private lateinit var nameField: EditText
    private var shape = "circle"
    private var color = "#FF5A36"
    private val io = Executors.newSingleThreadExecutor()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        J.loadFonts(this)
        val id = intent.getStringExtra("thread") ?: "relay"
        thread = ChatStore.thread(this, id) ?: ChatStore.ensureRelay(this)
        shape = thread.shape; color = thread.color
        val screen = J.Screen(this)
        screen.title("Bot profile", thread.title, { finish() })
        screen.action("check") { save(); finish() }
        val c = screen.scroll(20, 10)

        val hero = FrameLayout(this)
        face = J.avatar(this, 190, color, shape)
        val fw = FrameLayout(this).apply { addView(face, FrameLayout.LayoutParams(dp(170), dp(170), Gravity.CENTER)) }
        hero.addView(fw, FrameLayout.LayoutParams(-1, dp(200)))
        c.addView(hero, LinearLayout.LayoutParams(-1, -2))
        c.addView(TextView(this).apply {
            text = "Tap the face to say hi."; textSize = 12f; setTextColor(J.dim); gravity = Gravity.CENTER
        })
        face.setOnClickListener { face.react("hello"); face.tap() }

        c.addView(J.space(this, 14))
        c.addView(sectionHeader("NAME", "person"))
        nameField = J.input(this, "Bot name", cleanTitle(thread.title))
        c.addView(nameField, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        c.addView(J.space(this, 16))
        c.addView(sectionHeader("SHAPE", "spark"))
        val shapesRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, 0) }
        val glyphs = ArrayList<ShapeGlyphView>()
        J.shapes.forEach { sh ->
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                setPadding(dp(2), dp(8), dp(2), dp(6))
                background = shapeBg(sh == shape)
                isClickable = true
                contentDescription = "Shape $sh"
            }
            val g = ShapeGlyphView(this, sh).apply { picked = sh == shape }
            glyphs.add(g)
            chip.addView(g, LinearLayout.LayoutParams(dp(24), dp(24)))
            chip.addView(TextView(this).apply {
                text = sh.uppercase(); textSize = 8.5f; typeface = J.mono()
                setTextColor(if (sh == shape) J.ink else J.dim)
                gravity = Gravity.CENTER
                setPadding(0, dp(3), 0, 0)
            })
            chip.setOnClickListener {
                shape = sh; face.setShape(sh)
                for (i in 0 until shapesRow.childCount) {
                    val cell = shapesRow.getChildAt(i) as LinearLayout
                    val sel = J.shapes[i] == shape
                    cell.background = shapeBg(sel)
                    (cell.getChildAt(1) as TextView).setTextColor(if (sel) J.ink else J.dim)
                    (cell.getChildAt(0) as ShapeGlyphView).picked = sel
                }
            }
            shapesRow.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(4) })
        }
        c.addView(shapesRow, LinearLayout.LayoutParams(-1, -2))

        c.addView(J.space(this, 16))
        c.addView(sectionHeader("COLOUR", "image"))
        val paletteWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }
        var row: LinearLayout? = null
        J.palette.forEachIndexed { idx, col ->
            if (idx % 5 == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(4), 0, 0) }
                paletteWrap.addView(row, LinearLayout.LayoutParams(-1, -2))
            }
            val v = View(this).apply {
                isClickable = true
                background = swatchDrawable(col)
                contentDescription = "Colour #%06X".format(0xFFFFFF and col)
            }
            v.setOnClickListener {
                color = "#%06X".format(0xFFFFFF and col)
                face.setColor(color)
                for (r in 0 until paletteWrap.childCount) {
                    val rr = paletteWrap.getChildAt(r) as LinearLayout
                    for (i in 0 until rr.childCount) {
                        val x = rr.getChildAt(i) as View
                        val c2 = J.palette[(r * 5) + i]
                        x.background = swatchDrawable(c2)
                    }
                }
            }
            row!!.addView(v, LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(6) })
        }
        c.addView(paletteWrap, LinearLayout.LayoutParams(-1, -2))

        c.addView(J.space(this, 18))
        c.addView(sectionHeader("MODEL", "bolt"))
        c.addView(modelCard(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        c.addView(J.space(this, 18))
        c.addView(sectionHeader("VOICE", "mic"))
        val voiceRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = J.glass(this@BotProfileActivity, 16f)
        }
        val vt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        vt.addView(TextView(this).apply { text = "Speak replies"; textSize = 15f; typeface = J.bold(); setTextColor(J.ink) })
        vt.addView(TextView(this).apply { text = "Voice notes play aloud"; textSize = 12.5f; setTextColor(J.mute) })
        voiceRow.addView(vt, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = Switch(this).apply {
            isChecked = Prefs.speakReplies(this@BotProfileActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setSpeakReplies(this@BotProfileActivity, v) }
        }
        voiceRow.addView(sw)
        c.addView(voiceRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        c.addView(J.space(this, 22))
        c.addView(J.accentButton(this, "Save bot", true) { save(); finish() }, LinearLayout.LayoutParams(-1, dp(50)))
        c.addView(J.space(this, 10))
        c.addView(J.accentButton(this, "Talk screen", false) {
            startActivity(Intent(this, MainActivity::class.java))
        }, LinearLayout.LayoutParams(-1, dp(46)))
        c.addView(J.space(this, 30))
        J.fadeIn(false, hero, nameField)
    }

    private fun swatchDrawable(c: Int): android.graphics.drawable.Drawable {
        val ring = if ("#%06X".format(0xFFFFFF and c) == color) 0xFFF5F5F5.toInt() else J.line
        return J.circle(c, this, 3, ring)
    }

    private fun shapeBg(sel: Boolean) = J.shape(if (sel) 0xFFF5F5F5.toInt() else 0xFF17171B.toInt(), 10f, this, 1, if (sel) J.line2 else J.line)

    /** A thread title that is really the first command must not become the bot name. */
    private fun cleanTitle(t: String): String {
        val v = t.trim()
        return if (v.length > 26 || v.contains(" and ", true) || v.startsWith("Open ", true) || v.startsWith("Hey", true)) "" else v
    }

    private fun sectionHeader(t: String, icon: String): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(J.icon(this, icon, J.mute), LinearLayout.LayoutParams(dp(18), dp(18)))
        row.addView(TextView(this).apply {
            text = t; textSize = 10.5f; typeface = J.mono(); setTextColor(J.mute)
            letterSpacing = 0.14f; setPadding(dp(6), 0, 0, 0)
        })
        return row
    }

    private fun label(t: String, size: Float) = TextView(this).apply {
        text = t; textSize = size; typeface = J.mono(); setTextColor(J.mute); letterSpacing = 0.14f
    }

    private fun modelCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = J.glass(this@BotProfileActivity, 16f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            isClickable = true
        }
        val provider = AiProviders.getActive(this)
        val current = thread.model.ifBlank { AiProviders.getActiveModel(this) }
        card.addView(TextView(this).apply {
            text = current.ifBlank { "No model selected" }; textSize = 15f; typeface = J.bold(); setTextColor(if (current.isBlank()) J.mute else J.ink)
        })
        card.addView(TextView(this).apply {
            text = (provider?.name ?: "Add a provider in Settings") + "  ·  tap to change"
            textSize = 12.5f; setTextColor(J.mute); setPadding(0, dp(3), 0, 0)
        })
        card.setOnClickListener { pickModel() }
        return card
    }

    private fun pickModel() {
        val p = AiProviders.getActive(this)
        if (p == null) { J.toast(this, "Add a provider in Settings first."); return }
        val d = J.dialog(this)
        val c = J.cardOf(d)
        c.addView(J.kicker(this, "Model"))
        c.addView(TextView(this).apply { text = "Choose a model"; textSize = 20f; typeface = J.bold(); setTextColor(J.ink); setPadding(0, dp(6), 0, dp(8)) })
        val loading = TextView(this).apply { text = "Fetching models…"; textSize = 13f; setTextColor(J.mute) }
        c.addView(loading)
        val listWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val sc = ScrollView(this).apply { addView(listWrap) }
        c.addView(sc, LinearLayout.LayoutParams(-1, dp(320)).apply { topMargin = dp(8) })
        val manual = J.input(this, "Or type a model id", thread.model.ifBlank { AiProviders.getActiveModel(this) })
        c.addView(manual, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val save = J.accentButton(this, "Use model", true) {
            val m = manual.text.toString().trim()
            if (m.isNotBlank()) {
                thread = thread.copy(model = m)
                ChatStore.updateThread(this, thread)
                AiProviders.setActiveModel(this, m)
                d.dismiss(); recreate()
            }
        }
        c.addView(save, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(12) })
        d.show()
        io.execute {
            val r = ModelFetcher.fetch(p.baseUrl, p.apiKey)
            runOnUiThread {
                listWrap.removeAllViews()
                loading.text = if (r.error != null) "Could not fetch: ${r.error}" else "${r.models.size} models"
                r.models.take(120).forEach { m ->
                    val t = TextView(this).apply {
                        text = m; textSize = 14f; setTextColor(if (m == AiProviders.getActiveModel(this@BotProfileActivity)) J.ink else J.body)
                        setPadding(dp(10), dp(10), dp(10), dp(10)); isClickable = true
                        background = if (m == AiProviders.getActiveModel(this@BotProfileActivity)) J.shape(0xFF17171B.toInt(), 10f, this@BotProfileActivity) else null
                    }
                    t.setOnClickListener {
                        manual.setText(m)
                        thread = thread.copy(model = m)
                        ChatStore.updateThread(this, thread)
                        AiProviders.setActiveModel(this, m)
                        d.dismiss(); recreate()
                    }
                    listWrap.addView(t, LinearLayout.LayoutParams(-1, -2))
                }
            }
        }
    }

    private fun save() {
        val n = nameField.text.toString().trim().ifBlank { thread.title }
        thread = thread.copy(title = n, shape = shape, color = color)
        ChatStore.updateThread(this, thread)
        if (thread.id == "relay") {
            Prefs.setBotShape(this, shape); Prefs.setBotColor(this, color)
        }
        ChatState.changed(thread.id)
        J.toast(this, "Saved")
    }

    private fun dp(v: Int) = Math.round(v * resources.displayMetrics.density)
}
