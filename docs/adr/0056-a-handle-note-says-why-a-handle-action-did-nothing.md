# A Handle note says why a Handle action did nothing

A contributor tried every Handle action on 0.3.5-nightly.608. Three did nothing he could see: the QR scanner, Split screen in Chrome, and Play/pause with nothing to play. The first two did have a message, but it was a toast, and since Android 13 a toast from an app in the background is dropped unless that app may post notifications. The handle runs over other apps, so Chronotif is nearly always in the background when a gesture fires, and many people never grant notifications to a notification panel that has no notifications of its own. Where the toast did show (over Chronotif's own Settings), Split screen's two-sentence message was cut off.

So a Handle action that can't run, or runs and does nothing, says why in a **Handle note**: a small card that slides out of the edge handle with the action's icon and one or two short lines, then slides back. It is Chronotif's own overlay window, which already has Display over other apps, so nothing drops it. Toasts are gone from the Handle actions.

- **Look.** The note is a card: the Appearance card colour and Flat or Glass finish (ADR 0033, ADR 0035), with the icon in the Accent colour on a faint accent circle. Nothing is blurred behind it, so it takes Glass's layer for a sharp background, and a Flat card keeps at least 90% of its colour so the text reads over any app.
- **Motion.** It grows out of the handle's side and goes back into it. Both slides follow Animation speed; how long it stays to be read doesn't.
- **Cost.** No window or view exists until a note is shown; the window is added for it and removed once it has slid back, and the slide runs on a hardware layer. The handle's idle cost stays one small window with no timers.
- **Touch.** A note lets touches through, except a note that offers something: then a tap does it. The QR scanner without Google Lens offers *Get Google Lens* (as the tile and the lock-screen shortcut do, ADR 0017), and Do Not Disturb kept on by another mode offers its Settings page instead of opening it unasked.
- **Play/pause.** Android doesn't say whether anything took the media key. When nothing was playing, Chronotif looks again 1.2 seconds later; if no sound plays and no player is playing or buffering, the note says *Nothing to play*. A pause needs no note.
- **Split screen.** Stock Android 12 and later answers the accessibility service's split-screen action with *Invalid action id*; only some phones' own systems still do it. Android has no other way for an app to split the screen, but Recents does: on the phones that refuse, Split screen opens Recents and the note says *This phone splits the screen from Recents*.
- **QR scanner.** Lens still opens as ADR 0017 has it. Without Lens the note says so and offers it. Lens that is there but closes at once can't be noticed by Chronotif: the Google app's Lens can refuse an app's start after it has begun (its log says *LensExportedActivity must be started for result*, and once started that way, *Lens eligibility error*). That case stays silent and is tracked apart from this ADR.

## Considered Options

- **Keep toasts and ask for the notification permission.** Rejected: asking for a permission only so errors show is the wrong trade, and a toast still sits at the bottom, far from the thumb that made the gesture.
- **A notification.** Rejected: it lands in Chronotif's own panel, and a notification for a failed swipe is noise.
- **Notes for every action, success included.** Rejected: an action that worked shows itself (Recents opens, the torch lights). Notes stay for what the user can't otherwise see.
- **Hide Split screen on stock Android 12 and later.** Rejected: there's no call that says whether a phone supports it, and OEM systems that do would lose it.
