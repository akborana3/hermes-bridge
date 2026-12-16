package ai.hermes.bridge

import android.content.*
import android.media.AudioManager
import android.os.*
import android.provider.*
import android.net.Uri
import org.json.*
import java.io.File

object BridgeRuntime {
    @Volatile var commandRunning = false
    @Volatile var amplitude = 0f
    @Volatile var listening = false
    /** Latest reply text for the UI to render as a caption while speaking. */
    @Volatile var ttsText = ""
    /**
     * One-shot: mute AUDIO for the next SpeechOutput.speak() call while still
     * running synthesis (so captions/orb advance). Set by the inbound reply
     * path from !Prefs.speakReplies; consumed and cleared by VoiceEngine at
     * speak time, so other callers (Settings "Test voice") stay audible.
     */
    @Volatile var muteNextSpeak = false
}

object ExtendedTools {
    private val ctx get() = BridgeContextHolder.context!!
    private var previousHash = ""
    fun dispatch(action: String, p: JSONObject): JSONObject {
        when (action) {
            "tap_node", "tap_text", "find_nodes", "describe_node", "wait", "wait_for", "long_press", "drag", "pinch", "scroll", "press_key", "type_text" -> {
                val a2 = if (action == "wait_for") "wait" else if (action == "type_text") "act" else action
                if (a2 == "act") return BridgeAccessibilityService.act(JSONObject().put("type", "text").put("text", p.optString("text")))
                return BridgeAccessibilityService.tools(a2, p)
            }
            "volume" -> {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val stream = when(p.optString("stream","music")) { "ring" -> AudioManager.STREAM_RING; "alarm" -> AudioManager.STREAM_ALARM; "notification" -> AudioManager.STREAM_NOTIFICATION; else -> AudioManager.STREAM_MUSIC }
                am.setStreamVolume(stream,p.optInt("level",p.optInt("volume",5)).coerceIn(0,am.getStreamMaxVolume(stream)),0)
                return JSONObject().put("level",am.getStreamVolume(stream)).put("max",am.getStreamMaxVolume(stream))
            }
            "media" -> {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val key = when(p.optString("action")) { "play" -> 126; "pause" -> 127; "next" -> 87; "previous", "prev" -> 88; "stop" -> 86; else -> 85 }
                am.dispatchMediaKeyEvent(android.view.KeyEvent(0,key)); am.dispatchMediaKeyEvent(android.view.KeyEvent(1,key)); return done()
            }
            "vibrate" -> {
                val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as android.os.Vibrator
                v.vibrate(p.optLong("ms", 400).coerceIn(50, 3000))
                return done()
            }
            "open_settings" -> {
                val section = p.optString("section", "settings")
                val act = when (section) {
                    "wifi" -> android.provider.Settings.ACTION_WIFI_SETTINGS
                    "bluetooth" -> android.provider.Settings.ACTION_BLUETOOTH_SETTINGS
                    "accessibility" -> android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS
                    "notifications" -> "android.settings.NOTIFICATION_LISTENER_SETTINGS"
                    "display" -> android.provider.Settings.ACTION_DISPLAY_SETTINGS
                    "sound" -> android.provider.Settings.ACTION_SOUND_SETTINGS
                    "battery" -> android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS
                    else -> android.provider.Settings.ACTION_SETTINGS
                }
                ctx.startActivity(Intent(act).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return JSONObject().put("opened", section)
            }
            "share" -> {
                val i = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"; putExtra(Intent.EXTRA_TEXT, p.optString("text", ""))
                }
                ctx.startActivity(Intent.createChooser(i, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return done()
            }
            "screenshot" -> return CaptureService.screenshot()
            "screen_record", "screen_record_start", "screen_record_stop" -> {
                if(action == "screen_record" && p.has("durationMs") && !p.has("action")) {
                    CaptureService.record("start")
                    Thread.sleep(p.optLong("durationMs",5000).coerceIn(500,20000))
                    return CaptureService.record("stop")
                }
                return CaptureService.record(if (action == "screen_record") p.optString("action", "start") else action.removePrefix("screen_record_"))
            }
            "mic_record" -> return Microphone.start(p)
            "mic_stop" -> return Microphone.stop()
            "mic_status" -> return Microphone.status()
            "mic_fetch" -> return Microphone.fetch()
            "voice_status" -> return VoiceEngine.lastStatus()
            "face_status" -> return FaceFlowView.status(ctx)
            "speak" -> { val t=p.getString("text"); BridgeRuntime.ttsText=t; SpeechOutput.speak(t); return JSONObject().put("queued",true) }
            "speak_stop" -> { SpeechOutput.stop(); return done() }
            "screen_hash", "diff_screen" -> {
                val nodes = BridgeAccessibilityService.observe().getJSONArray("nodes")
                val text = (0 until nodes.length()).map { nodes.getJSONObject(it) }
                    .filter { it.optString("text").isNotEmpty() || it.optString("desc").isNotEmpty() }
                    .joinToString("\n") { n -> "${n.optString("text")}|${n.optString("desc")}|${n.optString("bounds")}" }
                val hash = java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
                val old = p.optString("hash", p.optString("previous_hash", previousHash)); previousHash = hash
                return JSONObject().put("hash",hash).put("changed",hash != old).put("previous_hash",old)
            }
            "crash_log" -> {
                val prefs = ctx.getSharedPreferences("hermes_crash_reporter", Context.MODE_PRIVATE)
                val text = prefs.getString("last_crash", "") ?: ""
                val ts = prefs.getLong("last_crash_ts", 0L)
                val file = java.io.File(ctx.filesDir, "last_crash.txt")
                val fromFile = if (file.exists()) file.readText() else ""
                return JSONObject().put("text", text.ifBlank { fromFile }).put("ts", ts)
                    .put("has_crash", text.isNotBlank() || fromFile.isNotBlank())
            }
            "current_app" -> return BridgeAccessibilityService.observe().let { JSONObject().put("app",it.optString("app")).put("activity",it.optString("activity")) }
            "read_widgets" -> return BridgeAccessibilityService.observe()
            "events" -> { check(!Prefs.accessibilityPaused(ctx)) { "accessibility paused by user" }; return JSONObject().put("events",BridgeAccessibilityService.events()) }
            "event_stream", "events_stream" -> { BridgeAccessibilityService.captureEvents = p.optBoolean("enabled",true); return JSONObject().put("enabled",BridgeAccessibilityService.captureEvents) }
            "clipboard_read", "clipboard_write" -> return onMain {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                if (action == "clipboard_write") { cm.setPrimaryClip(ClipData.newPlainText("Hermes",p.getString("text"))); done() }
                else { check(cm.hasPrimaryClip()) { "clipboard empty or inaccessible: Android restricts background clipboard reads" }; JSONObject().put("text",cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() ?: "") }
            }
            "get_apps" -> {
                val a = JSONArray(); val pm = ctx.packageManager
                pm.getInstalledApplications(0).forEach { a.put(JSONObject().put("pkg",it.packageName).put("label",pm.getApplicationLabel(it))) }
                return JSONObject().put("apps",a)
            }
            "notify_reply" -> return NotificationCatcher.action(JSONObject(p.toString()).put("act","reply"))
            "location" -> {
                val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
                val location = lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
                    ?: error("No cached location; enable location and acquire a GPS fix first")
                return JSONObject().put("latitude",location.latitude).put("longitude",location.longitude).put("accuracy",location.accuracy).put("time",location.time).put("cached",true)
            }
            "torch" -> {
                val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
                val camera = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: error("no flash")
                cm.setTorchMode(camera,p.optBoolean("enabled",true)); return done()
            }
            "volume" -> {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val stream = when(p.optString("stream","music")) { "ring" -> AudioManager.STREAM_RING; "alarm" -> AudioManager.STREAM_ALARM; "notification" -> AudioManager.STREAM_NOTIFICATION; else -> AudioManager.STREAM_MUSIC }
                am.setStreamVolume(stream,p.optInt("level",p.optInt("volume",5)).coerceIn(0,am.getStreamMaxVolume(stream)),0)
                return JSONObject().put("level",am.getStreamVolume(stream)).put("max",am.getStreamMaxVolume(stream))
            }
            "media" -> {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val key = when(p.optString("action")) { "play" -> 126; "pause" -> 127; "next" -> 87; "previous", "prev" -> 88; "stop" -> 86; else -> 85 }
                am.dispatchMediaKeyEvent(android.view.KeyEvent(0,key)); am.dispatchMediaKeyEvent(android.view.KeyEvent(1,key)); return done()
            }
            "alarm", "timer" -> {
                val i = if(action == "alarm") Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR,p.getInt("hour")).putExtra(AlarmClock.EXTRA_MINUTES,p.optInt("minute"))
                    else Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH,p.getInt("seconds"))
                i.putExtra(AlarmClock.EXTRA_MESSAGE,p.optString("label","Hermes")).putExtra(AlarmClock.EXTRA_SKIP_UI,true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i); return done()
            }
            "search_contacts" -> {
                val a = JSONArray(); val q = p.optString("query",p.optString("text"))
                ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,arrayOf("display_name","data1"),"display_name LIKE ?",arrayOf("%$q%"),null)?.use { c -> while(c.moveToNext() && a.length()<200) a.put(JSONObject().put("name",c.getString(0)).put("number",c.getString(1))) }
                return JSONObject().put("contacts",a)
            }
            "send_intent", "broadcast" -> {
                val i = Intent(p.getString("action")); if(p.has("uri")) i.data = Uri.parse(p.getString("uri"))
                if(p.has("package")) i.setPackage(p.getString("package"))
                p.optJSONObject("extras")?.let { extras -> extras.keys().forEach { k -> when(val v=extras.get(k)) { is Boolean -> i.putExtra(k,v); is Int -> i.putExtra(k,v); is Long -> i.putExtra(k,v); is Double -> i.putExtra(k,v); else -> i.putExtra(k,v.toString()) } } }
                if(action == "broadcast") ctx.sendBroadcast(i) else ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return done()
            }
            "health" -> {
                val b = ctx.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                return JSONObject().put("battery_pct",BatteryReader.level(ctx)).put("temperature_c",(b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,0) ?: 0)/10.0).put("voltage_mv",b?.getIntExtra(BatteryManager.EXTRA_VOLTAGE,0)).put("health",b?.getIntExtra(BatteryManager.EXTRA_HEALTH,0))
            }
            "file_get" -> return PhoneFiles.dispatch(action,p)
            "file_put" -> return PhoneFiles.dispatch(action,p)
            "file_delete" -> return PhoneFiles.dispatch(action,p)
            "files_list" -> return PhoneFiles.dispatch(action,p)
            "files_search" -> return PhoneFiles.dispatch(action,p)
            "files_count" -> return PhoneFiles.dispatch(action,p)
            "schedule_list", "schedule_create", "schedule_pause", "schedule_resume", "schedule_delete", "schedule_run" -> {
                val method = if (action == "schedule_list") "GET" else "POST"
                val req = if (action == "schedule_list") JSONObject() else JSONObject().put("action", action).put("params", p)
                val path = if (action == "schedule_list") "/schedules" else "/schedule_tool"
                val base = (Prefs.serverUrl(ctx) ?: error("Relay URL is not set")).trim().removeSuffix("/")
                    .replace(Regex("^wss://"), "https://").replace(Regex("^ws://"), "http://")
                    .replace(Regex("/phone$"), "")
                require(base.startsWith("https://"))
                val token = Prefs.deviceToken(ctx)
                val conn = (java.net.URL(base + path).openConnection() as java.net.HttpURLConnection).apply {
                    instanceFollowRedirects = false; requestMethod = method; connectTimeout = 8000; readTimeout = 15000
                    setRequestProperty("Authorization", "Bearer $token")
                    if (method == "POST") { doOutput = true; setRequestProperty("Content-Type", "application/json") }
                }
                if (method == "POST") conn.outputStream.use { it.write(req.toString().toByteArray()) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val result = stream?.bufferedReader()?.use { it.readText() } ?: "{}"
                if (code !in 200..299) error("Schedule API HTTP $code: $result")
                return JSONObject(result)
            }
            else -> error("unknown action: $action")
        }
    }
    fun done() = JSONObject().put("done",true)
    fun <T> onMain(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val task = java.util.concurrent.FutureTask<T> { block() }; Handler(Looper.getMainLooper()).post(task)
        return task.get(10,java.util.concurrent.TimeUnit.SECONDS)
    }
}

