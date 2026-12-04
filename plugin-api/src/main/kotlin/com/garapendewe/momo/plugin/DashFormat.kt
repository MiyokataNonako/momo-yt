package com.garapendewe.momo.plugin

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * The encode format the host negotiates with an external plugin before the plugin streams frames onto the
 * dash pipe. Parcelable because it crosses the process boundary in [IPluginHost.claimDash] (Phase 5).
 */
@Parcelize
data class DashFormat(
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrate: Int,
) : Parcelable
