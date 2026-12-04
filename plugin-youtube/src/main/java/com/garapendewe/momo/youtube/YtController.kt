package com.garapendewe.momo.youtube

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import com.garapendewe.momo.plugin.CanvasLink
import com.garapendewe.momo.plugin.CanvasRequest
import com.garapendewe.momo.plugin.PluginEntry
import com.garapendewe.momo.projection.SlotProjector
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * The add-on's runtime, independent of any screen: it resolves what a link points at, owns the one player and its
 * claim on MOMO's canvas (the player draws into a surface MOMO provides; MOMO adds its map, encodes and sends), and
 * keeps [YtService] (a foreground service) running while it plays, so a video keeps
 * showing with the phone's screen off. [YtActivity] observes [state] through [listener] and drives it.
 *
 * Everything here runs on the main thread except the engine calls and the cover download, which go to [work] and
 * come back; [turn] tells a result that arrives late (the rider already picked something else) from a current one.
 */
@OptIn(UnstableApi::class)
object YtController : SlotProjector.Listener, CanvasLink.Events {

    data class State(
        val on: Boolean = false,
        val loading: Boolean = false,
        /** Playback has been started (the player and the canvas claim exist); false while a video is only loaded. */
        val started: Boolean = false,
        /** The player is filling its buffer: nothing moves yet, but it is working. */
        val buffering: Boolean = false,
        val playing: Boolean = false,
        val title: String = "",
        val by: String = "",
        val cover: Bitmap? = null,
        /** The list being played; one row for a single video. */
        val items: List<YtEngine.Entry> = emptyList(),
        val index: Int = -1,
        /** The playlist's name; null when a single video was opened. */
        val listTitle: String? = null,
        val subtitles: List<YtEngine.Subtitle> = emptyList(),
        /** Index into [subtitles]; -1 is off. */
        val subtitle: Int = -1,
        val positionMs: Long = 0,
        val durationMs: Long = 0,
        val onDash: Boolean = false,
        /** Stopped with the Stop button: still loaded, and Play starts it again. */
        val stopped: Boolean = false,
        val status: String = "",
    )

    private const val TAG = "YtController"
    private const val BITRATE = 8_000_000
    private const val AGENT = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newSingleThreadExecutor()
    private var app: Context? = null

    @Volatile
    var state = State()
        private set

    /** The page observes state here; invoked on the main thread. */
    @Volatile
    var listener: ((State) -> Unit)? = null

    private var canvas: CanvasLink? = null
    private var projector: SlotProjector? = null
    private var current: YtEngine.Video? = null
    /** Whether MOMO's live map sits beside the picture. Changing it during play changes the layout on the dash. */
    var showMap = true
        set(value) { field = value; canvas?.setLayout(fullScreen = !value) }
    /** Whether a related video follows when the last one ends. */
    @Volatile var autoNext = true
    private var askedAt = 0L
    private var lastWaitLog = 0L
    private var stalledAt = 0L
    private var wantHeight = StreamPick.DEFAULT_HEIGHT
    private var turn = 0

    private val tick = object : Runnable {
        override fun run() {
            projector?.player?.let { p ->
                // A start that hangs raises no error by itself. Every five seconds it has been waiting, say what the
                // player is doing (warning level: kept in a release build), so a hang can be explained afterwards.
                val waited = if (askedAt != 0L) System.currentTimeMillis() - askedAt else 0L
                if (waited >= 5000 && waited / 5000 != lastWaitLog) {
                    lastWaitLog = waited / 5000
                    Log.w(TAG, "still not playing after ${waited / 1000} s: state=${p.playbackState} playWhenReady=${p.playWhenReady} held=${p.playbackSuppressionReason} loading=${p.isLoading} buffered=${p.totalBufferedDuration} ms at=${p.currentPosition} ms")
                }
                update {
                    it.copy(
                        positionMs = p.currentPosition.coerceAtLeast(0), durationMs = p.duration.takeIf { d -> d > 0 } ?: it.durationMs,
                        buffering = (p.playbackState == Player.STATE_BUFFERING && p.playWhenReady).also { b ->
                            if (b && !it.buffering && it.positionMs > 0) { stalledAt = System.currentTimeMillis(); Log.i(TAG, "stalled at ${it.positionMs} ms") }
                            if (!b && it.buffering && stalledAt != 0L) { Log.i(TAG, "resumed after ${System.currentTimeMillis() - stalledAt} ms, buffered ${p.totalBufferedDuration} ms"); stalledAt = 0L }
                        },
                    )
                }
            }
            main.postDelayed(this, 1000)
        }
    }

