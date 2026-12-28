# Settings

Settings is the launcher activity. On a phone it opens on the section list; a section's page replaces the list and Back returns to it (ADR 0076). Long sections split into Tabs; a search bar at the top finds any setting by its words.

## Sub-features

- `settings-open` opens on General when a permission is missing, otherwise on the section list (a tablet: the last section used).
- `settings-list` opens a section from the list and goes back to the list with Back or the bar's "Sections" arrow.
- `settings-tabs` *(no step yet)* switches Tabs inside Panel, Appearance, Edge handle, Lock screen and Search. Edge handle opens on Look, with its *Use edge handle* switch in the page's bar on every Tab (a tablet: a switch bar above every Tab; ADR 0097).
- `settings-header-preview` *(no step yet)*: Panel → Header shows the Panel's header over a backdrop, and it follows Clock size as the slider moves.
- `settings-search` filters settings by the text in "Search settings".
- `settings-switch` turns Chronotif off and on with the "Chronotif is on" switch; off, nothing runs in the background (ADR 0075).
- `settings-theme` switches the Settings theme between System, Light and Dark.
- `settings-backup` exports the settings to a file and imports them again, from General → Backup (ADR 0109).
- `settings-accent-hex` types a code into the Accent colour picker's Hex code field: one that reads on cards is kept, one too light or dark moves to the nearest shade and says so (ADR 0067).

## How to get to it (user POV)

- The Chronotif debug launcher icon.
- The gear ("Open settings") in the Panel header.

## Driving it with agent-device

Preconditions:

- Baseline from `README.md`; `DIR=$(emu.sh evidence settings)`.

- **Open.** Run `$AD open app.chronotif.debug --relaunch`. The snapshot shows `"Search settings"` and the section list: General, Tutorial, Tips; under *Notifications* Edge handle, Panel, Appearance, Superpowers, Lock screen; under *Beyond notifications* Search, Actions; then (scrolled) Updates, Privacy and about, Send feedback, Support. Save `01-list`.
- **List.** Press `"Appearance"`; its page and Tabs show, with a `"Sections"` arrow, the page's name and a `"Search settings"` icon in one bar. Run `$AD back --settle`: the list is back. Press `"Appearance"` again, then `"Sections"`: the list again. Save `02-page`.
- **Search.** Press `"Search settings"`, `fill` it with `opacity`. Rows from Appearance and Edge handle list; pressing one opens its section with the row in view. Save `03-search`.
- **Accent hex.** In Appearance → Style, press the last swatch of the Accent colour row, `"Your own colour"`. Fill `"Hex code"` with `FFFF00`: a line `"Shown as #…, the nearest shade that reads on cards."` appears. Fill it with `3A7BD5`: the line goes. Press `"Use colour"`: after a moment Settings redraw in that blue. Save `NN-accent-moved`, `NN-accent-exact`.
- **Backup.** Add a Web request with the header `Authorization: Bearer demo-token` (see `actions.md`) and set the theme to Dark. In General, scroll to *Backup*, press `"Export settings"`, then `"SAVE"` in the file picker: a toast says *Settings saved*, and `adb -s <serial> shell cat /sdcard/Download/chronotif-settings-*.json` shows the action without `demo-token`. Set the theme to Light and delete the action. Press `"Import settings"`, pick the file, press `"Replace"`: Settings redraw dark and the action is back, its header with no value. Import any other file: *That file isn't a Chronotif backup*. Save `NN-export`, `NN-confirm`, `NN-imported`.
- **Set up Search.** On a clean install open Search from the list: `"Set up Search"` has a line for each thing with `"Allow"` or `"Turn on"`. Press the first `"Allow"` by its ref and run `$AD alert accept`: a check takes its place. Press `"Not now"`: the card goes, and back on the list Search has no number. Save `NN-search-setup`, `NN-search-done`.
- **Theme.** Open General from the list and press `"Dark"`. Settings redraws dark. Press `"System"` to set it back.

- **Off.** Open General from the list and press the "Chronotif is on" switch by its ref: it reads `[unchecked]` and *Notification access* still says Allowed. Run `$AD home`, wait 10 seconds, then `adb -s <serial> shell dumpsys activity services app.chronotif.debug`: no `ListenerService`. `dumpsys jobscheduler` lists no `app.chronotif.debug` job. Add the tile with `adb -s <serial> shell cmd statusbar add-tile app.chronotif.debug/app.chronotif.PanelTile`, open Quick Settings and press `label="Chronotif debug, Off"`: Settings opens on General. Press the switch again: `ListenerService` is back within 5 seconds. Save `NN-off`, `NN-tile`.

## Gotchas

- Android reconnects the listener 10 seconds after `open --relaunch` kills the app. Wait for that before judging Off; it lets go again by itself.
- The section list and Tabs are long; scroll the list (`$AD scroll down`) for Support and Send feedback.
- Back from the section list is the first of the two Backs that leave Settings: it only shows a toast.
- A Support ask can show on a fresh open; dismiss it before driving.
- Settings search hands nothing to the system's Settings app; the HyperOS Settings search behaviour is phone-only.
