# Settings

Settings is the launcher activity. A drawer lists the sections; long sections split into Tabs; a search bar at the top finds any setting by its words.

## Sub-features

- `settings-open` opens on General when a permission is missing, otherwise on the last section used.
- `settings-drawer` opens the section list from "Sections" and switches sections.
- `settings-tabs` *(no step yet)* switches Tabs inside Panel, Appearance, Edge handle, Lock screen and Search.
- `settings-search` filters settings by the text in "Search settings".
- `settings-switch` turns Chronotif off and on with the "Chronotif is on" switch; off, nothing runs in the background (ADR 0075).
- `settings-theme` switches the Settings theme between System, Light and Dark.
- `settings-accent-hex` types a code into the Accent colour picker's Hex code field: one that reads on cards is kept, one too light or dark moves to the nearest shade and says so (ADR 0067).

## How to get to it (user POV)

- The Chronotif debug launcher icon.
- The gear ("Open settings") in the Panel header.

## Driving it with agent-device

Preconditions:

- Baseline from `README.md`; `DIR=$(emu.sh evidence settings)`.

- **Open.** Run `$AD open app.chronotif.debug --relaunch`. The snapshot shows `"Search settings"` and the "Chronotif is on" switch on General.
- **Drawer.** Run `$AD press 'text="Sections"' --settle`. The diff lists General, Tutorial, Tips, Panel, Appearance, Edge handle, Status-bar swipe, Lock screen, Search, Updates, Privacy and about, Send feedback, Support. Press `"Appearance"`; its Tabs show.
- **Search.** Press `"Search settings"`, `fill` it with `opacity`. Rows from Appearance and Edge handle list; pressing one opens its section with the row in view. Save `01-search`.
- **Accent hex.** In Appearance, press the last swatch of the Accent colour row, `"Your own colour"`. Fill `"Hex code"` with `FFFF00`: a line `"Shown as #…, the nearest shade that reads on cards."` appears. Fill it with `3A7BD5`: the line goes. Press `"Use colour"`: after a moment Settings redraw in that blue. Save `NN-accent-moved`, `NN-accent-exact`.
- **Theme.** On General, press `"Dark"`. Settings redraws dark. Press `"System"` to set it back.

- **Off.** On General, press the "Chronotif is on" switch by its ref: it reads `[unchecked]` and *Notification access* still says Allowed. Run `$AD home`, wait 10 seconds, then `adb -s <serial> shell dumpsys activity services app.chronotif.debug`: no `ListenerService`. `dumpsys jobscheduler` lists no `app.chronotif.debug` job. Add the tile with `adb -s <serial> shell cmd statusbar add-tile app.chronotif.debug/app.chronotif.PanelTile`, open Quick Settings and press `label="Chronotif debug, Off"`: Settings opens on General. Press the switch again: `ListenerService` is back within 5 seconds. Save `NN-off`, `NN-tile`.

## Gotchas

- Android reconnects the listener 10 seconds after `open --relaunch` kills the app. Wait for that before judging Off; it lets go again by itself.
- The drawer and Tabs are long; scroll the drawer (`$AD scroll down`) for Support and Send feedback.
- A Support ask can show on a fresh open; dismiss it before driving.
- Settings search hands nothing to the system's Settings app; the HyperOS Settings search behaviour is phone-only.
