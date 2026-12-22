# Status-bar swipe

A tap or downward swipe on the left half of the status bar opens the Panel, through the accessibility service's touch strip. Android 16, as on this AVD, takes a downward swipe there for its own shade and cancels the strip's touch; Chronotif then closes the system shade and opens the Panel (ADR 0042). The right half keeps the system shade.

## Sub-features

- `swipe-tap` opens the Panel at once from a tap on the left half.
- `swipe-taken` opens the Panel after a downward swipe the system took: its shade shows for about half a second, closes, and the Panel slides in.
- `swipe-right-half` leaves the right half to the system shade.
- `swipe-not-taken` *(no step yet on the AVD)*: on a phone that doesn't take the swipe (HyperOS), the Panel follows the finger and opens on release. Android 16 always takes it here, so this needs the phone.
- `swipe-instant-blur` *(no step yet on the AVD)*: with *Settings → Appearance → Background → Instant blur* on, that pull is fully blurred from its first movement instead of the blur fading in once the Panel opens (ADR 0053). It needs the same phone. On the AVD the switch changes nothing visible, since a taken swipe opens the Panel the way a tap does.

- `superpowers-tile` (ADR 0079): Settings → Superpowers → `"+ Chronotif Superpowers"` adds the tile (Android's dialog, then the row goes). In Quick Settings, the switch `"Chronotif Superpowers, On"` turns the service off at once; `"…, Off"` opens Android's Accessibility list scrolled to the `Chronotif Superpowers` row, highlighted for a moment (the AVD's Settings refuses the service's own page to apps without a system permission). No hint toast shows on the AVD; on HyperOS, Settings opens on Accessibility → General and the toast *Tap Downloaded apps, then Chronotif Superpowers* shows instead.

## How to get to it (user POV)

- Settings → *Superpowers* → *Accessibility* → Grant, then turn on *Chronotif Superpowers* in Android's Accessibility settings. Back in Settings, a sheet *Superpowers are on* offers *Pick gestures*, which opens Edge handle → Gestures. *Status-bar swipe* on that page is on by default.

## Driving it with agent-device

Preconditions:

- Baseline from `README.md`; `DIR=$(emu.sh evidence status-bar-swipe)`.
- Turn the service on from adb, which is quicker than walking Android's Accessibility settings: `adb -s <serial> shell settings put secure enabled_accessibility_services app.chronotif.debug/app.chronotif.StatusBarSwipe`. `adb -s <serial> shell dumpsys window windows | grep "status bar swipe"` lists the strip.
- Open an ordinary app, not Settings: Settings hides other apps' overlays, so the Panel can't show over it at all. `$AD open com.google.android.deskclock`.

- **Taken swipe.** Run `$AD swipe 250 30 250 1400`. After about a second the snapshot lists the Panel's section header (`"NEW N"` or `"EARLIER"`), and `emu.sh logs` shows `The system took the swipe; closing its shade for the panel`. Save `01-swipe`.
- **Tap.** Run `$AD back --settle`, then `$AD click 250 30`. The Panel opens at once, with no log line. Save `02-tap`.
- **Right half.** Run `$AD back --settle`, then `$AD swipe 850 30 850 1400`. The system shade opens with Quick Settings tiles. Save `03-right-half`, then collapse it with `adb -s <serial> shell cmd statusbar collapse`.

- **Superpowers tile.** Open Settings → Superpowers and press `"+ Chronotif Superpowers"`, then `"Add tile"`: the row is gone. With the service on, run `$AD home`, `adb -s <serial> shell cmd statusbar expand-settings` and swipe the pages left until the snapshot lists `[switch] "Chronotif Superpowers, On" [checked]`. Press it: it reads `Off`, and `settings get secure enabled_accessibility_services` prints `null`. Press it again: Android's Accessibility list opens with `"Chronotif Superpowers, Off"` on screen and briefly highlighted; take the screenshot within a second, before the highlight fades. Save `04-tile-on`, `05-tile-off`, `06-tile-page`. Remove the tile afterwards with `cmd statusbar remove-tile app.chronotif.debug/app.chronotif.SuperpowersTile`, since `emu.sh reset` leaves Quick Settings as they are.

## Gotchas

- `$AD swipe` takes exactly four numbers; a fifth (a duration) fails. For a timed drag use `$AD gesture pan x y dx dy ms`.
- `agent-device record` saves nothing for this gesture. To see the system shade before the Panel, record with `adb -s <serial> shell screenrecord --time-limit 6 /sdcard/swipe.mp4` and pull it.
- Set the accessibility setting back after the run (`settings delete secure enabled_accessibility_services`), or let `emu.sh cleanup` shut down the instance, since `-read-only` drops it.
