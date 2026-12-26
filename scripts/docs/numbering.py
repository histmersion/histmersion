import re
import sys
from pathlib import Path

RECORD = re.compile(r"(\d{4})-.+\.md")


def record_clashes(names):
    by_number = {}
    for name in sorted(names):
        match = RECORD.fullmatch(name)
        if match:
            by_number.setdefault(match.group(1), []).append(name)
    return [
        f"docs/adr: {number} numbers {', '.join(records)}; a new record takes the next free number"
        for number, records in sorted(by_number.items())
        if len(records) > 1
    ]


def check_records(root):
    return record_clashes(path.name for path in (root / "docs" / "adr").glob("*.md"))


def main():
    errors = check_records(Path(__file__).resolve().parents[2])
    for error in errors:
        print(error, file=sys.stderr)
    if errors:
        return 1
    print("Every decision record has a number of its own")
    return 0


if __name__ == "__main__":
    sys.exit(main())
