// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.os.Build
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.chronotif.Prefs
import app.chronotif.R
import app.chronotif.core.Appearance

/** Below this height the pinned preview would leave too little room to scroll the controls under it. */
private const val PIN_MIN_HEIGHT_DP = 640

/**
 * How the Panel, Search and the lock-screen view look (ADR 0033): a Style, the Backdrop, card
 * opacity and colours, over a preview that follows every change as it's made. The page stays
 * one page, the preview pinned above it while the controls scroll, so every slider moves in
 * sight of what it changes (ADR 0043). A screen too short for that, such as a phone on its side,
 * scrolls the preview with the rest.
 */
internal fun SetupActivity.appearance() {
    val preview = AppearancePreview(this)
    if (resources.configuration.screenHeightDp >= PIN_MIN_HEIGHT_DP) {
        pinned.addView(preview, FrameLayout.LayoutParams(-1, dp(200)))
        pinned.visibility = android.view.View.VISIBLE
    } else {
        group {
            item(null, content = preview)
            preview.layoutParams.height = dp(236)
        }
    }
    group {
        item(null, getString(R.string.appearance_try_desc), content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(button(getString(R.string.open_panel), filled = false) { Panel.open(context) })
        })
    }
    group {
        tiles(R.string.appearance_style,
            styles.map { (style, name) -> getString(name) to { AppearancePreview.thumbnail(this, style) } },
            columns = 4, selected = styles.indexOfFirst { it.first == Prefs.style },
            note = getString(if (Prefs.style == null) R.string.appearance_style_custom else R.string.appearance_style_desc)) {
            Prefs.applyStyle(styles[it].first)
            reshow()
        }
    }
    val offered = Backdrop.offered(this)
    group(R.string.appearance_backdrop) {
        slider(R.string.appearance_blur, 100 / Appearance.BLUR_STEP, Prefs.blur / Appearance.BLUR_STEP,
            label = { blurLabel(it * Appearance.BLUR_STEP) }, onDone = ::reshow) {
            Prefs.blur = it * Appearance.BLUR_STEP
            preview.refresh()
        }
        if (!offered) item(null, getString(if (Build.VERSION.SDK_INT >= 31) R.string.appearance_blur_off else R.string.appearance_blur_old))
        // One slider for the dim in use: the blurred one, or the one kept for no blur.
        val blurs = Backdrop.blurs(this)
        slider(R.string.appearance_dim, Appearance.DIM_MAX / Appearance.DIM_STEP, dimNow() / Appearance.DIM_STEP,
            label = { getString(R.string.appearance_dim, it * Appearance.DIM_STEP) }, onDone = ::reshow) {
            if (blurs) Prefs.dimBlurred = it * Appearance.DIM_STEP else Prefs.dimPlain = it * Appearance.DIM_STEP
            preview.refresh()
        }
        item(null, getString(if (blurs) R.string.appearance_dim_blurred else R.string.appearance_dim_plain))
    }
    group(R.string.appearance_cards) {
        val glass = Prefs.finish == Appearance.Finish.GLASS
        segmented(R.string.appearance_finish, finishes.map { getString(it.second) },
            finishes.indexOfFirst { it.first == Prefs.finish }, note = getString(R.string.appearance_finish_desc)) {
            Prefs.finish = finishes[it].first
            // Card opacity and colour turn on or off with it.
            reshow()
        }
        slider(R.string.appearance_opacity,
            (Appearance.OPACITY_MAX - Appearance.OPACITY_MIN) / Appearance.OPACITY_STEP,
            (Prefs.cardOpacity - Appearance.OPACITY_MIN) / Appearance.OPACITY_STEP,
            label = { getString(R.string.appearance_opacity, Appearance.OPACITY_MIN + it * Appearance.OPACITY_STEP) },
            onDone = ::reshow) {
            Prefs.cardOpacity = Appearance.OPACITY_MIN + it * Appearance.OPACITY_STEP
            preview.refresh()
        }.also { if (glass) unavailable(it) }
        // Glass takes the colour of what's behind it, and Stock elsewhere the phone's own (ADR 0035).
        val colourNote = when {
            glass -> R.string.appearance_card_colour_glass
            Prefs.systemCardColour -> R.string.appearance_card_colour_stock
            else -> R.string.appearance_card_colour_desc
        }
        segmented(R.string.appearance_card_colour, cardColours.map { getString(it.second) },
            cardColours.indexOfFirst { it.first == Prefs.cardColour }.takeUnless { Prefs.systemCardColour } ?: -1,
            note = getString(colourNote)) {
            val wasStock = Prefs.stock
            Prefs.cardColour = cardColours[it].first
            // Picked under Stock, it leaves Stock, so the Style tiles change too.
            if (wasStock) reshow() else preview.refresh()
        }.also { if (glass) unavailable(it) }
        accentRow(preview)
    }
    footnote(getString(R.string.appearance_lock_note))
}

/**
 * The Accent colour in one line: the wallpaper's, the fixed ones, then the colour picker,
 * shrunk to fit a narrow screen rather than wrapping.
 */
private fun SetupActivity.accentRow(preview: AppearancePreview) {
    val fixed = accents.filter { it.first != Appearance.Accent.CUSTOM }
    val count = fixed.size + 1
    val gapPx = dp(6)
    val size = minOf(dp(40), (rowRoom() - gapPx * (count - 1)) / count)
    val views = fixed.map { (a, name) ->
        Swatch(this, a.rgb ?: (Ui.wallpaperAccent(this) and 0xFFFFFF), c.high, c.primary).apply {
            contentDescription = getString(name)
        }
    }
    val picker = RainbowSwatch(this, c.primary).apply { contentDescription = getString(R.string.accent_custom) }
    fun mark() {
        views.forEachIndexed { i, v -> v.picked = fixed[i].first == Prefs.accent; v.isSelected = v.picked }
        picker.custom = if (Prefs.accent == Appearance.Accent.CUSTOM) Prefs.accentCustom.rgb else null
        picker.isSelected = picker.custom != null
    }
    fun use(a: Appearance.Accent) {
        Prefs.accent = a
        mark()
        preview.refresh()
        changed()
        // The edge handle's New tint follows the Accent colour unless it has its own.
        applyHandle()
        // Settings' own colours follow it too (ADR 0037). Let the pick show before the screen
        // redraws in them.
        body.postDelayed({ recreate() }, 150)
    }
    views.forEachIndexed { i, v -> v.setOnClickListener { use(fixed[i].first) } }
    picker.setOnClickListener {
        // Light or dark as Settings is, so the picker's labels read on it.
        val theme = if (c.dark) android.R.style.Theme_DeviceDefault_Dialog_Alert
        else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        val builder = android.app.AlertDialog.Builder(this, theme)
        val pick = ColourPicker(builder.context, Prefs.accentCustom)
        builder
            .setTitle(R.string.accent_custom_title)
            .setView(pick)
            .setPositiveButton(R.string.accent_custom_use) { _, _ ->
                Prefs.accentCustom = pick.colour
                use(Appearance.Accent.CUSTOM)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
    mark()
    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    (views + picker).forEachIndexed { i, v ->
        row.addView(v, LinearLayout.LayoutParams(size, size).apply { if (i > 0) marginStart = gapPx })
    }
    item(R.string.appearance_accent, null, content = row).also { labelStyle(it, R.string.appearance_accent) }
}
