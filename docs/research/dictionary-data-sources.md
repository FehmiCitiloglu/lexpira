# Dictionary Data Sources for Lexpira — Sourcing Decision

**Scope:** legally reusable lexical data for an offline English→English and English→Turkish dictionary inside Lexpira (Kotlin, SQLite, Android). Tureng is excluded by policy (no scraping, no content reuse).
**Research date:** 2026-10-28. All claims below were verified against live sites/repos/dumps on that date via fetches and HEAD/download measurements; anything not directly observed is marked **UNVERIFIED**.
**Not legal advice** — this is an engineering licensing analysis based on license texts actually read; have counsel review before commercial launch.

---

## 1. Open English WordNet (OEWN) + Princeton WordNet

**Sources:**
- Website: https://en-word.net/
- Repo: https://github.com/globalwordnet/english-wordnet (note: `github.com/en-word/en-wordnet` returned empty content when fetched — the canonical repo is `globalwordnet/english-wordnet`, linked from en-word.net)
- Princeton: https://wordnet.princeton.edu/download/current-version , https://wordnet.princeton.edu/license-and-commercial-use , license text mirror https://opensource.org/license/wordnet

### 1.1 License (exact text as read)

**Open English WordNet — `LICENSE.md`** (https://raw.githubusercontent.com/globalwordnet/english-wordnet/main/LICENSE.md):

> "This resource is derived from Princeton WordNet under the WordNet License and further developed under the Creative Commons Attribution 4.0 International License. You may share and adapt this resource providing attribution is given to both Princeton WordNet and the Open English Wordnet team."
>
> "WordNet License Attribution — This work is based on or incorporates elements of the Princeton University WordNet database. The original Princeton WordNet license terms apply to the underlying data and can be found in the file: /WNDB_License.txt (located in the root directory of this distribution)."
>
> "Open English WordNet License — Copyright (c) 2019-present, The Open English WordNet Team. This work is licensed under a Creative Commons Attribution 4.0 International License. To view a copy of this license, visit http://creativecommons.org/licenses/by/4.0/"

README confirms: "Open English Wordnet is released under CC-BY 4.0" (https://github.com/globalwordnet/english-wordnet#license).

**Princeton WordNet 3.0 license** (quoted from the OSI-approved copy, https://opensource.org/license/wordnet, which matches `wnlicens(7WN)` at https://wordnet.princeton.edu/documentation/wnlicens7wn):

> "WordNet Release 3.0 — This software and database is being provided to you, the LICENSEE, by Princeton University under the following license. By obtaining, using and/or copying this software and database, you agree that you have read, understood, and will comply with these terms and conditions.: Permission to use, copy, modify and distribute this software and database and its documentation for any purpose and without fee or royalty is hereby granted, provided that you agree to comply with the following copyright notice and statements, including the disclaimer, and that the same appear on ALL copies of the software, database and documentation, including modifications that you make for internal use or for distribution. WordNet 3.0 Copyright 2006 by Princeton University. All rights reserved."
>
> "THIS SOFTWARE AND DATABASE IS PROVIDED "AS IS" AND PRINCETON UNIVERSITY MAKES NO REPRESENTATIONS OR WARRANTIES… BY WAY OF EXAMPLE, BUT NOT LIMITATION, PRINCETON UNIVERSITY MAKES NO REPRESENTATIONS OR WARRANTIES OF MERCHANTABILITY OR FITNESS FOR ANY PARTICULAR PURPOSE…"
>
> "The name of Princeton University or Princeton may not be used in advertising or publicity pertaining to distribution of the software and/or database. Title to copyright in this software, database and any associated documentation shall at all times remain with Princeton University and LICENSEE agrees to preserve same."

Princeton's commercial-use page states: "WordNet® is unencumbered, and may be used in commercial applications in accordance with the following license agreement." (https://wordnet.princeton.edu/license-and-commercial-use). WordNet 3.1 is distributed as database files only ("You can download the WordNet 3.1 database files… replace the files in the database directory of your 3.0 local installation", https://wordnet.princeton.edu/download/current-version); whether 3.1 carries any separate terms is **UNVERIFIED** — the shipped files carry the same WordNet License per the project's own wording ("This license is available as the file LICENSE in any downloaded version of WordNet").

**Citation/attribution expectation:** Princeton requires "proper reference is made to the project using an appropriate citation" when producing a "software application, tool, or interface based on WordNet" (https://wordnet.princeton.edu/citing-wordnet): George A. Miller (1995), *WordNet: A Lexical Database for English*, Communications of the ACM 38(11): 39–41. Canonical citation for OEWN: McCrae, Rademaker, Bond, Rudnicka, Fellbaum (2019), *English WordNet 2019*, GWC 2019 (https://aclanthology.org/2019.gwc-1.31/).

### 1.2 Downloads, formats, sizes (measured)

Current release is the **2025 Edition** (released 2025-12-31) per README (https://github.com/globalwordnet/english-wordnet#releases):

| File | URL | Size (bytes) |
|---|---|---|
| JSON zip | https://en-word.net/static/english-wordnet-2025-json.zip | 9,986,555 (72,404,635 unpacked, 73 files) |
| LMF XML | https://en-word.net/static/english-wordnet-2025.xml.gz | 11,363,503 |
| WNDB ("database dump") | https://en-word.net/static/english-wordnet-2025.zip | 9,616,299 |
| RDF | https://en-word.net/static/english-wordnet-2025.ttl.gz | 17,760,615 |
| "Plus" JSON (incl. validated proper nouns) | https://en-word.net/static/english-wordnet-2025-plus-json.zip | 11,298,794 |

Also: Python `wn` library (`pip install wn`, `wn.download("oewn:2025+")`), a JSON API (https://en-word.net/api/docs), and a StarDict export script (`scripts/stardict.py`). No official SQLite build from the OEWN team itself.

Princeton: **WordNet-3.0.tar.bz2** (https://wordnetcode.princeton.edu/3.0/WordNet-3.0.tar.bz2) = 9,060,524 B; **wn3.1.dict.tar.gz** (https://wordnetcode.princeton.edu/wn3.1.dict.tar.gz) = 16,358,468 B compressed / 55,128,576 B uncompressed (dict files only, last modified 2012-02-27).

Counts (from README tables): 2025+ edition = 161,875 words, 120,564 synsets, 419,226 relations; 2025 core = 135,969 words, 107,519 synsets, 355,064 relations. Princeton 3.1 = 159,015 words, 117,791 synsets.

### 1.3 Structure (observed in the 2025 JSON zip)

Two kinds of files:

1. **Synset files** `noun.animal.json`, `adj.all.json`, `verb.change.json`, … — map synset id → object. Observed fields (real example from `adj.all.json`):

```json
"00001740-a": {
  "attribute": ["05207437-n", "05624029-n"],
  "definition": ["(usually followed by 'to') having the necessary means or skill or know-how or authority to do something"],
  "example": ["able to swim", "she was able to program her computer", "we were at last able to buy a car", "able to get a grant for the project"],
  "ili": "i1",
  "members": ["able"],
  "partOfSpeech": "a"
}
```

Observed synset-level keys across files: `definition`, `example`, `members`, `partOfSpeech`, `ili`, `hypernym`, `similar`, `attribute`, `domain_topic`, `domain_region`, `mero_part`, `mero_member`, `mero_substance`, `exemplifies`, `entails`, `causes`, `also`, `source`, `wikidata`. Counts in `noun.animal.json`: `hypernym` on 4,654/4,654 synsets, `example` on only 42 (examples are sparse per synset; 34,095 `example` fields exist in total across the corpus).

2. **Entry files** `entries-a.json`, … — map lemma → per-POS senses. Real excerpt for `"book"`:

```json
"n": { "sense": [
  {"derivation": ["booklet%1:10:00::"], "id": "book%1:10:00::", "synset": "06422547-n"},
  {"derivation": ["booklet%1:10:00::"], "id": "book%1:06:00::", "synset": "02873453-n"},
  {"id": "book%1:10:02::", "synset": "06649049-n"}, ... ] }
```

Sense-object keys observed across all entry files: `id` (WordNet sense key, e.g. `book%1:10:00::`), `synset`, `derivation` (49,552 senses), `antonym` (**7,774 senses**), `subcat` (25,096), `sent` (3,408 sense-level example sentences), `pertainym`, `exemplifies`, `event`, `agent`, `result`, `state`, `also`, `similar`, `participle`, `adjposition`, `body_part`, `undergoer`, `destination`, `location`, `instrument`, `by_means_of`, `uses`, `material`, `vehicle`, `property`.

- **Synonyms:** every synset's `members` list = the synonym set (strong, curated, sense-level).
- **Antonyms:** sense-level `antonym` (7,774 senses) + `similar` relations (14,707 synsets, for near-synonym adjectives).
- **Examples:** 34,095 synset-level `example` strings + 3,408 sense-level `sent` strings. Quality is high but coverage is a minority of senses.
- **Pronunciation/IPA:** **none** in WordNet/OEWN (no phonetics in any format).
- **Versioning:** annual editions (2019…2025, plus a 2025 "Plus" with validated proper nouns from the Open English Namenet). Very active maintenance (2,169 commits; latest commit 2026-10-20).

### 1.4 Offline bundle feasibility

Realistic and comfortable for mobile: the JSON zip is 10 MB compressed / 72 MB raw; converted to a normalized SQLite with indexes, expect roughly **25–45 MB** on disk (estimate; an existing third-party SQLite build ships as a 58 MB zip — see §4.3). Well within a default-bundle budget.

### 1.5 Does bundling WordNet data require the app to be open source?

**No.** Based on the license text read above: the WordNet License is a permissive, BSD-style license ("Permission to use, copy, modify and distribute … for any purpose and without fee or royalty is hereby granted") whose only real obligations are (a) reproduce the copyright notice + statements + disclaimer "on ALL copies", (b) don't use Princeton's name in advertising/publicity, (c) title to copyright stays with Princeton. OEWN adds **CC BY 4.0** — attribution only, **no share-alike, no source-disclosure**. Neither license has any copyleft. Bundling WordNet/OEWN data in a closed-source commercial app is fine as long as the notices/attribution are shipped (e.g. in an About/Licenses screen).

---

## 2. Wiktionary & Kaikki.org

**Sources:**
- https://kaikki.org/dictionary/ (index), https://kaikki.org/dictionary/rawdata.html (raw dumps), https://kaikki.org/dictionary/English/index.html
- https://en.wiktionary.org/wiki/Wiktionary:Copyrights (raw wikitext fetched)
- Extraction engine: https://github.com/tatuylonen/wiktextract

### 2.1 License (exact text as read)

Wiktionary:Copyrights (raw):

> "The original texts of Wiktionary entries are dual-licensed to the public under both the **Creative Commons Attribution-ShareAlike 4.0 International License** (CC-BY-SA) and the **GNU Free Documentation License** (GFDL). … Permission is granted to copy, distribute and/or modify the text of all Wiktionary entries under the terms of the Creative Commons Attribution-ShareAlike 4.0 International License, and the GNU Free Documentation License, Version 1.1 or any later version … *with no Invariant Sections, with no Front-Cover Texts, and with no Back-Cover Texts*."
>
> "CC-BY-SA entails the following requirements: * your materials have to be licensed under the same, similar, or compatible license, * you must attribute the work in the manner specified by the author or licensor (but not in any way that suggests that they endorse you or your use of the work);"
>
> "the GFDL entails these requirements: * your materials in turn have to be licensed under GFDL, * you must acknowledge the authorship of the article (section 4B), and * you must provide access to the "transparent copy" of the material (section 4J). … These last two obligations can be fulfilled by providing a conspicuous link back to the home of the article here at wiktionary.org."

So: **CC BY-SA 4.0** (or GFDL 1.1+, no invariant sections) — choose CC BY-SA 4.0 for compliance simplicity. Wiktionary's own page warns: material under "fair use" or "used with permission" inside an entry is **not** covered by CC BY-SA and must be handled under its own terms (relevant for quotations; see risk column).

Kaikki.org (https://kaikki.org/dictionary/): "This data is extracted from Wiktionary and is updated regularly. … This data is made available under the same licenses as Wiktionary - both CC-BY-SA and GFDL." Academic-use citation requested: Tatu Ylonen, *Wiktextract: Wiktionary as Machine-Readable Structured Data*, LREC 2022 (http://www.lrec-conf.org/proceedings/lrec2022/pdf/2022.lrec-1.140.pdf).

### 2.2 What data actually exists

Raw dumps page (https://kaikki.org/dictionary/rawdata.html, fetched 2026-10-28):

- **English edition (en.wiktionary):** `raw-wiktextract-data.jsonl` = **24.8 GB**; `.gz` = **2.9 GB**. "updated regularly (usually at least once a week)".
- **Post-processed English JSONL** (used for the website): `kaikki.org-dictionary-English.jsonl` = **3.2 GB** — marked **DEPRECATED** ("will be removed in the near future"; https://github.com/tatuylonen/wiktextract/issues/1178), so build from the raw dump instead.
- **Turkish edition (tr.wiktionary):** `downloads/tr/tr-extract.jsonl` = **707.7 MB** (`.gz` 43.8 MB) — Turkish-headword entries (Turkish monolingual definitions, translations). Small and uneven quality (tr.wiktionary is a small edition).
- Audio: "wiktionary-audios.tar" with ~942,000 files ("about 99.5% of the audio files… File names are the last URL component (see `ogg_url` and `mp3_url` fields)").

English coverage: the index reports 1,396,111 distinct word forms, 970,758 noun senses, 263,983 verb senses, 220,282 adjective senses (https://kaikki.org/dictionary/English/index.html). Extraction freshness observed: "extracted on 2026-10-25 from the enwiktionary dump dated 2026-10-01".

**Turkish (EN→TR) data:** lives inside the English entries as `translations` arrays, **attached to individual senses** — i.e. genuine sense-level EN→TR data. Measured sample (first 60 MB of the post-processed JSONL, entry "book", pos=noun):

```
sense 0 "A collection of sheets of paper bound together to hinge at one edge…" | TR: kitap, betik
sense 1 "A long work fit for publication…"                                    | TR: (none)
sense 2 "A major division of a long work."                                    | TR: cilt
sense 3 "A record of betting…"                                                | TR: (none)
```

Translation objects carry `word`, `lang`, `lang_code`, optional `tags`/`raw_tags`/`senseid`. Same entry shows IPA and audio fields under `sounds`:

```json
"sounds": [
  {"enpr": "bo͝ok"},
  {"tags": ["Australia","General-American","Received-Pronunciation"], "ipa": "/bʊk/"},
  {"audio": "en-us-book.ogg", "tags": ["US"],
   "ogg_url": "https://upload.wikimedia.org/wikipedia/commons/3/3d/En-us-book.ogg",
   "mp3_url": "https://upload.wikimedia.org/wikipedia/commons/transcoded/3/3d/En-us-book.ogg/En-us-book.ogg.mp3"},
  {"rhymes": "-ʊk"}
]
```

Observed top-level fields of a wiktextract English entry (first line of the raw dump, "dictionary"): `word`, `pos`, `lang`, `lang_code`, `head_templates`, `forms` (inflections with `tags`, e.g. `{"form": "dictionaries", "tags": ["plural"]}`), `sounds` (IPA/enpr/audio/rhymes/homophones), `senses` (each with `glosses`, `tags`, `raw_tags`, `examples` `[{text, ref, type: "quotation", bold_text_offsets}]`, `translations`, `categories`, `synonyms`, `antonyms`, `hypernyms`, `hyponyms`, `coordinate_terms`), entry-level `synonyms`, `antonyms` (e.g. book → `antibook`, `nonbook`), `hypernyms`, `hyponyms`, `derived`, `descendants`, `related`, `meronyms`, `etymology_text`, `etymology_templates`, `etymology_links`.

How many EN→TR translations exist in total: **UNVERIFIED** — no published count; the "book" sample shows sense coverage is partial (2 of 4 noun senses had Turkish), so expect gaps especially for technical/rare senses.

### 2.3 Share-alike for bundling (what it means in practice)

CC BY-SA 4.0 obligations on your extract (adapted material): license your adapted version of the **data** under CC BY-SA 4.0 (or a compatible license), give attribution, link the license, and indicate changes. It does **not** turn your app into a copyleft work (see §7). Practical consequence for Lexpira: ship Wiktionary-derived data as a **separately installed, separately licensed data pack**, keep the pack's provenance/license metadata inside it, and show attribution in the pack's UI. Do not merge the data irretrievably into app-owned creative content.

---

## 3. Tatoeba

**Sources:** https://tatoeba.org/en/downloads (full page fetched), export files at https://downloads.tatoeba.org/exports/ and https://downloads.tatoeba.org/exports/per_language/ , API v0 (`https://tatoeba.org/en/api_v0/search?from=eng&to=tur&query=…`).

### 3.1 Licensing reality (as read)

> "Many of the Japanese and English sentences are from the Tanaka Corpus, which belongs to the public domain."
> "**These files are released under CC BY 2.0 FR.**" (badge links to https://creativecommons.org/licenses/by/2.0/fr/)
> "A part of our sentences are also available under **CC0 1.0**."

Per-sentence license is real and exposed: the API returns a `license` field per sentence (observed `"license": "CC BY 2.0 FR"` in an eng/tur pair response), and the downloads offer **license-filtered exports** (`*_sentences_CC0.tsv.bz2`). Audio: "The license covering an audio file is chosen by the contributor… If the license field is empty, you may not reuse the audio outside the Tatoeba project."

Measured per-language exports (2026-10-24 exports, `Last-Modified: Sat, 24 Oct 2026`; "updated every Saturday at 6:30 a.m. (UTC)"):

| File | Size (bytes) | Rows |
|---|---|---|
| `per_language/eng/eng_sentences.tsv.bz2` | 24,918,676 | 2,039,572 English sentences |
| `per_language/eng/eng_sentences_CC0.tsv.bz2` | 1,288,635 | 41,513 CC0 English sentences (~2.0%) |
| `per_language/tur/tur_sentences.tsv.bz2` | 8,585,287 | 750,029 Turkish sentences |
| `per_language/tur/tur_sentences_CC0.tsv.bz2` | **404 — no such file** | no CC0 Turkish export exists |
| `per_language/eng/eng-tur_links.tsv.bz2` | 4,226,130 | **719,243 direct EN↔TR sentence-pair links** |

Notes on the pair count: the global `links.tar.bz2` (150,273,082 B) documentation says "1⇥77 means that sentence #77 is the translation of sentence #1. The reciprocal link is also present" — but the per-language `eng-tur_links.tsv.bz2` I downloaded contains **719,243 rows with zero reciprocal duplicates** (verified programmatically), i.e. 719,243 unique direct pairs in that file. (Indirect translations via a pivot language are additional and not counted.) Exact CC0-vs-CC-BY share within the Turkish sentences: **UNVERIFIED** — no Turkish CC0 export is produced, so for compliance treat **all** Turkish sentences as CC BY 2.0 FR.

### 3.2 Formats (observed field structures)

- `*_sentences.tsv.bz2`: `Sentence id [tab] Lang [tab] Text`
- `*_sentences_CC0.tsv.bz2`: `Sentence id [tab] Lang [tab] Text [tab] Date last modified`
- `*_sentences_detailed.tsv.bz2` (real rows): `id, lang, text, username, date_added, date_last_modified` — e.g. `1276⇥eng⇥Let's try something.⇥CK⇥0000-00-00 00:00:00⇥2012-02-05 11:38:18`
- `eng-tur_links.tsv.bz2`: `eng sentence id [tab] tur sentence id` (e.g. `1276⇥477649`)
- Also available: tags, lists, audio index (`Sentence id, Audio id, Username, License, Attribution URL`), transcriptions.

### 3.3 Attribution handling

CC BY 2.0 FR requires attribution in the manner specified, plus the license link. The conventional compliant credit for Tatoeba exports: *"Example sentences from Tatoeba.org (https://tatoeba.org), © Tatoeba.org contributors, licensed CC BY 2.0 FR (https://creativecommons.org/licenses/by/2.0/fr/)"*. Store the per-sentence username (from the `detailed` export) if you want per-sentence credits, or aggregate credit to "Tatoeba.org contributors" (the standard practice; per-sentence attribution is not separately demanded on the downloads page). CC0 sentences need nothing, but since licenses are mixed per sentence and **not** present in the plain exports, the safe engineering choice is: use the CC0 export for a no-strings pack, and attribute the whole CC BY pack.

### 3.4 Assessment

Good, legally clean **example sentences** for EN↔TR (719k pairs), but they are sentence pairs — **not sense-tagged** and not word-entry-linked (linking them to dictionary senses is your own NLP problem). Coverage of Turkish is strong (750k sentences) because of a large Turkish community. Weekly refresh. Risk: mixed per-sentence licenses in bulk exports (mitigated by the CC0-filtered exports and the CC BY blanket statement on the downloads page).

---

## 4. Alternatives verified

### 4.1 FreeDict `eng-tur`

- Downloads: https://download.freedict.org/dictionaries/eng-tur/0.3/ — `freedict-eng-tur-0.3.{stardict,dictd,src}.tar.xz`, `.slob`. Listed as "English - Turkish, version 0.3 with **36589 headwords**" (https://freedict.org/downloads/).
- Source: https://github.com/freedict/fd-dictionaries/tree/master/eng-tur (`eng-tur.tei`, 24,293,343 B).
- **License (exact, from the TEI header of `eng-tur.tei`):** "Copyright (C) 1999-2017 by various authors listed below. Available under the terms of the **GNU General Public License ver. 2.0 and any later version**." `<notesStmt><note type="status">unstable</note>`; maintainer field literally says "[up for grabs]"; last edition date **2017-12-03** ("update licencing stanza… remove duplicated entries").
- Provenance: `sourceDesc`: "Home: http://www.linuxprogramlama.com/index.php?sayfa=gtksozluk2.htm — This file was converted from another electronic document." The upstream license chain of that original document is **UNVERIFIED**; the GPL grant is what FreeDict asserts.
- Content: headword → numbered senses → Turkish glosses, some domain labels ("(tıb.)", "(müz.)"), occasional embedded examples. No IPA, no morphology, no POS, no synonyms. Sample TEI entry:

```xml
<entry><form><orth>a</orth></form>
  <sense n="1"><cit type="trans"><quote>ingiliz alfabesinin ilk harfi</quote></cit></sense>
  <sense n="2"><cit type="trans"><quote>birinci kalite veya derece</quote></cit></sense> ... </entry>
```

- **Assessment:** the only purpose-built EN-TR bilingual dictionary found under a free license, but (a) GPL-2.0+ on a database is a copyleft license chosen by the licensor — conservative advice is not to embed GPL data in a proprietary app's core (§6/§7), (b) unmaintained since 2017, (c) quality is dated (2000s-era glosses). At most a separately-installed, GPL-labeled fallback pack, or skip.

### 4.2 WikDict

- About (https://www.wikdict.com/page/about): "all data is available under a free license (**Creative Commons BY-SA**)" with the badge linking **CC BY-SA 4.0**. "All data is extracted from Wiktionary by the **DBnary** project." Tooling (wikdict-gen, wikdict-web) is MIT.
- Downloads (https://www.wikdict.com/page/download): StarDict, Kobo, **native SQLite databases**, TEI P5 — "you can download the dictionaries in different formats and use them according to the Creative Commons BY-SA license". Data: "more than 17.7 million translations across 26 languages" (homepage).
- **EN-TR exists**: `https://download.wikdict.com/dictionaries/sqlite/2_2026-06/en-tr.sqlite3` (**8 MB**, 2026-06-23) and `tr-en.sqlite3` (4 MB). Observed schema (downloaded and inspected):

```
translation(lexentry, sense_num, sense, written_rep, trans_list, score, is_good, importance)   -- 63,137 rows
simple_translation(written_rep, trans_list, max_score, rel_importance)                          -- 47,626 rows
```

Real rows: `('eng/book__Noun__1', None, 'collection of sheets of paper bound together containing printed or written material', 'book', 'kitap | betik', 230.0, 1, 6.96…)`; `simple_translation`: `('book', 'kitap | yer ayırma | albüm | betik | cilt', 230.0, 2.06…)`. So WikDict EN-TR **is sense-qualified** (`lexentry` like `eng/book__Noun__1` + a human-readable `sense` gloss from Wiktionary/DBnary) with quality/importance scores.
- Releases are dated directories (`2_2017-01c … 2_2026-06`); the newest observed is 2026-06-23. A stated update schedule is **UNVERIFIED** (only directory dates observed; cadence looks roughly bi-annual recently).
- Same CC BY-SA 4.0 share-alike story as Wiktionary (it's Wiktionary-derived), with the advantage of a ready-made SQLite and sense-level EN-TR. Homepage figure "Türkçe 102k" (what exactly it counts) is **UNVERIFIED**.

### 4.3 WordNet-derived SQLite databases on GitHub

- **https://github.com/x-englishwordnet/sqlite** — "Release of Open English Wordnet in Sqlite form". Current links: `oewn-2026-sqlite-3.0.1.sqlite.zip` and SQL variant; repo also hosts `oewn-2025-sqlite-2.3.2.sqlite.zip` (58,137,220 B) and `oewn-2026-sqlite-3.0.1.sqlite.zip` (58,242,959 B), plus `oewn-plus-2026-sqlite-3.0.1.sqlite.zip` (65,333,900 B). Schema docs `oewn.pdf` / `oewn-queries.pdf`. Used in the wild (e.g. `jovielarue/wordnet.nvim`). **No LICENSE file exists in the repo root** (checked via GitHub API) — its redistribution terms are **UNVERIFIED**; the data itself is OEWN-derived so CC BY 4.0 + WordNet License attribution applies regardless. Convenient as a schema reference; for production, generate your own SQLite from the official OEWN JSON so provenance and license chain are yours to control.
- `https://github.com/jakesteam/WordNetToSQLite` — tiny converter to a `words(word, type, definitions)` SQLite (71,361 rows) — too lossy for Lexpira (drops senses/relations).
- `wnsql` (SourceForge, `sqlite-30.db`/`sqlite-31.db`) referenced by `node-wordnet-magic`/`yawlib` — old Princeton 3.0/3.1 conversions; current maintenance and license file placement **UNVERIFIED**.

### 4.4 Other EN-TR checks

No other verifiable CC0/CC-BY EN-TR lexical dataset surfaced beyond the above (Webster-style CC-BY dictionaries are EN-EN only; bilingual CC BY dictionaries with Turkish, e.g. from Wiktionary mirrors, all trace back to the same Wiktionary CC BY-SA corpus). DBnary (http://kaiko.getalp.org/about-dbnary/) is itself an extraction layer over Wiktionary with the same licensing.

---

## 5. Comparison table

| Source | License (as read) | Attribution required | Redistribution in commercial-capable offline app | EN coverage | TR coverage | Sense granularity | Syn/Antonyms | Examples | IPA | DB size | Format | Updates | Maintenance | Offline fit | Risks |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| **Open English WordNet 2025** (en-word.net) | CC BY 4.0 + WordNet License (both quoted §1.1) | Yes: credit "both Princeton WordNet and the Open English WordNet team"; reproduce WordNet notice+disclaimer; no Princeton name in marketing | ✅ fully OK, no copyleft | Excellent: 161,875 words / 120,564 synsets | None | Excellent (WordNet senses, sense keys) | Synonyms excellent (synset members); antonyms 7,774 senses; `similar` 14,707 | 34,095 synset + 3,408 sense examples (minority of senses) | ❌ none | 10 MB zip → ~25–45 MB SQLite (est.) | JSON zip (73 files), LMF XML, WNDB, TTL | Annual editions | Very active (commits Oct 2026) | ✅ ideal core | Not bilingual; examples sparse; "WordNet" trademark wording |
| **Princeton WordNet 3.0/3.1** | WordNet License (quoted §1.1) | Same notice+disclaimer on all copies; citation | ✅ OK | 159,015 words / 117,791 synsets (3.1) | None | Excellent | Same family, older data | Same, fewer | ❌ | 3.0 pkg 9 MB; 3.1 dict 16.4 MB gz / 55 MB raw | WNDB text files | Frozen (3.1 since 2012) | Low (site alive, data static) | ✅ | Superseded by OEWN; 3.1-specific terms UNVERIFIED |
| **Wiktionary (via Kaikki/wiktextract)** | CC BY-SA 4.0 **or** GFDL 1.1+ (quoted §2.1) | Yes: credit authors per manner specified + license link + indicate changes; GFDL route needs transparent-copy access (link back suffices per Wiktionary) | ⚠️ OK only with share-alike discipline: data pack must stay CC BY-SA 4.0 and attributed; app code unaffected (§7) | Excellent: 1.4M word forms, ~1.6M senses | Strong but **uneven sense coverage** (sample: 2/4 senses of "book"); total count UNVERIFIED | Good (per-sense glosses, tags, usage labels, categories) | Synonyms/antonyms per sense + thesaurus links (weaker than WordNet) | Excellent & abundant, incl. attributed literary quotations (⚠️ fair-use carve-out) | ✅ IPA per dialect + enpr + audio URLs (942k audio files) | 24.8 GB raw JSONL / 2.9 GB gz; filtered EN-EN+EN-TR pack ≈ 100–300 MB est. | JSONL (wiktextract) | ~weekly raw re-extract | Active (extract 2026-10-25) | ✅ after filtering | Share-alike; per-entry fair-use material must be excluded; huge raw size |
| **Tatoeba** | CC BY 2.0 FR bulk; subset CC0 1.0 (quoted §3.1) | Yes for CC BY part: "Tatoeba.org contributors" + link + license link | ✅ OK (CC BY is attribution-only; no share-alike) | 2,039,572 sentences | 750,029 sentences; **719,243 direct EN-TR pairs** | ❌ sentences, not sense-tagged | n/a | ✅ this *is* the example source (mixed quality, community-written) | ❌ (audio subset, per-file licenses) | eng 25 MB bz2, tur 8.6 MB bz2, pairs 4.2 MB bz2 (≈ 60 MB+ SQLite est. for eng+tur+links) | TSV.bz2 (sentences / detailed / links; per-language) | Weekly (Sat 06:30 UTC) | Active community | ✅ | Mixed per-sentence licenses in bulk files (use CC0 export or blanket CC BY attribution); no sense links |
| **FreeDict eng-tur 0.3** | **GPL-2.0-or-later** (quoted §4.1) | Yes: GPL notices + license text | ⚠️ legally possible but copyleft-contagious data; conservative verdict: avoid for closed-source core | 36,589 headwords | 36,589 headwords EN→TR | Weak (numbered gloss lists, no POS) | ❌ | Rare inline | ❌ | TEI 24 MB; stardict/dictd/slob packages small | TEI P5 XML, dictd, SLOB, StarDict | None since 2017 | Abandoned ("maintainer: [up for grabs]", status "unstable") | ✅ technically | GPL on data; dated content; upstream provenance UNVERIFIED |
| **WikDict EN-TR** | CC BY-SA 4.0 (Wiktionary-derived; §4.2) | Yes: credit WikDict/DBnary/Wiktionary + license link; pack stays CC BY-SA | ⚠️ same share-alike discipline as Wiktionary | Via 26-language matrix | en-tr.sqlite3 63,137 sense-qualified rows / 47,626 simple rows | Good: `lexentry` (e.g. `eng/book__Noun__1`) + gloss + score | ❌ (translations-focused) | ❌ | ❌ | en-tr 8 MB, tr-en 4 MB SQLite | SQLite (native), TEI P5, StarDict | Dated releases to 2026-06 | Small project (Karl Bartel), alive | ✅ ideal pack | Share-alike; smaller lexicon than raw Wiktionary; counts on homepage UNVERIFIED |
| **x-englishwordnet/sqlite** | UNVERIFIED (no LICENSE in repo); data = OEWN CC BY 4.0 + WordNet License | Same as OEWN | ⚠️ use as reference or re-generate | Full OEWN | None | Full OEWN | Full OEWN | Full OEWN | ❌ | 58 MB zip (2025/2026) | SQLite (+SQL dump) | Per OEWN edition | Sporadic | ✅ | Unverifiable repo license; prefer self-built |

---

## 6. Recommended sourcing plan

### 6.1 Bundle by default (in the APK)

**Open English WordNet 2025 (JSON release) as the EN-EN core.** Rationale: the only high-quality, sense-structured English lexical database under a pure attribution license (CC BY 4.0 + permissive WordNet License); 10 MB zip; actively maintained; curated synonyms/antonyms. Ingest into Lexpira's own SQLite (§6.5). Ship the required notices in an "Open-source licenses / Data credits" screen.

Optionally also bundle the **Tatoeba CC0 export subset** (41,513 English sentences; 1.29 MB bz2) with zero obligations — useful as starter example sentences.

### 6.2 Downloadable packs (user-installed, separate license surfaces)

1. **EN-TR Dictionary Pack ("Wiktionary pack")** — built from Kaikki raw wiktextract data (sense-level `translations` where `lang_code == "tr"`), optionally enriched/validated against **WikDict `en-tr.sqlite3`** (63,137 sense-qualified rows). Licensed **CC BY-SA 4.0**; ship as a standalone `.db` download with embedded `pack_meta` (source URLs, extraction date, license text) and an attribution screen shown from the pack itself. Obligations to display: attribution + license link + "modified/extracted from…" change indication + the pack itself offered under CC BY-SA 4.0.
2. **EN-TR Examples Pack (Tatoeba)** — the 719,243 eng-tur sentence pairs. CC BY 2.0 FR; attribution UI credit line (§6.4). Because the plain exports mix licenses, either (a) attribute the whole pack under CC BY 2.0 FR (what the downloads page sanctions), or (b) additionally offer the CC0-only subsets for users who want zero-strings data.
3. **EN-EN Extended Pack** (optional) — Wiktionary-based usage labels, etymologies, richer IPA/audio references for the headwords in OEWN. CC BY-SA 4.0, same treatment as pack 1. Audio files are separate works on Wikimedia Commons — per-file license check required before bundling any audio (the tarball keeps `ogg_url`/`mp3_url`; prefer streaming/attribution over bundling).
4. **FreeDict eng-tur** — **do not bundle in the closed-source core.** If there is demand, ship it as an explicitly-labeled third-party pack with GPL-2.0+ notices and a link to the license text, only after counsel signs off (a GPL-licensed database embedded in a proprietary app is the classic ambiguity: the license is drafted for a "program"). Default recommendation: skip.

### 6.3 What NOT to do

- Don't scrape Tureng (policy) and don't scrape Wiktionary/Tatoeba web UIs — use the dumps/APIs above.
- Don't merge CC BY-SA data into app code/assets; keep every derived DB an independently replaceable file so the "Collection/Adapted Material" boundary is clean.
- Don't use `kaikki.org-dictionary-English.jsonl` (post-processed) — it is announced for removal; pipeline from `raw-wiktextract-data.jsonl.gz` (2.9 GB).

### 6.4 Exact attribution strings to ship

**OEWN + Princeton (required by both licenses):**
> "English definitions and synonym data from Open English WordNet 2025 (https://en-word.net), © 2019–present The Open English WordNet Team, licensed CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/). Based on or incorporating elements of the Princeton University WordNet database. WordNet 3.0 Copyright 2006 by Princeton University. All rights reserved. THIS SOFTWARE AND DATABASE IS PROVIDED "AS IS" AND PRINCETON UNIVERSITY MAKES NO REPRESENTATIONS OR WARRANTIES, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO WARRANTIES OF MERCHANTABILITY OR FITNESS FOR ANY PARTICULAR PURPOSE. The name of Princeton University or Princeton is not used in advertising or publicity pertaining to distribution of this data. Cite: Miller, G.A. (1995), WordNet: A Lexical Database for English, CACM 38(11):39–41; McCrae et al. (2019), English WordNet 2019, GWC 2019."

(Full Princeton disclaimer text must appear "on ALL copies" — keep the unabridged `WNDB_License.txt` in the licenses screen and in the data pack.)

**Wiktionary/Kaikki-derived pack:**
> "Turkish translations and English usage data extracted from English Wiktionary (https://en.wiktionary.org), © Wiktionary contributors, licensed CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/); extraction by wiktextract / Tatu Ylonen (https://kaikki.org). This pack is a modified extract (format converted, entries filtered); it is offered under the same license, CC BY-SA 4.0. Original entries: https://en.wiktionary.org/wiki/<lemma>"

**Tatoeba pack:**
> "Example sentences © Tatoeba.org contributors (https://tatoeba.org), licensed CC BY 2.0 FR (https://creativecommons.org/licenses/by/2.0/fr/). CC0 portions dedicated to the public domain (https://creativecommons.org/publicdomain/zero/1.0/)."

**WikDict (if used):**
> "Translation data from WikDict (https://www.wikdict.com), extracted from Wiktionary by DBnary (http://kaiko.getalp.org/about-dbnary/), © Wiktionary contributors, licensed CC BY-SA 4.0."

**FreeDict (only if shipped):**
> "English–Turkish dictionary from the FreeDict project (https://freedict.org), Copyright (C) 1999–2017 by various authors, licensed GNU GPL v2.0 or later (https://www.gnu.org/licenses/gpl-2.0.html)."

### 6.5 Coverage gaps to show users honestly

- **EN-TR is not sense-complete:** Wiktionary Turkish translations exist for common words but often cover only some senses (verified sample: 2 of 4 senses of "book"); rare/technical senses may have zero Turkish. WikDict adds some coverage but is a different subset (63k rows). UI should say "Turkish translations: community-contributed, sense coverage varies".
- **EN-TR has no curated synonym/antonym data** (WordNet is English-only; Wiktionary's Turkish thesaurus links are thin).
- **Examples are uneven:** OEWN examples cover a minority of senses; Tatoeba examples are sentence-level and not tied to dictionary senses.
- **Pronunciation:** only Wiktionary-derived IPA (per-dialect, inconsistent coverage); WordNet has none; audio is not bundled initially.
- **Turkish monolingual data** (definitions in Turkish) exists only in tr.wiktionary (Kaikki `tr-extract.jsonl`, 707.7 MB raw) — small and low-quality; out of scope for now.

### 6.6 Ingestion notes (per source, with observed field names)

**A. OEWN 2025 JSON → `oewn.sqlite` (default bundle)**
- Input: `english-wordnet-2025-json.zip` → `entries-*.json` + `<pos>.<section>.json`.
- Tables:
  - `lemma(id, lemma, pos)` ← `entries-<letter>.json` keys + nested POS keys (`n`, `v`, `a`, `r`).
  - `sense(id, lemma_id, sense_key, synset_id, sent_example)` ← `sense[]` objects: `id` (e.g. `book%1:10:00::`), `synset`, optional `sent`.
  - `synset(id, pos, definition, ili, wikidata)` ← synset files: `definition[0]`, `partOfSpeech`, `ili`, `wikidata`.
  - `synset_example(synset_id, ord, text)` ← `example[]`.
  - `relation(from_id, to_id, type)` ← synset keys `hypernym`, `similar`, `attribute`, `domain_topic`, `mero_part`, `mero_member`, `mero_substance`, `entails`, `causes`, `exemplifies`, `also`; sense keys `antonym`, `derivation`, `pertainym`, `subcat`, `event`, `agent`, `result`, `state`, `also`, `similar`, `participle`, `adjposition`, `body_part`, `undergoer`, `destination`, `location`, `instrument`, `by_means_of`, `uses`, `material`, `vehicle`, `property`.
- Index `sense(sense_key)`, `lemma(lemma)`, FTS over `synset.definition` for the reader's lookup. Ignore the odd single-character keys seen in one synset file (`S`, `o`, …) — they are noise from malformed `source` entries in the JSON (observed while scanning; filter keys to the whitelisted set).

**B. Kaikki raw wiktextract JSONL → `wiktionary_tr_pack.db` (CC BY-SA pack)**
- Input: `https://kaikki.org/dictionary/raw-wiktextract-data.jsonl.gz` (one JSON object per line).
- Filter: `lang_code == "en"`; keep `word`, `pos`, `forms` (`form`,`tags`), `sounds` (`ipa`, `enpr`, `audio`, `ogg_url`, `mp3_url`, `rhymes`), `senses[].glosses`, `senses[].tags`/`raw_tags` (usage labels), `senses[].examples` (`text`,`ref`,`type`), `senses[].translations` where `lang_code == "tr"` (fields: `word`, `tags`, `raw_tags`, `senseid`), `synonyms`, `antonyms`, `etymology_text`.
- Tables: `entry(id, word, pos)`, `form(entry_id, form, tags)`, `sense(id, entry_id, ord, gloss, labels)`, `tr_translation(sense_id, tr_word, labels)`, `example(sense_id, text, ref, is_quotation)`, `sound(entry_id, ipa, enpr, audio_url)`, `relation(entry_id, word, type)`.
- Store source URL + extraction date + `page_title` per entry for attribution deep-links.

**C. Tatoeba → `tatoeba_eng_tr.db` (CC BY pack)**
- Inputs: `per_language/eng/eng_sentences.tsv.bz2` (`id, lang, text`), `.../tur/tur_sentences.tsv.bz2`, `.../eng/eng-tur_links.tsv.bz2` (`eng_id, tur_id` — verified one row per pair), `eng_sentences_detailed.tsv.bz2` if per-sentence usernames wanted (`id, lang, text, username, date_added, date_last_modified`).
- Tables: `sentence(id, lang, text, username)`, `pair(eng_id, tur_id)`. Optional FTS for example search. Consider filtering `correctness` via `users_sentences.csv` or the API's `correctness` field to drop bad sentences.

**D. WikDict → merge/validate into pack (optional)**
- Input: `https://download.wikdict.com/dictionaries/sqlite/2_2026-06/en-tr.sqlite3`; tables `translation(lexentry, sense_num, sense, written_rep, trans_list, score, is_good, importance)`, `simple_translation(written_rep, trans_list, max_score, rel_importance)`; `trans_list` is ` | `-separated. `lexentry` (`eng/book__Noun__1`) maps cleanly to lemma+POS+ordinal — join to your `sense` table by lemma+POS+gloss similarity. Language-pair DBs are per-direction; per-language DBs add word metadata ("use `ATTACH DATABASE` to query across", per WikDict docs).

**E. FreeDict eng-tur (only if counsel approves)**
- Input: `eng-tur.tei` — XPath `//entry/form/orth` → lemma; `entry/sense[@n]` → sense ordinal; `sense/cit[@type='trans']/quote` → Turkish gloss. No POS/morphology/IPA. GPL notices inside the pack.

---

## 7. Explicit answers to the licensing questions

**Does bundling WordNet data require the app to be open source?**
**No.** The WordNet License text (quoted §1.1) grants "permission to use, copy, modify and distribute this software and database and its documentation for any purpose and without fee or royalty", conditioned only on reproducing the copyright notice, statements and disclaimer on all copies, not using Princeton's name in advertising/publicity, and acknowledging Princeton's retained copyright. There is no copyleft, no source-disclosure, no same-license requirement. OEWN's additional CC BY 4.0 requires only attribution (and, per its LICENSE.md, crediting *both* Princeton WordNet and the Open English WordNet team). A closed-source commercial Lexpira can bundle it freely with a licenses screen.

**Same question for CC BY-SA Wiktionary extracts:**
**No — the app does not have to be open source.** CC BY-SA 4.0's ShareAlike attaches to the **adapted material** (your extracted/converted dictionary data), not to a separate work that merely bundles it. Required of the data pack: (1) attribution "in the manner specified", (2) link to the CC BY-SA 4.0 license, (3) indication of changes, (4) the adapted data itself licensed under CC BY-SA 4.0 or a compatible license (per Wiktionary's own summary: "your materials have to be licensed under the same, similar, or compatible license"). The clean compliance shape — and the recommended one — is a **separately installed, separately licensed data pack** whose license is visible in the app's UI and embedded in the pack. Two cautions: (a) if data were inseparably woven into app-owned creative assets, a claimant could argue the combination is adapted material — keep DBs as independent, replaceable files; (b) Wiktionary entries can contain quotations under "fair use"/permission that CC BY-SA does not cover (Wiktionary's copyrights page says so explicitly) — filter `type: "quotation"` examples whose `ref` indicates modern copyrighted works, or keep examples out of the CC BY-SA pack. The GFDL alternative route is worse (transparent-copy bookkeeping), though Wiktionary states both GFDL obligations "can be fulfilled by providing a conspicuous link back" to the article.

---

## 8. Source URL index

- OEWN site/releases: https://en-word.net/ , https://github.com/globalwordnet/english-wordnet (releases, README, LICENSE.md, WNDB_License.txt), https://en-word.net/static/english-wordnet-2025-json.zip
- Princeton: https://wordnet.princeton.edu/download/current-version , https://wordnet.princeton.edu/license-and-commercial-use , https://wordnet.princeton.edu/documentation/wnlicens7wn , https://wordnet.princeton.edu/citing-wordnet , https://wordnetcode.princeton.edu/wn3.1.dict.tar.gz , https://wordnetcode.princeton.edu/3.0/WordNet-3.0.tar.bz2 , https://opensource.org/license/wordnet
- Wiktionary/Kaikki: https://en.wiktionary.org/wiki/Wiktionary:Copyrights (raw wikitext), https://kaikki.org/dictionary/ , https://kaikki.org/dictionary/rawdata.html , https://kaikki.org/dictionary/English/index.html , https://github.com/tatuylonen/wiktextract
- Tatoeba: https://tatoeba.org/en/downloads , https://downloads.tatoeba.org/exports/per_language/ , https://tatoeba.org/en/api_v0/search
- FreeDict: https://freedict.org/ , https://freedict.org/downloads , https://download.freedict.org/dictionaries/eng-tur/0.3/ , https://github.com/freedict/fd-dictionaries (eng-tur/eng-tur.tei)
- WikDict: https://www.wikdict.com/page/about , https://www.wikdict.com/page/download , https://download.wikdict.com/dictionaries/sqlite/2_2026-06/
- WordNet-SQLite third parties: https://github.com/x-englishwordnet/sqlite , https://github.com/jakesteam/WordNetToSQLite