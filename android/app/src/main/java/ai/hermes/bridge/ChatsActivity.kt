package ai.hermes.bridge

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*

/**
 * Chats: the crew roster. Every thread is a bot with its own face; the relay
 * thread is Hermes itself. Jaunty roster layout from the live site.
 */
class ChatsActivity : android.app.Activity() {
    private lateinit var screen: J.Screen
    private lateinit var list: LinearLayout
    private var query = ""
    private var searchOpen = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        J.loadFonts(this)
        screen = J.Screen(this)
        screen.title("Chats", if (isDirect()) "Direct AI · on this phone" else "Hermes · relay")
        screen.action("search") { searchOpen = !searchOpen; rebuild() }
        screen.action("plus") { newChat() }
        screen.action("more") { menu() }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val sc = ScrollView(this).apply { isFillViewport = true; addView(list, LinearLayout.LayoutParams(-1, -2)) }
        screen.body.addView(sc, LinearLayout.LayoutParams(-1, 0, 1f))
        rebuild()
        J.fadeIn(false, sc)
    }

    private fun isDirect() = AiProviders.getMode(this) == AiProviders.MODE_DIRECT

    override fun onResume() {
        super.onResume()
        ChatState.openThread = null
        // After a crash, put the last stack trace on the clipboard once so it can
        // be pasted straight into chat (Android allows this from a foreground app).
        try { CrashReporter.maybeCopyToClipboard(this) } catch (_: Exception) {}
        rebuild()
    }

    private fun rebuild() {
        list.removeAllViews()
        if (searchOpen) list.addView(searchBar(), LinearLayout.LayoutParams(-1, -2))
        val all = ChatStore.threads(this)
        val threads = if (query.isBlank()) all else all.filter {
            it.title.contains(query, true) || it.lastText.contains(query, true)
        }
        if (threads.isEmpty()) {
            list.addView(emptyState(), LinearLayout.LayoutParams(-1, -2))
            return
        }
        threads.forEach { list.addView(row(it), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(1); bottomMargin = dp(7) }) }
        list.addView(J.space(this, 18))
    }

    private fun searchBar(): View {
        val wrap = LinearLayout(this).apply {
            setPadding(dp(14), dp(2), dp(14), dp(8))
        }
        val e = EditText(this).apply {
            hint = "Search chats"
            setText(query)
            setTextColor(J.ink); setHintTextColor(J.dim); textSize = 15f
            typeface = J.sans(); setSingleLine(true)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = J.shape(0xFF121214.toInt(), 999f, this@ChatsActivity, 1, J.line2)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b2: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b2: Int, c: Int) {
                    query = s?.toString() ?: ""; rebuild()
                }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
            requestFocus()
        }
        wrap.addView(e, LinearLayout.LayoutParams(-1, -2))
        return wrap
    }

    private fun row(t: ChatStore.Thread): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(12), dp(12))
            background = J.shape(0x0AFFFFFF, 20f, this@ChatsActivity, 1, J.line)
            isClickable = true; isFocusable = true
            foreground = ripple()
        }
        val av = FrameLayout(this)
        val face = J.avatar(this, 46, t.color, t.shape)
        av.addView(face, FrameLayout.LayoutParams(dp(46), dp(46)))
        if (t.kind == ChatStore.KIND_RELAY) J.addPresence(av, this, 46)
        row.addView(av, LinearLayout.LayoutParams(dp(46), dp(46)))

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        val name = TextView(this).apply {
            text = t.title; textSize = 16.5f; typeface = J.bold(); setTextColor(J.ink)
            includeFontPadding = false; setSingleLine(true); ellipsize = TextUtils.TruncateAt.END
        }
        body.addView(name)
        val preview = TextView(this).apply {
            val p = if (t.lastText.isBlank()) (if (t.kind == ChatStore.KIND_RELAY) "Your agent on the relay" else "Say hello to start") else t.lastText
            text = p; textSize = 13.5f; typeface = J.sans(); setTextColor(J.mute)
            includeFontPadding = false; setSingleLine(true); ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(3), 0, 0)
        }
        body.addView(preview)
        row.addView(body, LinearLayout.LayoutParams(0, -2, 1f))

        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        right.addView(TextView(this).apply {
            text = J.relative(t.updated); textSize = 11.5f; setTextColor(J.dim); includeFontPadding = false
        })
        if (t.unread > 0) {
            val badge = TextView(this).apply {
                text = if (t.unread > 99) "99+" else t.unread.toString()
                textSize = 11.5f; typeface = J.bold(); setTextColor(0xFF050506.toInt())
                gravity = Gravity.CENTER
                setPadding(dp(7), dp(2), dp(7), dp(2))
                background = J.shape(0xFFF5F5F5.toInt(), 999f, this@ChatsActivity)
            }
            right.addView(badge, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(5) })
        }
        row.addView(right, LinearLayout.LayoutParams(-2, -2))
        row.setOnClickListener {
            ChatStore.markRead(this, t.id)
            startActivity(Intent(this, ComposeChatActivity::class.java).putExtra("thread", t.id))
            @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }
        row.setOnLongClickListener { threadMenu(t); true }
        return row
    }

    private fun emptyState(): View {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(60), dp(24), dp(24))
        }
        val face = J.avatar(this, 92, Prefs.botColor(this), Prefs.botShape(this), CharacterFace.State.IDLE)
        c.addView(face, LinearLayout.LayoutParams(dp(92), dp(92)))
        c.addView(TextView(this).apply {
            text = "Meet your crew."; textSize = 24f; typeface = J.bold(); setTextColor(J.ink)
            gravity = Gravity.CENTER; setPadding(0, dp(18), 0, 0); includeFontPadding = false
        })
        c.addView(TextView(this).apply {
            text = "New chat kholo, naam do, aur us bot se baat karo. Relay thread hamesha available hai."
            textSize = 14f; setTextColor(J.mute); gravity = Gravity.CENTER
            setPadding(dp(8), dp(8), dp(8), 0); setLineSpacing(0f, 1.3f)
        })
        c.addView(J.accentButton(this, "New chat") { newChat() }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(18) })
        return c
    }

    private fun newChat() {
        val d = J.dialog(this)
        val card = J.cardOf(d)
        card.addView(J.kicker(this, "New conversation"))
        card.addView(TextView(this).apply {
            text = "Pick a bot"; textSize = 22f; typeface = J.bold(); setTextColor(J.ink)
            setPadding(0, dp(6), 0, dp(10)); includeFontPadding = false
        })
        // relay row
        val relayRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8)); isClickable = true
            foreground = ripple()
        }
        val relayFace = J.avatar(this, 40, Prefs.botColor(this), Prefs.botShape(this))
        relayRow.addView(relayFace, LinearLayout.LayoutParams(dp(40), dp(40)))
        val rc = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        rc.addView(TextView(this).apply { text = "Hermes (relay)"; textSize = 15f; typeface = J.bold(); setTextColor(J.ink) })
        rc.addView(TextView(this).apply { text = "Agent on your machine"; textSize = 12.5f; setTextColor(J.mute) })
        relayRow.addView(rc)
        card.addView(relayRow, LinearLayout.LayoutParams(-1, -2))

        card.addView(TextView(this).apply {
            text = "Create a bot"; textSize = 12f; typeface = J.mono(); setTextColor(J.mute)
            setPadding(0, dp(16), 0, dp(8)); letterSpacing = 0.12f
        })
        val name = J.input(this, "Bot name")
        card.addView(name, LinearLayout.LayoutParams(-1, -2))
        // quick shape + colour
        val shapeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        var shape = "circle"
        var color = J.palette[0]
        J.shapes.forEach { s ->
            val b = TextView(this).apply {
                text = s.take(2).uppercase(); textSize = 10f; gravity = Gravity.CENTER
                setTextColor(J.mute); setPadding(0, dp(6), 0, dp(6))
                background = J.shape(0xFF17171B.toInt(), 10f, this@ChatsActivity, 1, if (s == shape) J.line2 else J.line)
                isClickable = true
            }
            b.setOnClickListener { shape = s; shapeRow.children().forEach { it.background = J.shape(0xFF17171B.toInt(), 10f, this, 1, J.line) }; b.background = J.shape(0xFFF5F5F5.toInt(), 10f, this, 1, J.line2); b.setTextColor(0xFF050506.toInt()) }
            shapeRow.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(4) })
        }
        card.addView(shapeRow, LinearLayout.LayoutParams(-1, -2))
        val colorRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        J.palette.forEach { c ->
            val v = View(this).apply {
                background = J.circle(c, this@ChatsActivity, 2, if (c == color) 0xFFF5F5F5.toInt() else J.line)
                isClickable = true
            }
            v.setOnClickListener {
                color = c
                colorRow.children().forEachIndexed { i, x -> x.background = J.circle(J.palette[i], this, 2, if (J.palette[i] == color) 0xFFF5F5F5.toInt() else J.line) }
            }
            colorRow.addView(v, LinearLayout.LayoutParams(0, dp(18), 1f).apply { marginEnd = dp(3); height = dp(18) })
        }
        val scroll = HorizontalScrollView(this).apply { addView(colorRow, LinearLayout.LayoutParams(-2, -2)) }
        card.addView(scroll, LinearLayout.LayoutParams(-1, -2))

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(18), 0, 0) }
        actions.addView(J.accentButton(this, "Cancel", false) { d.dismiss() }, LinearLayout.LayoutParams(0, dp(46), 1f))
        val create = J.accentButton(this, "Create", true) {
            val n = name.text.toString().trim().ifBlank { "Bot" }
            val t = ChatStore.createThread(this, n, shape, "#%06X".format(0xFFFFFF and color))
            d.dismiss()
            startActivity(Intent(this, ComposeChatActivity::class.java).putExtra("thread", t.id))
            @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }
        actions.addView(create, LinearLayout.LayoutParams(0, dp(46), 1.4f).apply { marginStart = dp(10) })
        card.addView(actions, LinearLayout.LayoutParams(-1, -2))

        relayRow.setOnClickListener {
            d.dismiss()
            startActivity(Intent(this, ChatActivity::class.java).putExtra("thread", "relay"))
        }
        d.show()
    }

    private fun threadMenu(t: ChatStore.Thread) {
        val items = if (t.id == "relay") arrayOf("Open", "Open classic chat", "Clear chat", "Bot profile") else arrayOf("Open", "Open classic chat", "Rename", "Delete chat", "Bot profile")
        android.app.AlertDialog.Builder(this)
            .setTitle(t.title)
            .setItems(items) { _, i ->
                when (items[i]) {
                    "Open" -> startActivity(Intent(this, ComposeChatActivity::class.java).putExtra("thread", t.id))
                    "Open classic chat" -> startActivity(Intent(this, ChatActivity::class.java).putExtra("thread", t.id))
                    "Clear chat" -> { ChatStore.clear(this, t.id); rebuild() }
                    "Delete chat" -> confirmDelete(t)
                    "Bot profile" -> startActivity(Intent(this, BotProfileActivity::class.java).putExtra("thread", t.id))
                    "Rename" -> rename(t)
                }
            }.show()
    }

    private fun confirmDelete(t: ChatStore.Thread) {
        val d = J.dialog(this)
        val c = J.cardOf(d)
        c.addView(J.kicker(this, "Delete"))
        c.addView(TextView(this).apply {
            text = "Delete “${t.title}”?"; textSize = 19f; typeface = J.bold(); setTextColor(J.ink)
            setPadding(0, dp(6), 0, dp(4))
        })
        c.addView(TextView(this).apply {
            text = "Saare messages permanently hat jayenge. Ye undo nahi hoga."
            textSize = 13f; setTextColor(J.mute); setLineSpacing(0f, 1.35f)
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(14), 0, 0) }
        row.addView(J.accentButton(this, "Cancel", false) { d.dismiss() }, LinearLayout.LayoutParams(0, dp(44), 1f))
        row.addView(J.accentButton(this, "Delete", true) {
            d.dismiss(); ChatStore.delete(this, t.id); rebuild()
        }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(8) })
        c.addView(row)
        d.show()
    }

    private fun rename(t: ChatStore.Thread) {
        val e = J.input(this, "Name", t.title)
        android.app.AlertDialog.Builder(this)
            .setTitle("Rename")
            .setView(e)
            .setPositiveButton("Save") { _, _ ->
                ChatStore.rename(this, t.id, e.text.toString().trim().ifBlank { t.title }); rebuild()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun menu() {
        val items = arrayOf("New home (beta)", "Settings", "Voice screen", "Mark all read", "About")
        android.app.AlertDialog.Builder(this)
            .setItems(items) { _, i ->
                when (i) {
                    0 -> startActivity(Intent(this, ComposeHomeActivity::class.java))
                    1 -> startActivity(Intent(this, SettingsActivity::class.java))
                    2 -> startActivity(Intent(this, MainActivity::class.java))
                    3 -> { ChatStore.threads(this).forEach { ChatStore.markRead(this, it.id) }; rebuild() }
                    4 -> about()
                }
            }.show()
    }

    private fun about() {
        val d = J.dialog(this)
        val c = J.cardOf(d)
        c.addView(J.kicker(this, "Jaunty"))
        c.addView(TextView(this).apply {
            text = "Your crew, in your pocket."
            textSize = 22f; typeface = J.bold(); setTextColor(J.ink); setPadding(0, dp(6), 0, dp(10))
        })
        c.addView(TextView(this).apply {
            text = "Hermes Bridge — a Jaunty-style client. Chats, bots with faces, streaming replies, tool steps and approvals. Relay mode talks to your Hermes agent; Direct AI runs the agent loop on this phone."
            textSize = 14f; setTextColor(J.body); setLineSpacing(0f, 1.35f)
        })
        c.addView(J.accentButton(this, "Done") { d.dismiss() }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(16) })
        d.show()
    }

    private fun ripple(): android.graphics.drawable.Drawable {
        val tv = android.util.TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
        return getDrawable(tv.resourceId) ?: android.graphics.drawable.ColorDrawable(0)
    }

    private fun ViewGroup.children(): List<View> = (0 until childCount).map { getChildAt(it) }
}
