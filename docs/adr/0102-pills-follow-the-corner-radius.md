# Pills follow the Corner radius

ADR 0088 let Corner radius shape the cards and left pills (Clear, the count) fully round at every setting. A tester with nearly square cards asked for Clear and "1 running" to match them: beside square cards the round pills look like they belong to another app. So pills follow Corner radius too.

- **Every pill on the scrim or wallpaper follows**: Clear, "N running", an open stack's Show less and ×, Open setup, and the lock-screen view's "N earlier" and "N more" with its preview in Settings. They're drawn as one shape and stay that way.
- **They keep their share of the card's radius**, 15 of 22, as slivers and the artwork do (ADR 0088). 15 dp is half a pill's height, so at the default 22 dp they look exactly as before. At 8 dp they have corners of about 5 dp, and at 0 they're square. Above 22 dp nothing changes, because a pill can't get rounder.
- **Buttons, chips and pictures inside a card keep their own corners**, as before. The playback buttons and a card's action chips sit inside the card's shape, not beside it.
- **Colour stays as it is.** Pills following the Accent colour was considered and left out: they'd stand out more than the cards.

## Considered Options

- **Only Clear and "N running"**, the two the tester named. Rejected: Show less and its × sit beside the same cards and would stay round.
- **Not on the lock-screen view.** Rejected: its cards follow Corner radius, so its pill should.
- **The card's own radius**, up to fully round. Rejected: pills would be fully round from 15 dp, and look rounder than the cards between 15 and 22.
- **Round, and square only at 0.** Rejected: someone at 4 dp would still see round pills.
