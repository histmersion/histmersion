import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import runpy
import subprocess
import tempfile
import urllib.error
import urllib.request


SOURCE = "zq_m7_restored_note"


def classpath(log, coursier_cache=None):
    lines = re.sub(r"\x1b\[[0-9;]*m", "", Path(log).read_text()).splitlines()
    entries = [match.group(1) for line in lines if (match := re.search(r"Attributed\(([^)]+)\)", line))]
    root = Path(__file__).resolve().parents[2]
    entries = [entry.split(">")[0].replace("${OUT}", str(root / "target/out")) for entry in entries]
    if coursier_cache is not None:
        entries = [entry.replace("${CSR_CACHE}", str(coursier_cache)) for entry in entries]
    if not entries or any(not Path(entry).exists() for entry in entries):
        raise ValueError("the CLI needs its compiled fullClasspath from sbt")
    return os.pathsep.join(entries)


def local_import(log, port, text, body, figure, coursier_cache):
    compiled = classpath(log, coursier_cache)
    with tempfile.TemporaryDirectory(prefix="hm-m7-note-") as directory:
        root = Path(directory)
        note = root / "wiki/sources" / (SOURCE + ".md")
        converted = root / "md/converted/paper.md"
        image = converted.parent / "figures" / figure["name"]
        config = root / "config"
        for parent in (note.parent, image.parent, config):
            parent.mkdir(parents=True, exist_ok=True)
        note.write_text(text)
        converted.write_text(body)
        image.write_bytes(base64.b64decode(figure["base64"], validate=True))
        environment = {key: value for key, value in os.environ.items() if not key.startswith("HISTMERSION_")}
        environment["HISTMERSION_CONFIG"] = str(config / "histmersion.conf")
        java = Path(environment["JAVA_HOME"]) / "bin/java"
        checks = []
        for form, path in (("file", note), ("directory", note.parent)):
            result = subprocess.run([str(java), "-cp", compiled, "com.histmersion.cli.histmersionCli", "--server", f"http://127.0.0.1:{port}", "--json", "import", str(path), "--force"], cwd=root, env=environment, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=60)
            diagnostics = {"form": form, "exit_code": result.returncode, "stdout_bytes": len(result.stdout), "stdout_sha256": hashlib.sha256(result.stdout).hexdigest(), "stderr_bytes": len(result.stderr), "stderr_sha256": hashlib.sha256(result.stderr).hexdigest()}
            if result.returncode:
                raise ValueError("the local CLI note import failed: " + json.dumps(diagnostics, sort_keys=True))
            checks.append(diagnostics)
        return checks


def differences(before, after, path="$"):
    if isinstance(before, dict) and isinstance(after, dict):
        return [changed for key in sorted(before.keys() | after.keys()) for changed in ([path + "." + key] if key not in before or key not in after else differences(before[key], after[key], path + "." + key))]
    if isinstance(before, list) and isinstance(after, list) and len(before) == len(after):
        return [changed for index, (left, right) in enumerate(zip(before, after)) for changed in differences(left, right, path + f"[{index}]")]
    return [] if before == after else [path]


