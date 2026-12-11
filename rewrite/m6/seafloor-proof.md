# Sea-floor generation against the original service

`SeaFloorOracleSuite` compares complete PMTiles archives with fixtures made by the unmodified
`BasemapService` at master `097d9e7d49180b4add395f3e21a9276f6ea7ffd6`. The fixture adapter
replaces HTTP responses and executes jobs inline. The original acquisition, sampling, PNG
encoding, metadata and archive writer all run. No database or live upstream is used.

| Source | Region, maximum zoom | Bytes | SHA-256 |
| --- | --- | ---: | --- |
| ETOPO1 | world, 1 | 16,922 | `b8707e614e02df4ea7bb4d014784495a4cbb02e573c370a44df3285ce0fdab85` |
| GEBCO | `0,0,90,90`, 1 | 19,467 | `3dc086ea04b3a14d08f89807609acf8ae4735cd7e20719f19c2e6b74027d943c` |

The ETOPO1 fixture returns four small Terrarium PNGs, including duplicate content, and one 404.
The GEBCO fixture contains a two-by-two signed GeoTIFF with a no-data sample, two contiguous
rows and fractional cell width. Outside-region fallback requests return 404. Both originals
use an injected Unix-epoch clock. Replay reads the recorded metadata and injects its instant;
it compares the entire file without stripping timestamps, rewriting JSON or normalizing bytes.

ETOPO1 replay supplies the literal `world`, independently checking the original default bounds
`-180.0,-85.05,180.0,85.05`. It does not inject the resolved bbox from the reference metadata.
That stronger check caught a wrong ±90° default without changing the recorded archive.

Regenerate under the pinned JDK, with a detached checkout at the exact reference revision:

```sh
python3 tools/refactor/MakeSeaFloorFixtures.py --reference-checkout <pinned-checkout>
sbt --client 'util-basemap-infra/testOnly *SeaFloorOracleSuite'
```

The inputs and reference archives are committed under the basemap infrastructure's
`src/test/resources/seafloor/`. The grid is gzip-compressed; its uncompressed row data starts
after the original implementation's 256 KiB header request. The tool verifies the checkout's
revision before recording. It reloads sbt after the temporary fixture source directory is used.

Separate `GebcoSeaFloorSuite` cases check valid quarter-pixel averages, no-data handling,
nonzero ETOPO1 fallback, interior gaps, bounded row-cache eviction, staged row resumption,
incomplete responses, version changes, disk refusal and cancellation during publication.
These are compact generation proofs. The separate [combined cache-tree comparison](cache-tree-proof.md)
covers the full fetch/focus/demand/remove workload. The remaining registry and download-control
requirements in the S5b acceptance list still apply.
