import re
import sys
from pathlib import Path

SOURCE = Path("modules/server/src/main/scala/com/histmersion/server/ServerAnswers.scala")
PARTS = [
    ("util", "Util"),
    ("personal", "Personal"),
    ("automation-runs", "Runs"),
    ("automation-agents", "Agents"),
    ("catalogue", "Catalogue"),
    ("media", "Media"),
    ("library", "Library"),
    ("research", "Research"),
    ("data", "Data"),
]
RANK = {directory: index for index, (directory, _) in enumerate(PARTS)}
ROOT_RANK = len(PARTS)
RUNS_PACKAGES = {"agents", "approvals", "worklists", "activity"}
SHARED = {"entry", "text"}
TOKEN = re.compile(r"[A-Za-z_][A-Za-z0-9_]*")


def package_rank(path):
    segments = path.split(".")
    if segments[0] != "domain" or len(segments) < 2:
        return RANK["util"]
    area = segments[1]
    if area == "personal":
        return RANK["personal"]
    if area == "automation":
        return RANK["automation-runs"] if len(segments) > 2 and segments[2] in RUNS_PACKAGES else RANK["automation-agents"]
    if area in ("catalogue", "media", "library", "research"):
        return RANK[area]
    return RANK["util"]


def parse_imports(header):
    flat = re.sub(r"\{[^}]*\}", lambda m: m.group(0).replace("\n", " "), header)
    imports = []
    for line in flat.splitlines():
        line = line.strip()
        if not line.startswith("import "):
            continue
        body = line[len("import "):]
        if "{" in body:
            path, selectors = body.split(".{", 1)
            names = [s.strip() for s in selectors.rstrip("}").split(",") if s.strip()]
        else:
            path, last = body.rsplit(".", 1)
            names = [last.strip()]
        imports.append((path, names))
    return imports


def bound_name(selector):
    return selector.split(" as ")[-1].strip()


def render_import(path, names):
    if len(names) == 1 and " as " not in names[0]:
        return f"import {path}.{names[0]}"
    return f"import {path}.{{{', '.join(names)}}}"


def server_types():
    found = {}
    for directory, _ in PARTS:
        for file in Path(f"modules/server/{directory}/src/main/scala").rglob("*.scala"):
            found[file.stem] = RANK[directory]
    for file in Path("modules/server/src/main/scala").rglob("*.scala"):
        found[file.stem] = ROOT_RANK
    return found


def blocks(lines, prefix):
    result = []
    for line in lines:
        if line.startswith(prefix) or not result:
            result.append([line])
        else:
            result[-1].append(line)
    return ["\n".join(block).rstrip() for block in result]


