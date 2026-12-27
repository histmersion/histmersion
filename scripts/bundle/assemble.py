import argparse
import gzip
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile

from bundle_common import ROOT, checked_file, files, fresh_target, host_platform, read_json, require, run, sha, space, write_json
import dependencies
from release_layout import (INSTALLERS, ORIGINS, VARIANTS, cli_jvm_layout, kit_layout, maven_layout, native_platform,
                            runtime_layout, server_records, tracked_seeds, validate)
from runtimes import converter_notices


EMPTY_SET = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
LAUNCHER_SCRIPTS = ("relink", "server-jvm", "signing", "toolchain")


def head():
    return run(["git", "rev-parse", "HEAD"], cwd=ROOT, capture_output=True, text=True).stdout.strip()


def clean_tree():
    status = run(["git", "status", "--porcelain"], cwd=ROOT, capture_output=True, text=True).stdout
    require(not status.strip(), "the checkout has uncommitted or untracked files; a release is built from a commit")


def input_inventory(inputs):
    return {name: info for name, info in files(inputs).items() if name != "release-inputs.json"}


def origin_allowed(origin, native):
    require(origin in ORIGINS, f"unknown origin: {origin}")
    if origin == "owner-mac":
        require(os.environ.get("HISTMERSION_NATIVE_HOST") == "owner-mac",
                "origin owner-mac needs HISTMERSION_NATIVE_HOST=owner-mac (ADR 0123)")
        return
    require(not native, f"origin {origin} builds no native image (ADR 0117); its releases are JVM releases")
    if origin == "ci":
        require(os.environ.get("GITHUB_ACTIONS") == "true", "origin ci is recorded only in CI")


def native_images(native, commit, platform):
    for name in ("histmersion", "histmersion-server"):
        binary = checked_file(native, name, True)
        require(native_platform(binary) == platform, f"native image source/target platform mismatch: {name}")
        evidence = read_json(checked_file(native, name + ".evidence.json"))
        require(evidence.get("head") == commit and evidence.get("sha256") == sha(binary),
                f"{name} was not built and self-checked from this commit (native.py build writes its evidence)")


def cli_jvm(command, destination):
    arguments = command.read_text(encoding="utf-8").splitlines()
    require(arguments.count("-cp") == 1, "the CLI command names no single class path")
    main = arguments[-1]
    require(re.fullmatch(r"com\.histmersion\.[\w$.]+", main), "the CLI command names no Histmersion main class")
    destination.mkdir(parents=True)
    names = []
    for index, jar in enumerate(arguments[arguments.index("-cp") + 1].split(os.pathsep), 1):
        source = Path(jar)
        require(source.is_file() and source.suffix == ".jar", f"the CLI class path names a missing jar: {source.name}")
        name = f"{index:03d}-{source.name}"
        (destination / "lib").mkdir(exist_ok=True)
        shutil.copyfile(source, destination / "lib" / name)
        names.append(name)
    (destination / "classpath").write_text("".join(n + "\n" for n in names))
    (destination / "main-class").write_text(main + "\n")
    cli_jvm_layout(destination)


def spi_version(kit, java_home):
    classpath = os.pathsep.join(str(kit / "lib" / n) for n in checked_file(kit, "classpath").read_text().split())
    with tempfile.TemporaryDirectory() as scratch:
        report = Path(scratch) / "plugins.tsv"
        environment = {"PATH": "/usr/bin:/bin", "HOME": scratch, "TMPDIR": scratch,
                       "HISTMERSION_CONFIG": str(Path(scratch) / "absent.conf"),
                       "HISTMERSION_DATA_DIR": str(Path(scratch) / "data"), "HISTMERSION_RUNTIME": "false"}
        run([java_home / "bin/java", "-cp", classpath, checked_file(kit, "main-class").read_text().strip(),
             "--plugins", report], env=environment, capture_output=True, timeout=300)
        rows = [line.split("\t") for line in report.read_text(encoding="utf-8").splitlines()]
    versions = [row[1] for row in rows if row[0] == "spi" and len(row) > 1 and row[1].isdigit()]
    require(len(versions) == 1, "the server's plugin inventory names no single SPI generation")
    return int(versions[0])


