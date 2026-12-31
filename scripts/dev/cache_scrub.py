"""Delete sbt disk-cache results that would restore an empty packed directory (#860).

An sbt 2 disk cache holds action results under ac/ and their blobs under cas/. A compile result whose
classes.sbtdir.zip holds no file but its sbtdir_manifest.json, and whose manifest lists no file, empties
the classes directory it is restored into. This finds those results and deletes them, so the task runs
again. Blobs stay: sbt never serves a blob that no result names. Needs no JVM. The cache directory defaults to
sbt's shared cache of this user; a checkout's own is its target/sbt-cache.
"""

import argparse
import json
from pathlib import Path
import platform
import sys
import zipfile

PACKED_DIRECTORY = ".sbtdir.zip"
MANIFEST = "sbtdir_manifest.json"


def default_cache(system, home):
    if system == "Darwin":
        return home / "Library/Caches/sbt/v2"
    return home / ".cache/sbt/v2"


def blob_name(reference):
    _, _, digest = reference.partition(">")
    return digest.replace("/", "-") if digest else None


def packed_directories(result):
    outputs = result.get("outputFiles", []) if isinstance(result, dict) else []
    return [output for output in outputs
            if isinstance(output, str) and output.partition(">")[0].endswith(PACKED_DIRECTORY)]


def empty_manifest(text):
    try:
        manifest = json.loads(text)
    except ValueError:
        return False
    return isinstance(manifest, dict) and manifest.get("outputFiles") == []


def empty_packed_directory(names, manifest_text):
    return names == [MANIFEST] and empty_manifest(manifest_text)


def packs_nothing(blob):
    try:
        with zipfile.ZipFile(blob) as archive:
            names = [name for name in archive.namelist() if not name.endswith("/")]
            if MANIFEST not in names:
                return False
            return empty_packed_directory(names, archive.read(MANIFEST).decode("utf-8"))
    except (OSError, zipfile.BadZipFile, UnicodeDecodeError):
        return False


def poisoned(entry, cas):
    try:
        result = json.loads(entry.read_text())
    except (OSError, ValueError):
        return False
    for reference in packed_directories(result):
        name = blob_name(reference)
        if name and (cas / name).is_file() and packs_nothing(cas / name):
            return True
    return False


def scrub(cache, dry_run):
    ac, cas = cache / "ac", cache / "cas"
    if not ac.is_dir() or not cas.is_dir():
        raise ValueError(f"not an sbt disk cache (no ac/ and cas/): {cache}")
    found = sorted(entry for entry in ac.iterdir() if entry.is_file() and poisoned(entry, cas))
    if not dry_run:
        for entry in found:
            entry.unlink(missing_ok=True)
    return found


def main(arguments):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--dry-run", action="store_true", help="list the results, delete nothing")
    parser.add_argument("cache", nargs="?", type=Path, default=default_cache(platform.system(), Path.home()))
    options = parser.parse_args(arguments)
    try:
        found = scrub(options.cache, options.dry_run)
    except ValueError as error:
        print(error, file=sys.stderr)
        return 2
    verb = "would delete" if options.dry_run else "deleted"
    for entry in found:
        print(f"{verb} {entry}")
    print(f"{verb} {len(found)} result(s) restoring an empty packed directory in {options.cache}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
