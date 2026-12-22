import argparse
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import tomllib

from bundle_common import ROOT, checked_file, files, fresh_target, host_platform, require, run, sha, space, write_json
import relocate_scripts


def model_files(models):
    inventory = files(models)
    weights = [name for name in inventory if Path(name).suffix in (".onnx", ".pth", ".pt", ".safetensors", ".bin")]
    for family in ("layout", "tableformer", "rapidocr"):
        require(any(family in name.lower() for name in weights), f"missing model family: {family}")
    for name in weights:
        require((models / name).stat().st_size >= 65536, f"truncated model: {name}")
    for name in inventory:
        path = models / name
        if path.is_file():
            with path.open("rb") as stream:
                head = stream.read(256).replace(b" ", b"")
            require(b'"Success":false' not in head, f"model download returned an error: {name}")
    return inventory


def converter_notices(home):
    result = []
    for model in sorted((home / "models").iterdir()):
        require(model.is_dir() and not model.is_symlink(), "unexpected model root asset")
        if model.name.lower() == "rapidocr":
            sources = list((home / "python/lib/python3.12/site-packages").glob("rapidocr-*.dist-info/licenses/MODEL_LICENSES.md"))
            require(len(sources) == 1, "RapidOCR model licence notice missing or ambiguous")
            require("Apache-2.0" in sources[0].read_text(), "RapidOCR model licence changed; review its notice")
            licence = "Apache-2.0"
        else:
            text = checked_file(model, "README.md").read_text()
            match = re.search(r"(?m)^license:\s*([a-zA-Z0-9.-]+)\s*$", text)
            require(match, f"model licence missing: {model.name}")
            licence = match.group(1)
        import hashlib
        inventory = files(model)
        digest = hashlib.sha256(json.dumps(inventory, sort_keys=True).encode()).hexdigest()
        result.append(("model", model.name, "sha256:" + digest, licence))
    checked_file(home, "python/lib/python3.12/LICENSE.txt")
    record = json.loads(checked_file(home, "runtime.json").read_text())
    require(record.get("pythonVersion"), "standalone Python version missing")
    result.append(("python-runtime", "CPython", record["pythonVersion"], "PSF-2.0"))
    return result


def postgres(out):
    manifest = ROOT / "runtime/postgres/pixi.toml"
    run(["pixi", "install", "--locked", "--manifest-path", manifest])
    source = manifest.parent / ".pixi/envs/default"
    size = sum(p.stat().st_size for p in source.rglob("*") if p.is_file())
    space(out.parent, size)
    for name in ("bin", "lib", "share"):
        shutil.copytree(source / name, out / name, symlinks=True)
    configure = run([source / "bin/pg_config", "--configure"], capture_output=True, text=True).stdout
    prefix = re.search(r"(?:^|\s)'?--prefix=([^'\s]+)", configure)
    require(prefix, "pg_config does not declare its relocation prefix")
    (out / ".prefix").write_text(prefix.group(1) + "\n", encoding="utf-8")
    rows = []
    for record in sorted((source / "conda-meta").glob("*.json")):
        info = json.loads(record.read_text())
        rows.append({"name": info["name"], "version": info["version"], "license": info.get("license", "")})
    require(rows and all(row["license"] for row in rows), "missing conda licence metadata")
    shutil.copyfile(manifest.parent / "pixi.lock", out / "pixi.lock")
    return rows


def converter(out):
    source = ROOT / "converter"
    run(["uv", "python", "install", "3.12", "--install-dir", out / ".pbs", "--no-bin"])
    interpreters = list((out / ".pbs").glob("cpython-3.12.*"))
    require(len(interpreters) == 1, "standalone Python download missing or ambiguous")
    interpreters[0].rename(out / "python")
    shutil.rmtree(out / ".pbs")
    py = out / "python/bin/python3"
    requirements = out / "requirements.txt"
    with requirements.open("w") as stream:
        run(["uv", "export", "--locked", "--no-dev", "--extra", "ocr", "--no-emit-project",
             "--format", "requirements-txt"], cwd=source, stdout=stream)
    indexes = []
    if host_platform().startswith("linux"):
        project = tomllib.loads((source / "pyproject.toml").read_text())
        cpu = next(index["url"] for index in project["tool"]["uv"]["index"] if index["name"] == "pytorch-cpu")
        indexes = ["--extra-index-url", cpu, "--index-strategy", "unsafe-best-match"]
    run(["uv", "pip", "sync", "--python", py, "--system", "--break-system-packages", "--no-build",
         "--require-hashes", *indexes, requirements])
    requirements.unlink()
    shutil.copyfile(source / "app.py", out / "app.py")
    shutil.copyfile(source / "uv.lock", out / "uv.lock")
    shutil.copyfile(source / "pyproject.toml", out / "pyproject.toml")
    relocate_scripts.main(str(out / "python/bin"))
    run([py, "-m", "docling.cli.tools", "models", "download", "-o", out / "models",
         "layout", "tableformer", "rapidocr"], timeout=3600)
    model_files(out / "models")
    metadata = run([py, "-B", "-c", "import importlib.metadata as m,json,sys; print(json.dumps({'pythonVersion':sys.version.split()[0],'packages':["
                    "{'name':d.metadata['Name'],'version':d.version,'license':d.metadata.get('License-Expression') "
                    "or d.metadata.get('License') or ' / '.join(c for c in d.metadata.get_all('Classifier',[]) if c.startswith('License ::')) "
                    "or '(none stated in package metadata)'} "
                    "for d in m.distributions()]}))"], capture_output=True, text=True)
    result = json.loads(metadata.stdout)
    result["packages"].sort(key=lambda row: row["name"].lower())
    for cache in sorted(out.rglob("__pycache__"), reverse=True):
        shutil.rmtree(cache)
    for cache in (out / "models").rglob(".cache"):
        shutil.rmtree(cache)
    write_json(out / "models.json", model_files(out / "models"))
    return result


