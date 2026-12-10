# Physical-name generation equivalence

On 2026-12-10, the new physical-name generator produced the same complete archive bytes as
`BasemapLabelsTool` from pinned master `097d9e7d49180b4add395f3e21a9276f6ea7ffd6`.
The reference was built in an isolated checkout and ran its file-based tool. It did not connect
to a database or read the corpus. Both runs used maximum zoom 8.

| input | names kept | tiles | archive bytes | SHA-256 |
|---|---:|---:|---:|---|
| ten synthetic features, bbox `-25,-15,25,15` | 8 | 165 | 39,342 | `ac078e21aa1cc36e097cdafee91e51b811d6252dff5b5b0482e4930adcfd17df` |
| all five Natural Earth 5.1.2 files, world bbox | 3,574 | 11,174 | 6,460,482 | `0d7d4cf9f35e2b25b3735cc17059c28fb529677d1fb3326a61acd7766c82afd7` |

The world archive includes 21,893 bytes of compressed leaf directories, a 40-byte root, a
16,384-byte padded prefix and 6,421,879 bytes of tile data. The comparison covers every header,
directory, payload, padding and metadata byte. The replay reads the reference metadata's fetched-at
instant and injects it through `Clock.fixed`; it performs no normalization of either archive.

The public input responses came from
[`natural-earth-vector` v5.1.2](https://github.com/nvkelso/natural-earth-vector/tree/v5.1.2/geojson).
No request headers or authentication material were recorded.

| GeoJSON file | raw bytes | SHA-256 |
|---|---:|---|
| `ne_10m_geography_regions_polys` | 5,583,870 | `b7b26e50ea917d3696aec87f932def2bf5f890f5770e441d59c162c6f4c92a77` |
| `ne_10m_geography_regions_points` | 276,429 | `25821b530966e62756faebf53699f12bf73550f8228aa4bbdf3e4132dd7cf806` |
| `ne_10m_geography_regions_elevation_points` | 862,686 | `f98a16867867146ec4146d6d4b18c823eeedb2825947de666116cf9a4e3f43cb` |
| `ne_10m_lakes` | 5,043,554 | `2d036f53dedec578001c5c30c2959ee7d4eebc1306900fa4367c49929ec8f2d9` |
| `ne_10m_rivers_lake_centerlines` | 7,307,743 | `bb854a900ecbd3b408df46d5e16e3e0f974ba55993f9d8b5c26e855273c0905a` |

`MakeNaturalEarthFixtures.py` records either the small synthetic case or the world case with the
original generator. The small fixture is committed under basemap infra's `naturalearth` resources
and runs in normal CI. The larger public world resources can be kept outside the repository and
attached to the test classpath. `NaturalEarthOracleSuite` registers its world comparison when
`naturalearth-world/master.pmtiles` is present; that run reports two tests.

Use the repository's pinned JDK and a checkout at the exact reference revision:

```sh
python3 tools/refactor/MakeNaturalEarthFixtures.py --reference-checkout "<pinned-checkout>" --world --output "<public-world-resources>/naturalearth-world"
sbt --client 'set LocalProject("util-basemap-infra") / Test / unmanagedResourceDirectories += file("<public-world-resources>");util-basemap-infra/testOnly *NaturalEarthOracleSuite'
sbt --client reload
```

The resource root must contain only these public inputs and the reference archive. Basemap S5b
remains incomplete until its other acquisition, cache, download-control and oracle requirements
are fulfilled.
