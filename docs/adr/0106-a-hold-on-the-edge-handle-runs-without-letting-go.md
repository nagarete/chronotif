# A hold on the edge handle runs without letting go

Superseded in part by [ADR 0111](0111-a-hold-on-the-edge-handle-runs-sooner.md): the wait after the buzz is 0.3 seconds, not half a second.

Superseding in part [ADR 0022](0022-each-edge-handle-gesture-does-what-the-user-picks.md), where Hold's action ran only once the finger lifted.

After the buzz the handle waits to see whether the finger drags it, which moves it, or lifts, which runs Hold's action. Someone who keeps holding sees nothing happen. A tester asked for a time limit, after which the action runs even while the handle is still held.

- **Half a second after the buzz**, a hold that hasn't moved runs its action. The buzz itself comes at Android's touch and hold delay, 0.4 seconds unless the user changed it. Someone who set a longer delay gets that delay again as the time to start dragging.
- **Letting go after the buzz still runs it at once**, so nobody waits longer than before.
- **A drag begun in time moves the handle**, however long it then takes.
- **It clicks when it runs**, because the buzz came earlier and an action such as Copy may show nothing. The rest of that touch does nothing.
- **Hold set to None has no limit**: there's nothing to run, so the handle can be dragged at any time.

## Considered Options

- **Run at the buzz**: the quickest, but the handle could no longer be moved by holding and dragging it.
- **Move the handle only from Settings**, and run at the buzz: it takes away the way to move it that the Tutorial teaches.
- **A setting for the time**: one more thing to understand, for a wait Android already lets people lengthen.

## Consequences

- Resting on the handle for more than half a second before dragging runs the action instead, which with Sleep turns the screen off.
