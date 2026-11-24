import contextlib
import importlib.util
import io
import struct
import tempfile
import unittest
from pathlib import Path


def module(name):
    spec = importlib.util.spec_from_file_location(name, Path(__file__).with_name(name + ".py"))
    obj = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(obj)
    return obj


notices = module("build_notices")
alignment = module("audit_native_alignment")


class ReleaseToolsTest(unittest.TestCase):
    def test_license_is_inherited_from_actual_parent_without_guessing(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            for artifact, content in {
                "child": '<parent><groupId>fixture</groupId><artifactId>parent</artifactId><version>1</version></parent>',
                "parent": '<licenses><license><name>Fixture License</name><url>https://example.test/license</url></license></licenses>',
            }.items():
                folder = root / "fixture" / artifact / "1" / "hash"
                folder.mkdir(parents=True)
                (folder / "file.pom").write_text('<project xmlns="http://maven.apache.org/POM/4.0.0">' + content + '</project>')
            values, digest = notices.licenses("fixture:child:1", root, root / "fetched", False)
            self.assertEqual([("Fixture License", "https://example.test/license")], values)
            self.assertEqual(64, len(digest))

    def test_unnamespaced_maven_pom_licenses_are_parsed_directly(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            folder = root / "org.bouncycastle" / "bcprov" / "1.72" / "hash"
            folder.mkdir(parents=True)
            (folder / "bcprov-1.72.pom").write_text(
                "<project><licenses><license><name>Bouncy Castle Licence</name>"
                "<url>http://www.bouncycastle.org/licence.html</url></license></licenses></project>"
            )
            values, digest = notices.licenses("org.bouncycastle:bcprov:1.72", root, root / "fetched", False)
            self.assertEqual([("Bouncy Castle Licence", "http://www.bouncycastle.org/licence.html")], values)
            self.assertEqual(64, len(digest))

    def test_unknown_license_remains_visible_and_coordinate_paths_cannot_escape_cache(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.assertIsNone(notices.pom_path("fixture:../escape:1", root, root, False))
            self.assertIsNone(notices.pom_path("..:..:1", root, root, False))
            inventory = root / "inventory.txt"
            inventory.write_text("fixture:missing:1\n")
            output = root / "notices.txt"
            with contextlib.redirect_stdout(io.StringIO()):
                notices.build(inventory, root, root / "fetch", output)
            self.assertIn("Unresolved license metadata: 1", output.read_text())
            self.assertIn("License: UNRESOLVED", output.read_text())

    def test_native_audit_reads_load_segment_alignment_instead_of_zip_padding(self):
        data = bytearray(120)
        data[:6] = b"\x7fELF\x02\x01"
        struct.pack_into("<Q", data, 32, 64)
        struct.pack_into("<HH", data, 54, 56, 1)
        struct.pack_into("<I", data, 64, 1)
        struct.pack_into("<Q", data, 112, 16384)
        self.assertEqual([16384], alignment.load_alignments(data))
        struct.pack_into("<Q", data, 112, 4096)
        self.assertEqual([4096], alignment.load_alignments(data))


if __name__ == "__main__":
    unittest.main()
