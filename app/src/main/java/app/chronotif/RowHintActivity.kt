// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings

/**
 * A blank, see-through page the Superpowers tile opens on HyperOS (ADR 0079). It shows the hint
 * toast from Chronotif's own page, which Android refuses to a tile in the background while
 * Chronotif's notifications are off; on a HyperOS 4 phone with them off, the hint showed this way.
 * It then opens the Accessibility list and closes.
 */
class RowHintActivity : Activity() {
    companion object {
        /** Starts Settings; tests replace it to see what was asked, or to make it fail. */
        internal var start: (Activity, Intent) -> Unit = { activity, intent -> activity.startActivity(intent) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            val page = SuperpowersTile.page(this)
            SuperpowersTile.showRowHint(this, page)
            if (!tryOpen(page)) tryOpen(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun tryOpen(intent: Intent) = try {
        start(this, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
