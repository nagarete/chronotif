// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import app.chronotif.AppVersion
import app.chronotif.Prefs
import app.chronotif.R
import app.chronotif.Tutorial
import app.chronotif.Updater
import app.chronotif.UsageData

internal fun SetupActivity.updates() {
    group {
        segmented(R.string.update_channel_label, listOf(getString(R.string.update_stable), getString(R.string.update_nightly)),
            if (Prefs.nightlyUpdates) 1 else 0, note = getString(R.string.update_channel_desc)) {
            Prefs.nightlyUpdates = it == 1
            Prefs.updateFailedVersion = null
        }
    }
    group {
        toggle(R.string.update_auto, R.string.update_auto_desc, { Prefs.autoUpdate }) {
            Prefs.autoUpdate = it
            Prefs.autoUpdateNoticed = true
            Updater.sync(this)
            if (it && Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 0)
            refreshers.forEach { r -> r() }
        }
        val install = permission(R.string.perm_install, R.string.perm_install_desc,
            granted = { packageManager.canRequestPackageInstalls() }) {
            open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
        }
        refreshers += { install.visibility = if (Prefs.autoUpdate) View.VISIBLE else View.GONE }
        // Without notifications, Update available goes unseen.
        permission(R.string.perm_update_notifications, R.string.perm_update_notifications_desc,
            granted = { Updater.canNotify(this) }) {
            // Android's page for Chronotif's notifications covers both being blocked and the Updates channel being off.
            open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }
    val updateStatus = text("", 13f, secondary = true).apply { visibility = View.GONE }
    val check = button(getString(R.string.update_check_now), filled = true) { Updater.run(this, manual = true) }
    // Also run while Settings is in front as the updater moves, so a daily check's progress shows too.
    refreshers += {
        val status = Updater.status
        updateStatus.text = status
        updateStatus.visibility = if (status == null) View.GONE else View.VISIBLE
        check.text = Updater.available?.let { getString(R.string.update_install_now, it) } ?: getString(R.string.update_check_now)
        check.isEnabled = !Updater.busy
        check.alpha = if (Updater.busy) 0.6f else 1f
    }
    body.addView(check, gap(16).apply { width = -2; marginStart = dp(4) })
    body.addView(updateStatus, gap(8).apply { marginStart = dp(4) })
}

/** Help: what to try or read, apart from the settings. */
internal fun SetupActivity.help() {
    group {
        link(R.string.setup_tutorial, SetupActivity.Page.TUTORIAL) { getString(R.string.help_tutorial_summary) }
        link(R.string.setup_tips, SetupActivity.Page.TIPS) { getString(R.string.help_tips_summary) }
        link(R.string.search_can_do, SetupActivity.Page.SEARCH_CAN_DO) { getString(R.string.help_search_summary) }
    }
    group {
        link(R.string.setup_feedback, SetupActivity.Page.FEEDBACK) { getString(R.string.help_feedback_summary) }
    }
}

/** The Tutorial's parts, each with how far it got and a button to start, continue or redo it. */
internal fun SetupActivity.tutorial() {
    footnote(getString(R.string.tutorial_intro), top = 6)
    group {
        Tutorial.Part.entries.forEach(::tutorialPart)
    }
}

private fun SetupActivity.tutorialPart(part: Tutorial.Part) {
    val steps = Tutorial.steps(part).size
    val mark = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER }
    val status = text("", 13.5f, secondary = true)
    val start = button("", filled = true) {
        open(TutorialActivity.intent(this, part, fromStart = Tutorial.placeOf(part) == null && Tutorial.finished(part)))
    }
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(16), dp(14), dp(18), dp(14))
        tag = part.title
        addView(mark, LinearLayout.LayoutParams(dp(28), dp(28)).apply { topMargin = dp(1) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(getString(part.title), 16f, weight = 500))
            addView(text(getString(part.desc), 13.5f, secondary = true), gap(3))
            addView(status, gap(6))
            addView(start, gap(12).apply { width = -2 })
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14) })
    }
    target.addView(row, Ui.lp())
    refreshers += {
        val place = Tutorial.placeOf(part)
        val done = Tutorial.finished(part)
        mark.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (done) setColor(c.goodContainer) else setStroke(dp(2), c.outline)
        }
        mark.setImageResource(if (done) R.drawable.ic_check else 0)
        mark.imageTintList = ColorStateList.valueOf(c.good)
        status.text = when {
            place != null -> getString(R.string.tutorial_part_at, place + 1, steps)
            done -> getString(R.string.tutorial_part_done)
            else -> resources.getQuantityString(R.plurals.tutorial_part_steps, steps, steps)
        }
        status.setTextColor(if (done && place == null) c.good else c.textSecondary)
        start.setText(when {
            place != null -> R.string.tutorial_continue_part
            done -> R.string.tutorial_again
            else -> R.string.tutorial_start
        })
    }
}

/** The gestures nobody can see: a row each, in Help. */
internal fun SetupActivity.tips() {
    group {
        listOf(
            R.string.tip_open_title to R.string.tip_open_body,
            R.string.tip_check_title to R.string.tip_check_body,
            R.string.tip_search_title to R.string.tip_search_body,
            R.string.tip_preview_title to R.string.tip_preview_body,
            R.string.tip_stacks_title to R.string.tip_stacks_body,
            R.string.tip_pictures_title to R.string.tip_pictures_body,
            R.string.tip_move_title to R.string.tip_move_body,
            R.string.tip_close_title to R.string.tip_close_body,
            R.string.tip_lock_title to R.string.tip_lock_body,
        ).forEach { (title, tip) -> item(title, getString(tip)) }
    }
}

/** Privacy and about: Usage data, then Support as the last row (ADR 0021), then the version. */
internal fun SetupActivity.about() {
    group(R.string.setup_privacy) {
        item(null, getString(R.string.privacy_body))
        toggle(R.string.usage_data, R.string.usage_data_desc, { Prefs.usageData }) {
            UsageData.set(it)
            Prefs.usageNoticed = true
        }
        item(R.string.usage_data_whats_sent, getString(R.string.usage_data_whats_sent_desc)) { openWhatsSent() }
    }
    group {
        link(R.string.setup_support, SetupActivity.Page.SUPPORT) { getString(R.string.about_support_summary) }
    }
    footnote(getString(R.string.version, AppVersion.name))
}

internal fun SetupActivity.support() {
    group {
        item(null, getString(R.string.support_body), content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(button(getString(R.string.support_kofi), filled = true) {
                Prefs.supportTapped = true
                if (!tryOpen(Intent(Intent.ACTION_VIEW, Uri.parse(SetupActivity.KOFI)))) {
                    android.widget.Toast.makeText(this@support, R.string.link_open_failed, android.widget.Toast.LENGTH_SHORT).show()
                }
            }, Ui.lp(-2))
        })
    }
    footnote(getString(R.string.support_note))
}
