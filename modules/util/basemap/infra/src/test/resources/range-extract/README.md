# Pinned range-extract fixtures

The unmodified BasemapService at master `097d9e7d49180b4add395f3e21a9276f6ea7ffd6` produced every output archive.
The scheduler runs inline, HTTP serves the two synthetic inputs, and the clock is the Unix epoch.
No network service or database is used. Each input has three adjacent tile IDs: two equal tile
contents separated by a 257-byte gap, and a third entry aliasing the first content. The vector
payload is the pinned Natural Earth label tile; the terrain payload is the sea-floor PNG fixture.
Inputs cover zoom 3; requests ask for zoom 5 to record clipping. Vector cases drop physical,
keep every layer, and distinguish world from numeric world bounds. Focus starts above zoom 1.
The request records include the original range coalescing; cache-tree.tsv records every surviving
relative directory and file with its size and SHA-256. Output bytes are never normalized.
Regenerate with `python3 tools/refactor/MakeRangeExtractFixtures.py --reference-checkout <pinned-checkout>`
under the repository's pinned JDK.
