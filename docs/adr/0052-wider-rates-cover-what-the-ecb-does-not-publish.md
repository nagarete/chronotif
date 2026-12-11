# Wider rates cover what the ECB doesn't publish

Extends ADR 0008 and ADR 0015.

Search's currency answers used only the European Central Bank's daily reference rates, which cover about 30 currencies. A user couldn't convert RUB, which the ECB stopped publishing in 2022, or KZT, which it never has. Frankfurter and other free sources are built on the same ECB file, so they have the same gap.

So the ECB stays the source for every pair it publishes, and **Wider rates** cover the rest: fawazahmed0's currency-api, a public-domain (CC0) daily file with no key and no stated rate limit. The euro file (`currencies/eur.min.json`, a few kilobytes) comes from jsDelivr, with the project's Cloudflare copy (`currency-api.pages.dev`) tried when jsDelivr fails, as its README asks. Wider rates are a fallback, never a choice in Settings.

- **One conversion, one source.** A pair converts with the ECB's rates when the ECB publishes both currencies, and otherwise takes both rates from Wider rates. `1000 rub in usd` is wholly currency-api's, never an ECB dollar joined to a currency-api ruble, so every answer has one source and one date, and its note names them ("currency-api rate, 10 Dec 2026").
- **Downloaded only when needed.** Wider rates download only when a question needs them and the saved copy is older than yesterday (UTC). jsDelivr is asked first; Cloudflare's copy when jsDelivr fails or still serves a file older than that, as a CDN may for up to 12 hours. When both bring back an old file, Search asks again after 6 hours, since currency-api publishes at no stated time. After a failed download it asks again a minute later, and only on a currency question. A question the ECB answers never contacts the second host. The request is the same file for everyone and carries nothing typed. The *Currency rates* switch covers both downloads, with no new switch.
- **What Wider rates read.** Every current ISO 4217 currency in the file, by its code, and the symbols that mean only one currency (₽, ₸, ₴, ₫, ₦). Codes that are also words or units Search reads (CUP, KGS, ALL, TOP, PEN, MAD, SOS, BOB, and MNT, which timers read as Indonesian for minutes) are left out, because currency is read before units and `2 cup` must stay a cup. ADA stays, though *ada* is everyday Indonesian, since nothing else in Search reads it and Cardano is one of the ten. Metals, SDRs and retired currencies are left out.
- **Crypto.** The ten largest cryptocurrencies by market value (BTC, ETH, USDT, BNB, XRP, SOL, USDC, TRX, DOGE, ADA, from CoinMarketCap's January 2026 ranking), by code and common name (`bitcoin`, `ether`, `ethereum`, `tether`, `solana`, `dogecoin`, `cardano`, `tron`). The list is fixed in the app and changed by a later release, not re-ranked from live data. A coin shows six significant digits, with at most eight decimals (a satoshi), so an amount under 0.001 shows fewer. A coin is priced live: see below.
- **Live coin prices.** The user wants a coin's price pulled whenever it's searched, and currency-api publishes once a day, so coins get **Live prices** from Binance's public market-data host (`data-api.binance.vision`, documented as needing no sign-in). One fixed request returns all ten coins priced in euros, so it never says which coin was asked about. It goes once typing has paused for half a second while a coin question is on screen, and not again while the saved prices are under a minute old. Live prices answer for up to an hour; older, or when Binance can't be reached, the coin answers from the day's Wider rates with their date.
- **A coin pair joins two sources.** Live prices exist only in euros, so `1 eth to idr` is Binance's ETH in euros times the ECB's euro in rupiah, and a currency the ECB doesn't publish takes its euro rate from Wider rates. This is the one exception to one conversion, one source: a coin moves by the minute and money by the day, so the day's rate adds almost nothing to the error. The note names both: "Binance price, 22:01 · European Central Bank rate, 10 Dec 2026". A coin to euros or to another coin is Binance's alone: "Binance price, 22:01".
- When a download fails, the card answers from the saved rates and shows their date, as with the ECB.

## Considered Options

- **Let the user pick the source**: everything from one source if they want it, but one more setting few would change, and choosing currency-api for everything sends every currency question to a source that doesn't name where its rates come from.
- **Join rates across sources for a mixed pair**: the ECB's dollar with currency-api's ruble. It gives a number neither source published, and the card couldn't name one source or date.
- **ExchangeRate-API's open endpoint**: free and key-less, but it requires an attribution link, forbids passing its data on, and its free plan can be withdrawn without notice.
- **Coins at currency-api's daily rate only**: one source, but a coin's price from yesterday, which the user ruled out.
- **CoinGecko's key-less API for live prices**: all ten in one call, but its docs give about 5 calls a minute shared by everyone on an address, call it unsuitable for production, and its terms ask for a "Powered by CoinGecko" credit and discourage keeping the data.
- **Coinbase's exchange rates for live prices**: one request, but no TRX, a 25 KB reply, and no documentation or terms found for the endpoint.
- **Every coin in the file**: about 150 tokens, many named with ordinary words (`one`, `gas`, `dot`, `near`, `link`), which would turn `5 dot` into money.
- **Download both files whenever rates are stale**: simpler, but someone converting only ECB currencies would contact a second host for nothing.

## Consequences

- Search's network use names a second host for currency: jsDelivr, or Cloudflare when jsDelivr fails. Either sees the phone's IP address and that the euro file was requested, nothing more. `CONTRIBUTING.md`, the README, About and the website say so.
- currency-api doesn't state its data sources, so the ECB stays first wherever it has the rate.
- With no target named, an amount converts to the phone's local currency even when only Wider rates have it: `100 usd` on a Kazakh network gives tenge.
- The crypto list ages; changing it is a code change, recorded here when made, and Binance must list the new coin against the euro.
- A coin question contacts a third host, Binance, at most about once a minute while one is on screen. Binance sees the phone's IP address and that the ten prices were requested. Binance may refuse some countries; there the day's rate answers.
