// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import app.chronotif.EdgeHandle
import app.chronotif.PanelTile
import app.chronotif.Prefs
import app.chronotif.R
import app.chronotif.StatusBarSwipe
import app.chronotif.core.HandleAction
import app.chronotif.core.HandleGesture

/**
 * Ways to open: each way the Panel opens, together (ADR 0043). The edge handle and the status-bar
 * swipe have pages of their own; the Quick Settings tile and the Open panel button sit here.
 */
internal fun SetupActivity.waysToOpen() {
    group {
        handleRow()
        link(R.string.status_swipe_title, SetupActivity.Page.SWIPE) {
            getString(when {
                !StatusBarSwipe.isEnabled(this) -> R.string.status_swipe_summary_needs
                Prefs.statusSwipeEnabled -> R.string.value_on
                else -> R.string.value_off
            })
        }
    }
    group {
        item(R.string.tile_title, getString(R.string.tile_hint), content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(button(getString(R.string.open_panel), filled = true) { Panel.open(context) })
            if (Build.VERSION.SDK_INT >= 33) addView(button("+ " + getString(R.string.tile_label), filled = false) {
                getSystemService(StatusBarManager::class.java).requestAddTileService(
                    ComponentName(context, PanelTile::class.java),
                    getString(R.string.tile_label),
                    Icon.createWithResource(context, R.drawable.ic_tile),
                    mainExecutor,
                ) {}
            }, Ui.lp(-2).apply { marginStart = dp(8) })
        })
    }
}

/**
 * The edge handle's row: a tap opens its page, and the switch at its end turns it on or off
 * without going in, as Android's own rows with a page and a switch do.
 */
private fun SetupActivity.handleRow() {
    val sw = M3Switch(this, c)
    sw.setChecked(Prefs.handleEnabled, animate = false)
    val switchArea = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(View(context).apply { setBackgroundColor(c.outline); alpha = 0.4f }, LinearLayout.LayoutParams(dp(1), dp(32)))
        addView(sw, Ui.lp(-2).apply { marginStart = dp(16) })
        contentDescription = getString(R.string.handle_enabled)
        accessibilityDelegate = M3Switch.RowAccessibility(sw)
        setOnClickListener {
            sw.setChecked(!sw.isChecked, animate = true)
            Prefs.handleEnabled = sw.isChecked
            applyHandle()
            changed()
        }
    }
    val row = link(R.string.handle_enabled, SetupActivity.Page.HANDLE) {
        val side = getString(if (Prefs.handleRight) R.string.side_right else R.string.side_left)
        val tap = ShortcutPicker.label(Prefs.handleAction(HandleGesture.TAP))
        getString(R.string.handle_summary, side, getString(tap))
    }
    // The switch takes the chevron's place.
    val line = row.getChildAt(0) as LinearLayout
    line.removeViewAt(line.childCount - 1)
    line.addView(switchArea, Ui.lp(-2).apply { marginStart = dp(16) })
    refreshers += { if (sw.isChecked != Prefs.handleEnabled) sw.setChecked(Prefs.handleEnabled, animate = true) }
}

internal fun SetupActivity.handle() {
    group {
        toggle(R.string.handle_enabled, R.string.handle_enabled_desc, { Prefs.handleEnabled }) {
            Prefs.handleEnabled = it
            applyHandle()
        }
    }
    // What each Handle gesture does (ADR 0022).
    group(R.string.handle_gestures) {
        HandleGesture.entries.forEach { gestureRow(it) }
    }
    footnote(getString(R.string.handle_gestures_desc))
    group(R.string.handle_look) {
        segmented(R.string.handle_side, listOf(getString(R.string.side_left), getString(R.string.side_right)),
            if (Prefs.handleRight) 1 else 0) {
            Prefs.handleRight = it == 1
            applyHandle()
        }
        tiles(R.string.handle_shape, shapes.map { (name, shape) -> getString(name) to { EdgeHandle.preview(this, shape) } },
            columns = 3, selected = shapes.indexOfFirst { it.second == Prefs.handleShape }) {
            Prefs.handleShape = shapes[it].second
            applyHandle()
        }
        segmented(R.string.handle_fill, looks.map { getString(it.second) }, looks.indexOfFirst { it.first == Prefs.handleLook },
            note = getString(R.string.fill_count_desc)) {
            Prefs.handleLook = looks[it].first
            applyHandle()
            reshow()
        }
        // The handle follows the slider live; the shape previews catch up when it's let go.
        slider(R.string.handle_opacity, (Prefs.HANDLE_OPACITY_MAX - Prefs.HANDLE_OPACITY_MIN) / Prefs.HANDLE_OPACITY_STEP,
            (Prefs.handleOpacity - Prefs.HANDLE_OPACITY_MIN) / Prefs.HANDLE_OPACITY_STEP,
            label = { opacityLabel(Prefs.HANDLE_OPACITY_MIN + it * Prefs.HANDLE_OPACITY_STEP) }, onDone = ::reshow) {
            Prefs.handleOpacity = Prefs.HANDLE_OPACITY_MIN + it * Prefs.HANDLE_OPACITY_STEP
            applyHandle()
        }
    }
    group(R.string.handle_colours) {
        swatches(R.string.handle_colour, usualColours.map { EdgeHandle.idleColour(it.first) },
            usualColours.map { it.second }, usualColours.indexOfFirst { it.first == Prefs.handleColour }) {
            Prefs.handleColour = usualColours[it].first
            applyHandle()
            reshow()
        }
        swatches(R.string.handle_new_colour, newColours.map { EdgeHandle.newColour(this, it.first) },
            newColours.map { it.second }, newColours.indexOfFirst { it.first == Prefs.handleNewColour }) {
            Prefs.handleNewColour = newColours[it].first
            applyHandle()
        }
    }
    group(R.string.handle_placement) {
        slider(R.string.handle_position, 100, (Prefs.handleY * 100).toInt()) {
            Prefs.handleY = it / 100f
            applyHandle()
        }
        toggle(R.string.handle_landscape, null, { Prefs.handleHideLandscape }) {
            Prefs.handleHideLandscape = it
            applyHandle()
        }
    }
}

