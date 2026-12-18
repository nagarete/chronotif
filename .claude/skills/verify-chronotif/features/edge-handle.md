# Edge handle

The edge handle is a small tab on the screen edge that opens Chronotif from any app. Each gesture on it runs the action picked for it in Settings → Edge handle → Gestures.

## Sub-features

- `handle-show` places the handle on the right edge, about 22% down, once Display over other apps is allowed.
- `handle-tap` runs Tap's action (Search on a new install).
- `handle-swipe-down` runs Swipe down's action (Panel).
- `handle-swipe-in` runs Swipe inward's action (Search).
- `handle-hold` runs Hold's action (Sleep: a black page that lets the screen time out).
- `handle-home-play` runs Home and Play/pause, which need nothing more.
- `handle-system` runs the System actions (Recents, Back, Screenshot, Quick Settings, Lock screen, Power menu, Split screen, Cut, Copy, Paste, Select all) with the status-bar swipe's service on, and a Handle note without it. The gesture picker shows them in their own group, *With the status-bar swipe*, dimmed while the service is off.
- `handle-edit` runs the Edit actions (Cut, Copy, Paste, Select all) on the text field in use, through the service's input method, which is on only while a gesture is set to one (ADR 0077).
- `handle-note` slides a Handle note out of the handle when an action can't run (ADR 0056): no status-bar swipe, Split screen refused, Play/pause with nothing to play, QR scanner without Lens.
- `handle-move` moves the handle by hold-and-drag; it snaps to the nearer side. *(no step yet)*
- `handle-rotate` keeps the handle's height through a turn to landscape and back, and hides it in landscape while Placement → Hide in landscape is on (the default).
- `handle-look` changes Shape, Style, Side and Opacity from the Look and Placement Tabs. *(no step yet for Side)*
- `handle-count` draws a number on the handle as Look → Count sets it (Off, New, All), in Subtle or Bold; the thin line greys out Style and Count (ADR 0045, ADR 0055).
- `handle-colour-own` makes any of the three colours with *Your own colour* at the end of its row: the colour picker, whose Hex code field keeps any code as typed (ADR 0067).
- `handle-pending` shows what is Pending: on Count All the Pending count while nothing is New, and the handle takes Colour → When something is pending while anything is Pending (ADR 0055).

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
- **Picking.** In Settings → Edge handle → Gestures, tap a gesture's row, snapshot, and tap the action's `[group]` ref without `--settle` (with it, the second tap can land on the Edge handle switch behind the closed sheet and turn the handle off). A snapshot can scroll the sheet down to the apps, so take the sheet's screenshot before its snapshot. The sheet lists the plain actions, then *With the status-bar swipe* and its line (*…which it isn't now.* while the service is off), then Apps; the whole sheet scrolls as one, and Search apps filters the list below it.
- **System action, service off.** Set Swipe up to *Screenshot*, open the Clock app and run `$AD swipe 1050 600 1050 250`; screenshot within two seconds to catch the Handle note *Screenshot needs the status-bar swipe* beside the handle. It needs no notification permission. `dumpsys window windows | grep 'Chronotif handle note'` finds its window while it shows; it's gone about 3 s later. *Lock screen* shows *Lock screen needs the status-bar swipe* the same way, and `topResumedActivity` stays `DeskClock`, not `SleepActivity`.
- **System actions, service on.** Turn the service on as in `status-bar-swipe.md` (`--relaunch` or `force-stop` turns it off again; set it back after). `emu.sh prepare` leaves it on, so check `settings get secure enabled_accessibility_services` before a service-off step too. In the Clock app: *Screenshot* writes `/sdcard/Pictures/Screenshots/Screenshot_*.png` without the handle in it, and the handle's `dumpsys window` entry reads `alpha=0.0` for about 1.5 s. *Quick Settings* makes `mCurrentFocus` the `NotificationShade` (collapse with `cmd statusbar collapse`). *Power menu* makes it `ActionsDialog`. *Lock screen* turns the display off even with `stayon` set: `dumpsys power | grep mWakefulness=` reads `Dozing` or `Asleep`, `dumpsys window | grep mDreamingLockscreen` reads `true`, and `last_check` in `shared_prefs/chronotif.xml` (`run-as app.chronotif.debug cat`) is what it was before, since locking isn't a check. Read it before `emu.sh unlock`: waking to the lock-screen view and unlocking is a check. *Recents* shows the overview. *Back* from Clock's Settings screen returns `topResumedActivity` to `DeskClock`. *Split screen*: Android 16 logs `SystemActionPerformer: Invalid action id: 7`, so Recents opens with the note *This phone splits the screen from Recents*.
- **Edit actions.** Service on. Set Double-tap to *Copy*, Hold to *Paste*, Swipe up to *Select all* and Swipe inward to *Cut*. In Contacts → Create contact, tap First name and `$AD type "Maya Chen"` (`fill` fails there). Gestures by adb input, since a double tap needs two taps within ~300 ms: double-tap `input tap 1050 568` twice 0.1 s apart. Double-tap with the cursor at the end: note *Select some text first*. Swipe up: the name is highlighted. Double-tap: Android's clipboard preview shows the name. Tap Last name (540 1207) and `input swipe 1050 568 1050 568 800`: the name is pasted. Back in First name, Select all then swipe inward (`input swipe 1050 568 800 568 150`): the field empties. Google Messages' compose field (a Compose field) behaves the same. On the home screen: *Tap a text field first*; with the service off: *Select all needs the status-bar swipe*. `dumpsys input_method | grep -c mAccessibilityInputMethodSession` reads 1 after focusing a field while a gesture is set to an Edit action, and 0 after setting them all back and focusing again.
- **Home and Play/pause.** *Home* from Clock makes `topResumedActivity` the launcher. For Play/pause, serve a looping tone page from the host (`python3 -m http.server 8765` with an `<audio controls loop>` page, then `adb -s <serial> reverse tcp:8765 tcp:8765`), open it in Chrome and tap play; each Play/pause gesture flips `dumpsys media_session`'s `state=PlaybackState {state=PLAYING` to `PAUSED` and back. With nothing playing (fresh boot, no player), Play/pause shows the note *Nothing to play* about 1.2 s after the gesture.
- **QR scanner without Lens.** `adb -s <serial> shell pm disable-user com.google.android.googlequicksearchbox` (the AVD has no Lens app), set a gesture to *QR scanner* and run it: the note *QR scanner needs Google Lens. Tap to get it* shows; tapping it opens the Play Store. `pm enable` it again after.
- **Rotate.** Open an app that turns, such as `$AD open com.google.android.contacts --relaunch`, not Android Settings. Lock the rotation with `adb -s <serial> shell settings put system accelerometer_rotation 0`, then set `user_rotation` to `0`, `1`, `0`, waiting 3 s after each. At each step, read the frame and screenshot it. With Hide in landscape off, the default handle is at y 495 in portrait, at `[2326,205][2400,352]` in landscape, and back at y 495 in portrait. With it on, the landscape `mAttrs` show `alpha=0.0`. Set `accelerometer_rotation` back to `1` at the end.
- **Look.** In Settings → Edge handle → Look, pick a Shape; take a screenshot of the edge with `$AD screenshot` and compare the handle's frame from `dumpsys` before and after.
- **Count.** Post three cards with `emu.sh post`. In Look, pick Bold, pick Count → New (`[text] "New" [selected]`) and drag Opacity to 100% so the shots read. The handle shows over Chronotif's own Settings, so tap each Shape tile and screenshot the page: the number sits inside the ring, in place of the Button's dot, and straight on the solid Tab. Crop the edge with `magick shot.png -crop 220x320+860+410` for the PR. Pick Thin line: the snapshot reads `"The thin line is too thin for a count or the Bold style."`, and Style and Count are greyed.
- **Count carry-over.** `am force-stop app.chronotif.debug`, then with `run-as app.chronotif.debug sed -i` set `handle_look` to `2` and delete `handle_count_mode` in `shared_prefs/chronotif.xml`. Relaunch: Style reads Subtle and Count reads New.
- **Own colour.** In Settings → Edge handle, press the `"Colour"` Tab chip, then the last swatch under Usual colour, `"Your own colour"`. The dialog `"Pick a colour"` shows the `"Colour wheel"`, Shade and `"Hex code"` with a round swatch beside it. Drag on the wheel: the swatch and the code follow (save `NN-own-wheel`). Fill the Hex code field with `FF2D55` and press `"Use colour"`: the handle turns pink and the swatch shows a pink dot, `[selected]`. Under *When something is new*, do the same with `00C7BE`, then post a card: the handle lights teal. Open Your own colour again: the field reads `#FF2D55`. Save `NN-own-usual`, `NN-own-new`.
- **Pending.** Clear what's listed first: Chronotif's own update notice is snoozed with `adb -s <serial> shell "cmd notification snooze --for 86400000 '<key>'"`, its key from `dumpsys notification`. Pick Count → All. With nothing listed the handle shows no number. Post three cards: it lights in the New colour with `3`. Swipe down on the handle to open the Panel (`"NEW 3"`), wait 2 s and go Back: the handle shows a grey `3`, the Pending count. In Colour, pick Orange under *When something is pending* (`[group] "Orange" [selected]`, the second Orange): the handle turns orange. Post one more: it shows `1` in the New colour. Tap each Shape tile at each step and crop the edge as above. With *When something is new* on Don't change and Count on All, the Count note adds `"With the New colour on Don't change, …"`.

## Gotchas

- The handle has no accessibility node, so it is reached only by coordinates; read its frame each run because the saved height and side persist across installs.
- The listener places the handle when it connects; `emu.sh prepare` grants the overlay first and then reconnects the listener for that reason.
- `emu.sh unlock` keeps the screen on, so Sleep's page stays up instead of timing out.
- Android's Settings app hides other apps' overlays while it's open, so the handle never shows over it (`Surface: shown=false`). Use another app as the backdrop.
- A stable `app.chronotif` on the AVD has its own handle in the same spot; `emu.sh prepare` pauses it. Check `package=app.chronotif.debug` in the frame lookup.
