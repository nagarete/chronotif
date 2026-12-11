# Stacking chats from different people can be turned off

Adds to [ADR 0004](0004-earlier-stacks-an-apps-neighbouring-cards.md), which it doesn't change.

ADR 0004 lets a conversation showing one message join its app's App stack like any other card, so four TikTok chats that arrived together fold into one stack. With the stack's count added (ADR 0048), the owner looked at an opened stack of Google Messages chats from Leo, Maya, Leo, Maya and wasn't sure that mix is what everyone wants, and asked for a choice. So *Settings → Panel → General → Stack chats from different people* decides it. On (the default, for new and existing installs) is ADR 0004 as it was. Off, a chat's card stacks only with cards from the same chat, as iOS Messages groups by conversation.

A card is a chat when Android marks it as a message or it carries a list of messages (`Content.isConversation`). The same chat means the same conversation shortcut, else the same chat title, else the same notification title (a one-to-one chat's title is the sender). Android gives each chat one notification, but some apps post each message as its own, and those still fold together when the switch is off.

## Considered Options

- **Off for everyone**: reverses ADR 0004's TikTok case for people who liked it.
- **Per app, on the app's page under App levels**: that page is about where an app's cards go. Few people would set stacking app by app, and it can be added there later if asked for.
- **A summary line under the stack ("from Leo and Maya")**: with the switch off the mix it explains is gone; Gmail's stacks would gain a line, and a hidden lock-screen card couldn't name anyone. Left out.
- **Off folds nothing for chats at all**: an app that posts each message of one chat separately would scatter it.

## Consequences

- Cards that aren't chats, such as Gmail's mails, still stack by app either way, as iOS Mail does by account.
- It applies wherever App stacks show: Earlier, Priority and the lock-screen Pile.
- The website demo shows the default.
- Usage data gains `set_stack_chats`.
