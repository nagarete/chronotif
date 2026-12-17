# Off stops Chronotif in the background

Changes [ADR 0027](0027-every-install-is-told-of-updates.md) in part: an install that is Off isn't told of updates.

*Chronotif is on*, turned off, hid the edge handle, the status-bar swipe and the lock-screen view. The notification listener stayed connected behind them: it kept the process alive, read every notification, loaded app icons and woke on each screen on, screen off and unlock. A user who had turned a second copy of Chronotif off still found it in the phone's battery list. Off now means nothing of Chronotif runs until it's opened.

- **The listener disconnects.** `requestUnbind` ends the connection and keeps notification access, so turning Chronotif on again is one tap with no permission to grant. Android forgets the unbind on a restart or an update and connects again; the listener then lets go at once.
- **The daily update check stops**, and so does an install waiting for the battery. Both come back when Chronotif is turned on. *Check for updates* still works by hand.
- **The status-bar swipe's service stays connected but hears nothing.** An accessibility service can only disconnect itself by giving up its access, which the user would have to grant again in Android's settings. It drops its touch strip and stops listening for the screen.
- **The Quick Settings tile opens Settings**, on the page with the switch. The Panel has no notifications to show while Off. Opened another way, such as by a gesture app, it says Chronotif is off, with a button to Settings.

Android reconnects a listener 10 seconds after its process died, even one unbound in the meantime, and then ignores another unbind because it already counts the listener as unbound. So Chronotif asks for a rebind first, which clears that without connecting twice, and then for the unbind. This was found on the Android 16 emulator.

Turning on has the opposite problem. HyperOS can block the listener's connection after an install or a restart, and Android then still counts it as bound and ignores a rebind. On Android 14 and later, Chronotif asks for an unbind first, which clears that too. This was found on a Xiaomi 17T Pro, where one tap on the switch now connects a listener HyperOS had blocked.

## Considered Options

- **Keep tracking notifications while Off**: the Panel would open with everything in place, but it is the part that costs battery, and Off would keep meaning Hidden.
- **Disable the listener's component**: stops it across restarts too, but Android may drop the notification access of a component it can't find.
- **Keep the daily update check**: it costs a few kilobytes a day, and it would still start an app the user turned off.
- **A tap on the tile turns Chronotif on**: one step fewer, and easy to do by accident.

## Consequences

- An install left Off falls behind on updates until it's turned on.
- Turning Chronotif on reads the notifications still in the system shade. Which messages of a conversation were swiped away is forgotten, so those can show again.
- With the status-bar swipe's accessibility access on, the process stays in memory while Off, with nothing to wake it.
- Search, its widget and the Tutorial still work when opened. A dictionary download already asked for still finishes.
