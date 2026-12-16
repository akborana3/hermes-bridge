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
                val raw=it.groupValues[2].trim()
                val body=clean(if(!s.contains(Regex("""(?i)\b(?:write|draft|type)\s""")) || raw.startsWith("\"") || raw.startsWith("“")) raw else
                    raw.replace(Regex("""(?i)^(\S+)\s+(?:there|in that group|in the group)$"""),"$1"))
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
    private val prefix=Regex("""(?i)^(?:group(?: chat)?|private chat|contact|supergroup|समूह|ग्रुप)[.:,]\s*""")
    private val group=Regex("""(?i)^(?:group(?: chat)?|supergroup|समूह|ग्रुप)[.:,]|\b[\d,]+\s+(?:members|सदस्य)\b""")
    private val suffix=Regex("""(?i)\s+group$""")
    private fun norm(s:String)=s.replace(Regex("""[\u200b\u200e\u200f\u202a-\u202e\u2066-\u2069\ufeff]"""),"")
        .replace(Regex("""[\p{Zs}\t]+""")," ").trim()
    fun queries(name:String,draft:Boolean):List<String> {
        val base=name.replace(suffix,"").trim()
        return if(draft && base.length>=3 && base!=name) listOf(name,base) else listOf(name)
    }
    fun matches(label:String,who:String,header:Boolean,groupAlias:Boolean=false):Boolean {
        val raw=norm(label)
        val expected=norm(who)
        val s=raw.replaceFirst(prefix,"")
        fun exact(name:String):Boolean {
            if(name.isBlank()) return false
            if(s.equals(name,true) || s.substringBefore('\n').trim().equals(name,true)) return true
            if(!s.startsWith(name,true)) return false
            val tail=s.drop(name.length)
            if(!header) return tail.startsWith(", ") || tail.startsWith(". ")
            return Regex("""(?i)^[,·.]\s*(?:online|last seen .+|[\d,]+ (?:members|subscribers|सदस्य).*)$""").matches(tail)
        }
        return exact(expected) || (groupAlias && group.containsMatchIn(raw) && exact(expected.replace(suffix,"")))
    }

    // For owner selection only. A partial name is never sufficient to click a result or place a call.
    fun candidate(label:String)=norm(label).replaceFirst(prefix,"").substringBefore('\n').substringBefore(", ").substringBefore(". ").trim()
    fun related(label:String,query:String):Boolean {
        val s=norm(label).replaceFirst(prefix,"").substringBefore('\n').substringBefore(", ")
        return query.length>=3 && s.startsWith(query+" ",true)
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
