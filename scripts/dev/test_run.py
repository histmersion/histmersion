#!/usr/bin/env python3
import argparse
import os
import subprocess
import sys
from urllib.parse import urlsplit

import build_parts

ROOT = build_parts.ROOT


def database_url(value):
    if not value.startswith("jdbc:postgresql://"):
        raise ValueError("test database must be a PostgreSQL JDBC URL")
    url = urlsplit(value.removeprefix("jdbc:"))
    name = url.path.removeprefix("/")
    if (url.hostname not in {"127.0.0.1", "localhost"} or url.port != 55473
            or not name.endswith("_test") or "/" in name or not name.isidentifier()
            or url.username or url.password or url.query or url.fragment):
        raise ValueError("test database must be local on 55473 with a name ending _test")
    return value


def run(mode, requested, environment):
    if mode == "test-quick":
        subprocess.run(["bash", "scripts/enforcement/format-check.sh"], cwd=ROOT, check=True)
    parts = build_parts.load()
    if requested:
        unknown = set(requested) - parts.keys()
        if unknown:
            raise ValueError("unknown parts: " + ", ".join(sorted(unknown)))
        selected = sorted(set(requested))
    elif mode == "test-quick":
        selected = build_parts.affected(build_parts.changed(environment.get("HISTMERSION_TEST_BASE", "next-base")), parts)
    else:
        selected = sorted(parts)
    if not selected:
        print("no sbt part affected; use just test-scripts for developer scripts")
        return 0
    env = dict(environment)
    own = not env.get("HISTMERSION_TEST_DB_URL")
    env["HISTMERSION_TEST_DB_URL"] = database_url(
        env.get("HISTMERSION_TEST_DB_URL") or "jdbc:postgresql://127.0.0.1:55473/histmersion_test")
    pg = env.get("HISTMERSION_PG_BIN_DIR", str(ROOT / "runtime/postgres/.pixi/envs/default/bin"))
    env["HISTMERSION_PG_BIN_DIR"] = pg
    env["PATH"] = pg + os.pathsep + env["PATH"]
    db = ["bash", "scripts/dev/test-db.sh"]
    if own:
        subprocess.run([*db, "up"], cwd=ROOT, env=env, check=True)
    try:
        command = "testOnly *" if mode == "test-it" else "; ".join(f"{part}/testOnly *" for part in selected)
        return subprocess.run(["bash", "scripts/dev/sbt.sh", command], cwd=ROOT, env=env).returncode
    finally:
        if own:
            subprocess.run([*db, "down"], cwd=ROOT, env=env, check=True)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=["test-it", "test-quick"])
    parser.add_argument("parts", nargs="*")
    args = parser.parse_args()
    try:
        return run(args.mode, args.parts, os.environ)
    except (ValueError, subprocess.CalledProcessError) as error:
        print(str(error), file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
