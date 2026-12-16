import importlib.util
from pathlib import Path
import unittest


SPEC = importlib.util.spec_from_file_location("link_m9", Path(__file__).resolve().parents[1] / "LinkM9Capture.py")
M9 = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(M9)


class LinkM9CaptureTest(unittest.TestCase):
    def test_drift_links_the_actual_events_without_claiming_implementation_equivalence(self):
        ledger = [dict(answer="automation/runs/Fixture.txt", test="one", owner="S9")]
        event = dict(suite="Fixture", test="one", index=1, kind="transcript", raw_sha256="recorded")
        request = event | dict(index=0, kind="model-request", raw_sha256="request")
        scenario = dict(records=[request, event], states=[], report=dict(captured=[
            dict(answer=ledger[0]["answer"], test="one", passing=False, artifact="recorded")]))
        result = M9.links([("", scenario)], ledger)["captures"][0]
        self.assertEqual(result["state"], "notYet")
        self.assertEqual(result["capture"], "drift")
        self.assertEqual(result["requests"], ["m9/capture/scenario.json#event=0"])
        self.assertEqual(set(result["artifacts"]), {"request", "recorded"})
        with self.assertRaises(ValueError):
            M9.links([("", scenario), ("other/", scenario)], ledger)
        with self.assertRaises(ValueError):
            M9.links([("", scenario)], [])


if __name__ == "__main__":
    unittest.main()
