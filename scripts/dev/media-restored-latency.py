import argparse
import json
import math
import os
from pathlib import Path
import runpy
import subprocess
import threading
import time
import urllib.error
import urllib.parse
import urllib.request


ROOT = Path(__file__).resolve().parents[2]
CARDS = runpy.run_path(str(Path(__file__).with_name("media-restored-cards.py")))
READ = CARDS["READ"]


def checked(database, port, samples):
    name = runpy.run_path(str(Path(__file__).with_name("media-restored-copy.py")))["checked_name"](database)
    if port < 1024 or port > 65535 or port in (5432, 55473, 55573):
        raise ValueError("a loopback HTTP port is required")
    if samples < 20 or samples > 1000:
        raise ValueError("use twenty to one thousand samples")
    return name


def sql(binary, database, statement):
    database = runpy.run_path(str(Path(__file__).with_name("media-restored-copy.py")))["checked_name"](database)
    environment = dict(os.environ)
    environment["PGOPTIONS"] = environment.get("PGOPTIONS", "") + " -c default_transaction_read_only=on -c timezone=UTC"
    return subprocess.check_output([str(Path(binary) / "psql"), "-h", "127.0.0.1", "-p", "55473", "-U", "histmersion", "-d", database, "-X", "-At", "-v", "ON_ERROR_STOP=1", "-c", statement], text=True, env=environment).strip()


def require_server(database, port):
    with urllib.request.urlopen(f"http://127.0.0.1:{port}/_m7_media_database", timeout=30) as response:
        if response.read().decode() != database:
            raise ValueError("HTTP and SQL must use the same restored copy")


def restore_settings(binary, database):
    settings = json.loads(sql(binary, database, "SELECT json_build_object('random_page_cost',current_setting('random_page_cost'),'plan_cache_mode',current_setting('plan_cache_mode'))"))
    if settings != {"random_page_cost": "1.1", "plan_cache_mode": "force_custom_plan"}:
        raise ValueError("the copy must complete production restore finalization before measurement: " + json.dumps(settings, sort_keys=True))
    return settings


def inputs(binary, database):
    return json.loads(sql(binary, database, """SELECT json_build_object(
      'place', (SELECT coalesce(json_agg(target_id ORDER BY n DESC, target_id COLLATE "C"), '[]') FROM
        (SELECT target_id, count(*) n FROM media_links m JOIN places p ON p.id=m.target_id WHERE target_type='place' GROUP BY target_id ORDER BY n DESC, target_id COLLATE "C" LIMIT 20) p),
      'event', (SELECT coalesce(json_agg(target_id ORDER BY n DESC, target_id COLLATE "C"), '[]') FROM
        (SELECT target_id, count(*) n FROM media_links m JOIN events e ON e.id=m.target_id WHERE target_type='event' GROUP BY target_id ORDER BY n DESC, target_id COLLATE "C" LIMIT 20) e),
      'source', (SELECT coalesce(json_agg(target_id ORDER BY n DESC, target_id COLLATE "C"), '[]') FROM
        (SELECT target_id, count(*) n FROM media_links m JOIN sources s ON s.citekey=m.target_id WHERE target_type='source' GROUP BY target_id ORDER BY n DESC, target_id COLLATE "C" LIMIT 20) s),
      'dense', (SELECT coalesce(json_agg(t ORDER BY n DESC, lon, lat), '[]') FROM
        (SELECT (array_agg(ST_X(ST_PointOnSurface(geom)) ORDER BY uid))[1] lon, (array_agg(ST_Y(ST_PointOnSurface(geom)) ORDER BY uid))[1] lat, count(*) n FROM assets WHERE geom IS NOT NULL GROUP BY floor(ST_X(ST_PointOnSurface(geom))*2),floor(ST_Y(ST_PointOnSurface(geom))*2) ORDER BY n DESC,lon,lat LIMIT 3) t),
      'providers', (SELECT coalesce(json_agg(provider ORDER BY provider COLLATE "C"), '[]') FROM (SELECT DISTINCT provider FROM assets WHERE provider IS NOT NULL) p),
      'licences', (SELECT coalesce(json_agg(license ORDER BY license COLLATE "C"), '[]') FROM (SELECT license FROM assets WHERE license IS NOT NULL GROUP BY license ORDER BY license COLLATE "C" LIMIT 3) l))"""))


def group(label):
    return "tiles" if label.startswith("tile-") else "-".join(label.split("-")[:2])


