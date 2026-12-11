import argparse
import hashlib
from pathlib import Path
import subprocess


REFERENCE = "097d9e7d49180b4add395f3e21a9276f6ea7ffd6"


def copy(reference, output):
    revision = subprocess.check_output(["git", "-C", str(reference), "rev-parse", "HEAD"], text=True).strip()
    if revision != REFERENCE:
        raise ValueError(f"reference checkout must be {REFERENCE}, found {revision}")
    dirty = subprocess.check_output(
        ["git", "-C", str(reference), "status", "--porcelain", "--untracked-files=no"], text=True
    )
    if dirty:
        raise ValueError("the reference checkout has tracked changes")
    source = reference / "modules/server/src/test/resources/oracle/job-kinds.txt"
    content = source.read_bytes()
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_bytes(content)
    print(f"Copied the complete original job-kind record: {len(content)} bytes, SHA-256 {hashlib.sha256(content).hexdigest()}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--reference-checkout", type=Path, required=True)
    parser.add_argument(
        "--output", type=Path,
        default=Path(__file__).resolve().parents[2] /
        "modules/server/src/test/resources/oracle/basemap/master-job-kinds.txt"
    )
    arguments = parser.parse_args()
    copy(arguments.reference_checkout.resolve(), arguments.output.resolve())


if __name__ == "__main__":
    main()
