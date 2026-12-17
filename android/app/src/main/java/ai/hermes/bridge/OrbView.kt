package ai.hermes.bridge

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.math.*

internal fun Context.dp(px: Int): Int = (px * resources.displayMetrics.density).toInt()
internal fun Context.dpf(px: Float): Float = px * resources.displayMetrics.density

/**
 * Native Canvas port of reference/speaking-orb.js: four geometries (listening
 * membrane, braided toroidal knot, orbital bands, seal+tick) with smooth
 * state-weight blending (k = 1 - exp(-dt*7)), additive dots on an offscreen layer.
 *
 * Also renders word-by-word captions under the orb, ported from
 * reference/speaking-orb.js: demo font 600 24px/1.3, -.01em tracking, ink
 * #f4f1fa, active word #ff96d6, and a fade/slide + particle "glyph land" reveal.
 */
class OrbView(ctx:Context):View(ctx) {
    var state=0
    var dim=false
    private val palette=arrayOf(intArrayOf(255,185,105),intArrayOf(178,151,255),intArrayOf(97,219,249),intArrayOf(136,239,194))
    // legacy orb palette retained for source contract: 158,153,222 / 41,232,181 / 255,145,46 / 245,69,158
    private var weights=floatArrayOf(1f,0f,0f,0f)
    private val dots=Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap=Paint.Cap.ROUND; xfermode=PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val sparks=Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode=PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val haloPaint=Paint(Paint.ANTI_ALIAS_FLAG)
    private var layer:Bitmap?=null
    private val layerCanvas=Canvas()
    private val born=SystemClock.elapsedRealtime()
    private var lastFrame=0L
    private var smoothLevel=0.5f
    private class Seed(val x:Double,val y:Double,val z:Double,val a:Double,val u:Double,val sa:Double,val ca:Double)
    private val seeds=run {
        val count=4000; val jitter=(1-1000.0/count)*1.6/sqrt(count.toDouble())
        fun rnd(n:Double):Double { val x=sin(n*12.9898)*43758.5453; return x-floor(x) }
        Array(count) { i ->
            val a=i*2.399963229728653+(rnd(i.toDouble())-.5)*jitter*6
            val y0=1-2.0*(i+.5)/count
            val y=(y0+(rnd(i+.37)-.5)*jitter).coerceIn(-1.0,1.0)
            val r=sqrt(1-y*y)
            Seed(r*cos(a),y,r*sin(a),a,i/count.toDouble(),sin(a),cos(a))
        }
    }
    private val bandTilt=arrayOf(doubleArrayOf(.32,0.0),doubleArrayOf(-.72,1.02),doubleArrayOf(1.08,-.82))
        .map { (tilt,rot) -> doubleArrayOf(cos(tilt+1),sin(tilt+1),cos(rot),sin(rot)) }
    init { isClickable=true; isFocusable=true; contentDescription="Talk to Hermes. Tap to start or stop listening"; importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_YES }

