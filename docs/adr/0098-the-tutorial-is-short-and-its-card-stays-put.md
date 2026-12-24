# The Tutorial is short, and its card stays put

ADR 0097 made the Settings pages short and quiet. The Tutorial still had the older look: five parts took more than a screen, each with a filled Start button, and a step's screen repeated the Settings page's title and introduction. Continue was the loudest thing on a step nobody had tried yet, while the step's own button, such as *Add the Search widget*, was plain text. The card sat at the top of the tutorial screen, partly under the edge handle, and at the bottom of the Panel, so it jumped as the Panel opened.

- **A part takes one line** in *Settings → Tutorial*: its name, what's in it or how far it got, and its button at the end.
- **The accent is for the next thing to do.** In the list that's the part left partway, or the first not finished. On a step it's the step's own button when there's just one, and Continue once the step was tried. Continue always works, tried or not.
- **The card stays at the bottom** of the tutorial screen, the Panel and the lock-screen stand-in.
- **The step's place says when it was tried.** *3 of 9* turns green with a check, in place of a *That's it* line, so the card keeps its height.
- **One bar** on the tutorial screen: Back and the part's name.

The parts, their steps and what counts as tried are the same.

## Considered Options

- **Filling the tutorial screen with a list of the part's steps.** Rejected: the empty space is where the edge handle and the Panel are tried, and the list would compete with the step.
- **Hiding Continue until the step was tried.** Rejected: a step can always be passed over, such as one that needs a widget the home screen can't add.

## Consequences

- The last Search step no longer lists its checklist's steps; its button opens the checklist, which shows them.
