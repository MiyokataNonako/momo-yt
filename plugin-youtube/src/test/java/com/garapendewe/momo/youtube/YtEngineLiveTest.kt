package com.garapendewe.momo.youtube

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Talks to the real site, so it is skipped unless the environment variable YT_LIVE is set: run it by hand after
 * raising the engine's version, or when playback stops working, to see whether the engine still resolves a video.
 */
class YtEngineLiveTest {

    @Test
    fun `the engine resolves a public video to a playable stream`() {
        assumeTrue(System.getenv("YT_LIVE") != null)
        // YT_LIVE_URL names another video to try (one a rider reported as not playing, say).
        val url = System.getenv("YT_LIVE_URL")?.takeIf { it.isNotBlank() } ?: "https://www.youtube.com/watch?v=jNQXAC9IVRw"
        val video = YtEngine.video(url)
        println("LIVE url=$url title=${video.title} by=${video.by} seconds=${video.seconds} separateAudio=${video.audio != null} subtitles=${video.subtitles.map { it.label }} cover=${video.cover != null} related=${video.related.size} next=${NextUp.pick(video.related, listOf(url))?.title}")
        assertTrue(video.title.isNotBlank())
        assertTrue(video.video.startsWith("http"))
    }

    @Test
    fun `the engine reads a public playlist`() {
        assumeTrue(System.getenv("YT_LIVE") != null)
        val list = YtEngine.playlist("https://www.youtube.com/playlist?list=PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI", limit = 30)
        println("LIVE playlist=${list.title} entries=${list.entries.size} first=${list.entries.firstOrNull()?.title}")
        assertTrue(list.entries.isNotEmpty())
    }

    @Test
    fun `a made-for-kids video, which the current engine is refused, still resolves`() {
        assumeTrue(System.getenv("YT_LIVE") != null)
        // Reported by the owner as not playing (2026-11-14): the site answered "This video is not available".
        val video = YtEngine.video("https://youtu.be/Rj6aa9wxW3c")
        println("LIVE kids title=${video.title} seconds=${video.seconds} separateAudio=${video.audio != null} subtitles=${video.subtitles.map { it.label }}")
        assertTrue(video.title.isNotBlank())
        assertTrue(video.video.startsWith("http"))
    }
}