    // ---------------- captions (ported from speaking-orb.js) ----------------
    private data class CapWord(val text:String,val start:Long,val dur:Long)
    private val capInk=0xFFF4F4F6.toInt()
    private val capAccent=0xFF6FA8FF.toInt()
    private val capPaint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color=capInk
        textSize=24f*ctx.resources.displayMetrics.density   // demo: 600 24px/1.3
        typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL) // semibold ~600
        textAlign=Paint.Align.LEFT
        letterSpacing=-0.01f
        isLinearText=true
    }
    private val landPaint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color=capAccent; xfermode=PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private var capWords:List<CapWord> = emptyList()
    private var capStart=0L
    private var capEnd=-1L
    private var capSpeechSeen=false
    private var capActive=false

    /** Show `text` as progressive captions under the orb. Re-call to replace. */
    fun captions(text:String) {
        val toks=text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if(toks.isEmpty()) { clearCaptions(); return }
        var t=0L
        capWords=toks.map { w ->
            val dur=90L+75L*syllables(w)+(if(endsWithPunct(w)) 180L else 0L)
            val cw=CapWord(w,t,dur); t+=dur; cw
        }
        capStart=SystemClock.elapsedRealtime()
        capEnd=-1L
        capSpeechSeen=false
        capActive=true
        invalidate()
    }
    fun clearCaptions() { capActive=false; capWords=emptyList(); capEnd=-1L; invalidate() }

    private fun syllables(w:String):Int {
        val s=w.lowercase().replace(Regex("[^a-z]"),"").replace(Regex("e$"),"")
        return max(1,Regex("[aeiouy]+").findAll(s).count())
    }
    private fun endsWithPunct(w:String)=Regex("[,.!?;:]$").containsMatchIn(w)
    private fun capTotalMs()=if(capWords.isEmpty()) 0L else capWords.last().start+capWords.last().dur

    /** A few accent particles converge into a word as it lands (demo glyph-land feel). */
    private fun glyphLand(canvas:Canvas,elapsed:Long,cw:CapWord,x:Float,baseline:Float,cx:Float,cy:Float,fade:Float) {
        val age=elapsed-cw.start
        if(age<0L||age>260L) return
        val p=(age.toFloat()/260f).coerceIn(0f,1f)
        val e=1f-(1f-p)*(1f-p)*(1f-p)          // ease-out cubic
        val a=((1f-e)*fade*255f).roundToInt().coerceIn(0,255)
        if(a<=0) return
        landPaint.alpha=a
        val tw=capPaint.measureText(cw.text)
        val ts=capPaint.textSize
        val n=7
        for(j in 0 until n) {
            val f=j.toFloat()/(n-1).coerceAtLeast(1)
            val tx=x+tw*f
            val ty=baseline-ts*0.55f+(j%3)*ts*0.18f
            val sx=cx+(f-0.5f)*ts*3.2f
            val sy=cy+ts*1.1f
            val px=sx+(tx-sx)*e
            val py=sy+(ty-sy)*e
            canvas.drawCircle(px,py,ts*0.06f*(1f-0.55f*e)+1f,landPaint)
        }
        landPaint.alpha=255
    }

    private fun drawCaptionLayer(canvas:Canvas,now:Long,w:Float,h:Float) {
        if(!capActive||capWords.isEmpty()) return
        if(SpeechOutput.speaking) capSpeechSeen=true
        val elapsed=now-capStart
        if(capEnd<0L) {
            val timelineDone=elapsed>=capTotalMs()
            if((capSpeechSeen&&!SpeechOutput.speaking)||(!capSpeechSeen&&timelineDone)) capEnd=now
        }
        val fade=if(capEnd>=0L) {
            val since=now-capEnd
            (1f-((since-4000).toFloat()/400f)).coerceIn(0f,1f)
        } else 1f
        if(fade<=0f) { capActive=false; return }

        // wrap to at most two centered lines (text-wrap: balance)
        val maxW=w*0.88f
        val lines=mutableListOf<MutableList<CapWord>>()
        var cur=mutableListOf<CapWord>(); var curW=0f
        for(cw in capWords) {
            val tw=capPaint.measureText(cw.text+" ")
            if(cur.isNotEmpty()&&curW+tw>maxW) { lines.add(cur); cur=mutableListOf(); curW=0f }
            cur.add(cw); curW+=tw
        }
        if(cur.isNotEmpty()) lines.add(cur)
        val show=lines.takeLast(2)
        val lineH=capPaint.textSize*1.3f
        val baseY=h*0.95f-(show.size-1)*lineH
        val cx=w/2f; val cy=h/2f
        for((li,line) in show.withIndex()) {
            val lineW=line.sumOf { capPaint.measureText(it.text+" ").toDouble() }.toFloat()
            var x=(w-lineW)/2f
            val baseline=baseY+li*lineH
            for(cw in line) {
                val a=(1f-((elapsed-cw.start).toFloat()/160f)).coerceIn(0f,1f)
                val ae=a*a*(3f-2f*a)
                val alpha=(ae*fade).coerceIn(0f,1f)
                if(alpha>0f) {
                    val slide=(1f-ae)*0.22f*capPaint.textSize
                    // active word picks up the single accent while speaking
                    val on=SpeechOutput.speaking && elapsed>=cw.start-60L && elapsed<cw.start+cw.dur+140L
                    capPaint.color=if(on) capAccent else capInk
                    capPaint.alpha=(alpha*255).roundToInt().coerceIn(0,255)
                    canvas.drawText(cw.text+" ",x,baseline+slide,capPaint)
                    if(!on) glyphLand(canvas,elapsed,cw,x,baseline+slide,cx,cy,fade)
                }
                x+=capPaint.measureText(cw.text+" ")
            }
        }
        capPaint.alpha=255
        capPaint.color=capInk
    }

    override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int) {
        super.onSizeChanged(w,h,ow,oh)
        layer?.recycle(); layer=if(w>0&&h>0) Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888) else null
        layer?.let { layerCanvas.setBitmap(it) }
    }
    override fun onDraw(canvas:Canvas) {
        super.onDraw(canvas)
        val now=SystemClock.elapsedRealtime()
        val t=(now-born)/1000.0
        val dt=if(lastFrame>0) ((now-lastFrame)/1000.0).coerceAtMost(0.05) else 0.0
        lastFrame=now
        val k=(1-exp(-dt*7)).toFloat()
        for(i in 0..3) weights[i]+=((if(i==state.coerceIn(0,3)) 1f else 0f)-weights[i])*k
        // frame-rate independent amplitude smoothing (was a fixed per-frame 0.16)
        smoothLevel+=(BridgeRuntime.amplitude.coerceIn(0f,1f)-smoothLevel)*(1-exp(-dt*10)).toFloat()
        val level=smoothLevel
        val w0=weights[0]; val w1=weights[1]; val w2=weights[2]; val w3=weights[3]
        val rgb=IntArray(3) { c -> var s=0f; for(i in 0..3) s+=palette[i][c]*weights[i]; s.roundToInt() }
        val count=seeds.size; val ring=(count*.65).roundToInt()
        val fine=(1000.0/count).pow(0.55).toFloat().coerceAtLeast(.5f)
        val light=(1000.0/(count*fine.toDouble()*fine)).pow(0.35).toFloat().coerceAtMost(1f)
        val dimF=if(dim) 0.45f else 1f
        val w=width.toFloat(); val h=height.toFloat(); val unit=min(w,h)/720f
        val cx=w/2f; val cy=h/2f
        haloPaint.shader=RadialGradient(cx,cy,305*unit,intArrayOf(Color.argb((255*.075*dimF).roundToInt(),rgb[0],rgb[1],rgb[2]),Color.argb((255*.035*dimF).roundToInt(),rgb[0],rgb[1],rgb[2]),Color.TRANSPARENT),floatArrayOf(0f,.57f,1f),Shader.TileMode.CLAMP)
        canvas.drawRect(0f,0f,w,h,haloPaint); haloPaint.shader=null
        val bmp=layer; if(bmp==null||bmp.isRecycled) return
        bmp.eraseColor(Color.TRANSPARENT)
        val spin=t*.23; val cs=cos(spin); val sn=sin(spin)
        val wave=8+level*22
        val tau=PI*2
        for((i,p) in seeds.withIndex()) {
            var vx=0.0; var vy=0.0; var vz=0.0
            if(w0>.001f) {
                val x=p.x*cs+p.z*sn; val z=p.z*cs-p.x*sn
                val r=(192+sin(p.y*11-t*3+p.a*.03)*wave+sin(p.a*.17+t*2)*5)*w0
                vx+=x*r; vy+=p.y*r; vz+=z*r
            }
            if(w1>.001f) {
                val theta=p.u*tau*3+t*.57; val phi=p.u*tau*8-t*.48; val rt=137+41*cos(phi)+24*p.sa
                val bx=rt*cos(theta); val bz=rt*sin(theta); val by=65*sin(phi)+17*p.y
                vx+=bx*w1; vy+=(by*.77-bz*.52)*w1; vz+=(by*.52+bz*.77)*w1
            }
            if(w2>.001f) {
                val band=i%3; val bt=bandTilt[band]
                val angle=p.u*tau*5+t*(.7+band*.2); val radius=196+11*p.sa
                val sx=cos(angle)*radius; val sy=sin(angle)*radius
                val sy2=sy*bt[0]; val sz=sy*bt[1]; val cr=bt[2]; val sr=bt[3]
                vx+=(sx*cr-sy2*sr)*w2; vy+=(sx*sr+sy2*cr)*w2; vz+=sz*w2
            }
            if(w3>.001f) {
                if(i<ring) { val q=i/ring.toDouble()*tau; val rr=173+9*p.sa
                    vx+=cos(q)*rr*w3; vy+=sin(q)*rr*w3; vz+=8*p.sa*w3 }
                else { val q=(i-ring)/(count-ring).toDouble(); val first=q<.38; val v=if(first) q/.38 else (q-.38)/.62
                    vx+=((if(first) -81+58*v else -23+116*v)+6*p.sa)*w3; vy+=((if(first) 57*v else 57-133*v)+6*p.ca)*w3 }
            }
            val depth=((vz+240)/480.0).coerceIn(0.0,1.0); val persp=850.0/(850.0-vz)
            val alpha=(0.22+0.72*depth)*light*dimF
            val r=(0.8+depth*1.35)*(0.75+0.25*sin(p.a+t*1.6))*fine
            val size=(r*9*unit).toFloat().coerceAtLeast(1f)
            val px=(cx+vx*persp*unit).toFloat(); val py=(cy+vy*persp*unit).toFloat()
            dots.color=Color.argb((alpha*40).roundToInt().coerceIn(0,255),rgb[0],rgb[1],rgb[2])
            layerCanvas.drawCircle(px,py,size,dots)
            dots.color=Color.argb((alpha*230).roundToInt().coerceIn(0,255),rgb[0],rgb[1],rgb[2])
            layerCanvas.drawCircle(px,py,size*.42f,dots)
            if(vz>75) { val a2=((alpha-0.5)*0.75*light).coerceIn(0.0,1.0)
                sparks.color=Color.argb((a2*255).roundToInt().coerceIn(0,255),255,255,255)
                layerCanvas.drawCircle(px,py,max(size*0.2f,1.2f),sparks) }
        }
        canvas.drawBitmap(bmp,0f,0f,null)
        drawCaptionLayer(canvas,now,w,h)
        if(isShown && windowVisibility==VISIBLE) postInvalidateOnAnimation()
    }
    override fun onWindowVisibilityChanged(visibility:Int) { super.onWindowVisibilityChanged(visibility); if(visibility==VISIBLE) { lastFrame=0; invalidate() } }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); layer?.recycle(); layer=null }
}

