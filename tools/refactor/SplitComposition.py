import argparse
import re
from pathlib import Path

ROOT = Path("modules/server/src/main/scala/com/histmersion/server/Composition.scala")
MEMBER = re.compile(r"^  (?:(?:private(?:\[server\])?|override|final|protected) )*(?:lazy val|val|def|given) ([A-Za-z][A-Za-z0-9]*)")
PARAMETER = re.compile(r"^    (?:private )?val ([A-Za-z][A-Za-z0-9]*):")
WORD = re.compile(r"[A-Za-z_][A-Za-z0-9_]*")


def split_header(text):
    lines = text.split("\n")
    start = next(i for i, line in enumerate(lines) if line.startswith("import "))
    end = first_code(lines)
    return lines[:start], lines[start:end], lines[end:]


def first_code(lines):
    return next(
        i for i, line in enumerate(lines)
        if line and not line.startswith(("import ", "package ", " ", "}", ")"))
    )


def parse_imports(block):
    statements = []
    current = []
    depth = 0
    group = 0
    for line in block:
        if not line.strip() and depth == 0:
            group += 1
            continue
        current.append(line)
        depth += line.count("{") - line.count("}")
        if depth == 0:
            statements.append((group, " ".join(part.strip() for part in current)))
            current = []
    parsed = []
    for group, statement in statements:
        body = statement[len("import "):].strip()
        if "{" in body:
            path, selectors = body.split(".{", 1)
            names = [s.strip() for s in selectors.rstrip("}").rstrip().rstrip(",").split(",") if s.strip()]
        else:
            path, last = body.rsplit(".", 1)
            names = [last.strip()]
        parsed.append((group, path.strip(), names))
    return parsed


def bound(selector):
    return selector.split(" as ")[-1].strip()


def kept(selector, words):
    name = bound(selector)
    return name in ("given", "*", "_") or selector.startswith("given ") or name in words


def render(path, names):
    if len(names) == 1:
        return [f"import {path}.{names[0]}"]
    return [f"import {path}.{{{', '.join(names)}}}"]


def filtered_imports(block, body):
    words = set(WORD.findall(body))
    lines = []
    previous = None
    for group, path, names in parse_imports(block):
        remaining = [n for n in names if kept(n, words)]
        if remaining:
            if previous is not None and group != previous:
                lines.append("")
            previous = group
            lines.extend(render(path, remaining))
    return lines + [""]


def class_bounds(lines):
    start = next(i for i, line in enumerate(lines) if line.startswith("final class Composition("))
    close = next(i for i in range(start, len(lines)) if lines[i].startswith(") extends") or lines[i] == "):")
    end = next(i for i in range(close + 1, len(lines)) if lines[i] and not lines[i].startswith(" "))
    return start, close, end


def parameter_spans(lines, start, close):
    spans = {}
    i = start + 1
    while i < close:
        match = PARAMETER.match(lines[i])
        j = i + 1
        while j < close and not PARAMETER.match(lines[j]):
            j += 1
        if match:
            spans[match.group(1)] = (i, j)
        i = j
    return spans


def member_spans(lines, begin, end):
    spans = {}
    i = begin
    while i < end:
        match = MEMBER.match(lines[i])
        if not match:
            i += 1
            continue
        j = i + 1
        while j < end and not starts_member(lines[j]):
            j += 1
        while j > i + 1 and not lines[j - 1].strip():
            j -= 1
        spans.setdefault(match.group(1), []).append((i, j))
        i = j
    return spans


def starts_member(line):
    return line.startswith("  ") and not line.startswith("   ") and re.match(r"^  [A-Za-z@]", line) is not None


def opened(line):
    return re.sub(r"^(  |    )(?:private(?:\[server\])? )", r"\1", line)


def split_root(names, part_class, field, lower):
    text = ROOT.read_text()
    lines = text.split("\n")
    start, close, end = class_bounds(lines)
    parameters = parameter_spans(lines, start, close)
    members = member_spans(lines, close + 1, end)
    missing = [n for n in names if n not in parameters and n not in members]
    if missing:
        raise SystemExit(f"not in Composition: {', '.join(missing)}")
    moved_parameters = []
    moved_members = []
    dropped = set()
    for name in names:
        if name in parameters:
            a, b = parameters[name]
            moved_parameters.append([opened(line) for line in lines[a:b]])
            dropped.update(range(a, b))
        for a, b in members.get(name, []):
            moved_members.append([opened(line) for line in lines[a:b]])
            dropped.update(range(a, b))
    kept_lines = []
    for i, line in enumerate(lines):
        if i in dropped:
            continue
        kept_lines.append(line)
        if i == start:
            kept_lines.append(f"    val {field}: {part_class},")
        if i == close:
            kept_lines.append(f"  export {field}.*")
    if lower:
        name = lower.split(":")[0]
        kept_lines = [line for line in kept_lines if line.strip() not in (f"export {name}.*",) and not line.startswith(f"    val {name}: ")]
    ROOT.write_text("\n".join(kept_lines))
    return text, moved_parameters, moved_members


