# A swipe the system takes closes its shade and opens the Panel

Supersedes ADR 0001 in part: for phones whose system takes the status-bar swipe from Chronotif's touch area.

A user with a TCL 50 Pro (Android 15) reported that a tap on the status bar opened the Panel, but a downward swipe in the same place opened TCL's own shade at once. The stock Android 16 emulator does the same. The touch area sits above the status bar and gets the touch, as ADR 0001 intends, but 70 to 130 px into a downward swipe Android cancels it (`ACTION_CANCEL`) and opens the system shade. That happens even when Chronotif adds no window during the swipe, and with 3-button navigation, so it isn't Chronotif's Panel or the gesture-navigation monitors. Which part of the system does it wasn't found. HyperOS doesn't do it, which is why the swipe works on the Xiaomi phones it was built on. No API lets an app or an accessibility service keep a touch the system claims.

So when the system cancels a touch on the touch area that had started down, more than sideways, or had already become a pull, Chronotif treats it as a swipe the system took. A cancel without movement (a palm, the screen turning off), one moving sideways (the back gesture from the left edge), or one while the status bar is hidden doesn't count. Chronotif tells the system shade to close every 100 ms. On Android 16 that action is only offered while the shade is open, so once it stops being accepted the shade has closed, and Chronotif opens the Panel. A system that always or never accepts it gets the Panel after 1.5 seconds. The Panel isn't opened behind the shade: Android doesn't give it the focus when the shade closes, so it would close itself unseen.

ADR 0001 rejected closing the stock shade because of the flash, because it can't tell notifications from Control Center, and because it needs window events. Only the flash remains here. The touch started on the notification side, so it was meant for notifications. The cancel itself is the signal, so the service still subscribes to no events. On the emulator the system shade shows for about 0.6 seconds and the Panel is in about a second after the swipe. That's better than the swipe never opening Chronotif.

## Considered Options

- **Stop the system taking the swipe.** No API allows it. `setSystemGestureExclusionRects` covers the back gesture at the side edges only, and gesture monitors need a permission only the system holds.
- **Take the touch before the system does.** An accessibility service sees input before any window or monitor, but only by taking over every touch on the phone (touch exploration, or `setMotionEventSources` for the touchscreen). That changes how the whole phone responds to touch and conflicts with TalkBack.
- **Watch for the system shade opening, through window events.** Would also catch swipes that never touched the touch area, but it needs the service to subscribe to window events, which ADR 0001 kept it from. The cancel already says when the system took this swipe.
- **Open the Panel at once, behind the shade.** Shows it sooner, but Android gives the focus back to the app underneath when the shade closes, and the Panel never gets it.
- **Leave it, and point these users at the edge handle and the Quick Settings tile.** No flash, but the status-bar swipe, the reason they turned the service on, would never work on these phones.

## Consequences

- On phones that never cancel the touch, such as HyperOS, nothing changes: the Panel follows the finger. Where the system takes the swipe, the Panel can't follow the finger; it slides in once the system shade has gone.
- A pull that had started when the system cancelled it slides back, and the Panel then opens as above.
- The close is only the dedicated action (Android 12+). Back, which the Quick Settings tile falls back to, isn't used: once the shade had closed it would reach the app underneath. Before Android 12 a taken swipe opens the system shade as before.
- Tested on the Android 16 emulator, not on a TCL phone.
