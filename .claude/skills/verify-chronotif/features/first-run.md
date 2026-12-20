# First run

The pages a new install opens on before Settings (ADR 0083): Welcome with See it, Notification access (with the restricted-settings steps for an install from a file), Display over other apps, Done with the Auto-update and Usage data notices. Proven end to end on chronotif36 on 2026-12-20.

## Sub-features

- FR1 Welcome, and See it opens the Panel with sample cards (Maya Chen, Parcelly, Daybook, Fernbank, Stride) and a note; its Set it up returns to the Notification access page.
- FR2 Notification access, with three numbered steps and Open App info when the install came from a file.
- FR3 Display over other apps, with "find Chronotif in the list".
- FR4 Done: Auto-update and Usage data switches, Open the panel opens the real Panel over Settings.
- FR5 Skip setup and Not now; Settings → General → First run replays it.

## How to get to it (user POV)

Download the APK, tap it in Files, Install, Open. The first screen is Welcome.

## Driving it with agent-device

Preconditions: a shared or own instance; the debug APK built. `emu.sh install` grants Notification access, so it skips First run: install from Files instead.

1. `adb -s $S uninstall app.chronotif.debug; adb -s $S push app/build/outputs/apk/debug/app-debug.apk /sdcard/Download/chronotif-debug.apk`. `dumpsys package app.chronotif.debug | grep packageSource` reads 3 (local file) after step 2.
2. `$AD open com.google.android.documentsui --relaunch`, `$AD find text "chronotif-debug.apk"`, `$AD find text "Install"`, then `$AD find text "Open"` → the snapshot reads "Your notifications in one list…" with "See it" and "Set it up". (FR1)
3. `$AD find text "See it"` → "NEW 3, EARLIER", "Maya Chen…" and "These notifications are made up…". `$AD find text "Set it up"` → the Notification access page with "Open App info". (FR1, FR2)
4. `Allow` → Android's listener page reads "Controlled by Restricted Setting"; tap it → "App was denied access", Close, Back. `Open App info` → "More options" → "Allow restricted settings" → PIN 1234 → Back. `Allow` again → the switch works → Allow → Back lands on Display over other apps. (FR2, FR3)
5. `Allow` → the list; "Chronotif debug" → the switch; Back twice → "All set" with both notices. `Open the panel` → the real Panel; Back → Settings' section list. (FR4)

## Gotchas

- `adb install` comes through a session installer, so the restricted-settings steps don't show; only a Files install does.
- The ⋮ entry "Allow restricted settings" only appears after the blocked dialog was seen once.
- After the run: delete `/sdcard/Download/chronotif-debug.apk`, `emu.sh reset`, then `emu.sh install --no-build` so the next thread finds the usual install.
