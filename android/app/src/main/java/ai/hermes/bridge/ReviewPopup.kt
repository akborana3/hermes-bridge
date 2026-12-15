package ai.hermes.bridge

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*

/** All view work is on the main thread. A popup can only resolve its own live local request. */
internal object ReviewPopup {
    private val main = Handler(Looper.getMainLooper())
    private var visible: Pair<String, View>? = null
    private const val alert = 8821
    fun show(ctx: Context,id:String,thread:String,title:String,source:String,body:String,sessionOption:Boolean) {
        val app=ctx.applicationContext
        main.post {
            if (!ActionGate.pending(id) || ChatState.openThread==thread) return@post
            val shown=Settings.canDrawOverlays(app) && runCatching {
                val wm=app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val density=app.resources.displayMetrics.density
                fun dp(n:Int)=(n*density).toInt()
                val maxWidth=minOf(app.resources.displayMetrics.widthPixels-dp(24),dp(400))
                val panel=LinearLayout(app).apply {
                    orientation=LinearLayout.VERTICAL
                    background=GradientDrawable().apply {
                        cornerRadius=dp(22).toFloat()
                        setColor(Color.rgb(21,26,36))
                        setStroke(dp(1),Color.rgb(92,77,64))
                    }
                    setPadding(dp(18),dp(14),dp(18),dp(14))
                    elevation=dp(10).toFloat()
                }
                fun line(content:String,size:Float,color:Int)=TextView(app).apply {
                    text=content; textSize=size; setTextColor(color)
                    setPadding(0,dp(3),0,dp(3))
                }
                panel.addView(line("HERMES   •   REVIEW",12f,Color.rgb(255,177,87)))
                panel.addView(line(title,18f,Color.WHITE))
                panel.addView(line(source,12f,Color.LTGRAY))
                val details=ScrollView(app).apply {
                    addView(line(body,15f,Color.WHITE))
                    isVerticalScrollBarEnabled=true
                }
                panel.addView(details,LinearLayout.LayoutParams(-1,minOf(dp(96),app.resources.displayMetrics.heightPixels/6)))
                val all=CheckBox(app).apply {
                    text="Approve all · this chat, 15 min"
                    textSize=14f; setTextColor(Color.WHITE)
                    filterTouchesWhenObscured=true
                }
                if(sessionOption) panel.addView(all)
                val buttons=LinearLayout(app)
                fun button(allow:Boolean)=Button(app).apply {
                    text=if (allow) "Allow" else "Deny"
                    isAllCaps=false
                    filterTouchesWhenObscured=true
                    setTextColor(if(allow) Color.BLACK else Color.WHITE)
                    background=GradientDrawable().apply {
                        setColor(if(allow) Color.rgb(255,154,68) else Color.rgb(55,63,80))
                        cornerRadius=dp(20).toFloat()
                    }
                    setOnClickListener {
                        if (visible?.first==id) {
                            hide(app,id)
                            ActionGate.decide(id,allow,allow && sessionOption && all.isChecked)
                        }
                    }
                }
                buttons.addView(button(false),LinearLayout.LayoutParams(0,dp(46),1f))
                buttons.addView(button(true),LinearLayout.LayoutParams(0,dp(46),1f).apply { marginStart=dp(10) })
                panel.addView(buttons)
                val params=WindowManager.LayoutParams(maxWidth,WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SECURE,
                    PixelFormat.TRANSLUCENT).apply {
                    gravity=Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    y=dp(18)
                    setTitle("Hermes approval")
                }
                check(visible==null)
                wm.addView(panel,params)
                visible=id to panel
            }.isSuccess
            if(!shown) runCatching {
                val nm=app.getSystemService(NotificationManager::class.java) ?: return@runCatching
                nm.createNotificationChannel(NotificationChannel("reviews","Task approvals",NotificationManager.IMPORTANCE_HIGH))
                val open=Intent(app,ComposeChatActivity::class.java).putExtra("thread",thread)
                val content=PendingIntent.getActivity(app,alert,open,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                nm.notify(alert,Notification.Builder(app,"reviews").setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .setContentTitle("Hermes needs your approval").setContentText("Tap to review this task in chat.")
                    .setContentIntent(content).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).build())
            }
        }
    }
    fun dismiss(ctx:Context,id:String) {
        main.post { hide(ctx.applicationContext,id) }
    }
    private fun hide(ctx:Context,id:String) {
        visible?.takeIf { it.first==id }?.let {
            runCatching { (ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeViewImmediate(it.second) }
            visible=null
        }
        ctx.getSystemService(NotificationManager::class.java)?.cancel(alert)
    }
}
