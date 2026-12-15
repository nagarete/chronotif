// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

/**
 * What swiping a card left or right does, one per direction, while Swipe actions is on (ADR 0069).
 * Off, a swipe either way is [CLEAR].
 */
enum class SwipeAction(val key: String) {
    CLEAR("clear"),
    SNOOZE("snooze"),
    /** Presses the app's button tagged Mark as read. */
    MARK_READ("mark_read"),
    /** Presses the app's button tagged Archive. */
    ARCHIVE("archive"),
    /** The card springs back. */
    NONE("none"),
    ;

    companion object {
        fun of(key: String?, default: SwipeAction = CLEAR) = entries.firstOrNull { it.key == key } ?: default

        /**
         * What a swipe set to [action] does to one card: the action itself when the card allows
         * it, else Clear (ADR 0069). Mark as read and Archive need the app's button; Snooze needs a
         * notification Android can snooze. A card that can't be cleared either does nothing.
         */
        fun outcome(action: SwipeAction, card: Can): SwipeAction {
            val done = when (action) {
                CLEAR -> card.clear
                SNOOZE -> card.snooze
                MARK_READ -> card.markRead
                ARCHIVE -> card.archive
                NONE -> true
            }
            return when {
                done -> action
                card.clear -> CLEAR
                else -> NONE
            }
        }

        /**
         * What a swipe set to [action] shows on a stack of [cards]: the action when any card in it
         * takes it, the others falling back to Clear one by one, else what the first card does.
         */
        fun outcome(action: SwipeAction, cards: List<Can>): SwipeAction {
            val each = cards.map { outcome(action, it) }
            return if (action in each) action else each.firstOrNull { it != NONE } ?: NONE
        }
    }

    /** What one card allows a swipe to do. */
    data class Can(val clear: Boolean, val snooze: Boolean, val markRead: Boolean, val archive: Boolean)
}