def write_records(directory, kit, variant, origin, spi):
    directory.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as none:
        run(["/bin/bash", "-c", '. "$1"; hk_write_build_record "$2" "$3" "$4" "$5" "$6"', "records",
             ROOT / "scripts/bundle/kit-common.sh", directory / "histmersion-server.build", variant, kit, none, origin])
    write_json(directory / "histmersion-server.plugin-set.json",
               {"digest": EMPTY_SET, "jars": [], "mode": variant, "spiVersion": spi})


def collect(inputs, kit, maven, cli_command, licences, origin, java_home, native=None):
    origin_allowed(origin, native is not None)
    clean_tree()
    commit, platform = head(), host_platform()
    kit_layout(kit)
    maven_layout(maven)
    if native is not None:
        native_images(native, commit, platform)
    out = fresh_target(inputs)
    out.mkdir()
    try:
        shutil.copytree(kit, out / "kit")
        shutil.copytree(maven, out / "maven")
        cli_jvm(cli_command, out / "cli-jvm")
        shutil.copyfile(licences, out / "licences.json")
        spi = spi_version(out / "kit", java_home)
        variants = ["jvm"]
        if native is not None:
            (out / "native").mkdir()
            for name in ("histmersion", "histmersion-server"):
                shutil.copy2(native / name, out / "native" / name)
                shutil.copyfile(native / (name + ".evidence.json"), out / "native" / (name + ".evidence.json"))
            write_records(out / "records/native", out / "kit", "native", origin, spi)
            variants.insert(0, "native")
        write_records(out / "records/jvm", out / "kit", "jvm", origin, spi)
        write_json(out / "release-inputs.json", {"schema": 2, "commit": commit, "platform": platform, "origin": origin,
                   "spiVersion": spi, "variants": variants, "files": input_inventory(out)})
    except BaseException:
        shutil.rmtree(out)
        raise
    print(out)


def input_record(inputs, variant):
    record = read_json(checked_file(inputs, "release-inputs.json"))
    require(record.get("schema") == 2 and record.get("platform") == host_platform(), "input source/target platform mismatch")
    require(record.get("commit") == head(), "the inputs were collected at a different commit")
    require(record.get("origin") in ORIGINS, "the inputs name no origin")
    require(variant in record.get("variants", []), f"the inputs hold no {variant} build")
    require(input_inventory(inputs) == record.get("files"), "input inventory/digest/mode mismatch")
    kit_layout(inputs / "kit")
    maven_layout(inputs / "maven")
    cli_jvm_layout(inputs / "cli-jvm")
    if variant == "native":
        native_images(inputs / "native", record["commit"], record["platform"])
    server_records(inputs, inputs / "kit", f"records/{variant}", variant, record["origin"], record.get("spiVersion"))
    return record


def notice_rows(stage):
    dependency_rows = read_json(checked_file(stage, "dependencies.json"))
    require(isinstance(dependency_rows, list) and dependency_rows, "missing shipped application dependencies")
    covered = set()
    rows = []
    for item in dependency_rows:
        require(all(isinstance(item.get(key), str) and item[key].strip() for key in ("name", "version", "license", "scope")),
                "dependency notice lacks name/version/licence/scope")
        require(item["scope"] in ("jvm", "native", "web"), "invalid dependency notice scope")
        require(item.get("files") and isinstance(item["files"], list), "dependency notice has no shipped inputs")
        for name in item["files"]:
            checked_file(stage, name)
            covered.add(name)
        rows.append((item["scope"], item["name"], item["version"], item["license"]))
    expected = {"kit/" + n for n in files(stage / "kit") if n.endswith(".jar")}
    if (stage / "cli-jvm").is_dir():
        expected |= {"cli-jvm/" + n for n in files(stage / "cli-jvm") if n.endswith(".jar")}
    require(expected <= covered, "licence inventory does not cover every shipped jar")
    require(any(row[0] == "web" for row in rows), "missing web notices")
    require((stage / "cli-jvm").is_dir() or any(row[0] == "native" for row in rows), "missing native notices")
    rows.extend(converter_notices(stage / "converter"))
    poms = maven_layout(stage / "maven")
    versions = {f"{pom.findtext('groupId')}:{pom.findtext('artifactId')}": pom.findtext("version") for pom in poms}
    versions.update({item["name"]: item["version"] for item in dependency_rows if item["scope"] == "jvm"})
    platform = next(pom for pom in poms if pom.findtext("artifactId") == "histmersion-plugin-platform_3")
    managed = platform.findall("./dependencyManagement/dependencies/dependency")
    require(managed, "platform POM has no managed dependencies")
    for dependency in managed:
        name = f"{dependency.findtext('groupId')}:{dependency.findtext('artifactId')}"
        require(versions.get(name) == dependency.findtext("version"), f"platform version differs from shipped dependency: {name}")
    for directory, kind in (("pg", "postgres"), ("converter", "converter")):
        for row in runtime_layout(stage / directory, kind, host_platform()):
            rows.append((kind, row["name"], row["version"], row["license"]))
    return sorted(set(rows))


