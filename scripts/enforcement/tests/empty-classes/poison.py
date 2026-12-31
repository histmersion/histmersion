"""Point every packed directory a disk cache's results name at an empty packed directory (#860 repro).

usage: poison.py <cache directory>   prints how many references it rewrote
"""

import hashlib
import json
from pathlib import Path
import sys
import zipfile

MANIFEST = "sbtdir_manifest.json"


def empty_packed_directory(scratch):
    with zipfile.ZipFile(scratch, "w") as archive:
        archive.writestr(MANIFEST, json.dumps({"version": "0.1.0", "outputFiles": []}))
    data = scratch.read_bytes()
    scratch.unlink()
    return data


def main(cache):
    data = empty_packed_directory(cache / "empty.zip")
    digest = f"sha256-{hashlib.sha256(data).hexdigest()}/{len(data)}"
    (cache / "cas" / digest.replace("/", "-")).write_bytes(data)
    rewritten = 0
    for entry in sorted((cache / "ac").iterdir()):
        result = json.loads(entry.read_text())
        outputs = result.get("outputFiles", [])
        poisoned = [f"{output.partition('>')[0]}>{digest}" if output.partition(">")[0].endswith("classes.sbtdir.zip")
                    else output for output in outputs]
        if poisoned != outputs:
            result["outputFiles"] = poisoned
            entry.write_text(json.dumps(result, separators=(",", ":")))
            rewritten += 1
    print(rewritten)
    return 0


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print(__doc__, file=sys.stderr)
        sys.exit(2)
    sys.exit(main(Path(sys.argv[1])))
