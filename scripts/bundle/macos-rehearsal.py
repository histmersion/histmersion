import argparse
import os
from pathlib import Path
import pwd
import re
import shutil
import socket
import subprocess
import sys


def validate(bundle, scratch, label, database, live_home):
    live_home = live_home.resolve()
    if not scratch.is_absolute() or scratch != scratch.resolve():
        raise ValueError("scratch home must be absolute, without symlinks or traversal")
    if scratch.parent != live_home or not re.fullmatch(r"Histmersion-rehearsal-[A-Za-z0-9-]+", scratch.name):
        raise ValueError("scratch home must be a fresh Histmersion-rehearsal-* child of the real home")
    if scratch.exists() or scratch.is_symlink():
        raise ValueError("scratch home already exists")
    if not re.fullmatch(r"com\.histmersion\.test\.[A-Za-z0-9-]+", label):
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


def run(bundle, scratch, label, database):
    bundle = validate(bundle, scratch, label, database, Path(pwd.getpwuid(os.getuid()).pw_dir))
    if sys.platform != "darwin":
        raise ValueError("the LaunchAgent rehearsal runs only on macOS")
    domain = "gui/" + str(os.getuid()) + "/" + label
    if subprocess.run(["/bin/launchctl", "print", domain], capture_output=True).returncode == 0:
        raise ValueError("test label is already loaded; refusing to replace it")
    scratch.mkdir(mode=0o700)
    (scratch / "tmp").mkdir()
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        port = listener.getsockname()[1]
    here = Path(__file__).resolve().parent
    env = {
        "HOME": str(scratch), "PATH": str(Path(shutil.which("python3")).parent) + ":/usr/bin:/bin:/usr/sbin:/sbin",
        "TMPDIR": str(scratch / "tmp"), "HISTMERSION_INSTALL_DIR": str(scratch / "Applications/Histmersion"),
        "HISTMERSION_BIN_DIR": str(scratch / "bin"), "HISTMERSION_SERVICE_LABEL": label,
        "HISTMERSION_DATA_DIR": str(scratch / "data"), "HISTMERSION_CONFIG": str(scratch / "histmersion.conf"),
        "HISTMERSION_DB_URL": "jdbc:postgresql://127.0.0.1:55473/" + database,
        "HISTMERSION_PG_PORT": "55473", "HISTMERSION_PORT": str(port),
        "HISTMERSION_PUBLIC_URL": "http://127.0.0.1:" + str(port),
        "HISTMERSION_CODESIGN_IDENTITY": "-",
        "GNUPGHOME": str(scratch / ".gnupg"), "PYTHONDONTWRITEBYTECODE": "1",
    }
    try:
        subprocess.run(["/bin/bash", str(here / "install-macos.sh"), str(bundle), "--prebuilt"], env=env, check=True)
        subprocess.run(["/usr/bin/curl", "--fail", "--silent", "--show-error", "--max-time", "10",
                        env["HISTMERSION_PUBLIC_URL"] + "/api/health"], env=env, check=True)
        print("\nLaunchAgent health passed on port " + str(port) + " with " + database)
    finally:
        subprocess.run(["/bin/bash", str(here / "uninstall-macos.sh")], env=env, check=True)
        result = subprocess.run(["/bin/launchctl", "print", domain], env=env, capture_output=True)
        if result.returncode == 0 or Path(env["HISTMERSION_INSTALL_DIR"]).exists():
            raise ValueError("test agent or installation still present; scratch home retained")
        shutil.rmtree(scratch)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Run before each cut-over rehearsal; never uses the live label or home")
    parser.add_argument("bundle", type=Path)
    parser.add_argument("scratch_home", type=Path)
    parser.add_argument("database")
    parser.add_argument("--label", default="com.histmersion.test.rehearsal")
    args = parser.parse_args()
    try:
        run(args.bundle, args.scratch_home, args.label, args.database)
    except (ValueError, OSError, subprocess.CalledProcessError) as error:
        sys.exit("macos-rehearsal: " + str(error))
