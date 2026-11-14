"""Synthetic data only: verifies builder output against the Android pack contract."""
import contextlib
import importlib.util
import io
import json
from pathlib import Path
import sqlite3
import tempfile
import unittest

spec = importlib.util.spec_from_file_location("builder", Path(__file__).with_name("build_oewn_pack.py"))
builder = importlib.util.module_from_spec(spec)
spec.loader.exec_module(builder)


class BuilderContractTest(unittest.TestCase):
    def test_monolingual_pack_has_installable_manifest_and_honest_capabilities(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / "source"
            source.mkdir()
            # Test fixtures, never shipped as dictionary content.
            (source / "noun.fixture.json").write_text(json.dumps({"fixture": {
                "definition": ["SYNTHETIC TEST DEFINITION"], "members": ["sample", "example"]}}))
            (source / "entries-s.json").write_text(json.dumps({"sample": {"n": {
                "sense": [{"id": "sample-sense", "synset": "fixture"}]}}}))
            out = Path(directory) / "out"
            with contextlib.redirect_stdout(io.StringIO()):
                builder.build(str(source), str(out))
            manifest = json.loads((out / "dict_pack.json").read_text())
            self.assertEqual("oewn-en-2025", manifest["packId"])
            self.assertEqual("2025", manifest["sourceVersion"])
            self.assertIsNone(manifest["targetLanguage"])
            self.assertEqual(["EN_DEFINITIONS", "EN_SYNONYMS"], manifest["capabilities"])
            with sqlite3.connect(out / "dict_pack.db") as db:
                self.assertEqual("", db.execute("SELECT value FROM meta WHERE key='target_language'").fetchone()[0])
                self.assertEqual(1, db.execute("SELECT COUNT(*) FROM senses").fetchone()[0])
            import hashlib
            self.assertEqual(hashlib.sha256((out / "dict_pack.db").read_bytes()).hexdigest(), manifest["checksumSha256"])


if __name__ == "__main__":
    unittest.main()
