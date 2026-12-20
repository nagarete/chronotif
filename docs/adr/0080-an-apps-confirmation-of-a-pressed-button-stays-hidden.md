# An app's confirmation of a pressed button stays hidden

A tester swiping Gmail cards with Mark as read and Archive (ADR 0069, ADR 0072) saw a card titled "Marked as read" (or "Archived") appear in New after every swipe and disappear 3 to 4 seconds later. Gmail answers these buttons by posting the same notification again as a short confirmation with Undo, then removing it. The text changed, so Chronotif took the repost for a fresh arrival: it showed in New, counted on the edge handle, and could wake the lock-screen view.

- **Only after Chronotif pressed the button, on that notification.** When Chronotif presses an app's Mark as read, Archive or Delete button, from a swipe, the card's own button or the Preview's, and the app posts that same notification again within 10 seconds, the repost is hidden everywhere: the Panel, the lock-screen view, the New count, the edge handle's count and Search's recent apps. It goes when the app removes it. One still there 10 seconds after the press shows again, as New.
- **Delete counts too.** Gmail answers Delete with "Deleted" and Undo the same way. Swipes never press Delete, but the card's button does. A button counts when Android tags it as one of the three, or, for Gmail, when its title is Gmail's own for it (ADR 0072). Gmail's titles are read when a swipe needs them, and also when a Gmail card is opened or held up in the Preview, so its buttons are known before they are pressed.
- **No Undo.** Hiding the confirmation hides Gmail's Undo with it. A swipe in Chronotif has no undo either.

How Gmail posts it was worked out from how Gmail behaves and checked with a look-alike app on the emulator, since Gmail can't be signed in there: if Gmail ever posts the confirmation under a new notification id, it will show again, and this rule needs widening.

## Considered Options

- **A filter for confirmation cards in general**, by title ("Marked as read", "Archived", "Deleted") whatever was pressed. It would depend on Gmail's wording in every language, and could hide a real mail with such a subject.
- **Keeping the confirmation but not as New**: it keeps Undo, but a card still flashes up in the list after every swipe, which is what the tester asked to stop.
- **Swipes only**: the card's own Archive or Delete button produces the same card.

## Consequences

- A notification the app posts again with real new content within 10 seconds of such a press shows only once the 10 seconds are up.
- The repost doesn't move the app up in Search's recently notified apps.
