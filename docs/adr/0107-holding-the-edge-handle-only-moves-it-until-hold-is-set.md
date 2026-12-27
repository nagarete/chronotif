# Holding the edge handle only moves it until Hold is set

Superseding in part [ADR 0024](0024-the-edge-handle-taps-for-search-and-holds-to-sleep.md), which gave Hold Sleep on a new install.

On a new install Hold is None, so holding the edge handle is only the start of moving it. Hold stays in *Gestures* for anyone who wants an action on it.

[ADR 0106](0106-a-hold-on-the-edge-handle-runs-without-letting-go.md) made Hold's action run while the finger is still down. With Sleep there by default, someone moving the handle for the first time who paused before dragging would have their screen go black. With None the handle waits for the drag however long it's held, and the time limit is there only for people who picked an action.

An install from before 0.4.2 that never set Hold keeps Sleep, written into the setting on its first start after the update, as ADR 0024 and ADR 0084 did, so nobody's handle changes under their finger. One from before 0.3.3 keeps Search there.

## Considered Options

- **None for everyone who never picked**: one default to describe, but people who sleep their phone from the handle would lose it on an update.
- **Keep Sleep and lengthen the wait**: Hold's action would feel slow again, which ADR 0106 set out to fix.

## Consequences

- Sleep isn't on any gesture of a new install. It's found in *Gestures*.
