import argparse
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import subprocess
from urllib.parse import urlparse
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[2]
PIN = "4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21"
SUITES = (
    "com.histmersion.server.DataOracleSuite",
    "com.histmersion.server.DataTreeOracleSuite",
    "com.histmersion.server.LibraryOracleSuite",
    "com.histmersion.server.ResearchOracleSuite",
    "com.histmersion.server.CatalogueOracleSuite",
    "com.histmersion.server.MediaOracleSuite",
    "com.histmersion.domain.MergePlanOracleSuite",
)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def scratch_output(directory):
    resolved = directory.resolve()
    if resolved.is_relative_to(ROOT) and not resolved.is_relative_to(ROOT / "target"):
        raise ValueError("full M8 captures belong under target, never in the repository inputs")


def target(url):
    parsed = urlparse(url.removeprefix("jdbc:"))
    if (parsed.scheme != "postgresql" or parsed.hostname != "127.0.0.1" or parsed.port != 55473
            or not parsed.path.endswith("_test") or "/" in parsed.path[1:] or parsed.query
            or parsed.fragment or parsed.password or parsed.username):
        raise ValueError("M8 capture requires postgresql://127.0.0.1:55473/*_test without options or credentials")
    return url.removeprefix("jdbc:")


def preflight(url, pg):
    target(url)
    if os.environ.get("HISTMERSION_UPDATE_ORACLE", "0") not in ("", "0"):
        raise ValueError("M8 capture requires original oracle comparisons with updates disabled")
    for name in ("pg_dump", "pg_restore", "psql"):
        executable = pg / name
        if not executable.is_file() or not os.access(executable, os.X_OK):
            raise ValueError(f"missing PostgreSQL capture prerequisite: {name}; set HISTMERSION_PG_BIN")
    return {name: subprocess.check_output([str(pg / name), "--version"], text=True).strip()
            for name in ("pg_dump", "pg_restore", "psql")}


def artifact(directory, data, extension):
    scratch_output(directory)
    name = f"{digest(data)}.{extension}"
    destination = directory / name
    if destination.exists() and destination.read_bytes() != data:
        raise ValueError("a content-addressed M8 artifact changed")
    destination.write_bytes(data)
    return dict(file=name, sha256=digest(data), bytes=len(data))


