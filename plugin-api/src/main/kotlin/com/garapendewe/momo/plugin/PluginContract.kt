package com.garapendewe.momo.plugin

/**
 * The neutral MOMO plugin contract. A plugin *page* is an `Activity` that declares an `<intent-filter>` for
 * [ACTION_OPEN_PAGE] and carries a [META_PAGE_ID] `<meta-data>`; the host discovers it with
 * `PackageManager.queryIntentActivities` and launches it by `ComponentName`, without knowing the class.
 *
 * In-process plugins are discovered from the host's own merged manifest. External
 * plugin APKs (Phase 5) declare the same action + meta-data and hold [PERMISSION_HOST]; the host then also
 * binds [IPluginHost] to hand them a dash pipe. None of the external path is wired in Phase 3.
 */
object PluginContract {

    /** Intent action a plugin page's `Activity` declares an `<intent-filter>` for; the host queries it. */
    const val ACTION_OPEN_PAGE = "com.garapendewe.momo.plugin.action.OPEN_PAGE"

    /** Broadcast by the host to each add-on when the rider exits MOMO: stop what you are doing and close. */
    const val ACTION_HOST_EXIT = "com.garapendewe.momo.plugin.action.HOST_EXIT"

    /** Action an external plugin binds to reach the host's dash-projection service ([IPluginHost]). */
    const val ACTION_PLUGIN_HOST = "com.garapendewe.momo.plugin.action.HOST"

    /** `<meta-data>` on the page `Activity`: the stable page id (string). Required; a page without it is skipped. */
    const val META_PAGE_ID = "com.garapendewe.momo.plugin.PAGE_ID"

    /** `<meta-data>` on the page `Activity`: grid ordering (integer, optional; lower sorts earlier). */
    const val META_ORDER = "com.garapendewe.momo.plugin.ORDER"

    /**
     * `<meta-data>` on the page `Activity`: `true` when the plugin takes remote input (rotary steps and keys the host
     * forwards from the watch or the handlebar). Optional. The host's watch remote offers a page only for such a
     * plugin, titled with the plugin's own label.
     */
    const val META_REMOTE_INPUT = "com.garapendewe.momo.plugin.REMOTE_INPUT"

    /**
     * `<meta-data>` on the page `Activity`: the web hosts whose links this plugin opens, comma-separated
     * (`example.org` also covers its subdomains). Optional. A link shared to the host goes to the plugin that
     * names its host, as [EXTRA_LINK] on the open-page request.
     */
    const val META_LINK_HOSTS = "com.garapendewe.momo.plugin.LINK_HOSTS"

    /** String extra on an open-page request: the link the user shared (see [META_LINK_HOSTS]). */
    const val EXTRA_LINK = "com.garapendewe.momo.plugin.extra.LINK"

    /** The contract version this build speaks: 2 added canvas claims ([IPluginHost.claimCanvas]). */
    const val API_VERSION = 2

    /** Order used when [META_ORDER] is absent. */
    const val DEFAULT_ORDER = 100

    /** Signature permission an external plugin APK must hold to bind the host. Declared now, enforced Phase 5. */
    const val PERMISSION_HOST = "com.garapendewe.momo.plugin.permission.HOST"
}
