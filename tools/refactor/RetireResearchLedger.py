import argparse
import json
from pathlib import Path


LEDGER = Path("modules/server/src/test/resources/oracle/research/ledger.tsv")
M8_LEDGER = Path("modules/server/src/test/resources/oracle/m8/ledger.jsonl")
EXECUTED = {"same", "intended"}


def retired_m8_steps():
    steps = set()
    for line in M8_LEDGER.read_text(encoding="utf-8").splitlines():
        if line.strip():
            step = json.loads(line)
            if step["status"] == "retired" and step["answer"].startswith("research/"):
                steps.add((step["answer"], step["line"], step["heading"]))
    return steps


def main():
    parser = argparse.ArgumentParser(
        description="Mark the research ledger entries the retired research replays executed (#626): every entry not "
        "owned by M8 whose status is same or intended becomes retired, and so does every M8 entry credited same by "
        "an M8 ledger step that is now retired."
    )
    parser.add_argument("--check", action="store_true")
    arguments = parser.parse_args()
    lines = LEDGER.read_text(encoding="utf-8").splitlines()
    header, rows = lines[0], [line.split("\t") for line in lines[1:]]
    columns = header.split("\t")
    file, line, heading = columns.index("file"), columns.index("line"), columns.index("heading")
    owner, status = columns.index("owner"), columns.index("status")
    m8_retired = retired_m8_steps()
    changed = 0
    for row in rows:
        executed = row[owner] != "M8" and row[status] in EXECUTED
        uncredited = (
            row[owner] == "M8"
            and row[status] == "same"
            and (f"research/{row[file]}.txt", int(row[line]), row[heading]) in m8_retired
        )
        if executed or uncredited:
            row[status] = "retired"
            changed += 1
    if arguments.check:
        if changed:
            raise SystemExit(f"{changed} entries are not retired yet")
        return
    LEDGER.write_text("".join(line + "\n" for line in [header] + ["\t".join(row) for row in rows]), encoding="utf-8")
    print(f"retired {changed} entries")


if __name__ == "__main__":
    main()
