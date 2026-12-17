# Search blurs its own window, and the Panel's blur keeps a faint dim

Partly superseded by [ADR 0074](0074-the-panels-window-blurs-its-own-surface.md): the Panel's overlay blurs its own window too, with no faint dim.

Partly supersedes [ADR 0059](0059-the-panel-waits-for-its-blur.md): the Panel's window no longer blurs over no dim at all. The rest of ADR 0059 stands.

A tester's Pixel 7 on a recent Android 17 update showed the Backdrop's blur seconds late, then flickering in and out: about 3 s after the Panel had opened, and about 6 s after Search had. The Pixel's own shade blurred at once. Instant blur (ADR 0053) didn't help, and starting a screen recording made the delay go away at once.

Both used blur behind (`FLAG_BLUR_BEHIND`). Android draws that blur on a layer of its own under the window, the same layer it dims with (`WindowState.applyDims`). Neither had a window dim on that layer: Search draws its dim itself (ADR 0041), and since ADR 0059 the Panel does too. The system shade instead blurs its own window's surface.

The same build on stock Android 17 QPR1 and QPR2 emulators blurred both within one frame, and still did with SurfaceFlinger's layer caching turned on, as Pixels have it. So it isn't Android 17 alone, nor the Panel's waiting and fading. What on the Pixel holds the blur back can't be found without the phone. Two changes keep the blur off the path that was late:

- **Search, and the Panel when it's an activity, blur their own window** (`Window#setBackgroundBlurRadius`), as the shade does, instead of blurring behind it. Set in `onCreate`, before the window is attached, the blur is drawn with the window's first frame. The window turns its blur off and back on with the phone's, as for Battery saver, as blur behind did.
- **The Panel's overlay window keeps a window dim of 1% (`Backdrop.BLUR_DIM`) whenever it blurs.** It can't blur its own surface, because that needs a `Window` and the Panel is a bare view added to the window manager (#182). Before ADR 0059, its window blurred over the Backdrop's dim. A 1% dim fades in over about 2 ms (200 ms × the dim), so the fade that made ADR 0059 drop the window dim, which held the blur back, doesn't return. Over the Backdrop's own dim it darkens the screen by 1%, too little to see. Soft and Bright, which have no dim, get 1%.

## Considered Options

- **Move the Panel to a Dialog's window and blur its own surface too** (#182): the shade's way for the Panel as well, and the blur could then follow a pull. But focus, Back and the kept Panel all change with it. If the tester's next build shows Search fixed and the Panel still late, it's next.
- **Give Search the faint dim too, instead of its own blur**: that tests one idea twice. With Search on its own blur and the Panel on the dim, one test on the tester's phone says which works.
- **Keep a virtual display running, as screen recording does**: it needs the recording consent each time, shows the cast icon and costs battery.
- **Leave it and suggest Blur at 0**: the Pixel 7 is a common phone, and the update will reach more of them.

## Consequences

- Search's and the activity Panel's blur comes with their first frame.
- No window in Chronotif blurs over a dim of nothing any more.
- On the Android 17 emulator, Search, the Panel and the activity Panel look as before, with the blur there before their content.
- Neither change is proven on the Pixel, since the emulators never showed the delay. The tester's next nightly does. If the Panel is still late there and Search isn't, #182 follows. If both are still late, it's the platform's, and it goes to Google.
