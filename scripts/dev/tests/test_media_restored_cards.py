import json
from pathlib import Path
import runpy
import types
import unittest
from unittest.mock import patch


class MediaRestoredCards(unittest.TestCase):
    def setUp(self):
        root = Path(__file__).resolve().parents[3]
        self.tool = runpy.run_path(str(root / "scripts/dev/media-restored-cards.py"))

    def test_card_comparison_keeps_all_picture_fields_and_array_order(self):
        pictures = [{"uid": "first", "role": "cover", "credit": "first credit"}, {"uid": "second", "role": "illustration", "license": "CC0"}]
        self.assertEqual(self.tool["card"]("/api/places/place", json.dumps({"media": pictures})), pictures)
        self.assertEqual(self.tool["card"]("/api/sources/source", json.dumps({"illustration": pictures[0]})), pictures[0])
        self.assertNotEqual(self.tool["card"]("/api/events/event", json.dumps({"media": list(reversed(pictures))})), pictures)
        with self.assertRaises(KeyError):
            self.tool["card"]("/api/places/place", b"{}")

    def test_density_paths_cover_cards_zoom_filters_and_encoded_references(self):
        inputs = {"place": ["place/with space"], "event": ["event"], "source": ["source"], "dense": [{"lon": 34.6, "lat": 40.0, "n": 1000}], "providers": ["commons"], "licences": ["CC BY 4.0"]}
        paths = dict(self.tool["paths"](inputs))
        self.assertEqual(paths["place-card-0"], "/api/places/place%2Fwith%20space")
        self.assertEqual(paths["place-hover-0"], "/api/places/place%2Fwith%20space?counts=true")
        self.assertIn("/api/tiles/media/0/0/0", paths.values())
        self.assertTrue(any("/11/" in path for path in paths.values()))
        self.assertTrue(any("from=-1600&to=-1200" in path for path in paths.values()))
        self.assertTrue(any("license=CC+BY+4.0" in path for path in paths.values()))
        self.assertTrue(any("provider=commons" in path for path in paths.values()))
        self.assertEqual(len(paths), len(set(paths)))

    def test_equivalence_does_not_accept_a_latency_failure(self):
        accepted = self.tool["READ"]["accepted"]
        self.assertFalse(accepted({"same": True, "within_100ms": False}))
        self.assertFalse(accepted({"same": False, "within_100ms": True}))
        self.assertTrue(accepted({"same": True, "within_100ms": True}))

    def test_concurrent_proof_rejects_non_test_databases_and_database_ports(self):
        with patch("subprocess.check_output") as query:
            for database, port in (("histmersion", 18080), ("example_test", 5432), ("example_test", 55473), ("example_test", 55573)):
                args = types.SimpleNamespace(database=database, next_database="other_test", master_port=port, next_port=18081)
                with self.assertRaises(ValueError):
                    self.tool["mutations"](args)
            query.assert_not_called()


if __name__ == "__main__":
    unittest.main()
