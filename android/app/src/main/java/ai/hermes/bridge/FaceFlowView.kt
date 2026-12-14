package ai.hermes.bridge

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import org.json.JSONObject

/**
 * WebView host for the Ship Notes "AI Face Flow" WebGL2 component.
 * Loads index.html?mode=dialogue from local assets. Kotlin drives the page via
 * window.hermesFace (JS shim), which in turn calls window.faceFlow. The page
 * calls back into the [HermesBridge] JavascriptInterface for readiness,
 * caption text and error reporting.
 *
 * Owns its own SharedPreferences file (Agent A owns Prefs.kt).
 */
class FaceFlowView(ctx: Context) : FrameLayout(ctx) {

    companion object {
        private const val TAG = "FaceFlowView"
        private const val PREFS_NAME = "faceflow"
        private const val KEY_ENABLED = "enabled"
        private const val PAGE_URL = "file:///android_asset/face-flow/index.html?mode=dialogue"

        /**
         * Clean, non-technical reason handed to the fallback callback. Technical
         * detail stays in logcat + [FaceFlowState] / face_status only; all
         * user-facing fallback copy is Agent C's.
         */
        private const val FALLBACK_REASON = "not available on this device"

        /**
         * Injected on page finish as a safety net. Guarded so the bundled
         * hermes-shim.js (loaded by index.html) always wins when present; this
         * keeps Kotlin's window.hermesFace calls safe if an asset failed to load.
         * webgl2() here probes the EXISTING #scene canvas (three.js already made
         * that context) and never creates a second WebGL context.
         */
        private val SHIM_BOOTSTRAP = """
            (function(){
              if (window.hermesFace) return;
              var B = window.HermesBridge;
              function c(n,a){ try{ if(B && typeof B[n]==='function') B[n](a); }catch(e){} }
              window.hermesFace = {
                begin:function(t){ c('beginResponse','shim'); c('showCaption',String(t==null?'':t)); },
                level:function(){}, end:function(){}, cancel:function(){},
                caption:function(t){ c('showCaption',String(t==null?'':t)); },
                isReady:function(){ return false; },
                webgl2:function(){ try{var x=document.querySelector('#scene');return !!(x&&window.WebGL2RenderingContext&&x.getContext('webgl2'));}catch(e){return false;} }
              };
            })();
        """.trimIndent()

        /**
         * Diagnostic snapshot. CRITICAL: never creates a new WebGL context.
         * getContext('webgl2') on the EXISTING #scene canvas returns the very
         * context three.js created there, so this is safe to call any time.
         * (The fresh-canvas WEBGL2_PROBE was removed: a second context is
         * routinely refused by Android WebView and caused instant orb fallback.)
         */
        private val STATUS_PROBE = """
            (function(){
              var o={};
              try{ o.shimPresent=!!window.hermesFace; }catch(e){ o.shimPresent=false; }
              try{ o.faceReady=!!window.faceReady; }catch(e){ o.faceReady=false; }
              try{ o.faceFlow=!!window.faceFlow; }catch(e){ o.faceFlow=false; }
              try{
                var s=document.querySelector('#scene');
                o.scenePresent=!!s;
                o.webgl2Supported=!!(s && window.WebGL2RenderingContext && s.getContext('webgl2'));
              }catch(e){ o.scenePresent=false; o.webgl2Supported=false; }
              try{ o.error=window.faceError?String(window.faceError):''; }catch(e){ o.error=''; }
              return JSON.stringify(o);
            })()
        """.trimIndent()

        private fun prefs(c: Context): SharedPreferences =
            c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        /** Face Flow on by default; setting owned by this class, not Prefs.kt. */
        // Off by default: the WebGL face is heavy on low-end phones and must be
        // an explicit opt-in (Settings → Face Flow), never auto-loaded.
        fun isEnabled(c: Context): Boolean = prefs(c).getBoolean(KEY_ENABLED, false) && prefs(c).getBoolean("face_flow_optin", false)
        fun setEnabled(c: Context, on: Boolean) {
            prefs(c).edit().putBoolean(KEY_ENABLED, on).putBoolean("face_flow_optin", on).apply()
        }

        /** Thread-safe status snapshot for /cmd face_status (no WebView access). */
        fun status(c: Context): JSONObject = FaceFlowState.snapshot(c)
    }

    /** Called once when the face cannot run (scene error, load error, timeout). */
    fun interface UnavailableCallback {
        fun onUnavailable(reason: String)
    }

    private val web = WebView(ctx)
    private val caption = TextView(ctx)
    private val handler = Handler(Looper.getMainLooper())

    // Readiness comes from the page itself: the shim only fires onFaceReady after
    // scene.js has created its WebGLRenderer and set window.faceReady/faceFlow.
    private var faceSignalledReady = false
    private var faceReady = false
    private var destroyed = false
    private var reportedUnavailable = false

    /** True only when the WebGL2 face scene has loaded and is rendering. */
    val ready: Boolean get() = faceReady

