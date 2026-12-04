package com.garapendewe.momo.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamPickTest {

    private fun v(height: Int, withSound: Boolean, url: String = "v$height${if (withSound) "s" else ""}") =
        StreamPick.Video(url, height, withSound)

    private fun a(kbps: Int) = StreamPick.Audio("a$kbps", kbps)

    @Test
    fun `a stream that carries its own sound is preferred at the wanted height`() {
        // The dash shows the picture 360 lines high: more than that is bandwidth spent on nothing.
        val pick = StreamPick.choose(listOf(v(720, false), v(360, true), v(360, false), v(144, true)), listOf(a(128)), wantHeight = 360)!!
        assertEquals("v360s", pick.video)
        assertNull(pick.audio)
    }

    @Test
    fun `with no such stream, the picture-only one at the wanted height is joined with the best sound`() {
        val pick = StreamPick.choose(listOf(v(1080, false), v(480, false), v(360, false)), listOf(a(50), a(128), a(70)), wantHeight = 360)!!
        assertEquals("v360", pick.video)
        assertEquals("a128", pick.audio)
    }

    @Test
    fun `the tallest picture not above the wanted height is taken`() {
        val pick = StreamPick.choose(listOf(v(720, false), v(240, false), v(144, false)), listOf(a(128)), wantHeight = 360)!!
        assertEquals("v240", pick.video)
    }

    @Test
    fun `when every picture is taller than wanted, the shortest is taken`() {
        val pick = StreamPick.choose(listOf(v(1080, false), v(720, false)), listOf(a(128)), wantHeight = 360)!!
        assertEquals("v720", pick.video)
    }

    @Test
    fun `a much sharper picture-only stream beats a tiny one that has sound`() {
        // 144 lines with sound would look awful beside 360 without: take the sharper and join the sound.
        val pick = StreamPick.choose(listOf(v(144, true), v(360, false)), listOf(a(128)), wantHeight = 360)!!
        assertEquals("v360", pick.video)
        assertEquals("a128", pick.audio)
    }

    @Test
    fun `picture-only streams are no use without any sound stream, unless nothing else exists`() {
        assertEquals("v144s", StreamPick.choose(listOf(v(144, true), v(360, false)), emptyList(), wantHeight = 360)!!.video)
        val silent = StreamPick.choose(listOf(v(360, false)), emptyList(), wantHeight = 360)!!
        assertEquals("v360", silent.video)
        assertNull(silent.audio)
    }

    @Test
    fun `no picture at all is nothing to play`() {
        assertNull(StreamPick.choose(emptyList(), listOf(a(128)), wantHeight = 360))
    }

    @Test
    fun `asking for 720 takes the 720 picture and never anything above it`() {
        val pick = StreamPick.choose(listOf(v(2160, false), v(1080, false), v(720, false), v(360, true)), listOf(a(128)), wantHeight = 720)!!
        assertEquals("v720", pick.video)
        assertEquals("a128", pick.audio)
    }

    @Test
    fun `asking for 1080 takes the 1080 picture and never 4K`() {
        val pick = StreamPick.choose(listOf(v(2160, false), v(1080, false), v(720, false)), listOf(a(128)), wantHeight = 1080)!!
        assertEquals("v1080", pick.video)
    }

    @Test
    fun `the heights offered stop at 720, which is also the default`() {
        assertEquals(listOf(360, 480, 720), StreamPick.HEIGHTS)
        assertEquals(720, StreamPick.DEFAULT_HEIGHT)
    }

    // --- Which sound: the language the video was made in ---

    private fun sound(url: String, kbps: Int, original: Boolean?) = StreamPick.Audio(url, kbps, original)

    @Test
    fun `a dubbed track is never chosen over the original, however good its sound`() {
        val pick = StreamPick.choose(listOf(v(720, false)), listOf(sound("dub-id", 160, false), sound("orig", 128, true), sound("dub-es", 160, false)), wantHeight = 720)!!
        assertEquals("orig", pick.audio)
    }

    @Test
    fun `among several original tracks the best sound wins`() {
        val pick = StreamPick.choose(listOf(v(720, false)), listOf(sound("orig-low", 50, true), sound("orig-high", 128, true), sound("dub", 160, false)), wantHeight = 720)!!
        assertEquals("orig-high", pick.audio)
    }

    @Test
    fun `a video whose tracks are not labelled plays its best sound, as before`() {
        val pick = StreamPick.choose(listOf(v(720, false)), listOf(sound("a", 50, null), sound("b", 128, null)), wantHeight = 720)!!
        assertEquals("b", pick.audio)
    }

    @Test
    fun `an unlabelled track is taken before a dub when nothing is marked original`() {
        val pick = StreamPick.choose(listOf(v(720, false)), listOf(sound("dub", 160, false), sound("plain", 96, null)), wantHeight = 720)!!
        assertEquals("plain", pick.audio)
    }

    // --- A live broadcast is played from its playlist ---

    private val plain = StreamPick.Choice("picture", "sound")

    @Test
    fun `a live broadcast plays from its playlist, even when the site also lists plain streams`() {
        // The plain addresses of a live broadcast answer for the first quarter megabyte and then hang (owner's
        // report, 2026-11-14): the player showed one picture and waited for ever.
        val play = StreamPick.source(live = true, manifest = "https://m/hls", choice = plain)!!
        assertEquals("https://m/hls", play.video)
        assertNull(play.audio)
        assertEquals(true, play.adaptive)
    }

    @Test
    fun `an ordinary video plays its plain streams, playlist or not`() {
        val play = StreamPick.source(live = false, manifest = "https://m/hls", choice = plain)!!
        assertEquals("picture", play.video)
        assertEquals("sound", play.audio)
        assertEquals(false, play.adaptive)
    }

    @Test
    fun `with no plain stream at all the playlist is used, and with neither there is nothing to play`() {
        assertEquals("https://m/hls", StreamPick.source(live = false, manifest = "https://m/hls", choice = null)!!.video)
        assertNull(StreamPick.source(live = true, manifest = null, choice = null))
    }

    @Test
    fun `a live broadcast with no playlist falls back to its plain streams`() {
        assertEquals("picture", StreamPick.source(live = true, manifest = null, choice = plain)!!.video)
    }
}
