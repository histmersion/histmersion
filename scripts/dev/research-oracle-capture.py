import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from urllib.parse import urlparse


def clean_sql(dumped):
    kept = bytearray()
    position = 0
    while position < len(dumped):
        start = position
        if dumped.startswith((b"--", b"/*"), position):
            if dumped.startswith(b"--", position):
                end = dumped.find(b"\n", position)
                position = len(dumped) if end < 0 else end
            else:
                position += 2
                depth = 1
                while position < len(dumped) and depth:
                    if dumped.startswith(b"/*", position):
                        depth += 1
                        position += 2
                    elif dumped.startswith(b"*/", position):
                        depth -= 1
                        position += 2
                    else:
                        position += 1
                if depth:
                    raise ValueError("pg_dump ended inside a SQL comment")
            line_start = dumped.rfind(b"\n", 0, start) + 1
            if not dumped[line_start:start].strip() and (position == len(dumped) or dumped[position:position + 1] == b"\n"):
                del kept[len(kept) - (start - line_start):]
                position += position < len(dumped)
            else:
                kept.extend(b" " + b"\n" * dumped[start:position].count(b"\n"))
        elif (
            dumped.startswith((b"\\restrict ", b"\\unrestrict "), position)
            and not dumped[dumped.rfind(b"\n", 0, position) + 1:position].strip()
        ):
            end = dumped.find(b"\n", position)
            position = len(dumped) if end < 0 else end + 1
        elif dumped[position:position + 1] in (b"'", b'"'):
            quote = dumped[position:position + 1]
            escaped = (
                quote == b"'" and position > 0 and dumped[position - 1:position].lower() == b"e"
                and (position < 2 or not (
                    dumped[position - 2:position - 1].isalnum() or dumped[position - 2:position - 1] == b"_"
                ))
            )
            position += 1
            while position < len(dumped):
                if escaped and dumped[position:position + 1] == b"\\":
                    position += 2
                elif dumped.startswith(quote * 2, position):
                    position += 2
                elif dumped[position:position + 1] == quote:
                    position += 1
                    break
                else:
                    position += 1
            else:
                raise ValueError("pg_dump ended inside a quoted SQL value")
            kept.extend(dumped[start:position])
        elif dumped[position:position + 1] == b"$" and (
            match := re.match(rb"\$(?:[a-zA-Z_][a-zA-Z_0-9]*)?\$", dumped[position:])
        ):
            delimiter = match.group()
            end = dumped.find(delimiter, position + len(delimiter))
            if end < 0:
                raise ValueError("pg_dump ended inside a dollar-quoted SQL value")
            position = end + len(delimiter)
            kept.extend(dumped[start:position])
        else:
            kept.append(dumped[position])
            position += 1
    return bytes(kept)


def capture(url, database, method, path, label, body=""):
    parsed = urlparse(url.removeprefix("jdbc:"))
    if parsed.hostname != "127.0.0.1" or parsed.port != 55473 or not parsed.path.endswith("_test"):
        raise ValueError("research capture requires 127.0.0.1:55473/*_test")
    destination = Path(os.environ["HISTMERSION_ORACLE_FIXTURE_DIR"])
    destination.mkdir(parents=True, exist_ok=True)
    tables = (
        "sources", "source_aliases", "source_links", "source_chunks", "findings", "finding_places",
        "edges", "unresolved_edges",
        "articles", "article_versions", "article_links", "article_aliases",
        "article_critique_reasons", "review_ledgers", "uid_aliases", "alias_tombstones",
        "tombstones", "jobs", "agent_steps", "agent_managers", "manager_items",
        "goals", "goal_links", "approvals",
    )
    pg = Path(os.environ["HISTMERSION_PG_BIN"])
    dumped = subprocess.check_output([
        str(pg / "pg_dump"), "--data-only", "--column-inserts", "--no-owner", "--no-privileges",
        "--dbname", url.removeprefix("jdbc:"),
        *(f"--table=public.{table}" for table in tables),
    ])
    sql = b"SET session_replication_role = replica;\n" + clean_sql(dumped)
    digest = hashlib.sha256(sql).hexdigest()
    name = f"checkpoint-{digest}.sql"
    (destination / name).write_bytes(sql)
    manifest = destination / "captures.jsonl"
    with manifest.open("a") as output:
        output.write(json.dumps(dict(database=database, method=method, path=path, step=label,
                                     fixture=name, sha256=digest, body=body), sort_keys=True) + "\n")

