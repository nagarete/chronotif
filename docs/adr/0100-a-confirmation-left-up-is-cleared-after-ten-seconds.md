# A Confirmation left up is cleared after ten seconds

Superseding in part [ADR 0080](0080-an-apps-confirmation-of-a-pressed-button-stays-hidden.md), under which a Confirmation still there 10 seconds after the press showed again as New.

A tester still had a Gmail "Marked as read" card in New, 12 minutes old. Gmail normally removes that card itself after a few seconds, and here it didn't.

Why it stayed isn't proven: it couldn't be reproduced, and Gmail can't be signed in on the emulator. The likely cause is in the open-source app Gmail grew out of. AOSP's UnifiedEmail takes its Undo card away with an inexact alarm that doesn't wake the phone, so a phone locked right after the swipe keeps the card until something else wakes it. Whether today's Gmail still does this is unknown, so the rule doesn't depend on it.

- **A Confirmation still there 10 seconds after the press is cancelled in Android.** It stays hidden throughout, leaves the system shade too, and can't come back when Chronotif restarts. The app sees it as a swipe in the system shade. Its Undo goes with it.
- **What counts as a Confirmation.** It must be a repost under the key of the notification whose button Chronotif pressed, list no messages, and share no button with that notification. Gmail puts Archive or Delete, Mark as read and Reply on a mail, and only Undo on a Confirmation, so a Gmail mail with its usual buttons isn't taken for one. The buttons are compared with the ones on the pressed notification itself, so this needs no wording in any language. It isn't proof: see Consequences for what else can pass.
- **A group's summary doesn't take a new mail along.** Android cancels a whole group with its summary. When the Confirmation is on a summary and another notification is in its group by then, the summary stays in Android, hidden behind that notification. It goes when the last card of the group is cleared; if the app takes that card away itself, the Confirmation shows.
- **Another mail, or a missed call, in its place shows at once.** A repost with the same buttons and other words is a new mail, so it no longer waits out the 10 seconds. When the pressed notification was a chat, a repost that isn't one, such as a missed call, is news too, whatever its buttons.
- **The 10 seconds count while the phone sleeps.** Chronotif's timer doesn't, so a repost also checks how long ago the press was: one that comes an hour later on a sleeping phone is no Confirmation.
- **Anything else shows again after 10 seconds**, as before: the same notification left up, or a Confirmation Android won't cancel.

## Considered Options

- **Keep it hidden until the app removes it**: it would stay in the system shade, and come back as New whenever Chronotif restarted.
- **Show it in Earlier**: Gmail's Undo stays within reach, but the leftover card still has to be cleared by hand.
- **Cancel it as soon as it's posted**: takes Gmail's Undo out of the system shade before it can be used.

## Consequences

- A Confirmation posted more than 10 seconds after the press, or under a new notification id, still shows. If one is reported again, that's the next thing to look at.
- Anything else an app posts in place of a notification that wasn't a chat, under the same key within 10 seconds of the press, without messages and without a button the first notification had, is hidden and then cleared unseen. An app that reuses the id for "Sync failed", with no buttons, loses that notice. This is accepted, since nothing in the notification tells it from a Confirmation.
- If Chronotif's process ends within the 10 seconds, it forgets the press and the Confirmation shows.
