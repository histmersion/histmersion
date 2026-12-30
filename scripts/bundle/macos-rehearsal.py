import argparse
import json
import os
from pathlib import Path
import pwd
import re
import shutil
import socket
import subprocess
import sys
import time

HERE = Path(__file__).resolve().parent
STATE = "rehearsal.json"
LABEL = re.compile(r"com\.histmersion\.test\.[A-Za-z0-9-]+")
SCRATCH = re.compile(r"Histmersion-rehearsal-[A-Za-z0-9-]+")
TEST_CLUSTER = 55473
RESERVED_PORTS = frozenset({8000, 5432, 5433, 8100, TEST_CLUSTER})


def real_home():
    return Path(pwd.getpwuid(os.getuid()).pw_dir)


def scratch_place(scratch, live_home):
    live_home = live_home.resolve()
    if not scratch.is_absolute() or scratch != scratch.resolve():
        raise ValueError("scratch home must be absolute, without symlinks or traversal")
    if scratch.parent != live_home or not SCRATCH.fullmatch(scratch.name):
        raise ValueError("scratch home must be a fresh Histmersion-rehearsal-* child of the real home")
    return live_home


def validate(bundle, scratch, label, database, live_home):
    live_home = scratch_place(scratch, live_home)
    if scratch.exists() or scratch.is_symlink():
        raise ValueError("scratch home already exists")
    if not LABEL.fullmatch(label):
        raise ValueError("a com.histmersion.test.* label is required")
    if not re.fullmatch(r"[a-z][a-z0-9_]*_test", database):
        raise ValueError("database must be a *_test name on port 55473")
    bundle = bundle.resolve()
    protected = [live_home / "Applications/Histmersion", live_home / "Library/LaunchAgents",
                 live_home / "Library/Application Support/Histmersion", scratch]
    if any(bundle == p or p in bundle.parents or bundle in p.parents for p in protected):
        raise ValueError("bundle overlaps live or scratch paths")
    for relative in ("bin/histmersion-server", "bin/histmersion", "pg/bin/pg_ctl"):
        if not os.access(bundle / relative, os.X_OK):
            raise ValueError("bundle lacks " + relative)
    for path in bundle.rglob("*"):
        if path.is_symlink() and bundle not in path.resolve().parents:
            raise ValueError("bundle symlink escapes the payload: " + str(path))
    return bundle


def scratch_ports(ports):
    if len(set(ports)) != len(ports) or any(port in RESERVED_PORTS or not 1024 <= port <= 65535 for port in ports):
        raise ValueError("the scratch HTTP, PostgreSQL and converter ports must be three distinct free ports, "
                         "none of the live ports or the test cluster's")
    return ports


def environment(scratch, label, database, ports, java_home=None, fresh=False):
    http, cluster, converter = scratch_ports(ports)
    database_port = cluster if fresh else TEST_CLUSTER
    env = {
        "HOME": str(scratch), "PATH": str(Path(shutil.which("python3")).parent) + ":/usr/bin:/bin:/usr/sbin:/sbin",
        "TMPDIR": str(scratch / "tmp"), "HISTMERSION_INSTALL_DIR": str(scratch / "Applications/Histmersion"),
        "HISTMERSION_BIN_DIR": str(scratch / "bin"), "HISTMERSION_SERVICE_LABEL": label,
        "HISTMERSION_DATA_DIR": str(scratch / "data"), "HISTMERSION_CONFIG": str(scratch / "histmersion.conf"),
        "HISTMERSION_DB_URL": "jdbc:postgresql://127.0.0.1:" + str(database_port) + "/" + database,
        "HISTMERSION_PG_PORT": str(cluster), "HISTMERSION_CONVERTER_PORT": str(converter),
        "HISTMERSION_PORT": str(http), "HISTMERSION_PUBLIC_URL": "http://127.0.0.1:" + str(http),
        "HISTMERSION_CODESIGN_IDENTITY": "-",
        "GNUPGHOME": str(scratch / ".gnupg"), "PYTHONDONTWRITEBYTECODE": "1",
    }
    if java_home is not None:
        env["HISTMERSION_JAVA_HOME"] = str(java_home)
    return env


def plist_of(state):
    return Path(state["env"]["HOME"]) / "Library/LaunchAgents" / (state["label"] + ".plist")


def domain_of(label):
    return "gui/" + str(os.getuid()) + "/" + label


def loaded(label):
    return subprocess.run(["/bin/launchctl", "print", domain_of(label)], capture_output=True).returncode == 0


