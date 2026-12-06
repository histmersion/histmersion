import argparse
import concurrent.futures
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import tempfile
import time

ROOT = Path(__file__).resolve().parent
REPOSITORY = ROOT.parent.parent
SCALA = os.environ.get("SAFETY_SCALA", "3.10.2-RC2")
CAPTURE = ["-language:experimental.captureChecking"]
SEPARATION = ["-language:experimental.separationChecking"]
SAFE = ["-language:experimental.safe"]
STRICT = [
    "-source:future", "-deprecation", "-feature", "-unchecked",
    "-language:strictEquality", "-Werror", "-Wall", "-Wunused:all",
    "-Wvalue-discard", "-Wnonunit-statement", "-Wimplausible-patterns",
    "-Wsafe-init", "-Wshadow:all", "-Wtostring-interpolated",
    "-Wrecurse-with-default", "-Winfer-union", "-Wenum-comment-discard",
    "-WunstableInlineAccessors", "-Wwrong-arrow", "-Xcheck-macros",
    "-Wconf:id=E165:e", "-Wconf:id=E235:e",
]
DEPS = {
    "ox": ["com.softwaremill.ox::core:1.0.2"],
    "magnum": ["com.augustnagro::magnum:2.0.0"],
    "tapir": ["com.softwaremill.sttp.tapir::tapir-core:1.14.1"],
    "sttp": ["com.softwaremill.sttp.client4::core:4.1.3"],
    "jsoniter": ["com.github.plokhotnyuk.jsoniter-scala::jsoniter-scala-core:2.43.0",
                 "com.kubuszok::kindlings-jsoniter-derivation:0.4.1"],
    "schema": ["com.kubuszok::kindlings-tapir-schema-derivation:0.4.1",
               "com.kubuszok::kindlings-jsoniter-derivation:0.4.1"],
    "optics": ["com.kubuszok::kindlings-optics:0.4.1"],
    "iron": ["io.github.iltotore::iron:3.4.1"],
    "sconfig": ["com.kubuszok::kindlings-sconfig-derivation:0.4.1"],
}


def materialized(name, source):
    path = (ROOT / source).resolve()
    sample = path.with_name(path.name + ".sample")
    if path.exists() or not sample.exists():
        return str(path)
    copy = ROOT / "target" / name / "samples" / path.relative_to(ROOT)
    copy.parent.mkdir(parents=True, exist_ok=True)
    copy.write_text(sample.read_text())
    return str(copy)


def command(name, sources, flags, deps=(), extra=(), action="compile"):
    args = ["scala-cli", action, "--server=false", "--scala", SCALA,
            "--workspace", str(ROOT / "target" / name)]
    args += [materialized(name, source) for source in sources]
    for flag in flags:
        args += ["-O", flag]
    for dep in deps:
        args += ["--dependency", dep]
    return args + list(extra)


def recorded(text):
    home = Path.home()
    prefixes = {
        str(REPOSITORY): ".",
        str(home / "Library/Caches/Coursier/v1"): "<coursier-cache>",
        str(home / ".cache/coursier/v1"): "<coursier-cache>",
        str(home / "Library/Caches"): "<cache>",
        str(home / ".cache"): "<cache>",
        str(home): "<home>",
        tempfile.gettempdir(): "<tmp>",
        str(Path(tempfile.gettempdir()).resolve()): "<tmp>",
    }
    for variable, placeholder in [("COURSIER_CACHE", "<coursier-cache>"),
                                  ("JAVA_HOME", "<java-home>"),
                                  ("XDG_CACHE_HOME", "<cache>")]:
        if os.environ.get(variable):
            prefixes[str(Path(os.environ[variable]).resolve())] = placeholder
    for prefix in sorted(prefixes, key=len, reverse=True):
        replacement = prefixes[prefix]
        text = text.replace(prefix + "/", "" if replacement == "." else replacement + "/")
        text = text.replace(prefix, replacement)
    return text


def execute(name, args):
    started = time.monotonic()
    result = subprocess.run(args, cwd=REPOSITORY, text=True, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT)
    elapsed = round(time.monotonic() - started, 2)
    output = recorded(re.sub(r"\x1b\[[0-9;]*m", "", result.stdout))
    record = {"name": name, "scala": SCALA, "command": shlex.join([recorded(arg) for arg in args]),
              "exit": result.returncode, "seconds": elapsed}
    destination = ROOT / "results"
    destination.mkdir(exist_ok=True)
    (destination / f"{name}.log").write_text(
        "$ " + record["command"] + "\n" + output +
        f"\nexit={result.returncode} seconds={elapsed}\n")
    (destination / f"{name}.json").write_text(json.dumps(record, indent=2) + "\n")
    print(f"{name}: exit={result.returncode} {elapsed}s", flush=True)
    return record


def cases(group):
    if group == "features":
        for mode, flags in [("capture", CAPTURE), ("separation", SEPARATION), ("safe", SAFE)]:
            for name in ["Valid", "ReadOnly", "BadMethod", "Unmarked", "Aliased",
                         "Consumed", "ArrayAlias", "AtomicGap", "AtomicTracked"]:
                sources = [f"mutation/{name}.scala"]
                if name in ["Valid", "ReadOnly", "Aliased", "Consumed"]:
                    sources.insert(0, "mutation/Ref.scala")
                label = f"mutation-{mode}-{name}"
                yield label, command(label, sources, ["-Werror"] + flags)
        for mode, flags in [("plain", []), ("safe", SAFE)]:
            for source in sorted((ROOT / "safe").glob("*.scala")):
                label = f"safe-{mode}-{source.stem}"
                yield label, command(label, [str(source)], ["-Werror", "-unchecked"] + flags)
        for name in ["ImportSafe", "ImportSeparation"]:
            yield name, command(name, [f"availability/{name}.scala"], ["-Werror"])
    if group == "libraries":
        for library, deps in DEPS.items():
            for mode, flags in [("capture", CAPTURE), ("separation", SEPARATION), ("safe", SAFE)]:
                label = f"library-{library}-{mode}"
                yield label, command(label, [f"libraries/{library}.scala"], STRICT + flags, deps)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("group", choices=["features", "libraries"])
    parser.add_argument("--filter", default="")
    parser.add_argument("--jobs", type=int, default=2)
    args = parser.parse_args()
    selected = [case for case in cases(args.group) if args.filter in case[0]]
    with concurrent.futures.ThreadPoolExecutor(max_workers=args.jobs) as pool:
        list(pool.map(lambda item: execute(*item), selected))
