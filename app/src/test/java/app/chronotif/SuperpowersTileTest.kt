// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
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

    // Stock Android 16 guards that page with a permission only system apps hold.
    @Test fun `opens the Accessibility list where the page needs a system permission`() {
        settingsHasDetails(permission = "android.permission.OPEN_ACCESSIBILITY_DETAILS_SETTINGS")
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, SuperpowersTile.page(app).action)
    }

    @Test fun `opens the Accessibility list where Settings has no such page`() =
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, SuperpowersTile.page(app).action)
}
