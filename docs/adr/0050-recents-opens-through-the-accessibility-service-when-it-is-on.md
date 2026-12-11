# Recents opens through the accessibility service when it's on

Extended by [ADR 0051](0051-the-accessibility-service-runs-the-system-actions-and-the-lock-views-sleep.md) to Back, Screenshot, System notifications, Quick Settings, Power menu and Split screen.

A user asked for an edge-handle gesture that opens Android's recent apps. Android has no intent or API for an app to open them: the overview screen belongs to the launcher, and only the accessibility service's `GLOBAL_ACTION_RECENTS` reaches it. Chronotif asks for the service only for the status-bar swipe, because banking apps refuse to run beside one (ADR 0014).

So Recents is a Handle action that uses the status-bar swipe's service when it's on, as Sleep's instant lock does (ADR 0039). It's offered in every gesture picker either way. Without the service, its tile says *Needs status-bar swipe*, and a gesture set to it shows a message saying the same. It never asks for the service.

## Considered Options

- **Offer Recents only while the service is on**: nobody sees an action that can't run, but nobody without the swipe learns it exists or why it's missing.
- **Point the user to turn the service on**: Recents would work for everyone who agrees, but Chronotif would be asking for accessibility for something other than the status-bar swipe, which ADR 0014 avoided.
- **Open the launcher's recents screen directly**: since Android 9 that screen is part of the launcher (Quickstep, HyperOS's home), with no exported activity or intent, and each launcher differs. Nothing to call.

## Consequences

- The service now has three jobs: the status-bar swipe, Sleep's lock, and Recents. It still subscribes to no events and reads no window content.
- Usage data sends `recents` as a gesture's action key and counts uses of it, including ones that couldn't open Recents.
