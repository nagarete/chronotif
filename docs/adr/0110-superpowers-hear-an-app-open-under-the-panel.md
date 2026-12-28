# Superpowers hear an app open under the Panel

Extends [ADR 0092](0092-an-app-opened-under-the-panel-closes-it.md), and supersedes [ADR 0051](0051-the-accessibility-service-runs-the-system-actions-and-the-lock-views-sleep.md) in part: the accessibility service no longer goes without events.

ADR 0092 closes the Panel when a notification shows that its app was opened. An app that cancels its own notification, leaves it up, or is opened by a button on its banner gives no such sign, and it opened behind the Panel. A tester reported this for WhatsApp's chats and calls. The three cases were reproduced on Android 16 with a test app, not with WhatsApp itself.

With Superpowers on, the service now asks Android for one event, a window coming up (`TYPE_WINDOW_STATE_CHANGED`), and the Panel closes when that window is another app's activity. Android sends it for an activity that starts under the Panel too, though the Panel keeps the focus.

- **Only while the Panel is open.** The service asks for the event about 0.3 seconds after the Panel opens, so the call doesn't stutter the slide in, and stops when it closes. The rest of the time it hears nothing and nothing wakes it.
- **Only which app and screen.** It still can't read window content. The name is compared and dropped: it's not logged, saved or sent.
- **Only activities.** Dialogs, menus and the keyboard send the same event with a class that isn't one of the app's activities. Chronotif's own screens don't count, since one of them may be what opened the Panel.

It adds to ADR 0092 rather than replacing it, because Superpowers are optional.

## Considered Options

- **Only for an app that has just posted a notification**: fewer closes nobody asked for, but it misses an app opened by another one, and a banner's button may open any app.
- **Hearing the event all the time**: no wait after the Panel opens, but the service would hear every screen opened in every app.
- **Closing when an app cancels its own notification**: turned down in ADR 0092, as apps do that for other reasons.

## Consequences

- An app that goes to another screen by itself while the Panel is open over it, such as from its start screen to its first page, closes the Panel.
- An app whose screen already shows under the Panel, and takes the tap without bringing up another, sends no event and stays behind it. So does one that opens in the first 0.3 seconds. Back closes the Panel then.
- An app that's only in a work profile can't be looked up from Chronotif's own profile, so its screens don't count.
