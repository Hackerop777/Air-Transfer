package com.airtransfer.app

import com.airtransfer.app.v3.sampleFactor
import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewTest {
    @Test fun neverUsesZeroForSmallImages() {
        assertEquals(1, sampleFactor(1, 1, 1080))
        assertEquals(1, sampleFactor(1080, 720, 1080))
    }
    @Test fun boundsLandscapeAndPortraitScreenshots() {
        assertEquals(2, sampleFactor(1480, 720, 1080))
        assertEquals(2, sampleFactor(1080, 2392, 1280))
        assertEquals(8, sampleFactor(7680, 4320, 1080))
    }
    @Test(expected = IllegalArgumentException::class)
    fun invalidLimitIsRejected() { sampleFactor(100, 100, 0) }
}
