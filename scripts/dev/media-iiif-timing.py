import argparse
import base64
import hashlib
import http.client
import json
import math
from pathlib import Path
import random
import re
import selectors
import struct
import subprocess
import time
import zlib


def png(width, height):
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

    noise = random.Random(731).randbytes(65536)
    rows = bytearray()
    for y in range(height):
        rows.append(0)
        for x in range(width):
            value = noise[(x + y * 257) % len(noise)] // 64 * 64
            rows.extend(((x // 8 + value // 8) % 256, (y // 8 + value // 8) % 256, value))
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(rows, 6)) + chunk(b"IEND", b"")


def measure(port, samples):
    client = http.client.HTTPConnection("127.0.0.1", port, timeout=60)

    def send(method, path, body=None):
        started = time.perf_counter_ns()
        client.request(method, path, body=body, headers={"Content-Type": "application/json"})
        response = client.getresponse()
        content = response.read()
        elapsed = (time.perf_counter_ns() - started) / 1000000
        if response.status != 200:
            raise RuntimeError(f"IIIF timing received {response.status}: {content[:500]!r}")
        return elapsed, content

    reports = []
    try:
        send("PUT", "/api/sources/zqiiif2026_timing", json.dumps({"title": "IIIF timing fixture"}))
        for width, height in ((1280, 960), (2048, 1536), (4096, 3072)):
            image = png(width, height)
            name = f"image-{width}.png"
            send("POST", "/api/sources/zqiiif2026_timing/assets", json.dumps([{
                "name": name, "mime": "image/png", "base64": base64.b64encode(image).decode("ascii")
            }]))
            base = f"/iiif/zqiiif2026_timing/{name}"
            for rendition in ("info.json", "full/330,/0/default.jpg", "full/1280,/0/default.jpg", "100,100,800,600/640,/0/default.png"):
                cold, first = send("GET", base + "/" + rendition)
                timings = []
                digest = hashlib.sha256(first).hexdigest()
                for _ in range(samples):
                    elapsed, body = send("GET", base + "/" + rendition)
                    if hashlib.sha256(body).hexdigest() != digest:
                        raise RuntimeError("IIIF rendition changed during timing")
                    timings.append(elapsed)
                ordered = sorted(timings)
                report = {
                    "dimensions": [width, height], "input_bytes": len(image), "rendition": rendition,
                    "samples": samples, "concurrency": 1, "cold_ms": cold,
                    "p50_ms": ordered[math.ceil(samples * .50) - 1],
                    "p95_ms": ordered[math.ceil(samples * .95) - 1], "max_ms": max(timings),
                    "response_bytes": len(first), "response_sha256": digest,
                    "within_100_ms": max([cold, *timings]) <= 100,
                }
                reports.append(report)
                print(json.dumps(report, sort_keys=True), flush=True)
    finally:
        try:
            client.request("POST", "/_m7_iiif_done")
            client.getresponse().read()
        finally:
            client.close()
    return reports


def run(samples, log):
    if samples < 20:
        raise ValueError("use at least twenty samples for p95")
    root = Path(__file__).resolve().parents[2]
    process = subprocess.Popen(["sbt", "--server", "-batch", "server/Test/runMain com.histmersion.server.iiifTimingServer"], cwd=root, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    reports = None
    started = time.monotonic()
    try:
        with log.open("xb") as output, selectors.DefaultSelector() as selector:
            selector.register(process.stdout, selectors.EVENT_READ)
            pending = b""
            while selector.get_map():
                if time.monotonic() - started > 1200:
                    raise TimeoutError("IIIF timing exceeded twenty minutes")
                for key, _ in selector.select(timeout=.5):
                    data = key.fileobj.read1(65536)
                    if not data:
                        selector.unregister(key.fileobj)
                        continue
                    output.write(data)
                    pending += data
                    lines = pending.split(b"\n")
                    pending = lines.pop()
                    for line in lines:
                        marker = re.search(rb"M7_IIIF_PORT (\d+)", line)
                        if marker:
                            reports = measure(int(marker.group(1)), samples)
        code = process.wait(timeout=30)
        if code or reports is None:
            raise RuntimeError(f"IIIF timing server exited {code}; inspect the diagnostic log")
    finally:
        if process.poll() is None:
            process.terminate()
            process.wait(timeout=30)
        process.stdout.close()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--samples", type=int, default=30)
    parser.add_argument("--log", type=Path, required=True)
    args = parser.parse_args()
    run(args.samples, args.log)