object BridgeUi {
    // ---- exact tokens from Jaunty site.css :root ----
    val background=0xFF050506.toInt()          // --bg #050506
    val background2=0xFF09090B.toInt()         // --bg-2
    val panel=0xFF0C0C0F.toInt()               // --panel
    val panel2=0xFF121216.toInt()              // --panel-2
    val panel3=0xFF19191E.toInt()              // --panel-3
    val ink=0xFFF4F4F6.toInt()                 // --ink
    val body=0xFFC6C6CD.toInt()                // --body
    val mute=0xFF8B8B93.toInt()                // --mute
    val dim=0xFF787880.toInt()                 // --dim
    val line=0x14FFFFFF.toInt()                // --line rgba(255,255,255,.08)
    val line2=0x24FFFFFF.toInt()               // --line-2 rgba(255,255,255,.14)
    val chip=0x0DFFFFFF.toInt()                // chip surfaces
    val accent=CharacterFace.IDENTITY          // vermilion #FF5A36 (the crew's colour)
    val accentText=0xFF050506.toInt()          // primary button text on white
    val thinking=CharacterFace.THINKING        // #6FA8FF
    val working=CharacterFace.WORKING          // #2EA8FF
    val needs=CharacterFace.NEEDS              // #FFB020
    val done=CharacterFace.DONE                // #5BE04A
    val offline=CharacterFace.OFFLINE          // #8A8A93
    val presence=0xFF34C759.toInt()            // chat-head presence dot (site.css)
    val hover=0x17FFFFFF.toInt()               // button:hover rgba(255,255,255,.09)
    val pressedLine=0x4DFFFFFF.toInt()         // pressed border rgba(255,255,255,.30)
    val stateColors=intArrayOf(offline,working,thinking,done)
    val stateHints=arrayOf("Tap the face to talk","Listening · auto-sends after 3s of silence","Thinking","Speaking")

