// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.content.Context
import app.chronotif.FingerprintSensor
import app.chronotif.Prefs
import app.chronotif.R
import app.chronotif.core.Appearance

// Each pick's options, as its page offers them and as Settings' search and home list read its value back.

internal val shapes = listOf(
    R.string.shape_half to Prefs.SHAPE_HALF_SMALL,
    R.string.shape_half_large to Prefs.SHAPE_HALF_LARGE,
    R.string.shape_tab to Prefs.SHAPE_TAB,
    R.string.shape_circle to Prefs.SHAPE_CIRCLE,
    R.string.shape_line to Prefs.SHAPE_LINE,
    R.string.shape_button to Prefs.SHAPE_BUTTON,
)

internal val engines = listOf(R.string.search_engine_google, R.string.search_engine_duckduckgo,
    R.string.search_engine_bing, R.string.search_engine_brave)

internal val themes = listOf(
    Prefs.THEME_SYSTEM to R.string.theme_system,
    Prefs.THEME_LIGHT to R.string.theme_light,
    Prefs.THEME_DARK to R.string.theme_dark,
)
internal val looks = listOf(
    Prefs.LOOK_FROSTED to R.string.fill_frosted,
    Prefs.LOOK_SOLID to R.string.fill_solid,
    Prefs.LOOK_COUNT to R.string.style_count_short,
)
internal val usualColours = listOf(
    Prefs.COLOUR_GREY to R.string.colour_grey,
    Prefs.COLOUR_WHITE to R.string.colour_white,
    Prefs.COLOUR_BLACK to R.string.colour_black,
)
internal val newColours = listOf(
    Prefs.NEW_ACCENT to R.string.colour_accent,
    Prefs.NEW_BLUE to R.string.colour_blue,
    Prefs.NEW_GREEN to R.string.colour_green,
    Prefs.NEW_ORANGE to R.string.colour_orange,
    Prefs.NEW_RED to R.string.colour_red,
    Prefs.NEW_PURPLE to R.string.colour_purple,
    Prefs.NEW_UNCHANGED to R.string.colour_unchanged,
)
internal val styles = listOf(
    Appearance.Style.CLASSIC to R.string.style_classic,
    Appearance.Style.STOCK to R.string.style_stock,
    Appearance.Style.GLASS to R.string.style_glass,
    Appearance.Style.FROSTED to R.string.style_frosted,
    Appearance.Style.SOLID to R.string.style_solid,
    Appearance.Style.CLEAR to R.string.style_clear,
    Appearance.Style.SOFT to R.string.style_soft,
    Appearance.Style.DEEP to R.string.style_deep,
    Appearance.Style.SMOKED to R.string.style_smoked,
    Appearance.Style.BRIGHT to R.string.style_bright,
)
internal val finishes = listOf(
    Appearance.Finish.FLAT to R.string.finish_flat,
    Appearance.Finish.GLASS to R.string.finish_glass,
)
internal val cardColours = listOf(
    Appearance.CardColour.NEUTRAL to R.string.card_colour_neutral,
    Appearance.CardColour.TINTED to R.string.card_colour_tinted,
    Appearance.CardColour.PURE to R.string.card_colour_pure,
)
internal val accents = listOf(
    Appearance.Accent.WALLPAPER to R.string.accent_wallpaper,
    Appearance.Accent.BLUE to R.string.colour_blue,
    Appearance.Accent.GREEN to R.string.colour_green,
    Appearance.Accent.ORANGE to R.string.colour_orange,
    Appearance.Accent.RED to R.string.colour_red,
    Appearance.Accent.PURPLE to R.string.colour_purple,
    Appearance.Accent.CUSTOM to R.string.accent_custom,
)
internal val lockModes = listOf(R.string.lock_off, R.string.lock_new, R.string.lock_any)
internal val dateAligns = listOf(R.string.header_align_top, R.string.header_align_center, R.string.header_align_bottom)

/** The name of the option picked from [options], or null when none of them is. */
internal fun <T> Context.picked(options: List<Pair<T, Int>>, value: T) =
    options.firstOrNull { it.first == value }?.let { getString(it.second) }

internal fun themeIndex() = themes.indexOfFirst { it.first == Prefs.settingsTheme }.coerceAtLeast(0)

internal fun Context.styleName() = getString(styles.firstOrNull { it.first == Prefs.style }?.second ?: R.string.style_custom)

internal fun Context.blurLabel(blur: Int) =
    if (blur == 0) getString(R.string.appearance_blur_none) else getString(R.string.appearance_blur, blur)

/** The dim in use now: kept for a blurred Backdrop, or for one without. */
internal fun Context.dimNow() = if (Backdrop.blurs(this)) Prefs.dimBlurred else Prefs.dimPlain

internal fun Context.clockSizeLabel(size: Int) = getString(R.string.header_clock_size, size)

internal fun Context.opacityLabel(percent: Int) = getString(R.string.handle_opacity, percent)

internal fun Context.lockClockPositionLabel(position: Int) =
    if (position == 0) getString(R.string.lock_clock_position_top) else getString(R.string.lock_clock_position, position)

/** What Fit to your fingerprint sensor says: whether it's fitted, or whether the phone says it has one. */
internal fun Context.fingerprintDesc() = getString(when {
    Prefs.fingerprintTop > 0f -> R.string.fingerprint_fit_desc_fitted
    FingerprintSensor.present(this) -> R.string.fingerprint_fit_desc
    else -> R.string.fingerprint_fit_desc_unknown
})

internal fun Context.size(bytes: Long): String = android.text.format.Formatter.formatShortFileSize(this, bytes)

internal fun Context.definitionsDesc() = getString(R.string.search_definitions_desc,
    size(app.chronotif.Dictionary.DOWNLOAD_BYTES), size(app.chronotif.Dictionary.INSTALLED_BYTES))
