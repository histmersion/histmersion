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
| **S5 / S5b** the basemap | **not met** (owner, 2026-12-07); endpoint foundation present, S5b in progress | The original S5 suites demonstrate the endpoint foundation, not parity with today’s app. The working tree adds bounded/pinned range extraction, configured bbox/zoom selection, atomic publication, indexed reads, and `BasemapRangeSuite`. `BasemapMasterFixtureSuite` checks an unchanged master label tile in a 1,101-byte crafted archive. Full behavior and cache-tree equivalence remain required below. |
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

## 4. S5b checkpoint and missing evidence

The owner rejected whole-file buffering as completion of S5. Current work keeps download
responses bounded by `histmersion.basemap.max-request-mb`, checks every redirect against
the host grants, and pins each connection to its checked public address through util.http.
Range responses must agree on their ETag and total size. Extract data is written in chunks
to a staged file and atomically published; status uses a file stamp and tiles read ranges.
Status always returns `Basemap` as its directory label. The vector build listing resolves
`{build}`. Dry runs plan directories and do not fetch tile data.

Not yet implemented or proved: focus, vector drop/keep-all, tile layers/keys, on-demand
cache behavior, Natural Earth label builds, ETOPO1/GEBCO generation, terrain resampling,
resumption, provider pacing/retries, disk-space budgets, query-level bbox/zoom options,
and full master cache-tree equivalence. These remain completion conditions of S5b.

Master at `097d9e7d49180b4add395f3e21a9276f6ea7ffd6` has no dedicated basemap endpoint-answer
file under `modules/server/src/test/resources/oracle/`. It does have basemap lines in
`registries/routes.txt`, `registries/data.txt`, `data-tree.txt`, `data/storage.txt`,
`job-kinds.txt`, and the acquisition licence oracle. They must not be described as absent.
The existing OpenAPI contract compares the endpoint shapes; the full generic basemap
oracle lines and cache trees are not yet replayed. `BasemapOracleSuite` uses its own small
recorded PMTiles response over real local HTTP and is not a master-answer replay.
The new master-derived label tile’s provenance and unchanged tile hash are recorded beside
`master-label-tile.pmtiles`; it is fixture evidence, not proof of label generation.

E-SERVICE refuses removing Implementation (`BasemapService's companion has no private
Implementation`); the existing wrapper remains. No enforcement source or deferral changed.

Checkpoint verification: server compile; basemap model (9), infra (26), config (3),
and controller (6) tests; server BasemapOracleSuite (1) and OpenApiContractSuite (2);
SettingsContractSuite (6); uncached architecture ConceptSuite (5); HTTP pinning/bounding
suites; storage suites; and the format-check script passed. Passing these tests does not
change the incomplete S5b state above. The crafted server replay keeps its original
upstream fixture and separately compares the expected locally recompressed extract.
