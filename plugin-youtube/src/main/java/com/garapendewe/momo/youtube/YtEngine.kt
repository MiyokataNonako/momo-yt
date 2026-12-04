package com.garapendewe.momo.youtube

import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.net.HttpURLConnection
import java.net.URL

/**
 * The one place that talks to the extraction engine (NewPipeExtractor). Everything else in the add-on sees only
 * [Video], [Entry] and [Listing], so the engine's version can be raised - or the engine swapped - without touching
 * the player or the page. All calls block on the network: use a worker thread.
 */
object YtEngine {

    /** A subtitle track of a video. */
    data class Subtitle(val label: String, val language: String, val url: String, val mime: String)

    /** One playable video, resolved. The stream addresses expire after a few hours. */
    data class Video(
        val title: String,
        val by: String,
        val cover: String?,
        val seconds: Long,
        val video: String,
        val audio: String?,
        val subtitles: List<Subtitle>,
        /** [video] is a playlist of segments in several qualities (a live broadcast), not one stream. */
        val adaptive: Boolean = false,
        /** Videos the site relates to this one, best first: what can play when this one ends. */
        val related: List<Entry> = emptyList(),
    )

    /** One row of a playlist: enough to show it, not yet resolved. */
    data class Entry(val title: String, val by: String, val cover: String?, val seconds: Long, val url: String)

    data class Listing(val title: String, val entries: List<Entry>)

    @Volatile private var ready = false

    @Synchronized
    private fun init() {
        if (ready) return
        NewPipe.init(Http)
        ready = true
    }

    /**
     * Resolve one video. [wantHeight] is the picture height to fetch (see [StreamPick]). A video the site refuses
     * to the current engine ("not available": made-for-kids videos, at the time of writing) is asked for again
     * through the older engine ([YtEngineOld]); if that is refused too, the first refusal is what is reported.
     */
    fun video(url: String, wantHeight: Int = StreamPick.DEFAULT_HEIGHT): Video =
        try {
            current(url, wantHeight)
        } catch (refused: ContentNotAvailableException) {
            runCatching { YtEngineOld.video(url, wantHeight) }.getOrElse { throw refused }
        }

    private fun current(url: String, wantHeight: Int): Video {
        init()
        val info = StreamInfo.getInfo(ServiceList.YouTube, url)
        val candidates = info.videoStreams.filter { it.isUrl }.map { StreamPick.Video(it.content, heightOf(it.resolution), true) } +
            info.videoOnlyStreams.filter { it.isUrl }.map { StreamPick.Video(it.content, heightOf(it.resolution), false) }
        val sounds = info.audioStreams.filter { it.isUrl }.map {
            val original = when (it.audioTrackType) {
                null -> null
                AudioTrackType.ORIGINAL -> true
                else -> false // dubbed, descriptive, secondary
            }
            StreamPick.Audio(it.content, it.averageBitrate.coerceAtLeast(0), original)
        }
        val choice = StreamPick.choose(candidates, sounds, wantHeight)
        val live = info.streamType == StreamType.LIVE_STREAM || info.streamType == StreamType.AUDIO_LIVE_STREAM
        val manifest = info.hlsUrl?.takeIf { it.isNotBlank() } ?: info.dashMpdUrl?.takeIf { it.isNotBlank() }
        val source = StreamPick.source(live, manifest, choice)
            ?: throw IllegalStateException("This video has no stream this add-on can play")
        return Video(
            title = info.name.orEmpty(),
            by = info.uploaderName.orEmpty(),
            cover = info.thumbnails.maxByOrNull { it.width }?.url,
            seconds = info.duration,
            video = source.video,
            audio = source.audio,
            adaptive = source.adaptive,
            related = runCatching {
                info.relatedItems.filterIsInstance<org.schabi.newpipe.extractor.stream.StreamInfoItem>().take(8).map {
                    YtEngine.Entry(it.name.orEmpty(), it.uploaderName.orEmpty(), it.thumbnails.maxByOrNull { t -> t.width }?.url, it.duration, it.url)
                }
            }.getOrDefault(emptyList()),
            subtitles = SubtitlePick.options(
                info.subtitles.filter { it.isUrl }.mapNotNull { s ->
                    val mime = when (s.format?.suffix) {
                        "vtt" -> "text/vtt"
                        "ttml" -> "application/ttml+xml"
                        "srt" -> "application/x-subrip"
                        else -> return@mapNotNull null
                    }
                    val name = s.displayLanguageName.orEmpty().ifBlank { s.languageTag.orEmpty() }
                    SubtitlePick.Track(name, s.languageTag.orEmpty(), s.isAutoGenerated, s.content, mime)
                },
            ),
        )
    }

    /** Read a playlist: its name and up to [limit] rows. */
    fun playlist(url: String, limit: Int = 200): Listing {
        init()
        val info = PlaylistInfo.getInfo(ServiceList.YouTube, url)
        val rows = ArrayList<StreamInfoItem>(info.relatedItems)
        var page = info.nextPage
        while (page != null && rows.size < limit) {
            val more = PlaylistInfo.getMoreItems(ServiceList.YouTube, url, page)
            rows += more.items
            page = more.nextPage
        }
        return Listing(
            title = info.name.orEmpty(),
            entries = rows.take(limit).map {
                Entry(it.name.orEmpty(), it.uploaderName.orEmpty(), it.thumbnails.maxByOrNull { t -> t.width }?.url, it.duration, it.url)
            },
        )
    }

    private fun heightOf(resolution: String?): Int = resolution?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0

    /** The engine's window to the network: plain HttpURLConnection, nothing kept between calls. */
    private object Http : Downloader() {
        private const val AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

        override fun execute(request: Request): Response {
            val connection = URL(request.url()).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = request.httpMethod()
                connection.connectTimeout = 15_000
                connection.readTimeout = 20_000
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", AGENT)
                request.headers().forEach { (name, values) ->
                    values.forEachIndexed { i, value ->
                        if (i == 0) connection.setRequestProperty(name, value) else connection.addRequestProperty(name, value)
                    }
                }
                request.dataToSend()?.let { body ->
                    connection.doOutput = true
                    connection.outputStream.use { it.write(body) }
                }
                val code = connection.responseCode
                val stream = if (code >= 400) connection.errorStream else connection.inputStream
                val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                val headers = connection.headerFields.filterKeys { it != null }
                return Response(code, connection.responseMessage, headers, text, connection.url.toString())
            } finally {
                connection.disconnect()
            }
        }
    }
}
