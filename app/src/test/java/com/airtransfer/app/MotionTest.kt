package com.airtransfer.app

import com.airtransfer.app.v3.revealRadius
import com.airtransfer.app.v3.revealReady
import org.junit.Assert.*
import org.junit.Test

class MotionTest {
    @Test fun pullsInAndExpandsToEveryCorner() {
        for (edge in listOf(360f, 720f, 1280f, 2048f)) {
            val radii = (0..100).map { revealRadius(it / 100f, 80f, edge) }
            assertEquals(80f, radii.first(), .001f)
            assertEquals(68.48f, radii[9], .001f)
            assertTrue(radii.take(10).zipWithNext().all { (a,b) -> a >= b })
            assertTrue(radii.drop(9).zipWithNext().all { (a,b) -> a <= b })
            assertEquals(edge, radii.last(), .001f)
        }
    }

    @Test fun clampsAnimationOvershoot() {
        assertEquals(90f, revealRadius(-1f, 90f, 480f), .001f)
        assertEquals(480f, revealRadius(1.1f, 90f, 480f), .001f)
    }

    @Test fun waitsForTheReceivedImage() {
        assertFalse(revealReady(true, false, false, false))
        assertFalse(revealReady(true, true, true, false))
        assertTrue(revealReady(true, true, true, true))
        assertTrue(revealReady(true, true, false, false))
        assertFalse(revealReady(false, true, true, true))
    }
}