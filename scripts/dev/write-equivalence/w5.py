import json
import sys

from calls import Calls

calls = Calls(sys.argv[1], sys.argv[2])
call = calls.call

status, text = call("citekeys", "GET", "/api/citekeys")
live = sorted(json.loads(text))
print(len(live), "citekeys", file=sys.stderr)
rerun = sys.argv[3:4] == ["again"]
tripped = sys.argv[4:] if rerun else live
full_key = "zqimport2022_full" if rerun else "zqimport2020_full"

for citekey in tripped:
    _, note = calls.quiet("GET", f"/api/sources/{citekey}/export")
    _, shown = calls.quiet("GET", f"/api/sources/{citekey}")
    scan = json.loads(shown)["source"].get("ocrMarkdown")
    asked = {"text": note, "force": True}
    if scan is not None:
        asked["body"] = scan
    call(f"round trip {citekey}", "POST", "/api/sources/import", asked)
    call(f"read back {citekey}", "GET", f"/api/sources/{citekey}?body=false")


def note(front, body="A note."):
    return "---\n" + front + "---\n\n" + body + "\n"


full = note(
    f"citekey: {full_key}\n"
    "doi: 10.9999/zq.import\n"
    "title: A Full Imported Note\n"
    "authors: [Zqauthor, Ann, 'Zqwriter, Bo']\n"
    "year: 2020\n"
    "venue: Zq Review\n"
    "source: zq provenance\n"
    "calibre_id: 4242\n"
    "status: CONTESTED\n"
    f"superseded_by: {live[10]}\n"
    f"topics: [bronze age, refutes_{live[11]}, challenges_{live[12]}, updates_zqnowhere2026_x]\n"
    "regions: [Zqland]\n"
    "tags: [zq-import]\n"
    "period_start: -1200\n"
    "period_end: -1500\n"
    "cited_by_count: 7\n"
    "influential_citations: 2\n"
    f"summary: On [[{live[13]}]] and [[late_bronze_age]].\n"
    "findings:\n"
    "  - claim: the walls fell\n"
    "    region: Zqland\n"
    "    lat: 40.5\n"
    "    lon: 30.25\n"
    "    period_start: -1250\n"
    "    period_end: -1300\n"
    "    period_name: Zq\n"
    "    tags: [zq-claim]\n"
    "    confidence: High\n"
    "    significance: primary_topic\n"
    "  - claim: a half point\n"
    "    lat: 41.0\n"
    "    significance: mention\n",
    f"See [[{live[14]}|the survey]], [[{live[14]}]], [[{full_key}]], [[sea_peoples]] and [[Bronze_Age]].",
)
call("import a full note", "POST", "/api/sources/import", {"text": full, "body": "# Zq\n\n## Walls\n\nThey\u0000 fell.\n"})
call("read the full note", "GET", f"/api/sources/{full_key}")
call("neighbors of the full note", "GET", f"/api/neighbors/{full_key}")
call("import it again, older", "POST", "/api/sources/import", {"text": full, "mtime": 1})
call("import it again, newer", "POST", "/api/sources/import", {"text": full, "mtime": 4102444800000})
call("import it again, older, forced", "POST", "/api/sources/import", {"text": full, "mtime": 1, "force": True})
call("read it after the forced import", "GET", f"/api/sources/{full_key}")
call(
    "import a note with an unknown significance",
    "POST",
    "/api/sources/import",
    {"text": note("citekey: zqaside2026_x\nfindings:\n  - claim: an aside\n    significance: aside\n")},
)
call("import a note with no front matter", "POST", "/api/sources/import", {"text": "no front matter"})
call("import a note with no closing line", "POST", "/api/sources/import", {"text": "---\ncitekey: zqopen2020_x\n"})
call("import a note with no citekey", "POST", "/api/sources/import", {"text": note("title: Unnamed\n")})
call(
    "import a note named by the request",
    "POST",
    "/api/sources/import",
    {"text": note("year: 2021\n"), "citekey": "zqasked2021_named"},
)
call("read the named note", "GET", "/api/sources/zqasked2021_named?body=false")
call(
    "import a note with a byte-order mark",
    "POST",
    "/api/sources/import",
    {"text": "﻿" + note("citekey: zqbom2022_note\ntitle: Marked\n")},
)
call("read the marked note", "GET", "/api/sources/zqbom2022_note?body=false")
call(
    "import a note with a malformed citekey",
    "POST",
    "/api/sources/import",
    {"text": note("citekey: Not A Key\ntitle: Bad\n")},
)
call(
    "import a note with an unknown status",
    "POST",
    "/api/sources/import",
    {"text": note("citekey: zqstatus2023_lost\nstatus: lost\nyear: '2023'\n")},
)
call("read the unknown status", "GET", "/api/sources/zqstatus2023_lost?body=false")
_, aliases = calls.quiet("GET", "/api/source-aliases")
formers = json.loads(aliases)
if formers:
    former = sorted(row["alias"] for row in formers)[0]
    call("import a note under a former citekey", "POST", "/api/sources/import", {"text": note(f"citekey: {former}\n")})
far_north = "zqfar2024_north"
call(
    "import a note with a latitude out of range",
    "POST",
    "/api/sources/import",
    {"text": note(f"citekey: {far_north}\nfindings:\n  - claim: far north\n    lat: 95.0\n    lon: 10.0\n")},
)
call("import an unknown key", "POST", "/api/sources/import", {"text": note("citekey: zqkey2025_x\n"), "nope": 1})
call("citekeys after", "GET", "/api/citekeys")
calls.close()
