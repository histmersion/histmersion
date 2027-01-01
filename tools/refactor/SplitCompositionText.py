import re

MEMBER = re.compile(
    r"^  (?:(?:private(?:\[server\])?|override|final|protected) )*(?:lazy val|val|def|given|enum) ([A-Za-z][A-Za-z0-9]*)"
)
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


def starts_member(line):
    return line.startswith("  ") and not line.startswith("   ") and re.match(r"^  [A-Za-z@]", line) is not None


def opened(line):
    return re.sub(r"^(  |    )(?:private(?:\[server\])? )", r"\1", line)
