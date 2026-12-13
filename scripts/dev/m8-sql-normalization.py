import argparse
import importlib.util
import json
import os
from pathlib import Path
import subprocess
from urllib.parse import urlparse


ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("m8_capture", ROOT / "scripts/dev/m8-oracle-capture.py")
CAPTURE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(CAPTURE)


def sample(source, normalized):
    references = [json.loads(line) for line in (normalized / "captures.jsonl").read_text().splitlines()]
    selected = []
    for reference in references:
        record = json.loads(CAPTURE.verify_artifact(normalized, reference))
        if (record["suite"] == "DataOracleSuite" and record["database"].endswith("_work_test")
                and record["path"] == "/api/bundle" and record["method"] == "GET"):
            old = record["source_sql_snapshots"]["snapshot"]
            new = record["checkpoint"]["snapshot"]
            CAPTURE.verify_artifact(normalized, new)
            original = source / f"{old}.sql"
            if CAPTURE.digest(original.read_bytes()) != old:
                raise ValueError("the source checkpoint hash changed")
            selected.append((original, normalized / new["file"], old, new["sha256"]))
    if not selected:
        raise ValueError("no populated work checkpoint was generated")
    return selected[-1]


def verify(source, normalized, output, url, pg):
    versions = CAPTURE.preflight(url, pg)
    admin = CAPTURE.target(url)
    original, cleaned, old_hash, new_hash = sample(source, normalized)
    names = ("histmersion_m8_raw_fixture_test", "histmersion_m8_clean_fixture_test")

    def psql(database, *arguments):
        return subprocess.check_output([str(pg / "psql"), "--username", "histmersion", "--dbname", database,
                                        "--set=ON_ERROR_STOP=1", *arguments], stderr=subprocess.STDOUT)

    existing = psql(admin, "-Atc", "SELECT datname FROM pg_database WHERE datname IN "
                    "('histmersion_m8_raw_fixture_test','histmersion_m8_clean_fixture_test')").strip()
    if existing:
        raise ValueError("normalization proof requires absent scratch databases")
    created = []
    try:
        dumps = []
        for name, fixture in zip(names, (original, cleaned)):
            subprocess.check_call([str(pg / "createdb"), "--username", "histmersion", "--maintenance-db", admin, name])
            created.append(name)
            database = urlparse(admin)._replace(path="/" + name).geturl()
            psql(database, "--single-transaction", "--file", str(fixture))
            dumped = subprocess.check_output([str(pg / "pg_dump"), "--username", "histmersion", "--dbname", database,
                                               "--data-only", "--column-inserts", "--no-owner", "--no-privileges"])
            dumps.append(CAPTURE.clean_sql(dumped))
        if dumps[0] != dumps[1]:
            raise ValueError("procedural comment normalization changed table rows or bytea")
        report = dict(source=old_hash, normalized=new_hash, rows_sha256=CAPTURE.digest(dumps[0]),
                      row_bytes=len(dumps[0]), port=55473, tools=versions, equal=True)
        output.write_text(json.dumps(report, indent=2, sort_keys=True) + "\n")
        print("Both generated checkpoints restored; all table rows and bytea are byte-identical")
    finally:
        for name in reversed(created):
            subprocess.check_call([str(pg / "dropdb"), "--username", "histmersion", "--maintenance-db", admin, name])


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--normalized", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--url", default=os.environ.get("HISTMERSION_TEST_DB_URL", ""))
    parser.add_argument("--pg", type=Path, default=ROOT / "runtime/postgres/.pixi/envs/default/bin")
    options = parser.parse_args()
    verify(options.source, options.normalized, options.output, options.url, options.pg)
