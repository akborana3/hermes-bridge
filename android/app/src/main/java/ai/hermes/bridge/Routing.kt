package ai.hermes.bridge

/** Transport errors have no status code. Client/auth failures must stay on the original route. */
internal object Routing {
    fun model(bot: String?, global: String) = bot?.trim().orEmpty().ifBlank { global.trim() }
    fun retry(status: Int?, primary: String, fallback: String?, model: String): Boolean =
        !fallback.isNullOrBlank() && primary != fallback && model.isNotBlank() &&
            (status == null || status == 429 || status in 500..599)

    // Tenths of a second. Never shorten a server-supplied Retry-After.
    fun delay(status:Int,after:String?):Int? {
        if(status !in setOf(429,502,503,504)) return null
        if(after==null) return if(status==429) 20 else 10
        return after.trim().toIntOrNull()?.takeIf { it in 0..5 }?.coerceAtLeast(1)?.times(10)
    }

    fun localApproval(row: String): String? = row.takeIf { it.startsWith("a-local-") }?.removePrefix("a-")
    fun remoteApproval(row: String): String? = row.takeIf { it.startsWith("a-peer-") }?.removePrefix("a-peer-")
}
