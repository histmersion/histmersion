import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import runpy
import selectors
import signal
import subprocess
import tempfile
import time


def serve(side, database):
    if side not in ("master", "next"):
        raise ValueError("a media comparison serves only master or next")
    root = Path(__file__).resolve().parents[2]
    checked = runpy.run_path(str(Path(__file__).with_name("media-restored-copy.py")))["checked_name"]
    database = checked(database)
    tree = root if side == "next" else root / "target/m7-media-master"
    fixture = None
    installed = False
    if side == "master":
        pin = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tree, text=True).strip()
        if pin != "4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21":
            raise ValueError("the restored comparison needs pinned master")
        status = subprocess.check_output(["git", "status", "--porcelain"], cwd=tree, text=True)
        capture = " M modules/server/src/test/scala/com/histmersion/server/MediaOracleSuite.scala\n"
        if status not in ("", capture):
            raise ValueError("the pinned fixture contains unexpected changes")
        if status and subprocess.check_output(["git", "diff", "--no-color"], cwd=tree) != Path(__file__).with_name("media-oracle-fixture.patch").read_bytes():
            raise ValueError("the pinned capture patch changed")
        fixture = tree / "modules/server/src/test/scala/com/histmersion/server/MediaRestoredMain.scala"
        with fixture.open("xb") as output:
            output.write(Path(__file__).with_name("media-restored-master.scala.fixture").read_bytes())
        installed = True
    process = None
    digest = hashlib.sha256()
    diagnostic_bytes = 0
    compiler_errors = []
    ready = False
    try:
        with tempfile.TemporaryDirectory(prefix="hm-m7-restored-", dir="/tmp") as directory:
            temporary = Path(directory)
            config = temporary / "isolated.conf"
            fields = {
                "db.url": f"jdbc:postgresql://127.0.0.1:55473/{database}",
                "db.user": "histmersion",
                "db.password": "",
                "backups.dir": str(temporary / "backups"),
                "bundles.dir": str(temporary / "bundles"),
                "runtime.data-dir": str(temporary / "runtime"),
                "converter.spool-dir": str(temporary / "converter"),
                "acquire.spool-dir": str(temporary / "acquire"),
                "basemap.dir": str(temporary / "basemap"),
            }
            config.write_text("histmersion {\n" + "\n".join(key + " = " + json.dumps(value) for key, value in fields.items()) + "\ninit.auto = false\nserver.shutdown-grace-seconds = 0\n}\n")
            environment = {key: value for key, value in os.environ.items() if not key.startswith("HISTMERSION_")}
            environment.update({
                "HISTMERSION_CONFIG": str(config),
                "HISTMERSION_DB_URL": f"jdbc:postgresql://127.0.0.1:55473/{database}",
                "HISTMERSION_DB_USER": "histmersion",
                "HISTMERSION_DB_PASS": "",
                "HISTMERSION_SHUTDOWN_GRACE": "0",
                "JAVA_TOOL_OPTIONS": environment.get("JAVA_TOOL_OPTIONS", "") + f" -Djava.awt.headless=true -Djava.io.tmpdir={temporary}",
            })
            process = subprocess.Popen(["sbt", "--server", "-batch", f"server/Test/runMain com.histmersion.server.MediaRestoredMain {database}" if side == "next" else "server/Test/runMain com.histmersion.server.MediaRestoredMain"], cwd=tree, env=environment, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, start_new_session=True)
            started = time.monotonic()
            with selectors.DefaultSelector() as selector:
                selector.register(process.stdout, selectors.EVENT_READ)
                pending = b""
                while selector.get_map():
                    if time.monotonic() - started > 1200:
                        raise TimeoutError("the isolated media server exceeded twenty minutes")
                    for key, _ in selector.select(timeout=0.5):
                        chunk = os.read(key.fileobj.fileno(), 65536)
                        if not chunk:
                            selector.unregister(key.fileobj)
                            continue
                        digest.update(chunk)
                        diagnostic_bytes += len(chunk)
                        pending += chunk
                        lines = pending.split(b"\n")
                        pending = lines.pop()
                        for line in lines:
                            plain = re.sub(rb"\x1b\[[0-9;]*m", b"", line)
                            marker = re.fullmatch(rb"(?:\[info\] )?M7_MEDIA_PORT (\d+)\r?", plain)
                            if not ready and plain.startswith(b"[error]") and len(compiler_errors) < 100:
                                compiler_errors.append(plain.decode("utf-8", errors="replace"))
                            if marker:
                                port = int(marker.group(1))
                                ready = True
                                print(json.dumps({"side": side, "database": database, "http_port": port}), flush=True)
            code = process.wait(timeout=30)
            print(json.dumps({"side": side, "exit_code": code, "diagnostic_bytes": diagnostic_bytes, "diagnostic_sha256": digest.hexdigest()}), flush=True)
            if code:
                if not ready:
                    print(json.dumps({"startup_errors": compiler_errors}), flush=True)
                raise RuntimeError("the isolated media server failed; private diagnostics were not retained")
    finally:
        if process is not None:
            if process.poll() is None:
                os.killpg(process.pid, signal.SIGTERM)
                try:
                    process.wait(timeout=30)
                except subprocess.TimeoutExpired:
                    os.killpg(process.pid, signal.SIGKILL)
                    process.wait(timeout=30)
            process.stdout.close()
        if installed:
            fixture.unlink()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--side", choices=("master", "next"), required=True)
    parser.add_argument("--database", required=True)
    args = parser.parse_args()
    serve(args.side, args.database)