def free_ports(count=3):
    listeners = [socket.socket() for _ in range(count)]
    try:
        for listener in listeners:
            listener.bind(("127.0.0.1", 0))
        return tuple(listener.getsockname()[1] for listener in listeners)
    finally:
        for listener in listeners:
            listener.close()


def cluster_pid_file(env):
    return Path(env["HISTMERSION_DATA_DIR"]) / "pg/postmaster.pid"


def cluster_stopped(env, seconds):
    deadline = time.monotonic() + seconds
    while cluster_pid_file(env).exists():
        if time.monotonic() >= deadline:
            return False
        time.sleep(1)
    return True


def write_state(scratch, state):
    path = scratch / STATE
    descriptor = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(descriptor, "w") as stream:
        json.dump(state, stream, indent=2, sort_keys=True)


def read_state(scratch, live_home):
    scratch_place(scratch, live_home)
    path = scratch / STATE
    if scratch.is_symlink() or not scratch.is_dir() or path.is_symlink() or not path.is_file():
        raise ValueError("no staged rehearsal in " + str(scratch))
    if scratch.stat().st_uid != os.getuid() or path.stat().st_mode & 0o077:
        raise ValueError("the rehearsal state is not this user's private file")
    state = json.loads(path.read_text())
    if not LABEL.fullmatch(state.get("label", "")) or state.get("env", {}).get("HOME") != str(scratch):
        raise ValueError("the rehearsal state names another label or home")
    if state["env"].get("HISTMERSION_SERVICE_LABEL") != state["label"]:
        raise ValueError("the rehearsal state's service label differs from its label")
    return state


def installed(state):
    return Path(state["env"]["HISTMERSION_INSTALL_DIR"])


def healthy(state, seconds):
    deadline = time.monotonic() + seconds
    url = state["env"]["HISTMERSION_PUBLIC_URL"] + "/api/health"
    while True:
        if subprocess.run(["/usr/bin/curl", "--fail", "--silent", "--max-time", "10", url],
                          capture_output=True).returncode == 0:
            return True
        if time.monotonic() >= deadline:
            return False
        time.sleep(2)


def install(bundle, env, start):
    flags = ["--prebuilt"] if start else ["--prebuilt", "--no-start"]
    subprocess.run(["/bin/bash", str(HERE / "install-macos.sh"), str(bundle), *flags], env=env, check=True)


def remove(scratch, env, label):
    subprocess.run(["/bin/bash", str(HERE / "uninstall-macos.sh")], env=env, check=True)
    if loaded(label) or Path(env["HISTMERSION_INSTALL_DIR"]).exists():
        raise ValueError("test agent or installation still present; scratch home retained")
    if not cluster_stopped(env, 60):
        raise ValueError("the scratch home's bundled PostgreSQL is still running (" + str(cluster_pid_file(env)) +
                         "); scratch home retained")
    shutil.rmtree(scratch)


def prepared(bundle, scratch, label, database, java_home, fresh):
    bundle = validate(bundle, scratch, label, database, real_home())
    if sys.platform != "darwin":
        raise ValueError("the LaunchAgent rehearsal runs only on macOS")
    if loaded(label):
        raise ValueError("test label is already loaded; refusing to replace it")
    if java_home is not None and not os.access(java_home / "bin/java", os.X_OK):
        raise ValueError("--java-home names no JDK")
    env = environment(scratch, label, database, free_ports(), java_home, fresh)
    scratch.mkdir(mode=0o700)
    (scratch / "tmp").mkdir()
    return bundle, env


def run(bundle, scratch, label, database, java_home=None, fresh=False):
    bundle, env = prepared(bundle, scratch, label, database, java_home, fresh)
    try:
        install(bundle, env, start=True)
        subprocess.run(["/usr/bin/curl", "--fail", "--silent", "--show-error", "--max-time", "10",
                        env["HISTMERSION_PUBLIC_URL"] + "/api/health"], env=env, check=True)
        print("\nLaunchAgent health passed on port " + env["HISTMERSION_PORT"] + " with " + database)
    finally:
        remove(scratch, env, label)


