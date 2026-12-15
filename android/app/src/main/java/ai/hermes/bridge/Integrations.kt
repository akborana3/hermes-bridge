package ai.hermes.bridge

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.math.max

object Integrations {
    val social = mapOf("whatsapp" to "com.whatsapp", "telegram" to "org.telegram.messenger", "instagram" to "com.instagram.android")
    fun packageFor(app: String) = social.getValue(app.lowercase())
    fun share(ctx: Context, p: JSONObject): JSONObject {
        val text = p.getString("text")
        val app = p.getString("app")
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
            .setPackage(packageFor(app)).putExtra(Intent.EXTRA_TEXT, text)
        try {
            ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: android.content.ActivityNotFoundException) {
            error("This app does not accept text drafts. Copy the caption from chat.")
        }
        return JSONObject().put("status", "Draft opened. User must choose recipient and send.")
    }

    fun invite(ctx: Context): String {
        val saved = Prefs.serverUrl(ctx).orEmpty()
        require(saved.startsWith("wss://") && saved.endsWith("/phone"))
        val base = saved.replaceFirst("wss://","https://").removeSuffix("/phone")
        val req = Request.Builder().url("$base/inbox/new")
            .header("Authorization","Bearer "+Prefs.deviceToken(ctx))
            .post("{}".toRequestBody("application/json".toMediaType())).build()
        val client = OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false).build()
        client.newCall(req).execute().use {
            check(it.isSuccessful)
            val code=JSONObject(it.body!!.string()).getString("code")
            require(code.matches(Regex("[0-9a-f]{64}")))
            Vault.prefs(ctx,"personal").edit().putString("expected",code).putLong("until",System.currentTimeMillis()+600000).apply()
            return "$base/inbox/#$code"
        }
    }

    fun call(ctx: Context, p: JSONObject): JSONObject {
        val base = Prefs.serverUrl(ctx).orEmpty().trim().trimEnd('/').removeSuffix("/phone").replaceFirst("wss://","https://")
        require(base.startsWith("https://")) { "Set an HTTPS calling relay first" }
        val req = Request.Builder().url("$base/voice/start")
            .header("Authorization", "Bearer " + Prefs.deviceToken(ctx))
            .post(p.toString().toRequestBody("application/json".toMediaType())).build()
        val client = OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false).build()
        client.newCall(req).execute().use {
            check(it.isSuccessful) { "Calling relay returned ${it.code}. Check configuration and allowed numbers." }
            return JSONObject(it.body!!.string())
        }
    }

    /** Render compact vision inputs on the worker thread. Never store document bytes in SQLite. */
    fun attachment(ctx: Context, uri: Uri, text: String): JSONArray {
        val resolver = ctx.contentResolver
        val parts = JSONArray().put(JSONObject().put("type","text").put("text",text))
        fun add(bitmap: Bitmap) {
            val bytes = ByteArrayOutputStream()
            try { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 82, bytes)) } finally { bitmap.recycle() }
            val data = Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
            parts.put(JSONObject().put("type","image_url").put("image_url",JSONObject().put("url","data:image/jpeg;base64,$data")))
        }
        val mime = resolver.getType(uri).orEmpty()
        if (mime == "application/pdf") {
            PdfRenderer(requireNotNull(resolver.openFileDescriptor(uri,"r"))).use { doc ->
                require(doc.pageCount in 1..6) { "Select a PDF with 1–6 pages" }
                repeat(doc.pageCount) { index ->
                    doc.openPage(index).use { page ->
                        val scale = 1440.0 / max(page.width,page.height)
                        val bitmap = Bitmap.createBitmap(max(1,(page.width*scale).toInt()),max(1,(page.height*scale).toInt()),Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        add(bitmap)
                    }
                }
            }
        } else {
            require(mime.startsWith("image/")) { "Choose a photo or PDF" }
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it,null,opts) }
            require(opts.outWidth > 0 && opts.outHeight > 0)
            while (max(opts.outWidth,opts.outHeight)/opts.inSampleSize > 1800) opts.inSampleSize *= 2
            opts.inJustDecodeBounds = false
            resolver.openInputStream(uri)!!.use { add(requireNotNull(BitmapFactory.decodeStream(it,null,opts))) }
        }
        return parts
    }
}
