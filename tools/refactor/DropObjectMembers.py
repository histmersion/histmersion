import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))

from SplitCompositionText import filtered_imports, split_header, starts_member, MEMBER, WORD


def spans(lines, header):
    start = next(i for i, line in enumerate(lines) if line.startswith(header))
    found = {}
    i = start + 1
    while i < len(lines) and (not lines[i] or lines[i].startswith(" ")):
        match = MEMBER.match(lines[i])
        if not match:
            i += 1
            continue
        j = i + 1
        while j < len(lines) and not starts_member(lines[j]) and (not lines[j] or lines[j].startswith(" ")):
            j += 1
        while j > i + 1 and not lines[j - 1].strip():
            j -= 1
        found.setdefault(match.group(1), []).append((i, j))
        i = j
    return found


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--file", required=True)
    parser.add_argument("--object")
    parser.add_argument("--body-after", help="the line that opens a class body, e.g. '):'")
    parser.add_argument("--names", required=True)
    parser.add_argument("--with-parameters", action="store_true", help="drop only the overloads that take parameters")
    arguments = parser.parse_args()
    path = Path(arguments.file)
    names = [n for n in arguments.names.split(",") if n]
    lines = path.read_text().split("\n")
    header = arguments.body_after if arguments.body_after else f"object {arguments.object}"
    members = spans(lines, header)
    missing = [n for n in names if n not in members]
    if missing:
        raise SystemExit(f"not in {header}: {', '.join(missing)}")
    dropped = {
        i
        for name in names
        for a, b in members[name]
        if not arguments.with_parameters or f"{name}(" in lines[a]
        for i in range(a, b)
    }
    kept = [line for i, line in enumerate(lines) if i not in dropped]
    dropped_words = set(WORD.findall("\n".join(lines[i] for i in sorted(dropped))))
    head, imports, rest = split_header("\n".join(kept))
    untouched = {word for word in WORD.findall("\n".join(imports)) if word not in dropped_words}
    body = "\n".join(rest) + "\n" + " ".join(sorted(untouched))
    path.write_text("\n".join(head + filtered_imports(imports, body) + rest))
    print(path)


main()
