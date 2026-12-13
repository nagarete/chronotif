// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import app.chronotif.core.LockClock
import app.chronotif.core.LockShortcut

/**
 * How a Lock setup makes the lock-screen view look (ADR 0063), read either from the settings
 * (the setup in use) or from a saved setup, with the same defaults, so the view, the switcher and
 * the preview in Settings draw any setup alike.
 */
data class LockLook(
    val id: Int,
    val showTime: Boolean,
    val showDate: Boolean,
    val position: Int,
    val size: Int,
    val style: LockClock.Style,
    val colour: Int,
    val align: LockClock.Align,
    val picture: Boolean,
    val left: LockShortcut,
    val leftApp: String?,
    /** The Custom action a corner set to one runs, by its id (ADR 0060). */
    val leftAction: String?,
    val right: LockShortcut,
    val rightApp: String?,
    val rightAction: String?,
) {
    companion object {
        /** The setup in use. */
        fun inUse() = LockLook(
            id = Prefs.lockSetup,
            showTime = Prefs.lockShowTime,
            showDate = Prefs.lockShowDate,
            position = Prefs.lockClockPosition,
            size = Prefs.lockClockSize,
            style = Prefs.lockClockStyle,
            colour = Prefs.lockClockColour,
            align = Prefs.lockClockAlign,
            picture = Prefs.lockPicture,
            left = Prefs.lockShortcutLeft,
            leftApp = Prefs.lockShortcutLeftApp,
            leftAction = Prefs.lockShortcutLeftAction,
            right = Prefs.lockShortcutRight,
            rightApp = Prefs.lockShortcutRightApp,
            rightAction = Prefs.lockShortcutRightAction,
        )

        /** A saved setup; the one in use is read from the settings instead. */
        fun of(s: LockSetups.Setup): LockLook = if (s.id == Prefs.lockSetup) inUse() else LockLook(
            id = s.id,
            showTime = s.bool("lock_show_time", true),
            showDate = s.bool("lock_show_date", true),
            position = s.int("lock_clock_position", LockClock.POSITION_DEFAULT).coerceIn(0, LockClock.POSITION_MAX),
            size = s.int("lock_clock_size", LockClock.SIZE_DEFAULT).coerceIn(LockClock.SIZE_MIN, LockClock.SIZE_MAX),
            style = LockClock.Style.of(s.string("lock_clock_style")),
            colour = s.int("lock_clock_colour", LockClock.COLOUR_DEFAULT),
            align = LockClock.Align.of(s.string("lock_clock_align")),
            picture = s.bool("lock_picture", false),
            left = LockShortcut.of(s.string("lock_shortcut_left"), LockShortcut.DEFAULT_LEFT),
            leftApp = s.string("lock_shortcut_left_app"),
            leftAction = s.string("lock_shortcut_left_action"),
            right = LockShortcut.of(s.string("lock_shortcut_right"), LockShortcut.DEFAULT_RIGHT),
            rightApp = s.string("lock_shortcut_right_app"),
            rightAction = s.string("lock_shortcut_right_action"),
        )
    }
}
