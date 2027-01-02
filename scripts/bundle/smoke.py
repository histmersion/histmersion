import argparse
import hashlib
import json
import os
from pathlib import Path
import pwd
import re
import secrets
import shutil
import signal
import socket
import subprocess
import sys
import time
import urllib.error
import urllib.request
import zipfile


HERE = Path(__file__).resolve().parent
CHECKOUT = HERE.parent.parent
FIXTURE_SOURCE = "smokefixture2026_hattusa"
LATER_SOURCE = "smokefixture2026_later"
ARTICLE_SLUG = "smoke_hattusa"
FIXTURE_WORD = "Hattusa"
SCANNED_SOURCE = "smokefixture2026_zalpuwa"
SCANNED_WORD = "Zalpuwa"
SCANNED_PAGE = (
    "import sys, pymupdf\n"
    "document = pymupdf.open()\n"
    "page = document.new_page()\n"
    "page.insert_text((72, 96), 'Zalpuwa, a Hittite city on the Black Sea coast', fontsize=18)\n"
    "page.insert_text((72, 140), 'Late Bronze Age, c. 1650-1180 BCE', fontsize=12)\n"
    "document.save(sys.argv[1])\n"
)
LOOPBACK_NETWORKS = ["127.0.0.0/8", "::1/128"]


class Refused(Exception):
    pass


class Failed(Exception):
    pass


def read_settings(path, environment):
    with open(path) as source:
        written = json.load(source)
    chosen = dict(written)
    for key, value in written.items():
        name = "HISTMERSION_SMOKE_" + key.upper().replace("-", "_")
        if name not in environment:
            continue
        given = environment[name]
        if isinstance(value, bool):
            chosen[key] = given.strip().lower() in ("1", "true", "yes")
        elif isinstance(value, int):
            chosen[key] = int(given)
        elif isinstance(value, list):
            items = [item for item in re.split(r"[,\s]+", given.strip()) if item]
            chosen[key] = [int(item) for item in items] if value and isinstance(value[0], int) else items
        else:
            chosen[key] = given
    return chosen


def expanded(paths, home):
    return [Path(str(home) + path[1:]) if path.startswith("~/") else Path(path) for path in paths]


def protected_paths(settings, home):
    return expanded(settings["live-install"] + settings["live-data"] + settings["live-config"]
                    + settings["live-services"], home)


def check_separate(path, protected, what):
    resolved = path.resolve()
    for guarded in protected:
        guarded = guarded.resolve() if guarded.exists() else guarded
        if resolved == guarded or guarded in resolved.parents or resolved in guarded.parents:
            raise Refused(f"{what} {resolved} overlaps the live installation's {guarded}")
    return resolved


def database_name(stamp, pid):
    name = f"smoke_{stamp}_{pid}_test"
    if not re.fullmatch(r"[a-z][a-z0-9_]{0,40}_test", name):
        raise Refused(f"not a scratch test database name: {name}")
    return name


def replacement_names(live):
    suffix = "_test" if live.endswith("_test") else ""
    stem = live[: len(live) - len(suffix)]
    return [stem[: 63 - len(marker) - len(suffix)] + marker + suffix for marker in ("_restoring", "_replaced")]


def check_database_target(host, port, name, settings):
    if host != settings["database-host"] or port != settings["database-port"]:
        raise Refused(f"the scratch database must be on {settings['database-host']}:{settings['database-port']}")
    if not name.endswith("_test") or name in ("histmersion", "histmersion_test"):
        raise Refused(f"refusing database {name}: only a fresh smoke_*_test database is used")
    return f"jdbc:postgresql://{host}:{port}/{name}"


def check_ports(ports, settings):
    live = set(settings["live-ports"])
    seen = set()
    for port in ports:
        if port < 1024 or port > 65535:
            raise Refused(f"port {port} is outside 1024-65535")
        if port in live:
            raise Refused(f"port {port} belongs to the live installation")
        if port == settings["database-port"]:
            raise Refused(f"port {port} is the test cluster's")
        if port in seen:
            raise Refused(f"port {port} is configured twice")
        seen.add(port)
    return sorted(seen)


def port_free(port):
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as caller:
        caller.settimeout(2)
        if caller.connect_ex(("127.0.0.1", port)) == 0:
            return False
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as probe:
        probe.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        try:
            probe.bind(("127.0.0.1", port))
        except OSError:
            return False
    return True


def smoke_config(key):
    networks = ", ".join(json.dumps(network) for network in LOOPBACK_NETWORKS)
    return (
        "histmersion {\n"
        "  auth {\n"
        f"    api-key = {json.dumps(key)}\n"
        "    trusted-networks = []\n"
        f"    authenticated-networks = [{networks}]\n"
        "  }\n"
        "  plugins.hello {\n"
        "    enabled = true\n"
        "    mirrors = [\"smoke\"]\n"
        "  }\n"
        "}\n"
    )


