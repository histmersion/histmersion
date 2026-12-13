import argparse
import hashlib
import importlib.util
import json
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
DESTINATION = ROOT / "modules/server/src/test/resources/oracle/m8/capture"
PIN = "4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21"


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def verify(source):
    provenance = json.loads((source / "provenance.json").read_text())
    if provenance["master"] != PIN or provenance["port"] != 55473:
        raise ValueError("capture is not from pinned master on the isolated test cluster")
    for name, digest in provenance["artifacts"].items():
        if Path(name).name != name or (source / name).is_symlink():
            raise ValueError("capture artifact path escapes its directory")
        if sha256((source / name).read_bytes()) != digest:
            raise ValueError(f"capture artifact changed: {name}")
    expected = set(provenance["artifacts"]) | {"provenance.json"}
    if {path.name for path in source.iterdir()} != expected:
        raise ValueError("capture directory contains unmanifested artifacts")
    return provenance


def copy(source, destination, check):
    spec = importlib.util.spec_from_file_location("compact_m8", ROOT / "tools/refactor/CompactM8Capture.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    module.publish(source, destination, check)


def evidence(source, manifest):
    provenance = verify(source)
    suites = {}
    for line in (source / "captures.jsonl").read_text().splitlines():
        reference = json.loads(line)
        captured = json.loads((source / reference["file"]).read_bytes())
        suites.setdefault(captured["suite"], []).append(reference["sha256"])
    compared = {}
    for line in (source / "projections.jsonl").read_text().splitlines():
        projection = json.loads(line)
        if projection["kind"] == "answer":
            compared[(projection["suite"], projection["name"])] = projection["body"]["sha256"]
    records = {}
    for answer in manifest["answers"]:
        name = answer["answer"]
        if name.startswith("data/"):
            suite = "DataOracleSuite"
        elif name == "data-tree.txt":
            suite = "DataTreeOracleSuite"
        elif name == "merge/plans.txt":
            suite = "MergePlanOracleSuite"
        elif "/" in name:
            suite = name.split("/")[0].capitalize() + "OracleSuite"
        else:
            suite = ""
        observed = (suite, name.split("/")[-1]) in compared or name in ("data-tree.txt", "merge/plans.txt")
        projected = compared.get((suite, name.split("/")[-1]))
        if projected is not None and projected != answer["sha256"]:
            raise ValueError(f"captured comparison bytes differ from the immutable answer: {name}")
        references = suites.get(suite, []) if observed else []
        report_name = ("com.histmersion.domain." if suite == "MergePlanOracleSuite" else "com.histmersion.server.") + suite
        report = provenance["comparisons"].get(report_name) if observed else None
        records[name] = dict(answer=answer["sha256"], hashes=list(dict.fromkeys([answer["sha256"], *references])),
                             fixture_scope="suite" if references else "answer", original_comparison=report)
    return (json.dumps(records, indent=2, sort_keys=True) + "\n").encode()


def publish_evidence(source, destination, manifest, check):
    generated = evidence(source, manifest)
    if destination.exists():
        if destination.read_bytes() != generated:
            raise ValueError("refusing to replace existing M8 evidence links")
    elif check:
        raise ValueError("missing committed M8 evidence links")
    else:
        destination.write_bytes(generated)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--check", action="store_true")
    options = parser.parse_args()
    copy(options.source, DESTINATION, options.check)
    manifest = json.loads((DESTINATION.parent / "answers.json").read_text())
    publish_evidence(options.source, DESTINATION.parent / "evidence.json", manifest, options.check)
