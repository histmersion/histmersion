import json
from pathlib import Path
import runpy
import unittest


class MediaRestoredRead(unittest.TestCase):
    def setUp(self):
        root = Path(__file__).resolve().parents[3]
        self.tool = runpy.run_path(str(root / "scripts/dev/media-restored-read.py"))

    def test_only_required_additive_revision_fields_are_projected(self):
        project = self.tool["project"]
        record = {"uid": "same", "revision": 3, "name": "a", "license": "CC0"}
        self.assertEqual(project("/api/sources/source/assets/a/detail", record), {"name": "a", "license": "CC0"})
        self.assertEqual(project("/api/media/same", record), {"uid": "same", "name": "a", "license": "CC0"})
        with self.assertRaises(ValueError):
            project("/api/media/same", {"uid": "same"})

    def test_array_order_and_subsecond_instants_are_preserved(self):
        value = {"items": [{"createdAt": "2026-01-02T03:04:05.123456Z"}, {"createdAt": "2026-01-02T03:04:05.654321+00:00"}]}
        normal = self.tool["canonical"](value)
        self.assertNotEqual(normal["items"][0], normal["items"][1])
        self.assertNotEqual(normal, self.tool["canonical"]({"items": list(reversed(value["items"]))}))
        self.assertEqual(normal["items"][0]["createdAt"], "2026-01-02T03:04:05.123456+00:00")

    def test_binary_answers_compare_bytes(self):
        answer = self.tool["answer"]
        self.assertNotEqual(answer("/media/uid/file", {"mime": "image/png"}, b"ab"), answer("/media/uid/file", {"mime": "image/png"}, b"ac"))

    def test_error_projection_retains_sentences_and_their_order(self):
        metadata = {"mime": "application/json", "status": 404}
        body = json.dumps({"problems": [{"text": "first"}, {"text": "second"}]}).encode()
        self.assertEqual(self.tool["answer"]("/api/media/absent", metadata, body), ["first", "second"])

    def test_warm_measurements_report_the_tail(self):
        self.assertEqual(self.tool["measure"](list(range(1, 21))), {"samples": 20, "p50_ms": 10, "p95_ms": 19, "max_ms": 20})

    def test_difference_report_contains_paths_without_private_values(self):
        changes = self.tool["differences"]({"items": [{"caption": "private first"}]}, {"items": [{"caption": "private second"}]})
        self.assertEqual(changes, ["$.items[0].caption"])

    def test_only_the_empty_page_total_correction_is_classified_separately(self):
        before = {"items": [], "total": 0, "offset": 999999, "next": None}
        after = dict(before, total=26217)
        self.assertTrue(self.tool["retained_total"](before, after, 26217))
        self.assertFalse(self.tool["retained_total"](before, dict(after, items=["changed"]), 26217))
        self.assertFalse(self.tool["retained_total"](before, dict(after, total=1), 26217))
        self.assertFalse(self.tool["retained_total"](before, dict(after, next=1000000), 26217))

    def test_a_proposed_pagination_difference_cannot_pass_acceptance(self):
        result = {"same": False, "matches_or_explicit_retained_total": True, "within_100ms": True}
        self.assertFalse(self.tool["accepted"](result))
        self.assertFalse(self.tool["accepted"](dict(result, same=True, within_100ms=False)))
        self.assertTrue(self.tool["accepted"](dict(result, same=True)))


if __name__ == "__main__":
    unittest.main()
