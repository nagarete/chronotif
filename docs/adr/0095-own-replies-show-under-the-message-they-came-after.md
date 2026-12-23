# Own replies show under the message they came after

A tester who replied to a WhatsApp chat from its notification asked to see the reply, as the system shade shows it. Apps add the reply to the notification, but Chronotif shows one card per incoming message (ADR 0002) and left the user's own messages out, so after replying nothing on the card said it had been answered.

An **Own reply** now shows as a quieter "You: …" line on the card of the message it came after.

- **Not a card, and never New.** The reply doesn't count, and the card keeps its message's time, so replying never moves a chat. A conversation that lists only Own replies sits in Earlier, unless it's pinned.
- **Each in its place.** A reply goes under the message the app lists before it, not the one before it in time, since a sender's clock can be ahead of the phone's. In an opened stack every reply sits under its own message. Of several in a row, a closed card shows the latest on one line, and the opened card and the Preview show all of them.
- **It goes with its message.** Clearing the message's card takes the replies under it along.
- **The lock screen treats it as a message.** It shows where the messages show and is hidden when content is hidden.
- **Replies show wherever they were sent from**, as long as the app lists them and lists a message before them. With nothing before it, a reply has no card to sit on and is left out. Chronotif keeps no copy of what was typed, so an app that doesn't add the reply to its notification shows none.
- **Yours by key, else by name.** Android's own layout compares one side's key with the other's name when only one has a key, which would turn a reply from a keyed sender into a New card. Names decide there instead, unless that leaves nobody else in the chat: TikTok gives the user and whoever wrote the same name, and a real message must not be kept out of New. So a chat that lists only the user's messages, with only the name to say so, still counts as incoming.
- **No setting.**

## Considered Options

- **Replace the card's text with the reply, as the system shade does**: matches Android, but hides the message that was answered.
- **A card of its own in the stack**: the reply would add to the count, need its own clearing, and either move the chat or sit in the list at a time the user didn't receive anything.
- **Only the latest reply**: less text, but an opened stack would read as if earlier messages went unanswered.
- **Only replies typed in Chronotif**: Chronotif would have to remember what was typed, and a reply from the system shade would still be missing.
- **Never on the lock screen**: safer for what the user wrote, but *Hide sensitive content* already covers both sides of a chat.
