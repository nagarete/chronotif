# A Media player that can be dismissed shows a close button

A tester asked: "Add close button on media control", about a paused player in the Panel. That player could already be swiped away, but nothing on it said so. It now shows a × at the end of the title row while it can be dismissed.

- **Only when it works.** The × shows under the same rule as the swipe: the player is paused or stopped and its app allows the dismissal. It goes when playback starts and comes back when it pauses, so it never sits there doing nothing. A tap checks the live state again, and if Android or the app keeps the notification, the player comes back, as after a swipe.
- **Although a swipe works too.** The swipe is what the tester didn't find. With Swipe to clear off, a paused player still can be swiped, which is even less expected, so the × matters most there.
- **In the Panel and on the lock-screen view**, the player under the large artwork (ADR 0012) included. The lock-screen view shows the same card, and it can already be swiped away there.
- **At the end of the title row, level with the top of the artwork.** A long title ends sooner while the × shows. The playback buttons don't move.

Whether an app allows it can depend on the icon names in the app's own resources, when a protected player has no playback state. That's read in the background, once per notification, and the × waits for it.

## Considered Options

- **At the end of the button row**: the title keeps its width, but the × sits beside Next, where a mis-tap closes the player.
- **Over the card's corner**: the title keeps its width, but nothing else in Chronotif hangs over a card's edge.
- **In the Panel only**: no stray taps on the lock screen, but the same card would work differently there.
- **Only with Swipe to clear off**: the tester who asked might never see it.
- **Always there, stopping playback when tapped**: Chronotif never stops an app's playback to dismiss it, and Android has no such call for a listener.