def notices(stage):
    def cell(text):
        return " ".join(text.split()).replace("|", "\\|")
    lines = ["# Third-party notices", "", "Generated from the shipped dependency inventory and installed runtime metadata.",
             "PostgreSQL/PostGIS and the converter run as separate programs. See NOTICE for seed and visual assets.",
             "", "| part | package | version | licence |", "|---|---|---|---|"]
    lines.extend("| " + " | ".join(cell(c) for c in row) + " |" for row in notice_rows(stage))
    return "\n".join(lines) + "\n"


def archive(stage):
    record = validate(stage)
    output = fresh_target(stage.parent / (stage.name + ".tar.gz"))
    size = sum(p.stat().st_size for p in stage.rglob("*") if p.is_file())
    space(stage.parent, size)
    try:
        with output.open("xb") as raw:
            with gzip.GzipFile(filename="", mode="wb", fileobj=raw, mtime=0) as compressed:
                with tarfile.open(fileobj=compressed, mode="w") as tar:
                    for path in [stage, *sorted(stage.rglob("*"))]:
                        info = tar.gettarinfo(str(path), arcname=stage.name + ("/" + path.relative_to(stage).as_posix() if path != stage else ""))
                        info.uid = info.gid = info.mtime = 0
                        info.uname = info.gname = ""
                        if info.isfile():
                            with path.open("rb") as source:
                                tar.addfile(info, source)
                        else:
                            tar.addfile(info)
        output.with_name(output.name + ".sha256").write_text(f"{sha(output)}  {output.name}\n")
        space(output.parent)
    except BaseException:
        output.unlink(missing_ok=True)
        output.with_name(output.name + ".sha256").unlink(missing_ok=True)
        raise
    print(f"archive: {output.name}; commit: {record['commit']}; platform: {record['platform']}; variant: {record['variant']}")


def install_file(source, target, mode):
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(source, target)
    target.chmod(mode)


def stage_payload(stage, inputs, variant):
    scripts = ROOT / "scripts/bundle"
    if variant == "native":
        run(["/bin/bash", scripts / "stage-native.sh", stage.name, inputs / "native"])
    else:
        stage.mkdir()
        install_file(scripts / "cli-jvm.sh", stage / "bin/histmersion", 0o755)
        install_file(scripts / "server-jvm.sh", stage / "bin/histmersion-server", 0o755)
        for script in LAUNCHER_SCRIPTS:
            install_file(scripts / f"{script}.sh", stage / f"bin/histmersion-{script}", 0o755)
        install_file(scripts / "server-verified.sh", stage / "libexec/histmersion-server-verified", 0o755)
        install_file(scripts / "codesign-identity-macos.sh", stage / "libexec/codesign-identity-macos.sh", 0o755)
        for name in ("kit-common.sh", "graalvm-pins.txt"):
            install_file(scripts / name, stage / "libexec" / name, 0o644)
        for name in ("LICENSE", "NOTICE"):
            install_file(ROOT / name, stage / name, 0o644)
        for name in tracked_seeds():
            install_file(checked_file(ROOT, name), stage / name, 0o644)
        shutil.copytree(inputs / "cli-jvm", stage / "cli-jvm")
    for directory in ("kit", "maven"):
        shutil.copytree(inputs / directory, stage / directory, symlinks=True)
    for name in ("histmersion-server.build", "histmersion-server.plugin-set.json"):
        shutil.copyfile(inputs / "records" / variant / name, stage / "bin" / name)


