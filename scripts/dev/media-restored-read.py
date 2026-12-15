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
            if key in ("createdAt", "retrievedAt", "updatedAt") and isinstance(item, str):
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


def metrics(port):
    with urllib.request.urlopen(f"http://127.0.0.1:{port}/_m7_media_metrics", timeout=30) as response:
        values = [int(value) for value in response.read().decode().split(",")]
    if len(values) != 7 or any(value < 0 for value in values):
        raise ValueError("invalid SQL and service counters")
    return values


def observed(before, after):
    delta = [right - left for left, right in zip(before, after)]
    if any(value < 0 for value in delta):
        raise ValueError("SQL and service counters moved backwards")
    return {"sql_calls": delta[0], "sql_ms": delta[1] / 1_000_000, "service_calls": delta[2], "service_ms": delta[3] / 1_000_000, "decode_ms": delta[4] / 1_000_000, "handled_ms": delta[5] / 1_000_000, "response_ms": delta[6] / 1_000_000}


def differences(before, after, path="$"):
    if type(before) is not type(after):
        return [path + ":type"]
    if isinstance(before, dict):
        return [path + "." + key + ":missing" for key in sorted(before.keys() ^ after.keys())] + [item for key in sorted(before.keys() & after.keys()) for item in differences(before[key], after[key], path + "." + key)]
    if isinstance(before, list):
        return ([path + ":length"] if len(before) != len(after) else []) + [item for index, (left, right) in enumerate(zip(before, after)) for item in differences(left, right, path + f"[{index}]")]
    return [] if before == after else [path]


def retained_total(before, after, total):
    return before == {"items": [], "total": 0, "offset": 999999, "next": None} and after == {"items": [], "total": total, "offset": 999999, "next": None}


def accepted(result):
    return result["same"] and result["within_100ms"]


