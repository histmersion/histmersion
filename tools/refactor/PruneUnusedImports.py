import re
import sys
from collections import defaultdict
from pathlib import Path

WARNING = re.compile(r"Unused Symbol Warning: (\S+\.scala):(\d+):(\d+)")
SELECTOR = re.compile(r"[A-Za-z_][A-Za-z0-9_]*(?: as [A-Za-z_][A-Za-z0-9_]*)?")


def findings(log):
    lines = Path(log).read_text().splitlines()
    found = defaultdict(set)
    for i, line in enumerate(lines):
        match = WARNING.search(line)
        if match and any("unused import" in later for later in lines[i + 1:i + 5]):
            found[match.group(1)].add((int(match.group(2)) - 1, int(match.group(3))))
    return found


def removed_selector(text, column):
    match = SELECTOR.match(text, column)
    if not match:
        raise SystemExit(f"no selector at column {column}: {text}")
    start, end = match.span()
    rest = text[end:]
    stripped = rest.lstrip()
    if stripped.startswith(","):
        end += len(rest) - len(stripped) + 1
        while end < len(text) and text[end] == " ":
            end += 1
    else:
        before = text[:start].rstrip()
        if before.endswith(","):
            start = len(before) - 1
    return text[:start] + text[end:]


def simplified(line):
    match = re.match(r"^(\s*import \S+)\.\{\s*([^,{}]*?)\s*\}\s*$", line)
    if match and match.group(2) and " as " not in match.group(2):
        return f"{match.group(1)}.{match.group(2)}"
    if re.match(r"^\s*import \S+\.\{\s*\}\s*$", line):
        return None
    return line


def emptied(lines, deleted):
    for index, line in enumerate(lines):
        if index in deleted or not re.match(r"^\s*import \S+\.\{\s*$", line):
            continue
        following = next((later for later in range(index + 1, len(lines)) if later not in deleted), None)
        if following is not None and lines[following].strip() == "}":
            deleted.update({index, following})


def prune(path, sites):
    lines = Path(path).read_text().split("\n")
    deleted = set()
    for index, column in sorted(sites, key=lambda site: (site[0], -site[1])):
        line = lines[index]
        if line.lstrip().startswith("import ") and "{" not in line:
            deleted.add(index)
            continue
        if not line.lstrip().startswith("import "):
            rest = removed_selector(line, column)
            if not rest.strip().strip(","):
                deleted.add(index)
            else:
                lines[index] = rest
            continue
        lines[index] = removed_selector(line, column)
    for index in range(len(lines)):
        if index in deleted:
            continue
        if lines[index].lstrip().startswith("import "):
            replacement = simplified(lines[index])
            if replacement is None:
                deleted.add(index)
            else:
                lines[index] = replacement
    emptied(lines, deleted)
    Path(path).write_text("\n".join(line for i, line in enumerate(lines) if i not in deleted))
    print(path)


for file, sites in findings(sys.argv[1]).items():
    prune(file, sites)
