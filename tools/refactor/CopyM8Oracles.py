import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess


PIN = "4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21"
BASE = "3e23bbf55a464d437abbd38139346c40257e6809"
SERVER = "modules/server/src/test/resources/oracle/"
LIBRARY = "modules/library/infra/src/test/resources/oracle/"
ANSWERS = (
    *(f"data/{name}.txt" for name in ("backup", "bundle", "import", "merge", "lint", "notes", "storage")),
    "data-tree.txt", "alias-tables.txt", "job-kinds.txt", "registries/data.txt",
    "library/exchange.txt", "research/exchange.txt", "catalogue/exchange.txt", "catalogue/data.txt",
    "media/exchange.txt", "merge/plans.txt", "library/lint.txt", "research/lint.txt",
    "research/links.txt", "research/articles.txt", "media/pictures.txt",
)
PAYLOAD_COMMENTS = (
    "# resolutions for bundle ",
    "# left = this collection ",
    "# Use with: ",
)
OWNER = {"library": "S5a", "catalogue": "S5b", "research": "S5c", "media": "S5d"}


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def git(root, *arguments):
    return subprocess.check_output(["git", "-C", str(root), *arguments])


def source_path(answer):
    root = "modules/core/src/test/resources/oracle/" if answer == "merge/plans.txt" else SERVER
    return root + answer


def resource_path(answer):
    return (LIBRARY if answer == "library/lint.txt" else SERVER) + answer


def boundaries(answer, data):
    lines = data.decode("utf-8").splitlines(keepends=True)
    found = []
    for index, line in enumerate(lines):
        heading = line.rstrip("\n")
        if heading.startswith(PAYLOAD_COMMENTS):
            continue
        if answer in ("registries/data.txt", "alias-tables.txt", "job-kinds.txt", "data-tree.txt"):
            selected = bool(heading)
        else:
            selected = heading.startswith(("# ", "== ", "=== ", "-- ")) or bool(
                re.fullmatch(r"## \w+ \d+ rows(?:, [0-9a-f]+)?", heading)
            )
        if selected:
            found.append((index, heading))
    if not found or found[0][0] != 0:
        found.insert(0, (0, "<document>"))
    return [
        (start + 1, heading, "".join(lines[start:end]).encode("utf-8"))
        for (start, heading), end in zip(found, [index for index, _ in found[1:]] + [len(lines)])
    ]


def assignment(answer, heading, parent):
    if answer == "merge/plans.txt":
        return "S6", "S1,S5a,S5b,S5c,S5d,S5e", "planner"
    if answer in ("registries/data.txt", "alias-tables.txt", "job-kinds.txt", "data-tree.txt"):
        return "S1", "S2,S3,S5a,S5b,S5c,S5d,S5e,S9,S10,S12,S13", "ownership"
    area = answer.split("/")[0]
    if answer == "data/backup.txt":
        return ("S2" if parent == "# backups" else "S3"), "S1", "process"
    if answer.endswith("/lint.txt") or parent == "# lint":
        return "S11", "S1,S5a,S5b,S5c,S5d", "check"
    if answer == "data/notes.txt" or "notes" in parent:
        return "S10", "S1,S5a,S5c,S5e", "file"
    if answer == "data/storage.txt":
        return "S12", "S1", "figures"
    if answer == "media/pictures.txt":
        return "S11", "M7,S5d", "supporting"
    if answer in ("research/articles.txt", "research/links.txt") and not answer.endswith("exchange.txt"):
        return "S10", "M5,S5c", "supporting"
    if answer == "data/import.txt":
        return "S8", "S1,S4,S5a,S5b,S5c,S5d,S5e", "table" if heading.startswith("## ") else "import"
    combined = parent + " " + heading
    if "resolution" in combined or "session" in combined:
        return "S7", "S1,S4,S5a,S5b,S5c,S5d,S5e,S6", "resolution"
    if "plan" in combined:
        return "S6", "S1,S4,S5a,S5b,S5c,S5d,S5e", "plan"
    if any(word in combined for word in ("applied", "merges", "the merge", "ledger", "home's rows")):
        return "S9", "S1,S2,S4,S5a,S5b,S5c,S5d,S5e,S6,S7,S8", "table" if heading.startswith("## ") else "apply"
    if any(word in combined for word in ("imported", "copy's rows", "its rows")):
        return "S8", f"S1,S4,{OWNER.get(area, 'S5e')}", "table" if heading.startswith("## ") else "import"
    if "lib's rows" in combined:
        return "S9", "S5c,S6,S7,S8", "table"
    if heading.startswith("== ") and any(word in heading for word in ("manifest.json", "entities/", "blob")):
        return "S4", "S1,S5a,S5b,S5c,S5d,S5e", "archive"
    if answer == "data/bundle.txt" or any(word in combined for word in ("entries", "whole", "since the shared")):
        return "S4", "S1,S5a,S5b,S5c,S5d,S5e", "export"
    if area in OWNER:
        return OWNER[area], "S1", "mutation"
    raise ValueError(f"unassigned section: {answer}: {heading}")


def ledger(answer, data):
    parent = ""
    entries = []
    for line, heading, block in boundaries(answer, data):
        if heading.startswith("# "):
            parent = heading
        owner, dependencies, kind = assignment(answer, heading, parent)
        entries.append(dict(id=f"{answer}:{line}", answer=answer, line=line, heading=heading,
                            kind=kind, owner=owner, dependencies=dependencies.split(","),
                            sha256=sha256(block), status="notYet", artifacts=[]))
    return entries


def generated(root):
    manifest = []
    entries = []
    contents = {}
    for answer in ANSWERS:
        source = source_path(answer)
        resource = resource_path(answer)
        data = git(root, "show", f"{PIN}:{source}")
        previous = subprocess.run(["git", "-C", str(root), "cat-file", "-e", f"{BASE}:{resource}"],
                                  stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        existing = previous.returncode == 0
        if existing and git(root, "show", f"{BASE}:{resource}") != data:
            raise ValueError(f"existing fixture differs from pinned master: {resource}")
        manifest.append(dict(answer=answer, source=source, resource=resource, sha256=sha256(data),
                             lines=len(data.splitlines()), existing=existing))
        entries.extend(ledger(answer, data))
        contents[resource] = data
    destination = SERVER + "m8/"
    contents[destination + "answers.json"] = (json.dumps(dict(master=PIN, base=BASE, answers=manifest),
                                                        indent=2, sort_keys=True) + "\n").encode()
    contents[destination + "ledger.jsonl"] = "".join(json.dumps(row, sort_keys=True) + "\n" for row in entries).encode()
    return contents, manifest, entries


def run(root, check):
    contents, manifest, entries = generated(root)
    for name, data in contents.items():
        path = root / name
        if check:
            if not path.is_file() or path.read_bytes() != data:
                raise ValueError(f"M8 fixture differs: {name}")
        elif path.exists():
            if path.read_bytes() != data:
                raise ValueError(f"refusing to overwrite an existing fixture: {name}")
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
    print(f"{'Checked' if check else 'Copied'} {len(manifest)} pinned answers; "
          f"{sum(row['existing'] for row in manifest)} existing fixtures retained; {len(entries)} ledger sections")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--check", action="store_true")
    options = parser.parse_args()
    run(Path(__file__).resolve().parents[2], options.check)
