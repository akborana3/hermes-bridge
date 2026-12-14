package ai.hermes.bridge

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.speech.*
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import android.widget.FrameLayout
import org.json.JSONObject

class MainActivity:Activity(), RecognitionListener {
    companion object { const val ACTION_STATE="ai.hermes.bridge.STATE"; const val ACTION_HERMES_MESSAGE="ai.hermes.bridge.HERMES_MESSAGE" }

    // chat roles are explicit; system status is never shown as a bubble
    private enum class Bubble { USER, HERMES }

    private lateinit var visual:FrameLayout
    private var faceView:FaceFlowView?=null
    private var character:CharacterFace?=null
    private var orb:AuraOrbView?=null
    private var faceEnabled=false
    private var forceOrb=false
    private var lastFacePref:Boolean?=null
    private var uiState=0
    private lateinit var statusPill:TextView
    private lateinit var chatList:LinearLayout
    private lateinit var chatScroll:ScrollView
    private lateinit var connectBtn:Button
    private lateinit var disconnectBtn:Button
    private var lastShownHermes=""
    private var introShown=false

    // ---------------- v11 floating activity bubble ----------------
    private var irisRing:IrisRingView?=null
    private var overlayAsked=false
    private val reqOverlay=502

    /** True while any task is in flight — the bubble service mirrors this. */
    private fun taskActive()=sending || (awaitReply && SystemClock.elapsedRealtime()-awaitReplyAt<60_000L) || PhoneAgent.running || BridgeRuntime.commandRunning || toolRunning>0 || streams.isNotEmpty() || approvalPending

