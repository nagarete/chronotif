# Every swipe action can be undone

Superseding in part [ADR 0099](0099-a-clear-can-be-undone-for-five-seconds.md), which gave Undo to clears only, and [ADR 0069](0069-swipe-actions-give-each-direction-its-own-action.md), which gave Mark as read, Archive and Snooze none.

A tester who asked for Undo meant it for any card swiped away by accident, and found it missing when the swipe was set to something else than Clear. ADR 0069 left it out because Chronotif can't reverse an app's own Mark as read or Archive. It can wait before pressing the button, though, as a clear already waits before Android cancels anything.

- **Hide now, act later.** A swipe set to Mark as read, Archive or Snooze hides its card at once and does the action 5 seconds later. Undo brings the card back, and nothing was done. Until then the app still counts the chat as unread.
- **The same Undo row, naming what was done**: "Marked as read · Undo", "Archived · Undo", "Snoozed · Undo", or "3 marked as read" for a stack. A stack whose cards didn't all get the same action says "3 swiped away". One Undo brings back all of it.
- **It ends as a clear's does**: after 5 seconds, or at once with the next swipe or clear, when the Panel closes, or when the lock-screen view goes.
- **Anything new brings the whole card back, and the action isn't done.** Pressing Mark as read after a new message came in would mark that one as read unseen. After a clear, only the new messages show; here nothing was done to the older ones, so they show too.
- **A snooze lasts from the swipe**, not from the end of the wait.
- **No wait where it would get in the way.** A button that opens its app is pressed at once, since the app would otherwise come up seconds later. So is one that needs an unlock on the lock-screen view. Android 11 can't say whether a button opens something, so there Mark as read and Archive are pressed at once.
- **Swipes only.** The buttons on an open card and in the Preview act at once: nobody presses them by accident on the way past.
- **If Chronotif stops during the wait, the action isn't done** and the card is back. A clear is finished later instead, because its card is known to be unwanted. An app's button may have changed by then.

## Considered Options

- **Press at once and press the app's own Undo to go back**: only Gmail offers one, and only for a few seconds.
- **Press at once and show the card again on Undo**: the card would be back, but the chat would stay read and the mail archived.
- **Undo for Snooze only**: the easy one, but the accident is the same whatever the swipe was set to.

## Consequences

- Other devices see a chat as read up to 5 seconds later than before.
