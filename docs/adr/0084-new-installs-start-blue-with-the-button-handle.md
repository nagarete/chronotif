# New installs start with the Blue accent and the Button handle

A new install's Accent colour is Blue and its edge handle's Shape is the Button. Before, they were From your wallpaper and the small half circle.

The maintainer uses Blue and the Button and asked for them as the defaults. Blue looks the same on every phone, where the wallpaper's accent can come out brown or grey and reads as a bug in screenshots and first impressions. The Button sits whole inside the edge, so it reads as something to press, where a half circle at the edge can pass for part of the system.

An install from before 0.4.2 keeps what it had: its first start after the update writes From your wallpaper and the small half circle into each of the two it never set, as ADR 0015 and ADR 0024 did, so nobody's look changes on an update.

## Considered Options

- **Blue and the Button for everyone who never picked**: one default to describe, but an update would recolour the Panel and Settings and reshape the handle with no word of it.
- **Keep the old defaults**: nothing changes, but new users start from a look the maintainer doesn't use.

## Consequences

- ADR 0037 left Blue as the default out of scope; this settles it.
- The release notes say existing installs keep their look.
