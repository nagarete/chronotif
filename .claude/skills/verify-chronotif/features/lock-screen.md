# Lock-screen view

When the screen wakes on the keyguard and there are notifications, Chronotif shows its own lock-screen view: date, clock, as many New cards as fit under the clock, a count for the rest ("N more", or "N earlier" with nothing New), and the corner shortcuts.

## Sub-features

- `lock-show` shows the view when the screen wakes while locked.
- `lock-new` rests New cards whole under the clock, newest first, and folds the ones that don't fit into "N more" (ADR 0091). Checked cards never show at rest; with nothing New they are the "N earlier" line.
- `lock-put-away` drags the resting cards off the bottom, leaving "N notifications", and brings them back (ADR 0108).
- `lock-undo` leaves an Undo row where a cleared card was, for 5 seconds (ADR 0099).
- `lock-redact` hides message text while the device has a PIN.
- `lock-clock-hide` hides the time, the date or both (Settings → Lock screen → Clock → Show time, Show date; ADR 0046).
- `lock-setups` holds empty space or the clock to open the Lock setups switcher; swipe, tap a setup to use it, or add one (ADR 0063).
- `lock-setup-picture` draws a setup's Own picture behind the view (Settings → Lock screen → Setups → Wallpaper; ADR 0064).
- `lock-clock-style` sets the clock's Typeface, Colour and Side (Settings → Lock screen → Clock → Style; ADR 0063).
- `lock-unlock` hands off to the system PIN bouncer on "Tap to unlock". *(no step yet: the recipe unlocks with `emu.sh unlock`, which proves nothing about the button)*
- `lock-off` shows the system lock screen when Settings → Lock screen is Off. *(no step yet)*

## How to get to it (user POV)

- Press power to turn the screen off, then on again.

## Driving it with agent-device

Preconditions:

- Baseline from `README.md`; `DIR=$(emu.sh evidence lock)`.
- At least one notification posted (`emu.sh post …`).

