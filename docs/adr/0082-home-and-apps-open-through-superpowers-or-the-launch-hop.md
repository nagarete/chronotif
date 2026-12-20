# Home and apps open through Superpowers or the Launch hop

Extends ADR 0022 and ADR 0056.

A tester on a TCL phone with Android 15 had the edge handle's Tap set to Home and Swipe up set to an app, with Superpowers on. Both stopped working at irregular times, sometimes right after leaving Chronotif's Settings, with no Handle note. Opening Chronotif again made them work again. The Panel, Search and Lock screen kept working throughout.

## What the evidence says, and what it doesn't

The cause is a guess. It wasn't reproduced: on the `chronotif36` emulator (stock Android 16) every Home and app gesture worked, whether Chronotif was left by Home, Back or Recents. Android logged each start from Chronotif's uid as allowed by `BAL_ALLOW_NON_APP_VISIBLE_WINDOW`. It still did with the handle's window removed for the start, because Chronotif always has two more overlays (Superpowers' status-bar strip and the status-bar probe).

The pattern points to Android's rules for starting activities from the background:

- What failed started another app's task that already existed and brought it to the front: the launcher, and an app opened before (`result code=2`). What worked did no such start: the Panel is a window, Search is Chronotif's own activity, and Lock screen is the service's global action.
- Opening Chronotif fixed it. That puts Chronotif in front, which every version of these rules allows.
- Android 15 tightened these rules: it stops counting windows that aren't visible, and by default an app may not bring a task stack to the front without background-start privileges ([Android 15 behaviour changes](https://developer.android.com/about/versions/15/behavior-changes-15)). Android doesn't tell the app that it blocked a start; it only logs it ([Restrictions on starting activities from the background](https://developer.android.com/guide/components/activities/background-starts)). Phone makers can add rules of their own on top. Which rule TCL's system applied isn't known.

## Decision

- **Home with Superpowers on is the service's global action** (`GLOBAL_ACTION_HOME`), as Lock screen is (ADR 0073). The system presses Home itself, so no activity of Chronotif's starts the launcher and no background-start rule applies. If the service refuses, Home falls back to the Launch hop.
- **Home without Superpowers, and An app always, open through the Launch hop**: a blank, see-through activity of Chronotif's, in a task of its own and never in Recents. The handle starts it, which is the start Search already shows works. From its `onResume`, when Android counts Chronotif as the visible app, it starts the launcher or the app (through `LauncherApps`, so work-profile apps still open), then removes its task. Android logs that second start as `BAL_ALLOW_VISIBLE_WINDOW`, the strongest allowance an app can have. The hop adds one activity start, about 6 ms on the emulator, and draws nothing.
- **A blocked start says so.** The hop reports back when it ran. If it hasn't within 1.5 seconds, Android didn't start it, and a Handle note says *The phone didn't let Chronotif open that* (ADR 0056). If it ran but Android refused the app, the note says the app isn't installed any more, as before.

## Considered Options

- **Start apps from the accessibility service's context.** Android decides by the calling app's uid and process, not by which of its contexts asks. While Superpowers are on, Android already binds the service with `BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS` ([AccessibilityServiceConnection, Android 15](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android15-release/services/accessibility/java/com/android/server/accessibility/AccessibilityServiceConnection.java)), which gives the whole process background-start privileges on stock Android, and the tester's starts still failed. Another context changes nothing.
- **Detect the blocked start and only then use the hop.** Android gives an app no way to learn that its start was blocked, and no other app's task is visible to it without Usage access.
- **A `PendingIntent` with background-start mode allowed.** Chronotif would be both creator and sender, so its privileges, and the same rules, would decide.
- **Route the Camera, QR scanner and Custom actions through the hop too.** They start other apps the same way and may fail the same way on such phones. They weren't reported, and they report their own failures synchronously, which the hop can't do. They stay as they are until a report shows they need it.

## Consequences

- With Superpowers on, Home doesn't start any activity of Chronotif's. It does count as a use of the service for one more Handle action, which still subscribes to no events and reads no window content.
- If the guess is wrong and the tester's phone blocks the hop too, the gesture now shows a note instead of doing nothing, which narrows down the cause.
- The emulator can't show a blocked hop. The note for it is covered by `HandleActionsTest` only.
