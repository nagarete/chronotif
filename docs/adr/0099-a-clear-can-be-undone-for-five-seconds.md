# A clear can be undone for five seconds

Superseding in part [ADR 0069](0069-swipe-actions-give-each-direction-its-own-action.md), which left out an undo because Android can't bring back a cleared notification.

A tester asked for a way to bring back a card cleared by mistake. ADR 0069 turned an undo down for two reasons: nothing could undo a clear once Android had cancelled the notification, so only Snooze could have been undone, and an undo for one swipe action of five would mislead. The first no longer holds, because the cancelling can wait. Since the wait is only for clears, Undo now covers the action everyone has, and the row says "Cleared", so it promises nothing about the others.

- **Hide now, cancel later.** A clear hides its cards and their counts at once, and asks Android to cancel the notifications 5 seconds later. Undo only has to show them again. Until then the system shade still lists them. Someone who asked Android for more time to act (*Accessibility → Time to take action*) gets that long.
- **The Undo row sits where the card was**, "Cleared · Undo", a thin row in the list. All of it is the button, so a near miss doesn't close the Panel or ask to unlock. New arrivals go above it, and the cards around it keep their places.
- **One row per clear.** A stack's × and a section's Clear leave one row for everything they took, "8 cleared · Undo".
- **Only the last clear.** The next clear finishes the one before it, so Undo always means the thing just done.
- **The Panel and the lock-screen view alike.** Closing the Panel, unlocking or the screen turning off finishes the clear at once, so nothing waits in the background.
- **An undone card returns to its place** in the Held order (ADR 0068), New if it was New.
- **News is never cleared.** A new message, or new words on a card without messages, shows at once during the wait and isn't cancelled. In a chat only the new messages show: the cleared ones stay away unless undone.
- **A clear is never lost.** The notifications waiting are kept across restarts by key and post time. If Chronotif's process ends or its listener disconnects during the wait, the clear is finished when the listener connects again. A notification posted again since then stays, as it may say something new.
- **Clears only.** Mark as read and Archive are the app's own actions, which Chronotif can't reverse. Snooze brings the card back by itself. A paused Media player's swipe goes through its app. The Tutorial's samples have no Undo.
- **No setting.** The row goes by itself.

## Considered Options

- **A pill at the bottom of the screen**: always in the same place, near the thumb, and the list moves once. The row where the card was won because it shows what was cleared by where it was.
- **In the Panel's header**: covers nothing, but it's out of sight once the list scrolls, and gone with the header turned off.
- **10 seconds, or until the Panel closes**: the system shade would stay behind for longer.
- **Undo everything cleared since the row appeared**: rescues an earlier mistake, but brings back the cards that were meant to go.
- **Cancel at once and draw a copy on Undo**: the copy would have no working tap or buttons, and the system shade wouldn't have it.
