import argparse
import hashlib
from pathlib import Path
import subprocess


REFERENCE = "097d9e7d49180b4add395f3e21a9276f6ea7ffd6"
RECORDS = (
    ("registries/data.txt", "master-data-registry.txt"),
    ("data/storage.txt", "master-storage.txt"),
    ("acquisition/licence.txt", "master-acquisition-licence.txt"),
)


def copy(reference, output):
    revision = subprocess.check_output(["git", "-C", str(reference), "rev-parse", "HEAD"], text=True).strip()
    if revision != REFERENCE:
        raise ValueError(f"reference checkout must be {REFERENCE}, found {revision}")
    dirty = subprocess.check_output(
        ["git", "-C", str(reference), "status", "--porcelain", "--untracked-files=no"], text=True
    )
    if dirty:
        raise ValueError("the reference checkout has tracked changes")
    if output.is_relative_to(reference):
        raise ValueError("the output must be outside the reference checkout")
    output.mkdir(parents=True, exist_ok=True)
    for source, target in RECORDS:
        content = (reference / "modules/server/src/test/resources/oracle" / source).read_bytes()
        (output / target).write_bytes(content)
        print(f"Copied {source}: {len(content)} bytes, SHA-256 {hashlib.sha256(content).hexdigest()}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--reference-checkout", type=Path, required=True)
    parser.add_argument(
        "--output-dir", type=Path,
        default=Path(__file__).resolve().parents[2] / "modules/server/src/test/resources/oracle/basemap"
    )
    arguments = parser.parse_args()
    copy(arguments.reference_checkout.resolve(), arguments.output_dir.resolve())


if __name__ == "__main__":
    main()
