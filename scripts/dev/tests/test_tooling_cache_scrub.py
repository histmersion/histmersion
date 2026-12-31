import contextlib
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import cache_scrub


def packed(path, files):
    manifest = {"version": "0.1.0", "outputFiles": [f"${{OUT}}/{name}>sha256-00/1" for name in files]}
    with zipfile.ZipFile(path, "w") as archive:
        for name in files:
            archive.writestr(name, b"class")
        archive.writestr(cache_scrub.MANIFEST, json.dumps(manifest))


class CacheScrubTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix="cache scrub ")
        self.addCleanup(self.temporary.cleanup)
        self.cache = Path(self.temporary.name)
        (self.cache / "ac").mkdir()
        (self.cache / "cas").mkdir()

    def result(self, name, blobs):
        outputs = ["${OUT}/value/x.json>sha256-11/2"] + [
            f"${{OUT}}/jvm/{blob}/classes.sbtdir.zip>sha256-{blob}/9" for blob in blobs]
        entry = self.cache / "ac" / name
        entry.write_text(json.dumps({"outputFiles": outputs, "exitCode": 0}))
        return entry

    def blob(self, digest, files):
        packed(self.cache / "cas" / f"sha256-{digest}-9", files)

    def test_the_default_cache_follows_sbt_per_platform(self):
        home = Path("/home/someone")
        self.assertEqual(cache_scrub.default_cache("Darwin", home), home / "Library/Caches/sbt/v2")
        self.assertEqual(cache_scrub.default_cache("Linux", home), home / ".cache/sbt/v2")

    def test_a_reference_names_its_blob_by_digest_and_size(self):
        self.assertEqual(cache_scrub.blob_name("${OUT}/a/classes.sbtdir.zip>sha256-ab/12"), "sha256-ab-12")
        self.assertIsNone(cache_scrub.blob_name("${OUT}/a/classes.sbtdir.zip"))

    def test_only_packed_directories_are_inspected(self):
        result = {"outputFiles": ["${OUT}/v.json>sha256-1/1", "${OUT}/c/classes.sbtdir.zip>sha256-2/2", 3]}
        self.assertEqual(cache_scrub.packed_directories(result), ["${OUT}/c/classes.sbtdir.zip>sha256-2/2"])
        self.assertEqual(cache_scrub.packed_directories(["not", "a", "result"]), [])

    def test_an_empty_packed_directory_has_only_a_manifest_that_lists_nothing(self):
        empty = json.dumps({"version": "0.1.0", "outputFiles": []})
        listing = json.dumps({"version": "0.1.0", "outputFiles": ["${OUT}/A.class>sha256-1/1"]})
        self.assertTrue(cache_scrub.empty_packed_directory([cache_scrub.MANIFEST], empty))
        self.assertFalse(cache_scrub.empty_packed_directory([cache_scrub.MANIFEST], listing))
        self.assertFalse(cache_scrub.empty_packed_directory([cache_scrub.MANIFEST, "A.class"], empty))
        self.assertFalse(cache_scrub.empty_packed_directory([cache_scrub.MANIFEST], "{not json"))

    def test_only_results_restoring_an_empty_directory_are_deleted(self):
        self.blob("aa", [])
        self.blob("bb", ["jvm/p/classes/A.class"])
        poisoned = self.result("poisoned", ["aa"])
        mixed = self.result("mixed", ["bb", "aa"])
        good = self.result("good", ["bb"])
        dangling = self.result("dangling", ["cc"])
        (self.cache / "cas" / "sha256-dd-9").write_bytes(b"not a zip")
        broken = self.result("broken", ["dd"])
        (self.cache / "ac" / "garbled").write_text("{")
        self.assertEqual(cache_scrub.scrub(self.cache, dry_run=False), [mixed, poisoned])
        self.assertEqual(sorted(p.name for p in (self.cache / "ac").iterdir()),
                         sorted([good.name, dangling.name, broken.name, "garbled"]))
        self.assertEqual(len(list((self.cache / "cas").iterdir())), 3)

    def test_a_dry_run_deletes_nothing(self):
        self.blob("aa", [])
        poisoned = self.result("poisoned", ["aa"])
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            self.assertEqual(cache_scrub.main(["--dry-run", str(self.cache)]), 0)
        self.assertTrue(poisoned.exists())
        self.assertIn("would delete 1 result(s)", output.getvalue())

    def test_a_directory_that_is_no_cache_is_refused(self):
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(cache_scrub.main([str(self.cache / "ac")]), 2)


if __name__ == "__main__":
    unittest.main()
