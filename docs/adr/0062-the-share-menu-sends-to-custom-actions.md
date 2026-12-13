# The Share menu sends to Custom actions

The contributor's follow-up on #177: instead of copying a YouTube link, opening Search and pasting it after a keyword, he'd tap Share and pick the action. The same goes for an article to a reading service, a link to a bookmarking service, or a file to his own server.

Chronotif appears in Android's Share menu as *Chronotif action*. Picking it opens a sheet of the Custom actions (ADR 0060) that take what was shared, and picking one runs it with the shared text as `{text}` (and its first link as `{url}`), or the shared file as a request's body when the body is exactly `{file}`. A reply shows on the sheet; an app or a link opening closes it. Picking is always a tap, even with one action, so a stray share sends nothing anywhere. The phone is unlocked when sharing, so nothing asks to unlock.

The entry is two activity-aliases of one activity, both off in the manifest: one for `text/plain`, which is how Android shares text and links, and one for images, video, audio and documents. Each is turned on only while at least one complete action takes what it receives, and off again when the last one goes; the package manager is called off the main thread after each save. Someone without such an action never sees Chronotif in the Share menu, and nothing runs until a share is picked. Files are read whole before sending, so they're capped at 25 MB.

## Considered Options

- **Each action as its own Direct Share target.** Rejected for now: it needs sharing shortcuts published and kept in step with the library, and HyperOS's own share sheet doesn't show Direct Share targets. One entry and a sheet work everywhere.
- **Always listing Chronotif.** Rejected: an entry that opens to "no action takes this" is clutter in a menu everyone uses daily.
- **Forwarding a shared file to an Open an app action.** Rejected: the Share menu already sends files to apps directly.
