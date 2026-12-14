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
        CrashReporter.install(this)
        BridgeContextHolder.init(this)
        SpeechOutput.init()
        J.loadFonts(this)
        ChatRecorder.register(this)
        ChatStore.ensureRelay(this)
    }
}
