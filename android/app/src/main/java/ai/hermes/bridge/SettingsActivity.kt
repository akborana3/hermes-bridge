package ai.hermes.bridge

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.*
import java.util.concurrent.Executors

/** Settings, Jaunty style: connection, AI providers and auth, voice, permissions. */
class SettingsActivity : android.app.Activity() {
    private lateinit var screen: J.Screen
    private lateinit var statusPill: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var visible = false

    private val refresh = object : Runnable {
        override fun run() {
            statusPill.text = Prefs.pairing(this@SettingsActivity)
            if (visible) handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        BridgeContextHolder.init(this)
        J.loadFonts(this)
        screen = J.Screen(this)
        screen.title("Settings", "Connection, AI, voice", { finish() })
        val c = screen.scroll(16, 12)

        statusPill = TextView(this).apply {
            textSize = 12.5f; typeface = J.medium(); setTextColor(J.mute)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = J.shape(0xFF121214.toInt(), 999f, this@SettingsActivity, 1, J.line)
        }
        c.addView(statusPill, LinearLayout.LayoutParams(-2, -2))

        section(c, "Connection")
        val conn = card(c)
        conn.addView(label("Server URL"))
        val url = J.input(this, "wss://…/phone", Prefs.serverUrl(this) ?: "")
        conn.addView(url, lp(top = 6))
        val urlTools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        urlTools.addView(TextView(this).apply {
            text = "copy"; textSize = 11f; typeface = J.mono(); setTextColor(J.mute)
            setPadding(dp(10), dp(6), dp(10), dp(6)); isClickable = true
            setOnClickListener {
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("url", url.text.toString()))
                toast("Server URL copied")
            }
        })
        urlTools.addView(TextView(this).apply {
            text = "hide"; textSize = 11f; typeface = J.mono(); setTextColor(J.mute)
            setPadding(dp(10), dp(6), dp(10), dp(6)); isClickable = true
            setOnClickListener {
                url.inputType = if (url.inputType == 0x81) android.text.InputType.TYPE_CLASS_TEXT else 0x81
                url.setSelection(url.text.length)
            }
        })
        conn.addView(urlTools, lp())
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val save = TextView(this).apply {
            text = "Save"; textSize = 14f; typeface = J.medium(); setTextColor(J.mute)
            gravity = Gravity.CENTER; isClickable = true; setPadding(dp(8), dp(12), dp(8), dp(12))
            setOnClickListener { Prefs.setServerUrl(this@SettingsActivity, url.text.toString().trim()); toast("Saved") }
        }
        btnRow.addView(save, LinearLayout.LayoutParams(0, dp(48), 0.8f))
        btnRow.addView(J.accentButton(this, "Connect", true) {
            Prefs.setServerUrl(this, url.text.toString().trim()); BridgeUi.connect(this); statusPill.text = "connecting…"
        }, LinearLayout.LayoutParams(0, dp(48), 1.6f).apply { marginStart = dp(4) })
        val connected = Prefs.connState(this) == "connected"
        val disc = J.accentButton(this, "Disconnect", false) {
            BridgeUi.disconnect(this); toast("Disconnected")
        }
        disc.alpha = if (connected) 1f else 0.4f
        disc.isEnabled = connected
        btnRow.addView(disc, LinearLayout.LayoutParams(0, dp(48), 1.2f).apply { marginStart = dp(6) })
        conn.addView(btnRow, lp(top = 10))
        val token = Prefs.deviceToken(this)
        var revealed = false
        val tokenRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val tokenText = TextView(this).apply {
            text = "token •••• " + token.takeLast(4)
            textSize = 12f; typeface = J.mono(); setTextColor(J.mute)
        }
        tokenRow.addView(tokenText, LinearLayout.LayoutParams(0, -2, 1f))
        tokenRow.addView(J.icon(this, "copy", J.mute) {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("token", token))
            toast("Device token copied")
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        tokenRow.setOnClickListener {
            revealed = !revealed
            tokenText.text = if (revealed) token else "token •••• " + token.takeLast(4)
        }
        conn.addView(tokenRow)

        section(c, "AI control")
        val ai = card(c)
        ai.addView(label("Mode"))
        val mode = AiProviders.getMode(this)
        ai.addView(J.segment(this, arrayOf("Hermes relay", "Direct AI"), if (mode == AiProviders.MODE_DIRECT) 1 else 0) { i ->
            AiProviders.setMode(this, if (i == 1) AiProviders.MODE_DIRECT else AiProviders.MODE_RELAY)
            toast(if (i == 1) "Direct AI: this phone calls your provider" else "Relay: Hermes controls this phone")
            recreate()
        }, lp(top = 8))
        ai.addView(TextView(this).apply {
            text = if (mode == AiProviders.MODE_DIRECT)
                "Each chat runs the on-device agent loop with your provider."
            else "Chats go to your Hermes agent over the relay."
            textSize = 12.5f; setTextColor(J.mute); setPadding(0, dp(8), 0, 0)
        })
        val providers = AiProviders.load(this)
        val activeId = AiProviders.getActiveId(this)
        providers.forEach { p -> ai.addView(providerRow(p, p.id == activeId), lp(top = 8)) }
        ai.addView(J.accentButton(this, if (providers.isEmpty()) "Add provider" else "Add another provider", providers.isEmpty()) { pickPreset() }, lp(top = 10))
        ai.addView(J.accentButton(this, "Choose model", false) { pickModel() }, lp(top = 8))
        ai.addView(TextView(this).apply {
            val m = AiProviders.getActiveModel(this@SettingsActivity)
            text = if (m.isBlank()) "⚠ No model selected — Direct AI won't run" else "Model: $m"
            textSize = 12f; typeface = J.mono(); setTextColor(if (m.isBlank()) J.needs else J.mute); setPadding(0, dp(8), 0, 0)
        })
        ai.addView(rowItem("Hermes agent relay token", "Saved only on this device. Required for agent-managed schedules.") {
            val input = J.input(this, "Relay AGENT_TOKEN", getSharedPreferences("bridge_agent", MODE_PRIVATE).getString("agent_token", "") ?: "")
            input.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            android.app.AlertDialog.Builder(this).setTitle("Agent relay token").setView(input)
                .setPositiveButton("Save") { _, _ ->
                    val value = input.text.toString().trim()
                    if (value.isNotBlank()) getSharedPreferences("bridge_agent", MODE_PRIVATE).edit().putString("agent_token", value).apply()
                    Toast.makeText(this, if (value.isNotBlank()) "Agent token saved on device" else "Token unchanged", Toast.LENGTH_SHORT).show()
                }.setNegativeButton("Cancel", null).show()
        })

        section(c, "Voice")
        val voice = card(c)
        voice.addView(switchRow("Speak replies aloud", "Voice notes play in chat", Prefs.speakReplies(this)) {
            Prefs.setSpeakReplies(this, it)
        })
        voice.addView(dividerRow())
        voice.addView(switchRow("Strict voice", "Never silently fall back to system TTS", Prefs.strictVoice(this)) {
            Prefs.setStrictVoice(this, it)
        })
        voice.addView(dividerRow())
        voice.addView(rowItem("Voice", Prefs.voice(this)) {
            val voices = VoiceEngine.VOICES
            val next = voices[(voices.indexOf(Prefs.voice(this)).coerceAtLeast(0) + 1) % voices.size]
            Prefs.setVoice(this, next); toast("Voice: $next"); recreate()
        })
        voice.addView(rowItem("Test voice", "Play a sample") { SpeechOutput.speak("Hello from Hermes") })

        section(c, "Bot")
        val bot = card(c)
        bot.addView(rowItem("Bot profile", "Face, name and model") {
            startActivity(Intent(this, BotProfileActivity::class.java).putExtra("thread", "relay"))
        })
        bot.addView(dividerRow())
        bot.addView(rowItem("Talk screen", "Big face + voice") {
            startActivity(Intent(this, MainActivity::class.java))
        })

        section(c, "Permissions")
        val perms = card(c)
        perms.addView(rowItem("Accessibility", if (Prefs.accessibilityPaused(this)) "Paused — tap to open settings" else "Open settings") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        perms.addView(dividerRow())
        perms.addView(rowItem("Notification access", "Read and reply from notifications") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        perms.addView(dividerRow())
        perms.addView(rowItem("SMS & calls", "Send SMS, place calls") {
            grant(arrayOf(Manifest.permission.SEND_SMS, Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.CALL_PHONE, Manifest.permission.READ_CALL_LOG), 101)
        })
        perms.addView(dividerRow())
        perms.addView(rowItem("Display over other apps", "Floating activity bubble") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        perms.addView(dividerRow())
        perms.addView(rowItem("Microphone", "Voice input and remote mic") {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) toast("Mic already granted")
            else grant(arrayOf(Manifest.permission.RECORD_AUDIO), 201)
        })
        perms.addView(dividerRow())
        perms.addView(rowItem("Camera, contacts, location", "Tools that need them") {
            grant(arrayOf(Manifest.permission.CAMERA, Manifest.permission.READ_CONTACTS, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 202)
        })
        perms.addView(dividerRow())
        perms.addView(rowItem("Screen capture", "Agent screenshots (asks each session)") {
            if (CaptureService.available()) toast("Screen consent is active")
            else startActivityForResult((getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager).createScreenCaptureIntent(), 200)
        })
        if (Build.VERSION.SDK_INT >= 33) {
            perms.addView(dividerRow())
            perms.addView(rowItem("Notifications", "Task alerts") {
                grant(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 204)
            })
        }
        if (Build.VERSION.SDK_INT >= 30) {
            perms.addView(dividerRow())
            perms.addView(rowItem("All files access", "File tools") {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
            })
        }

        section(c, "About")
        val about = card(c)
        about.addView(TextView(this).apply {
            text = "Hermes Bridge · Jaunty UI\nA local-first client for your agent: chats, bots with faces, streaming replies, tool steps and approvals."
            textSize = 13f; setTextColor(J.body); setLineSpacing(0f, 1.35f)
        })
        c.addView(J.space(this, 30))
        J.fadeIn(false, statusPill)
    }

    private fun providerRow(p: AiProviders.Provider, active: Boolean): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = J.shape(if (active) 0x26FF5A36 else 0x0FFFFFFF, 16f, this@SettingsActivity, 1, if (active) 0x80FF5A36.toInt() else J.line)
            isClickable = true
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(this).apply {
            text = (if (active) "● " else "") + p.name
            textSize = 15f; typeface = J.bold(); setTextColor(J.ink)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(TextView(this).apply {
            text = when (p.authType) {
                AiProviders.AUTH_OAUTH_CODEX -> "Codex OAuth"
                AiProviders.AUTH_OAUTH_NOUS -> "Nous OAuth"
                else -> "API key"
            }
            textSize = 11f; typeface = J.mono(); setTextColor(J.mute)
        })
        row.addView(head)
        row.addView(TextView(this).apply {
            text = p.baseUrl; textSize = 11f; typeface = J.mono(); setTextColor(J.mute)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(3), 0, 0)
        })
        if (AiProviders.isOAuth(p.authType)) {
            val signed = OAuthEngine.isSignedIn(p)
            row.addView(TextView(this).apply {
                text = OAuthEngine.statusLine(p); textSize = 12f; setTextColor(if (signed) J.done else J.mute)
                setPadding(0, dp(5), 0, 0)
            })
            val auth = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
            auth.addView(J.accentButton(this, if (signed) "Sign in again" else "Sign in", false) { startLogin(p) }, LinearLayout.LayoutParams(0, dp(40), 1f))
            auth.addView(J.accentButton(this, "Copy link", false) { startLogin(p, copyLink = true) }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(8) })
            if (signed) auth.addView(J.accentButton(this, "Sign out", false) {
                OAuthEngine.signOut(this, p); recreate()
            }, LinearLayout.LayoutParams(0, dp(40), 0.8f).apply { marginStart = dp(8) })
            row.addView(auth)
        }
        row.addView(TextView(this).apply {
            text = "Tap to activate  ·  long-press to edit"; textSize = 11f; setTextColor(J.dim)
            setPadding(0, dp(7), 0, 0)
        })
        row.setOnClickListener {
            AiProviders.setActiveId(this, p.id); toast("Active: ${p.name}"); recreate()
        }
        row.setOnLongClickListener { editProvider(p); true }
        return row
    }

    private fun startLogin(p: AiProviders.Provider, copyLink: Boolean = false) {
        OAuthEngine.startLogin(this, p, { r ->
            if (r.ok) { toast("Signed in to ${p.name}"); recreate() }
            else toast(r.error ?: "Sign-in failed")
        }, { link ->
            if (copyLink) {
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("sign-in link", link))
                toast("Sign-in link copied. Open it in any browser on this phone.")
            }
        })
    }

    private fun pickPreset() {
        val d = J.dialog(this)
        val card = J.cardOf(d)
        card.addView(J.kicker(this, "Provider"))
        card.addView(TextView(this).apply {
            text = "Add a provider"; textSize = 20f; typeface = J.bold(); setTextColor(J.ink); setPadding(0, dp(6), 0, dp(6))
        })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        AiProviders.presets.forEach { preset ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(4), dp(11), dp(4), dp(11)); isClickable = true
            }
            row.addView(TextView(this).apply { text = preset.label; textSize = 15f; typeface = J.bold(); setTextColor(J.ink) })
            row.addView(TextView(this).apply {
                text = when (preset.authType) {
                    AiProviders.AUTH_OAUTH_CODEX -> "Sign in with ChatGPT · Codex"
                    AiProviders.AUTH_OAUTH_NOUS -> "Sign in with Nous Portal"
                    else -> preset.baseUrl.ifBlank { "Custom endpoint" }
                }
                textSize = 12f; setTextColor(J.mute); setPadding(0, dp(3), 0, 0)
            })
            row.setOnClickListener { d.dismiss(); editProvider(null, preset) }
            list.addView(row, LinearLayout.LayoutParams(-1, -2))
            list.addView(J.divider(this), LinearLayout.LayoutParams(-1, 1))
        }
        card.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, dp(380)))
        d.show()
    }

    private fun editProvider(existing: AiProviders.Provider?, preset: AiProviders.Preset? = null) {
        val d = J.dialog(this)
        val card = J.cardOf(d)
        val type = preset?.authType ?: existing?.authType ?: AiProviders.AUTH_API_KEY
        card.addView(J.kicker(this, if (existing == null) "New provider" else "Edit provider"))
        card.addView(TextView(this).apply {
            text = preset?.label ?: existing?.name ?: "Provider"
            textSize = 20f; typeface = J.bold(); setTextColor(J.ink); setPadding(0, dp(6), 0, dp(10))
        })
        card.addView(label("Name"))
        val name = J.input(this, "OpenRouter", existing?.name ?: preset?.label ?: "")
        card.addView(name, lp(top = 6))
        card.addView(label("Base URL"))
        val base = J.input(this, "https://…/v1", existing?.baseUrl ?: preset?.baseUrl ?: "")
        card.addView(base, lp(top = 6))
        var key: EditText? = null
        var client: EditText? = null
        if (type == AiProviders.AUTH_OAUTH_NOUS) {
            card.addView(label("Portal client ID"))
            client = J.input(this, "agent:{instance_id}", existing?.clientId ?: "")
            card.addView(client, lp(top = 6))
            card.addView(note("Create an agent client in the Nous Portal, paste its client id, save, then tap Sign in or Copy link."))
        } else if (type == AiProviders.AUTH_OAUTH_CODEX) {
            card.addView(note("Uses the OpenAI Codex public client. Save, then tap Sign in to finish OAuth in your browser."))
        } else {
            card.addView(label("API key"))
            key = J.input(this, "sk-…", existing?.apiKey ?: "")
            card.addView(key, lp(top = 6))
        }
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(J.accentButton(this, if (existing == null) "Cancel" else "Delete", false) {
            if (existing != null) { AiProviders.delete(this, existing.id); d.dismiss(); recreate() } else d.dismiss()
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        actions.addView(J.accentButton(this, "Save", true) {
            val p = AiProviders.Provider(
                existing?.id ?: "", name.text.toString().trim().ifBlank { "Provider" },
                base.text.toString().trim(), key?.text?.toString()?.trim() ?: existing?.apiKey ?: "",
                type, existing?.refreshToken ?: "", existing?.tokenExpiry ?: 0L,
                client?.text?.toString()?.trim() ?: existing?.clientId ?: ""
            )
            AiProviders.add(this, p)
            d.dismiss(); recreate()
        }, LinearLayout.LayoutParams(0, dp(44), 1.4f).apply { marginStart = dp(8) })
        card.addView(actions, lp(top = 14))
        d.show()
    }

    private fun pickModel() {
        val p = AiProviders.getActive(this) ?: run { toast("Add a provider first"); return }
        val d = J.dialog(this)
        val card = J.cardOf(d)
        card.addView(J.kicker(this, p.name))
        card.addView(TextView(this).apply {
            text = "Choose a model"; textSize = 20f; typeface = J.bold(); setTextColor(J.ink); setPadding(0, dp(6), 0, dp(8))
        })
        val filter = J.input(this, "Filter or type a model id")
        card.addView(filter, LinearLayout.LayoutParams(-1, -2))
        val hint = TextView(this).apply { text = "Fetching models…"; textSize = 12f; setTextColor(J.mute); setPadding(0, dp(8), 0, 0) }
        card.addView(hint)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, dp(300)).apply { topMargin = dp(6) })
        card.addView(J.accentButton(this, "Use this model", true) {
            val m = filter.text.toString().trim()
            if (m.isNotBlank()) { AiProviders.setActiveModel(this, m); d.dismiss(); toast("Model: $m"); recreate() }
        }, lp(top = 10))
        d.show()
        io.execute {
            val r = ModelFetcher.fetch(p.baseUrl, p.apiKey)
            runOnUiThread {
                hint.text = r.error?.let { "Could not fetch: $it" } ?: "${r.models.size} models — tap one"
                fun fill(q: String) {
                    list.removeAllViews()
                    r.models.filter { q.isBlank() || it.contains(q, true) }.take(150).forEach { m ->
                        val t = TextView(this).apply {
                            text = m; textSize = 14f; setTextColor(if (m == AiProviders.getActiveModel(this@SettingsActivity)) J.ink else J.body)
                            setPadding(dp(8), dp(10), dp(8), dp(10)); isClickable = true
                        }
                        t.setOnClickListener { AiProviders.setActiveModel(this, m); d.dismiss(); toast("Model: $m"); recreate() }
                        list.addView(t)
                    }
                }
                fill("")
                filter.addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { fill(s?.toString() ?: "") }
                    override fun afterTextChanged(s: android.text.Editable?) {}
                })
            }
        }
    }

    // ---------------- small builders ----------------

    private fun section(parent: LinearLayout, title: String) {
        val icon = when (title) {
            "Connection" -> "bolt"; "AI control" -> "spark"; "Voice" -> "mic"
            "Bot" -> "person"; "Permissions" -> "shield"; else -> "info"
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(22), 0, dp(8))
        }
        row.addView(J.icon(this, icon, J.mute), LinearLayout.LayoutParams(dp(18), dp(18)))
        row.addView(TextView(this).apply {
            text = title.uppercase(); textSize = 10.5f; typeface = J.mono(); setTextColor(J.mute)
            letterSpacing = 0.16f; setPadding(dp(6), 0, 0, 0)
        })
        parent.addView(row)
    }

    private fun card(parent: LinearLayout): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = J.glass(this@SettingsActivity, 20f)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        parent.addView(c, lp())
        return c
    }

    private fun label(t: String) = TextView(this).apply { text = t; textSize = 12f; typeface = J.medium(); setTextColor(J.mute) }

    private fun note(t: String) = TextView(this).apply {
        text = t; textSize = 12f; setTextColor(J.mute); setLineSpacing(0f, 1.3f); setPadding(0, dp(6), 0, 0)
    }

    private fun rowItem(title: String, detail: String, click: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(11), 0, dp(11)); isClickable = true
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(this).apply { text = title; textSize = 15f; typeface = J.bold(); setTextColor(J.ink) })
        col.addView(TextView(this).apply { text = detail; textSize = 12.5f; setTextColor(J.mute); setPadding(0, dp(3), 0, 0) })
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        val chev = J.icon(this, "back", J.dim)
        chev.rotation = 180f
        row.addView(chev, LinearLayout.LayoutParams(dp(20), dp(20)))
        row.setOnClickListener { click() }
        return row
    }

    private fun switchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(9), 0, dp(9))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(this).apply { text = title; textSize = 15f; typeface = J.bold(); setTextColor(J.ink) })
        col.addView(TextView(this).apply { text = detail; textSize = 12.5f; setTextColor(J.mute); setPadding(0, dp(3), 0, 0) })
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = Switch(this).apply { isChecked = checked; setOnCheckedChangeListener { _, v -> onChange(v) } }
        row.addView(sw)
        return row
    }

    private fun dividerRow() = J.divider(this).also { it.layoutParams = LinearLayout.LayoutParams(-1, 1) }

    private fun lp(top: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }

    private fun toast(t: String) = J.toast(this, t)

    private fun grant(perms: Array<String>, code: Int) = requestPermissions(perms, code)

    private fun dp(v: Int) = Math.round(v * resources.displayMetrics.density)

    override fun onResume() { super.onResume(); visible = true; handler.post(refresh) }
    override fun onPause() { visible = false; handler.removeCallbacks(refresh); super.onPause() }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (code == 201 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            toast("Microphone granted")
        }
    }

    @Deprecated("Activity result API")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code == 200 && result == RESULT_OK && data != null)
            startForegroundService(Intent(this, CaptureService::class.java).putExtra("code", result).putExtra("data", data))
    }
}
