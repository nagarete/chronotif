// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import kotlin.math.roundToInt

/**
 * Card size (ADR 0065): the Panel's notification list is built from a context whose density is
 * scaled, so every dp and sp in a card (text, icons, padding, gaps) grows or shrinks by one
 * factor, and the system font size still applies on top. It's set once, when the panel is built.
 */
internal object CardScale {
    const val MIN = 80
    const val MAX = 150
    const val STEP = 5
    const val DEFAULT = 100

    /** [base] itself at 100%, so the default panel is built exactly as it was. */
    fun context(base: Context, percent: Int): Context {
        if (percent == DEFAULT) return base
        val scaled = Configuration().apply {
            densityDpi = (base.resources.configuration.densityDpi * percent / 100f).roundToInt()
        }
        // The panel's own theme, with only the density overridden; inflating from it scales too.
        return ContextThemeWrapper(base, base.theme).apply { applyOverrideConfiguration(scaled) }
    }
}
