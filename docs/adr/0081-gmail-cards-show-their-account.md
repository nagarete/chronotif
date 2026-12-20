# Gmail cards show their account

A tester who uses several Gmail accounts couldn't tell which account a mail came to. Gmail puts the account's address in the notification's sub text, and Chronotif showed it only on an expanded card, in the row above the title ("Gmail · maya.chen@example.com"). A collapsed card, in the Panel, the lock-screen view or on top of an App stack, had no such row.

- **Always, collapsed too.** A Gmail card shows the row with the account whether it's expanded or not, even when the phone has one account. A card that sometimes has the row and sometimes not, depending on what else is in the list, would look inconsistent for no clear reason.
- **Gmail only.** Apps whose sub text names the account are listed in `Content.ACCOUNT_APPS`, today Gmail alone. Many apps put a count or progress there ("3 new messages", "45%"), which a collapsed card doesn't need. An app is added once someone has checked what it puts there.
- **The sub text alone.** An expanded card falls back to the summary text when there is no sub text. The collapsed row doesn't: a Gmail notification with only a summary, such as "3 new messages", shows no row while collapsed.
- **App stacks stay by app.** An App stack can hold mail from two accounts. Its top card shows the newest mail's account, and opening it shows each card's. Splitting stacks by account would be a new grouping, against the Ordering rule.
- **Hidden content hides it.** Where the lock-screen view hides a card's content, the account goes with it, as the expanded row did.

## Considered Options

- **Only while the list holds mail from more than one account**: cards would grow and shrink as mail from the other account came and went.
- **Any app whose cards carry different sub texts**: shows counts and progress for apps that use the sub text for those.
- **Only the address, without "Gmail ·"**: the icon already says Gmail, but the row would then differ from the expanded card's for no gain.

## Consequences

- Collapsed Gmail cards are one line taller.
