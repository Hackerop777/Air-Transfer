package com.airtransfer.app

import com.airtransfer.app.v3.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.net.InetAddress
import java.util.UUID

class RecoveryTest {
    @get:Rule val dir = TemporaryFolder()
    private val ref = BundleRef(UUID.randomUUID(), Kind.DOCUMENT, 32, 1)
    private fun entry(rx: Boolean) = Checkpoint("peer", ref, Item(dir.newFile(if (rx) "ax-42.data" else "share-42.data"),
        "doc", "application/octet-stream"), rx, 1000)

    @Test fun partialMustMatchTrustedPeerAndLifetime() {
        val record = entry(true)
        assertTrue(record.valid(setOf("peer"), 2000))
        assertFalse(record.valid(setOf("someone"), 2000))
        assertFalse(record.valid(setOf("peer"), 86402000))
        assertFalse(record.valid(setOf("peer"), 900))
    }
    @Test fun wrongSizeOrDeletedFileIsRejected() {
        val tx = entry(false)
        assertFalse(tx.valid(setOf("peer"), 1000))
        tx.item.file.writeBytes(ByteArray(32))
        assertTrue(tx.valid(setOf("peer"), 1000))
        tx.item.file.delete()
        assertFalse(tx.valid(setOf("peer"), 1000))
        val rx = entry(true)
        rx.item.file.writeBytes(ByteArray(33))
        assertFalse(rx.valid(setOf("peer"), 1000))
    }
    @Test fun offerIsPrivateNumericAndBounded() {
        val request = LanOffer("192.168.0.10", 40000, UUID.randomUUID())
        assertEquals(request, LanOffer.parse(request.toString()))
        listOf("127.0.0.1", "example.com", "192.168.0.256", "8.8.8.8").forEach {
            assertNull(LanOffer.parse(request.copy(host = it).toString()))
        }
        assertNull(LanOffer.parse(request.copy(port = 0).toString()))
    }
    @Test fun restrictToCurrentWifiSubnet() {
        val local = InetAddress.getByName("192.168.1.42")
        assertTrue(sameSubnet(local, InetAddress.getByName("192.168.1.45"), 24))
        assertFalse(sameSubnet(local, InetAddress.getByName("192.168.2.45"), 24))
        assertFalse(sameSubnet(local, InetAddress.getByName("192.168.1.45"), 0))
    }
}
