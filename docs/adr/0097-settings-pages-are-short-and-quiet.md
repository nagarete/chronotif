# Settings pages are short and quiet

The section list (ADR 0076) read well, but the pages behind it felt heavy. On Edge handle the first setting started about 40% of the way down the screen, below the search bar, the Tabs, a large title and a filled switch bar. Every picked option was a filled block in the accent, as loud as a button, and a Left or Right choice took as much height as a preview. The pages keep every setting, picture and one-tap control, and take about half the height.

- **One bar.** On a phone a page starts with Back, its name and a search icon in one line, then its Tabs. Edge handle's own switch sits in that bar, so it still shows on every Tab. The search bar stays on the section list. A wide screen keeps its search bar, its large title and the filled switch bar, since the list beside the page has the room.
- **A setting takes one line where it fits.** The name is at the start and its options, slider or colours at the end. Options go under the name when the text is too long or too large for one line, and tiles drop to fewer columns.
- **The accent is for what you act on.** Switches, sliders and the main button use it. A picked option or Tab gets a light tint of it.
- **Settings come before extras.** *Open panel now* and the Quick Settings tile sit at the end of their pages. Previews stay at the top, and the lock clock's sits beside its switches.
- **Things sit where they're looked for.** The Accent colour is on Appearance → Style. *Show weekday* and *Short weekday* are one row, *Weekday*: Off, Short or Full. *Short month* is *Month*: Short or Full. The saved settings under them are the same ones, and Off keeps how the weekday was written.
- **Setup goes away when it's done.** General's progress card shows only while a step is left. Search's checklist is one card of single lines, each with its Allow or Turn on button in the same column, so it can be tapped straight down. A done step shows a check. One *Not now* puts off what's left, and the card goes. The switches on Finds do the same things afterwards. The Search widget and tile have rows of their own below, and no longer count as steps left.

## Considered Options

- **Rows that show a value and open a picker**, as Android's own Settings do: shorter still, but it hides the options and the pictures and adds a tap to every change. Shown as a mockup, it was worse than what was there.
- **Sub-pages behind the rows**: tried in #158 and rejected (ADR 0076).
- **No checklist on Search**, only the switches on Finds: tried here. Going down a list of Allow buttons is the quickest way to set Search up, so it stayed in a smaller form.

## Consequences

- Settings search finds *Weekday* and *Month* by their old names too.
- A step put off before this change stays put off. An install whose only step left was the widget has none left.
