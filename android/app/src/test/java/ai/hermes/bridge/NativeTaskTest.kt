package ai.hermes.bridge

import org.junit.Assert.*
import org.junit.Test

class NativeTaskTest {
    @Test fun draftIsLocalAndExact() {
        val example="open telegram and search testing userbot and agent group and write hello from Hermes app"
        val task=NativeTask.parse(example)!!
        assertEquals("telegram_draft",task.action)
        assertEquals("testing userbot and agent group",task.who)
        assertEquals("hello from Hermes app",task.draft)
        assertTrue(MessengerLabels.matches("Group. Testing Userbot and Agent Group, 12 members",task.who,true))
        assertFalse(MessengerLabels.matches("Testing Userbot and Agent Group 2",task.who,true))
        assertFalse(MessengerLabels.matches("Somebody else, "+task.who,task.who,false))
        assertNull(NativeTask.parse("open Telegram and search Alex and send hello"))
        assertEquals(MessengerLabels.Draft.PRESERVE,MessengerLabels.draft("mine","hello"))
        assertEquals(MessengerLabels.Draft.WRITE,MessengerLabels.draft("","hello"))
        assertEquals(MessengerLabels.Draft.VERIFY,MessengerLabels.draft("hello","hello"))
        assertEquals(ApprovalPolicy.Risk.ROUTINE,ApprovalPolicy.risk(task.action))
    }
    @Test fun ownerRoutesInEitherMode() {
        for (s in listOf("open telegram search testing userbot group and write hello there",
            "open telegram, search testing userbot group and write hello there")) {
            assertTrue(OwnerCommand.phone(s,null))
            assertEquals(NativeTask("telegram","testing userbot group","hello"),NativeTask.parse(s))
            assertTrue(OwnerCommand.phone("retry",s))
        }
        assertEquals("hello there",NativeTask.parse("telegram Friends: hello there")?.draft)
        assertEquals("hello there",NativeTask.parse("Telegram Friends and write \"hello there\"")?.draft)
        assertTrue(OwnerCommand.phone("battery",null))
        assertTrue(OwnerCommand.phone("Open WhatsApp",null))
        assertFalse(OwnerCommand.phone("retry","write a poem"))
        assertFalse(OwnerCommand.phone("hi",null))
        assertFalse(OwnerCommand.phone("what is telegram",null))
        assertEquals("Sending…",RelayTurn("a",100).label(110))
        assertEquals("Waiting for reply · 9s",RelayTurn("a",100).label(9100))
        assertEquals("Typing…",RelayTurn("a",100,"Typing…").label(9100))
    }
    @Test fun groupMetadataAndNearMatches() {
        val name="testing userbot group"
        assertEquals(listOf(name,"testing userbot"),MessengerLabels.queries(name,true))
        assertEquals(listOf(name),MessengerLabels.queries(name,false))
        assertTrue(MessengerLabels.matches("Group. Testing\u00A0Userbot, 42 members",name,true,true))
        assertTrue(MessengerLabels.matches("\u200eTesting Userbot Group\n42 members",name,true))
        assertFalse(MessengerLabels.matches("Testing Userbot",name,true,true))
        assertFalse(MessengerLabels.matches("Testing Userbot 2, 42 members",name,true,true))
        assertFalse(MessengerLabels.matches("Testing Userbot and Agent Group",name,false,true))
        assertTrue(MessengerLabels.related("Testing Userbot and Agent Group","testing userbot"))
    }
    @Test fun nativeCallRouting() {
        assertEquals(NativeTask("telegram","Aman"),NativeTask.parse("call Aman on Telegram"))
        assertEquals(NativeTask("whatsapp","Deep Roommate"),NativeTask.parse("WhatsApp call Deep Roommate"))
        assertEquals(NativeTask("telegram","Deep"),NativeTask.parse("Deep ko Telegram par call karo"))
        assertNull(PersonalTask.parse("Call Aman on Telegram"))
        assertNull(NativeTask.parse("WhatsApp video call Aman"))
        assertNull(NativeTask.parse("Show Telegram call history"))
        assertNull(NativeTask.parse("Telegram call Aman and send hi"))
        assertFalse(NativeTask.voiceControl("Video Call"))
        assertTrue(NativeTask.voiceControl("Voice call"))
        assertEquals(ApprovalPolicy.Risk.REVIEW,ApprovalPolicy.risk("telegram_call"))
    }
    @Test fun retryDoesNotBecomeAnotherGoal() {
        for(s in listOf("retry","Complete my last task","phir se","resume previous task")) assertTrue(NativeTask.retry(s))
        assertFalse(NativeTask.retry("retry calling Aman"))
        assertTrue(NativeTask.greeting("Hi!"))
        assertFalse(NativeTask.greeting("hi call Aman"))
        assertEquals(10,Routing.delay(503,null))
        assertEquals(20,Routing.delay(429,"2"))
        assertNull(Routing.delay(429,"50"))
        assertNull(Routing.delay(403,null))
    }
    @Test fun oneCallOnlyWithinWindow() {
        val grant=AnswerWindow("Telegram",100,200)
        assertTrue(grant.active("Telegram",60099))
        assertFalse(grant.active("Telegram",60100))
        assertFalse(grant.active("WhatsApp",110))
        assertFalse(AnswerWindow.eligible(100,200,"Voice call",false))
        assertFalse(AnswerWindow.eligible(201,200,"Video call",false))
        assertFalse(AnswerWindow.eligible(201,200,"Incoming call",null))
        assertTrue(AnswerWindow.eligible(201,200,"Incoming voice call",null))
        assertFalse(AnswerWindow.eligible(201,200,"Incoming voice call",true))
    }
}
