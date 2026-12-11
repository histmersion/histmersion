# Basemap download space reservations

Date: 2026-12-11

## Decision

`HttpBasemapFetch` receives the existing configured minimum free space from the server. Ordinary
range extracts check unfinished part sizes and the complete replacement archive before bulk
downloads, check each missing part again before its download, and check the final archive before
atomic publication. Completed parts already occupy disk and are not charged twice. Wrong-length
parts count as unfinished. Focus archives use their selected store's free-space reading.

Vector trimming reserves raw and filtered work in addition to the replacement. It checks the
actual filtered size before writing it. A failed check preserves completed work for resumption
and leaves the previous archive intact. The replacement includes its header and index, since
the temporary output file occupies that space too. Space arithmetic uses arbitrary precision
before comparing with the disk's 64-bit count, so a large reserve cannot wrap into permission.

Natural Earth checks its configured generated-byte budget before requesting source files and
the exact archive size before publication. Dry runs inspect neither disk space nor work files.
Stores without a disk-space reading, including memory stores, remain usable. Inspection failures
report fixed wording without exposing a filesystem path. ETOPO1 and GEBCO retain their acquisition
planning checks and gain the final exact-size publication check through the shared writer.

## Evidence

The original range-extract download checks pending parts plus output before downloading and
checks each request. The original Natural Earth path checks its generation budget before HTTP.
The zero-space regression reproduced an extract that proceeded without any free-space reading.
`BasemapSpaceSuite` checks reserve boundaries, large counts, changing free space, incomplete and
completed resume parts, focus stores, raw-vector reuse, labels and safe inspection failures.
