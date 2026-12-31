import hashlib
import json
from pathlib import Path
import subprocess
import xml.etree.ElementTree as ET


MASTER = "4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21"
NAMES = ("covers", "exchange", "imports", "licences", "pictures")
SOURCE = "modules/server/util/src/test/resources/oracle/media"


def answers(root):
    return {
        name: subprocess.check_output(["git", "-C", str(root), "show", f"{MASTER}:{SOURCE}/{name}.txt"])
        for name in NAMES
    }


def install(root):
    directory = root / SOURCE
    data = answers(root)
    for name, body in data.items():
        destination = directory / f"{name}.txt"
        if destination.exists() and destination.read_bytes() != body:
            raise ValueError(f"refusing to replace a different original answer: {name}")
    directory.mkdir(parents=True, exist_ok=True)
    for name, body in data.items():
        (directory / f"{name}.txt").write_bytes(body)
    manifest = {
        "master": MASTER,
        "source": SOURCE,
        "answers": {
            f"{name}.txt": {"bytes": len(body), "sha256": hashlib.sha256(body).hexdigest()}
            for name, body in data.items()
        },
    }
    (directory / "answer-provenance.json").write_text(json.dumps(manifest, indent=2, sort_keys=True) + "\n")


def verify(root):
    directory = root / SOURCE
    manifest = json.loads((directory / "answer-provenance.json").read_text())
    if manifest["master"] != MASTER or manifest["source"] != SOURCE:
        raise ValueError("unexpected original answer provenance")
    data = answers(root)
    if set(manifest["answers"]) != {f"{name}.txt" for name in NAMES}:
        raise ValueError("the original answer inventory differs")
    for name, body in data.items():
        recorded = (directory / f"{name}.txt").read_bytes()
        entry = manifest["answers"][f"{name}.txt"]
        if recorded != body or entry != {"bytes": len(body), "sha256": hashlib.sha256(body).hexdigest()}:
            raise ValueError(f"the original answer or its digest changed: {name}")
    execution = directory / "master-run-provenance.json"
    if execution.exists():
        run = json.loads(execution.read_text())
        if (run["master"] != MASTER or run["suite"] != "com.histmersion.server.MediaOracleSuite"
                or run["counts"] != {"tests": 4, "errors": 0, "failures": 0, "skipped": 0}
                or run["answers"] != manifest["answers"] or run["runtime"]["java.awt.headless"] != "true"):
            raise ValueError("unexpected pinned-master execution provenance")
    print("all five media answers match the pinned master byte for byte")


def record_master(root, tree, log):
    tree = Path(tree)
    revision = subprocess.check_output(["git", "-C", str(tree), "rev-parse", "HEAD"], text=True).strip()
    dirty = subprocess.check_output(["git", "-C", str(tree), "status", "--porcelain"], text=True)
    if revision != MASTER or dirty:
        raise ValueError("master evidence requires a clean checkout of the exact pin")
    for name, body in answers(root).items():
        if (tree / SOURCE / f"{name}.txt").read_bytes() != body:
            raise ValueError(f"the master's original answer changed: {name}")
    reports = list((tree / "target/out").glob("jvm/*/histmersion-server/test-reports/TEST-com.histmersion.server.MediaOracleSuite.xml"))
    if len(reports) != 1:
        raise ValueError("expected one pinned-master media oracle JUnit report")
    report = ET.parse(reports[0]).getroot()
    counts = {key: int(report.attrib[key]) for key in ("tests", "errors", "failures", "skipped")}
    if counts != {"tests": 4, "errors": 0, "failures": 0, "skipped": 0}:
        raise ValueError("the pinned-master suite did not pass all four scenarios")
    properties = {entry.attrib["name"]: entry.attrib["value"] for entry in report.findall("properties/property")}
    if properties.get("java.awt.headless") != "true":
        raise ValueError("expected the reproducible headless image fixture environment")
    runtime = {key: properties[key] for key in ("java.version", "java.vendor", "java.vm.name", "java.awt.headless", "os.arch", "os.name")}
    output = Path(log).read_bytes()
    if b"[success] elapsed time:" not in output or b"cached 0" not in output:
        raise ValueError("expected an uncached successful sbt execution log")
    provenance = {
        "master": MASTER,
        "suite": "com.histmersion.server.MediaOracleSuite",
        "counts": counts,
        "runtime": runtime,
        "junit_sha256": hashlib.sha256(reports[0].read_bytes()).hexdigest(),
        "log_sha256": hashlib.sha256(output).hexdigest(),
        "answers": json.loads((root / SOURCE / "answer-provenance.json").read_text())["answers"],
    }
    (root / SOURCE / "master-run-provenance.json").write_text(json.dumps(provenance, indent=2, sort_keys=True) + "\n")
    print("pinned master media oracle: 4 passed, 0 failed, 0 skipped")


if __name__ == "__main__":
    import sys

    root = Path(__file__).resolve().parents[2]
    if sys.argv[1:] == ["--install"]:
        install(root)
    elif len(sys.argv) == 4 and sys.argv[1] == "--record-master":
        record_master(root, sys.argv[2], sys.argv[3])
    elif sys.argv[1:] != ["--verify"]:
        raise SystemExit("usage: media-oracle-answers.py --install|--verify|--record-master TREE LOG")
    verify(root)
