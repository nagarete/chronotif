# The Panel waits for its blur

Adds to [ADR 0053](0053-instant-blur-gives-a-pull-its-blur-from-the-start.md), which it doesn't change.

An open that blurs from the start is meant to show the blur first, then the Panel over it. That covers a tap, the edge handle, the tile, Open panel, and a status-bar pull with Instant blur on. It didn't always happen. A tester saw the Panel come in before the screen behind had blurred (#177). On the emulator, the Panel's header showed over a sharp screen for one or two frames.

Android adds a window's dim and blur only once the window is on screen (`WindowState.applyDims` waits for its surface to show), so the first frame the window draws shows without them. The dim then fades in over 200 ms × the transition animation scale × the dim, and the blur arrives only as that fade ends (`DimmerAnimationHelper`). Measured on the emulator with a dim of 20%: the Panel's first frame was reported at 0 ms, the dim layer came at 23 ms, and the blur came at 89 ms. Under load, the 40 ms fade took 150 ms.

So, when the Panel's window blurs from the start:

- The cards and header stay hidden until the blur is on screen. Nothing reports that, so the Panel counts frames: from the moment the window's first frame is sent (`ViewTreeObserver.registerFrameCommitCallback`), it waits 3 frames: one for the window to show, one for its blur, and one to spare. If that callback never comes, they show 500 ms after the open.
- The window blurs without a window dim, so Android has no fade to run and the blur comes in at once. The Panel's own dim, the same tint, fades in as it slides, as it already does on a pull. Once the Panel is open, a pull with a blur keeps this dim instead of handing it to the window.
- An open's slide starts once the cards show, so they slide in over the full blur. A pull's cards follow the finger out of sight meanwhile, and appear where the finger is.

A Backdrop that doesn't blur doesn't wait and keeps the window's dim, so the #184 handover is untouched.

## Considered Options

- **Only with Instant blur on**: the other opens promise the blur at once too, and showed the same race.
- **Waiting out the window dim's fade by the clock** (200 ms × scale × dim): the fade runs late when the phone is busy, so the cards came in before the blur anyway.
- **A fixed wait**: too short on a busy phone, too long on an idle one. Frames follow the phone.
- **The blur on a `Window`, changed per frame** (`Window#setBackgroundBlurRadius`, #182): that blur is applied with the window's own frames, so it can't arrive late. But the Panel would have to become a Dialog's window. Still #182.
- **Keeping the blurred window on screen between opens**: the compositor would blur the whole screen behind it all the time.

## Consequences

- An open with a blur shows its cards about 3 frames after its window, 25 to 50 ms, then slides them in as before. They're laid out during the wait.
- With no window dim, a blurred Panel leaves the status and navigation bars' icon colour to the app behind, as a pull with a blur already did. Over the blur's light dim (20% unless changed), dark and light icons both read. The unblurred dim (85%) stays the window's, so those icons stay light.
- The window's blur is still set once per open, and nothing changes it while the finger moves (ADR 0053).
- The waiting follows how AOSP adds the blur. An Android version or phone that adds it later can still show the Panel a frame early.
