# M6 plan: Catalogue (written 2026-12-06, lane 3)

The M6 row of `../roadmap.md`: places (gazetteer, names, overrides, hierarchy, merge, footprints,
fetch/load/rebuild, site types), periods (seed, PeriodO), events (catalogues, corrections, rederive, links,
candidates, leads), attestations, evidence, map tiles and undated cells; the gazetteer and event-catalogue
plugins. Acceptance: `oracle/catalogue/*`; tile equivalence on the live copy; map budgets at live density.
Depends on M3 (the roadmap's edge); the plugin host it needs is M4 lane 2's P1, already merged on `next`.

The periods slice is built: #386–#399 landed `modules/catalogue/{model,infra,wire,surface,config}`, the
periods records and `PeriodService` with its Postgres implementation and `InMemory` twin over one state record,
one contract suite on both, the operations (`search`, `show`, `seed`, `import`, `fetch`) with their Markdown,
the server and CLI wiring, and the `periods.txt` oracle replayed end to end (nine REST reads, three MCP tools,
against the bundled seed and the imported PeriodO dump). **PeriodO fetch was not left out**: the HTTP boundary on
`next` lets a non-plugin part fetch, so `periods_fetch` downloads through `util.http` (`PeriodsSources.download`),
and its upstream call replays through the recorded answer in tests. What remains of periods in M6 is nothing;
its carried kind and merge rules (`PeriodPlan`, `PeriodsCarried`, `PeriodMergeRules`) are M8's.

This file splits the rest of M6 into slices, as `../m4/plan.md` did. Each slice is one pull request into `next`
(or a short stack) and carries the inventory lines it ticks, the oracle lines or snapshot it makes pass, its
contract suites on both twins, and its `../migration.md` §6 lines. An `acceptance.md` beside this file records the
evidence as slices land.

## 1. What M6 builds, and what it reaches

The catalogue's tables (`../design/modules.md` §3), all existing in the adopted schema — no migration is planned;
a slice that finds it needs one adds `V117__catalogue_<what>.sql`, rehearsed on a restored copy first
(`../migration.md` §3):

| table | written by |
|---|---|
| `places`, `place_names`, `place_descriptions`, `place_overrides`, `place_relations`, `place_links`, `place_footprints`, `place_removals`, `place_types`, `place_aliases` | S2 (reads), S3 (the hand-curated writes), S4 (import, load, hierarchy, footprints, rebuild); `place_types` is written by S6/S7's plugins |
| `gazetteer_sources`, `land`, `seed_versions` | S4 (the seed, the pinned extracts, the drop folder, the land, the plugins' sources) |
| `periods`, `seed_versions` | done (#386–#399) |
| `events`, `event_aliases`, `event_catalogue`, `event_datings`, `event_edges`, `event_import_parts`, `event_participants` | S7 (reads), S8 (put/patch/delete/rename, import, rederive) |
| `event_link_candidates`, `event_link_checks`, `corrections` | S8 (links, candidates, corrections), S9 (leads read them) |
| `attestations` | S9 |
| `site_undated_build`, `site_undated_cells`, `map_changes` | S10 (the undated cells' build; `map_changes` is trigger-maintained, see §5) |

Master's SQL functions of the adopted schema (`places_apply_override`, `places_clip_to_land`,
`places_sync_extent_footprint`, `clip_to_land`, `events_follow_corrections`, `histmersion_map_changed`,
`histmersion_undated_changed`, `histmersion_place_key`, the `touch_*` family — `../inventory/database.md`) are
schema, not app code: the new services call the ones master called explicitly, and the trigger-maintained tables
fire in Postgres as they do today. The `InMemory` twins model the triggers' effects as pure functions applied in
the same write step (`../design/features.md` §2), and the contract suites check them on both twins.

The shape of the code, as the periods slice laid it out and as master's `domain.catalogue` has it: one feature
package per feature (`periods`, `places`, `events`, `evidence`, `maptiles`) across `catalogue-model` (records,
pure rules, the service trait with `Implementation` and `InMemory`, ports, the settings record),
`catalogue-infra` (the Postgres repositories and row types), `catalogue-wire` (the operations and their
Markdown), `catalogue-surface` (controllers and handlers) and `catalogue-config`; one contract suite per service
run on both twins; `CatalogueState` as the record the `InMemory` services share; `CatalogueJobs` runs the
background jobs one at a time; `CatalogueData` registers the data contribution (tables, stores, caches, counts,
checks) — its bundle/merge parts are M8's.

### 1.1 What M6 needs from areas it does not own

Each through a port the catalogue owns (`../design/features.md` §6), implemented by the owner's milestone; until
then the oracle lines that need it are `notYet`, named one by one:

- **The plugin host** (M4 lane 2's P1, **merged on `next`**): the guard with its time budget, the manifest grants
  and the attenuated `Context`, staged registries, the hot plugin node, the testkit with live/record/replay HTTP,
  E-PLUGINCALL and E-PLUGINSCAN. S6 extends `FirstPartySettings` with the event catalogues' host keys
  (`histmersion.events.gvp|noaa|wikidata`, `histmersion.events.min-year`; the gazetteers read none on master).
- **Library writes** (M4): `finding_places` is written through the catalogue's `FindingPlacement` port — S2 fixes
  the port's shape (M3's S6a already fixed a read-only one; if M4's W2 lands first on it, S2 swaps the
  implementation in the composition only). A source's rename and delete reach the catalogue through M4 W3's
  `SourceReferrer` registry: places, events and attestations register theirs in S3/S8/S9, and
  `referrers.txt`'s catalogue lines stay `notYet` until then.
- **Library reads** (M3, done): `PassageSource` (the sources' texts for event linking, over `source_chunks`) and
  `EventSourceFilter` (the events of a filter's sources, over M3's filter SQL) — the library implements both; S9
  and S8 call them through the port and run their contract suites against an `InMemory` passage source until the
  library's implementation is wired.
- **Personal** (M2, done): `PlaceReferable`/`EventReferable` for bookmarks and notes, registered in S3/S8.
- **Media** (M7, later): implements the `MapLayer` port for the pictures' tile layer; the `media` layer lines of
  `map.txt` stay `notYet` until then.
- **Automation** (M9, later): goals' links to places and events register as referrers; `notYet`.

**What can start now:** S1–S7 need no unmerged M4 piece — the plugin host is on `next`, M3's reads are on `next`,
and the M4-dependent lines are marked `notYet` per step. S8–S10 need S2/S4 plus the library ports above (whose
implementations are M3's; the referrer registry is the only M4 piece, and it degrades to `notYet` lines).

## 2. The slices, in order

| slice | scope | proof it must pass |
|---|---|---|
| **S1** the oracle fixture and harness | the one-time tool on master (`4bbd94b98`) that plays `CatalogueOracleSuite`'s craft steps on a scratch `*_test` database and dumps the catalogue tables (`places`/`place_*`/`gazetteer_sources`/`land`/`periods`/`events`/`event_*`/`corrections`/`attestations`, minus volatile columns, `--column-inserts --on-conflict-do-nothing`, only rows differing from the fresh template) into a fixture SQL beside the ten answer files copied unchanged into the test resources; the replay harness in `server` over HTTP against next's composition on a scratch `*_test` database (the test cluster on 55473), with the plan of every step `same`/`notYet`/`intended`; `scripts/dev/library-oracle-fixture.sh` extended, never a hand edit (M3 §2's pattern; #386 already gave `catalogue-infra` the test database, #399 the periods replay) | the harness runs; every read-only line of `oracle/catalogue/*` replays or is listed `notYet` by name; the write lines are listed and come back in their slice |
| **S2** places: model, store, reads | the places records (place, names, overrides, relations, footprints, aliases), `PlaceService` with `Implementation` + `InMemory` over `CatalogueState`, `catalogue-infra`'s `PlaceRepo` over the `places`/`place_*` tables, one contract suite on both twins; the wire operations and Markdown for search (`q`, `asOf`, `limit`), show (`counts`, `asOf`), children, tree (`depth`), footprints, links, names, overrides, geo (`kind`, `asOf`, `from/to`, `pick`); REST + MCP (`places`, `place_names` reads) + CLI `places search show children …`; `catalogue-config`'s `histmersion.places.*` (24 keys); the `FindingPlacement` port (replacing S6a's read-only implementation, shape kept); `place_aliases` through `util.identity` | `places.txt`'s GET and tool lines (every search variant, `geo?pick=nonsense` refused, the 404s); `PlaceServiceContract` on both twins; `map.txt`'s `/api/findings`, `/api/aggregate`, `geo_when`, `histogram` lines re-replayed against the real place service; read equivalence for the place reads on the copy |
| **S3** places: the hand-curated writes | add a point place (`add_place`), name add/rm (an imported name refused), override (kind, period, point), merge, remove, rename (with `place_aliases`, `PlaceReferable`, `PlaceSourceReferrer` into M4 W3's registry); `/api/site-types/refine`; the adopted schema's `places_apply_override`/`places_clip_to_land`/`places_sync_extent_footprint` called as master calls them | `written.txt`'s `places add` (+refused), `name add`/`add 2`/`remove` (+imported), `override kind and period`, `override point`, `merge`, `remove`, `rename`; `gazetteer.txt`'s `place_names`/`place_override`/`places` tool lines; the referrer suite (no dangling reference after a source rename/delete, G102); the catalogue lint rules (`place-kind`, `place-grid-point`, `place-imported-point-area`) through a test-side runner — `data.txt`'s lint rows; write equivalence on a copy for the place writes |
| **S4** the gazetteer: seed, extracts, load, rebuild, hierarchy, geocoding | `gazetteer_sources` records and the stores (`GazetteerSeed`, `GazetteerExtracts`, `GazetteerFolder`, `GazetteerDrop` over `util.storage`); the seed (the bundled Natural Earth land into `land`, the pinned extracts); `places import` (regions, sites), `places fetch` (job kind `places-fetch`), `places load` (dry run, then the job), `places rebuild`, `places build-hierarchy` (job kind `places-hierarchy`; `place_relations` from the footprints); footprints sync and clip to land; `Geocoding`; `seed_versions` | `gazetteer.txt` end to end (sources before/after, `init` + its job, the seed's tree, the loads — dry run, job, missing file, unknown source — a loaded place, a name by hand, an override, a place by hand, `rebuild`, every `geocode …` line, the lint/rows section); `written.txt`'s `places import regions/sites`, `build-hierarchy` (+job), `rebuild`; the job kinds render their detail lines |
| **S5** the basemap (`util.basemap`) | the PMTiles store over `util.storage`, `basemap-fetch` (job kind, stoppable), `/api/basemap` GET DELETE, `/api/basemap/fetch` POST, `/api/basemap/{layer}/{z}/{x}/{y}` GET, its config block | `rest-endpoints.md`'s basemap lines; the fetch through a recorded answer; the PMTiles cache dir compared file by file in write equivalence; the endpoint/store foundation is present; S5 is not met until S5b ports today's design |
| **S5b** today’s basemap design (owner, 2026-12-07; same slice PR) | bounded, pinned and redirect-checked range extraction; bbox/max zoom, focus regions, vector drop/keep-all and tile layers/keys; bounded on-demand caches; Natural Earth label builds; ETOPO1/GEBCO bathymetry; WebP/PNG terrain resampling; stoppable and resumable range work; public tiles and a relative status directory label | port behavior from master’s basemap service/fetch/on-demand/labels/terrain suites; replay master’s available basemap oracle lines and small derived fixtures; compare resulting cache trees and tile bytes. This remains required work in S5b, with no transfer to a later milestone and no enforcement deferrals. |
| **S6** the plugin kinds and the upstreams | `plugin-api`'s `EventCatalogue`/`CatalogueQuery`/`CataloguePage`/`CatalogueEvent` and `GazetteerSource`/`GazetteerPlace`/`GazetteerName`/`GazetteerRef`/`GazetteerRelation`/`GazetteerRights`/`GazetteerOpenSide` kinds (master's SPI, ported); the host's staged registries for them and `FirstPartySettings`' entries; the SPI surface snapshot (`plugin-api-api.txt`) updated; `upstreams-wikidata` and `upstreams-dating` (JSON through the AST, as #372 allowed) | the SPI snapshot test; host suites register a fixture catalogue and gazetteer through the testkit; `plugins.json` lists the kinds; nothing reaches a real upstream in CI; M7's media plugins reuse `upstreams-wikidata` — do not fork it |
| **S7** the first-party gazetteer and event-catalogue plugins | `plugins-gazetteers` (awmc, chronontology, cliopatria over `upstreams-wikidata`) and `plugins-events` (gvp, noaa, wikidata over `upstreams-wikidata`/`upstreams-dating`), each with its manifest grants; per-plugin testkit suites over recorded answers (master's `AwmcSuite`/`CataloguePluginsKitSuite` ported); the E-PLUGINSCAN allow-list on each; the host registers them, so `/api/places/sources` and `/api/events/catalogues` list them and `places fetch`/`events import` drive them through the guard | the testkit suites (recorded HTTP, no network in CI); the scan refuses a fixture naming `java.io.File`; the host suites (discovery, registration, generation, a settings change rebuilds only the named plugin); the drop-folder sources of `gazetteer.txt` (geonames, tgn, lpf) load in S4 without any plugin, so S4's proof never waits on S7 |
| **S8** events: model, store, reads | the events records (the four-point time span, dating, participants, edges, tiers, historicity, aliases), `EventService` with twins + one contract suite, `EventRepo` over `events`/`event_*`; every list filter (`text`, `kind`, `placeId`, `place`, `from/to`, `q`, `tag`, `tier`, `context`, `area`, `historicity`, `limit/offset`), `/api/events/geo`, corrections GET (`status`, paging), catalogues GET, leads GET (`from/to`); `catalogue-config`'s `histmersion.events.*` (46 keys); wire operations + Markdown + REST/MCP (`events`, `event_corrections`) + CLI | `events.txt`'s GET lines and `tool events`/`event_corrections` lines; `EventServiceContract` on both twins; read equivalence for the event reads on the copy |
| **S9** events: writes, import, rederive, candidates, links | put/patch/delete/rename event (`EventSourceReferrer`, `event_aliases`, `EventReferable`); corrections apply and the `event-correction-conflict` rule; `events import` (the stoppable `events-import` job over the registered catalogues, `event_import_parts`); `events rederive` (job `events-rederive`; the effective dating recomputed from the catalogue record and the corrections); `events candidates` POST (job `events-candidates`, through the `EventSourceFilter` port — `notYet` lines until the library's implementation is wired); links GET/POST (`EventLinkService`, `event_link_candidates`, `event_link_checks`, through the `PassageSource` port) | `written.txt`'s `event battle/fire/war/ash/gone/refused/patch/rename/delete`, `events import gvp`, `event patch imported`, `event links recompute/confirm/ash recompute`; `evidence.txt`'s `GET /api/events/{id}/links` and `tool event_links` lines; `EventImportServiceContract` and the links contract on both twins; write equivalence on a copy for an import plus a patch |
| **S10** attestations, leads, passages | `AttestationService` (add/rm/patch; search by citekey, `targetType`/`targetId`; the refusals — missing source, unknown target), `AttestationSourceReferrer`; `LeadService`; `evidence.passages`' `PassageSource` port (the catalogue owns it; the library implements it over `source_chunks`) | `evidence.txt`'s attestation lines (incl. `/api/attestations/999` 404 and the tool lines); `passages.txt` (the `/api/sources/{citekey}/passages` lines and `tool passages` Markdown, against the library's real chunks); `written.txt`'s `attestation place/event/renamed place/refused/missing source/patch`; `AttestationServiceContract`, `LeadServiceContract`, `EventLinkServiceContract` on both twins |
| **S11** map tiles, undated cells | `catalogue-model`'s pure tile part (`TileCoord`, `TileGrid`, `GridCell`, `TileCell`, `TileFeatures`, `VectorTileWriter` — the MVT encoder, pure, unit- and law-tested, ported first and pinned by the oracle's sha256 lines); `TileRepo`, `UndatedSiteRepo` over `site_undated_build`/`site_undated_cells`/`map_changes`; `MapTileService` + `TileCache` (ETag from master's captured request/version key, owner decision 2026-12-12); the `sites` and `events` layers with every filter (`undated`, `from/to`, `place`, `siteType`, `kind`, `text`, `tier`, `provider`, `license`) and the 404/400 lines; `/api/tiles/{layer}/{z}/{x}/{y}`; the `MapLayer` port (media implements it in M7); `PlaceSql`/`SiteTypesSql` the tiles embed | `map.txt`'s tiles section — status and etag identical; length and **sha256** identical except for individually proved feature-order differences under §3's owner-approved rule (2026-12-12); `map.txt`'s findings/aggregate lines with the full services; **tile equivalence on the live copy** (§4); **map budgets at live density** (§4), including the open cold first-read item in `acceptance.md` |

S5b continuation checkpoint (2026-12-11): streamed/resumable ranges, focus, vector
trimming/subsets, persistent demanded tiles, labels, bathymetry, WebP/PNG resampling,
download controls and request/boolean parity are implemented in `m6-s5b`. Complete
original-service archive and cache-tree comparisons, job descriptions, dataset credits
and the basemap registry/storage-entry comparisons are recorded in `acceptance.md` §4.
The owner's format-part decision and the separate basemap-infra raster edge are retained.
Current-base local verification passed all 383 aggregate suites and both native builds
and self-checks. Required GitHub checks and the evidence review gate #461's landing;
acceptance takes effect on that landing. No enforcement rule was weakened.

### Order and the points where the slices meet

```
S1 ─► S2 ─► S3 ─► S4 ─► S8 ─► S9 ─► S10 ─► S11
                  │       ▲
                  │       └── S6 ─► S7 ──┘ (the import loop needs the registered catalogues)
                  └── S5 (the basemap, independent, starts now)
```

- S2's `FindingPlacement` port is what M4's W2 calls to write `finding_places`; S2 lands before W2 needs the write
  direction, or swaps the implementation in the composition if W2 landed first on S6a's read-only shape.
- S3/S8/S9 register `SourceReferrer`s into M4 W3's registry; until W3 lands, `referrers.txt`'s catalogue lines are
  `notYet` by name (M4 §1's rule).
- S8's import needs S6+S7 (a registered catalogue; the `events import gvp` line replays with the gvp plugin's
  recorded answers through the testkit). S9's links and candidates need the library's `PassageSource` and
  `EventSourceFilter` (M3's reads); their `notYet` lines are named, and the contract suites run against an
  `InMemory` passage source until then.
- S11's tiles embed S2's `PlaceSql` and the site types; the `media` layer lines of `map.txt` stay `notYet` until
  M7 registers its `MapLayer`.
- S7 completes the site types handoff from S4: the `site-types` job and `POST /api/site-types/refine` use a typed
  refiner contribution from the Wikidata plugin. The host retains the plugin guard and manifest grants; the
  catalogue service selects mapped sites and writes their type and checked state. Both service twins and the job
  run against recorded or crafted HTTP answers, including dry runs, refresh and a bounded import.
- The web setup wizard (M10) calls S4's gazetteer fetch, S5's basemap fetch and the periods fetch (#392).

## 3. Oracles

Master's `CatalogueOracleSuite` builds its corpus through writes; M6 replays the ten files **as written**, over
HTTP against next's composition on a scratch `*_test` database, with the answer files copied unchanged from
`4bbd94b98` and the fixture SQL generated once by S1's tool on master (M3 §2's pattern; the periods replay of
#399 is the worked example). The steps that write another area's rows (`written.txt`'s `source hill/volcano` —
library M4, `figures`/`figure placed` — media M7) are fixture SQL or `notYet`, never hand-written. `exchange.txt`
and `data.txt`'s bundle sections are M8's (carried kinds, merge); their catalogue lines stay `notYet` except the
lint rows, which replay through a test-side runner until M8 owns `GET /api/lint`. `map.txt`'s tiles section compares
status and etag exactly, and length and sha256 byte for byte except for the owner-approved
feature-order rule (2026-12-12, `migration.md` §6): an `intended` tile must decode to identical layers,
layer metadata and feature multisets (geometry, id and every property, preserving duplicates), and next's
feature order must equal its deterministic InMemory twin order. Every other tile keeps the byte gate.
Upstream calls — the PeriodO fetch, the gazetteer fetches, the event
catalogues — go to the recorded answers (the testkit's replay server) in CI and in equivalence runs, for both
servers.

Per file: `places.txt` → S2; `gazetteer.txt` → S3+S4+S7; `written.txt`'s place/event/attestation lines → S3/S9/S10
(its `periods seed/import` lines are done, #399); `events.txt` → S8 (reads) and S9 (via `written.txt`); `evidence.txt`
→ S9+S10; `passages.txt` → S10; `map.txt`'s findings/aggregate/geo_when/histogram lines → S2 (with M3's services),
its tiles section → S11; `data.txt`'s lint rows → S3/S9; `periods.txt` → done.

## 4. Equivalence on the live copy (`../migration.md` §4.4, §4.5, §4.7)

Per slice, on scratch copies only, never the live database:

1. Restore the newest backup twice on the test cluster (55473) with lane-3 names (`histmersion_l3cat_master_test`,
   `…_l3cat_next_test`), the slice's tables, `instance`, and `place_names` only for the runs that need it (7.2 GB —
   M3 §4's rule: restored, used, dropped).
2. Master's installed server, isolated as M3 §3 ran it, on the first copy; next's on the second, each on its own
   port.
3. Run the slice's script against both: every oracle write step of the slice, then generated inputs (for S2/S3:
   every filter field, `asOf` across the kernel's range, an override then a rebuild, a merge of two loaded places,
   a rename with its referrers); read steps draw their arguments from the data (a sample of place and event ids,
   every facet, bounding boxes and periods around the densest areas, the requests the structured log recorded).
4. Compare the copies table by table (`COPY (SELECT … ORDER BY <primary key>) TO STDOUT` minus volatile columns),
   and the data directories (gazetteer extracts/folder/drop, the basemap, the seed) file by file. Every difference
   is a defect or a `../migration.md` §6 line.
5. **Tile equivalence on the live copy** (the M6 acceptance row): with both apps on their live-volume copies, GET
   a sample of tiles across the `sites` and `events` layers, zooms 0–14, viewports over the densest areas, with
   `undated`, `from/to`, `place`, `siteType` — the sha256 and length of each answer equal on both apps, etag semantics equal
   (a changed cell invalidates through `map_changes` on both).
6. **Map budgets at live density** (§4.7): tile render latency (p50/p95) and the map feed's (`/api/findings`,
   `/api/events/geo`) latencies on the live-volume copy, measured against master's figures on the same machine,
   recorded in `acceptance.md`; a budget next misses is a defect or a §6 line, and the fix is SQL on the adopted
   schema (a new index is a V117+ migration rehearsed on a copy), never a schema change at the cut-over.
7. Cross-reading (§4.6): master's data check and its read oracles run on next's written copy.
8. Drop both copies and the scratch folders; record the run in `acceptance.md`.

## 5. Risks and open questions

- **Live density.** `place_names` is 17.8 M rows (7.2 GB), `places` 1.82 M (2.3 GB), `finding_places` 1.75 M. The
  `InMemory` twins and the contract suites use small states only; everything at live volume runs on the database
  copies of §4. The tile budgets at live density are the milestone's real risk: the encoder is pure and pinned by
  `map.txt`'s sha256 lines, but render latency must be measured (§4 step 6) before M10's map can promise budgets.
- **Tile equivalence.** The sha256 lines of `map.txt` require master's exact MVT encoding and quantisation,
  except for the narrowly proved feature-order difference approved by the owner on 2026-12-12 (§3 and
  `migration.md` §6). S11 ports `VectorTileWriter` first, law-tests it, and only then wires the service.
  A SHA or length difference outside that rule remains a defect.
- **The plugin SPI grows two kinds** (S6), so the SPI surface snapshot changes with them (G99). Before the first
  release the version moves freely; MiMa starts at the release (#86).
- **`upstreams-wikidata` and `upstreams-dating` are new on `next`** — M4 P2 builds only the fetchers' upstreams.
  M7's media plugins also need `upstreams-wikidata`; M6 builds it once, M7 reuses it (S6's note).
- **Corrections and rederive.** Master keeps `events_follow_corrections` as a function of the adopted schema; on
  `next` the effective event is computed by the service and the `InMemory` twin models it as a pure function. The
  function stays in the schema where master's code paths use it; equality is proved by the `events.txt` correction
  lines and the table-by-table comparison of §4, not by editing the function.
- **`map_changes` and `site_undated_*` are trigger-maintained** in Postgres; the `InMemory` twin applies the same
  effects in the same write step, the contract suite checks both twins, and §4's comparison confirms the rows.
- **The event and place cards** (`/event/{id}`, `/place/{id}` pages) join media (M7) and research (M5); those lines
  stay `notYet`. M6 serves the counts and context parts (`?counts=true`, `?context=true`).
- **If a slice needs a migration:** V117+ only, rehearsed on a restored copy with the data check before it
  (`../migration.md` §3); the cut-over release adds none (§2).

## S5b implementation and review state (2026-12-11)

Configured bbox/zoom selection, focus, vector trimming/keep-all and tile filters, bounded
range requests, ETag/size pinning, atomic publication, resumable parts and persistent demand
caches are implemented. The vector build template is resolved through the granted listing.
Natural Earth labels, ETOPO1/GEBCO bathymetry and terrain resampling have complete original
archive comparisons. Retry, pacing, overfetch and free-space policies are configured.
Public download controls, job recovery/display, dataset credits and basemap storage details
share their server implementations across client surfaces. The acceptance record names each
proof and retains the limits of the separate About storage report.

The production service's private `Implementation` now owns the common logic. The public,
final `InMemory` adapter delegates over in-memory ports. The same eight-case service contract
runs through the production constructor with mounted storage and through the in-memory
constructor with in-memory storage. `Implementation` no longer inherits from `InMemory`;
E-SERVICE and capture/separation checking remain unchanged.

The branch has been rebased onto the current `next`, retaining acquisition wiring and
storage safeguards. All 383 aggregate suites, both native builds and self-checks, the
158-source package/import audit, both formatting checks and the strict documentation
build passed. Required GitHub checks and the evidence review gate #461's landing;
acceptance takes effect on that landing.
