# Settings can be saved to a file and read back

Supersedes in part [ADR 0030](0030-android-backs-up-settings-only.md), which left an Export/Import file for later. Android's backup stays as it is.

Android backs up an app about once a day, and only while it isn't running, which Chronotif nearly always is. So someone who reinstalls, or moves to a phone Android's transfer doesn't reach, still sets everything up again. A tester asked for a file they can keep. *Settings → General → Backup* now has *Export settings* and *Import settings*, through Android's own file picker, with no permission.

- **The file holds what Android's backup holds.** Every setting, App levels and Lock setups among them. Nothing that comes from notifications is in it, and neither are Lock setups' pictures.
- **Custom actions are in it, without their headers' values.** Gestures and corners name actions by id, so without them a reinstall would leave those doing nothing. A header's value is where a token goes (ADR 0060), and a file can be sent to anyone, so only the header's name is written. Addresses and bodies are readable in the file, as the editor already says to keep tokens out of them.
- **It's one readable JSON file** with a format number. A setting the reading version doesn't know is skipped, and one the file lacks takes its default. The format number goes up only when an older version could no longer read the file, and that version then says so.
- **Importing replaces every setting, after asking.** Mixing two sets of settings would give a result nobody picked. Custom actions are added instead: those on the phone stay, and one with the same id takes the file's version.
- **A bad file changes nothing.** The whole file is checked before anything is written. Each value has to be of its setting's own type, because another type under a key would crash every start after it. The settings are then written in one step.

What this phone's own answer decides:

- **Usage data stays off when it's off here**, whatever the file says. A file that has it off turns it off.
- **A saved header value stays with its address.** When the file's version of an action goes to another address, the phone's header value isn't carried over, or a file could send a token to someone else's server.
- **A Lock setup keeps its picture** when this phone has one for it, and shows the phone's wallpaper otherwise. Pictures of setups the import removed are deleted.

## Considered Options

- **Header values in the file, behind a password**: a complete backup, but a password to forget and encryption to explain, for something typed once.
- **Leaving Custom actions out**, as Android's backup does: simplest, but it breaks the gestures and corners set to one.
- **Merging settings**: which side wins would need explaining for each one.
- **Saving a backup by itself now and then**: it needs a folder granted and work in the background. Nobody asked for it.

## Consequences

- A new setting has to be given its type in `SettingsBackup`, or an import would drop it. `SettingsBackupTest` fails until it is.
- A switch that needs a permission works as off until it's granted, as after Android's backup.
- The file names the apps someone made Priority, Quiet or Excluded, and the apps their gestures open. It goes only where they save it.
