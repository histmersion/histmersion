# 0068. Share site tile projections and period selection

- Status: accepted
- Date: 2026-12-14

## Context

At restored live density, cold site tiles repeatedly scan and classify places,
project coordinates and test the same period window. The existing partial index
does not prevent the planner from scanning the much larger site-kind index.
Undated cells already have a persisted multizoom aggregate. The required budget
is 100 ms at p95 for first reads, including previously unrequested tiles.

## Decision

Prepare the dated-site SQL projection before publishing the map service. Retain
its native PostgreSQL range text, numeric midpoint and unit-square coordinates,
keyed by the places generation. PostgreSQL still evaluates period membership,
including finding and event evidence. Share the resulting selection mask across
coordinates, site types and undated flags in the existing tile byte cache. Its
key includes the period, modern cutoff and places, corpus and events generations.

Use the model's cell grouping for both repository twins. PostgreSQL supplies its
own projected coordinates so floating point quantization retains its original
semantics. Singleton properties still come from the existing repository query.
Merge counted dated cells with the existing undated-cell aggregate, subtracting
duplicate evidence-backed sites exactly once.

## Consequences

Startup and the first read after a places change pay for the site projection.
A new period window pays once for native SQL selection; other tiles reuse its
bounded mask. Projection memory scales with eligible dated sites, while masks
and encoded responses share the configured byte budget. Corpus and events
changes invalidate selection without rebuilding the geometry projection.

Imported PostgreSQL ranges can contain zero bounds. Aggregate tiles retain
native range semantics without decoding those bounds as calendar years. Full
entity decoding keeps its existing refusal of year zero; stored data and calendar
validation are unchanged.

## Code

- `modules/catalogue/infra/.../maptiles/{SiteTileRepo,TileRepo}.scala`
- `modules/catalogue/infra/.../maptiles/stored/SiteTileRow.scala`
- `modules/catalogue/model/.../maptiles/{TileCell,TileCoord,GridCell,MapTileService}.scala`
- `modules/server/.../MapTilesComponents.scala`
- `modules/catalogue/infra/.../places/{PlaceSql,SiteTypesSql}.scala`
