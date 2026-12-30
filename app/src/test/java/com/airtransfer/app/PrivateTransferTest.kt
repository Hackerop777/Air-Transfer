package com.airtransfer.app

import com.airtransfer.app.v3.*
import java.io.*
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PrivateTransferTest {
    @get:Rule val folder = TemporaryFolder()
    private val id = UUID.randomUUID()
    private val ref = BundleRef(id, Kind.PHOTO, 4L, 1)

    @Test fun offerContainsNoIdentityOrContent() {
        assertEquals("O|$id|PHOTO|4|1", ref.offer())
        assertEquals(ref, BundleRef.parse(ref.offer()))
    }

    @Test fun onlyChosenPeerAndCurrentIdCanAcceptOnce() {
        val offered = Exchange("one", ref, Phase.OFFERED)
        assertNull(offered.accept("two", id))
        assertNull(offered.accept("one", UUID.randomUUID()))
        val sending = offered.accept("one", id)!!
        assertEquals(Phase.SENDING, sending.phase)
        assertNull(sending.accept("one", id))
        assertEquals(Phase.RECEIVING, offered.copy(phase = Phase.WAITING).accept("one", id)?.phase)
    }

    @Test fun rejectBadOffers() {
        listOf("", "O|bad|PHOTO|1|1", "O|$id|LINK|65537|1", "O|$id|TEXT|-1|1",
            "O|$id|BATCH|10|21", "O|$id|PHOTO|10|2", "O|$id|VIDEO|999999999999|1",
            "O|$id|PHOTO|10|1|extra").forEach { assertNull(BundleRef.parse(it)) }
    }

    private fun data(bytes: ByteArray, name: String = "photo.jpg") =
        Item(folder.newFile().apply { writeBytes(bytes) }, name, "image/jpeg")

    private fun pack(bundle: BundleRef, items: List<Item>): ByteArray {
        val out = ByteArrayOutputStream()
        ParcelWire.write(bundle, items, out) {}
        return out.toByteArray()
    }

    @Test fun largeMultiItemRoundTripWithBoundedProgress() {
        val files = listOf(data(ByteArray(2100000) { it.toByte() }, "../hidden.jpg"), data(byteArrayOf(1)))
        val bundle = BundleRef(id, Kind.BATCH, 2100001, 2)
        val dir = folder.newFolder()
        var last = 0L
        val received = ParcelWire.read(bundle, pack(bundle, files).inputStream(), dir) {
            assertTrue(it > last && it <= bundle.size)
            last = it
        }
        assertEquals(bundle.size, last)
        files.zip(received).forEach { (a,b) ->
            assertArrayEquals(a.file.readBytes(), b.file.readBytes())
            assertEquals(dir, b.file.parentFile)
            assertFalse(b.name.contains('/'))
        }
    }

    @Test fun interruptedOrCorruptBatchLeavesNoFiles() {
        val dir = folder.newFolder()
        val batch = ref.copy(kind = Kind.BATCH, count = 2)
        val encoded = pack(batch, listOf(data(byteArrayOf(1,2)), data(byteArrayOf(3,4))))
        listOf(encoded.copyOf(encoded.size - 2), encoded.clone().apply { this[lastIndex] = (last()+1).toByte() }).forEach {
            assertTrue(runCatching { ParcelWire.read(batch, it.inputStream(), dir) {} }.isFailure)
            assertEquals(0, dir.listFiles()!!.size)
        }
    }

    @Test fun rejectStaleStreamOrInconsistentMetadata() {
        val encoded = pack(ref, listOf(data(byteArrayOf(1,2,3,4))))
        val dir = folder.newFolder()
        listOf(ref.copy(id = UUID.randomUUID()), ref.copy(size = 2), ref.copy(size = 5), ref.copy(kind = Kind.LINK)).forEach {
            assertTrue(runCatching { ParcelWire.read(it, encoded.inputStream(), dir) {} }.isFailure)
            assertEquals(0, dir.listFiles()!!.size)
        }
    }

    @Test fun onlyExplicitHttpsLinksAreActionable() {
        val url = "https://youtu.be/example?t=272"
        assertEquals(url, webLink(url))
        listOf("javascript:alert(1)", "file:///test", "intent://example", "https://trusted.com@evil.com",
            "https://example.org some text", "content://my.provider/file").forEach { assertNull(webLink(it)) }
    }

    @Test fun directStreamSupportsSmallReadsAndClose() {
        val items = listOf(data(byteArrayOf(1, 2, 3, 4)))
        val stream = ParcelWire.source(ref, items) {}
        val bytes = ByteArrayOutputStream()
        assertEquals(0, stream.read(ByteArray(0)))
        while (true) {
            val next = stream.read()
            if (next < 0) break
            bytes.write(next)
        }
        assertArrayEquals(pack(ref, items), bytes.toByteArray())
        stream.close()
        assertThrows(IOException::class.java) { stream.read() }
    }

    @Test fun changedSizeFailsInsteadOfSendingPartialFile() {
        val item = data(byteArrayOf(1, 2, 3, 4))
        ParcelWire.source(ref, listOf(item)) {}.use { stream ->
            item.file.writeBytes(byteArrayOf(1))
            assertThrows(IOException::class.java) { stream.readBytes() }
        }
    }
}
