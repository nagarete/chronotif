// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.view.ContextThemeWrapper
import app.chronotif.core.CardSize
import kotlin.math.roundToInt

/**
 * Card size (ADR 0065): the Panel's notification list is built from a context whose density is
 * scaled, so every dp and sp in a card (text, icons, padding, gaps) grows or shrinks by one
 * factor, and the system font size still applies on top. It's set once, when the panel is built.
 */
internal object CardScale {

    /** A context drawn at [factor] times its base's density. */
    class Scaled(base: Context, val factor: Float) : ContextThemeWrapper(base, 0) {
        private val baseTheme = base.theme
        private var scaledTheme: Resources.Theme? = null

        init {
            applyOverrideConfiguration(Configuration().apply {
                densityDpi = (base.resources.configuration.densityDpi * factor).roundToInt()
            })
        }

        // The panel's own theme, rebuilt on the scaled resources, so a dimension or drawable the
        // theme resolves is at the new density too.
        override fun getTheme(): Resources.Theme =
            scaledTheme ?: resources.newTheme().apply { setTo(baseTheme) }.also { scaledTheme = it }
    }

    /** [base] itself at the default size, so the default panel is built exactly as it was. */
    fun context(base: Context, percent: Int): Context =
        if (percent == CardSize.DEFAULT) base else Scaled(base, percent / 100f)

    /** [dp] at the screen's own density, whatever Card size draws [context] at. */
    fun unscaledPx(context: Context, dp: Int): Int =
        (context.dp(dp) / ((context as? Scaled)?.factor ?: 1f)).roundToInt()
}
