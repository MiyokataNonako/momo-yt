package com.garapendewe.momo.plugin;

import com.garapendewe.momo.plugin.CanvasRequest;
import com.garapendewe.momo.plugin.DashFormat;
import com.garapendewe.momo.plugin.IPluginClient;

// The host service an external plugin APK binds to get a pipe to the dash. The plugin calls claimDash() to take
// the single cluster link, writes length-prefixed H.264 frames into the returned pipe, and calls releaseDash()
// when it stops. One claim at a time (host-side arbitration).
//
// ADDITIVE ONLY: AIDL transaction codes follow declaration order, so new methods are appended after the existing
// ones — an already-built plugin APK (e.g. the Phase-4 camera) keeps binding and calling claimDash() unchanged.
interface IPluginHost {
    // Returns the WRITE end of a pipe; null if the dash is unavailable or already claimed.
    ParcelFileDescriptor claimDash(in DashFormat format);

    void releaseDash();

    // Phase 5. Same as claimDash, plus [client] becomes the host -> plugin control channel for the lifetime of this
    // claim: the host forwards the dash's keyframe requests and captured user input to it. A null client behaves
    // exactly like claimDash (no control channel).
    ParcelFileDescriptor claimDashControl(in DashFormat format, in IPluginClient client);

    // ---- Contract version 2: the canvas. The add-on draws; MOMO composes, encodes and sends. ----

    // The contract version this MOMO speaks (PluginContract.API_VERSION). A MOMO from before version 2 does not
    // know this call and answers 0.
    int apiVersion();

    // Ask for a place on the dash to draw into. True: the claim is held, and surfaces arrive on
    // client.onCanvas() - at once if the dash is connected, otherwise when it is, and again after every
    // reconnect. False: refused (untrusted caller, unlicensed copy, no client). One claim at a time across all
    // sources: this ends whatever else was on the dash. The claim lasts until releaseCanvas(), the add-on's
    // death, or client.onRevoked().
    boolean claimCanvas(in CanvasRequest request, in IPluginClient client);

    // Change the layout of the caller's own claim during play (true: the whole frame, no map). MOMO animates
    // the change and then sends a new grant with the new size.
    void setCanvasLayout(boolean fullScreen);

    // End the caller's own canvas claim. No onRevoked follows.
    void releaseCanvas();
}
