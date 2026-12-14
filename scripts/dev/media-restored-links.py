import argparse
import contextlib
import hashlib
import io
import json
import os
from pathlib import Path
import runpy
import subprocess
import time
import urllib.error
import urllib.request


def literal(value):
    return "'" + value.replace("'", "''") + "'"


def valid_ports(master, next_port):
    return master != next_port and all(1024 <= port <= 65535 and port not in (5432, 55473, 55573) for port in (master, next_port))


def accepted(report):
    return report["same"] and report["stored_contract"] and report["within_100ms"]


def replay(binary, master_database, next_database, master_port, next_port):
    root = Path(__file__).resolve().parents[2]
    checked_name = runpy.run_path(str(root / "scripts/dev/media-restored-copy.py"))["checked_name"]
    databases = {"master": checked_name(master_database), "next": checked_name(next_database)}
    if master_database == next_database or not valid_ports(master_port, next_port):
        raise ValueError("a link comparison requires independent isolated copies and HTTP servers")
    with contextlib.redirect_stdout(io.StringIO()):
        runpy.run_path(str(root / "scripts/dev/media-oracle-fixtures.py"))["verify"](root)
    fixture = root / "modules/server/src/test/resources/oracle/media/http"
    captures = [json.loads(line) for line in (fixture / "captures.jsonl").read_text().splitlines()]
    read_tool = runpy.run_path(str(root / "scripts/dev/media-restored-read.py"))
    source_tool = runpy.run_path(str(root / "scripts/dev/media-restored-write.py"))
    fingerprint = runpy.run_path(str(root / "scripts/dev/media-restored-fingerprint.py"))["fingerprint"]

    def sql(database, statement):
        environment = dict(os.environ)
        environment["PGOPTIONS"] = environment.get("PGOPTIONS", "") + " -c default_transaction_read_only=on -c timezone=UTC"
        try:
            return subprocess.check_output([str(Path(binary) / "psql"), "-h", "127.0.0.1", "-p", "55473", "-U", "histmersion", "-d", database, "-X", "-At", "-v", "ON_ERROR_STOP=1", "-c", statement], text=True, env=environment, stderr=subprocess.PIPE).strip()
        except subprocess.CalledProcessError as error:
            raise ValueError(f"an isolated SQL read failed: code={error.returncode}, stderr_sha256={hashlib.sha256(error.stderr.encode()).hexdigest()}") from None

    def digest(database, table, where=""):
        return sql(database, f"SELECT encode(sha256(convert_to(coalesce(jsonb_agg(to_jsonb(t) ORDER BY to_jsonb(t)::text),'[]'::jsonb)::text,'UTF8')),'hex') FROM {table} t {where}")

    sources = {side: sql(database, "SELECT citekey FROM assets WHERE name = 'm7-s2-oracle-fig-a.png' ORDER BY uid LIMIT 1") for side, database in databases.items()}
    if not sources["master"] or sources["master"] != sources["next"]:
        raise ValueError("the copies do not share their retained source-figure probes")
    source = sources["master"]
    for database in databases.values():
        if sql(database, "SELECT count(*) FROM asset_links") != "0":
            raise ValueError("semantic links already exist; nothing was written")
        if sql(database, f"SELECT count(*) FROM assets WHERE citekey={literal(source)} AND name IN ('m7-s2-oracle-fig-a.png','m7-s2-oracle-fig-b.png','m7-s2-oracle-fig-c.jpg')") != "3":
            raise ValueError("the retained source-figure probe set is incomplete")

    def owner(database):
        return {"source": digest(database, "sources", f"WHERE citekey={literal(source)}"), "map": digest(database, "map_changes")}

    def state(database):
        return {"tables": fingerprint(binary, database)["tables"], "owner": owner(database), "tombstones": digest(database, "tombstones")}

    def links(database):
        return json.loads(sql(database, "SELECT coalesce(jsonb_agg(to_jsonb(t)-'id'-'uid'-'origin'-'updated_at' ORDER BY id),'[]'::jsonb)::text FROM asset_links t"))

    def send(port, method, path, body):
        request = urllib.request.Request(f"http://127.0.0.1:{port}{path}", data=json.dumps(body).encode() if body is not None else None, method=method, headers={"Content-Type": "application/json"})
        started = time.perf_counter_ns()
        try:
            response = urllib.request.urlopen(request, timeout=30)
        except urllib.error.HTTPError as error:
            response = error
        with response:
            payload = response.read()
            return {"status": response.status, "mime": response.headers.get("Content-Type"), "milliseconds": (time.perf_counter_ns() - started) / 1e6}, payload

    def artifact(value):
        payload = (fixture / value["file"]).read_bytes()
        if hashlib.sha256(payload).hexdigest() != value["sha256"]:
            raise ValueError("a retained original link artifact changed")
        return json.loads(payload)

    baseline = {side: state(database) for side, database in databases.items()}
    numbers = {side: {} for side in databases}
    identities = {side: {} for side in databases}
    removed = {side: [] for side in databases}
    results = []
    for index in range(13, 23):
        capture = captures[index]
        method = capture["request"]["method"]
        if method not in ("POST", "DELETE") or not capture["request"]["path"].startswith("/api/asset-links"):
            raise ValueError("the retained original link sequence changed")
        asked = source_tool["renamed"](artifact(capture["request"]["body"]), source) if method == "POST" else None
        expected = source_tool["renamed"](artifact(capture["response"]["body"]), source) if index != 19 else None
        refused = capture["response"]["status"] >= 400
        step = {"original_capture": index, "answers": {}, "same": True, "refusal_preserves_all_rows": refused}
        for side, port in (("master", master_port), ("next", next_port)):
            database = databases[side]
            previous = state(database) if refused else None
            path = capture["request"]["path"]
            original_id = int(path.rsplit("/", 1)[1]) if method == "DELETE" else None
            if original_id is not None:
                path = "/api/asset-links/" + str(numbers[side].get(original_id, original_id))
            metadata, payload = send(port, method, path, asked)
            expected_status = 400 if side == "next" and index == 19 else capture["response"]["status"]
            if metadata["status"] != expected_status:
                raise ValueError(f"unexpected link status at capture {index}: {side} {metadata['status']}")
            if index == 19:
                step["same"] = False
                step["required_typed_relation_refusal"] = {"master": 500, "next": 400}
            else:
                value = json.loads(payload)
                if metadata["status"] < 400:
                    number = expected["id"]
                    if method == "POST":
                        numbers[side][number] = value["id"]
                        identity = json.loads(sql(database, f"SELECT json_build_object('uid',uid,'origin',origin)::text FROM asset_links WHERE id={int(value['id'])}"))
                        identities[side][number] = identity
                    elif value["id"] != numbers[side].get(number, number):
                        raise ValueError("a deletion did not retain its returned identity")
                    value = dict(value, id=number)
                before = read_tool["answer"](path, {"status": capture["response"]["status"], "mime": "application/json"}, json.dumps(expected).encode())
                after = read_tool["answer"](path, metadata, json.dumps(value).encode(), next_side=side == "next")
                changed = read_tool["differences"](before, after)
                if changed:
                    raise ValueError(f"link answer differs at capture {index}: {side}; fields={','.join(changed[:10])}")
            if refused and state(database) != previous:
                raise ValueError(f"a refused link request changed stored state: capture {index}, {side}")
            if owner(database) != baseline[side]["owner"]:
                raise ValueError("a semantic link request changed the source or map records")
            if method == "DELETE" and metadata["status"] == 200:
                identity = identities[side][original_id]
                row = json.loads(sql(database, f"SELECT to_jsonb(t)::text FROM tombstones t WHERE uid={literal(identity['uid'])}::uuid"))
                if row["kind"] != "asset-link" or row["origin"] != identity["origin"]:
                    raise ValueError("a deleted link lost its tombstone identity or origin")
                removed[side].append(identity["uid"])
            clause = "" if not removed[side] else "WHERE uid NOT IN (" + ",".join(literal(uid) + "::uuid" for uid in removed[side]) + ")"
            if digest(database, "tombstones", clause) != baseline[side]["tombstones"]:
                raise ValueError("a semantic link request changed an existing tombstone")
            step["answers"][side] = {"status": metadata["status"], "milliseconds": metadata["milliseconds"], "response_bytes": len(payload), "response_sha256": hashlib.sha256(payload).hexdigest()}
        if links(master_database) != links(next_database):
            raise ValueError(f"stored semantic links differ at capture {index}")
        step["stored_rows_same"] = True
        results.append(step)
    final = {side: state(database) for side, database in databases.items()}
    for side in databases:
        for table in ("assets", "media_links", "media_checks"):
            if final[side]["tables"][table] != baseline[side]["tables"][table]:
                raise ValueError("semantic links changed an unrelated media table")
    digest_links = hashlib.sha256(json.dumps(links(next_database), sort_keys=True, separators=(",", ":")).encode()).hexdigest()
    return {"port": 55473, "requests": results, "same": all(step["same"] for step in results), "stored_contract": True, "within_100ms": all(step["answers"]["next"]["milliseconds"] <= 100 for step in results), "links": len(links(next_database)), "normalized_links_sha256": digest_links, "existing_media_rows_source_map_and_tombstones_unchanged": True, "normalization": "new link numeric ids, uid, origin and updated_at; generated deletion times; existing rows are retained exactly", "databases": databases}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--pg-bin", required=True)
    parser.add_argument("--master-database", required=True)
    parser.add_argument("--next-database", required=True)
    parser.add_argument("--master-port", type=int, required=True)
    parser.add_argument("--next-port", type=int, required=True)
    args = parser.parse_args()
    report = replay(args.pg_bin, args.master_database, args.next_database, args.master_port, args.next_port)
    print(json.dumps(report, sort_keys=True))
    raise SystemExit(0 if accepted(report) else 1)
