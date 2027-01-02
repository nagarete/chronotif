# The accessibility service runs the system actions and the lock view's sleep

Superseded in part by [ADR 0056](0056-a-handle-note-says-why-a-handle-action-did-nothing.md): where the phone refuses Split screen, it opens Recents, and every message shows in a Handle note instead of a toast.

Extended by [ADR 0073](0073-lock-screen-is-a-system-action-beside-sleep.md): Lock screen is a System action too.

Extended by [ADR 0077](0077-the-edit-actions-use-the-services-input-method.md): Cut, Copy, Paste and Select all are System actions too.

Superseded in part by [ADR 0110](0110-superpowers-hear-an-app-open-under-the-panel.md): the service hears which app opens while the Panel is open.

Supersedes ADR 0014 and ADR 0039 in part: with the status-bar swipe's service on, Double-tap to sleep on the lock-screen view puts the display to sleep at once. Extends ADR 0050 from Recents to the other system actions, and takes up the Screenshot action ADR 0022 left for later.

ADR 0050 made Recents a Handle action that works while the status-bar swipe's accessibility service is on, and says it needs the swipe otherwise. The same service offers other global actions Android gives no app another way to reach: Back, a screenshot without asking each time, Quick Settings, the power menu, and split screen. Each is something people reach for one-handed on a tall phone, which is what the edge handle is for. So each is a Handle action on the same terms as Recents. Together with Recents they are the System actions. They're offered in every gesture picker, a gesture set to one says it needs the swipe while the service is off, and nothing asks for the service.

The gesture picker keeps the System actions apart from the rest, under *With the status-bar swipe* and a line saying Android allows them only through the accessibility service. While the service is off, that line says so and their tiles are dimmed. This replaces Recents' *Needs status-bar swipe* tile note from ADR 0050: with six such actions, one heading says it once, and someone deciding whether to turn the service on sees in one place everything it would add.

Home and Play/pause join the actions that need nothing: Home starts the home screen, and Play/pause sends the media key a headset's button sends, which Android hands to the app playing now or the one that played last.

Screenshot hides the edge handle first and asks for the capture once the system has drawn a frame without it, then brings the handle back about 1.5 seconds later. A screenshot includes every overlay, so it would otherwise show the handle.

Double-tap to sleep on the lock-screen view waited out Android's shortest screen timeout, about 6 seconds on HyperOS, behind a black screen (ADR 0014). ADR 0039 left it alone because the phone is already locked there, but the wait was never wanted: with the service on, the lock action turns the display off at once, as the power button does. Without the service it stays as ADR 0014 has it. The Tutorial's practice still only blacks out for a moment, since the phone isn't locked there.

## Considered Options

- **The service's own `takeScreenshot()`**: returns the picture to Chronotif with no overlay in it, but Chronotif would then save it, show it and offer sharing itself, without the phone's own screenshot preview, editor and folder. It also needs the service to declare it can take screenshots, a broader promise than global actions.
- **Hiding the handle with a secure window flag**: a secure window shows black in screenshots rather than vanishing, and some phones refuse the whole screenshot.
- **Play/pause through the media sessions the notification listener sees**: reaches only a player with a session open now, so it couldn't resume the last one after it closed. The media key reaches both.
- **The system's notification shade as an action**: the service can open it, but Chronotif's Panel is where notifications are read, so it would only lead away from it. Quick Settings stays for the system toggles.
- **A note on each System action's tile**, as Recents had: repeats the same words six times.
- **Last app, by opening Recents twice**: unreliable on launchers such as HyperOS's.
- **Anything that reads events or screen content**, such as hiding the handle in certain apps: breaks the service's promise.

## Consequences

- Stock Android 16 refuses the split-screen action outright (its log says the action id is invalid), so there Split screen only says it didn't open. It stays offered for the phones whose own system still supports it.
- The service has three jobs: the status-bar swipe, the locks (Sleep from the handle, Double-tap to sleep), and the system actions. It still subscribes to no events and reads no window content.
- With the service on, Double-tap to sleep ends the wake at once, and the black screen that a double tap brought back from no longer shows.
- Usage data sends each new action's key as a gesture's action and counts each one's uses, including ones that couldn't run without the service.
