# An app's confirmation of a pressed button stays hidden

Superseded in part by [ADR 0100](0100-a-confirmation-left-up-is-cleared-after-ten-seconds.md): a confirmation still there after 10 seconds is cleared in Android instead of showing as New, and another mail in its place shows at once.

A tester swiping Gmail cards with Mark as read and Archive (ADR 0069, ADR 0072) saw a card titled "Marked as read" (or "Archived") appear in New after every swipe and disappear 3 to 4 seconds later. Gmail answers these buttons by posting the same notification again as a short confirmation with Undo, then removing it. The text changed, so Chronotif took the repost for a fresh arrival: it showed in New, counted on the edge handle, and could wake the lock-screen view.

- **Only after Chronotif pressed the button, on that notification.** When Chronotif presses an app's Mark as read, Archive or Delete button, from a swipe, the card's own button or the Preview's, and the app posts that same notification again within 10 seconds, the repost is hidden everywhere: the Panel, the lock-screen view, the New count, the edge handle's count and Search's recent apps. It goes when the app removes it. The 10 seconds hold even when the app cancels the notification first and posts the confirmation after. One still there 10 seconds after the press shows again, as New, and counts as the app notifying. A repost carrying a new incoming message, such as a reply in a chat whose app left it up after Mark as read, is a real arrival and shows at once. A second press starts the 10 seconds again.
- **Delete counts too.** Gmail answers Delete with "Deleted" and Undo the same way. Swipes never press Delete, but the card's button does. A button counts when Android tags it as one of the three, or, for Gmail, when its title is Gmail's own for it (ADR 0072). Gmail's titles are read when a swipe needs them, and also when a Gmail card is opened or held up in the Preview. The phone's languages usually load in well under a second (ADR 0072), so they are in by the time a button is tapped. A tap on Delete before they are in goes unrecognised, and Gmail's "Deleted" card then shows as it did before.
- **No Undo.** Hiding the confirmation hides Gmail's Undo with it. A swipe in Chronotif has no undo either.

How Gmail posts it was worked out from how Gmail behaves and checked with a look-alike app on the emulator, since Gmail can't be signed in there: if Gmail ever posts the confirmation under a new notification id, it will show again, and this rule needs widening.

## Considered Options

- **A filter for confirmation cards in general**, by title ("Marked as read", "Archived", "Deleted") whatever was pressed. It would depend on Gmail's wording in every language, and could hide a real mail with such a subject.
- **Keeping the confirmation but not as New**: it keeps Undo, but a card still flashes up in the list after every swipe, which is what the tester asked to stop.
- **Swipes only**: the card's own Archive or Delete button produces the same card.

## Consequences

- A notification the app posts again with real new content within 10 seconds of such a press shows only once the 10 seconds are up.
- The repost doesn't move the app up in Search's recently notified apps.
