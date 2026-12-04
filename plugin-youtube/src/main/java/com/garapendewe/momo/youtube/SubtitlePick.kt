package com.garapendewe.momo.youtube

/**
 * Which subtitles the page offers. A video can carry dozens of languages; a rider wants three at most, so the list
 * is: English, Bahasa Indonesia, and - when the video has no English of its own - English translated by the site
 * from whatever it does have.
 */
object SubtitlePick {

    /** One subtitle track as the site lists it. [auto]: made by speech recognition, not written by a person. */
    data class Track(val name: String, val language: String, val auto: Boolean, val url: String, val mime: String)

    fun options(tracks: List<Track>): List<YtEngine.Subtitle> {
        fun speaks(track: Track, vararg codes: String): Boolean {
            val tag = track.language.lowercase()
            return codes.any { tag == it || tag.startsWith("$it-") }
        }
        // Of one language, the track a person wrote before the machine's.
        fun best(vararg codes: String) = tracks.filter { speaks(it, *codes) }.minByOrNull { if (it.auto) 1 else 0 }
        fun offer(track: Track, label: String) =
            YtEngine.Subtitle(if (track.auto) "$label (auto)" else label, track.language, track.url, track.mime)

        val english = best("en")
        val indonesian = best("id", "in") // "in" is the old code for Indonesian, still in use
        val out = ArrayList<YtEngine.Subtitle>(3)
        if (english == null) {
            // The site translates any track on request: "tlang" on the track's own address.
            tracks.minByOrNull { if (it.auto) 1 else 0 }?.let { base ->
                out += YtEngine.Subtitle("Auto-translated (English)", "en", base.url + "&tlang=en", base.mime)
            }
        } else {
            out += offer(english, "English")
        }
        if (indonesian != null) out += offer(indonesian, "Bahasa Indonesia")
        return out
    }
}
