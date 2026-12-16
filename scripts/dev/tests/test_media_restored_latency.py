import io
import json
from pathlib import Path
import runpy
import unittest
from unittest.mock import patch


class MediaRestoredLatency(unittest.TestCase):
    def setUp(self):
        root = Path(__file__).resolve().parents[3]
        self.tool = runpy.run_path(str(root / "scripts/dev/media-restored-latency.py"))

    def test_refuse_non_test_databases_ports_and_small_samples_before_io(self):
        with patch("subprocess.check_output") as query:
            for name, port, samples in (("histmersion", 18080, 20), ("one_test", 5432, 20), ("one_test", 55473, 20), ("one_test", 55573, 20), ("one_test", 18080, 19), ("one_test", 18080, 1001)):
                with self.assertRaises(ValueError):
                    self.tool["benchmark"]("unused", name, port, samples)
            query.assert_not_called()

    def test_p95_is_per_card_kind_and_does_not_hide_hovers_behind_many_tiles(self):
        cases = [{"case": f"tile-{n}", "cold": {"milliseconds": 1}, "warm_samples": [1] * 20} for n in range(100)]
        cases += [{"case": f"place-hover-{n}", "cold": {"milliseconds": 150 if n > 17 else 5}, "warm_samples": [2] * 20} for n in range(20)]
        result = self.tool["summarized"](cases)
        self.assertEqual(result["tiles"]["cold"]["p95_ms"], 1)
        self.assertEqual(result["place-hover"]["cold"]["p95_ms"], 150)
        self.assertEqual(result["place-hover"]["cold"]["max_ms"], 150)

    def test_freshness_refuses_a_process_that_already_read_sql(self):
        selected = {kind: list(range(20)) for kind in ("place", "event", "source")}
        with patch.dict(self.tool["benchmark"].__globals__, {"inputs": lambda *_: selected, "require_server": lambda *_: None, "restore_settings": lambda *_: {}}), patch.dict(self.tool["READ"], {"metrics": lambda _: [1, 0, 0, 0, 0, 0, 0]}):
            with self.assertRaisesRegex(ValueError, "fresh process"):
                self.tool["benchmark"]("unused", "one_test", 18080, 20)

    def test_rounding_cannot_turn_a_budget_miss_into_acceptance(self):
        cases = [{"case": f"source-card-{n}", "cold": {"milliseconds": 100.0001}, "warm_samples": [100] * 20} for n in range(20)]
        result = self.tool["summarized"](cases)["source-card"]
        self.assertEqual(result["cold"]["p95_ms"], 100)
        self.assertFalse(result["cold"]["p95_within_100ms"])
        self.assertTrue(result["warm"]["p95_within_100ms"])

    def test_twenty_distinct_targets_are_required_for_each_card_kind(self):
        selected = {"place": list(range(20)), "event": list(range(19)), "source": list(range(20))}
        with patch.dict(self.tool["benchmark"].__globals__, {"inputs": lambda *_: selected, "require_server": lambda *_: None, "restore_settings": lambda *_: {}}):
            with self.assertRaisesRegex(ValueError, "twenty distinct"):
                self.tool["benchmark"]("unused", "one_test", 18080, 20)

    def test_profile_launcher_keeps_master_unchanged(self):
        tool = runpy.run_path(str(Path(__file__).resolve().parents[1] / "media-restored-serve.py"))
        with patch("subprocess.Popen") as launch:
            with self.assertRaisesRegex(ValueError, "only on next"):
                tool["serve"]("master", "one_test", profile=True)
            launch.assert_not_called()

    def test_measurements_require_production_restore_settings(self):
        expected = {"random_page_cost": "1.1", "plan_cache_mode": "force_custom_plan"}
        with patch.dict(self.tool["restore_settings"].__globals__, {"sql": lambda *_: json.dumps(expected)}):
            self.assertEqual(self.tool["restore_settings"]("unused", "one_test"), expected)
        for settings in ({"random_page_cost": "4", "plan_cache_mode": "auto"}, dict(expected, plan_cache_mode="auto"), dict(expected, random_page_cost="4"), {}):
            with patch.dict(self.tool["restore_settings"].__globals__, {"sql": lambda *_: json.dumps(settings)}):
                with self.assertRaisesRegex(ValueError, "production restore finalization"):
                    self.tool["restore_settings"]("unused", "one_test")

    def test_unfinalized_copy_is_refused_before_target_reads(self):
        with patch.dict(self.tool["benchmark"].__globals__, {"require_server": lambda *_: None, "sql": lambda *_: '{"random_page_cost":"4","plan_cache_mode":"auto"}'}) as scope, patch.dict(self.tool["READ"], {"metrics": lambda _: self.fail("metrics read before restore validation")}):
            with patch.dict(scope, {"inputs": lambda *_: self.fail("targets read before restore validation")}):
                with self.assertRaisesRegex(ValueError, "production restore finalization"):
                    self.tool["benchmark"]("unused", "one_test", 18080, 20)

    def test_http_and_sql_cannot_use_different_copies(self):
        with patch("urllib.request.urlopen", return_value=io.BytesIO(b"other_test")):
            with self.assertRaisesRegex(ValueError, "same restored copy"):
                self.tool["require_server"]("one_test", 18080)

    def test_audit_repetitions_are_bounded_before_io(self):
        with patch("subprocess.check_output") as query:
            for count in (0, 21):
                with self.assertRaisesRegex(ValueError, "one to twenty"):
                    self.tool["stress"]("unused", "one_test", 18080, 20, audits=count)
            query.assert_not_called()

    def test_a_reused_process_cannot_pass_cold_acceptance(self):
        result = {"fresh_process": True, "cold_p95_within_100ms": True, "warm_p95_within_100ms": True}
        self.assertTrue(self.tool["accepted"](result))
        for field in result:
            self.assertFalse(self.tool["accepted"](dict(result, **{field: False})))

    def test_query_profile_rejects_impossible_counters_and_keeps_units(self):
        with patch("urllib.request.urlopen", return_value=io.BytesIO(b"site\t2\t6000000\t4000000\n")):
            self.assertEqual(self.tool["query_sites"](18080), [{"site": "site", "calls": 2, "total_ms": 6.0, "max_ms": 4.0}])
        for row in (b"site\t0\t1\t1", b"site\t1\t1\t2", b"site\t1\t1\t-1"):
            with patch("urllib.request.urlopen", return_value=io.BytesIO(row)):
                with self.assertRaises(ValueError):
                    self.tool["query_sites"](18080)

    def test_overlap_permits_asset_metadata_changes_but_keeps_other_rows_and_byte_sizes(self):
        before = {"assets": {"sha256": "before", "rows": 3, "byte_totals": {"bytes": 100}}, "asset_links": {"sha256": "links", "rows": 5}}
        after = dict(before, assets=dict(before["assets"], sha256="after"))
        self.assertFalse(self.tool["audit_unchanged"](after, before))
        self.assertTrue(self.tool["audit_unchanged"](after, before, stable=False))
        for changed in (dict(after, assets=dict(after["assets"], rows=4)), dict(after, assets=dict(after["assets"], byte_totals={"bytes": 101})), dict(after, asset_links={"sha256": "changed", "rows": 5})):
            self.assertFalse(self.tool["audit_unchanged"](changed, before, stable=False))


if __name__ == "__main__":
    unittest.main()
