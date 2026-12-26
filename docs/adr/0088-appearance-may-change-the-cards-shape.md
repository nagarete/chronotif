# Appearance may change the cards' shape

Superseded in part by [ADR 0102](0102-pills-follow-the-corner-radius.md): pills follow Corner radius too.

A tester asked: "Add option to set notification corner radius". ADR 0033 says Appearance changes colour and see-through, never layout. A card's corner radius is neither: it's the card's shape. This ADR lets Appearance change that shape too. Appearance still never changes layout: what shows, where it shows, or in what order.

*Settings → Appearance → Cards* gets a **Corner radius** slider, 0 to 32 dp in steps of 2, at 22 dp by default. That's the radius cards had before the setting, so nothing changes until it's moved.

- **Everywhere cards show.** The Panel, Search and the lock-screen view all use it, so the three still look like the same app, as with card opacity and colours (ADR 0033). It covers cards, calls, the Media player, the slivers under a stack (in the Panel and the lock screen's Pile), Search's field, suggestions and results, the Preview's card and its snooze time picker, the lock screen's large artwork, the band that shows behind a card as it's swiped, and the Glass rim, which follows the card's outline. Pills (Clear, the count), buttons, chips and pictures inside a card keep their own shapes.
- **Smaller shapes keep their share.** A shape that was smaller than the card keeps the same share of the card's radius: compact cards (18 of 22), slivers (14 and 12 of 22), the swipe band (20 of 22), Search's field (14 of 22) and the Media player's artwork thumbnail (14 of 22), which the lock screen's large artwork shrinks into. At 0 they're all square.
- **In dp, so Card size scales it.** The radius is in dp, and Card size (ADR 0065) scales the Panel's dp, so a card at 150% has corners at 150% too. The lock-screen view and Search keep their own size, as they do for Card size.
- **Read once, when a surface is built.** Each card's palette reads the setting when the card is made, never per bind or per frame. Moving the slider drops a kept Panel (ADR 0009), as other Appearance settings do, so the next open is built with the new radius.
- Usage data sends `set_card_corner` (dp).

## Considered Options

- **Panel only, next to Card size in Settings → Panel.** Rejected: Search and the lock-screen view would keep 22 dp corners next to a square Panel, and Appearance is where the cards' look already lives.
- **Appearance, but not the lock-screen view.** Rejected: the lock-screen view takes the card opacity and colours so it looks like the Panel (ADR 0033), and its shape should too. Unlike Card size, the radius doesn't move anything on the lock screen, so its layout settings aren't affected.
- **Four presets (Square, Small, Medium, Large).** Rejected: a slider matches Card size and Card opacity next to it, and it lets someone match their phone's own shade exactly.
- **0 to 28 dp.** Rejected: 32 dp leaves room for very round cards, and a tall card still has straight sides there.

## Consequences

- At 32 dp, a one-line compact card is almost a pill. Text keeps its padding, so nothing is clipped: corners are drawn, not cut into the content.
- Pictures inside a card (a large image, a thumbnail) keep their own corners, so at 0 a card is square around a rounded picture.
