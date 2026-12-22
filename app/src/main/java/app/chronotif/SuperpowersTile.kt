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
import android.os.Bundle
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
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
        val page = page(this)
        // Android drops a toast from an app in the background whose notifications are off, so
        // the hint goes through a page of Chronotif's, which shows it and then opens Settings.
        if (needsRowHint(page) && tryOpen(Intent(this, RowHintActivity::class.java))) return
        // A Settings app may refuse the page it said it has; the Accessibility list is always there.
        if (!tryOpen(page)) tryOpen(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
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
         * AOSP Settings' extras naming the row to scroll to and highlight, as its own search results
         * do. The key must sit in the fragment arguments for Android 15 and earlier; Android 16 also
         * reads it straight from the intent.
         */
        private const val ROW_KEY = ":settings:fragment_args_key"
        private const val ROW_ARGS = ":settings:show_fragment_args"

        /**
         * Whether to say where the switch is: [opened] is the Accessibility list, and the phone
         * runs HyperOS ([hyperOs] is its version). HyperOS's Settings ignores the row extras and
         * opens on its General tab, with the downloaded services a page further in.
         */
        fun needsRowHint(opened: Intent, hyperOs: Int? = SystemLook.hyperOs) =
            opened.action == Settings.ACTION_ACCESSIBILITY_SETTINGS && hyperOs != null

        /** Shows the hint for [opened]; call it while one of Chronotif's pages is in front. */
        fun showRowHint(context: Context, opened: Intent) {
            if (!needsRowHint(opened)) return
            Toast.makeText(context.applicationContext, R.string.superpowers_row_hint, Toast.LENGTH_LONG).show()
        }

        /**
         * Android's page for Chronotif Superpowers, one switch away from turning them on. Stock
         * Android 11 and later keep that page for apps holding OPEN_ACCESSIBILITY_DETAILS_SETTINGS,
         * which only system apps can hold; there, and where Settings has no such page, this is the
         * Accessibility list scrolled to the Chronotif Superpowers row, which Settings highlights.
         */
        fun page(context: Context): Intent {
            val service = ComponentName(context, StatusBarSwipe::class.java).flattenToString()
            val details = Intent(DETAILS).putExtra(Intent.EXTRA_COMPONENT_NAME, service)
            val target = context.packageManager.resolveActivity(details, 0)?.activityInfo
            val allowed = target != null && (target.permission == null ||
                context.checkSelfPermission(target.permission) == PackageManager.PERMISSION_GRANTED)
            if (allowed) return details
            // A list already open in Settings' task would take the intent as a new one and skip the
            // highlight; clearing to it makes Settings open the list afresh.
            return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(ROW_KEY, service)
                .putExtra(ROW_ARGS, Bundle().apply { putString(ROW_KEY, service) })
        }
    }
}
