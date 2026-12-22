// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings

/**
 * A blank, see-through page the Superpowers tile opens on HyperOS (ADR 0079). With Chronotif in
 * front, Android shows the hint toast even when Chronotif's notifications are off, which it
 * refuses a tile in the background. It then opens the Accessibility list and closes.
 */
class RowHintActivity : Activity() {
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
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
