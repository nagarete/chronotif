# Search opens the new tabs a browser lets any app open

Supersedes ADR 0008 in part: Search now opens one thing a browser does, not just a query handed to it.

A user asked in Feedback for Chrome's *New tab* and *New Incognito tab* shortcuts in Search. Those shortcuts belong to the browser's launcher icon. Android lets only the default launcher or assistant read and start another app's shortcuts, so Search can't copy them. Some browsers do export their own way in, open to every app, so Search shows a **Tab row** for each one that works. See [the research](../research/browser-tab-shortcuts.md) for the sources.

- **Chrome and other Chromium browsers (Brave, and any other that keeps these parts).** *New Incognito tab* (*New private tab* outside Chrome) starts Chromium's exported Incognito launcher, which opens the tab itself. Without the Google signature, the tab opens without the keyboard. *New tab* opens the browser's search box: the address bar with the keyboard up, where what's typed opens in a new tab. Chrome's real New Tab Page only opens for Chrome's own signed intents.
- **Firefox.** *New tab* and *New private tab* send Firefox the same actions as its own icon shortcuts, which open its search bar in a new normal or private tab.

A Tab row shows only when the query asks for one and that browser can open it. The query can be *new tab*, *incognito*, *private* or *inprivate*, or the start of one of those of at least three letters. *new* alone doesn't count: it starts too many other searches. Up to two other words, before or after, must name the browser (*chrome incognito*, *new tab fire*). With no browser named, every browser that can gets a row, the default browser first, then by name. The rows come straight after the answer and before apps, because the query names the row. A browser that turns its way in off, as Chrome does when Incognito is blocked, loses that row.

On the lock screen, a Tab row asks to unlock first, like every other open from Search, and Chrome ignores intents while locked anyway. Opening one counts as a hand-off in Usage data, so no new field is added.

## Considered Options

- **Reading the browser's launcher shortcuts** (`LauncherApps.getShortcuts`): exact, and it would cover every app, but it needs the default launcher or assistant role, which ADR 0008 ruled out.
- **Chrome's `EXTRA_OPEN_NEW_INCOGNITO_TAB` on a web intent**: Chrome drops the intent unless Chrome itself sent it.
- **A *New tab* row that opens a blank page or the browser's home**: a web address isn't the New Tab Page, and opening the app resumes the last tab. The search box is the closest real thing, and Chrome's home-screen widget opens the same one.
- **Incognito Custom Tabs**: a private page inside Chronotif, not a tab in the browser.
- **Rows always shown under the web row, like the hand-off rows**: four or more extra lines under every query for something only asked for by name.
- **The default browser only**: simpler, but someone whose default is Firefox and who asks for *chrome incognito* would get nothing.

## Consequences

- The rows depend on parts of other apps that aren't a documented API. If a browser renames or drops one, its row goes away rather than failing, because each row shows only while the browser still has that part.
- Matching is English-only, as the rest of Search's words are.
