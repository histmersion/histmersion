import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import selectors
import shutil
import subprocess
import time


def checked_name(name):
    if len(name) > 63 or not re.fullmatch(r"[a-z][a-z0-9_]*_test", name):
        raise ValueError("a media copy needs a lowercase database name ending in _test")
    return name


def available(directory, reserve):
    free = shutil.disk_usage(directory).free
    if reserve <= 0 or free <= reserve:
        raise ValueError("insufficient disk headroom for an isolated media restore")
    return free


def restore(binary, archive, database, reserve):
    database = checked_name(database)
    archive = Path(archive).resolve()
    with archive.open("rb") as source:
        if source.read(5) != b"PGDMP":
            raise ValueError("the source is not a custom-format PostgreSQL archive")
    binary = Path(binary).resolve()
    connection = ["--host", "127.0.0.1", "--port", "55473", "--username", "histmersion"]

    def scalar(statement, name="histmersion_test"):
        return subprocess.check_output([str(binary / "psql"), *connection, "--dbname", name, "-X", "-At", "-c", statement], text=True).strip()

    directory = Path(scalar("SHOW data_directory"))
    if not directory.is_dir():
        raise ValueError("the test cluster's local disk cannot be measured")
    before = available(directory, reserve)
    exists = scalar(f"SELECT count(*) FROM pg_database WHERE datname = '{database}'")
    if exists != "0":
        raise ValueError("the requested test database already exists; nothing was changed")
    subprocess.run([str(binary / "createdb"), *connection, "--template", "template0", "--locale", "C", "--encoding", "UTF8", database], check=True)
    process = None
    output = hashlib.sha256()
    length = 0
    started = time.monotonic()
    try:
        process = subprocess.Popen([str(binary / "pg_restore"), *connection, "--dbname", database, "--single-transaction", "--exit-on-error", "--no-owner", "--no-privileges", str(archive)], stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        with selectors.DefaultSelector() as selector:
            selector.register(process.stdout, selectors.EVENT_READ)
            while selector.get_map():
                available(directory, reserve)
                if time.monotonic() - started > 7200:
                    raise TimeoutError("the isolated media restore exceeded two hours")
                for key, _ in selector.select(timeout=0.5):
                    data = os.read(key.fileobj.fileno(), 65536)
                    if data:
                        output.update(data)
                        length += len(data)
                    else:
                        selector.unregister(key.fileobj)
        code = process.wait(timeout=30)
        if code:
            raise RuntimeError(f"pg_restore exited {code}; diagnostic bytes={length}, sha256={output.hexdigest()}")
        size = int(scalar("SELECT pg_database_size(current_database())", database))
        print(json.dumps({"archive": archive.name, "database": database, "port": 55473, "database_bytes": size, "free_before": before, "free_after": available(directory, reserve), "elapsed_seconds": round(time.monotonic() - started, 3), "diagnostic_bytes": length, "diagnostic_sha256": output.hexdigest()}, sort_keys=True))
    except BaseException:
        if process is not None and process.poll() is None:
            process.terminate()
            process.wait(timeout=30)
        subprocess.run([str(binary / "dropdb"), *connection, database], check=True)
        raise
    finally:
        if process is not None and process.stdout is not None:
            process.stdout.close()


def cloned(binary, source, database, reserve):
    source = checked_name(source)
    database = checked_name(database)
    if source == database:
        raise ValueError("a media clone needs two distinct test databases")
    binary = Path(binary).resolve()
    connection = ["--host", "127.0.0.1", "--port", "55473", "--username", "histmersion"]

    def scalar(statement, name="histmersion_test"):
        return subprocess.check_output([str(binary / "psql"), *connection, "--dbname", name, "-X", "-At", "-c", statement], text=True).strip()

    directory = Path(scalar("SHOW data_directory"))
    if not directory.is_dir():
        raise ValueError("the test cluster's local disk cannot be measured")
    before = available(directory, reserve)
    if scalar(f"SELECT count(*) FROM pg_database WHERE datname = '{database}'") != "0":
        raise ValueError("the requested test database already exists; nothing was changed")
    if scalar(f"SELECT count(*) FROM pg_database WHERE datname = '{source}'") != "1":
        raise ValueError("the source test database does not exist")
    environment = dict(os.environ)
    environment["PGOPTIONS"] = environment.get("PGOPTIONS", "") + " -c file_copy_method=clone"
    started = time.monotonic()
    subprocess.run([str(binary / "createdb"), *connection, "--template", source, "--strategy", "file_copy", database], env=environment, check=True)
    try:
        after = available(directory, reserve)
        print(json.dumps({"source": source, "database": database, "port": 55473, "method": "CLONE FILE_COPY", "database_bytes": int(scalar("SELECT pg_database_size(current_database())", database)), "free_before": before, "free_after": after, "elapsed_seconds": round(time.monotonic() - started, 3)}, sort_keys=True))
    except BaseException:
        subprocess.run([str(binary / "dropdb"), *connection, database], check=True)
        raise


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--pg-bin", required=True)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--archive")
    source.add_argument("--template")
    parser.add_argument("--database", required=True)
    parser.add_argument("--reserve-gib", type=int, default=10)
    args = parser.parse_args()
    if args.archive:
        restore(args.pg_bin, args.archive, args.database, args.reserve_gib * 1024 ** 3)
    else:
        cloned(args.pg_bin, args.template, args.database, args.reserve_gib * 1024 ** 3)
