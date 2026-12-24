# Settings lead with the edge handle and name the service Superpowers

Superseded in part by [ADR 0097](0097-settings-pages-are-short-and-quiet.md): on a phone the edge handle's switch sits in the page's bar.

Extended by [ADR 0079](0079-a-quick-settings-tile-switches-superpowers-off-and-on.md): a Quick Settings tile switches Superpowers off and on, and Grant opens the service's own page where the phone allows it.

The edge handle is what sets Chronotif apart, but Settings listed it third under *Features*, after Panel and Appearance. Its on/off switch sat on the Gestures Tab, which opened first, so someone who came to pick a shape saw a switch and gesture rows instead. The page for the accessibility service was called *Status-bar swipe*, which reads like one small gesture. In fact the service is what lets the handle lock the phone, open Recents, go Back, take a screenshot, and cut, copy and paste, and the name gave nobody a reason to turn it on.

- **The section list has two feature groups.** *Notifications* holds Edge handle, Panel, Appearance, Superpowers and Lock screen, in that order. *Beyond notifications* holds Search and Actions. General, Tutorial and Tips stay above the groups, and the App group stays below them.
- **The service's page is Superpowers.** It has the Accessibility row that opens Android's settings, then *What they unlock*: the Status-bar swipe switch, an *Edge-handle actions* row that opens Edge handle → Gestures, and a line that Sleep locks the phone. Android's Accessibility list names the service *Chronotif Superpowers*, so people find it by the same name. The handle's gesture picker heads the System actions *Superpowers*, and a Handle note says an action *needs Superpowers*.
- **Turning Superpowers on leads to the gestures.** When the user comes back from Android's settings with the service newly on, a dialog says *Superpowers are on*, lists what the handle can now do, and offers *Pick gestures*. Most of what the service unlocks is a Handle action nobody has picked yet, so without this the grant would change nothing the user can see.
- **Edge handle opens on Look, with its switch above every Tab.** The Tabs are Look, Gestures, Colours, Placement. *Use edge handle* is a filled switch bar at the top of the page, as Android's own Settings show a page's main switch. It stays visible whichever Tab is open.
- **The Panel's clock and date have a preview.** The Header Tab shows the Panel's header, built by the same code, over the Backdrop on a made-up screen. It follows every change, including Clock size while the slider moves.

## Considered Options

- **Putting the service only inside the gesture picker**, with no Settings row: the Status-bar swipe and Double-tap to sleep also need the service, and neither is a Handle action, so both would have been hard to find.
- **A Superpowers Tab on the Edge handle page**: fewer rows in the list, but a fifth Tab hides the grant one level deeper.
- **Other names.** *SuperDev* sounds like Developer options, which people avoid. *Beyond control* usually means "out of control", which sounds alarming next to an Accessibility request. *Full control* repeats the words of Android's own Accessibility warning.
- **Keeping the switch at the top of Gestures, with Look first**: the switch would then sit on Look, and the other Tabs would still hide it.

## Consequences

- Settings remembers the last section by its name. A section last opened as *SWIPE* no longer exists, so Settings opens on the list or on General as usual.
- The Settings search index follows the new order, and SettingsSearchTest checks it against the section list.
- The preview is as wide as the Settings page, a little narrower than the Panel, so a clock near the largest size shrinks there a little before it does in the Panel.
