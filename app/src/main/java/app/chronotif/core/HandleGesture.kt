// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import kotlin.math.abs

/**
 * A way to touch the edge handle that the user can give a [HandleAction] (ADR 0022). [key] is what's
 * saved and what Usage data sends, so it never changes. Holding and then dragging moves the handle
 * and isn't one of these. [default] is a new install's (ADR 0024, ADR 0107); [before] is what an install from
 * before 0.3.3 keeps.
 */
enum class HandleGesture(val key: String, val default: HandleAction, val before: HandleAction) {
    TAP("tap", HandleAction.SEARCH, HandleAction.PANEL),
    DOUBLE_TAP("double_tap", HandleAction.NONE, HandleAction.NONE),
    HOLD("hold", HandleAction.NONE, HandleAction.SEARCH),
    SWIPE_DOWN("swipe_down", HandleAction.PANEL, HandleAction.PANEL),
    SWIPE_UP("swipe_up", HandleAction.NONE, HandleAction.NONE),
    SWIPE_INWARD("swipe_inward", HandleAction.SEARCH, HandleAction.PANEL);

    companion object {
        /**
         * The swipe a finger made, once it has moved [trigger] from where it went down: its longer
         * direction decides. Outward has no room past the screen edge, so it's no gesture (null).
         */
        fun swipe(dx: Float, dy: Float, right: Boolean, trigger: Float): HandleGesture? {
            if (abs(dx) < trigger && abs(dy) < trigger) return null
            if (abs(dy) >= abs(dx)) return if (dy > 0) SWIPE_DOWN else SWIPE_UP
            val inward = if (right) -dx else dx
            return if (inward > 0) SWIPE_INWARD else null
        }
    }
}

/**
 * What a [HandleGesture] does: the Panel, Search, Sleep, Home, Play/pause, one of a Lock-screen
 * shortcut's actions, a Custom action, one of the System actions, or nothing. [key] is what's saved and what Usage
 * data sends, so it never changes; the shortcut actions share their [LockShortcut] keys. [system]
 * marks the System actions: only the accessibility service can do them, so they run while the
 * status-bar swipe's service is on, and the gesture picker shows them in a group of their own
 * (ADR 0050, ADR 0051, ADR 0073, ADR 0077). The order here is the picker's.
 */
enum class HandleAction(val key: String, val system: Boolean = false) {
    NONE("none"),
    PANEL("panel"),
    SEARCH("search"),
    SLEEP("sleep"),
    HOME("home"),
    PLAY_PAUSE("play_pause"),
    FLASHLIGHT("flashlight"),
    /** The camera in photo mode; its key predates the video one, so it stays "camera". */
    CAMERA("camera"),
    CAMERA_VIDEO("camera_video"),
    QR_SCANNER("qr"),
    DO_NOT_DISTURB("dnd"),
    /** An app the user picked; which one is saved beside it, never sent. */
    APP("app"),
    /** A Custom action (ADR 0060); which one is saved beside it, never sent. */
    ACTION("action"),
    RECENTS("recents", system = true),
    BACK("back", system = true),
    SCREENSHOT("screenshot", system = true),
    QUICK_SETTINGS("quick_settings", system = true),
    /** Locks as the power button does; unlike [SLEEP], it has no other way when the service is off (ADR 0073). */
    LOCK_SCREEN("lock_screen", system = true),
    POWER_MENU("power_menu", system = true),
    SPLIT_SCREEN("split_screen", system = true),
    /** The Edit actions act on the text field being typed in, through the service (ADR 0077). */
    CUT("cut", system = true),
    COPY("copy", system = true),
    PASTE("paste", system = true),
    SELECT_ALL("select_all", system = true);

    /** Cut, Copy, Paste or Select all: needs Android 13 as well as the service (ADR 0077). */
    val edit: Boolean get() = this == CUT || this == COPY || this == PASTE || this == SELECT_ALL

    /** The Lock-screen shortcut that does the same, or null for the handle's own actions. */
    val shortcut: LockShortcut? get() = LockShortcut.entries.firstOrNull { it.key == key && it != LockShortcut.NONE }

    companion object {
        fun of(key: String?, default: HandleAction): HandleAction = entries.firstOrNull { it.key == key } ?: default
    }
}
