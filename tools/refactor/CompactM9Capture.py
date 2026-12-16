import argparse
import base64
import difflib
import gzip
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import re


ROOT = Path(__file__).resolve().parents[2]
DESTINATION = ROOT / "modules/server/src/test/resources/oracle/m9/capture"
LIMIT = 4_000_000
JSON_SPEC = importlib.util.spec_from_file_location("m9_json", Path(__file__).with_name("CopyM9Oracles.py"))
JSON = importlib.util.module_from_spec(JSON_SPEC)
JSON_SPEC.loader.exec_module(JSON)
GEAR = [int.from_bytes(hashlib.sha256(bytes([value])).digest()[:8], "big") for value in range(256)]


def encoded(value):
    return JSON.encoded(value)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def text_chunks(value):
    chunks, start, rolling = [], 0, 0
    for index, character in enumerate(value, 1):
        rolling = ((rolling << 1) + GEAR[ord(character) & 255]) & ((1 << 64) - 1)
        size = index - start
        if size >= 4096 or (size >= 256 and rolling & 1023 == 0):
            chunks.append(value[start:index])
            start, rolling = index, 0
    if start < len(value):
        chunks.append(value[start:])
    return chunks


def list_chunks(values):
    chunks, start = [], 0
    for index, value in enumerate(values, 1):
        size = index - start
        if size >= 64 or (size >= 16 and int(digest(encoded(value))[:2], 16) & 31 == 0):
            chunks.append(values[start:index])
            start = index
    if start < len(values):
        chunks.append(values[start:])
    return chunks


def archive(contents):
    payload = encoded(dict(entries=[dict(path=name, value=data.decode())
                                    for name, data in sorted(contents.items(), key=lambda entry: (entry[1], entry[0]))]))
    compressed = gzip.compress(payload, mtime=0)
    wrapper = dict(format="causal-automation-archive-v1", archive="archive.json",
                   sha256=digest(contents["scenario.json"]), inputs=len(contents))
    return {"scenario.json": encoded(wrapper),
            "archive.json": encoded(dict(gzip=base64.b64encode(compressed).decode()))}


def unpack(contents):
    wrapper = json.loads(contents["scenario.json"])
    if wrapper.get("format") != "causal-automation-archive-v1":
        return contents
    if wrapper["archive"] != "archive.json":
        raise ValueError("unsafe M9 archive reference")
    compressed = base64.b64decode(json.loads(contents["archive.json"])["gzip"], validate=True)
    with gzip.GzipFile(fileobj=io.BytesIO(compressed)) as stream:
        payload = stream.read(64_000_001)
    if len(payload) > 64_000_000:
        raise ValueError("M9 archive expands beyond its bounded input size")
    entries = json.loads(payload, parse_float=JSON.Decimal)["entries"]
    logical = {entry["path"]: entry["value"].encode() for entry in entries}
    if len(logical) != len(entries) or len(logical) != wrapper["inputs"] or digest(logical["scenario.json"]) != wrapper["sha256"]:
        raise ValueError("M9 archive inventory or scenario hash differs")
    for name, data in logical.items():
        if name != "scenario.json" and (not re.fullmatch(r"[0-9a-f]{64}\.json", name) or digest(data) != name[:-5]):
            raise ValueError("M9 archived input hash differs")
    return logical


