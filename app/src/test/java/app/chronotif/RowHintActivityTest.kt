// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The see-through page the Superpowers tile opens on HyperOS to show its hint (ADR 0079). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RowHintActivityTest {
    private val asked = mutableListOf<Intent>()
    private val original = RowHintActivity.start

    private fun startFails(error: RuntimeException) {
        RowHintActivity.start = { _, intent ->
            asked += intent
            if (asked.size == 1) throw error
        }
    }

    @After fun restore() {
        RowHintActivity.start = original
    }

    @Test fun `opens the page and finishes`() {
        RowHintActivity.start = { _, intent -> asked += intent }
        val activity = Robolectric.buildActivity(RowHintActivity::class.java).create().get()
        val page = SuperpowersTile.page(activity)
        assertEquals(page.action, asked.single().action)
        assertEquals(page.getStringExtra(":settings:fragment_args_key"), asked.single().getStringExtra(":settings:fragment_args_key"))
        assertTrue(asked.single().flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(activity.isFinishing)
    }

    @Test fun `falls back to the Accessibility list when Settings has no such page`() =
        fallsBack(ActivityNotFoundException())

    @Test fun `falls back to the Accessibility list when Settings refuses the page`() =
        fallsBack(SecurityException())

    private fun fallsBack(error: RuntimeException) {
        startFails(error)
        val activity: Activity = Robolectric.buildActivity(RowHintActivity::class.java).create().get()
        assertEquals(2, asked.size)
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, asked[1].action)
        assertEquals(null, asked[1].getStringExtra(":settings:fragment_args_key"))
        assertTrue(activity.isFinishing)
    }

    // A page recreated after Android killed it would open Settings a second time, long after the tap.
    @Test fun `opens nothing when restored, and finishes`() {
        RowHintActivity.start = { _, intent -> asked += intent }
        val activity = Robolectric.buildActivity(RowHintActivity::class.java).create(Bundle()).get()
        assertEquals(emptyList<Intent>(), asked)
        assertTrue(activity.isFinishing)
    }
}
