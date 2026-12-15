# The colour picker takes a hex code and colours the handle

Superseded in part by [ADR 0071](0071-the-colour-picker-picks-hue-and-vividness-on-a-wheel.md): Hue and Vividness are picked on a colour wheel, not on two sliders.

A user asked for a colour picker with a hex code for the edge handle's colour. Each of the handle's three colours (Usual, *When something is new* and *When something is pending*) only offered fixed swatches, and the colour picker that makes the Accent colour (ADR 0033) had sliders only, so a colour from a wallpaper, a brand or another app couldn't be matched.

The colour picker gets a **Hex code** field under its sliders. It takes six hex digits, with or without "#", and ignores any other character. A full code moves the sliders to it. Moving a slider writes its code back into the field, and a field left half-typed shows the colour in use again.

Each of the handle's three colour rows ends with **Your own colour**, as the Accent row does. It opens the colour picker, and the colour is in use once *Use colour* is tapped. Each row keeps its own made colour while another swatch is picked, so going back to it doesn't start over. For the handle the picker covers every colour: Shade is HSL lightness from black to white, and a typed code is kept exactly. The handle sits over apps of every colour, and White and Black were already among its swatches.

The Accent colour keeps ADR 0033's limit, since text and counts sit on it and it has to read on light and dark cards. A typed code inside that range is kept exactly, not rounded to the sliders' steps. A code outside it moves to the nearest Shade of its own hue and vividness that reads, and the picker says *Shown as #…*. The field shows that code once typing is done, so what's shown is what's used.

Settings store a typed accent as its RGB beside the sliders' values (`appearance_accent_rgb`), dropped when a slider moves. The handle's colours are stored as RGB (`handle_colour_rgb`, `handle_new_rgb`, `handle_pending_rgb`), with `COLOUR_CUSTOM` and `NEW_CUSTOM` marking which row uses one. Usage data's `set_handle_colour` gains 3 and `set_handle_new_colour` and `set_handle_pending_colour` gain 7 for a made colour, never which colour.

## Considered Options

- **Let the Accent colour take any code.** Rejected: near-white or near-black accents make counts, Send and links vanish on one of the card colours, the reason ADR 0033 gave the picker its range.
- **Refuse an accent code outside the range.** Rejected: an error asks the user to guess a code that would pass. Moving to the nearest readable shade keeps the hue they asked for and says what changed.
- **A hex field on the handle only.** Rejected: the same picker makes both, and matching an accent to a wallpaper or brand colour is the same wish.
- **A custom colour for the Usual colour only.** Rejected: the New and Pending colours are what signal something, so they are the ones people most want to match to their own setup.
