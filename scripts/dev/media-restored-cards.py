import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import runpy
import subprocess
import threading
import types
import urllib.error
import urllib.parse
import urllib.request


ROOT = Path(__file__).resolve().parents[2]
READ = runpy.run_path(str(Path(__file__).with_name("media-restored-read.py")))
TILES = runpy.run_path(str(Path(__file__).with_name("tiles-read-equivalence.py")))


def read(port, path, tag=None):
    import time
    started = time.perf_counter_ns()
    request = urllib.request.Request(f"http://127.0.0.1:{port}{path}", headers={"If-None-Match": tag} if tag else {})
    try:
        response = urllib.request.urlopen(request, timeout=30)
    except urllib.error.HTTPError as error:
        response = error
    with response:
        body = response.read()
        return {"status": response.status, "mime": response.headers.get("Content-Type"), "cache": response.headers.get("Cache-Control"), "etag": response.headers.get("ETag"), "bytes": len(body), "sha256": hashlib.sha256(body).hexdigest(), "milliseconds": (time.perf_counter_ns() - started) / 1_000_000}, body


def card(path, body):
    value = json.loads(body)
    return value["illustration" if path.startswith("/api/sources/") else "media"]


def paths(inputs):
    result = []
    for kind, plural in (("place", "places"), ("event", "events"), ("source", "sources")):
        for index, key in enumerate(inputs[kind]):
            result.append((f"{kind}-card-{index}", f"/api/{plural}/" + urllib.parse.quote(key, safe="")))
            if kind == "place":
                result.append((f"{kind}-hover-{index}", f"/api/{plural}/" + urllib.parse.quote(key, safe="") + "?counts=true"))
    coordinates = {(0, 0, 0), (2, 0, 0), (11, 0, 0)}
    for point in inputs["dense"]:
        for zoom in (2, 4, 8, 11):
            coordinates.add(TILES["coordinate"](point["lon"], point["lat"], zoom))
    filters = [{}, {"from": -1600, "to": -1200}, {"from": -1600}, {"to": -1200}]
    filters += [{"kind": kind} for kind in ("photo", "map", "plan", "figure", "scan")]
    filters += [{"provider": provider} for provider in ["source", *inputs["providers"]]]
    filters += [{"license": licence} for licence in ["none", *inputs["licences"]]]
    for index, coordinate in enumerate(sorted(coordinates)):
        tile = "/api/tiles/media/" + "/".join(map(str, coordinate))
        result.append((f"tile-{index}", tile))
        if coordinate[0] in (0, 8):
            result.extend((f"tile-{index}-filter-{j}", tile + "?" + urllib.parse.urlencode(parameters)) for j, parameters in enumerate(filters[1:]))
    return result


