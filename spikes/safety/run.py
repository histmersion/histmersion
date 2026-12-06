import argparse
import concurrent.futures
import json
from pathlib import Path
import sys
import zipfile

sys.dont_write_bytecode = True

import probe
from probe import CAPTURE, DEPS, ROOT, SAFE, SEPARATION, STRICT, command, execute

NIGHTLY = "3.11.0-RC1-bin-20261205-def595b-NIGHTLY"
KERNEL_DEPS = ["com.kubuszok::hearth:0.4.6", "io.github.iltotore::iron:3.4.1"]
observed = []


def run(name, sources, flags, deps=(), extra=()):
    result = execute(name, command(name, sources, flags, deps, extra))
    observed.append(result)
    return result


def parallel(items):
    with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
        observed.extend(pool.map(lambda item: execute(*item), items))


def availability():
    for mode, flags in [("plain", []), ("capture", CAPTURE), ("separation", SEPARATION),
                        ("capture-separation", CAPTURE + SEPARATION), ("safe", SAFE),
                        ("safe-experimental", SAFE + ["-experimental"]),
                        ("separation-experimental", CAPTURE + SEPARATION + ["-experimental"])]:
        run("availability-" + mode, ["availability/Pure.scala"], ["-Werror"] + flags)


def features():
    parallel(probe.cases("features"))
    for name in ["Shared", "Unscoped", "ConsumeFork", "AtomicHidden", "ConsumeByName"]:
        run("mutation-separation-" + name, ["mutation/" + name + ".scala"], SEPARATION + ["-Werror"])
    run("mutation-capture-Unscoped", ["mutation/Unscoped.scala"], CAPTURE + ["-Werror"])
    for name in ["JavaFile", "Socket", "GenericConstructor", "InferredConstructor"]:
        run("safe-extra-" + name, ["safe/" + name + ".scala"], SAFE + ["-Werror"])
    run("safe-nulls", ["safe/Null.scala"], SAFE + ["-Werror", "-Yexplicit-nulls"])
    run("safe-separation", ["mutation/Ref.scala", "mutation/Aliased.scala"], SAFE + SEPARATION + ["-Werror"])
    run("safe-unchecked-without-werror", ["safe/UncheckedMatch.scala"], SAFE + ["-unchecked"])
    for mode, flags in [("separation", SEPARATION), ("safe-separation", SAFE + SEPARATION)]:
        run("mutation-" + mode + "-OxLocalVar", ["mutation/OxLocalVar.scala"], flags + ["-Werror"], DEPS["ox"])
    run("untrusted-generic-library", ["safe-library"], ["-Werror"], extra=["-d", str(ROOT / "target/effect.jar")])
    for source in ["Inferred", "Explicit"]:
        run("untrusted-generic-" + source, ["safe-consumer/" + source + ".scala"], SAFE + ["-Werror"],
            extra=["--jar", str(ROOT / "target/effect.jar")])


def libraries():
    parallel(probe.cases("libraries"))
    for library, deps in DEPS.items():
        run("library-" + library + "-separation-nulls", ["libraries/" + library + ".scala"],
            STRICT + SEPARATION + ["-Yexplicit-nulls"], deps)
    run("library-trusted-bridge", ["libraries/trust"], CAPTURE + ["-Werror"], DEPS["schema"],
        ["-d", str(ROOT / "target/library-bridge.jar")])
    for mode, flags in [("safe", SAFE), ("safe-separation", SAFE + SEPARATION)]:
        run("library-trusted-" + mode, ["libraries/trusted-use"], STRICT + flags, DEPS["schema"],
            ["--jar", str(ROOT / "target/library-bridge.jar")])


def integration():
    sources = [
        "../../modules/util/runtime/model/src/main/scala/com/histmersion/util/runtime/Scope.scala",
        "../../modules/util/runtime/model/src/main/scala/com/histmersion/util/runtime/Fork.scala",
        "../../modules/domain-kernel/src/main/scala/com/histmersion/domain/kernel/database/ReadTx.scala",
        "../../modules/domain-kernel/src/main/scala/com/histmersion/domain/kernel/capability/Tx.scala",
    ]
    for mode, flags in [("capture", CAPTURE), ("separation", SEPARATION), ("safe", SAFE)]:
        run("util-runtime-" + mode, sources, STRICT + flags + ["-Yexplicit-nulls"], DEPS["ox"])
    for mode, flags in [("separation", SEPARATION), ("safe", SAFE)]:
        run("kernel-" + mode, ["../../modules/newtype/src/main/scala"],
            STRICT + flags + ["-Yexplicit-nulls"], KERNEL_DEPS)


