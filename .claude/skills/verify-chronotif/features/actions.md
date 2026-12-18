# Custom actions

Custom actions (ADR 0060, ADR 0061, ADR 0062) are set up under Settings → Actions and run from Search, an edge-handle gesture, a Lock-screen shortcut or Android's Share menu. The emulator reaches a server on the host at `10.0.2.2`, so a web request can be proven against a stand-in server started for the run.

## Sub-features

- `actions-list` shows the library under Settings → Actions, each with its icon and kind, and Add action.
- `actions-editor` edits one action: a tile per kind (Open an app, Open a link, Directions, Network check, Web request, Broadcast) and that kind's fields; Try it runs it before saving.
- `actions-favourites` puts actions marked Show when Search opens in Search's "Actions" row before typing.
- `actions-keyword` offers an action at the top of Search when its keyword is typed first, "With “…”" the rest.
- `actions-answer` shows a check's or a request's reply on a card above Search's field.
- `actions-handle` lists the actions under "Actions" in an edge-handle gesture's picker.
- `actions-shortcut` lists them in a Lock-screen shortcut's picker; holding the corner asks to unlock, then runs it.
- `actions-share` lists "Chronotif action" in the Share menu once an action takes `{text}`, and runs the picked action with what was shared.

## How to get to it (user POV)

- Settings → Actions → Add action, or tap an action to edit it.
- Search: open it any way; type the keyword.
- Settings → Edge handle → Gestures → a gesture → Actions; Settings → Lock screen → Shortcuts → a corner → Actions.
- Any app's Share menu, such as Chrome's Share on a page, or a text field's selection menu → Share.

## Driving it with agent-device

Preconditions:

- Baseline from `README.md`; `DIR=$(emu.sh evidence actions)`.
- A stand-in server on the host: `python3 server.py 8765` (any small HTTP server that answers JSON and checks `Authorization: Bearer demo-token`). The emulator reaches it at `http://10.0.2.2:8765/`.

- **List, empty.** Settings section list → Actions. The page shows "Add action". Save `01-empty`.
- **Network check.** Add action → Network check → Public IP; name it `My IP`; turn on Show when Search opens; Save. The list shows `My IP`, "Network check", and a star. Save `02-list`.
- **Web request.** Add action → Web request → POST, Address `http://10.0.2.2:8765/lights`, Headers `Authorization: Bearer demo-token`, Body `{"text": "{text}"}`, Name `Lights off`, Keyword `lights`, Show when Search opens. The http:// warning shows under the fields. Try it: the card reads `200 OK · {"lights": "off", …}`. Save `03-request`. Save.
- **Link with text.** Add action → Open a link, Address `https://www.youtube.com/results?search_query={text}`, Name `YouTube`, Keyword `yt`. Save.
- **Favourites.** Open Search. "Actions" lists `My IP` and `Lights off` above Suggestions. Save `04-favourites`.
- **Answer.** Tap `My IP`: the card above the field shows `My IP` and an IP. Tap `Lights off`: `200 OK · …`. Save `05-answer`.
- **Keyword.** Type `yt cats`: "Actions" at the top lists `YouTube`, "With “cats”". Save `06-keyword`. Go opens the browser at the search.
- **Handle picker.** Settings → Edge handle → Gestures → Swipe up. The sheet shows "Actions" with the three. Save `07-handle`. Pick `My IP`; swipe up on the handle: a toast `My IP: <ip>`.
- **Shortcut picker.** Settings → Lock screen → Shortcuts → Left. Save `08-shortcut`. Pick `Lights off`; the corner row names it. Lock, wake, hold the left corner: the PIN pad, then the toast. Put Flashlight back.
- **Share.** In Chrome, share a page; the Share menu lists "Chronotif action". Save `09-share-menu`. Pick it; the sheet lists `Lights off` and `YouTube`. Tap `Lights off`: `200 OK`, and the server logs the page's address in the body. Save `10-share-sheet`.
- Put back what changed: delete the actions (each editor → Delete), Swipe up → None, Left corner → Flashlight.

## Gotchas

- `emu.sh install` reinstalls the app; the library lives in its private storage and goes with an uninstall.
- The Share menu reads its targets when it opens: after saving the first action that takes `{text}`, close and reopen the Share menu.
- The AVD has no Google Maps, so Directions opens the place in whatever answers `geo:`, or says no map app is installed.
- The public IP needs the emulator online; the local IP is the emulator's `10.0.2.x`.
