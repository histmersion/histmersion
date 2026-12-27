import hashlib
import json
import os
from pathlib import Path
import platform
import re
import shutil
import subprocess


ROOT = Path(__file__).resolve().parents[2]
PLATFORMS = ("osx-arm64", "linux-64", "linux-aarch64")
RESERVE = 15 * 1024**3


def require(condition, message):
    if not condition:
        raise ValueError(message)


def host_platform():
    value = {("Darwin", "arm64"): "osx-arm64", ("Linux", "x86_64"): "linux-64",
             ("Linux", "aarch64"): "linux-aarch64"}.get((platform.system(), platform.machine()))
    require(value, "unsupported runtime host")
    return value


def space(path, budget=0):
    free = shutil.disk_usage(path).free
    require(free - budget >= RESERVE, f"keep 15 GiB free: {free} bytes available, {budget} bytes needed")


def fresh_target(path):
    path = Path(os.path.abspath(path))
    target = ROOT / "target"
    require(path.is_relative_to(target) and path != target, "output must be below this checkout's target/")
    for parent in (path, *path.parents):
        require(not parent.is_symlink(), f"symlinked output: {parent.name}")
        if parent == ROOT:
            break
    require(not path.exists(), f"output already exists: {path.name}")
    path.parent.mkdir(parents=True, exist_ok=True)
    return path


def relative(name):
    require(isinstance(name, str) and name and "\\" not in name and "\n" not in name,
            "invalid relative asset path")
    path = Path(name)
    require(not path.is_absolute() and all(p not in ("", ".", "..") for p in name.split("/")),
            f"unsafe asset path: {name}")
    return path


def sha(path):
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def write_json(path, value):
    path.write_text(json.dumps(value, indent=2, sort_keys=True) + "\n", encoding="utf-8")


def read_json(path):
    return json.loads(path.read_text(encoding="utf-8"))


def files(root):
    require(root.is_dir() and not root.is_symlink(), f"missing regular directory: {root.name}")
    result = {}
    for path in sorted(root.rglob("*")):
        name = path.relative_to(root).as_posix()
        relative(name)
        if path.is_symlink():
            link = os.readlink(path)
            require(not os.path.isabs(link) and path.resolve().is_relative_to(root.resolve()) and path.exists(),
                    f"escaping or broken symlink: {name}")
            result[name] = {"link": link}
        elif path.is_file():
            result[name] = {"sha256": sha(path), "mode": path.stat().st_mode & 0o777}
        else:
            require(path.is_dir(), f"special file: {name}")
    return result


def checked_file(root, name, executable=False, empty=False):
    path = root / relative(name)
    require(path.is_file() and (empty or path.stat().st_size) and not path.is_symlink(), f"missing regular asset: {name}")
    if executable:
        require(os.access(path, os.X_OK), f"asset is not executable: {name}")
    return path


def checksums(root, name="SHA256SUMS"):
    sums = checked_file(root, name).read_text(encoding="utf-8").splitlines()
    names = set()
    for line in sums:
        match = re.fullmatch(r"([0-9a-f]{64})  (.+)", line)
        require(match, f"invalid {name} entry")
        digest, asset = match.groups()
        require(asset not in names, f"duplicate checksum: {asset}")
        names.add(asset)
        require(sha(checked_file(root, asset, empty=True)) == digest, f"checksum mismatch: {asset}")
    require(names, f"empty {name}")
    return names


def run(command, **kwargs):
    return subprocess.run([str(x) for x in command], check=True, timeout=kwargs.pop("timeout", 1800), **kwargs)
