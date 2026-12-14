#!/usr/bin/env python3
import argparse
import concurrent.futures
import hashlib
import json
from pathlib import Path
import subprocess
import urllib.error
import urllib.request


MASTER = "411ba5c21f77bb722d9e4423279904fb4d9ef256"
ROOT = Path(__file__).resolve().parents[2]
MODULE = ROOT / "modules/plugins/media/src/test"
NAMES = (
    "aic-search cma-search commons-depicts eu-record eu-search-orkney eu-search "
    "imageinfo loc-item loc-search met-object met-search oc-media "
    "oc-search-domuztepe oc-search pleiades-place si-search wbgetentities wd-depicted-by"
).split()
PUBLIC = {
    "wikidata": "https://www.wikidata.org/w/api.php?action=wbgetentities&format=json&formatversion=2&props=claims&ids=Q132564",
    "depicts": "https://commons.wikimedia.org/w/api.php?action=query&format=json&formatversion=2&list=search&srnamespace=6&srlimit=1&srsearch=haswbstatement%3AP180%3DQ203729&maxlag=5",
    "met": "https://collectionapi.metmuseum.org/public/collection/v1/objects/252448",
    "cleveland": "https://openaccess-api.clevelandart.org/api/artworks/?q=Mycenae&cc0=1&has_image=1&limit=1",
    "aic": "https://api.artic.edu/api/v1/artworks/search?q=Mycenae&limit=1&fields=id,title,is_public_domain,image_id,place_of_origin,date_start,date_end,artist_title,credit_line",
    "loc": "https://www.loc.gov/maps/?q=Mycenae&fo=json&c=1&fa=partof%3Ageography+and+map+division",
    "pleiades": "https://pleiades.stoa.org/places/570491/json",
    "opencontext": "https://opencontext.org/query/.json?type=media&cat=oc-gen-image&q=Petra&rows=1&attributes=dc-terms-license%2Cdc-terms-spatial%2Cdc-terms-creator%2Cdc-terms-subject&add-attribute-uris=1&response=metadata%2Curi-meta",
}


def oracle():
    directory = MODULE / "resources/media"
    directory.mkdir(parents=True, exist_ok=True)
    hashes = {}
    for name in NAMES:
        path = f"modules/server/src/test/resources/media/{name}.json"
        body = subprocess.check_output(["git", "show", f"{MASTER}:{path}"], cwd=ROOT)
        (directory / f"{name}.json").write_bytes(body)
        hashes[name] = hashlib.sha256(body).hexdigest()
    traffic = subprocess.check_output([
        "git", "show", f"{MASTER}:modules/server/src/test/resources/traffic/media.txt"
    ], cwd=ROOT)
    (directory / "traffic.txt").write_bytes(traffic)
    hashes["traffic"] = hashlib.sha256(traffic).hexdigest()
    (directory / "provenance.json").write_text(json.dumps({
        "master": MASTER, "purpose": "Unchanged master oracle inputs; not live recordings", "sha256": hashes
    }, indent=2) + "\n")
    print(f"Imported {len(NAMES)} unchanged master JSON inputs and traffic answer", flush=True)


def record(entry):
    name, url = entry
    request = urllib.request.Request(url, headers={
        "User-Agent": "Histmersion (+https://github.com/histmersion/histmersion)",
        "Accept": "application/json",
    })
    try:
        try:
            answer = urllib.request.urlopen(request, timeout=30)
        except urllib.error.HTTPError as error:
            answer = error
        with answer:
            status, body = answer.code, answer.read()
    except (OSError, urllib.error.URLError) as error:
        print(f"{name}: transport failed: {error}", flush=True)
        return False
    directory = MODULE / f"recordings/{name}"
    directory.mkdir(parents=True, exist_ok=True)
    (directory / "001.json").write_text(json.dumps({
        "verb": "GET", "url": url, "status": status, "headers": []
    }, separators=(",", ":")) + "\n")
    (directory / "001.body").write_bytes(body)
    print(f"{name}: HTTP {status}, {len(body)} bytes, SHA-256 {hashlib.sha256(body).hexdigest()}", flush=True)
    return True


def main():
    parser = argparse.ArgumentParser(description="Import pinned oracle inputs or record keyless public media answers")
    parser.add_argument("action", choices=("oracle", "record"))
    args = parser.parse_args()
    if args.action == "oracle":
        oracle()
    else:
        with concurrent.futures.ThreadPoolExecutor(max_workers=4) as executor:
            answers = list(executor.map(record, PUBLIC.items()))
        if not all(answers):
            raise SystemExit(1)


if __name__ == "__main__":
    main()
