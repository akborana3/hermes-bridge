package ai.hermes.bridge

/** Only for commands entered on this phone. Never feed WebSocket frames into this router. */
internal object OwnerCommand {
    fun supported(line:String) = NativeTask.parse(line)!=null || PersonalTask.parse(line)!=null ||
        LocalShortcut.parse(line)!=null || Instant.parse(line)!=null

    fun phone(line:String, unfinished:String?) = if(NativeTask.retry(line))
        !unfinished.isNullOrBlank() && supported(unfinished) else supported(line)
}

internal data class RelayTurn(val id:String, val started:Long, val phase:String="") {
    fun label(now:Long)=when {
        phase.isNotBlank() -> phase
        now-started<1200 -> "Sending…"
        now-started<8000 -> "Waiting for Hermes…"
        else -> "Waiting for reply · "+((now-started)/1000)+"s"
    }
}
