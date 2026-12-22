# New cards rest whole under the lock clock

Supersedes in part [ADR 0011](0011-the-lock-screen-view-rests-as-a-pile.md), where only New's first card rested whole, and [ADR 0018](0018-tapping-the-piles-card-opens-that-card.md), where only that card opened in place.

The lock-screen view was made to show the time first, so all of New waited at the bottom as a Pile: one whole card, slivers and a count. With thirteen New cards that left most of the screen as empty wallpaper, over one card and "12 more". The clock doesn't need that room, only its own. So Priority, then New, now rest as whole cards, newest first, in the room between the clock and the Pile's place above *Tap to unlock*. What doesn't fit folds under the last whole card as the Pile, with its slivers and "N more". The time still comes first, because the resting cards never cover the clock.

Earlier never shows at rest. With nothing in Priority or New, the view still rests as the clock and the "N earlier" line.

- **The clock keeps its place.** Cards fill the room under the clock where Clock position and Clock size put it, 24 dp clear of it, so a lower or larger clock leaves room for fewer cards. One card always rests whole, and only for that one does a lowered clock rise, as before.
- **Cards sit at the bottom.** One or two New cards rest in reach of the thumb with the wallpaper above them.
- **Every whole card acts as the Pile's card did** (ADR 0018). A tap opens it in place, and a swipe and a hold work. The cards under an opened one fold to make room, and the opened one stays whole. If it is too tall even so, it pushes the clock up, as before. Back closes every card opened at rest.
- **Priority and New are told apart.** When both rest whole, New's header shows between them. The first header stays folded, as it always was.
- **Calls and players stay right above the resting cards** (ADR 0043). New comes before a large artwork: the artwork takes the room the cards leave, and with too little left the player shows as usual (ADR 0012).
- **The Tutorial's stand-in rests at most two cards whole**, so its three samples always leave a count to tap.
- **The room is worked out once per layout pass**, from the heights of rows that are already laid out (ADR 0020), never while scrolling. Partway through an unfold, the split waits until the list is at rest or fully open. When it changes under an open list, the scroll moves with it, so nothing on screen jumps.

Unlocking still checks all of New, the folded cards included.

## Considered Options

- **Keep one whole card**: the emptiest screen, but reading a second notification takes a tap or a scroll while the room for it sits unused.
- **Fill the room with Earlier too**: Earlier is what has been checked already, and showing it would make every wake look busy.
- **Start the cards right under the clock**: a single card would sit out of the thumb's reach, and move each time the clock does.
- **Keep the large artwork and give New what's left**: the artwork would hide New cards behind a count, and New is what Chronotif is for.
