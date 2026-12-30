package com.airtransfer.app

import com.airtransfer.app.v3.*
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPairGenerator

class TrustTest {
    private val keys = KeyPairGenerator.getInstance("EC").apply { initialize(256) }
    private val phone = keys.generateKeyPair()
    private val pin = Identity.fingerprint(phone.public)
    private val channel = ByteArray(32) { it.toByte() }
    private val message = Identity.sign(phone, channel, true)

    @Test fun correctPeerOnFreshChannel() {
        assertEquals(pin, Identity.verify(message, channel, false, pin))
        assertEquals(pin, Identity.verify(message, channel, false, null))
    }
    @Test fun rejectsDifferentPeer() {
        val other = keys.generateKeyPair()
        assertNull(Identity.verify(Identity.sign(other, channel, true), channel, false, pin))
    }
    @Test fun rejectsStaleOrReflectedProof() {
        assertNull(Identity.verify(message, ByteArray(32), false, pin))
        assertNull(Identity.verify(message, channel, true, pin))
    }
    @Test fun rejectsInvalidFrames() {
        for (bytes in listOf(ByteArray(0), message.copyOf(105), ByteArray(385))) {
            assertNull(Identity.verify(bytes, channel, false, pin))
        }
    }
    @Test fun rateAndRemainingUseBinaryUnits() {
        val sample = TransferStats(4L shl 20, 16L shl 20, 2000000000L, true)
        assertEquals(2.0, sample.rate, 0.001)
        assertEquals(6L, sample.remaining)
        assertEquals("2.00 MiB/s", sample.speed())
        assertNull(sample.copy(nanos = 0).remaining)
        assertNull(sample.copy(bytes = sample.total).remaining)
    }

    @Test fun requestMissingReceiptOnceAndWarnBeforeRetrying() {
        val timer = TransferDeadline(Phase.SENDING)
        assertEquals(DeadlineAction.WAIT, timer.check(12000, false))
        assertEquals(DeadlineAction.WAIT, timer.check(9999, true))
        assertEquals(DeadlineAction.QUERY, timer.check(10000, true))
        assertEquals(DeadlineAction.WAIT, timer.check(59999, true))
        assertEquals(DeadlineAction.UNCONFIRMED, timer.check(60000, true))
    }

    @Test fun stalledOffersAndIncompleteTransfersTimeOut() {
        for (phase in listOf(Phase.WAITING, Phase.OFFERED)) {
            assertEquals(DeadlineAction.TIMEOUT, TransferDeadline(phase).check(15000, false))
        }
        assertEquals(DeadlineAction.TIMEOUT, TransferDeadline(Phase.SENDING).check(60000, false))
        assertEquals(DeadlineAction.TIMEOUT, TransferDeadline(Phase.RECEIVING).check(60000, true))
    }
}
