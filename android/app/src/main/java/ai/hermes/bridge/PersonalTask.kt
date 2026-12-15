package ai.hermes.bridge

/** A single, reviewable instruction. Only parse user turns, never tool output or model prose. */
internal data class PersonalTask(val kind: Kind, val who: String, val body: String = "") {
    enum class Kind { CALL, DIAL, LOOKUP, WHATSAPP }
    companion object {
        private val patterns = listOf(
            Regex("""(?is)^(?:open\s+)?whats\s*app[,\s]+(?:and\s+)?(?:search(?:\s+for)?|find)\s+(.+?)(?:'s)?(?:\s+(?:number|contact))?[,.\s]+(?:and\s+|then\s+)?(?:send(?:\s+(?:him|her|them))?(?:\s+(?:a\s+)?message)?|message(?:\s+(?:him|her|them))?|text(?:\s+(?:him|her|them))?)[:\s]+(.+)$"""),
            Regex("""(?is)^(?:send\s+(?:a\s+)?(?:whats\s*app\s+)?message\s+to\s+|(?:message|text)\s+)(.+?)\s+(?:on|via)\s+whats\s*app[:\s]+(?:saying\s+)?(.+)$"""),
            Regex("""(?is)^(?:send\s+(?:a\s+)?)?whats\s*app\s+(?:message\s+to\s+)?(.+?)(?:\s*:\s*|\s+(?:saying|message|send)\s+)(.+)$"""),
            Regex("""(?is)^(.+?)\s+ko\s+whats\s*app\s+(?:pe|par)\s+(.+?)\s+(?:bhej|send)(?:\s+(?:do|de|kar do|kar de|karo))?[.!]?$""")
        )
        private fun target(s: String) = s.trim().trim('"','“','”').replace(Regex("""\s+"""), " ")
        fun parse(raw: String): PersonalTask? {
            val input = raw.trim().replace(Regex("""(?i)^(?:(?:please|bhai|hey hermes|hermes|can you|could you)[,\s]+)+"""), "")
            for (rule in patterns) {
                val m = rule.matchEntire(input) ?: continue
                val who = target(m.groupValues[1])
                val body = m.groupValues[2].trim().removeSurrounding("\"").removeSurrounding("“","”")
                if (who.length in 1..100 && body.isNotBlank()) return PersonalTask(Kind.WHATSAPP,who,body)
            }
            if (input.contains(Regex("""(?i)\b(?:whats\s*app|telegram|video|ai call|voip)\b"""))) return null
            val s = input.trimEnd('.','!','?')
            val call = Regex("""(?i)^(?:(?:make|place)\s+a\s+)?(call|dial|phone)(?:\s+to)?\s+(.+?)(?:\s+(?:please|now))?$""").matchEntire(s)
            val hindi = Regex("""(?i)^(.+?)\s+ko\s+(?:phone|call)\s+(?:laga|lagao|kar|karo|kijiye)(?:\s+(?:do|de))?$""").matchEntire(s)
            if (call != null || hindi != null) {
                val who = target(call?.groupValues?.get(2) ?: hindi!!.groupValues[1])
                if (who.length !in 1..100 || Regex("""(?i)\b(history|logs?|me|him|her|them|again|and|then|back|later|tomorrow)\b""").containsMatchIn(who)) return null
                return PersonalTask(if(call?.groupValues?.get(1).equals("dial",true)) Kind.DIAL else Kind.CALL,who)
            }
            val lookup = Regex("""(?i)^(?:find|search|look up|show)(?:\s+for)?\s+(?:the\s+)?(?:phone\s+)?(?:contact|number)(?:\s+(?:of|for|named))?\s+(.+)$""").matchEntire(s)
                ?: Regex("""(?i)^(?:find|search|look up|show)\s+(.+?)(?:'s)?\s+(?:phone\s+)?number$""").matchEntire(s)
            return lookup?.let { PersonalTask(Kind.LOOKUP,target(it.groupValues[1])) }
        }

        fun number(value: String): String? = value.replace(Regex("""[\s().-]"""),"")
            .takeIf { Regex("""\+?[0-9]{7,15}""").matches(it) }

        fun verifiedDraft(expected: String, body: String, header: String?, draft: String?): Boolean =
            expected.isNotBlank() && body.isNotBlank() && expected.equals(header?.trim(),true) && body == draft

        fun unsupportedClaim(text: String, succeeded: Set<String>): Boolean {
            val s = text.lowercase()
            if (Regex("""\b(i(?:'ve| have)? (?:just |successfully )?(?:called|dialed|dialled|placed (?:a |the )?call)|call (?:was )?(?:made|placed|connected|initiated)|calling now|call (?:kar di|laga di))\b""").containsMatchIn(s)) return true
            if (Regex("""\b(i (?:have |just )?(?:sent|messaged|texted)|message (?:was )?sent|bhej diya|sent successfully)\b""").containsMatchIn(s)) return true
            if (Regex("""\b(?:i (?:found|located|looked up)|contact found)\b""").containsMatchIn(s) && "search_contacts" !in succeeded && "find_nodes" !in succeeded && "observe" !in succeeded && ("contact" in s || "number" in s || s.any { it.isDigit() })) return true
            return Regex("""\b(?:dialer|dialler) (?:was )?opened\b|\bi (?:have )?opened (?:the )?dial[l]?er\b""").containsMatchIn(s)
        }
    }
}
