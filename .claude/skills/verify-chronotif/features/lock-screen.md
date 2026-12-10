# Lock-screen view

When the screen wakes on the keyguard and there are notifications, Chronotif shows its own lock-screen view: date, clock, the New cards, an "N earlier" pill, and the corner shortcuts.

## Sub-features

- `lock-show` shows the view when the screen wakes while locked.
- `lock-new` lists New cards; already checked cards collapse into "N earlier".
- `lock-redact` hides message text while the device has a PIN.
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
- **Back to unlocked.** Run `emu.sh unlock` to continue with other recipes. It ends on `unlocked:`.

## Gotchas

- Sleep and wake have no agent-device command, so they go through `adb input keyevent`. They are device state, the same as pressing power.
- Without the PIN the AVD's keyguard is a swipe and content is shown; this AVD keeps the PIN so redaction is what a typical user sees.
- `emu.sh unlock` turns `stayon` on, which doesn't stop `KEYCODE_SLEEP`.