def compare(args, checker):
    load_at_start = os.getloadavg()
    checked = runpy.run_path(str(Path(__file__).with_name("media-restored-copy.py")))["checked_name"]
    database = checked(args.database)
    if args.samples < 20:
        raise ValueError("restored card and tile measurements need twenty warm samples")
    if args.master_port == args.next_port or any(port < 1024 or port > 65535 or port in (5432, 55473, 55573) for port in (args.master_port, args.next_port)):
        raise ValueError("two distinct loopback HTTP ports are required")
    statement = """SELECT json_build_object(
      'place', (SELECT coalesce(json_agg(target_id ORDER BY n DESC, target_id COLLATE "C"), '[]') FROM
        (SELECT target_id, count(*) n FROM media_links m JOIN places p ON p.id=m.target_id WHERE target_type='place' GROUP BY target_id ORDER BY n DESC, target_id COLLATE "C" LIMIT 5) p),
      'event', (SELECT coalesce(json_agg(target_id ORDER BY n DESC, target_id COLLATE "C"), '[]') FROM
        (SELECT target_id, count(*) n FROM media_links m JOIN events e ON e.id=m.target_id WHERE target_type='event' GROUP BY target_id ORDER BY n DESC, target_id COLLATE "C" LIMIT 5) e),
      'source', (SELECT coalesce(json_agg(target_id ORDER BY n DESC, target_id COLLATE "C"), '[]') FROM
        (SELECT target_id, count(*) n FROM media_links m JOIN sources s ON s.citekey=m.target_id WHERE target_type='source' GROUP BY target_id ORDER BY n DESC, target_id COLLATE "C" LIMIT 5) s),
      'dense', (SELECT coalesce(json_agg(t ORDER BY n DESC, lon, lat), '[]') FROM
        (SELECT (array_agg(ST_X(ST_PointOnSurface(geom)) ORDER BY uid))[1] lon, (array_agg(ST_Y(ST_PointOnSurface(geom)) ORDER BY uid))[1] lat, count(*) n FROM assets WHERE geom IS NOT NULL GROUP BY floor(ST_X(ST_PointOnSurface(geom))*2),floor(ST_Y(ST_PointOnSurface(geom))*2) ORDER BY n DESC,lon,lat LIMIT 3) t),
      'providers', (SELECT coalesce(json_agg(provider ORDER BY provider COLLATE "C"), '[]') FROM (SELECT DISTINCT provider FROM assets WHERE provider IS NOT NULL) p),
      'licences', (SELECT coalesce(json_agg(license ORDER BY license COLLATE "C"), '[]') FROM (SELECT license FROM assets WHERE license IS NOT NULL GROUP BY license ORDER BY license COLLATE "C" LIMIT 3) l))"""
    environment = dict(os.environ)
    environment["PGOPTIONS"] = environment.get("PGOPTIONS", "") + " -c default_transaction_read_only=on"
    inputs = json.loads(subprocess.check_output([str(Path(args.pg_bin) / "psql"), "--host", "127.0.0.1", "--port", "55473", "--username", "histmersion", "--dbname", database, "-X", "-At", "-v", "ON_ERROR_STOP=1", "-c", statement], text=True, env=environment))
    results = []
    counters = READ["metrics"](args.next_port)
    for label, path in paths(inputs):
        before, body = read(args.master_port, path)
        after, next_body = read(args.next_port, path)
        current = READ["metrics"](args.next_port)
        observation = READ["observed"](counters, current)
        counters = current
        changes = [field for field in ("status", "mime", "cache", "etag") if before[field] != after[field]]
        order_only = False
        if path.startswith("/api/tiles/") and before["status"] == after["status"] == 200:
            if body != next_body:
                order_only = TILES["checked_order"](checker, body, next_body, 30, path.split("?", 1)[0])
                if not order_only:
                    changes.append("tile-fields-or-order")
        elif before["status"] == after["status"] == 200:
            changes += READ["differences"](card(path, body), card(path, next_body))
        else:
            changes += READ["differences"](READ["answer"](path, before, body), READ["answer"](path, after, next_body))
        conditional = None
        if after["etag"]:
            left, _ = read(args.master_port, path, before["etag"])
            right, _ = read(args.next_port, path, after["etag"])
            conditional = {"master": left["status"], "next": right["status"]}
            if left["status"] != 304 or right["status"] != 304 or left["etag"] != right["etag"]:
                changes.append("conditional")
        warm = {"master": [], "next": []}
        observations = []
        counters = READ["metrics"](args.next_port)
        for _ in range(args.samples):
            for side, port, initial in (("master", args.master_port, before), ("next", args.next_port, after)):
                metadata, _ = read(port, path)
                if any(metadata[field] != initial[field] for field in ("status", "mime", "cache", "etag", "sha256")):
                    raise ValueError(f"a repeated card or tile changed: {label} {side}")
                warm[side].append(metadata["milliseconds"])
                if side == "next":
                    current = READ["metrics"](port)
                    observations.append(READ["observed"](counters, current))
                    counters = current
        results.append({"case": label, "same": not changes, "differences": changes, "approved_order_only": order_only, "master": before, "next": after, "conditional": conditional, "next_observed": {"cold": observation, "warm": observations}, "warm": {side: READ["measure"](values) for side, values in warm.items()}})
    return {"database": database, "port": 55473, "machine": platform.machine(), "system": platform.system(), "logical_cpus": os.cpu_count(), "load_at_start": load_at_start, "load_at_end": os.getloadavg(), "sampled_cards": {kind: len(inputs[kind]) for kind in ("place", "event", "source")}, "dense_cell_counts": [point["n"] for point in inputs["dense"]], "cases": results, "same": all(result["same"] for result in results), "within_100ms": all(result["next"]["milliseconds"] <= 100 and result["warm"]["next"]["max_ms"] <= 100 for result in results), "cold": "first request per case after HTTP and database-session readiness; operating-system caches were not evicted"}


