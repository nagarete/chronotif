// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.content.Context
import android.content.pm.PackageInstaller
import android.os.Build

/**
 * First run (ADR 0083, GLOSSARY): the pages a new install opens on before Settings. It shows
 * until finished or skipped, also to an install that still lacks Notification access.
 */
object FirstRun {

    enum class Page { WELCOME, LISTENER, OVERLAY, XIAOMI, DONE }

    /** See it's Set it up was tapped: back on Welcome, First run moves on to the first permission. */
    @Volatile var setUpFromSeeIt = false

    /** Whether opening Chronotif should land on First run instead of Settings. */
    fun due(context: Context) =
        !Prefs.firstRunDone && (Prefs.firstRunStarted || !ListenerService.isEnabled(context))

    fun pages(): List<Page> =
        Page.entries.filter { it != Page.XIAOMI || isXiaomi() }

    fun isXiaomi() = Build.MANUFACTURER.equals("xiaomi", true) ||
        Build.BRAND.lowercase() in setOf("xiaomi", "redmi", "poco")

    /**
     * Android 13+ blocks Notification access for an app installed from a file until the user
     * allows restricted settings in App info, so the page shows the steps up front. Store and
     * Obtainium installs come through a session installer and aren't blocked.
     */
    fun restricted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return false
        val source = try {
            context.packageManager.getInstallSourceInfo(context.packageName).packageSource
        } catch (_: Exception) {
            return false
        }
        return source == PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE ||
            source == PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE
    }

    /**
     * Where a First run page was reached: welcome, see_it, restricted_guide_shown, xiaomi, done
     * or skipped. These are `step` values of Usage data's `setup_step` event (docs/usage-data.md);
     * HOOK(setup_step): this calls the sender once feat/setup-analytics is on main.
     */
    fun reached(context: Context, step: String) {
    }
}
