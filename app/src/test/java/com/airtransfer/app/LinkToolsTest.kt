package com.airtransfer.app

import com.airtransfer.app.v3.LinkTools
import org.junit.Assert.*
import org.junit.Test

class LinkToolsTest {
    @Test fun preservesPlaylistAndEncodedParameters() {
        val url = "https://www.youtube.com/watch?v=abc&list=abc%2Bdef&t=25"
        assertEquals("https://www.youtube.com/watch?v=abc&list=abc%2Bdef&t=272s", LinkTools.at(url, "4:32"))
    }
    @Test fun replacesFragmentAndPreservesShareCode() {
        assertEquals("https://youtu.be/a-b?si=1&t=3723s", LinkTools.at("https://youtu.be/a-b?si=1#t=4", "1:02:03"))
    }
    @Test fun rejectsNonVideoAndUntrustedHosts() {
        listOf("https://youtube.com.fake/watch?v=x","https://www.youtube.com/playlist?list=1",
            "https://youtu.be@fake.com/video","https://drive.google.com/file/d/123","http://youtu.be/id")
            .forEach { assertNull(LinkTools.at(it,"0:30")) }
    }
    @Test fun trimsSharedUrlBeforeReplacingTimestamp() {
        assertEquals("https://youtu.be/id?t=61s", LinkTools.at(" https://youtu.be/id ", "1:01"))
    }
    @Test fun validatesMinutesAndSeconds() {
        listOf("-1:00","1:60","3:99:30","", "5:1", "a:b").forEach { assertNull(LinkTools.seconds(it)) }
        assertEquals(0, LinkTools.seconds("0:00"))
        assertEquals("https://m.youtube.com/shorts/abc?t=35s", LinkTools.at("https://m.youtube.com/shorts/abc","0:35"))
    }
}
