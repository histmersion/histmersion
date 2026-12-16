import argparse
import difflib
from decimal import Decimal
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import re
import subprocess
from urllib.parse import urlparse
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[2]
PIN = "411ba5c21f77bb722d9e4423279904fb4d9ef256"


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def index(entries):
    return [dict(path=path, sha256=value) for path, value in sorted(entries.items())]


def compare(expected, actual):
    return dict(passing=expected == actual,
                actual_sha256=sha256(actual.encode()),
                expected_sha256=sha256(expected.encode()) if expected is not None else None)


def target(url):
    parsed = urlparse(url.removeprefix("jdbc:"))
    if (parsed.scheme != "postgresql" or parsed.hostname != "127.0.0.1" or parsed.port != 55473
            or not re.fullmatch(r"/[a-z0-9_]+_test", parsed.path) or parsed.query or parsed.fragment
            or parsed.username or parsed.password):
        raise ValueError("M9 capture requires postgresql://127.0.0.1:55473/*_test without options or credentials")
    return parsed.path[1:]


def scratch(path):
    resolved = path.resolve()
    if not resolved.is_relative_to(ROOT / "target"):
        raise ValueError("M9 scratch belongs under target")
    return resolved


def tool(name):
    spec = importlib.util.spec_from_file_location(name, ROOT / "tools/refactor" / f"{name}.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def preflight(url, pg, jdk):
    name = target(url)
    for key in ("HISTMERSION_UPDATE_ORACLE", "HISTMERSION_UPDATE_CONTRACT", "HISTMERSION_UPDATE_TRAFFIC"):
        if os.environ.get(key, "0") not in ("", "0"):
            raise ValueError(f"{key}: original comparisons must stay enabled")
    release = (jdk / "release").read_text()
    if 'JAVA_VERSION="25.0.5.1"' not in release:
        raise ValueError("M9 capture requires the pinned GraalVM JDK 25.0.5.1")
    for binary in ("psql", "createdb", "dropdb"):
        if not (pg / binary).is_file():
            raise ValueError(f"missing PostgreSQL tool: {binary}")
    return name


def run(tree, output, url, pg, jdk, only):
    tree, output = scratch(tree), scratch(output)
    name = preflight(url, pg, jdk)
    if output.exists():
        raise ValueError("capture output must be fresh")
    tool("InstrumentM9Capture").run(tree, True)
    exists = subprocess.check_output([str(pg / "psql"), "-h", "127.0.0.1", "-p", "55473", "-U", "histmersion",
                                      "-d", "postgres", "-Atc", f"SELECT datname FROM pg_database WHERE datname = '{name}'"], text=True)
    if exists.strip():
        raise ValueError("capture requires a fresh dedicated test database")
    subprocess.run([str(pg / "createdb"), "-h", "127.0.0.1", "-p", "55473", "-U", "histmersion", name], check=True)
    output.mkdir(parents=True)
    (output / "tmp").mkdir()
    env = os.environ | dict(JAVA_HOME=str(jdk), PATH=str(jdk / "bin") + os.pathsep + os.environ["PATH"],
                            HISTMERSION_TEST_DB_URL=url, HISTMERSION_TEST_DB_REQUIRED="1",
                            HISTMERSION_TEST_FORKS="1", HISTMERSION_TEST_GROUPS_SERVER="1",
                            HISTMERSION_ORACLE_RUNS="1", HISTMERSION_UPDATE_ORACLE="0",
                            HISTMERSION_UPDATE_CONTRACT="0", HISTMERSION_UPDATE_TRAFFIC="0", HISTMERSION_M9_CAPTURE_DIR=str(output),
                            HISTMERSION_DB_USER="histmersion", HISTMERSION_DB_PASS="histmersion",
                            HISTMERSION_TEST_DB_USER="histmersion", HISTMERSION_TEST_DB_PASS="histmersion",
                            TMPDIR=str(output / "tmp"))
    _, _, ledger = tool("CopyM9Oracles").generated()
    names = {row["suite"] for row in ledger}
    names |= {"AgentGeneratorSuite", "PromptTrimSuite", "CliClientsSuite", "CodexHomeSuite", "AiTrafficSuite", "AiProvidersSuite"}
    names |= {"ClaudeCodeSuite", "CliProcessSuite", "RunTokensClockSuite"}
    sources = subprocess.check_output(["git", "-C", str(tree), "ls-tree", "-r", "--name-only", PIN,
                                       "modules/server/src/test/scala"], text=True).splitlines()
    suites = []
    fingerprints = {}
    for source in sources:
        data = subprocess.check_output(["git", "-C", str(tree), "show", f"{PIN}:{source}"])
        if Path(source).stem in names:
            suites.append("com.histmersion." + source.split("com/histmersion/")[1].removesuffix(".scala").replace("/", "."))
        if "/agents/" in source or "automation/" in source or Path(source).stem in names:
            fingerprints[source] = sha256(data)
    missing = names - {name.split(".")[-1] for name in suites}
    if missing:
        raise ValueError(f"missing original suites: {sorted(missing)}")
    suites.append("com.histmersion.server.agents.M9CaptureGuardSuite")
    if only:
        if only not in suites + ["com.histmersion.server.agents.M9OperationsSuite"]:
            raise ValueError("capture selection must name one of its declared suites")
        suites = [only]
    command = "server/compile; server/testOnly " + " ".join(sorted(suites))
    fixtures = {name: sha256((tree / name).read_bytes()) for name in tool("InstrumentM9Capture").EDITS}
    fixtures.update({str(path.relative_to(tree)): sha256(path.read_bytes())
                     for path in (tree / "modules/server/src/test/scala/com/histmersion/server/agents").glob("M9*.scala")})
    (output / "inputs.json").write_text(json.dumps(dict(master=PIN, command=command, source_hashes=index(fingerprints), fixture_hashes=index(fixtures),
                                                       url_guard="127.0.0.1:55473/*_test", update=False), sort_keys=True) + "\n")
    with (output / "master.log").open("w") as log:
        result = subprocess.run(["sbt", "--server", "-batch", "-J-Xmx8g", command], cwd=tree, env=env, stdout=log,
                                stderr=subprocess.STDOUT, timeout=3600)
    (output / "exit.json").write_text(json.dumps(dict(exit=result.returncode)) + "\n")
    print(f"M9 master assertions exited {result.returncode}; transcript comparisons run at finalize")
    return result.returncode


def events(output, kinds=None):
    for path in sorted(output.glob("event-*.json")):
        row = json.loads(path.read_text())
        if kinds is not None and row["kind"] not in kinds:
            continue
        body = (output / (row["body"]["sha256"] + ".json")).read_bytes()
        if sha256(body) != row["body"]["sha256"] or len(body) != row["body"]["bytes"]:
            raise ValueError("capture event artifact failed its digest")
        yield row | dict(value=json.loads(body, parse_float=Decimal))


def finalize(tree, output, pg):
    tree, output = scratch(tree), scratch(output)
    frozen = tool("CopyM9Oracles")
    _, answers, ledger = frozen.generated()
    inputs = json.loads((output / "inputs.json").read_text())
    selected = set(inputs["command"].split("server/testOnly ", 1)[1].split())
    selected_names = {name.split(".")[-1] for name in selected}
    expected_runs = [row for row in ledger if row["answer"].startswith("automation/runs/") and row["suite"] in selected_names]
    discrepancies, captured, states, supporting = [], [], [], []
    toolchains = {}
    for database in sorted({event["value"] for event in events(output, {"database"})}):
        target(f"jdbc:postgresql://127.0.0.1:55473/{database}")
        query = """SELECT json_build_object('server', current_setting('server_version'),
          'extensions', (SELECT jsonb_object_agg(extname, extversion) FROM pg_extension),
          'spatial_ref_sys', (SELECT e.extname FROM pg_depend d JOIN pg_extension e ON e.oid = d.refobjid
            WHERE d.classid = 'pg_class'::regclass AND d.objid = to_regclass('public.spatial_ref_sys')
              AND d.deptype = 'e'))::text"""
        result = subprocess.check_output([str(pg / "psql"), "-h", "127.0.0.1", "-p", "55473", "-U", "histmersion",
                                          "-d", database, "-Atc", query], text=True)
        toolchains[database] = json.loads(result)
    (output / "database-toolchains.json").write_bytes(frozen.encoded(toolchains))
    for event in events(output):
        kind = event["kind"]
        if kind in {"before", "after"}:
            tables = event["value"]
            states.append(dict(suite=event["suite"], test=event["test"], phase=kind,
                               tables={table: dict(rows=len(rows), sha256=sha256(frozen.encoded(rows)),
                                                   row_digests=[sha256(frozen.encoded(row)) for row in rows])
                                       for table, rows in tables.items()}))
        elif kind == "transcript":
            answer = f"automation/runs/{event['suite']}.txt"
            reference = next(row for row in answers if row["answer"] == answer)
            original = (ROOT / frozen.RESOURCES / "oracle" / reference["resource"]).read_bytes()
            actual = event["value"].strip()
            block = next((block for name, _, block in frozen.transcript_blocks(original) if name == event["test"]), None)
            if block is None:
                captured.append(dict(answer=answer, test=event["test"], passing=False, artifact=event["body"]["sha256"],
                                     reference="absent"))
                discrepancies.append(dict(answer=answer, test=event["test"], diff="No frozen transcript section exists for this current-master test.",
                                           actual_sha256=sha256(actual.encode()), expected_sha256=None))
                continue
            expected = block.decode().split("\n", 1)[1].strip()
            same = compare(expected, actual)["passing"]
            captured.append(dict(answer=answer, test=event["test"], passing=same, artifact=event["body"]["sha256"]))
            if not same:
                diff = "\n".join(difflib.unified_diff(expected.splitlines(), actual.splitlines(),
                                                     fromfile="frozen", tofile="fresh-master", lineterm=""))
                discrepancies.append(dict(answer=answer, test=event["test"], diff=diff,
                                           actual_sha256=sha256(actual.encode()), expected_sha256=sha256(expected.encode())))
        elif kind == "answer":
            prefix = {"AutomationOracleSuite": "automation/", "RegistrySnapshotSuite": "registries/",
                      "ContractSnapshotSuite": "contract/"}[event["suite"]]
            answer = prefix + event["test"]
            reference = next((row for row in answers if row["answer"] == answer), None)
            actual = event["value"]
            if event["suite"] == "ContractSnapshotSuite" and not actual.endswith("\n"):
                actual += "\n"
            check = dict(answer=answer, artifact=event["body"]["sha256"], actual_sha256=sha256(actual.encode()))
            if reference:
                expected = (ROOT / frozen.RESOURCES / "oracle" / reference["resource"]).read_text()
                check["passing"] = actual == expected
                if not check["passing"]:
                    discrepancies.append(dict(answer=answer, test="<document>",
                                               diff="\n".join(difflib.unified_diff(expected.splitlines(), actual.splitlines(),
                                                                                 fromfile="frozen", tofile="fresh-master", lineterm="")),
                                               actual_sha256=sha256(actual.encode()), expected_sha256=reference["sha256"]))
            supporting.append(check)
    reports = []
    for path in sorted(tree.glob("**/test-reports/TEST-*.xml")):
        report = ET.parse(path).getroot()
        if report.get("name") not in selected:
            continue
        reports.append(dict(suite=report.get("name"), tests=report.get("tests"), failures=report.get("failures"),
                            errors=report.get("errors"), skipped=report.get("skipped"), sha256=sha256(path.read_bytes())))
    result = dict(master=PIN, frozen_answers=len(answers), expected_run_blocks=len(expected_runs), captured=captured,
                  discrepancies=discrepancies, reports=reports, supporting=supporting,
                  missing=[dict(answer=row["answer"], test=row["test"]) for row in expected_runs
                           if (row["answer"], row["test"]) not in {(row["answer"], row["test"]) for row in captured}],
                  complete=False)
    result["limitations"] = [
        "Original comparisons and captured artifacts do not execute next's production services.",
        "Clock and identity inputs are not yet independently taped at every master boundary.",
        "HTTP records do not yet cover every provider SPI/factory/generation boundary.",
        "Fake runtime files capture scripted streams; a complete ordered process-boundary tape is still required.",
        "Corpus/blob/home file boundaries still need complete ordered raw-byte capture.",
    ]
    result["instrumentation"] = index({str(path.relative_to(ROOT)): sha256(path.read_bytes())
                                 for path in [ROOT / "tools/refactor/InstrumentM9Capture.py",
                                              ROOT / "scripts/dev/m9-oracle-capture.py",
                                              *sorted((ROOT / "scripts/dev/m9").glob("*.scala"))]})
    result["fixture_diff_sha256"] = sha256(subprocess.check_output(["git", "-C", str(tree), "diff", "--binary"]))
    roots = ["agents", "skills", "plugin", "db", "modules/config/src/main", "modules/core/src/main",
             "modules/server/src/main/scala/com/histmersion/domain/automation",
             "modules/server/src/main/scala/com/histmersion/server/agents", "docs/research-writing.md",
             ".sdkmanrc", "project/build.properties", "build.sbt", "scripts/bundle/graalvm-pins.txt"]
    canonical = subprocess.check_output(["git", "-C", str(tree), "ls-tree", "-r", "--name-only", PIN, *roots], text=True)
    result["canonical_inputs"] = index({name: sha256((tree / name).read_bytes()) for name in canonical.splitlines()})
    (output / "report.json").write_bytes(frozen.encoded(result))
    (output / "state-digests.json").write_bytes(frozen.encoded(states))
    print(f"M9 report: {len(captured)}/{len(expected_runs)} run blocks, {len(discrepancies)} discrepancies")
    return bool(discrepancies or result["missing"] or any(
        int(report[field] or 0) for report in reports for field in ("failures", "errors", "skipped")))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=("run", "finalize"))
    parser.add_argument("--tree", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--url", default="jdbc:postgresql://127.0.0.1:55473/histmersion_m9_capture_test")
    parser.add_argument("--pg", type=Path)
    parser.add_argument("--jdk", type=Path)
    parser.add_argument("--only")
    args = parser.parse_args()
    if args.action == "run":
        raise SystemExit(run(args.tree, args.output, args.url, args.pg, args.jdk, args.only))
    raise SystemExit(finalize(args.tree, args.output, args.pg))
