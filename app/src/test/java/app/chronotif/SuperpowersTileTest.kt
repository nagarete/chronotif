// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.provider.Settings
import android.service.quicksettings.Tile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Which of Android's pages the Superpowers tile and Grant open to turn Superpowers on (ADR 0079). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SuperpowersTileTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val details = "android.settings.ACCESSIBILITY_DETAILS_SETTINGS"

    private fun settingsHasDetails(permission: String?) {
        val info = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = "com.android.settings"
                name = "com.android.settings.Settings\$AccessibilityDetailsSettingsActivity"
                this.permission = permission
            }
        }
        shadowOf(app.packageManager).addResolveInfoForIntent(Intent(details), info)
    }

    @Test fun `opens the service's own page where Settings lets any app open it`() {
        settingsHasDetails(permission = null)
        val page = SuperpowersTile.page(app)
        assertEquals(details, page.action)
        assertEquals("${app.packageName}/app.chronotif.StatusBarSwipe", page.getStringExtra(Intent.EXTRA_COMPONENT_NAME))
    }

    // Stock Android 11 and later guard that page with a permission only system apps hold.
    @Test fun `opens the Accessibility list where the page needs a system permission`() {
        settingsHasDetails(permission = "android.permission.OPEN_ACCESSIBILITY_DETAILS_SETTINGS")
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, SuperpowersTile.page(app).action)
    }

    // Settings scrolls to and highlights the row named by its search results' extras, the key being
    // the service's flattened component name; Android 15 and earlier read it from the fragment arguments.
    @Test fun `the Accessibility list opens at the Chronotif Superpowers row`() {
        val page = SuperpowersTile.page(app)
        val row = "${app.packageName}/app.chronotif.StatusBarSwipe"
        assertEquals(row, page.getStringExtra(":settings:fragment_args_key"))
        assertEquals(row, page.getBundleExtra(":settings:show_fragment_args")?.getString(":settings:fragment_args_key"))
        assertEquals(Intent.FLAG_ACTIVITY_CLEAR_TOP, page.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }

    // Stock Settings highlights the row itself; only HyperOS, which ignores the row extras, gets the hint.
    @Test fun `no hint off HyperOS`() =
        assertFalse(SuperpowersTile.needsRowHint(SuperpowersTile.page(app), hyperOs = null))

    @Test fun `a hint on HyperOS when the Accessibility list opens`() =
        assertTrue(SuperpowersTile.needsRowHint(SuperpowersTile.page(app), hyperOs = 4))

    // Where HyperOS lets any app open the service's own page, the switch is right there.
    @Test fun `no hint on HyperOS when the service's own page opens`() {
        settingsHasDetails(permission = null)
        assertFalse(SuperpowersTile.needsRowHint(SuperpowersTile.page(app), hyperOs = 3))
    }

    @Test fun `opens the Accessibility list where Settings has no such page`() =
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, SuperpowersTile.page(app).action)

    // Switched on in Android's settings but not bound (after boot, or dropped by the phone): the
    // service can do nothing, so the tile reads Off and a tap leads to the page.
    @Test fun `reads Off while the service is switched on but not bound`() {
        Settings.Secure.putString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ComponentName(app, StatusBarSwipe::class.java).flattenToString())
        assertEquals(true, StatusBarSwipe.isEnabled(app))
        assertEquals(null, StatusBarSwipe.instance)
        Prefs.init(app)
        val tile = Robolectric.setupService(SuperpowersTile::class.java)
        tile.onStartListening()
        assertEquals(Tile.STATE_INACTIVE, tile.qsTile.state)
        assertEquals("Off", tile.qsTile.subtitle)
    }
}
