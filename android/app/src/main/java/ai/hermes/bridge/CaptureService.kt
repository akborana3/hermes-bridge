package ai.hermes.bridge

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.*
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.*
import android.media.projection.*
import android.os.*
import org.json.JSONObject
import java.io.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** One consent token / one virtual display, as required by Android 14. Never persist consent. */
class CaptureService : Service() {
    companion object {
        @Volatile private var instance: CaptureService? = null
        fun available() = instance != null
        fun screenshot(): JSONObject = (instance ?: error("Grant screenshot consent in app Settings first")).capture()
        fun record(action: String): JSONObject = (instance ?: error("Grant screen capture consent in app Settings first")).video(action)
    }
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private val frameLock = Any()
    private var latestFrame: Image? = null
    private val thread = HandlerThread("capture")
    private lateinit var handler: Handler
    private var width=0; private var height=0; private var density=0
    private var recorder: MediaRecorder? = null
    private var videoFile: File? = null
    override fun onCreate() {
        super.onCreate(); BridgeContextHolder.init(this); thread.start(); handler=Handler(thread.looper)
        val nm=getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("capture","Screen sharing",NotificationManager.IMPORTANCE_LOW))
        val stop=PendingIntent.getService(this,0,Intent(this,CaptureService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
        val notification=Notification.Builder(this,"capture").setContentTitle("Hermes screen sharing").setContentText("Screen may be captured by your paired agent").setSmallIcon(android.R.drawable.ic_menu_camera).addAction(Notification.Action.Builder(null,"Stop",stop).build()).build()
        if(Build.VERSION.SDK_INT>=29) startForeground(2,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) else startForeground(2,notification)
    }
    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        if(intent?.action=="stop") { stopSelf(); return START_NOT_STICKY }
        if(projection!=null) return START_NOT_STICKY
        @Suppress("DEPRECATION") val data=intent?.getParcelableExtra<Intent>("data") ?: run { stopSelf(); return START_NOT_STICKY }
        try {
            val manager=getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection=manager.getMediaProjection(intent.getIntExtra("code",Activity.RESULT_OK),data)
            projection!!.registerCallback(object: MediaProjection.Callback() { override fun onStop() { stopSelf() } },handler)
            val d=resources.displayMetrics; width=d.widthPixels/2*2; height=d.heightPixels/2*2; density=d.densityDpi
            reader=ImageReader.newInstance(width,height,PixelFormat.RGBA_8888,4)
            // Drain continuously so screenshots never return a frame queued minutes ago.
            reader!!.setOnImageAvailableListener({ source ->
                try {
                    val next = source.acquireLatestImage()
                    if(next != null) synchronized(frameLock) { latestFrame?.close(); latestFrame=next }
                } catch (_: IllegalStateException) { }
            },handler)
            display=projection!!.createVirtualDisplay("Hermes",width,height,density,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader!!.surface,null,handler)
            instance=this
        } catch(e:Exception) { stopSelf() }
        return START_NOT_STICKY
    }
    @Synchronized private fun capture(): JSONObject {
        check(recorder==null) { "Stop screen recording before taking screenshots" }
        check(reader != null) { "screen consent expired" }
        var copy: Bitmap?=null
        val deadline=SystemClock.elapsedRealtime()+4000
        while(copy==null && SystemClock.elapsedRealtime()<deadline) {
            copy=synchronized(frameLock) {
                latestFrame?.let { frame ->
                    val plane=frame.planes[0]
                    val padded=width+(plane.rowStride-plane.pixelStride*width)/plane.pixelStride
                    val bitmap=Bitmap.createBitmap(padded,height,Bitmap.Config.ARGB_8888)
                    plane.buffer.rewind(); bitmap.copyPixelsFromBuffer(plane.buffer)
                    val cropped=Bitmap.createBitmap(bitmap,0,0,width,height)
                    if(cropped!==bitmap) bitmap.recycle()
                    cropped
                }
            }
            if(copy==null) Thread.sleep(60)
        }
        val bitmap=copy ?: error("No screen frame available; screen may be locked")
        try {
            val out=ByteArrayOutputStream(); bitmap.compress(Bitmap.CompressFormat.JPEG,80,out)
            return JSONObject().put("base64",PhoneFiles.encode(out.toByteArray())).put("mime","image/jpeg").put("width",width).put("height",height)
        } finally { bitmap.recycle() }
    }
    @Synchronized private fun video(action: String): JSONObject {
        when(action) {
            "start" -> {
                check(recorder==null) { "already recording" }
                synchronized(frameLock) { latestFrame?.close(); latestFrame=null }
                videoFile=File(cacheDir,"screen.mp4")
                @Suppress("DEPRECATION") val r=MediaRecorder()
                try {
                    r.setVideoSource(MediaRecorder.VideoSource.SURFACE); r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    r.setVideoEncoder(MediaRecorder.VideoEncoder.H264); r.setVideoSize(width,height); r.setVideoFrameRate(24)
                    r.setVideoEncodingBitRate(2_000_000); r.setMaxFileSize(14L*1024*1024); r.setMaxDuration(55000); r.setOutputFile(videoFile!!.path)
                    r.prepare(); display!!.surface=r.surface; r.start(); recorder=r
                    r.setOnInfoListener { _,what,_ -> if(what==MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED || what==MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) handler.post { try { video("finish") } catch(_:Exception) {} } }
                    return JSONObject().put("recording",true).put("maxDurationMs",55000)
                } catch(e:Exception) { r.release(); display?.surface=reader?.surface; throw e }
            }
            "stop", "finish" -> {
                recorder?.let { r -> try { r.stop() } finally { r.release(); recorder=null; display?.surface=reader?.surface } }
                val f=videoFile ?: error("no recording")
                if(action=="finish") return JSONObject().put("recording",false)
                return JSONObject().put("recording",false).put("width",width).put("height",height).put("mime","video/mp4").put("size",f.length()).put("base64",PhoneFiles.encode(f.readBytes()))
            }
            "status" -> return JSONObject().put("recording",recorder!=null)
            else -> error("screen_record action must be start, stop or status")
        }
    }
    override fun onDestroy() {
        instance=null; try { recorder?.stop() } catch(_:Exception) {}; recorder?.release(); recorder=null
        display?.release(); synchronized(frameLock) { latestFrame?.close(); latestFrame=null; reader?.close(); reader=null }; projection?.stop(); projection=null; thread.quitSafely(); super.onDestroy()
    }
    override fun onBind(i: Intent?): IBinder?=null
}

