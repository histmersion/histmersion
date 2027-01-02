import re
import sys
from pathlib import Path

PARTS = {
    "util": ("Util", "TestDefaults"),
    "automation-agents": ("Agents", "TestAgentDefaults"),
    "catalogue": ("Catalogue", "TestCatalogueDefaults"),
    "media": ("Media", "TestMediaDefaults"),
    "library": ("Library", "TestLibraryDefaults"),
    "research": ("Research", "TestResearchDefaults"),
    "data": ("Data", "TestDataDefaults"),
}

BUILT = re.compile(
    r"TestComposition\(\s*LibraryOracleServer\.bundled,\s*(?P<trusted>[^\n]*?),\s*TestComposition\.owner\s*\)\.composition"
)


BOOTED = {"library", "research", "data"}

STORED = {"library", "research", "data"}

DIRECT = {"util"}

REGISTERED = {"research", "data"}


def direct(text, name):
    result = []
    at = 0
    for match in re.finditer(r"(?<![A-Za-z0-9_.])TestComposition\(", text):
        if match.start() < at:
            continue
        depth = 1
        end = match.end()
        while depth:
            depth += {"(": 1, ")": -1}.get(text[end], 0)
            end += 1
        result.append(text[at:match.start()] + f"Test{name}Composition(" + text[match.end():end])
        at = end
        following = re.match(r"\s*\.composition\b", text[at:])
        if following:
            at += following.end()
    return "".join(result) + text[at:]

UTIL_MEMBERS = {"Keyed", "bundledPlugins"}


def companion(match, defaults):
    member = match.group(1)
    owner = "TestUtilComposition" if member in UTIL_MEMBERS else defaults
    return f"{owner}.{member}"


def imported(line, name, defaults):
    if not line.startswith("import server."):
        return line
    line = re.sub(r"\bTestComposition\b", f"{defaults}, Test{name}Composition", line)
    line = re.sub(r"\bLibraryOracleServer\b", f"LibraryStores, {defaults}", line)
    if "{" not in line and "," in line:
        line = line.replace("import server.", "import server.{", 1) + "}"
    return line


def rewritten(text, part):
    name, defaults = PARTS[part]
    text = "\n".join(imported(line, name, defaults) for line in text.split("\n"))
    text = BUILT.sub(
        lambda m: f"Test{name}Composition({defaults}.bundled, {m.group('trusted')}, {defaults}.owner)",
        text,
    )
    if part in BOOTED:
        text = re.sub(r"(?<![A-Za-z0-9_.])TestComposition\(", f"Test{name}Composition.Boot(", text)
        text = re.sub(r"(?<=[:(,] )TestComposition(?=[\s,)=])", f"Test{name}Composition.Boot", text)
    if part in DIRECT:
        text = direct(text, name)
    if part in REGISTERED:
        text = re.sub(r"\.agentRegistry\.", ".agentRegistryWith(None).", text)
    text = re.sub(r"(?<![A-Za-z0-9_])TestComposition\.([A-Za-z_][A-Za-z0-9_]*)", lambda m: companion(m, defaults), text)
    text = re.sub(r"(?<![A-Za-z0-9_])LibraryOracleServer\.bundled\b", f"{defaults}.bundled", text)
    if part in STORED:
        text = re.sub(r"(?<![A-Za-z0-9_])LibraryOracleServer(\s*)\.(settings|checks|stored)\b", r"LibraryStores\1.\2", text
        )
    text = re.sub(r"(?<![A-Za-z0-9_.])Composition\^", f"{name}Composition", text)
    return re.sub(r"(?<=[:(,] )Composition(?=[\s,)=])", f"{name}Composition", text)


def main(listing):
    for line in Path(listing).read_text().splitlines():
        if not line.strip():
            continue
        part, relative = line.split()
        path = Path(f"modules/server/{part}/src/test/scala/com/histmersion/server") / relative
        text = path.read_text()
        result = rewritten(text, part)
        if result != text:
            path.write_text(result)
            print(path)


main(sys.argv[1])
