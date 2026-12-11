import argparse
import json
from pathlib import Path
import subprocess


REFERENCE = "097d9e7d49180b4add395f3e21a9276f6ea7ffd6"
EMPTY = "  data {\n    credits = []\n  }"


def credits(reference):
    revision = subprocess.check_output(["git", "-C", str(reference), "rev-parse", "HEAD"], text=True).strip()
    if revision != REFERENCE:
        raise ValueError(f"reference checkout must be {REFERENCE}, found {revision}")
    dirty = subprocess.check_output(
        ["git", "-C", str(reference), "status", "--porcelain", "--untracked-files=no"], text=True
    )
    if dirty:
        raise ValueError("the reference checkout has tracked changes")
    source = reference / "modules/server/src/test/resources/oracle/acquisition/licence.txt"
    lines = source.read_text(encoding="utf-8").splitlines()
    start = lines.index("== the datasets' credits") + 1
    found = []
    for line in lines[start:]:
        if line.startswith("== "):
            break
        if not line:
            continue
        fields = line.split(" | ")
        if len(fields) != 7 or fields[6] not in ("true", "false"):
            raise ValueError(f"unexpected dataset record: {line}")
        name, used_for, licence, licence_url, credit, url, on_map = fields
        found.append({
            "name": name,
            "used-for": used_for,
            "licence": licence,
            "licence-url": None if licence_url == "-" else licence_url,
            "credit": credit,
            "url": url,
            "on-map": on_map == "true",
        })
    if len(found) != 17:
        raise ValueError(f"expected 17 original datasets, found {len(found)}")
    return found


def write(reference, output):
    if output.is_relative_to(reference):
        raise ValueError("the output must be outside the reference checkout")
    entries = credits(reference)
    records = json.dumps(entries, ensure_ascii=False, indent=2).replace("\n", "\n    ")
    block = "  data {\n    credits = " + records + "\n  }"
    content = output.read_text(encoding="utf-8")
    if block in content:
        print("The original dataset credits are already present")
        return
    if content.count(EMPTY) != 1:
        raise ValueError("the data credits must match the empty baseline or the generated original records")
    output.write_text(content.replace(EMPTY, block), encoding="utf-8")
    print(f"Retained all seven fields of {len(entries)} original dataset credits in reference.conf")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--reference-checkout", type=Path, required=True)
    parser.add_argument(
        "--output", type=Path,
        default=Path(__file__).resolve().parents[2] /
        "modules/util/settings/config/src/main/resources/reference.conf"
    )
    arguments = parser.parse_args()
    write(arguments.reference_checkout.resolve(), arguments.output.resolve())


if __name__ == "__main__":
    main()