def summarized(cases):
    def measured(values):
        result = READ["measure"](values)
        result["p95_within_100ms"] = sorted(values)[math.ceil(len(values) * .95) - 1] <= 100
        return result
    kinds = sorted({group(case["case"]) for case in cases})
    return {kind: {
        "cold": measured([case["cold"]["milliseconds"] for case in cases if group(case["case"]) == kind]),
        "warm": measured([value for case in cases if group(case["case"]) == kind for value in case["warm_samples"]]),
    } for kind in kinds}


def query_sites(port):
    with urllib.request.urlopen(f"http://127.0.0.1:{port}/_m7_media_queries", timeout=30) as response:
        rows = response.read().decode().splitlines()
    result = []
    for row in rows:
        site, count, total, maximum = row.split("\t")
        count, total, maximum = int(count), int(total), int(maximum)
        if count <= 0 or total < maximum or maximum < 0:
            raise ValueError("invalid SQL-site counters")
        result.append({"site": site, "calls": count, "total_ms": total / 1_000_000, "max_ms": maximum / 1_000_000})
    return result


def accepted(result):
    return result["fresh_process"] and result["cold_p95_within_100ms"] and result["warm_p95_within_100ms"]


def audit_unchanged(found, expected, stable=True):
    if not stable:
        found = {name: {key: value for key, value in table.items() if name != "assets" or key != "sha256"} for name, table in found.items()}
        expected = {name: {key: value for key, value in table.items() if name != "assets" or key != "sha256"} for name, table in expected.items()}
    return found == expected


def benchmark(binary, database, port, samples, first=True):
    database = checked(database, port, samples)
    require_server(database, port)
    restored = restore_settings(binary, database)
    selected = inputs(binary, database)
    if any(len(selected[kind]) < 20 for kind in ("place", "event", "source")):
        raise ValueError("each card kind needs twenty distinct restored targets")
    previous = READ["metrics"](port)
    if first and previous[0] != 0:
        raise ValueError("cold measurements require a fresh process with no earlier SQL reads")
    cases = []
    for label, path in CARDS["paths"](selected):
        cold, _ = CARDS["read"](port, path)
        current = READ["metrics"](port)
        observed = READ["observed"](previous, current)
        if cold["status"] != 200:
            raise ValueError(f"restored case {label} returned {cold['status']}")
        times = []
        for _ in range(samples):
            found, _ = CARDS["read"](port, path)
            if any(found[field] != cold[field] for field in ("status", "mime", "etag", "sha256")):
                raise ValueError(f"a stable restored read changed: {label}")
            times.append(found["milliseconds"])
        previous = READ["metrics"](port)
        cases.append({"case": label, "cold": cold, "observed": observed, "warm_samples": times})
    summary = summarized(cases)
    return {"database": database, "port": 55473, "fresh_process": first, "restore_settings": restored,
        "cold_scope": "first request for each distinct case after HTTP and database-session readiness; no application reads or cache eviction before the fresh run",
        "load": os.getloadavg(), "summary": summary, "cases": cases, "sql_sites": query_sites(port),
        "cold_p95_within_100ms": all(value["cold"]["p95_within_100ms"] for value in summary.values()),
        "warm_p95_within_100ms": all(value["warm"]["p95_within_100ms"] for value in summary.values())}


def send(port, method, path, body):
    request = urllib.request.Request(f"http://127.0.0.1:{port}{path}", data=json.dumps(body).encode(), method=method, headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=30) as response:
        if response.status != 200:
            raise ValueError("a latency probe write failed")
        return json.loads(response.read())


def concurrent(port, paths, work, overlapping=None):
    stopped = threading.Event()
    times = {label: [] for label in paths}
    errors = []
    statuses = set()
    tags = set()
    overlap_times = {label: [] for label in paths}

    def observe():
        try:
            while not stopped.is_set():
                for label, path in paths.items():
                    overlap = overlapping is not None and overlapping()
                    result, _ = CARDS["read"](port, path)
                    times[label].append(result["milliseconds"])
                    if overlap and overlapping():
                        overlap_times[label].append(result["milliseconds"])
                    statuses.add(result["status"])
                    if label == "tile":
                        tags.add(result["etag"])
        except Exception as error:
            errors.append(type(error).__name__)

    reader = threading.Thread(target=observe)
    reader.start()
    try:
        result = work()
    finally:
        stopped.set()
        reader.join(timeout=35)
    if reader.is_alive():
        raise TimeoutError("the concurrent reader did not finish")
    if errors or statuses != {200}:
        raise ValueError("the concurrent reader returned errors or non-200 statuses")
    return {"reads": {label: READ["measure"](values) for label, values in times.items() if values},
        "overlap_reads": {label: READ["measure"](values) for label, values in overlap_times.items() if values},
        "read_statuses": sorted(statuses), "media_tags": len(tags), "work": result}


