package ai.hermes.bridge

import android.app.Application

/**
 * Application entry point for crash resilience.
 *
 * Registered via android:name=".HermesApp" on the <application> tag of
 * AndroidManifest.xml. CrashReporter is deliberately inert until this class is
 * instantiated, so adding/removing this registration is safe: the classes
 * always compile and simply do nothing when the Application is the default.
 */
class HermesApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ai.hermes.bridge.ui.theme.HermesColor.load(this)
        androidx.core.content.ContextCompat.registerReceiver(this,object:android.content.BroadcastReceiver() {
            override fun onReceive(ctx:android.content.Context,intent:android.content.Intent) {
                if(intent.action==android.content.Intent.ACTION_SCREEN_OFF) ActionGate.onLock()
            }
        },android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF),androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        CrashReporter.install(this)
        BridgeContextHolder.init(this)
        SpeechOutput.init()
        J.loadFonts(this)
        ChatRecorder.register(this)
        ChatStore.ensureRelay(this)
    }
}
