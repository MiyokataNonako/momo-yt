package com.garapendewe.momo.youtube

import org.junit.Assert.assertEquals
import org.junit.Test

class YtLinksTest {

    @Test
    fun `a watch link or a short link is one video`() {
        assertEquals(YtLinks.Kind.VIDEO, YtLinks.kind("https://www.youtube.com/watch?v=abc123DEF_-"))
        assertEquals(YtLinks.Kind.VIDEO, YtLinks.kind("https://youtu.be/abc123DEF_-?si=share"))
        assertEquals(YtLinks.Kind.VIDEO, YtLinks.kind("https://m.youtube.com/shorts/abc123DEF_-"))
        assertEquals(YtLinks.Kind.VIDEO, YtLinks.kind("https://www.youtube.com/live/abc123DEF_-"))
    }

    @Test
    fun `a link that names a list is a playlist, also when it points at one video in it`() {
        assertEquals(YtLinks.Kind.PLAYLIST, YtLinks.kind("https://www.youtube.com/playlist?list=PLxyz"))
        assertEquals(YtLinks.Kind.PLAYLIST, YtLinks.kind("https://www.youtube.com/watch?v=abc123DEF_-&list=PLxyz&index=4"))
        assertEquals(YtLinks.Kind.PLAYLIST, YtLinks.kind("https://music.youtube.com/playlist?list=OLAK5uy_x"))
    }

    @Test
    fun `anything else is not something this add-on plays`() {
        assertEquals(YtLinks.Kind.OTHER, YtLinks.kind("https://www.youtube.com/@somechannel"))
        assertEquals(YtLinks.Kind.OTHER, YtLinks.kind("https://www.youtube.com/"))
        assertEquals(YtLinks.Kind.OTHER, YtLinks.kind("https://example.org/watch?v=abc123DEF_-"))
        assertEquals(YtLinks.Kind.OTHER, YtLinks.kind("not a link"))
    }

    @Test
    fun `the playlist address is the list alone, and the video it pointed at is kept as the start`() {
        val link = "https://www.youtube.com/watch?v=abc123DEF_-&list=PLxyz&index=4"
        assertEquals("https://www.youtube.com/playlist?list=PLxyz", YtLinks.playlistUrl(link))
        assertEquals("abc123DEF_-", YtLinks.videoId(link))
        assertEquals("abc123DEF_-", YtLinks.videoId("https://youtu.be/abc123DEF_-?si=share"))
        assertEquals(null, YtLinks.videoId("https://www.youtube.com/playlist?list=PLxyz"))
    }
}
