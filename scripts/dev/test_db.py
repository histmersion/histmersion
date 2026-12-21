#!/usr/bin/env python3
import argparse
import os
from pathlib import Path
import shutil
import socket
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
MARKER = ".histmersion-test-db"


RAM_DISK = Path("/dev/shm")
CI_PORT = 55432


def location(port, directory):
    raw = Path(directory).absolute()
    if any(p.is_symlink() for p in [raw, *raw.parents]):
        raise ValueError("refusing a symlinked test database path")
    resolved = raw.resolve()
    if port == CI_PORT:
        if RAM_DISK not in resolved.parents:
            raise ValueError(f"port {CI_PORT} is CI's throwaway cluster, allowed only below {RAM_DISK}")
        return resolved
    if port != 55473:
        raise ValueError(f"test PostgreSQL is allowed only on port 55473 (or {CI_PORT} on CI's RAM disk)")
    target = ROOT / "target"
    if target not in resolved.parents or resolved == target:
        raise ValueError("test database must be below this checkout's target/")
    return resolved


def operate(action, port, directory, pg):
    directory = location(port, directory)
    log = Path(str(directory) + ".log")
    marker = directory / MARKER

    def command(tool, *args, check=True):
        return subprocess.run([str(pg / tool), *map(str, args)], check=check,
                              stdout=sys.stderr, stderr=sys.stderr)

    if action == "up":
        if directory.exists() or log.exists() or log.is_symlink():
            raise ValueError("test database output already exists; use test-db-down for an owned cluster")
        with socket.socket() as probe:
            probe.bind(("127.0.0.1", port))
        directory.parent.mkdir(parents=True, exist_ok=True)
        directory.mkdir()
        started = False
        starting = False
        try:
            command("initdb", "-D", directory, "-U", "histmersion", "--auth=trust", "-E", "UTF8", "--locale=C")
            marker.write_text(str(port), encoding="utf-8")
            starting = True
            command("pg_ctl", "-D", directory, "-l", log, "-w", "-o",
                    f"-p {port} -c listen_addresses=127.0.0.1 -c unix_socket_directories='' -c max_connections=300", "start")
            started = True
            command("createdb", "-h", "127.0.0.1", "-p", port, "-U", "histmersion", "histmersion_test")
        except BaseException:
            status = command("pg_ctl", "-D", directory, "status", check=False).returncode if starting else 3
            if started or status == 0:
                command("pg_ctl", "-D", directory, "-m", "fast", "-w", "stop")
            elif status != 3:
                raise ValueError("cannot confirm failed test cluster is stopped; inspect its target directory")
            if directory.exists():
                shutil.rmtree(directory)
            log.unlink(missing_ok=True)
            raise
        print(f"HISTMERSION_TEST_DB_URL=jdbc:postgresql://127.0.0.1:{port}/histmersion_test")
        print(f"HISTMERSION_PG_BIN_DIR={pg}")
        print(f"PATH={pg}{os.pathsep}{os.environ['PATH']}")
    elif action == "down":
        if (marker.is_symlink() or not marker.is_file()
                or marker.read_text(encoding="utf-8") != str(port)):
            raise ValueError("refusing to stop or delete a cluster without this recipe's ownership marker")
        status = command("pg_ctl", "-D", directory, "status", check=False).returncode
        if status == 0:
            command("pg_ctl", "-D", directory, "-m", "fast", "-w", "stop")
        elif status != 3:
            raise ValueError("cannot confirm test cluster is stopped; refusing deletion")
        shutil.rmtree(directory)
        log.unlink(missing_ok=True)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=["up", "down"])
    parser.add_argument("port", nargs="?", type=int, default=55473)
    parser.add_argument("directory", nargs="?", default=str(ROOT / "target/test-db-55473"))
    args = parser.parse_args()
    try:
        default_pg = ROOT / "runtime/postgres/.pixi/envs/default/bin"
        pg = Path(os.environ.get("HISTMERSION_PG_BIN_DIR", default_pg))
        location(args.port, args.directory)
        if args.action == "up" and pg == default_pg and not (pg / "initdb").is_file():
            subprocess.run(["pixi", "install"], cwd=ROOT / "runtime/postgres", check=True, stdout=sys.stderr)
        operate(args.action, args.port, args.directory, pg)
    except (ValueError, OSError, subprocess.CalledProcessError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
