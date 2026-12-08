// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import app.chronotif.core.TabMatch.Kind.NEW
import app.chronotif.core.TabMatch.Kind.PRIVATE
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BrowserTabsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val pm get() = shadowOf(context.packageManager)

    private fun activity(pkg: String, cls: String, vararg filters: IntentFilter) {
        val c = ComponentName(pkg, cls)
        pm.addOrUpdateActivity(ActivityInfo().apply {
            packageName = pkg
            name = cls
            exported = true
            applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = pkg }
        })
        filters.forEach { pm.addIntentFilterForActivity(c, it) }
    }

    private fun web() = IntentFilter(Intent.ACTION_VIEW).apply {
        addCategory(Intent.CATEGORY_DEFAULT)
        addCategory(Intent.CATEGORY_BROWSABLE)
        addDataScheme("https")
    }

    private fun action(a: String) = IntentFilter(a).apply { addCategory(Intent.CATEGORY_DEFAULT) }

    private fun chromium(pkg: String, incognitoOn: Boolean = true) {
        activity(pkg, "com.google.android.apps.chrome.IntentDispatcher", web())
        activity(pkg, "org.chromium.chrome.browser.searchwidget.SearchActivity", action(Intent.ACTION_WEB_SEARCH))
        if (incognitoOn) activity(pkg, "org.chromium.chrome.browser.incognito.IncognitoTabLauncher",
            action("org.chromium.chrome.browser.incognito.OPEN_PRIVATE_TAB"))
    }

    private fun rows() = BrowserTabs.find(context).map { "${it.pkg} ${it.kind}${if (it.incognito) " incognito" else ""}" }.toSet()

    @Test fun chromiumBrowsersOfferTheSearchBoxAndTheIncognitoLauncher() {
        chromium("com.android.chrome")
        chromium("com.brave.browser")
        assertEquals(setOf(
            "com.android.chrome $NEW incognito", "com.android.chrome $PRIVATE incognito",
            "com.brave.browser $NEW", "com.brave.browser $PRIVATE",
        ), rows())
    }

    @Test fun incognitoTurnedOffLosesOnlyThatRow() {
        chromium("com.android.chrome", incognitoOn = false)
        assertEquals(setOf("com.android.chrome $NEW incognito"), rows())
    }

    @Test fun firefoxGoesThroughItsFilterlessAlias() {
        activity("org.mozilla.firefox", "org.mozilla.fenix.IntentReceiverActivity", web())
        activity("org.mozilla.firefox", "org.mozilla.gecko.BrowserApp")
        assertEquals(setOf("org.mozilla.firefox $NEW", "org.mozilla.firefox $PRIVATE"), rows())
        val private = BrowserTabs.find(context).single { it.kind == PRIVATE }
        private.open(context)
        val started = shadowOf(context as Application).nextStartedActivity
        assertEquals("org.mozilla.fenix.OPEN_PRIVATE_TAB", started.action)
        assertEquals(ComponentName("org.mozilla.firefox", "org.mozilla.gecko.BrowserApp"), started.component)
    }

    @Test fun aFirefoxWithoutTheAliasAndOtherBrowsersGetNoRow() {
        activity("org.mozilla.fenix", "org.mozilla.fenix.IntentReceiverActivity", web())
        activity("company.thebrowser.arc", "company.thebrowser.arc.Main", web())
        assertEquals(emptySet<String>(), rows())
    }
}
