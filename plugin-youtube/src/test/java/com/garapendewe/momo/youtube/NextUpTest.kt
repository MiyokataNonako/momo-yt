package com.garapendewe.momo.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextUpTest {

    private fun entry(id: String) = YtEngine.Entry("title $id", "by", null, 60, "https://www.youtube.com/watch?v=$id")

    @Test
    fun `the first related video is what plays next`() {
        val next = NextUp.pick(related = listOf(entry("bbbbbbbbbbb"), entry("ccccccccccc")), played = listOf("https://youtu.be/aaaaaaaaaaa"))
        assertEquals("https://www.youtube.com/watch?v=bbbbbbbbbbb", next?.url)
    }

    @Test
    fun `a video already played this session is passed over, however its link was written`() {
        // The site likes to suggest the video you came from: without this two videos would alternate for ever.
        val next = NextUp.pick(
            related = listOf(entry("aaaaaaaaaaa"), entry("bbbbbbbbbbb"), entry("ccccccccccc")),
            played = listOf("https://youtu.be/aaaaaaaaaaa", "https://m.youtube.com/watch?v=bbbbbbbbbbb&t=10"),
        )
        assertEquals("https://www.youtube.com/watch?v=ccccccccccc", next?.url)
    }

    @Test
    fun `with nothing new to offer, nothing plays next`() {
        assertNull(NextUp.pick(related = listOf(entry("aaaaaaaaaaa")), played = listOf("https://youtu.be/aaaaaaaaaaa")))
        assertNull(NextUp.pick(related = emptyList(), played = emptyList()))
    }
}
