# Lock-screen view

When the screen wakes on the keyguard and there are notifications, Chronotif shows its own lock-screen view: date, clock, the New cards, an "N earlier" pill, and the corner shortcuts.

## Sub-features

- `lock-show` shows the view when the screen wakes while locked.
- `lock-new` lists New cards; already checked cards collapse into "N earlier".
- `lock-redact` hides message text while the device has a PIN.
- `lock-clock-hide` hides the time, the date or both (Settings → Lock screen → Clock → Show time, Show date; ADR 0046).
- `lock-unlock` hands off to the system PIN bouncer on "Tap to unlock". *(no step yet: the recipe unlocks with `emu.sh unlock`, which proves nothing about the button)*
- `lock-off` shows the system lock screen when Settings → Lock screen is Off. *(no step yet)*

## How to get to it (user POV)

- Press power to turn the screen off, then on again.

## Driving it with agent-device

Preconditions:

- Baseline from `README.md`; `DIR=$(emu.sh evidence lock)`.
- At least one notification posted (`emu.sh post …`).

- **Sleep and wake.** Run `adb -s <serial> shell input keyevent KEYCODE_SLEEP`, wait 2 s, then `adb -s <serial> shell input keyevent KEYCODE_WAKEUP`. `adb -s <serial> shell dumpsys activity activities | grep topResumedActivity` names `app.chronotif.debug/app.chronotif.ui.LockActivity`, and `emu.sh logs 5` shows `lock? enabled=true … locked=true`. Save `01-lock` with `$AD screenshot` (date, clock, "N earlier" pill, torch and camera corners, "Tap to unlock").
- **New on the lock view.** While locked, run `emu.sh post lockdemo "Arrived while locked" "Lock test"`, then sleep and wake again. The card shows under the clock with its text hidden (the AVD has a PIN).
- **Hide the Clock face.** In Settings, search `show time` and tap the *Show time* result: it opens the Clock tab with the switches `"Show time, The status bar still shows the time." [checked]` and `"Show date" [checked]`. Tap `text="Show date"`: the preview keeps only the time, at the top. Tap `text="Show time"`: the preview's scroll-area reads `"Lock screen, 3 earlier, Tap to unlock, …"` with no date or time, and the two sliders are greyed. Sleep and wake with a card posted: no date or time on the view, the status bar shows the time, and the Pile rests at the bottom. Turn both switches back on before leaving, so other recipes see the clock.
- **Wallpaper behind the clock.** On the same Clock tab, the *Wallpaper behind the clock* row shows *Allow access* and *Pick*. *Allow access* opens Android's All files access page for Chronotif debug. With access granted (`adb -s <serial> shell appops set app.chronotif.debug MANAGE_EXTERNAL_STORAGE allow`, then leave and reopen Settings) the preview draws the emulator's wallpaper instead of the purple-to-orange stand-in. Tap *Pick*, choose any photo in the picker: the preview shows it and the row says *Remove*. Tap *Remove* before leaving, and set the appop back with `default`.
- **Back to unlocked.** Run `emu.sh unlock` to continue with other recipes. It ends on `unlocked:`.

## Gotchas

- Sleep and wake have no agent-device command, so they go through `adb input keyevent`. They are device state, the same as pressing power.
- Without the PIN the AVD's keyguard is a swipe and content is shown; this AVD keeps the PIN so redaction is what a typical user sees.
- `emu.sh unlock` turns `stayon` on, which doesn't stop `KEYCODE_SLEEP`.
- `press x y --double-tap` on the lock view lands as two slow taps, so it asks to unlock instead of sleeping. `adb -s <serial> shell "input tap 540 1000 & sleep 0.12; input tap 540 1000"` on empty space is fast enough. With the status-bar swipe's service on, `dumpsys power` reads `mWakefulness=Dozing` half a second later; without it the view goes black and stays `Awake` (the AVD's `stayon` keeps it from timing out).
