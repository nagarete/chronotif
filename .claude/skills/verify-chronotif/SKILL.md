---
name: verify-chronotif
description: Prove a visible Chronotif change (Panel, Search, lock-screen view, edge handle, Settings) by driving the debug build on the chronotif36 Android emulator and capturing screenshots. Use before filing any PR that changes what the user sees, or when asked to run, check or screenshot Chronotif.
---

# Verify Chronotif on the emulator

Drive the debug build (`app.chronotif.debug`) on the AVD `chronotif36` (Pixel 7, API 36) the way a user does, and keep screenshots as proof. The feature recipes are in [`features/`](features/README.md); read its README, then the file for the feature your change touches.

Two tools split the work:

- **agent-device**, the command T3's `device_open` returns, does every UI action: launch, tap, text, Back, Home, snapshot, screenshot. The user watches it in the Device panel.
- **`scripts/emu.sh`** does what agent-device can't: boot, unlock, install, permissions, posting notifications, logs, teardown. It targets the emulator by AVD name and never touches a physical device. The user's own phone may be on adb over Wi-Fi: any adb you type by hand takes `-s <serial>` from `emu.sh serial`.

## Launch

Run one verification at a time per machine: `emu.sh` keeps its state (the emulator's pid, the paused panels) in `~/.local/state/chronotif-verify/`, and `cleanup` shuts down whatever emulator `emu.sh boot` started. Every step below writes `emu.sh` for `.claude/skills/verify-chronotif/scripts/emu.sh`, run from the repo root; set `EMU=.claude/skills/verify-chronotif/scripts/emu.sh` and call `$EMU`.

1. `emu.sh boot`. Starts `chronotif36` with `-no-snapshot-save` (software GPU when a `llama-server` is running; leave that server alone) and waits for `sys.boot_completed`. Prints `booted: emulator-5554 (pid N)`, or `already running: …` when another session booted it.
2. Load the device tools with ToolSearch `select:mcp__t3-code__device_list,mcp__t3-code__device_open,mcp__t3-code__device_screenshot,mcp__t3-code__device_close`. Call `device_list`, then `device_open` with `hostId: "local"` and `deviceId: "chronotif36"`. Keep the returned agent-device path; below it is written `$AD`. Boot with `emu.sh boot` first: `device_open` on a cold AVD times out on this machine.
3. `emu.sh unlock`. Wakes the screen, keeps it on (`svc power stayon true`) and enters the AVD's PIN `1234`, retrying while the keyguard is slow to leave just after boot. Ends on `unlocked: emulator-5554`. Until the PIN is entered the user is `RUNNING_LOCKED` and agent-device can't launch any app.
4. `emu.sh install`. Builds `assembleDebug` (needs `JAVA_HOME=/tmp/chronotif-jdk`; `ANDROID_HOME` defaults to `~/.local/opt/android-sdk`), installs it, then runs `emu.sh prepare`: grants Display over other apps, reconnects the notification listener, and pauses the other panels on the AVD (stable `app.chronotif`, `dev.chrono.shade`) so their edge handles and lock views stay out of the way. Pass `--no-build` to install the APK already in `app/build/outputs/apk/debug/`.
5. `$AD open app.chronotif.debug --foreground`. Ready when the snapshot shows the Settings page with `"Search settings"` and the switch `"Chronotif is on, …" [checked]`.

## Doctor

`emu.sh doctor` is read-only. Run it after launch and whenever something looks off. It passes (exit 0) when no line reads `FAIL`:

```
ok   emulator emulator-5554 (chronotif36)
ok   boot completed
ok   app.chronotif.debug installed (versionName=0.3.5-debug)
info installed 2026-12-10 10:00:24; local apk built 2026-12-10 10:00:13
ok   listener connected
ok   display over other apps
ok   screen awake
ok   unlocked
```

An install time older than the local APK means the emulator runs a stale build: `emu.sh install --no-build`. Each `FAIL` line names its fix.

## Drive

- Start a recipe from `features/<feature>.md`. Post its notifications with `emu.sh chat` (a Conversation) and `emu.sh post` (a plain card). Both come from the app "Shell"; reposting a tag replaces that card.
- Act by text: `$AD press 'text="Open panel now"' --settle` taps and prints the diff; `$AD find text "…"` taps the first node containing the text. Take refs (`@e12`) from `$AD snapshot -i` when text repeats. Coordinates only for the edge handle, which has no accessibility node.
- `$AD back --settle` closes the Panel, Search and Settings pages. `$AD home` goes to the launcher.
- Confirm a state with the snapshot text (`"NEW 2"`, `"EARLIER"`, `"12*3, = 36, Tap to copy"`), then screenshot it.
- `emu.sh logs [N]` prints the last N lines of the `Chronotif` log tag and crashes. The lock view logs `lock? enabled=… mode=… connected=… locked=… system=… busy=… new=…` each time it decides; every condition must hold for it to show.

## Evidence

1. `DIR=$(emu.sh evidence <feature>)` creates `~/.local/share/chronotif-verify/<timestamp>-<feature>/`, outside the repo and the worktree, so it outlives both.
2. For every step that proves something: `$AD snapshot -i > "$DIR/NN-step.txt"` and `$AD screenshot "$DIR/NN-step.png"`. Keep the shot before the action as well as after it: New then Earlier, an empty Search then its answer.
3. Name the feature and sub-feature IDs from the recipe beside each shot in the PR's Verification section.

Proof drives the real user path: the button, the handle, the tile. `am start` on an exported action proves the action, not the button; say which path you used. A sub-feature you couldn't reach is reported as not verified, with the reason, rather than proven through a different path.

## Cleanup

`emu.sh cleanup` gives the paused panels back their listener and overlay, turns `stayon` off, and shuts down the emulator only when `emu.sh boot` started it (the recorded pid must still be this AVD's emulator). An emulator that was already running when you booted stays running. With `-no-snapshot-save`, the posted notifications and settings changes are gone after shutdown. Then `device_close` with `shutdown: false`. The evidence directory stays; check `ls "$DIR"` after cleanup. Run cleanup after a failed attempt too.

## Gotchas

- **Phone-only.** These stay on the user's HyperOS phone (Poco, 17T Pro), because the emulator runs stock Android:
  - the listener reconnect after `adb install` (`cmd notification disallow_listener` then `allow_listener`), which MIUI/HyperOS needs and the emulator doesn't show;
  - system bars and gesture navigation: HyperOS status and navigation bars, Back over home, the HyperOS Sidebar, the status-bar swipe as HyperOS routes it (the AVD's Android 16 always takes the swipe, see `features/status-bar-swipe.md`);
  - face unlock, and the timing of any biometric unlock: the AVD has no face sensor and its fingerprint is slow, while HyperOS can finish a face unlock before the screen turns on. A change that depends on this starts as a debug build with logging on the phone, before any settings UI or ADR;
  - other OEM behaviour: the fingerprint sensor position (Fit), Xiaomi permissions, HyperOS Settings search.
- The AVD has PIN `1234`, so `isDeviceSecure` is true and the lock-screen view hides message text. The PIN also blocks app launch after every boot; `emu.sh unlock` handles it.
- `svc power stayon true` keeps the screen on, so Sleep's black page never times out on its own during a run.
- The first agent-device snapshot after boot installs a helper app and can time out once; run it again.
- `emu.sh post` and `chat` cards all come from the one app "Shell", so in Earlier they gather into App stacks. Cards from several apps need the demo apps in `website/video/poster/` (see `website/video/README.md`). Text with an apostrophe breaks `emu.sh post`'s quoting.
- Post the way the real app does when the shot shows stacking or grouping: Google Messages keeps one notification per chat and updates it, Gmail posts one per mail. Several separate notifications from one sender, taking turns with another, show a stack no real phone has. Name the real app the data imitates beside the shot.
- Android's own running notifications show as a `"2 running"` pill in the Panel. That pill is expected.