    var onUnavailable: UnavailableCallback? = null
    var onReady: (() -> Unit)? = null

    init {
        // A fresh FaceFlowView resets the transient diagnostics of the prior run.
        FaceFlowState.faceSignalledReady = false
        FaceFlowState.faceReady = false
        FaceFlowState.webgl2Supported = false
        FaceFlowState.shimPresent = false
        FaceFlowState.lastError = ""

        web.setBackgroundColor(Color.parseColor("#020405"))
        web.isVerticalScrollBarEnabled = false
        web.isHorizontalScrollBarEnabled = false
        web.isScrollbarFadingEnabled = false

        @SuppressLint("SetJavaScriptEnabled")
        val settings: WebSettings = web.settings
        settings.javaScriptEnabled = true
        settings.allowFileAccess = true
        @Suppress("DEPRECATION")
        settings.allowFileAccessFromFileURLs = true
        @Suppress("DEPRECATION")
        settings.allowUniversalAccessFromFileURLs = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        settings.setRenderPriority(WebSettings.RenderPriority.HIGH)
        settings.textZoom = 100

        // Force a hardware-backed layer so the WebGL canvas is GPU accelerated.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.HONEYCOMB) {
            web.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        }

        web.addJavascriptInterface(JsBridge(), "HermesBridge")
        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                FaceFlowState.pageStarted = true
                FaceFlowState.pageFinished = false
                Log.d(TAG, "page started: $url")
                super.onPageStarted(view, url, favicon)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                FaceFlowState.pageFinished = true
                Log.d(TAG, "page finished: $url")
                // Inject the shim safety net only; do NOT probe a fresh canvas.
                eval(SHIM_BOOTSTRAP)
                probeStatus("onPageFinished")
                super.onPageFinished(view, url)
            }

            override fun onReceivedError(
                view: WebView?, request: WebResourceRequest?, error: WebResourceError?
            ) {
                val desc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    error?.description?.toString()
                } else "load error"
                Log.w(TAG, "page error: $desc (mainFrame=${request?.isForMainFrame})")
                if (request?.isForMainFrame != false) {
                    FaceFlowState.lastError = desc ?: "load error"
                    unavailable(desc ?: "load error")
                }
            }
        }

        addView(web, LayoutParams(-1, -1))

        caption.apply {
            textSize = 15f
            setTextColor(0xFFEFF7FA.toInt())
            gravity = Gravity.CENTER
            alpha = 0f
            setShadowLayer(6f, 0f, 2f, 0xFF000000.toInt())
            setPadding(ctx.dp(14), ctx.dp(4), ctx.dp(14), ctx.dp(4))
        }
        addView(caption, LayoutParams(-1, -2).apply {
            gravity = Gravity.BOTTOM
            bottomMargin = ctx.dp(6)
        })

        // NOTE: do NOT check `isHardwareAccelerated` here. During construction the
        // view is not yet attached to a window, so it is always false and previously
        // fired a bogus fallback bubble on every device. Readiness is now driven by
        // the page's own onFaceReady signal; hardware acceleration is enabled at the
        // app level via the manifest (application + MainActivity).
        Log.d(TAG, "loading $PAGE_URL")
        web.loadUrl(PAGE_URL)
    }

    // ---------------- diagnostics ----------------
    /** Snapshot the page state using ONLY the existing #scene canvas (no 2nd context). */
    private fun probeStatus(where: String) {
        eval(STATUS_PROBE) { res ->
            if (destroyed) return@eval
            try {
                val o = JSONObject(res)
                FaceFlowState.shimPresent = o.optBoolean("shimPresent", false)
                FaceFlowState.faceReady = o.optBoolean("faceReady", false)
                FaceFlowState.webgl2Supported = o.optBoolean("webgl2Supported", false)
                val err = o.optString("error", "")
                if (err.isNotBlank()) FaceFlowState.lastError = err
                Log.d(
                    TAG,
                    "probe[$where]: shim=${FaceFlowState.shimPresent} " +
                        "faceReady=${FaceFlowState.faceReady} " +
                        "faceFlow=${o.optBoolean("faceFlow")} " +
                        "webgl2=${FaceFlowState.webgl2Supported} " +
                        "scene=${o.optBoolean("scenePresent")} error='$err'"
                )
            } catch (e: Exception) {
                Log.w(TAG, "probe[$where] parse failed: ${e.message}; raw=$res")
            }
        }
    }

    /** Instance-level status (same snapshot as the companion/relay entry point). */
    fun status(): JSONObject = FaceFlowState.snapshot(context)

    // ---------------- readiness ----------------
    private fun maybeReady() {
        handler.post {
            if (!destroyed && !faceReady && faceSignalledReady) {
                faceReady = true
                FaceFlowState.faceReady = true
                FaceFlowState.faceSignalledReady = true
                Log.d(TAG, "faceReady: WebGL2 face scene is live")
                onReady?.invoke()
            }
        }
    }

    // ---------------- Kotlin -> JS ----------------
    private fun eval(js: String, cb: ((String) -> Unit)? = null) {
        if (destroyed) return
        try {
            web.evaluateJavascript(js, cb?.let { ValueCallback<String> { v -> it(v ?: "") } })
        } catch (e: Exception) {
            Log.w(TAG, "eval: ${e.message}")
        }
    }

    private fun lit(text: String): String = JSONObject.quote(text)

    /** Begin a face response and immediately show its caption text. */
    fun beginResponse(text: String) {
        eval("window.hermesFace&&window.hermesFace.begin(${lit(text)})")
        showCaptionNative(text) // native caption is authoritative; shim callback is idempotent
    }

    /** Drive mouth/level (0..1), e.g. from microphone amplitude while the user talks. */
    fun setLevel(level: Float) {
        val v = level.coerceIn(0f, 1f)
        eval("window.hermesFace&&window.hermesFace.level($v)")
    }

    fun endResponse() = eval("window.hermesFace&&window.hermesFace.end()")
    fun cancelResponse() = eval("window.hermesFace&&window.hermesFace.cancel()")

    /** Show the reply caption as a native overlay (no demo captions in the page). */
    fun showCaption(text: String) = showCaptionNative(text)

    private fun showCaptionNative(text: String) {
        handler.post {
            if (destroyed) return@post
            if (text.isBlank()) {
                caption.alpha = 0f
                return@post
            }
            caption.text = text
            caption.alpha = 1f
            handler.removeCallbacks(hideCaption)
            handler.postDelayed(hideCaption, 5000)
        }
    }

    private val hideCaption = Runnable {
        if (!destroyed) caption.animate().alpha(0f).setDuration(600).start()
    }

    // ---------------- JS -> Kotlin ----------------
    private inner class JsBridge {
        /** Page reports the face scene is live; this is now the authoritative ready signal. */
        @JavascriptInterface
        fun onFaceReady() {
            handler.post {
                if (!destroyed && !faceSignalledReady) {
                    faceSignalledReady = true
                    FaceFlowState.faceSignalledReady = true
                    Log.d(TAG, "onFaceReady (shim signalled ready)")
                    probeStatus("onFaceReady")
                    maybeReady()
                }
            }
        }

        @JavascriptInterface
        fun onFaceError(message: String) {
            Log.w(TAG, "onFaceError: $message")
            FaceFlowState.lastError = message
            FaceFlowState.faceReady = false
            probeStatus("onFaceError")
            unavailable(message)
        }

        /** Begin a response for the given id. */
        @JavascriptInterface
        fun beginResponse(id: String) { Log.d(TAG, "begin $id") }

        /** Set the mouth level (0..1) for the given id. */
        @JavascriptInterface
        fun setLevel(level: Double, id: String) { /* controller owns smoothing */ }

        /** End the response for the given id. */
        @JavascriptInterface
        fun endResponse(id: String) { Log.d(TAG, "end $id") }

        /** Cancel the response for the given id. */
        @JavascriptInterface
        fun cancelResponse(id: String) { Log.d(TAG, "cancel $id") }

        /** Show a caption supplied by the page. */
        @JavascriptInterface
        fun showCaption(text: String) = showCaptionNative(text)
    }

    /** Log the technical detail internally, but hand the UI only a clean reason. */
    private fun unavailable(detail: String) {
        handler.post {
            if (destroyed || reportedUnavailable) return@post
            reportedUnavailable = true
            FaceFlowState.lastError = detail
            Log.w(TAG, "fallback to orb (clean UI copy); technical detail: $detail")
            onUnavailable?.onUnavailable(FALLBACK_REASON)
            onUnavailable = null
        }
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        onUnavailable = null
        onReady = null
        try {
            web.stopLoading()
            web.loadUrl("about:blank")
            web.clearHistory()
            web.destroy()
        } catch (e: Exception) {
            Log.w(TAG, "destroy: ${e.message}")
        }
    }
}

/**
 * Process-wide diagnostic snapshot shared by FaceFlowView (writer) and the
 * face_status command (reader). Lives outside the View so the exact failure
 * reason survives even after the View is destroyed and the orb is shown.
 */
object FaceFlowState {
    @Volatile var forceOrb = false
    @Volatile var viewPresent = false
    @Volatile var faceSignalledReady = false
    @Volatile var webgl2Supported = false
    @Volatile var faceReady = false
    @Volatile var shimPresent = false
    @Volatile var pageStarted = false
    @Volatile var pageFinished = false
    @Volatile var lastError = ""

    fun snapshot(c: Context): JSONObject = JSONObject()
        .put("enabled", FaceFlowView.isEnabled(c))
        .put("forceOrb", forceOrb)
        .put("faceViewPresent", viewPresent)
        .put("faceSignalledReady", faceSignalledReady)
        .put("webgl2Supported", webgl2Supported)
        .put("faceReady", faceReady)
        .put("lastError", lastError)
        .put("shimPresent", shimPresent)
        .put("pageStarted", pageStarted)
        .put("pageFinished", pageFinished)
}
