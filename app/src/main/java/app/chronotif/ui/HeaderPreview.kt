// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * The panel header for *Settings → Panel → Clock and date*: the real header ([PanelHeader]) over a
 * stand-in wallpaper, dimmed as the panel dims it, redrawn as its settings change. Taps on it do
 * nothing. The real wallpaper isn't drawn: reading it needs a storage permission.
 */
@SuppressLint("ViewConstructor")
class HeaderPreview(context: Context) : FrameLayout(context) {
    private val pal = Palette(context.applicationContext, overBlur = false)
    private val header = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(12), dp(12), dp(12))
    }

    /** A host that opens nothing: the preview only shows. */
    private val host = object : NotifList.Host {
        override val context: Context get() = this@HeaderPreview.context
        override fun launched() {}
        override fun guarded(action: () -> Unit) {}
    }

    init {
        Ui.clipRounded(this, dp(20).toFloat())
        background = LayerDrawable(arrayOf(
            GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF3A4A7A.toInt(), 0xFF7A4E8C.toInt(), 0xFFD08A6A.toInt())),
            GradientDrawable().apply { setColor(if (pal.dark) 0xB3000000.toInt() else 0xB3FFFFFF.toInt()) },
        ))
        addView(header, LayoutParams(-1, -2))
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        refresh()
    }

    /** Draws the header as its settings are now. */
    fun refresh() = PanelHeader.fill(header, host)
}
