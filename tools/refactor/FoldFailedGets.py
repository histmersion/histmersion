import re
import sys
from collections import defaultdict
from pathlib import Path

SITE = re.compile(r"\[E057\] Type Mismatch Error: (\S+\.scala):(\d+):(\d+)")
CALL = ".getOrElse("


def findings(log):
    lines = Path(log).read_text().splitlines()
    found = defaultdict(set)
    for i, line in enumerate(lines):
        match = SITE.search(line)
        if match and any("does not conform to lower bound" in later for later in lines[i + 1:i + 8]):
            found[match.group(1)].add(int(match.group(2)) - 1)
    return found


def closing(text, start):
    depth = 0
    for i in range(start, len(text)):
        if text[i] == "(":
            depth += 1
        elif text[i] == ")":
            depth -= 1
            if depth == 0:
                return i
    raise SystemExit(f"unbalanced call: {text[start:start + 80]}")


def folded(line):
    start = line.find(CALL)
    if start < 0:
        return line
    opening = start + len(CALL) - 1
    end = closing(line, opening)
    argument = line[opening + 1:end]
    return line[:start] + f".fold(_ => {argument}, identity)" + line[end + 1:]


def main(log):
    for path, indices in findings(log).items():
        file = Path(path)
        lines = file.read_text().split("\n")
        for index in indices:
            lines[index] = folded(lines[index])
        file.write_text("\n".join(lines))
        print(path)


main(sys.argv[1])