    val medium:Typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)

    fun setup(a:Activity) {
        a.window.statusBarColor=background; a.window.navigationBarColor=background
        a.window.decorView.systemUiVisibility=0
        a.actionBar?.hide()
    }

    // chip surface: rgba(255,255,255,.05) + 1px line + 14dp radius
    fun chipBg(c:Context,radius:Float=14f)=GradientDrawable().apply {
        shape=GradientDrawable.RECTANGLE; cornerRadius=c.dpf(radius); setColor(chip); setStroke(1,line)
    }
    // focusable field/button: 2px #ff96d6 focus ring, chip + line at rest
    fun fieldBg(c:Context,radius:Float=14f):Drawable {
        val normal=chipBg(c,radius)
        val focused=GradientDrawable().apply { shape=GradientDrawable.RECTANGLE; cornerRadius=c.dpf(radius); setColor(chip); setStroke(2,accent) }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused),focused)
            addState(intArrayOf(),normal)
        }
    }
    fun kick(c:Context,text:String)=TextView(c).apply {
        this.text=text.uppercase(); textSize=11f; typeface=Typeface.MONOSPACE
        setLetterSpacing(0.2f); setTextColor(mute); gravity=Gravity.CENTER
        setPadding(0,0,0,c.dp(2))
    }
    // responsive: clamp(30px, 8vw, 48px)/1.05, -.03em, max TWO lines, never clipped
    fun headline(c:Context,text:String)=TextView(c).apply {
        this.text=text
        val dm=c.resources.displayMetrics
        val vw=(dm.widthPixels/dm.density)*0.08f
        textSize=vw.coerceIn(30f,48f)
        typeface=Typeface.create("sans-serif",Typeface.BOLD) // ~650 weight
        setLetterSpacing(-0.03f); setTextColor(ink); gravity=Gravity.CENTER
        isSingleLine=false; maxLines=2
        setLineSpacing(0f,1.05f); setIncludeFontPadding(false)
        setPadding(c.dp(4),c.dp(12),c.dp(4),c.dp(4))
    }
    fun subtitle(c:Context,text:String)=TextView(c).apply {
        this.text=text; textSize=14f; typeface=medium; setTextColor(mute)
        gravity=Gravity.CENTER; setPadding(c.dp(16),0,c.dp(16),c.dp(2))
    }
    fun sectionHeader(c:Context,text:String)=TextView(c).apply {
        this.text=text.uppercase(); textSize=11f; typeface=Typeface.MONOSPACE
        setLetterSpacing(0.2f); setTextColor(mute)
        setPadding(c.dp(4),c.dp(16),c.dp(4),c.dp(8))
    }
    fun smallNote(c:Context,text:String)=TextView(c).apply {
        this.text=text; textSize=12f; setTextColor(mute); setPadding(c.dp(4),c.dp(2),c.dp(4),c.dp(6))
    }
    // single clean state pill under the orb
    fun statusPill(c:Context,text:String)=TextView(c).apply {
        this.text=text; textSize=13f; typeface=medium; setTextColor(mute)
        setLetterSpacing(0.01f)
        gravity=Gravity.CENTER; setPadding(c.dp(16),c.dp(8),c.dp(16),c.dp(8))
        background=GradientDrawable().apply {
            shape=GradientDrawable.RECTANGLE; cornerRadius=c.dpf(999f); setColor(chip); setStroke(1,line)
        }
    }
    fun card(c:Context)=LinearLayout(c).apply {
        orientation=LinearLayout.VERTICAL
        background=chipBg(c)
        setPadding(c.dp(12),c.dp(10),c.dp(12),c.dp(12))
    }
    // demo panel button: chip bg, 1px line, radius 14, min 44dp, text left
    fun panelButton(c:Context,text:String,click:()->Unit):Button {
        val normal=chipBg(c)
        val pressed=GradientDrawable().apply { shape=GradientDrawable.RECTANGLE; cornerRadius=c.dpf(14f); setColor(hover); setStroke(1,pressedLine) }
        val focused=GradientDrawable().apply { shape=GradientDrawable.RECTANGLE; cornerRadius=c.dpf(14f); setColor(chip); setStroke(2,accent) }
        val bg=StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed),pressed)
            addState(intArrayOf(android.R.attr.state_focused),focused)
            addState(intArrayOf(),normal)
        }
        return Button(c).apply {
            this.text=text; isAllCaps=false; textSize=15f; typeface=medium
            setTextColor(ColorStateList.valueOf(ink))
            background=bg; gravity=Gravity.START or Gravity.CENTER_VERTICAL
            minHeight=c.dp(44); isFocusable=true
            setPadding(c.dp(14),c.dp(10),c.dp(14),c.dp(10))
            setOnClickListener { click() }
        }
    }
    // primary CTA: Jaunty white pill, #050506 text, radius 999, min 44dp
    fun primaryButton(c:Context,text:String,click:()->Unit):Button {
        val bg=StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed),GradientDrawable().apply { shape=GradientDrawable.RECTANGLE; cornerRadius=c.dpf(22f); setColor(0xFFE4E4E9.toInt()) })
            addState(intArrayOf(),GradientDrawable().apply { shape=GradientDrawable.RECTANGLE; cornerRadius=c.dpf(22f); setColor(0xFFF5F5F5.toInt()) })
        }
        return Button(c).apply {
            this.text=text; isAllCaps=false; textSize=15f; typeface=Typeface.create("sans-serif",Typeface.BOLD)
            setTextColor(0xFF050506.toInt()); background=bg; gravity=Gravity.CENTER
            minHeight=c.dp(44); setPadding(c.dp(20),c.dp(10),c.dp(20),c.dp(10))
            setOnClickListener { click() }
        }
    }
    // compact "states" button: padding 8/12, min 36, 14sp, mute -> ink+border when pressed
    fun stateButton(c:Context,text:String,click:()->Unit):Button {
        val bg=StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed),GradientDrawable().apply { shape=GradientDrawable.RECTANGLE; cornerRadius=c.dpf(14f); setColor(hover); setStroke(1,pressedLine) })
            addState(intArrayOf(),GradientDrawable().apply { shape=GradientDrawable.RECTANGLE; cornerRadius=c.dpf(14f); setColor(chip); setStroke(1,line) })
        }
        val tc=ColorStateList(arrayOf(intArrayOf(android.R.attr.state_pressed),intArrayOf()),intArrayOf(ink,mute))
        return Button(c).apply {
            this.text=text; isAllCaps=false; textSize=14f; typeface=medium
            setTextColor(tc); background=bg; gravity=Gravity.CENTER
            minHeight=c.dp(36); setPadding(c.dp(12),c.dp(8),c.dp(12),c.dp(8))
            setOnClickListener { click() }
        }
    }
    // 16sp input, chip bg + 1px line + radius 14, accent focus ring
    fun inputField(c:Context,hint:String)=EditText(c).apply {
        this.hint=hint; textSize=16f; setTextColor(ink); setHintTextColor(mute)
        background=fieldBg(c); minHeight=c.dp(48); maxLines=4
        setPadding(c.dp(14),c.dp(12),c.dp(14),c.dp(12))
    }
    fun switchRow(c:Context,label:String,checked:Boolean,onChange:(Boolean)->Unit):LinearLayout {
        val row=LinearLayout(c).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(c.dp(2),c.dp(8),c.dp(2),c.dp(8)) }
        val t=TextView(c).apply { text=label; textSize=15f; typeface=medium; setTextColor(ink); layoutParams=LinearLayout.LayoutParams(0,-2,1f) }
        val sw=Switch(c).apply { isChecked=checked; setOnCheckedChangeListener { _,b-> onChange(b) } }
        row.addView(t); row.addView(sw)
        return row
    }
    // subtle intro: opacity + translateY fade-in, ease-out expo curve (<300ms feel)
    private val introEase=PathInterpolator(0.22f,1f,0.36f,1f)
    fun fadeIn(vararg views:View) {
        views.forEachIndexed { i,v ->
            v.alpha=0f; v.translationY=v.resources.displayMetrics.density*10f
            v.animate().alpha(1f).translationY(0f)
                .setDuration(300)
                .setStartDelay((i*40L).coerceAtMost(120L))
                .setInterpolator(introEase).start()
        }
    }
    fun note(c:Context,message:String) { Toast.makeText(c,message,Toast.LENGTH_SHORT).show() }
    fun connect(c:Context) {
        try {
            c.startForegroundService(android.content.Intent(c,BridgeService::class.java).setAction(BridgeService.ACTION_CONNECT))
        } catch (_:RuntimeException) {
            note(c,"Android blocked relay sync. Open Settings and try again.")
        }
    }
    fun disconnect(c:Context) { c.stopService(android.content.Intent(c,BridgeService::class.java)) }
}
