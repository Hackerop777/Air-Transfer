package com.airtransfer.app

import com.airtransfer.app.v3.Moment
import org.junit.Assert.*
import org.junit.Test

class MomentTest {
    private val id = "M7lc1UVf-VE"
    private val url = "https://youtu.be/$id"
    @Test fun extractsOneVideoFromATitle() {
        assertEquals(url, Moment.fromText("Title\n$url"))
        assertNull(Moment.fromText("$url https://other.example"))
        assertEquals(id, Moment.id("https://m.youtube.com/shorts/$id"))
        assertEquals(id, Moment.id("https://www.youtube.com/watch?list=a&v=$id"))
    }
    @Test fun neverAutomaticallyOpensUnknownTargets() {
        listOf("https://youtu.be.evil/$id", "http://youtu.be/$id", "https://youtu.be:8443/$id",
            "https://youtube.com@fake.test/$id", "https://youtube.com/watch?v=$id&v=$id",
            "https://www.youtube.com/redirect?q=$id", "$url/extra", "https://youtu.be/bad")
            .forEach { assertNull(Moment.id(it)) }
        assertNull(Moment.destination(url))
        assertNull(Moment.destination("$url?t=2&t=3"))
    }
    @Test fun canonicalDestinationDropsUnrelatedParameters() {
        assertEquals("https://www.youtube.com/watch?v=$id&t=272s", Moment.destination("$url?si=token&t=4m32s"))
        assertEquals(3723, Moment.start("$url#t=1h2m3s"))
        assertEquals(0, Moment.start("$url?start=0"))
        assertEquals(272, Moment.start("$url?time_continue=272"))
        assertEquals("1:02:03", Moment.format(3723))
    }
    @Test fun handlesSpeedAndPausedPositions() {
        assertEquals(272, Moment.position(272800, 5, 99999, 0f, false, 500000))
        assertEquals(275, Moment.position(272000, 2000, 4000, 1.5f, true, 500000))
        assertEquals(1, Moment.position(100, 100, 2100, .5f, true, 2000))
    }
    @Test fun refusesUnknownOrEndedPlayback() {
        assertNull(Moment.position(-1, 1, 2, 1f, true, 500))
        assertNull(Moment.position(100, 1, 2, 1f, true, -1))
        assertNull(Moment.position(100, 1, 501, 1f, true, 500))
        assertNull(Moment.position(100, 100, 50, 1f, true, 500))
        assertNull(Moment.position(100, 1, 2, Float.NaN, true, 500))
    }
}
