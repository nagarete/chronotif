# Edge handle

The edge handle is a small tab on the screen edge that opens Chronotif from any app. Each gesture on it runs the action picked for it in Settings → Edge handle → Gestures.

## Sub-features

- `handle-show` places the handle on the right edge, about 22% down, once Display over other apps is allowed.
- `handle-tap` runs Tap's action (Search on a new install).
- `handle-swipe-down` runs Swipe down's action (Panel).
- `handle-swipe-in` runs Swipe inward's action (Search).
- `handle-hold` runs Hold's action (Sleep: a black page that lets the screen time out).
- `handle-move` moves the handle by hold-and-drag; it snaps to the nearer side. *(no step yet)*
- `handle-look` changes Shape, Style, Side and Opacity from the Look and Placement Tabs. *(no step yet beyond Shape)*

## How to get to it (user POV)

- The handle itself, on top of any app.
- Settings → Edge handle (Gestures, Look, Colour, Placement Tabs).

## Driving it with agent-device

Preconditions:

- Baseline from `README.md`; `DIR=$(emu.sh evidence handle)`.
- Read the handle's frame: `adb -s <serial> shell dumpsys window windows | grep -A25 'Chronotif handle}' | grep -E 'package=|frame='`. The package is `app.chronotif.debug`; the default frame is `[1006,495][1080,642]`, centre about `(1050, 568)`.

- **Tap.** Run `$AD home`, then `$AD press 1050 568`. Search opens (`[text-field] "Search" [focused]`). Back out.
- **Swipe down.** Run `$AD swipe 1050 520 1050 900`. The Panel opens.
- **Hold.** Run `$AD press 1050 568 --hold-ms 800`. `dumpsys activity activities | grep topResumedActivity` names `app.chronotif.ui.SleepActivity`; the screen is black. `$AD press 540 1200` brings back the launcher.
- **Look.** In Settings → Edge handle → Look, pick a Shape; take a screenshot of the edge with `$AD screenshot` and compare the handle's frame from `dumpsys` before and after.

## Gotchas

- The handle has no accessibility node, so it is reached only by coordinates; read its frame each run because the saved height and side persist across installs.
- The listener places the handle when it connects; `emu.sh prepare` grants the overlay first and then reconnects the listener for that reason.
- `emu.sh unlock` keeps the screen on, so Sleep's page stays up instead of timing out.
- A stable `app.chronotif` on the AVD has its own handle in the same spot; `emu.sh prepare` pauses it. Check `package=app.chronotif.debug` in the frame lookup.
