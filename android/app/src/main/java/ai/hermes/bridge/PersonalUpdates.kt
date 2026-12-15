package ai.hermes.bridge

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

@Suppress("DEPRECATION")
object PersonalUpdates {
    private const val root = "https://github.com/akborana3/hermes-bridge/releases"
    private const val apk = "Hermes-Bridge.apk"
    private const val max = 160L * 1024 * 1024
    private val http = OkHttpClient.Builder().followSslRedirects(false).callTimeout(180, TimeUnit.SECONDS).build()
    data class Release(val tag: String, val code: Int, val hash: String)
    private fun fetch(url: String) = http.newCall(Request.Builder().url(url).build()).execute().also {
        if (!it.isSuccessful) { it.close(); error("GitHub returned ${it.code}. Try again later.") }
    }
    fun latest(ctx: Context): Release? {
        require(ctx.packageName == "ai.hermes.bridge.personal") { "Use the Personal release channel." }
        // Resolve latest once, then pin the APK to that immutable release tag.
        val tag = http.newCall(Request.Builder().url("$root/latest").head().build()).execute().use {
            require(it.isSuccessful) { "Cannot reach the release page." }
            it.request.url.pathSegments.last()
        }
        val m = Regex("v8[.]0[.]([0-9]{1,6})[.]([0-9]{1,2})").matchEntire(tag)
            ?: error("No compatible Personal update found.")
        val code = 10000 + 100 * m.groupValues[1].toInt() + m.groupValues[2].toInt()
        if (code <= ctx.packageManager.getPackageInfo(ctx.packageName,0).versionCode) return null
        val hash = fetch("$root/download/$tag/$apk.sha256").use {
            it.peekBody(256).string().substringBefore(' ')
        }
        require(hash.matches(Regex("[0-9a-f]{64}"))) { "Invalid checksum." }
        return Release(tag,code,hash)
    }
    @Synchronized fun download(ctx: Context, r: Release): File {
        val folder = File(ctx.cacheDir,"updates").apply { mkdirs() }
        val tmp = File.createTempFile("incoming-", ".apk",folder)
        try {
            val hash = MessageDigest.getInstance("SHA-256")
            fetch("$root/download/${r.tag}/$apk").use { res ->
                val stream = requireNotNull(res.body).byteStream()
                tmp.outputStream().use { out ->
                    val buf = ByteArray(65536)
                    var count = 0L
                    while(true) {
                        val n = stream.read(buf)
                        if(n < 0) break
                        count += n
                        require(count <= max) { "Update exceeds size limit." }
                        hash.update(buf,0,n)
                        out.write(buf,0,n)
                    }
                }
            }
            require(hash.digest().joinToString("") { "%02x".format(it) } == r.hash) { "Checksum mismatch." }
            val pm = ctx.packageManager
            val current = pm.getPackageInfo(ctx.packageName,PackageManager.GET_SIGNATURES)
            val incoming = pm.getPackageArchiveInfo(tmp.path,PackageManager.GET_SIGNATURES) ?: error("Invalid APK")
            require(incoming.packageName == ctx.packageName && incoming.versionCode == r.code &&
                r.code > current.versionCode && incoming.signatures?.singleOrNull() != null &&
                incoming.signatures?.singleOrNull() == current.signatures?.singleOrNull()) { "Package, version or signing certificate mismatch." }
            val target = File(folder, "${r.hash}.apk")
            check(tmp.renameTo(target))
            folder.listFiles()?.filter { it != target }?.forEach { it.delete() }
            return target
        } finally { tmp.delete() }
    }
    fun install(ctx: Context, file: File): String {
        require(file.exists()) { "Download the update again." }
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:${ctx.packageName}")))
            return "Allow installs from Hermes, return here and tap Install update."
        }
        val uri = FileProvider.getUriForFile(ctx,ctx.packageName+".updates",file)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        return "Confirm Update in Android. Keep the installed app."
    }
}
