import argparse
import hashlib
import importlib.util
import json
from pathlib import Path
import re


ROOT = Path(__file__).resolve().parents[2]
PIN = "4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21"
DESTINATION = ROOT / "modules/server/src/test/resources/oracle/m8/capture"
LIMIT = 4_000_000


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def encoded(value):
    return (json.dumps(value, sort_keys=True, separators=(",", ":")) + "\n").encode()


def load_tool(name):
    spec = importlib.util.spec_from_file_location(name, ROOT / "tools/refactor" / f"{name}.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def statements(data):
    quoted = load_tool("NormalizeM8Capture")
    position = 0
    start = 0
    while position < len(data):
        token = data[position:position + 1]
        if token in (b"'", b'"'):
            position = quoted.quote_end(data, position)
        elif token == b"$" and (match := re.match(rb"\$(?:[a-zA-Z_][a-zA-Z_0-9]*)?\$", data[position:])):
            delimiter = match.group()
            end = data.find(delimiter, position + len(delimiter))
            if end < 0:
                raise ValueError("unclosed SQL dollar quote")
            position = end + len(delimiter)
        elif token == b";":
            yield data[start:position + 1].strip()
            position += 1
            start = position
        else:
            position += 1
    if data[start:].strip():
        raise ValueError("unterminated SQL statement")


def rows(data):
    result = {}
    for statement in statements(data):
        if match := re.match(rb"INSERT INTO public\.([a-z_0-9]+) \(", statement):
            table = match[1].decode()
            if table != "flyway_schema_history":
                result.setdefault(table, []).append(statement)
    return result


def summary(data):
    return {table: dict(rows=len(values), sha256=sha256(b"\n".join(sorted(values))),
                        row_digest=[sha256(row)[:16] for row in sorted(values)])
            for table, values in sorted(rows(data).items())}


def compact(source):
    original = load_tool("CopyM8Capture").verify(source)
    output = {}

    def read(reference):
        name = reference["file"]
        if Path(name).name != name or original["artifacts"].get(name) != reference["sha256"]:
            raise ValueError("unmanifested capture reference")
        content = (source / name).read_bytes()
        if len(content) != reference["bytes"]:
            raise ValueError("capture reference size mismatch")
        return content

    def retain(reference):
        content = read(reference)
        if not reference["file"].endswith(".bin"):
            raise ValueError("only small body inputs can be retained")
        output[reference["file"]] = content
        return reference

    responses = {}
    for line in (source / "responses.jsonl").read_text().splitlines():
        response = json.loads(line)
        key = response["request"]["sha256"]
        if key in responses:
            raise ValueError("duplicate captured response")
        responses[key] = response
    scenarios = {}
    produced = set()
    response_inputs = {}
    for line in (source / "captures.jsonl").read_text().splitlines():
        reference = json.loads(line)
        capture = json.loads(read(reference))
        suite = capture["suite"]
        database = capture["database"]
        if not database.endswith("_test"):
            raise ValueError("capture database must end in _test")
        scenario = scenarios.setdefault(suite, dict(base={}, requests=[], final={}))
        if database not in scenario["base"]:
            fixture = read(capture["checkpoint"]["snapshot"])
            inserts = rows(fixture)
            files = []
            for entry in capture["files"]:
                if "artifact" not in entry:
                    files.append(entry)
                elif entry["artifact"]["sha256"] in produced or any(
                        "bundle" in part or "backup" in part or part == "logs"
                        for part in Path(entry["path"]).parts[:-1]):
                    files.append({key: value for key, value in entry.items() if key != "artifact"} |
                                 dict(rebuild=entry["artifact"]["sha256"]))
                else:
                    files.append(dict(entry, artifact=retain(entry["artifact"])))
            scenario["base"][database] = dict(
                rows={table: [row.decode() for row in values] for table, values in inserts.items()}, files=files,
                source_snapshot=capture["checkpoint"]["snapshot"]["sha256"])
        if capture["method"] == "FINAL":
            if database in scenario["final"]:
                raise ValueError("duplicate final state")
            scenario["final"][database] = dict(
                tables=summary(read(capture["checkpoint"]["snapshot"])),
                files=[{key: value for key, value in entry.items() if key != "artifact"} |
                       (dict(sha256=entry["artifact"]["sha256"], bytes=entry["artifact"]["bytes"])
                        if "artifact" in entry else {}) for entry in capture["files"]],
                source_capture=reference["sha256"], source_snapshot=capture["checkpoint"]["snapshot"]["sha256"])
        else:
            response = responses.pop(reference["sha256"])
            produced.add(response["body"]["sha256"])
            request = dict(
                index=len(scenario["requests"]), source_capture=reference["sha256"],
                database=database, method=capture["method"], path=capture["path"], step=capture["step"],
                headers=capture["headers"], body=retain(capture["body"]),
                response=dict(status=response["status"], headers=response["headers"], body=retain(response["body"])))
            body_from = response_inputs.get((suite, capture["body"]["sha256"]))
            if body_from is not None and capture["body"]["bytes"]:
                request["body_from"] = body_from
            scenario["requests"].append(request)
            response_inputs[(suite, response["body"]["sha256"])] = request["index"]
    if responses:
        raise ValueError("orphan captured responses")
    index = []
    setups_path = ROOT / "scripts/dev/m8/setup-inputs.json"
    setups = json.loads(setups_path.read_bytes())
    for setup in setups:
        suite = setup["suite"]
        if suite not in scenarios:
            continue
        matches = [request for request in scenarios[suite]["requests"]
                   if ("step" not in setup or request["step"] == setup["step"])
                   and ("path" not in setup or request["path"] == setup["path"])
                   and ("database_suffix" not in setup or request["database"].endswith(setup["database_suffix"]))]
        occurrence = setup.get("occurrence", 1)
        if len(matches) < occurrence:
            raise ValueError(f"missing direct setup site: {setup['source']}")
        request = matches[occurrence - 1]
        request.setdefault("setup", []).append(dict(source=setup["source"], database=request["database"],
                                                    operations=setup["operations"]))
    for suite, scenario in sorted(scenarios.items()):
        if set(scenario["base"]) != set(scenario["final"]):
            raise ValueError("a collection has no final state")
        base = f"{suite}-base.json"
        requests = f"{suite}-requests.jsonl"
        final = f"{suite}-final.json"
        output[base] = encoded(scenario["base"])
        output[requests] = b"".join(encoded(request) for request in scenario["requests"])
        output[final] = encoded(scenario["final"])
        index.append(dict(suite=suite, base=base, requests=requests, final=final,
                          steps=len(scenario["requests"]), databases=sorted(scenario["base"])))
    output["scenarios.json"] = encoded(index)
    projections = []
    manifest = json.loads((DESTINATION.parent / "answers.json").read_bytes())
    for line in (source / "projections.jsonl").read_text().splitlines():
        projection = json.loads(line)
        if projection["kind"] == "answer":
            matches = [answer for answer in manifest["answers"] if answer["sha256"] == projection["body"]["sha256"]]
            answer = matches[0]["answer"] if matches else f"catalogue/{projection['name']}"
            path = DESTINATION.parents[1] / answer
            if answer == "library/lint.txt":
                path = ROOT / "modules/library/infra/src/test/resources/oracle/library/lint.txt"
            if not path.is_file() or sha256(path.read_bytes()) != projection["body"]["sha256"]:
                raise ValueError(f"captured comparison differs from master's unchanged answer: {answer}")
            projection = dict(projection, answer=answer)
        else:
            retain(projection["body"])
        projections.append(projection)
    output["projections.jsonl"] = b"".join(encoded(projection) for projection in projections)
    provenance = {key: value for key, value in original.items() if key != "artifacts"}
    provenance.update(source_provenance=sha256((source / "provenance.json").read_bytes()),
                      format="scenario-replay-v1", compact_tool=sha256(Path(__file__).read_bytes()),
                      setup_inputs=sha256(setups_path.read_bytes()),
                      artifacts={name: sha256(content) for name, content in sorted(output.items())})
    output["provenance.json"] = encoded(provenance)
    if sum(map(len, output.values())) > LIMIT:
        raise ValueError(f"compact M8 capture exceeds four MB: {sum(map(len, output.values()))}; "
                         f"largest: {sorted(((len(v), k) for k, v in output.items()), reverse=True)[:12]}")
    return output


def publish(source, destination, check, replace=False):
    output = compact(source)
    if destination.exists() and replace and not check:
        load_tool("CopyM8Capture").verify(destination)
        current = json.loads((destination / "provenance.json").read_bytes())
        same = (destination / "provenance.json").read_bytes() == (source / "provenance.json").read_bytes()
        if not same and current.get("source_provenance") != sha256((source / "provenance.json").read_bytes()):
            raise ValueError("replacement requires the exact original capture")
        for path in destination.iterdir():
            if path.name not in output:
                path.unlink()
        for name, content in output.items():
            (destination / name).write_bytes(content)
    elif destination.exists():
        if {path.name for path in destination.iterdir()} != set(output):
            raise ValueError("committed capture has extra or missing files")
        for name, content in output.items():
            if (destination / name).read_bytes() != content:
                raise ValueError(f"committed compact capture differs: {name}")
    elif check:
        raise ValueError("missing compact capture")
    else:
        destination.mkdir(parents=True)
        for name, content in output.items():
            (destination / name).write_bytes(content)
    print(f"Verified {len(output)} compact artifacts, {sum(map(len, output.values()))} bytes")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--output", type=Path, default=DESTINATION)
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--replace-full-capture", action="store_true")
    options = parser.parse_args()
    publish(options.source, options.output, options.check, options.replace_full_capture)
