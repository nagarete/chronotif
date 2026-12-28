# A hold on the edge handle runs sooner

Superseding in part [ADR 0106](0106-a-hold-on-the-edge-handle-runs-without-letting-go.md), where Hold's action ran half a second after the buzz.

A tester found that half second long. With the 0.4 seconds before the buzz, the action came 0.9 seconds after the touch. It now runs **0.3 seconds after the buzz**, about 0.7 seconds after the touch.

The wait is there so a drag can start. Someone who set Android's touch and hold delay above half a second still gets that whole delay again. Half a second or less counts as a phone's own default, so it gets the 0.3 seconds.

## Considered Options

- **A slider for the time**: asked for, but it's one more thing to understand. Letting go after the buzz already runs the action at once, for anyone who wants it quicker.
- **Run at the buzz**: turned down in ADR 0106, as the handle could no longer be moved by holding and dragging it.

## Consequences

- There's less time to start dragging. Resting on the handle for more than 0.3 seconds after the buzz runs the action, which with Sleep turns the screen off. With Hold set to None, as on a new install (ADR 0107), there's still no limit.
