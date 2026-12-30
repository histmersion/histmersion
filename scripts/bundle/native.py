import argparse
import fnmatch
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile


LEGACY = {
    "jni-config.json", "predefined-classes-config.json", "proxy-config.json",
    "reflect-config.json", "resource-config.json", "serialization-config.json",
}


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def metadata(root):
    found = []
    for resources in sorted((root / "modules").glob("**/src/main/resources")):
        directory = resources / "META-INF/native-image"
        if not directory.exists():
            continue
        files = sorted(directory.rglob("*.json"))
        legacy = [p for p in files if p.name in LEGACY]
        if legacy:
            raise ValueError(f"legacy native metadata: {legacy[0].relative_to(root)}")
        unified = [p for p in files if p.name == "reachability-metadata.json"]
        if len(unified) != 1:
            raise ValueError(f"expected one reachability-metadata.json: {directory.relative_to(root)}")
        document = json.loads(unified[0].read_text())
        if not isinstance(document, dict) or not document:
            raise ValueError(f"empty or invalid metadata: {unified[0].relative_to(root)}")
        for key, value in document.items():
            if not isinstance(value, list):
                raise ValueError(f"metadata section {key} must be an array")
        found.append(unified[0])
    if not found:
        raise ValueError("no module reachability metadata")
    return found


def resource_globs(document):
    return {entry["glob"] for entry in document.get("resources", [])
            if isinstance(entry, dict) and isinstance(entry.get("glob"), str) and "module" not in entry}


def module_resources(root):
    found = set()
    for resources in (root / "modules").glob("**/src/main/resources"):
        found |= {path.relative_to(resources).as_posix() for path in resources.rglob("*") if path.is_file()}
    return found


def uncommitted_resources(root, traced_document):
    committed = set().union(*(resource_globs(json.loads(path.read_text())) for path in metadata(root)))
    own = module_resources(root)
    return sorted(glob for glob in resource_globs(traced_document)
                  if glob in own and not any(fnmatch.fnmatchcase(glob, pattern) for pattern in committed))


def command(path):
    arguments = path.read_text().splitlines()
    if arguments.count("-cp") != 1:
        raise ValueError("expected one Runtime jar classpath")
    index = arguments.index("-cp") + 1
    entries = [Path(p) for p in arguments[index].split(os.pathsep)]
    if not entries or any(not p.is_file() or p.suffix != ".jar" for p in entries):
        raise ValueError("native classpath must contain only existing Runtime jars")
    for entry in entries:
        with zipfile.ZipFile(entry) as archive:
            if archive.testzip() is not None:
                raise ValueError(f"invalid jar: {entry.name}")
    return arguments, index, entries


def builder_options(arguments, index):
    return [a for a in arguments[1:index - 1] if not a.startswith("-H:ConfigurationFileDirectories=")]


def packaged_metadata(root, entries):
    expected = {str(path.relative_to(next(p for p in path.parents if p.name == "resources"))): path.read_bytes()
                for path in metadata(root)}
    for entry in entries:
        with zipfile.ZipFile(entry) as archive:
            own = [name for name in archive.namelist() if name.startswith("META-INF/native-image/com.histmersion/")]
            if any(Path(name).name in LEGACY for name in own):
                raise ValueError(f"legacy packaged metadata in {entry.name}")
            unified = [name for name in own if name.endswith("/reachability-metadata.json")]
            if len(set(unified)) != len(unified):
                raise ValueError(f"duplicate packaged metadata in {entry.name}")
            for name in unified:
                if name not in expected or archive.read(name) != expected[name]:
                    raise ValueError(f"stale Runtime jar metadata: {entry.name}: {name}")


def java_home(arguments):
    return Path(arguments[0]).parent.parent


def pinned(root, home):
    versions = {line.split()[0] for line in (root / "scripts/bundle/graalvm-pins.txt").read_text().splitlines()
                if line.strip() and not line.startswith("#")}
    release = dict(line.split("=", 1) for line in (home / "release").read_text().splitlines() if "=" in line)
    if versions != {release.get("JAVA_VERSION", "").strip('"')}:
        raise ValueError("active JDK does not match graalvm-pins.txt")
    if not (home / "lib/libnative-image-agent.so").is_file() and not (home / "lib/libnative-image-agent.dylib").is_file():
        raise ValueError("pinned JDK has no tracing agent")


def cache_key(source, sloth, verifier, hierarchy):
    return hashlib.sha256(json.dumps(
        [digest(source), digest(sloth), digest(verifier), hierarchy], separators=(",", ":")
    ).encode()).hexdigest()


def verify(java, verifier, copies, originals):
    subprocess.run([str(java), "-Xverify:all", str(verifier), os.pathsep.join(map(str, copies)),
                    *[str(p) for pair in zip(originals, copies) for p in pair]], check=True)