def write_part(target, part_class, lower, original, moved_parameters, moved_members):
    head, imports, _ = split_header(original)
    parameters = [line for block in moved_parameters for line in block]
    if parameters:
        parameters[-1] = parameters[-1].rstrip(",")
    if lower:
        name, kind = lower.split(":")
        parameters = [f"    val {name}: {kind}" + ("," if parameters else "")] + parameters
    body = []
    if lower:
        body.append(f"  export {lower.split(':')[0]}.*")
    for block in moved_members:
        body.extend(block)
    code = "\n".join(
        [f"final class {part_class}("]
        + [line.rstrip(",") + "," if i < len(parameters) - 1 else line.rstrip(",") for i, line in enumerate(parameters)]
        + [") extends SharedCapability:"]
        + body
    )
    header = [line for line in head if line.strip()]
    out = header[:2] + [""] + filtered_imports(imports, code) + [code, ""]
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text("\n".join(out))


def prune_root():
    text = ROOT.read_text()
    head, imports, rest = split_header(text)
    body = "\n".join(rest)
    ROOT.write_text("\n".join(head + filtered_imports(imports, body) + rest))


def top_level_arguments(text, open_index):
    depth = 0
    quote = None
    args = []
    begin = open_index + 1
    i = open_index
    while i < len(text):
        c = text[i]
        if quote:
            if c == "\\":
                i += 2
                continue
            if text.startswith(quote, i):
                i += len(quote)
                quote = None
                continue
        elif text.startswith('"""', i):
            quote = '"""'
            i += 3
            continue
        elif c == '"':
            quote = '"'
        elif c in "([{":
            depth += 1
        elif c in ")]}":
            depth -= 1
            if depth == 0:
                args.append((begin, i))
                return args, i
        elif c == "," and depth == 1:
            args.append((begin, i))
            begin = i + 1
        i += 1
    raise SystemExit("unclosed call")


def regroup(call_site, names, part_class, field):
    text = call_site.read_text()
    match = re.search(r"(?<![A-Za-z0-9_.])Composition\(", text)
    if not match:
        raise SystemExit(f"no Composition( in {call_site}")
    open_index = match.end() - 1
    spans, close_index = top_level_arguments(text, open_index)
    line_start = text.rfind("\n", 0, match.start()) + 1
    indent = len(text[line_start:]) - len(text[line_start:].lstrip(" "))
    inner = " " * (indent + 2)
    grouped = []
    others = []
    for a, b in spans:
        argument = text[a:b].strip("\n").rstrip()
        if not argument.strip():
            continue
        name = argument.strip().split("=", 1)[0].strip()
        (grouped if name in names else others).append(argument.strip())
    if not grouped:
        raise SystemExit(f"no {part_class} argument in {call_site}")

    def shifted(argument, by):
        return argument.replace("\n", "\n" + " " * by)

    group = (
        f"{field} = {part_class}(\n"
        + ",\n".join(inner + "  " + shifted(arg, 2) for arg in grouped)
        + f"\n{inner})"
    )
    rebuilt = "(\n" + ",\n".join(inner + arg for arg in [group] + others) + f"\n{' ' * indent})"
    call_site.write_text(text[:open_index] + rebuilt + text[close_index + 1:])


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--part", required=True)
    parser.add_argument("--class-name", required=True)
    parser.add_argument("--field", required=True)
    parser.add_argument("--lower")
    parser.add_argument("--names", required=True)
    parser.add_argument("--call-site", action="append", default=[])
    arguments = parser.parse_args()
    names = [n for n in Path(arguments.names).read_text().split() if n]
    target = Path(f"modules/server/{arguments.part}/src/main/scala/com/histmersion/server/{arguments.class_name}.scala")
    if target.exists():
        raise SystemExit(f"{target} exists")
    original, moved_parameters, moved_members = split_root(
        names, arguments.class_name, arguments.field, arguments.lower
    )
    write_part(target, arguments.class_name, arguments.lower, original, moved_parameters, moved_members)
    prune_root()
    grouped = set(names) | ({arguments.lower.split(":")[0]} if arguments.lower else set())
    for call_site in arguments.call_site:
        regroup(Path(call_site), grouped, arguments.class_name, arguments.field)
    print(target)


main()
