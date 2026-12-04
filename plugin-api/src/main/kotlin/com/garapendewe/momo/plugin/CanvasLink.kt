package com.garapendewe.momo.plugin

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.Surface

/**
 * An add-on's side of a canvas claim: binds MOMO, checks that it speaks contract version 2, claims, and reports
 * what MOMO answers, always on the main thread. Call it from the main thread too.
 *
 * The add-on draws into whatever surface [Events.onCanvas] last gave it; MOMO does the rest (map, brightening,
 * encoding, the link to the dash). A null surface means "not on the dash right now" - no scooter yet, or the link
 * dropped - and is not the end: the claim is kept and the next surface arrives by itself. The claim ends with
 * [release] (the add-on's choice) or [Events.onRevoked] (MOMO's).
 */
class CanvasLink(context: Context, private val events: Events) {

    interface Events {
        /** A surface of [width] x [height] to draw into, or null: nothing to draw into for now. */
        fun onCanvas(surface: Surface?, width: Int, height: Int)

        /** MOMO ended the claim: something else took the dash, or the rider stopped it or left. Stop. */
        fun onRevoked()

        /** The claim could not be made. */
        fun onUnavailable(reason: Reason)

        /** Remote input MOMO forwards (the handlebar, the watch), for add-ons that declare they take it. */
        fun onKeyEvent(e: KeyEvent) {}
        fun onRotary(steps: Int) {}
    }

    enum class Reason {
        /** MOMO is not installed. */
        NO_MOMO,
        /** The installed MOMO is from before canvas claims. */
        OLD_MOMO,
        /** MOMO said no (it does not trust this add-on, or is not licensed). */
        REFUSED,
    }

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var host: IPluginHost? = null
    private var bound = false
    private var wanted: CanvasRequest? = null
    private var generation = 0

    /** True from [claim] until [release], a revoke, or a refusal. */
    val claimed: Boolean get() = wanted != null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            host = IPluginHost.Stub.asInterface(service)
            makeClaim()
        }

        // MOMO's process went away. The binding stays and Android reconnects it; the claim is made again then.
        override fun onServiceDisconnected(name: ComponentName) {
            host = null
            if (wanted != null) events.onCanvas(null, 0, 0)
        }
    }

    /** Ask MOMO for the canvas. Replaces any claim this link already holds. */
    fun claim(request: CanvasRequest) {
        wanted = request
        if (host != null) { makeClaim(); return }
        if (bound) return // connecting; onServiceConnected claims
        val intent = Intent(PluginContract.ACTION_PLUGIN_HOST).setPackage(PluginEntry.hostPackage(app))
        bound = runCatching { app.bindService(intent, connection, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        if (!bound) fail(Reason.NO_MOMO)
    }

    private fun makeClaim() {
        val h = host ?: return
        val request = wanted ?: return
        // A MOMO from before version 2 does not know the question: the call fails or answers 0.
        val version = runCatching { h.apiVersion() }.getOrDefault(0)
        if (version < 2) { fail(Reason.OLD_MOMO); return }
        val ok = runCatching { h.claimCanvas(request, Client(++generation)) }
            .onFailure { Log.w(TAG, "claimCanvas failed: $it") }.getOrDefault(false)
        if (!ok) fail(Reason.REFUSED)
    }

    private fun fail(reason: Reason) {
        wanted = null
        unbind()
        events.onUnavailable(reason)
    }

    /** Change the layout during play (true: the whole dash frame, no map). A new surface size follows. */
    fun setLayout(fullScreen: Boolean) {
        val request = wanted ?: return
        if (request.fullScreen == fullScreen) return
        wanted = request.copy(fullScreen = fullScreen)
        runCatching { host?.setCanvasLayout(fullScreen) }
    }

    /** Give the claim up. Nothing further is reported. Safe to call when there is none. */
    fun release() {
        wanted = null
        generation++ // anything MOMO still sends for the old claim is ignored
        runCatching { host?.releaseCanvas() }
        unbind()
    }

    private fun unbind() {
        if (bound) runCatching { app.unbindService(connection) }
        bound = false
        host = null
    }

    /** MOMO's calls arrive on binder threads; each is carried to the main thread and dropped if its claim is over. */
    private inner class Client(private val gen: Int) : IPluginClient.Stub() {
        private fun live(block: () -> Unit) { main.post { if (gen == generation && wanted != null) block() } }

        override fun onKeyFrameRequest() {} // MOMO encodes
        override fun onKeyEvent(e: KeyEvent?) { if (e != null) live { events.onKeyEvent(e) } }
        override fun onRotary(steps: Int) { live { events.onRotary(steps) } }
        override fun onCanvas(grant: CanvasGrant?) { live { events.onCanvas(grant?.surface, grant?.width ?: 0, grant?.height ?: 0) } }
        override fun onRevoked() { live { wanted = null; unbind(); events.onRevoked() } }
    }

    private companion object { const val TAG = "CanvasLink" }
}
