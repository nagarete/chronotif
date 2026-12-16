# Instant blur gives a pull its blur from the start

Since [ADR 0074](0074-the-panels-window-blurs-its-own-surface.md) the blur changes without laying the window out again. What the switch does stays.

Adds to [ADR 0033](0033-appearance-changes-colour-and-see-through-not-layout.md) and [ADR 0009](0009-the-panel-is-kept-between-opens.md), which it doesn't change.

A status-bar swipe brings the Panel down under the finger. While it moves, only the Panel's own light dim follows; the Backdrop's blur fades in over 160 ms once the Panel has settled open. Changing a window's blur radius lays the window out again, which costs a Poco X3 most of a frame, so the blur waits until nothing else moves. Before the Panel followed the finger (#63), a swipe just opened it, and the blur was there at once. A tester missed that and asked for it back (#177). Every other way of opening the Panel (a tap, the edge handle, the tile, Open panel) already blurs at once.

*Settings → Appearance → Background → Instant blur*, off unless turned on, gives a pull the full blur in the same window update that shows the Panel when the pull starts. Nothing changes the window while the finger moves, and nothing changes it once the Panel settles either: the fade's window updates are skipped. The window's dim stays off during the pull, as without the switch, and the Panel's own dim follows the finger. A pull let go short keeps its blur until the Panel has slid away, as a close does. The switch is greyed out while the Backdrop doesn't blur and keeps its value for when it does. It isn't part of a Style.

## Considered Options

- **A blur that grows with the pull, updated as the finger moves**: the stutter the fade was added to avoid. A window's blur behind (`FLAG_BLUR_BEHIND`) can only change through `updateViewLayout`.
- **A blur in steps (a third, two thirds)**: a hitch at each step on a slow phone.
- **A blur that grows with the pull without a relayout**: `Window#setBackgroundBlurRadius` is applied along with each frame, but only on a real `Window`. The Panel is a bare view added to the window manager, so it would have to become a Dialog's window, which touches focus, Back and the kept Panel. Filed as #182.
- **On by default**: the cost during a pull (the compositor blurring the whole screen behind on every frame) hasn't been measured on a slow phone. Revisit after it has.

## Consequences

- With the switch on, the screen behind is fully blurred from the first moment of a pull, while the Panel is still mostly above the screen.
- On Android 16, and TCL's Android 15, the system takes the swipe for its own shade (ADR 0042), often after the pull has started. With the switch on, the screen blurs for a moment before the system shade covers it; the Panel then opens as before.
- Search and the lock-screen view don't change: Search is never pulled and blurs at once, and the lock-screen view has no Backdrop.
- Usage data gains `set_instant_blur`.
