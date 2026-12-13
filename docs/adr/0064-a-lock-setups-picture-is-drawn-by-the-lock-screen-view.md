# A Lock setup's picture is drawn by the lock-screen view

A Lock setup (ADR 0063) can have a wallpaper of its own. Chronotif could set it as the phone's lock wallpaper through `WallpaperManager` with `FLAG_LOCK`, or draw it itself behind its lock-screen view. It draws it itself. *Settings → Lock screen → Setups → Wallpaper* is *Phone's wallpaper*, the default, which shows through as it always has, or *Own picture*, which Chronotif draws behind the whole view, under a Media player's blurred artwork.

Setting the system wallpaper on every switch would write over the person's own lock wallpaper, and a phone's built-in one can't be put back. It takes seconds and the full-size image on each switch, and on Android 12 and later a new wallpaper recolours the whole phone through dynamic colour, so swapping lock screens would repaint the launcher and every app. HyperOS's theme app and wallpaper carousel also reset or fight a wallpaper set from outside. Drawn by the view, a switch is instant and touches nothing outside Chronotif. The cost is that the picture shows only on Chronotif's view: the stock lock screen (after Back, or when the view doesn't show) keeps the phone's wallpaper, and Settings says so.

Picking a picture opens Android's photo picker, which needs no permission (as in ADR 0054), and Chronotif keeps a copy cropped to the screen's shape and scaled to its size, as Android fits a wallpaper, out of backups, one file per setup. A wake then only decodes it, never scales it. The picture of the setup in use stays decoded between wakes, one screen-sized bitmap in graphics memory rather than the app's heap (about 10 MB on a 1080 × 2400 screen), so the view has it in its first frame and a wake is no slower than with the phone's wallpaper. It's decoded when the app starts and after each wake, off the main thread, and let go when Android says memory is short; the next wake then decodes it again and fades it in. Setups with *Phone's wallpaper* keep nothing in memory. The switcher and the Settings Tab decode each setup's picture at their own small size and keep none of them.

The preview under *Settings → Lock screen → Clock* draws the setup's own picture when it has one, and the *Wallpaper behind the clock* row (ADR 0054) is offered only for a setup that shows the phone's wallpaper.

## Considered Options

- **Setting the system lock wallpaper (`FLAG_LOCK`).** Rejected, as above: it overwrites the person's wallpaper, recolours the phone and is slow to switch.
- **Both: drawn by the view, and set as the system wallpaper too.** Rejected for the same reasons; the stock lock screen matching isn't worth recolouring the phone on every switch.
- **Decoding the picture on each wake.** Rejected: on a slow phone the phone's wallpaper would show for a moment and then be covered. Keeping the one in use decoded costs one screen of memory, only while a setup uses its own picture.
- **A smaller, RGB 565 copy to halve the memory.** Rejected: gradients in photos band visibly at full screen.
