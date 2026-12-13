import hashlib
import json
from pathlib import Path
import subprocess


MASTER = "4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21"
NAMES = ("covers", "exchange", "imports", "licences", "pictures")
SOURCE = "modules/server/src/test/resources/oracle/media"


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
    print("all five media answers match the pinned master byte for byte")


if __name__ == "__main__":
    import sys

    root = Path(__file__).resolve().parents[2]
    if sys.argv[1:] == ["--install"]:
        install(root)
    elif sys.argv[1:] != ["--verify"]:
        raise SystemExit("usage: media-oracle-answers.py --install|--verify")
    verify(root)