def source_note(citekey, title, sentence):
    return (
        "---\n"
        f"citekey: {citekey}\n"
        f"title: {json.dumps(title)}\n"
        "authors: [\"Smoke Fixture\"]\n"
        "year: 2026\n"
        f"summary: {json.dumps(sentence)}\n"
        "---\n\n"
        f"{sentence}\n"
    )


def article_note(slug, citekey):
    return (
        "---\n"
        f"slug: {slug}\n"
        "type: concept\n"
        "title: \"Hattusa in the smoke test\"\n"
        "summary: \"The smoke test's article about Hattusa.\"\n"
        "---\n\n"
        "# Hattusa in the smoke test\n\n"
        f"Hattusa was the Hittite capital [[{citekey}]].\n"
    )


def keyless_environment(environment, directory):
    directory.mkdir(parents=True, exist_ok=True)
    keyless = {name: value for name, value in environment.items()
               if name not in ("HISTMERSION_TOKEN_FILE", "HISTMERSION_TOKEN")}
    keyless["HISTMERSION_CONFIG"] = str(directory / "histmersion.conf")
    return keyless


def isolated_environment(scratch, install, data, config, settings, database_url, java_home, pg_bin, port,
                         converter_port, converter):
    home = scratch / "home"
    jvm = f"-Xmx{settings['jvm-heap']} -Duser.home={home}"
    environment = {
        "PATH": ":".join(str(part) for part in [pg_bin, "/usr/bin", "/bin", "/usr/sbin", "/sbin"] if part),
        "HOME": str(home),
        "TMPDIR": str(scratch / "tmp"),
        "LANG": "en_US.UTF-8",
        "XDG_CONFIG_HOME": str(home / ".config"),
        "XDG_DATA_HOME": str(home / ".local/share"),
        "XDG_CACHE_HOME": str(home / ".cache"),
        "GNUPGHOME": str(scratch / "gnupg"),
        "HF_HUB_OFFLINE": "1",
        "PYTHONDONTWRITEBYTECODE": "1",
        "HISTMERSION_CONFIG": str(config / "histmersion.conf"),
        "HISTMERSION_CONFIG_DIR": str(config),
        "HISTMERSION_TOKEN_FILE": str(config / "owner.key"),
        "HISTMERSION_HOME": str(install),
        "HISTMERSION_INSTALL_DIR": str(install),
        "HISTMERSION_DATA_DIR": str(data),
        "HISTMERSION_SERVICE": "none",
        "HISTMERSION_SERVICE_LABEL": settings["test-label"],
        "HISTMERSION_BIND": "127.0.0.1",
        "HISTMERSION_PORT": str(port),
        "HISTMERSION_PUBLIC_URL": f"http://127.0.0.1:{port}",
        "HISTMERSION_SERVER_URL": f"http://127.0.0.1:{port}",
        "HISTMERSION_DB_URL": database_url,
        "HISTMERSION_DB_USER": settings["database-user"],
        "HISTMERSION_DB_PASS": "",
        "HISTMERSION_PG_BIN_DIR": str(pg_bin),
        "HISTMERSION_RUNTIME": "true" if converter else "false",
        "HISTMERSION_CONVERTER_PORT": str(converter_port),
        "HISTMERSION_INIT_AUTO": "false",
        "HISTMERSION_AGENTS_ENABLED": "false",
        "HISTMERSION_AGENTS_GENERATE": "false",
        "HISTMERSION_BACKUPS_DIR": str(data / "backups"),
        "HISTMERSION_BUNDLES_DIR": str(data / "bundles"),
        "HISTMERSION_LOG_DIR": str(data / "logs"),
        "HISTMERSION_SPOOL_DIR": str(data / "spool"),
        "HISTMERSION_ACQUIRE_SPOOL_DIR": str(data / "acquire-spool"),
        "HISTMERSION_CORPUS_DIR": str(data / "corpus"),
        "HISTMERSION_GAZETTEER_DIR": str(data / "gazetteer"),
        "HISTMERSION_CALIBRE_LIBRARY_DIR": str(data / "calibre"),
        "HISTMERSION_AGENTS_RUNTIMES_DIR": str(data / "agents"),
        "HISTMERSION_BASEMAP_DIR": str(data / "basemap"),
        "HISTMERSION_CODESIGN_IDENTITY": "-",
        "HISTMERSION_SHUTDOWN_GRACE": "1",
        "HISTMERSION_JVM_OPTS": jvm,
        "HISTMERSION_CLI_JVM_OPTS": f"-Xmx512m -Duser.home={home}",
    }
    if not converter:
        environment["HISTMERSION_CONVERTER_URL"] = "http://127.0.0.1:1"
    if java_home:
        environment["HISTMERSION_JAVA_HOME"] = str(java_home)
    return environment


