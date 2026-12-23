# Original range-extract layout and overfetch

Date: 2026-12-11

## Decision

Generic vector, terrain and focus extracts use the same archive writer as generated basemaps.
It deduplicates content by SHA-256 and length, merges adjacent equal tile runs, pads the root
prefix to 16 KiB, and places compressed metadata and leaf directories after tile content.
The separate minimal-prefix repacker is removed.

Tile selection and clipped bounds remain in the model. Archive layout and its disk-space
budget remain in the infrastructure, which already depends on the raster format boundary.
The initial replacement estimate includes the padded prefix, metadata, distinct source
content and a conservative directory allowance. Four positive varints and compression
overhead fit within the format boundary's 64-byte entry allowance. When that allowance
exceeds root capacity, the estimate reserves it for leaves. Content deduplication can make
the final archive smaller; publication checks its exact planned size again.

Network requests follow the original coalescing rule: a nonnegative gap may be read when
it is at most the greater of 64 KiB and the configured overfetch fraction of the current
request. The complete request, including the gap, must fit the request limit. Zero overfetch
retains the 64 KiB floor. The existing configuration key is now read and passed to extraction.

Downloaded ranges and published content are separate. A coalesced part may contain gaps
and repeated content. Only selected tile slices enter archive planning; their hashes and
lengths are checked again while copying bounded blocks into the atomic replacement. Whole
staged generated tiles retain their full-file length check. Filtered vector cuts remain
resumable, and space checks reserve pending raw parts, pending cuts and the replacement.

Every extract records configured attribution and provenance. Metadata preserves upstream
fields, removes wholly dropped vector-layer descriptions, and records the selected vector
build or full terrain source URL, ETag, clipped bounds and zoom, fetch time, and vector filter.
Keep-all records an empty drop specification. Focus headers clip their minimum to the source.
An empty configured drop specification still decodes vector fields and rewrites their gzip
container, as the original service does. Keep-all preserves the supplied tile container.
The base terrain plan also carries the vector settings' whole-layer omissions for metadata,
as the original shared range acquisition does. Focus plans clear those omissions. Terrain
tile content is never passed through the vector filter.

## Evidence

`tools/refactor/MakeRangeExtractFixtures.py` runs the pinned original service at
`097d9e7d49180b4add395f3e21a9276f6ea7ffd6` with inline jobs, synthetic HTTP and an epoch clock.
Its vector and raster inputs each contain three consecutive tile IDs, equal content across
a 257-byte gap, and an alias to the first content. Requested zoom 5 clips to source zoom 3.
Five recordings cover trimming, keep-all, numeric world bounds, terrain and a focus region.
They retain complete output bytes, request ranges and every surviving cache path.

Before the change, all five byte comparisons and the coalesced-request comparison failed.
After the change, all six pass without changing a recorded output. Four pure cases check the
gap floor, configured fraction, request-size boundary and overlapping contents.
A valid alternate gzip header reproduced an additional empty-drop mismatch. The extracted
tile now matches the original master tile exactly, while keep-all retains the alternate
header. Two malformed-input cases check that an empty rule still runs the vector decoder.

The shared service contract uses opaque synthetic payloads rather than valid vector tiles.
Its output reference therefore calls the same original range planner, metadata builder and
writer with an identity transform. The contract still compares every output byte; it no longer
expects the downloaded input's minimal layout to survive extraction unchanged.

These byte comparisons were scaffolding (issue #626) and are retired with the recorded fixtures
and their generator. `RangeExtractSuite` now builds both inputs in code, the vector tile with a
`physical` and a `rivers` layer so that trimming leaves non-empty tiles, and holds each extract to
the tiles it serves; the service contract holds its whole-world fetch to the input's two tiles,
zooms and credit.
The server HTTP replay has byte-identical source input and uses the same original output.
Its prior crafted extract remains unchanged as a historical fixture; no master answer is rewritten.
