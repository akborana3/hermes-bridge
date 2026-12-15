package ai.hermes.bridge

import java.util.concurrent.TimeUnit

/** Execute only read-only Android utilities. Never evaluate remote strings as shell programs. */
object DiagnosticShell {
    val commands = listOf("uptime","df -h /data","uname -m","date","id",
        "getprop ro.build.version.release","getprop ro.build.version.sdk","getprop ro.product.model")
    fun argv(input: String): List<String> {
        val fixed = commands.singleOrNull { it == input.trim() } ?: error("Choose a listed diagnostic command.")
        val parts = fixed.split(" ")
        return listOf("/system/bin/"+parts.first())+parts.drop(1)
    }
    fun run(input: String): String {
        val proc = ProcessBuilder(argv(input)).redirectErrorStream(true).start()
        try {
            check(proc.waitFor(3,TimeUnit.SECONDS)) { "Command timed out." }
            val text = proc.inputStream.bufferedReader().use { reader ->
                val buf = CharArray(4096)
                String(buf,0,reader.read(buf).coerceAtLeast(0)).trim()
            }
            check(proc.exitValue()==0) { text.ifBlank { "Command failed." } }
            return text
        } finally { proc.destroyForcibly() }
    }
}
