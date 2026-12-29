package uk.me.phi.weartok.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PcRemoteTest {
    private val pin = "abcdef01".repeat(8)
    private val code = "abcd1234".repeat(4)
    private fun pairing(ip: String) = "weartok://remote?host=$ip&port=18764&pin=$pin&code=$code"

    @Test fun acceptsOnlyTheThreePrivateRanges() {
        for (ip in listOf("10.0.0.9", "172.16.1.8", "172.31.255.4", "192.168.0.123")) {
            val target = requireNotNull(PcPairing.parse(pairing(ip)))
            assertEquals(ip, target.host)
            assertEquals(pin, target.pin)
            assertEquals(code, target.code)
        }
        for (ip in listOf("8.8.8.8", "127.0.0.1", "169.254.169.254", "172.15.0.1", "172.32.0.1",
            "192.168.000.9", "192.168.0.256", "192.168.0.1@example.com", "10.0.0.1/extra", "pc.local", "::1")) {
            assertNull(PcPairing.parse(pairing(ip)))
        }
    }

    @Test fun rejectsUnknownPortOrSchemeAndMalformedFields() {
        val valid = pairing("192.168.0.1")
        for (value in listOf(valid + "&host=10.0.0.1", valid.replace("18764", "18765"),
            valid.replace("weartok", "http"), valid.dropLast(1), valid.replace(pin, pin.uppercase()),
            valid + "#extra", valid.replace(code, "1".repeat(31) + "z"))) {
            assertNull(PcPairing.parse(value))
        }
        assertTrue(PcPairing.validToken(pin))
        assertFalse(PcPairing.validToken(pin + "\n"))
        assertFalse(PcPairing.validToken(code))
    }

    @Test fun allowsOnlyMediaKeys() {
        listOf("next", "previous", "toggle", "volume-up", "volume-down").forEach {
            assertTrue(PcPairing.accepts(it))
        }
        listOf("left", "space", "volume", "NEXT", "next ", "next\n", "../pair", "next?x=1").forEach {
            assertFalse(PcPairing.accepts(it))
        }
    }
}
