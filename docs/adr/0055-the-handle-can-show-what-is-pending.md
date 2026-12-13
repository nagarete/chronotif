# The handle can show what is pending

Superseding in part [ADR 0045](0045-the-handles-count-is-its-own-switch.md), which left an Earlier count on the handle unbuilt because it never reaches zero by checking.

The edge handle signalled only New. Once the Panel had been opened and everything had gone to Earlier, the handle looked as if nothing was there, though notifications were still waiting. A user asked for the handle to keep saying so until they are cleared. That signal reaches zero by clearing rather than by checking, so it has a use of its own. The handle can now show what is **Pending**: every notification in Priority, New or Earlier, Quiet apps' included, one per notification, so a Conversation stack counts once. Pinned cards don't count, since a pin keeps a card on purpose and would keep the signal on. Running work, Media players and calls don't either, since the user can't clear them.

Show count becomes **Count**: Off, New or All. All shows the Pending count while nothing is New, the New count while anything is, and goes back to the Pending count after a check. The two numbers are told apart by colour: New lights the handle in the New colour, and Pending leaves it in its usual colour unless a **Pending colour** is picked on the Colour Tab (Don't change unless picked). The Pending colour applies while anything is Pending and the New colour doesn't, so it works without a count and on the thin line, which has no count. With the New colour on Don't change, nothing tells the two counts apart, and the Count row says so while All is picked.

An install that had Show count on gets New, off gets Off, so nothing looks different. Usage data's `set_handle_count` becomes 0 (Off), 1 (New) or 2 (All), and `set_handle_pending_colour` is new.

The Pending count is worked out in the same pass as the New count, on the same change, and only while Count is All or a Pending colour is picked. The handle still runs no timer. The tile's count and the lock-screen view stay on New.

## Considered Options

- **A dot (•) while anything is Pending**: it says what the Pending colour says, the Button already draws a dot, and the thin line has no room for one.
- **Alternate the two numbers every few seconds**: a timer on a window that is always on screen, and no way to tell at a glance which number is showing.
- **Count Pinned cards**: a card pinned forever would keep the signal on forever.
- **A second, smaller number for Pending**: too small to read on the half circle and the Button.
