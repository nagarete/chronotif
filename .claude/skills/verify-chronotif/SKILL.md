---
name: verify-chronotif
description: Prove a visible Chronotif change (Panel, Search, lock-screen view, edge handle, Settings) by driving the debug build on the chronotif36 Android emulator and capturing screenshots. Use before filing any PR that changes what the user sees, or when asked to run, check or screenshot Chronotif.
---

# Verify Chronotif on the emulator

Drive the debug build (`app.chronotif.debug`) on the AVD `chronotif36` (Pixel 7, API 36) the way a user does, and keep screenshots as proof. The feature recipes are in [`features/`](features/README.md); read its README, then the file for the feature your change touches.

Two tools split the work:

- **agent-device**, the command T3's `device_open` returns, does every UI action: launch, tap, text, Back, Home, snapshot, screenshot. The user watches it in the Device panel.
- **`scripts/emu.sh`** does what agent-device can't: boot, unlock, install, permissions, posting notifications, logs, teardown. It targets only the instance its own worktree booted, or the shared instance named by `EMU_SERIAL`, and never touches a physical device. The user's own phone may be on adb over Wi-Fi: any adb you type by hand takes `-s <serial>` from `emu.sh serial`.

## Launch

Each worktree runs its own instance of `chronotif36`, so parallel threads verify at the same time without sharing an install. `emu.sh boot` starts the instance with `-read-only` on the first free console port (5554, 5556, …) and keeps its port, pid and log in `~/.local/state/chronotif-verify/<worktree>-<hash>/`. Every other command targets that instance only. `-read-only` sends the run's writes to a temporary overlay: whatever the run installs, posts or changes is gone at shutdown, and the next boot starts from the AVD's saved state.

Every step below writes `emu.sh` for `.claude/skills/verify-chronotif/scripts/emu.sh`, run from the worktree's root; set `EMU=.claude/skills/verify-chronotif/scripts/emu.sh` and call `$EMU`.

1. `emu.sh boot`. Starts this worktree's instance, drawing on an NVIDIA GPU when there is one (in software when a model server holds the GPU: a `llama-server`, or any process with 2 GB or more of video memory; leave that server alone) and waits for `sys.boot_completed`. Prints `booted: emulator-5556 (pid N, worktree …)`, or `already running: …` when this worktree's instance is up. It refuses to start when less than 5 GB of RAM is free; `emu.sh instances` then lists what is running and in which worktree.
2. `emu.sh serial` prints the instance's serial, such as `emulator-5556`. Load the device tools with ToolSearch `select:mcp__t3-code__device_list,mcp__t3-code__device_open,mcp__t3-code__device_screenshot,mcp__t3-code__device_close`. Call `device_list`, then `device_open` with `hostId: "local"` and `deviceId` set to that serial. Keep the returned agent-device path; below it is written `$AD`. It carries `--serial`, so it drives this instance only. A booted instance is listed by its serial, never as `chronotif36`: `device_open` with the AVD name fails while instances run, and on a cold AVD it would boot a writable instance outside `emu.sh`. Always boot with `emu.sh boot`.
3. `emu.sh unlock`. Wakes the screen, keeps it on (`svc power stayon true`) and enters the AVD's PIN `1234`, retrying while the keyguard is slow to leave just after boot. Ends on `unlocked: emulator-5556`. Until the PIN is entered the user is `RUNNING_LOCKED` and agent-device can't launch any app.
4. `emu.sh install`. Builds `assembleDebug` in this worktree (needs `JAVA_HOME=/tmp/chronotif-jdk`; `ANDROID_HOME` defaults to `~/.local/opt/android-sdk`), installs it, then runs `emu.sh prepare`: grants Display over other apps, reconnects the notification listener, and pauses the other panels on the AVD (stable `app.chronotif`, `dev.chrono.shade`) so their edge handles and lock views stay out of the way. Pass `--no-build` to install the APK already in `app/build/outputs/apk/debug/`.
5. `$AD open app.chronotif.debug`. Ready when the snapshot shows the Settings page with `"Search settings"` and the switch `"Chronotif is on, …" [checked]`.

## When an orchestrator assigned you an emulator