def mutations(args):
    tool = runpy.run_path(str(Path(__file__).with_name("media-restored-write.py")))
    checked = runpy.run_path(str(Path(__file__).with_name("media-restored-copy.py")))["checked_name"]
    database = checked(args.database)
    if not args.next_database:
        raise ValueError("a concurrent proof requires --next-database")
    next_database = checked(args.next_database)
    if database == next_database or args.master_port == args.next_port or any(port < 1024 or port > 65535 or port in (5432, 55473, 55573) for port in (args.master_port, args.next_port)):
        raise ValueError("a concurrent proof requires two independent scratch copies and servers")
    binary = Path(args.pg_bin) / "psql"
    key = subprocess.check_output([str(binary), "-h", "127.0.0.1", "-p", "55473", "-U", "histmersion", "-d", database, "-X", "-At", "-v", "ON_ERROR_STOP=1", "-c", "SELECT target_id FROM media_links m JOIN places p ON p.id=m.target_id WHERE target_type='place' GROUP BY target_id ORDER BY count(*) DESC,target_id COLLATE \"C\" LIMIT 1"], text=True).strip()
    if not key:
        raise ValueError("a concurrent hover proof needs a populated restored place")
    paths = {"tile": "/api/tiles/media/0/0/0", "hover": "/api/places/" + urllib.parse.quote(key, safe="") + "?counts=true"}
    before = {side: read(port, paths["tile"])[0] for side, port in (("master", args.master_port), ("next", args.next_port))}
    finished = threading.Event()
    times = {label: [] for label in paths}
    statuses = set()
    tags = set()
    errors = []

    def observe():
        try:
            while not finished.is_set():
                for label, path in paths.items():
                    metadata, _ = read(args.next_port, path)
                    times[label].append(metadata["milliseconds"])
                    statuses.add(metadata["status"])
                    if label == "tile":
                        tags.add(metadata["etag"])
        except Exception as error:
            errors.append(type(error).__name__ + ": " + str(error))

    reader = threading.Thread(target=observe)
    reader.start()
    writes = None
    write_error = None
    try:
        writes = tool["replay"](args.pg_bin, database, next_database, args.master_port, args.next_port)
    except Exception as error:
        write_error = type(error).__name__ + ": " + str(error)
    finally:
        finished.set()
        reader.join(timeout=35)
    if reader.is_alive():
        raise TimeoutError("the concurrent read did not finish")
    after = {side: read(port, paths["tile"])[0] for side, port in (("master", args.master_port), ("next", args.next_port))}
    invalidated = all(before[side]["etag"] != after[side]["etag"] and before[side]["sha256"] != after[side]["sha256"] for side in before)
    return {"port": 55473, "writes": writes, "write_error": write_error, "read_errors": errors, "read_statuses": sorted(statuses), "media_tags_observed": len(tags), "both_tiles_invalidated": invalidated, "concurrent": {label: READ["measure"](values) for label, values in times.items() if values}, "same": writes is not None and writes["same"] and not errors and statuses == {200} and invalidated, "within_100ms": all(values and max(values) <= 100 for values in times.values()), "scope": "original source-figure upload and patch sequence with concurrent restored map and populated place-hover reads; production provider import remains held on Kindlings"}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--pg-bin", required=True)
    parser.add_argument("--database", required=True)
    parser.add_argument("--master-port", type=int, required=True)
    parser.add_argument("--next-port", type=int, required=True)
    parser.add_argument("--samples", type=int, default=20)
    parser.add_argument("--mutations", action="store_true")
    parser.add_argument("--next-database")
    parser.add_argument("--classpath-file", type=Path, required=True)
    parser.add_argument("--java", type=Path, required=True)
    parser.add_argument("--coursier-cache", type=Path, required=True)
    args = parser.parse_args()
    if args.mutations:
        result = mutations(args)
    else:
        context = types.SimpleNamespace(root=ROOT, args=args)
        classpath = TILES["events"].Equivalence.runtime_classpath(context, args.classpath_file)
        with subprocess.Popen([str(args.java), "-Xmx512m", "-cp", classpath, "com.histmersion.server.liveTileOrder"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, bufsize=1) as checker:
            try:
                result = compare(args, checker)
            finally:
                checker.stdin.close()
                checker.wait(timeout=10)
    print(json.dumps(result, indent=2, sort_keys=True))
    if not READ["accepted"](result):
        raise SystemExit(1)
