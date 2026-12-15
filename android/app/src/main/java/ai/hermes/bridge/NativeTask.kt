package ai.hermes.bridge

/** Only the owner's input can start a local messenger workflow. */
internal data class NativeTask(val app:String, val who:String, val draft:String?=null) {
    val action get() = app + if (draft==null) "_call" else "_draft"
    companion object {
        private val write=Regex("""(?is)^(?:open\s+)?telegram[,\s]+(?:and\s+)?(?:(?:search(?:\s+for)?|find|open)\s+)?(.+?)(?:\s+(?:and|then)\s+(?:write|draft|type)\s+|\s*:\s*)(.+)$""")
        private val first=Regex("""(?i)^(?:(?:make|place)\s+a\s+)?(telegram|whats\s*app)\s+(?:voice\s+|audio\s+)?call\s+(?:to\s+)?(.+)$""")
        private val last=Regex("""(?i)^(?:voice\s+)?call\s+(.+?)\s+(?:on|using|via)\s+(telegram|whats\s*app)$""")
        private val hindi=Regex("""(?i)^(.+?)\s+ko\s+(telegram|whats\s*app)\s+(?:pe|par)\s+call\s+(?:kar|karo|laga|lagao)(?:\s+(?:do|de))?$""")
        private fun clean(value:String)=value.trim().removeSurrounding("\"").removeSurrounding("“","”")
        fun parse(input:String):NativeTask? {
            val s=input.trim().replace(Regex("""(?i)^(?:(?:please|bhai|hey hermes|hermes|can you|could you)[,\s]+)+"""),"")
            write.matchEntire(s)?.let {
                val name=clean(it.groupValues[1])
                val body=clean(it.groupValues[2])
                if(name.length in 1..100 && body.length in 1..2500 && !name.startsWith("call ",true))
                    return NativeTask("telegram",name,body)
                return null
            }
            val command=s.trimEnd('.','!')
            val direct=first.matchEntire(command)
            val m=direct ?: last.matchEntire(command) ?: hindi.matchEntire(command) ?: return null
            val app=m.groupValues[if(direct!=null) 1 else 2].replace(" ","").lowercase()
            val name=clean(m.groupValues[if(direct!=null) 2 else 1])
            if(name.length !in 1..100 || app !in setOf("telegram","whatsapp") ||
                Regex("""(?i)\b(video|and|then|group|again|me|him|her|later|log|history|tomorrow|back)\b|[?:\n]""").containsMatchIn(name)) return null
            return NativeTask(app,name)
        }
        fun retry(s:String)=Regex("""(?i)^(?:please\s+)?(?:retry|try again|resume|continue|(?:complete|finish|retry|resume|continue)(?:\s+with)?\s+(?:(?:my|the)\s+)?(?:last|previous|pending)\s+task|phir se|dobara|pichla task complete karo)[.! ]*$""").matches(s.trim())
        fun greeting(s:String)=Regex("""(?i)^(hi|hello|hey|namaste|नमस्ते)(?: hermes)?[!. ]*$""").matches(s.trim())
        fun voiceControl(s:String)=s.trim().lowercase() in setOf("call","voice call","audio call","कॉल","वॉइस कॉल","वॉइस कॉल करें","ऑडियो कॉल")
    }
}

internal object MessengerLabels {
    enum class Draft { WRITE, PRESERVE, VERIFY }
    fun draft(existing:String,requested:String)=when {
        existing==requested -> Draft.VERIFY
        existing.isEmpty() -> Draft.WRITE
        else -> Draft.PRESERVE
    }
    fun matches(label:String,who:String,header:Boolean):Boolean {
        val s=label.trim().replace(Regex("""(?i)^(?:group|group chat|private chat|contact|समूह)[.:,]\s+"""),"")
        if(s.equals(who,true)) return true
        if(header) return s.substringBefore('\n').equals(who,true) ||
            (s.startsWith(who+", ",true) && Regex("""(?i)^(?:online|last seen .+|[\d,]+ (?:members|subscribers).*)$""").matches(s.drop(who.length+2)))
        return s.startsWith(who+"\n",true) || s.startsWith(who+", ",true) || s.startsWith(who+". ",true)
    }
}

internal data class AnswerWindow(val channel:String,val start:Long,val since:Long) {
    fun active(selected:String,now:Long)=channel==selected && now-start in 0L..59999L
    companion object {
        fun eligible(posted:Long,since:Long,label:String,video:Boolean?):Boolean {
            if(video==true || label.contains("video",true) || label.contains("वीडियो")) return false
            if(since==0L) return true
            return posted>since && (video==false ||
                Regex("""(?i)voice call|audio call|वॉइस कॉल|ऑडियो कॉल""").containsMatchIn(label))
        }
    }
}
