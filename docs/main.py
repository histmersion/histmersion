import os
import re
import subprocess

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)


def _version() -> str:
    try:
        with open(os.path.join(ROOT, "build.sbt"), encoding="utf-8") as f:
            m = re.search(r'ThisBuild\s*/\s*version\s*:=\s*"([^"]+)"', f.read())
            if m:
                return m.group(1)
    except OSError:
        pass
    try:
        out = subprocess.run(["git", "describe", "--tags"], cwd=ROOT, capture_output=True, text=True, timeout=5)
        if out.returncode == 0 and out.stdout.strip():
            return out.stdout.strip()
    except (OSError, subprocess.SubprocessError):
        pass
    return "unknown"


def define_env(env):
    version = _version()
    extra = env.conf.get("extra", {}) if hasattr(env, "conf") else {}
    blob = extra.get("repo_blob", "https://github.com/histmersion/histmersion/blob/master/")

    @env.macro
    def histmersion_version() -> str:
        return version

    @env.macro
    def repo_file(path: str, text: str = "") -> str:
        label = text or f"`{path}`"
        return f"[{label}]({blob}{path.lstrip('/')})"
