# The Panel's window blurs its own surface

Supersedes the Panel's half of [ADR 0070](0070-search-blurs-its-own-window-and-the-panels-blur-keeps-a-faint-dim.md) (the 1% window dim), and [ADR 0059](0059-the-panel-waits-for-its-blur.md) (the wait for the blur). Keeps [ADR 0009](0009-the-panel-is-kept-between-opens.md) and [ADR 0053](0053-instant-blur-gives-a-pull-its-blur-from-the-start.md) as they are.

A tester on Android 17 lost the blur behind the Panel when Search was open in it with the keyboard up, while another app's floating button was on screen. Android keeps one dim layer for all overlay windows, and that layer also carries `FLAG_BLUR_BEHIND`'s blur. The topmost overlay that asks for a dim, even a dim of 0, gets the layer, so the Panel's blur went until that overlay did. The same happens on stock Android 16 and 17. Search on its own kept its blur, because it blurs its own window's surface (ADR 0070).

The Panel's overlay now does too. `Window#setBackgroundBlurRadius` is the only public way to blur a window's own surface, and it needs a real `Window`, which a view added to the window manager isn't. So the Panel's overlay is the window of a `Dialog`, with the type and flags the view had. The Dialog is never shown as one: the Panel still adds, hides and removes the window itself. What #182 asked to settle:

- **Focus.** The window's callback gets focus changes as the view did. Losing focus closes the Panel; the keyboard doesn't take focus.
- **Back.** The same callback is registered when the window attaches, and a Back key still goes to whatever lies over the Panel first.
- **The kept Panel.** It's hidden with its window added, as before, with no surface. While hidden its blur is 1 px, not 0. At 0 a Window forgets its blur, and asks Android whether the phone blurs when it next gets one; the answer comes after the open's first frame.
- **Status-bar icons.** They stay light because the window still asks for a dim, of 0 over a blur, and the Panel draws the dim itself.
- **The look.** The blur covers the same full screen at the same radius, under the same dim.

The blur is sent with the frame it's drawn in, so the Panel's first frame has it. The wait of 3 frames and at least 50 ms (ADR 0059) is gone, with what it needed: hidden cards, ignored touches and TalkBack held back. The blur that fades in after a pull now changes with each frame and no layout, rather than 30 times a second with one.

Without a blur nothing changes: the window dims, and a pull still hands its dim over.

## Considered Options

- **Blurring the existing view's surface**: `SurfaceControl.Transaction` and `AttachedSurfaceControl` have no public blur. The methods Android uses itself are hidden, and Chronotif doesn't reach for hidden API.
- **Adding the Panel's window again, above the other overlay, when its blur goes**: nothing reports that it went, and the other app can do the same.
- **`Dialog.show()` and `hide()`**: they bring a dialog's own Back, window parameters and dismissal. The kept Panel needs its own flags while hidden (ADR 0009).
- **Growing the blur with the finger during a pull**: now possible without a layout on each step, but the phone would blur the whole screen anew each frame. Not part of this change.

## Consequences

- Another app's overlay no longer takes the Panel's blur, whether it arrives before or after the Panel. An overlay that asks for a dim of its own still darkens the Panel under it, as its app asked.
- Without a blur, another app's overlay that asks for a dim still takes the Panel's window dim, since that is the shared layer.
- A blur that Android turns off or on while the Panel is open, as Battery saver does, goes and comes back by itself. The dim stays the one the Panel opened with until the next open (#205).
- The floating toolbar for selected text now works in the Panel, which a bare view couldn't show.
- While the Panel animates over its blur, each frame can reach the screen one refresh later: about 8 ms on a Xiaomi 17T Pro at 120 Hz, measured as it closes. No frames were skipped for it, and nothing is drawn while the Panel is still. A pull without Instant blur has no blur until it settles.
