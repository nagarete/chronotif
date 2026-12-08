// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.TileService
import android.view.Gravity
import android.widget.LinearLayout
import app.chronotif.ListenerService
import app.chronotif.PanelTile
import app.chronotif.Prefs
import app.chronotif.R
import app.chronotif.StatusBarSwipe
import app.chronotif.Updater
import app.chronotif.UsageData

/**
 * General: Chronotif on or off, its permissions, and Settings' own theme. While a permission is
 * missing the steps to allow it fill the page; once both are allowed they fold into one row that
 * opens them on a page of their own (ADR 0043).
 */
internal fun SetupActivity.general() {
    group {
        toggle(R.string.enabled, R.string.enabled_desc, { Prefs.enabled }) {
            Prefs.enabled = it
            applyHandle()
            StatusBarSwipe.instance?.refresh()
            TileService.requestListeningState(this, ComponentName(this, PanelTile::class.java))
        }
    }
    val missing = missingPermission()
    // Back from Android's settings with both allowed, or one taken away: the page changes shape.
    refreshers += { if (current == SetupActivity.Page.GENERAL && missing != missingPermission()) body.post { reshow() } }
    if (missing) {
        footnote(getString(R.string.setup_intro))
        setupProgress()
        permissionSteps()
    } else {
        group {
            link(R.string.setup_permissions, SetupActivity.Page.PERMISSIONS) {
                getString(if (disconnected()) R.string.permissions_reconnect else R.string.permissions_all_allowed)
            }
        }
    }
    group {
        segmented(R.string.settings_theme, themes.map { getString(it.second) }, themeIndex()) {
            if (Prefs.settingsTheme == themes[it].first) return@segmented
            Prefs.settingsTheme = themes[it].first
            // Let the pick show before the screen redraws in the new colours.
            body.postDelayed({ recreate() }, 150)
        }
    }
    autoUpdateNotice()
    usageNotice()
}

/** The permissions once both are allowed: still there to repair one a ROM drops. */
internal fun SetupActivity.permissions() {
    setupProgress()
    permissionSteps()
}

/** Notification access and display over other apps, then what Xiaomi phones need besides. */
private fun SetupActivity.permissionSteps() {
    group(R.string.setup_permissions) {
        step(R.string.perm_listener, R.string.perm_listener_desc,
            done = { ListenerService.isEnabled(this) }, broken = { disconnected() },
            hint = {
                when {
                    disconnected() -> getString(if (isXiaomi) R.string.perm_disconnected_xiaomi else R.string.perm_disconnected)
                    Build.VERSION.SDK_INT >= 33 && !ListenerService.isEnabled(this) -> getString(R.string.perm_restricted_hint)
                    else -> null
                }
            }) { openListenerSettings() }
        step(R.string.perm_overlay, R.string.perm_overlay_desc, done = { Settings.canDrawOverlays(this) }) {
            open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
    }
    if (isXiaomi) group(R.string.setup_xiaomi) {
        permission(R.string.perm_autostart, R.string.perm_autostart_desc, granted = null) {
            open(
                Intent().setComponent(
                    ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                ),
            )
        }
        permission(R.string.perm_xiaomi, R.string.perm_xiaomi_desc, granted = null) {
            open(
                Intent("miui.intent.action.APP_PERM_EDITOR")
                    .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
                    .putExtra("extra_pkgname", packageName),
            )
        }
    }
}

/** How much of setup is left, in words, with a ring; "All set" once nothing is. */
private fun SetupActivity.setupProgress() = progressCard({ stepsDone() }, SETUP_STEPS, {
    getString(when {
        !ListenerService.isEnabled(this) -> R.string.setup_next_listener
        disconnected() -> R.string.setup_next_reconnect
        !Settings.canDrawOverlays(this) -> R.string.setup_next_overlay
        else -> R.string.setup_done_desc
    })
})

/**
 * Says once that Auto-update is on (ADR 0025), with the switch a tap away, and asks for what
 * lets updates install without waiting on a prompt: "Install unknown apps", and notifications
 * for when Android still asks. Gone once answered.
 */
private fun SetupActivity.autoUpdateNotice() {
    if (!Prefs.autoUpdate || Prefs.autoUpdateNoticed) return
    group {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            addView(button(getString(R.string.usage_notice_off), filled = false) {
                Prefs.autoUpdate = false
                Prefs.autoUpdateNoticed = true
                Updater.sync(this@autoUpdateNotice)
                reshow()
            }, Ui.lp(-2))
            val canInstall = packageManager.canRequestPackageInstalls()
            val answer = if (canInstall) R.string.usage_notice_ok else R.string.auto_update_notice_allow
            addView(button(getString(answer), filled = true) {
                Prefs.autoUpdateNoticed = true
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 0)
                if (!canInstall) open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                reshow()
            }, Ui.lp(-2).apply { marginStart = dp(8) })
        }
        item(R.string.auto_update_notice_title, getString(R.string.auto_update_notice_body), content = content)
    }
}

/** Says once that Usage data is on (ADR 0016), with the switch a tap away. Gone once answered. */
private fun SetupActivity.usageNotice() {
    if (Prefs.usageNoticed) return
    group {
        // One row: the link to what's sent on the left, the answer on the right.
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(text(getString(R.string.usage_data_whats_sent), 14f, weight = 600).apply {
                setTextColor(c.primary)
                minHeight = dp(40)
                gravity = Gravity.CENTER_VERTICAL
                setOnClickListener { openWhatsSent() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(button(getString(R.string.usage_notice_off), filled = false) {
                UsageData.set(false)
                Prefs.usageNoticed = true
                reshow()
            }, Ui.lp(-2))
            addView(button(getString(R.string.usage_notice_ok), filled = true) {
                Prefs.usageNoticed = true
                reshow()
            }, Ui.lp(-2).apply { marginStart = dp(8) })
        }
        item(R.string.usage_notice_title, getString(R.string.usage_notice_body), content = content)
    }
}

internal fun SetupActivity.openWhatsSent() = open(Intent(Intent.ACTION_VIEW, Uri.parse(SetupActivity.USAGE_DATA_DOC)))
