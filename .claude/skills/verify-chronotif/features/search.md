# Search

Search is a field over whatever is on screen. It answers sums and conversions in place, lists matching apps, and offers rows that hand the query to the web, Maps or YouTube.

## Sub-features

- `search-open` opens Search with the keyboard up and the field focused.
- `search-answer` shows a sum's result as `= N` with "Tap to copy".
- `search-copy` copies the answer on tap.
- `search-web` offers "Search the web for “query”" and app hand-off rows.
- `search-apps` lists matching apps under "Apps" for an app name.
- `search-currency` converts money: ECB pairs say "European Central Bank rate, <date>"; a currency the ECB doesn't publish says "currency-api rate, <date>"; a coin says "Binance price, <time>", with the fiat side's rate after it (ADR 0052).
- `search-define` shows what an English, Japanese or Chinese word means, one card a language (ADR 0026, ADR 0112).
- `search-close` closes on Back and returns to the screen underneath.

## How to get to it (user POV)

- Tap the edge handle (the new-install default).
- Swipe inward on the edge handle.
- The "Chronotif Search" Quick Settings tile, widgets, and launcher shortcut.
- Pull down at the top of the Panel or the lock-screen view.

## Driving it with agent-device

Preconditions:

- Baseline from `README.md`; `DIR=$(emu.sh evidence search)`.
- The edge handle is on screen: `adb -s <serial> shell dumpsys window windows | grep -A25 'Chronotif handle}' | grep frame=` prints a frame on the right edge, by default `[1006,495][1080,642]`.

- **Open.** Run `$AD home`, then `$AD press 1050 568`. The snapshot is one node, `[text-field] "Search" [focused] [editable]`. Save `01-open`.
- **Answer.** Run `$AD fill @eN "12*3" --settle` on that field. The snapshot shows `"12*3, = 36, Tap to copy"` and `"Search the web for “12*3”"`. Save `02-answer`.
- **Copy.** Press the answer row. `$AD clipboard read` returns `36`; on API 33+ Android shows its own clipboard preview instead of Chronotif's "Copied" toast.
- **Currency.** Needs the emulator online. Replace the text with `10 eur to usd`: the card reads `10.00 EUR =`, the dollars, and "European Central Bank rate, <date> · Tap to copy". Then `1000 rub in usd` and `5000 kzt to idr`: the note reads "currency-api rate, <date>". Then `0.01 btc` and `1 eth to idr`: "Binance price, <time> · European Central Bank rate, <date>". The first question of each source may show "Getting … rates…" for a second. Save a shot per query.
- **Apps.** Replace the text with `Clock`. An "Apps" group lists Clock.
- **Define.** Needs the emulator online. In Settings → Search → Finds turn on Japanese definitions and Chinese definitions; each row ends on "On this phone". In Search, `大学` shows a card headed Japanese and one headed Chinese; `はし` shows 橋, 端 and 箸 on one card; `食べました` says "食べました is a form of 食べる"; `define nihao` shows 你好 with `nǐ hǎo`. Save a shot per query. `$AD fill` types these; `adb shell input text` can't.
- **Close.** Run `$AD back --settle` until the launcher shows (the first Back can only hide the keyboard).

## Gotchas

- The handle's position follows its saved settings; read the frame from `dumpsys window` rather than trusting the default.
- The Suggestions bar for an empty query lists recently notifying apps, so it depends on what the run posted.
- Contacts, Calendar and Files rows appear only with those permissions granted and the rows on in Settings → Search.