def finalize(directory, tree, commit, patch):
    import csv
    import xml.etree.ElementTree as ET

    destination = Path(directory)
    results = {}
    for suite, count in (("ResearchOracleSuite", 4), ("ArticleReviewHttpSuite", 1)):
        reports = list(Path(tree).glob(f"target/out/jvm/*/*server/test-reports/TEST-com.histmersion.server.{suite}.xml"))
        if len(reports) != 1:
            raise ValueError(f"expected one report for {suite}")
        report = ET.parse(reports[0]).getroot()
        if int(report.attrib["tests"]) != count or any(int(report.attrib.get(key, "0")) for key in ("failures", "errors", "skipped")):
            raise ValueError(f"{suite} did not pass every scenario")
        results[suite] = count
    captures = [json.loads(line) for line in (destination / "captures.jsonl").read_text().splitlines()]
    for entry in captures:
        if hashlib.sha256((destination / entry["fixture"]).read_bytes()).hexdigest() != entry["sha256"]:
            raise ValueError("a checkpoint hash does not match")
    with (destination / "ledger.tsv").open() as source:
        ledger = list(csv.DictReader(source, delimiter="\t", quoting=csv.QUOTE_NONE))
    for entry in ledger:
        if entry["method"]:
            database = "art" if entry["file"] == "articles" else entry["file"]
            if not any(c["database"] == database and c["method"] == entry["method"] and c["step"] == entry["heading"][3:] for c in captures):
                raise ValueError(f"no read checkpoint for {entry['heading']}")
    answers = {}
    for name in ("articles", "lint", "exchange", "links"):
        data = (destination / f"{name}.txt").read_bytes()
        pinned = subprocess.check_output(["git", "show", f"{commit}:modules/server/src/test/resources/oracle/research/{name}.txt"])
        if data != pinned:
            raise ValueError(f"the answer file changed: {name}")
        answers[name] = hashlib.sha256(data).hexdigest()
    provenance = dict(master=commit, suites=results, answers=answers, captures=len(captures),
                      fixtures=len({c["fixture"] for c in captures}), port=55473,
                      patch=hashlib.sha256(Path(patch).read_bytes()).hexdigest(),
                      capture_tool=hashlib.sha256(Path(__file__).read_bytes()).hexdigest())
    (destination / "capture-provenance.json").write_text(json.dumps(provenance, indent=2, sort_keys=True) + "\n")


def sanitize(directory):
    destination = Path(directory)
    manifest = destination / "captures.jsonl"
    original_manifest = manifest.read_bytes()
    captures = [json.loads(line) for line in original_manifest.splitlines()]
    rewritten = {}
    fixtures = {}
    for entry in captures:
        name = entry["fixture"]
        if name != f"checkpoint-{entry['sha256']}.sql":
            raise ValueError("a checkpoint hash or name does not match")
        if name not in rewritten:
            data = (destination / name).read_bytes()
            if hashlib.sha256(data).hexdigest() != entry["sha256"]:
                raise ValueError("a checkpoint hash does not match")
            sql = clean_sql(data)
            digest = hashlib.sha256(sql).hexdigest()
            rewritten[name] = (f"checkpoint-{digest}.sql", digest)
            fixtures[f"checkpoint-{digest}.sql"] = sql
        name, digest = rewritten[name]
        entry.update(fixture=name, sha256=digest)
    if all(old == new for old, (new, _) in rewritten.items()):
        return
    provenance_file = destination / "capture-provenance.json"
    original_provenance = provenance_file.read_bytes()
    provenance = json.loads(original_provenance)
    provenance.update(capture_tool=hashlib.sha256(Path(__file__).read_bytes()).hexdigest(),
                      captures=len(captures), fixtures=len(fixtures),
                      sanitization=dict(source_capture_tool=provenance["capture_tool"],
                                        source_provenance_sha256=hashlib.sha256(original_provenance).hexdigest(),
                                        source_manifest_sha256=hashlib.sha256(original_manifest).hexdigest()))
    for name, sql in fixtures.items():
        (destination / name).write_bytes(sql)
    manifest.write_text("".join(json.dumps(entry, sort_keys=True) + "\n" for entry in captures))
    provenance_file.write_text(json.dumps(provenance, indent=2, sort_keys=True) + "\n")
    for name in rewritten.keys() - fixtures.keys():
        (destination / name).unlink()


if __name__ == "__main__":
    if sys.argv[1] == "--finalize":
        finalize(*sys.argv[2:])
    elif sys.argv[1] == "--sanitize":
        sanitize(*sys.argv[2:])
    else:
        capture(*sys.argv[1:])
