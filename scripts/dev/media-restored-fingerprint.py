import argparse
import json
import os
from pathlib import Path
import runpy
import subprocess
import time


TABLES = ("assets", "media_links", "asset_links", "media_checks")


def identifier(name):
    return '"' + name.replace('"', '""') + '"'


def fingerprint(binary, database):
    checked = runpy.run_path(str(Path(__file__).with_name("media-restored-copy.py")))["checked_name"]
    database = checked(database)
    environment = dict(os.environ)
    environment["PGOPTIONS"] = environment.get("PGOPTIONS", "") + " -c default_transaction_read_only=on -c statement_timeout=600000 -c timezone=UTC"

    def query(statement):
        return subprocess.check_output([str(Path(binary) / "psql"), "--host", "127.0.0.1", "--port", "55473", "--username", "histmersion", "--dbname", database, "-X", "-At", "-v", "ON_ERROR_STOP=1", "-c", statement], env=environment, text=True).strip()

    started = time.monotonic()
    tables = {}
    for table in TABLES:
        columns = json.loads(query(f"SELECT json_agg(json_build_array(column_name,data_type) ORDER BY ordinal_position) FROM information_schema.columns WHERE table_schema='public' AND table_name='{table}'"))
        keys = json.loads(query(f"SELECT json_agg(k.column_name ORDER BY k.ordinal_position) FROM information_schema.table_constraints t JOIN information_schema.key_column_usage k USING (constraint_catalog,constraint_schema,constraint_name) WHERE t.table_schema='public' AND t.table_name='{table}' AND t.constraint_type='PRIMARY KEY'"))
        if not columns or not keys:
            raise ValueError(f"no complete owned-table shape or primary key: {table}")
        encoded = []
        for name, kind in columns:
            field = identifier(name)
            encoded.append(f"ROW(octet_length({field}),encode(sha256({field}),'hex'))" if kind == "bytea" else field)
        row = "ROW(" + ",".join(encoded) + ")::text"
        order = ",".join(identifier(key) for key in keys)
        result = json.loads(query(f"SELECT json_build_object('rows',count(*),'sha256',encode(sha256(convert_to(coalesce(string_agg(encode(sha256(convert_to({row},'UTF8')),'hex'),'' ORDER BY {order}),''),'UTF8')),'hex')) FROM public.{identifier(table)}"))
        result["byte_totals"] = {
            name: int(query(f"SELECT coalesce(sum(octet_length({identifier(name)})),0) FROM public.{identifier(table)}"))
            for name, kind in columns if kind == "bytea"
        }
        result["columns"] = [name for name, _ in columns]
        result["primary_key"] = keys
        tables[table] = result
    return {"database": database, "port": 55473, "elapsed_seconds": round(time.monotonic() - started, 3), "tables": tables}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--pg-bin", required=True)
    parser.add_argument("--database", action="append", required=True)
    args = parser.parse_args()
    results = [fingerprint(args.pg_bin, name) for name in args.database]
    same = all(result["tables"] == results[0]["tables"] for result in results)
    print(json.dumps({"copies": results, "same": same}, indent=2, sort_keys=True))
    if not same:
        raise SystemExit(1)
