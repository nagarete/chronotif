# Usage data records setup steps

Of 234 installs that sent `usage_data_on`, only 42 ever sent a `daily`. Usage data (ADR 0016) sends `usage_data_on` at first launch, before any permission, and then nothing until the next day's batch, so it can't show which setup step people stop at. Emulator test runs and app-store scanners also send `usage_data_on`, and those numbers can't be told apart from real phones.

- **One `setup_step` event per step, sent when it happens.** The steps are `listener_granted`, `overlay_granted`, `restricted_blocked`, `all_set`, `handle_shown`, `tutorial_done` (one per Tutorial part, with `part`) and `first_panel_open` (with `from`), plus First run's pages (ADR 0083): `welcome`, `see_it`, `restricted_guide_shown`, `xiaomi`, `done` and `skipped`. Each step goes into a queue and is sent at once, with the same batch, retry and off-switch rules as other events. Each is sent once per install.
- **`secs` counts from first open, and only a fresh install sends setup steps.** Chronotif's very first start saves the time, whatever the Usage data switch says, when Android reports the app was never updated (`firstInstallTime == lastUpdateTime`). An update from an older version saves "not new" instead. The first Usage data install takes that time; turning Usage data off and on again makes an install that sends none. Otherwise an old install would report steps it took months ago as new, with `secs` near 0.
- **`restricted_blocked` fires on Android 13+ when someone comes back from the Notification access page still without access, on an install that no store made.** Android doesn't say whether restricted settings were what stopped them: the `access_restricted_settings` app op can't be read by the app itself (it needs `MANAGE_APPOPS`; tried on Android 16). `install_source` comes closest: `local_file` and `downloaded_file` are the installs Android restricts, while an `other` install was more likely just backed out of.
- **`from` names where the first Panel open started:** `handle`, `tile`, `status_bar`, `settings` (the Open panel button), `shortcut` (the Open panel launcher entry), `tutorial`, `lock` or `other`. Opens while the Tutorial runs count as `tutorial`.
- **Each step also carries how Chronotif was installed:** `install_source` (Android's package source on 13+: `store`, `local_file`, `downloaded_file`, `other` or `unspecified`) and `installer`, named only for Google Play, Android's package installer, F-Droid, Droid-ify or Obtainium. Any other installer is `other`, because its package name (a messenger, a file manager) would reveal another app on the phone.
- **Every event carries `emulator`.** It is decided from `Build` fields alone, so it can be read on any thread: Google's emulators (`ranchu`, `goldfish`, `sdk_gphone…`), generic builds, and x86 or VirtualBox hardware, which store scanners run and no phone sold today has.

## Considered Options

- **Hold the steps for the next day's `daily`**: most of the installs in question never send a `daily`, so their steps would never arrive.
- **Count from `PackageInfo.firstInstallTime`**: needs nothing saved, but counts from install rather than first open, and older installs would still need their own guard.
- **Send the `access_restricted_settings` app op with `restricted_blocked`**: agreed first, then dropped. Android refuses the read without `MANAGE_APPOPS`, so it would say `unknown` on every phone.
- **Detect emulators with `ro.kernel.qemu` / `ro.boot.qemu`**: reading these needs `getprop` off the main thread, and `usage_data_off` is built on it.
- **Count a "generic" fingerprint as an emulator**: GSIs and some custom ROMs on real phones have one.
- **Send the installer's package name as it is**: shows which messenger or file manager the APK came through, which is another app on the phone.

## Consequences

- An install that finishes setup in one go sends about seven small requests in its first minutes instead of one.
- PostHog charts can filter out `emulator = true` and can build a funnel from `usage_data_on` through each `setup_step`.
- Installs updated from before this version show no setup steps. The funnel counts only new installs from this version on.
