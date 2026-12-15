package ai.hermes.bridge

import ai.hermes.bridge.ApprovalPolicy.Risk
import org.junit.Test
import org.junit.Assert.*

class ApprovalPolicyTest {
    @Test fun telegramDraft() {
        val row=ApprovalPolicy.gesture("Deep Roommate",false,false,true)
        assertEquals(Risk.ROUTINE,ApprovalPolicy.risk("act","tap",row))
        assertEquals(Risk.ROUTINE,ApprovalPolicy.risk("tap_text","",row))
        val composer=ApprovalPolicy.gesture("Type a message",true,false,true)
        assertEquals(Risk.ROUTINE,ApprovalPolicy.risk("act","text",composer))
        assertEquals(Risk.ROUTINE,ApprovalPolicy.risk("act","back"))
        assertEquals(Risk.ROUTINE,ApprovalPolicy.risk("scroll"))
        assertEquals(Risk.REVIEW,ApprovalPolicy.gesture("",false,false,false))
    }
    @Test fun deliberateEffects() {
        for (s in listOf("Send","send_button","sendMessage","भेजें","Post","Call")) {
            val level=ApprovalPolicy.gesture(s,false,false,true)
            assertEquals(s,Risk.REVIEW,level)
            assertTrue(ApprovalPolicy.needsReview(level,false,false))
            assertFalse(ApprovalPolicy.needsReview(level,false,true))
            assertTrue(ApprovalPolicy.needsReview(level,true,true))
        }
        assertEquals(Risk.BLOCK,ApprovalPolicy.gesture("input",true,true,true))
        for (s in listOf("Delete chat","pay_now","Security","OTP","Verify")) {
            assertEquals(Risk.ALWAYS,ApprovalPolicy.gesture(s,false,false,true))
        }
        for(action in listOf("ai_call","file_delete","screenshot","sms_list","location"))
            assertTrue(ApprovalPolicy.needsReview(ApprovalPolicy.risk(action),false,true))
    }
    @Test fun bounds() {
        val session=ApprovalSession("alpha",1000)
        assertTrue(session.active("alpha",999))
        assertFalse(session.active("alpha",1000))
        assertFalse(session.active("beta",999))
        for(pkg in listOf("com.android.settings","com.google.android.permissioncontroller","com.android.systemui","self","com.mybank.mobile"))
            assertTrue(ApprovalPolicy.protectedPackage(pkg,"self"))
        assertFalse(ApprovalPolicy.protectedPackage("org.telegram.messenger","self"))
    }
}
