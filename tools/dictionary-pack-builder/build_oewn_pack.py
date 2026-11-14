#!/usr/bin/env python3
"""Builds the Lexpira EN-EN dictionary pack from the Open English WordNet JSON release.

Source:  https://en-word.net/static/english-wordnet-2025-json.zip  (2025 Edition)
License: CC BY 4.0 (Open English WordNet) + WordNet License (Princeton)
         See docs/research/dictionary-data-sources.md for quoted license text and
         the required attribution strings.

Output:  dict_pack.db (SQLite, Lexpira dictionary pack format v1) + dict_pack.json
         (manifest with SHA-256 checksum of the db, computed after writing).

Pack schema (FROZEN — mirrors core/dictionary/domain/DictionaryContracts.kt):
  meta(key TEXT PRIMARY KEY, value TEXT)
  entries(entry_id TEXT PK, language, lemma, normalized_lemma, display_form,
          pronunciation_ipa, etymology, pos TEXT)  + INDEX normalized_lemma
  forms(form_id INTEGER PK AUTOINCREMENT, entry_id, form, normalized_form, pos, tag)
  senses(sense_id TEXT PK, entry_id, pos, gloss, domain, usage_labels, source_sense_id)
        + INDEX entry_id
  sense_translations(id INTEGER PK AUTOINCREMENT, sense_id, target_language, text, provenance)
  sense_relations(id INTEGER PK AUTOINCREMENT, sense_id, kind, text, target_sense_id, usage_note)
  examples(id INTEGER PK AUTOINCREMENT, sense_id, text, translation)
  entries_fts(lemma, display_form, glosses) USING FTS4

Usage:  python3 build_oewn_pack.py <extracted-oewn-json-dir> <output-dir>
This script performs NO network access; download and license acceptance are the
operator's explicit step.
"""

import hashlib
import json
import os
import sqlite3
import sys
import time

FORMAT_VERSION = "1"
SOURCE_ID = "open-english-wordnet"
SOURCE_VERSION = "2025"
LICENSE_ID = "CC-BY-4.0 AND WordNet-License"
ATTRIBUTION = (
    "Definitions and lexical data from Open English WordNet 2025 "
    "(https://en-word.net), licensed CC BY 4.0. "
    "WordNet(R) — Princeton University, https://wordnet.princeton.edu. "
    "Citation: McCrae, Rademaker, Bond, Rudnicka, Fellbaum (2019), English WordNet 2019, GWC 2019; "
    "George A. Miller (1995), WordNet: A Lexical Database for English, CACM 38(11):39-41."
)

POS_MAP = {"n": "NOUN", "v": "VERB", "a": "ADJECTIVE", "r": "ADVERB", "s": "ADJECTIVE"}
ENTRY_FILES_PREFIX = "entries-"


def load_json(path):
    with open(path, "r", encoding="utf-8") as fh:
        return json.load(fh)


