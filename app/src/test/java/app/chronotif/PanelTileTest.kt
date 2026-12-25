// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import app.chronotif.ui.SETTINGS_SECTION
import app.chronotif.ui.SetupActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PanelTileTest {
    @Test
    fun theTileOpensGeneralWhileAnUpdateNotificationForSettingsShows() {
        val context = RuntimeEnvironment.getApplication()
        val settings = Intent(context, SetupActivity::class.java)
        // As Updater makes it, and alive for as long as its notification shows.
        PendingIntent.getActivity(context, 0, Intent(settings), PendingIntent.FLAG_IMMUTABLE)
        val tile = tilePending(context, Intent(settings).putExtra(SETTINGS_SECTION, "GENERAL").addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        val opens = shadowOf(tile).savedIntent
        assertEquals("GENERAL", opens.getStringExtra(SETTINGS_SECTION))
        assertEquals(Intent.FLAG_ACTIVITY_CLEAR_TOP, opens.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}
