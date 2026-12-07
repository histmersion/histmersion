import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
from urllib.parse import urlparse


def capture(url, database, method, path, label, body=""):
    parsed = urlparse(url.removeprefix("jdbc:"))
    if parsed.hostname != "127.0.0.1" or parsed.port != 55473 or not parsed.path.endswith("_test"):
        raise ValueError("research capture requires 127.0.0.1:55473/*_test")
    destination = Path(os.environ["HISTMERSION_ORACLE_FIXTURE_DIR"])
    destination.mkdir(parents=True, exist_ok=True)
    tables = (
        "sources", "source_aliases", "source_links", "edges", "unresolved_edges",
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
    kept = []
    quoted = False
    for line in dumped.split(b"\n"):
        if not quoted and line.startswith((b"\\restrict ", b"\\unrestrict ", b"-- Dumped ", b"-- Started ", b"-- Completed ")):
            continue
        kept.append(line)
        if quoted or not line.startswith(b"--"):
            quoted ^= line.count(b"'") % 2 == 1
    if quoted:
        raise ValueError("pg_dump ended inside a quoted SQL value")
    sql = b"SET session_replication_role = replica;\n" + b"\n".join(kept)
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


if __name__ == "__main__":
    if sys.argv[1] == "--finalize":
        finalize(*sys.argv[2:])
    else:
        capture(*sys.argv[1:])
