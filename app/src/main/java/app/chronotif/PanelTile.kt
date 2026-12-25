// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.chronotif.core.Usage
import app.chronotif.ui.Panel
import app.chronotif.ui.PanelActivity
import app.chronotif.ui.SetupActivity

/** Quick Settings tile: a second way into the panel, showing how many are new. Off, it opens Settings. */
class PanelTile : TileService() {

    override fun onStartListening() {
        val tile = qsTile ?: return
        val fresh = if (Prefs.enabled) NotifStore.newCount() else 0
        tile.state = if (fresh > 0) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = when {
            !Prefs.enabled -> getString(R.string.value_off)
            fresh > 0 -> getString(R.string.tile_new, fresh)
            else -> getString(R.string.tile_nothing_new)
        }
        tile.updateTile()
    }

    override fun onClick() {
        if (isLocked) unlockAndRun(::launch) else launch()
    }

    private fun launch() {
        // Off, the Panel has nothing to show: General has the switch to turn Chronotif on (ADR 0075).
        if (!Prefs.enabled) {
            // Settings left open on another page starts again on General.
            openActivity(Intent(this, SetupActivity::class.java).putExtra(app.chronotif.ui.SETTINGS_SECTION, "GENERAL")
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            return
        }
        // The panel window can only show once the shade is out of the way. Collapsing it needs
        // the status-bar swipe's accessibility service; otherwise open the activity, which
        // collapses the shade itself but pauses the app underneath.
        val swipe = StatusBarSwipe.instance?.takeIf { Prefs.statusSwipeEnabled }
        if (swipe != null && Settings.canDrawOverlays(this) && swipe.dismissShade()) {
            Panel.open(this, from = Usage.PanelFrom.TILE)
            return
        }
        Log.i("PanelTile", "Opening the panel activity (swipe service ${if (swipe == null) "unavailable" else "couldn't close the shade"})")
        UsageData.panelOpened(Usage.PanelFrom.TILE)
        openActivity(Intent(this, PanelActivity::class.java))
    }
}

/** Opens [intent] from a Quick Settings tile and closes the shade; every Chronotif tile opens its page this way. */
@SuppressLint("StartActivityAndCollapseDeprecated")
@Suppress("DEPRECATION")
internal fun TileService.openActivity(intent: Intent) {
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(tilePending(this, intent))
    else startActivityAndCollapse(intent)
}

/**
 * A tile's own request code. Android tells PendingIntents apart by it and the page, not by the
 * extras, so with the update notification's code a tile would open Settings where that one does.
 */
private const val TILE_REQUEST = 1

internal fun tilePending(context: Context, intent: Intent): PendingIntent = PendingIntent.getActivity(
    context, TILE_REQUEST, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
