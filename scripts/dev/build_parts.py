#!/usr/bin/env python3
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
EVAL = ('eval { import histmersion.enforcement.*; Architecture.parts.foreach(p => '
        'println("HM-PART\\t" + Seq(p.id, p.directory, p.sharedSources.getOrElse(p.directory), '
        '(p.dependsOn ++ Architecture.providedEdges(p) ++ Architecture.runtimeEdges(p) ++ '
        'Architecture.testEdges(p) ++ Canary.extraEdges(p)).distinct.mkString(",")).mkString("\\t"))) }')


def parse(text):
    parts = {}
    for line in text.splitlines():
        if not line.startswith("HM-PART\t"):
            continue
        _, name, directory, source, edges = line.split("\t")
        if not re.fullmatch(r"[a-z][a-z0-9-]*", name) or name in parts:
            raise ValueError("invalid or duplicate project id in build metadata")
        parts[name] = {"directory": directory, "source": source,
                       "dependencies": set(edges.split(",")) if edges else set()}
    if not parts or any(p["dependencies"] - parts.keys() for p in parts.values()):
        raise ValueError("missing or incomplete build metadata")
    return parts


def load():
    result = subprocess.run(["bash", str(ROOT / "scripts/dev/sbt.sh"), EVAL],
                            cwd=ROOT, capture_output=True, text=True)
    if result.returncode:
        sys.stderr.write(result.stdout + result.stderr)
        result.check_returncode()
    return parse(result.stdout)


def changed(base):
    def git(*args):
        return subprocess.check_output(["git", *args], cwd=ROOT)
    merge = git("merge-base", base, "HEAD").decode().strip()
    return sorted({p.decode() for p in (git("diff", "--name-only", "-z", merge)
                  + git("ls-files", "--others", "--exclude-standard", "-z")).split(b"\0") if p})


def affected(paths, parts):
    selected = set()
    inert = ("docs/", "rewrite/", "scripts/", ".github/", ".agents/", ".claude/")
    for path in paths:
        path = path.removeprefix("./")
        owners = {name for name, part in parts.items()
                  if any(path.startswith(part[key] + "/") for key in ("directory", "source"))}
        if owners:
            selected |= owners
        elif path.startswith("modules/") or path.startswith(("project/", "db/", "agents/", "skills/", "runtime/")):
            selected |= parts.keys()
        elif not path.startswith(inert) and path not in {
                "justfile", "README.md", "AGENTS.md", "CLAUDE.md", ".gitignore", ".mcp.json.example"}:
            selected |= parts.keys()
    while True:
        expanded = selected | {name for name, part in parts.items() if part["dependencies"] & selected}
        if expanded == selected:
            return sorted(selected)
        selected = expanded