/** A Handle gesture's row: what it does, with its icon, and a sheet to change it. */
private fun SetupActivity.gestureRow(g: HandleGesture) {
    val action = Prefs.handleAction(g)
    val appKey = Prefs.handleActionApp(g)
    val lens = app.chronotif.GoogleLens.installed(this)
    // Tap waits to tell one tap from two only while Double-tap does something.
    val desc = if (g == HandleGesture.DOUBLE_TAP && action != HandleAction.NONE)
        getString(R.string.handle_double_tap_wait) else null
    item(gestureTitle(g), desc, trailing = actionValue(action, appKey), onClick = {
        ShortcutPicker(this, c, getString(gestureTitle(g)), HandleAction.entries, action, appKey, lens) { picked, chosen ->
            if (picked == HandleAction.QR_SCANNER && !lens) {
                showLensMissing(this, unlockFirst = { it() })
                return@ShortcutPicker
            }
            Prefs.setHandleAction(g, picked, chosen?.let { app.chronotif.Launchables.key(this, it) })
            reshow()
        }.show()
    })
}

private fun gestureTitle(g: HandleGesture) = when (g) {
    HandleGesture.TAP -> R.string.handle_gesture_tap
    HandleGesture.DOUBLE_TAP -> R.string.handle_gesture_double_tap
    HandleGesture.HOLD -> R.string.handle_gesture_hold
    HandleGesture.SWIPE_DOWN -> R.string.handle_gesture_swipe_down
    HandleGesture.SWIPE_UP -> R.string.handle_gesture_swipe_up
    HandleGesture.SWIPE_INWARD -> R.string.handle_gesture_swipe_inward
}

/** What a gesture or corner is set to, for its row: the action's name and icon, or the app's. */
internal fun SetupActivity.actionValue(action: HandleAction, appKey: String?): View {
    val chosen = if (action == HandleAction.APP) app.chronotif.Launchables.find(this, appKey) else null
    val now = when {
        action != HandleAction.APP -> getString(ShortcutPicker.label(action))
        else -> chosen?.label ?: getString(R.string.lock_shortcut_app_missing)
    }
    return LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val icon = ImageView(context)
        val res = ShortcutPicker.icon(action)
        if (res != null) {
            icon.setImageResource(res)
            icon.imageTintList = ColorStateList.valueOf(c.textSecondary)
            icon.setPadding(dp(2), dp(2), dp(2), dp(2))
        } else if (chosen != null) {
            app.chronotif.Launchables.icon(context, chosen) { icon.setImageDrawable(RoundedIcon(it)) }
        }
        if (res != null || chosen != null) addView(icon, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(8) })
        addView(text(now, 14f, secondary = true).apply { maxLines = 1 })
    }
}

internal fun SetupActivity.swipe() {
    // The feature is optional, so the restricted-settings hint waits until someone tries it.
    var swipeAsked = false
    group {
        permission(R.string.status_swipe_title, R.string.status_swipe_desc,
            granted = { StatusBarSwipe.isEnabled(this) },
            broken = { settled && StatusBarSwipe.isEnabled(this) && StatusBarSwipe.instance == null }) {
            swipeAsked = true
            open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        val swipeRestricted = item(null, getString(R.string.perm_restricted_hint))
        refreshers += {
            swipeRestricted.visibility =
                if (Build.VERSION.SDK_INT >= 33 && swipeAsked && !StatusBarSwipe.isEnabled(this)) View.VISIBLE else View.GONE
        }
        toggle(R.string.status_swipe_enabled, null, { Prefs.statusSwipeEnabled }) {
            Prefs.statusSwipeEnabled = it
            StatusBarSwipe.instance?.refresh()
        }
    }
}
