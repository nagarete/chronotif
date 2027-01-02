# An app opened under the Panel closes it

Extended by [ADR 0110](0110-superpowers-hear-an-app-open-under-the-panel.md): with Superpowers on, the Panel also closes for the apps listed as limits here.

The Panel is an overlay window that takes focus, and it closes when it loses that focus. Home, recents and the system shade take it. An activity that starts under the overlay doesn't: Android resumes the app and leaves focus with the overlay above it. So with the Panel open, tapping a heads-up banner opened the app behind the Panel. Tapping a card inside the Panel was fine, because the Panel closes itself then. Reproduced on Android 16 with Google Messages and Google's Phone app; first reported on Android 15.

Android gives an ordinary app no callback for "another app came to the front". We chose to close the Panel on what the notification listener already hears:

- **A notification removed because it was tapped** (`REASON_CLICK`), when its tap opens an activity. Android gives that reason only for a notification the app posted as auto-cancel, as most messages are. One whose tap only works in the background leaves the Panel open, and so does any other removal: a swipe, the app cancelling it, a snooze. Android 11 can't say what a tap opens, so there any tapped one closes the Panel.
- **A call that changes in place.** A call's notification stays when it's tapped, so there's no removal. The Panel closes when a call's channel drops below the importance that pops up, or when the call turns from incoming to ongoing. The first was observed only in Google's Phone app, which moves the call from its incoming channel to a quieter one as soon as its call screen shows. Other phone apps may not do it.
- **A ringing call that gives way to a second notification.** Telegram's source shows an incoming call under one id and the answered call under another. The Panel closes when a ringing call goes away and the same app adds a new ongoing one within a second, in either order. Telegram's second one isn't marked as a call, only as a foreground service's, so unless it's marked as an ongoing call the phone's audio also has to be in a call, checked then, after 250 ms and after a second. Without that, an app that declines a call in a foreground service would close the Panel. If the phone was already in a call when this one rang, its audio says nothing about this one, so only a notification marked as an ongoing call counts. A second notification that goes away again, or a call that rings again, drops the later checks. Tested with an app that posts as Telegram's source does, not with Telegram itself.

Declining, silencing the ringer, a caller hanging up, and another call's or app's notification leave the Panel open.

It costs no permission, polling or background work.

Limits accepted:

- A call answered without its banner, such as from a headset, closes the Panel too.
- A second call answered during another one leaves its app behind the Panel when the app doesn't mark its notification as an ongoing call, as Telegram's source doesn't. Declining it looks the same, and closing the Panel then would be wrong.
- An app still opens behind the Panel when nothing the listener hears tells its opening apart. That goes for a notification without auto-cancel, even when the app cancels or updates it itself once its screen opens; for a button on a banner that opens an app, other than answering a call; and for a ringing call whose app changes nothing when its banner is tapped, as in Telegram's source. Back closes the Panel then.

Considered:

- **Closing when an app cancels its own notification**: it would catch apps without auto-cancel, but apps cancel notifications all the time, such as for a message read on another device, and the Panel would vanish while being read.
- **The accessibility service's window events**: they'd catch every app, but the service is optional and hears no events today, so they can't be the fix for everyone.
- **Usage access**: another permission to grant, and it has to be polled.
- **Closing the Panel as soon as a call rings**: certain, but it takes the Panel away from someone who means to ignore the call.
- **A Panel that doesn't take focus**: then Back, the keyboard and closing on home or recents stop working.
