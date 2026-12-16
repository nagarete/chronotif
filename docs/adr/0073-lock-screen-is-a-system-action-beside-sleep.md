# Lock screen is a System action beside Sleep

Extends ADR 0051: Lock screen joins the System actions.

A tester on a TCL-made phone with Android 15 used Sleep from the edge handle with the status-bar swipe off. Sleep then shows a black page and waits for Android's shortest screen timeout (ADR 0014), and on that phone they ended up pressing the power button to lock it. With the service on, Sleep locks at once (ADR 0039), but nothing in the gesture picker says the two differ. They asked for Sleep to move into the picker's *With the status-bar swipe* group.

Sleep stays where and as it is, because it works without the service and is Hold's default (ADR 0024). A new Handle action, **Lock screen**, joins the System actions instead. It uses the accessibility service's lock action, which does what the power button does. It works on the same terms as the others: offered in every gesture picker, dimmed but pickable while the service is off, and a gesture set to it then shows a Handle note that it needs the status-bar swipe. It never shows Sleep's black page, since someone who picks it wants the phone locked, and a timed-out screen may not be.

Like Sleep, Lock screen is not a check: what was New stays New.

## Considered Options

- **Move Sleep into the *With the status-bar swipe* group**: the picker would then say Sleep needs the service, which isn't true, and new installs' Hold would be set to an action shown as not working.
- **Say under Sleep what the service changes**: no new action, but someone who wants only a real lock could still get the black page whenever the service is off.
- **Lock screen falls back to the black page**: it would be Sleep under a second name.

## Consequences

- With the service on, Sleep and Lock screen do the same thing. They differ only while it's off.
- The service locks the phone for one more Handle action. It still subscribes to no events and reads no window content.
- Usage data sends `lock_screen` as a gesture's action and counts its uses as `n_handle_lock_screen`, including ones that couldn't run without the service.
