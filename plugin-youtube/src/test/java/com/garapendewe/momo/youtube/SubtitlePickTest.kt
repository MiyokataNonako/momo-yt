package com.garapendewe.momo.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitlePickTest {

    private fun track(language: String, auto: Boolean = false, name: String = language) =
        SubtitlePick.Track(name, language, auto, "https://caps.example/t?lang=$language" + (if (auto) "&kind=asr" else ""), "application/ttml+xml")

    private fun labels(tracks: List<SubtitlePick.Track>) = SubtitlePick.options(tracks).map { it.label }

    @Test
    fun `a video with many languages offers only English and Bahasa Indonesia`() {
        val tracks = listOf(track("ar"), track("en"), track("da"), track("id"), track("zh-TW"), track("ja"))
        assertEquals(listOf("English", "Bahasa Indonesia"), labels(tracks))
    }

    @Test
    fun `a video with no English of its own offers English translated by the site from what it has`() {
        val options = SubtitlePick.options(listOf(track("ja"), track("ko")))
        assertEquals(listOf("Auto-translated (English)"), options.map { it.label })
        assertEquals("https://caps.example/t?lang=ja&tlang=en", options[0].url)
    }

    @Test
    fun `the translation starts from a track a person wrote, not from the machine's guess, when there is one`() {
        val options = SubtitlePick.options(listOf(track("ja", auto = true), track("ja")))
        assertEquals("https://caps.example/t?lang=ja&tlang=en", options.single().url)
    }

    @Test
    fun `machine-made English is still English, and is labelled as such`() {
        assertEquals(listOf("English (auto)"), labels(listOf(track("en", auto = true))))
    }

    @Test
    fun `written English is preferred to machine-made English, and regional English counts`() {
        val options = SubtitlePick.options(listOf(track("en", auto = true), track("en-GB")))
        assertEquals(listOf("English"), options.map { it.label })
        assertTrue(options[0].url.contains("lang=en-GB"))
    }

    @Test
    fun `Indonesian is found under either of its language codes`() {
        assertEquals(listOf("Auto-translated (English)", "Bahasa Indonesia"), labels(listOf(track("in"))))
        assertEquals(listOf("Auto-translated (English)", "Bahasa Indonesia (auto)"), labels(listOf(track("id", auto = true))))
    }

    @Test
    fun `a video with no subtitles at all offers nothing`() {
        assertEquals(emptyList<String>(), labels(emptyList()))
    }
}
