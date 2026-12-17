package ai.hermes.bridge

import java.net.URI

/** Keep routing decisions separate from Android so they can be tested without audio or network. */
internal object PrivacyRules {
    enum class Voice { SILENT, DEVICE, ONLINE }
    fun voice(muted:Boolean, online:Boolean) = when {
        muted -> Voice.SILENT
        online -> Voice.ONLINE
        else -> Voice.DEVICE
    }

    private fun endpoint(value:String):URI? {
        val uri=runCatching { URI(value.trim()) }.getOrNull() ?: return null
        if(uri.host.isNullOrBlank() || uri.rawUserInfo!=null || uri.rawQuery!=null ||
            uri.rawFragment!=null || uri.port !in -1..65535 || uri.port==0 ||
            uri.rawAuthority.endsWith(":") || uri.normalize().rawPath!=uri.rawPath) return null
        // URI.normalize() preserves leading ".." above the root and skips encoded dots.
        // Check decoded segments before OkHttp resolves a different path for the request.
        val path = uri.path ?: return null
        if (path.split('/').any { it == "." || it == ".." } ||
            path.any { it == '\\' || it.isISOControl() } ||
            uri.rawPath.contains("%2f", ignoreCase = true)) return null
        return uri
    }

    fun providerBase(value:String):String? {
        val uri=endpoint(value) ?: return null
        if(uri.scheme!="https") return null
        val base=uri.toASCIIString().trimEnd('/')
        // Existing configurations sometimes contain the full endpoint instead of its base.
        return base.removeSuffix("/chat/completions").removeSuffix("/models")
    }

    /** Accept previously saved HTTPS hosts, but never URL credentials or insecure schemes. */
    fun relayBase(value:String?):String? {
        val uri=endpoint(value ?: return null) ?: return null
        if(uri.scheme!="wss" && uri.scheme!="https") return null
        val path=uri.rawPath.orEmpty().trimEnd('/').removeSuffix("/phone")
        if(!Regex("(?:/[A-Za-z0-9._~-]+)*").matches(path)) return null
        return "https://"+uri.rawAuthority+path
    }

    fun pairingUrl(value:String):Boolean = value.startsWith("wss://") &&
        value.endsWith("/phone") && relayBase(value)!=null

    // Keep exception messages, app data, query parameters, file paths and OS fingerprints out.
    fun diagnostic(failure:Throwable, sdk:Int, version:String):String = buildString {
        append("Hermes ").append(version.take(32)).append(" · API ").append(sdk)
        var error:Throwable?=failure
        for (level in 0 until 3) {
            val cause=error ?: break
            append('\n').append(cause.javaClass.name)
            for (frame in cause.stackTrace.take(12)) {
                append("\n  ").append(frame.className).append('.').append(frame.methodName)
                    .append(" [").append(frame.lineNumber).append(']')
            }
            error=cause.cause
        }
    }.take(4096)
}
