import argparse
import importlib.util
import json
import os
from pathlib import Path
import sys
import zipfile

from bundle_common import ROOT, require, write_json


FIRST_PARTY = "AGPL-3.0-or-later"
UNSTATED = "(none stated in package metadata)"
PARTS = ("server", "cli", "resolver", "sloth", "web")


def licences_module():
    spec = importlib.util.spec_from_file_location("third_party_licences", ROOT / "scripts/dev/third_party_licences.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def command_classpath(path):
    arguments = path.read_text(encoding="utf-8").splitlines()
    require(arguments.count("-cp") == 1, f"{path.name} names no single class path")
    return arguments[arguments.index("-cp") + 1].split(os.pathsep)


def exported_classpath(path, licences):
    return licences.parse_sbt_export(path.read_text(encoding="utf-8"))


def clean(entry):
    return entry.split(">sha256-", 1)[0]


REPACKAGED = {"stainless-library": "Apache-2.0 (ch.epfl.lara:stainless-library, compiled by this build)"}


def first_party(entry):
    path = clean(entry)
    return path.startswith("${OUT}/") or Path(path).is_relative_to(ROOT / "target")


def built_part(name):
    return name.removesuffix(".jar").split("_3-", 1)[0]


def pom_licence(licences, cache, artifact):
    coords, repository, filename = artifact
    current, depth, found = coords, 0, []
    while current and not found and depth < 6:
        pom = licences.read_pom(cache, current, repository, filename if depth == 0 else None)
        found = licences.pom_licences(pom)
        current = licences.pom_parent(pom)
        depth += 1
    return found


def row(entry, part, licences, cache):
    path = clean(entry)
    name = Path(path).name
    if first_party(entry):
        return {"jar": name, "name": "com.histmersion:" + built_part(name), "version": "this release",
                "license": REPACKAGED.get(built_part(name), FIRST_PARTY), "classification": "compatible", "parts": [part]}
    artifact = licences.maven_artifact(entry)
    require(artifact is not None, f"a {part} jar is neither first-party nor a Maven artifact: {name}")
    stated = pom_licence(licences, cache, artifact)
    classification = licences.classify(stated, any_of=True)
    require(classification != "INCOMPATIBLE", f"{':'.join(artifact[0])} is licensed {stated}, incompatible with the AGPL")
    coords = artifact[0]
    return {"jar": name, "name": f"{coords[0]}:{coords[1]}", "version": coords[2],
            "license": " / ".join(stated) or UNSTATED, "classification": classification, "parts": [part]}


def inventory(classpaths, licences, cache):
    rows = {}
    for part in PARTS:
        for entry in classpaths.get(part, []):
            path = clean(entry)
            if not path.endswith(".jar"):
                continue
            name = Path(path).name
            if name in rows:
                if part not in rows[name]["parts"]:
                    rows[name]["parts"].append(part)
                continue
            rows[name] = row(entry, part, licences, cache)
    require(all(rows.get(Path(clean(e)).name) for e in classpaths.get("server", []) if clean(e).endswith(".jar")),
            "the server's class path is not covered")
    return [rows[name] for name in sorted(rows)]


def sloth_row(sloth):
    return {"jar": "sloth.jar", "name": "org.virtuslab:sloth", "version": sloth, "license": "Apache-2.0",
            "classification": "compatible", "parts": ["sloth"]}


def web_jar(kit):
    for name in (kit / "classpath").read_text(encoding="utf-8").split():
        with zipfile.ZipFile(kit / "lib" / name) as jar:
            if "web/build-id.txt" in jar.namelist():
                return name
    raise ValueError("no kit jar carries the web page (web/build-id.txt)")


def shipped(rows, kit, variant, cli_names):
    require(variant in ("native", "jvm"), f"unknown variant: {variant}")
    kit_jars = set((kit / "classpath").read_text(encoding="utf-8").split())
    resolver = set((kit / "tools/resolver/classpath").read_text(encoding="utf-8").split())
    page = web_jar(kit)
    result = []
    for item in rows:
        for part in item["parts"]:
            if part == "server":
                require(item["jar"] in kit_jars, f"the kit lacks the server jar {item['jar']}")
                files, scope = ["kit/lib/" + item["jar"]], "jvm"
                if variant == "native":
                    result.append(dict(scope="native", files=["bin/histmersion-server"], **entry_of(item)))
            elif part == "resolver":
                require(item["jar"] in resolver, f"the kit lacks the resolver jar {item['jar']}")
                files, scope = ["kit/tools/resolver/" + item["jar"]], "jvm"
            elif part == "sloth":
                files, scope = ["kit/tools/sloth.jar"], "jvm"
            elif part == "cli":
                if variant == "native":
                    files, scope = ["bin/histmersion"], "native"
                else:
                    require(item["jar"] in cli_names, f"the JVM CLI lacks {item['jar']}")
                    files, scope = ["cli-jvm/lib/" + cli_names[item["jar"]]], "jvm"
            else:
                files, scope = ["kit/lib/" + page], "web"
            result.append(dict(scope=scope, files=files, **entry_of(item)))
    unique = {json.dumps(item, sort_keys=True): item for item in result}
    return [unique[key] for key in sorted(unique)]


def entry_of(item):
    return {key: item[key] for key in ("name", "version", "license")}


def main():
    parser = argparse.ArgumentParser(description="What a release ships, with each jar's licence, for its notices")
    parser.add_argument("--server-command", type=Path, required=True)
    parser.add_argument("--cli-command", type=Path, required=True)
    parser.add_argument("--resolver-export", type=Path, required=True)
    parser.add_argument("--web-export", type=Path, required=True)
    parser.add_argument("--sloth-version", required=True)
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    licences = licences_module()
    classpaths = {
        "server": command_classpath(args.server_command), "cli": command_classpath(args.cli_command),
        "resolver": exported_classpath(args.resolver_export, licences), "web": exported_classpath(args.web_export, licences),
    }
    require(classpaths["resolver"] and classpaths["web"], "an sbt export names no class path")
    rows = inventory(classpaths, licences, licences.coursier_cache()) + [sloth_row(args.sloth_version)]
    write_json(args.out, rows)
    print(f"{args.out}: {len(rows)} jars")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError) as error:
        sys.exit(f"dependencies: {error}")