    /**
     * Load what [link] points at: one video, or a playlist (at the video the link pointed at, if any). With
     * [autoplay] it starts playing at once (a link shared to MOMO); without, it waits for Play (a pasted link).
     */
    fun open(context: Context, link: String, autoplay: Boolean) {
        val ctx = context.applicationContext.also { app = it }
        val kind = YtLinks.kind(link)
        if (kind == YtLinks.Kind.OTHER) { update { it.copy(status = ctx.getString(R.string.yt_not_a_video)) }; return }
        val mine = ++turn
        // A new link replaces what was playing, but in the SAME player and on the same claim of the canvas: the
        // picture area stays where it is and only its content changes.
        val keep = state.started && projector != null
        projector?.player?.pause()
        current = null
        update { State(on = true, loading = true, status = ctx.getString(R.string.yt_reading), started = keep, onDash = keep && it.onDash) }
        main.removeCallbacks(tick); main.post(tick)
        work.execute {
            try {
                val wanted = YtLinks.videoId(link)
                // A list that cannot be read (private, or one the site makes up per viewer) is no reason to refuse
                // the video the link also points at: play that one alone.
                val listing = if (kind != YtLinks.Kind.PLAYLIST) null else try {
                    YtEngine.playlist(YtLinks.playlistUrl(link)!!).takeIf { it.entries.isNotEmpty() || wanted == null }
                } catch (e: Exception) {
                    if (wanted == null) throw e
                    Log.w(TAG, "list not readable, playing the one video: ${e.message}")
                    null
                }
                if (listing != null) {
                    val start = listing.entries.indexOfFirst { wanted != null && YtLinks.videoId(it.url) == wanted }.coerceAtLeast(0)
                    main.post {
                        if (mine != turn) return@post
                        if (listing.entries.isEmpty()) { fail(ctx.getString(R.string.yt_empty_list)); return@post }
                        update { it.copy(items = listing.entries, listTitle = listing.title) }
                        play(start, start = autoplay)
                    }
                } else {
                    val url = YtLinks.videoUrl(wanted!!)
                    main.post {
                        if (mine != turn) return@post
                        update { it.copy(items = listOf(YtEngine.Entry("", "", null, 0, url)), listTitle = null) }
                        play(0, start = autoplay)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "open failed", e)
                main.post { if (mine == turn) fail(ctx.getString(R.string.yt_failed, e.message ?: e.javaClass.simpleName)) }
            }
        }
    }

    /** Fetch the picture at [height] lines from now on; what is playing is fetched again, keeping its place. */
    fun setQuality(height: Int) {
        if (height == wantHeight) return
        wantHeight = height
        if (state.on && state.index >= 0 && !state.loading) {
            // The same video, fetched again: its subtitle choice stays.
            play(state.index, projector?.player?.currentPosition ?: 0, start = state.started, keepSubtitle = true)
        }
    }

    /**
     * Load row [index] of the list and, with [start], play it from [startMs]; without, it waits for Play. A new
     * video starts with subtitles off; [keepSubtitle] is for loading the same video again (another quality).
     */
    fun play(index: Int, startMs: Long = 0, start: Boolean = true, keepSubtitle: Boolean = false) {
        val ctx = app ?: return
        val entry = state.items.getOrNull(index) ?: return
        val mine = ++turn
        main.removeCallbacks(tick); main.post(tick) // it may have been stopped
        val wasSubtitle = if (keepSubtitle) state.subtitles.getOrNull(state.subtitle) else null
        projector?.player?.pause()
        update {
            it.copy(
                index = index, loading = true, playing = false, stopped = false, title = entry.title, by = entry.by, cover = null,
                subtitles = emptyList(), subtitle = -1, positionMs = startMs, durationMs = entry.seconds * 1000,
                status = ctx.getString(R.string.yt_reading),
            )
        }
        work.execute {
            try {
                val t0 = System.currentTimeMillis()
                val video = YtEngine.video(entry.url, wantHeight)
                val t1 = System.currentTimeMillis()
                val cover = (video.cover ?: entry.cover)?.let(::picture)
                Log.i(TAG, "resolved in ${t1 - t0} ms, cover in ${System.currentTimeMillis() - t1} ms")
                main.post {
                    if (mine != turn || !state.on) return@post
                    current = video
                    update {
                        it.copy(
                            loading = false, title = video.title, by = video.by, cover = cover,
                            subtitles = video.subtitles, durationMs = video.seconds * 1000, status = "",
                            // By language and label, not by position: the list is fetched anew each time.
                            subtitle = video.subtitles.indexOfFirst { s -> wasSubtitle != null && s.language == wasSubtitle.language && s.label == wasSubtitle.label },
                        )
                    }
                    if (start) show(video, startMs)
                }
            } catch (e: Exception) {
                Log.w(TAG, "resolve failed", e)
                main.post {
                    if (mine != turn) return@post
                    update { it.copy(loading = false, status = ctx.getString(R.string.yt_failed, e.message ?: e.javaClass.simpleName)) }
                }
            }
        }
    }

    fun next() { if (state.index + 1 < state.items.size) play(state.index + 1) }
    fun previous() { if (state.index > 0) play(state.index - 1) }
    /** Play or pause. On a video that is loaded but not started, Play starts it (on the dash, if connected). */
    fun playPause() {
        val player = projector?.player
        when {
            player != null -> if (player.isPlaying) player.pause() else player.play()
            state.loading -> {}
            // Stopped earlier: the video is still loaded on the page, so Play starts it again where it was. It
            // is fetched afresh, because the stream addresses it had only last a few hours.
            state.stopped && state.index >= 0 -> play(state.index, state.positionMs, start = true, keepSubtitle = true)
            else -> current?.let { show(it, 0) }
        }
    }
    fun seekTo(ms: Long) { projector?.player?.seekTo(ms) }

    /** Show subtitle track [index] of the current video (-1 turns them off), keeping the place. */
    fun setSubtitle(index: Int) {
        val video = current ?: return
        if (index == state.subtitle) return
        update { it.copy(subtitle = index) }
        if (projector != null) show(video, startMs = projector?.player?.currentPosition ?: 0) // else: applied at Play
    }

    /**
     * Stop playing and let go of the dash. The video (or list) stays loaded on the page, so Play starts it again;
     * [forget] clears the page too (a failure, or MOMO going away).
     */
    fun stop(forget: Boolean = false) {
        turn++
        main.removeCallbacks(tick)
        val at = projector?.player?.currentPosition ?: state.positionMs
        teardown()
        if (forget || state.index < 0) {
            current = null
            update { State(status = it.status) }
        } else {
            update {
                it.copy(started = false, stopped = true, playing = false, buffering = false, loading = false, onDash = false, positionMs = at, status = "")
            }
        }
        app?.let { YtService.stop(it) }
    }

    // --- Player and canvas (main thread) ---

    /** Give the player [video]: start the pipeline on the first video, reuse it afterwards. */
    private fun show(video: YtEngine.Video, startMs: Long) {
        val ctx = app ?: return
        askedAt = System.currentTimeMillis()
        lastWaitLog = 0L
        val source = source(ctx, video, state.subtitle)
        // A live broadcast starts at "now" (the player's own choice), not at the start of what the site keeps of it.
        val from = if (video.adaptive && startMs == 0L) C.TIME_UNSET else startMs
        projector?.player?.let { p ->
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setMaxVideoSize(Int.MAX_VALUE, wantHeight).build()
            p.setMediaSource(source, from)
            p.prepare(); p.play()
            return
        }
        YtService.start(ctx)
        // The player first: it plays (sound, and the picture on the page) whether or not there is a dash to draw on.
        projector = SlotProjector(ctx, listener = this).also { projector ->
            projector.start { exo ->
                exo.setAudioAttributes(
                    AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                    true, // pause for calls and navigation prompts
                )
                // A playlist offers every quality up to 1080p: keep to the one the rider chose.
                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                    .setMaxVideoSize(Int.MAX_VALUE, wantHeight).build()
                exo.setMediaSource(source, from)
            }
        }
        update { it.copy(started = true, onDash = false, status = ctx.getString(R.string.yt_no_dash)) }
        // Then a place on MOMO's canvas. The surface arrives on onCanvas when the dash is connected (now, or later).
        canvas = CanvasLink(ctx, this).also { it.claim(CanvasRequest(fullScreen = !showMap, fps = 30, bitrate = BITRATE, zoom = true)) }
    }

    // --- CanvasLink.Events (main thread) ---

    /** MOMO's surface to draw into, or none for now (no scooter, or the link dropped): the player carries on. */
    override fun onCanvas(surface: Surface?, width: Int, height: Int) {
        val ctx = app ?: return
        projector?.setSurface(surface, width, height)
        Log.w(TAG, if (surface != null) "on the dash, ${width}x$height" else "not on the dash for now")
        update { it.copy(onDash = surface != null, status = if (surface != null) "" else ctx.getString(R.string.yt_no_dash)) }
    }

    /** MOMO gave the dash to another mode, or the rider stopped or left it. Stop. */
    override fun onRevoked() {
        val ctx = app
        stop()
        update { it.copy(status = ctx?.getString(R.string.yt_revoked).orEmpty()) }
    }

    override fun onUnavailable(reason: CanvasLink.Reason) {
        val ctx = app ?: return
        canvas = null
        when (reason) {
            // A development build may be tried with no MOMO at all: the video then plays on the page only.
            CanvasLink.Reason.NO_MOMO -> if (!PluginEntry.debuggable(ctx)) fail(ctx.getString(R.string.yt_need_momo))
            CanvasLink.Reason.OLD_MOMO -> fail(ctx.getString(R.string.yt_old_momo))
            CanvasLink.Reason.REFUSED -> fail(ctx.getString(R.string.yt_refused))
        }
    }

    private fun source(ctx: Context, video: YtEngine.Video, subtitle: Int): MediaSource {
        val http = DefaultHttpDataSource.Factory().setUserAgent(AGENT).setAllowCrossProtocolRedirects(true)
        // In bounded pieces: an open-ended download is slowed to a crawl after its first few megabytes. A playlist
        // (a live broadcast) is read plainly instead: its segments are a few seconds each, and asking a live
        // segment for more than it has yet makes the server wait.
        val factory = DefaultMediaSourceFactory(
            DefaultDataSource.Factory(ctx, if (video.adaptive) http else ChunkedDataSource.Factory(http)),
        )
        val track = video.subtitles.getOrNull(subtitle)
        val item = MediaItem.Builder().setUri(video.video).apply {
            if (track != null) {
                setSubtitleConfigurations(
                    listOf(
                        MediaItem.SubtitleConfiguration.Builder(Uri.parse(track.url))
                            .setMimeType(track.mime).setLanguage(track.language.ifBlank { null })
                            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build(),
                    ),
                )
            }
        }.build()
        val picture = factory.createMediaSource(item)
        return video.audio?.let { MergingMediaSource(picture, factory.createMediaSource(MediaItem.fromUri(it))) } ?: picture
    }

    private fun teardown() {
        canvas?.release(); canvas = null
        projector?.release(); projector = null
    }

    private fun fail(message: String) {
        stop(forget = true)
        update { it.copy(status = message) }
    }

    /** Download a cover picture, scaled down to what the page shows. */
    private fun picture(url: String): Bitmap? = runCatching {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 8000; connection.readTimeout = 8000
        connection.setRequestProperty("User-Agent", AGENT)
        try {
            val bytes = connection.inputStream.use { it.readBytes() }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 640) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        } finally {
            connection.disconnect()
        }
    }.getOrNull()

    // --- SlotProjector.Listener (main thread) ---
    override fun onPlayingChanged(isPlaying: Boolean) {
        if (isPlaying && askedAt != 0L) {
            // How long the rider waited between asking for a video and seeing it move: the number to watch when the
            // site changes how it serves streams.
            Log.i(TAG, "playing ${System.currentTimeMillis() - askedAt} ms after it was asked for")
            askedAt = 0L
        }
        update { it.copy(playing = isPlaying) }
    }
    override fun onError(message: String) { update { it.copy(status = message, playing = false) } }
    override fun onEnded() {
        if (state.index + 1 < state.items.size) { next(); return }
        // The end of the list (or a single video): carry on with a related video, as the site's own player does.
        if (!autoNext) return
        val following = NextUp.pick(current?.related.orEmpty(), state.items.map { it.url }) ?: return
        update { it.copy(items = it.items + following) }
        play(state.items.size - 1)
    }

    @Synchronized
    private fun update(transform: (State) -> State) {
        state = transform(state)
        val s = state
        main.post { listener?.invoke(s) }
    }
}
