# Lock-screen view

When the screen wakes on the keyguard and there are notifications, Chronotif shows its own lock-screen view: date, clock, the New cards, an "N earlier" pill, and the corner shortcuts.

## Sub-features

- `lock-show` shows the view when the screen wakes while locked.
- `lock-new` lists New cards; already checked cards collapse into "N earlier".
- `lock-redact` hides message text while the device has a PIN.
- `lock-clock-hide` hides the time, the date or both (Settings → Lock screen → Clock → Show time, Show date; ADR 0046).
- `lock-unlock` hands off to the system PIN bouncer on "Tap to unlock". *(no step yet: the recipe unlocks with `emu.sh unlock`, which proves nothing about the button)*
- `lock-off` shows the system lock screen when Settings → Lock screen is Off. *(no step yet)*
- `lock-stay` keeps the view up, showing *Tap to open*, after a fingerprint opens the phone from screen-off, with *Stay after face or fingerprint unlock* on (ADR 0047). The AVD has no face unlock; a fingerprint that wakes and unlocks takes the same path.

## How to get to it (user POV)

- Press power to turn the screen off, then on again.

## Driving it with agent-device

Preconditions:

- Baseline from `README.md`; `DIR=$(emu.sh evidence lock)`.
- At least one notification posted (`emu.sh post …`).

- **Sleep and wake.** Run `adb -s <serial> shell input keyevent KEYCODE_SLEEP`, wait 2 s, then `adb -s <serial> shell input keyevent KEYCODE_WAKEUP`. `adb -s <serial> shell dumpsys activity activities | grep topResumedActivity` names `app.chronotif.debug/app.chronotif.ui.LockActivity`, and `emu.sh logs 5` shows `lock? enabled=true … locked=true`. Save `01-lock` with `$AD screenshot` (date, clock, "N earlier" pill, torch and camera corners, "Tap to unlock").
- **New on the lock view.** While locked, run `emu.sh post lockdemo "Arrived while locked" "Lock test"`, then sleep and wake again. The card shows under the clock with its text hidden (the AVD has a PIN).
- **Hide the Clock face.** In Settings, search `show time` and tap the *Show time* result: it opens the Clock tab with the switches `"Show time, The status bar still shows the time." [checked]` and `"Show date" [checked]`. Tap `text="Show date"`: the preview keeps only the time, at the top. Tap `text="Show time"`: the preview's scroll-area reads `"Lock screen, 3 earlier, Tap to unlock, …"` with no date or time, and the two sliders are greyed. Sleep and wake with a card posted: no date or time on the view, the status bar shows the time, and the Pile rests at the bottom. Turn both switches back on before leaving, so other recipes see the clock.
- **Stay after a fingerprint unlock (`lock-stay`).** Enrol a fingerprint once per boot: Settings → Security & privacy → Device unlock → Pixel Imprint, PIN `1234`, *I agree*, then repeat `adb -s <serial> emu finger touch 1` and `emu finger remove 1` (0.6 s apart) about 15 times until *Fingerprint added*. Turn on Settings → Lock screen → General → *Stay after face or fingerprint unlock*. Post a card, send `KEYCODE_SLEEP`, wait 2 s, then `emu finger touch 1` / `emu finger remove 1` with the screen off: the phone wakes and unlocks. `dumpsys window | grep isKeyguardShowing` reads `false` while `mCurrentFocus` is `LockActivity`. Save `stay-open` (open padlock, *Tap to open*, card text shown). Tap empty space: focus moves to the launcher with no PIN prompt. With the setting off, the same wake lands on the launcher. The emulator's fingerprint wake usually lets the view start while the keyguard is still going, so it rarely exercises the launch after the unlock (`lock? … afterUnlock=true` in `emu.sh logs`); `NotificationBehaviorTest` covers that path.
- **Back to unlocked.** Run `emu.sh unlock` to continue with other recipes. It ends on `unlocked:`.

## Gotchas

- Sleep and wake have no agent-device command, so they go through `adb input keyevent`. They are device state, the same as pressing power.
- Without the PIN the AVD's keyguard is a swipe and content is shown; this AVD keeps the PIN so redaction is what a typical user sees.
- `emu.sh unlock` turns `stayon` on, which doesn't stop `KEYCODE_SLEEP`.
- `press x y --double-tap` on the lock view lands as two slow taps, so it asks to unlock instead of sleeping. Double-tap to sleep is covered by `NotificationBehaviorTest`.
- A fingerprint touched while the view is already up doesn't unlock: Android 16 cancels fingerprint listening once Chronotif's window covers the keyguard. Touch it with the screen off instead. A fingerprint wake within the "lock after" delay can find the phone still unlocked; wait a few seconds after `KEYCODE_SLEEP`.
