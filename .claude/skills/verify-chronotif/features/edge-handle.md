# Edge handle

The edge handle is a small tab on the screen edge that opens Chronotif from any app. Each gesture on it runs the action picked for it in Settings → Edge handle → Gestures.

## Sub-features

- `handle-show` places the handle on the right edge, about 22% down, once Display over other apps is allowed.
- `handle-tap` runs Tap's action (Search on a new install).
- `handle-swipe-down` runs Swipe down's action (Panel).
- `handle-swipe-in` runs Swipe inward's action (Search).
- `handle-hold` runs Hold's action (Sleep: a black page that lets the screen time out).
- `handle-recents` runs Recents from a gesture set to it: Android's overview with the status-bar swipe's service on, a message without it. Its picker tile says *Needs status-bar swipe* while the service is off.
- `handle-move` moves the handle by hold-and-drag; it snaps to the nearer side. *(no step yet)*
- `handle-rotate` keeps the handle's height through a turn to landscape and back, and hides it in landscape while Placement → Hide in landscape is on (the default).
- `handle-look` changes Shape, Style, Side and Opacity from the Look and Placement Tabs. *(no step yet for Side)*
- `handle-count` draws the New count on the handle when Look → Show count is on, in Subtle or Bold; the thin line greys out Style and Show count (ADR 0045).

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
- **Recents.** In Settings → Edge handle → Gestures, tap *Swipe up* and pick *Recents* (its tile reads `"Recents, Needs status-bar swipe"` with the service off). Grant `POST_NOTIFICATIONS` first (`adb -s <serial> shell pm grant app.chronotif.debug android.permission.POST_NOTIFICATIONS`), or Android drops the message's toast. Open the Clock app and run `$AD swipe 1050 600 1050 250`; screenshot within a second to catch *Recents needs the status-bar swipe.* Then turn the service on as in `status-bar-swipe.md` and swipe up again: the overview shows the Clock card with *Screenshot* and *Select* under it.
- **Rotate.** Open an app that turns, such as `$AD open com.google.android.contacts --relaunch`, not Android Settings. Lock the rotation with `adb -s <serial> shell settings put system accelerometer_rotation 0`, then set `user_rotation` to `0`, `1`, `0`, waiting 3 s after each. At each step, read the frame and screenshot it. With Hide in landscape off, the default handle is at y 495 in portrait, at `[2326,205][2400,352]` in landscape, and back at y 495 in portrait. With it on, the landscape `mAttrs` show `alpha=0.0`. Set `accelerometer_rotation` back to `1` at the end.
- **Look.** In Settings → Edge handle → Look, pick a Shape; take a screenshot of the edge with `$AD screenshot` and compare the handle's frame from `dumpsys` before and after.
- **Count.** Post three cards with `emu.sh post`. In Look, pick Bold, turn on Show count (`[switch] "Show count, …" [checked]`) and drag Opacity to 100% so the shots read. The handle shows over Chronotif's own Settings, so tap each Shape tile and screenshot the page: the number sits inside the ring, in place of the Button's dot, and straight on the solid Tab. Crop the edge with `magick shot.png -crop 220x320+860+410` for the PR. Pick Thin line: the snapshot reads `"The thin line is too thin for a count or the Bold style."`, and Style and Show count are greyed.
- **Count carry-over.** `am force-stop app.chronotif.debug`, then with `run-as app.chronotif.debug sed -i` set `handle_look` to `2` and delete `handle_count` in `shared_prefs/chronotif.xml`. Relaunch: Style reads Subtle and Show count is checked.

## Gotchas

- The handle has no accessibility node, so it is reached only by coordinates; read its frame each run because the saved height and side persist across installs.
- The listener places the handle when it connects; `emu.sh prepare` grants the overlay first and then reconnects the listener for that reason.
- `emu.sh unlock` keeps the screen on, so Sleep's page stays up instead of timing out.
- Android's Settings app hides other apps' overlays while it's open, so the handle never shows over it (`Surface: shown=false`). Use another app as the backdrop.
- A stable `app.chronotif` on the AVD has its own handle in the same spot; `emu.sh prepare` pauses it. Check `package=app.chronotif.debug` in the frame lookup.
