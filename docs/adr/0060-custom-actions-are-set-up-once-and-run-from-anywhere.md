# Custom actions are set up once and run from anywhere

A contributor asked for Search plugins, then narrowed it to something smaller (#177): a library of actions the user sets up once and starts from wherever it's handy. His examples were opening RustDesk or a terminal at a saved connection, a URL, directions home, the public or local IP, a request to a personal server or a smart-home service (`lights off`, `server status`), and handing a link to a transcription or bookmarking service. He agreed that a third-party plugin system isn't needed.

*Settings → Actions* holds the library. Each **Custom action** has a name and one of six built-in kinds:

- **Open an app**, optionally at a link inside it (sent only to that app, so nothing else answers it) and with string extras. A work-profile or dual copy can only open at its launcher screen.
- **Open a link**: any address, `https://` added when there's no scheme; an app link (`rustdesk://`, `ssh://`) keeps its own.
- **Directions** to a place, by car, walking, bike or transit. Google Maps is the only map app with a public intent for turn-by-turn, so it's used when installed; any other map app gets a `geo:` link to the place.
- **Network check**: the public IP from Cloudflare's trace page (`one.one.one.one/cdn-cgi/trace`, which answers with the IP and nothing personal), the local IP from the active network's link addresses with no request at all, or whether the phone is online, by Google's empty `generate_204` page, the one Android's own check uses, with the time it took.
- **Web request**: method, address, headers and body, with the reply's status and its first 160 characters as the answer. Replies are read up to 64 KB.
- **Broadcast**: an intent action with extras, optionally sent to one app only. Tasker, MacroDroid and Automate trigger on these; a webhook to them is a Web request.

`{text}` and `{url}` in a template take what was typed after a keyword in Search (ADR 0061) or shared to the action (ADR 0062). In an address they're percent-encoded; in a body, header or extra they go in as they are. The model keeps every kind's fields side by side, so switching kind in the editor loses nothing typed.

The same action is a choice in the edge-handle gesture picker and the Lock-screen shortcut picker, under its own *Actions* heading. Both keep the action's id beside the gesture or corner, as An app keeps its app; `HandleAction.ACTION` and `LockShortcut.ACTION` are new entries with the key `action`, and nothing about the existing entries changed. Two corners may hold two different actions, as with apps. A deleted action leaves its gesture or corner saying so when used.

On the lock screen every Custom action asks to unlock first, from a corner or from Search: one may open an app, and a request may carry a token to a door, a light or a server, which someone holding a locked phone shouldn't reach. From a gesture or a corner, where nothing can be typed, an action that takes text and has a keyword opens Search with the keyword typed; any other runs with no text, its reply shown as a message. Failure messages use the toast the handle actions already use.

Nothing runs until the user picks an action, and nothing runs in the background: no service, no job, no polling. Checks and requests run on a thread of their own, never the main one, so a slow server never holds up reading or saving the library. A redirect is shown as its status rather than followed, since following would carry the headers, and any token in them, to wherever it points. The library is one JSON list in its own preferences file, read once per process off the main thread and kept in memory; Search, the pickers and Settings ask for it and fill in when it arrives. A request's header values are encrypted with AES-GCM under a key that lives in Android's keystore and can't be exported, before they're written; the file is already left out of backups and device transfers, so the key never needs to travel. If the keystore key is ever lost (a reset of the keystore, a restore by some other means), the headers can't be read back: they're dropped and the action is kept, and the user types them again. That's accepted over keeping a secret anywhere the key can't protect it. The editor says to put tokens in headers rather than in the address. Nothing about an action is logged, and Usage data counts only that one ran and from where.

Requests may use `http://`, since a server at home often speaks nothing else, so cleartext is allowed app-wide; every address Chronotif reaches on its own is https. The editor warns under an `http://` address that the request and its headers travel unencrypted.

## Considered Options

- **A plugin system for other apps.** Rejected with the contributor: the built-in kinds cover his cases, and a plugin API is a promise to keep and a door for other apps into Search.
- **Letting a request run from the lock screen without unlocking.** Rejected for now: convenient for lights, but it hands a stranger the same switch. A per-action *Run while locked* can be added if it's asked for.
- **Encrypting the whole library.** Rejected: names and kinds aren't secret, and decrypting everything on every Search open costs a keystore call for nothing. Header values are where tokens go, and the editor says so.
- **Jetpack Security's EncryptedSharedPreferences.** Rejected: deprecated, and a dependency for what the keystore does in a few lines.
- **A separate Intent kind with a full intent builder.** Rejected: Open an app covers activities with a link and extras, Broadcast covers automation apps, and anything else is better as a link.
