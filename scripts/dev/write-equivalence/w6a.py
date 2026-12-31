import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import urllib.error
import urllib.request
import urllib.parse

from calls import Calls


parser = argparse.ArgumentParser()
parser.add_argument("base")
parser.add_argument("side", choices=["master", "next"])
parser.add_argument("answers")
args = parser.parse_args()
address = urllib.parse.urlsplit(args.base)
if address.scheme != "http" or address.hostname not in {"127.0.0.1", "localhost"}:
    raise SystemExit("this scenario sends writes only to an isolated loopback server")
root = Path(__file__).resolve().parents[3]
lane = os.environ.get("HISTMERSION_EQUIVALENCE_LANE", "l1ingest")
if not re.fullmatch("[a-z0-9_]+", lane):
    raise SystemExit("the lane must contain only lowercase letters, digits and underscores")
if os.environ.get("HISTMERSION_TEST_DB_PORT", "55473") != "55473":
    raise SystemExit("this scenario connects only to test port 55473")
database = f"histmersion_{lane}_{args.side}_test"
pg = Path(os.environ.get("HISTMERSION_PG_BIN", root / "runtime/postgres/.pixi/envs/default/bin"))
scratch = Path(os.environ.get("HISTMERSION_EQUIVALENCE_DIR", root / "target/write-equivalence"))
home = scratch / f"{args.side}-home"
data = (root / "modules/server/util/src/test/resources/ingest/zq-upload.pdf").read_bytes()
sha = hashlib.sha256(data).hexdigest()
prefix = "zqingest"
key = prefix + "2026_fixture"
duplicate = prefix + "2026_duplicate"
empty = prefix + "2026_empty"
calls = Calls(args.base, args.answers)


def sql(statement):
    return subprocess.check_output(
        [str(pg / "psql"), "-h", "127.0.0.1", "-p", "55473", "-U", "histmersion",
         "-d", database, "-XAt", "-v", "ON_ERROR_STOP=1", "-c", statement],
        text=True,
    ).strip()


def record(name, method, path, status, body):
    calls.out.write(json.dumps({"name": name, "method": method, "path": path,
                                "status": status, "body": body}) + "\n")
    calls.out.flush()


def upload(name, query, payload):
    path = "/api/ingest?" + query
    request = urllib.request.Request(args.base + path, data=payload, method="POST",
                                     headers={"Content-Type": "application/octet-stream"})
    try:
        with urllib.request.urlopen(request, timeout=600) as response:
            status, body = response.status, response.read().decode()
    except urllib.error.HTTPError as refused:
        status, body = refused.code, refused.read().decode()
    record(name, "POST", path, status, body)
    return status, json.loads(body)


def original(name, citekey):
    path = f"/api/sources/{citekey}/original"
    try:
        with urllib.request.urlopen(args.base + path, timeout=600) as response:
            stored = response.read()
            status = response.status
            body = json.dumps({"bytes": len(stored), "sha256": hashlib.sha256(stored).hexdigest(),
                               "disposition": response.headers.get("Content-Disposition")})
    except urllib.error.HTTPError as refused:
        status, body = refused.code, refused.read().decode()
    record(name, "GET", path, status, body)


try:
    status, _ = calls.call("put fixture", "PUT", f"/api/sources/{key}",
                           {"title": "Ingest equivalence fixture", "authors": ["Zq Fixture"]})
    assert status == 200
    sql(f"UPDATE sources SET sha256 = '{sha}' WHERE citekey = '{key}'")
    status, accepted = upload("upload fixture", f"citekey={key}&filename=fixture.pdf", data)
    assert status == 202
    job = accepted["jobId"]
    assert re.fullmatch("[0-9a-f-]{36}", job)
    context = sql("SELECT json_build_object('kind',kind,'citekey',citekey,'sha256',sha256,"
                  f"'acquireItem',acquire_item)::text FROM jobs WHERE id = '{job}'")
    record("recorded job context", "SQL", "jobs", 200, context)
    assert hashlib.sha256((home / "originals" / f"{sha}.pdf").read_bytes()).hexdigest() == sha
    original("original fixture", key)
    assert upload("duplicate refused", f"citekey={duplicate}&filename=fixture.pdf", data)[0] == 409
    assert upload("duplicate forced", f"citekey={duplicate}&filename=fixture.pdf&force=true", data)[0] == 202
    assert upload("empty refused", f"citekey={empty}", b"")[0] == 400
    assert upload("invalid citekey", "citekey=Bad%20Key", data)[0] == 400
    assert upload("missing item", f"citekey={key}&acquireItem=99999", data)[0] == 404

finally:
    calls.close()
    log = Path(args.answers)
    rows = []
    for line in log.read_text().splitlines():
        row = json.loads(line)
        row["body"] = row["body"].replace(str(home.resolve()), "TMP").replace(str(home), "TMP")
        try:
            body = json.loads(row["body"])
            if isinstance(body, dict) and "jobId" in body:
                body["jobId"] = "UUID"
                row["body"] = json.dumps(body)
        except ValueError:
            pass
        rows.append(json.dumps(row))
    log.write_text("\n".join(rows) + "\n")
