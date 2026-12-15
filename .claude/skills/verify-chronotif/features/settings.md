# Settings

Settings is the launcher activity. A drawer lists the sections; long sections split into Tabs; a search bar at the top finds any setting by its words.

## Sub-features

- `settings-open` opens on General when a permission is missing, otherwise on the last section used.
- `settings-drawer` opens the section list from "Sections" and switches sections.
- `settings-tabs` *(no step yet)* switches Tabs inside Panel, Appearance, Edge handle, Lock screen and Search.
- `settings-search` filters settings by the text in "Search settings".
- `settings-switch` *(no step yet)* turns Chronotif off and on with the "Chronotif is on" switch.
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

## Gotchas

- The drawer and Tabs are long; scroll the drawer (`$AD scroll down`) for Support and Send feedback.
- A Support ask can show on a fresh open; dismiss it before driving.
- Settings search hands nothing to the system's Settings app; the HyperOS Settings search behaviour is phone-only.
