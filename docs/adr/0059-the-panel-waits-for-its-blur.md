# The Panel waits for its blur

Superseded by [ADR 0074](0074-the-panels-window-blurs-its-own-surface.md): the Panel's window blurs its own surface, so the blur is in its first frame and nothing waits.

Partly superseded by [ADR 0070](0070-search-blurs-its-own-window-and-the-panels-blur-keeps-a-faint-dim.md): the window blurs over a dim of 1%, not none.

Adds to [ADR 0053](0053-instant-blur-gives-a-pull-its-blur-from-the-start.md), which it doesn't change.

An open that blurs from the start is meant to show the blur first, then the Panel over it. That covers a tap, the edge handle, the tile, Open panel, and a status-bar pull with Instant blur on. It didn't always happen. A tester saw the Panel come in before the screen behind had blurred (#177). On the emulator, the Panel's header showed over a sharp screen for one or two frames.

Android adds a window's dim and blur only once the window is on screen (`WindowState.applyDims` waits for its surface to show), so the first frame the window draws shows without them. The dim then fades in over 200 ms × the transition animation scale × the dim, and the blur arrives only as that fade ends (`DimmerAnimationHelper`). Measured on the emulator with a dim of 20%: the Panel's first frame was reported at 0 ms, the dim layer came at 23 ms, and the blur came at 89 ms. Under load, the 40 ms fade took 150 ms.

So, when the Panel's window blurs from the start:

- The cards and header stay hidden until the blur is on screen. Nothing reports that, so the Panel waits from the moment the window's first frame is sent (`ViewTreeObserver.registerFrameCommitCallback`): 3 frames (one for the window to show, one for its blur, one to spare), and at least 50 ms. If that callback never comes, they show 500 ms after the open. Measured on the emulator (60 Hz) over three opens: the blur landed 27 to 41 ms after the first frame was sent, and the cards showed 51 to 83 ms after it, 22 to 42 ms behind the blur. At 120 Hz, 3 frames are only 25 ms, shorter than that blur's slowest 41 ms, because the system's steps don't shrink with the frame. The 50 ms floor keeps the wait long enough there.
- Hidden means drawn at no opacity (`View#setTransitionAlpha`), not skipped: the cards' drawing is recorded during the wait, so the slide's first frame on a slow phone with a long list only moves them. Until they show, the window takes no touches and TalkBack doesn't see them.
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

- An open with a blur shows its cards about 50 ms after its window's first frame, then slides them in as before. They're laid out and drawn during the wait.
- The status and navigation bars keep light icons over a blurred Panel with no window dim. Android counts a window that blurs behind as dimming whatever its dim amount (`WindowState.applyDims`), and takes the bars' icon colour from that window, which asks for light icons (`DisplayPolicy`).
- The window's blur is still set once per open, and nothing changes it while the finger moves (ADR 0053).
- The waiting follows how AOSP adds the blur. An Android version or phone that adds it later can still show the Panel a frame early.
