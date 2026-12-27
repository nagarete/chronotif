# Resting cards can be put away

Superseding in part [ADR 0011](0011-the-lock-screen-view-rests-as-a-pile.md), where a pull down anywhere on the resting lock-screen view opened Search.

Since [ADR 0091](0091-new-cards-rest-whole-under-the-lock-clock.md) New fills the room under the clock. Someone who wants to look at their wallpaper, or hand the phone to someone else, had no way to move the cards aside short of clearing them. Now dragging a resting card down puts them all away, leaving the clock, the wallpaper and a line with their number.

- **Down from a card puts the cards away, down from anywhere else opens Search.** The finger is on the thing it moves, so the two don't need telling apart by speed or distance.
- **They follow the finger**, down and back up. A short drag springs back.
- **Swiping up from anywhere, or tapping the line, brings them back.** Unfolding the list takes a second swipe, so one long swipe doesn't run past the resting cards.
- **The line counts notifications**, not cards, because no cards are there to count. It stands above *Tap to unlock*, where "N earlier" stands with nothing New.
- **The clock, calls and Media players stay.** A call or a player is in use, and moving the clock with the cards would make a small gesture shift the whole screen.
- **A new notification brings them back, and so does the next wake.** The lock-screen view is there to show what's new, so nothing new ever waits behind the line. A repost that brings nothing new doesn't.
- **It isn't a check.** What was New stays New. Unlocking checks it, as it checks the cards folded in the Pile.

## Considered Options

- **Stay away until brought back, across wakes**: quieter for someone who always wants the bare clock, but one drag would keep hiding what arrives. *Show on lock screen* already turns the view off for them.
- **A button to put them away**: findable, but always on screen for something used now and then.
- **Search only from a pull that starts at the clock**: the empty room above the cards would then do nothing.

## Consequences

- With cards up to the clock, the pull for Search has to start on the clock or beside it.
- TalkBack can't drag a card, so *Put notifications away* is an action on the view.