def prepare(root, exported, sloth, traced=None):
    prepared = exported.with_suffix(".prepared.command")
    prepared.unlink(missing_ok=True)
    metadata(root)
    arguments, index, originals = command(exported)
    packaged_metadata(root, originals)
    if traced is not None:
        files = sorted(traced.rglob("*.json"))
        if [p.relative_to(traced).as_posix() for p in files] != ["reachability-metadata.json"]:
            raise ValueError("traced metadata must contain only reachability-metadata.json")
        document = json.loads(files[0].read_text())
        if not isinstance(document, dict) or not document:
            raise ValueError("empty or invalid traced metadata")
        missing = uncommitted_resources(root, document)
        if missing:
            raise ValueError("the self-check read module resources that no committed reachability-metadata.json "
                             "lists, so an image relinked from the kit would lack them; record them: " +
                             ", ".join(missing))
    home = java_home(arguments)
    pinned(root, home)
    if not sloth.is_file():
        raise ValueError("a Sloth assembly jar is required")
    java = home / "bin/java"
    verifier = root / "scripts/bundle/SlothVerify.java"
    hierarchy = [digest(p) for p in originals]
    store = root / "target/native/sloth-cache"
    store.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=store) as temporary:
        scratch = Path(temporary)
        copies = []
        keys = []
        for position, source in enumerate(originals):
            key = cache_key(source, sloth, verifier, hierarchy)
            cached = store / key / source.name
            receipt = cached.with_suffix(".sha256")
            destination = scratch / str(position) / source.name
            destination.parent.mkdir()
            if cached.is_file() and receipt.is_file() and digest(cached) == receipt.read_text().strip():
                shutil.copyfile(cached, destination)
            else:
                shutil.copyfile(source, destination)
                subprocess.run([str(java), "-jar", str(sloth), str(destination),
                                "--hierarchy-classpath", os.pathsep.join(map(str, originals))], check=True)
            copies.append(destination)
            keys.append(key)
        verify(java, verifier, copies, originals)
        published = []
        for source, patched, key in zip(originals, copies, keys):
            destination = store / key / source.name
            destination.parent.mkdir(exist_ok=True)
            checksum = digest(patched)
            os.replace(patched, destination)
            destination.with_suffix(".sha256").write_text(checksum + "\n")
            published.append(destination)
            print(f"Sloth verified {source.name}: input={digest(source)} output={checksum} key={key}")
        arguments[index] = os.pathsep.join(map(str, published))
        if traced is not None:
            arguments.insert(1, f"-H:ConfigurationFileDirectories={traced.resolve()}")
        prepared.with_suffix(".json").write_text(json.dumps({
            "sloth": digest(sloth), "verifier": digest(verifier),
            "metadata": None if traced is None else digest(traced / "reachability-metadata.json"),
            "jars": [{"name": source.name, "input": digest(source), "output": digest(output), "key": key}
                     for source, output, key in zip(originals, published, keys)],
        }, indent=2) + "\n")
        prepared.write_text("\n".join(arguments) + "\n")
    return prepared


def trace(root, exported, output, merge=None):
    arguments, index, _ = command(exported)
    home = java_home(arguments)
    pinned(root, home)
    output.mkdir(parents=True, exist_ok=False)
    mode = "config-output-dir"
    if merge is not None:
        if merge.name != "reachability-metadata.json":
            raise ValueError("merge input must be reachability-metadata.json")
        json.loads(merge.read_text())
        shutil.copyfile(merge, output / merge.name)
        mode = "config-merge-dir"
    environment = dict(os.environ, HISTMERSION_CONFIG=str(output.resolve() / "unused.conf"))
    subprocess.run([str(home / "bin/java"), f"-agentlib:native-image-agent={mode}={output.resolve()}",
                    "-cp", arguments[index], arguments[-1], "--self-check"], check=True, env=environment)
    files = list(output.glob("*.json"))
    if {p.name for p in files} != {"reachability-metadata.json"}:
        raise ValueError("pinned tracing agent must emit only reachability-metadata.json")
    json.loads(files[0].read_text())


def build(exported):
    if os.environ.get("GITHUB_ACTIONS") != "true" and os.environ.get("HISTMERSION_NATIVE_HOST") != "owner-mac":
        raise ValueError("native builds run only on the owner's Mac (HISTMERSION_NATIVE_HOST=owner-mac) or in CI")
    arguments, index, entries = command(exported)
    receipt = json.loads(exported.with_suffix(".json").read_text())
    configurations = [a.split("=", 1)[1] for a in arguments if a.startswith("-H:ConfigurationFileDirectories=")]
    if receipt["metadata"] is not None and (
        len(configurations) != 1 or
        digest(Path(configurations[0]) / "reachability-metadata.json") != receipt["metadata"]
    ):
        raise ValueError("traced metadata no longer matches the prepared receipt")
    if len(receipt["jars"]) != len(entries) or any(
        record["name"] != entry.name or record["output"] != digest(entry)
        for record, entry in zip(receipt["jars"], entries)
    ):
        raise ValueError("prepared Runtime jars no longer match their verified Sloth receipt")
    subprocess.run(arguments, check=True)
    binary = Path(arguments[arguments.index("-o") + 1])
    checked = subprocess.run([str(binary), "--self-check"], check=True, capture_output=True, text=True)
    print(checked.stdout, end="")
    print(checked.stderr, end="")
    if "hello from the capture-checked native" not in checked.stdout + checked.stderr:
        raise ValueError("native binary did not complete its self-check")
    binary.with_suffix(".evidence.json").write_text(json.dumps({
        "head": os.environ["HISTMERSION_NATIVE_HEAD"],
        "name": binary.name, "sha256": digest(binary),
        "builderOptions": builder_options(arguments, index),
        "selfCheck": checked.stdout + checked.stderr,
        "sloth": receipt,
    }, indent=2) + "\n")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=["check", "prepare", "trace", "build"])
    parser.add_argument("--command", type=Path)
    parser.add_argument("--sloth", type=Path)
    parser.add_argument("--output", type=Path)
    parser.add_argument("--merge-from", type=Path)
    parser.add_argument("--metadata", type=Path)
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    if args.action == "check":
        for path in metadata(root):
            print(path.relative_to(root))
    elif args.action == "prepare" and args.command and args.sloth:
        print(prepare(root, args.command, args.sloth, args.metadata))
    elif args.action == "trace" and args.command and args.output:
        trace(root, args.command, args.output, args.merge_from)
    elif args.action == "build" and args.command:
        build(args.command)
    else:
        parser.error("prepare needs --command and --sloth; trace needs --command and --output")


if __name__ == "__main__":
    main()
