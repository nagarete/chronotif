# Search shows favourite actions and matches keywords

Custom actions (ADR 0060) are most often started from Search, opened by a gesture, so it needs to offer them with no typing and with very little.

**Favourites.** *Show when Search opens* in an action's editor puts it in an *Actions* row above the Suggestions, four to a line like them, before anything is typed. It shows whatever the Suggestions switch says (ADR 0040): that switch hides the apps Chronotif guesses, while a favourite is one the user picked.

**Keywords.** An action's optional keyword, typed as the first word, offers it at the top of the results with the rest of what's typed as its `{text}`: `yt https://youtu.be/…` offers *Transcribe* *With “https://youtu.be/…”*, and Go runs it. Keywords are matched whole and before everything else, since typing one asks for that action by name. Two or more letters that begin a keyword or a word of the name offer the action too, with no text yet. Case and accents don't matter, as for apps.

**Text first.** Tapping an action that takes text, before any was typed (a favourite, or a name match), puts its keyword and a space in the field instead of running it with nothing; the text, typed or pasted, goes after it. An action that takes text but has no keyword isn't sent with nothing: its card says to give it a keyword or share to it.

**Replies.** A check's or a request's reply shows on a card just above the field, where the eye already is, and stays until it's tapped, which copies it and puts it away, or until Search closes. An app, a link or directions opening closes Search, as any opened result does.

Search reads the library once when it opens, off the main thread, alongside its other lists, and matching a handful of actions costs nothing next to apps and contacts. Nothing goes over the network until an action is picked; typing a keyword sends nothing.

## Considered Options

- **Favourites inside the Suggestions row.** Rejected: four slots shared between apps the phone guesses and actions the user chose would push one out for the other.
- **Running a takes-text action with the clipboard.** Rejected: running with whatever was copied last could send something private to a server without the user seeing it. Typing the keyword shows what will be sent before Go.
- **Showing a reply as a toast in Search too.** Rejected: a toast is gone in a few seconds and can't be copied; an IP is often wanted elsewhere.