    /** Start the bubble service, asking for overlay permission once if needed. */
    private fun ensureBubble() {
        if(Settings.canDrawOverlays(this)) { FloatingBubbleService.start(this); return }
        if(!overlayAsked) {
            overlayAsked=true
            BridgeUi.note(this,"Allow “Display over other apps” so Hermes can show a bubble while it works.")
            try {
                startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")),reqOverlay)
            } catch(_:Exception) {}
        }
    }

    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==reqOverlay && Settings.canDrawOverlays(this) && taskActive()) FloatingBubbleService.start(this)
    }

    private var recognizer:SpeechRecognizer?=null
    private val handler=Handler(Looper.getMainLooper())
    private var foreground=false
    private var sending=false
    // relay: a sent message stays "active" until the reply lands, so backgrounding
    // right after send still arms the bubble for the speaking reply.
    private var awaitReply=false
    private var awaitReplyAt=0L

    // mouth/response lifecycle for the Face Flow visual
    private var replyPending=false
    private var replySpeechSeen=false
    private var replyStartedAt=0L

    // voice auto-send after 3s of silence
    private var lastVoiceText=""
    private var autoSendPending=false
    private val autoSendRunnable=Runnable {
        autoSendPending=false
        val text=lastVoiceText.trim(); lastVoiceText=""
        if(text.isNotEmpty()) send(text) else BridgeUi.note(this,"Didn't catch that. Try again or type a message.")
    }

    private val hermesReceiver=object:BroadcastReceiver() {
        override fun onReceive(c:Context,i:Intent) { showHermes(i.getStringExtra("text") ?: "") }
    }

    // ---------------- v9 Jaunty events (tool steps / streaming / approvals) ----------------
    private val toolRows=HashMap<String,LinearLayout>()
    private val toolStatus=HashMap<String,String>()
    private var toolRunning=0
    private class StreamBubble(val tv:TextView,val full:StringBuilder) {
        var shown=0; var done=false; var typing=false; var lastChunk=SystemClock.elapsedRealtime()
    }
    private val streams=HashMap<String,StreamBubble>()
    private val approvalQueue=ArrayDeque<JSONObject>()
    private var approvalOverlay:FrameLayout?=null
    private var approvalPending=false
    private lateinit var headFace:CharacterFace
    private lateinit var presenceDot:View
    private lateinit var presenceStatus:TextView
    private lateinit var modePill:TextView

    // ---------------- v10 dual mode (reads/writes "ai_config" per SHARED CONTRACT) ----------------
    private fun aiConfig()=getSharedPreferences("ai_config",Context.MODE_PRIVATE)
    private fun isDirectMode()=aiConfig().getString("mode","relay")=="direct"
    private fun setMode(direct:Boolean) {
        aiConfig().edit().putString("mode",if(direct) "direct" else "relay").apply()
        updateModePill()
        BridgeUi.note(this,if(direct) "Direct AI — this phone talks to your AI provider" else "Hermes Relay — the Hermes agent controls this phone")
    }
    private fun updateModePill() {
        if(::modePill.isInitialized) {
            val t=if(isDirectMode()) "DIRECT AI" else "RELAY"
            if(modePill.text.toString()!=t) modePill.text=t
        }
    }

    private fun eventJson(i:Intent):JSONObject?=try {
        i.getStringExtra(JauntyEvents.EXTRA_DATA)?.let { JSONObject(it) }
    } catch(e:Exception) { null }

    private val toolStepReceiver=object:BroadcastReceiver() {
        override fun onReceive(c:Context,i:Intent) { eventJson(i)?.let { onToolStep(it) } }
    }
    private val streamReceiver=object:BroadcastReceiver() {
        override fun onReceive(c:Context,i:Intent) { eventJson(i)?.let { onStream(it) } }
    }
    private val approvalReceiver=object:BroadcastReceiver() {
        override fun onReceive(c:Context,i:Intent) { eventJson(i)?.let { onApproval(it) } }
    }

    /** App-scoped broadcasts: NOT_EXPORTED on API 33+ (targetSdk 34 requirement). */
    private fun registerAppReceiver(r:BroadcastReceiver,f:IntentFilter) {
        if(Build.VERSION.SDK_INT>=33) registerReceiver(r,f,Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(r,f)
    }

    private val refresh=object:Runnable { override fun run() {
        val speaking=SpeechOutput.speaking
        // v10: in direct mode "connected" means a usable AI provider is configured;
        // PhoneAgent.running keeps the Working state alive during LLM round-trips.
        val direct=isDirectMode()
        val connected=if(direct) PhoneAgent.hasProvider(this@MainActivity) else Prefs.connState(this@MainActivity)=="connected"
        val working=sending || PhoneAgent.running || BridgeRuntime.commandRunning || toolRunning>0 || streams.isNotEmpty()
        updateModePill()
        val state=when { speaking -> 3; working -> 2; BridgeRuntime.listening || connected -> 1; else -> 0 }
        uiState=state
        // Jaunty character rig drives the visual state (approval wins over everything)
        val faceState=when {
            approvalPending -> CharacterFace.State.NEEDS_YOU
            speaking -> CharacterFace.State.THINKING
            streams.isNotEmpty() -> CharacterFace.State.THINKING
            working -> CharacterFace.State.WORKING
            BridgeRuntime.listening -> CharacterFace.State.NEEDS_YOU
            connected -> CharacterFace.State.IDLE
            else -> CharacterFace.State.OFFLINE
        }
        character?.setState(faceState)
        if(::headFace.isInitialized) headFace.setState(faceState)
        // iris ring breathes with the mic while listening
        irisRing?.let { it.active=BridgeRuntime.listening; it.level=BridgeRuntime.amplitude }
        val aura=when {
            approvalPending -> AuraOrbView.State.LISTENING
            speaking -> AuraOrbView.State.SPEAKING
            toolRunning>0 || BridgeRuntime.commandRunning -> AuraOrbView.State.PROCESSING
            working || streams.isNotEmpty() -> AuraOrbView.State.THINKING
            BridgeRuntime.listening -> AuraOrbView.State.LISTENING
            !connected && (if(direct) false else true) -> AuraOrbView.State.ERROR
            else -> AuraOrbView.State.IDLE
        }
        orb?.let { it.state=aura; it.amplitude=if(aura==AuraOrbView.State.LISTENING) BridgeRuntime.amplitude else 0f }
        statusPill.text=when(aura) {
            AuraOrbView.State.LISTENING -> if(approvalPending) "NEEDS YOU" else "LISTENING"
            AuraOrbView.State.THINKING -> "THINKING"
            AuraOrbView.State.SPEAKING -> "SPEAKING"
            AuraOrbView.State.PROCESSING -> "PROCESSING"
            AuraOrbView.State.ERROR -> "OFFLINE"
            AuraOrbView.State.IDLE -> "IDLE"
        }
        statusPill.setTextColor(when(aura) {
            AuraOrbView.State.LISTENING -> J.accent2
            AuraOrbView.State.THINKING -> J.accent
            AuraOrbView.State.SPEAKING -> J.warm
            AuraOrbView.State.PROCESSING -> J.working
            AuraOrbView.State.ERROR -> J.error
            else -> J.mute
        })
        statusPill.background=J.shape(0x0FFFFFFF,999f,this@MainActivity,1,if(aura==AuraOrbView.State.IDLE) J.line else (statusPill.currentTextColor and 0x00FFFFFF) or 0x33000000)

        // chat-head presence: green dot + Online / Working… / Offline (site.js chat)
        if(::presenceStatus.isInitialized) {
            presenceStatus.text=when { !connected -> "Offline"; working -> "Working…"; else -> "Online" }
            presenceDot.visibility=if(connected) View.VISIBLE else View.INVISIBLE
        }

        // contextual connection controls: only the relevant action is visible
        // (relay controls are hidden in direct mode — the mode pill switches back)
        connectBtn.visibility=if(!direct && !connected) View.VISIBLE else View.GONE
        disconnectBtn.visibility=if(!direct && connected) View.VISIBLE else View.GONE

        // End the face response once playback finishes. BridgeService broadcasts the
        // reply before SpeechOutput.speak(), so wait until speaking has been seen,
        // then release it when it flips back to false. Watchdog covers silent replies.
        if(replyPending) {
            if(speaking) replySpeechSeen=true
            if((replySpeechSeen && !speaking) || SystemClock.elapsedRealtime()-replyStartedAt>18000L) {
                replyPending=false; replySpeechSeen=false
                faceView?.endResponse()
            }
        }
        if(foreground) handler.postDelayed(this,100)
    } }

    override fun onCreate(b:Bundle?) {
        super.onCreate(b); BridgeContextHolder.init(this); Prefs.deviceToken(this); BridgeUi.setup(this); SpeechOutput.init()
        J.loadFonts(this)
        if(!BridgeService.isRunning) Prefs.setConnState(this,"disconnected")
        window.statusBarColor=J.bg; window.navigationBarColor=J.bg

        // --- layered backdrop: deep vertical wash + two ambient glows ---
        val stage=FrameLayout(this).apply { setBackgroundColor(J.bg) }
        stage.addView(gradientWash(0xFF06070A.toInt(),0xFF0A0C11.toInt(),0xCC0B0E16.toInt()),FrameLayout.LayoutParams(-1,-1))
        stage.addView(glow(0xFFFF5A36.toInt(),0.30f),FrameLayout.LayoutParams(dp(420),dp(420),Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin=dp(-160) })
        stage.addView(glow(0xFFFFB020.toInt(),0.16f),FrameLayout.LayoutParams(dp(360),dp(360),Gravity.BOTTOM or Gravity.END).apply { bottomMargin=dp(-140); rightMargin=dp(-120) })

        val root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            fitsSystemWindows=true
            setPadding(dp(20),dp(10),dp(20),dp(18))
            clipChildren=false
        }

        // --- top bar: wordmark + mode chip + chats/settings ---
        val top=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        val brand=TextView(this).apply {
            text="HERMES"; textSize=13f; typeface=J.mono(); letterSpacing=0.32f
            setTextColor(J.ink)
        }
        top.addView(brand)
        val dot=View(this).apply { background=GradientDrawable().apply { shape=GradientDrawable.OVAL; setColor(J.accent) }; alpha=0.9f }
        top.addView(dot,LinearLayout.LayoutParams(dp(6),dp(6)).apply { leftMargin=dp(8) })
        top.addView(View(this),LinearLayout.LayoutParams(0,1,1f))
        modePill=TextView(this).apply {
            textSize=10f; typeface=J.mono(); letterSpacing=0.12f
            setTextColor(J.body)
            background=J.shape(0x14FFFFFF,999f,this@MainActivity,1,J.line2)
            setPadding(dp(10),dp(6),dp(10),dp(6))
            contentDescription="AI control mode. Tap to switch between Hermes Relay and Direct AI"
            setOnClickListener { setMode(!isDirectMode()) }
        }
        updateModePill()
        top.addView(modePill)
        top.addView(iconBtn("chat") { startActivity(Intent(this@MainActivity,ChatsActivity::class.java)) },LinearLayout.LayoutParams(dp(44),dp(44)).apply { leftMargin=dp(4) })
        top.addView(iconBtn("settings") { startActivity(Intent(this@MainActivity,SettingsActivity::class.java)) },LinearLayout.LayoutParams(dp(44),dp(44)))
        root.addView(top,LinearLayout.LayoutParams(-1,dp(48)))

        val greet=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(0,dp(6),0,0) }
        val hour=java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        greet.addView(TextView(this).apply {
            text=when { hour<5 -> "Late night"; hour<12 -> "Good morning"; hour<17 -> "Good afternoon"; hour<22 -> "Good evening"; else -> "Good night" }
            textSize=26f; typeface=J.bold(); setTextColor(J.ink); letterSpacing=-0.02f; includeFontPadding=false
        })
        greet.addView(TextView(this).apply {
            text="I'm here. Tap the face or type below."; textSize=13f; typeface=J.sans()
            setTextColor(J.mute); setPadding(0,dp(3),0,0); includeFontPadding=false
        })
        root.addView(greet,LinearLayout.LayoutParams(-1,-2))

        // --- hero: the aura orb ---
        visual=FrameLayout(this).apply {
            isClickable=true; isFocusable=true
            contentDescription="Talk to Hermes. Tap to start or stop listening"
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES
            setOnClickListener { talk(); performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY) }
        }
        root.addView(visual,LinearLayout.LayoutParams(-1,dp(226)).apply { topMargin=dp(2) })
        installVisual()

        statusPill=TextView(this).apply {
            text= "IDLE"; textSize=10.5f; typeface=J.mono(); letterSpacing=0.18f
            setTextColor(J.mute); gravity=Gravity.CENTER
            setPadding(dp(12),dp(6),dp(12),dp(6))
            background=J.shape(0x0FFFFFFF,999f,this@MainActivity,1,J.line)
        }
        root.addView(statusPill,LinearLayout.LayoutParams(-2,-2).apply { gravity=Gravity.CENTER_HORIZONTAL; topMargin=dp(-6) })

        // --- conversation preview ---
        val preview=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            background=J.glass(this@MainActivity,24f)
            setPadding(dp(14),dp(12),dp(14),dp(6))
        }
        val phead=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        val hw=FrameLayout(this)
        headFace=CharacterFace(this).apply {
            setShape(Prefs.botShape(this@MainActivity)); setColor(Prefs.botColor(this@MainActivity))
            setState(if(Prefs.connState(this@MainActivity)=="connected") CharacterFace.State.IDLE else CharacterFace.State.OFFLINE)
        }
        hw.addView(headFace,FrameLayout.LayoutParams(dp(30),dp(30)))
        presenceDot=View(this).apply {
            background=GradientDrawable().apply { shape=GradientDrawable.OVAL; setColor(J.presence); setStroke(dp(2),J.bg) }
            visibility=View.INVISIBLE
        }
        hw.addView(presenceDot,FrameLayout.LayoutParams(dp(10),dp(10),Gravity.BOTTOM or Gravity.END))
        phead.addView(hw,LinearLayout.LayoutParams(dp(30),dp(30)))
        val ht=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(10),0,0,0) }
        ht.addView(TextView(this).apply { text="Hermes"; textSize=14f; typeface=J.bold(); setTextColor(J.ink); includeFontPadding=false })
        presenceStatus=TextView(this).apply { text="Offline"; textSize=11.5f; setTextColor(J.mute); includeFontPadding=false }
        ht.addView(presenceStatus)
        phead.addView(ht,LinearLayout.LayoutParams(0,-2,1f))
        phead.addView(TextView(this).apply {
            text="open chat"; textSize=11f; typeface=J.mono(); setTextColor(J.mute)
            setPadding(dp(8),dp(6),dp(4),dp(6))
            setOnClickListener { startActivity(Intent(this@MainActivity,ChatsActivity::class.java).putExtra("thread","relay")) }
        })
        preview.addView(phead,LinearLayout.LayoutParams(-1,-2))

        chatList=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; gravity=Gravity.START
            clipChildren=false; clipToPadding=false
            setPadding(0,dp(6),0,dp(2))
        }
        chatScroll=ScrollView(this).apply {
            clipChildren=false; clipToPadding=false
            isVerticalScrollBarEnabled=false
            addView(chatList,LinearLayout.LayoutParams(-1,-2))
        }
        preview.addView(chatScroll,LinearLayout.LayoutParams(-1,0,1f).apply { topMargin=dp(4) })
        root.addView(preview,LinearLayout.LayoutParams(-1,0,1f).apply { topMargin=dp(12) })

        // --- composer: glass field, mic, send ---
        val compose=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL
            background=J.glass(this@MainActivity,28f)
            setPadding(dp(6),dp(6),dp(6),dp(6))
        }
        val input=EditText(this).apply {
            hint="Ask Hermes anything…"; setHintTextColor(J.dim); setTextColor(J.ink)
            textSize=15f; typeface=J.sans(); background=null
            setPadding(dp(12),dp(10),dp(8),dp(10)); maxLines=4
            imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { v,_,_ -> val t=(v as EditText).text.toString().trim(); if(t.isNotEmpty()) { send(t); (v as EditText).text.clear() }; true }
        }
        compose.addView(input,LinearLayout.LayoutParams(0,-2,1f))
        val micBtn=FrameLayout(this).apply {
            background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(J.accent,J.accent2)).apply { shape=GradientDrawable.OVAL }
            addView(J.icon(this@MainActivity,"mic",0xFF0B0C10.toInt()),FrameLayout.LayoutParams(dp(26),dp(26),Gravity.CENTER))
            contentDescription="Start voice input"
            setOnClickListener { talk() }
        }
        compose.addView(micBtn,LinearLayout.LayoutParams(dp(44),dp(44)))
        val sendBtn=FrameLayout(this).apply {
            background=J.circle(0x1AFFFFFF,this@MainActivity,1,J.line2)
            addView(J.icon(this@MainActivity,"send"),FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER))
            contentDescription="Send message"
            setOnClickListener { val t=input.text.toString().trim(); if(t.isNotEmpty()) { send(t); input.text.clear() } }
        }
        compose.addView(sendBtn,LinearLayout.LayoutParams(dp(44),dp(44)).apply { leftMargin=dp(6) })
        root.addView(compose,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(10) })

        // --- contextual connection controls ---
        val states=LinearLayout(this).apply { gravity=Gravity.CENTER; visibility=View.GONE }
        connectBtn=BridgeUi.stateButton(this,"Connect") { BridgeUi.connect(this) }
        disconnectBtn=BridgeUi.stateButton(this,"Disconnect") { BridgeUi.disconnect(this) }
        states.addView(connectBtn,LinearLayout.LayoutParams(0,-2,1f))
        states.addView(disconnectBtn,LinearLayout.LayoutParams(0,-2,1f))
        root.addView(states,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(8) })

        stage.addView(root,FrameLayout.LayoutParams(-1,-1))
        setContentView(stage)

        if(!introShown) {
            introShown=true
            J.fadeIn(true,top,visual,statusPill,preview,compose)
        }
    }

    private fun gradientWash(a:Int,b:Int,c:Int):View=View(this).apply {
        background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(a,b,c))
    }

    /** Soft radial ambient light; layered under content, never intercepting taps. */
    private fun glow(color:Int,alpha:Float):View=View(this).apply {
        background=GradientDrawable().apply {
            shape=GradientDrawable.OVAL
            gradientType=GradientDrawable.RADIAL_GRADIENT
            gradientRadius=resources.displayMetrics.density*210f
            setGradientCenter(0.5f,0.5f)
            colors=intArrayOf((color and 0x00FFFFFF) or ((alpha*255).toInt() shl 24),(color and 0x00FFFFFF) or 0x00000000)
        }
        isClickable=false; isFocusable=false; importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setAlpha(0.9f)
    }

    private fun iconBtn(name:String,click:()->Unit):View {
        val f=FrameLayout(this)
        f.addView(J.icon(this,name,J.body),FrameLayout.LayoutParams(dp(22),dp(22),Gravity.CENTER))
        f.background=J.shape(0x0AFFFFFF,999f,this,1,J.line)
        f.isClickable=true; f.isFocusable=true; f.contentDescription=name
        f.setOnClickListener { click() }
        return f
    }

    /** Install the primary visual: the Jaunty character face. Face Flow / orb remain silent fallbacks. */
    private fun installVisual() {
        faceView?.destroy(); faceView=null; orb=null; character=null
        visual.removeAllViews()
        faceEnabled=false
        FaceFlowState.forceOrb=forceOrb
        FaceFlowState.viewPresent=false
        // ambient light behind the bot
        visual.addView(glow(0xFFFF5A36.toInt(),0.18f),FrameLayout.LayoutParams(dp(300),dp(300),Gravity.CENTER))
        // hero: the Jaunty character face (the crew's real identity)
        val c=CharacterFace(this)
        c.setShape(Prefs.botShape(this)); c.setColor(Prefs.botColor(this))
        c.setState(if(Prefs.connState(this)=="connected") CharacterFace.State.IDLE else CharacterFace.State.OFFLINE)
        c.tapsForwarded=true
        character=c
        visual.addView(c,FrameLayout.LayoutParams(dp(204),dp(204),Gravity.CENTER))
        // listening ring
        val ring=IrisRingView(this)
        irisRing=ring
        visual.addView(ring,FrameLayout.LayoutParams(dp(204),dp(204),Gravity.CENTER))
        // optional Face Flow character (Settings toggle) still wins when enabled
        if(FaceFlowView.isEnabled(this) && !forceOrb) {
            val f=FaceFlowView(this)
            f.onUnavailable=FaceFlowView.UnavailableCallback {
                if(faceView===f) { f.destroy(); faceView=null }
            }
            faceView=f
            visual.addView(f,FrameLayout.LayoutParams(-1,-1))
            f.visibility=View.VISIBLE
            faceEnabled=true
        }
    }

    private fun addBubble(text:String,kind:Bubble):TextView {
        val tv=TextView(this).apply {
            this.text=text; textSize=14f
            setLineSpacing(dp(2).toFloat(),1.2f)
            setTextColor(if(kind==Bubble.USER) J.ink else J.body)
            typeface=J.sans()
            setPadding(dp(13),dp(9),dp(13),dp(9))
            maxWidth=(resources.displayMetrics.widthPixels*0.82f).toInt()
            gravity=Gravity.CENTER_VERTICAL
            setTextIsSelectable(true)
            background=if(kind==Bubble.USER)
                J.shape(0x33FF5A36,18f,this@MainActivity,1,0x66FF5A36)
            else
                J.shape(0x14FFFFFF,18f,this@MainActivity,1,J.line)
        }
        val lp=LinearLayout.LayoutParams(-2,-2).apply {
            gravity=if(kind==Bubble.USER) Gravity.END else Gravity.START
            topMargin=dp(5); bottomMargin=dp(5)
        }
        chatList.addView(tv,lp)
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
        return tv
    }

    private fun showHermes(text:String) {
        if(text.isBlank()||text==lastShownHermes) return
        // a stream bubble already carries this reply — don't duplicate it
        if(streams.values.any { it.full.toString()==text }) { lastShownHermes=text; return }
        lastShownHermes=text
        awaitReply=false
        addBubble(text,Bubble.HERMES)
        // the character reacts: finished tick + captions handled by orb fallback
        character?.setState(CharacterFace.State.FINISHED)
        if(faceEnabled && faceView!=null) {
            replyPending=true; replySpeechSeen=false; replyStartedAt=SystemClock.elapsedRealtime()
            faceView!!.beginResponse(text)
        } else {
            orb?.caption(text)
        }
    }

    private fun send(text:String) {
        if(sending) return
        sending=true
        addBubble(text,Bubble.USER)
        // v11: a task began — arm the floating bubble for when we background
        ensureBubble()
        if(isDirectMode()) {
            // v10 direct: on-device agent loop; tool steps/stream/approvals arrive
            // through the same JauntyEvents broadcasts as the relay path.
            PhoneAgent.run(text,this) { sending=false }
        } else {
            val ok=BridgeService.sendPhoneMessage(text)
            if(!ok) BridgeUi.note(this,"Relay not connected. Tap Connect and try again.")
            awaitReply=ok
            awaitReplyAt=SystemClock.elapsedRealtime()
            sending=false
        }
    }

    // ---------------- v9 Jaunty event handlers ----------------

    /** tool_step: work row (mini face + "Running …") then a step pill (spin → tick/cross). */
    private fun onToolStep(o:JSONObject) {
        val id=o.optString(JauntyEvents.KEY_ID); if(id.isBlank()) return
        val label=o.optString(JauntyEvents.KEY_LABEL).ifBlank { o.optString(JauntyEvents.KEY_TOOL,"tool") }
        val status=o.optString(JauntyEvents.KEY_STATUS,JauntyEvents.STATUS_RUNNING)
        val detail=o.optString(JauntyEvents.KEY_DETAIL)
        val prev=toolStatus[id]
        val row=toolRows[id] ?: makeWorkRow(id,label)
        val tv=row.getChildAt(1) as TextView
        when(status) {
            JauntyEvents.STATUS_RUNNING -> {
                if(prev==null) { toolRunning++; ensureBubble() }
                tv.text="Running $label"
            }
            JauntyEvents.STATUS_DONE -> {
                if(prev==JauntyEvents.STATUS_RUNNING) toolRunning=maxOf(0,toolRunning-1)
                tv.text="Ran $label"+(if(detail.isNotBlank()) " · $detail" else "")
                resolveWorkPill(row,true)
                (row.getChildAt(0) as? CharacterFace)?.setState(CharacterFace.State.FINISHED)
            }
            else -> { // error
                if(prev==JauntyEvents.STATUS_RUNNING) toolRunning=maxOf(0,toolRunning-1)
                tv.text=label+(if(detail.isNotBlank()) " · $detail" else " · failed")
                resolveWorkPill(row,false)
                (row.getChildAt(0) as? CharacterFace)?.setState(CharacterFace.State.IDLE)
            }
        }
        toolStatus[id]=status
    }

    private fun makeWorkRow(id:String,label:String):LinearLayout {
        val row=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(12),dp(9),dp(12),dp(9))
            background=BridgeUi.chipBg(this@MainActivity,12f)
        }
        val face=CharacterFace(this).apply { setState(CharacterFace.State.WORKING) }
        row.addView(face,LinearLayout.LayoutParams(dp(26),dp(26)))
        val tv=TextView(this).apply {
            text="Running $label"; textSize=13f; typeface=BridgeUi.medium
            setTextColor(BridgeUi.body); setPadding(dp(8),0,dp(8),0)
        }
        row.addView(tv,LinearLayout.LayoutParams(0,-2,1f))
        val pill=FrameLayout(this)
        val spin=ProgressBar(this).apply { isIndeterminate=true }
        pill.addView(spin,FrameLayout.LayoutParams(dp(16),dp(16),Gravity.CENTER))
        row.addView(pill,LinearLayout.LayoutParams(dp(22),dp(22)))
        chatList.addView(row,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(4); bottomMargin=dp(4) })
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
        toolRows[id]=row
        return row
    }

    private fun resolveWorkPill(row:LinearLayout,ok:Boolean) {
        val pill=row.getChildAt(2) as FrameLayout
        pill.removeAllViews()
        val mark=TextView(this).apply {
            text=if(ok) "✓" else "✕"; textSize=13f
            typeface=Typeface.create("sans-serif",Typeface.BOLD)
            setTextColor(if(ok) BridgeUi.done else 0xFFF0453A.toInt())
            gravity=Gravity.CENTER
        }
        pill.addView(mark,FrameLayout.LayoutParams(-1,-1))
    }

    /** stream: typewriter into a bot bubble — create on first chunk, append, finalize on done. */
    private fun onStream(o:JSONObject) {
        val id=o.optString(JauntyEvents.KEY_ID); if(id.isBlank()) return
        val chunk=o.optString(JauntyEvents.KEY_TEXT)
        val done=o.optBoolean(JauntyEvents.KEY_DONE,false)
        val sb=streams[id] ?: StreamBubble(addBubble("",Bubble.HERMES),StringBuilder()).also { streams[id]=it; ensureBubble() }
        if(chunk.isNotEmpty()) { sb.full.append(chunk); sb.lastChunk=SystemClock.elapsedRealtime() }
        if(done) sb.done=true
        typeStream(id,sb)
    }

    private fun typeStream(id:String,sb:StreamBubble) {
        if(sb.typing) return
        sb.typing=true
        handler.postDelayed(object:Runnable {
            override fun run() {
                val pending=sb.full.length-sb.shown
                if(pending>0) {
                    // ~30ms/char typewriter; catch up when chunks arrive faster
                    val n=maxOf(1,pending/6)
                    sb.shown=minOf(sb.full.length,sb.shown+n)
                    sb.tv.text=sb.full.substring(0,sb.shown)
                    chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
                }
                val stale=!sb.done && pending==0 && SystemClock.elapsedRealtime()-sb.lastChunk>15000L
                if(sb.shown<sb.full.length || (!sb.done && !stale)) {
                    handler.postDelayed(this,30)
                } else {
                    sb.typing=false
                    streams.remove(id)
                    if(sb.full.isEmpty()) chatList.removeView(sb.tv)
                    else {
                        lastShownHermes=sb.full.toString()
                        awaitReply=false
                        character?.setState(CharacterFace.State.FINISHED)
                        character?.react("finished")
                    }
                }
            }
        },30)
    }

    /** approval_request: overlay card — face NEEDS_YOU + title + mono command + Deny/Allow-once. */
    private fun onApproval(o:JSONObject) {
        approvalQueue.addLast(o)
        ensureBubble()
        if(approvalOverlay==null) showNextApproval()
    }

    private fun showNextApproval() {
        val o=approvalQueue.removeFirstOrNull() ?: return
        approvalPending=true
        val id=o.optString(JauntyEvents.KEY_ID)
        val title=o.optString(JauntyEvents.KEY_TITLE,"Hermes wants to run something")
        val detail=o.optString(JauntyEvents.KEY_DETAIL)
        val command=o.optString(JauntyEvents.KEY_COMMAND)

        val overlay=FrameLayout(this).apply {
            setBackgroundColor(0xB3050506.toInt())
            isClickable=true; isFocusable=true   // block taps behind the card
        }
        val card=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            background=GradientDrawable().apply {
                cornerRadius=dpf(24f); setColor(0xF2111113.toInt()); setStroke(1,BridgeUi.line)
            }
            setPadding(dp(22),dp(22),dp(22),dp(22))
        }
        // who: mini face + name + detail
        val who=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        val cardFace=CharacterFace(this).apply { setState(CharacterFace.State.NEEDS_YOU) }
        who.addView(cardFace,LinearLayout.LayoutParams(dp(36),dp(36)))
        val whoText=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(10),0,0,0) }
        whoText.addView(TextView(this).apply {
            text="Hermes"; textSize=15f; typeface=Typeface.create("sans-serif",Typeface.BOLD); setTextColor(BridgeUi.ink)
        })
        whoText.addView(TextView(this).apply {
            text=detail.ifBlank { "Needs your approval" }; textSize=13f; setTextColor(BridgeUi.mute)
        })
        who.addView(whoText,LinearLayout.LayoutParams(0,-2,1f))
        card.addView(who,LinearLayout.LayoutParams(-1,-2))
        // the question
        card.addView(TextView(this).apply {
            text=title; textSize=20f; typeface=Typeface.create("sans-serif",Typeface.BOLD)
            setLetterSpacing(-0.025f); setTextColor(BridgeUi.ink)
        },LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(18) })
        // the command, in mono on a chip
        if(command.isNotBlank()) card.addView(TextView(this).apply {
            text=command; textSize=13.5f; typeface=Typeface.MONOSPACE; setTextColor(BridgeUi.ink)
            background=BridgeUi.chipBg(this@MainActivity,12f)
            setPadding(dp(14),dp(12),dp(14),dp(12))
        },LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(12) })
        // actions: Deny (1fr) / Allow once (1.6fr), 44dp pills
        val actions=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; setPadding(0,dp(18),0,0) }
        fun pill(t:String,bg:Int,fg:Int,weight:Float,click:()->Unit)=Button(this).apply {
            text=t; isAllCaps=false; textSize=14.5f; typeface=Typeface.create("sans-serif",Typeface.BOLD)
            setTextColor(fg)
            background=GradientDrawable().apply { cornerRadius=dpf(999f); setColor(bg) }
            minHeight=dp(44); setOnClickListener { click() }
        }
        // resolved row: tick/cross + "Allowed once" / "Denied"
        val doneRow=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL
            visibility=View.GONE; setPadding(0,dp(18),0,0); minimumHeight=dp(44)
        }
        val doneMark=TextView(this).apply { textSize=18f; typeface=Typeface.create("sans-serif",Typeface.BOLD) }
        val doneText=TextView(this).apply { textSize=15f; typeface=Typeface.create("sans-serif",Typeface.BOLD); setTextColor(BridgeUi.ink); setPadding(dp(10),0,0,0) }
        doneRow.addView(doneMark); doneRow.addView(doneText)

        fun decide(allowed:Boolean) {
            // v10: direct-mode cards resolve PhoneAgent's pending wait; relay-mode
            // cards go over the WS. Local pending map first, relay as fallback.
            val ok=PhoneAgent.resolveApproval(id,allowed) || BridgeService.sendApprovalResponse(id,allowed)
            if(!ok) { BridgeUi.note(this,"Approval expired or relay not connected."); return }
            actions.visibility=View.GONE
            doneRow.visibility=View.VISIBLE
            doneMark.text=if(allowed) "✓" else "✕"
            doneMark.setTextColor(if(allowed) BridgeUi.done else BridgeUi.mute)
            doneText.text=if(allowed) "Allowed once" else "Denied"
            if(allowed) { cardFace.setState(CharacterFace.State.FINISHED); cardFace.react("finished") }
            else { cardFace.setState(CharacterFace.State.IDLE); cardFace.react("annoyed") }
            character?.let {
                if(allowed) { it.setState(CharacterFace.State.FINISHED); it.react("finished") }
                else { it.setState(CharacterFace.State.IDLE); it.react("annoyed") }
            }
            approvalPending=false
            handler.postDelayed({ dismissApproval() },4200)
        }
        actions.addView(pill("Deny",0xFF1E1E22.toInt(),BridgeUi.ink,1f) { decide(false) },LinearLayout.LayoutParams(0,dp(44),1f))
        actions.addView(pill("Allow once",0xFFF5F5F5.toInt(),0xFF0A0A0A.toInt(),1.6f) { decide(true) },LinearLayout.LayoutParams(0,dp(44),1.6f).apply { leftMargin=dp(10) })
        card.addView(actions,LinearLayout.LayoutParams(-1,-2))
        card.addView(doneRow,LinearLayout.LayoutParams(-1,-2))

        val cardW=minOf(resources.displayMetrics.widthPixels-dp(40),dp(360))
        overlay.addView(card,FrameLayout.LayoutParams(cardW,-2,Gravity.CENTER))
        (window.decorView.findViewById<ViewGroup>(android.R.id.content)).addView(overlay,FrameLayout.LayoutParams(-1,-1))
        approvalOverlay=overlay
        card.alpha=0f; card.translationY=dpf(12f)
        card.animate().alpha(1f).translationY(0f).setDuration(240).start()
    }

    private fun dismissApproval() {
        approvalOverlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
        approvalOverlay=null
        if(approvalQueue.isNotEmpty()) showNextApproval()
    }

    // ---------------- voice ----------------
    private fun scheduleAutoSend() {
        handler.removeCallbacks(autoSendRunnable)
        autoSendPending=true
        handler.postDelayed(autoSendRunnable,3000)
    }
    private fun cancelAutoSend() { handler.removeCallbacks(autoSendRunnable); autoSendPending=false }

    private fun talk() {
        if(autoSendPending) { cancelAutoSend(); return }
        if(BridgeRuntime.listening) { recognizer?.stopListening(); return }
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),501); return }
        if(!SpeechRecognizer.isRecognitionAvailable(this)) { BridgeUi.note(this,"Speech recognition is unavailable. Type your message instead."); return }
        if(Microphone.status().optBoolean("recording")) { BridgeUi.note(this,"Stop remote microphone recording before talking."); return }
        SpeechOutput.stop()
        replyPending=false; replySpeechSeen=false
        faceView?.cancelResponse()
        orb?.clearCaption()
        if(recognizer==null) recognizer=SpeechRecognizer.createSpeechRecognizer(this).also { it.setRecognitionListener(this) }
        lastVoiceText=""
        BridgeRuntime.listening=true
        recognizer!!.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true))
    }

    override fun onResume() {
        super.onResume(); foreground=true
        // v11: we're back — hide the bubble, surface any approval that arrived
        // while backgrounded, and keep the service only while a task is live.
        FloatingBubbleService.appForeground=true
        FloatingBubbleService.consumePendingApproval()?.let { onApproval(it) }
        if(taskActive()) ensureBubble() else FloatingBubbleService.stop(this)
        val pref=FaceFlowView.isEnabled(this)
        if(lastFacePref==null) lastFacePref=pref
        else if(pref!=lastFacePref) { lastFacePref=pref; forceOrb=false; FaceFlowState.forceOrb=false; installVisual() }
        registerAppReceiver(hermesReceiver,IntentFilter(ACTION_HERMES_MESSAGE))
        registerAppReceiver(toolStepReceiver,IntentFilter(JauntyEvents.ACTION_TOOL_STEP))
        registerAppReceiver(streamReceiver,IntentFilter(JauntyEvents.ACTION_STREAM))
        registerAppReceiver(approvalReceiver,IntentFilter(JauntyEvents.ACTION_APPROVAL))
        // maker identity may have changed in Settings (no-ops when unchanged)
        val shape=Prefs.botShape(this); val color=Prefs.botColor(this)
        character?.setShape(shape); character?.setColor(color)
        if(::headFace.isInitialized) { headFace.setShape(shape); headFace.setColor(color) }
        Prefs.lastHermesMessage(this).takeIf { it.isNotBlank() }?.let { showHermes(it) }
        handler.post(refresh)
    }
    override fun onPause() {
        foreground=false; handler.removeCallbacks(refresh); cancelAutoSend(); lastVoiceText=""
        // v11: backgrounded with a live task → the bubble takes over progress.
        FloatingBubbleService.appForeground=false
        if(taskActive() && Settings.canDrawOverlays(this)) FloatingBubbleService.start(this)
        unregisterReceiver(hermesReceiver); recognizer?.cancel()
        unregisterReceiver(toolStepReceiver); unregisterReceiver(streamReceiver); unregisterReceiver(approvalReceiver)
        BridgeRuntime.listening=false; BridgeRuntime.amplitude=0f
        faceView?.setLevel(0f)
        super.onPause()
    }
    override fun onDestroy() { FloatingBubbleService.appForeground=false; handler.removeCallbacksAndMessages(null); faceView?.destroy(); faceView=null; orb=null; character=null; irisRing=null; recognizer?.destroy(); super.onDestroy() }

    override fun onReadyForSpeech(p:Bundle?) { lastVoiceText="" }
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rms:Float) {
        val level=((rms+2)/12).coerceIn(0f,1f)
        BridgeRuntime.amplitude=level
        if(BridgeRuntime.listening) faceView?.setLevel(level)
    }
    override fun onBufferReceived(b:ByteArray?) {}
    override fun onEndOfSpeech() {
        BridgeRuntime.listening=false; BridgeRuntime.amplitude=0f
        faceView?.setLevel(0f)
        if(lastVoiceText.isNotBlank()) scheduleAutoSend()
    }
    override fun onError(error:Int) {
        cancelAutoSend()
        BridgeRuntime.listening=false; BridgeRuntime.amplitude=0f
        BridgeUi.note(this,"Speech recognition error. Try again or type a message.")
    }
    override fun onResults(results:Bundle?) {
        BridgeRuntime.listening=false; BridgeRuntime.amplitude=0f
        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { text ->
            lastVoiceText=text
            scheduleAutoSend()
        }
    }
    override fun onPartialResults(results:Bundle?) {
        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { lastVoiceText=it }
    }
    override fun onEvent(type:Int,p:Bundle?) {}
}
