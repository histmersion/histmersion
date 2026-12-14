import argparse
import contextlib
import hashlib
import io
import json
import os
from pathlib import Path
import runpy
import subprocess
import urllib.error
import urllib.parse
import urllib.request


PREFIX = "m7-s2-oracle-"


def renamed(value, source):
    if isinstance(value, list):
        return [renamed(item, source) for item in value]
    if isinstance(value, dict):
        return {key: renamed(item, source) for key, item in value.items()}
    if isinstance(value, str):
        for name in ("fig-a-again.png", "fig-a.png", "fig-b.png", "fig-c.jpg", "bad.png", "empty.png", "none.png", "nope.png"):
            value = value.replace(name, PREFIX + name)
        return value.replace("zqfig2001_tell", source)
    return value


def literal(value):
    return "'" + value.replace("'", "''") + "'"


def replay(binary, master_database, next_database, master_port, next_port):
    root = Path(__file__).resolve().parents[2]
    check = runpy.run_path(str(root / "scripts/dev/media-restored-copy.py"))["checked_name"]
    master_database, next_database = check(master_database), check(next_database)
    if master_database == next_database or master_port == next_port or any(port < 1024 or port > 65535 or port in (5432, 55473, 55573) for port in (master_port, next_port)):
        raise ValueError("a write comparison requires independent copies and servers")
    with contextlib.redirect_stdout(io.StringIO()):
        runpy.run_path(str(root / "scripts/dev/media-oracle-fixtures.py"))["verify"](root)
    fixture = root / "modules/server/src/test/resources/oracle/media/http"
    captures = [json.loads(line) for line in (fixture / "captures.jsonl").read_text().splitlines()]
    read_tool = runpy.run_path(str(root / "scripts/dev/media-restored-read.py"))
    fingerprint = runpy.run_path(str(root / "scripts/dev/media-restored-fingerprint.py"))["fingerprint"]
    identifier = runpy.run_path(str(root / "scripts/dev/media-restored-fingerprint.py"))["identifier"]

    def sql(database, statement):
        environment = dict(os.environ)
        environment["PGOPTIONS"] = environment.get("PGOPTIONS", "") + " -c default_transaction_read_only=on -c timezone=UTC"
        return subprocess.check_output([str(Path(binary) / "psql"), "-h", "127.0.0.1", "-p", "55473", "-U", "histmersion", "-d", database, "-X", "-At", "-v", "ON_ERROR_STOP=1", "-c", statement], text=True, env=environment).strip()

    source = sql(master_database, "SELECT citekey FROM assets WHERE citekey IS NOT NULL ORDER BY uid LIMIT 1")
    if not source or source != sql(next_database, "SELECT citekey FROM assets WHERE citekey IS NOT NULL ORDER BY uid LIMIT 1"):
        raise ValueError("the copies do not share their data-derived source")
    for database in (master_database, next_database):
        if sql(database, f"SELECT count(*) FROM assets WHERE name LIKE '{PREFIX}%' ") != "0":
            raise ValueError("probe figures already exist; nothing was written")

    def source_hash(database, stable=False):
        record = "to_jsonb(s) - 'updated_at'" if stable else "to_jsonb(s)"
        return sql(database, f"SELECT encode(sha256(convert_to(({record})::text,'UTF8')),'hex') FROM sources s WHERE citekey={literal(source)}")

    def state(database):
        return {"tables": fingerprint(binary, database)["tables"], "source_sha256": source_hash(database)}

    def owner_state(database):
        return json.loads(sql(database, """SELECT json_build_object(
          'map_last', (SELECT coalesce(max(id),0) FROM map_changes),
          'map_sha256', (SELECT encode(sha256(convert_to(coalesce(jsonb_agg(to_jsonb(t) ORDER BY id),'[]'::jsonb)::text,'UTF8')),'hex') FROM map_changes t),
          'tombstones_sha256', (SELECT encode(sha256(convert_to(coalesce(jsonb_agg(to_jsonb(t) ORDER BY uid),'[]'::jsonb)::text,'UTF8')),'hex') FROM tombstones t))"""))

    def owner_delta(database, before):
        old_hash = sql(database, f"SELECT encode(sha256(convert_to(coalesce(jsonb_agg(to_jsonb(t) ORDER BY id),'[]'::jsonb)::text,'UTF8')),'hex') FROM map_changes t WHERE id <= {before['map_last']}")
        if old_hash != before["map_sha256"] or owner_state(database)["tombstones_sha256"] != before["tombstones_sha256"]:
            raise ValueError("a source figure write changed existing map records or tombstones")
        return sql(database, f"SELECT coalesce(jsonb_agg(to_jsonb(t)-'id' ORDER BY id),'[]'::jsonb)::text FROM map_changes t WHERE id > {before['map_last']}")

    baseline = {side: state(database) for side, database in (("master", master_database), ("next", next_database))}
    if baseline["master"] != baseline["next"]:
        raise ValueError("write comparison baselines differ")
    columns = baseline["master"]["tables"]["assets"]["columns"]

    def asset_hash(database, normalized=False):
        values = []
        for name in columns:
            field = identifier(name)
            if name in ("bytes", "thumb"):
                values.append(f"ROW(octet_length({field}),encode(sha256({field}),'hex'))")
            elif normalized and name in ("uid", "origin", "updated_at"):
                values.append(f"CASE WHEN name LIKE '{PREFIX}%' THEN NULL ELSE {field} END")
            else:
                values.append(field)
        row = "ROW(" + ",".join(values) + ")::text"
        where = "" if normalized else f" WHERE name NOT LIKE '{PREFIX}%'"
        order = f"(CASE WHEN name LIKE '{PREFIX}%' THEN 'new/'||name ELSE 'old/'||uid::text END) COLLATE \"C\""
        return sql(database, f"SELECT encode(sha256(convert_to(coalesce(string_agg(encode(sha256(convert_to({row},'UTF8')),'hex'),'' ORDER BY {order}),''),'UTF8')),'hex') FROM assets{where}")

    old = {side: asset_hash(database) for side, database in (("master", master_database), ("next", next_database))}
    stable_sources = {side: source_hash(database, stable=True) for side, database in (("master", master_database), ("next", next_database))}
    path_source = urllib.parse.quote(source, safe="")

    def send(port, method, path, body):
        request = urllib.request.Request(f"http://127.0.0.1:{port}{path}", data=json.dumps(body).encode(), method=method, headers={"Content-Type": "application/json"})
        try:
            response = urllib.request.urlopen(request, timeout=30)
        except urllib.error.HTTPError as error:
            response = error
        with response:
            payload = response.read()
            metadata = {"status": response.status, "mime": response.headers.get("Content-Type")}
            return metadata, payload

    def checked(artifact):
        value = (fixture / artifact["file"]).read_bytes()
        if hashlib.sha256(value).hexdigest() != artifact["sha256"]:
            raise ValueError("an original write artifact changed")
        return json.loads(value)

    results = []
    unchanged = None
    for index in range(4, 13):
        capture = captures[index]
        method = capture["request"]["method"]
        if method not in ("POST", "PATCH") or not capture["request"]["path"].startswith("/api/sources/zqfig2001_tell/assets"):
            raise ValueError("the retained original source-write sequence changed")
        original_path = capture["request"]["path"]
        path = renamed(original_path, source).replace(source, path_source)
        asked = renamed(checked(capture["request"]["body"]), source)
        expected = renamed(checked(capture["response"]["body"]), source)
        refused = capture["response"]["status"] >= 400
        if refused and unchanged is None:
            unchanged = {side: state(database) for side, database in (("master", master_database), ("next", next_database))}
        step = {"original_capture": index, "status": capture["response"]["status"], "answers": {}}
        owner_changes = {}
        source_changes = {}
        for side, port in (("master", master_port), ("next", next_port)):
            database = master_database if side == "master" else next_database
            previous_owner = owner_state(database)
            previous_source = source_hash(database)
            body = asked
            if method == "PATCH" and side == "next":
                detail, payload = read_tool["read"](port, path + "/detail")
                revision = json.loads(payload)["revision"] if detail["status"] == 200 else 0
                body = dict(asked, revision=revision)
            metadata, payload = send(port, method, path, body)
            if metadata["status"] != capture["response"]["status"]:
                raise ValueError(f"write status differs at original capture {index}: {side} {metadata['status']}")
            expected_metadata = {"mime": "application/json", "status": capture["response"]["status"]}
            before = read_tool["answer"](path + "/detail" if method == "PATCH" else path, expected_metadata, json.dumps(expected).encode())
            after = read_tool["answer"](path + "/detail" if method == "PATCH" else path, metadata, payload, next_side=side == "next")
            changed = read_tool["differences"](before, after)
            if changed:
                raise ValueError(f"write answer differs at original capture {index}: {side}; fields={','.join(changed[:10])}")
            if refused and state(master_database if side == "master" else next_database) != unchanged[side]:
                raise ValueError(f"refusal changed stored state at original capture {index}: {side}")
            if refused and owner_state(database) != previous_owner:
                raise ValueError(f"refusal changed owner effects at original capture {index}: {side}")
            owner_changes[side] = owner_delta(database, previous_owner)
            source_changes[side] = source_hash(database) != previous_source
            step["answers"][side] = {"same": True, "response_bytes": len(payload), "response_sha256": hashlib.sha256(payload).hexdigest()}
        if owner_changes["master"] != owner_changes["next"] or source_changes["master"] != source_changes["next"]:
            raise ValueError(f"owner effects differ at original capture {index}")
        step["owner_effects"] = {"same": True, "source_touched": source_changes["next"], "ordered_map_records": len(json.loads(owner_changes["next"])), "map_sha256": hashlib.sha256(owner_changes["next"].encode()).hexdigest(), "preexisting_map_records_and_tombstones_unchanged": True}
        if not refused:
            unchanged = None
        step["refusal_preserves_all_owned_rows_and_source"] = refused
        results.append(step)
    after = {side: state(database) for side, database in (("master", master_database), ("next", next_database))}
    for side, database in (("master", master_database), ("next", next_database)):
        if old[side] != asset_hash(database) or stable_sources[side] != source_hash(database, stable=True):
            raise ValueError("a pre-existing asset or unrelated source field changed")
        for table in ("media_links", "asset_links", "media_checks"):
            if after[side]["tables"][table] != baseline[side]["tables"][table]:
                raise ValueError("source figure writes changed another owned table")
        if after[side]["tables"]["assets"]["rows"] != baseline[side]["tables"]["assets"]["rows"] + 3:
            raise ValueError("source upload deduplication changed the expected row count")
    normalized = {side: asset_hash(database, normalized=True) for side, database in (("master", master_database), ("next", next_database))}
    if normalized["master"] != normalized["next"]:
        raise ValueError("final owned rows differ beyond generated probe identities and update times")
    return {"port": 55473, "original_captures": results, "added_rows_per_copy": 3, "final_assets_sha256": normalized, "preexisting_assets_unchanged": True, "source_fields_preserved_except_touch_time": True, "all_other_owned_tables_unchanged": True, "generated_probe_fields": ["uid", "origin", "updated_at"], "same": True}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--pg-bin", required=True)
    parser.add_argument("--master-database", required=True)
    parser.add_argument("--next-database", required=True)
    parser.add_argument("--master-port", type=int, required=True)
    parser.add_argument("--next-port", type=int, required=True)
    args = parser.parse_args()
    print(json.dumps(replay(args.pg_bin, args.master_database, args.next_database, args.master_port, args.next_port), indent=2, sort_keys=True))
