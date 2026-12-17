package ai.hermes.bridge

import android.app.Activity
import android.content.Intent
import android.os.*
import android.speech.*
import android.speech.tts.*
import android.view.WindowManager
import androidx.compose.runtime.*
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** Foreground, half-duplex speakerphone helper. Never connects a caller to the phone agent. */
internal class SpeakerSession(private val host:Activity) {
    var active by mutableStateOf(false)
        private set
    var awaiting by mutableStateOf(false)
        private set
    var status by mutableStateOf("Introduce the AI first. Wait for the caller’s permission.")
        private set
    var last by mutableStateOf("")
        private set
    var request by mutableStateOf("")
        private set
    private var generation=0
    private var locale=Locale("hi","IN")
    private var turns=0
    private var recognizer:SpeechRecognizer?=null
    private val main=Handler(Looper.getMainLooper())
    private var ready=false
    private val voice=TextToSpeech(host) { ready=it==TextToSpeech.SUCCESS }
    private val io=Executors.newSingleThreadExecutor()
    private val client=OkHttpClient.Builder().callTimeout(25,TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).build()
    private var current:Call?=null
    private var history=JSONArray()
    private var provider:AiProviders.Provider?=null
    private var model=""
    fun clear() { request=""; last="" }
    fun stop(reason:String="Assistant stopped. End the call on the other phone.") {
        if(!active) return
        generation++
        active=false
        awaiting=false
        main.removeCallbacksAndMessages(null)
        current?.cancel()
        current=null
        recognizer?.destroy()
        recognizer=null
        voice.stop()
        host.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        provider=null
        history=JSONArray()
        status=reason
    }
    fun release() { stop(); voice.shutdown(); io.shutdownNow(); clear() }
    private fun line(role:String,value:String)=JSONObject().put("role",role).put("content",value)
    fun introduce(hindi:Boolean,goal:String) {
        if(active) return
        if(!ready || !SpeechRecognizer.isRecognitionAvailable(host)) {
            status="Check Android speech recognition and text-to-speech services."
            return
        }
        locale=Locale(if(hindi) "hi" else "en","IN")
        if(voice.setLanguage(locale)<0) { status="Install this voice in Android speech settings."; return }
        provider=AiProviders.getActive(host)
        model=AiProviders.getActiveModel(host)
        if(PrivacyRules.providerBase(provider?.baseUrl.orEmpty())==null || model.isBlank()) {
            status="Select a compatible HTTPS provider and model."
            return
        }
        clear()
        generation++
        val ticket=generation
        active=true
        turns=0
        host.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        main.postDelayed({ if(ticket==generation) stop("Five-minute limit reached.") },300000)
        history=JSONArray().put(line("system","You are Hermes, an AI on a speakerphone call. Speak "+
            (if(hindi) "Hindi in Devanagari" else "English")+
            ". Answer in one short spoken sentence. You cannot access the owner's data, run tasks, promise actions, ask for secrets or make commitments. Take a request for owner review. Purpose: "+goal))
        speak(if(hindi) "नमस्ते, मैं हर्मीस ए आई सहायक हूँ। क्या मैं आपकी बात ऑनलाइन समझकर जवाब दे सकता हूँ? आप कभी भी रुकने को कह सकते हैं।"
            else "Hello, I’m Hermes, an AI assistant. May I use online speech and AI services to answer you? You can say stop at any time.",true)
    }
    private fun speak(text:String,intro:Boolean) {
        val ticket=generation
        val id=ticket.toString()+"-"+turns
        status="Speaking"
        last=text
        voice.setOnUtteranceProgressListener(object:UtteranceProgressListener() {
            override fun onStart(key:String?) {}
            override fun onError(key:String?) {
                main.post { if(ticket==generation && key==id) stop("Voice playback failed.") }
            }
            override fun onDone(key:String?) {
                main.post {
                    if(ticket==generation && key==id) when {
                        intro -> { awaiting=true; status="Microphone off · wait for permission" }
                        turns>=10 -> stop("Ten turns reached. Review the request.")
                        else -> main.postDelayed({ if(ticket==generation) listen() },500)
                    }
                }
            }
        })
        if(voice.speak(text,TextToSpeech.QUEUE_FLUSH,null,id)!=TextToSpeech.SUCCESS) stop("Voice playback unavailable.")
    }
    fun begin() { if(active && awaiting) { awaiting=false; listen() } }
    private fun listen() {
        if(!active) return
        val ticket=generation
        status="Listening · say stop to finish"
        try {
            val engine=SpeechRecognizer.createSpeechRecognizer(host)
            recognizer=engine
            engine.setRecognitionListener(object:RecognitionListener {
                override fun onReadyForSpeech(p:Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rms:Float) {}
                override fun onBufferReceived(b:ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(e:Int) {
                    if(ticket==generation && recognizer===engine) stop("Listening stopped · check speech service or silence ("+e+").")
                }
                override fun onPartialResults(r:Bundle?) {}
                override fun onEvent(t:Int,p:Bundle?) {}
                override fun onResults(r:Bundle?) {
                    if(ticket!=generation || recognizer!==engine) return
                    recognizer=null
                    engine.destroy()
                    val input=r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim().take(600)
                    if(input.isEmpty() || Regex("""(?i)\bstop\b|hang up|end the call|रुक|रोक|बंद करो|बस करो""").containsMatchIn(input)) {
                        stop()
                        return
                    }
                    reply(input)
                }
            })
            engine.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,locale.toLanguageTag()))
        } catch(_:Exception) { stop("Speech input unavailable.") }
    }
    private fun reply(input:String) {
        val ticket=generation
        val route=provider ?: return stop()
        turns++
        request=(request+"\n"+input).trim().takeLast(2400)
        history.put(line("user",input))
        status="Thinking · turn "+turns+" of 10"
        last=input
        try {
            val base=requireNotNull(PrivacyRules.providerBase(route.baseUrl))
            val url=if(base.endsWith("/chat/completions")) base else base+"/chat/completions"
            val body=JSONObject().put("model",model).put("messages",history)
                .toString().toRequestBody("application/json".toMediaType())
            val builder=Request.Builder().url(url).post(body)
            if(route.apiKey.isNotBlank()) builder.header("Authorization","Bearer "+route.apiKey)
            val call=client.newCall(builder.build())
            current=call
            io.execute {
                val answer=runCatching {
                    call.execute().use { response ->
                        check(response.isSuccessful)
                        val msg=JSONObject(response.boundedJson()).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
                        check(!msg.isNull("content"))
                        msg.getString("content").trim().take(380)
                    }
                }.getOrNull()
                main.post {
                    if(ticket==generation && active) {
                        if(answer.isNullOrBlank()) stop("Provider unavailable. Check your model or connection.")
                        else { history.put(line("assistant",answer)); speak(answer,false) }
                    }
                }
            }
        } catch(_:Exception) { stop("Check your provider settings.") }
    }
}
