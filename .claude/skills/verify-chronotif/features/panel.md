# Panel

The Panel lists notifications newest first. Cards that arrived since the user last checked sit under New; after the Panel closes they move to Earlier. A Conversation's messages share one stack.

## Sub-features

- `panel-open` opens the Panel from each entry point.
- `panel-new` shows unseen cards under `NEW  N`, newest first.
- `panel-stack` shows a Conversation as one card with a count badge and an `N more` chip.
- `panel-earlier` moves checked cards to `EARLIER` after the Panel closes and reopens.
- `panel-app-stack` gathers one app's neighbouring Earlier cards within 30 minutes into an App stack, with a count of its cards on the icon.
- `panel-app-stack-clear` clearing a card in an open App stack, the newest one included, leaves the rest of the stack open.
- `panel-held-order` *(Settings → Panel → General → "Keep the order while open")*: while the Panel is open, a clear leaves the other cards and stacks in place; the next open sorts by time again (ADR 0068).
- `panel-swipe-actions` *(Settings → Panel → General → "Swipe actions")*: on, each side does its picked Swipe action; the band behind a dragged card names it, or Clear where the card falls back (ADR 0069).
- `panel-stack-chats` *(Settings → Panel → General → "Stack chats from different people")*: off, one-message chats from different people (`emu.sh chat` with different conversation names) stay separate cards in Earlier; other Shell cards still stack.
- `panel-system-running` shows Android's own Running work in New when it arrives, and behind the Running pill once checked (ADR 0090).
- `panel-clear` clears a section with its `Clear` chip.
- `panel-header` shows the clock, date and gear at the top, each with a switch under Settings → Panel → Header; with all three off the header is gone.
- `panel-blur-first` shows the Backdrop's blur from the Panel's first frame, with the header and cards sliding in over it (ADR 0074).
- `panel-blur-overlay` *(no step yet: it needs a throwaway app that adds an overlay with `FLAG_DIM_BEHIND`)*: the blur stays with another app's overlay on screen, in the Panel and in Search inside it (ADR 0074).
- `panel-clock-options` sets Clock size up to 112 (shrinks to fit), Time format (System, 12-hour, 24-hour, also the lock-screen clock) and Short weekday / Short month (ADR 0057).
- `panel-card-size` *(Settings → Panel → General → "Card size")* scales the Panel's list, 80–150%, text, icons and spacing together; the header and the lock-screen view keep their size (ADR 0065).
- `panel-empty` *(no step yet)* shows "No notifications" and "You're all caught up." with nothing posted.

## How to get to it (user POV)

- Settings → Panel → General → "Open panel now".
- Swipe down on the edge handle (right edge, about 22% down the screen).
- The "Chronotif debug" Quick Settings tile.
- The "Chronotif panel" launcher shortcut (the `app.chronotif.action.OPEN_PANEL` action).

## Driving it with agent-device

Preconditions:

- Baseline from `README.md`; `DIR=$(emu.sh evidence panel)`.

