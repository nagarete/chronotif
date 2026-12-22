# A repost that alerts is an arrival

A notification other than a conversation used to arrive again only when its title or text changed, so a timestamp refresh or a progress update wouldn't bring a checked card back to New. On the 17T Pro, T3 Code posted its notification for a thread again with the same title and text, five minutes after the first and three minutes after a check. Android rang for it, but Chronotif kept the card's first time, so it went straight to Earlier and was never New. To the user, cards were reaching Earlier without being seen.

We chose to count a repost with the same text as an arrival when Android alerts for it: its channel's importance is Default or higher (it rings, buzzes or pops up) and the app didn't mark it to alert only once. Its post time must also be later than the last post seen for that key, so the same post delivered twice isn't a second arrival.

Considered:

- **Every repost not marked alert only once**: some apps refresh unchanged notifications on silent channels, and those cards would keep jumping back to New with nothing to see or hear.
- **Android's last audible alert time** (`Ranking.getLastAudiblyAlertedMillis`): misses pop-up-only alerts and every alert while the phone is on silent, which is when the lock-screen view matters most.

Conversations keep their own rule (a new incoming message), since chat apps repost the whole conversation on every change.