def compare(binary, database, master_port, next_port, samples, next_already_used=False, note_probe=False):
    load_before = os.getloadavg()
    checked = runpy.run_path(str(Path(__file__).with_name("media-restored-copy.py")))["checked_name"]
    database = checked(database)
    if samples < 20:
        raise ValueError("density measurements need at least twenty warm samples")
    if master_port == next_port or any(port < 1024 or port > 65535 or port in (5432, 55473, 55573) for port in (master_port, next_port)):
        raise ValueError("two distinct loopback HTTP ports are required")
    note_filter = "AND citekey <> 'zq_m7_restored_note'" if note_probe else ""
    query = f"""SELECT json_build_object(
      'asset_count',(SELECT count(*) FROM assets),
      'figures',(SELECT json_agg(t ORDER BY uid) FROM (
        (SELECT uid,citekey,name FROM assets WHERE citekey IS NOT NULL {note_filter} ORDER BY uid LIMIT 4)
        UNION
        (SELECT uid,citekey,name FROM assets WHERE citekey IS NOT NULL AND name LIKE 'm7-s2-oracle-%')) t),
      'pictures',(SELECT json_agg(t ORDER BY uid) FROM (
        (SELECT uid FROM assets WHERE provider IS NOT NULL ORDER BY uid LIMIT 4)
        UNION
        (SELECT DISTINCT ON (provider COLLATE "C") uid FROM assets WHERE provider IS NOT NULL ORDER BY provider COLLATE "C",uid)
        UNION
        (SELECT uid FROM assets WHERE provider IS NOT NULL AND thumb IS NULL ORDER BY uid LIMIT 1)) t),
      'providers',(SELECT json_agg(provider ORDER BY provider COLLATE "C") FROM (SELECT DISTINCT provider FROM assets WHERE provider IS NOT NULL) t),
      'licences',(SELECT json_agg(license ORDER BY license COLLATE "C") FROM (SELECT license FROM assets WHERE license IS NOT NULL GROUP BY license ORDER BY license COLLATE "C" LIMIT 4) t),
      'targets',(SELECT json_agg(t) FROM (SELECT target_type,target_id FROM media_links WHERE target_type IN ('place','event') GROUP BY target_type,target_id ORDER BY target_type COLLATE "C",target_id COLLATE "C" LIMIT 4) t),
      'links',(SELECT json_agg(t ORDER BY target_type COLLATE "C") FROM (SELECT DISTINCT ON (target_type COLLATE "C") citekey,asset_name,target_type,target_id FROM asset_links ORDER BY target_type COLLATE "C",id) t))"""
    environment = dict(os.environ)
    environment["PGOPTIONS"] = environment.get("PGOPTIONS", "") + " -c default_transaction_read_only=on"
    inputs = json.loads(subprocess.check_output([str(Path(binary) / "psql"), "--host", "127.0.0.1", "--port", "55473", "--username", "histmersion", "--dbname", database, "-X", "-At", "-v", "ON_ERROR_STOP=1", "-c", query], text=True, env=environment))
    paths = []

    def add(label, path, **parameters):
        paths.append((label, path + ("?" + urllib.parse.urlencode(parameters) if parameters else "")))

    if note_probe:
        add("note-original-body", "/api/sources/zq_m7_restored_note/view", section="body")
        add("note-original-file", "/source/zq_m7_restored_note/assets/restored-note.png")
    add("list", "/api/media")
    add("facets", "/api/media/facets")
    add("geo", "/api/media-geo")
    add("semantic-links", "/api/asset-links")
    add("missing-semantic-links", "/api/asset-links", citekey="m7missing2026_source")
    add("blank-semantic-links", "/api/asset-links", citekey=" ", asset=" ", target_type=" ", target_id=" ")
    add("picture-bookmarks", "/api/bookmarks", kind="picture")
    if inputs["links"]:
        first = inputs["links"][0]
        add("semantic-source", "/api/asset-links", citekey=first["citekey"])
        add("padded-semantic-source", "/api/asset-links", citekey=" " + first["citekey"] + " ")
        add("semantic-name", "/api/asset-links", citekey=first["citekey"], asset=first["asset_name"])
    for index, link in enumerate(inputs["links"] or []):
        add(f"semantic-target-{index}", "/api/asset-links", target_type=link["target_type"], target_id=link["target_id"])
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
    counters = metrics(next_port) if next_already_used else [0, 0, 0, 0, 0, 0, 0]
    for label, path in paths:
        before, body = read(master_port, path)
        after, next_body = read(next_port, path)
        current = metrics(next_port)
        cold_observed = observed(counters, current)
        counters = current
        changed = [key for key in ("status", "mime", "cache") if before[key] != after[key]]
        changed += differences(answer(path, before, body), answer(path, after, next_body, next_side=True))
        same = not changed
        proposed_total_correction = label == "page-999999" and changed == ["$.total"] and retained_total(answer(path, before, body), answer(path, after, next_body, next_side=True), inputs["asset_count"])
        times = {"master": [], "next": []}
        warm_observed = []
        for _ in range(samples):
            for side, port, initial in (("master", master_port, before), ("next", next_port, after)):
                metadata, _ = read(port, path)
                if any(metadata[key] != initial[key] for key in ("status", "mime", "cache", "sha256")):
                    raise ValueError(f"a repeated read changed its answer: {label} {side}")
                times[side].append(metadata["milliseconds"])
                if side == "next":
                    current = metrics(next_port)
                    warm_observed.append(observed(counters, current))
                    counters = current
        results.append({"case": label, "same": same, "proposed_total_correction": proposed_total_correction, "differences": changed[:50], "master": before, "next": after, "next_observed": {"cold": cold_observed, "warm": warm_observed}, "warm": {side: measure(values) for side, values in times.items()}})
    return {"database": database, "port": 55473, "machine": platform.machine(), "system": platform.system(), "python": platform.python_version(), "logical_cpus": os.cpu_count(), "load_at_start": load_before, "load_at_end": os.getloadavg(), "sampled_figures": len(inputs["figures"] or []), "sampled_written_figures": sum(figure["name"].startswith("m7-s2-oracle-") for figure in inputs["figures"] or []), "cases": results, "same": all(result["same"] for result in results), "matches_or_explicit_retained_total": all(result["same"] or result["proposed_total_correction"] for result in results), "within_100ms": all(result["next"]["milliseconds"] <= 100 and result["warm"]["next"]["max_ms"] <= 100 for result in results), "query_counts": "next application SQL boundary calls; excludes pool lifecycle, driver protocol and metrics requests", "cold": "first request per case after HTTP and database-session readiness; operating-system caches were not evicted", "next_previously_used": next_already_used}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--pg-bin", required=True)
    parser.add_argument("--database", required=True)
    parser.add_argument("--master-port", type=int, required=True)
    parser.add_argument("--next-port", type=int, required=True)
    parser.add_argument("--samples", type=int, default=20)
    parser.add_argument("--next-already-used", action="store_true")
    parser.add_argument("--note-probe", action="store_true")
    args = parser.parse_args()
    result = compare(args.pg_bin, args.database, args.master_port, args.next_port, args.samples, args.next_already_used, args.note_probe)
    print(json.dumps(result, indent=2, sort_keys=True))
    if not accepted(result):
        raise SystemExit(1)
