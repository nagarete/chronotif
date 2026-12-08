// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import app.chronotif.core.TabMatch

/**
 * One Tab row (ADR 0038): a new tab, or a new private tab, in one installed browser, through a
 * way in that browser lets any app use. [incognito] is true for Chrome, which calls its private
 * tabs Incognito.
 */
class BrowserTab(val pkg: String, val kind: TabMatch.Kind, val incognito: Boolean, val isDefault: Boolean, private val intent: Intent) {
    fun open(context: Context): Boolean = runCatching {
        context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
}

/**
 * Finds the browsers that open a new tab or a new private tab for another app. Android gives
 * no way to call another app's launcher shortcuts (only the default launcher may), so each row
 * uses an entry point the browser exports itself; see docs/research/browser-tab-shortcuts.md.
 */
object BrowserTabs {
    /** Chromium's exported "new Incognito tab" launcher, kept for the Google app and Assistant. */
    private const val CHROMIUM_PRIVATE = "org.chromium.chrome.browser.incognito.OPEN_PRIVATE_TAB"
    /** Chromium's search box: a web search with no query shows the address bar, and what's typed opens in a new tab. */
    private const val CHROMIUM_SEARCH = "org.chromium.chrome.browser.searchwidget.SearchActivity"
    /** Firefox for Android's link receiver, which also takes its own new-tab shortcuts' actions. */
    private const val FENIX_RECEIVER = "org.mozilla.fenix.IntentReceiverActivity"
    /**
     * An exported alias of [FENIX_RECEIVER] with no intent filters. Android 13 blocks an explicit
     * intent that matches none of a component's filters, unless the component has none, so the
     * new-tab actions go through the alias.
     */
    private const val FENIX_ALIAS = "org.mozilla.gecko.BrowserApp"
    private const val FENIX_NEW = "org.mozilla.fenix.OPEN_TAB"
    private const val FENIX_PRIVATE = "org.mozilla.fenix.OPEN_PRIVATE_TAB"

    /** Chrome's own builds; other Chromium browsers name their private tabs differently. */
    private val CHROME = setOf("com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary")

    /**
     * Every Tab row the installed browsers allow, the default browser's first. A few package
     * manager calls per browser, so it runs off the main thread, once each time Search opens.
     */
    fun find(context: Context): List<BrowserTab> {
        val pm = context.packageManager
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
        val default = runCatching { pm.resolveActivity(web, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName }.getOrNull()
        val browsers = runCatching { pm.queryIntentActivities(web, PackageManager.MATCH_ALL) }.getOrDefault(emptyList())
            .groupBy { it.activityInfo.packageName }
        val tabs = ArrayList<BrowserTab>()
        for ((pkg, handlers) in browsers) {
            val isDefault = pkg == default
            val incognito = pkg in CHROME
            fun add(kind: TabMatch.Kind, intent: Intent) = tabs.add(BrowserTab(pkg, kind, incognito, isDefault, intent))

            if (handlers.any { it.activityInfo.name == FENIX_RECEIVER } && exported(pm, ComponentName(pkg, FENIX_ALIAS))) {
                add(TabMatch.Kind.NEW, Intent(FENIX_NEW).setClassName(pkg, FENIX_ALIAS))
                add(TabMatch.Kind.PRIVATE, Intent(FENIX_PRIVATE).setClassName(pkg, FENIX_ALIAS))
                continue
            }
            val search = Intent(Intent.ACTION_WEB_SEARCH).setPackage(pkg)
            if (runCatching { pm.queryIntentActivities(search, 0) }.getOrDefault(emptyList()).any { it.activityInfo.name == CHROMIUM_SEARCH }) {
                add(TabMatch.Kind.NEW, Intent(Intent.ACTION_WEB_SEARCH).setClassName(pkg, CHROMIUM_SEARCH))
            }
            // Chromium turns the launcher off while Incognito is disabled (by a policy or parental
            // controls), so the row goes with it.
            val private = Intent(CHROMIUM_PRIVATE).setPackage(pkg)
            if (runCatching { pm.queryIntentActivities(private, 0) }.getOrDefault(emptyList()).isNotEmpty()) {
                add(TabMatch.Kind.PRIVATE, private)
            }
        }
        return tabs.sortedByDescending { it.isDefault }
    }

    private fun exported(pm: PackageManager, c: ComponentName): Boolean =
        runCatching { pm.getActivityInfo(c, 0).exported }.getOrDefault(false)
}