def stage_only(name, inputs, variant):
    require(re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]*", name), "unsafe stage name")
    stage = fresh_target(ROOT / "target/bundle" / name)
    input_record(inputs, variant)
    try:
        stage_payload(stage, inputs, variant)
    except BaseException:
        if stage.exists():
            shutil.rmtree(stage)
        raise
    print(stage)


def assemble(name, inputs, pg, converter, variant):
    require(variant in VARIANTS, f"unknown variant: {variant}")
    require(re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]*", name), "unsafe stage name")
    stage = fresh_target(ROOT / "target/bundle" / name)
    require(not stage.with_suffix(stage.suffix + ".tar.gz").exists(), "archive already exists")
    record = input_record(inputs, variant)
    runtime_layout(pg, "postgres", record["platform"])
    runtime_layout(converter, "converter", record["platform"])
    size = sum(p.stat().st_size for root in (inputs, pg, converter) for p in root.rglob("*") if p.is_file())
    space(stage.parent, size * 2)
    try:
        stage_payload(stage, inputs, variant)
        for source, directory in ((pg, "pg"), (converter, "converter")):
            files(source)
            shutil.copytree(source, stage / directory, symlinks=True)
        cli_names = {}
        if variant == "jvm":
            cli_names = {n.split("-", 1)[1]: n for n in (stage / "cli-jvm/classpath").read_text().split()}
        write_json(stage / "dependencies.json",
                   dependencies.shipped(read_json(inputs / "licences.json"), stage / "kit", variant, cli_names))
        inputs_record = {key: value for key, value in read_json(inputs / "release-inputs.json").items() if key != "variants"}
        inputs_record["variants"] = [variant]
        write_json(stage / "release-inputs.json", inputs_record)
        (stage / "installers").mkdir()
        for installer in INSTALLERS:
            install_file(ROOT / "scripts/bundle" / installer, stage / "installers" / installer,
                         0o755 if installer.endswith(".sh") else 0o644)
        (stage / "THIRD-PARTY.md").write_text(notices(stage), encoding="utf-8")
        inventory = files(stage)
        write_json(stage / "release.json", {"schema": 2, "commit": record["commit"], "platform": record["platform"],
                   "origin": record["origin"], "variant": variant,
                   "seeds": {n: v for n, v in inventory.items() if n.startswith("db/")}, "files": inventory})
        validate(stage)
        archive(stage)
    except BaseException:
        if stage.exists():
            shutil.rmtree(stage)
        raise


def main():
    parser = argparse.ArgumentParser()
    commands = parser.add_subparsers(dest="action", required=True)
    gather = commands.add_parser("collect", help="gather one commit's built inputs for its releases")
    gather.add_argument("inputs", type=Path)
    for option in ("kit", "maven", "cli-command", "licences", "java-home"):
        gather.add_argument("--" + option, type=Path, required=True)
    gather.add_argument("--native", type=Path)
    gather.add_argument("--origin", choices=ORIGINS, required=True)
    stage = commands.add_parser("stage", help="the payload alone, without runtimes: for a smoke run")
    stage.add_argument("name")
    stage.add_argument("--inputs", type=Path, required=True)
    stage.add_argument("--variant", choices=VARIANTS, required=True)
    build = commands.add_parser("assemble")
    build.add_argument("name")
    build.add_argument("--variant", choices=VARIANTS, required=True)
    for name in ("inputs", "pg", "converter"):
        build.add_argument("--" + name, type=Path, required=True)
    check = commands.add_parser("validate")
    check.add_argument("stage", type=Path)
    args = parser.parse_args()
    if args.action == "collect":
        collect(args.inputs, args.kit.resolve(), args.maven.resolve(), args.cli_command.resolve(), args.licences.resolve(),
                args.origin, args.java_home.resolve(), args.native.resolve() if args.native else None)
    elif args.action == "stage":
        stage_only(args.name, args.inputs.resolve(), args.variant)
    elif args.action == "assemble":
        assemble(args.name, args.inputs.resolve(), args.pg.resolve(), args.converter.resolve(), args.variant)
    else:
        validate(args.stage)
        require(checked_file(args.stage, "THIRD-PARTY.md").read_text() == notices(args.stage), "stale third-party notices")
        print("complete release layout validated")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, subprocess.SubprocessError, KeyError, tarfile.TarError, json.JSONDecodeError) as error:
        sys.exit(f"assemble: {error}")
