import argparse
import datetime
import hashlib
import json
import math
import os
from pathlib import Path
import platform
import re
import runpy
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request


def canonical(value):
    if isinstance(value, list):
        return [canonical(item) for item in value]
    if isinstance(value, dict):
        result = {}
        for key, item in value.items():
            if key in ("createdAt", "retrievedAt") and isinstance(item, str):
                result[key] = datetime.datetime.fromisoformat(item.replace("Z", "+00:00")).astimezone(datetime.timezone.utc).isoformat(timespec="microseconds")
            else:
                result[key] = canonical(item)
        return result
    return value


def project(path, value):
    path = path.split("?", 1)[0]

    def without(record, fields):
        if not set(fields).issubset(record):
            raise ValueError("a next record lacks its required identity or revision")
        return {key: item for key, item in record.items() if key not in fields}

    if re.fullmatch(r"/api/sources/[^/]+/assets/[^/]+/detail", path):
        return without(value, ("uid", "revision"))
    if re.fullmatch(r"/api/media/[^/]+", path) and path != "/api/media/facets":
        return without(value, ("revision",))
    if path == "/api/media":
        return dict(value, items=[without(item, ("revision",)) for item in value["items"]])
    return value


def read(port, path):
    started = time.perf_counter_ns()
    try:
        response = urllib.request.urlopen(f"http://127.0.0.1:{port}{path}", timeout=30)
    except urllib.error.HTTPError as error:
        response = error
    with response:
        body = response.read()
        return {"status": response.status, "mime": response.headers.get("Content-Type"), "cache": response.headers.get("Cache-Control"), "bytes": len(body), "sha256": hashlib.sha256(body).hexdigest(), "milliseconds": (time.perf_counter_ns() - started) / 1_000_000}, body


def answer(path, metadata, body, next_side=False):
    if metadata["mime"] and metadata["mime"].startswith("application/json"):
        value = json.loads(body)
        if metadata["status"] >= 400:
            return [problem["text"] for problem in value["problems"]]
        return canonical(project(path, value) if next_side else value)
    return body