def plugins():
    def build(name, sources, flags, inputs, output):
        return run(name, [sources], STRICT + flags + ["-Yexplicit-nulls"], KERNEL_DEPS,
                   (["--jar", ":".join(str(ROOT / ("target/" + jar + ".jar")) for jar in inputs)] if inputs else [])
                   + ["-d", str(ROOT / ("target/" + output + ".jar"))])

    def use(name, sources, flags, kernel, api):
        return run(name, [sources], STRICT + flags + ["-Yexplicit-nulls"], KERNEL_DEPS,
                   ["--jar", str(ROOT / ("target/" + kernel + ".jar")) + ":" +
                    str(ROOT / ("target/" + api + ".jar"))])

    build("plugin-kernel-capture", "plugins/kernel", CAPTURE, [], "kernel")
    build("plugin-api-plain", "plugins/api", [], ["kernel"], "api-plain")
    use("plugin-arxiv-capture-plain-api", "plugins/arxiv", CAPTURE, "kernel", "api-plain")
    use("plugin-arxiv-safe-plain-api", "plugins/arxiv", SAFE, "kernel", "api-plain")
    build("plugin-api-capture", "plugins/api", CAPTURE, ["kernel"], "api-capture")
    build("plugin-api-safe", "plugins/api", SAFE, ["kernel"], "api-safe")
    build("plugin-api-assumed", "plugins/api-assumed", ["-experimental"], ["kernel"], "api-assumed")
    use("plugin-arxiv-safe-assumed-api", "plugins/arxiv-of", SAFE, "kernel", "api-assumed")
    use("plugin-arxiv-safe-assumed-experimental", "plugins/arxiv-of", SAFE + ["-experimental"], "kernel", "api-assumed")
    build("plugin-kernel-noninline", "plugins/kernel-noninline", CAPTURE, [], "kernel-noninline")
    build("plugin-api-capture-noninline", "plugins/api", CAPTURE, ["kernel-noninline"], "api-capture-noninline")
    build("plugin-api-assumed-capture-noninline", "plugins/api-assumed", CAPTURE,
          ["kernel-noninline"], "api-assumed-capture-noninline")
    use("plugin-arxiv-safe-assumed-noninline", "plugins/arxiv-of", SAFE,
        "kernel-noninline", "api-assumed-capture-noninline")
    use("plugin-arxiv-tracked-safe", "plugins/arxiv-tracked", SAFE,
        "kernel-noninline", "api-assumed-capture-noninline")
    build("plugin-api-capturing-registry", "plugins/api-capturing-registry", CAPTURE,
          ["kernel-noninline"], "api-capturing-registry")
    for mode, flags in [("safe", SAFE), ("safe-separation", SAFE + SEPARATION)]:
        use("plugin-arxiv-capturing-registry-" + mode, "plugins/arxiv-tracked", flags,
            "kernel-noninline", "api-capturing-registry")
    use("plugin-arxiv-capturing-registry-plain", "plugins/arxiv", [], "kernel-noninline", "api-capturing-registry")


def casts():
    result = run("cast-plugin-build", ["casts/plugin"], ["-Werror", "-deprecation"],
                 ["org.scala-lang::scala3-compiler:" + probe.SCALA], ["-d", str(ROOT / "target/cast-plugin.jar")])
    if result["exit"]:
        return
    with zipfile.ZipFile(ROOT / "target/cast-plugin.jar", "a") as jar:
        jar.write(ROOT / "casts/plugin/resources/plugin.properties", "plugin.properties")
    run("cast-macro-build", ["casts/macro"], [], extra=["-d", str(ROOT / "target/cast-macro.jar")])
    for source in ["safe/Cast.scala", "safe/TypeTest.scala", "safe/UncheckedMatch.scala",
                   "casts/use/Checked.scala", "casts/use/Expanded.scala", "casts/use/ExpandedCast.scala",
                   "casts/use/InlineArgument.scala", "casts/use/Nested.scala",
                   "libraries/optics.scala", "libraries/jsoniter.scala"]:
        flags = ["-unchecked", "-Xplugin:" + str(ROOT / "target/cast-plugin.jar"), "-Xplugin-require:safety-cast"]
        if source != "casts/use/Expanded.scala":
            flags.append("-Werror")
        deps = DEPS[Path(source).stem] if source.startswith("libraries/") else []
        run("ecast-" + Path(source).stem, [source], flags, deps, ["--jar", str(ROOT / "target/cast-macro.jar")])
    run("ecast-expanded-werror", ["casts/use/Expanded.scala"],
        ["-unchecked", "-Werror", "-Xplugin:" + str(ROOT / "target/cast-plugin.jar"), "-Xplugin-require:safety-cast"],
        extra=["--jar", str(ROOT / "target/cast-macro.jar")])
    run("bytecode", ["bytecode/Casts.scala"], ["-Werror"], extra=["-d", str(ROOT / "target/bytecode.jar")])
    observed.append(execute("bytecode-javap", ["javap", "-c", "-p", "-classpath", str(ROOT / "target/bytecode.jar"),
                                              "safety.bytecode.Casts$", "safety.bytecode.Row"]))