def main():
    text = SOURCE.read_text()
    class_start = text.index("final class ServerAnswers extends Answers:")
    object_start = text.index("\nobject ServerAnswers:\n")
    header = text[:class_start]
    package_lines = [line for line in header.splitlines() if line.startswith("package ")]
    imports = parse_imports(header)
    body = text[class_start:object_start].splitlines()[2:]
    cases = blocks(body, "    case ")
    fallback = cases.pop()
    companion = text[object_start + len("\nobject ServerAnswers:\n"):].splitlines()
    helpers = blocks(companion, "  private def ")

    names = {}
    for path, selectors in imports:
        for selector in selectors:
            names[bound_name(selector)] = package_rank(path)
    names.update(server_types())
    names.pop("ServerAnswers")

    helper_names = [re.match(r"  private def (\w+)", helper).group(1) for helper in helpers]
    helper_heads = [re.match(r"  private def \w+\(\w+: (\w+)", helper) for helper in helpers]

    def calls(code, own):
        called = []
        for index, name in enumerate(helper_names):
            if index == own or name in SHARED:
                continue
            if re.search(rf"(?<![\w.])(ServerAnswers\.)?{name}\(", code):
                overloads = [i for i, n in enumerate(helper_names) if n == name]
                if len(overloads) > 1:
                    head = helper_heads[index]
                    if head is None or not re.search(rf"\b{head.group(1)}\b", code):
                        continue
                called.append(index)
        return called

    def own_rank(code):
        ranks = [names[token] for token in TOKEN.findall(code) if token in names]
        return max(ranks, default=RANK["util"])

    helper_rank = [own_rank(helper) for helper in helpers]
    helper_calls = [calls(helper, index) for index, helper in enumerate(helpers)]
    changed = True
    while changed:
        changed = False
        for index, called in enumerate(helper_calls):
            rank = max([helper_rank[index]] + [helper_rank[c] for c in called])
            if rank != helper_rank[index]:
                helper_rank[index] = rank
                changed = True

    case_calls = [calls(case, -1) for case in cases]
    case_rank = [max([own_rank(case)] + [helper_rank[c] for c in case_calls[i]]) for i, case in enumerate(cases)]
    if max(helper_rank) >= ROOT_RANK:
        sys.exit("a helper names the root's own types")

    def class_name(rank):
        return PARTS[rank][1] + "Answers"

    shared_across = set()
    for index, called in enumerate(helper_calls):
        for c in called:
            if helper_rank[c] != helper_rank[index]:
                shared_across.add(c)
    for index, called in enumerate(case_calls):
        for c in called:
            if helper_rank[c] != case_rank[index]:
                shared_across.add(c)
    shared_indices = {i for i, n in enumerate(helper_names) if n in SHARED or n == "undecodable"}

    present = [rank for rank in range(len(PARTS)) if any(r == rank for r in case_rank)]
    if RANK["util"] not in present:
        present.insert(0, RANK["util"])

    def qualify(code, rank):
        def replace(match):
            name = match.group(1)
            if name in SHARED:
                return f"UtilAnswers.{name}("
            candidates = [i for i, n in enumerate(helper_names) if n == name]
            if len(candidates) > 1:
                matching = [
                    i for i in candidates
                    if helper_heads[i] is not None and re.search(rf"\b{helper_heads[i].group(1)}\b", code)
                ]
                candidates = matching or candidates
            owner = max((helper_rank[i] for i in candidates), default=rank)
            return f"{class_name(owner)}.{name}("
        return re.sub(r"ServerAnswers\.(\w+)\(", replace, code)

    def requalify_helper(code, index):
        rank = helper_rank[index]
        for c in helper_calls[index]:
            if helper_rank[c] != rank:
                code = re.sub(rf"(?<![\w.]){helper_names[c]}\(", f"{class_name(helper_rank[c])}.{helper_names[c]}(", code)
        for name in SHARED:
            code = code.replace(f"ServerAnswers.{name}(", f"UtilAnswers.{name}(")
        return code.replace("ServerAnswers.", class_name(rank) + ".")

    for position, rank in enumerate(present):
        own_cases = [qualify(case, rank) for i, case in enumerate(cases) if case_rank[i] == rank]
        own_helpers = []
        for index in range(len(helpers)):
            if helper_rank[index] != rank:
                continue
            helper = requalify_helper(helpers[index], index)
            if index in shared_across or index in shared_indices:
                helper = helper.replace("  private def ", "  private[server] def ", 1)
            own_helpers.append(helper)
        name = class_name(rank)
        if rank == RANK["util"]:
            opening = f"final class {name} extends Answers:"
            closing = fallback
            factory = []
        else:
            lower = class_name(present[position - 1])
            opening = f"final class {name} private (lower: Answers) extends Answers:"
            closing = "    case _ => lower.wire(problem)"
            factory = [f"  def apply(): {name} = new {name}({lower}())", ""]
        used_shared = sorted(
            name for name in SHARED
            if rank != RANK["util"] and any(re.search(rf"(?<![\w.]){name}\(", h) for h in own_helpers)
        )
        shared_import = []
        if len(used_shared) == 1:
            shared_import = [f"  import UtilAnswers.{used_shared[0]}", ""]
        elif used_shared:
            shared_import = [f"  import UtilAnswers.{{{', '.join(used_shared)}}}", ""]
        companion_lines = factory + shared_import + [
            h + "\n" for h in own_helpers
        ]
        code = "\n".join(
            [opening, "  def wire(problem: Problem): WireProblem = problem match"]
            + own_cases
            + [closing, "", f"object {name}:"]
            + companion_lines
        ).rstrip() + "\n"
        tokens = set(TOKEN.findall(code))
        kept = []
        for path, selectors in imports:
            used = [
                s for s in selectors if bound_name(s) in tokens or (bound_name(s) == "given" and rank == RANK["util"])
            ]
            if used:
                kept.append(render_import(path, used))
        directory = PARTS[rank][0]
        target = Path(f"modules/server/{directory}/src/main/scala/com/histmersion/server/{name}.scala")
        target.write_text("\n".join(package_lines) + "\n\n" + "\n".join(kept) + "\n\n" + code)
        print(f"{target} {len(own_cases)} cases {len(own_helpers)} helpers")

    top = class_name(present[-1])
    root_cases = [qualify(case, ROOT_RANK) for i, case in enumerate(cases) if case_rank[i] == ROOT_RANK]
    code = "\n".join(
        [
            "final class ServerAnswers extends Answers:",
            f"  private val parts: {top} = {top}()",
            "",
            "  def wire(problem: Problem): WireProblem = problem match",
        ]
        + root_cases
        + ["    case _ => parts.wire(problem)"]
    ) + "\n"
    tokens = set(TOKEN.findall(code))
    kept = []
    for path, selectors in imports:
        used = [s for s in selectors if bound_name(s) in tokens]
        if used:
            kept.append(render_import(path, used))
    SOURCE.write_text("\n".join(package_lines) + "\n\n" + "\n".join(kept) + "\n\n" + code)


main()
