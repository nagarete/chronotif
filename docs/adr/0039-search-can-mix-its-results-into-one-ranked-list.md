# Search can mix its results into one ranked list

A user asked in Feedback to choose how Search shows its results: by kind, as it does now, or as one mixed list. Search's Grouped layout already gives apps, contacts, Settings pages, calendar events and Files a card each, with a heading, in a fixed order. That order makes some results hard to reach: the contact Budi sits under every app whose name starts with "budi", and the Wi-Fi page under the apps matching "wifi". *Settings → Search → Results* now offers *Mixed*: those five kinds in one card without headings, ranked by how well each name matches. Grouped stays the default, for new installs too, since it's what everyone has learnt and it's predictable for muscle memory.

Mixed ranks by the name, not by time, as Search already ranked apps (ADR 0008): results aren't notifications, so the time-order rule doesn't apply. The rule, in `core/SearchMix.kt`:

1. **Match tier.** The whole name is the query; the name starts with it; a later word does; it's inside a word; it matched on something else (a contact's number, a song's artist or album, a file name holding the typed words apart). The first four are Search's existing app tiers with an exact match split out at the top, so a contact named exactly what was typed beats an app that only starts with it.
2. **Turns between kinds.** Within a tier, the kinds take turns in Grouped's order: an app, a contact, a page, an event, a file, then the next app. A single letter matches hundreds of apps; without turns they'd fill the first screen and Mixed would just be Grouped without headings.
3. **Each kind's own order.** Within a kind, the order Grouped uses: apps and contacts alphabetical, pages in their list's order, events soonest, Files newest.

What's pinned doesn't move: the answer on top (it's the reply to the query, not a match for it), a typed number's row right under it, then the list, then a bare word's Definition (a large card, not a row), the unlock row and the web with its hand-off rows last. Go opens the top row whatever its kind, since that's what "top" means in a ranked list.

Mixed ranks the same results Grouped shows after every *Show more*: every matching app, up to 20 contacts, 4 pages, 3 events and 20 Files. Eight rows show first, and *Show more* adds 30 at a time, as it does for apps. The privacy rule (ADR 0013, ADR 0023) holds in both layouts: when the lock screen hides content, contacts, events and Files aren't looked up, and the unlock row sits under the list.

Speed: the tiers are worked out on Search's own thread with the names Search already folds once, and only for what matched, a few dozen strings at most, plus up to 20 file names. Grouped does no extra work.

## Considered Options

- **Headings only, no Mixed.** Grouped already had them, so this would have changed nothing the user asked about.
- **Sort the mixed list alphabetically.** Simple to explain, but Files would lose newest-first and events soonest-first, and an exact match could sit below twenty others.
- **Kind order as the tie-break instead of turns.** Easier to describe, but for short queries Mixed would show only apps, which is what the request was trying to get away from.
- **Rank by use (most opened first), as launchers do.** Needs a record of what was opened from Search. Usage data counts kinds, never which result, and keeping such a record on the phone is a privacy decision of its own; not worth it for a layout choice.
- **Pin the Definition in the list as a row.** A Definition is a card of senses, not a one-line result, and a bare word's Definition sits low on purpose (ADR 0026).
- **Mixed by default.** People who've used Search since 0.2 would find its results moved without asking.

## Consequences

- Search's Settings page has a *Results* choice under the web search engine, and Usage data sends `set_search_layout` (`grouped` or `mixed`).
- Settings pages put an exact match first in Grouped too, since both layouts share the page ranking: `battery` lists Battery before Battery saver whatever the list's order.
- A new kind of result added to Search needs a place in `SearchMix.Kind`, which sets its turn.
