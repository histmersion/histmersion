#!/usr/bin/env python3
import argparse
import platform
import subprocess
import sys

import build_parts


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--platform", choices=["osx-arm64", "linux-64", "linux-aarch64"])
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--out", default="THIRD-PARTY.md")
    args = parser.parse_args()
    chosen = args.platform or {("Darwin", "arm64"): "osx-arm64",
                               ("Linux", "x86_64"): "linux-64",
                               ("Linux", "aarch64"): "linux-aarch64"}.get((platform.system(), platform.machine()))
    if not chosen:
        parser.error("set --platform for this bundle's runtime")
    root = build_parts.ROOT
    tasks = [f"show {part}/Runtime/fullClasspath" for part in ("server", "cli", "plugin-api", "plugin-testkit")]
    tasks.append("show web/Compile/fullClasspath")
    log = root / "target/licences-classpaths.log"
    log.parent.mkdir(exist_ok=True)
    with log.open("w", encoding="utf-8") as output:
        subprocess.run(["bash", "scripts/dev/sbt.sh", "; ".join(tasks)], cwd=root,
                       stdout=output, stderr=subprocess.STDOUT, check=True)
    command = [sys.executable, "scripts/dev/third_party_licences.py", "--classpaths", str(log),
               "--platform", chosen, "--out", args.out]
    if args.check:
        command.append("--check")
    return subprocess.run(command, cwd=root).returncode


if __name__ == "__main__":
    sys.exit(main())
