import argparse
import json
from pathlib import Path


LEDGER = Path("modules/server/src/test/resources/oracle/m8/ledger.jsonl")


def main():
    parser = argparse.ArgumentParser(description="Mark replayed M8 oracle steps as matching master.")
    parser.add_argument("--owner", required=True)
    parser.add_argument("--evidence", required=True)
    parser.add_argument("--result", required=True)
    parser.add_argument("--check", action="store_true")
    parser.add_argument("ids", nargs="+")
    arguments = parser.parse_args()
    wanted = set(arguments.ids)
    lines = LEDGER.read_text(encoding="utf-8").splitlines()
    rows = [json.loads(line) for line in lines]
    found = {row["id"] for row in rows} & wanted
    if found != wanted:
        raise SystemExit(f"unknown steps: {sorted(wanted - found)}")
    changed = 0
    for row in rows:
        if row["id"] not in wanted:
            continue
        if row["owner"] != arguments.owner:
            raise SystemExit(f"{row['id']} belongs to {row['owner']}, not {arguments.owner}")
        if row["status"] == "same":
            continue
        if row["status"] != "notYet":
            raise SystemExit(f"{row['id']} has status {row['status']}")
        row["status"] = "same"
        row["attempt"] = {"evidence": arguments.evidence, "result": arguments.result}
        changed += 1
    if arguments.check:
        if changed:
            raise SystemExit(f"{changed} steps are not credited yet")
        return
    LEDGER.write_text("".join(json.dumps(row, sort_keys=True) + "\n" for row in rows), encoding="utf-8")
    print(f"credited {changed} steps")


if __name__ == "__main__":
    main()
