package ai.hermes.bridge

import org.junit.Assert.*
import org.junit.Test

class PrivacyRulesTest {
    @Test fun silenceBeatsEveryVoiceRoute() {
        assertEquals(PrivacyRules.Voice.SILENT,PrivacyRules.voice(true,true))
        assertEquals(PrivacyRules.Voice.SILENT,PrivacyRules.voice(true,false))
        assertEquals(PrivacyRules.Voice.DEVICE,PrivacyRules.voice(false,false))
        assertEquals(PrivacyRules.Voice.ONLINE,PrivacyRules.voice(false,true))
    }

    @Test fun secureEndpointsPreservePrefixesAndRejectSecretsInUrls() {
        assertTrue(PrivacyRules.pairingUrl("wss://relay.example:9443/home/phone"))
        assertEquals("https://relay.example:9443/home",PrivacyRules.relayBase("wss://relay.example:9443/home/phone"))
        assertEquals("https://relay.example", PrivacyRules.relayBase("https://relay.example/"))
        for (s in listOf("ws://one/phone","http://one/phone","wss://a@one/phone",
            "wss://relay/phone?token=value","wss://host:0/phone","wss://host:70000/phone",
            "wss://host/#x","wss://host/../phone","wss://host/%2f/phone","bad value")) {
            assertNull(s, PrivacyRules.relayBase(s))
            assertFalse(s, PrivacyRules.pairingUrl(s))
        }
        assertFalse(PrivacyRules.pairingUrl("wss://host"))
        assertEquals("https://p.example/v1",PrivacyRules.providerBase(" https://p.example/v1/chat/completions/ "))
        assertNull(PrivacyRules.providerBase("https://provider.example/?api_key=secret"))
        assertNull(PrivacyRules.providerBase("http://p.example"))
        assertNull(PrivacyRules.providerBase("https://token@p.example"))
    }

    @Test fun providerAndRelayRejectAmbiguousPaths() {
        for (path in listOf("/../app", "/.", "/..", "/%2E%2e", "/v1/.%2e", "/sub/%2e",
                            "/tenant%2Fapi", "/a%5cb", "/name%00", "/x%0Ay")) {
            assertNull(path, PrivacyRules.providerBase("https://api.example$path"))
            assertNull(path, PrivacyRules.relayBase("wss://relay.example$path/phone"))
            assertFalse(path, PrivacyRules.pairingUrl("wss://relay.example$path/phone"))
        }
        assertEquals("https://api.example/team.v1", PrivacyRules.providerBase("https://api.example/team.v1/models"))
        assertTrue(PrivacyRules.pairingUrl("wss://relay.example/team.v1/phone"))
    }

    @Test fun crashSummariesOmitMessagesAndFilenames() {
        val failure=IllegalStateException("private URL",IllegalArgumentException("secret"))
        failure.stackTrace=arrayOf(StackTraceElement("Test","open","private-token-file",5))
        val out=PrivacyRules.diagnostic(failure,33,"9.3")
        assertTrue(out.contains("Test.open"))
        assertTrue(out.contains("IllegalArgumentException"))
        assertFalse(out.contains("private"))
        assertFalse(out.contains("secret"))
        assertTrue(out.length<=4096)
    }
}
