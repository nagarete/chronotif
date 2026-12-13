# Card size scales the Panel's notification list

Someone asked for bigger notifications in the Panel: "makes the notification in the panel bigger ... we can adjust how big is the panel" (following issue #177, where a contributor wanted a bigger panel clock for tablets). The system font size already makes text bigger, but it changes every app, and it leaves icons, thumbnails and spacing where they were, so cards get cramped rather than bigger.

*Settings → Panel → General* gets a **Card size** slider, 80% to 150% in steps of 5, at 100% by default, so no Panel changes until it's moved.

- **One factor, applied once.** The Panel's list is built from a context whose screen density is the phone's times the Card size, through Android's own `ContextThemeWrapper.applyOverrideConfiguration`, with the Panel's theme rebuilt on the scaled resources so what the theme resolves, such as a vector icon's size, scales too. Every size a card uses is in dp or sp, so its text, app icon or Avatar, thumbnail, buttons, padding and the gaps between cards all scale together, and the system font size still applies on top. It's decided when the Panel is built, never per card or per frame, so recycled rows, live updates and scrolling cost the same as before. At 100% the list gets the Panel's own context, so the default is exactly the Panel from before. A change takes effect the next time the Panel opens, as other Panel settings do.
- **The whole list scales, not only the cards.** Section names (NEW, EARLIER), their Clear chips, the "2 running" pill, App and Conversation stacks, expanded cards, calls and the Media player are all built from the same list, and a 150% card under an 80%-looking section name reads as a mistake. A card's Preview, its snooze time picker and the image viewer open from the card, so they match it.
- **The header doesn't scale.** It has its own Clock size (ADR 0057), and the list's side inset stays at the header's, so the cards and the clock still line up.
- **The lock-screen view doesn't follow.** Its layout is built around its own sizes: Clock position and Clock size (ADR 0036), the Pile's slivers, and the room kept above *Tap to unlock*. Scaling its cards would change where the clock rests and how much of the Pile shows, which those settings were set against. The setting is in *Settings → Panel*, and it says the Panel. If the lock screen wants the same, it gets its own setting.

## Considered Options

- **Scale each size by hand in CardView** (a factor on every `dp()` and text size): many call sites to keep in step, and anything missed stays at the old size. Overriding the density does the same in one place, and it's the documented way Android builds views at another density.
- **Scale the drawn views** (`scaleX`/`scaleY`): blurry text and thumbnails, wrong touch areas, and text no longer wraps to the new width.
- **Text only**: what the system font size already does, and what the person asking found wasn't enough.
- **Follow it on the lock screen too**: see above.

## Consequences

- At 150% with a large system font, titles still keep to one line and end in "…", and bodies wrap as before; cards get taller, so fewer fit on screen.
- Small buttons keep a touch area of at least 48 dp at the screen's own density, centred on each, whatever size they're drawn: a card's chevron, action chips and reply send button, and an open stack's Show less and ×. At 80% they're drawn smaller than before, but they're no harder to hit.
- Pictures stay sharp at 150%: a thumbnail (44 dp, 66 dp at 150%, about 200 px on a 420 dpi phone) is decoded at up to 720 px, and a big picture at up to the screen's longest side, as before.
- Checked on screen at 80%, 100% and 150% on the emulator: plain cards, App and Conversation stacks collapsed and opened, a long card expanded, section names, Clear and the running pill, and 150% with the system font at 1.3. Covered by tests rather than on screen: action chips and their size, the lock-screen view keeping its size, a kept Panel rebuilt after the slider moves, and the 48 dp touch areas. Not checked on screen: a Media player, an ongoing call and the reply box, which are built from the same scaled context.
- Usage data sends `set_card_size` (percent).