def sha256(path):
    digest = hashlib.sha256()
    with open(path, "rb") as stream:
        for block in iter(lambda: stream.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def tree_state(path, depth):
    if path.is_symlink():
        return {"link": os.readlink(path)}
    if path.is_file():
        return {"sha256": sha256(path), "mode": path.stat().st_mode & 0o7777}
    if not path.is_dir():
        return None
    if depth == 0:
        return {"entries": sorted(child.name for child in path.iterdir())}
    return {"entries": {child.name: tree_state(child, depth - 1) for child in sorted(path.iterdir())}}


def live_snapshot(settings, home, service_state, health):
    install = {str(path): tree_state(path / "bin", 1) if path.is_dir() else None
               for path in expanded(settings["live-install"], home)}
    data = {}
    for path in expanded(settings["live-data"], home):
        data[str(path)] = {"top": tree_state(path, 0), "plugins": tree_state(path / "plugins", 1)}
    config = {str(path): tree_state(path, 1) for path in expanded(settings["live-config"], home)}
    services = {str(path): tree_state(path, 0) for path in expanded(settings["live-services"], home)}
    return {"install": install, "data": data, "config": config, "services": services,
            "service": service_state(), "health": health()}


def live_differences(before, after):
    found = []
    for area in ("install", "data", "config", "services", "service"):
        if before.get(area) != after.get(area):
            found.append(area)
    if before.get("health") == 200 and after.get("health") != 200:
        found.append("health")
    return found


def launchd_state(label):
    if sys.platform != "darwin":
        return systemd_state(label)
    answer = subprocess.run(["/bin/launchctl", "print", f"gui/{os.getuid()}/{label}"],
                            capture_output=True, text=True)
    if answer.returncode != 0:
        return {"loaded": False}
    lines = [line.strip() for line in answer.stdout.splitlines()]
    kept = [line for line in lines if re.match(r"(state|pid) = ", line)]
    return {"loaded": True, "lines": kept}


def systemd_state(unit):
    tool = shutil.which("systemctl")
    if tool is None:
        return {"loaded": False}
    answer = subprocess.run([tool, "--user", "show", "-p", "MainPID", "-p", "ActiveState", unit],
                            capture_output=True, text=True)
    return {"loaded": answer.returncode == 0, "lines": answer.stdout.split()}


def http_status(url, key=None, method="GET", body=None, accept="application/json"):
    headers = {"Accept": accept}
    if key is not None:
        headers["Authorization"] = f"Bearer {key}"
    if body is not None:
        headers["Content-Type"] = "application/json"
    request = urllib.request.Request(url, data=body, headers=headers, method=method)
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    try:
        with opener.open(request, timeout=30) as response:
            return response.status, response.read().decode(errors="replace")
    except urllib.error.HTTPError as refused:
        with refused:
            return refused.code, refused.read().decode(errors="replace")
    except (urllib.error.URLError, OSError) as unreachable:
        return None, str(unreachable)


def mcp_tools(text):
    payloads = []
    stripped = text.strip()
    if stripped.startswith("{"):
        payloads.append(stripped)
    payloads += [line[len("data:"):].strip() for line in text.splitlines() if line.startswith("data:")]
    for payload in payloads:
        try:
            answer = json.loads(payload)
        except ValueError:
            continue
        tools = answer.get("result", {}).get("tools")
        if isinstance(tools, list):
            return [tool.get("name") for tool in tools]
    return []


def health_part(body, part):
    try:
        return json.loads(body).get(part)
    except (ValueError, AttributeError):
        return None


def self_check_verdict(text, part):
    verdict = f"hello from the capture-checked native {part}"
    said = [line.strip() for line in text.splitlines() if line.strip().startswith(verdict)]
    if not said:
        raise Failed(f"the {part} --self-check gave no verdict:\n{text[-3000:]}")
    return said[-1]


def found_backup(text):
    names = re.findall(r"histmersion-\d{8}T\d{6}Z(?:-\d+)?\.dump", text)
    return names[-1] if names else None


def bundle_layout(bundle, mode):
    required = ["bin/histmersion"]
    if mode == "native":
        required.append("bin/histmersion-server")
    else:
        required += ["bin/histmersion-server-jvm", "kit/kit.json", "libexec/kit-common.sh"]
    missing = [name for name in required
               if not os.access(bundle / name, os.X_OK if name.startswith("bin/") else os.R_OK)]
    if missing:
        raise Refused(f"the bundle at {bundle} lacks {', '.join(missing)} for {mode} mode")
    return required


class Smoke:
    def __init__(self, bundle, mode, settings, pg_bin, java_home, plugin_jar, native_relink, keep):
        self.home = Path(pwd.getpwuid(os.getuid()).pw_dir)
        self.settings = settings
        self.mode = mode
        self.keep = keep
        self.native_relink = native_relink
        protected = protected_paths(settings, self.home)
        self.bundle = check_separate(bundle, protected, "the bundle")
        bundle_layout(self.bundle, mode)
        self.pg_bin = pg_bin
        self.java_home = java_home
        self.plugin_jar = plugin_jar
        scratch_root = Path(settings["scratch"])
        if not scratch_root.is_absolute():
            scratch_root = CHECKOUT / scratch_root
        self.stamp = time.strftime("%Y%m%d%H%M%S", time.gmtime())
        self.scratch = check_separate(scratch_root / f"{self.stamp}-{os.getpid()}", protected, "the scratch directory")
        check_separate(self.bundle, [self.scratch], "the bundle")
        self.port, self.converter_port = check_ports([settings["http-port"], settings["converter-port"]], settings)
        self.database = database_name(self.stamp, os.getpid())
        self.database_url = check_database_target(settings["database-host"], settings["database-port"],
                                                  self.database, settings)
        self.install = self.scratch / "install"
        self.data = self.scratch / "data"
        self.config = self.scratch / "config"
        self.key = secrets.token_hex(32)
        self.server = None
        self.server_log = None
        self.created = []
        self.converter = (self.bundle / "converter/python/bin/python3").is_file()

    def say(self, text):
        print(text, flush=True)

    def run(self):
        before = None
        failure = None
        try:
            for port in (self.port, self.converter_port):
                if not port_free(port):
                    raise Refused(f"port {port} is in use")
            self.say(f"→ the live installation, before (snapshot of {self.settings['live-label']})")
            before = self.snapshot()
            self.prepare()
            self.self_check()
            self.create_database()
            self.start("first start: migrations on a fresh *_test database")
            self.access()
            self.cli_health()
            self.mcp()
            self.ingest()
            self.scanned()
            self.backup_restore()
            self.correct_spans()
            self.plugins()
            self.stop()
            self.say("smoke test passed")
        except (Refused, Failed) as stopped:
            failure = stopped
        finally:
            self.cleanup(failure)
            if before is not None:
                after = self.snapshot()
                changed = live_differences(before, after)
                if changed:
                    failure = failure or Failed("the live installation changed: " + ", ".join(changed))
                    self.say("::error::the live installation changed: " + ", ".join(changed))
                else:
                    self.say("→ the live installation, after: unchanged (install, data, config, service, health)")
        if failure is not None:
            self.say(f"::error::{failure}")
            return 2 if isinstance(failure, Refused) else 1
        return 0

    def snapshot(self):
        label = self.settings["live-label"] if sys.platform == "darwin" else self.settings["live-unit"]
        live_url = f"http://127.0.0.1:{self.settings['live-ports'][0]}/api/health"
        return live_snapshot(self.settings, self.home, lambda: launchd_state(label),
                             lambda: http_status(live_url)[0])

    def prepare(self):
        self.say(f"→ scratch install, home, data and config under {self.scratch}")
        self.scratch.mkdir(parents=True)
        for directory in ("home", "tmp", "data", "config", "notes/sources", "notes/articles"):
            (self.scratch / directory).mkdir(parents=True)
        (self.scratch / "gnupg").mkdir(mode=0o700)
        self.copy_bundle()
        key_file = self.config / "owner.key"
        key_file.write_text(self.key + "\n")
        key_file.chmod(0o600)
        (self.config / "histmersion.conf").write_text(smoke_config(self.key))
        self.environment = isolated_environment(
            self.scratch, self.install, self.data, self.config, self.settings, self.database_url, self.java_home,
            self.pg_bin, self.port, self.converter_port, self.converter,
        )
        self.server_log = self.data / "logs" / "smoke-server.log"
        self.server_log.parent.mkdir(parents=True)
        self.launcher = self.program()

    def copy_bundle(self):
        clone = ["cp", "-cR"] if sys.platform == "darwin" else ["cp", "-a", "--reflink=auto"]
        answer = subprocess.run(clone + [str(self.bundle), str(self.install)], capture_output=True, text=True)
        if answer.returncode != 0:
            shutil.copytree(self.bundle, self.install, symlinks=True)

    def program(self):
        name = "histmersion-server" if self.mode == "native" else "histmersion-server-jvm"
        return self.install / "bin" / name

    def command(self, arguments, environment=None, timeout=None):
        try:
            return subprocess.run(arguments, env=environment or self.environment, cwd=self.scratch / "home",
                                  capture_output=True, text=True,
                                  timeout=timeout or self.settings["command-seconds"])
        except subprocess.TimeoutExpired:
            raise Failed(f"{' '.join(str(a) for a in arguments)} did not finish in time")

    def cli(self, *arguments, expect=0, token=True, timeout=None):
        environment = dict(self.environment)
        if not token:
            environment = keyless_environment(environment, self.scratch / "keyless")
        answer = self.command([str(self.install / "bin/histmersion")] + list(arguments), environment, timeout)
        if expect is not None and answer.returncode != expect:
            raise Failed(f"histmersion {' '.join(arguments)} exited {answer.returncode}, not {expect}:\n"
                         f"{answer.stdout[-3000:]}{answer.stderr[-3000:]}")
        return answer

    def self_check(self):
        self.say("→ the server's command line: an unknown flag is refused before anything opens")
        answer = self.command([str(self.program()), "--no-such-flag"], timeout=120)
        if answer.returncode != 1:
            raise Failed(f"an unknown flag exited {answer.returncode}, not 1: {answer.stdout}{answer.stderr}")
        if not port_free(self.port):
            raise Failed("an unknown flag left a listener behind")
        self.say("→ --self-check of the server and the CLI (no database, no listener)")
        answer = self.command([str(self.program()), "--self-check"], timeout=300)
        if answer.returncode != 0:
            raise Failed(f"server --self-check exited {answer.returncode}:\n"
                         f"{answer.stdout[-4000:]}{answer.stderr[-4000:]}")
        self.say("  server: " + self_check_verdict(answer.stdout + answer.stderr, "server"))
        cli = self.cli("--self-check", timeout=300)
        self.say("  cli: " + self_check_verdict(cli.stdout + cli.stderr, "CLI"))

    def psql(self, sql, database="postgres"):
        arguments = [str(Path(self.pg_bin) / "psql"), "-X", "-w", "-q", "-v", "ON_ERROR_STOP=1",
                     "-h", self.settings["database-host"], "-p", str(self.settings["database-port"]),
                     "-U", self.settings["database-user"], "-d", database, "-At", "-c", sql]
        answer = subprocess.run(arguments, capture_output=True, text=True, timeout=120,
                                env={"PATH": "/usr/bin:/bin", "HOME": str(self.scratch / "home")})
        if answer.returncode != 0:
            raise Failed(f"psql: {answer.stderr.strip()}")
        return answer.stdout

    def create_database(self):
        self.say(f"→ scratch database {self.database} on "
                 f"{self.settings['database-host']}:{self.settings['database-port']}")
        names = [self.database] + replacement_names(self.database)
        taken = self.psql("SELECT datname FROM pg_database WHERE datname IN ("
                          + ", ".join(f"'{name}'" for name in names) + ")").split()
        if taken:
            raise Refused(f"database already exists: {', '.join(taken)}")
        self.psql(f"CREATE DATABASE {self.database} TEMPLATE template0")
        self.created = names

    def start(self, why):
        self.say(f"→ start ({why})")
        program = self.launcher
        log = open(self.server_log, "a")
        log.write(f"--- {why}\n")
        log.flush()
        self.server = subprocess.Popen([str(program)], env=self.environment, cwd=self.scratch / "home",
                                       stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
        log.close()
        deadline = time.monotonic() + self.settings["health-seconds"]
        health = self.url("/api/health")
        while time.monotonic() < deadline:
            if self.server.poll() is not None:
                raise Failed(f"the server exited during startup (exit {self.server.returncode})")
            status, body = http_status(health, key=self.key)
            if status == 200 and (not self.converter or health_part(body, "converter") == "ok"):
                self.say("  " + body.strip()[:300])
                return
            time.sleep(1)
        raise Failed(f"not healthy after {self.settings['health-seconds']} s")

    def url(self, path):
        return f"http://127.0.0.1:{self.port}{path}"

    def access(self):
        self.say("→ key-based access: no key and a wrong key are refused, the owner's key is admitted")
        for key, label in ((None, "no key"), ("0" * 64, "a wrong key")):
            status, _ = http_status(self.url("/api/health"), key=key)
            if status not in (401, 403):
                raise Failed(f"{label}: /api/health answered {status}, not 401/403")
            self.say(f"  {label}: {status}")
        status, _ = http_status(self.url("/api/health"), key=self.key)
        if status != 200:
            raise Failed(f"the owner's key: /api/health answered {status}")
        answer = self.cli("health", expect=None, token=False)
        if answer.returncode == 0:
            raise Failed("the CLI without its token file was admitted")
        self.say(f"  CLI without the token file: exit {answer.returncode}")

    def mcp(self):
        self.say("→ MCP tools/list over HTTP with the key")
        body = json.dumps({"jsonrpc": "2.0", "id": 1, "method": "tools/list"}).encode()
        status, _ = http_status(self.url("/mcp"), method="POST", body=body,
                                accept="application/json, text/event-stream")
        if status not in (401, 403):
            raise Failed(f"MCP without a key answered {status}, not 401/403")
        status, text = http_status(self.url("/mcp"), key=self.key, method="POST", body=body,
                                   accept="application/json, text/event-stream")
        tools = mcp_tools(text)
        if status != 200 or not tools:
            raise Failed(f"MCP tools/list answered {status}: {text[:500]}")
        self.say(f"  {len(tools)} tools, e.g. {', '.join(sorted(name for name in tools if name)[:5])}")

    def cli_health(self):
        self.say("→ CLI with the token file: health and about")
        answer = self.cli("health")
        lines = answer.stdout.strip().splitlines()
        self.say("  " + (lines[0] if lines else "(no output)"))
        about = self.cli("about").stdout
        if str(self.config / "histmersion.conf") not in about:
            raise Failed(f"about does not name the scratch settings file: {about[:1500]}")

    def ingest(self):
        self.say("→ ingest a fixture note, an article citing it, then search and the pages")
        note = self.scratch / "notes/sources" / f"{FIXTURE_SOURCE}.md"
        note.write_text(source_note(FIXTURE_SOURCE, "Hattusa, capital of the Hittite Empire",
                                    "Hattusa was the capital of the Hittite Empire in the Late Bronze Age."))
        self.cli("import", str(note))
        shown = self.cli("source", FIXTURE_SOURCE)
        if FIXTURE_WORD not in shown.stdout:
            raise Failed(f"source {FIXTURE_SOURCE} does not show the fixture: {shown.stdout[:500]}")
        article = self.scratch / "notes/articles" / f"{ARTICLE_SLUG}.md"
        article.write_text(article_note(ARTICLE_SLUG, FIXTURE_SOURCE))
        self.cli("article", "put", str(article))
        self.cli("article", "get", ARTICLE_SLUG)
        deadline = time.monotonic() + 60
        found = ""
        while time.monotonic() < deadline:
            found = self.cli("search", "--q", FIXTURE_WORD).stdout
            if FIXTURE_SOURCE in found:
                break
            time.sleep(2)
        else:
            raise Failed(f"search --q {FIXTURE_WORD} does not find {FIXTURE_SOURCE}: {found[:500]}")
        self.say(f"  search finds {FIXTURE_SOURCE}")
        for path in (f"/source/{FIXTURE_SOURCE}", f"/article/{ARTICLE_SLUG}"):
            status, page = http_status(self.url(path), key=self.key, accept="text/html")
            if status != 200 or not page.strip():
                raise Failed(f"page {path} answered {status}")
            self.say(f"  page {path}: {status}")
        self.cli("state")
        self.say("  state answers")

    def scanned(self):
        if not self.converter:
            self.say("→ OCR through the bundled converter: skipped, this bundle has no converter/ runtime")
            return
        self.say("→ OCR through the bundled converter, offline: ingest file of a generated PDF page")
        pdf = self.scratch / "notes" / "scanned.pdf"
        answer = self.command([str(self.install / "converter/python/bin/python3"), "-I", "-c", SCANNED_PAGE, str(pdf)],
                              timeout=300)
        if answer.returncode != 0 or not pdf.is_file():
            raise Failed(f"could not write the PDF fixture: {answer.stderr[-1500:]}")
        self.cli("ingest", "file", str(pdf), "--citekey", SCANNED_SOURCE, "--title", "A scanned page about Zalpuwa",
                 timeout=3600)
        found = self.cli("search", "--q", SCANNED_WORD).stdout
        if SCANNED_SOURCE not in found:
            raise Failed(f"the OCR text was not found: search --q {SCANNED_WORD}: {found[:800]}")
        self.say(f"  the converter's text of {SCANNED_SOURCE} is searchable")

    def backup_restore(self):
        self.say("→ backup, a later write, restore: the later write is gone, the fixture stays")
        answer = self.cli("backup")
        backup = found_backup(answer.stdout + answer.stderr)
        if backup is None:
            raise Failed(f"backup named no archive: {answer.stdout[-1000:]}")
        listed = self.cli("backups").stdout
        if backup not in listed:
            raise Failed(f"backups does not list {backup}")
        self.say(f"  {backup}")
        later = self.scratch / "notes/sources" / f"{LATER_SOURCE}.md"
        later.write_text(source_note(LATER_SOURCE, "A source written after the backup",
                                     "This note was written after the backup and a restore removes it."))
        self.cli("import", str(later))
        self.cli("source", LATER_SOURCE)
        self.cli("restore", backup, "--force", "--yes")
        self.cli("source", LATER_SOURCE, expect=4)
        self.cli("source", FIXTURE_SOURCE)
        self.cli("article", "get", ARTICLE_SLUG)
        stem = self.database[: -len("_test")]
        databases = self.psql(f"SELECT datname FROM pg_database WHERE datname LIKE '{stem}%' ORDER BY 1").split()
        self.say(f"  restored; databases now: {', '.join(databases)}")

    def correct_spans(self):
        self.say("→ stop, the one-time --correct-spans with the server stopped, start again")
        self.stop()
        answer = self.command([str(self.launcher), "--correct-spans"], timeout=600)
        if answer.returncode != 0:
            raise Failed(f"--correct-spans exited {answer.returncode}: {answer.stdout[-2000:]}{answer.stderr[-2000:]}")
        said = [line for line in (answer.stdout + answer.stderr).splitlines() if "span" in line.lower()]
        self.say("  --correct-spans exited 0" + (": " + said[-1].strip() if said else ""))
        self.start("after the span correction")

    def plugins(self):
        if self.plugin_jar is None:
            raise Failed("no fixture plugin jar (--plugin-jar, or sbt plugin-fixtures-hello/package "
                         "plugin-fixtures-hello/makePom)")
        if not fixture_pom(self.plugin_jar):
            raise Failed(f"{self.plugin_jar.name} has no POM beside it or inside it, which plugin add requires "
                         "(sbt plugin-fixtures-hello/makePom)")
        self.say(f"→ plugin add {self.plugin_jar.name}, JVM mode with it, then rm and rollback")
        server = self.install / "bin/histmersion-server"
        original = sha256(server) if server.is_file() else None
        added = self.cli("plugin", "add", str(self.plugin_jar), "--yes")
        if "hello" not in added.stdout:
            raise Failed(f"plugin add did not describe hello: {added.stdout[-1500:]}")
        for line in added.stdout.strip().splitlines()[:6]:
            self.say("  " + line)
        listed = self.cli("plugin", "list").stdout
        if "hello" not in listed:
            raise Failed(f"plugin list does not name hello: {listed}")
        if self.native_relink and self.mode == "native":
            self.relink_native()
        self.cli("plugin", "rebuild", "--jvm", "--no-restart")
        status = self.cli("plugin", "status").stdout
        if "JVM mode" not in status:
            raise Failed(f"plugin status after the JVM switch: {status}")
        self.launcher = server
        self.stop()
        self.start("JVM mode with the user plugin")
        registered = self.cli("plugins").stdout
        if "hello" not in registered:
            raise Failed(f"the server does not list the hello plugin: {registered[:1500]}")
        self.say("  the JVM server registered hello")
        self.cli("plugin", "rm", "hello")
        self.cli("plugin", "rollback", "--no-restart")
        if original is not None and sha256(self.install / "bin/histmersion-server") != original:
            raise Failed("rollback did not bring the bundle's native server back")
        self.say("  removed and rolled back")

    def relink_native(self):
        self.say("  native relink with the plugin (CI: needs the pinned GraalVM and about 12 GB)")
        self.cli("plugin", "rebuild", "--no-restart", timeout=3600)
        report = self.scratch / "tmp" / "relinked-plugins.tsv"
        answer = self.command([str(self.install / "bin/histmersion-server"), "--plugins", str(report)], timeout=300)
        if answer.returncode != 0 or "hello" not in report.read_text():
            raise Failed(f"the relinked server does not register hello: {answer.stdout[-1500:]}{answer.stderr[-1500:]}")
        self.cli("plugin", "rollback", "--no-restart")
        self.say("  relinked binary registered hello; rolled back")

    def stop(self):
        if self.server is None:
            return
        self.say("→ stop")
        group = os.getpgid(self.server.pid)
        self.server.send_signal(signal.SIGTERM)
        try:
            self.server.wait(timeout=self.settings["stop-seconds"])
        except subprocess.TimeoutExpired:
            os.killpg(group, signal.SIGKILL)
            self.server = None
            raise Failed(f"the server did not stop in {self.settings['stop-seconds']} s")
        self.server = None
        deadline = time.monotonic() + 15
        while time.monotonic() < deadline:
            try:
                os.killpg(group, 0)
            except ProcessLookupError:
                return
            time.sleep(1)
        os.killpg(group, signal.SIGKILL)
        raise Failed("child processes survived the server")

    def cleanup(self, failure):
        if self.server is not None:
            try:
                os.killpg(os.getpgid(self.server.pid), signal.SIGKILL)
            except ProcessLookupError:
                pass
            self.server = None
        if failure is not None and self.server_log is not None and self.server_log.exists():
            self.say("── server log (last 60 lines)")
            for line in self.server_log.read_text(errors="replace").splitlines()[-60:]:
                self.say("  " + line)
        for name in reversed(self.created):
            try:
                self.psql(f"DROP DATABASE IF EXISTS {name} WITH (FORCE)")
            except Failed as left:
                self.say(f"::warning::could not drop {name}: {left}")
        if self.created:
            stem = self.database[: -len("_test")]
            remaining = self.psql(f"SELECT datname FROM pg_database WHERE datname LIKE '{stem}%'").split()
            if remaining:
                self.say(f"::warning::scratch databases left: {', '.join(remaining)}")
            else:
                self.say(f"→ cleanup: dropped {', '.join(self.created)}")
        if self.scratch.exists() and not self.keep:
            shutil.rmtree(self.scratch, ignore_errors=True)
            self.say(f"→ cleanup: removed {self.scratch}")
        elif self.scratch.exists():
            self.say(f"→ kept {self.scratch} (--keep)")


def pg_client(given, bundle):
    candidates = [given] if given else []
    candidates += [bundle / "pg/bin", CHECKOUT / "runtime/postgres/.pixi/envs/default/bin"]
    for candidate in candidates:
        if candidate and (Path(candidate) / "psql").is_file() and (Path(candidate) / "pg_dump").is_file():
            return Path(candidate).resolve()
    raise Refused("no PostgreSQL client tools (psql, pg_dump): pass --pg-bin")


def fixture_pom(jar):
    if jar.with_suffix(".pom").is_file():
        return True
    with zipfile.ZipFile(jar) as archive:
        return any(name.startswith("META-INF/maven/") and name.endswith("/pom.xml") for name in archive.namelist())


def fixture_plugin(given):
    if given:
        return Path(given).resolve()
    found = sorted((CHECKOUT / "target/out").glob("jvm/*/plugin-fixtures-hello/*.jar"))
    return found[-1].resolve() if found else None


def base_url(given):
    match = re.fullmatch(r"(https?://[^/?#\s]+)/?", given.strip())
    if match is None:
        raise Refused(f"--url takes a server's base URL, scheme and host (and port) only: {given}")
    return match.group(1)


def owner_key(path):
    if path is None:
        return None
    try:
        key = Path(path).read_text().strip()
    except OSError as unreadable:
        raise Refused(f"cannot read the key file {path}: {unreadable}")
    if not key:
        raise Refused(f"the key file {path} is empty")
    return key


class Remote:
    def __init__(self, url, key):
        self.url = url
        self.key = key

    def say(self, text):
        print(text, flush=True)

    def run(self):
        try:
            self.health()
            self.refusals()
            self.mcp()
            self.say(f"smoke test of {self.url} passed (read-only)")
            return 0
        except Failed as failure:
            self.say(f"::error::{failure}")
            return 1

    def health(self):
        self.say(f"→ {self.url}/api/health")
        status, body = http_status(f"{self.url}/api/health", key=self.key)
        if status is None:
            raise Failed(f"the server at {self.url} is unreachable: {body}")
        if status != 200 or health_part(body, "status") is None:
            raise Failed(f"/api/health answered {status}: {body[:500]}")
        self.say("  " + body.strip()[:300])

    def refusals(self):
        if self.key is None:
            self.say("→ no key given: the refusal of a wrong key is not checked")
            return
        self.say("→ a wrong key is refused")
        status, _ = http_status(f"{self.url}/api/health", key=secrets.token_hex(32))
        if status not in (401, 403):
            raise Failed(f"a wrong key: /api/health answered {status}, not 401/403")
        self.say(f"  a wrong key: {status}")

    def mcp(self):
        self.say("→ MCP tools/list")
        body = json.dumps({"jsonrpc": "2.0", "id": 1, "method": "tools/list"}).encode()
        status, text = http_status(f"{self.url}/mcp", key=self.key, method="POST", body=body,
                                   accept="application/json, text/event-stream")
        tools = mcp_tools(text)
        if status != 200 or not tools:
            raise Failed(f"MCP tools/list answered {status}: {text[:500]}")
        self.say(f"  {len(tools)} tools, e.g. {', '.join(sorted(name for name in tools if name)[:5])}")


def main(argv):
    parser = argparse.ArgumentParser(
        description="Smoke-test a Histmersion bundle beside the live installation, or, with --url, run the "
                    "read-only HTTP checks against a server that is already running.")
    parser.add_argument("bundle", type=Path, nargs="?")
    parser.add_argument("--url", help="a running server's base URL; only reads, never writes")
    parser.add_argument("--key-file", type=Path, help="with --url: a file holding the owner's API key")
    parser.add_argument("--mode", choices=("native", "jvm"), default="native")
    parser.add_argument("--settings", type=Path, default=HERE / "smoke.json")
    parser.add_argument("--pg-bin", type=Path)
    parser.add_argument("--java-home", type=Path, default=os.environ.get("JAVA_HOME"))
    parser.add_argument("--plugin-jar", type=Path)
    parser.add_argument("--native-relink", action="store_true")
    parser.add_argument("--keep", action="store_true")
    options = parser.parse_args(argv)
    if (options.bundle is None) == (options.url is None):
        parser.error("give either a bundle directory or --url, not both")
    if options.url is None and options.key_file is not None:
        parser.error("--key-file goes with --url")
    try:
        if options.url is not None:
            remote = Remote(base_url(options.url), owner_key(options.key_file))
        else:
            settings = read_settings(options.settings, os.environ)
            bundle = options.bundle.resolve()
            smoke = Smoke(bundle, options.mode, settings, pg_client(options.pg_bin, bundle), options.java_home,
                          fixture_plugin(options.plugin_jar), options.native_relink, options.keep)
    except Refused as refused:
        print(f"::error::refused: {refused}", flush=True)
        return 2
    return remote.run() if options.url is not None else smoke.run()


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
