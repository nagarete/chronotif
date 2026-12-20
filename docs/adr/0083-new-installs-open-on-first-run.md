# New installs open on First run

Supersedes in part [ADR 0025](0025-auto-update-is-on-unless-turned-off.md): its notice that Auto-update is on moves from Settings to First run's done page. Keeps [ADR 0016](0016-chronotif-sends-usage-data.md)'s rule that setup says Usage data is on, and moves that notice to the same page.

Usage data from December 2026 showed 234 installs but only 42 that ever sent a daily report. A walk-through of v0.4.1 found why: a new install opened on Settings → General, with five decisions on one screen (the on switch, two permissions, the Settings theme, Auto-update with its "Install unknown apps" request, Usage data) and no picture of the Panel. On Android 13+ a sideloaded install's Notification access is also blocked behind Android's restricted settings, and the hint for it had no button.

So a new install now opens on **First run**: pages before Settings, one thing each.

1. **Welcome**, with *See it*: the real Panel, opened as an activity so it needs no permission, showing the Tutorial's sample cards. No steps to follow; closing it comes back to Welcome. People see the app working before they are asked for anything.
2. **Notification access**, with one line on why. When Android says the app came from a downloaded file (API 33+), the page shows three numbered steps from the start: tap Allow and Android blocks it; *Open App info* → ⋮ → *Allow restricted settings*; come back and Allow. The ⋮ entry only appears after the first blocked try, so the steps can't be shortened. Store and Obtainium installs see only Allow.
3. **Display over other apps**, with one line on why and a note to find Chronotif in the list, because Android 11+ opens the full app list and ignores the package.
4. **Xiaomi only**: Autostart and Other permissions.
5. **Done**: *Open the panel*, then the Auto-update and Usage data notices, each with its switch. The Settings theme stays in Settings.

Every page has *Not now*, and *Skip setup* ends First run and opens Settings, whose General page keeps the checklist. First run shows until it is finished or skipped, also to an existing install that still lacks Notification access, and Settings → General replays it. Each page reached is counted as a `setup_step` of Usage data, sent right away, since an install that stops in setup never comes back to send a daily report.

## Considered Options

- **A welcome card on top of General**: less new code, but the busy screen stays the first thing seen.
- **Starting the Tutorial as See it**: it teaches more, but its first step opens the Panel with the edge handle, which doesn't exist before Display over other apps is allowed, and it is a lesson before the user has chosen to set the app up.
- **Showing the restricted-settings steps only after a failed try**: less to read, but everyone meets Android's warning about "personal and financial info" with no warning from us first.
- **Required permissions with no Skip**: some people want only part of the app, such as Search, and a wall makes them uninstall instead.
- **The edge handle pulsing, the Quick Settings tile and the Tutorial on the done page**: left out to keep one thing on the page; the tile stays in Settings → Panel and the Tutorial in the section list.
