import re
import sys
from pathlib import Path

PARTS = {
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


BOOTED = {"library"}

STORED = {"library", "research", "data"}

UTIL_MEMBERS = {"Keyed", "bundledPlugins"}


def companion(match, defaults):
    member = match.group(1)
    owner = "TestUtilComposition" if member in UTIL_MEMBERS else defaults
    return f"{owner}.{member}"


def rewritten(text, part):
    name, defaults = PARTS[part]
    text = BUILT.sub(
        lambda m: f"Test{name}Composition({defaults}.bundled, {m.group('trusted')}, {defaults}.owner)",
        text,
    )
    if part in BOOTED:
        text = re.sub(r"(?<![A-Za-z0-9_.])TestComposition\(", f"Test{name}Composition.Boot(", text)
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
