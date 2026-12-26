# Chronotif verification map

This directory is the maintained source for verifying what a Chronotif user sees. Read this index, then use the matching feature file as the recipe. Words follow `GLOSSARY.md`; behaviour follows `docs/notification-behavior.md`.

## Baseline preconditions

- This worktree's emulator instance, or the shared one in `EMU_SERIAL`, is launched per `../SKILL.md` (boot or `slot take`, `device_open` with the serial `emu.sh serial` prints, unlock, install).
- `emu.sh doctor` prints only `ok` and `info` lines.
- The debug app is open on Settings with "Chronotif is on" checked.
- No Shell notifications are posted yet. A freshly booted instance has none; after a run, `emu.sh cleanup` and boot again for a clean list, or on a shared instance `emu.sh reset` then `emu.sh prepare`.

## Driving conventions

- `emu.sh` is `.claude/skills/verify-chronotif/scripts/emu.sh` (see `../SKILL.md`).
- UI actions go through `$AD` (the agent-device path from `device_open`). `emu.sh` posts notifications and changes device state.
- Prefer visible text (`find text "…"`, `press 'text="…"'`). The edge handle is the one target reached by coordinates.
- A recipe that changes a setting sets it back before the next recipe.

## Proof and skip reporting

- Capture the state before the action and after it, each as a snapshot text file and a screenshot, in the run's evidence directory.
- Cite the feature file and sub-feature ID with each artifact.
- A sub-feature that can't be reached on the emulator is reported as not verified, with the reason. It is never reported as verified through another path.

## Feature entry contract

Each feature file has an H1 and a one-paragraph description, then exactly four H2s in this order: `Sub-features`, `How to get to it (user POV)`, `Driving it with agent-device`, `Gotchas`. The driving section starts with `Preconditions:` and pairs each user action with an exact command and the observable result.

## Features

Proven end to end on chronotif36 on 2026-12-10: every Panel step, and every Status-bar swipe step. Also checked by hand that day: Search's handle tap and `= 36` answer, and the lock-screen view appearing on wake. First run was proven on 2026-12-20, and Custom actions when it was added. Other recipe steps may be written from the source and not run yet; the first run that drives one fixes what it gets wrong. A sub-feature marked *(no step yet)* has no recipe step: write and run one before reporting it verified.

- [First run](./first-run.md): what a new install opens on, from a Files install through the restricted-settings steps to Done.
- [Panel](./panel.md): cards newest first, New and Earlier, Conversation stacks, Clear, reopening.
- [Search](./search.md): opening from the handle, answers, the web row, app rows.
- [Lock-screen view](./lock-screen.md): what shows when the screen wakes on the keyguard.
- [Edge handle](./edge-handle.md): the handle's gestures, including Sleep.
- [Settings](./settings.md): sections, Tabs, the settings search bar, the master switch.
- [Status-bar swipe](./status-bar-swipe.md): the touch strip over the status bar, and the system shade it closes when Android takes the swipe.
- [Custom actions](./actions.md): the library under Settings → Actions, Search's favourites and keywords, the handle and corner pickers, the Share menu.
