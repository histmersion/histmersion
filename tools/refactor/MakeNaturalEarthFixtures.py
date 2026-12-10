import argparse
import gzip
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
from urllib.request import urlopen


REFERENCE = "097d9e7d49180b4add395f3e21a9276f6ea7ffd6"
SOURCE = "https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/{file}.geojson"
FILES = (
    "ne_10m_geography_regions_polys",
    "ne_10m_geography_regions_points",
    "ne_10m_geography_regions_elevation_points",
    "ne_10m_lakes",
    "ne_10m_rivers_lake_centerlines",
)


def feature(properties, kind, coordinates):
    return {
        "type": "Feature",
        "properties": properties,
        "geometry": {"type": kind, "coordinates": coordinates},
    }


def document():
    return {
        "type": "FeatureCollection",
        "features": [
            feature(
                {"featurecla": "mountain", "name": "Synthetic summit", "NAME_EN": "Synthetic summit", "min_label": 0, "elevation": 123.6},
                "Point", [0, 0],
            ),
            feature(
                {"featurecla": "plain", "name": "Concave plain", "min_label": 1},
                "Polygon", [[[0, 0], [12, 0], [12, 3], [3, 3], [3, 9], [12, 9], [12, 12], [0, 12], [0, 0]]],
            ),
            feature(
                {"featurecla": "River", "name": "Crossing river", "name_zh": "河", "name_zht": "河", "min_label": 0},
                "LineString", [[-20, 5], [-10, 5.0001], [0, 6], [10, 5], [20, 5]],
            ),
            feature(
                {"featurecla": "River", "name": "Multipart river", "min_label": 2},
                "MultiLineString", [[[-15, -5], [15, -5]], [[-2, -2], [0, -1], [2, -2], [4, -1]]],
            ),
            feature(
                {"featurecla": "Lake", "name": "Holed lake", "min_zoom": 1},
                "MultiPolygon", [[[[8, -8], [12, -8], [12, -4], [8, -4], [8, -8]], [[9, -7], [11, -7], [11, -5], [9, -5], [9, -7]]], [[[20, 10], [21, 10], [21, 11], [20, 11], [20, 10]]]],
            ),
            feature(
                {"FEATURECLA": "Desert", "NAME": "Local desert", "NAME_EN": "Desert", "NAME_FR": "Désert", "scalerank": 1},
                "Point", [-10, -5],
            ),
            feature(
                {"featurecla": "cape", "name": "Outside", "min_label": 0},
                "Point", [100, 50],
            ),
            feature(
                {"featurecla": "island", "name": "Late island", "min_label": 8},
                "Point", [10, 10],
            ),
            feature(
                {"featurecla": "range/mtn", "name": "Expired range", "min_label": 0, "max_label": 1},
                "Point", [15, -10],
            ),
            feature(
                {"featurecla": "Reservoir", "name": "Omitted reservoir"},
                "Point", [1, 1],
            ),
        ],
    }


def record(reference, output, world, maximum_source_bytes, source_timeout):
    revision = subprocess.check_output(["git", "-C", str(reference), "rev-parse", "HEAD"], text=True).strip()
    if revision != REFERENCE:
        raise ValueError(f"reference checkout must be {REFERENCE}, found {revision}")
    output.mkdir(parents=True, exist_ok=True)
    encoded = json.dumps(document(), ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    if not world:
        (output / "synthetic.geojson").write_bytes(encoded + b"\n")
    archive = output / "master.pmtiles"
    with tempfile.TemporaryDirectory(prefix="histmersion-label-oracle-") as temporary:
        directory = Path(temporary)
        for index, name in enumerate(FILES):
            if world:
                cached = output / f"{name}.geojson.gz"
                if cached.exists():
                    with gzip.open(cached, "rb") as response:
                        content = response.read(maximum_source_bytes + 1)
                else:
                    with urlopen(SOURCE.format(file=name), timeout=source_timeout) as response:
                        content = response.read(maximum_source_bytes + 1)
                if len(content) > maximum_source_bytes:
                    raise ValueError(f"{name} exceeds the source byte limit")
                cached.write_bytes(gzip.compress(content, mtime=0))
                print(f"read {name}: {len(content)} bytes, SHA-256 {hashlib.sha256(content).hexdigest()}", flush=True)
            else:
                content = encoded if index == 0 else b'{"type":"FeatureCollection","features":[]}'
            (directory / f"{name}.geojson").write_bytes(content)
        if world:
            (output / "files.json").write_text(json.dumps(FILES) + "\n", encoding="utf-8")
        arguments = (str(directory), "-180,-90,180,90" if world else "-25,-15,25,15", "8", str(archive))
        command = "server/Test/runMain com.histmersion.util.basemap.basemapLabels " + " ".join(json.dumps(value) for value in arguments)
        environment = os.environ.copy()
        environment["HISTMERSION_BASEMAP_LABELS_URL"] = SOURCE
        subprocess.run(["sbt", "--client", command], cwd=reference, env=environment, stdin=subprocess.DEVNULL, check=True)
    digest = hashlib.sha256(archive.read_bytes()).hexdigest()
    (output / "README.md").write_text(
        "# Pinned physical-name generation fixture\n\n"
        f"`master.pmtiles` was generated by `BasemapLabelsTool` from master `{REFERENCE}`.\n"
        + (
            "The five pinned public Natural Earth GeoJSON responses are stored compressed, without request headers.\n"
            "Their ordered names are in `files.json`. The reference covers the world at maximum zoom `8`.\n\n"
            if world else
            "The ten synthetic input features are in `synthetic.geojson`; no live service or corpus data was read.\n"
            "They occupy the first configured Natural Earth file; the other four input files are empty collections.\n"
            "The reference uses bbox `-25,-15,25,15` and maximum zoom `8`, matching the reference's configured label zoom.\n\n"
        )
        +
        f"Archive SHA-256: `{digest}`.\n\n"
        "Regenerate with `tools/refactor/MakeNaturalEarthFixtures.py --reference-checkout <pinned-checkout>` "
        "under the repository's pinned JDK. The reference supplies its actual fetched-at instant; "
        "the replay injects that instant into the new generator's clock and compares complete bytes.\n",
        encoding="utf-8",
    )
    print(f"recorded {archive.stat().st_size} bytes, SHA-256 {digest}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--reference-checkout", type=Path, required=True)
    parser.add_argument("--world", action="store_true")
    parser.add_argument("--max-source-mb", type=int, default=64)
    parser.add_argument("--source-timeout", type=int, default=120)
    parser.add_argument(
        "--output", type=Path,
        default=Path(__file__).resolve().parents[2] / "modules/util/basemap/infra/src/test/resources/naturalearth",
    )
    arguments = parser.parse_args()
    record(arguments.reference_checkout.resolve(), arguments.output.resolve(), arguments.world, arguments.max_source_mb * 1024 * 1024, arguments.source_timeout)


if __name__ == "__main__":
    main()