object PhoneFiles {
    private val ctx get() = BridgeContextHolder.context!!
    private const val MAX = 15 * 1024 * 1024
    fun encode(bytes: ByteArray): String { require(bytes.size <= MAX) { "payload exceeds 15 MiB raw limit" }; return android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP) }
    fun dispatch(action: String, p: JSONObject): JSONObject {
        val path = p.optString("path",ctx.getExternalFilesDir(null)!!.absolutePath)
        if(path.startsWith("content://")) {
            val uri = Uri.parse(path); val cr = ctx.contentResolver
            return when(action) {
                "file_get" -> cr.openInputStream(uri)?.use { val b=it.readBytesLimited(); JSONObject().put("base64",encode(b)).put("size",b.size) } ?: error("cannot open URI")
                "file_put" -> { val b = android.util.Base64.decode(p.getString("base64"),0); require(b.size<=MAX); cr.openOutputStream(uri,"wt")?.use { it.write(b) } ?: error("cannot write URI"); JSONObject().put("size",b.size) }
                "file_delete" -> JSONObject().put("deleted",cr.delete(uri,null,null)>0)
                else -> error("directory actions require a filesystem path; content URI supports file get/put/delete")
            }
        }
        val file = File(path).canonicalFile
        val shared = android.os.Environment.getExternalStorageDirectory().canonicalFile
        require(file.toPath().startsWith(shared.toPath()) ||
            ctx.getExternalFilesDirs(null).filterNotNull().any { file.toPath().startsWith(it.canonicalFile.toPath()) }) {
            "Choose a shared storage path or a document URI"
        }
        return when(action) {
            "file_get" -> { require(file.length()<=MAX); JSONObject().put("path",path).put("base64",encode(file.readBytes())).put("size",file.length()) }
            "file_put" -> {
                val b=android.util.Base64.decode(p.getString("base64"),0); require(b.size<=MAX)
                // Use MediaStore for new public Downloads entries on scoped-storage devices.
                if(p.optBoolean("downloads")) {
                    require(Build.VERSION.SDK_INT>=29)
                    val values=ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME,file.name); put(MediaStore.MediaColumns.MIME_TYPE,p.optString("mime","application/octet-stream")); put(MediaStore.MediaColumns.RELATIVE_PATH,"Download/"); put(MediaStore.MediaColumns.IS_PENDING,1) }
                    val uri=ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values) ?: error("MediaStore insert failed")
                    ctx.contentResolver.openOutputStream(uri)!!.use { it.write(b) }; values.clear(); values.put(MediaStore.MediaColumns.IS_PENDING,0); ctx.contentResolver.update(uri,values,null,null)
                    JSONObject().put("uri",uri.toString()).put("size",b.size)
                } else { file.outputStream().use { it.write(b) }; JSONObject().put("path",path).put("size",b.size) }
            }
            "file_delete" -> { check(file.isFile) { "only individual files may be deleted" }; JSONObject().put("deleted",file.delete()) }
            else -> {
                check(file.isDirectory && file.canRead()) { "directory inaccessible; grant shared-storage access in Settings or use app-specific storage" }
                val a=JSONArray(); var scanned=0; val counts=JSONObject()
                val files=if(action=="files_list") (file.listFiles()?.asSequence() ?: emptySequence()) else file.walkTopDown().maxDepth(p.optInt("maxDepth",12).coerceIn(1,32)).asSequence()
                for(f in files) {
                    if(++scanned>20000 || a.length()>=1000) break
                    if(action=="files_count") { if(f.isFile) { val ext=f.extension.lowercase(); counts.put(ext,counts.optInt(ext)+1) } }
                    else if(action=="files_list" || f.name.contains(p.optString("query",p.optString("name")),true)) a.put(JSONObject().put("name",f.name).put("path",f.path).put("directory",f.isDirectory).put("size",f.length()))
                }
                JSONObject().put("files",a).put("counts",counts).put("scanned",scanned).put("truncated",scanned>20000 || a.length()>=1000)
            }
        }
    }
    private fun java.io.InputStream.readBytesLimited(): ByteArray {
        val out=java.io.ByteArrayOutputStream(); val buffer=ByteArray(8192)
        while(true) { val n=read(buffer); if(n<0) break; require(out.size()+n<=MAX) { "file too large" }; out.write(buffer,0,n) }; return out.toByteArray()
    }
}
