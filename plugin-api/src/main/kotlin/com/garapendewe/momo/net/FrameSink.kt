package com.garapendewe.momo.net

/**
 * Where encoded dashboard video is sent. Implementations live in `:core` (`ConnectionFrameSink`,
 * `OmowayDashboardLink`) and, from Phase 4, in the external camera plugin (a pipe-writing sink). The
 * interface lives in `:plugin-api` — kept in the `com.garapendewe.momo.net` package so existing importers
 * are unchanged — so both the host and an external plugin's encoder can target it without depending on `:core`.
 *
 * `send*` calls happen on the encoder drain thread. [sendFrame] is non-blocking and returns false when the
 * link is congested or closed, so the projector can drop to the next key frame.
 */
interface FrameSink {
    val isClosed: Boolean

    /** Set by the projector; the sink calls it when the receiver asks for an immediate key frame. */
    var onKeyFrameRequest: (() -> Unit)?

    /** Announce the stream size/codec. Reliable (may block briefly). */
    fun sendFormat(width: Int, height: Int): Boolean

    /** Send codec config (SPS/PPS, Annex-B). Reliable. */
    fun sendConfig(csd: ByteArray): Boolean

    /** Send one access unit (Annex-B). Non-blocking; false = congested/closed. */
    fun sendFrame(data: ByteArray, keyFrame: Boolean, ptsUs: Long): Boolean
}
