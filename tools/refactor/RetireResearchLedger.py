import argparse
from pathlib import Path


LEDGER = Path("modules/server/src/test/resources/oracle/research/ledger.tsv")
EXECUTED = {"same", "intended"}


def main():
    parser = argparse.ArgumentParser(
        description="Mark the research ledger entries the retired research replay executed (#626): every entry not "
        "owned by M8 whose status is same or intended becomes retired."
    )
    parser.add_argument("--check", action="store_true")
    arguments = parser.parse_args()
    lines = LEDGER.read_text(encoding="utf-8").splitlines()
    header, rows = lines[0], [line.split("\t") for line in lines[1:]]
    columns = header.split("\t")
    owner, status = columns.index("owner"), columns.index("status")
    changed = 0
    for row in rows:
        if row[owner] != "M8" and row[status] in EXECUTED:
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
