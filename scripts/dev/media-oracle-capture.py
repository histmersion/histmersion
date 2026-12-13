import hashlib
import http.client
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
import os
from pathlib import Path
import runpy
import signal
import subprocess
import sys
import tempfile
from urllib.parse import urlparse


def checked_database(url):
    parsed = urlparse(url.removeprefix("jdbc:"))
    if (parsed.hostname != "127.0.0.1" or parsed.port != 55473
            or not parsed.path.endswith("_test") or parsed.username or parsed.password):
        raise ValueError("media capture requires 127.0.0.1:55473/*_test without URL credentials")
    return url.removeprefix("jdbc:")


class Capture:
    def __init__(self, backend, database, name):
        self.backend = urlparse(backend)
        if self.backend.scheme != "http" or self.backend.hostname != "127.0.0.1" or not self.backend.port:
            raise ValueError("the fixture backend must be loopback HTTP")
        self.database = checked_database(database)
        self.name = name
        self.directory = Path(os.environ["HISTMERSION_ORACLE_FIXTURE_DIR"])
        self.directory.mkdir(parents=True, exist_ok=True)
        self.pg = Path(os.environ["HISTMERSION_PG_BIN"])
        self.temporary = os.environ["HISTMERSION_ORACLE_TMP"].encode()
        if not self.temporary.startswith(b"/") or len(self.temporary) < 10:
            raise ValueError("a capture needs its isolated JVM temporary root")
        self.clean_sql = runpy.run_path(str(Path(__file__).with_name("research-oracle-capture.py")))["clean_sql"]

    def portable(self, value):
        return value.replace(self.temporary, b"${MEDIA_ORACLE_TMP}")

    def blob(self, kind, value):
        digest = hashlib.sha256(value).hexdigest()
        name = f"{kind}-{digest}.bin"
        path = self.directory / name
        if path.exists() and path.read_bytes() != value:
            raise ValueError("a content-addressed capture differs")
        path.write_bytes(value)
        return {"file": name, "sha256": digest, "bytes": len(value)}

    def checkpoint(self):
        dumped = subprocess.check_output([
            str(self.pg / "pg_dump"), "--data-only", "--column-inserts", "--no-owner", "--no-privileges",
            "--exclude-table=public.spatial_ref_sys", "--exclude-table=public.flyway_schema_history",
            "--dbname", self.database,
        ])
        source = b"SET session_replication_role = replica;\n" + self.clean_sql(dumped)
        sql = self.portable(source)
        digest = hashlib.sha256(sql).hexdigest()
        name = f"checkpoint-{digest}.sql"
        (self.directory / name).write_bytes(sql)
        return {"file": name, "sha256": digest, "source_sha256": hashlib.sha256(source).hexdigest()}

    def recorded_body(self, kind, body, content_type):
        portable = self.portable(body) if "json" in content_type or content_type.startswith("text/") else body
        return {**self.blob(kind, portable), "source_sha256": hashlib.sha256(body).hexdigest()}

    def headers(self, headers):
        hidden = {"authorization", "cookie", "set-cookie", "x-api-key", "x-histmersion-token"}
        return [[key, "<hidden>" if key.lower() in hidden else value] for key, value in headers]

    def append(self, value):
        with (self.directory / "captures.jsonl").open("a") as output:
            output.write(json.dumps(value, sort_keys=True) + "\n")

    def serve(self):
        capture = self

        class Proxy(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def log_message(self, *_):
                pass

            def forward(self):
                size = int(self.headers.get("Content-Length", "0"))
                body = self.rfile.read(size)
                checkpoint = capture.checkpoint()
                connection = http.client.HTTPConnection(capture.backend.hostname, capture.backend.port, timeout=60)
                try:
                    headers = dict(self.headers.items())
                    headers["Host"] = f"127.0.0.1:{capture.backend.port}"
                    headers["Connection"] = "close"
                    connection.request(self.command, self.path, body, headers)
                    response = connection.getresponse()
                    received = response.read()
                    response_headers = response.getheaders()
                    capture.append({
                        "kind": "http",
                        "database": capture.name,
                        "checkpoint": checkpoint,
                        "request": {
                            "method": self.command,
                            "path": self.path,
                            "headers": capture.headers(self.headers.items()),
                            "body": capture.recorded_body("request", body, self.headers.get("Content-Type", "")),
                        },
                        "response": {
                            "status": response.status,
                            "headers": capture.headers(response_headers),
                            "body": capture.recorded_body("response", received, response.getheader("Content-Type", "")),
                        },
                    })
                    self.send_response_only(response.status, response.reason)
                    for key, value in response_headers:
                        if key.lower() not in {"connection", "transfer-encoding", "content-length"}:
                            self.send_header(key, value)
                    self.send_header("Content-Length", str(len(received)))
                    self.send_header("Connection", "close")
                    self.end_headers()
                    if self.command != "HEAD":
                        self.wfile.write(received)
                    self.close_connection = True
                finally:
                    connection.close()

            do_GET = forward
            do_POST = forward
            do_PUT = forward
            do_PATCH = forward
            do_DELETE = forward
            do_HEAD = forward

        with HTTPServer(("127.0.0.1", 0), Proxy) as server:
            print(f"http://127.0.0.1:{server.server_port}", flush=True)
            signal.signal(signal.SIGTERM, lambda *_: sys.exit(0))
            server.serve_forever()


def verify(directory):
    root = Path(directory)
    captures = [json.loads(line) for line in (root / "captures.jsonl").read_text().splitlines()]
    if not captures:
        raise ValueError("no recorded HTTP exchanges")
    for entry in captures:
        for artifact in (entry["checkpoint"], entry["request"]["body"], entry["response"]["body"]):
            value = (root / artifact["file"]).read_bytes()
            if hashlib.sha256(value).hexdigest() != artifact["sha256"]:
                raise ValueError(f"capture digest differs: {artifact['file']}")
            if any(path in value for path in (b"/Users/", b"/private/var/folders/", b"/var/folders/")):
                raise ValueError(f"a capture contains an unbound local path: {artifact['file']}")
    print(f"verified {len(captures)} HTTP exchanges and every artifact digest")


def run(directory):
    root = Path(__file__).resolve().parents[2]
    destination = Path(directory).resolve()
    destination.mkdir(parents=True, exist_ok=True)
    if (destination / "captures.jsonl").exists():
        raise ValueError("a capture run needs a fresh output directory")
    pin = "4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21"
    tree = root / "target/m7-media-master"
    if not tree.exists():
        subprocess.run(["git", "worktree", "add", "--detach", str(tree), pin], cwd=root, check=True)
    revision = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tree, text=True).strip()
    if revision != pin:
        raise ValueError("the fixture checkout is not the pinned master")
    patch = Path(__file__).with_name("media-oracle-fixture.patch")
    changed = subprocess.check_output(["git", "status", "--porcelain"], cwd=tree, text=True)
    if not changed:
        subprocess.run(["git", "apply", str(patch)], cwd=tree, check=True)
    else:
        diff = subprocess.check_output(["git", "diff", "--no-color"], cwd=tree)
        if (changed != " M modules/server/src/test/scala/com/histmersion/server/MediaOracleSuite.scala\n"
                or diff != patch.read_bytes()):
            raise ValueError("the fixture checkout contains work other than the capture patch")
    temporary = Path(tempfile.mkdtemp(prefix="hm-m7-capture-", dir="/tmp")).resolve()
    config = destination / "isolated.conf"
    config.write_text("")
    environment = dict(os.environ)
    environment.update({
        "PGUSER": "histmersion",
        "JAVA_TOOL_OPTIONS": environment.get("JAVA_TOOL_OPTIONS", "") + f" -Djava.awt.headless=true -Djava.io.tmpdir={temporary}",
        "HISTMERSION_CONFIG": str(config),
        "HISTMERSION_TEST_DB_URL": "jdbc:postgresql://127.0.0.1:55473/histmersion_test",
        "HISTMERSION_TEST_DB_REQUIRED": "1",
        "HISTMERSION_TEST_FORKS": "1",
        "HISTMERSION_UPDATE_ORACLE": "0",
        "HISTMERSION_MEDIA_CAPTURE": str(Path(__file__).resolve()),
        "HISTMERSION_ORACLE_TMP": str(temporary),
        "HISTMERSION_ORACLE_FIXTURE_DIR": str(destination),
    })
    if "HISTMERSION_PG_BIN" not in environment:
        raise ValueError("set HISTMERSION_PG_BIN to the test cluster's PostgreSQL tools")
    environment["HISTMERSION_PG_BIN_DIR"] = environment["HISTMERSION_PG_BIN"]
    with (destination / "run.log").open("wb") as output:
        subprocess.run(["sbt", "--server", "-batch", "server/testOnly com.histmersion.server.MediaOracleSuite"],
                       cwd=tree, env=environment, stdout=output, stderr=subprocess.STDOUT, check=True)
    verify(destination)
    subprocess.run(["python3", str(Path(__file__).with_name("media-oracle-answers.py")), "--verify"], check=True)


if __name__ == "__main__":
    if sys.argv[1:2] == ["--serve"] and len(sys.argv) == 5:
        Capture(*sys.argv[2:]).serve()
    elif sys.argv[1:2] == ["--verify"] and len(sys.argv) == 3:
        verify(sys.argv[2])
    elif sys.argv[1:2] == ["--run"] and len(sys.argv) == 3:
        run(sys.argv[2])
    else:
        raise SystemExit("usage: media-oracle-capture.py --serve BACKEND DATABASE NAME|--verify DIRECTORY|--run DIRECTORY")
