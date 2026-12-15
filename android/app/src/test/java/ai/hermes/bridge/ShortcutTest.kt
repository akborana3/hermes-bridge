package ai.hermes.bridge

import org.junit.Test
import org.junit.Assert.*

class ShortcutTest {
    @Test fun exactCommands() {
        assertEquals("whatsapp",LocalShortcut.parse("Bhai WhatsApp kholo")?.value)
        assertEquals("agenda",LocalShortcut.parse("aaj ka schedule")?.name)
        assertEquals("New Delhi",LocalShortcut.parse("Maps New Delhi")?.value)
        assertNull(LocalShortcut.parse("do not open YouTube"))
        assertNull(LocalShortcut.parse("open WhatsApp and send"))
    }
    @Test fun noShellSyntax() {
        assertEquals(listOf("/system/bin/df","-h","/data"),DiagnosticShell.argv("df -h /data"))
        for (cmd in listOf("id; uptime","date | id","cat /data","sh","id\nuptime","getprop","su")) {
            assertNull(LocalShortcut.parse("terminal $cmd"))
            assertTrue(runCatching { DiagnosticShell.argv(cmd) }.isFailure)
        }
    }
}
