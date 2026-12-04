package com.garapendewe.momo.youtube

/**
 * Chooses which of a video's streams to play, for a wanted picture height.
 *
 * The dash shows the picture 360 lines high, but the site's 360-line streams are squeezed hard (about half a
 * megabit) and look blocky even at that size; a 720-line stream shrunk to 360 looks clearly cleaner, at three to
 * four times the data. So the height is the rider's choice ([HEIGHTS]). Nothing above 720 is offered: on a
 * 360-line picture it looks no better, at about twice the data and twice the work for the phone.
 */
object StreamPick {

    /** The picture heights offered, lowest data use first. */
    val HEIGHTS = listOf(360, 480, 720)
    const val DEFAULT_HEIGHT = 720

    data class Video(val url: String, val height: Int, val withSound: Boolean)
    /** [original]: the language the video was made in (true), a dub or description (false), or not labelled (null). */
    data class Audio(val url: String, val kbps: Int, val original: Boolean? = null)

    /** What to play: [video], and a separate [audio] to join to it when the picture has no sound of its own. */
    data class Choice(val video: String, val audio: String?)

    /** What the player is given: [video], a separate [audio] to join to it if any, and whether [video] is a
     *  playlist of short segments in several qualities ([adaptive]) rather than one stream. */
    data class Source(val video: String, val audio: String?, val adaptive: Boolean)

    /**
     * A live broadcast is played from its playlist ([manifest]). The site also lists plain streams for one, but
     * they are not files: they answer for the first quarter megabyte and then hang, so the player shows one
     * picture and waits for ever. Anything else plays its plain streams ([choice]); the playlist is the last
     * resort when there is no plain stream at all.
     */
    fun source(live: Boolean, manifest: String?, choice: Choice?): Source? = when {
        live && manifest != null -> Source(manifest, null, adaptive = true)
        choice != null -> Source(choice.video, choice.audio, adaptive = false)
        manifest != null -> Source(manifest, null, adaptive = true)
        else -> null
    }

    fun choose(videos: List<Video>, audios: List<Audio>, wantHeight: Int): Choice? {
        // How well a height fits: the tallest that is not above the wanted one; failing that, the shortest above it.
        fun fit(height: Int) = if (height <= wantHeight) height else -height
        fun best(list: List<Video>) = list.maxByOrNull { fit(it.height) }

        // The sound is always the original language: a dub is never picked for sounding better. Tracks the site
        // does not label come next (a video with one language has no labels), and a dub only if there is nothing else.
        val sound = (audios.filter { it.original == true }.ifEmpty { audios.filter { it.original == null } }.ifEmpty { audios })
            .maxByOrNull { it.kbps }
        val whole = best(videos.filter { it.withSound })
        val pictureOnly = best(videos.filter { !it.withSound })
        return when {
            // A picture-only stream needs a sound stream to be worth more than one that has its own.
            pictureOnly != null && sound != null && (whole == null || fit(pictureOnly.height) > fit(whole.height)) ->
                Choice(pictureOnly.url, sound.url)
            whole != null -> Choice(whole.url, null)
            pictureOnly != null -> Choice(pictureOnly.url, sound?.url) // silent if there is truly nothing else
            else -> null
        }
    }
}
