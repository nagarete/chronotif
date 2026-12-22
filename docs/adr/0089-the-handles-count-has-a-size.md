# The handle's count has a size

Supersedes in part [ADR 0045](0045-the-handles-count-is-its-own-switch.md), which said the number is the same size in both styles.

A tester asked to change the size of the number on the edge handle. It was fixed at 11 dp, which is small on a high-resolution phone and hard to read at a glance, and a Bold or large Shape has room for more.

*Settings → Edge handle → Look → Count size* is a slider under Count, from 80% to 160% in steps of 10. 100% is the 11 dp the number always had, so nothing changes until it is moved. It greys out while Count is Off, and on the thin line, which still takes neither Count nor Count size (ADR 0045).

- **The handle keeps its size.** Every Shape and Style stays as big as it was. The number grows inside the ring, the dot's place on the Button, or the tab.
- **The number is held to what fits.** A cap per Shape and Style keeps the widest number the handle draws, "99", inside it. Measured on the emulator with a two-digit number and about 1.5 dp clear, the circle, large half circle and Subtle Button fit 160% (17.6 dp). The small half circle is 28 dp wide and stops at 14.5 dp, the Bold Button's ring at 15.5 dp, the Subtle Tab's 18 dp badge at 11.5 dp, and the Bold Tab, 20 dp wide, at 14 dp. A unit test works the room out from each Shape's size, so a change to a size or stroke that lets the number spill fails it. Digits are the same width, so "99" measures as "49" did. The slider still moves through its whole range there, and the number stays at the cap.
- **The size is set when the setting changes**, not on every frame.
- **The shape previews in Settings show a made-up number** while Count is on, so the size can be seen. Usage data's `set_handle_count_size` reports the percent.

## Considered Options

- **Three fixed sizes (Small, Medium, Large)**: fewer choices, but a tester who wants a bit more than today's size gets a jump, and the other sliders on this page are continuous.
- **A handle that grows to fit the number**: the handle's size is what people have placed and learnt; a bigger number would make the handle cover more of the app beneath it.
- **A badge beside the thin line**: gives the thin line a count, but a number hanging off the line is a second shape to design, place and keep clear of the screen edge, for a Shape chosen because it is small.
