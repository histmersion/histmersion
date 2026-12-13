import argparse
import hashlib
import json
from pathlib import Path


ROOT = "modules/server/src/test/resources/oracle"
OUTPUT = "modules/server/src/test/resources/oracle/m8/ownership.jsonl"
ANSWERS = ("registries/data.txt", "alias-tables.txt", "job-kinds.txt", "data-tree.txt")
ALIASES = {"source": "library", "article": "research", "event": "catalogue", "goal": "automation", "place": "catalogue"}
PRODUCERS = {
    "ingest": "library", "reocr": "library", "init": "server", "merge-apply": "util.data",
    "vacuum": "util.data", "agent": "automation", "acquire_recheck": "library",
    "basemap-fetch": "util.basemap", "places-fetch": "catalogue", "places-hierarchy": "catalogue",
    "events-import": "catalogue", "events-candidates": "catalogue", "events-rederive": "catalogue",
    "site-types": "catalogue", "media-import": "media", "media-covers": "media", "unknown": "util.jobs",
}
FILES = (
    ("acquire-spool/", "library", "Spool"),
    ("basemap/", "catalogue", "Basemap"),
    ("config/", "util.settings", "UserConfig"),
    ("data/logs/", "util.log", "Logs"),
    ("data/", "server", "DataDirectory"),
    ("spool/", "library", "IngestOriginals"),
)


def digest(content):
    return hashlib.sha256(content).hexdigest()


def declarations(text):
    records = {}
    tables = {}
    owner = None
    for line in text.splitlines():
        if line.startswith("owner "):
            owner = line.removeprefix("owner ")
        elif line.startswith("  tables\t"):
            for table in line.split("\t")[1].split(","):
                if table in tables:
                    raise ValueError(f"duplicate table: {table}")
                tables[table] = owner
        elif line.startswith("  carried\t"):
            fields = line.strip().split("\t")
            kind = fields[2].removeprefix("record=")
            if kind != "-":
                if kind in records:
                    raise ValueError(f"duplicate record: {kind}")
                records[kind] = owner
    return records, tables


def rows(sources):
    records, tables = declarations(sources["registries/data.txt"].decode())
    result = []
    for answer in ANSWERS:
        context = None
        for number, line in enumerate(sources[answer].decode().splitlines(), 1):
            check = None
            if answer == "registries/data.txt":
                if line.startswith("owner "):
                    context = line.removeprefix("owner ")
                    kind = "owner"
                elif line.startswith("  "):
                    kind = line.strip().split("\t")[0]
                    if kind not in {"tables", "stores", "backup", "carried", "merge", "mirror", "cache", "task", "check"}:
                        raise ValueError(f"unknown registration: {line}")
                elif line.startswith("lint "):
                    context = "server"
                    kind = "lint-order"
                elif line.startswith("alias kind\t"):
                    context = ALIASES[line.split("\t")[1]]
                    kind = "alias-kind"
                else:
                    raise ValueError(f"unknown registry row: {line}")
                owner = context
                if kind != "alias-kind":
                    check = "DataContributionsSuite"
                binding = owner
            elif answer == "alias-tables.txt":
                if line.startswith("bundle "):
                    kind = "record-alias"
                    record = line.split("\t")[0].removeprefix("bundle ")
                    owner = records[record]
                    binding = record
                elif not line.startswith("  "):
                    fields = line.split("\t")
                    context = ALIASES[fields[0]]
                    primary = fields[2].split(".")[0]
                    alias = fields[3].split(".")[0]
                    if tables[primary] != context or tables[alias] != context:
                        raise ValueError(f"foreign alias table: {line}")
                    owner = context
                    binding = primary + "," + alias
                    kind = "alias-tables"
                    check = "DataContributionsSuite"
                else:
                    owner = context
                    binding = owner
                    kind = "alias-behavior"
            elif answer == "job-kinds.txt":
                if not line.startswith("  "):
                    context = line.split("\t")[0]
                owner = "util.jobs"
                binding = PRODUCERS[context]
                kind = "job-kind" if not line.startswith("  ") else "job-subject"
            else:
                if not line.startswith(("d ", "f ", "l ")):
                    raise ValueError(f"unknown file row: {line}")
                path = line[2:].split(" ")[0]
                matched = next((value for value in FILES if path.startswith(value[0])), None)
                if matched is None:
                    raise ValueError(f"unowned file: {path}")
                _, owner, binding = matched
                kind = "file"
            if owner is None:
                raise ValueError(f"unowned row: {answer}:{number}")
            result.append({
                "id": f"{answer}:{number}", "answer": answer, "line": number,
                "sha256": digest((line + "\n").encode()), "owner": owner,
                "kind": kind, "binding": binding, "ownership_check": check,
                "execution": "notYet",
            })
    return result


def rendered(sources):
    return "".join(json.dumps(row, ensure_ascii=False, sort_keys=True) + "\n" for row in rows(sources)).encode()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, default=Path.cwd())
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--write", action="store_true")
    args = parser.parse_args()
    manifest = json.loads((args.root / ROOT / "m8/answers.json").read_bytes())
    hashes = {entry["answer"]: entry["sha256"] for entry in manifest["answers"]}
    sources = {name: (args.root / ROOT / name).read_bytes() for name in ANSWERS}
    for name, content in sources.items():
        if digest(content) != hashes[name]:
            raise ValueError(f"immutable answer changed: {name}")
    output = rendered(sources)
    target = args.root / OUTPUT
    if args.check:
        if target.read_bytes() != output:
            raise ValueError("ownership ledger differs from its pinned inputs")
    else:
        if target.exists() and not args.write:
            raise ValueError(f"refusing to replace: {OUTPUT}")
        target.write_bytes(output)
    print(f"{OUTPUT}: {len(rows(sources))} owned lines")


if __name__ == "__main__":
    main()