- **Post.** Run `emu.sh chat maya "Maya Chen" "Maya Chen:Are you still coming tonight?" "Maya Chen:I saved you a seat"`, then `emu.sh post parcel "Your parcel is out for delivery" "Parcel update"`. Each prints `posted …`.
- **Reach Settings → Panel.** Run `$AD snapshot -i`. If it lists `"Open panel now"`, the Panel page is already showing. Otherwise press `"Sections"` if it's there (back to the section list), then the list row `[group] "Panel"` by its ref, and check the next snapshot lists `"Open panel now"`.
- **Open from Settings.** Run `$AD press 'text="Open panel now"'`. The snapshot shows `"NEW 2"`, then `"Parcel update, now, …"` above `"Maya Chen, now, I saved you a seat"`, and a `"1 more"` chip. Save `01-new` (snapshot and screenshot).
- **Earlier.** Run `$AD back --settle`, then `$AD press 'text="Open panel now"'`. The header reads `"EARLIER"` with a `"Clear"` chip, and the same two cards keep their order. Save `02-earlier`.
- **New over Earlier.** With the Panel open, run `emu.sh post coffee "Your order is ready" "Coffee"`. The header group reads `"NEW 1, EARLIER"`, Coffee sits above Parcel and Maya. Save `03-arrival`.
- **Handle entry.** Run `$AD back --settle`, `$AD home`, then `$AD swipe 1050 520 1050 900` (the handle's frame, see `edge-handle.md`). The Panel opens over the launcher under `"EARLIER"`: Coffee and Parcel, both from Shell and minutes apart, join one App stack (`"Coffee, now, …"` with a `"2"` count badge and a `"1 more"` chip), and Maya's Conversation stays its own stack. Save `04-handle`.
- **Clear in an open stack.** Post three Shell cards a second apart (`emu.sh post m1 "Lunch on Friday" "Leo Martin"`, then `m2 "Trip photos" "Maya Chen"`, then `m3 "Re: Lunch" "Leo Martin"`, each one mail as Gmail posts it), open the Panel, close it and open it again: under `"EARLIER"` they form one App stack, `"Leo Martin, now, Re: Lunch"` with `"2 more"`. Tap it: `"Show less"` and the three cards show. Swipe the top card from x 300 to 1000 at its height: `"Show less"` stays, with Trip photos and Lunch on Friday under it. Save `05-stack-open`, `06-stack-after-clear`.
- **Held order.** Post `emu.sh chat leo "Leo Martin" "Leo Martin:Lunch at 1?"`, then `emu.sh post parcel "Out for delivery" "Parcel update"`, then repost the chat with a second message `emu.sh chat leo "Leo Martin" "Leo Martin:Lunch at 1?" "Leo Martin:Or 2?"`. Open the Panel, close it, open it again: under `"EARLIER"` Leo's chat (`"Or 2?"`) sits above Parcel. Tap the chat to open its stack and swipe `"Or 2?"` away: the chat (`"Lunch at 1?"`) stays above Parcel. Close and open the Panel: Parcel is now above the chat. Save `07-held`, `08-resorted`.
- **Swipe actions.** In Settings → Panel → General, turn on `"Swipe actions"`, press `"Snooze"` under Swipe left and `"Mark as read"` under Swipe right (check `[selected]` on each; a first tap can miss). Install the Murmur and Parcelly demo apps (`website/video/README.md`), grant them `POST_NOTIFICATIONS`, and post a Murmur chat (`--es do msg`; its chats carry a tagged Mark as read button) and a Parcelly note (`--es do note`). Open the Panel. agent-device can't hold a drag, so hold one with `adb -s <serial> shell "input motionevent DOWN 200 <y>; for x in 240 300 360 420 480 520; do input motionevent MOVE \$x <y>; done"`, take `adb exec-out screencap -p`, then `input motionevent UP 520 <y>`. Over the chat the band reads `Mark as read`; over the Parcelly note `Clear`; dragging left (start at 900, move down to 580) `Snooze 1 h`. The injected release counts as a fling, so each runs: the chat leaves Android's list (`cmd notification list`) and the note shows under `Snoozed notifications` in `dumpsys notification`, an hour out. Save `09-band-read`, `10-band-clear`, `11-band-snooze`.
- **Slow Mark as read.** With Swipe right still on Mark as read, post four Murmur chats shaped like WhatsApp's, each with `--ei readafter 2500 --ez summary true` (its Mark as read cancels the chat 2.5 s later, as WhatsApp's does, under a group summary) and `--ei ago` 20, 15, 10 and 5. Open the Panel, close it and open it again: under `"EARLIER"` they form one Murmur App stack; tap it. Swipe the second card right (`input motionevent` DOWN 200 → UP 900 at its height) and take `screencap` every half second: the cards below close up at once, while `cmd notification list` still lists the chat for about 2.5 s. With `--ei readafter 60000` the chat comes back after 10 seconds, in its place in the stack. Save `12-read-slow`, `13-read-back`.
- **Clear.** Run `$AD press 'text="Clear"'`. Only the header and the `"2 running"` pill stay, and `adb -s <serial> shell cmd notification list` no longer lists `com.android.shell`. Save `05-cleared`.
- **System Running.** The AVD has no USB, so use the stable app's "displaying over other apps" warning, which Android System posts: after `emu.sh install`, post a card, then `adb -s <serial> shell appops set app.chronotif SYSTEM_ALERT_WINDOW allow` and `cmd notification allow_listener app.chronotif/app.chronotif.ListenerService`. Open the Panel: `"Chronotif is displaying over other apps"` sits at the top of `"NEW"`; the debug build's own warning and `"Serial console enabled"` stay in `"2 running"`. Close and open it: the warning is behind `"3 running"`. Save `14-system-new`, `15-system-checked`; `emu.sh prepare` pauses the stable app again. Screen recording from Quick Settings also posts one, but it hangs System UI on the AVD.
- **Blur first.** The AVD renders window blur. Over the launcher (Android Settings hides other apps' overlays, so the Panel never shows over it), record with the emulator's own recorder, because a recording made inside the guest can hide a late blur: `adb -s <serial> emu screenrecord start --time-limit 10 <file>.webm`, then `adb -s <serial> shell am start -n app.chronotif.debug/app.chronotif.ui.OpenPanelActivity`, then `adb -s <serial> emu screenrecord stop`. Split it with `ffmpeg -i <file>.webm -fps_mode passthrough f%04d.png`. Every frame that shows the clock or a card shows the screen behind already blurred. Open it once before recording: the first open after an install is slow on the AVD. Save the frames as `08-blur-first`.
- **Header.** In Settings → Panel, press the `"Header"` Tab chip, then the switch row `"Date"`. Show weekday, Show year, Short weekday, Short month and Date position leave the page. Open the Panel: the clock and the `"Open settings"` gear show, no date. Save `06-no-date`. Back in Header, turn off `"Clock"` and `"Settings button"`, and open the Panel: the first card sits right under the status bar. Save `07-no-header`. Turn the three back on.
- **Clock options.** In Settings → Panel → Header, drag Clock size to the end (`"Clock size: 112"`) and open the Panel: the clock fills the header's width, shrunk to fit with nothing cut off, and the date sits under it. Rotate to landscape (`adb -s <serial> shell settings put system user_rotation 1` with auto-rotate off) and open it again: full size, nothing cut. Save `08-clock-112`, `09-clock-112-land`. Under Time format press `"24-hour"`, then `"12-hour"`: the Panel clock reads 18:30 then 6:30 at that hour, and so does the lock-screen clock and its preview. Turn on `"Short weekday"` alone, then `"Short month"` alone: the date reads `"Sat, 13 December"` then `"Saturday, 13 Dec"` (en-GB order; en-US puts the month first). Save `10-24h`, `11-12h`, `12-short-weekday`, `13-short-month`.
- **Card size.** Post a chat and a plain card. In Settings → Panel → General, tap the `"Card size: 100%"` bar at its start (80%), open the Panel and save `09-card-80`; back, tap it at its end (`"Card size: 150%"`) and save `10-card-150`: the same cards, bigger, the header unchanged, titles on one line. With `adb -s <serial> shell settings put system font_scale 1.3`, open it again and save `11-card-150-font-130`, then put `font_scale` back to 1.0 and Card size back to 100%.

## Gotchas

- Settings opens on the section list, or on a page another screen sent it to. Check the snapshot after each Settings step.
- The Panel is an overlay window, so agent-device reports "A system surface … covers the app"; the snapshot still lists the Panel's nodes. After Clear it can also report that the tap "escaped the app" to the launcher, because the launcher is the activity underneath. Trust the snapshot and screenshot.
- New depends on when the Panel last closed. Post, then open; opening first marks everything already present as checked.
- Every card `emu.sh` posts comes from the one app Shell, so any two of them in Earlier within 30 minutes form an App stack. To show several apps' cards side by side, use the demo apps in `website/video/poster/` (`website/video/README.md`).
