# Android backs up settings, and nothing else

Superseded in part by [ADR 0109](0109-settings-can-be-saved-to-a-file.md): settings can also be exported to a file and imported again.

Chronotif kept everything out of Android's backup, and the website and guide promised it. That meant a new phone or a reinstall started from default settings, so anyone who had set up the edge handle, Search and the lock screen had to do it all again.

Android's backup (Google's cloud backup and phone-to-phone transfer) now carries the settings. Everything that comes from notifications stays on the phone and out of every backup: the last check, snoozes, when apps last notified, and Usage data waiting to be sent.

## Considered Options

- **Keep everything out of backups**: the strictest promise, but it costs every user their setup whenever they change phones, and the settings say nothing about what the user received.
- **An Export/Import file in Settings**: the only backup that works for uninstalling now and reinstalling a minute later, since Android backs up about once a day. It's left for now: ADR 0029 removes the main reason to uninstall, and the file format would have to keep working across versions.

## Consequences

- Settings live in a preferences file of their own, apart from the notification-derived state, so the backup rules can include one file and leave out the other.
- Some settings belong to the phone, not the person. The fingerprint sensor fit is backed up with the phone's model and is used only on that model. The Quick Settings tiles' "added" flags, update offers, cached currency rates and where the Tutorial was left mid-way aren't backed up at all.
- A backup can't carry Android's permissions. A restored switch that needs one (Contacts, Calendar, Calls or Files in Search, the Status-bar swipe, the Edge handle) stays as the person left it but works as off until the permission is granted, and the setup checklist offers the missing grants.
- A restored *Definitions* has no dictionary, since the dictionary is kept out of backups. It downloads the way an update's newer dictionary does, on Wi-Fi with the battery not low, because nobody just tapped it.
- Usage data keeps the person's choice, so off stays off, but not the install ID or the events waiting to be sent. A restored phone gets a fresh ID, so two phones never show up as one person.
- Finished Tutorial parts, What's new seen, the Support sheet's history, and the Auto-update and Nightly choices come back, so nothing asks again.
- The website's and guide's "excluded from backups" wording now covers only the notification-derived state.
