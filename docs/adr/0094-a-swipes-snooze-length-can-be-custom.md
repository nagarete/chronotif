# A swipe's Snooze length can be custom

A tester asked to "add custom snooze length on swipe". ADR 0069 gave a swipe set to Snooze the Preview's four choices: 15 minutes, 1 hour, 3 hours and Tomorrow morning.

*Snooze length* gets a fifth choice, **Custom**, set once in Settings. Every swipe then uses it, so a swipe still asks nothing.

- **5 minutes to 24 hours, in steps of 5 minutes.** Two wheels, hours and minutes, need no keyboard, like the Preview's Pick a time. The dialog's title says the length that will be set, so 0 h 0 min reads as 5 min and 24 h 30 min as 24 h. It starts at 30 minutes, between the two shortest fixed choices.
- **Custom counts once it's set.** Cancelling keeps the length picked before. The minutes are remembered while another length is in use.
- **The band says the length**, as it does for the others: "Snooze 45 min", "Snooze 2 h", "Snooze 2 h 30 min".
- **The Preview is unchanged.** Its Pick a time already covers any other time.
- Usage data sends `custom` for `set_swipe_snooze`, never how long.

## Considered Options

- **Ask at each swipe**: any length each time, but a swipe is for doing something without a question, and holding the card already asks.
- **Both a set length and Ask each time**: six choices in one setting.
- **Every minute from 1**: a longer scroll to reach any length, for a precision nobody asked for.
- **Up to 7 days**: a third wheel, for a card better left to the Preview or the app itself.
