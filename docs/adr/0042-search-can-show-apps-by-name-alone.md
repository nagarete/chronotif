# Search can show apps by name alone

Someone asked through Feedback for a way to "show/hide apps icon" in Search. Search shows an app's own icon in four places: the suggestion row before typing, app results, and under the web row the private row, with the default browser's icon (ADR 0038), and the hand-off rows (ADR 0023). *Settings → Search → App icons* turns them off in all of them at once, so Search lists apps as text, the way minimalist launchers do. A switch that hid them in one place and kept them in another would look broken, and the request names apps' icons, not one row. It is on unless turned off, so nobody's Search changes until they pick it.

With icons off, nothing asks for them: Search never calls for an app's icon, so no icon is decoded or cached. That keeps Search's open as fast as with icons, or faster, on a slow phone with many apps. With icons on, they still load off the main thread as before.

The icon is how a work-profile app or a dual copy is told from the personal one, by its badge. Without it, two rows would read the same, so those apps get *(work)* after their name, as App levels marks them. Rows keep a 48 dp minimum height, Android's smallest comfortable touch target, so a list of names doesn't shrink into a strip that's hard to hit. The private row's and hand-off rows' text keeps its place under the web row's, so that card still reads as one column.

Only apps' own icons are covered. Contacts' photos and initials, Files' thumbnails, and the glyphs on Settings pages, events and the web row stay: they say what kind of row it is, not which app. The WhatsApp button on a typed number keeps its icon, since the icon is the whole button.

The switch lives under Settings → Search, not Appearance: it changes what a row holds and how tall it is, which ADR 0033 keeps out of Appearance. Search reads it when it opens, so a change shows the next time it does.

## Considered Options

- **Reading the request as hiding the suggestion row.** Not taken: the request names icons, and the row of names still helps reach a recent app in one tap. Hiding the row entirely can be its own switch if someone asks.
- **Hiding icons in app results only.** Rejected: suggestions and hand-off rows would keep app icons, so the switch would seem to half work.
- **An Appearance setting.** Rejected: it changes layout, which ADR 0033 keeps out of Appearance.
- **Keeping the 40 dp icon slot empty in app results.** Rejected: blank space at the start of every row is what someone turning icons off wants gone. The private and hand-off rows keep the indent only to line up with the web row above them.
