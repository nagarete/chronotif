# Android's own Running arrives in New

Since the October 2026 interview, every ongoing notification that isn't a call or a Media player has been Running, folded behind an "N running" pill below Earlier. On a HyperOS phone, plugging in a USB cable posts "USB debugging is on" and "Charging this device via USB", whose buttons are how you pick file transfer or turn debugging off. The system shade shows them at the top. In Chronotif they were behind the pill at the bottom of a long Earlier, so the user couldn't find them.

We chose to let Running that Android itself posts (the `android` and `com.android.systemui` packages) take its place in time like any other card: it sits in New when it arrives, and after the next check it goes back behind the pill rather than into Earlier, since it can't be cleared and would otherwise sit there for days. It arrives only when it first appears, so updates don't move it. App levels apply to it as to any card. It never counts as New on the edge handle or the tile, doesn't bring up the lock-screen view, and stays behind the pill there: the user caused it by plugging something in, and its buttons need unlocking anyway. Android's warning that Chronotif displays over other apps stays behind the pill, because Android posts it again after every update and the user turned that on. Running already showing when this rule came in stays behind the pill too.

Considered:

- **All Running in New**: apps post and remove background notifications all the time ("Checking for new messages", syncs, services HyperOS kills and restarts), and each would land at the top of New, which is the clutter the pill was made for.
- **Running on channels that ring or pop up**: uses the app's own signal, but Android posts its overlay warning on a silent channel and some apps put loud channels on services. The user preferred a rule they can predict: Android's own.
- **Moving the pill above Earlier, or opening Running by default**: either puts every always-running service back in view, not just the news.
