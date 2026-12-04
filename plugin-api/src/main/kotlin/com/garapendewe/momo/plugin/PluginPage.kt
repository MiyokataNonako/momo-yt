package com.garapendewe.momo.plugin

import android.content.ComponentName
import android.graphics.drawable.Drawable

/**
 * A discovered plugin page the host renders as a grid tile and launches by [component].
 *
 * A `data class` on purpose: Phase 5 can add optional fields (e.g. a list of watch-invokable control actions)
 * and new discovery meta-data keys **additively**, without breaking existing plugins or rewriting this type —
 * the forward-compatibility the design doc (§7) requires.
 */
data class PluginPage(
    /** Stable id from [PluginContract.META_PAGE_ID]; de-dupe key across discovered pages. */
    val id: String,
    /** Tile label, loaded from the page `Activity`'s `android:label`. */
    val label: CharSequence,
    /** Tile icon, loaded from the page `Activity`'s `android:icon` (null falls back to a default tile icon). */
    val icon: Drawable?,
    /** The page `Activity` to launch (explicit component). */
    val component: ComponentName,
    /** Grid order from [PluginContract.META_ORDER], else [PluginContract.DEFAULT_ORDER]. */
    val order: Int,
)
