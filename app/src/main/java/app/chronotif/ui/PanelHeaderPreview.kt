// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.chronotif.Prefs
import app.chronotif.core.Appearance

/**
 * The Panel's header for *Settings → Panel → Header*: the same clock, date and gear
 * [PanelHeader] builds, over the Backdrop on a made-up app screen, so the clock's size can be set
 * by eye. It's as wide as the page, a little narrower than the Panel, so a clock too big for the
 * Panel's width shrinks here a little sooner. Its taps do nothing.
 */
@SuppressLint("ViewConstructor")
class PanelHeaderPreview(context: Context) : FrameLayout(context) {
    private val scene = AppearancePreview.Scene(context)
    private val dim = android.view.View(context)
    private val header = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        // The Panel's own header inset, plus room for the preview's rounded corners.
        setPadding(dp(12), dp(16), dp(12), dp(16))
    }
    private val host = object : NotifList.Host {
        override val context: Context get() = this@PanelHeaderPreview.context
        override fun launched() {}
        override fun guarded(action: () -> Unit) {}
    }

    init {
        Ui.clipRounded(this, dp(24).toFloat())
        addView(scene, LayoutParams(-1, -1))
        addView(dim, LayoutParams(-1, -1))
        addView(header, LayoutParams(-1, -2))
        minimumHeight = dp(96)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        refresh()
    }

    /** Draws the current header settings. Cheap enough to run on every slider step. */
    fun refresh() {
        val blurs = Backdrop.blurs(context)
        if (Build.VERSION.SDK_INT >= 31) {
            // As AppearancePreview: the window's blur spreads over a whole screen, this is about half.
            val r = dp(Appearance.blurDp(Prefs.blur)) / 2f
            scene.setRenderEffect(if (blurs && r > 0f) RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP) else null)
        }
        dim.setBackgroundColor((Backdrop.dim(blurs) * 255).toInt() shl 24)
        PanelHeader.fill(header, host)
        // With nothing to show the header hides itself; the preview stays, empty, as the Panel's top would.
        header.visibility = VISIBLE
    }
}
