# Swipe actions find Gmail's buttons by Gmail's own titles

Supersedes [ADR 0069](0069-swipe-actions-give-each-direction-its-own-action.md) in part: Android's tag is no longer the only way Mark as read and Archive find the app's button.

A tester set swipes to Mark as read and Archive. Both worked on WhatsApp and Google Messages. On Gmail, both cleared the card. Gmail (2026.11.30) builds its mail buttons without a semantic action, on the phone and in the copies it makes for watches, so ADR 0069's tag finds nothing.

The tag stays the first choice for every app. When no button has it, Chronotif compares the buttons' titles with the app's own text for that button, read from the app's string resources by name (Gmail's `bt_action_archive`, for example). This isn't guessing from a label: the app wrote both sides, so they match in any language. It applies only to apps in a short table, `AppButtons.known`, today Gmail alone. An app is added once someone has checked how it names its titles.

- **Any language the app has counts.** An app can be set to its own language, and Android doesn't tell other apps which. Chronotif reads the titles in every language installed with the app. Play installs only the languages the phone uses. A copy of Gmail with all 90 took 0.9 seconds to read the first time on the emulator.
- **Never another button.** The table also names Delete, Remove label and Reply. A title any of these has, in any language, is dropped from Mark as read and Archive. In the 90 translations of Gmail 2025.03 no Archive title is shared with them.
- **No reading while dragging.** The titles are read on a background thread when the list is first drawn with Mark as read or Archive picked, and kept until an app in the table is updated or the phone's language changes. Until they're in, such a card says Clear and is cleared.
- **A drag keeps to what it started with.** What each side does is settled as the drag starts, for every Swipe action. Titles that load with the finger down count from the next drag, so the band doesn't change under the finger and letting go does what it says.
- **An app only in a work profile** is read in the phone's language alone, since Android gives no way to load it in another.

A card still falls back to Clear when the app doesn't offer the button. Gmail shows either Archive or Delete, chosen in Gmail under *Settings → General settings → Default notification action* (also called *Default email notification action*). Set to Delete, its cards have no Archive, and a swipe set to Archive clears them. Accounts in Gmail that aren't Google's get no Mark as read button.

If Gmail renames these resources, its cards go back to Clear, and the table needs the new names.

## Considered Options

- **The button's icon.** Needs no language, but it is a drawing, not a meaning: Gmail uses the same Archive icon for Remove label.
- **The buttons Gmail adds for watches.** Untagged as well. They do hold an Archive when the phone shows Delete, but pressing a button the card doesn't show would surprise people.
- **A list of translated labels in Chronotif.** Breaks whenever the app rewords one, and takes other apps' buttons for what they aren't.
