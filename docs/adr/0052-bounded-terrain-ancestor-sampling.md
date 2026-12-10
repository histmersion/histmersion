# 0052 — Bound terrain ancestor sampling and identify parents by content

Missing relief above the base extract's maximum zoom must retain the existing map's offline
fallback. `BasemapService` first asks for an exact focus tile and then the configured demand
source. It searches ancestors only after those sources produce no exact tile. The request must
remain within the deepest base, focus or enabled demand zoom. At each ancestor level a focus tile
precedes the base tile. The nearest stored parent is selected before decoding; an unusable nearest
parent does not silently select a more distant one.

`TerrainSampler` is the model's sampling port. `RasterTerrainSampler` implements it with the
admitted raster boundary, decoding PNG or lossless WebP and interpolating Terrarium elevations
before encoding PNG. It returns no candidate for malformed, oversized or non-square inputs.
Transport gzip has an independent expanded-byte ceiling through `PmTiles.gunzip`.

Decoded images and rendered descendants use separate bounded, access-ordered caches. A lock
protects lookup, generation and eviction together. Keys include the SHA-256 of parent bytes and
the transport-gzip flag; rendered keys also contain relative depth and child coordinates within
the parent. Replacing an archive cannot reuse pixels from its previous contents. Service-level
zoom eligibility is checked again on every request, including rendered-cache hits.

Four `basemap.sampling` settings bound image pixels, both cache entry counts and ancestor depth.
They are read once by the composition root and passed to the sampler. Zero cache entries disable
retention; zero ancestor levels disable fallback. Their descriptions in `reference.conf` are
settings metadata consumed by the settings reader and displayed to users, like the surrounding
settings descriptions.

`RasterTerrainSamplerSuite`, `BoundedGzipSuite` and `BasemapAncestorSuite` cover pixel values across
Terrarium channel carries, content changes, cache limits, compressed input bounds, source priority,
offline demand, zoom ceilings, corrupt nearest parents and focus removal. The image fixtures are
generated independently by the committed raster fixture tool and verified with libwebp.