def web():
    deps = ["com.raquo::laminar::17.2.1", "com.kubuszok::kindlings-jsoniter-derivation::0.4.1",
            "com.github.plokhotnyuk.jsoniter-scala::jsoniter-scala-core::2.43.0"]
    for mode, flags in [("separation", SEPARATION), ("safe", SAFE)]:
        run("web-" + mode, ["web"], STRICT + flags, deps, ["--js", "--js-version", "1.23.0"])


def nightly():
    probe.SCALA = "3.nightly"
    run("nightly-resolution", ["availability/Pure.scala"], SAFE + SEPARATION + ["-Werror"])
    probe.SCALA = NIGHTLY
    for name, sources, flags, deps in [
        ("magnum", ["libraries/magnum.scala"], STRICT + SEPARATION, DEPS["magnum"]),
        ("inferred", ["safe/InferredConstructor.scala"], SAFE + ["-Werror"], []),
        ("null", ["safe/Null.scala"], SAFE + ["-Werror"], []),
        ("alias", ["mutation/Ref.scala", "mutation/Aliased.scala"], SAFE + ["-Werror"], []),
        ("jsoniter", ["libraries/jsoniter.scala"], STRICT + SAFE, DEPS["jsoniter"]),
    ]:
        run("nightly-" + name, sources, flags, deps)
    run("nightly-generic-explicit", ["safe/GenericConstructor.scala"], SAFE + ["-Werror"])
    for mode, source in [("inferred", "Inferred"), ("explicit", "Explicit")]:
        run("nightly-untrusted-" + mode, ["safe-consumer/" + source + ".scala"], SAFE + ["-Werror"],
            extra=["--jar", str(ROOT / "target/effect.jar")])


def formatting():
    observed.append(execute("formatter", ["cs", "launch", "org.scalameta:scalafmt-cli_2.13:3.11.5", "--",
                                          "--non-interactive", "--stdout", "--config", str(ROOT.parent.parent / ".scalafmt.conf"),
                                          probe.materialized("formatter", "mutation/Ref.scala"),
                                          probe.materialized("formatter", "mutation/Valid.scala")]))


def verify(records):
    expected = json.loads((ROOT / "expected.json").read_text())
    problems = []
    for record in records:
        name = record["name"]
        rule = expected.get(name)
        if rule is None:
            problems.append(name + ": missing expectation")
            continue
        output = (ROOT / "results" / (name + ".log")).read_text()
        if record["exit"] != rule["exit"]:
            problems.append(name + ": unexpected exit status")
        for text in rule.get("contains", []):
            if text not in output:
                problems.append(name + ": missing diagnostic " + text)
        for text in rule.get("excludes", []):
            if text in output:
                problems.append(name + ": unexpected diagnostic " + text)
    print(f"Verified {len(records)} experiments; {len(problems)} mismatches.", flush=True)
    for problem in problems:
        print(problem, flush=True)
    return bool(problems)


if __name__ == "__main__":
    groups = {name: globals()[name] for name in ["availability", "features", "libraries", "integration", "plugins", "casts", "web", "formatting", "nightly"]}
    parser = argparse.ArgumentParser()
    parser.add_argument("group", choices=["all", "verify"] + list(groups), default="all", nargs="?")
    args = parser.parse_args()
    if args.group == "verify":
        records = [json.loads(path.read_text()) for path in sorted((ROOT / "results").glob("*.json"))]
        expected = json.loads((ROOT / "expected.json").read_text())
        missing = set(expected) - {record["name"] for record in records}
        if missing:
            print("Missing recorded experiments: " + ", ".join(sorted(missing)))
            raise SystemExit(1)
        records = [record for record in records if record["name"] in expected]
        raise SystemExit(verify(records))
    if args.group == "all":
        for name, group in groups.items():
            if name != "nightly":
                group()
    else:
        groups[args.group]()
    raise SystemExit(verify(observed))
