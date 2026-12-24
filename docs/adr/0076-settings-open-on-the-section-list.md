# Settings open on the section list

Superseded in part by [ADR 0097](0097-settings-pages-are-short-and-quiet.md): on a phone the search bar stays on the list, and a page has a bar with Back, its name and search.

On a phone, Settings' sections sat in a drawer that slid in from a ☰ button at the start of the search bar. People didn't find the ☰, so they missed sections they never saw. A phone now has no drawer: Settings open on the section list, and a section's page takes its place.

- **The list is the first screen.** It shows what the drawer did: the app's name and version, setup progress while it's unfinished, and the sections in their groups, with the count of steps left beside General and Search. Each group is a card of joined rows, as settings are on the pages, and each row ends in a › for the page it opens. The search bar stays above it.
- **A row opens its section's page**, with the page unchanged: its Tabs, its settings shown directly. A row only opens a page. It has no switch of its own, so nobody has to guess which rows are tappable.
- **Back from a page returns to the list**, and so does the arrow that takes the ☰'s place in the search bar. Back on the list is the first of the two Backs that leave Settings.
- **Settings open on the list each time.** Missing permissions still open General. A page another screen sends the user to (the Tutorial, the Quick Settings tile while Off, *New setup* on the lock screen) opens directly, and Back from it goes to the list. A rotation or a recreate for new colours stays where it was.
- **A wide screen keeps the list beside the page**, as the drawer already stayed there, and reopens on the last section. Two panes side by side is Android's usual layout for that width.

The list's page isn't built until a section is opened, so Settings open without building the General page.

## Considered Options

- **Keep the drawer**: it leaves the ☰ that people didn't find.
- **A home list with sub-pages inside each section**, as tried in #158: settings went behind rows that opened more pages, and it felt worse on the phone. Here only picking a section changed.
- **A grid of section icons without names**: several sections look alike without their names.
- **Reopen on the last section**, as before: the list would show only after a Back, and it's the list that shows what Settings hold.

## Consequences

- Moving between two sections takes Back and a tap, where the drawer took ☰ and a tap.
- Settings search still jumps straight to a setting's section and Tab.
