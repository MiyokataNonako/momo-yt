package com.garapendewe.momo.plugin

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.widget.Toast

/**
 * How a plugin app is entered. A plugin is an add-on: its page is opened from MOMO's grid and nowhere else.
 *
 * Android 10 and later show a launcher icon for any installed app that asks for a permission, whether or not it
 * declares one, so a plugin cannot simply have no icon. Its icon is [PluginLauncherActivity] instead, which hands
 * the person over to MOMO. The page itself checks [openedByHost] and does the same when it was reached some other
 * way.
 *
 * A debuggable build is exempt, so a plugin can be worked on against a host that does not trust its debug key.
 */
object PluginEntry {
    /**
     * The MOMO this add-on belongs to: a development (debuggable) add-on talks to the development MOMO, which
     * installs beside the released one. So does a release-like test copy, which is not debuggable but is installed
     * under the development name (`.dev`): a name no released add-on carries. Twin of `HostPackage.forBuild` in
     * `:shared`, which knows no such copy.
     */
    fun hostPackage(context: Context): String =
        if (debuggable(context) || context.packageName.endsWith(".dev")) "com.garapendewe.momo.dev" else "com.garapendewe.momo"

    fun debuggable(context: Context): Boolean =
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** True when [intent] is the host's open-page request (or one of the plugin's own, which carry the same action). */
    fun openedByHost(intent: Intent?): Boolean = intent?.action == PluginContract.ACTION_OPEN_PAGE

    /** An intent that opens this plugin's own page, for its notification: it carries the open-page action. */
    fun ownPage(context: Context, page: Class<out Activity>): Intent =
        Intent(context, page).setAction(PluginContract.ACTION_OPEN_PAGE)

    /**
     * Whether [activity], a plugin page, may show itself. When it may not, the person has been sent to MOMO and the
     * activity finished: return from onCreate at once.
     *
     * An admitted page also closes when the rider exits MOMO ([PluginContract.ACTION_HOST_EXIT]): [onHostExit]
     * runs first, for the add-on to stop what it is doing, then the page is finished and taken off the recents.
     */
    fun admit(activity: Activity, onHostExit: () -> Unit = {}): Boolean {
        if (!openedByHost(activity.intent) && !debuggable(activity)) {
            sendToHost(activity)
            activity.finish()
            return false
        }
        closeWithHost(activity, onHostExit)
        return true
    }

    private fun closeWithHost(activity: Activity, onHostExit: () -> Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                runCatching { onHostExit() }
                activity.finishAndRemoveTask()
            }
        }
        val filter = IntentFilter(PluginContract.ACTION_HOST_EXIT)
        // Exported: the sender is another app (MOMO). All a forged one could do is close this page.
        if (Build.VERSION.SDK_INT >= 33) activity.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        else activity.registerReceiver(receiver, filter)
        activity.application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityDestroyed(a: Activity) {
                if (a !== activity) return
                runCatching { activity.unregisterReceiver(receiver) }
                activity.application.unregisterActivityLifecycleCallbacks(this)
            }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        })
    }

    /**
     * Leave an add-on's page for MOMO's home screen, whatever opened the page. A page opened by sharing a link
     * sits on top of the app the link came from, so a plain Back would land there; the rider is in MOMO and
     * expects MOMO's home, to pick another mode. What the add-on is playing carries on.
     */
    fun leaveToHost(activity: Activity) {
        sendToHost(activity)
        activity.finish()
    }

    /** Open MOMO at its home screen, or say that it is needed when it is not installed. */
    fun sendToHost(activity: Activity) {
        // MOMO's home is a single-task activity: starting it brings MOMO forward and closes what was above home.
        val host = activity.packageManager.getLaunchIntentForPackage(hostPackage(activity))
            ?.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (host != null) {
            runCatching { activity.startActivity(host) }
        } else {
            Toast.makeText(activity, NEEDS_HOST, Toast.LENGTH_LONG).show()
        }
    }

    private const val NEEDS_HOST = "This is an add-on for MOMO. Install MOMO, then open it from there."
}

/**
 * A plugin app's launcher icon: it opens MOMO, where the plugin's page lives. In a debuggable build it opens the
 * plugin's own page directly instead.
 */
class PluginLauncherActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The page's filter has no DEFAULT category (the host opens it by name), so it is looked up, not resolved.
        val ownPage = Intent(PluginContract.ACTION_OPEN_PAGE).setPackage(packageName)
        val page = if (PluginEntry.debuggable(this)) packageManager.queryIntentActivities(ownPage, 0).firstOrNull()?.activityInfo else null
        if (page != null) {
            runCatching { startActivity(ownPage.setClassName(page.packageName, page.name)) }
        } else {
            PluginEntry.sendToHost(this)
        }
        finish()
    }
}
