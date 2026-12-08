// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.chronotif.Prefs
import app.chronotif.R
import app.chronotif.core.LockClock
import app.chronotif.core.LockShortcut

/**
 * Lock screen: when the lock-screen view shows and how it behaves, then its clock, its shortcuts
 * and the fingerprint fit, each a page or screen of its own.
 */
internal fun SetupActivity.lock() {
    group {
        tiles(R.string.lock_mode, lockModes.map { getString(it) to null },
            columns = 3, selected = Prefs.lockMode) { Prefs.lockMode = it }
        toggle(R.string.lock_privacy, R.string.lock_privacy_desc, { Prefs.lockHideContent }) {
            Prefs.lockHideContent = it
        }
        toggle(R.string.lock_double_tap, R.string.lock_double_tap_desc, { Prefs.lockDoubleTapSleep }) {
            Prefs.lockDoubleTapSleep = it
        }
    }
    group {
        link(R.string.lock_clock, SetupActivity.Page.LOCK_CLOCK) {
            getString(R.string.lock_clock_summary, lockClockPositionLabel(Prefs.lockClockPosition),
                getString(R.string.lock_clock_size, Prefs.lockClockSize))
        }
        link(R.string.lock_shortcuts, SetupActivity.Page.SHORTCUTS) {
            getString(R.string.lock_shortcuts_summary, shortcutName(true), shortcutName(false))
        }
        // On every phone: some with a sensor under the screen don't say so (a Xiaomi 17T).
        val fit = item(R.string.fingerprint_fit, fingerprintDesc(), trailing = chevron()) {
            open(Intent(this, FingerprintFitActivity::class.java))
        }
        // Back from fitting or removing the fit: say which it is now.
        val desc = ((fit.getChildAt(0) as LinearLayout).getChildAt(0) as LinearLayout).getChildAt(1) as android.widget.TextView
        refreshers += { desc.text = fingerprintDesc() }
    }
}

/** What a corner is set to, for the Shortcuts row: the action's name, or the app's. */
private fun SetupActivity.shortcutName(left: Boolean): String {
    val kind = if (left) Prefs.lockShortcutLeft else Prefs.lockShortcutRight
    val action = ShortcutPicker.action(kind)
    if (action != app.chronotif.core.HandleAction.APP) return getString(ShortcutPicker.label(action))
    val appKey = if (left) Prefs.lockShortcutLeftApp else Prefs.lockShortcutRightApp
    return app.chronotif.Launchables.find(this, appKey)?.label?.toString() ?: getString(R.string.lock_shortcut_app_missing)
}

/** Where the lock-screen view's clock rests and how big it is (ADR 0036), over a preview that follows. */
internal fun SetupActivity.lockClock() {
    val preview = LockClockPreview(this)
    group {
        item(null, content = FrameLayout(this).apply {
            addView(preview, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL))
        })
        slider(R.string.lock_clock_position, LockClock.POSITION_MAX / LockClock.POSITION_STEP, Prefs.lockClockPosition / LockClock.POSITION_STEP,
            label = { lockClockPositionLabel(it * LockClock.POSITION_STEP) }) {
            Prefs.lockClockPosition = it * LockClock.POSITION_STEP
            preview.refresh()
        }
        slider(R.string.lock_clock_size, LockClock.SIZE_MAX - LockClock.SIZE_MIN, Prefs.lockClockSize - LockClock.SIZE_MIN,
            label = { getString(R.string.lock_clock_size, LockClock.SIZE_MIN + it) }) {
            Prefs.lockClockSize = LockClock.SIZE_MIN + it
            preview.refresh()
        }
        item(null, getString(R.string.lock_clock_desc))
    }
}

/** The two Lock-screen shortcuts, the QR scanner's need for Google Lens (ADR 0017), and its tile. */
internal fun SetupActivity.lockShortcuts() {
    val lens = app.chronotif.GoogleLens.installed(this)
    val haptics = app.chronotif.Haptics.on(this)
    group {
        slot(R.string.lock_shortcut_left, left = true, lens)
        slot(R.string.lock_shortcut_right, left = false, lens)
        // Android drops every app's touch vibration while it's off, so holding a shortcut can't be felt.
        if (!haptics) item(R.string.lock_shortcut_haptics_off, getString(R.string.lock_shortcut_haptics_off_desc),
            trailing = button(getString(R.string.lock_shortcut_haptics_open), filled = false) {
                open(Intent(Settings.ACTION_SOUND_SETTINGS))
            })
        if (!lens) {
            item(R.string.qr_scanner, getString(R.string.qr_needs_lens),
                trailing = button(getString(R.string.qr_get_lens), filled = false) { app.chronotif.GoogleLens.get(this) })
        } else if (Build.VERSION.SDK_INT >= 33 && !Prefs.qrTileAdded) {
            item(null, getString(R.string.qr_tile_hint), content = LinearLayout(this).apply {
                addView(button("+ " + getString(R.string.qr_tile_label), filled = false) {
                    getSystemService(StatusBarManager::class.java).requestAddTileService(
                        ComponentName(context, app.chronotif.QrTile::class.java),
                        getString(R.string.qr_tile_label),
                        Icon.createWithResource(context, R.drawable.ic_qr),
                        mainExecutor,
                    ) { body.post { if (current == SetupActivity.Page.SHORTCUTS) reshow() } }
                })
            })
        }
    }
    footnote(getString(R.string.lock_shortcuts_desc))
    // Back from the Play Store with Lens, or from Quick Settings with the tile: show it.
    val tile = Prefs.qrTileAdded
    refreshers += {
        if (current == SetupActivity.Page.SHORTCUTS && (lens != app.chronotif.GoogleLens.installed(this) || tile != Prefs.qrTileAdded ||
                haptics != app.chronotif.Haptics.on(this))) {
            body.post { reshow() }
        }
    }
}

/** One corner's row: what it's set to, with its icon, and a sheet to change it. */
private fun SetupActivity.slot(title: Int, left: Boolean, lens: Boolean) {
    val kind = if (left) Prefs.lockShortcutLeft else Prefs.lockShortcutRight
    val appKey = if (left) Prefs.lockShortcutLeftApp else Prefs.lockShortcutRightApp
    val value = actionValue(ShortcutPicker.action(kind), appKey)
    item(title, trailing = value, onClick = {
        val other = if (left) Prefs.lockShortcutRight else Prefs.lockShortcutLeft
        ShortcutPicker(this, c, getString(title), LockShortcut.choicesBeside(other).map(ShortcutPicker::action),
            ShortcutPicker.action(kind), appKey, lens) { action, chosen ->
            val picked = LockShortcut.of(action.key, LockShortcut.NONE)
            when {
                picked == LockShortcut.QR_SCANNER && !lens -> showLensMissing(this, unlockFirst = { it() })
                chosen != null -> setSlot(left, picked, app.chronotif.Launchables.key(this, chosen))
                else -> setSlot(left, picked, null)
            }
        }.show()
    })
}

private fun SetupActivity.setSlot(left: Boolean, kind: LockShortcut, appKey: String?) {
    if (left) {
        Prefs.lockShortcutLeft = kind
        Prefs.lockShortcutLeftApp = appKey
    } else {
        Prefs.lockShortcutRight = kind
        Prefs.lockShortcutRightApp = appKey
    }
    changed()
    reshow()
}