/** Started only by a visible consent button, never silently from a background command. */
class MicrophoneService : Service() {
    companion object { @Volatile var ready=false }
    override fun onCreate() {
        super.onCreate(); BridgeContextHolder.init(this)
        val nm=getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("microphone","Microphone access",NotificationManager.IMPORTANCE_LOW))
        val stop=PendingIntent.getService(this,0,Intent(this,MicrophoneService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
        val n=Notification.Builder(this,"microphone").setContentTitle("Hermes microphone enabled").setContentText("Your paired agent may record audio").setSmallIcon(android.R.drawable.ic_btn_speak_now).addAction(Notification.Action.Builder(null,"Stop",stop).build()).build()
        if(Build.VERSION.SDK_INT>=30) startForeground(3,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(3,n)
        ready=true
    }
    override fun onStartCommand(i: Intent?,f:Int,s:Int):Int { if(i?.action=="stop") stopSelf(); return START_NOT_STICKY }
    override fun onDestroy() { ready=false; try { Microphone.stop() } catch(_:Exception) {}; super.onDestroy() }
    override fun onBind(i:Intent?):IBinder?=null
}

object Microphone {
    @Volatile private var active=false
    private var worker: Thread?=null
    private var file:File?=null
    @Volatile private var failure:String?=null
    private var started=0L
    @Synchronized fun start(p:JSONObject):JSONObject {
        check(MicrophoneService.ready) { "Enable microphone consent in Settings first" }
        check(!active && !BridgeRuntime.listening) { "microphone busy" }
        val ctx=BridgeContextHolder.context!!
        val rate=16000; val min=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
        val r=AudioRecord(MediaRecorder.AudioSource.MIC,rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,min.coerceAtLeast(4096)*2)
        check(r.state==AudioRecord.STATE_INITIALIZED) { "microphone initialization failed" }
        file=File(ctx.cacheDir,"microphone.wav"); failure=null
        val duration=p.optLong("durationMs",60000).coerceIn(1000,120000)
        r.startRecording(); active=true; started=SystemClock.elapsedRealtime()
        worker=Thread {
            try {
                RandomAccessFile(file,"rw").use { out ->
                    out.setLength(0); out.write(ByteArray(44)); val b=ByteArray(4096)
                    while(active && SystemClock.elapsedRealtime()-started<duration) {
                        val count=r.read(b,0,b.size); check(count>=0) { "audio read failed: $count" }
                        if(count>0) out.write(b,0,count)
                    }
                    val size=(out.length()-44).toInt(); out.seek(0)
                    fun le(v:Int) { out.write(v and 255); out.write((v ushr 8) and 255); out.write((v ushr 16) and 255); out.write((v ushr 24) and 255) }
                    fun short(v:Int) { out.write(v and 255); out.write((v ushr 8) and 255) }
                    out.writeBytes("RIFF"); le(size+36); out.writeBytes("WAVEfmt "); le(16); short(1); short(1); le(rate); le(rate*2); short(2); short(16); out.writeBytes("data"); le(size)
                }
            } catch(e:Exception) { failure=e.message ?: "recording failed" }
            finally { try { r.stop() } catch(_:Exception) {}; r.release(); active=false }
        }.also { it.start() }
        return status()
    }
    @Synchronized fun stop():JSONObject { active=false; worker?.join(3000); check(worker?.isAlive!=true) { "microphone still stopping" }; return status() }
    fun status()=JSONObject().put("recording",active).put("size",file?.length() ?: 0).put("error",failure ?: JSONObject.NULL)
    fun fetch():JSONObject { check(!active) { "stop recording first" }; check(failure==null) { failure!! }; val f=file ?: error("no recording"); return JSONObject().put("base64",PhoneFiles.encode(f.readBytes())).put("mime","audio/wav").put("size",f.length()) }
}

/** Backwards-compatible facade. Actual synthesis lives in [VoiceEngine]. */
object SpeechOutput {
    /** Prime the engine (network client + system-TTS fallback) on main. */
    fun init() { VoiceEngine.init() }

    /** True while a request is speaking; drives the orb/UI state. */
    val speaking: Boolean get() = VoiceEngine.speaking

    /**
     * Speak through the network voice engine (system TTS fallback per
     * voice_cfg/system_fallback). [muted] optionally forces audio off for THIS
     * call without touching the shared one-shot mute flag (race-free; used by
     * PhoneAgent). null = legacy behaviour, consume BridgeRuntime.muteNextSpeak.
     */
    fun speak(text: String, muted: Boolean? = null) {
        val ctx = BridgeContextHolder.context ?: error("app context unavailable")
        VoiceEngine.speak(text, ctx, mutedOverride = muted)
    }

    fun stop() { VoiceEngine.stop() }
}
