// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import app.chronotif.core.CustomAction

/**
 * Chronotif in Android's Share menu (ADR 0062). Two activity-aliases of ShareActivity, both off in
 * the manifest: one takes shared text and links, the other files. Each is turned on only while an
 * action can take what it receives, so the Share menu stays as it was for anyone without one.
 */
object ShareTargets {
    private const val TEXT = "app.chronotif.ui.ShareText"
    private const val FILE = "app.chronotif.ui.ShareFile"

    /** Turns the aliases on or off to match [actions]. Calls the package manager, so off the main thread. */
    fun update(context: Context, actions: List<CustomAction>) {
        set(context, TEXT, actions.any { it.complete && it.takesText })
        set(context, FILE, actions.any { it.complete && it.takesFile })
    }

    private fun set(context: Context, name: String, on: Boolean) {
        val component = ComponentName(context, name)
        val pm = context.packageManager
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        if (runCatching { pm.getComponentEnabledSetting(component) }.getOrNull() == state) return
        runCatching { pm.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP) }
    }
}
