import argparse
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))

from SplitCompositionText import filtered_imports, split_header, starts_member, MEMBER

ROOT = Path("modules/server/src/main/scala/com/histmersion/server/Composition.scala")
SOURCES = Path("modules/server")


def companion_spans(lines):
    start = next(i for i, line in enumerate(lines) if line.startswith("object Composition:"))
    spans = {}
    i = start + 1
    while i < len(lines):
        match = MEMBER.match(lines[i])
        if not match:
            i += 1
            continue
        j = i + 1
        while j < len(lines) and not starts_member(lines[j]):
            j += 1
        while j > i + 1 and not lines[j - 1].strip():
            j -= 1
        spans.setdefault(match.group(1), []).append((i, j))
        i = j
    return spans


def moved(names):
    text = ROOT.read_text()
    lines = text.split("\n")
    spans = companion_spans(lines)
    missing = [n for n in names if n not in spans]
    if missing:
        raise SystemExit(f"not in Composition's companion: {', '.join(missing)}")
    blocks = []
    dropped = set()
    for name in names:
        for a, b in spans[name]:
            blocks.append(lines[a:b])
            dropped.update(range(a, b))
    kept = [line for i, line in enumerate(lines) if i not in dropped]
    ROOT.write_text("\n".join(kept))
    return text, blocks


def write_target(target, class_name, original, blocks):
    members = []
    for block in blocks:
        members.extend([""] + block)
    _, imports, _ = split_header(original)
    needed = [line for line in filtered_imports(imports, "\n".join(members)) if line]
    if not target.exists():
        head = ["package com.histmersion", "package server", ""]
        target.write_text("\n".join(head + needed + ["", f"object {class_name}:"] + members[1:] + [""]))
        return
    lines = target.read_text().rstrip("\n").split("\n")
    present = set(lines)
    first_code = next(
        i for i, line in enumerate(lines)
        if line and not line.startswith(("import ", "package ", " ", "}", ")"))
    )
    additions = [line for line in needed if line not in present]
    lines = lines[:first_code] + additions + ([""] if additions else []) + lines[first_code:]
    if not any(line.startswith(f"object {class_name}:") for line in lines):
        lines += ["", f"object {class_name}:"]
        members = members[1:]
    target.write_text("\n".join(lines + members + [""]))


def redirected(names, class_name):
    pattern = re.compile(r"(?<![A-Za-z0-9_.])Composition\.(%s)\b" % "|".join(map(re.escape, names)))
    for path in SOURCES.rglob("*.scala"):
        text = path.read_text()
        rewritten = pattern.sub(lambda m: f"{class_name}.{m.group(1)}", text)
        if rewritten != text:
            path.write_text(rewritten)
            print(path)


def prune_root():
    text = ROOT.read_text()
    head, imports, rest = split_header(text)
    ROOT.write_text("\n".join(head + filtered_imports(imports, "\n".join(rest)) + rest))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--part", required=True)
    parser.add_argument("--class-name", required=True)
    parser.add_argument("--names", required=True)
    arguments = parser.parse_args()
    names = [n for n in Path(arguments.names).read_text().split() if n]
    target = Path(f"modules/server/{arguments.part}/src/main/scala/com/histmersion/server/{arguments.class_name}.scala")
    original, blocks = moved(names)
    write_target(target, arguments.class_name, original, blocks)
    prune_root()
    redirected(names, arguments.class_name)
    print(target)


main()
