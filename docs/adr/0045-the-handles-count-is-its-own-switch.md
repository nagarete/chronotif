# The handle's count is its own switch

Superseded in part by [ADR 0055](0055-the-handle-can-show-what-is-pending.md): Show count is now Count (Off, New or All), and All shows the Pending count; the handle can also take a Pending colour.

Superseded in part by [ADR 0089](0089-the-handles-count-has-a-size.md): the number is no longer the same size in both styles; Count size sets it.

The edge handle's Style was one choice of three: Subtle, Bold, and Subtle with count. Width and the New count were tied together, so a Bold handle could not show the count. A user asked for them apart. Style is now Subtle or Bold, and *Show count* is a switch under it, so any Style can show the count.

Bold with count draws as Bold does, with the number where Subtle with count puts it: inside the thicker ring on the circles and half circles, in place of the dot on the Button. The Bold Tab is solid already, so the number sits straight on it in white or black, whichever reads, with no badge of its own. The number is the same size in both styles. The thin line is too thin for either, so Style and Show count grey out while it is the Shape, with a note saying why.

An install that had Subtle with count keeps the same handle: on its first start, the saved style becomes Subtle with Show count on. Usage data's `set_handle_look` then only reports 0 (Subtle) or 1 (Bold), and `set_handle_count` is new.

The count stays the New count. The same user asked about showing how many notifications are in Earlier too; that is not built. The handle's count says something arrived since the last check and goes to zero by checking, which an Earlier count never does.

## Considered Options

- **One list of four** (Subtle, Bold, Subtle with count, Bold with count): it keeps two choices fused into one, and every later width or badge would double the list.
- **Leave the thin line's rows active**: they would do nothing, as Style already did on it, with no word why.
- **A badge circle on the Bold Tab too**: a filled circle on a filled tab in the same colour doesn't show.
