import re
import sys
from pathlib import Path

ANSWERS = {
    "util": "UtilAnswers",
    "personal": "PersonalAnswers",
    "automation-runs": "RunsAnswers",
    "automation-agents": "AgentsAnswers",
    "catalogue": "CatalogueAnswers",
    "media": "MediaAnswers",
    "library": "LibraryAnswers",
    "research": "ResearchAnswers",
    "data": "ResearchAnswers",
}


def main(listing):
    for line in Path(listing).read_text().splitlines():
        if not line.strip():
            continue
        part, relative = line.split()
        path = Path(f"modules/server/{part}/src/test/scala/com/histmersion/server") / relative
        text = path.read_text()
        parts = list(ANSWERS)
        higher = {ANSWERS[above] for above in parts[parts.index(part) + 1:]} - {ANSWERS[part]}
        names = "|".join(["ServerAnswers"] + sorted(higher))
        rewritten = re.sub(rf"\b(?:{names})\(\)", f"{ANSWERS[part]}()", text)
        if rewritten != text:
            path.write_text(rewritten)
            print(path)


main(sys.argv[1])
