package io.nekohasekai.screensharing.privacy

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyPolicyTest {
    @Test fun magicPacketContainsSixSyncBytesAndSixteenCopiesOfTheAdapterAddress() {
        val packet = requireNotNull(WakeOnLan.packet("00:11:22:33:44:55"))
        assertEquals(102, packet.size)
        assertArrayEquals(ByteArray(6) { -1 }, packet.copyOfRange(0, 6))
        for (i in 0 until 16) {
            val start = 6 + i * 6
            assertArrayEquals(byteArrayOf(0, 17, 34, 51, 68, 85), packet.copyOfRange(start, start + 6))
        }
        assertArrayEquals(packet, WakeOnLan.packet("001122334455"))
        assertArrayEquals(packet, WakeOnLan.packet("00-11-22-33-44-55"))
    }

    @Test fun invalidOrMulticastAddressCannotBeWoken() {
        listOf("", "00:11:22:33:44", "00:11:22:33:44:ZZ", "000000000000", "FFFFFFFFFFFF", "01005E000001")
            .forEach { assertNull(WakeOnLan.packet(it)) }
    }

    @Test fun subnetMaskControlsDirectedBroadcast() {
        val host = byteArrayOf(10, 15, 23, 14)
        assertArrayEquals(byteArrayOf(10, 15, 23, -1), WakeOnLan.broadcast(host, 24))
        assertArrayEquals(byteArrayOf(10, 15, 31, -1), WakeOnLan.broadcast(host, 20))
        assertArrayEquals(byteArrayOf(10, 15, 23, 15), WakeOnLan.broadcast(host, 30))
        assertNull(WakeOnLan.broadcast(host, 31))
        assertNull(WakeOnLan.broadcast(host, 0))
        assertNull(WakeOnLan.broadcast(ByteArray(16), 24))
    }

    @Test fun helperPairingCodeIsRecognizedInPlainOrRichText() {
        val token = "mpr1." + "a".repeat(43) + "." + "A_-0".repeat(8)
        assertTrue(ClipboardPolicy.containsPairingCode(token))
        assertTrue(ClipboardPolicy.containsPairingCode("<p>$token</p>"))
        assertFalse(ClipboardPolicy.containsPairingCode(token.dropLast(1)))
        assertFalse(ClipboardPolicy.containsPairingCode("mpr1.example"))
    }

    @Test fun explicitClipboardActionsRespectDirectionAndSensitiveFlag() {
        for (sending in listOf(false, true)) {
            val direction = if (sending) "send" else "receive"
            assertTrue(ClipboardPolicy.allows(direction, sending, false, false, false))
            assertFalse(ClipboardPolicy.allows(direction, !sending, true, false, true))
            assertFalse(ClipboardPolicy.allows("manual", sending, false, false, true))
            assertTrue(ClipboardPolicy.allows("manual", sending, true, false, false))
            assertFalse(ClipboardPolicy.allows("manual", sending, true, true, false))
            assertFalse(ClipboardPolicy.allows("both", sending, false, true, false))
            assertTrue(ClipboardPolicy.allows("both", sending, true, true, true))
            assertFalse(ClipboardPolicy.allows("unknown", sending, true, false, true))
        }
    }
}