When an orchestrating thread runs several items at once, it boots one or two instances itself and hands them out with `~/.agents/skills/orchestrate/scripts/slot` (written `slot` below). Without an orchestrator, use the per-worktree flow above.

1. Skip `emu.sh boot`. `export EMU_SERIAL=$(slot take)` waits for a free instance and prints its serial, such as `emulator-5554`. With `EMU_SERIAL` set, every `emu.sh` command targets that instance, and refuses unless it is an online `chronotif36` emulator.
2. `device_open` with that serial, then `emu.sh unlock` and `emu.sh install` as in Launch. Wrap every Gradle build in `slot build`: `slot build ./gradlew -q assembleDebug`, then `emu.sh install --no-build`.
3. The instance keeps what the previous thread left, because it is read-only only per boot. The first `install` or `prepare` from this worktree resets it: it clears the debug app's data and runtime permissions (the install stays) and grants back what the AVD's install holds: Notifications, Display over other apps and Notification access, so the app opens on Settings with both permission rows allowed. Contacts, calendar and media stay ungranted, as on a fresh instance. It also removes Shell's cards, turns Do Not Disturb off and puts back the device settings in `emu.sh`'s `DEFAULTS` list, such as `font_scale`, rotation, `lock_screen_allow_private_notifications` and the accessibility service. Later installs from the same worktree keep your changes; `emu.sh doctor` names the worktree that prepared the instance last.
4. Drive and collect evidence as below.
5. When the screenshots are taken: `emu.sh reset`, then `slot give $EMU_SERIAL`, then `device_close` with `shutdown: false`. `reset` undoes only what is in `DEFAULTS`, plus the app's data, runtime permissions and its storage and install-packages appops. Set back by hand anything else you changed outside the app (a wallpaper, a file in `/sdcard`, another app's state), and add a row to `DEFAULTS` when a recipe starts changing another setting.

`emu.sh cleanup` and `boot` refuse a shared instance: the orchestrator owns it and shuts it down. `emu.sh cleanup --gone` leaves running any instance listed in the orchestrator's `~/.local/state/orchestrate/envs`, even when the worktree that booted it is gone. If it is down or misbehaving, `slot give` it and tell the orchestrator instead of rebooting it.

**How many at once.** An instance holds about 4.5 GB of RAM once the app runs (the AVD's 2 GB plus the emulator), takes about two cores while booting and under a tenth of a core idle. On this machine (32 GB, 12 cores, about 14 GB used by the desktop) that makes three instances at once the practical limit, and two while a model server runs (an estimate: the model server's own RAM use was not measured beside them). `boot`'s 5 GB free-RAM check enforces it either way (override with `MIN_FREE_MB`).

## Doctor

`emu.sh doctor` is read-only. Run it after launch and whenever something looks off. It passes (exit 0) when no line reads `FAIL`:

```
ok   emulator emulator-5556 (chronotif36, pid 1139815, this worktree's instance)
info worktree /home/…/worktrees/chronotif/feat-something
ok   boot completed
ok   app.chronotif.debug installed (versionName=0.3.5-debug)
info installed 2026-12-10 10:00:24; local apk built 2026-12-10 10:00:13
ok   listener connected
ok   display over other apps
ok   screen awake
ok   unlocked
```

The `emulator` and `worktree` lines name the instance this worktree drives; another worktree's doctor shows its own. An install time older than the local APK means the emulator runs a stale build: `emu.sh install --no-build`. Each `FAIL` line names its fix.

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

On a shared instance, see "When an orchestrator assigned you an emulator" instead. `emu.sh cleanup` shuts down this worktree's instance and nothing else; other worktrees' instances keep running. Because the instance is read-only, the posted notifications, the install, the paused panels and `stayon` all go with it. Then `device_close` with `shutdown: false`. The evidence directory stays; check `ls "$DIR"` after cleanup. Run cleanup after a failed attempt too, and before the thread ends: a running instance holds 4.5 GB.

`emu.sh instances` lists every running instance with its worktree, marks one whose worktree was deleted `(worktree gone)`, and shows emulators `emu.sh` didn't start. `emu.sh cleanup --gone` shuts down only the instances of deleted worktrees.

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
