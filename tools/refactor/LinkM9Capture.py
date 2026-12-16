import argparse
import importlib.util
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
BASE = ROOT / "modules/server/src/test/resources/oracle/m9/capture"
OUTPUT = BASE.parent / "evidence.json"


def load(name):
    spec = importlib.util.spec_from_file_location(name, Path(__file__).with_name(name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def reference(root, event):
    return f"m9/capture/{root}scenario.json#event={event['index']}"


def links(scenarios, ledger):
    owned = {(row["answer"], row["test"]): row for row in ledger}
    captures, operations, observed = [], [], set()
    for root, scenario in scenarios:
        for captured in scenario["report"].get("captured", []):
            key = captured["answer"], captured["test"]
            if key not in owned or key in observed:
                raise ValueError("capture has an unowned or duplicate frozen section")
            observed.add(key)
            suite = Path(captured["answer"]).stem
            events = [row for row in scenario["records"] + scenario["states"]
                      if row["suite"] == suite and row["test"] == captured["test"]]
            if not any(row["kind"] == "transcript" and row["raw_sha256"] == captured["artifact"] for row in events):
                raise ValueError("captured section has no matching transcript artifact")
            captures.append(dict(answer=key[0], test=key[1], owner=owned[key]["owner"], state="notYet",
                                 capture="partial" if captured["passing"] else "drift",
                                 comparison="matches" if captured["passing"] else "differs", root=root,
                                 requests=[reference(root, row) for row in events if row["kind"] in {"model-request", "http", "operation"}],
                                 events=[reference(root, row) for row in events],
                                 artifacts=sorted({row["raw_sha256"] for row in events})))
        events = [row for row in scenario["records"] if row["kind"] == "operation"]
        if events:
            operations.append(dict(root=root, owner="S2", state="notYet",
                                   requests=[reference(root, row) for row in events],
                                   artifacts=[row["raw_sha256"] for row in events]))
    return dict(master=load("CopyM9Oracles").PIN, captures=captures, operations=operations)


def run(paths, check):
    capture = load("CompactM9Capture")
    original = load("CopyM9Oracles")
    scenarios = []
    for path in paths:
        path = path.resolve()
        if not path.is_relative_to(BASE):
            raise ValueError("capture links require the declared resource root")
        root = "" if path == BASE else path.relative_to(BASE).as_posix() + "/"
        scenario, _ = capture.verified(path)
        scenarios.append((root, scenario))
    result = original.encoded(links(scenarios, original.generated()[2]))
    if check:
        if OUTPUT.read_bytes() != result:
            raise ValueError("M9 executable capture links differ")
    else:
        OUTPUT.write_bytes(result)
    print(f"M9: linked {len(scenarios)} compact scenarios without promoting implementation states")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--scene", type=Path, action="append", required=True)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    run(args.scene, args.check)
