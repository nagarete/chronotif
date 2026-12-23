# Copy code is found in the text

A tester asked for "Copy OTP" on messages, as the system shade offers. A card that shows a one-time code gets **Copy code**, a button that copies it.

- **On the card, without opening it.** Cards in Priority and New show it as they are, one tap away; an Earlier card, whose code has usually run out, once it's opened. Opening an Earlier stack opens its cards, so each of them shows its button then. The Preview has it above the app's buttons.
- **It names what it copies**: "Copy 482913", so a wrong match shows before the tap.
- **The card stays.** Copying isn't opening: nothing is cleared, checked or pressed, and a Priority card stays in Priority. The code can be copied again. The button says "Copied" for a moment, because Android's own confirmation doesn't show over the lock screen.
- **Any app.** Codes come by text, chat, mail and from banks' own apps.
- **On the lock-screen view too, without unlocking.** The code can already be read on that card, and buttons that work in the background run there (ADR 0013). A card whose content is hidden has no button.
- **Always there, with no setting.** It only shows where there's a code.

Chronotif finds the code itself. A number counts only when a word such as "code", "OTP" or "kode" is about it. Six digits or more need the word in the same sentence; four or five also need to be joined to it ("code is 4821", "use 4821 as"), because short numbers are often times, years and amounts. What stands beside the number rules out money, card endings, orders, phone numbers and units, and what stands beside the word rules out promo, payment, zip, error and tracking codes. Talk of an offer or of builds and commits rules out a bare "code", but not "OTP" or "verification code". A promo code in a text that never mentions an offer still gets a button, which names it. In doubt there's no button: a missing one costs a tap, and a wrong one costs trust.

Finding it runs on its own background thread, over at most the first 1,000 characters, and the result is kept in memory for the next time the card is drawn. Nothing is saved or sent. The copy is marked sensitive, so Android 13 and later hide it in the clipboard preview. An app's own "Copy code" button stays beside it on an opened card; telling the two apart would mean reading button titles in every language.

## Android 15 and later

The system hides notifications it marks as sensitive, mostly one-time codes, from listeners it doesn't trust. Chronotif then never gets the code, so there's no button until the user allows it over adb (`docs/guide.md`, *One-time codes*). The button can't get round this.

## Considered Options

- **Android's own suggestion** (`Ranking.getSmartActions`): the phone's notification assistant can attach a copy action, but not every phone has one, and on the Android 16 emulator it attached none to two test codes. Two sources would also mean two buttons or a rule for picking one.
- **Only once the card is opened**: shorter cards, but two taps for something wanted in a hurry.
- **"Copy code"** as the label: the same on every card, but hides which number was found.
- **Clear or mark as read after copying**: loses the code when the paste fails.
- **Chats and texts only**: misses mail and banks' own apps, while the word rule already keeps wrong matches out.
