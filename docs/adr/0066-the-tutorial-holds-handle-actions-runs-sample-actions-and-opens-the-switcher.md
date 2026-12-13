# The Tutorial holds handle actions, runs sample actions, and opens the switcher

The Tutorial grew from three parts to five for 0.4.0: Notifications, Edge handle, Search, Actions and Lock screen, in that order. The Edge handle part follows the part that already uses the handle to open the Panel. Actions comes after Search and the Edge handle, since it builds on Search's Actions row, Keywords and the handle's gestures. A part's place is saved by its name, so the new order loses nobody's place. Three of the new steps would otherwise do something real that the Tutorial shouldn't, so each is settled here.

**Handle gestures are held.** While the Edge handle part runs, a gesture set to the Panel or Search opens it as usual, over the samples. Any other Handle action (Sleep, Home, a Screenshot, a System action, a Custom action) doesn't run: the Handle note slides out saying what it would have done, and the gesture still counts as tried. Without this, the first step would put the screen to sleep on a new install, whose Hold is Sleep (ADR 0024). Moving the handle is real, and the step says to put it back wherever it suits.

**The Actions part runs two sample actions, never the library.** While it runs, Search's Actions row, its Keyword matches and the Share sheet show two sample actions in place of the user's Custom actions, as the Panel shows sample cards in place of their notifications. *Wi-Fi address* is a Network check for the local IP, which reads the phone's own network and sends no request, so it really runs and answers. *Transcribe* is a Web request with the Keyword `yt` to a made-up address; it never sends anything, and its card says what it would have sent. Nothing is written to the library. The Share step opens Chronotif's Share sheet directly with a sample link, because Chronotif's entry in Android's Share menu is only switched on while a real action takes text (ADR 0062), and turning it on for a tutorial would change what every app's Share menu shows.

**The lock-screen stand-in opens the Lock setups switcher.** Holding the stand-in's clock or empty space opens the switcher with the user's real setups. A tap puts one in use for real, as the Lock mode step already sets the real Lock mode: it's a setting, easy to put back, and trying it is the point. *New setup* and *Customise* open *Settings → Lock screen → Setups* without an unlock, since the phone is already unlocked. This replaces ADR 0063's "The Tutorial's stand-in offers no switcher".

So a part now keeps your notifications and Custom actions untouched and sends nothing anywhere, while the settings a step asks you to change (the handle's place, a gesture, a Lock setup, the Lock mode) change for real.

## Considered Options

- **Running every handle action for real.** Rejected: a tap could put the phone to sleep, take a screenshot or send a Custom action's request in the middle of a lesson.
- **Running the user's own Custom actions in the Actions part.** Rejected: an action can send a token to a door or a server, and someone new has none to try. The samples work the same for everyone.
- **Turning the Share-menu entry on while the part runs.** Rejected: it changes every app's Share menu, and a Tutorial that ends unexpectedly (Android stopping Chronotif) would leave it on.
- **A sample switcher on the stand-in, with made-up setups.** Rejected: the switcher draws real setups from real settings, and a fake one would teach a screen that doesn't match what the user later sees.
