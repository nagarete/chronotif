# Pills follow the Corner radius

ADR 0088 let Corner radius shape the cards and left pills (Clear, the count) fully round at every setting. A tester with nearly square cards asked for Clear and "1 running" to match them: beside square cards the round pills look like they belong to another app. So pills follow Corner radius too.

- **Every pill beside the cards follows**, on the scrim, the wallpaper or a blur:
  - in the Panel, Clear, "N running", an open stack's Show less and ×, and Open setup;
  - on the lock-screen view, "N earlier" and "N more", with the preview in Settings, and Customise in the Lock setups switcher;
  - around a Preview, all its buttons (Copy code, the app's own, Snooze, Clear, Pin and App level, and the choices they open into), the reply box and its Send button.
- **They keep their share of the card's radius**, as slivers and the artwork do (ADR 0088): 15 of 22 for the small pills, 26 of 22 for a Preview's buttons, and the card's own 22 for the reply box, Send and Customise. So at the default 22 dp every one looks exactly as before, and at 0 they're all square. At 8 dp, Clear has corners of about 5 dp.
- **Above 22 dp they only get rounder until they're fully round**, which at the usual font size they already are at 22. With a large system font Clear and the other small pills are taller than 30 dp, so at 22 dp they have never been fully round; they still look as they did there, and get a little rounder up to 32.
- **What sits inside something else keeps its own corners**: buttons, chips, counts and pictures inside a card, the image viewer's buttons, and the buttons in What's new and the other sheets. So do the round Lock-screen shortcuts, the switcher's pages, the edge handle and Settings' own pages.
- **Colour stays as it is.** Pills following the Accent colour was considered and left out: they'd stand out more than the cards.

## Considered Options

- **Only Clear and "N running"**, the two the tester named. Rejected: Show less and its × sit beside the same cards and would stay round.
- **Not on the lock-screen view.** Rejected: its cards follow Corner radius, so its pill should.
- **The card's own radius**, up to fully round. Rejected: pills would be fully round from 15 dp, and look rounder than the cards between 15 and 22.
- **Fully round at 22 dp at any font size.** Rejected: it would change how pills look today for people with a large font who never touched the setting.
- **Round, and square only at 0.** Rejected: someone at 4 dp would still see round pills.
