import argparse
import json
from pathlib import Path


READS = {"get_source": {"library-read"}, "passages": {"library-read"}, "check_edits": {"article-read"}}


def generate(role):
    if set(role) != {"role", "tools", "starterPermissions"}:
        raise ValueError("Unknown or missing role field")
    tools = role["tools"]
    for name, permissions in tools.items():
        if name not in READS or set(permissions) != READS[name]:
            raise ValueError("Unknown tool or changed read declaration")
    permitted = set(role["starterPermissions"])
    if not permitted <= set().union(*READS.values()):
        raise ValueError("Unknown starter permission")
    allowed = sorted(name for name, permissions in tools.items() if set(permissions) <= permitted)
    return {
        "reads": allowed,
        "libraryConfig": {
            "allowedRoots": [],
            "commandPermissions": [],
            "networkPermissions": [],
            "classifiedWrite": False,
        },
    }


def scala_source(policy):
    reads = ", ".join(json.dumps(name) for name in policy["reads"])
    return (
        "package com.histmersion\npackage spike.tacit.capability\n\n"
        "import language.experimental.safe\n\n"
        "private[capability] object GeneratedPolicy:\n"
        f"  val reads: Set[String] = Set({reads})\n"
    )


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--scala", type=Path)
    args = parser.parse_args()
    policy = generate(json.loads(Path("roles.json").read_text()))
    if args.scala:
        args.scala.parent.mkdir(parents=True, exist_ok=True)
        args.scala.write_text(scala_source(policy))
    else:
        print(json.dumps(policy, indent=2))
