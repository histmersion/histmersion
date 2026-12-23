import argparse
import json
from pathlib import Path
import sys


LEDGER = Path("modules/server/src/test/resources/oracle/m8/ledger.jsonl")


def main():
    parser = argparse.ArgumentParser(
        description="Mark M8 oracle steps whose replay was retired for lasting tests (#626); ids are read from stdin."
    )
    parser.add_argument("--replay", required=True)
    parser.add_argument("--evidence", required=True)
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--not-yet", action="store_true", help="retire steps no replay ever matched (status notYet)")
    arguments = parser.parse_args()
    accepted = "notYet" if arguments.not_yet else "same"
    wanted = {line.strip() for line in sys.stdin if line.strip()}
    lines = LEDGER.read_text(encoding="utf-8").splitlines()
    rows = [json.loads(line) for line in lines]
    found = {row["id"] for row in rows} & wanted
    if found != wanted:
        raise SystemExit(f"unknown steps: {sorted(wanted - found)}")
    changed = 0
    for row in rows:
        if row["id"] not in wanted:
            continue
        if row["status"] == "retired":
            continue
        if row["status"] != accepted:
            raise SystemExit(f"{row['id']} has status {row['status']}, not {accepted}")
        row["status"] = "retired"
        row["retired"] = {"replay": arguments.replay, "evidence": arguments.evidence}
        changed += 1
    if arguments.check:
        if changed:
            raise SystemExit(f"{changed} steps are not retired yet")
        return
    LEDGER.write_text("".join(json.dumps(row, sort_keys=True) + "\n" for row in rows), encoding="utf-8")
    print(f"retired {changed} steps")


if __name__ == "__main__":
    main()
