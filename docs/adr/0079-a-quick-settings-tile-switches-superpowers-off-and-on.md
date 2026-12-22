# A Quick Settings tile switches Superpowers off and on

Extends ADR 0078: Superpowers get a Quick Settings tile.

A tester keeps Superpowers off because some banking apps refuse to run while any accessibility service is on (ADR 0014). Without the service, the edge handle's Sleep waits out Android's shortest screen timeout, 6 to 7 seconds, behind a black page (ADR 0014, ADR 0039). They asked for a quick way to keep Superpowers on and switch them off only for banking.

The **Chronotif Superpowers** tile is a Quick Settings switch, lit while Superpowers are on. A tap while they're on turns them off at once, through the service's own `disableSelf()`, and works on the lock screen without unlocking. Android lets an app turn its own service off but not on, so a tap while they're off unlocks the phone if needed and opens Android's page for the service, where one switch and Android's warning turn them back on.

That page is the service's own details page where the phone's Settings lets any app open it, and the Accessibility list otherwise. Stock Android 11 and later guard the details page with `OPEN_ACCESSIBILITY_DETAILS_SETTINGS`, a permission only system apps and the package installer hold, so there it is the list. The list opens scrolled to the *Chronotif Superpowers* row and highlights it, through the `:settings:fragment_args_key` extra that Settings' own search results use, so turning them on is the row, the switch and Android's warning. HyperOS's Settings ignores those extras and opens its Accessibility screen on the General tab, where the downloaded services sit a page further in, behind *Downloaded apps* at the bottom; HyperOS opens that page directly only for Android's permission controller. There a one-line hint says *Tap Downloaded apps, then Chronotif Superpowers*. Android drops a toast from an app in the background whose notifications are off, so the tile shows it from a see-through page of Chronotif's that then opens Settings. The Superpowers page's Grant button opens the same page, with the same hint.

The Superpowers page offers to add the tile on Android 13 and later, under the Accessibility row, saying why someone would want it, until the tile is in Quick Settings. Android 11 and 12 have no call to offer a tile, so there it is added by editing Quick Settings.

The tile shows On only while the service is bound and working. A service switched on in Android's settings but not bound, just after boot or dropped by the phone, can do nothing, so the tile shows Off and a tap opens the page, where turning it off and on again fixes it.

Sleep without Superpowers stays as ADR 0014 has it. An ordinary app has no call that turns the display off. Sleep already asks for a 1 ms screen timeout, and asking through *Modify system settings* for a shorter system timeout is raised to the same minimum.

## Considered Options

- **Turning Superpowers on from the tile, with `WRITE_SECURE_SETTINGS` granted once over adb**: one tap both ways, and Sleep could even turn the service on for a moment to lock. But the app would declare a broad permission that only adb can grant, the Play build would have to explain it, and a banking app open at that moment could see the service. The page is one switch away.
- **Reaching the details page on stock Android another way**: Settings' exported activities that take a fragment name from the intent could open the details fragment without the permission. That gets around a guard Android put there on purpose, so a Settings update can close it any time, and it isn't ours to bypass.
- **A tile that only turns them off**, doing nothing while they're off: the way back on would then be a trip through Settings that the tile could have started.
- **A faster Sleep without the service**: device admin's `lockNow()` and Shizuku stay rejected (ADR 0014); nothing else gets below Android's minimum timeout.
- **The name *Superpowers***: shorter in a tile, but *Chronotif Superpowers* is the name Android's Accessibility list shows, so the tile and the page it opens match.

## Consequences

- *Chronotif Superpowers* is cut short in a two-column Quick Settings grid on some phones; the sparkles icon and the On/Off state still say what it is.
- Turning Superpowers off from the tile also stops the Status-bar swipe, the System actions and Sleep's instant lock until they're back on. The Status-bar swipe switch keeps its setting.
- If Settings refuses the page it claimed to have, the tile opens the Accessibility list instead.
- A Settings app that doesn't know the highlight extra ignores it and opens the list at the top, as before.
- Usage data sends `set_superpowers_tile` and counts taps that turned Superpowers off as `n_superpowers_tile_off`, and taps that opened the page to turn them on as `n_superpowers_tile_on`.
