# Crafted S5 endpoint replay

`vector.pmtiles` is the original 163-byte synthetic upstream response from S5.
`vector-extract.pmtiles` retains the earlier crafted extract: the header, directory contents
and tile payloads are unchanged. Recompressing the root directory with the local
writer’s default gzip level changes only gzip’s XFL byte from 2 to 0 at offset 135.
The gzip payload CRC does not cover that header flag.

`original-vector-extract.pmtiles` is the current exact output expectation. The pinned
original range planner, metadata builder and writer produced it with an identity tile
transform. Its input is byte-identical to `vector.pmtiles`; the fixture recorder verifies
that equality and the recorded output size and hash before copying it here. It contains
the original padded prefix and provenance, and preserves both opaque tile payloads.
Regenerate with `tools/refactor/MakeRangeExtractFixtures.py`; the infra `range-extract/`
directory retains its source input, request trace and recorded cache tree.

The two earlier files are crafted endpoint answers, not recorded master answers. The separate
infra `master-label-tile.pmtiles` fixture preserves a real master tile and records
its provenance. Full master cache-tree equivalence remains required for S5b.