def build(kind, destination):
    out = fresh_target(destination)
    space(out.parent, 12 * 1024**3 if kind == "converter" else 3 * 1024**3)
    out.mkdir()
    try:
        result = (postgres if kind == "postgres" else converter)(out)
        record = {"schema": 1, "platform": host_platform(), "kind": kind,
                  "packages": result if kind == "postgres" else result["packages"],
                  "lockSha256": sha(out / ("uv.lock" if kind == "converter" else "pixi.lock"))}
        if kind == "converter":
            record["pythonVersion"] = result["pythonVersion"]
        write_json(out / "runtime.json", record)
        if kind == "converter":
            converter_notices(out)
        files(out)
        space(out.parent)
    except BaseException:
        shutil.rmtree(out)
        raise
    print(out)


def relocate(pg):
    marker = checked_file(pg, ".prefix")
    old = marker.read_text().strip().encode()
    new = str(pg.resolve()).encode()
    require(old.startswith(b"/") and b"\0" not in old, "invalid PostgreSQL prefix")
    if old == new:
        return
    for name in files(pg):
        path = pg / name
        if path.is_symlink() or path == marker:
            continue
        data = path.read_bytes()
        if old not in data:
            continue
        if b"\0" not in data:
            patched = data.replace(old, new)
        else:
            require(len(new) <= len(old), "relocation path exceeds binary prefix capacity")
            patched = b"\0".join(part.replace(old, new).ljust(len(part), b"\0") for part in data.split(b"\0"))
        path.write_bytes(patched)
        if patched[:4] in (b"\xcf\xfa\xed\xfe", b"\xca\xfe\xba\xbe"):
            run(["codesign", "--force", "--sign", "-", path])
    marker.write_text(new.decode() + "\n")


def prove_postgres(source):
    require(source.resolve().is_relative_to(ROOT / "target"), "proof input must be a disposable target/ runtime")
    space(ROOT / "target", sum(p.stat().st_size for p in source.rglob("*") if p.is_file()))
    import socket
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 55473))
    temporary = tempfile.mkdtemp(prefix="pg-proof-", dir=ROOT / "target")
    work = Path(temporary)
    stopped = True
    try:
        pg = work / "pg"
        shutil.copytree(source, pg, symlinks=True)
        relocate(pg)
        require(checked_file(pg, ".prefix").read_text().strip() == str(pg), "relocation marker did not advance")
        data = work / "data"
        run([pg / "bin/initdb", "-D", data, "-U", "histmersion", "--auth=trust", "--locale=C", "-E", "UTF8"])
        started = False
        try:
            started = True
            stopped = False
            run([pg / "bin/pg_ctl", "-D", data, "-l", work / "postgres.log", "-w", "-t", "60", "-o",
                 "-p 55473 -c listen_addresses=127.0.0.1 -c unix_socket_directories=''", "start"], timeout=90)
            args = ["-h", "127.0.0.1", "-p", "55473", "-U", "histmersion"]
            run([pg / "bin/createdb", *args, "histmersion_bundle_test"])
            result = run([pg / "bin/psql", *args, "-d", "histmersion_bundle_test", "-v", "ON_ERROR_STOP=1", "-Atc",
                          "CREATE EXTENSION postgis; CREATE EXTENSION pg_trgm; CREATE EXTENSION btree_gist; "
                          "SELECT ST_AsText(ST_SetSRID(ST_Point(23,38),4326)); SELECT PostGIS_Full_Version();"],
                         capture_output=True, text=True)
            require("POINT(23 38)" in result.stdout and 'POSTGIS="3.6' in result.stdout, "PostGIS query failed")
            print(result.stdout)
        finally:
            if started:
                run([pg / "bin/pg_ctl", "-D", data, "-m", "fast", "-w", "-t", "60", "stop"], timeout=90)
                stopped = not (data / "postmaster.pid").exists()
            require(stopped, "test cluster did not stop cleanly")
    finally:
        if stopped:
            shutil.rmtree(work)
        else:
            print(f"shutdown failed; retained disposable runtime at {work}", file=sys.stderr)
    print("relocated PostgreSQL/PostGIS: init, query and clean shutdown passed on 55473")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=("postgres", "converter", "prove-postgres", "prove-converter"))
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    if args.action == "prove-postgres":
        prove_postgres(args.destination)
    elif args.action == "prove-converter":
        require(args.destination.resolve().is_relative_to(ROOT / "target"), "proof requires target/ runtime")
        with tempfile.TemporaryDirectory(prefix="converter-proof-", dir=ROOT / "target") as temporary:
            dest = Path(temporary) / "converter moved"
            space(dest.parent, sum(p.stat().st_size for p in args.destination.rglob("*") if p.is_file()))
            shutil.copytree(args.destination, dest, symlinks=True)
            run([dest / "python/bin/python3", "-B", ROOT / "scripts/bundle/offline_converter.py", dest], timeout=900)
    else:
        build(args.action, args.destination)


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, subprocess.SubprocessError) as error:
        sys.exit(f"runtimes: {error}")
