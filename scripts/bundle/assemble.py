import argparse
import gzip
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tarfile

from bundle_common import ROOT, checked_file, files, fresh_target, host_platform, read_json, relative, require, run, space, write_json
from release_layout import INSTALLERS, kit_layout, maven_layout, native_platform, native_records, runtime_layout, validate
from runtimes import converter_notices


def input_inventory(inputs):
    return {name: info for name, info in files(inputs).items() if name != "release-inputs.json"}


def record_inputs(inputs, source_run, artifacts):
    require(os.environ.get("GITHUB_ACTIONS") == "true", "artifact handoff is recorded only in CI")
    commit = run(["git", "rev-parse", "HEAD"], cwd=ROOT, capture_output=True, text=True).stdout.strip()
    source = read_json(source_run)
    require(source.get("head_sha") == commit and source.get("conclusion") == "success", "source CI run is not green on this head")
    platform = host_platform()
    expected = {f"m11-native-{platform}", f"m11-release-support-{platform}"}
    selected = [item for item in read_json(artifacts)["artifacts"] if item["name"] in expected]
    require(len(selected) == 2 and {item["name"] for item in selected} == expected, "missing or duplicate CI artifacts")
    for item in selected:
        require(not item.get("expired") and re.fullmatch(r"sha256:[0-9a-f]{64}", item.get("digest", "")),
                "CI artifact is expired or has no digest")
        require(item.get("workflow_run", {}).get("head_sha") == commit
                and item["workflow_run"].get("id") == source.get("id"), "artifact belongs to a different source run")
    write_json(inputs / "release-inputs.json", {"schema": 1, "commit": commit, "platform": platform,
               "runUrl": source["html_url"], "artifacts": [
                   {key: item[key] for key in ("id", "name", "digest")} for item in sorted(selected, key=lambda x: x["name"])],
               "files": input_inventory(inputs)})


def unpack_inputs(downloads, destination):
    out = fresh_target(destination)
    out.mkdir()
    try:
        for name, roots in (("native.tar", {"native"}), ("release-support.tar", {"kit", "maven", "records", "dependencies.json"})):
            with tarfile.open(checked_file(downloads, name), "r:") as archive:
                names = set()
                for member in archive.getmembers():
                    path = relative(member.name.rstrip("/"))
                    require(path.parts[0] in roots and member.name not in names, "unexpected or duplicate CI archive member")
                    require(member.isfile() or member.isdir() or member.issym(), "special CI archive member")
                    names.add(member.name)
                archive.extractall(out, filter="data")
        files(out)
    except BaseException:
        shutil.rmtree(out)
        raise


def input_record(inputs):
    record = read_json(checked_file(inputs, "release-inputs.json"))
    require(record.get("schema") == 1 and record.get("platform") == host_platform(), "CI input source/target platform mismatch")
    commit = run(["git", "rev-parse", "HEAD"], cwd=ROOT, capture_output=True, text=True).stdout.strip()
    require(record.get("commit") == commit, "CI inputs were built from a different commit")
    require(re.fullmatch(r"https://github\.com/[^/]+/[^/]+/actions/runs/[0-9]+", record.get("runUrl", "")), "missing CI run identity")
    require(len(record.get("artifacts", [])) == 2, "missing CI artifact identity")
    expected = {f"m11-native-{record['platform']}", f"m11-release-support-{record['platform']}"}
    require(all(isinstance(item, dict) and isinstance(item.get("id"), int) and item["id"] > 0
                and re.fullmatch(r"sha256:[0-9a-f]{64}", item.get("digest", "")) for item in record["artifacts"]),
            "invalid CI artifact identity")
    require({item.get("name") for item in record["artifacts"]} == expected, "wrong CI artifact names")
    require(input_inventory(inputs) == record.get("files"), "CI input inventory/digest/mode mismatch")
    require(set(p.name for p in inputs.iterdir()) == {"native", "kit", "maven", "records", "dependencies.json", "release-inputs.json"},
            "incomplete CI inputs: need S2 native/, S3 kit/records/, S4 maven/, dependencies.json")
    for name in ("histmersion", "histmersion-server"):
        require(native_platform(checked_file(inputs, "native/" + name, True)) == record["platform"], "native input platform mismatch")
    kit_layout(inputs / "kit")
    maven_layout(inputs / "maven")
    for name in ("histmersion-server.build", "histmersion-server.plugin-set.json"):
        checked_file(inputs, "records/" + name)
    native_records(inputs, inputs / "kit", "records")
    return record