def build(json_dir, out_dir):
    os.makedirs(out_dir, exist_ok=True)
    db_path = os.path.join(out_dir, "dict_pack.db")
    if os.path.exists(db_path):
        os.remove(db_path)

    conn = sqlite3.connect(db_path)
    conn.execute("PRAGMA journal_mode=OFF")
    conn.execute("PRAGMA synchronous=OFF")
    c = conn.cursor()
    c.executescript(
        """
        CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);
        CREATE TABLE entries(entry_id TEXT PRIMARY KEY, language TEXT NOT NULL,
            lemma TEXT NOT NULL, normalized_lemma TEXT NOT NULL, display_form TEXT NOT NULL,
            pronunciation_ipa TEXT, etymology TEXT, pos TEXT);
        CREATE INDEX idx_entries_norm ON entries(normalized_lemma);
        CREATE TABLE forms(form_id INTEGER PRIMARY KEY AUTOINCREMENT, entry_id TEXT NOT NULL,
            form TEXT NOT NULL, normalized_form TEXT NOT NULL, pos TEXT, tag TEXT);
        CREATE INDEX idx_forms_norm ON forms(normalized_form);
        CREATE TABLE senses(sense_id TEXT PRIMARY KEY, entry_id TEXT NOT NULL, pos TEXT,
            gloss TEXT NOT NULL, domain TEXT, usage_labels TEXT NOT NULL DEFAULT '[]',
            source_sense_id TEXT);
        CREATE INDEX idx_senses_entry ON senses(entry_id);
        CREATE TABLE sense_translations(id INTEGER PRIMARY KEY AUTOINCREMENT,
            sense_id TEXT NOT NULL, target_language TEXT NOT NULL, text TEXT NOT NULL,
            provenance TEXT);
        CREATE INDEX idx_trans_sense ON sense_translations(sense_id);
        CREATE TABLE sense_relations(id INTEGER PRIMARY KEY AUTOINCREMENT,
            sense_id TEXT NOT NULL, kind TEXT NOT NULL, text TEXT NOT NULL,
            target_sense_id TEXT, usage_note TEXT);
        CREATE INDEX idx_rel_sense ON sense_relations(sense_id, kind);
        CREATE TABLE examples(id INTEGER PRIMARY KEY AUTOINCREMENT, sense_id TEXT NOT NULL,
            text TEXT NOT NULL, translation TEXT);
        CREATE INDEX idx_examples_sense ON examples(sense_id);
        CREATE VIRTUAL TABLE entries_fts USING fts4(lemma, display_form, glosses);
        """
    )

    # ---- 1. synsets (lex files: noun.*, verb.*, adj.*, adv.*) ---------------
    synsets = {}
    for name in sorted(os.listdir(json_dir)):
        if name.endswith(".json") and not name.startswith(ENTRY_FILES_PREFIX):
            data = load_json(os.path.join(json_dir, name))
            if isinstance(data, dict):
                synsets.update(data)
    print(f"synsets loaded: {len(synsets)}")

    # domain synsets -> readable label (best effort: first member)
    def domain_label(ref):
        s = synsets.get(ref)
        if not s:
            return None
        members = s.get("members") or []
        return members[0] if members else None

    # ---- 2. entries (entries-*.json: lemma -> pos -> {pronunciation, sense[]})
    sense_rows = []          # (sense_id, entry_id, pos, gloss, domain, usage, source_sense_id)
    relation_rows = []       # (sense_id, kind, text, target_sense_id, usage_note)
    example_rows = []        # (sense_id, text)
    entry_rows = []
    fts_rows = []            # (lemma, display_form, glosses)
    synonym_of_sense = {}    # synset_id -> list of (sense_id) for cross-member synonyms

    entry_files = [n for n in sorted(os.listdir(json_dir)) if n.startswith(ENTRY_FILES_PREFIX)]
    for name in entry_files:
        data = load_json(os.path.join(json_dir, name))
        for lemma, posmap in data.items():
            if not isinstance(posmap, dict):
                continue
            for pos_key, block in posmap.items():
                if not isinstance(block, dict):
                    continue
                pos = POS_MAP.get(pos_key.split("-")[0])
                senses = block.get("sense") or []
                entry_id = f"{lemma}#{pos_key}"
                ipa_values = block.get("pronunciation") or []
                ipa = None
                if ipa_values:
                    preferred = next((p.get("value") for p in ipa_values if p.get("variety") == "US"), None)
                    ipa = preferred or ipa_values[0].get("value")
                entry_rows.append((entry_id, "en", lemma, lemma.lower(), lemma, ipa, None, pos))

                gloss_parts = []
                for sense in senses:
                    sense_id = sense.get("id")
                    synset_id = sense.get("synset")
                    if not sense_id or not isinstance(sense_id, str):
                        continue
                    syn = synsets.get(synset_id, {})
                    definitions = syn.get("definition") or []
                    gloss = definitions[0] if definitions else ""
                    if not gloss:
                        continue
                    dom = None
                    for ref in (syn.get("domain_topic") or [])[:1]:
                        dom = domain_label(ref)
                    sense_rows.append((sense_id, entry_id, pos, gloss, dom, "[]", sense_id))
                    if synset_id:
                        synonym_of_sense.setdefault(synset_id, []).append((sense_id, lemma))
                    for ex in (syn.get("example") or []):
                        if isinstance(ex, str) and ex:
                            example_rows.append((sense_id, ex))
                    # lexical antonyms (sense -> sense ids)
                    for ant in (sense.get("antonym") or []):
                        relation_rows.append((sense_id, "ANTONYM", "", ant, None))
                    gloss_parts.append(gloss)

                if gloss_parts:
                    fts_rows.append((lemma.lower(), lemma, " \n".join(gloss_parts)[:480]))

    print(f"entries: {len(entry_rows)}, senses: {len(sense_rows)}, examples: {len(example_rows)}")

    # ---- 3. synset-member synonyms + hypernyms (relation text = best label) --
    def label_for_synset(sid):
        s = synsets.get(sid)
        if not s:
            return None
        members = s.get("members") or []
        return members[0] if members else None

    syn_rows = []
    for synset_id, members in synonym_of_sense.items():
        syn = synsets.get(synset_id, {})
        member_words = syn.get("members") or []
        for sense_id, lemma in members:
            for word in member_words:
                if word.lower() != lemma.lower():
                    syn_rows.append((sense_id, "SYNONYM", word, None, None))
            for hyper in (syn.get("hypernym") or []):
                label = label_for_synset(hyper)
                if label:
                    syn_rows.append((sense_id, "HYPERNYM", label, None, None))
    print(f"relations: {len(syn_rows)}")

    # ---- 4. insert -----------------------------------------------------------
    c.executemany("INSERT INTO meta VALUES (?,?)", [
        ("format_version", FORMAT_VERSION),
        ("source_id", SOURCE_ID),
        ("source_version", SOURCE_VERSION),
        ("license_id", LICENSE_ID),
        ("attribution", ATTRIBUTION),
        ("source_language", "en"),
        ("target_language", ""),  # Monolingual packs have no translation target.
        ("built_at", str(int(time.time()))),
    ])
    c.executemany("INSERT INTO entries VALUES (?,?,?,?,?,?,?,?)", entry_rows)
    c.executemany("INSERT INTO senses VALUES (?,?,?,?,?,?,?)", sense_rows)
    c.executemany("INSERT INTO examples (sense_id, text) VALUES (?,?)", example_rows)
    c.executemany("INSERT INTO sense_relations (sense_id, kind, text, target_sense_id, usage_note) VALUES (?,?,?,?,?)", relation_rows + syn_rows)
    c.executemany("INSERT INTO entries_fts (lemma, display_form, glosses) VALUES (?,?,?)", fts_rows)
    conn.commit()

    # VACUUM for compactness on mobile storage
    c.execute("VACUUM")
    conn.close()

    with open(db_path, "rb") as fh:
        digest = hashlib.sha256(fh.read()).hexdigest()
    size = os.path.getsize(db_path)

    manifest = {
        "packId": "oewn-en-2025",
        "displayName": "Open English WordNet 2025 (English)",
        "sourceLanguage": "en",
        "targetLanguage": None,
        "sourceVersion": SOURCE_VERSION,
        "formatVersion": int(FORMAT_VERSION),
        "licenseId": LICENSE_ID,
        "attribution": ATTRIBUTION,
        "checksumSha256": digest,
        "sizeBytes": size,
        "capabilities": (
            (["EN_DEFINITIONS"] if sense_rows else [])
            + (["EN_SYNONYMS"] if any(r[1] == "SYNONYM" for r in syn_rows) else [])
            + (["EN_ANTONYMS"] if relation_rows else [])
            + (["EN_EXAMPLES"] if example_rows else [])
            + (["EN_IPA"] if any(r[5] for r in entry_rows) else [])
        ),
        "sourceId": SOURCE_ID,
        "installedAt": None,
    }
    manifest_path = os.path.join(out_dir, "dict_pack.json")
    with open(manifest_path, "w", encoding="utf-8") as fh:
        json.dump(manifest, fh, indent=2)

    counts = {
        "entries": len(entry_rows),
        "senses": len(sense_rows),
        "examples": len(example_rows),
        "relations": len(relation_rows) + len(syn_rows),
        "db_bytes": size,
        "sha256": digest,
    }
    print(json.dumps(counts, indent=2))
    with open(os.path.join(out_dir, "build-stats.json"), "w", encoding="utf-8") as fh:
        json.dump(counts, fh, indent=2)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        print(__doc__)
        sys.exit(1)
    build(sys.argv[1], sys.argv[2])
