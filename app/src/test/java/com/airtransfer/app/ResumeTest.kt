package com.airtransfer.app

import com.airtransfer.app.v3.*
import java.io.*
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ResumeTest {
    @get:Rule val dir = TemporaryFolder()
    private val bytes = ByteArray(750001) { (it * 29).toByte() }
    private val ref = BundleRef(UUID.randomUUID(), Kind.DOCUMENT, bytes.size.toLong(), 1)
    private fun wire(offset: Long): ByteArray {
        val item = Item(dir.newFile().apply { writeBytes(bytes) }, "file", "application/octet-stream")
        return ParcelWire.source(ref, listOf(item), offset) {}.use { it.readBytes() }
    }
    @Test fun onlyMissingBytesAreSent() {
        val partial = dir.newFile()
        val full = wire(0)
        assertTrue(runCatching { ParcelWire.read(ref, full.copyOf(422222).inputStream(), dir.root, partial) {} }.isFailure)
        val retained = partial.length()
        assertTrue(retained in 1..422221L)
        val rest = wire(retained)
        assertEquals(retained, (full.size - rest.size).toLong())
        val received = ParcelWire.read(ref, rest.inputStream(), dir.root, partial) {}.single()
        assertArrayEquals(bytes, received.file.readBytes())
    }
    @Test fun alteredPrefixCannotPass() {
        val partial = dir.newFile().apply { writeBytes(byteArrayOf(42)) }
        val data = wire(1)
        assertTrue(runCatching { ParcelWire.read(ref, data.inputStream(), dir.root, partial) {} }.isFailure)
    }
    @Test fun offsetBoundsAndTrailerOnly() {
        assertTrue(runCatching { wire(-1) }.isFailure)
        assertTrue(runCatching { wire(ref.size + 1) }.isFailure)
        val partial = dir.newFile().apply { writeBytes(bytes) }
        ParcelWire.read(ref, wire(ref.size).inputStream(), dir.root, partial) {}
        assertArrayEquals(bytes, partial.readBytes())
    }
    @Test fun resumedRateCountsOnlyNewBytes() {
        assertEquals(1.0, TransferStats(3145728, 4194304, 1000000000, true, 2097152).rate, .0001)
    }
}