def notice_rows(stage):
    dependencies = read_json(checked_file(stage, "dependencies.json"))
    require(isinstance(dependencies, list) and dependencies, "missing shipped application dependencies")
    covered = set()
    rows = []
    for item in dependencies:
        require(all(isinstance(item.get(key), str) and item[key].strip() for key in ("name", "version", "license", "scope")),
                "dependency notice lacks name/version/licence/scope")
        require(item["scope"] in ("jvm", "native", "web"), "invalid dependency notice scope")
        require(item.get("files") and isinstance(item["files"], list), "dependency notice has no shipped inputs")
        for name in item["files"]:
            checked_file(stage, name)
            covered.add(name)
        rows.append((item["scope"], item["name"], item["version"], item["license"]))
    expected = {n for n in files(stage / "kit") if n.endswith(".jar")}
    require({"kit/" + n for n in expected} <= covered, "licence inventory does not cover every shipped kit jar")
    require(any(row[0] == "native" for row in rows) and any(row[0] == "web" for row in rows), "missing native/web notices")
    rows.extend(converter_notices(stage / "converter"))
    poms = maven_layout(stage / "maven")
    versions = {f"{pom.findtext('groupId')}:{pom.findtext('artifactId')}": pom.findtext("version") for pom in poms}
    versions.update({item["name"]: item["version"] for item in dependencies if item["scope"] == "jvm"})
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
        space(output.parent)
    except BaseException:
        output.unlink(missing_ok=True)
        raise
    print(f"archive: {output.name}; commit: {record['commit']}; platform: {record['platform']}")


def assemble(name, inputs, pg, converter):
    require(os.environ.get("GITHUB_ACTIONS") == "true", "complete release assembly runs only in CI")
    require(re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]*", name), "unsafe stage name")
    stage = fresh_target(ROOT / "target/bundle" / name)
    require(not stage.with_suffix(stage.suffix + ".tar.gz").exists(), "archive already exists")
    record = input_record(inputs)
    runtime_layout(pg, "postgres", record["platform"])
    runtime_layout(converter, "converter", record["platform"])
    size = sum(p.stat().st_size for root in (inputs, pg, converter) for p in root.rglob("*") if p.is_file())
    space(stage.parent, size * 2)
    try:
        run(["/bin/bash", ROOT / "scripts/bundle/stage-native.sh", name, inputs / "native"])
        for directory in ("kit", "maven"):
            shutil.copytree(inputs / directory, stage / directory, symlinks=True)
        for name in ("histmersion-server.build", "histmersion-server.plugin-set.json"):
            shutil.copyfile(inputs / "records" / name, stage / "bin" / name)
        for source, directory in ((pg, "pg"), (converter, "converter")):
            files(source)
            shutil.copytree(source, stage / directory, symlinks=True)
        for name in ("dependencies.json", "release-inputs.json"):
            shutil.copyfile(inputs / name, stage / name)
        (stage / "installers").mkdir()
        for name in INSTALLERS:
            shutil.copyfile(ROOT / "scripts/bundle" / name, stage / "installers" / name)
            (stage / "installers" / name).chmod(0o755 if name.endswith(".sh") else 0o644)
        (stage / "THIRD-PARTY.md").write_text(notices(stage), encoding="utf-8")
        inventory = files(stage)
        release = {"schema": 1, "commit": record["commit"], "platform": record["platform"],
                   "seeds": {n: v for n, v in inventory.items() if n.startswith("db/")}, "files": inventory}
        write_json(stage / "release.json", release)
        validate(stage)
        archive(stage)
    except BaseException:
        if stage.exists():
            shutil.rmtree(stage)
        raise


def main():
    parser = argparse.ArgumentParser()
    commands = parser.add_subparsers(dest="action", required=True)
    build = commands.add_parser("assemble")
    build.add_argument("name")
    for name in ("inputs", "pg", "converter"):
        build.add_argument("--" + name, type=Path, required=True)
    check = commands.add_parser("validate")
    check.add_argument("stage", type=Path)
    stamp = commands.add_parser("record-inputs")
    stamp.add_argument("inputs", type=Path)
    stamp.add_argument("--source-run", type=Path, required=True)
    stamp.add_argument("--artifacts", type=Path, required=True)
    unpack = commands.add_parser("unpack-inputs")
    unpack.add_argument("downloads", type=Path)
    unpack.add_argument("destination", type=Path)
    args = parser.parse_args()
    if args.action == "assemble":
        assemble(args.name, args.inputs.resolve(), args.pg.resolve(), args.converter.resolve())
    elif args.action == "record-inputs":
        record_inputs(args.inputs, args.source_run, args.artifacts)
    elif args.action == "unpack-inputs":
        unpack_inputs(args.downloads, args.destination)
    else:
        validate(args.stage)
        require(checked_file(args.stage, "THIRD-PARTY.md").read_text() == notices(args.stage), "stale third-party notices")
        print("complete release layout validated")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, subprocess.SubprocessError, KeyError, tarfile.TarError) as error:
        sys.exit(f"assemble: {error}")
