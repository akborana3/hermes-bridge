package ai.hermes.bridge

/** Transport errors have no status code. Client/auth failures must stay on the original route. */
internal object Routing {
    fun model(bot: String?, global: String) = bot?.trim().orEmpty().ifBlank { global.trim() }
    fun retry(status: Int?, primary: String, fallback: String?, model: String): Boolean =
        !fallback.isNullOrBlank() && primary != fallback && model.isNotBlank() &&
            (status == null || status == 429 || status in 500..599)

    fun localApproval(row: String): String? = row.takeIf { it.startsWith("a-local-") }?.removePrefix("a-")
    fun remoteApproval(row: String): String? = row.takeIf { it.startsWith("a-peer-") }?.removePrefix("a-peer-")
}
