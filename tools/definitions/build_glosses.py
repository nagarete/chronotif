#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""
Builds the Japanese and Chinese dictionaries Search downloads for Definitions (ADR 0112).

    python3 -I tools/definitions/build_glosses.py japanese JMdict_e.gz out/
    python3 -I tools/definitions/build_glosses.py chinese cedict_1_0_ts_utf-8_mdbg.txt.gz out/

Each writes out/definitions-<version>.db.gz and prints its sizes and SHA-256, which go into
Dictionary.kt together. The inputs are JMdict (http://ftp.edrdg.org/pub/Nihongo/JMdict_e.gz) and
CC-CEDICT (https://www.mdbg.net/chinese/dictionary?page=cc-cedict), both CC BY-SA 4.0, and so are
the files this writes.

An entry is one word with one reading: how it's written, its other spelling, its reading, the ways
it inflects, and its senses, one a line, as a part-of-speech code, a tab and the English. The form
table leads every spelling and reading to its entries, the likeliest first.
"""
import collections
import gzip
import hashlib
import itertools
import math
import os
import re
import sqlite3
import sys
import unicodedata
import xml.etree.ElementTree as ET

# Not build.py's 1: the app reads this schema only for these two.
SCHEMA = 2


def key(text):
    # Must match app.chronotif.core.Definitions.glossKey.
    text = re.sub(r"\s+", "", unicodedata.normalize("NFKC", text)).lower()
    return "".join(chr(ord(c) - 0x60) if "ァ" <= c <= "ヶ" else c for c in text)


# --- Japanese

# JMdict's parts of speech as Definitions.Pos codes. One that isn't here shows without a heading.
POS = {
    "n": "n", "n-pr": "n", "n-adv": "n", "n-t": "n", "vs": "n",
    "adv": "r", "adv-to": "r", "exp": "e", "prt": "p", "pn": "o", "ctr": "c", "int": "i", "conj": "j",
    "pref": "x", "n-pref": "x", "suf": "s", "n-suf": "s", "num": "m", "aux": "u", "aux-v": "u", "aux-adj": "u", "cop": "u",
}
LABELS = {
    "abbr": "abbreviation", "arch": "archaic", "obs": "obsolete", "dated": "dated", "rare": "rare", "col": "colloquial",
    "sl": "slang", "net-sl": "slang", "m-sl": "slang", "derog": "derogatory", "vulg": "vulgar", "X": "vulgar",
    "hon": "honorific", "hum": "humble", "pol": "polite", "fam": "familiar", "chn": "children's word",
}


def pos_code(tag):
    if tag in POS:
        return POS[tag]
    if tag.startswith("adj"):
        return "a"
    return "v" if tag.startswith("v") else ""


def kind(tag):
    """How a word of this part of speech inflects, as Japanese.Kind names it."""
    if tag.startswith("v5"):
        return "v5"
    return {"v1": "v1", "v1-s": "v1", "vk": "vk", "vs-i": "vs", "vs-s": "vs", "vs": "vsn",
            "adj-i": "adj", "adj-ix": "adj"}.get(tag)


def frequency(tags):
    """How common JMdict's priority tags make a spelling: 1 the most, 90 when it has none."""
    best = 90
    for t in tags:
        if t.startswith("nf"):
            best = min(best, int(t[2:]))
        else:
            best = min(best, {"ichi1": 10, "spec1": 12, "gai1": 15, "news1": 24}.get(t, 50))
    return best


def japanese(src):
    with gzip.open(src, "rt", encoding="utf-8") as f:
        head = "".join(itertools.takewhile(lambda line: not line.startswith("]>"), f))
        date = next(m[1] for m in (re.search(r"JMdict created: (\S+)", line) for line in f) if m)
    codes = {text: code for code, text in re.findall(r'<!ENTITY (\S+) "([^"]*)">', head)}
    entries, forms = [], []

    def tags(el, name):
        return [codes[t.text] for t in el.findall(name)]

    with gzip.open(src, "rb") as f:
        for _, el in ET.iterparse(f, events=("end",)):
            if el.tag != "entry":
                continue
            kanji = [(k.findtext("keb"), tags(k, "ke_inf"), [p.text for p in k.findall("ke_pri")]) for k in el.findall("k_ele")]
            kana = [(r.findtext("reb"), tags(r, "re_inf"), [p.text for p in r.findall("re_pri")],
                     [x.text for x in r.findall("re_restr")], r.find("re_nokanji") is not None) for r in el.findall("r_ele")]
            senses, kinds, pos, first_misc = [], [], [], None
            for s in el.findall("sense"):
                # A sense without its own parts of speech has the ones before it.
                pos = tags(s, "pos") or pos
                misc = tags(s, "misc")
                if first_misc is None:
                    first_misc = misc
                kinds += [k for k in map(kind, pos) if k and k not in kinds]
                text = "; ".join(g.text for g in s.findall("gloss") if g.text)
                if not text:
                    continue
                labels = list(dict.fromkeys(LABELS[m] for m in misc if m in LABELS))
                if labels:
                    text = f"({', '.join(labels)}) {text}"
                notes = [i.text for i in s.findall("s_inf") if i.text]
                if notes:
                    text += f" ({'; '.join(notes)})"
                senses.append((pos_code(pos[0]) if pos else "", text))
            el.clear()
            if not senses:
                continue

            shown_kanji = [k for k in kanji if "sK" not in k[1]]
            shown_kana = [r for r in kana if not {"sk", "ik", "ok", "rk"} & set(r[1])] or kana
            in_kana = not shown_kanji or "uk" in first_misc
            if in_kana:
                word, other, reading = shown_kana[0][0], "、".join(k[0] for k in shown_kanji[:3]) or None, None
            else:
                word, other = shown_kanji[0][0], None
                fits = [r[0] for r in shown_kana if not r[4] and (not r[3] or word in r[3])] or [shown_kana[0][0]]
                reading = "、".join(fits[:3])
            n = len(entries) + 1
            entries.append((n, word, other, reading, " ".join(kinds), senses))
            old = 40 if {"arch", "obs"} & set(first_misc) else 0
            ranks = {}
            for text, info, pri in kanji:
                rank = frequency(pri) + old + (60 if {"sK", "iK", "oK"} & set(info) else 0)
                ranks[key(text)] = min(rank, ranks.get(key(text), 999))
            for text, info, pri, *_ in kana:
                # A word that's usually written in kanji is less likely meant by its kana alone.
                rank = frequency(pri) + old + (0 if in_kana else 20) + (60 if {"sk", "ik", "ok"} & set(info) else 0)
                ranks[key(text)] = min(rank, ranks.get(key(text), 999))
            forms += [(form, rank, n) for form, rank in ranks.items()]
    return f"jmdict-{date}", f"JMdict {date}, EDRDG, CC BY-SA 4.0, https://www.edrdg.org/wiki/index.php/JMdict-EDICT_Dictionary_Project", entries, forms


# --- Chinese

MARKS = {"1": "\u0304", "2": "\u0301", "3": "\u030c", "4": "\u0300"}


def syllable(s):
    """ni3 → nǐ, lu:e4 → lüè, r5 → r."""
    s = s.replace("u:", "ü").replace("U:", "Ü")
    m = re.fullmatch(r"([A-Za-züÜ]+)([1-5])", s)
    if not m:
        return s
    text, tone = m.groups()
    low = text.lower()
    at = next((low.index(v) for v in ("a", "e", "ou") if v in low), None)
    if at is None:
        at = max((i for i, c in enumerate(low) if c in "iouü"), default=None)
    if at is None or tone == "5":
        return text
    return unicodedata.normalize("NFC", text[:at + 1] + MARKS[tone] + text[at + 1:])


def pinyin(text):
    return " ".join(map(syllable, text.split()))


def pinyin_key(text):
    # Must match app.chronotif.core.Chinese.pinyinKey: no tones, no spaces, ü as v.
    return re.sub(r"[^a-z]", "", text.replace("u:", "v").replace("U:", "v").lower())


def gloss(text):
    """個|个[ge4] → 个 gè: one spelling, with its tones as marks."""
    text = re.sub(r"[^\s|,;:()\[\]/]+\|([^\s|,;:()\[\]/]+)", r"\1", text)
    text = re.sub(r"(\S)\[([^\]]+)\]", lambda m: ("(" if m[1] == "(" else m[1] + " ") + pinyin(m[2]), text)
    text = re.sub(r"\[([^\]]+)\]", lambda m: pinyin(m[1]), text)
    return re.sub(r"CL:(.*?)(?=\)|$)", lambda m: "measure word: " + re.sub(r",\s*", ", ", m[1]), text)


def chinese(src):
    rows, date = [], None
    with gzip.open(src, "rt", encoding="utf-8") as f:
        for line in f:
            if line.startswith("#! date="):
                date = line[8:18]
            m = re.match(r"(\S+) (\S+) \[(.*?)\] /(.*)/\s*$", line)
            if m and not line.startswith("#"):
                rows.append(m.groups())
    # How many other words a word is part of: CC-CEDICT has no frequencies, and common ones build others.
    parts = collections.Counter()
    for simplified in {r[1] for r in rows}:
        parts.update({simplified[i:j] for i in range(len(simplified)) for j in range(i + 1, min(i + 4, len(simplified)) + 1)})
    entries, forms = [], []
    for n, (traditional, simplified, reading, text) in enumerate(rows, start=1):
        senses = [g for g in text.split("/") if g]
        # What counts it goes after what it means.
        senses.sort(key=lambda g: g.startswith("CL:"))
        rank = 200 - min(len(senses), 9) - min(int(10 * math.log2(1 + parts[simplified])), 100)
        if reading[:1].isupper():
            rank += 50  # A surname or a name.
        if re.match(r"(\(?(old|archaic|erroneous|Japanese)?\s*variant of|used in|see )", senses[0]):
            rank += 80
        entries.append((n, simplified, traditional if traditional != simplified else None, pinyin(reading), "",
                        [("", gloss(g)) for g in senses]))
        forms += [(form, rank, n) for form in {key(traditional), key(simplified), pinyin_key(reading)} if form]
    return f"cedict-{date}", f"CC-CEDICT {date}, MDBG, CC BY-SA 4.0, https://cc-cedict.org", entries, forms


def write(version, source, entries, forms, out_dir):
    os.makedirs(out_dir, exist_ok=True)
    db_path = os.path.join(out_dir, f"definitions-{version}.db")
    if os.path.exists(db_path):
        os.remove(db_path)
    db = sqlite3.connect(db_path)
    db.executescript(
        """
        PRAGMA page_size = 4096;
        CREATE TABLE meta (name TEXT PRIMARY KEY, value TEXT NOT NULL) WITHOUT ROWID;
        CREATE TABLE entry (id INTEGER PRIMARY KEY, word TEXT NOT NULL, other TEXT, reading TEXT, kinds TEXT NOT NULL, senses TEXT NOT NULL);
        CREATE TABLE form (form TEXT NOT NULL, rank INTEGER NOT NULL, id INTEGER NOT NULL, PRIMARY KEY (form, rank, id)) WITHOUT ROWID;
        """
    )
    db.executemany("INSERT INTO meta VALUES (?, ?)", [("schema", str(SCHEMA)), ("version", version), ("source", source)])
    db.executemany("INSERT INTO entry VALUES (?, ?, ?, ?, ?, ?)",
                   ((*e[:5], "\n".join(f"{p}\t{t}" for p, t in e[5])) for e in entries))
    db.executemany("INSERT INTO form VALUES (?, ?, ?)", sorted(forms))
    db.commit()
    db.execute("VACUUM")
    db.close()

    gz_path = db_path + ".gz"
    with open(db_path, "rb") as fin, gzip.GzipFile(gz_path, "wb", compresslevel=9, mtime=0) as fout:
        fout.write(fin.read())
    with open(gz_path, "rb") as f:
        sha = hashlib.sha256(f.read()).hexdigest()
    print(f"version  {version}")
    print(f"entries  {len(entries)}  forms {len(forms)}")
    print(f"db       {os.path.getsize(db_path)} bytes")
    print(f"gz       {os.path.getsize(gz_path)} bytes  {gz_path}")
    print(f"sha256   {sha}")


if __name__ == "__main__":
    if len(sys.argv) != 4 or sys.argv[1] not in ("japanese", "chinese"):
        sys.exit(__doc__)
    write(*{"japanese": japanese, "chinese": chinese}[sys.argv[1]](sys.argv[2]), sys.argv[3])
