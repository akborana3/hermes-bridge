package ai.hermes.bridge

import org.junit.Assert.*
import org.junit.Test

class PersonalTaskTest {
    @Test fun oneTaskForSearchAndMessage() {
        val expected = PersonalTask(PersonalTask.Kind.WHATSAPP,"Alex Roommate","hello")
        for (command in listOf(
            "open WhatsApp search Alex Roommate number and message him hello",
            "WhatsApp Alex Roommate: hello",
            "message Alex Roommate on WhatsApp hello",
            "Alex Roommate ko WhatsApp pe hello bhej do"
        )) assertEquals(command,expected,PersonalTask.parse(command))
    }
    @Test fun preserveMessage() {
        assertEquals("Hello! & tea? ☕",PersonalTask.parse("WhatsApp Alex: Hello! & tea? ☕")?.body)
    }
    @Test fun normalCallsAndLookups() {
        assertEquals(PersonalTask(PersonalTask.Kind.CALL,"Alex"),PersonalTask.parse("Call Alex"))
        assertEquals(PersonalTask(PersonalTask.Kind.CALL,"Alex"),PersonalTask.parse("Bhai Alex ko call laga"))
        assertEquals(PersonalTask.Kind.DIAL,PersonalTask.parse("Dial 5550101010")?.kind)
        assertEquals(PersonalTask.Kind.LOOKUP,PersonalTask.parse("Find Alex's number")?.kind)
        assertNull(PersonalTask.parse("Do not call Alex"))
        assertNull(PersonalTask.parse("Call history"))
        assertNull(PersonalTask.parse("Call Alex and then call Sam"))
        assertNull(PersonalTask.number("*123#"))
    }
    @Test fun verifyExactContactAndMessage() {
        assertTrue(PersonalTask.verifiedDraft("Alex","Hello","alex","Hello"))
        assertFalse(PersonalTask.verifiedDraft("Alex","Hello","Alex Work","Hello"))
        assertFalse(PersonalTask.verifiedDraft("Alex","Hello","Alex","Hello!"))
        assertFalse(PersonalTask.verifiedDraft("Alex","Hello",null,"Hello"))
    }
    @Test fun rejectFalseClaims() {
        for (s in listOf("I called that number", "The dialer opened", "I sent the message","I found the contact"))
            assertTrue(s,PersonalTask.unsupportedClaim(s,emptySet()))
        assertFalse(PersonalTask.unsupportedClaim("I found the contact",setOf("search_contacts")))
        assertFalse(PersonalTask.unsupportedClaim("You can place the call manually.",emptySet()))
    }
}