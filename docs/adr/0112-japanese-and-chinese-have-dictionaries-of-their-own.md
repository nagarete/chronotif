# Japanese and Chinese have dictionaries of their own

Supersedes in part [ADR 0026](0026-search-gives-definitions-from-a-downloaded-dictionary.md), which kept Definitions to English.

Someone who reads Japanese or Chinese looks up words in them more than in English, and Search answered those with nothing. Definitions now also give the English meaning of a Japanese or Chinese word, the way ADR 0026 does it: a file downloaded on request, looked up on the phone, with nothing typed sent.

- **Each language is its own switch and download**, under *Settings → Search → Finds*, all off until turned on. The switch from before is *English definitions*, and who had it on keeps it. Nobody downloads a language they don't want.
- **Japanese is JMdict in full**: about 220,000 entries, 14 MB to download and 31 MB on the phone. **Chinese is CC-CEDICT**: about 126,000 entries, 8 MB and 17 MB. Both are CC BY-SA 4.0, credited under their switches, in the README and on the website, and the files built from them carry the same licence.
- **Kana makes a word Japanese. Han characters alone are both**, so 大学 shows a card for each language that's on, in the order of the phone's own languages, Japanese first when it has neither. Guessing one would hide the right answer about half the time.
- **One character is enough** for a Definition without `define` (猫), and kana needs two. English's three letters would hide most words.
- **Romaji and pinyin need `define`**, and come after English. Typed bare, `men` would bring up 们 and 麺 while someone looks for an app.
- **A form leads to its word**: 食べました to 食べる, simplified and traditional to each other. The app takes the endings off itself, and the dictionary says how a word inflects, so a noun never passes for a verb.
- **Words that sound alike share a card**, the likeliest first: はし is a bridge, an edge and chopsticks. JMdict marks common words. CC-CEDICT doesn't, so a word there counts as common when many others are built from it.

## Considered Options

- **Only JMdict's common words**: 23,000 entries in 1.5 MB. But a word someone has to look up is often not a common one.
- **One download with every language**: one switch, but 28 MB for people who want one of them.
- **Handing the text to a translation app or an online service**: it translates sentences too, but it isn't in Search, and a service sees what's typed.
- **Going by the phone's language alone for Han characters**: one card, but most people reading a second language keep their phone in the first.
- **English to Japanese or Chinese**: a different question, with many answers for one word. Nobody asked for it.

## Consequences

- A sentence isn't looked up: Search doesn't split text into words.
- JMdict and CC-CEDICT change daily. A newer copy comes with an app update, as WordNet's does.
- Search opens up to two dictionaries for one word, on its own lane.
