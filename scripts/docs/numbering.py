import re
import sys
from pathlib import Path

RECORD = re.compile(r"(\d{4})-.+\.md")

NUMBERS_SHARED_BEFORE_UNIQUENESS = frozenset(
    {
        "0018-research-state-from-stored-attempts.md",
        "0018-structured-log.md",
        "0066-http-readiness-before-listener-announcement.md",
        "0066-map-tile-predicates-and-layer-inputs.md",
        "0067-initialize-postgis-in-database-sessions.md",
        "0067-worktree-scoped-database-fixtures.md",
        "0068-page-media-keys-before-metadata.md",
        "0068-share-site-tile-projections-and-period-selection.md",
    }
)


def record_clashes(names):
    by_number = {}
    for name in sorted(names):
        match = RECORD.fullmatch(name)
        if match:
            by_number.setdefault(match.group(1), []).append(name)
    return [
        f"docs/adr: {number} numbers {', '.join(records)}; a new record takes the next free number"
        for number, records in sorted(by_number.items())
        if len(records) > 1 and not set(records) <= NUMBERS_SHARED_BEFORE_UNIQUENESS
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
