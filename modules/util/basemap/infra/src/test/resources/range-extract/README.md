# Pinned range-extract fixtures

The unmodified BasemapService at master `097d9e7d49180b4add395f3e21a9276f6ea7ffd6` produced the five extraction cases.
The scheduler runs inline, HTTP serves the two synthetic inputs, and the clock is the Unix epoch.
No network service or database is used. Each input has three adjacent tile IDs: two equal tile
contents separated by a 257-byte gap, and a third entry aliasing the first content. The vector
payload is the pinned Natural Earth label tile; the terrain payload is the sea-floor PNG fixture.
Inputs cover zoom 3; requests ask for zoom 5 to record clipping. Vector cases drop physical,
keep every layer, and distinguish world from numeric world bounds. Focus starts above zoom 1.
The contract case uses the same revision's range planner, metadata builder and archive writer
with an identity tile transform. Its two opaque payloads reproduce the service contract's
synthetic input; they are not valid vector tiles. This case records the output layout without
asking a vector decoder to interpret those opaque bytes.
The request records include the original range coalescing; cache-tree.tsv records every surviving
relative directory and file with its size and SHA-256. Output bytes are never normalized.
Regenerate with `python3 tools/refactor/MakeRangeExtractFixtures.py --reference-checkout <pinned-checkout>`
under the repository's pinned JDK.
