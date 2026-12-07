# M6 acceptance (started 2026-12-07, lane 3)

The M6 row of `../roadmap.md` (the catalogue: places, periods, events, attestations, map tiles; the gazetteer and
event-catalogue plugins), slice by slice: the evidence that it holds on `next`, what is in flight, and what is
missing and why. "CI" is the `next` workflow.

## 1. The slice state

| slice | state | evidence |
|---|---|---|
| periods (seed, PeriodO) | met (#386–#399) | `PostgresPeriodServiceSuite`/`InMemoryPeriodServiceSuite` on both twins, `PeriodsOracleSuite` (server) replaying `periods.txt` |
| **S1** the oracle fixture and harness | met | `CatalogueOracleSuite`, `PeriodsOracleSuite` (server) — the recorded lines replay end to end |
| **S2** places: model, store, reads | met | `PlaceServiceContract` on both twins, `PostgresPlaceServiceSuite`, `PlacesControllersSuite` reads, `ListenerSuite` |
| **S3** the hand-curated writes | met (#423, #429, #431, #436) | `PlacesControllersSuite` 16/16 — every write refused with the permission problem (`Grant.Problem.NotPermitted`, outcome `Refused`/403) on places that exist; `McpContractSuite`/`OpenApiContractSuite` for the wire; the writes replayed from the oracle (`CatalogueOracleSuite`); §6 and the MCP differs record the S3 differences, with the name writes as the tools `place_name_add`/`place_name_remove` (accepted by the coordinator) |
| **S4** the gazetteer | met except the site types, deferred to S6/S7 (#437, #438, #446, #448) | `GazetteerServiceContract` on both twins, `PostgresGazetteerServiceSuite` (real triggers, below), `GazetteerControllersSuite`, `CatalogueOracleSuite` replaying `gazetteer.txt`; the writes through Kindlings lenses, no `.copy`, no casts |
| **S5** the basemap | met (#451–#456, #458) | `PmTilesSuite` 8/8; `BasemapServiceContract` on the InMemory and Mounted twins (7/7) and the ungranted-host suite (2/2); `BasemapControllersSuite` 6/6; `BasemapConfigSuite` 3/3; `ListenerSuite` 18/18; `BasemapOracleSuite` (server) replaying the fetch through a recorded answer over real HTTP — status, tile bodies and headers, remove — with the PMTiles cache dir compared file by file; `OpenApiContractSuite.basemap` records the wire differences from master |
| **S6/S7** the plugins | not started; the site-types refine is deferred here | `plan.md`'s "slices meet" bullet; `migration.md` §6's `POST /api/site-types/refine` row |
| **S8**–**S11** events, attestations, tiles | not started | — |

## 2. Deferred items

- **The site types** (`place_types`, job kind `site-types`, `POST /api/site-types/refine`): deferred to the plugin
  slices S6/S7 (coordinator decision, #446). S4 serves the endpoint as the named stub `siteTypesRefineStub`
  (200 `{pending, job, applied}` with pending 0, applied false); the real refine job runs when S6/S7 register the
  gazetteer plugins that produce the types. Recorded in `plan.md` (the S4 row, the tables' writer column and the
  "slices meet" section) and `migration.md` §6.
- **The land seed, the footprint sync and the clip to land** belong to S4 and are covered there: on Postgres
  `PostgresGazetteerServiceSuite`'s "on Postgres the land rows land, the `places_clip_to_land` trigger clips the
  polity and the extent footprint syncs" watches the `land` rows land, `geom_clipped` set by the trigger and the
  `place_footprints` extent row synced by `places_sync_extent_footprint`; on both twins
  `GazetteerServiceContract`'s "the land seed and the clip round trip" proves `replaceLand` → `importBatch` →
  `reclip` (idempotent), with the `InMemory` twin counting the polities with geometry on `reclip`.

## 3. Accepted differences

- The name writes are the separate MCP tools `place_name_add`/`place_name_remove` (master had them on `place_names`),
  recorded in `McpContractSuite.differs` and `migration.md` §6; accepted by the coordinator.
