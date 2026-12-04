package com.garapendewe.momo.plugin;

import android.view.KeyEvent;
import com.garapendewe.momo.plugin.CanvasGrant;

// Host -> plugin control channel (Phase 5). A plugin that wants it hands an IPluginClient to
// IPluginHost.claimDashControl(); the host calls back on it for the lifetime of that claim.
//
// Everything is `oneway`: the host fires these from its dash-link reader/writer threads and from user-input
// callbacks, so it must never block on (or be killed by) a plugin. A call to a dead plugin throws
// DeadObjectException on the host side; the host guards every call site and treats the pipe EOF as the real
// teardown signal.
//
// Deliberately generic — a keyframe signal, normalized Android KeyEvents and a rotary delta. No plugin- or
// protocol-specific concepts live in this contract; each plugin interprets the input however it likes.
oneway interface IPluginClient {
    // The dash asked for an IDR (first frame after SHOW, resync, overflow, decoder request). A plugin that
    // streams a P-frame GOP must emit a key frame promptly; an all-intra plugin can ignore this.
    void onKeyFrameRequest();

    // Forwarded user input (e.g. the scooter handlebar or the watch), normalized to an Android KeyEvent.
    void onKeyEvent(in KeyEvent e);

    // Rotary delta (jog dial / bezel), in steps; negative and positive are the two directions.
    void onRotary(int steps);

    // The HOST ended this claim — another plugin or a built-in mode took the dash, or the user stopped it from a remote
    // (e.g. the watch). The pipe is one-way and only the plugin writes to it, so without this a plugin that isn't
    // writing at that moment (nothing to encode yet) would not learn it has lost the dash until its next write. Not sent
    // when the plugin itself released the dash or died. A plugin should stop projecting and clean up.
    void onRevoked();

    // Contract version 2. The surface to draw into for a canvas claim, or a grant with a null surface when the
    // add-on is not on the dash right now (the claim stays). Sent again whenever the surface or its size changes.
    void onCanvas(in CanvasGrant grant);
}
