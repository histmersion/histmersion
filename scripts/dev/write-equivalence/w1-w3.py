import json
import sys

from calls import Calls

calls = Calls(sys.argv[1], sys.argv[2])
call = calls.call

status, text = call("citekeys", "GET", "/api/citekeys")
live = sorted(json.loads(text))
print(len(live), "citekeys", file=sys.stderr)

for citekey in live:
    call(f"tag add {citekey}", "PATCH", f"/api/sources/{citekey}", {"tags": {"add": ["zq-equiv"]}})
    call(f"tag remove {citekey}", "PATCH", f"/api/sources/{citekey}", {"tags": {"remove": ["zq-equiv"]}})

statuses = ["foundational", "current", "contested", "superseded", "debunked", "retracted", "unassessed"]
periods = [(-10000000, -9999000), (-5340001, -5310002), (-3300, -1200), (-1, 1), (1990, 2026), (10, 5)]
for index, citekey in enumerate(live[:10]):
    path = f"/api/sources/{citekey}"
    call(f"metadata set {citekey}", "PATCH", path, {"metadata": {
        "title": f"Zq Title {index}", "authors": ["Zqauthor, Ann", "Zqwriter, Bo"], "year": 1999,
        "venue": "Zq Venue", "doi": f"10.9999/zq.{index}", "status": "contested",
        "provenance": "zq provenance", "calibreId": str(900000 + index)}})
    call(f"metadata clear {citekey}", "PATCH", path,
         {"metadata": {"clear": ["year", "venue", "doi", "provenance", "calibreId"]}})
    call(f"metadata null {citekey}", "PATCH", path, {"metadata": {"year": None, "venue": None}})
    call(f"metadata set and clear {citekey}", "PATCH", path, {"metadata": {"year": 2000, "clear": ["year"]}})
    for status_word in statuses:
        call(f"status {status_word} {citekey}", "PATCH", path, {"metadata": {"status": status_word}})
    for start, end in periods:
        call(f"period {start} {end} {citekey}", "PATCH", path, {"period": {"start": start, "end": end}})
    call(f"stale {citekey}", "PATCH", path, {"ifUpdatedAt": "2000-01-01T00:00:00Z", "tags": {"add": ["zq-stale"]}})
    call(f"texts {citekey}", "PATCH", path, {"summary": f"Zq summary {index}.", "notes": f"Zq notes [[{live[index + 1]}]].",
                                             "topics": ["zq topic"], "regions": ["Zqland"]})
    call(f"tags replace {citekey}", "PATCH", path, {"tags": {"replace": ["zq-a", "zq-b"]}})
    call(f"findings add {citekey}", "PATCH", path, {"findings": {"add": [
        {"claim": f"Zq claim {index}.", "region": "Zqland", "lon": 30.5, "lat": 40.25, "periodStart": -1450,
         "periodEnd": -1200, "periodName": "Zq period", "tags": ["zq-claim"], "confidence": "low"}]}})
    call(f"edges add {citekey}", "PATCH", path, {"edges": {"add": [
        {"dst": live[index + 20], "kind": "challenges"}, {"dst": "zqnowhere2026_none", "kind": "references"}]}})
    call(f"edges remove {citekey}", "PATCH", path, {"edges": {"remove": [{"dst": live[index + 20], "kind": "challenges"}]}})
    call(f"superseded with edge {citekey}", "PATCH", path, {"metadata": {"status": "superseded"},
                                                            "edges": {"add": [{"dst": live[index + 40], "kind": "superseded_by"}]}})
    call(f"read back {citekey}", "GET", f"{path}?body=false")

for index in range(5):
    citekey = f"zqequiv202{index}_source"
    call(f"put {citekey}", "PUT", f"/api/sources/{citekey}", {
        "title": f"Zq Equivalence {index}", "authors": ["Zqauthor, Ann"], "year": 2020 + index, "venue": "Zq Venue",
        "status": "current", "topics": ["bronze age"], "regions": ["Zqland"], "tags": ["zq-equiv"],
        "periodStart": -1500, "periodEnd": -1200, "summary": f"On equivalence {index}.",
        "notes": f"See [[{live[100 + index]}]] and [[zqequiv202{(index + 1) % 5}_source]].",
        "body": f"# Zq {index}\n\n## Part\n\nThe walls of Zq {index} fell.\n",
        "findings": [{"claim": f"Zq {index} fell.", "region": "Zqland", "lon": 31.0, "lat": 41.0, "periodStart": -1300,
                      "periodEnd": -1250, "periodName": "Zq", "tags": ["zq"], "confidence": "high"}],
        "edges": [{"dst": live[200 + index], "kind": "references"}, {"dst": f"zqequiv202{(index + 1) % 5}_source", "kind": "cites"},
                  {"dst": "zqnot2030_yet", "kind": "references"}]})
call("put refused: unknown key", "PUT", "/api/sources/zqequiv2030_x", {"title": "x", "nope": 1})
call("edges resolve", "POST", "/api/edges/resolve")

renames = [("zqequiv2020_source", "zqequiv2020_renamed"), (live[300], live[300] + "_renamed"),
           (live[301], live[301] + "_renamed"), ("zqequiv2020_renamed", "zqequiv2020_source"),
           (live[302], live[303]), (live[304], "zqwalls"), (live[305], live[305]), ("zqnone2000_x", "zqnone2001_x")]
for source, target in renames:
    call(f"rename {source} -> {target}", "POST", f"/api/sources/{source}/rename", {"newCitekey": target})
call("aliases", "GET", "/api/source-aliases")

deletes = ["zqequiv2021_source", "zqequiv2022_source", live[400], live[401], "zqnone2000_x", live[300]]
for citekey in deletes:
    call(f"delete dry run {citekey}", "POST", f"/api/sources/{citekey}/delete", {"apply": False})
    call(f"delete {citekey}", "POST", f"/api/sources/{citekey}/delete", {"apply": True})
    call(f"read deleted {citekey}", "GET", f"/api/sources/{citekey}?body=false")
call("citekeys after", "GET", "/api/citekeys")
calls.close()
