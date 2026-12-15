package ai.hermes.bridge

/** Whole user commands only. No model, screen text or relay input. */
data class LocalShortcut(val name: String,val key: String,val value: String) {
    companion object {
        fun parse(input: String): LocalShortcut? {
            val s = input.trim().replace(Regex("(?i)^(?:please|bhai|hermes)[, ]+"),"")
            Regex("(?i)^(?:open (whatsapp|telegram|instagram|chrome|youtube)|(whatsapp|telegram|instagram|chrome|youtube) (?:kholo|khol do))[.!]?$")
                .matchEntire(s)?.let { return LocalShortcut("open_app","pkg",(it.groupValues[1]+it.groupValues[2]).lowercase()) }
            Regex("(?i)^(?:map|maps|search maps for|navigate to) (.{1,180})$").matchEntire(s)?.let {
                return LocalShortcut("map_search","query",it.groupValues[1])
            }
            if (s.startsWith("terminal ",true) && s.substringAfter(" ") in DiagnosticShell.commands)
                return LocalShortcut("terminal","command",s.substringAfter(" "))
            return when(s.lowercase()) {
                "my agenda","agenda","today's calendar","aaj ka schedule" -> LocalShortcut("agenda","hours","24")
                "battery","battery status","battery kitni hai" -> LocalShortcut("health","detail","battery")
                "device info","phone info" -> LocalShortcut("device_info","detail","summary")
                else -> null
            }
        }
    }
}
