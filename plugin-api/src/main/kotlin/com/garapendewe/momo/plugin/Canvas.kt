package com.garapendewe.momo.plugin

import android.os.Parcelable
import android.view.Surface
import kotlinx.parcelize.Parcelize

/**
 * What an add-on asks for when it claims MOMO's canvas ([IPluginHost.claimCanvas]): a place on the dash to draw
 * into. MOMO composes it with its own map, brightens it, encodes it and sends it; the add-on only draws.
 *
 * @param fullScreen true: the add-on owns the whole dash frame and MOMO draws no map. false: the add-on gets the
 *   left two thirds and MOMO's map the rest. Changeable during play with [IPluginHost.setCanvasLayout].
 * @param fps, bitrate, profile, keyFrameIntervalSec, constantRate hints for MOMO's encoder while this claim is
 *   shown. MOMO may clamp them. [profile] and [keyFrameIntervalSec] of 0 mean MOMO's defaults.
 * @param preGraded the add-on has already brightened its picture for the dash: MOMO must not do it again.
 * @param zoom for a 16:9 picture (a video, a camera). The surface is then always 16:9 at the dash's full width
 *   (960 x 540): MOMO shows it whole beside the map, and full screen lets it fill the width, cut off top and
 *   bottom. A change of layout is then MOMO's alone - smooth, and no new grant. Without it the surface is exactly
 *   the size of its place (640 x 360 or 960 x 360) and a change of layout brings a new grant.
 */
@Parcelize
data class CanvasRequest(
    val fullScreen: Boolean,
    val fps: Int = 30,
    val bitrate: Int = 8_000_000,
    val profile: Int = 0,
    val keyFrameIntervalSec: Float = 0f,
    val constantRate: Boolean = false,
    val preGraded: Boolean = false,
    val zoom: Boolean = false,
) : Parcelable

/**
 * MOMO's answer, sent with [IPluginClient.onCanvas], possibly many times during one claim: a [surface] of
 * [width] x [height] pixels to draw into, or a null surface when the add-on is not on the dash right now (no
 * scooter, or the link dropped). A null surface does not end the claim: keep playing sound and wait for the next
 * grant. A new grant replaces the previous one, and is often a new handle on the SAME surface at a new size: a
 * surface takes one drawer at a time, so stop drawing into the old handle and release it BEFORE drawing into the
 * new one.
 */
@Parcelize
data class CanvasGrant(val surface: Surface?, val width: Int, val height: Int) : Parcelable