def stress(binary, database, port, samples, audits=20):
    database = checked(database, port, samples)
    if audits < 1 or audits > 20:
        raise ValueError("use one to twenty full hash audits")
    require_server(database, port)
    restored = restore_settings(binary, database)
    selected = inputs(binary, database)
    key = selected["place"][0]
    paths = {"tile": "/api/tiles/media/0/0/0", "hover": "/api/places/" + urllib.parse.quote(key, safe="") + "?counts=true"}
    asset = json.loads(sql(binary, database, "SELECT json_build_object('source',citekey,'name',name,'bytes',octet_length(bytes)) FROM assets WHERE citekey IS NOT NULL ORDER BY octet_length(bytes) DESC, uid LIMIT 1"))
    path = "/api/sources/" + urllib.parse.quote(asset["source"], safe="") + "/assets/" + urllib.parse.quote(asset["name"], safe="")
    original = json.loads(CARDS["read"](port, path + "/detail")[1])
    before = CARDS["read"](port, paths["tile"])[0]

    def writes():
        revision = json.loads(CARDS["read"](port, path + "/detail")[1])["revision"]
        times = []
        for number in range(samples):
            started = time.perf_counter_ns()
            found = send(port, "PATCH", path, {"revision": revision, "caption": f"M7 latency probe {number}"})
            times.append((time.perf_counter_ns() - started) / 1_000_000)
            revision = found["revision"]
        restored = send(port, "PATCH", path, {"revision": revision, "caption": original.get("caption")})
        if restored["sha256"] != original["sha256"] or restored.get("caption") != original.get("caption"):
            raise ValueError("the metadata probe did not preserve the original bytes and caption")
        return {"metadata_patches": samples + 1, "original_bytes_and_caption_preserved": True,
            "source_bytes": asset["bytes"], "latency": READ["measure"](times)}

    write_run = concurrent(port, paths, writes)
    after = CARDS["read"](port, paths["tile"])[0]
    if before["etag"] == after["etag"]:
        raise ValueError("media writes did not invalidate the restored world tile")
    fingerprint = runpy.run_path(str(Path(__file__).with_name("media-restored-fingerprint.py")))["fingerprint"]
    def audited(stable=True):
        started = time.monotonic()
        first = fingerprint(binary, database)
        for _ in range(audits - 1):
            found = fingerprint(binary, database)["tables"]
            if not audit_unchanged(found, first["tables"], stable=stable):
                raise ValueError("an audit-only phase changed the media rows or bytes")
        return {"audits": audits, "elapsed_seconds": round(time.monotonic() - started, 3), "tables": first["tables"]}
    audit_run = concurrent(port, paths, audited)
    writing = threading.Event()
    auditing = threading.Event()
    def combined():
        result = {}
        failures = []
        def audit():
            auditing.set()
            try:
                result["audit"] = audited(stable=False)
            except Exception as error:
                failures.append(type(error).__name__)
            finally:
                auditing.clear()
        worker = threading.Thread(target=audit)
        worker.start()
        writing.set()
        try:
            result["writes"] = writes()
        finally:
            writing.clear()
            worker.join(timeout=600)
        if worker.is_alive() or failures:
            raise RuntimeError("the overlapping hash audit failed or timed out")
        return result
    combined_run = concurrent(port, paths, combined, lambda: writing.is_set() and auditing.is_set())
    if any(combined_run["overlap_reads"].get(label, {}).get("samples", 0) < 20 for label in paths):
        raise ValueError("the overlapping write/audit phase needs twenty reads per endpoint")
    return {"database": database, "port": 55473, "restore_settings": restored, "writes_only": write_run, "full_hash_audit_only": audit_run,
        "overlapping_writes_and_audits": combined_run, "tile_invalidated": True,
        "scope": "one restored copy; separate metadata-write and full media row/byte hash-audit phases, followed by both together; overlap samples span both active workers"}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--pg-bin", required=True)
    parser.add_argument("--database", required=True)
    parser.add_argument("--http-port", type=int, required=True)
    parser.add_argument("--samples", type=int, default=20)
    parser.add_argument("--stress", action="store_true")
    parser.add_argument("--audits", type=int, default=20)
    parser.add_argument("--already-used", action="store_true")
    args = parser.parse_args()
    result = stress(args.pg_bin, args.database, args.http_port, args.samples, args.audits) if args.stress else benchmark(args.pg_bin, args.database, args.http_port, args.samples, first=not args.already_used)
    print(json.dumps(result, indent=2, sort_keys=True))
    if not args.stress and not accepted(result):
        raise SystemExit(1)
