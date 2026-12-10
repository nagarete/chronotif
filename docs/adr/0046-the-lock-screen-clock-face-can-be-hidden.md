# The lock-screen Clock face can be hidden

A user suggested hiding the date and time from the lock-screen view. Its Clock face (the date over the time) always showed at the top or where Clock position put it (ADR 0036). With a wallpaper that has a clock of its own, or someone who wants only their notifications on the lock screen, it's a second clock in the way. *Settings → Lock screen → Clock* gets two switches above the preview, *Show time* and *Show date*, both on by default, so nobody's lock screen changes until they turn one off.

They're two switches, not one, because the reasons differ: some want only the date under a wallpaper clock, others want nothing. Whichever part is left takes the top of the Clock face, and Clock position places it. Clock size only sizes the time, so it greys out when the time is hidden, and Clock position greys out when both are. Both keep their values while greyed out, so turning a part back on brings back the look from before. The preview follows the switches.

With both hidden the Clock face takes no room: the list starts under the status bar. The Pile still rests at the bottom, and calls and players still rest on it (ADR 0043), so hiding the clock doesn't move them. The room it frees joins the gap above them, or a Media player's artwork. A hidden part takes no tap, so its shortcut to the alarms or the calendar goes and the space it left is empty space: a tap there asks to unlock and a double tap sleeps (ADR 0014). The status bar stays and still shows the time while the view is up.

The Tutorial's stand-in of the lock-screen view always shows both parts, since one of its steps is tapping the clock or the date.

## Considered Options

- **One switch for both.** Simpler, but it leaves out someone who wants the date under their wallpaper's clock.
- **Calls, players and the Pile moving up into the freed room.** Rejected: they rest on the Pile within reach of the thumb (ADR 0043), and that doesn't depend on the clock.
- **Hiding the sliders when they have nothing to change.** Rejected: greyed out, they still show what they're set to and that they come back.
