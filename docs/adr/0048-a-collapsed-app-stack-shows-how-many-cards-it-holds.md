# A collapsed App stack shows how many cards it holds

Adds to [ADR 0004](0004-earlier-stacks-an-apps-neighbouring-cards.md), which it doesn't change.

A collapsed Conversation stack carries its message count on the Avatar, but a collapsed App stack showed only slivers. A user reported that Gmail and Google Messages "don't show the notification number": next to chats with counts, their stacks of several mails, or of one-message SMS from different senders, looked as if the count was missing. So a collapsed App stack now shows how many cards it holds, in the same badge on its icon or Avatar. This applies wherever App stacks show: Earlier, Priority and the lock-screen Pile.

The count is of cards, not messages. A one-message chat inside the stack counts once, so the number matches what opening the stack shows and how the "N earlier" pill counts. An app's group summary isn't a card when its children show, so it isn't counted.

## Considered Options

- **Slivers only (as before)**: the slivers say "more than one" but not how many, and the stack reads as broken next to counted chats.
- **Count messages**: a chat inside an App stack shows a single message, so the number is the same today. It would stop matching the cards that opening the stack shows if that ever changed.
- **Count in Earlier only**: Priority's App stacks and the Pile's card would look different from the same stack in Earlier.

## Consequences

- The badge means "how many are folded here" for both kinds of stack: messages for a Conversation stack, cards for an App stack.
- The 30-minute neighbour rule and how stacks form are unchanged.
- The website demo mirrors this.
