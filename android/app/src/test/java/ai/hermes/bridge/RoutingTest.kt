package ai.hermes.bridge

import org.junit.Assert.*
import org.junit.Test

class RoutingTest {
    @Test fun botOverridesGlobal() {
        assertEquals("small", Routing.model(" small ", "large"))
        assertEquals("large", Routing.model("   ", "large"))
        assertEquals("large", Routing.model(null, "large"))
    }
    @Test fun approvalsAreNotInterchangeable() {
        assertEquals("local-123",Routing.localApproval("a-local-123"))
        assertNull(Routing.remoteApproval("a-local-123"))
        assertEquals("local-123",Routing.remoteApproval("a-peer-local-123"))
        assertNull(Routing.localApproval("a-peer-local-123"))
        assertNull(Routing.localApproval("a-a-local-123"))
    }
    @Test fun fallbackIsExplicitAndTransientOnly() {
        for(code in listOf(null,429,500,503)) assertTrue(Routing.retry(code,"primary","backup","alt"))
        for(code in listOf(400,401,403,404,422)) assertFalse(Routing.retry(code,"primary","backup","alt"))
        assertFalse(Routing.retry(null,"primary","primary","alt"))
        assertFalse(Routing.retry(500,"primary",null,"alt"))
        assertFalse(Routing.retry(429,"primary","backup"," "))
    }
}