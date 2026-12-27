# Swipe actions give each direction its own action

Superseded in part by [ADR 0105](0105-every-swipe-action-can-be-undone.md): Mark as read, Archive and Snooze can be undone for 5 seconds too.

Superseded in part by [ADR 0072](0072-swipe-actions-find-gmails-buttons-by-its-own-titles.md): an app that leaves its buttons untagged, such as Gmail, has them found by its own titles for them.

Superseded in part by [ADR 0094](0094-a-swipes-snooze-length-can-be-custom.md): the Snooze length can also be a Custom length.

Superseded in part by [ADR 0099](0099-a-clear-can-be-undone-for-five-seconds.md): a clear, by a swipe or any other way, can be undone for 5 seconds.

A user asked for swipes that do more than clear, as in Gmail's inbox: one action for swiping left, another for right, with a default snooze length and a fallback when an action isn't possible.

*Settings → Panel → General → Swipe actions*, off by default, sits under *Swipe to clear*. Off, a swipe either way clears the card, exactly as before. On, *Swipe left*, *Swipe right* and *Snooze length* appear under it. Each direction is one **Swipe action**: Clear (the default both ways), Snooze, Mark as read, Archive or None. Left and right are the way the finger moves on screen, in every language. While Swipe to clear is off, Swipe actions is greyed out, since a swipe then does nothing. The lock-screen view follows the same settings.

- **Mark as read and Archive** press the app's own button, found by the tag Android gives such buttons (`SEMANTIC_ACTION_MARK_AS_READ`, `SEMANTIC_ACTION_ARCHIVE`), so it works in any language and needs no guessing from button labels. A card whose app offers no such button is cleared instead. A button Android marks as needing an unlocked phone asks to unlock first on the lock-screen view, as the card's buttons do.
- **Snooze** snoozes for the Snooze length, one of the Preview's own choices (15 minutes, 1 hour, 3 hours, Tomorrow morning), 1 hour unless changed. A swipe can't stop to ask. A card Snooze doesn't apply to, such as a paused Media player, is cleared.
- **None** lets the card spring back.

While the card is dragged, it slides over a band naming what letting go will do, with an icon: "Mark as read", "Snooze 1 h", "Clear". It names the fallback when there is one, so a card with no Mark as read button says "Clear" before the finger lifts.

On a collapsed App stack the action applies to each card in it, each falling back to Clear on its own. On a Conversation stack, and on a single message card, it applies to the conversation, since apps mark, archive and snooze whole chats; a message card's Clear still hides only that message (ADR 0019). There is no undo: Android can't bring back a cleared notification, and Mark as read and Archive are the app's own actions, which Chronotif can't reverse.

## Considered Options

- **Two pickers replacing Swipe to clear, Clear by default**: the same default behaviour, but the user wanted a plain swipe kept as a switch, with the options out of sight until wanted.
- **Pin, Reply and App level as swipe actions**: each needs a choice or typing, which a swipe can't give; they stay in the Preview.
- **Spring back when Mark as read or Archive isn't offered**: the swipe would seem broken on half the cards. Clear is what a swipe always did, and the band says so beforehand.
- **Find Mark as read by its label**: breaks in other languages and on apps that word it differently.
- **An undo bar**: only Snooze could be undone, and an undo for one action of five would mislead.
