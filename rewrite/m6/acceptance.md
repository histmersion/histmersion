# M6 acceptance (started 2026-12-07; closure audit 2026-12-14)

The M6 row of `../roadmap.md` (the catalogue: places, periods, events, attestations, map tiles; the gazetteer and
event-catalogue plugins), slice by slice: the evidence that it holds on `next`, what is in flight, and what is
missing and why. "CI" is the `next` workflow. This audit starts at `next-base`
`53b52608cc`. Sections 1 and 12 describe the current state; sections 4–11 retain
dated checkpoints, including failures subsequently resolved. M6 is **not accepted**: §14 (2026-12-26) re-reads the
last open slices under the functional bar, and only the owner's formal acceptance and two budget figures remain.

## 1. The slice state

| slice | state | evidence |
|---|---|---|
| periods (seed, PeriodO) | met (#386–#399) | `PostgresPeriodServiceSuite`/`InMemoryPeriodServiceSuite` on both twins, `PeriodsOracleSuite` (server) replaying `periods.txt` |
| **S1** the oracle fixture and harness | met (#407; `fixture.sql` re-captured with `source_chunks`, #482) | `CatalogueOracleSuite`, `PeriodsOracleSuite` (server) — the recorded lines replay end to end |
| **S2** places: model, store, reads | met (#408–#413) | `PlaceServiceContract` on both twins, `PostgresPlaceServiceSuite`, `PlacesControllersSuite` reads, `ListenerSuite` |
| **S3** the hand-curated writes | met locally; landed (#423, #429, #431, #436), both override twins and full-copy proof pass | PostgreSQL rematerialises only the edited place in its write transaction; InMemory recomputes named/point/polygon links from retained finding facts. The shared contract passes 16 cases on each twin; PostgreSQL also passes the shared-name placeholder regression. Full-copy override and reset return exact matching 200 responses after the existing listener timeout is applied (§12). |
| **S4** the gazetteer | met locally; landed (#437, #438, #446, #448), site-type handoff in #503, configured pruning in `b61bd15b88` | Both production consumers receive the configured set. The Chimney conversion, custom words, normalization and empty-set disabling pass their regressions. Both gazetteer twins, trigger/land cases and captured gazetteer replay pass in the final isolated run (§12). |
| **S5 / S5b** the basemap | met: S5 (1/7–3/7) in #451–#453, the rest of S5 and S5b in #461, merged 2026-12-11 with its required checks | Complete original archives and cache trees, job descriptions, dataset credits and basemap storage entries match the original records. All 383 aggregate suites and both native builds/self-checks passed on the current base. §4 records the evidence and the boundary with the separate About storage report. |
| **S6** the plugin kinds and upstreams | met: #460, merged 2026-12-11 | SPI generation 12 and `SpiSurfaceSuite`; `CatalogueHostSuite`; `PluginCataloguesSuite`; `PluginsConfigSuite`; crafted Wikidata/dating suites; `plugins.json` over the real composition |
| **S7** the first-party plugins | **met** (§14, 2026-12-26); landed in #503, production event adapter in `e2f19c74a6`, refinement's job answer settled by §13 | All plugin, host, SPI and testkit suites pass. Real contributions run under manifest grants, pacing, record validation and Chimney mappings. Full-copy GVP and Wikidata completed reports and stored name enrichment match master. Refinement's job response remains an owner proposal, separately listed in §12. |
| **S8** events: model, store, reads | met; landed in #504, 2026-12-13 | `InMemoryEventServiceSuite` 36 / `PostgresEventServiceSuite` 37 (the shared contract plus the S9 write cases), `PostgresGeometrySuite`, `GeometryCodecSuite`, `EventReadSuite` and `CatalogueOracleSuite` replaying `events.txt`; the 2026-12-12 restored-copy proof: 3,525 reads, 0 differences outside §6 — the 35 Zanclean differences are gone with the −10,000,000 bound (§6 "S8 restored-copy re-check"). This is historical evidence, not a run on the 2026-12-14 backup. |
| **S9** events writes/import | **met** (§14, 2026-12-26); landed in #504, production adapter and replay corrections committed, 202 job starts in §13 | Both original import/patch captures replay as `Same`; fixture and answer bytes are unchanged. The full-copy run matches completed GVP/Wikidata imports, the stored event-id mapping, the successful 200/200 patch and ordered enriched names. Job-start 200 versus master's 202 remains an owner proposal (§12). |
| **S10** attestations, leads, passages | met; landed in #504, 2026-12-13 | Review items 1–8 checked in code: reader-only reads, missing/renamed events refused or followed, master's recompute rule, live link settings, total `COLLATE "C"` orders, aliases from the shared state, next's captured fixture byte for byte; catalogue-owned source references with contracts on both twins; `AttestationServiceContract` 5+5, `EventMatcherSuite` 4, `EvidenceControllersSuite` 2; `CatalogueOracleSuite` replaying `evidence.txt`, `passages.txt` and the attestation lines. §6 records the evidence-surface differences. |
| **S11** tiles | **met + budget re-run** (§14, 2026-12-26); landed in #512, cold p95 closed in §13 (57.46 / 61.55 ms); the first-read maxima and the changed-cell read are re-measured at M12 S1 | The captured replay passes 106 exact successes, 76 individually checked ordering differences and three refusals. The newest-backup full run checks 726 requests and proves all 258 sites / 83 events byte differences individually against the InMemory order, with zero field/status/ETag/conditional differences and passing invalidation probes. Sites first p95/max remain 142.29/2,188.59 ms; events max is 199.39 ms (§12). No latency waiver is claimed. |

The roadmap's three gates are audited individually in §10. `map.txt`'s twenty
feed/aggregate reads and four tools replay; its sites/events tile responses are
classified individually. Its 91 media tile lines remain M7's. Both full lint
answers and bundle/exchange work remain M8's; the catalogue-owned lint rows have
their own replay. The two event import/patch captures now pass; the remaining
technical gates are recorded in §12. Passing historical p95 measurements do not close the cold
interactive target or the live runner's separate byte gate.

## 2. Deferred items

- **The land seed, the footprint sync and the clip to land** belong to S4 and are covered there: on Postgres
  `PostgresGazetteerServiceSuite`'s "on Postgres the land rows land, the `places_clip_to_land` trigger clips the
  polity and the extent footprint syncs" watches the `land` rows land, `geom_clipped` set by the trigger and the
  `place_footprints` extent row synced by `places_sync_extent_footprint`; on both twins
  `GazetteerServiceContract`'s "the land seed and the clip round trip" proves `replaceLand` → `importBatch` →
  `reclip` (idempotent), with the `InMemory` twin counting the polities with geometry on `reclip`.

## 3. Accepted differences

- The name writes are the separate MCP tools `place_name_add`/`place_name_remove` (master had them on `place_names`),
  recorded in `McpContractSuite.differs` and `migration.md` §6; accepted by the coordinator.

## 4. S5b implementation evidence and review

The implementation and original-record comparisons below have passed current-base local
verification. Acceptance takes effect on #461's landing after its required GitHub checks
pass and the M6 review hold is cleared against this evidence. The continuation on `m6-s5b` adds:

- A pinned HTTP streaming consumer with configured head and chunk bounds, atomic storage
  producers, streamed range parts and bounded storage reads during final assembly. Each
  redirect is checked again. Cancellation preserves the previous archive. Completed parts
  are reused only for the same URL, ETag, total size and extraction policy.
- Named and automatic terrain focus plans, separate permanent archives and work directories,
  focus-first deeper reads, focus status/version information and focus/cache removal.
- Vector drop/keep-all, kind and geometry subsets, zoom gates and property-key trimming.
  The extract records its vector policy; on-demand reads reuse its build URL and policy.
- Persistent bounded vector/terrain tile caches, negative entries, LRU eviction and an offline
  retry pause. An injected-clock runtime gate paces demand requests. A fair per-layer semaphore
  now applies the configured concurrency to range requests; distinct coordinates overlap while
  duplicate coordinates share one producer. Cache mutation and remote initialization have separate
  locks. Concurrent failure deadlines are monotone and interrupted producers release waiters and
  request permits. Sixteen-reader tests cover independent and duplicate coordinates.
- Fetch bbox/zoom/focus/keepAll, remove focus/cache and tile layers/keys on the wire. Boolean
  flags and available/present answers now match master's booleans. Status paths and error
  text reveal no absolute cache paths. Source/date/filter metadata is indexed with the file.

Master at `097d9e7d49180b4add395f3e21a9276f6ea7ffd6` has no dedicated basemap endpoint-answer
file, but has basemap lines in `registries/routes.txt`, `registries/data.txt`, `data-tree.txt`,
`data/storage.txt`, `job-kinds.txt` and `acquisition/licence.txt`. `BasemapMasterRoutesSuite`
replays the four request descriptions from the unchanged route lines in
`oracle/basemap/master-routes.txt`. Response shapes are compared by `OpenApiContractSuite`.
The complete combined cache tree is now replayed in memory and on a mounted directory,
including all file bytes, sizes, hashes and directory entries
([recording and comparison](cache-tree-proof.md)). The original fake-URL run first matches
every committed basemap tree line; a second original run supplies HTTPS source URLs for the
new outbound policy. `BasemapJobKindsOracleSuite` compares the registered kind and every
subject against the unchanged original basemap section. The combined replay also compares
the three actual queued descriptions. `BasemapCreditsOracleSuite` compares all seven fields
of all seventeen original dataset records through the shared handler and REST, checks the
generated CLI catalogue, and compares MCP with the same Markdown. The CLI rendering suite
checks dispatch of the discovered credits command. `BasemapStorageOracleSuite` compares
the actual catalogue owner, its four stores and three basemap caches with the unchanged
original registry. It compares all thirteen fields of the actual missing-basemap entry,
the populated 6,000-byte archive/unfinished-download/cache scenario, all three cache labels
and a custom registered cache's label and holding key. REST, MCP and the generated CLI
catalogue expose the same settings-read report; callers without that grant are refused
(ADR 0065). The wider About storage report remains incomplete.
`BasemapOracleSuite` remains a crafted local-HTTP answer test, not a master-answer replay.
The master-derived label tile keeps SHA-256
`4cf3d7d6f62ecdc437a692fb3f31ab6524cb4d3d789e4d90e077976502cf48c7`, including through
keep-all extraction. Generation has its own complete-archive proof below.

A minimal compile reproducer established an **E-CONST blocker** for fixed format values:
MVT label extent `4096`, VP8L color-cache multiplier `506832829` (`0x1e35a7bd`), and GeoTIFF
field tags `33550`, `33922`, `34735`, `42113`. Each fails with
`[E-CONST] <value> is a constant in code: a port, limit or size belongs in reference.conf`.
The reproducer was removed from compiled sources and retained in the named lane handoff.
The owner resolved their representation in #464: binary codecs belong to `boundary-raster`,
whose format kind permits fixed format identifiers while keeping the other checks enabled.
The 2026-12-10 continuation implements PNG RGB/RGBA decoding and encoding, signed-strip
GeoTIFF grid parsing (including the four tags), and MVT label encoding with extent 4096
there. The 34 codec tests include byte-level MVT fixtures, every PNG filter, hostile input
and allocation limits, ranged TIFF metadata, PixelIsPoint and no-data handling. #466 adds
the basemap-infra dependency as a separate enforcement-only edge. No suppression or new
deferral was added. PNG, WebP and Terrarium are integrated with the terrain tile service below;
the signed GeoTIFF reader supplies the GEBCO generator. The production implementation owns
the common behavior, and the in-memory adapter delegates to it as described below.

The next format helper, `Terrarium.resample`, interpolates decoded elevations rather than
RGB channels and returns an opaque terrain raster. Eight tests cover channel carries,
pixel centres on both axes, absolute descendant coordinates, all supported zoom depths,
rectangular and single-pixel input, alpha handling, invalid coordinates and output budgets.
It is a pure helper used by the bounded infrastructure sampler below.

The raster boundary now also decodes lossless WebP. Forty-four tests include exact pixels
from 36 independent libwebp streams, all fourteen predictor modes, signed colour transforms,
palette packing, spatial entropy groups, cache references and overlapping back-references.
The remaining cases check RIFF framing, versions, extended canvases, animation refusal,
pixel budgets, truncation and bounded damaged streams. The codec has no added dependency.
It is wired to ancestor lookup.

`TerrainSampler` now separates the model's ancestor search from raster decoding in infra.
Exact focus and demanded tiles retain priority. Fallback searches nearest ancestors, with focus
before base at each level, and stays within the deepest base/focus/enabled-demand zoom. It stops
at the nearest stored parent even when that parent cannot be decoded. Configured depth, input
bytes, expanded gzip bytes and image pixels bound the work. Separate bounded decoded and rendered
caches identify parents by content hash and gzip flag; a changed file cannot reuse old pixels.
Zero cache limits disable retention and zero ancestor levels disable fallback. Four documented
`basemap.sampling` settings are wired by the composition root. Six raster sampler tests, four
bounded-gzip tests and ten ancestor tests cover pixels, budgets, source priority, offline fallback,
depth ceilings, corrupt nearest parents, changed base contents and removed focus archives.

Natural Earth generation is now wired from configured files through the existing checked HTTP
client, the typed feature parser, sparse vector-tile generator and atomic archive writer. Feature,
tile and byte limits are configured; dry runs report the configured estimate without contacting
the source. Source failures, budget exhaustion and cancellation preserve the previous archive.
The writer retains the padded prefix, payload order, deduplication, run lengths, metadata and
leaf-directory layout of the pinned implementation. The raster boundary owns its format sizes.

`NaturalEarthOracleSuite` compares the complete generated file against master
`097d9e7d49180b4add395f3e21a9276f6ea7ffd6`. Its committed synthetic fixture covers 165 tiles and
39,342 bytes. A manual run with all five pinned public Natural Earth 5.1.2 files also passed:
3,574 names, 11,174 tiles and all 6,460,482 archive bytes identical, including three leaf pages.
It reuses the reference's actual fetched-at instant through the injected clock; no byte or JSON
normalization is applied. The source hashes and reproduction command are in
[`naturalearth-proof.md`](naturalearth-proof.md). Parser (8), tile generator (6), acquisition and
atomic publication (6), and canonical MVT/runtime-coordinate tests cover the constituent behavior.

The shared archive planner now accepts inline or staged tiles. The ETOPO1 acquisition path
plans inclusive coverage in tile-identifier order, estimates dry runs without HTTP, checks disk
reserve, paces new requests, saves 404 markers and resumes downloaded parts. Publication streams
bounded blocks and verifies staged lengths and hashes before the atomic replacement. Eight
acquisition tests cover coverage/budgets, metadata, deduplication, resume, disk refusal, damaged
parts and cancellation. The compact and full-world Natural Earth byte comparisons still pass.
Demanded template tiles now share the bounded persistent sea cache, request pacing, concurrency,
duplicate-request coalescing and offline retry pause. Three additional acquisition tests prove
plain template GETs, offline restart, saved 404s, response limits, host grants and the zoom ceiling.
The composition root now selects ETOPO1 or GEBCO from the typed source setting and supplies
the download, sampling and disk budgets; demanded sea tiles continue to use ETOPO1.

The raster boundary can now plan geographic grid windows and contiguous row runs within the
request budget, decode bounded signed samples, and render finite elevations as Terrarium pixels.
Fifteen GeoTIFF and ten Terrarium tests cover these helpers, including far-away windows that
must not wrap integer bounds and windows reused against a smaller grid.

GEBCO acquisition now plans bounded metadata and intersecting row runs, pins remote ETags and
sizes, resumes staged runs, caches bounded rows and averages four valid quarter-pixel samples.
Outside-region edge gaps use a lazy ETOPO1 fallback; no-data interior gaps stay zero. Fifteen
tests cover planning, row caching, rendering, HTTP pinning, dry runs, disk refusal and atomic
publication cancellation. Both mounted and in-memory stores exercise bounded row reads.
`SeaFloorOracleSuite` compares complete archives made by the unmodified original service at
the pinned master: ETOPO1's 16,922 bytes and GEBCO's 19,467 bytes match without normalization.
The committed fixture tool replaces only HTTP and job scheduling and reads no database.
Hashes, input geometry and reproduction commands are in [`seafloor-proof.md`](seafloor-proof.md).

Demanded archive reads now retain the original remote-directory layout across restarts. Saved
prefixes and compressed leaves are size-checked before bounded disk reads. Uncached data ranges
still use the saved ETag and total size; a changed version or URL rebuilds remote metadata.
Thirteen demand tests cover root and leaf reuse, malformed files, byte ceilings, version changes,
failed metadata writes and concurrent readers. The complete workload comparison is recorded in
[`cache-tree-proof.md`](cache-tree-proof.md).

Available layers now report their on-demand settings, persisted tile count and bytes, relative
cache directory and active offline retry instant. Status performs no HTTP requests. Four
additional demand tests cover cold disk counts, negative entries, disabled settings, pause
expiry, availability gating and safe wording for unreadable caches. A handler and JSON round trip preserves every field, including
the Boolean and 64-bit byte ceiling. OpenAPI comparison confirms the original `onDemand` shape
exactly; the corresponding missing-field difference has been removed from the contract list.

The remaining status fields are restored: actual usable bytes, configured canonical regions,
Readable/Physical style omissions and the original hints. Seven pure wording tests preserve
the legacy three-hint answer exactly; four status tests cover space, regions and safe failures.
Shared mounted/memory contracts and the handler/JSON round trip cover the complete fields.
Four bounds tests distinguish the original `world` keyword (±85.05°) from explicit numeric polar
bounds (±90°). ETOPO1's full archive comparison now uses the keyword directly; it reproduced
the previous four-byte length difference and passes without changing the original reference.
The four missing-field schema differences are removed; requiredness differences remain explicit.

Bathymetry status now keeps the extract's recorded top-level attribution independently of the
source configured for the next fetch. It adds ETOPO1's outside credit only with enabled
on-demand fetching and different credits, matching the original wording. Metadata is parsed
once per indexed version, including external archives without a Histmersion block. Pure and
storage-backed cases cover blank/equal credits, disabled policies, replacement, absent/corrupt
archives and provenance. The two complete sea-floor replays also check retained archive credit
after a configuration change. Generic extracts and the combined cache-tree replay also compare
every metadata byte against original-service recordings.

Ordinary and focus range extracts now reserve unfinished parts plus the complete replacement,
with another check before each missing part and publication. Vector trimming includes raw and
filtered work. Natural Earth checks its generation budget before HTTP and its exact output before
publication; the sea-floor paths share that final check. Fourteen space cases cover reserve and
64-bit boundaries, changing free space, completed/incomplete resume parts, focus, vector reuse,
labels, dry runs, memory stores and safe failures. No reference archives or schema answers change.

The existing basemap request timeout now overrides the shared HTTP default throughout listings,
redirects, ranges and streamed parts. Pinned downloads and streams honor the override; real
delayed-header/body regressions reproduced both omissions before the adapter fix. Default and
large-timeout controls still succeed, configuration rejects nonpositive values, and the basemap
range suite traces the override through a complete redirected acquisition.

Configured retries and extraction pacing are restored. Six pure policy cases retain the original
slowdown statuses, backoff and numeric/date retry headers. Twelve acquisition cases check bounded
retries, streamed range/ETag retention, partial-body refusal and resumption, redirected append
failures, cancellation, interruption and independent demanded-tile pacing. The extraction gap
starts after response completion; an injected-clock regression reproduced the shorter interval
before the fix, and two runtime cases cover the gate's entry and completion deadlines.

Generic vector, terrain and focus extracts now match five complete original archives, including
metadata, zoom clipping, duplicate payloads and an alias across a request gap. Their coalesced
requests match the original trace. The existing overfetch setting is wired through, with four
pure boundary cases and a configuration round trip. [ADR 0062](../../docs/adr/0062-original-range-extract-layout-and-overfetch.md)
records the shared writer, staged slices and original-service evidence. The combined workload
also matches every surviving file and directory. Dataset credits retain every original row
and field in stock configuration, served by one operation on REST, MCP and the CLI.
The basemap registry and storage-entry comparisons now run against the actual contribution
and report. This does not establish parity for the broader About report, its database and
backup measurements or its background cache. The current full test and native-build proof
is recorded below; required GitHub checks and review gate the landing.
The earlier E-CONST
result is resolved by the format boundary. No remaining requirement is transferred to a later
milestone or accepted as a behavioral difference.

Public pause/resume/cancel operations now share one jobs controller across REST, MCP and the
generated CLI. The basemap worker contributes its kind through `Job.Kinds`; unknown or
non-stoppable kinds are refused. Stops are acknowledged only after the acquisition returns,
and a continuation is consumed once. Resume repeats the original requested plan through
normal staged-part reuse, refuses after restart and preserves its continuation when another
fetch holds the worker. Starting and resuming reserve the worker before job publication.
Both job-store twins check retained progress, cancellation reasons and lost races. Fourteen
basemap controller cases include blocking acquisition, duplicate drains, admission and busy
resume. The server replay exercises actual REST pause and MCP resume, early-resume refusal,
REST/MCP cancellation and the complete original output archive. Readers are offered none of
the three generated CLI commands and cannot invoke the controls. [ADR 0063](../../docs/adr/0063-cooperative-basemap-job-controls.md)
records the lifecycle. The full continuation passed all 357 aggregate test tasks with the
test database on port 55473, and both native builds and self-checks.

Job display now retains the original subject priority and wording for citekeys, initialization,
merge plans, vacuum, acquisition rechecks, basemap purposes, event imports and media imports.
The original complete job-kind record is retained unchanged; the production renderer supplies
the subjects compared against its basemap section. The combined workload's original queued
descriptions are retained as raw TSV for both URL modes. Its in-memory and mounted replays
compare all three HTTPS descriptions, including named and automatic focus regions. Fetching
stores that description in `detail.about`; focus defaults use the configured on-demand terrain
zoom. [ADR 0063](../../docs/adr/0063-cooperative-basemap-job-controls.md) records the display boundary.
This checkpoint passed all 358 aggregate test tasks without cached results, both native builds
and self-checks, both formatting checks and the strict documentation build.

Ending-write recovery now retains the original five-attempt limit and one-second delay for
database connection failures. Expected state conflicts are not retried. Ten injected failure
cases cover completion, failure, pause and cancellation, bounded exhaustion, cancellation during
backoff and committed pauses whose responses were lost. A pause remains resumable even when the
connection outage consumes every remaining read attempt. Each retry releases the lifecycle
lock during its delay and checks the current stop request before writing completion.

The production startup hook now reconciles queued and running jobs of the registered basemap
kind through the existing job-service operation before starting workers or listening. Paused
and final rows remain unchanged. Four startup cases also cover recovery refusal before the
converter starts and retain the existing OCR startup/processing checks. The shared recovery
contract checks paused-row preservation on both job stores. Startup failures return typed
problems to the process entry point.

The worker now returns typed claim and exhausted ending-write problems to the process entry
point's existing logger. Twenty-six worker cases observe success for normal/recovered work,
the retained failure cause, a clean later drain, and claim-time database/cancellation races.
The queue-to-worker handoff reserves its slot before removing the queued entry and releases
it on every claim outcome. The REST/MCP replay and listener cases also check drain results.

The production service no longer inherits from its in-memory adapter. Common logic lives
in the private production implementation, and the final in-memory adapter delegates over
in-memory ports. The existing shared service contract now calls both constructors: all
eight cases pass with mounted storage and all eight pass with in-memory storage. The
current-base integration run also passes all storage suites and the acquisition replay,
storage-report replay, MCP catalogue/permissions and OpenAPI contracts. Enforcement is
unchanged.

Current-base verification on 2026-12-11 passed all 383 aggregate suites without cached
results, including all 42 server suites, against the test-only PostgreSQL cluster.
Both CLI and server native builds and self-checks passed; the server loaded all 748 settings
and confirmed that no default database is configured. The package/import audit passed all
158 changed Scala sources, both formatting checks passed, and the strict documentation
build passed. Application sources were unchanged throughout this verification. The original
archives, cache trees and raw records were not re-recorded to obtain these results.

Earlier verification of this continuation: basemap model (15), infra (35), surface (6), config (3);
HTTP infra (22), HTTP config (1); storage infra (29); runtime (including the injected-clock
rate-gate test); SettingsContractSuite (6); server BasemapOracleSuite (1), master routes (1)
and OpenApiContractSuite (2); server compile; uncached architecture ConceptSuite (5); the
format-check script. All passed at the checkpoint. Some unchanged suites used sbt's result
cache; changed suites and the architecture suite were executed. The handoff records exact
commands and the intentionally failing E-CONST reproduction.

## 5. S6 local evidence (2026-12-07)

Generation 12 adds the event catalogue and gazetteer kinds, their data records and generation-scoped registries.
The host withdraws both kinds on failed registration or credential resolution, carries retained contexts during
targeted rebuilds, and lends implementations only inside the guard. The testkit supports both kinds through its
existing offline/stub/record/replay transport; its per-call HTTP uses the owning plugin's manifest and credentials.
The `plugins` operation reports contributed kinds on REST, MCP and CLI. Its `plugins.json` fixture is crafted.

`upstreams-wikidata` supplies shared entity URLs, class mappings and ranked claims for S7 and M7;
`upstreams-dating` preserves master's BCE/CE arithmetic, precision windows, uncertainty and rederivation rules.
Both compile with the existing safe/separation/explicit-null policy. All new upstream records are crafted;
no live upstream, personal data or request-header recording is involved.

Verified locally: server and CLI compilation; plugin-api (12 tests), util-plugins-model (10), util-plugins-infra
(57, including the generation snapshot and 3 catalogue host tests), util-plugins-config (16), plugin-testkit
(18), upstreams-dating (5), upstreams-wikidata (4), architecture (7, forced with `testOnly *`).
The seven server suites (33 tests) cover `PluginsListingSuite`, `McpSuite`, `McpContractSuite`, `ListenerSuite`,
`OpenApiContractSuite`, `FirstPartyPluginsSuite` and `PluginBootSuite`; CLI tests (18) include the new kind
rendering. All passed. These checks cover 180 tests; the whole build test suite was not run.
The snapshot helper matches 2,138 public/protected JVM signature lines and refuses deliberately changed
signatures under the same generation. The repository format check and an explicit format check including new
untracked sources passed; `git diff --check` passed.
No protected enforcement path, dependency edge, allow-list or existing deferral changed.

Integration verification on 2026-12-10 rebased the plugin stack onto the merged library and typed-operation
changes. Acquisition and plugin endpoints use typed exchanges with their original routes and codecs. The complete
aggregate `testOnly *` passed, including 2,131 JVM tests in 337 suites, the JavaScript and browser suites, and the
database contracts on the scratch cluster. The repository format check passed. The storage tests retain both the
plugin file guard's refusal of symlinks and the converter directory capability's containment checks.
Both CLI and server native builds and self-checks passed on the same implementation.

## 6. S7 and S8 evidence

### S7 local evidence (2026-12-12)

The first-party AWMC, ChronOntology and Cliopatria gazetteers and GVP, NOAA and Wikidata event catalogues
register through their own manifests. Their suites replay master's public dataset answers or explicitly crafted
transcripts through the testkit. No new upstream request was sent, and no request header, credential or personal
contact was recorded. The safe plugin parts retain their existing policy and dependencies.

SPI 13 adds reviewed in-memory ZIP decoding and root-locale text conversion. SPI 14 adds a staged site-type
refiner with per-call granted HTTP and host pacing. Its 2,258 public/protected signature lines are pinned;
generation 12 and 13 records remain unchanged. The testkit public API record adds `refineSites` and its missing
refiner problem. The Wikidata plugin walks bounded, cached superclass edges and uses all 76 of master's curated
class mappings with the same preference order. The SPI and domain classifications are separate enums with
explicit wire values. Legacy stored site-type text is retained by place reads.
The Action API uses master's separate one-second pace, default maxlag zero and two superclass steps;
replays use a zero API interval while the SPARQL interval remains one minute, catching accidental coupling.

The host exposes the registered sources and catalogues, submits gazetteer fetches through the existing jobs
runner, and runs site-type refinement through a catalogue service with both twins. Imported batches retain all
seen references; repeat imports keep names stable and refresh changed owned places. Cliopatria's imported
parent edges survive batching and are swept with removed places. Refinement selects only mapped Wikidata sites,
persists answered untyped sites as checked, leaves missing answers eligible for retry, and supports dry runs,
refresh and a positive limit. Nonpositive limits retain master's uncapped meaning. The server compile graph
still cannot reach upstream implementations.

Local checks passed: gazetteer plugins (10 tests), event/refinement plugins (15), Wikidata upstreams (5), API
(15), testkit (23), the plugin-host suites including registry refusal/withdrawal and SPI surface checks, both
gazetteer service twins (15 in-memory, 16 Postgres), both refinement service twins (three each), places and
gazetteer controllers (17 and seven), and the server discovery, listings, jobs, MCP and OpenAPI contracts.
`CataloguePluginsHostSuite` has seven cases, including cross-layer vocabulary compatibility and attribution.
Architecture has seven passing cases; all 24 CLI tests pass. Database tests used only port 55473 and
scratch names ending `_test`. A combined database run hit the existing 30-second test timeout during schema
setup; rerunning the Postgres suites separately passed without changing timeouts or schema.

All 153 enforcement tests, eight build canaries and 161 canary coverage entries pass. The scan canary requires
the refusal diagnostic from both new plugin parts and the external fixture. The package/import audit covers
all 81 changed module Scala sources; the repository format check and `git diff --check` pass. The named-argument
refactoring tool has fixtures for qualified constructors, existing names, defaults and idempotence; the original
local-method fixture still passes. No rule was loosened and no protected owner file changed.

The `plugins.json` contract deliberately changes its two SPI values from 12 to 14 and adds the refiner kind;
the other fields are unchanged. MCP records the added `event_catalogues` tool. OpenAPI records the additive
catalogue listing and the refinement request body: nullable flags, the `RefineBody` schema name and principal
attribution follow the other place writes. The existing proposed 200 `{pending, job, applied}` response remains
in `migration.md` §6 for review. Master's oracle answer files were not re-recorded. Full aggregate and native
image builds were not run for S7.

### S8 review and remaining proof


The 2026-12-10 integration preserves the library composition and migrates all six event
operations to typed `Input`/`Output` exchanges. List, map and lead reads now propagate
source-filter failures. Optional dating rows remain `Option` throughout the repository.
Lead requests preserve their page size and offset, and event pagination computes the
next offset without integer overflow. Lead eligibility is applied before counting and paging
on both twins. The replay rounds only `km` fields, as the pinned
master harness does; a regression preserves the exact other numeric fields and array values.

The event reads restore the checkpoint before the evidence link-list: the master harness
records `events(url)` before `evidence(url)`, whose `event_links` period tool adds the proposed
`zz_war` candidate found in the final dump. The replay removes exactly that later candidate
before the read phase and asserts that one row was removed. The original fixture and answer
bytes remain unchanged. The event detail and both lead reads are compared as `Same`, so
fixture timing no longer counts as a product difference.

The next review fixes undated ordering on both list and lead pages. A shared undated
fixture first reproduced the in-memory failure while Postgres passed, then passed on both
after the ordering correction. GeoJSON crosses `Event.Geometry.Codec` as typed points,
lines and rings (ADR 0048). The in-memory map now uses their actual anchors and catalogue
size annotations; area filtering compares their envelopes, including edge contact and
inherited-place geometry. Shared service cases check the resulting coordinates, and
`PostgresGeometrySuite` compares ten geometry examples and four windows directly with
PostGIS. Seven format tests cover parsing, holes, mixed and empty collections and refusals.

Regional outlines now simplify at the requested tolerance while preserving rings and their
topology. Thirty-six exact JSON comparisons with PostGIS cover holes, multiple polygons,
extra coordinate ordinates and six tolerances. The shared outline case checks inherited
clipped geometry, the original anchor, explicit event geometry and the requested tolerance.

Nearby findings now use a typed local projection, bounded periods, the repository's envelope
predicate and WGS84 distances. The shared case checks inherited geometry, year boundaries,
missing coordinates, unbounded periods, stable ordering and configured limits. Its lead checks
exercise both default and requested distance/year margins. The plan's separately named M5/M7
article and media joins retain their existing prerequisites.

The entry's related records now follow the repository's ordering on both twins: datings by
citekey, edges by kind and endpoints, participants by role and actor, conflict corrections first
then target/field/id, catalogue records by provider/id, and proposed candidates by descending
score then citekey. The fifteenth shared case seeds these records in another order. It passed
on PostgreSQL and failed on the in-memory service before the fix, then passed on both. The
same case checks a correction page with offset one and the largest integer limit; restoring
the old integer-addition pagination independently reproduced its empty-page failure.

S8 remains held while its review and the plan's read-equivalence run on the restored corpus
are completed. This proof is required by the slice; it is not transferred to a later slice.

### S8 restored-copy read equivalence (2026-12-11)

The run used `histmersion-20261211T025333Z.dump`, the newest backup listed by the installed
CLI. The preflight had 16.85 GB free, above the required 9 GB. Following the owner's read-only
exception to plan §4's two-copy procedure, one partial restore served both servers:
`histmersion_l3s8_test` on port 55473. The complete schema and data for every `event*` table,
`places`, `sources`, `findings`, `finding_places`, `source_chunks`, `attestations`, `corrections`,
`instance` and `flyway_schema_history` were restored. The schema remained V116; neither server
applied a migration. No live database or backup file was changed.

The copy held 4,247 events, 1,818,744 places, 1,371 sources, 16,554 findings, 1,807,470
finding/place links, 138,459 source chunks, 127 attestations, 4,267 catalogue records and
4,562 event link candidates. It had 4,057 dated/approximate events and 190 imprecise events,
no fully undated event and no correction. Undated and populated-correction behavior therefore
continues to be exercised by the unchanged oracle and shared synthetic twin fixtures, rather
than being claimed as a populated live-copy sample. Twenty-five events had open date bounds.

Master was the installed native server built on 2026-12-04, as in M3, on loopback port 18478.
Next used this worktree's compiled runtime classpath and pinned JDK on 18479. Each had its
own empty configuration, HOME, data, initialization, logs, spool and backup directories under
`target/`; runtime management and agents were disabled, upstreams pointed at the isolated
closed loopback port, and next used a separate instance-lock key. Reads were trusted local
requests. Database statistics reported no updates or deletions in the restored read tables.

The permanent tool is [`events-read-equivalence.py`](../../scripts/dev/events-read-equivalence.py),
with seven focused Python tests beside it. It selects arguments from every stored kind,
historicity, tier and all 1,508 source tags, the five densest event places and centuries,
dated/imprecise records, open bounds and the stored central-zero date. It checks every S8
filter, combinations with context/tier, repeated tags/places, literal SQL wildcard characters,
empty/reversed bounds, paging and past-end offsets. Object member order is immaterial;
arrays, geometry, timestamps, distances and numeric values are compared without rounding or
field removal. Boolean/number differences are distinguished. HTTP 500 responses always fail.

| Read | Full rerun requests | Remaining differences after fixes |
|---|---:|---:|
| REST event list | 1,643 | 24 |
| REST event geo | 1,643 | 0 |
| REST event detail | 45 | 0 |
| REST missing event | 1 | 0 under §6 |
| REST corrections | 20 | 0 under §6 |
| REST catalogues | 1 | 0 |
| REST leads | 28 | 0 under §6 |
| MCP `events` list | 88 | 11 |
| MCP `events` with id → `event` | 45 | 0 |
| MCP `event_corrections` | 5 | 0 under §6 |
| **Total** | **3,519** | **35, all one blocked record** |

The first pass made 3,507 comparisons and reported 240 differences before the more precise
error-projection allowances. The full rerun above added six detail/MCP pairs for open bounds
and central zero. A 231-read focused pass exposed the remaining paging Markdown omission;
the final 233-read focused pass repeated detail, missing, catalogues, corrections, leads and
all MCP cases after that fix. Only the same eleven out-of-range MCP calls differed.

The corpus found and the worktree fixes:

- Event list and lead defaults came from `personal.list-limit` (200) rather than `limits.search`
  (20), and requested limits lacked the `limits.max-page` cap. Corrections retain their separate
  original default of 50. The event graph now rebuilds for the search/max-page settings.
- SQL string escaping disabled the LIKE escape character, losing literal `%`/`_` matches.
  A shared contract exercises both text and title on lists and maps on both twins.
- Candidate passages were encoded JSON strings. They are now typed records with name, quote,
  start, end and context, with stored JSON projected at the repository boundary. Both twins
  check the structured passage; live-copy detail answers match the original objects.
- Event creator metadata flattened an automated agent to a string. Events now use the existing
  structured `Creation` wire record. Its existing wording also preserves missing timestamps
  without adding `at ?`. Both twins check the JSON and Markdown over HTTP/MCP.
- Central zero was rendered as 1 CE in geo dating. It retains the original 1 BCE display,
  with a pure regression and a shared map case, without constructing a historical year zero.
- MCP event pages omitted continuation/full-set and past-end hints. Pure Markdown tests cover
  first, last, complete, empty and large-offset pages; both HTTP/MCP twins check live reload.

The §6 allowances used were the existing new `Error`/area-problem rows (lines 155 and 159),
the existing MCP registry-projection row (line 188), and the S8 operation/argument/error row
(line 216): `query` → `text`, `events` with id → `event`, correction `id` → `event`, the missing
event case, four unknown-status REST refusals, three empty-bound request refusals, and one MCP
unknown-status projection. The comparison checks the expected classifications, statuses and
remaining MCP fields. The nine refused answers are not counted as defects. The new §6 rows
for `events.corrections-limit` and `events.full-set-max` document configurable versions of
master's literals 50 and 500; they authorize no response-data exclusion.

The remaining blocker is `wikidata_q3612703` (Zanclean flood), whose stored span is
−5,340,001 to −5,310,002. `Year`'s current minimum is −5,000,000. Each of the 24 affected REST
reads returns 500 `Fault`, `database/Unreadable`:

```text
a value stored in events.not_before cannot be read; the data needs a repair
```

The eleven affected MCP list calls return the same problem with `isError: true`. Master
returns the event. No §6 row permits this event difference. The rule and data are unchanged;
an owner decision on the historical range/data policy is required. **S8's live-copy gate
remains open**, with this exact counterexample retained in the comparison procedure.

On the full mixed-query geo run, master p50/p95 was 68.01/105.66 ms and next 16.80/30.21 ms.
These are timings of the comparison's filter mix, including empty selections, rather than a
separate controlled map benchmark. No performance-budget acceptance is inferred from them.

Reproduction after compiling, using the installed PostgreSQL tools and server:

```bash
sbt --client 'server/compile; show server/Runtime/fullClasspath' > target/events-classpath.log 2>&1
python3 scripts/dev/events-read-equivalence.py run \
  --pg-bin "$HOME/Applications/Histmersion/pg/bin" \
  --backup "$HOME/Library/Application Support/Histmersion/backups/histmersion-20261211T025333Z.dump" \
  --java "$JAVA_HOME/bin/java" --classpath-file target/events-classpath.log
python3 scripts/dev/test-events-read-equivalence.py
```

`run` owns both processes and drops the copy and scratch tree in its finalizer, including
failure/interruption. For diagnosis the same tool exposes `restore`, `master`, `next`,
`compare` and `drop`, and `compare --groups …` reruns selected endpoint groups. The staged
procedure used here allowed fixes before cleanup. The local handoff records commands,
intermediate failures, final verification and observed cleanup. No oracle or snapshot was
re-recorded, no enforcement or dependency edge was changed, and all edits remain uncommitted.

Final verification passed: server compile; all 45 server suites / 574 cases with the real
converter enabled (zero failures, errors or skips); event twin contracts (20 in memory,
21 PostgreSQL); the pure central-date case; all three wire suites / 11 cases; catalogue
surface suites / 54 cases; catalogue config suites / 8 cases; the seven settings-contract
cases; architecture's seven cases; and the seven Python harness tests. The unchanged
catalogue oracle's five cases and the two HTTP/MCP twin cases are included in the server
run. Both formatting checks and the package/import audits, including the two new Scala
test files, passed. All listed test tasks executed without cached results.

Cleanup was observed after the final comparison: both owned servers were stopped, the
test copy was dropped, both comparison scratch trees and their raw answers were removed,
and PostgreSQL returned zero databases named `histmersion_l3s8_test`. The final test run did
not recreate it. Only aggregate counts and command/build logs remain under `target/`.
Final free disk was 17.27 GB. These local checks pass; the 35 historical-range differences
above still prevent claiming restored-copy acceptance.

### S8 restored-copy re-check after the −10,000,000 bound (2026-12-12)

next's #473 moved the earliest historical year to −10,000,000. The same tool re-ran unchanged
(`events-read-equivalence.py run`) on one restored copy of the newest backup,
`histmersion-20261212T025347Z.dump`, into `histmersion_l3s8_test` on 55473, with branch `m6-s9`
rebased onto `origin/next` (classpath copied to `target/s8-cp` so later compiles could not change
the running server). `run` started master's installed native server first, then next's.
The copy held 4,247 events (4,057 dated, 190 imprecise, no corrections), 1,818,744 places,
1,378 sources, 16,663 findings, 1,816,711 finding/place links, 138,733 chunks, 127 attestations,
4,267 catalogue records, 4,562 link candidates and 29 import parts; the schema stayed at V116.

| Read | Requests | Differences |
|---|---:|---:|
| REST event list | 1,646 | 0 |
| REST event geo | 1,646 | 0 |
| REST event detail | 45 | 0 |
| REST missing event | 1 | 0 under §6 |
| REST corrections | 20 | 0 under §6 |
| REST catalogues | 1 | 0 |
| REST leads | 28 | 0 |
| MCP `events` list | 88 | 0 |
| MCP `events` with id → `event` | 45 | 0 |
| MCP `event_corrections` | 5 | 0 under §6 |
| **Total** | **3,525** | **0** |

The nine §6 allowances are the same as before (four UnknownStatus and three request refusals on
the new `Error`, the missing event, one MCP problem projection). The Zanclean flood
(`wikidata_q3612703`, −5,340,001 to −5,310,002) now reads on every list and MCP call: the 35
historical-range differences are gone. Mixed-filter p50/p95: list master 43.7/56.3 ms, next
14.6/20.8 ms; geo master 64.0/81.4 ms, next 15.5/23.6 ms (comparison timings, not a benchmark).
The finalizer stopped both servers, dropped the copy (zero databases named
`histmersion_l3s8_test` afterwards) and removed the scratch tree; 74 GB free afterwards.
**S8's restored-copy read gate is met.**

## 7. S11 codec foundation and integration gates (2026-12-12)

This checkpoint precedes the owner's two decisions and the continuation in §8.

The approved binary-format boundary exists on this branch and on `next-base`
(`0a1dca702`). `Architecture.scala` declares `PartKind.Format` and assigns it to
`boundary-raster`; the existing `Mvt.extent` owns the fixed extent 4096 there.
No constant was moved into settings, no rule was suppressed and no enforcement
file was changed.

The existing pure MVT codec now supports catalogue real-number and Boolean
properties and omits empty layers as master's `VectorTileWriter` does. It retains
the original first-use key/value dictionaries and protobuf field order. The
thirteen `MvtSuite` cases include the existing basemap layout; the catalogue's
mixed-property byte layout; dictionary type separation; empty/populated layer
ordering; signed-integer round trips across every varint width and the full long
range; coordinate round trips across the admitted range; little-endian IEEE
doubles, signed zero and canonical NaN; and Unicode without normalization.

One nonempty copied oracle answer is pinned before service integration:
`map.txt`'s `sites/11/1220/775` is 150 bytes with SHA-256
`8349dabc7e2ef6321f6814648bd84c3c0d9cab12a8bd8ee02ea3a219194434a0`.
The pure fixture uses `zz_hill`'s captured properties and quantized position
(3422, 1352). This verifies serialization of those features, not the repository's
selection or quantization. No HTTP tile replay is claimed by this test, and no
answer file or oracle ledger status was changed.

The codec integration encounters an architecture edge outside this brief's
enumerated enforcement edits. Both architecture tables give only
`util-basemap-infra` the dependency on `boundary-raster`; neither
`catalogue-model` nor `catalogue-infra` has it. The proposed minimal design is
catalogue-owned pure records and a codec port in `catalogue-model`, a codec
adapter in `catalogue-infra`, and the binary serializer in `boundary-raster`.
That requires the explicit `catalogue-infra` to `boundary-raster` edge. The
server composition implements no service (`design/modules.md` §1), and the
basemap feature is not an adapter for catalogue tiles. Neither route was used
to bypass the missing edge. The owner was asked directly about authorizing the
minimal edge; it has not been applied.

There is a separate contradiction in the S11 row: a payload-derived ETag cannot
also reproduce every captured ETag. In unchanged `map.txt`, `sites/0/0/0` and
`sites/0/0/0?from=-1320&to=-1280` both contain 386 bytes with SHA-256
`ecf87984aa2b5178b1ac96867df9ea7f4030788a2bedab340262f9afe9ff0f40`,
but their ETags are respectively `155db20af3ee8b08be08f960` and
`1582e511210516df03c1c1ef` (quoted on the wire). Master's `MapTiles.etag`
hashes the canonical request/version key before reading tile content. No
`migration.md` §6 row currently permits changing this behavior. The owner was
asked directly which requirement governs; preserving the captured tags was
recommended. No new `intended` classification was introduced.

The rest of S11 is still required: catalogue tile records and laws, repositories
and twins over the undated build/cells and map changes, the cache and service,
filters, layers and endpoints, complete oracle replay, restored-copy tile
equivalence and the interactive tile/hover budget below 100 ms at realistic
live densities. No live-volume restore or timing run was made for this codec
foundation, so it supplies no performance acceptance.

Verification on this branch ran with `testOnly *` for each listed project,
with no cached test results, failures or ignored cases:

| Project | Suites | Cases |
|---|---:|---:|
| `boundary-raster` | 5 | 101 |
| `catalogue-model` | 9 | 38 |
| `catalogue-infra` | 22 | 256 |
| `catalogue-wire` | 3 | 11 |
| `catalogue-wire-js` | 3 | 11 |
| `catalogue-surface` | 7 | 67 |
| `catalogue-config` | 3 | 8 |
| `architecture` | 2 | 7 |
| `server` | 61 | 653 |
| `util-basemap-infra` | 23 | 171 |

The database suites used only the test cluster on port 55473 and names ending
`_test`. The server run enabled the real converter; its database case passed
without being ignored. Afterwards the cluster had no remaining suite
connections. No pre-existing database or process was stopped.

Root `Test/compile` exited zero. Its JavaScript setup nevertheless printed
`Error: Cannot find module 'jsdom'` three times; this is retained as a validation
caveat rather than hidden by the exit status. The separately executed catalogue
Scala.js suites above did pass. Installing the locked dependency with
`npm ci --ignore-scripts` failed when npm could not write its cache; the required
escalated retry was rejected with `approval request failed`. No alternative
installation route was used.

`scripts/enforcement/format-check.sh` passed both its deliberately unparseable
canary and the tracked-source check. `ImportConventions.scala --check` inspected
both changed Scala files with zero required changes. `git diff --check` passed.
Local command output is retained under `target/s11/`; no captured answer was
re-recorded. The codec changes were uncommitted at this checkpoint.

## 8. S11 integration continuation (2026-12-12)

The codec foundation is signed in `11563747b` (the boundary and its thirteen
cases) and `f08c92758` (the preceding checkpoint). The owner's exact approved
dependency commit `f525993694e972cbc3ab3f86726b7454d1139203` was fetched from
`enf-owner-edges` and cherry-picked as `5ad813e96`. Its only enforcement paths
are `project/enforcement/Architecture.scala` and the architecture raster-edge
test. No additional enforcement path was changed. Request headers now compose
through the operation input in `b1f894d18`; the checked atomic-state refactor
and its fixtures are in `18dfad976`.

The model, infrastructure and typed settings are signed in `a9dc15c0a`, after
their full suites passed. `0173a01a7` connects the endpoint composition and strict
HTTP replay, including the captured aggregate refusal. The measurement runner
and its sixteen cases are signed in `8c4927909`. The acceptance record and public
reference updates are grouped in the file manifest below.
The repeated-write regression is signed in `391a8e135`; `13d6386a7` fixes and
checks an empty-first site filter that could poison the in-memory default cache.
`f15c0faca` retains fixed predicates for the adopted partial indexes. The sites
controller resolves only its time inputs, avoiding an unused place-name search
when a request carries an events-only place filter (ADR 0066).
`0b48ceed1` isolates scratch database and query-role identities by worktree and
suite after concurrent runs exposed collisions (ADR 0067).
`92ba8101b` normalizes operation-header declarations through the existing import
refactor. `1bac4ce17` fixes the bound PostgreSQL regex for uninformative labels
and adds the fourteenth tile-contract case on both twins, including rebuilt reads.

The owner selected master's request/version ETags. The S11 row now states that
decision. The service hashes the original request parameters and the ordered
`map_changes` generations, before cutting a tile. It preserves weak/list/`*`
conditional matching, empty 304 bodies, and the distinction between an omitted
context and explicit `context=false`. Normalized selection and original request
identity are separate values. No payload-derived ETag was introduced.

The catalogue owns the coordinate/grid algebra, counted cells, property records,
codec port, cache, layer port and service. Infrastructure supplies the boundary
codec adapter, total SQL ordering, site classification, `TileRepo` and
`UndatedSiteRepo`. The stored build's version/grid/zoom must match before it is
used; otherwise reads count live cells. Background upkeep rebuilds stale cells
and compacts change generations under transaction advisory locks. Reads perform
no upkeep writes. The in-memory writers record generations through the shared
catalogue state adapter, including imports, evidence and source-reference writes.

The shared tile contract has fourteen cases on each twin: full typed properties,
total case/accent/non-BMP order, time/type/layer filters, explicit undated data,
304 variants, write invalidation and refused writes, crowded cells, rebuilt
counts and deep ungrouped tiles, coordinate refusals, omitted/false context
identity, missing media with a wildcard conditional, point overrides and dated
evidence without duplicate undated sites, and a repeated event write that changes
the ETag while retaining identical tile bytes, and empty/blank site filters before
the default key is cached, and omission of uninformative labels while retaining
descriptive unnamed labels before and after a kept-cell rebuild. Additional pure tests cover projection,
parent/child tile ownership, grid conservation, grouping order, the cache's byte
budget and recency, every site-type classification word and its precedence.
Modern-site properties are decoded structurally, including whitespace and nested
unrelated JSON, and retain the `modern` MVT basis.

The endpoint is registered through the catalogue operation, controller and
handler, with typed map settings and the server graph. The media port remains
unregistered until M7, as the S11 row specifies. The public REST/configuration
references describe undated requests, conditional responses and stale-cell reads.

The HTTP replay now uses the real Postgres tile and search services. All twenty
`map.txt` GET feed/aggregate captures and all four tool captures pass. The 182
successful sites/events tile responses match every captured status, byte length
and ETag, with weak conditional 304 checks on each. Three captured refusals have
the expected 400 status and checked `Usage`/`maptiles` problem cases; their new
wire Error bodies are not claimed byte-identical to master's old problem shape.
No copied answer file was changed or re-recorded, and no ledger status was
advanced while the tile byte gate remains failing.

The replay fails with `munit.ComparisonFailException` in
`CatalogueOracleSuite`: 76 of the 182 successful tile SHA values differ. All 76
captured hashes are reproduced exactly by permuting features and rebuilding the
first-use dictionaries. An identity round-trip is required before that diagnostic
tries permutations; it does not replace the strict SHA assertion. Three
representative world tiles have these captured orders:

| Request | Captured feature order |
|---|---|
| sites, dated | `zz_hill`, `zz_mound`, `zz_well`, `zz_port`, `zz_camp_north` |
| events, dated | `zz_fire`, `zz_battle`, `zz_ashfall`, `gvp_13879`, `zz_war` |
| events, with undated | `zz_battle`, `zz_fire`, `zz_war`, `zz_ashfall`, `gvp_13879` |

Master's candidate SQL has no total `ORDER BY`; its feature order depends on the
query plan. Next currently uses a total Unicode code-point order in memory and
`COLLATE "C"` in Postgres. The owner approved the narrow feature-order rule on
2026-12-12, now recorded in `migration.md` §6 and the S11 plan. A differing tile
may be `intended` only after decoding proves identical layers, layer metadata
and feature multisets (geometry, id and every property, with duplicates retained),
and next's order equals the deterministic InMemory twin order. Every other tile
still requires the captured SHA-256 and length byte for byte. The failing runs
below precede implementation of this decision; the continuation below records
the new checks. Cold interactive latency remains open.

Root `Test/compile` passed with an 8 GB sbt heap. A preceding 4 GB run disconnected
after sustained GC; no source or enforcement rule was weakened to pass it.
JavaScript setup still prints `Error: Cannot find module 'jsdom'`, although the
catalogue Scala.js suites pass. The requested
`npm ci --no-audit --no-fund --ignore-scripts` failed with `EPERM` creating its
cache; the required escalated retry returned `approval request failed`.
Metals 2's build import failed with `Future timed out after [2 minutes]`; its
generated sbt-bloop build definitions were removed after the build correctly
refused them with `E-GRAPH`. Compiler diagnostics supplied the subsequent checks.

The initial full server `testOnly *` run executed 653 cases across 61 suites:
60 suites passed and `CatalogueOracleSuite` failed at the tile SHA gate. A later
broad run passed every catalogue/boundary/architecture suite but failed three
server cases: the same SHA gate and two shared fixture collisions. The latter
reported `FATAL: terminating connection due to administrator command` and a
database that had just been dropped or renamed. After fixture isolation, the
source-referral and subject-service suites passed all eleven cases. The database
infrastructure's nine suites passed all 47 cases, including three identity tests;
the query-role suite passed both cases. No case was ignored; the real converter's
database case passed. Local logs are under `target/s11/`.

The final required run after the label fix passed 120 of 121 suites: 1,188 cases,
one failed case, none ignored. All sixty catalogue/boundary/architecture suites
passed; the server's sixty other suites passed, including the real converter.
`CatalogueOracleSuite` alone still fails at the same 76 captured SHA differences,
each reproduced exactly by a feature permutation in the final run. The two
fixture failures did not recur.

The map replay also exposed the old generic grouping refusal's incorrect
`citekey`/`year` wording. The library retains the unknown grouping word. After
rebasing S11, the server keeps next's landed `library`/`Malformed` response and
its sentence naming the library's vocabularies. The map oracle checks that
contract; master's captured `unsupported by` response stays unchanged, with the
difference recorded in migration.md §6. The model's seven histogram cases and all
six library surface suites (75 cases) pass. Root `Test/compile` passed again,
and the subsequent catalogue replay still fails only at the 76 tile hashes.

The final format script passes its unparseable canary and all tracked sources.
The import audit inspected 61 changed Scala files: all 60 lane-owned files pass.
The sole remaining diagnostic is the approved cherry-pick's
`RasterEdgesSuite.scala: package/import convention mismatch`. CI's workflows,
enforcement scripts and build do not invoke `ImportConventions.scala`; the audit
is advisory. Per the owner's continuation brief, the cherry-picked file remains
identical to #506, including its combined package declaration.

Each project below ran `testOnly *` without cached test results or ignored cases:

| Project | Suites | Cases | Result |
|---|---:|---:|---|
| `catalogue-model` | 11 | 44 | pass |
| `catalogue-infra` | 25 | 285 | pass |
| `catalogue-wire` | 3 | 11 | pass |
| `catalogue-wire-js` | 3 | 11 | pass |
| `catalogue-surface` | 7 | 67 | pass |
| `catalogue-config` | 3 | 8 | pass |
| `boundary-raster` | 5 | 101 | pass |
| `architecture` | 3 | 8 | pass |
| `server` | 61 | 653 | one SHA replay failure |

The latest full infrastructure run passed all 285 cases, including all 28 cases
of the fourteen-case tile contract on both twins.

The measurement runner's sixteen tests cover tile coordinates, polar/dateline
bounds, parent ownership, latency quantiles, the 100 ms boundary, bulk-index
ordering, strict protobuf field diagnostics, dictionary-width changes, exact
captured-hash permutations and cleanup ownership. Its cleanup
drops only databases created by that invocation, refuses pre-existing copies,
and checks for leftovers. A scratch tree belonging to another invocation is
refused and never removed. All database suites and restore commands use only
55473 and names ending in `_test`.

The first live-copy attempt restored both copies but stopped at the sampler's
SQL with `ERROR: syntax error at or near "AS"`; both copies and scratch were
removed. The query was corrected and all sampler queries were checked against
the empty restored schema before repeating data loading. Secondary indexes are
built after loading, with the original keys, constraints and final indexes
retained; the runner restores sequence values explicitly as well.

The first completed full live-volume run used backup
`histmersion-20261212T025347Z.dump`, the newest available when the run started.
It restored 1,818,744 places, 17,841,486 place names, 4,247 events, 16,663
findings and 1,816,711 finding-place links into each copy. The three densest
zoom-6 buckets held 60,717, 54,802 and 46,526 sites. The runner compared 726
requests across zooms 0–14 and three warm reads per request, followed by weak
conditional reads. Both copies and the scratch tree were dropped afterwards.

| Endpoint | Master first p50 / p95 ms | Next first p50 / p95 ms | Next warm p50 / p95 ms |
|---|---:|---:|---:|
| sites tiles | 5.25 / 216.46 | 4.74 / 198.77 | 1.95 / 6.09 |
| events tiles | 2.91 / 14.07 | 3.39 / 28.21 | 1.07 / 14.15 |
| findings feed | 2.85 / 5.41 | 8.46 / 52.76 | 3.09 / 3.94 |
| events geo feed | 3.25 / 3.35 | 8.53 / 12.87 | 4.26 / 5.45 |

These are observed HTTP latencies, including startup effects and shared-machine
load. The sites first-read p95 misses 100 ms. An earlier isolated sites run
measured 87.97 ms p95, which does not establish a robust pass in light of this
full run. Cold world-tile outliers exceeded one second on both apps.

Statuses and ETags matched, repeated reads were stable, and no conditional read
failed. The events layer had 83 order-only SHA differences. Sites had 258 SHA
differences: 176 order-only and 82 still differing in decoded fields. Those
field differences were investigated in an isolated sites run. The diagnostic retains
exact MVT geometry and value encodings and normalizes only ordering; it does
not weaken either SHA gate. That run records detailed field counts without
storing live feature labels or values. It reproduced all 82 responses and traced
the differences to counts, bounds and centroids, rather than float-bit noise.
The shared PostgreSQL label pattern was over-escaped inside a triple-quoted
string, admitting `Untitled` and generic `Unnamed` sites that master and the
in-memory twin omit. The corrected pattern and shared regression are committed.

That isolated pre-fix run measured sites first p50/p95 of 3.58/83.26 ms against
master's 4.26/50.17 ms; next's warm p50/p95 was 1.08/2.51 ms. Both copies and
scratch were removed. It restored all site/evidence rows and the full schema;
unused place-name data was omitted, as §4 permits for runs that do not need it.

The corrected isolated run then compared all 360 sites requests with three warm
reads and weak conditionals apiece. All decoded fields now match exactly; the
82 field-difference responses are resolved. Its remaining 258 raw byte
differences are all ordering-only. Next's first p50/p95 was 3.62/82.40 ms against
master's 4.27/61.55 ms; next's warm p50/p95 was 1.05/2.48 ms. No conditional or
latency-budget check failed. Both changed-cell probes passed again and both
copies and scratch were removed. The process still exits nonzero because the
strict byte comparison remains unsatisfied.

The final corrected full run restored all 17,841,486 name rows and the same
catalogue/evidence corpus into each copy. No builds ran during its measurements.
It compared all 726 requests with three warm reads and weak conditionals. There
are no decoded-field, status, ETag, stability or conditional differences. The
remaining 258 sites and 83 events byte differences are all ordering-only; the
other 385 responses are byte-identical. Both changed-cell probes passed again.
Both test copies and the scratch tree were removed and the cleanup query found
no leftovers. The strict byte gate keeps the runner's exit status at 1.

| Endpoint | Master first p50 / p95 ms | Next first p50 / p95 ms | Next warm p50 / p95 ms |
|---|---:|---:|---:|
| sites tiles | 4.11 / 59.58 | 3.48 / 89.69 | 0.99 / 2.47 |
| events tiles | 2.39 / 12.34 | 2.60 / 25.00 | 0.69 / 12.97 |
| findings feed | 1.36 / 3.40 | 5.76 / 43.87 | 3.23 / 3.80 |
| events geo feed | 3.28 / 3.29 | 8.45 / 11.43 | 3.84 / 5.58 |

Both tile layers meet the 100 ms p95 check for first and warm reads in this
corrected full run. This is a p95 result: the slowest next first read still took
1,255 ms. **Open S11 acceptance item against the owner's 100 ms interactive
target:** cold first reads exceed that target, despite passing p95 in this run.
The slowest request was `sites/0/0/0?siteType=settlement`: next 1,255.02 ms,
master 1,016.82 ms. The same filter at `sites/1/1/0` took 926.74 ms on next
and 775.02 ms on master; `sites/2/2/1` took 855.70 ms and 714.01 ms.
These are broad, low-zoom site cuts over the restored corpus. The HTTP
measurements include startup, uncached cutting and shared-machine effects,
but provide no per-query, encoding, JIT or I/O breakdown; they cannot establish
which cost causes the outliers. Profiling and reducing cold first-read latency
remain required before claiming the interactive target. The earlier p95 miss
remains recorded above. The final metadata and logs are
`target/s11/full-corrected-measurements.json` and
`target/s11/full-corrected-run.log`; the corrected sites-only proof is
`target/s11/sites-corrected-measurements.json`.

Changed-cell probes passed on both copies. Updating one site's label advanced
the `places` generation from 5466 to 5467 and `undated` from 0 to 1; the old ETag
then returned changed bytes with 200, and the new weak ETag returned an empty
304. Before/after bytes and ETags matched between apps for this probe. Other
generations remained unchanged.

The final integration, runner and report steps have these file groups:

| Commit subject | Files |
|---|---|
| `0173a01a7` — Serve catalogue vector tiles through the operation registry | `modules/catalogue/wire/.../events/EventsOperations.scala`, `.../maptiles/MapTilesOperations.scala`; `modules/catalogue/surface/.../events/EventsControllers.scala`, `.../maptiles/{MapTilesAnswers,MapTilesControllers,MapTilesHandlers}.scala`; `modules/server/.../{Composition,MapTilesComponents,ServerAnswers,histmersionServer}.scala`; server tests `CatalogueOracleSuite.scala`, `TestComposition.scala`; `modules/library/model/.../search/Histogram.scala`, its `HistogramSuite.scala`, and `modules/library/surface/.../SearchControllers.scala` preserve the captured aggregate refusal |
| `8c4927909` — Compare catalogue tiles on restored live-volume copies | `scripts/dev/tiles-read-equivalence.py`, `scripts/dev/test-tiles-read-equivalence.py` |
| Report S11 replay and live-density measurements | `docs/user-guide/reference/{rest-api,configuration}.md`; `rewrite/m6/{plan,acceptance}.md`; `.git-blame-ignore-revs` records the formatting-only commit |

## 9. S11 owner decision continuation (2026-12-13)

The owner approved the captured feature-order rule on 2026-12-12. The replay now
classifies each successful sites/events tile as `Same` or `Intended`, after
checking status and ETag and exercising its weak conditional 304. A differing
payload must prove the complete rule in `migration.md` §6; there is no blanket
exemption for a layer, request or hash mismatch.

The copied capture contains lengths and hashes rather than MVT bodies.
`CapturedTileOrder` therefore reconstructs the captured bytes by permuting the
features and rebuilding the first-use dictionaries. An identity round-trip is
required first, and a reconstructed payload must have both the captured length
and SHA-256. The replay decodes both payloads, retains all tile/layer metadata
and dictionary multiplicities, and compares feature multisets including geometry,
protobuf ids and every typed property. Only feature order may differ. The
reconstruction is bounded to the captured single-layer tiles of at most eight
features; a tile outside that proof still requires exact length and SHA-256.

All 76 differing captures contain item features, identified by matching `k` and
`id` properties. Their next order must equal the result of `TileCell.cells`, the
public pure operation the InMemory twin calls, with the same item keys and no
clustering. This uses the twin's ordering implementation directly. A separate
regression exercises the actual InMemory service with case, accented and non-BMP
keys. Clustered tiles receive no exemption from this item-order check.

The focused regressions also refuse changed geometry, protobuf ids, properties,
duplicate feature counts, layer names, versions, extents, extra layers or tile
metadata, malformed protobuf and property indices, and incorrectly ordered next
features. No oracle answer, fixture, snapshot or contract was re-recorded.

The import audit is advisory in this checkout: neither CI workflow nor the
enforcement/build entry points run `ImportConventions.scala`. The four changed
Scala files pass that audit; `RasterEdgesSuite.scala` remains identical to #506.
The existing full-density measurement records are retained, without a new live
restore or a claimed resolution of their strict byte gate. Cold first-read
outliers remain an open acceptance item against the owner's 100 ms target (§8).

Required continuation validation passed: root `Test/compile` with an 8 GB heap,
then uncached `testOnly *` runs for every project below. All 1,193 cases across
122 suites pass, with no ignored cases. The final server run enables the real
converter database suite and uses the existing converter environment with an
identical `app.py`; that case passed too. Database suites use only port 55473
and names ending in `_test`. The replay now proves 106 byte-identical successful
tile responses and 76 individually checked ordering-only `Intended` responses,
plus the three checked refusals. Every successful response exercises its weak
conditional 304.

| Project | Suites | Cases | Result |
|---|---:|---:|---|
| `catalogue-model` | 11 | 44 | pass |
| `catalogue-infra` | 25 | 285 | pass |
| `catalogue-wire` | 3 | 11 | pass |
| `catalogue-wire-js` | 3 | 11 | pass |
| `catalogue-surface` | 7 | 67 | pass |
| `catalogue-config` | 3 | 8 | pass |
| `boundary-raster` | 5 | 101 | pass |
| `architecture` | 3 | 8 | pass |
| `server` | 62 | 658 | pass |

The first required run exposed a crafted test fixture whose dictionary did not
follow first-use order: `CapturedTileOrderSuite` reported
`munit.ComparisonFailException`, obtaining `None` instead of `Some(master)`.
The fixture now uses first-use dictionaries, and a separate assertion verifies
that the original layout is refused. Root compilation and the full server suite
were rerun after this correction. The initially disabled converter case was
then enabled for another complete server run; the table uses that final run.
`npm ci` installed jsdom with its cache under the writable cache directory.
`scripts/enforcement/format-check.sh` passes its malformed-source canary and
all tracked sources; the import audit passes all four changed Scala files.
No implementation blocker or further owner decision remains for the captured
ordering rule.

The logs are `target/s11/owner-required.log` (the catalogue/raster/architecture
passes and initial fixture failure), `target/s11/owner-final-server.log` (the
final root compile and corrected server checks),
`target/s11/owner-server-with-converter.log` (the final server run with no
ignored cases), `target/s11/owner-final-format-check.log` and
`target/s11/owner-imports-final.log`.

| Commit subject | Files |
|---|---|
| Honor the approved feature-order rule in tile replay | `modules/server/src/test/scala/com/histmersion/server/CapturedTileOrder.scala`, `CapturedTileOrderSuite.scala`, `CatalogueOracle.scala`, `CatalogueOracleSuite.scala`; `rewrite/m6/plan.md`; `rewrite/migration.md` |
| Record S11 replay closure and open latency targets | `rewrite/m6/acceptance.md` |

## 10. Closure audit (2026-12-14)

The landed slices are [S7 #503](https://github.com/histmersion/histmersion/pull/503),
[S8–S10 #504](https://github.com/histmersion/histmersion/pull/504) and
[S11 #512](https://github.com/histmersion/histmersion/pull/512). #465 was closed
and superseded by #504. No WIP commit was present on `close-m6`.

### Roadmap acceptance, line by line

| Roadmap requirement | Evidence and current limit |
|---|---|
| `oracle/catalogue/*` | All ten answer files remain unchanged. The replay has 297 top-level blocks: 189 `Same`, nine `Intended`, five `NotYet`, 94 fixture-construction or M8 `Written` blocks. The tile block additionally checks 106 exact successes, 76 individually proved feature-order differences and three refusals; its 91 media lines belong to M7. The five `NotYet` blocks are itemized below. |
| tile equivalence on the live copy | The historical full-density comparison in §8 covers 726 requests, with no decoded-field, status, ETag, stability or conditional differences and passing changed-cell probes. Its 258 sites and 83 events byte differences still fail the runner's strict gate. The approved captured-order proof in §9 does not establish that each live difference has the InMemory twin's order. No blanket `Intended` was added. The newest-backup rerun was refused before restore, as recorded below. |
| map budgets at live density | The historical full-density sites/events first-read p95 values are 89.69/25.00 ms; warm p95 is 2.47/12.97 ms. Findings and events-geo first p95 is 43.87/11.43 ms. Sites first max is at least 1,255.02 ms. Maxima for the other routes were not retained in that report. These results do not meet the owner's cold 100 ms target. The newest-backup run and query/encoding/JIT/I/O breakdown remain blocked by disk space. |
| S9 import plus patch, compared on restored copies (plan §4) | Not run: production still supplies `EventJobs.Catalogues.unregistered`. The adapter attempt failed compilation, and the restore guard separately refuses the available disk space. A crafted import contract is not counted as this proof. |
| remaining S5b About storage scope | Basemap-owned registry/entry and cache-tree comparisons are met (§4). The broader About report's database/backup measurements, nested-store accounting and measurement cache remain incomplete; they are outside the basemap proof, owned by M8. |

### Every remaining `NotYet`

| File/block | Current reason |
|---|---|
| `written.txt`: `events import gvp` | M6 implementation blocker: production has no registered catalogue adapter; the attempted required Chimney reverse mapping hits the diagnostic below. S7 has landed. |
| `written.txt`: `event patch imported` | Depends on that successful import. No imported answer was fabricated or promoted to `Same`. |
| `data.txt`: `lint` | M8's whole-area lint runner. `CatalogueLintSuite` already compares the three place rules and `event-correction-conflict` against the original rows. The stale `S3/S9` owner is corrected. |
| `gazetteer.txt`: `lint` | M8's complete lint answer; no M6 dependency remains. |
| `map.txt`: `tiles: …` | Only the 91 media lines await M7. Sites/events and refusals execute separately inside `CatalogueOracleSuite`; the top-level block is not an exemption for them. |

The remaining `Written` entries are 87 M8 data/exchange blocks and seven
period/source/figure construction steps. They describe the captured fixture's
setup, not additional successful M6 reads. The fixture loads and the replay
checks that the plan names every block exactly once.

### Production import blocker

`histmersionServer.scala` still passes `EventJobs.Catalogues.unregistered` to
`EventJobs`. The host lists GVP, NOAA and Wikidata, but listing is not the import
port. `RegisteredGazetteers` provides the corresponding gazetteer integration.
The import/patch classifications now name this M6 blocker instead of waiting
for S7.

The attempted adapter used registered contributions, `CatalogueCall`, manifest
grants, `Keyring`, `GrantedHttp`, host pacing and Chimney mappings in both
directions. With Scala 3.10.2-RC2, Hearth 0.4.6, Kindlings 0.4.1 and Chimney
2.1.2, `server/compile` reports:

```text
Missing symbol position (defaulting to position 0): method eventId
This is a compiler bug. Please report it.
No warnings can be incurred under -Werror
```

The diagnostic points at `record.into[CatalogueEvent]` in the reverse mapping
from `Event.CatalogueRecord`. The same attempt also reports a capture error
when its HTTP-capturing adapter flows into the current pure
`EventJobs.Catalogues` parameter: `capability contextual$2 cannot flow into
capture set {}`. That signature still needs the proper capability propagation.
The existing owner change `53b52608cc` suppresses numbered tuple accessors only;
it does not cover `eventId`. No suppression, enforcement edit, hand mapping or
type reshaping was used. The failed adapter was removed from compiled sources.
The draft source and wiring patch are retained locally under
`target/close-m6/RegisteredCatalogues.scala` and `blocked-adapter.patch`;
`replay.log` retains the compiler diagnostics. The import replay was not reached.

Master's GVP input and request were inspected with
`git show origin/master:modules/server/src/test/scala/com/histmersion/server/CatalogueOracleSuite.scala`:
the recorded `events/gvp.json` response is used only for the first window,
`from=-2000,to=-1000`; after job completion master patches `gvp_13879`'s label
and description. None of those captures was re-recorded.

Two existing §6 statements also need implementation evidence, rather than a
claim that S7/S8 will eventually supply it: Wikidata import's `withNames`
enrichment is still absent (the plugin reads one SPARQL label/description and
leaves `names` empty; master enriches kept records before placement), and place
override rematerialisation still has its earlier open §6 row. Neither has a
new restored-copy equivalence result in this audit.

Configured point-area pruning is another confirmed S4 gap: both production
consumers still receive `Gazetteer.DefaultPointAreaKinds.toSet`, ignoring
`places.sources.point-area-kinds`. Master splits, trims, lowercases and
deduplicates this setting, including an empty set that disables pruning. An
attempt to wire that policy with the required config/domain Chimney conversion
failed with:

```text
Chimney can't derive transformation from
com.histmersion.config.catalogue.PlacesConfig.PointAreaKinds.T to
com.histmersion.domain.catalogue.gazetteer.Gazetteer.PointAreaKinds.T
derivation ... is not supported in Chimney!
```

That attempt and its two pure regression cases were removed from the compiled
tree; the draft is `target/close-m6/blocked-point-area.patch` and
`PointAreaKindsSuite.scala`, with diagnostics in `final-required.log`.
No hand conversion or enforcement edge was substituted. The earlier §6 row
remains open, rather than incorrectly claiming the policy was restored.

### Newest backup and cold-read preflight

The newest available backup was `histmersion-20261214T025418Z.dump` (8.0 GiB).
The volume had 17 GiB free (`17,914,322,944` bytes at the recorded check), below
the runner's existing 40 GB reserve. The attempted preflight used the installed
PostgreSQL tools and named a classpath file; that file was not loaded before
the guard refused the run:

```bash
python3 scripts/dev/tiles-read-equivalence.py \
  --backup "$HOME/Library/Application Support/Histmersion/backups/histmersion-20261214T025418Z.dump" \
  --pg-bin "$HISTMERSION_PG_BIN_DIR" \
  --classpath-file target/close-m6/classpath.log --java "$JAVA_HOME/bin/java" \
  --scratch target/close-m6/live-copy \
  --report target/close-m6/live-measurements.json --probe-after
```

It fails in `Tiles.restore` with
`RuntimeError: insufficient free disk space before the two restores`.
This check precedes database creation, scratch creation and classpath loading;
no database was restored, no latency report was written, and no new cold-read
or cause measurement is claimed. The follow-up query on port 55473 returned
zero rows for `histmersion_l3s11_master_test`, `histmersion_l3s11_next_test` and
`histmersion_l3s8_test`. No live database, other cluster or backup was modified.
The 40 GB guard was retained; unrelated files were not deleted.

The measurement runner now retains `max` and `samples` alongside p50/p95 for
each route, application and cache state (`0bbb3f787f`). All sixteen runner
tests pass. This improves the next measurement's evidence; it does not fix
latency. `live-run.log` and `runner-tests.log` retain the local output.

### Decisions and prerequisites

- Resolve the upstream `eventId` diagnostic before completing the required
  Chimney adapter, or supply a separately authorized owner resolution. No
  enforcement change is part of this lane.
- Review the existing M6 §6 proposals, particularly the site-type refinement's
  200 `{pending,job,applied}` versus master's 202 job response. Landed code is
  not owner acceptance of those proposals.
- Free enough disk space for the retained 40 GB restore guard. This is an
  operational prerequisite, not a proposed latency waiver. No decision to
  accept the unknown cold cost is requested.

### Closure validation

The first required run passed the catalogue, first-party plugin, plugin-host,
SPI/testkit and architecture groups, plus 82 of 83 server suites. The only
failure was `RealConverterDbSuite`'s configuration assertion:
`set HISTMERSION_TEST_CONVERTER_DIR to the converter project`. Setting that
variable to this checkout's converter directory made the enabled case pass
(one case, zero ignored). It executed this checkout's `app.py` with the existing
converter Python environment. The point-area attempt then failed root
compilation with the diagnostic above; that code was removed before the final
required run. These failed attempts are not counted as passing proof.

The final required run passed root `Test/compile` and uncached `testOnly *` for
all six `catalogue-*` projects, all eight `plugins-*` projects,
`util-plugins-{model,host,infra,wire,wire-js,surface,config}`, `plugin-api`,
`plugin-testkit`, `architecture` and `server`. It used the existing test cluster
on 55473, `_test` databases and the enabled real converter. No case was ignored.

| Group | Suites | Cases | Failed / ignored |
|---|---:|---:|---:|
| catalogue model/infra/wire/Javascript/surface/config | 54 | 440 | 0 / 0 |
| first-party plugins, host, SPI and testkit | 48 | 251 | 0 / 0 |
| architecture | 6 | 13 | 0 / 0 |
| server | 83 | 737 | 0 / 0 |
| **Total** | **191** | **1,441** | **0 / 0** |

`CatalogueOracleSuite` passed all five cases, including the individually checked
tile responses; `CatalogueLintSuite` passed both catalogue-row comparisons.
Those passes do not include the two blocked import/patch captures. The Python
runner's sixteen tests pass. `bash scripts/enforcement/format-check.sh` passes
its malformed-source canary and all tracked sources, and `git diff --check`
passes. `npm ci --cache <writable-cache> --no-audit --no-fund --ignore-scripts`
installed the locked Javascript dependencies; no jsdom setup error appears in
the final root compilation or Javascript tests.

Metals MCP 2.0.0-RC1 failed build import with
`[E-GRAPH] project/metals.sbt: build definitions live in project/enforcement only`
and `Future timed out after [2 minutes]`. Its two generated `metals.sbt` files
were removed. Subsequent diagnostics came from sbt. The sbt version setup also
prints `fatal: No names found, cannot describe anything.`; the final build and
test commands nevertheless exit zero. The final output is retained in
`target/close-m6/final-verified.log` and `final-format-check.log`.

`git diff --exit-code next-base -- modules/server/src/test/resources/oracle/catalogue`
is empty, as is the corresponding diff of `.github`, `project/enforcement`,
the compiler plugin and canaries. No oracle answer, fixture or snapshot was
re-recorded, no enforcement path was changed and no branch was pushed.

| Commit subject | Files |
|---|---|
| `Report tile latency maxima beside p95 measurements` (`0bbb3f787f`) | `scripts/dev/tiles-read-equivalence.py`, `scripts/dev/test-tiles-read-equivalence.py` |
| `Record M6 closure blockers and current acceptance evidence` | `modules/server/src/test/scala/com/histmersion/server/CatalogueOracle.scala`, `rewrite/m6/acceptance.md`, `rewrite/STATUS.md` |

The failed adapter/pruning drafts and their logs remain under `target/` for
review; none is part of the compiled tree or either commit. M6 remains open
with the implementation and operational blockers above precisely recorded.

## 11. Unblocked implementation continuation (2026-12-14)

This continuation supersedes §10's compiler and disk prerequisites. It does
**not** accept M6: the test cluster is unavailable, the restored-copy proofs
have not run, and the cold-read cause and fix have not been established.

### Implemented locally

- The authorized accessor-warning commit is cherry-picked as `465f626b65`
  from `wconf-any-method`; the authorized Chimney policy commit is
  `239790f599` from `enf-chimney-everywhere`. The latter permits the explicit
  config/domain transformers in `PlacesConfig`. Only their two enforcement
  files differ from `next-base`: `Flags.scala` and `Architecture.scala`.
- Production `EventJobs` receives `RegisteredCatalogues`. The catalogue port,
  worker and composition carry the HTTP capability; each import walker takes
  that capability explicitly. The adapter uses manifest grants, keyrings,
  guarded calls, pacing, record validation and Chimney in both directions.
  `RegisteredCataloguesSuite` discovers the actual GVP plugin, reads the
  existing `events/gvp.json` fixture through the host and rereads its stored
  raw record. All three adapter/name cases pass. The original draft's wrong
  resource path was caught by this test and corrected.
- The S9 replay now explicitly executes `events import gvp` and
  `event patch imported`, drains the event job and compares its completed
  answer with the original capture. The two ledger rows remain `NotYet`:
  their database fixture cannot open, so no successful answer comparison or
  restored-copy import/patch equivalence is claimed. No oracle was re-recorded.
- Configured point-area kinds reach both production consumers. The explicit
  Chimney transformer preserves the opaque value; the domain splits, trims,
  lowercases and deduplicates it, including an empty set that disables pruning.
  The config conversion and two domain regressions pass.
- Kept, applied Wikidata records receive labels and aliases before placement.
  Requests retain the configured API, languages, batch and pacing and use the
  plugin's grants. Failed enrichment preserves existing names, as master does.
  Labels/aliases are trimmed, deduplicated and filtered against the main label.
  The shared import regression proves that dry runs and GVP never request
  enrichment and that records beyond the limit are excluded first. The eleven
  in-memory import cases and four worker cases pass. This is crafted evidence,
  not a restored-copy name comparison.
- PostgreSQL overrides rematerialise only the edited place in the same write
  transaction, using the configured point tolerance and the existing assignment
  implementation. Counts are read afterwards. The new PostgreSQL regression
  excludes a named finding with a period override and restores it on reset.
  It compiles, but fails before its body because 55473 refuses the connection.
  The in-memory placement representation was not extended by this change;
  full twin and restored-copy override parity remain unverified. The broader
  `Gone.unlocated` part of the existing §6 proposal is not closed by this fix.
- The live tile runner can pass each differing payload pair to
  `liveTileOrder`, which invokes the existing `CapturedTileOrder.verdict` and
  InMemory `TileCell` ordering implementation. It retains raw SHA differences
  and records approved differences separately. Only an `Intended` verdict can
  remove that response from the failing byte gate. Metadata, dictionary
  multiplicities, geometry, feature ids/properties and item order retain the
  existing checks; no clustered-tile or layer exemption was added. Missing,
  malformed or timed-out verdicts fail closed. Payloads travel over a pipe,
  without being written to a report. A JVM smoke check accepted a synthetic
  valid permutation, retained identical bytes and refused changed geometry
  and malformed input. This is not the live-density proof.

### Newest-backup preflight and operational blocker

The newest backup is still `histmersion-20261214T025418Z.dump`. The observed
free space was `59,114,680,320` bytes, approximately 55 GiB. The retained 40 GB
guard passed and `pg_restore -l` read the dump successfully. The next check,
before `CREATE DATABASE`, failed:

```text
psql: error: connection to server at "127.0.0.1", port 55473 failed: Connection refused
Is the server running on that host and accepting TCP/IP connections?
```

No restored copy was created. The owned scratch tree was removed. Because
the cluster is down, a separate successful database-cleanup query is not
claimed. Neither the live database nor 5432 or 55573 was used.

Initializing a test-only cluster under `target/close-m6/test-db-55473` failed
in the sandbox:

```text
FATAL: could not create shared memory segment: Operation not permitted
DETAIL: Failed system call was shmget(key=652090483, size=56, 03600).
```

The required escalation request failed with `approval request failed`. No
alternate route around that refusal was used. Therefore the following remain
unrun: newest-backup profiling, the cold-tile cause and fix, live tile ordering,
restored-copy import/patch equivalence, and name/override copy parity. The
historical 1,255 ms maximum in §8 is still the evidence against the cold
100 ms target; no new p95, maximum or latency waiver is claimed.

The live runner accepts `--order-classpath-file` containing
`show server/Test/fullClasspath` output, alongside the production runtime
classpath. The classpath reader also handles sbt 2's `List(...)` exports and
test directories, verifies exported entries exist and rejects missing ones.
The guard and `_test` database names on 55473 are unchanged.

### Validation

Root `Test/compile` passes on the final Scala sources. Uncached `testOnly *`
was run for all six `catalogue-*`, all eight `plugins-*`, the seven
`util-plugins-*` projects, `plugin-api`, `plugin-testkit`, `architecture` and
`server`. The last server run enabled the real converter explicitly; no case
was ignored. All 217 failing cases have the same PostgreSQL connection error:

```text
org.postgresql.util.PSQLException: Connection to 127.0.0.1:55473 refused.
Check that the hostname and port are correct and that the postmaster is accepting TCP/IP connections.
```

| Group | Suites | Cases | Failed / ignored |
|---|---:|---:|---:|
| catalogue model/wire/Javascript/surface/config | 29 | 144 | 0 / 0 |
| catalogue infra | 27 | 302 | 142 / 0 |
| first-party plugins | 17 | 109 | 0 / 0 |
| plugin host, SPI and testkit | 31 | 142 | 0 / 0 |
| architecture | 6 | 13 | 0 / 0 |
| server | 84 | 740 | 75 / 0 |
| **Total** | **194** | **1,450** | **217 / 0** |

The 18 tile-runner and eight event-runner Python tests pass. The format
canary and tracked-source check pass. The package/import audit passes all
24 changed Scala sources, including the new files, and `git diff --check`
passes. No original answer, fixture or snapshot was re-recorded. The logs are
`target/close-m6/required-current-3.log`, `required-server-final.log`,
`registered-current.log`, `runner-current.log`, `events-runner-current.log`,
`imports-current-2.log`, `format-required-current.log` and
`live-preflight-current.log`.

### Owner decisions, separately from operational work

- The accessor-warning policy and Chimney policy are resolved by the owner's
  explicit authorization and the two cherry-picks above.
- Existing M6 §6 proposals still need acceptance or veto, especially the
  site-type refinement's 200 `{pending,job,applied}` versus master's 202 job
  response. No new decision to waive latency, accept unknown parity or loosen
  capture/enforcement rules is requested.
- Restoring the test cluster or a working escalation mechanism is an
  operational prerequisite, not a design decision. The code and the enabled
  proof gates are ready for that rerun.

### Proposed implementation commits and file ownership

Only the two authorized policy cherry-picks are committed in this continuation.
Interactive partial staging, including its cancellation, returned
`approval request failed`; no implementation commit or push was attempted.
The partial index was restored; all implementation changes are unstaged or new files.
The same approval error blocked stopping the failed Java-22 formatter process.
The successful formatting/builds used GraalVM 25.

Shared files below are split by the named hunks, not duplicated between commits.

| Proposed subject | Files / hunks |
|---|---|
| `Wire registered event catalogue imports` | `modules/catalogue/model/.../events/EventJobs.scala`; `modules/catalogue/infra/.../events/EventImportServiceContract.scala`; `modules/catalogue/surface/.../events/{EventsControllers,EventsJobRunner,EventsJobRunnerSuite}.scala`; `modules/util/plugins/infra/.../guard/CatalogueCall.scala`; `modules/server/.../{Composition,RegisteredCatalogues,RegisteredCataloguesSuite,TestComposition,CatalogueOracle}.scala`; `histmersionServer.scala`'s adapter/import hunks; `CatalogueOracleSuite.scala`'s adapter, event-job and replay hunks |
| `Honor configured point-area pruning` | `modules/catalogue/config/.../PlacesConfig.scala`'s package/import and kinds-transformer hunks, its new `PointAreaKindsSuite.scala`; `modules/catalogue/model/.../gazetteer/{Gazetteer,PointAreaKindsSuite}.scala`; `histmersionServer.scala`'s Chimney import, configured set and two consumer hunks |
| `Rematerialise findings after place overrides` | `modules/catalogue/infra/.../gazetteer/PostgresGazetteerRepository.scala`; `.../places/{PlaceWriteQueries,PostgresPlaceRepository,PostgresPlaceServiceSuite}.scala`; `.../places/refinement/PostgresServiceSuite.scala`; `.../maptiles/PostgresMapTileServiceSuite.scala`; `PlacesConfig.scala`'s tolerance-transformer hunk; `histmersionServer.scala` and `CatalogueOracleSuite.scala`'s repository-constructor hunks |
| `Check live tile permutations against the InMemory twin` | `scripts/dev/{events-read-equivalence,test-events-read-equivalence,tiles-read-equivalence,test-tiles-read-equivalence}.py`; `modules/server/src/test/scala/com/histmersion/server/liveTileOrder.scala` |
| `Record M6 integration and blocked copy proofs` | `rewrite/m6/acceptance.md`, `rewrite/STATUS.md` |

## 12. Restored test cluster continuation (2026-12-14)

This checkpoint supersedes §11's connection failures and uncommitted-work
status. All database work uses the existing shared cluster on 55473, user
`histmersion`, and owned scratch databases ending `_test`. No cluster was
created. No live database, 5432 or 55573 was used. Work remains local to
`close-m6`; nothing was pushed.

### Integration commits

The five commits proposed in §11 were made with the file/hunk ownership in
that table, in order:

| Commit | Subject |
|---|---|
| `e2f19c74a6` | Wire registered event catalogue imports |
| `b61bd15b88` | Honor configured point-area pruning |
| `b45879b54e` | Rematerialise findings after place overrides |
| `82f93d841f` | Check live tile permutations against the InMemory twin |
| `e98c6292cc` | Record M6 integration and blocked copy proofs |

The continuation also records these coherent follow-ups:

| Commit / subject | Files / purpose |
|---|---|
| `fdedafb91a`, `fe3172dce8`, `b39f05e5fb`: checked placement-set refactoring | `tools/refactor/placement-sets.py`, with seven fixtures; mechanical changes are separated from their application |
| `d8b25729b4`: Rematerialise InMemory findings after place overrides | `FindingPlaces.scala`, `FindingPlacesSuite.scala`, `InMemoryPlaceRepository.scala`, `CatalogueState.scala`, `Event.scala`, the shared `PlaceServiceContract` and the callers/fixtures receiving explicit geometry decoding and tolerance |
| `4cf2f7d665`: Avoid repeated site-property decoding in cold tile reads | `PlaceSql.scala`, `SiteTypesSql.scala`, `SiteTypesSqlSuite.scala` |
| `9bf9db0416`: Replay event imports with the original fixture chronology | `EventsControllers.scala`, `EventsJobRunner.scala`, `EventsJobRunnerSuite.scala`, `CatalogueOracle.scala`, `CatalogueOracleSuite.scala` |
| `75362284c6`: Verify clustered tile order on restored test copies | `CapturedTileOrder.scala`, `GridTileOrder.scala`, `GridTileOrderSuite.scala`, `liveTileOrder.scala`; the event/tile copy runners and their tests |
| `af0d413d75`: Limit override assignment candidates to the edited places | `PostgresGazetteerRepository.scala`; apply master's early filters before placeholder coverage and explicit-name resolution |
| `b2d35f0c24`: Compare catalogue writes on restored scratch databases | `scripts/dev/{catalogue-copy-equivalence,test-catalogue-copy-equivalence}.py`; server test entry points `CopyCatalogue.scala` / `copyCatalogueServer.scala`; synthetic `events/copy-names.json` |
| `fc0033b760`: Resolve repeated finding names once per period | `PostgresGazetteerRepository.scala`, `PostgresPlaceServiceSuite.scala`; reuse geocoder answers within one rematerialisation while retaining every finding link |
| `f9c501fa92`: Follow the stored catalogue id when patching imported events | `scripts/dev/catalogue-copy-equivalence.py`; compare the provider-record mapping and patch its actual stored event |
| `3e6019d014`: Apply the configured request timeout to the HTTP listener | `histmersionServer.scala`, `CopyCatalogue.scala`; apply the existing request budget to Netty's request and idle timeouts |
| Record restored-copy proofs and remaining cold-read blocker | `rewrite/m6/acceptance.md`, `rewrite/STATUS.md`; final evidence, cleanup and separate owner proposals |

### S9 capture replay and InMemory overrides

The original import-plus-patch answers now replay successfully. The fixture
stores findings written after master's overrides; the replay restores those
unchanged original INSERT statements immediately before the recorded places
rebuild, rather than exposing future findings to earlier overrides. The
fixture and answer files themselves remain unchanged. The two S9 ledger rows
move from `NotYet` to `Same`: 191 `Same`, nine `Intended`, three `NotYet` and
94 `Written` top-level blocks, still 297 in total. The remaining `NotYet`
blocks are the two complete M8 lint answers and M7's media tile block.
Imports use the real catalogue title as their
job subject, including the dry-run suffix. The replay supplies both required
wire booleans explicitly. No comparison normalization was widened.

InMemory now retains finding facts and a set of finding/place links, so one
finding can belong to multiple places. Override and reset recompute the edited
place's named, point and polygon assignments from those facts and the supplied
geometry codec/tolerance. Other place links survive. The pure cases check
geometry, time exclusion, reset and duplicate-link handling; the shared named
override regression passes on both twins (16 cases each). This is evidence for
these assignment paths, not a claim that every placeholder/geocoder case is
exhaustively covered. The broader `Gone.unlocated` proposal remains separate.

### Newest-backup profiling

The newest available dump is `histmersion-20261214T025418Z.dump`. A full restore
has 1,818,744 places, 17,841,486 place names, 4,247 events, 16,877 findings and
1,850,560 finding/place links in each copy. Its three densest z6 site buckets
contain 60,717, 54,802 and 46,526 rows. The 40 GB free-space guard remains in
force. Restores omit production ACLs because the fresh test cluster does not
have the production query role. Template cloning happens only after the first
scratch restore and ANALYZE finish, before either server starts.

The first full run (`target/close-m6/resumed-tiles.json`) compared 726 requests,
three warm reads and weak conditionals. It found no semantic, field, status,
ETag, stability or conditional differences. Raw SHA differences were 258 sites
and 83 events; the then item-only checker proved 185 and refused 156 clustered
cases. Both changed-cell invalidation probes passed. Next sites first-read
p95/max were 126.902/2,150.604 ms; warm p95/max were 2.769/5.358 ms.

The separate SQL profile (`target/close-m6/profile-tiles.json`) retained full
site density, omitting unused name data. Database-scoped `auto_explain` settings
applied only to the two owned copies. A 2,107.993 ms next plan spent 2,009.217 ms
in its 114,184-row site index scan, with 85,151 shared hits and 31,916 shared
reads. A typed 1,293.354 ms plan read 88,339 site rows and executed 17 empty
JSON-array function scans 91,236 times each. PostgreSQL reports JIT unavailable.
These are block counts, not measured I/O times. SQL accounts for most of the
HTTP outlier; JVM encoding costs have not been independently timed.

The cold-read change guards absent site-type property shapes before decoding
them and simplifies the time predicate to avoid repeated modern-property
decoding for dated rows. Ten null, missing, malformed-shape and populated SQL
projections match the pure decoder. The grid proof separately validates each
actual cluster key, coordinate and position, then invokes InMemory
`GridCell.merge`; metadata, dictionary multiplicities and complete feature
multisets must still match. Three crafted cases check mixed singleton/cluster
order and refusal of changed geometry, wrong coordinates and multiplicity.

The post-change sites profile (`target/close-m6/postfix-tiles.json`) checked
360 requests with three warm reads and weak conditionals. All 258 raw byte
differences now receive an individual grid/InMemory proof. There are no
semantic, field, status, ETag, stability or conditional differences; both
changed-cell probes pass. Both scratch copies and their files were dropped,
and the cleanup query found no leftovers.

| Sites profile | Next first p50 / p95 / max ms | Next warm p95 / max ms |
|---|---:|---:|
| Before property guards | 3.73 / 154.38 / 2,234.25 | 3.06 / 8.17 |
| After property guards | 3.92 / 138.23 / 2,251.04 | 2.66 / 4.61 |

The first-read p95 improves in this comparison, but the maximum does not.
The post-change slowest SQL plan still takes 2,151.079 ms with 31,677 shared
reads. These measurements do **not** close the cold-read target. The runner
still exits 1 with `budget_failures: ["tiles-sites:first"]`; SQL scanning and
property access remain a technical blocker, not an owner waiver. No builds
ran during either profiling measurement.

The final full run (`target/close-m6/final-full-tiles.json`, log
`final-full-tiles.log`) restores all 17,841,486 name rows and the complete
catalogue corpus above. It checks all **726 requests**, three warm reads and
weak conditionals. All **258 sites and 83 events** raw byte differences are
individually proved ordering permutations; the other 385 responses are byte
identical. No semantic, decoded-field, status, ETag, stability or conditional
difference remains. Both changed-cell invalidation probes pass. Both owned
copies and scratch files are dropped and the cleanup query is empty. No build
or other restore runs during the measurements.

| Endpoint | Next first p50 / p95 / max ms | Next warm p95 / max ms |
|---|---:|---:|
| sites tiles | 3.69 / 142.29 / 2,188.59 | 2.69 / 4.58 |
| events tiles | 2.80 / 25.66 / 199.39 | 13.12 / 16.68 |
| findings feed | 43.38 / 52.54 / 52.54 | 4.67 / 4.67 |
| events geo feed | 8.97 / 12.26 / 12.26 | 4.99 / 4.99 |

The strict payload proof gate is now met. **The latency gate is not:** the
runner exits 1 with `budget_failures: ["tiles-sites:first"]`. Sites miss the
100 ms first-read p95 check, and both tile layers have first-read maxima over
100 ms. The property guards and time-predicate change do not solve the broad
cold SQL scan. M6 remains unaccepted for this technical reason; the remaining
owner proposals below do not waive it.

### Restored-copy write harness

`scripts/dev/catalogue-copy-equivalence.py` restores the full catalogue into
two owned scratch databases on 55473, starts master's installed native server
and next's real catalogue adapter/import and PostgreSQL place services, and
uses the captured GVP/Wikidata answers through loopback/scripted upstreams.
Next's unrelated services use the test composition. It compares completed
GVP and Wikidata import reports, a patch of the imported event, ordered stored
Wikidata names/aliases, and period override/reset answers. The only value
normalization is declared creation/update/fetch/retrieval timestamps and UUID
values; other strings, numbers, arrays, missing fields and nulls remain exact.
Job-start status is recorded separately. Non-JSON HTTP errors retain their
status and body, unsuccessful answers fail the check, and partial evidence
is checkpointed so a later failure cannot leave a stale successful report.

The first full write attempt reached the imports, patch and names, then
next's override returned 503:

```text
Closing connection with 503: no response produced within the request timeout of 20 seconds
```

The earlier harness then raised `json.decoder.JSONDecodeError: Expecting
value: line 1 column 1 (char 0)` while reading that empty response. Both copies
were cleaned up. The correction filters assignment candidates to the edited
places before expensive coverage and name resolution, matching master's
behavior. The empty-database harness smoke passed four checks but is not
counted as restored-copy evidence. Its synthetic name-response fixture is
`events/copy-names.json`; no original capture or snapshot was re-recorded.

The next full run (`target/close-m6/copy-writes-full.json`) confirmed matching
GVP and Wikidata completed reports and two ordered, enriched Wikidata name rows
on each copy. It also exposed the harness's wrong empty-fixture patch id:
the restored GVP record maps to the existing `thera_eruption`, not
`gvp_13879`; both old patch requests returned 404 and the check correctly
failed. The override still returned master 200 / next 503, followed by master
200 / next 404 on reset after next's cancelled transaction. Both copies were
dropped and the cleanup query was empty.

The further correction resolves each distinct finding name/period once per
kind hint during rematerialisation, then projects the answer back to every
original finding, as master does. The cache is local to that repository call.
A PostgreSQL regression retains both placeholder links sharing one resolved
name and period; all 17 place cases pass. The copy harness now reads and
compares the unique stored catalogue mapping before patching its event, and
requires successful HTTP status as well as an exact normalized answer.

The corrected mapping run (`target/close-m6/copy-writes-fixed.json`) passes
both imports, the stored event-id comparison, the successful 200/200 patch and
the ordered enriched names. Override/reset still return 200/503 and 200/404;
cleanup again succeeds. This exposed a separate listener integration gap:
master applies `server.request-timeout-seconds` to both Netty request and idle
timeouts, while next declared the same setting but left Netty at its 20-second
default. The production and copy listeners now apply the existing configured
budget (reference default 1,800 seconds). No configuration default or test
timeout was increased. A long override can therefore finish its transaction
under the same HTTP budget as master.

The final full write run (`target/close-m6/copy-writes-listener.json`, log
`copy-writes-listener.log`) completes with **seven matching checks**: GVP and
Wikidata import reports, the stored event-id mapping, the successful imported
event patch, ordered enriched Wikidata names, period override and reset.
Every HTTP write returns 200 on both copies and no compared field differs.
Both sides store two enriched Wikidata name rows, including the expected
alias. Master 202 / next 200 job starts remain separately reported. The report
has `smoke: false`, `completed: true`, `equal: true`. Both full copies and
scratch files were dropped and the cleanup query found no leftovers.

### Final Scala and tool validation

Root `Test/compile` and uncached `testOnly *` pass for every requested project:
all six `catalogue-*`, all eight first-party `plugins-*`, all seven
`util-plugins-*`, `plugin-api`, `plugin-testkit`, `server` and `architecture`.
The final isolated run contains **197 suites, 1,461 cases, zero failed and zero ignored**.
The real converter is explicitly enabled and its database test executes.
The log is `target/close-m6/final-isolated-required.log`. Earlier all-green runs
had 196 suites / 1,457 cases and 197 suites / 1,460 cases; the final run adds
the three grid-proof cases and the shared-name placeholder regression.
The 217 connection failures in §11 are fully superseded.

A later rerun overlapped the full restore's index builds and hit four existing
30-second case timeouts, in `PostgresGeometrySuite`,
`PostgresAttestationSourceReferencesSuite`, `PostgresEventImportServiceSuite`
and `PostgresEventServiceSuite`:

```text
java.util.concurrent.TimeoutException: test timed out after 30 seconds
```

That run stopped at catalogue infra (`target/close-m6/final-all-after-resolution.log`).
All four cases pass in the final isolated full run. No test timeout or
enforcement rule was changed.

All 40 Python/refactoring cases pass: 19 tile-runner, nine event-runner, five
write-comparison and seven placement-refactoring fixtures. The package/import
audit inspects all 46 changed module Scala sources and reports zero changes
needed (`target/close-m6/imports-listener-final.log`). The format canary and complete
tracked-source check pass (`target/close-m6/format-listener-final.log`), as does
`git diff --check`. The original catalogue fixture, answers and snapshots have
an empty diff against `next-base`. Only the two authorized enforcement files
named in §11 differ; no additional enforcement or owner-protected file was changed.

### Owner decisions

- The existing M6 proposals in `migration.md` §6 still require acceptance or
  veto. In particular, refinement's 200 `{pending,job,applied}` versus master's
  202 job response is a proposal, not accepted behavior.
- Import job-start status is also reported separately from completed-job
  equivalence: master returns 202 and next 200 under the existing job-envelope
  proposal. Successful completed imports do not decide that proposal.
- The broader place removal/merge `Gone.unlocated` proposal is not closed by
  the override fix. No latency waiver or acceptance of unproved tile changes
  is requested. The two authorized enforcement policy decisions remain the
  cherry-picks recorded in §11; no additional enforcement file was changed.

## 13. Accepted job starts and cold tile closure (2026-12-14)

This section supersedes §12's job-response proposals and cold-read blocker.
The owner requires started jobs to return master's 202 response and first-read
sites/events p95 to stay at or below 100 ms. Maxima remain recorded separately.

### Started jobs and override classification

`JobInfo.started` owns the typed Accepted output for catalogue import, event
rederive, candidate search and site-type refinement. These are the four
catalogue operations whose master declarations return 202. Gazetteer and
basemap starts retain master's 200 declarations. Refinement returns the shared
job envelope, including master's subject and dry-run suffix, instead of a
pending-count wrapper. Its OpenAPI response differences are gone, and the
import replay requires 202 while retaining `Same`; the corresponding
200-versus-202 proposals are removed from `migration.md` §6. The frozen catalogue
capture contains no refinement-start step; refinement is checked over HTTP and
through the typed operation output.
The copy harness requires 202 on both import starters. The original captured
answers were not re-recorded.

The remaining `Gone.unlocated` proposal concerns removal and merge. Period and
point overrides now rematerialise findings, so the stale
`OverrideChanged.unlocated` proposal has been removed. The seven completed
write checks in §12 remain historical evidence; their old next-200 job-start
observation is superseded by the new typed-output and HTTP replay checks.

### Profile and fix

Profiling used restored copies of `histmersion-20261214T025418Z.dump`, still the
newest backup, exclusively on port 55473. `EXPLAIN (ANALYZE, BUFFERS)` of the
previous slowest world-tile query shape took **1,069.85 ms**: the planner chose
`places_kind`, rejected 1,676,418 rows and retained 114,184, despite the matching
`places_site_map` partial index. It estimated 1,757,130 candidate rows and read
114,771 shared buffers; materialized intermediates and the sort spilled to
temporary files. Alternative range predicates and index-cost experiments did
not remove the underlying repeated work. No planner setting or index was
changed in production code.

The undated-cell read used `site_undated_cells_pkey`, read 758 stored rows into
162 world cells and took **6.79 ms** (25 shared reads). Its persisted build
matched the undated generation, 16 cells per side and kept zoom 6. The existing
build and indexed kept-cell read remain in use.

Startup now prepares a generation-keyed projection of eligible sites: native
range text, classification, numeric midpoint and PostgreSQL unit-square
coordinates. A period-selection mask is shared across coordinates, site types
and undated flags in the existing tile byte cache. PostgreSQL retains period
and finding/event evidence selection. Places changes reload the projection;
places, corpus and events generations invalidate masks. Cell grouping is
shared with the InMemory twin, and singleton properties retain their existing
repository decoding. ADR [0122](../../docs/adr/0122-share-site-tile-projections-and-period-selection.md)
records the memory, startup and invalidation tradeoffs.

An intermediate implementation repeated native array binding for every tile
and still measured 238.96 ms p95. Sharing that selection produced a passing
sites-only diagnostic (`target/close-m6/shared-selection-sites.json`): 360 first
and 1,080 warm reads, **30.08 ms first p95 / 622.86 ms max**, with all 259 byte
differences individually proved as ordering only and both changed-cell probes
passing. Its next changed-cell read took 1,208.43 ms to rebuild the projection.
This reused diagnostic copy omitted name rows and is not the final full-copy
acceptance run.

The backup contains 13 site ranges with a zero lower bound. Eager calendar
decoding initially failed with `Unreadable(a computed value,lower)`; native
range selection and numeric aggregate projections preserve the existing tile
semantics. A PostgreSQL regression covers these ranges while asserting that
`Year.fromLong(0)` remains refused. No stored range or calendar rule changed.

### Full-copy acceptance measurement

`target/close-m6/accepted-cold-full.json` and `accepted-cold-full.log` record the
final fresh restore, complete name rows, template clone, SQL profiling and
post-read invalidation probe. The corpus is unchanged from §12: 1,818,744
places, 17,841,486 names, 4,247 events, 16,877 findings and 1,850,560
finding/place links. The runner compares **726 first requests**, three warm
reads per request and weak conditionals. It exits **0**, with
`budget_failures: []`.

| Next route | First p50 / p95 / max (ms) | Warm p95 / max (ms) |
|---|---|---|
| sites tiles (360 first reads) | 6.46 / **57.46** / **1,051.20** | 4.51 / 11.13 |
| events tiles (360 first reads) | 7.14 / **61.55** / **1,835.18** | 20.54 / 86.14 |
| findings feed (3 first reads) | 13.88 / 192.26 / 192.26 | 7.85 / 7.85 |
| events-geo feed (3 first reads) | 11.17 / 21.29 / 21.29 | 8.67 / 8.67 |

Master's sites/events first p95 is 174.45 / 50.95 ms, with maxima
1,360.63 / 694.06 ms. Next's sites/events first-read p95 both meet the owner's
100 ms gate. This is a p95 result: maxima remain above 100 ms. The slowest
next requests are an events world tile scoped to `eastern_mediterranean`
(1,835.18 ms) and an undated sites tile at z7/x28/y56, above the kept-cell zoom
(1,051.20 ms). The first new period window at the world tile takes 727.86 ms.
The three-sample findings feed measurement is retained separately and is not
part of the specified sites/events tile p95 gate.

All **258 sites and 83 events byte differences** are individually proved by
the InMemory order runner. There are no semantic, decoded-feature-field,
status, ETag, stability or conditional differences. Both changed-cell probes
pass. Next's changed-cell read takes **1,780.38 ms**, including the places
projection reload; its subsequent conditional response takes 6.06 ms.
Master's changed-cell read takes 12.42 ms. This invalidation cost is reported
separately from the first-read distribution.

Both restored databases and scratch trees are dropped. A separate query of
the two owned database names returns no rows. The live database, other ports
and original master answers were not touched. The cold tile technical blocker
from §12 is closed; landing and the remaining unrelated §6 proposals remain
separate owner work. No latency waiver is needed for the specified tile p95
gate.

### Final validation

Root `Test/compile` and uncached `testOnly *` pass for all six `catalogue-*`,
all eight first-party `plugins-*`, all seven `util-plugins-*`, `plugin-api`,
`plugin-testkit`, `server` and `architecture`. The final log is
`target/close-m6/accepted-cold-required.log`: **26 successful tasks, 200 suite
runs and 1,471 cases, zero failed and zero ignored**, exit 0. Suite runs count
the JVM and JavaScript executions separately. `RealConverterDbSuite` executes
its database case with the real converter enabled.

sbt emits one non-fatal worker-thread diagnostic between successful tasks:

```text
java.util.ConcurrentModificationException: mutation occurred during iteration
at sbt.internal.WorkerProxy.$init$$$anonfun$2(WorkerExchange.scala:297)
```

All requested tasks complete afterwards. The existing git-version probe also
prints `fatal: No names found, cannot describe anything.` without failing the
build. Neither diagnostic is suppressed or counted as a passing test.

`scripts/enforcement/format-check.sh` passes its failing canary and complete
tracked-source check (`target/close-m6/shared-selection-format-check.log`). The
package/import audit checks all 26 changed Scala sources with zero changes
needed (`shared-selection-imports.log`). The 19 tile-runner and five
catalogue-copy Python tests pass. `git diff --check` passes, and the original
catalogue captures have an empty diff against `next-base`. This continuation
changes no enforcement or owner-protected file. No technical blocker remains
for the two owner decisions in this task; the other migration proposals still
need their existing owner review.

### Commit/file map for this continuation

| Commit subject | Files |
|---|---|
| `Return accepted job responses for catalogue starters` (`e7ee83846d`) | `util/jobs/wire/.../JobInfo.scala`; catalogue model `places/refinement/SiteType.scala`, surface `places/PlacesControllers.scala`, wire `events/EventsOperations.scala`, `places/{Place,PlacesOperations}.scala` and `events/StartedJobsSuite.scala`; server `RefineSites.scala`, `CatalogueOracleSuite.scala`, `CataloguePluginsHostSuite.scala`, `OpenApiContractSuite.scala`; `scripts/dev/catalogue-copy-equivalence.py`; `docs/user-guide/reference/rest-api.md`; `rewrite/migration.md` |
| `Share site projections and period selection across tiles` (`e7270163b4`) | catalogue model `maptiles/{MapTileService,TileCell,TileCoord,GridCell}.scala` and `TileGeometrySuite.scala`; catalogue infra `maptiles/{TileRepo,SiteTileRepo}.scala`, `maptiles/stored/SiteTileRow.scala`, `places/{PlaceSql,SiteTypesSql}.scala`, tests `maptiles/{MapTileServiceContract,PostgresMapTileServiceSuite,SiteTileRowSuite}.scala`, `places/SiteTypesSqlSuite.scala` and `resources/maptiles/zero-period.sql`; server `MapTilesComponents.scala`; `docs/adr/0068-share-site-tile-projections-and-period-selection.md` (now 0122) and ADR index |
| `Record accepted job starts and passing cold tile budgets` | `rewrite/m6/acceptance.md`, `rewrite/STATUS.md`; `rewrite/migration.md`'s stale import `NotYet(S7)` row is narrowed to the remaining early-refusal proposal |

## 14. The open slices under the functional bar (2026-12-26)

A documentation audit at `next` `f37925be4d`; no code or test changed. The owner's decision of 2026-12-22
(`../roadmap.md`, "What parity means"; `../migration.md`, "Owner decisions of 2026-12-22") makes parity functional:
every capability exists, no data is lost, research in flight continues. Master's recorded answers are scaffolding
(#626) and restored-copy *equivalence* is replaced by M12 S1's single functional check on a restored copy
(`../m12/plan.md` S1). Each item that §1 still showed as open for S7, S9 and S11 is classified here as **met**
(an existing test proves it), **dropped** (open only for exact equality, no longer required) or a **real gap**
(capability or data safety). `CatalogueOracleSuite` and its answer files were retired on `next` in `6e2a6afe56`;
`../m12/oracle-retirement.md` §2.11 maps each capability it exercised to its tests, with mutations 32–43.

| slice | item still open in §1 | class | evidence |
|---|---|---|---|
| S7 | refinement's job answer (200 against master's 202) | met | §13: `JobInfo.started` returns 202 for the four catalogue starters; `StartedJobsSuite`, `OpenApiContractSuite` |
| S7 | the plugins' recorded-answer suites and registration | met | `GvpSuite`, `NoaaSuite`, `WikidataSuite`, `SiteRefinementSuite`, `AwmcSuite`, `ChronOntologySuite`, `CliopatriaSuite` (recorded upstream answers, no network); `CataloguePluginsHostSuite`, `CatalogueHostSuite`, `PluginCataloguesSuite`, `RegisteredCataloguesSuite` |
| S7 | full-copy GVP/Wikidata reports equal to master's | dropped | copy equivalence; the import capability is held by `EventImportServiceContract` (both twins) and the M12 S1 check |
| S9 | `written.txt`'s event writes, the GVP import and the patch of an imported event replayed | dropped | replay retired (`6e2a6afe56`); the capabilities are held by `EventServiceContract`, `EventImportServiceContract`, `EventLinkServiceContract` (both twins), `CorrectionSuite` and `EventsControllersSuite` (§2.11) |
| S9 | import job starts answer 202 | met | §13; the import replay required 202 before its retirement, `StartedJobsSuite` keeps it |
| S9 | an import plus a patch compared on restored copies (plan §4) | dropped | copy equivalence; §12 ran it once (completed imports, the event-id mapping, the 200/200 patch); M12 S1 checks import and patch functionally on the candidate |
| S11 | cold first-read p95 ≤ 100 ms at live density | met | §13: 57.46 ms sites, 61.55 ms events, on the newest backup, every byte difference proved an ordering difference |
| S11 | tile equivalence on the live copy | dropped | equivalence; §13 nonetheless proved all 258 + 83 byte differences as ordering only. Lasting proofs: `MapTileServiceContract` (both twins), `CapturedTileOrderSuite`, `GridTileOrderSuite`, `TileGeometrySuite`, `SiteTileRowSuite` |
| S11 | `map.txt`'s tile section replayed | dropped | retired with `CatalogueOracleSuite`; the 91 media lines went with M7 (`MediaReadRoutesSuite`, oracle-retirement §2.1) |
| S11 | first-read maxima (1,051 ms sites, 1,835 ms events) and the changed-cell read after an edit (1,780 ms, master 12 ms) | budget re-run | not part of the p95 gate (§13); re-measured with the interactive budgets at restored density in M12 S1, where a miss needs the owner's acceptance |

**Counts.** Met 4, dropped 5, real gap 0, budget re-run 1. No item protects stored data on its own: the
catalogue's data paths (bundles, merges, restore) are M8's and are audited there.

Outside these slices and unchanged: the owner's formal acceptance of M6 (`../STATUS.md`); the `Gone.unlocated`
proposal for place removal and merge (`../migration.md` §6). Two items `../milestone-status.md` listed beside M6
are fixed on `next`: the leads reach research's coverage (`fe68bc9ece`), and the `/api/places?q=` result-set
difference found in M8 §70 (`b0b85a72ba`, `4bfd89afa0`, `7ea8acb058`).