def replay(binary, master_database, next_database, master_port, next_port, cli_classpath=None, coursier_cache=None):
    root = Path(__file__).resolve().parents[2]
    copy = runpy.run_path(str(Path(__file__).with_name("media-restored-copy.py")))
    databases = {"master": copy["checked_name"](master_database), "next": copy["checked_name"](next_database)}
    if master_database == next_database:
        raise ValueError("a note replay needs independent test copies")
    if master_port == next_port or any(port < 1024 or port > 65535 or port in (5432, 55473, 55573) for port in (master_port, next_port)):
        raise ValueError("two distinct loopback HTTP ports are required")
    ports = {"master": master_port, "next": next_port}
    environment = dict(os.environ)
    environment["PGOPTIONS"] = environment.get("PGOPTIONS", "") + " -c default_transaction_read_only=on -c temp_file_limit=65536"
    fixture = root / "modules/server/src/test/resources/oracle/media/http"
    capture = json.loads((fixture / "captures.jsonl").read_text().splitlines()[4])
    artifact = capture["request"]["body"]
    payload = (fixture / artifact["file"]).read_bytes()
    if hashlib.sha256(payload).hexdigest() != artifact["sha256"]:
        raise ValueError("the retained figure input changed")
    figure = json.loads(payload)[0]
    figure["name"] = "restored-note.png"

    def sql(side, statement):
        return subprocess.check_output([str(Path(binary) / "psql"), "--host", "127.0.0.1", "--port", "55473", "--username", "histmersion", "--dbname", databases[side], "-X", "-At", "-v", "ON_ERROR_STOP=1", "-c", statement], text=True, env=environment).strip()

    def request(side, path, body=None):
        data = None if body is None else json.dumps(body).encode()
        asked = urllib.request.Request(f"http://127.0.0.1:{ports[side]}{path}", data=data, headers={"Content-Type": "application/json"})
        try:
            response = urllib.request.urlopen(asked, timeout=60)
        except urllib.error.HTTPError as error:
            response = error
        with response:
            return response.status, response.read()

    def stable(side):
        expressions = {
            "assets": (f"WHERE citekey IS DISTINCT FROM '{SOURCE}'", "uid"),
            "asset_links": ("", "id"),
            "media_links": (f"WHERE asset_uid NOT IN (SELECT uid FROM assets WHERE citekey='{SOURCE}')", "ROW(asset_uid,target_type,target_id,role)"),
            "media_checks": (f"WHERE target_type <> 'source' OR target_id <> '{SOURCE}'", "ROW(provider,target_type,target_id)"),
            "sources": (f"WHERE citekey <> '{SOURCE}'", "citekey"),
            "source_chunks": (f"WHERE citekey <> '{SOURCE}'", "ROW(citekey,ord)"),
            "source_identifiers": (f"WHERE source_uid NOT IN (SELECT uid FROM sources WHERE citekey='{SOURCE}')", "ROW(source_uid,scheme,value)"),
            "tombstones": ("", "uid"),
        }
        return {table: sql(side, f"WITH hashed AS MATERIALIZED (SELECT {key}::text AS row_key, encode(sha256(convert_to(to_jsonb(t)::text,'UTF8')),'hex') AS row_hash FROM {table} t {where}) SELECT encode(sha256(convert_to(coalesce(string_agg(row_hash,'' ORDER BY row_key COLLATE \"C\"),''),'UTF8')),'hex') FROM hashed") for table, (where, key) in expressions.items()}

    def probe(side):
        source = sql(side, f"SELECT (to_jsonb(s)-'uid'-'origin'-'created_at'-'updated_at')::text FROM sources s WHERE citekey='{SOURCE}'")
        assets = sql(side, f"SELECT coalesce(jsonb_agg(to_jsonb(a)-'uid'-'origin'-'created_at'-'updated_at'-'retrieved_at' ORDER BY name COLLATE \"C\",uid),'[]'::jsonb)::text FROM assets a WHERE citekey='{SOURCE}'")
        links = sql(side, f"SELECT coalesce(jsonb_agg(to_jsonb(l)-'asset_uid'-'created_at' ORDER BY target_type COLLATE \"C\",target_id COLLATE \"C\",role COLLATE \"C\",asset_uid),'[]'::jsonb)::text FROM media_links l WHERE asset_uid IN (SELECT uid FROM assets WHERE citekey='{SOURCE}')")
        chunks = sql(side, f"SELECT coalesce(jsonb_agg(to_jsonb(c) ORDER BY ord),'[]'::jsonb)::text FROM source_chunks c WHERE citekey='{SOURCE}'")
        return {"source": json.loads(source), "assets": json.loads(assets), "links": json.loads(links), "chunks": json.loads(chunks)}

    directory = Path(sql("next", "SHOW data_directory"))
    free_before = copy["available"](directory, 10 * 1024 ** 3)
    for side in databases:
        if sql(side, f"SELECT count(*) FROM sources WHERE citekey='{SOURCE}'") != "0":
            raise ValueError("the note probe already exists; nothing was changed")
    before = {side: stable(side) for side in databases}
    if before["master"] != before["next"]:
        changed = [table for table in before["master"] if before["master"][table] != before["next"][table]]
        raise ValueError("the restored note baselines differ: " + ",".join(changed))
    text = f"---\ncitekey: {SOURCE}\ntitle: Restored note\nmd_path: md/converted/paper.md\n---\nSource notes."
    body = "# Restored note\n![Map](figures/restored-note.png)\n"
    cli = None
    for side in databases:
        if side == "next" and cli_classpath is not None:
            cli = local_import(cli_classpath, next_port, text, body, figure, coursier_cache)
        else:
            attachments = {"assets": [figure]} if side == "master" else {"figures": [{"name": figure["name"], "base64": figure["base64"]}]}
            attribution = {"via": "cli"} if side == "master" and cli_classpath is not None else {}
            status, response = request(side, "/api/sources/import", {"text": text, "body": body, "force": True, **attachments, **attribution})
            if status != 200 or json.loads(response)["imported"] != 1:
                raise ValueError(f"the restored note import failed: {side}, status={status}")
        status, rendered = request(side, f"/api/sources/{SOURCE}/view?section=body")
        if status != 200 or f"/source/{SOURCE}/assets/restored-note.png".encode() not in rendered:
            raise ValueError(f"the original-body figure URL is absent: {side}")
        status, original = request(side, f"/source/{SOURCE}/assets/restored-note.png")
        if status != 200 or original != base64.b64decode(figure["base64"], validate=True):
            raise ValueError(f"the body URL did not return the figure bytes: {side}")
    imported = {side: probe(side) for side in databases}
    imported_differences = differences(imported["master"], imported["next"])
    refusal_shape = f"SELECT jsonb_build_object('source',(SELECT to_jsonb(s) FROM sources s WHERE citekey='{SOURCE}'),'assets',(SELECT jsonb_agg(to_jsonb(a) ORDER BY uid) FROM assets a WHERE citekey='{SOURCE}'),'map',(SELECT jsonb_agg(to_jsonb(m) ORDER BY id) FROM map_changes m))::text"
    before_refusal = sql("next", refusal_shape)
    status, _ = request("next", "/api/sources/import", {"text": text.replace("Restored note", "Refused note"), "body": body, "force": True, "figures": [{"name": "refused.png", "base64": "not base64!"}]})
    if status != 400 or sql("next", refusal_shape) != before_refusal:
        raise ValueError("a refused restored note import changed its source, figures or map effects")
    for side in databases:
        status, report = request(side, "/api/media/covers", {"dryRun": False, "citekey": SOURCE, "covers": False, "illustrations": True})
        if status != 200:
            raise ValueError(f"the restored illustration selection failed: {side}, status={status}")
    selected = {side: probe(side) for side in databases}
    selected_differences = differences(selected["master"], selected["next"])
    for side in databases:
        if stable(side) != before[side]:
            raise ValueError(f"a pre-existing row changed during the note replay: {side}")
    free_after = copy["available"](directory, 10 * 1024 ** 3)
    return {"port": 55473, "same": not imported_differences and not selected_differences, "import_differences": imported_differences, "selection_differences": selected_differences, "original_body_file_round_trip": True, "local_cli": cli, "refusal_preserves_probe_and_map_effects": True, "illustration_selection": True, "preexisting_rows_unchanged": list(before["next"]), "figure_sha256": hashlib.sha256(base64.b64decode(figure["base64"])).hexdigest(), "generated_fields": ["uid", "origin", "created_at", "updated_at", "retrieved_at"], "probe_sha256": hashlib.sha256(json.dumps(selected["next"], sort_keys=True).encode()).hexdigest(), "free_before": free_before, "free_after": free_after, "reserve_bytes": 10 * 1024 ** 3}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--pg-bin", required=True)
    parser.add_argument("--master-database", required=True)
    parser.add_argument("--next-database", required=True)
    parser.add_argument("--master-port", type=int, required=True)
    parser.add_argument("--next-port", type=int, required=True)
    parser.add_argument("--cli-classpath-log")
    parser.add_argument("--coursier-cache", type=Path)
    args = parser.parse_args()
    result = replay(args.pg_bin, args.master_database, args.next_database, args.master_port, args.next_port, args.cli_classpath_log, args.coursier_cache)
    print(json.dumps(result, indent=2, sort_keys=True))
    if not result["same"]:
        raise SystemExit(1)
