// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.content.Context
import android.content.pm.PackageInstaller
import android.os.Build
import app.chronotif.core.Usage

/**
 * First run (ADR 0083, GLOSSARY): the pages a new install opens on before Settings. It shows
 * until finished or skipped, also to an install that still lacks Notification access.
 */
object FirstRun {

    enum class Page { WELCOME, LISTENER, OVERLAY, XIAOMI, DONE }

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

    /** A First run page reached, sent as a `setup_step` of Usage data (docs/usage-data.md). */
    fun reached(step: Usage.SetupStep) = UsageData.setupStep(step)
}
