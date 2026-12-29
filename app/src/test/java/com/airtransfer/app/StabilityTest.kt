package com.airtransfer.app

import com.airtransfer.app.gesture.*
import org.junit.Assert.assertEquals
import org.junit.Test

class StabilityTest {
    private val fist = GestureClassificationResult(HandGesture.FIST, .95f, 0, true)
    private val palm = GestureClassificationResult(HandGesture.OPEN_PALM, .95f, 5, true)
    private val lost = GestureClassificationResult(HandGesture.NO_HAND, 0f, 0, false)

    @Test fun senderRequiresContinuousFistAndAllowsTravel() {
        val state = TemporalGestureStateMachine(grabHoldMs = 150)
        state.process(palm, 0)
        state.process(palm, 200)
        assertEquals(InteractionState.PALM_ARMED, state.process(fist, 250))
        state.process(lost, 300)
        assertEquals(InteractionState.PALM_ARMED, state.process(fist, 450))
        assertEquals(InteractionState.GRABBED, state.process(fist, 600))
        assertEquals(InteractionState.GRABBED, state.process(lost, 5500))
        assertEquals(InteractionState.CANCELLED, state.process(palm, 5700))
    }

    @Test fun localReleaseRequiresContinuousPalm() {
        val state = TemporalGestureStateMachine(grabHoldMs = 150, releaseHoldMs = 100)
        state.process(palm, 0)
        state.process(palm, 250)
        state.process(fist, 300)
        assertEquals(InteractionState.GRABBED, state.process(fist, 500))
        assertEquals(InteractionState.GRABBED, state.process(palm, 560))
        state.process(lost, 600)
        assertEquals(InteractionState.GRABBED, state.process(palm, 720))
        assertEquals(InteractionState.CANCELLED, state.process(palm, 835))
    }

    @Test fun receiverRequiresStableFistThenStableOpenPalm() {
        val state = TemporalGestureStateMachine()
        state.setReceiverExpecting(true)
        state.process(fist, 0)
        state.process(lost, 140)
        assertEquals(InteractionState.RECEIVER_EXPECTING, state.process(palm, 400))
        state.process(fist, 500)
        state.process(fist, 700)
        state.process(palm, 730)
        state.process(lost, 780)
        assertEquals(InteractionState.RECEIVER_FIST_DETECTED, state.process(palm, 850))
        assertEquals(InteractionState.COMPLETED, state.process(palm, 970))
    }
}
