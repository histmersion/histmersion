# 0054 — Generate physical names through the raster boundary

`BasemapService.LayerSource` selects an acquisition strategy. The existing archive strategy retains
range extraction; physical names carry their configured Natural Earth file names and generation
budgets. The composition root supplies them from `BasemapConfig.LabelLayer`. Dry runs use the
configured size estimate and perform no source requests.

`HttpBasemapFetch` retrieves each GeoJSON file through its existing host grants, checked public
address, redirect checks and bounded response reader. `NaturalEarth` parses the admitted JSON AST
into typed names and geometry. Its class mapping, name ordering, zoom rules, polygon placement and
river parts follow the pinned application's behavior. Region selection retains its one-degree
margin. The raw feature limit applies before collecting labels from a document.

`NaturalEarthTiles` projects and simplifies these features into sparse, ordered vector tiles.
`Mvt` owns the extent and binary encoding. Runtime coordinate factories check the format range
before delta encoding. Separate tile and compressed-byte limits bound generation; cancellation
is checked during generation and publication.

Generated archives preserve the application's writer layout: header and root in a padded prefix,
unique tile payloads, compressed metadata, then leaf directories. `PmTilesLayout` owns the fixed
format sizes. `NaturalEarthArchive` deduplicates exact compressed payloads and coalesces consecutive
tile ids sharing a payload into run lengths. Extraction's compact archive layout also filters by
tile coverage, so it cannot produce this generated-file layout or preserve every margin label.

Publication uses the existing atomic storage producer. It appends the planned parts while checking
cancellation and computing SHA-256. A failure before commit leaves the previous file available.
Tests cover canonical MVT bytes, placement and zoom behavior, source failures, metadata, deduplication,
run lengths, budgets, dry-run isolation and cancellation after the first staged write.
