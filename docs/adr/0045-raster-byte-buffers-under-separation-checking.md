# 0045. Raster codecs use buffers at the Java compression boundary

- Status: accepted
- Date: 2026-12-10

## Context

`boundary-raster` retains capture and separation checking under Scala 3.10.2-RC2.
Java compression and checksum methods taking byte arrays require uncaptured arrays;
the compiler rejects lending a local mutable array to those methods. PNG decoding
also needs a bound before allocating the decompressed image.

## Decision

`Png` lends `ByteBuffer` instances to `Deflater` and `Inflater`. Its public boundary
exchanges immutable vectors, and checksum and stream adapters consume bytes without
sharing mutable arrays. Local scanline arrays remain local to the unfiltering method.

The caller supplies a pixel budget. Header dimensions, row sizes and multiplication
are checked before allocating decoded storage. Decompression must finish at exactly
the expected scanline size; truncated streams, excess output and trailing streams fail.

GeoTIFF metadata has separate field-byte and row limits because a large elevation
file is read by ranges, rather than decoded into one image. Its borrowed reader is
used while parsing and is absent from the returned grid.

The codecs keep every compiler check. No unchecked capture annotation, cast or
library compatibility deferral is needed for this boundary.