- **Sleep and wake.** Run `adb -s <serial> shell input keyevent KEYCODE_SLEEP`, wait 2 s, then `adb -s <serial> shell input keyevent KEYCODE_WAKEUP`. `adb -s <serial> shell dumpsys activity activities | grep topResumedActivity` names `app.chronotif.debug/app.chronotif.ui.LockActivity`, and `emu.sh logs 5` shows `lock? enabled=true … locked=true`. Save `01-lock` with `$AD screenshot` (date, clock, "N earlier" pill, torch and camera corners, "Tap to unlock").
- **New on the lock view.** While locked, run `emu.sh post lockdemo "Arrived while locked" "Lock test"`, then sleep and wake again. The card rests at the bottom with its text hidden (the AVD has a PIN), and no "N earlier" line shows.
- **New fills the room.** Sleep, post thirteen cards (`for i in $(seq 13); do emu.sh post fill$i "Reminder $i" "Card $i"; done`), then wake. With the clock at the top about seven rest whole, newest first, the clock in full view above them, with slivers and `"6 more"` at the bottom and nothing from Earlier. Tap a card in the middle: it opens in place, or unfolds the list when it has nothing more to show. Tap `"N more"`: the list unfolds, New then Earlier. `$AD back` rests it again.
- **Put away.** Sleep, post three cards, then wake. In one `adb -s <serial> shell`, `input motionevent DOWN` on a card, two `MOVE`s down by 300 px or more, then `UP`: the cards are gone, `"3 notifications"` stands above Tap to unlock, and the clock hasn't moved. Take a screenshot before `UP` to see them follow the finger. The same drag up from empty space brings them back; put them away again and `emu.sh post` another: all four are there. The same drag down from under the clock opens Search.
- **Undo a clear.** Sleep, post three cards, then wake. Swipe the second one away: `"Cleared"` and `"Undo"` sit in its place (ADR 0099), and `cmd notification list` still has all three. Tap `"Undo"`: the card is back in between. Swipe it again and wait 6 seconds: the row and the notification are gone. Swipe another and sleep within 5 seconds: it's gone from the list too. The names are hidden, so swipe by position. Save `02-lock-cleared`, `03-lock-undone`.
- **Hide the Clock face.** In Settings, search `show time` and tap the *Show time* result: it opens the Clock tab with the switches `"Show time" [checked]` and `"Show date" [checked]`. Tap `text="Show date"`: the preview keeps only the time, at the top. Tap `text="Show time"`: the preview's scroll-area reads `"Lock screen, 3 earlier, Tap to unlock, …"` with no date or time, and the two sliders are greyed. Sleep and wake with a card posted: no date or time on the view, the status bar shows the time, and the New cards rest at the bottom. Turn both switches back on before leaving, so other recipes see the clock.
- **Wallpaper behind the clock.** On the same Clock tab, the *Wallpaper behind the clock* row shows *Allow access* and *Pick*. *Allow access* opens Android's All files access page for Chronotif debug. With access granted (`adb -s <serial> shell appops set app.chronotif.debug MANAGE_EXTERNAL_STORAGE allow`, then leave and reopen Settings) the preview draws the emulator's wallpaper instead of the purple-to-orange stand-in. Tap *Pick*, choose any photo in the picker: the preview shows it and the row says *Remove*. Tap *Remove* before leaving, and set the appop back with `default`.
- **A second Lock setup.** Push two made-up pictures first: `adb -s <serial> push dunes.jpg meadow.jpg /sdcard/Pictures/` and `adb -s <serial> shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Pictures/dunes.jpg` (and `meadow.jpg`). In Settings → Lock screen, tap the `Setups` chip: one tile reads `"Setup 1 · In use"`. Tap `text="New setup"`: a second tile `"Setup 2 · In use"` appears. Tap `text="Own picture"`, pick `dunes.jpg` in the photo picker: the tile shows it. On the Clock chip, set Clock position about halfway, Typeface `Serif`, Colour `Cream`, Side `Left`; the preview follows, and a footnote says changes go to setup 2. On the Shortcuts chip set Left to `Do Not Disturb`.
- **Switch on the lock screen.** Sleep and wake with a card posted: the view shows setup 2 (the picture, the serif clock on the left, Do Not Disturb in the left corner). Hold the clock with `$AD longpress <x> <y>` (or `adb -s <serial> shell input swipe x y x y 800`): the switcher opens over a dim with `"Lock setups"`, `"Setup 2 · In use"` in the middle and `"Setup 1"` peeking at the left. Drag sideways with `adb -s <serial> shell input swipe 700 1200 400 1200 600` and screenshot mid-swipe to see two pages. Tap `Setup 1` in the middle: the switcher closes and the view shows setup 1 at once, as before setups. The last page, `"New setup"`, adds a copy and asks for the PIN, then opens Settings → Lock screen → Setups.
- **Put it back.** In Settings → Lock screen → Setups, tap each extra setup's tile and `Remove this one` until only `"Setup 1 · In use"` is left, with Phone's wallpaper.
- **Back to unlocked.** Run `emu.sh unlock` to continue with other recipes. It ends on `unlocked:`.

## Gotchas

- The switcher only opens from a hold that stays still on empty space, the clock or the date. A hold on a card opens its Preview and one on a shortcut uses it.

- Sleep and wake have no agent-device command, so they go through `adb input keyevent`. They are device state, the same as pressing power.
- Without the PIN the AVD's keyguard is a swipe and content is shown; this AVD keeps the PIN so redaction is what a typical user sees.
- `emu.sh unlock` turns `stayon` on, which doesn't stop `KEYCODE_SLEEP`.
- `press x y --double-tap` on the lock view lands as two slow taps, so it asks to unlock instead of sleeping. `adb -s <serial> shell "input tap 540 1000 & sleep 0.12; input tap 540 1000"` on empty space is fast enough. With the status-bar swipe's service on, `dumpsys power` reads `mWakefulness=Dozing` half a second later; without it the view goes black and stays `Awake` (the AVD's `stayon` keeps it from timing out).
