# The lock-clock preview shows the real wallpaper

Superseded in part by [ADR 0064](0064-a-lock-setups-picture-is-drawn-by-the-lock-screen-view.md): for a Lock setup with its own picture, the preview draws that picture, and the *Wallpaper behind the clock* row isn't offered.

The preview in *Settings → Lock screen → Clock* drew the clock over a stand-in gradient (ADR 0036), since reading the wallpaper needs a storage permission. Clock position is there to put the clock under a face or a skyline in the wallpaper, and against a gradient that's guesswork: someone set it, locked the phone, and went back to move it again.

Since Android 13 an app reads the wallpaper only with All files access. The build with Search's Find files already declares it (ADR 0023), so when it's granted the preview draws the lock-screen wallpaper, or the home one when the lock screen shares it, cropped to the screen's shape as Android fits it. The phone's built-in wallpaper has no file, and Android hands it over only as a full-size image, which is drawn down to the preview's size and let go. Without that access, in the Play build that doesn't declare it, with a live wallpaper that has no file, or on a phone that keeps its lock wallpaper where Android's call doesn't find it, a *Wallpaper behind the clock* row under the preview offers *Pick*. It opens Android's photo picker, which needs no permission, and Chronotif keeps a copy no longer than 1280 px on its longest side, out of backups, until *Remove*. A picked picture wins over the wallpaper read from the phone, since picking one says the phone's was missing or wrong. With neither, the stand-in stays.

In that build, while access is off, the row also has *Allow access*, which opens Android's All files access page for Chronotif, so it's one switch away instead of a search through the phone's Settings. It's offered, never asked for on its own: nothing opens unless the button is tapped.

The picture is decoded off the main thread at the preview's own size; the stand-in shows until it's ready, so the page opens no slower. Coming back from Android's All files access page redraws the row and the preview.

## Considered Options

- **Leaving All files access to Find files, with no button here.** Rejected by the person who asked: finding the switch through the phone's Settings was the hard part.
- **Asking for All files access as soon as the page opens.** Rejected: Android's page warns about every file on the phone, too much to push for a preview.
- **Only the photo picker.** Rejected: the picked copy goes stale when the wallpaper changes, and with access already granted there's nothing to pick.
- **Keeping a link to the picked photo instead of a copy.** Rejected: the photo can be moved or deleted, and the preview would lose it.
