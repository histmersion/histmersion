# Range-extract fixtures

`vector-input.pmtiles` and `terrain-input.pmtiles` are the synthetic upstream archives `RangeExtractSuite` extracts
from: three adjacent tile IDs at zoom 3, two equal contents separated by a 257-byte gap and a third entry aliasing the
first content. The vector payload is a Natural Earth label tile, the terrain payload a sea-floor PNG.

`contract.pmtiles` (with `contract-input.pmtiles`, `contract.requests.tsv` and `cache-tree.tsv`) is the service
contract's synthetic extract, made by `tools/refactor/MakeRangeExtractFixtures.py` from master
`097d9e7d49180b4add395f3e21a9276f6ea7ffd6`; its payloads are opaque bytes, not valid vector tiles.
