# The Held order keeps cards in place after a clear

Superseding in part [ADR 0004](0004-earlier-stacks-an-apps-neighbouring-cards.md), whose stacks sat where their newest card would sit at every change.

A user cleared the first mail of an open Gmail App stack in Earlier, and the stack jumped down the list. It now sorted by its next mail, which was older. Every section sorted newest first again at every change, so a clear could move cards the user hadn't touched, and working down a list meant finding your place again after each swipe.

While the Panel is open, and while the lock-screen view is awake, the list keeps a **Held order**: the order it had when it opened or woke, minus whatever has been removed since, plus whatever has arrived. A removal takes only that card away, whatever removed it: a swipe, Preview → Clear, a stack's ×, or the app cancelling its own notification. The other cards stay where they were. A stack only loses cards while held: it neither takes in a neighbour nor splits, even though its 30-minute window now counts from a different card. A notification with new activity is an arrival and goes to the top of its section, as before, so nothing new hides below older cards. The next open of the Panel, or the next wake, sorts everything by time again. Time order is still what the list shows each time it opens. The Held order only stops a clear from rearranging the cards still on screen.

*Settings → Panel → General → Keep the order while open* turns it off, on by default, and covers the lock-screen view too. Off, the list sorts again after every clear, as before.

## Considered Options

- **Hold only inside an open stack**: fixes the report, but a collapsed stack or a Conversation stack would still jump after a clear, and the list would behave two ways.
- **Sort again after a few seconds, or when scrolling stops**: cards would move on their own while the user reads.
- **Never sort again until a check**: a list that stays out of time order across opens contradicts the product's one rule.

## Note, 2026-12-22

A card swiped away leaves the list at once, while Android or the app takes its notification away (WhatsApp takes a few seconds after Mark as read). Until then it keeps its place in the Held order, so a card the app leaves up comes back where it was rather than as an arrival.