def stage(bundle, scratch, label, database, java_home=None, fresh=False):
    bundle, env = prepared(bundle, scratch, label, database, java_home, fresh)
    state = {"bundle": str(bundle), "database": database, "label": label, "env": env}
    try:
        install(bundle, env, start=False)
        write_state(scratch, state)
    except BaseException:
        remove(scratch, env, label)
        raise
    me = Path(__file__).resolve()
    print("\nInstalled without starting under " + label + " on port " + env["HISTMERSION_PORT"] + "; the agent is not loaded.")
    print("Next (runbook §8, 5.6–5.7):")
    print(f"  python3 -B {me} correct-spans {scratch}    # the one-time correction, under the service's environment")
    print(f"  python3 -B {me} start {scratch}            # load the test agent and wait for /api/health")
    print(f"  python3 -B {me} status {scratch}           # checks against {env['HISTMERSION_PUBLIC_URL']}")
    print(f"  python3 -B {me} finish {scratch}           # unload, uninstall, remove the scratch home")


def service_runner(state):
    shipped = installed(state) / "installers/service_run.py"
    return shipped if shipped.is_file() else HERE / "service_run.py"


def correct_spans(scratch):
    state = read_state(scratch, real_home())
    if loaded(state["label"]):
        raise ValueError("the test agent is loaded; the correction runs before it starts")
    return subprocess.run([sys.executable, "-B", str(service_runner(state)), "--platform", "macos",
                           "--service-file", str(plist_of(state)), "--label", state["label"], "--", "--correct-spans"],
                          env=state["env"]).returncode


def start(scratch, seconds):
    state = read_state(scratch, real_home())
    if loaded(state["label"]):
        raise ValueError("the test agent is already loaded")
    subprocess.run(["/bin/launchctl", "bootstrap", "gui/" + str(os.getuid()), str(plist_of(state))], check=True)
    if not healthy(state, seconds):
        raise ValueError(f"no /api/health within {seconds} s; the agent stays loaded for a look (finish unloads it)")
    print("healthy: " + state["env"]["HISTMERSION_PUBLIC_URL"] + " (" + state["label"] + ", " + state["database"] + ")")


def status(scratch):
    state = read_state(scratch, real_home())
    up = loaded(state["label"])
    answer = up and healthy(state, 0)
    print(json.dumps({"label": state["label"], "loaded": up, "healthy": answer, "database": state["database"],
                      "url": state["env"]["HISTMERSION_PUBLIC_URL"], "install": str(installed(state)),
                      "serviceFile": str(plist_of(state))}, indent=2))
    return 0 if answer else 1


def finish(scratch):
    state = read_state(scratch, real_home())
    if loaded(state["label"]):
        subprocess.run(["/bin/launchctl", "bootout", domain_of(state["label"])], check=True)
    remove(scratch, state["env"], state["label"])
    print("unloaded " + state["label"] + ", uninstalled and removed " + str(scratch))


def main(argv):
    parser = argparse.ArgumentParser(description="The cut-over rehearsal's install into a scratch home under a "
                                     "com.histmersion.test.* LaunchAgent; never the live label, home or install")
    commands = parser.add_subparsers(dest="action", required=True)
    for name in ("run", "stage"):
        command = commands.add_parser(name, help="install, health, uninstall" if name == "run"
                                      else "install with --no-start and hand over")
        command.add_argument("bundle", type=Path)
        command.add_argument("scratch_home", type=Path)
        command.add_argument("database")
        command.add_argument("--label", default="com.histmersion.test.rehearsal")
        command.add_argument("--java-home", type=Path, help="the JDK a JVM bundle runs on (the scratch home hides sdkman)")
        command.add_argument("--fresh-cluster", action="store_true",
                             help="the bundled PostgreSQL on a scratch port, initialised in the scratch data directory, "
                             "instead of the test cluster's database")
    for name in ("correct-spans", "start", "status", "finish"):
        command = commands.add_parser(name)
        command.add_argument("scratch_home", type=Path)
        if name == "start":
            command.add_argument("--wait", type=int, default=900, help="seconds to wait for /api/health")
    args = parser.parse_args(argv)
    if args.action in ("run", "stage"):
        chosen = run if args.action == "run" else stage
        chosen(args.bundle, args.scratch_home, args.label, args.database, args.java_home, args.fresh_cluster)
        return 0
    if args.action == "correct-spans":
        return correct_spans(args.scratch_home)
    if args.action == "start":
        start(args.scratch_home, args.wait)
        return 0
    if args.action == "status":
        return status(args.scratch_home)
    finish(args.scratch_home)
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main(sys.argv[1:]))
    except (ValueError, OSError, subprocess.CalledProcessError, json.JSONDecodeError) as error:
        sys.exit("macos-rehearsal: " + str(error))
