# Contributing to Chronotif

Thanks for helping! Chronotif is deliberately small, so the bar for new features is "does it
serve the NEW / EARLIER attention model, the lock screen, or interacting with real
notifications?". Bug fixes, device compatibility (especially Xiaomi/HyperOS, Samsung, Pixel),
translations and accessibility improvements are always welcome.

## Principles (please keep these true)

- **Build the known best way first.** If there's an established right way to do something on
  Android, the first version uses it. Don't leave it for a later fix. For example: no
  PackageManager, bitmap or disk work on the main thread (show a placeholder and fill it in);
  reuse views instead of rebuilding them; check speed on a slow phone with a long notification
  list. Passing tests isn't enough if the code falls short of that. If the best way has a real
  cost, say so in the PR instead of quietly shipping the simpler version. Going past the known
  best later is welcome. If you touch older code that falls short, fix it or point it out;
  don't copy it.
- **Local-first and private.** No accounts, and nothing from the user's notifications,
  contacts, calendar or Search ever leaves the device. There are six pieces of network code.
  Three are download-only: the updater (`Updater.kt`), which reads public GitHub Releases once a day;
  Search's currency rates (`ExchangeRates.kt`), on by default for new installs, which download the
  European Central Bank's public daily rates when a currency is typed (ADR 0008, ADR 0015), and
  Wider rates from currency-api (jsDelivr, or Cloudflare when that fails) only when a currency
  the ECB doesn't publish is typed, and Binance's live prices for ten coins when one is typed
  (ADR 0052); and
  Search's dictionary for Definitions (`Dictionary.kt`, ADR 0026), off until turned on, which
  downloads one file from this repo's GitHub Releases, checked against a hash fixed in the app.
  The fourth is Usage data (`UsageData.kt`, ADR 0016): anonymous counts, setup progress, Panel speeds,
  settings and crash reports sent to PostHog, on unless turned off. A new Usage data field is added to
  `docs/usage-data.md` in the same commit, and must not reveal a notification's content or which
  app sent it. The fifth is Feedback (`Feedback.kt`): a message the user writes under
  *Settings → Send feedback*, posted to chronotif.com only when they tap Send, and emailed privately
  to the maintainer. The sixth is Custom actions (`CustomActions.kt`, ADR 0060): a Web request, or a
  check of the public IP or the connection, sent only when the user runs an action they set up. A PR that
  adds other network use won't be merged.
- **Lightweight.** No polling, wakelocks, alarms or foreground services. Work happens in
  response to system events. The only scheduled jobs are the daily update check, an update's
  install and the dictionary's download. Avoid dependencies; the app currently has none.
- **Keep explanations short.** Text in the app and in release notes is short and plain. It says
  what the thing does for the user in one sentence, or two if they need to act. How it works,
  edge cases and reasons go in the docs or an ADR.
  - Too long: "New Swipe actions under Settings → Panel → General, off unless you turn them on: pick
    what swiping left and right does, from Clear, Snooze, Mark as read, Archive and None, and how
    long a swipe snoozes for. Mark as read and Archive press the app's own button, and …"
  - Good: "New Swipe actions: choose what swiping a card left or right does, in Settings → Panel →
    General."

  `ShortTextTest` fails over 80 characters for the description under a Settings row (a string with
  `_desc` in its name) and over 120 for everything else. These are ceilings; aim shorter. Only text
  the user agrees to or is stuck without may be longer: the Privacy page, the Usage data
  description, the accessibility service's description, and the fixes for Xiaomi's and Android's
  blocked permissions. Adding to that list is the maintainer's decision.
- **Use the accessibility service where it makes a feature better.** It can do things Android
  allows no other way. Today `StatusBarSwipe` places the touch area over the status bar, closes
  the system shade, locks the phone, runs the edge handle's System actions (ADR 0039, 0051,
  0073) and, while the Panel is open, hears an app open under it (ADR 0110). New features may use more of it, such as events, window content or gestures. A PR that
  does says what it needs and why, and updates the service's description in the app and the
  README in the same commit. What other apps show is never logged, saved or sent anywhere.
- **Keep the accessibility service optional.** Some banking apps refuse to run while one is on, so
  it's off until the user turns it on, and the panel, lock-screen view and Search work without it.
  A feature that needs it says so where it's turned on. The service respects *Chronotif is on*;
  test changes to it with TalkBack, the lock screen and fullscreen apps.
- **Respect lock-screen privacy.** Anything shown on the lock screen must follow the
  system and per-app visibility rules (`LockPolicy`). The lock-screen view does what the Panel
  does (ADR 0013): replies and buttons that work in the background run while locked, unless the
  app asks for an unlock, and anything that opens an app asks to unlock first. When the lock
  screen hides sensitive content, redacted cards offer no reply or buttons and Search holds
  contacts, events and Files back.

## Getting started

Requirements: JDK 17+ and the Android SDK (platform 36). See the README for build commands.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Please make sure tests and lint pass before opening a PR (CI runs the same checks).

## Making a change

1. Open an issue first for anything bigger than a small fix, so we can agree on the approach.
2. If the change alters behaviour, adds a setting or reverses an ADR, grill the design before
   writing code with the `grill-with-docs` skill from
   [mattpocock/skills](https://github.com/mattpocock/skills). It asks the questions a reviewer
   would, and writes the `GLOSSARY.md` terms and ADRs as each decision is settled. In Claude Code:
   `claude plugin install mattpocock-skills@claude-plugins-official`, then `/grill-with-docs`. Other
   agents: `npx skills@latest add mattpocock/skills`. Put the decisions it settled in the PR's
   *What and why*, with the glossary and ADR changes in the same PR. Typo and small bug fixes can
   skip it.
3. Fork, then create a branch from `main`.
4. Keep PRs focused: one change per PR, matching the surrounding code style.
5. Add or update unit tests when you change the attention model (`core/Attention.kt`).
6. If the change affects behaviour you can see, say which device/Android version you tested on
   and include a screenshot or short recording.
7. If people using the app will notice the change, add a line for it to the `next` entry in
   `website/src/releases.json`, in one short, plain sentence (see *Keep explanations short*).
8. Open a pull request against `main` and fill in the template. Say what kind of change it is
   first. The title starts with its verb: *Add* for a feature, *Fix* for a bug, *Change*,
   *Remove* or *Speed up* for the rest (`Add word definitions to Search`, `Fix the lock-screen
   view staying away for the whole of a call`). The title becomes the commit message on `main`.
   The description opens with one sentence that says the same thing in full, such as "This adds
   …" or "This fixes …", before any background.

## Reporting bugs

Use the bug report template. People without a GitHub account can use *Settings → Send feedback* in
the app or [chronotif.com/feedback](https://chronotif.com/feedback) instead. That Feedback is emailed
privately to the maintainer, who files an issue from it when something needs work. It isn't turned
into issues automatically, because people write private things into it; anything copied into an
issue leaves out what the sender would want private. For notification problems, the device model, OS version
(e.g. HyperOS 3 / Android 16) and the app that posted the notification matter most.
Please don't paste notification contents; they're private.

## License

By contributing you agree that your contribution is licensed under the project's license,
**GPL-3.0-or-later** (see `LICENSE`). New Kotlin files should start with:

```kotlin
// SPDX-License-Identifier: GPL-3.0-or-later
```