def clean_sql(data):
    spec = importlib.util.spec_from_file_location("research_capture", ROOT / "scripts/dev/research-oracle-capture.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module.clean_sql(data)


def files(directory, root):
    entries = []
    for path in sorted(root.rglob("*")):
        name = path.relative_to(root).as_posix()
        if path.is_symlink():
            raise ValueError(f"capture encountered a symlink: {name}")
        if path.is_file():
            raw = path.read_bytes()
            content = bind_root(raw, root)
            entries.append(dict(path=name, artifact=artifact(directory, content, "bin"),
                                raw_sha256=digest(raw), root_bound=content != raw))
        elif path.is_dir():
            entries.append(dict(path=name, directory=True))
        else:
            raise ValueError(f"capture encountered a special file: {name}")
    return entries


def bind_root(data, root):
    bound = data.replace(str(root).encode(), b"M8_FIXTURE_ROOT")
    if b"/Users/" in bound or b"/home/" in bound:
        raise ValueError("capture contains a machine path; isolate the fixture settings before capturing")
    if bound != data:
        data.decode("utf-8")
    return bound


def response(metadata, directory):
    record = json.loads(metadata.read_text())
    verify_artifact(directory, record["request"])
    record["body"] = artifact(directory, Path(record["body"]).read_bytes(), "bin")
    with (directory / "responses.jsonl").open("a") as output:
        output.write(json.dumps(record, sort_keys=True) + "\n")


def projection(metadata, directory):
    record = json.loads(metadata.read_text())
    record["body"] = artifact(directory, Path(record["body"]).read_bytes(), "bin")
    with (directory / "projections.jsonl").open("a") as output:
        output.write(json.dumps(record, sort_keys=True) + "\n")


def checkpoint(metadata, directory, pg):
    scratch_output(directory)
    request = json.loads(metadata.read_text())
    url = request["url"]
    preflight(url, pg)
    directory.mkdir(parents=True, exist_ok=True)
    root = Path(request["root"])
    if not root.is_dir():
        raise ValueError("capture root is missing")
    command = [str(pg / "pg_dump"), "--column-inserts", "--no-owner", "--no-privileges", "--dbname", target(url)]
    raw_dump = clean_sql(subprocess.check_output(command))
    dumped = bind_root(raw_dump, root)
    schemas = dict(snapshot=artifact(directory, dumped, "sql"))
    record = dict(suite=request["suite"], database=urlparse(target(url)).path[1:],
                  method=request["method"], path=request["path"], step=request["step"],
                  headers=request["headers"], body=artifact(directory, Path(request["body"]).read_bytes(), "bin"),
                  checkpoint=schemas, files=files(directory, root), raw_sql_sha256=digest(raw_dump),
                  root_binding="M8_FIXTURE_ROOT", sql_root_bound=dumped != raw_dump)
    captured = artifact(directory, (json.dumps(record, sort_keys=True) + "\n").encode(), "json")
    with (directory / "captures.jsonl").open("a") as output:
        output.write(json.dumps(captured, sort_keys=True) + "\n")
    return captured


def verify_artifact(directory, record):
    name = record["file"]
    if Path(name).name != name or name.split(".")[0] != record["sha256"]:
        raise ValueError("invalid M8 artifact path or name")
    content = (directory / name).read_bytes()
    if digest(content) != record["sha256"] or len(content) != record["bytes"]:
        raise ValueError(f"M8 artifact hash or size mismatch: {name}")
    return content


def reports(tree):
    result = {}
    for suite in SUITES:
        found = list(tree.glob(f"**/test-reports/TEST-{suite}.xml"))
        if len(found) != 1:
            raise ValueError(f"expected exactly one original comparison report: {suite}")
        data = found[0].read_bytes()
        report = ET.fromstring(data)
        if int(report.attrib.get("tests", "0")) < 1 or any(
            int(report.attrib.get(key, "0")) for key in ("failures", "errors", "skipped")
        ):
            raise ValueError(f"original comparisons did not all pass: {suite}")
        result[suite] = dict(tests=int(report.attrib["tests"]), sha256=digest(data))
    return result


def finalize(directory, tree, patch):
    scratch_output(directory)
    preflight(os.environ["HISTMERSION_TEST_DB_URL"], Path(os.environ["HISTMERSION_PG_BIN"]))
    revision = subprocess.check_output(["git", "-C", str(tree), "rev-parse", "HEAD"], text=True).strip()
    if revision != PIN:
        raise ValueError("M8 capture must run pinned master 4bbd94b98")
    comparisons = reports(tree)
    captures = [json.loads(line) for line in (directory / "captures.jsonl").read_text().splitlines()]
    if not captures:
        raise ValueError("no generated M8 checkpoints")
    for reference in captures:
        captured = json.loads(verify_artifact(directory, reference))
        for value in (captured["body"], *captured["checkpoint"].values()):
            verify_artifact(directory, value)
        for entry in captured["files"]:
            if "artifact" in entry:
                verify_artifact(directory, entry["artifact"])
    responses = [json.loads(line) for line in (directory / "responses.jsonl").read_text().splitlines()]
    projections = [json.loads(line) for line in (directory / "projections.jsonl").read_text().splitlines()]
    for entry in responses:
        verify_artifact(directory, entry["request"])
        verify_artifact(directory, entry["body"])
    for entry in projections:
        verify_artifact(directory, entry["body"])
    requested = [reference["sha256"] for reference in captures
                 if json.loads(verify_artifact(directory, reference))["method"] != "FINAL"]
    if sorted(requested) != sorted(entry["request"]["sha256"] for entry in responses):
        raise ValueError("not every pre-request checkpoint has exactly one completed response")
    manifest_path = ROOT / "modules/server/util/src/test/resources/oracle/m8/answers.json"
    manifest = json.loads(manifest_path.read_text())
    for answer in manifest["answers"]:
        content = subprocess.check_output(["git", "-C", str(tree), "show", f"{PIN}:{answer['source']}"])
        if (tree / answer["source"]).read_bytes() != content or digest(content) != answer["sha256"]:
            raise ValueError(f"original answer changed: {answer['answer']}")
    provenance = dict(master=PIN, port=55473, comparisons=comparisons, captures=len(captures),
                      manifest=digest(manifest_path.read_bytes()), patch=digest(patch.read_bytes()),
                      capture_tool=digest(Path(__file__).read_bytes()),
                      sql_tool=digest((ROOT / "scripts/dev/research-oracle-capture.py").read_bytes()),
                      artifacts={path.name: digest(path.read_bytes()) for path in sorted(directory.iterdir())
                                 if path.is_file() and path.name != "provenance.json"})
    (directory / "provenance.json").write_text(json.dumps(provenance, indent=2, sort_keys=True) + "\n")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=("preflight", "checkpoint", "response", "projection", "finalize"))
    parser.add_argument("--url", default=os.environ.get("HISTMERSION_TEST_DB_URL", ""))
    parser.add_argument("--pg", type=Path, default=Path(os.environ.get("HISTMERSION_PG_BIN", ROOT / "runtime/postgres/.pixi/envs/default/bin")))
    parser.add_argument("--output", type=Path)
    parser.add_argument("--metadata", type=Path)
    parser.add_argument("--tree", type=Path)
    parser.add_argument("--patch", type=Path)
    options = parser.parse_args()
    if options.action == "preflight":
        print(json.dumps(preflight(options.url, options.pg), sort_keys=True))
    elif options.action == "checkpoint":
        if options.output is None or options.metadata is None:
            parser.error("checkpoint requires --output and --metadata")
        print(json.dumps(checkpoint(options.metadata, options.output, options.pg), sort_keys=True))
    elif options.action in ("response", "projection"):
        if options.output is None or options.metadata is None:
            parser.error("response/projection requires --output and --metadata")
        (response if options.action == "response" else projection)(options.metadata, options.output)
    else:
        if options.output is None or options.tree is None or options.patch is None:
            parser.error("finalize requires --output, --tree and --patch")
        finalize(options.output, options.tree, options.patch)


if __name__ == "__main__":
    main()
