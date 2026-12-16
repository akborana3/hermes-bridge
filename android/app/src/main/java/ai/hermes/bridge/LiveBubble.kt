package ai.hermes.bridge

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.view.*
import android.view.accessibility.AccessibilityEvent
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** Explicit foreground session. No microphone, screenshots or notification scraping in the overlay. */
internal object LiveBubble {
    private val ui=Handler(Looper.getMainLooper())
    private var badge:TextView?=null
    private var manager:WindowManager?=null
    private var marker:View?=null
    private var until=0L
    private var teachUntil=0L
    private var teachPackage=""
    private var previousTap=0L
    private var pendingTap:Runnable?=null
    @Volatile private var bound:String?=null
    fun active(thread:String)=bound==thread
    fun teaching()=teachUntil>SystemClock.elapsedRealtime()
    private fun dp(ctx:Context,n:Int)=(n*ctx.resources.displayMetrics.density).toInt()
    private fun params(width:Int,height:Int,pass:Boolean=false)=WindowManager.LayoutParams(
        width,height,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_SECURE or (if(pass) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0),
        PixelFormat.TRANSLUCENT).apply { gravity=Gravity.TOP or Gravity.START }
    private fun remove(view:View?) { if(view!=null) runCatching { manager?.removeViewImmediate(view) } }
    fun close() {
        if(Looper.myLooper()!=Looper.getMainLooper()) { ui.post { close() }; return }
        HandsFreeService.end()
        bound=null
        teachUntil=0L
        previousTap=0
        pendingTap=null
        ui.removeCallbacksAndMessages(null)
        remove(marker);marker=null
        remove(badge);badge=null;manager=null
    }
    fun point(target:GestureTarget,guide:Boolean) {
        val svc=BridgeAccessibilityService.messengerService()
        val rect=android.graphics.Rect(target.rect)
        if(rect.isEmpty) return
        ui.post {
            if(BridgeAccessibilityService.foreground()!=target.pkg || (!guide && bound==null)) return@post
            val wm=svc.getSystemService(WindowManager::class.java) ?: return@post
            manager=wm
            remove(marker)
            val outline=View(svc).apply {
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                background=GradientDrawable().apply {
                    cornerRadius=dp(svc,10).toFloat()
                    setStroke(dp(svc,3),Color.parseColor(if(guide) "#67E3C8" else "#FF995E"))
                    setColor(0x225CE7BD)
                }
            }
            val p=params(rect.width(),rect.height(),true).apply {
                flags=flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                x=rect.left;y=rect.top
            }
            runCatching { wm.addView(outline,p);marker=outline }
            ui.postDelayed({ if(marker===outline) { remove(outline);marker=null } },if(guide) 3800L else 450L)
        }
    }
    fun arm(ctx:Context,thread:String,pkg:String):Boolean {
        if(!active(thread) || PhoneAgent.running || !ActionGate.appEnabled(ctx,pkg)) return false
        teachPackage=pkg
        teachUntil=SystemClock.elapsedRealtime()+20000
        return true
    }
    fun demonstrated(svc:BridgeAccessibilityService,e:AccessibilityEvent) {
        if(!teaching() || e.packageName?.toString()!=teachPackage || e.isPassword) return
        val thread=bound ?: return
        teachUntil=0
        if(PhoneAgent.running || Prefs.accessibilityPaused(svc) || !ActionGate.appEnabled(svc,teachPackage)) return
        val n=e.source ?: return
        if(!n.isClickable || n.isEditable || n.isPassword || !n.isVisibleToUser || n.packageName?.toString()!=teachPackage) return
        val label=(n.contentDescription ?: n.text)?.toString()?.trim().orEmpty()
        if(!EngineRules.validName(label)) { J.toast(svc,"Only simple navigation buttons can be taught.");return }
        val prefs=Vault.prefs(svc,"controls")
        val key="demo:"+thread
        val list=JSONArray(prefs.getString(key,"[]"))
        if(list.length()>=10) { J.toast(svc,"Review your ten steps first."); return }
        list.put(JSONObject().put("pkg",teachPackage).put("label",label))
        prefs.edit().putString(key,list.toString()).apply()
        J.toast(svc,"Step saved for review")
    }
    private val tick=object:Runnable {
        override fun run() {
            val b=badge ?: return
            if(SystemClock.elapsedRealtime()>=until || !BridgeAccessibilityService.isConnected() ||
                Prefs.accessibilityPaused(b.context)) { close();return }
            b.text=when {
                HandsFreeService.live() -> "● Mic on"
                teaching() -> "● Teach"
                ActionGate.paused.value -> "Ⅱ Paused"
                PhoneAgent.running -> "● Working"
                else -> "✦ Live"
            }
            ui.postDelayed(this,400)
        }
    }
    fun start(ctx:Context,thread:String):Boolean {
        close()
        return runCatching {
            val svc=BridgeAccessibilityService.messengerService()
            check(!Prefs.accessibilityPaused(ctx))
            val wm=requireNotNull(svc.getSystemService(WindowManager::class.java))
            val p=params(dp(svc,92),dp(svc,46)).apply { x=dp(svc,12);y=dp(svc,155) }
            p.title="Hermes Live"
            val v=TextView(svc).apply {
                textSize=13f
                gravity=Gravity.CENTER
                contentDescription="Hermes live commands"
                setTextColor(Color.WHITE)
                elevation=dp(svc,7).toFloat()
                background=GradientDrawable().apply {
                    cornerRadius=dp(svc,24).toFloat()
                    setColor(Color.parseColor("#E916222C"))
                    setStroke(dp(svc,1),Color.parseColor("#60EAC1"))
                }
            }
            fun open(voice:Boolean=false,tasks:Boolean=false) {
                if(bound!=thread) return
                HandsFreeService.end()
                val cls=if(tasks) LiveActivity::class.java else LivePromptActivity::class.java
                runCatching { svc.startActivity(Intent(svc,cls).putExtra("thread",thread).putExtra("voice",voice)
                    .putExtra("target",BridgeAccessibilityService.foreground()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)) }
                    .onFailure { J.toast(svc,"Open Live & tasks in Hermes.") }
            }
            var x=0f;var y=0f;var startY=0
            var held=false
            val hold=Runnable { held=true;open(voice=true) }
            v.setOnTouchListener { _,event ->
                val dx=event.rawX-x
                val dy=event.rawY-y
                when(event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        x=event.rawX;y=event.rawY;startY=p.y;held=false
                        ui.postDelayed(hold,540)
                    }
                    MotionEvent.ACTION_MOVE -> if(abs(dx)+abs(dy)>dp(svc,12)) {
                        ui.removeCallbacks(hold)
                        p.y=(startY+dy.toInt()).coerceIn(0,(svc.resources.displayMetrics.heightPixels-p.height).coerceAtLeast(0))
                        runCatching { wm.updateViewLayout(v,p) }
                    }
                    MotionEvent.ACTION_CANCEL -> ui.removeCallbacks(hold)
                    MotionEvent.ACTION_UP -> {
                        ui.removeCallbacks(hold)
                        val now=SystemClock.elapsedRealtime()
                        when {
                            held -> Unit
                            abs(dx)>dp(svc,55) -> open(tasks=true)
                            abs(dy)>dp(svc,12) -> Unit
                            previousTap>0 && now-previousTap<310 -> {
                                pendingTap?.let { ui.removeCallbacks(it) }
                                previousTap=0;ActionGate.stop();close()
                                J.toast(svc,"Stopped. Resume in Live & tasks.")
                            }
                            else -> {
                                previousTap=now
                                val tap=Runnable { open() }
                                pendingTap=tap;ui.postDelayed(tap,315)
                            }
                        }
                    }
                }
                true
            }
            manager=wm
            wm.addView(v,p);badge=v;bound=thread
            until=SystemClock.elapsedRealtime()+900000
            tick.run()
            true
        }.getOrElse { close();false }
    }
}
