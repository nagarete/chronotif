// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.content.Context
import android.os.Build
import android.view.Window
import android.view.WindowManager
import app.chronotif.Prefs
import app.chronotif.core.Appearance

/**
 * The Backdrop the Panel and Search lay over the screen: a blur and a dim, as set under
 * Appearance (ADR 0033). The lock-screen view has none; it sits on the wallpaper.
 */
object Backdrop {
    /** The least window dim under a blur Android draws below the Panel's window (ADR 0070). */
    const val BLUR_DIM = 0.01f

    /**
     * Whether the phone blurs behind windows right now. Android 12+ only, and Android turns it
     * off at will, as Battery saver does, so it's asked at each use rather than kept.
     */
    fun offered(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 31 && context.getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled

    /** Whether the Backdrop blurs: offered and not turned down to nothing. */
    fun blurs(context: Context): Boolean = Prefs.blur > 0 && offered(context)

    /** The blur radius in px. */
    fun radius(context: Context): Int = context.dp(Appearance.blurDp(Prefs.blur))

    /** How dark it is, 0 to 1, with or without a blur. */
    fun dim(blurs: Boolean): Float = Appearance.dim(blurs, Prefs.dimBlurred, Prefs.dimPlain)

    /**
     * Blurs behind an activity's window as set; the dim stays the activity's own to draw. Called
     * from onCreate. The blur is drawn by the window itself (`Window#setBackgroundBlurRadius`), as
     * the system shade blurs, not by a layer Android adds under it (`FLAG_BLUR_BEHIND`): a Pixel 7
     * on Android 17 showed that layer's blur seconds late while the shade's came at once
     * (ADR 0070). The window turns its blur off and on with the phone's, as for Battery saver.
     */
    fun blurBehind(window: Window): Boolean {
        val blurs = blurs(window.context)
        if (blurs) {
            // PhoneWindow hands the radius straight to its decor, so the decor has to exist. Set
            // before the decor is attached, the blur is in the window's first frame.
            window.decorView
            window.setBackgroundBlurRadius(radius(window.context))
        }
        return blurs
    }
}
