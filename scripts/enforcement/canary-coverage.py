#!/usr/bin/env python3
import re
import sys
import xml.etree.ElementTree as ElementTree
from pathlib import Path

PASSED_BUILD = re.compile(r"^ok {3}(builds/\S+)$")
RAN_VERIFY = re.compile(r"\[M-CANARY\] (V-[A-Z-]+):")
ANSI = re.compile(r"\x1b\[[0-9;]*[A-Za-z]")
NOT_PASSED = ("failure", "error", "skipped")


def canary_paths(canaries: Path) -> list[str]:
    directories = {
        file.parent
        for file in canaries.rglob("*")
        if file.is_file() and (file.suffix == ".scala" or file.name == "command")
    }
    relative = [directory.relative_to(canaries).as_posix() for directory in directories]
    return sorted(path for path in relative if "support" not in path.split("/"))


def passed_tests(reports: Path) -> list[str]:
    names = []
    for report in sorted(reports.glob("TEST-*.xml")):
        for case in ElementTree.parse(report).getroot().iter("testcase"):
            if not any(case.find(tag) is not None for tag in NOT_PASSED):
                names.append(case.get("name", ""))
    return names


def passed_in_log(log: Path) -> list[str]:
    lines = [ANSI.sub("", line) for line in log.read_text(encoding="utf-8", errors="replace").splitlines()]
    builds = [match.group(1) for match in map(PASSED_BUILD.match, lines) if match]
    verified = ["verify/" + match.group(1) for line in lines for match in [RAN_VERIFY.search(line)] if match]
    return builds + verified


def covered(path: str, names: list[str]) -> bool:
    return any(name == path or name.startswith(path + ":") for name in names)


def main(arguments: list[str]) -> int:
    if len(arguments) != 3:
        print("usage: canary-coverage.py <canaries directory> <test reports directory> <build canaries log>")
        return 2
    canaries, reports, log = (Path(argument) for argument in arguments)
    paths = canary_paths(canaries)
    if not paths:
        print(f"::error::no canary found under {canaries}")
        return 1
    names = passed_tests(reports) + passed_in_log(log)
    missing = [path for path in paths if not covered(path, names)]
    for path in paths:
        if path in missing:
            print(
                f"::error::the base branch's canary {path} did not fail as required under the pull request's"
                " enforcement: a rule was removed or loosened"
            )
        else:
            print(f"ok   {path} still fails under the pull request's enforcement")
    return 1 if missing else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
