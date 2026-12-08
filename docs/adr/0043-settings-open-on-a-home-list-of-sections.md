# Settings open on a home list of sections

Settings had grown to thirteen sections in a drawer, and a phone hid that drawer behind a menu button, so Settings opened on whichever page was last open with no sign of the rest. Pages had grown long too. Panel held nine rows of header settings above the three about the Panel itself. Search showed its setup checklist and then the same six features again as switches, followed by fifteen rows explaining what Search can do. The person who asked called it messy and confusing, with a lot of scrolling even within one section.

Settings now open on a **home list**: the sections, each a row with its name and a line on how it's set, with Settings' search at the top. There are nine sections where there were thirteen: General, Panel, Appearance, Ways to open, Lock screen, Search and Updates, then Help and Privacy and about. A section opens as a page. A part of a section that's too long to share its page opens from a row there as a page of its own, as App levels already did: *Panel → Clock and date*, *Ways to open → Edge handle* and *Status-bar swipe*, *Lock screen → Clock* and *Shortcuts*, *Search → What Search finds*. A row that opens a page says how that page is set. Back goes up one page at a time. The second Back that leaves Settings (#102) applies only on the home list, the one place where Back would leave. A screen 600 dp or wider keeps the home list beside the page, as the drawer was.

- **Ways to open** gathers the edge handle, the status-bar swipe, and the Quick Settings tile with Open panel, which were two sections and part of a third. The edge handle's row carries its switch, as Android's rows with a page and a switch do, so turning it off doesn't take going in.
- **Help** holds the Tutorial, Tips, What Search can do and Send feedback: things to read or try, apart from the settings. What Search can do moved there from Search's page.
- **Support** is the last row of Privacy and about rather than a section of its own. The Support sheet leads to it as before.
- **Search's checklist and its switches are one list** on What Search finds, under the checklist's card. *Not now* is on the card and puts every step still left off at once; each row no longer has its own.
- **General** folds the permission steps into one *Permissions · All allowed* row once both are allowed. While one is missing, the steps fill General as before, and Settings open there instead of on the home list.
- **Appearance stays one page**, with its preview pinned above the controls on a screen tall enough (640 dp), because every slider there is set by watching the preview.
- Settings no longer reopen on the last page. They open on the home list each time, where every section can be seen; the last page meant something different each time.

Settings' search keeps finding every row. A result shows the page's full path (*Ways to open › Edge handle › Placement*). A row that only opens a page isn't a result; the page is, by its name.

## Considered Options

- **Keep the drawer and only split long pages.** Rejected: on a phone the drawer is hidden, and the list of sections was most of the confusion.
- **Collapsible groups within a page.** Rejected: a collapsed group hides how it's set, and that isn't how Android's own Settings work.
- **An "Advanced" page for rarely changed settings.** Rejected: what counts as rare differs from person to person, and such a page fills up with whatever doesn't fit elsewhere.
- **Splitting Appearance into Style, Background and Cards pages.** Rejected: each page would need its own preview, and comparing Styles while moving sliders would take extra taps.
- **Fragments or AndroidX Preference.** Rejected for this change: Settings are plain views built in code from shared row helpers, and moving to a library would mean rewriting every row for no difference people can see. The pages are now built one file per section.

## Consequences

- Each page's rows still come from res/xml/settings_search.xml, now listed by page, and SettingsSearchTest holds every page to it.
- The Tutorial's buttons into Settings open Ways to open → Edge handle and What Search finds directly.
- Nothing about what each setting does changes, and no setting is added or removed.
