// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.chronotif.core.Usage

/**
 * The Chronotif Superpowers tile (ADR 0079): lit while Superpowers are on, and a tap turns them
 * off, for apps such as some banking apps that won't run beside an accessibility service. Android
 * lets an app's service turn itself off but not on, so while they're off a tap opens Android's
 * page for the service, where the user turns them back on.
 *
 * On and Off mean the service is bound and working, not only switched on in Android's settings:
 * one switched on but not bound (just after boot, or dropped by the phone) can do nothing, so the
 * tile shows Off and a tap leads to the page where turning it off and on again fixes it.
 */
class SuperpowersTile : TileService() {
    override fun onTileAdded() {
        Prefs.superpowersTileAdded = true
    }

    override fun onTileRemoved() {
        Prefs.superpowersTileAdded = false
    }

    override fun onStartListening() {
        Prefs.superpowersTileAdded = true
        listening = this
        show(StatusBarSwipe.instance != null)
    }

    override fun onStopListening() {
        if (listening === this) listening = null
    }

    private fun show(on: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = getString(if (on) R.string.superpowers_tile_on else R.string.superpowers_tile_off)
        tile.updateTile()
    }

    override fun onClick() {
        // Turning them off needs no unlock: it takes nothing away from the lock screen's protection.
        val service = StatusBarSwipe.instance
        if (service != null) {
            UsageData.count(Usage.Count.SUPERPOWERS_TILE_OFF)
            service.disableSelf()
            show(false)
            return
        }
        UsageData.count(Usage.Count.SUPERPOWERS_TILE_ON)
        if (isLocked) unlockAndRun(::openPage) else openPage()
    }

    private fun openPage() {
        // A Settings app may refuse the page it said it has; the Accessibility list is always there.
        if (!tryOpen(page(this))) tryOpen(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun tryOpen(intent: Intent): Boolean = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            startActivityAndCollapse(intent)
        }
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    companion object {
        /** The tile while Quick Settings show it; null otherwise. Used on the main thread only. */
        private var listening: SuperpowersTile? = null

        /**
         * Called on the main thread when the service connects or goes away, so a tile on screen
         * follows it: after boot or a crash, Android binds the service a few seconds after the tile.
         */
        fun serviceChanged() {
            listening?.show(StatusBarSwipe.instance != null)
        }

        /** Settings' page for one accessibility service. Hidden from the SDK, so the action is spelled out. */
        private const val DETAILS = "android.settings.ACCESSIBILITY_DETAILS_SETTINGS"

        /**
         * Android's page for Chronotif Superpowers, one switch away from turning them on. Stock
         * Android keeps that page for apps holding a system permission; where Settings asks for
         * one, or has no such page, this is the Accessibility list instead.
         */
        fun page(context: Context): Intent {
            val details = Intent(DETAILS)
                .putExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName(context, StatusBarSwipe::class.java).flattenToString())
            val target = context.packageManager.resolveActivity(details, 0)?.activityInfo
            val allowed = target != null && (target.permission == null ||
                context.checkSelfPermission(target.permission) == PackageManager.PERMISSION_GRANTED)
            return if (allowed) details else Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        }
    }
}
