# Swipe actions find Gmail's buttons by Gmail's own titles

Superseded in part by [ADR 0080](0080-an-apps-confirmation-of-a-pressed-button-stays-hidden.md): the titles are also read when a Gmail card is opened or held up in the Preview, and Delete's titles are read too.

Supersedes [ADR 0069](0069-swipe-actions-give-each-direction-its-own-action.md) in part: Android's tag is no longer the only way Mark as read and Archive find the app's button.

A tester set swipes to Mark as read and Archive. Both worked on WhatsApp and Google Messages. On Gmail, both cleared the card. Gmail (2026.11.30) builds its mail buttons without a semantic action, on the phone and in the copies it makes for watches, so ADR 0069's tag finds nothing.

The tag stays the first choice for every app. When no button has it, Chronotif compares the buttons' titles with the app's own text for that button, read from the app's string resources by name (Gmail's `bt_action_archive`, for example). This isn't guessing from a label: the app wrote both sides, so they match in any language. It applies only to apps in a short table, `AppButtons.known`, today Gmail alone. An app is added once someone has checked how it names its titles.

- **Any language the app has counts, the phone's first.** An app can be set to its own language, and Android doesn't tell other apps which. Chronotif reads the titles in the phone's languages, uses them at once, then reads every other language installed with the app. Play installs only the languages the phone uses, each as its own APK, and only those are read. Until the rest are in, a card counts only when all its buttons have titles from the phone's languages, since the same word could be another button in a language not read yet. On the emulator, a Gmail with all 90 languages had the phone's in 0.01 to 0.24 seconds and the rest in 0.6 to 1.3 seconds. The titles aren't saved to disk: they are usable 0.2 to 0.4 seconds after the process starts.
- **Never another button.** The table also names every other button Gmail puts on a mail: Delete, Remove label, Reply, Reply all, Copy code, Track and the answers to an invitation. A title any of these has, in any language, is dropped from Mark as read and Archive. In the 90 translations of Gmail 2025.03 no Archive title is shared with them.
- **No reading while dragging.** The titles are read on a background thread as notifications arrive, when Mark as read or Archive is picked. They are kept until an app in the table is installed or updated, in the user's own profile or a work profile, or the phone's language changes, and are then read again. A read that fails, as a paused work profile's does, is tried again after a minute at the earliest. Until the titles are in, such a card says Clear and is cleared.
- **A drag keeps to what it started with.** What each side does is settled as the drag starts, for every Swipe action. Titles that load with the finger down count from the next drag, so the band doesn't change under the finger and letting go does what it says.
- **An app only in a work profile** is read through that profile. Android 11 gives no way to load it in another language, so there it is read in the phone's language alone.

A card still falls back to Clear when the app doesn't offer the button. Gmail shows either Archive or Delete, chosen in Gmail under *Settings → General settings → Default notification action* (also called *Default email notification action*). Set to Delete, its cards have no Archive, and a swipe set to Archive clears them. Accounts in Gmail that aren't Google's get no Mark as read button.

If Gmail renames these resources, its cards go back to Clear, and the table needs the new names.

## Considered Options

- **The button's icon.** Needs no language, but it is a drawing, not a meaning: Gmail uses the same Archive icon for Remove label.
- **The buttons Gmail adds for watches.** Untagged as well. They do hold an Archive when the phone shows Delete, but pressing a button the card doesn't show would surprise people.
- **A list of translated labels in Chronotif.** Breaks whenever the app rewords one, and takes other apps' buttons for what they aren't.
