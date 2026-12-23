# An app opened under the Panel closes it

The Panel is an overlay window that takes focus, and it closes when it loses that focus. Home, recents and the system shade take it. An activity that starts under the overlay doesn't: Android resumes the app and leaves focus with the overlay above it. So with the Panel open, tapping a heads-up banner opened the app behind the Panel. Tapping a card inside the Panel was fine, because the Panel closes itself then. Reproduced on Android 16 with Google Messages and Google's Phone app; first reported on Android 15.

Android gives an ordinary app no callback for "another app came to the front". We chose to close the Panel on what the notification listener already hears:

- **A notification removed because it was tapped** (`REASON_CLICK`), when its tap opens an activity. One whose tap only works in the background leaves the Panel open, and so does any other removal: a swipe, the app cancelling it, a snooze.
- **A call that was opened or answered.** A call's notification stays when it's tapped, so there's no removal. Google's Phone app moves the call from its incoming channel, which pops up, to its ongoing one, which doesn't, as soon as its call screen shows. The Panel closes when a call's channel drops below the importance that pops up, or when the call turns from incoming to ongoing. Declining, silencing the ringer and a caller hanging up leave it open.

It costs no permission, polling or extra wake-ups.

Two limits are accepted. A call answered without its banner, such as from a headset, closes the Panel too. And an app that keeps its notification exactly as it was when the banner is tapped still opens behind the Panel, since nothing tells Chronotif; Back closes the Panel then.

Considered:

- **The accessibility service's window events**: they'd catch every app, but the service is optional and hears no events today, so they can't be the fix for everyone.
- **Usage access**: another permission to grant, and it has to be polled.
- **Closing the Panel as soon as a call rings**: certain, but it takes the Panel away from someone who means to ignore the call.
- **A Panel that doesn't take focus**: then Back, the keyboard and closing on home or recents stop working.
