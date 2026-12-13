import argparse
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import re
import tempfile


ROOT = Path(__file__).resolve().parents[2]


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def roots(metadata):
    found = {}
    for path in metadata.glob("histmersion-m8-capture-input*/metadata-*.json"):
        record = json.loads(path.read_bytes())
        if "suite" in record and "root" in record:
            found.setdefault(record["suite"], set()).add(record["root"])
    return {suite: sorted(values) for suite, values in found.items()}


def bound(data, bindings):
    result = data
    for root in sorted(bindings, key=len, reverse=True):
        result = result.replace(root.encode(), b"M8_FIXTURE_ROOT")
    if result != data:
        data.decode("utf-8")
    return result


def quote_end(data, position):
    quote = data[position:position + 1]
    escaped = quote == b"'" and position > 0 and data[position - 1:position].lower() == b"e" and (
        position < 2 or not (data[position - 2:position - 1].isalnum() or data[position - 2:position - 1] == b"_")
    )
    position += 1
    while position < len(data):
        if escaped and data[position:position + 1] == b"\\":
            position += 2
        elif data.startswith(quote * 2, position):
            position += 2
        elif data[position:position + 1] == quote:
            return position + 1
        else:
            position += 1
    raise ValueError("unclosed SQL quote in a generated checkpoint")


def sql_functions(data):
    spec = importlib.util.spec_from_file_location("research_capture", ROOT / "scripts/dev/research-oracle-capture.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    output = bytearray()
    position = 0
    statement = 0
    changed = []
    while position < len(data):
        start = position
        if data[position:position + 1] in (b"'", b'"'):
            position = quote_end(data, position)
            output.extend(data[start:position])
        elif data[position:position + 1] == b"$" and (match := re.match(rb"\$(?:[a-zA-Z_][a-zA-Z_0-9]*)?\$", data[position:])):
            delimiter = match.group()
            end = data.find(delimiter, position + len(delimiter))
            if end < 0:
                raise ValueError("unclosed SQL dollar quote in a generated checkpoint")
            prefix = data[statement:position].strip()
            body = data[position + len(delimiter):end]
            executable = (
                re.match(rb"CREATE(?:\s+OR\s+REPLACE)?\s+(?:FUNCTION|PROCEDURE)\b", prefix, re.I)
                and re.search(rb"\bLANGUAGE\s+(?:sql|plpgsql)\b", prefix, re.I)
                and re.search(rb"\bAS\s*$", prefix, re.I)
            )
            normalized = module.clean_sql(body) if executable else body
            if normalized != body:
                changed.append(dict(source=sha256(body), normalized=sha256(normalized)))
            output.extend(delimiter + normalized + delimiter)
            position = end + len(delimiter)
        else:
            output.append(data[position])
            position += 1
            if data[start:position] == b";":
                statement = position
    return bytes(output), changed


def normalize(source, destination, bindings):
    if destination.resolve().is_relative_to(ROOT) and not destination.resolve().is_relative_to(ROOT / "target"):
        raise ValueError("full normalized captures belong under target, never in the repository inputs")
    if destination.exists():
        raise ValueError("portable M8 capture output must be absent")
    provenance_bytes = (source / "provenance.json").read_bytes()
    provenance = json.loads(provenance_bytes)
    for name, digest in provenance["artifacts"].items():
        if Path(name).name != name or sha256((source / name).read_bytes()) != digest:
            raise ValueError("source M8 capture artifact does not match provenance")
    references = [json.loads(line) for line in (source / "captures.jsonl").read_text().splitlines()]
    destination.mkdir(parents=True)
    output = {}

    def artifact(data, extension):
        digest = sha256(data)
        name = f"{digest}.{extension}"
        output[name] = data
        return dict(file=name, sha256=digest, bytes=len(data))

    def original(reference):
        name = reference["file"]
        if Path(name).name != name:
            raise ValueError("source artifact path escapes the capture")
        data = (source / name).read_bytes()
        if sha256(data) != reference["sha256"] or len(data) != reference["bytes"]:
            raise ValueError("source artifact reference does not match its bytes")
        output[name] = data
        return data

    def portable_body(record, suite):
        body = record["body"]
        data = original(body)
        if suite not in bindings:
            raise ValueError(f"missing generated fixture-root metadata: {suite}")
        portable = bound(data, bindings[suite])
        if portable != data:
            record.update(raw_body_sha256=body["sha256"], body_root_bound=True)
            record["body"] = artifact(portable, "bin")
            output.pop(body["file"], None)

    rewritten = {}
    captures = []
    suites = {}
    definitions = {}
    for reference in references:
        record = json.loads(original(reference))
        suite = record["suite"]
        portable_body(record, suite)
        for key, item in record["checkpoint"].items():
            sql = original(item)
            normalized, changes = sql_functions(sql)
            if normalized != sql:
                record["checkpoint"][key] = artifact(normalized, "sql")
                record.setdefault("source_sql_snapshots", {})[key] = item["sha256"]
                output.pop(item["file"], None)
                for change in changes:
                    definitions[change["source"]] = change["normalized"]
        for file in record["files"]:
            if "artifact" in file:
                original(file["artifact"])
        data = (json.dumps(record, sort_keys=True) + "\n").encode()
        replacement = artifact(data, "json")
        rewritten[reference["sha256"]] = replacement
        suites[reference["sha256"]] = suite
        captures.append(replacement)
        if replacement["file"] != reference["file"]:
            output.pop(reference["file"], None)
    responses = []
    for line in (source / "responses.jsonl").read_text().splitlines():
        record = json.loads(line)
        previous = record["request"]["sha256"]
        portable_body(record, suites[previous])
        record["request"] = rewritten[previous]
        responses.append(record)
    projections = []
    for line in (source / "projections.jsonl").read_text().splitlines():
        record = json.loads(line)
        portable_body(record, record["suite"])
        projections.append(record)
    for name, records in (("captures.jsonl", captures), ("responses.jsonl", responses), ("projections.jsonl", projections)):
        output[name] = "".join(json.dumps(record, sort_keys=True) + "\n" for record in records).encode()
    for name, data in output.items():
        if any(root.encode() in data for values in bindings.values() for root in values):
            raise ValueError(f"an unbound fixture root remains in {name}")
        (destination / name).write_bytes(data)
    previous_normalization = provenance.get("normalization")
    provenance.update(
        artifacts={name: sha256(data) for name, data in sorted(output.items())},
        normalization=dict(source_provenance=sha256(provenance_bytes), tool=sha256(Path(__file__).read_bytes()),
                           root_metadata=sha256(json.dumps(bindings, sort_keys=True).encode()),
                           binding="M8_FIXTURE_ROOT", suites=sorted(bindings),
                           sql_definitions=definitions, previous=previous_normalization),
    )
    (destination / "provenance.json").write_text(json.dumps(provenance, indent=2, sort_keys=True) + "\n")
    print(f"Bound synthetic fixture roots in {len(responses)} responses; original comparison reports retained")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--metadata", type=Path, default=Path(tempfile.gettempdir()))
    options = parser.parse_args()
    normalize(options.source, options.output, roots(options.metadata))
