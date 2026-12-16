package ai.hermes.bridge

/** Local commands only match complete owner utterances. Never parse model or notification text here. */
internal data class Instant(val action:String,val key:String,val value:String) {
    companion object {
        fun parse(line:String):Instant? {
            val s=line.trim()
            when(s.lowercase().trimEnd('.','!')) {
                "back","go back","wapas","peeche jao","वापस" -> return Instant("press_key","key","back")
                "home","go home","home screen" -> return Instant("press_key","key","home")
                "scroll down","niche karo","neeche karo","नीचे करो" -> return Instant("scroll","direction","down")
                "scroll up","upar karo","ऊपर करो" -> return Instant("scroll","direction","up")
                "scroll left" -> return Instant("scroll","direction","left")
                "scroll right" -> return Instant("scroll","direction","right")
            }
            val m=Regex("""(?i)^(tap|click|type|highlight|guide|point to)\s+(.{1,500})$""").matchEntire(s) ?: return null
            val v=m.groupValues[2].trim()
            if(v.isBlank()) return null
            return when(m.groupValues[1].lowercase()) {
                "tap","click" -> Instant("tap_text","text",v)
                "type" -> Instant("act","text",v)
                else -> Instant("guide","text",v)
            }
        }
    }
}

internal class ProgressGuard {
    private val seen=mutableMapOf<Pair<String,String>,Int>()
    fun accept(action:String,screen:String,readOnly:Boolean=false):Boolean {
        val key=action to screen
        val count=seen.getOrDefault(key,0)
        seen[key]=count+1
        return count < (if(readOnly) 3 else 1)
    }
}

internal object EngineRules {
    fun shortRequest(input:String,hasAttachment:Boolean,iteration:Int)=
        !hasAttachment && iteration==1 && input.length<=110 &&
            !Regex("""(?i)\b(and|then|after|before|send|call|buy|pay|delete|post|aur|phir|bhej)\b""").containsMatchIn(input)
    fun signature(name:String,args:String)=name+args.replace(Regex("""node-\d+-(\d+)"""),"node-$1")
    fun validName(s:String)=s.length in 1..72 && !s.any { it.isISOControl() } &&
        !Regex("""\d{4,}|@|://""").containsMatchIn(s) &&
        ApprovalPolicy.gesture(s,false,false,true)==ApprovalPolicy.Risk.ROUTINE
    fun isStop(s:String)=s.trim().lowercase().trimEnd('!','.') in setOf("stop","stop hermes","ruk","ruko","bas karo","रुको")
    fun speechPreview(s:String)=s.trim().lowercase().let {
        when {
            isStop(it) -> "Stop"
            it.startsWith("open telegram") -> "Telegram"
            it.startsWith("open whatsapp") -> "WhatsApp"
            it.startsWith("scroll ") -> "Scroll"
            else -> ""
        }
    }
}

/** The short voice window requires an address on every turn. No deferred sends from partial phrases. */
internal object VoiceCommand {
    private val address=Regex("""(?i)^(?:hey\s+)?(?:hermes|hermis|हर्मीस|हर्मेस)[,\s]+(.+)$""")
    fun body(raw:String)=address.matchEntire(raw.trim())?.groupValues?.get(1)?.trim()
    fun opening(s:String):String? {
        val q=body(s) ?: return null
        return Regex("""(?i)^open\s+(telegram|whatsapp|youtube|instagram|chrome)\s+and\s+(?:search|find|look|scroll)\b.*$""")
            .matchEntire(q)?.groupValues?.get(1)?.lowercase()
    }
    fun local(command:String):Boolean {
        val simple=Instant.parse(command)
        if(simple!=null) return simple.action in setOf("scroll","press_key","guide")
        return LocalShortcut.parse(command)?.name in setOf("open_app","device_info","health")
    }
}
