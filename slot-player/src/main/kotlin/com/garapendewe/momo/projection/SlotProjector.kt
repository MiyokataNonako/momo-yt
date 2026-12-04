package com.garapendewe.momo.projection

import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import javax.net.SocketFactory

private const val TAG = "SlotProjector"
private const val DISPLAY_DPI = 160

/**
 * An add-on's player, drawing into the slot MOMO gives it. The player's picture (aspect-fitted, with subtitles)
 * is laid out on a small private display whose output is the slot's surface; MOMO composes that with its map,
 * encodes and sends. Nothing is encoded here.
 *
 * The player outlives its surface: with no slot (no scooter yet, or the link dropped) it keeps playing - sound
 * carries on - into a throwaway target, so the picture is there the moment a surface arrives and the first-frame
 * snapshot works with no dash at all. Main thread throughout.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class SlotProjector(
    private val context: Context,
    private val resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT,
    private val listener: Listener? = null,
    /**
     * What is played is happening now (a camera): show each picture as soon as it arrives. A player otherwise
     * waits until it holds 2.5 seconds of video before showing any, and stays that far behind for good - fine for
     * a film, a long lag for a camera.
     */
    private val live: Boolean = false,
) {
    /** What the add-on hears from its player. All calls come on the main thread. */
    interface Listener {
        fun onPlayingChanged(isPlaying: Boolean)
        fun onError(message: String)

        /** The first picture of the stream, as the player drew it (the video only, no letterbox bars). */
        fun onFirstFrame(frame: Bitmap) {}

        /** What is playing reached its end (a file or a finished video; a live stream never does). */
        fun onEnded() {}
    }

    /** The player, for a caller that drives it (pause, seek, a new item); null before start and after release. */
    var player: ExoPlayer? = null
        private set

    private val main = Handler(Looper.getMainLooper())
    private var released = false
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: SlotPresentation? = null
    private var width = 960
    private var height = 540
    /** Where the picture goes while MOMO has given no surface: frames are taken and thrown away. */
    private var drain: ImageReader? = null
    private var slot: Surface? = null

    val isPlaying: Boolean get() = player?.isPlaying == true

    /** Stop playing and close the connection to what was played; the last picture stays. [play] starts again. */
    fun pause() { player?.stop() }

    /**
     * Play the stream at [url]: starts the player, or gives a running one something else to play. An RTSP stream
     * can be carried inside its TCP connection ([rtspOverTcp], needed through a relay) and opened on another
     * network than the phone's default ([rtspSockets], a camera's own Wi-Fi).
     */
    fun play(url: String, rtspOverTcp: Boolean = false, rtspSockets: SocketFactory? = null) {
        val set: (ExoPlayer) -> Unit = { exo ->
            val item = MediaItem.fromUri(Uri.parse(url))
            if (rtspOverTcp || rtspSockets != null) {
                val rtsp = RtspMediaSource.Factory().setForceUseRtpTcp(rtspOverTcp)
                rtspSockets?.let { rtsp.setSocketFactory(it) }
                exo.setMediaSource(rtsp.createMediaSource(item))
            } else {
                exo.setMediaItem(item)
            }
        }
        val running = player
        if (running == null) start(set) else { set(running); running.prepare(); running.play() }
    }

    /** Build the player, let [setMedia] give it what to play, and play. No surface is needed yet. */
    fun start(setMedia: (ExoPlayer) -> Unit) {
        if (released || player != null) return
        val builder = ExoPlayer.Builder(context)
        if (live) {
            builder.setLoadControl(
                DefaultLoadControl.Builder()
                    // Keep little, start at once, and after a stall start again at once too.
                    .setBufferDurationsMs(/* min = */ 500, /* max = */ 2_000, /* forPlayback = */ 0, /* afterRebuffer = */ 0)
                    .build(),
            )
        }
        val exo = builder.build().also { player = it }
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { listener?.onPlayingChanged(isPlaying) }
            // Kept at warning level so a release build still records them: a picture that stops by itself is
            // otherwise impossible to explain afterwards. Reason 1 is the app's own request, 2 a loss of audio
            // focus (a call, a navigation prompt), 3 the sound output going away (headphones unplugged).
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady) Log.w(TAG, "player paused, reason $reason, at ${exo.currentPosition} ms")
            }
            override fun onPlaybackSuppressionReasonChanged(reason: Int) {
                if (reason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) Log.w(TAG, "player held back, reason $reason")
            }
            override fun onRenderedFirstFrame() {
                // Give the compositor a moment to show the frame, then copy it off the player's surface.
                main.postDelayed({ if (!released) presentation?.snapshot { listener?.onFirstFrame(it) } }, 200)
            }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) listener?.onEnded() }
            override fun onPlayerError(error: PlaybackException) { listener?.onError("Playback error: ${error.errorCodeName}") }
        })
        show()
        setMedia(exo)
        exo.prepare()
        exo.play()
    }

    /**
     * MOMO's latest word on the slot: a [surface] of [width] x [height] to draw into, or null for none right now.
     * Each call replaces the one before.
     */
    fun setSurface(surface: Surface?, width: Int, height: Int) {
        if (released) return
        val old = slot
        slot = surface
        val resized = surface != null && (width != this.width || height != this.height)
        if (resized) { this.width = width; this.height = height }
        val display = virtualDisplay
        if (display != null && !resized) {
            // Same size: only the output changes; the layout and the player's surface stay as they are.
            runCatching { display.setSurface(surface ?: drainSurface()) }
        } else if (player != null) {
            show() // a display of another size: a Presentation does not survive its display being resized
        }
        if (old !== surface) runCatching { old?.release() }
    }

    /** (Re)build the private display and the player's view on it, at the current size and output. */
    private fun show() {
        val exo = player ?: return
        runCatching { presentation?.dismiss() }; presentation = null
        runCatching { virtualDisplay?.release() }; virtualDisplay = null
        val display = runCatching {
            context.getSystemService(DisplayManager::class.java).createVirtualDisplay(
                "SlotVD", width, height, DISPLAY_DPI, slot ?: drainSurface(),
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
            )
        }.getOrElse { listener?.onError("Display error: ${it.message}"); return }
        virtualDisplay = display
        presentation = SlotPresentation(context, display.display, exo, resizeMode).also {
            runCatching { it.show() }.onFailure { e -> listener?.onError("Display error: ${e.message}") }
        }
    }

    private fun drainSurface(): Surface {
        drain?.takeIf { it.width == width && it.height == height }?.let { return it.surface }
        drain?.close()
        return ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).also { reader ->
            reader.setOnImageAvailableListener({ r -> runCatching { r.acquireLatestImage()?.close() } }, main)
            drain = reader
        }.surface
    }

    fun release() {
        if (released) return
        released = true
        player?.release(); player = null
        runCatching { presentation?.dismiss() }; presentation = null
        runCatching { virtualDisplay?.release() }; virtualDisplay = null
        runCatching { drain?.close() }; drain = null
        runCatching { slot?.release() }; slot = null
    }

    private class SlotPresentation(
        outer: Context,
        display: Display,
        private val exo: ExoPlayer,
        private val resizeMode: Int,
    ) : Presentation(outer, display) {
        private var playerView: PlayerView? = null

        /** Copy what the video surface shows now into a bitmap; [onFrame] runs on the main thread, or never. */
        fun snapshot(onFrame: (Bitmap) -> Unit) {
            val surface = playerView?.videoSurfaceView as? SurfaceView ?: return
            if (surface.width <= 0 || surface.height <= 0 || !surface.holder.surface.isValid) return
            val frame = Bitmap.createBitmap(surface.width, surface.height, Bitmap.Config.ARGB_8888)
            runCatching {
                PixelCopy.request(surface, frame, { result -> if (result == PixelCopy.SUCCESS) onFrame(frame) }, Handler(Looper.getMainLooper()))
            }
        }

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            window?.setBackgroundDrawable(ColorDrawable(Color.BLACK)) // bars beside a narrower picture are black
            val pv = PlayerView(context).apply {
                player = exo
                useController = false
                resizeMode = this@SlotPresentation.resizeMode
            }
            // Subtitles, when the caller's media has any: white with a drop shadow on nothing, whatever colours or
            // boxes the subtitle file asks for. A box would cover the picture on a frame only 360 lines high.
            pv.subtitleView?.apply {
                setApplyEmbeddedStyles(false)
                setApplyEmbeddedFontSizes(false)
                setStyle(
                    CaptionStyleCompat(
                        Color.WHITE, Color.TRANSPARENT, Color.TRANSPARENT,
                        CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW, Color.BLACK, null,
                    ),
                )
            }
            playerView = pv
            setContentView(pv)
        }

        override fun onStop() {
            // Let go of the player's surface without stopping the player: the next presentation takes it over.
            playerView?.player = null
            super.onStop()
        }
    }
}
