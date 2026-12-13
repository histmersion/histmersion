import hashlib
import json
from pathlib import Path
import runpy
import subprocess
import sys
import xml.etree.ElementTree as ET


MASTER = "4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21"
SUITE = "com.histmersion.server.MediaOracleSuite"
COUNTS = {"tests": 4, "errors": 0, "failures": 0, "skipped": 0}


def sha256(value):
    return hashlib.sha256(value).hexdigest()


def artifacts(directory):
    names = {"captures.jsonl"}
    for line in (directory / "captures.jsonl").read_text().splitlines():
        entry = json.loads(line)
        for artifact in (entry["checkpoint"], entry["request"]["body"], entry["response"]["body"]):
            name = artifact["file"]
            if Path(name).name != name or name in {".", ".."}:
                raise ValueError("a capture artifact must be a relative filename")
            names.add(name)
    return sorted(names)


def evidence(root, captured):
    tree = root / "target/m7-media-master"
    revision = subprocess.check_output(["git", "-C", str(tree), "rev-parse", "HEAD"], text=True).strip()
    if revision != MASTER:
        raise ValueError("capture evidence is not from the pinned master")
    patch = root / "scripts/dev/media-oracle-fixture.patch"
    changed = subprocess.check_output(["git", "-C", str(tree), "status", "--porcelain"], text=True)
    diff = subprocess.check_output(["git", "-C", str(tree), "diff", "--no-color"])
    if (changed != " M modules/server/src/test/scala/com/histmersion/server/MediaOracleSuite.scala\n"
            or diff != patch.read_bytes()):
        raise ValueError("the fixture checkout differs from the committed capture patch")
    reports = list((tree / "target/out").glob(f"jvm/*/histmersion-server/test-reports/TEST-{SUITE}.xml"))
    if len(reports) != 1:
        raise ValueError("expected one original media oracle JUnit report")
    report = ET.parse(reports[0]).getroot()
    counts = {key: int(report.attrib[key]) for key in COUNTS}
    if counts != COUNTS:
        raise ValueError("all four original media scenarios must pass without skips")
    properties = {entry.attrib["name"]: entry.attrib["value"] for entry in report.findall("properties/property")}
    if properties.get("java.awt.headless") != "true":
        raise ValueError("the capture needs its reproducible headless image environment")
    log = (captured / "run.log").read_bytes()
    if b"[success] elapsed time:" not in log or b"cached 0" not in log:
        raise ValueError("the capture needs its successful uncached execution log")
    answers = runpy.run_path(str(root / "scripts/dev/media-oracle-answers.py"))
    answers["verify"](root)
    for name, body in answers["answers"](root).items():
        if (tree / answers["SOURCE"] / f"{name}.txt").read_bytes() != body:
            raise ValueError("the master fixture changed an original answer")
    return {
        "master": MASTER,
        "suite": SUITE,
        "counts": counts,
        "runtime": {key: properties[key] for key in ("java.version", "java.vendor", "java.vm.name", "java.awt.headless", "os.arch", "os.name")},
        "coverage": "http exchanges and generated pre-request SQL checkpoints",
        "capture_patch_sha256": sha256(patch.read_bytes()),
        "capture_tool_sha256": sha256((root / "scripts/dev/media-oracle-capture.py").read_bytes()),
        "junit_sha256": sha256(reports[0].read_bytes()),
        "log_sha256": sha256(log),
    }


def install(root, captured):
    captured = Path(captured).resolve()
    capture = runpy.run_path(str(root / "scripts/dev/media-oracle-capture.py"))
    capture["verify"](captured)
    provenance = evidence(root, captured)
    names = artifacts(captured)
    provenance["artifacts"] = {
        name: {"sha256": sha256((captured / name).read_bytes()), "bytes": (captured / name).stat().st_size}
        for name in names
    }
    destination = root / "modules/server/src/test/resources/oracle/media/http"
    data = {name: (captured / name).read_bytes() for name in names}
    data["provenance.json"] = (json.dumps(provenance, indent=2, sort_keys=True) + "\n").encode()
    for name, value in data.items():
        path = destination / name
        if path.exists() and path.read_bytes() != value:
            raise ValueError(f"refusing to replace different supporting evidence: {name}")
    destination.mkdir(parents=True, exist_ok=True)
    for name, value in data.items():
        (destination / name).write_bytes(value)
    verify(root)


def verify(root):
    directory = root / "modules/server/src/test/resources/oracle/media/http"
    provenance = json.loads((directory / "provenance.json").read_text())
    if provenance["master"] != MASTER or provenance["suite"] != SUITE or provenance["counts"] != COUNTS:
        raise ValueError("unexpected media HTTP capture provenance")
    if set(artifacts(directory)) != set(provenance["artifacts"]):
        raise ValueError("the supporting artifact inventory differs")
    if {path.name for path in directory.iterdir()} != set(provenance["artifacts"]) | {"provenance.json"}:
        raise ValueError("the supporting fixture directory has unlisted files")
    for name, recorded in provenance["artifacts"].items():
        value = (directory / name).read_bytes()
        if recorded != {"sha256": sha256(value), "bytes": len(value)}:
            raise ValueError(f"a supporting artifact changed: {name}")
    runpy.run_path(str(root / "scripts/dev/media-oracle-capture.py"))["verify"](directory)


if __name__ == "__main__":
    root = Path(__file__).resolve().parents[2]
    if len(sys.argv) == 3 and sys.argv[1] == "--install":
        install(root, sys.argv[2])
    elif sys.argv[1:] == ["--verify"]:
        verify(root)
    else:
        raise SystemExit("usage: media-oracle-fixtures.py --install CAPTURE_DIRECTORY|--verify")
