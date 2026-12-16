package ai.hermes.bridge

import org.junit.Assert.*
import org.junit.Test

class LiveRulesTest {
    @Test fun directCommands() {
        assertEquals("down",Instant.parse("neeche karo")?.value)
        assertEquals("back",Instant.parse("wapas")?.value)
        assertEquals("guide",Instant.parse("Guide Search")?.action)
        assertEquals("hello",Instant.parse("Type hello")?.value)
        assertEquals("tap_text",Instant.parse("tap Search")?.action)
        assertNull(Instant.parse("please do not tap Send"))
        assertNull(Instant.parse("show me the phone number"))
        assertTrue(EngineRules.isStop("Ruko!"))
        assertFalse(EngineRules.isStop("don't stop"))
        assertEquals("Telegram",EngineRules.speechPreview("open telegram and find Alex"))
    }
    @Test fun staleRetries() {
        val g=ProgressGuard()
        val key=EngineRules.signature("tap_node","node-1-20")
        assertTrue(g.accept(key,"first"))
        assertTrue(g.accept("observe","first",true))
        assertFalse(g.accept(EngineRules.signature("tap_node","node-44-20"),"first"))
        assertTrue(g.accept(key,"second"))
        assertTrue(g.accept("observe","first",true))
        assertTrue(g.accept("observe","first",true))
        assertFalse(g.accept("observe","first",true))
    }
    @Test fun fastModelBoundary() {
        assertTrue(EngineRules.shortRequest("Where is search?",false,1))
        assertFalse(EngineRules.shortRequest("Send a message",false,1))
        assertFalse(EngineRules.shortRequest("Analyze attachment",true,1))
        assertFalse(EngineRules.shortRequest("Look again",false,2))
    }
    @Test fun lessonsExcludeSensitiveControls() {
        for (s in listOf("Pay","Send","OTP","123456","email@example.com","Delete","Call","")) assertFalse(s,EngineRules.validName(s))
        assertTrue(EngineRules.validName("Search"))
        assertEquals(ApprovalPolicy.Risk.ALWAYS,ApprovalPolicy.risk("tap_node",target=ApprovalPolicy.Risk.ALWAYS))
        assertEquals(ApprovalPolicy.Risk.BLOCK,ApprovalPolicy.risk("tap_node",target=ApprovalPolicy.Risk.BLOCK))
    }
    @Test fun voiceOnlyStartsNonCommittingSteps() {
        assertNull(VoiceCommand.opening("Open Telegram and search Deep"))
        assertNull(VoiceCommand.opening("Hermes open Telegram and send"))
        assertNull(VoiceCommand.opening("Hermes open Settings and search WiFi"))
        assertEquals("telegram",VoiceCommand.opening("Hey Hermes open Telegram and search Deep"))
        assertEquals("pause",VoiceCommand.body("Hermes pause"))
        assertTrue(VoiceCommand.local("Scroll down"))
        assertFalse(VoiceCommand.local("Type Hello"))
        assertFalse(VoiceCommand.local("Tap Send"))
        assertFalse(VoiceCommand.local("call Alex"))
    }
}