def capture_tool():
    spec = importlib.util.spec_from_file_location("m9_capture", ROOT / "scripts/dev/m9-oracle-capture.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def summary(tables):
    return {table: dict(rows=len(rows), sha256=digest(encoded(rows)),
                        row_digests=[digest(encoded(row)) for row in rows])
            for table, rows in sorted(tables.items())}


def bindings(events, tree):
    roots = [str(tree.resolve())]
    for event in events:
        value = event["value"]
        if event["kind"] == "process-fixture":
            roots.append(value)
        elif event["kind"] == "files":
            roots.append(value["root"])
            for entry in value["files"]:
                if entry["path"] == "env":
                    text = base64.b64decode(entry["bytes"]["base64"]).decode()
                    for line in text.splitlines():
                        key, _, path = line.partition("=")
                        if key in {"CODEX_HOME", "OPENCODE_CONFIG_DIR", "XDG_CONFIG_HOME", "CLAUDE_CONFIG_DIR"} and path.startswith("/"):
                            roots.append(path)
                if entry["path"] == "args":
                    args = base64.b64decode(entry["bytes"]["base64"]).decode().splitlines()
                    for flag in ("--output-schema", "--output-last-message", "--mcp-config", "--settings", "--system-prompt-file"):
                        if flag in args and args.index(flag) + 1 < len(args):
                            path = args[args.index(flag) + 1]
                            if path.startswith("/"):
                                roots.append(str(Path(path).parent))
                    for flag in ("--dir", "--cd", "-C", "--plugin-dir"):
                        if flag in args and args.index(flag) + 1 < len(args):
                            path = args[args.index(flag) + 1]
                            if path.startswith("/"):
                                roots.append(path)
                if re.fullmatch(r"out(?:-\d+)?\.jsonl", entry["path"]):
                    text = base64.b64decode(entry["bytes"]["base64"]).decode()
                    for line in text.splitlines():
                        try:
                            message = json.loads(line)
                        except json.JSONDecodeError:
                            continue
                        if isinstance(message, dict) and message.get("type") == "system" and message.get("subtype") == "init":
                            cwd = message.get("cwd")
                            if isinstance(cwd, str) and cwd.startswith("/"):
                                roots.append(cwd)
    return sorted({root: f"M9_ROOT_{index}" for index, root in enumerate(dict.fromkeys(roots))}.items(),
                  key=lambda pair: (-len(pair[0]), pair[0]))


def bind(value, roots):
    if isinstance(value, str):
        for root, name in roots:
            value = value.replace(root, name)
        if re.search(r"/(?:Users|home|private/var|var/folders|tmp)/", value):
            raise ValueError("capture contains an unbound machine path; declare the fixture root before retaining it")
        return value
    if isinstance(value, list):
        return [bind(item, roots) for item in value]
    if isinstance(value, dict):
        if set(value) == {"base64"}:
            raw = base64.b64decode(value["base64"])
            try:
                bound = bind(raw.decode(), roots).encode()
            except UnicodeDecodeError:
                return dict(base64=value["base64"], raw_sha256=digest(raw), bound_sha256=digest(raw))
            return dict(utf8=bound.decode(), raw_sha256=digest(raw), bound_sha256=digest(bound))
        return {key: bind(item, roots) for key, item in value.items()}
    return value


def expand(value, read):
    if isinstance(value, dict):
        if set(value) == {"input"}:
            name = value["input"]
            if not isinstance(name, str) or not re.fullmatch(r"[0-9a-f]{64}\.json", name):
                raise ValueError("unsafe compact input reference")
            data = read(name)
            if digest(data) != name.removesuffix(".json"):
                raise ValueError("compact input hash differs")
            return expand(json.loads(data, parse_float=JSON.Decimal), read)
        if set(value) == {"$m9Text"}:
            return "".join(expand(part, read) for part in value["$m9Text"])
        if set(value) == {"$m9List"}:
            result = []
            for part in value["$m9List"]:
                chunk = expand(part, read)
                if not isinstance(chunk, list):
                    raise ValueError("invalid M9 list chunk")
                result.extend(chunk)
            return result
        return {key: expand(item, read) for key, item in value.items()}
    if isinstance(value, list):
        return [expand(item, read) for item in value]
    return value


def compact(source, tree):
    tool = capture_tool()
    source, tree = tool.scratch(source), tool.scratch(tree)
    if not any(source.glob("event-*.json")):
        raise ValueError("no causal events were captured; a compile is not an oracle run")
    report = json.loads((source / "report.json").read_text())
    report_source_sha256 = digest((source / "report.json").read_bytes())
    report = report | dict(discrepancies=[
        {key: value for key, value in discrepancy.items() if key != "diff"} |
        dict(diff=dict(rebuild="frozen answer and captured transcript"))
        for discrepancy in report.get("discrepancies", [])
    ])
    inputs = json.loads((source / "inputs.json").read_text())
    for field in ("source_hashes", "fixture_hashes"):
        if isinstance(inputs.get(field), dict):
            inputs[field] = tool.index(inputs[field])
    roots = bindings(tool.events(source, {"files", "process-fixture"}), tree)
    artifacts = {}

    def retain(value):
        data = encoded(value)
        name = digest(data) + ".json"
        artifacts[name] = data
        return name

    def pack(value):
        if isinstance(value, str) and len(encoded(value)) > 1024:
            parts = text_chunks(value)
            value = {"$m9Text": [{"input": retain(part)} if len(encoded(part)) > 128 else part for part in parts]}
        elif isinstance(value, dict):
            value = {key: pack(item) for key, item in value.items()}
        elif isinstance(value, list):
            value = [pack(item) for item in value]
            if len(value) > 64:
                value = {"$m9List": [{"input": retain(chunk)} for chunk in list_chunks(value)]}
        if len(encoded(value)) > 256:
            return {"input": retain(value)}
        return value

    bases, records, state = {}, [], []
    previous_states = {}
    database = None
    metadata = source / "database-toolchains.json"
    toolchains = json.loads(metadata.read_text()) if metadata.is_file() else {}
    for event in tool.events(source):
        kind = event["kind"]
        record = {key: event[key] for key in ("suite", "test", "index", "kind")}
        record["raw_sha256"] = event["body"]["sha256"]
        value = event["value"]
        if kind == "database":
            database = value
            tool.target(f"jdbc:postgresql://127.0.0.1:55473/{database}")
            record["database"] = database
        elif kind == "database-toolchain":
            toolchains[database] = value
            record["input"] = value
        elif kind in {"before", "after", "operation-before", "operation-after"}:
            if database is None:
                raise ValueError("row capture has no guarded database identity")
            record["database"] = database
            summaries = summary(value)
            fingerprints = {table: digest(encoded(table_state)) for table, table_state in summaries.items()}
            previous_index, previous = previous_states.get(database, (None, {}))
            record["previous"] = previous_index
            record["tables"] = {table: pack(table_state) for table, table_state in summaries.items()
                                if previous.get(table) != fingerprints[table]}
            record["removed_tables"] = sorted(set(previous) - set(fingerprints))
            record["table_count"] = len(summaries)
            record["summary_sha256"] = digest(encoded(summaries))
            previous_states[database] = (record["index"], fingerprints)
            if database not in bases:
                if kind != "before":
                    raise ValueError("a scenario must start from a captured initial input")
                initial = dict(value)
                if "spatial_ref_sys" in initial:
                    toolchain = toolchains.get(database, {})
                    if toolchain.get("spatial_ref_sys") != "postgis" or "postgis" not in toolchain.get("extensions", {}):
                        raise ValueError("PostGIS initial rows require captured extension ownership and version")
                    initial["spatial_ref_sys"] = dict(rebuild="postgis extension", toolchain=toolchain,
                                                      evidence=pack(summaries["spatial_ref_sys"]))
                bases[database] = retain(pack(bind(initial, roots)))
            state.append(record)
            continue
        elif kind == "answer":
            record["output"] = dict(sha256=digest(value.encode()), bytes=len(value.encode()))
        elif kind == "files" and event["suite"] == "AutomationOracleSuite":
            record["output"] = [dict(path=entry["path"], sha256=digest(base64.b64decode(entry["bytes"]["base64"])),
                                      bytes=len(base64.b64decode(entry["bytes"]["base64"])))
                                  for entry in value["files"]]
        else:
            record["input"] = pack(bind(value, roots))
        records.append(record)
    result = dict(format="causal-automation-v1", master=tool.PIN, port=55473, updates=False,
                  initial=bases, records=records, states=state, inputs=inputs, report=bind(report, roots),
                  source_report_sha256=report_source_sha256,
                  root_bindings=[dict(name=name, raw_path_sha256=digest(root.encode())) for root, name in roots])
    artifacts["scenario.json"] = encoded(result)
    if sum(map(len, artifacts.values())) > LIMIT:
        artifacts = archive(artifacts)
    manifest = dict(master=tool.PIN, content=sorted(name for name in artifacts if name not in {"scenario.json", "archive.json"}),
                    artifacts={name: digest(data) for name, data in artifacts.items() if name in {"scenario.json", "archive.json"}},
                    bytes=sum(map(len, artifacts.values())), complete=report["complete"])
    artifacts["provenance.json"] = encoded(manifest)
    if sum(map(len, artifacts.values())) > LIMIT:
        sizes = sorted(((len(data), name) for name, data in artifacts.items()), reverse=True)[:5]
        sections = {name: len(encoded(value)) for name, value in result.items()}
        raise ValueError(f"compact M9 inputs total {sum(map(len, artifacts.values()))} bytes, above four MB; largest artifacts: {sizes}; scenario sections: {sections}")
    return artifacts


def verified(directory):
    manifest = json.loads((directory / "provenance.json").read_text())
    names = set(manifest["content"]) | set(manifest["artifacts"])
    if {path.name for path in directory.iterdir() if path.is_file()} != names | {"provenance.json"}:
        raise ValueError("capture artifact inventory differs")
    total = 0
    for name in sorted(names):
        if Path(name).name != name:
            raise ValueError("unsafe capture artifact name")
        data = (directory / name).read_bytes()
        expected = manifest["artifacts"].get(name, name.removesuffix(".json"))
        if digest(data) != expected:
            raise ValueError(f"capture artifact differs: {name}")
        total += len(data)
    if total != manifest["bytes"] or total + (directory / "provenance.json").stat().st_size > LIMIT:
        raise ValueError("capture size differs or exceeds its compact budget")

    logical = unpack({name: (directory / name).read_bytes() for name in names})

    def read(name):
        if name not in logical:
            raise ValueError("unmanifested capture reference")
        return logical[name]

    scenario = json.loads(read("scenario.json"))
    reconstructed = {}
    table_names = set()
    for state in scenario["states"]:
        previous = state["previous"]
        tables = dict(reconstructed[previous]) if previous is not None else {}
        for table in state["removed_tables"]:
            del tables[table]
        tables.update({table: expand(value, read) for table, value in state["tables"].items()})
        if len(tables) != state["table_count"] or digest(encoded(tables)) != state["summary_sha256"]:
            raise ValueError("full row-digest state does not reconstruct")
        for table in tables.values():
            if len(table["row_digests"]) != table["rows"]:
                raise ValueError("row digest coverage differs")
        reconstructed[state["index"]] = tables
        table_names.update(tables)
    for reference in scenario["initial"].values():
        expand(dict(input=reference), read)
    for record in scenario["records"]:
        if "input" in record:
            expand(record["input"], read)
    return scenario, dict(artifacts=len(names) + 1, bytes=total + (directory / "provenance.json").stat().st_size,
                          logical_artifacts=len(logical),
                          states=len(scenario["states"]), tables=len(table_names), records=len(scenario["records"]),
                          captured=len(scenario["report"].get("captured", [])),
                          discrepancies=len(scenario["report"].get("discrepancies", [])), complete=manifest["complete"])


def differences(directory, suite=None, test=None):
    scenario, _ = verified(directory)
    logical = unpack({path.name: path.read_bytes() for path in directory.glob("*.json") if path.name != "provenance.json"})
    answers = {entry["answer"]: entry for entry in JSON.generated()[1]}
    for discrepancy in scenario["report"]["discrepancies"]:
        name = Path(discrepancy["answer"]).stem
        if (suite and suite != name) or (test and test != discrepancy["test"]):
            continue
        record = next(row for row in scenario["records"] if row["kind"] == "transcript" and
                      row["suite"] == name and row["test"] == discrepancy["test"])
        actual = expand(record["input"], lambda filename: logical[filename]).strip()
        if digest(actual.encode()) != discrepancy["actual_sha256"]:
            raise ValueError("fresh transcript does not reconstruct its compared bytes")
        reference = answers[discrepancy["answer"]]
        data = (ROOT / JSON.RESOURCES / "oracle" / reference["resource"]).read_bytes()
        expected = next((block.decode().split("\n", 1)[1].strip()
                         for label, _, block in JSON.transcript_blocks(data) if label == discrepancy["test"]), None)
        if expected is None:
            yield discrepancy["answer"], discrepancy["test"], "No frozen transcript section exists.\n" + actual
        else:
            if digest(expected.encode()) != discrepancy["expected_sha256"]:
                raise ValueError("frozen transcript comparison hash differs")
            yield discrepancy["answer"], discrepancy["test"], "\n".join(difflib.unified_diff(
                expected.splitlines(), actual.splitlines(), fromfile="frozen", tofile="fresh-master", lineterm=""))


def run(source, tree, check, destination):
    contents = compact(source, tree)
    destination = destination.resolve()
    if not destination.is_relative_to(DESTINATION):
        raise ValueError("compact M9 captures belong in their declared resource directory")
    if not check:
        destination.mkdir(parents=True, exist_ok=True)
        for path in destination.glob("*.json"):
            if path.name not in contents:
                path.unlink()
    for name, data in contents.items():
        path = destination / name
        if check:
            if not path.is_file() or path.read_bytes() != data:
                raise ValueError(f"compact capture differs: {name}")
        else:
            path.write_bytes(data)
    print(f"M9 compact capture: {len(contents)} artifacts, {sum(map(len, contents.values()))} bytes; no per-step dumps")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", type=Path)
    parser.add_argument("--tree", type=Path)
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--destination", type=Path, default=DESTINATION)
    parser.add_argument("--verify", action="store_true")
    parser.add_argument("--diff", action="store_true")
    parser.add_argument("--suite")
    parser.add_argument("--test")
    args = parser.parse_args()
    if args.diff:
        for answer, test, difference in differences(args.destination, args.suite, args.test):
            print(f"{answer}: {test}\n{difference}\n")
    elif args.verify:
        print(json.dumps(verified(args.destination)[1], sort_keys=True))
    else:
        if args.source is None or args.tree is None:
            parser.error("--source and --tree are required to compact a raw capture")
        run(args.source, args.tree, args.check, args.destination)
