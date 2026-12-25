# Search waits a moment for Files

Changes how Search asks for [ADR 0023](0023-search-finds-files-and-hands-off-to-app-searches.md)'s Files. What they are and where they show stay the same.

Apps, contacts and the rest are ready in about 2 ms, but Search showed nothing until Android's file index had answered too. On a slow phone that takes over 0.1 seconds a letter, so with *Find files* on, results froze until typing stopped. The user chose to have everything else wait about 0.1 seconds for Files, then show without them, with Files joining when they're ready. On a phone that answers in time, everything appears together, as before.

- **The 0.1 seconds start when the other results are ready**, and typing on doesn't start them again. Otherwise someone typing a letter every 0.06 seconds would still see nothing until they stopped.
- **A query that's out of date is stopped**, also when it's running, so the newest never waits behind it. A stopped or failed query isn't an answer of "no files".
- **Late Files only add their card.** The other cards, the scroll position, *Show more*, thumbnails on their way and the row a keyboard or TalkBack is on stay as they are. The card waits for a finger on the results to lift and for scrolling to stop. When it goes in above what's on screen, what's on screen stays put.
- **The card stays while a word is typed on.** Every file that matches `invo` matched `inv` too, so Search keeps the answers it got while it's on screen and picks the files that still match. An answer cut off at twenty can only miss older files, so the ones that come later go under those already showing. An answer that wasn't cut off is complete: then the index isn't asked again, unless its change count says a file was added, changed or removed since. Android decides how letters outside A to Z match, so for those it's always asked, and the files Search matched itself show only until it answers.
- **Leaving stops the query and drops the kept answers**, and coming back asks again. ADR 0023's "no index of its own" still holds: at most 24 answers of twenty files, for as long as Search is on screen.

## Considered Options

- **Never wait**: the fastest first result, but Files would come a moment later on every phone, and the rows under them would move on nearly every letter.
- **Always wait**: nothing ever moves, but that's the freeze.
- **Leave the Files card out until the index answers**: simpler, but on a slow phone the card would go and come back on every letter.
