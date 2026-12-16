package ai.hermes.bridge

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.*
import android.speech.*
import org.json.JSONObject
import java.util.concurrent.Executors

/** Two-minute owner-started voice window, separate from relay capture. No stored recordings. */
class HandsFreeService:Service() {
    companion object {
        private const val NOTIFICATION=872
        private var current:HandsFreeService?=null
        fun live()=current!=null
        fun end() { current?.shutdown() }
    }
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    private var mic:SpeechRecognizer?=null
    private var thread=""
    private var expires=0L
    private var misses=0
    private var rounds=0
    @Volatile private var opening=false
    @Volatile private var closed=false
    private fun permitted():Boolean {
        return !closed && LiveBubble.active(thread) && SystemClock.elapsedRealtime()<expires &&
            AssistantTools.allowed(this,Manifest.permission.RECORD_AUDIO) &&
            !Vault.prefs(this,"controls").getBoolean("chatOnly:$thread",false) &&
            getSystemService(KeyguardManager::class.java)?.isDeviceLocked!=true &&
            getSystemService(AudioManager::class.java)?.mode==AudioManager.MODE_NORMAL &&
            AiProviders.getMode(this)==AiProviders.MODE_DIRECT && !Prefs.accessibilityPaused(this)
    }
    override fun onBind(intent:Intent?) : IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action!="listen" || current!=null) {shutdown();return START_NOT_STICKY}
        thread=intent.getStringExtra("thread") ?: "relay"
        expires=SystemClock.elapsedRealtime()+120000
        if(!permitted()) {shutdown();return START_NOT_STICKY}
        current=this
        try {
            val manager=requireNotNull(getSystemService(NotificationManager::class.java))
            manager.createNotificationChannel(NotificationChannel("live_voice","Live commands",NotificationManager.IMPORTANCE_LOW))
            val stop=PendingIntent.getService(this,22,Intent(this,HandsFreeService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
            val alert=Notification.Builder(this,"live_voice").setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Hermes Live · microphone on").setContentText("Say Hermes before each command. Two minutes maximum.")
                .setOngoing(true).addAction(Notification.Action.Builder(null,"Stop listening",stop).build()).build()
            if(Build.VERSION.SDK_INT>=30) startForeground(NOTIFICATION,alert,ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(NOTIFICATION,alert)
            main.postDelayed(object:Runnable {
                override fun run() {
                    if(!permitted()) {shutdown();return}
                    main.postDelayed(this,450)
                }
            },450)
            main.postDelayed({listen()},600)
        } catch(_:Exception) {J.toast(this,"Cannot start voice on this device.");shutdown()}
        return START_NOT_STICKY
    }
    private fun listen() {
        if(!permitted() || rounds>=14) {shutdown();return}
        if(opening || SpeechOutput.speaking) {main.postDelayed({listen()},450);return}
        val r=SpeechChoice.create(this) ?: return shutdown()
        mic=r
        rounds++
        var preopened:String?=null
        fun heard(data:Bundle?)=data?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        fun reset() { mic=null;r.destroy() }
        r.setRecognitionListener(object:RecognitionListener {
            override fun onPartialResults(data:Bundle?) {
                if(mic!==r || !permitted()) return
                val raw=heard(data)
                if(EngineRules.isStop(VoiceCommand.body(raw) ?: raw)) {ActionGate.stop();LiveBubble.close();return}
                val app=VoiceCommand.opening(raw) ?: return
                if(preopened!=null || PhoneAgent.running || ActionGate.paused.value) return
                preopened=app
                opening=true
                worker.execute {
                    try {
                        val p=JSONObject().put("pkg",app)
                        if(permitted() && !PhoneAgent.running &&
                            ActionGate.authorize(this@HandsFreeService,thread,"open_app",p,false,source="Live voice") &&
                            permitted() && !PhoneAgent.running) {
                            CommandDispatcher().dispatch("speech","open_app",p)
                        }
                    } catch(_:Exception) { /* A reviewable final transcript follows. */ }
                    finally {opening=false}
                }
            }
            override fun onResults(data:Bundle?) {
                if(mic!==r) return
                val raw=heard(data)
                reset()
                if(!permitted()) {shutdown();return}
                val line=VoiceCommand.body(raw)
                when {
                    EngineRules.isStop(line ?: raw) -> {ActionGate.stop();LiveBubble.close();return}
                    line==null -> { misses++ }
                    line.equals("pause",true) -> { ActionGate.endSession();ActionGate.paused.value=true }
                    line.equals("resume",true) -> ActionGate.paused.value=false
                    VoiceCommand.local(line) && !PhoneAgent.running && !ActionGate.paused.value && !opening -> {
                        misses=0
                        if(preopened==null) TaskShelf.dispatch(this@HandsFreeService,thread,line)
                    }
                    else -> {
                        val svc=runCatching { BridgeAccessibilityService.messengerService() }.getOrNull()
                        shutdown()
                        if(svc!=null) runCatching {
                            svc.startActivity(Intent(svc,LivePromptActivity::class.java)
                                .putExtra("thread",thread).putExtra("command",line.take(2000))
                                .putExtra("target",BridgeAccessibilityService.foreground())
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
                        }.onFailure {J.toast(this@HandsFreeService,"Open Live to review your command.")}
                        return
                    }
                }
                if(misses>=3) shutdown() else main.postDelayed({listen()},500)
            }
            override fun onError(e:Int) {
                if(mic!==r) return
                reset()
                if((e==SpeechRecognizer.ERROR_NO_MATCH || e==SpeechRecognizer.ERROR_SPEECH_TIMEOUT) && ++misses<3)
                    main.postDelayed({listen()},600)
                else {J.toast(this@HandsFreeService,"Listening ended · check speech service or silence.");shutdown()}
            }
            override fun onReadyForSpeech(data:Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onBufferReceived(buffer:ByteArray?) {}
            override fun onRmsChanged(rms:Float) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType:Int,p:Bundle?) {}
        })
        runCatching {r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true))}.onFailure {shutdown()}
    }
    private fun shutdown() {
        if(closed) return
        closed=true
        if(current===this) current=null
        main.removeCallbacksAndMessages(null)
        val r=mic;mic=null
        r?.destroy()
        worker.shutdownNow()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy() {shutdown();super.onDestroy()}
}
