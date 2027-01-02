import argparse
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))

from SplitCompositionText import filtered_imports, split_header, WORD


def pruned(text, implicit):
    head, imports, rest = split_header(text)
    return "\n".join(head + filtered_imports(imports, "\n".join(rest) + "\n" + " ".join(sorted(implicit))) + rest)


def implicit_names(text):
    _, imports, rest = split_header(text)
    used = set(WORD.findall("\n".join(rest)))
    return {word for word in WORD.findall("\n".join(imports)) if word not in used}


def main():
    parser = argparse.ArgumentParser(
        description="move the members on the given lines of a suite into a new suite with the same header"
    )
    parser.add_argument("--from", dest="source", required=True)
    parser.add_argument("--to", dest="target", required=True)
    parser.add_argument("--lines", required=True, help="first-last, 1-based and inclusive")
    parser.add_argument("--shared", default="", help="first-last lines copied into both suites")
    arguments = parser.parse_args()
    source = Path(arguments.source)
    target = Path(arguments.target)
    lines = source.read_text().split("\n")
    first, last = (int(n) for n in arguments.lines.split("-"))
    moved = lines[first - 1:last]
    shared = []
    if arguments.shared:
        start, end = (int(n) for n in arguments.shared.split("-"))
        shared = lines[start - 1:end]
    opening = next(i for i, line in enumerate(lines) if re.match(r"^(final )?class \w+", line))
    old_name = re.match(r"^(?:final )?class (\w+)", lines[opening]).group(1)
    new_name = target.stem
    header = lines[:opening]
    declaration = lines[opening].replace(f"class {old_name}", f"class {new_name}", 1)
    kept = lines[:first - 1] + lines[last:]
    while kept and not kept[-1].strip():
        kept.pop()
    implicit = implicit_names("\n".join(lines))
    source.write_text(pruned("\n".join(kept) + "\n", implicit))
    body = header + [declaration] + shared + ([""] if shared else []) + moved
    target.write_text(pruned("\n".join(body).rstrip("\n") + "\n", implicit))
    print(source)
    print(target)


main()
