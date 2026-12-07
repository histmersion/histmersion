# Crafted S5 endpoint replay

`vector.pmtiles` is the original 163-byte synthetic upstream response from S5.
`vector-extract.pmtiles` is its expected S5b extract: the header, directory contents
and tile payloads are unchanged. Recompressing the root directory with the local
writer’s default gzip level changes only gzip’s XFL byte from 2 to 0 at offset 135.
The gzip payload CRC does not cover that header flag.

These files are crafted endpoint answers, not recorded master answers. The separate
infra `master-label-tile.pmtiles` fixture preserves a real master tile and records
its provenance. Full master cache-tree equivalence remains required for S5b.
