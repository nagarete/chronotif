# A summary left after a pressed button stays hidden

A tester swiped cards with Mark as read and saw one more card from the same app appear for a second or two, there to be cleared again.

Many apps post a group summary beside their notifications. Chronotif hides it while the group has other notifications. When an app answers Mark as read by taking its last notification away, the summary is all that's left, so it showed as a card until the app removed that too. Clearing a card already takes the emptied summary along, but only when Chronotif did the cancelling. The app's Confirmation (ADR 0080) can uncover the summary the same way, when it's posted outside the group.

- **Hidden at once.** When a notification leaves its group within 10 seconds of Chronotif pressing its Mark as read, Archive or Delete button, and only the summary is left, the summary is hidden everywhere, the counts included.
- **Cleared after 10 seconds**, counted from the press, if the app hasn't removed it by then, as with a Confirmation left up (ADR 0100).
- **Anything new shows.** A summary posted again with other words shows at once and isn't cleared. One with a new notification in its group stays in Android, since cancelling it would take that one along.
- **Not for an Excluded app or channel**, nor a summary that can't be cleared, as when clearing.
- **Without a press, nothing changes**: a summary an app leaves up on its own is the app's to remove.

## Considered Options

- **Cancel the summary at once**, as after a clear: the app is still busy with the press, and one that updates its summary next would post it again as a new card.
- **Only hide it**: an app that never removes it would show the card after 10 seconds, still to be cleared by hand.

## Consequences

- This was reproduced with a demo app. Which app the tester saw it in isn't known.
- An app that takes longer than 10 seconds to remove its notification still shows the summary.
