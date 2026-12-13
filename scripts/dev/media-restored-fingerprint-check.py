import argparse
from pathlib import Path
import runpy
import subprocess
import uuid


def check(binary):
    tool = runpy.run_path(str(Path(__file__).with_name("media-restored-fingerprint.py")))
    database = "m7_fingerprint_" + uuid.uuid4().hex + "_test"
    connection = ["--host", "127.0.0.1", "--port", "55473", "--username", "histmersion"]
    binary = Path(binary)

    def sql(statement):
        return subprocess.check_output([str(binary / "psql"), *connection, "--dbname", database, "-X", "-At", "-v", "ON_ERROR_STOP=1", "-c", statement], text=True)

    subprocess.run([str(binary / "createdb"), *connection, "--template", "template0", database], check=True)
    try:
        sql(";".join(f"CREATE TABLE {table} (id integer PRIMARY KEY, label text, original bytea, thumbnail bytea)" for table in tool["TABLES"]))
        sql("INSERT INTO assets VALUES (2,'second',decode('0102','hex'),NULL),(1,'first',decode('0304','hex'),decode('','hex'))")
        before = tool["fingerprint"](binary, database)["tables"]
        sql("DELETE FROM assets; INSERT INTO assets VALUES (1,'first',decode('0304','hex'),decode('','hex')),(2,'second',decode('0102','hex'),NULL)")
        assert tool["fingerprint"](binary, database)["tables"] == before, "insertion order changed the fingerprint"
        sql("UPDATE assets SET original=decode('0103','hex') WHERE id=2")
        changed = tool["fingerprint"](binary, database)["tables"]
        assert changed["assets"]["sha256"] != before["assets"]["sha256"], "same-length byte changes were missed"
        assert changed["assets"]["byte_totals"] == before["assets"]["byte_totals"]
        sql("UPDATE assets SET original=decode('0102','hex'),thumbnail=decode('','hex') WHERE id=2")
        assert tool["fingerprint"](binary, database)["tables"]["assets"]["sha256"] != before["assets"]["sha256"], "NULL and empty bytes were conflated"
        sql("UPDATE assets SET thumbnail=NULL WHERE id=2")
        assert tool["fingerprint"](binary, database)["tables"] == before, "restoring the row did not restore its fingerprint"
        print("PASS: primary-key ordering, same-length byte changes, NULL/empty distinction and restored state")
    finally:
        subprocess.run([str(binary / "dropdb"), *connection, database], check=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--pg-bin", required=True)
    check(parser.parse_args().pg_bin)
