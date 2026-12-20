import argparse
import hashlib
import json
import math
import os
from pathlib import Path
import runpy
import time
import urllib.error
import urllib.parse
import urllib.request


LATENCY = runpy.run_path(str(Path(__file__).with_name("media-restored-latency.py")))
RENDITIONS = ("info.json", "full/330,/0/default.jpg", "0,0,512,512/max/0/default.png")


def selected(binary, database, largest, spread):
    if largest < 1 or spread < 2 or largest + spread > 200:
        raise ValueError("choose one to two hundred figures")
    return json.loads(LATENCY["sql"](binary, database, f"""WITH figures AS (
        SELECT citekey, name, octet_length(bytes) AS size, width, height,
          row_number() OVER (ORDER BY octet_length(bytes), citekey COLLATE "C", name COLLATE "C") AS rank,
          count(*) OVER () AS total
        FROM assets WHERE citekey IS NOT NULL AND mime IN ('image/png', 'image/jpeg', 'image/gif'))
      SELECT json_build_object(
        'population', (SELECT json_build_object(
          'figures', count(*),
          'bytes', json_build_object('p50', percentile_disc(.5) WITHIN GROUP (ORDER BY size), 'p95', percentile_disc(.95) WITHIN GROUP (ORDER BY size), 'max', max(size)),
          'pixels', json_build_object('p50', percentile_disc(.5) WITHIN GROUP (ORDER BY width::bigint * height), 'p95', percentile_disc(.95) WITHIN GROUP (ORDER BY width::bigint * height), 'max', max(width::bigint * height)))
          FROM figures),
        'figures', (SELECT coalesce(json_agg(json_build_object('citekey', citekey, 'name', name, 'bytes', size, 'width', width, 'height', height) ORDER BY size DESC, citekey COLLATE "C", name COLLATE "C"), '[]')
          FROM figures WHERE rank > total - {largest} OR (rank <= total - {largest} AND rank % greatest(1, (total - {largest}) / {spread}) = 0)))"""))


def get(port, path):
    started = time.perf_counter_ns()
    try:
        with urllib.request.urlopen(f"http://127.0.0.1:{port}{path}", timeout=120) as response:
            body, status, mime = response.read(), response.status, response.headers.get("Content-Type")
    except urllib.error.HTTPError as refused:
        body, status, mime = refused.read(), refused.code, refused.headers.get("Content-Type")
    return {"milliseconds": (time.perf_counter_ns() - started) / 1_000_000, "status": status, "mime": mime,
        "bytes": len(body), "sha256": hashlib.sha256(body).hexdigest()}


def summary(values):
    ordered = sorted(values)
    return {"samples": len(ordered), "p50": ordered[math.ceil(len(ordered) * .5) - 1],
        "p95": ordered[math.ceil(len(ordered) * .95) - 1], "max": ordered[-1],
        "p95_within_100ms": ordered[math.ceil(len(ordered) * .95) - 1] <= 100}


def measured(binary, database, port, samples, largest, spread):
    database = LATENCY["checked"](database, port, samples)
    LATENCY["require_server"](database, port)
    restored = LATENCY["restore_settings"](binary, database)
    chosen = selected(binary, database, largest, spread)
    cases = []
    for figure in chosen["figures"]:
        base = "/iiif/" + urllib.parse.quote(figure["citekey"], safe="") + "/" + urllib.parse.quote(figure["name"], safe="")
        for rendition in RENDITIONS:
            cold = get(port, base + "/" + rendition)
            warm = []
            for _ in range(samples):
                found = get(port, base + "/" + rendition)
                if any(found[field] != cold[field] for field in ("status", "mime", "sha256")):
                    raise ValueError(f"a stable IIIF read changed: {figure['citekey']}/{figure['name']} {rendition}")
                warm.append(found["milliseconds"])
            cases.append({"figure": figure, "rendition": rendition, "cold": cold, "warm": summary(warm)})
    answered = [case for case in cases if case["cold"]["status"] == 200]
    by_rendition = {rendition: {
        "answered": sum(1 for case in answered if case["rendition"] == rendition),
        "refused": sum(1 for case in cases if case["rendition"] == rendition and case["cold"]["status"] != 200),
        "cold": summary([case["cold"]["milliseconds"] for case in answered if case["rendition"] == rendition]),
        "warm_p95": summary([case["warm"]["p95"] for case in answered if case["rendition"] == rendition]),
    } for rendition in RENDITIONS}
    slow = [{"citekey": case["figure"]["citekey"], "name": case["figure"]["name"], "bytes": case["figure"]["bytes"],
        "pixels": (case["figure"]["width"] or 0) * (case["figure"]["height"] or 0), "rendition": case["rendition"],
        "cold_ms": case["cold"]["milliseconds"], "warm_p95_ms": case["warm"]["p95"]}
        for case in answered if case["cold"]["milliseconds"] > 100 or case["warm"]["p95"] > 100]
    return {"database": database, "port": 55473, "restore_settings": restored, "load": os.getloadavg(),
        "cold_scope": "first request for each figure and rendition in this process; no cache eviction",
        "population": chosen["population"], "figures": len(chosen["figures"]), "renditions": by_rendition,
        "over_100ms": slow, "cases": cases}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--pg-bin", required=True)
    parser.add_argument("--database", required=True)
    parser.add_argument("--http-port", type=int, required=True)
    parser.add_argument("--samples", type=int, default=20)
    parser.add_argument("--largest", type=int, default=20)
    parser.add_argument("--spread", type=int, default=40)
    args = parser.parse_args()
    print(json.dumps(measured(args.pg_bin, args.database, args.http_port, args.samples, args.largest, args.spread), indent=2, sort_keys=True))
