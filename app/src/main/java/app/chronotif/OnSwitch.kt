// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import app.chronotif.ui.Panel

/** *Chronotif is on*: turns everything that runs in the background on or off together (ADR 0075). */
object OnSwitch {

    fun set(context: Context, on: Boolean) {
        val app = context.applicationContext
        Prefs.enabled = on
        ListenerService.follow(app)
        StatusBarSwipe.instance?.refresh()
        Updater.sync(app)
        if (on) {
            LockPicture.warm(app)
        } else {
            // Nothing in the background will need these until it's on again.
            UsageData.flush()
            Panel.drop()
            Apps.trim()
            Images.trim()
            LockPicture.drop()
        }
        TileService.requestListeningState(app, ComponentName(app, PanelTile::class.java))
    }
}
