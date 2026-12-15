# The colour picker picks Hue and Vividness on a wheel

The colour picker (ADR 0033, ADR 0067) set Hue, Vividness and Shade on three bars. Finding a colour meant moving one bar, then another, and only the small swatch at the top showed what they made together.

Hue and Vividness move onto one **colour wheel**: Hue goes around it from red at the top, Vividness goes from grey in the middle to full at the rim, so one drag picks both. Shade keeps its bar and the Hex code field stays. A round swatch beside the code shows the exact colour in use, where it stays in view while the keyboard covers the wheel. The Accent colour and the edge handle's three colours share the wheel, and the Accent colour keeps its readable range: its wheel shows the colours at the Shade picked, all equally bright. On a phone held sideways, where the wheel alone fills the dialog, Shade and the code sit beside it.

The wheel is drawn with two gradients, the hues around it and grey fading outward, made again only when Shade changes, so a drag on it redraws nothing but the thumb's place. For the handle's colours the two gradients are exact. For the Accent colour they're a close match, and the thumb and swatch show the exact colour.

To TalkBack the wheel is one control that says its Hue and Vividness. Adjusting it changes Hue, and *More vivid* and *Less vivid* are among its actions.

## Considered Options

- **Keep the three bars with a round swatch.** Rejected: it shows the colour, but still takes two moves to find one.
- **The wheel and all three bars.** Rejected: two controls for the same values, in a dialog already tall enough to scroll on a small phone.
- **Shade on the wheel too, as a ring or triangle.** Rejected: a third value in one shape makes small targets, and Shade alone decides whether an accent reads.
