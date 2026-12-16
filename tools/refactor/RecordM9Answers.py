import argparse
import importlib.util
import json
from pathlib import Path
import re


ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("m9_capture", ROOT / "scripts/dev/m9-oracle-capture.py")
CAPTURE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(CAPTURE)


def answers(events, ledger):
    expected = {(row["suite"], row["test"]) for row in ledger if row["answer"].startswith("automation/runs/")}
    expected |= {(Path(source).stem, name) for source, _, _, name in CAPTURE.tool("CopyM9Oracles").FRESH_TESTS}
    observed, output = set(), {}
    for event in events:
        if event["kind"] == "transcript":
            key = event["suite"], event["test"]
            if key not in expected or key in observed:
                raise ValueError("unexpected or duplicate captured test")
            observed.add(key)
            name = f"automation/runs/{key[0]}.txt"
            output.setdefault(name, []).append(f"=== {key[1]}\n{event['value'].strip()}\n")
        elif event["kind"] == "answer":
            prefix = {"AutomationOracleSuite": "automation/", "RegistrySnapshotSuite": "registries/",
                      "ContractSnapshotSuite": "contract/"}[event["suite"]]
            name = prefix + event["test"]
            if name in {row["answer"] for row in ledger}:
                if name in output:
                    raise ValueError("duplicate supporting answer")
                output[name] = [event["value"].rstrip("\n") + "\n"]
    if observed != expected:
        raise ValueError(f"missing current-master transcripts: {sorted(expected - observed)}")
    result = {name: ("\n".join(blocks) if name.startswith("automation/runs/") else "".join(blocks)).encode()
              for name, blocks in output.items()}
    if set(result) != {row["answer"] for row in ledger}:
        raise ValueError("missing supporting answers")
    for data in result.values():
        if re.search(rb"hmrt_[0-9a-fA-F]+", data):
            raise ValueError("refusing to write an unredacted capture run token")
    return result


def inventory(document, recorded):
    seen = set()
    lines = []
    for line in document.splitlines(keepends=True):
        match = re.fullmatch(r"\| `((?:oracle/automation/|oracle/registries/|contract/)[^`]+)` \| [\d,]+ \| `[0-9a-f]{64}` \| (?:\d+|—) \| notYet \|\n", line)
        if match:
            path = match[1]
            name = path.removeprefix("oracle/")
            if name in seen:
                raise ValueError("duplicate acceptance reference row")
            data = recorded[name]
            count = str(len(CAPTURE.tool("CopyM9Oracles").transcript_blocks(data))) if "/runs/" in name else "—"
            line = f"| `{path}` | {len(data.splitlines()):,} | `{CAPTURE.sha256(data)}` | {count} | notYet |\n"
            seen.add(name)
        lines.append(line)
    if seen != set(recorded):
        raise ValueError("acceptance reference table does not cover every answer exactly")
    return "".join(lines)


def run(source, check):
    source = CAPTURE.scratch(source)
    if json.loads((source / "exit.json").read_text())["exit"] != 0:
        raise ValueError("a failed master run cannot become the reference")
    copy = CAPTURE.tool("CopyM9Oracles")
    generated = answers(CAPTURE.events(source, {"transcript", "answer"}), copy.generated()[2])
    document_path = ROOT / "rewrite/m9/acceptance.md"
    document = document_path.read_text()
    expected = inventory(document, generated)
    for name, data in generated.items():
        path = ROOT / copy.OUTPUT / "frozen" / name
        if check:
            if path.read_bytes() != data:
                raise ValueError(f"current-master answer differs: {name}")
        else:
            path.write_bytes(data)
    decision = dict(master=CAPTURE.PIN, date="2026-12-16", owner="current master is the reference for M9",
                    run_blocks=194, original_blocks=191, additional_blocks=3,
                    redaction="REDACTED", answers=[dict(path=name, sha256=CAPTURE.sha256(data))
                                                   for name, data in sorted(generated.items())])
    path = ROOT / copy.OUTPUT / "reference-decision.json"
    if check:
        if json.loads(path.read_text()) != decision:
            raise ValueError("reference decision differs")
    else:
        path.write_bytes(copy.encoded(decision))
    if check:
        if document != expected:
            raise ValueError("acceptance reference hashes differ")
    else:
        document_path.write_text(expected)
    print("M9: all 191 original and three additional blocks recorded from current master")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    run(args.source, args.check)