def measure(times):
    ordered = sorted(times)
    return {"samples": len(times), "p50_ms": round(ordered[(len(times) - 1) // 2], 3), "p95_ms": round(ordered[math.ceil(len(times) * .95) - 1], 3), "max_ms": round(max(times), 3)}


def compare(binary, database, master_port, next_port, samples):
    checked = runpy.run_path(str(Path(__file__).with_name("media-restored-copy.py")))["checked_name"]
    database = checked(database)
    if samples < 20:
        raise ValueError("density measurements need at least twenty warm samples")
    if master_port == next_port or any(port < 1024 or port > 65535 for port in (master_port, next_port)):
        raise ValueError("two distinct loopback HTTP ports are required")
    query = """SELECT json_build_object(
      'figures',(SELECT json_agg(t) FROM (SELECT uid,citekey,name FROM assets WHERE citekey IS NOT NULL ORDER BY uid LIMIT 4) t),
      'pictures',(SELECT json_agg(t) FROM (SELECT uid FROM assets WHERE provider IS NOT NULL ORDER BY uid LIMIT 4) t),
      'providers',(SELECT json_agg(provider ORDER BY provider COLLATE "C") FROM (SELECT DISTINCT provider FROM assets WHERE provider IS NOT NULL) t),
      'licences',(SELECT json_agg(license ORDER BY license COLLATE "C") FROM (SELECT license FROM assets WHERE license IS NOT NULL GROUP BY license ORDER BY license COLLATE "C" LIMIT 4) t),
      'targets',(SELECT json_agg(t) FROM (SELECT target_type,target_id FROM media_links WHERE target_type IN ('place','event') GROUP BY target_type,target_id ORDER BY target_type COLLATE "C",target_id COLLATE "C" LIMIT 4) t))"""
    environment = dict(os.environ)
    environment["PGOPTIONS"] = environment.get("PGOPTIONS", "") + " -c default_transaction_read_only=on"
    inputs = json.loads(subprocess.check_output([str(Path(binary) / "psql"), "--host", "127.0.0.1", "--port", "55473", "--username", "histmersion", "--dbname", database, "-X", "-At", "-v", "ON_ERROR_STOP=1", "-c", query], text=True, env=environment))
    paths = []

    def add(label, path, **parameters):
        paths.append((label, path + ("?" + urllib.parse.urlencode(parameters) if parameters else "")))

    add("list", "/api/media")
    add("facets", "/api/media/facets")
    add("geo", "/api/media-geo")
    for index, provider in enumerate(["source", *(inputs["providers"] or [])]):
        add(f"provider-{index}", "/api/media", provider=provider)
        add(f"geo-provider-{index}", "/api/media-geo", provider=provider)
    for index, licence in enumerate(["none", *(inputs["licences"] or [])]):
        add(f"licence-{index}", "/api/media", license=licence)
    for index, target in enumerate(inputs["targets"] or []):
        add(f"target-{index}", "/api/media", **{target["target_type"]: target["target_id"]})
    for offset in (0, 1, 50, 10000, 999999):
        add(f"page-{offset}", "/api/media", limit=2, offset=offset)
    for index, text in enumerate(("%", "_", "é", "𐀀", "-", " ")):
        add(f"query-{index}", "/api/media", q=text)
    for kind in ("figure", "photo", "map", "plan", "scan"):
        add("geo-" + kind, "/api/media-geo", kind=kind)
    add("geo-dates", "/api/media-geo", **{"from": -1600, "to": -1200})
    for index, figure in enumerate(inputs["figures"] or []):
        source = urllib.parse.quote(figure["citekey"], safe="")
        name = urllib.parse.quote(figure["name"], safe="")
        add(f"figures-{index}", f"/api/sources/{source}/assets")
        add(f"detail-{index}", f"/api/sources/{source}/assets/{name}/detail")
        add(f"figure-file-{index}", f"/source/{source}/assets/{name}")
    for index, picture in enumerate([*(inputs["figures"] or []), *(inputs["pictures"] or [])]):
        uid = picture["uid"]
        add(f"show-{index}", f"/api/media/{uid}")
        add(f"file-{index}", f"/media/{uid}/file")
        add(f"thumb-{index}", f"/media/{uid}/thumb")
    add("missing-picture", "/api/media/00000000-0000-0000-0000-000000000000")
    add("malformed-picture", "/api/media/not-a-uid")
    add("old-binary-prefix", "/api/media/not-a-uid/file")
    add("missing-source", "/api/sources/m7missing2026_source/assets")
    results = []
    for label, path in paths:
        before, body = read(master_port, path)
        after, next_body = read(next_port, path)
        same = all(before[key] == after[key] for key in ("status", "mime", "cache")) and answer(path, before, body) == answer(path, after, next_body, next_side=True)
        times = {"master": [], "next": []}
        for _ in range(samples):
            for side, port, initial in (("master", master_port, before), ("next", next_port, after)):
                metadata, _ = read(port, path)
                if any(metadata[key] != initial[key] for key in ("status", "mime", "cache", "sha256")):
                    raise ValueError(f"a repeated read changed its answer: {label} {side}")
                times[side].append(metadata["milliseconds"])
        results.append({"case": label, "same": same, "master": before, "next": after, "warm": {side: measure(values) for side, values in times.items()}})
    return {"database": database, "port": 55473, "machine": platform.machine(), "system": platform.system(), "python": platform.python_version(), "cases": results, "same": all(result["same"] for result in results), "within_100ms": all(result["next"]["milliseconds"] <= 100 and result["warm"]["next"]["max_ms"] <= 100 for result in results), "query_counts": "not measured", "cold": "first request per case; operating-system caches were not evicted"}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--pg-bin", required=True)
    parser.add_argument("--database", required=True)
    parser.add_argument("--master-port", type=int, required=True)
    parser.add_argument("--next-port", type=int, required=True)
    parser.add_argument("--samples", type=int, default=20)
    args = parser.parse_args()
    result = compare(args.pg_bin, args.database, args.master_port, args.next_port, args.samples)
    print(json.dumps(result, indent=2, sort_keys=True))
    if not result["same"] or not result["within_100ms"]:
        raise SystemExit(1)
