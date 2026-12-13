# What's new in 0.4.0

The 0.4.0 release video, in six parts by area like the 0.2.7 parts. It shows what 0.3.0 to 0.4.0
added that no video shows yet, and nothing older. The Reddit trailer already shows the lock-screen
flashlight and camera, `define`, a typed number, currency rates and the Gestures picker, so they
aren't repeated here. Each part is silent, vertical 1080×1920, and renders to
`out/chronotif-0.4.0-N-silent.mp4`.

Unlike the 0.2.7 parts, these aren't drawn: every scene is a take recorded on the `chronotif36`
emulator, with the debug build in demo mode and the made-up apps in `poster/`. `trailer/release.html`
lays each take out under its caption, as the 0.2.7 parts do, with a title card and an end card that
points to Settings → Send feedback.

```sh
./release-frames.sh     # raw/t40/*.mp4 and *-end.png -> raw/t40/frames/<take>/
./release-render.sh     # -> out/chronotif-0.4.0-{1..6}-silent.mp4
```

`node trailer/render.mjs x.mp4 --page release.html --query part=3 --frames raw/t40/frames --stills 5,20`
writes stills to check a change.

## Parts

| Part | Length | Area | Scenes |
|---|---|---|---|
| 1 | 1:14 | The panel and App levels | Priority from a card's Preview, Quiet, Pin, a new message joining a pinned chat, the panel sliding in and counts on stacks, Card size, the 12/24-hour clock up to 112, Short weekday and month, the header turned off |
| 2 | 0:52 | The look | The Appearance styles with the live preview, Glass over the screen, Flat/Glass cards and Neutral/Tinted/Pure, the Accent colour (Settings follow it), Send feedback |
| 3 | 0:57 | The lock screen | Clock position and size with the wallpaper preview, the clock low by the thumb, tapping the top card, a player and a call at the bottom, Lock setups, the QR scanner and Video camera corners, hiding the time and date |
| 4 | 1:00 | Search | Find files, `timer 10 min`, `alarm 6:30`, the Maps, YouTube and YouTube Music rows, `1000 rub in usd`, `5000 kzt to idr`, `0.01 btc` |
| 5 | 1:02 | Actions | Making an action in Settings → Actions, the favourites row, a keyword (`w lighthouse`), Share from Chrome, an action on a handle gesture |
| 6 | 0:51 | The edge handle | The Button shape and Count → All, Opacity, the Pending colour and the New count, Home/Recents and the system gestures, the handle note, Video camera |

## Takes

Filmed on 13 Dec 2026 on a read-only `chronotif36` instance (Android 16), so everything changed for
the takes went with it at shutdown. Takes are named by part: `p-` panel, `k-` look, `l-` lock screen,
`s-` Search, `a-` Actions, `e-` edge handle. A take that ends mid-animation has a screenshot of where
it settled, `<take>-end.png`, which the edit holds. Raw takes and frames stay in `raw/t40/`, not in git.

For the takes:

- Demo mode on (`scenes.sh setup`), stock heads-up banners off
  (`settings put global heads_up_notifications_enabled 0`), and every take over the Murmur backdrop.
- Demo mode hides the phone's apps from Search, which also hides the hand-off rows, so `s-web` was
  filmed with demo mode off for that one take. The emulator has no personal data.
- The emulator's PIN was cleared for the lock-screen takes, so the view shows message text and the
  Video camera corner opens without asking to unlock (with a PIN it asks first).
- Find files searches three made-up files pushed to the emulator: `Ridge loop trail map.pdf`,
  `IMG_trail_sunrise.jpg` and `trail-lake.jpg`, drawn with ImageMagick.
- The Share take shares Wikipedia's Lighthouse article from Chrome to an Archive action
  (`https://web.archive.org/save/{url}`).

## Not in the video

- The private-tab row under the web row: the emulator's Chrome has no private-tab entry other apps
  can open, so the row doesn't show there.
- Glass and blur on a real HyperOS phone, the status-bar swipe (it needs the accessibility service,
  so it's never in the videos), Instant blur, auto-update, Settings tabs and the Support section.
- The phone-details line on the Send feedback page names the debug build; the edit covers it.
