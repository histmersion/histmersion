import argparse
import base64
import datetime
import hashlib
import json
from pathlib import Path
import re
import runpy
import subprocess


ARCHIVE_SHA256 = "e7bb95afe1becbc71a9eebfe0396e7c3cdadf1ef9afe92b0503e362832ea7aaa"
DATABASES = ("histmersion_m7_s3_master_test", "histmersion_m7_s3_next_test")
PREFIX = "m7-s2-oracle-"


def copy_token(value):
    return value.translate(str.maketrans({"\\": "\\\\", "\t": "\\t", "\n": "\\n", "\r": "\\r", "\b": "\\b", "\f": "\\f", "\v": "\\v"})).encode()


def original_touch(binary, archive, source):
    process = subprocess.Popen([str(Path(binary) / "pg_restore"), "--data-only", "--schema=public", "--table=sources", "--file=-", str(archive)], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
    columns = None
    found = None
    try:
        for line in process.stdout:
            header = re.fullmatch(rb"COPY public\.sources \((.*?)\) FROM stdin;\n", line)
            if header:
                columns = header.group(1).decode().split(", ")
            elif columns is not None and line == b"\\.\n":
                columns = None
            elif columns is not None:
                fields = line.rstrip(b"\n").split(b"\t")
                if fields[columns.index("citekey")] == copy_token(source):
                    found = fields[columns.index("updated_at")].decode()
                    datetime.datetime.fromisoformat(found)
                    break
        if found is None:
            raise ValueError("the identified archive has no original source touch value")
        return found
    finally:
        process.stdout.close()
        if process.poll() is None:
            process.terminate()
        process.wait(timeout=30)


def reset(binary, archive):
    root = Path(__file__).resolve().parents[2]
    archive = Path(archive)
    digest = hashlib.sha256()
    with archive.open("rb") as stream:
        while chunk := stream.read(1024 * 1024):
            digest.update(chunk)
    if digest.hexdigest() != ARCHIVE_SHA256:
        raise ValueError("reset requires the exact identified baseline archive")
    literal = runpy.run_path(str(root / "scripts/dev/media-restored-write.py"))["literal"]
    fingerprint = runpy.run_path(str(root / "scripts/dev/media-restored-fingerprint.py"))["fingerprint"]
    baseline = json.loads((root / "target/m7-restored-media-fingerprints.json").read_text())
    if not baseline["same"] or {entry["database"] for entry in baseline["copies"]} != set(DATABASES):
        raise ValueError("the recorded baselines do not identify these two owned copies")
    fixture = root / "modules/server/src/test/resources/oracle/media/http"
    capture = json.loads((fixture / "captures.jsonl").read_text().splitlines()[4])
    body = (fixture / capture["request"]["body"]["file"]).read_bytes()
    if hashlib.sha256(body).hexdigest() != capture["request"]["body"]["sha256"]:
        raise ValueError("the original probe inputs changed")
    expected = {}
    hashes = set()
    for entry in json.loads(body):
        sha = hashlib.sha256(base64.b64decode(entry["base64"], validate=True)).hexdigest()
        if sha not in hashes:
            expected[PREFIX + entry["name"]] = sha
            hashes.add(sha)

    def sql(database, statement):
        return subprocess.check_output([str(Path(binary) / "psql"), "-h", "127.0.0.1", "-p", "55473", "-U", "histmersion", "-d", database, "-X", "-At", "-v", "ON_ERROR_STOP=1", "-c", statement], text=True).strip()

    planned = []
    for database in DATABASES:
        rows = json.loads(sql(database, f"SELECT json_agg(json_build_object('name',name,'sha256',encode(sha256(bytes),'hex'),'source',citekey)) FROM assets WHERE name LIKE '{PREFIX}%'"))
        if not rows or {row["name"]: row["sha256"] for row in rows} != expected:
            raise ValueError("only this run's exact three generated probe figures may be reset")
        sources = {row["source"] for row in rows}
        if len(sources) != 1:
            raise ValueError("the probe figures no longer share one source")
        linked = sql(database, f"SELECT (SELECT count(*) FROM media_links WHERE asset_uid IN (SELECT uid FROM assets WHERE name LIKE '{PREFIX}%')) + (SELECT count(*) FROM asset_links WHERE asset_name LIKE '{PREFIX}%')")
        if linked != "0":
            raise ValueError("a probe acquired links; nothing was reset")
        source = sources.pop()
        planned.append((database, source, original_touch(binary, archive, source)))
    for database, source, touch in planned:
        sql(database, f"BEGIN; SET LOCAL session_replication_role=replica; DELETE FROM assets WHERE name LIKE '{PREFIX}%' AND citekey={literal(source)}; UPDATE sources SET updated_at={literal(touch)}::timestamptz WHERE citekey={literal(source)}; COMMIT")
    verified = [fingerprint(binary, database) for database in DATABASES]
    for entry in verified:
        original = next(value for value in baseline["copies"] if value["database"] == entry["database"])
        if entry["tables"] != original["tables"]:
            raise ValueError("the reset did not restore the original complete media fingerprints")
    print(json.dumps({"databases": list(DATABASES), "port": 55473, "removed_probe_rows_per_copy": 3, "source_touch_restored_from_identified_archive": True, "original_owned_fingerprints_restored": True}, sort_keys=True))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--pg-bin", required=True)
    parser.add_argument("--archive", required=True)
    args = parser.parse_args()
    reset(args.pg_bin, args.archive)
