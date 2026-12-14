# M7 plan: Media (written 2026-12-13)

The M7 row of [the roadmap](../roadmap.md): assets and IIIF, thumbnails, links, imports, covers, figures,
licences, the pictures' map layer; media plugins. Acceptance: `oracle/media/*`; read and write equivalence.
Depends on M6 and M4. This follows [M4](../m4/plan.md), [M5](../m5/plan.md) and [M6](../m6/plan.md): each slice
is one PR into `next` or a short stack, with inventory lines, named oracle steps, contracts on both twins and
any [migration §6](../migration.md) differences. [acceptance.md](acceptance.md) records evidence as slices land;
this document does not claim that media is implemented.

## 1. Sources, ownership and boundaries

Behaviour was inspected with `git show origin/master:<path>` at
`411ba5c21f77bb722d9e4423279904fb4d9ef256`. Its five media answer files are byte-identical to
`4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21`; pin the latter for answers, as M4–M6 do. Next at
`0d2a503418fcc9f667d93f429d5192135c9a987e` has no `oracle/media/` files or media implementation sources.
Master's Scala is the specification to read, never code to copy under its old exceptions.

Paths in the source map below use these master roots: **V** = `modules/values/src/main/scala/com/histmersion`,
**C** = `modules/core/src/main/scala/com/histmersion`, **D** = `modules/db/src/main/scala/com/histmersion`,
**S** = `modules/server/src/main/scala/com/histmersion`, **F** = `modules/files/src/main/scala/com/histmersion`,
**A** = `modules/api/src/main/scala/com/histmersion`. A feature path means its named files, including its row
records; tests use the corresponding `src/test/scala` roots. `oracle/` below means
`modules/server/src/test/resources/oracle/`, not a new top-level directory.

| owned table or shape | slice and responsibility |
|---|---|
| `assets`: source figures and provider pictures, original bytes and thumbnail bytea, hashes, dimensions, metadata, rights, geometry, period, identity and provenance | S1/S2 records and storage; S4 IIIF; S7 imported pictures; S8 covers, illustrations and licence filling |
| `asset_links`: semantic links from a named source figure to a place, event, finding, source or article | S3 create/list/delete, conversion reconciliation and source referrers |
| `media_links`: pictures displayed on places, events and sources, with role, property, item, rank and matching basis | S2 store; S7 import; S8 cover/illustration selection; S9 cards and map |
| `media_checks`: provider/target checkpoints, found count, checked time and Wikidata item | S7 target selection, retry, refresh and resumable import batches |
| identity's aliases/tombstones, catalogue's `map_changes`, library's source touch | effects through owner ports and the adopted schema, modeled in the same atomic write by the twins |

Use the generated `media-{model,infra,wire,surface,config}` parts, packages `assets`, `links`, `imports`,
`covers`, `figures`. Model owns records, pure decisions, service traits with private `Implementation` and public
`InMemory`, repository ports and settings records. Infra owns private Postgres repositories/rows and public store
facades. Wire owns separate wire records, operations and Markdown; surface parses once and calls services;
config reads and documents settings. Share one immutable `MediaState` through atomic publication; every service
contract runs on both twins. Failure publishes no partial metadata or links. Network, converter and filesystem
work stays outside transaction brackets; committing decisions recheck state under the maintenance permit.

Follow [modules](../design/modules.md), [features](../design/features.md), [persistence](../design/persistence.md),
[plugins](../design/plugins.md), [dependencies](../design/dependencies.md) and [web](../design/web.md). Media may
use catalogue-model and the lower util areas, but cannot join catalogue, library, research or personal tables.
Master's `MediaRepo.placeAt/placeThumbsIn`, `ImportRepo`, `CoverRepo` and `FigureRepo` contain such joins; port
their behavior through services, not their SQL. No schema migration is planned. Decode existing rows without
skipping or silently repairing them; a data incompatibility follows migration §3 before cut-over. Any later
V117+ schema/index change needs its own restored-copy rehearsal; the cut-over release adds none.

### 1.1 Dependencies and contributions

- **M4 library:** media owns a source-facts port for canonical lookup, existence, markdown, licence, identifiers,
  Calibre id, cover candidates and source touch; library implements it. Supply batched facts and exact counts,
  without an N+1 read or library-infra dependency. Library's ingest/note-import path calls media's figure port:
  additive upload and conversion replacement are distinct operations. Register the source referrer from library's
  side of the dependency edge, with media-owned transaction-aware callbacks; media never imports library.
- **M6 catalogue:** obtain places/events, mapped target eligibility, names/name keys, exact external ids, aliases,
  point-on-surface/clipped geometry and effective dates through catalogue-owned services. Category write-back
  uses a catalogue operation. Complete these batched ports before S7; an imported picture first inherits the
  target's location and dates only where its own are missing. Covers get no map point; fully open target periods
  are not copied as dated pictures. S9 contributes the pictures' `MapLayer` to M6 S11.
- **Mixed views:** `server.views` joins source illustrations and place/event pictures through services. S9 closes
  M3's source JSON/view/page and M6's card placeholders. Personal registers `PictureReferable` through identity's
  contribution mechanism; bookmarks/notes retain picture identity. Research/article target handling is supplied
  through the upper-area composition seam, without media importing research.
- **M4 plugin host:** reuse staged registration, generation retention, grants, secret references, guarded calls,
  HTTP replay, E-PLUGINCALL and E-PLUGINSCAN. M6 supplies `upstreams-wikidata`'s ranked claims and categories and
  `upstreams-dating`; reuse them. S5 adds the media SPI kind and host registry; S6 adds the ten plugins.
- **M8 data:** S10 supplies media's tables, thumbnail cache, checks and exchange contributions (§6); M8 supplies
  the global lint runner, streamed bundle container, merge sessions/apply/ledger, backup and maintenance flows.
- **M10 web:** S9 supplies the picture/card/map contracts, thumbnail/file and IIIF URLs and retained credits;
  M10 builds the Pictures sidebar, popup/lightbox and browser interaction. M7 still measures its own interactive
  endpoints now. M9's actor/workflow attribution is connected through existing creator capabilities when ready.

These are real prerequisites, not reasons to mark an unimplemented path equivalent. Until a dependency lands,
each affected oracle entry names it as `notYet`; fixture restoration proves reads only. M4/M6 acceptance files
describe unfinished work, so their milestone labels alone are not evidence that these joins exist.

### 1.2 Rules every slice carries

- **No paid providers.** Eight keyless collections work with stock settings. Smithsonian and Europeana remain
  optional free-key plugins, off by default; no subscription, paid fallback or mandatory credential. Secrets are
  references resolved by the host and sent as hidden `X-Api-Key` headers, never URL parameters or recorded headers.
- **Master's licence policy.** Preserve classification, statement/URL precedence and credit trimming. Default
  reusable families are CC0, public domain, CC BY and CC BY-SA where that collection allows them; museums and
  LoC have narrower defaults (§3). Config may opt into NC, ND or GFDL families master supports. Unknown and
  all-rights-reserved are always refused, even if the CSV names them. A plugin cannot widen the host policy.
  Rejudge completed records; refresh retains a now-refused stored picture and reports it as revoked for review.
  Calibre/Open Library covers have no reuse licence, stay local and are excluded from bundles.
- **One deterministic total order.** Preserve master's primary ranking and null placement; use the in-memory
  comparator's code-point text order and a unique final key in Postgres and memory. Text SQL uses `COLLATE "C"`;
  test supplementary Unicode as well as case, accents and punctuation. Media listing needs a final asset uid
  after retrieved time descending, citekey and name: provider rows can tie. Facets use count descending then key;
  geo uses period start nulls last then uid; links use id; card selection preserves role, own/equivalent preference,
  rank and uid. Test targets/checkpoint batches and nested lists too. Never sort response arrays in the oracle
  normalizer to conceal a difference. The owner's ordering decision is already in migration §6.
- **No rule loosening or oracle re-recording.** Compiler flags, casts, canaries, library boundaries and Kindlings
  rules apply throughout. A needed boundary/edge is an enforcement-only prerequisite PR before dependent code,
  with both integrity jobs green. If that would loosen a rule, stop that slice and propose the change to the
  owner in the milestone issue. No new exception, allow-list extension, suppression or replacement derivation.
- **Real-time UI.** Interactive answers must meet ≤100 ms at restored live densities (§5), including the work
  a hover, keystroke or map move causes. Slow imports/covers run as jobs; their acknowledgement and progress reads
  remain interactive. Tiny fixtures, cached results and compilation do not establish this budget.

### 1.3 Settings and SPI detail

Audit all 116 media settings in [the config inventory](../inventory/config.md) against master's config records
and `modules/config/src/main/resources/reference.conf`. Preserve defaults, environment keys and reload behavior
for request timeout/user-agent/interval/retries/Retry-After, default/max limits, rendition/thumb size, byte limit,
per-property count, import batch, same-site distance and samples; Wikidata properties/batch/maxlag, Commons and
depicts; every collection's enabled/API/image/candidate/per-place/interval/display/max-year/licences/exclusions;
plugin-collection default/per-collection licences; covers' URLs/interval/sizes and all illustration thresholds.
Shared `histmersion.http.*` already exists on next: an effective timeout or user-agent change must be tested and
listed in migration §6, never silently dropped during the move. Secrets and plugin enablement remain in
`histmersion.plugins.media-<id>`, separate from host-owned policy. Settings belong in media-config or the owning
util config part; URLs, budgets and limits do not become constants in model code.

S5's data-only SPI includes `MediaCollection`, `MediaItem`, `MediaFound`, `MediaCompleted`, `MediaUse`,
`MediaTarget`, `MediaPlace`, `MediaEvent`, `MediaRendition`, `MediaRights` and `MediaMatchRule`. Preserve Own
batch search and completion, searched Museum/Map/PlaceIds rules, per-item unreadability, unanswered targets,
roles, ranks, categories, stated rights and rendition metadata. Every metadata accessor, check, search and
completion is called through the guard with its generation's authority; the host converts SPI-owned values and
failures, then makes matching/licence/commit decisions. A provider search's relevance order is retained before
the per-place cap. Museum geography is resolved by names/ids and dates, never inferred from nearby coordinates;
same-site distance serves the separate catalogue equivalence rule.

## 2. Slices and their proof

All slices carry operation Markdown, reference-page changes, authorization checks and registry snapshots for
the surfaces they add. No standalone CLI implementation calls media internals or opens its own HTTP client.

| slice | what it builds, by part | evidence required |
|---|---|---|
| **S0** oracle inventory, fixtures and replay | server test harness and committed capture tooling (§4); five answer files copied unchanged; executable step/dependency ledger, identities, pre-request checkpoints, request/binary/HTTP metadata and final-row comparisons | pinned master runs its original scenarios with update disabled and all comparisons passing; hashes/provenance checked; every heading/section accounted for, including M8 and cross-area lines; no skipped DB suite |
| **S1** media model and rights | media-model's asset/source-figure/provider/target/role/rights records, `MediaState`, pure safe-name/hash/deduplication/reconciliation and matching rules; kernel media read/write permission types, licence/attribution and host licence-reader gaps completed at their owners; media-config settings records/defaults and bounds | `licences.txt` in full, including both config key families and stated attributions; `LicencePolicySuite`, `AssetPlanSuite`, `FiguresSuite` and matching/date cases ported as pure tests; codec/row/parser laws |
| **S2** assets and picture reads/writes | model `AssetService` and both twins; infra `AssetRepo`/`MediaRepo`, source-facts/touch integration; wire/surface source figure list/upload/detail/patch/file, media list/show/facets/thumb/file and geo (§2.1); config limits; additive upload versus conversion replacement, provider save/rights refresh/thumbnail setters and internal displayed-picture links | `pictures.txt`'s figures/again/refused/empty, patch/start/end/inverted/missing, asset/media/facet/file reads; `AssetServiceContract` on both twins, including populated provider states, rollback and tied pages; binary digests; S2 read/write equivalence |
| **S3** semantic links and identity | model `AssetLinkService` with twins; infra links and transaction callbacks; wire/surface list/create/delete; source/finding rename/delete referrer, figure rename/delete reconciliation, `PictureReferable`, personal integration | `pictures.txt`'s links to all five target kinds, bad relation/missing asset, repeated delete, `asset_links`/`delete_asset_link` tools and picture bookmark; library `referrers.txt` media lines; shared referrer/rollback contracts and write equivalence |
| **S4** IIIF and image boundary | pure wire/model grammar for region/size/format; infra bounded image decode/crop/bilinear scale/encode behind a format boundary; surface info/image routes, public URL and cache headers; config image/input/output budgets | `pictures.txt` IIIF lines, statuses/types/lengths/digests unchanged; `IiifSuite` plus valid `max`, pixel crop, width/height/exact/best-fit, transparent PNG→JPEG and corrupt/out-of-bounds cases; JVM and native proof. Percentage regions, old `full` size and nonzero rotation refusals are retained |
| **S5** media SPI and guarded host | plugin-api media records and `MediaCollection` kind; util-plugins model registry and infra guarded metadata/check/search/event/batch/complete adapters; config `media-collections` grants and `FirstPartySettings`; plugin-testkit wrappers; SPI generation/surface record; upstreams-media text helpers | staged rollback, an unresolved secret reference, a duplicate or reserved id, retained generations, targeted reload and call-budget tests; external consumer and SPI signature checks; testkit exercises searched and Own collections; E-PLUGINCALL/scan remain enforced |
| **S6** ten first-party plugins | plugins-media and allowed upstream parts, manifests/defaults, ServiceLoader/native reachability; the collections and rights/matching behavior of §3; shared free-text date grammar through Kindlings; reuse Wikidata/dating upstreams | `MediaPluginsKitSuite`, collection/Commons/keyed/portal parser suites, master's `MediaTrafficSuite` trace; provider answers/requests underlying all ten `imports.txt` collections via testkit (full import replay in S7); missing/free fixture key controls, per-plugin grants and E-PLUGINSCAN; no external traffic in CI |
| **S7** import services and jobs | model `ImportService`, importer decisions and twins; infra owned checks and commits plus catalogue service adapters; wire/surface providers, synchronous dry run/single target and asynchronous import; config pacing/retries/limits/batch/backoff; util-jobs contribution `media-import`, single active media run, progress, stop/restart/checkpoint behavior | `imports.txt` including `zq-own`, `zq-search`, unknown/many refusal and every stored/check/link row; populated `ImportServiceContract` on both twins; `PluginMediaImportSuite`, import/progress/collections/portals job and politeness cases; fixture 300-event job; import write equivalence |
| **S8** covers, illustration choice, figures and ingest | model `CoverService`, `FigureService`, cover choice and `FigurePick`, populated twins and source-facts port; infra cover queries/figure licence fill through library facts, converter thumbnail adapter and Calibre collection adapter; wire/surface cover upload/run/job and fill-licences; config covers/illustration rules; library ingest/re-OCR/import hook and original body asset URLs | `covers.txt` and `imports.txt` Open Library sections; `pictures.txt` cover/refusal/illustration/fill sections; acquisition `licence.txt` fill lines; `CoverServiceContract`, `FigureServiceContract`, `SourcePicturesSuite`, `MediaCmdSuite`, converter and Calibre fixture proofs; source-note/ingest round trip and write equivalence |
| **S9** cards and pictures' map layer | media-model MapLayer implementation/ports; media-infra owned candidate selection and batched geo facts, catalogue adapters; catalogue wire/surface keeps `/api/tiles/media/{z}/{x}/{y}`; server views register source/place/event pictures, illustration and referable contributions; config same-site distance and feed/card budgets | `pictures.txt` complete tile section and source/place/event reads; catalogue `map.txt` media lines and `MediaMapLayerSuite`; nonempty equivalent-place card contract on both twins; M3 source view/page asset URLs; real-copy tile/read equivalence, cache invalidation and ≤100 ms evidence |
| **S10** data contribution and M8 handoff | model pure asset plan/merge decisions and owned contribution ports; infra media-carried/merge adapters, blob access and media-licence check; server registers tables, cache and contributions; no new media REST endpoint | `pictures.txt` lint via test-side runner; `exchange.txt` local mutations and media entity/blob projections against generated master checkpoints; two-twin asset/link merge cases; registry/data-tree/storage/job-kind lines; complete M8 dependency ledger (§6), with full exchange replay still M8's |

### 2.1 Operations: master surfaces, projected once

Master's `MediaRoutes`, `MediaTools`, `IiifRoutes`, `A/Api.scala`, `api/media/*`, CLI `MediaCmd`, `MediaCovers`
and `commandline/MediaArgs` determine these surfaces. REST-only binary/image endpoints stay visible declarations.
Reads use the media-read grant and mutations the media-write grant; test both granted and refused principals,
MCP discovery and generated CLI availability. Page/image admission and any change from master's public routes
must be explicit in migration §6 and checked through actual HTTP policy; this plan grants no new exception.

| slice | REST | MCP on master | CLI on master |
|---|---|---|---|
| S2 | GET/POST `/api/sources/{citekey}/assets`; GET `…/{name}/detail`; PATCH `…/{name}`; GET `/source/{citekey}/assets/{name}` | `assets`, `patch_asset` | `assets`; `media detail`, `media patch` |
| S2/S9 | GET `/api/media`, `/api/media/{uid}`, `/api/media/facets`, `/api/media-geo`; GET `/media/{uid}/thumb`, `/media/{uid}/file` | none | `media list` (including facets), `media show` |
| S3 | GET/POST `/api/asset-links`; DELETE `/api/asset-links/{id}` | `asset_links` searches or creates; `delete_asset_link` | `asset-links search`, `add`, `rm` |
| S4 | GET `/iiif/{citekey}/{name}/info.json`; GET `/iiif/{citekey}/{name}/{region}/{size}/{rotation}/{filename}` | none | none |
| S7 | GET `/api/media/providers`; POST `/api/media/import`, `/api/media/import/job` (202) | none | `media providers`, `media import <provider>` (dry run synchronously, apply as job, optional follow) |
| S8 | POST `/api/media/covers`, `/api/media/covers/job` (202); PUT `/api/media/sources/{citekey}/cover`; POST `/api/media/fill-licences?apply=…` | none | `media covers`, `media fill-licences` |

Keep media list filters `provider`, `license`, `place`, `event`, `q`, `limit`, `offset`; `source` means no provider,
`none` means blank licence. Geo filters are `kind`, `from`, `to`, `limit`, `provider`, `license`; preserve master's
window endpoints. Links filter `citekey`, `asset`, `target_type`, `target_id` on REST, camel-case on MCP.
Patch carries kind/caption/license, paired lat/lon and separately mergeable period bounds. Relations are `depicts`,
`taken_at`, `illustrates`, `page_of`, with optional `xywh`/notes. Import requests carry provider, dryRun, limit,
place/event and refresh; reject incompatible targets and non-job bulk applies. Covers retain cover/illustration
switches, explicit ISBN, refresh, limit and citekey; upload accepts only Calibre, a nonblank key and valid image bytes.

The generated CLI may need descriptor-driven job following, file input and collection-provider execution.
Land that shared platform prerequisite before S7/S8 use it; do not copy master's per-command HTTP, local SQL or
filesystem traversal into the CLI. Keep master's user actions and report text; any syntax/tool split required by
one operation per declaration is a proposed §6 difference, not assumed approval. In particular master's combined
`asset_links` MCP search/create needs explicit read/write declarations and independent permission checks.

### 2.2 Master files each slice ports

| slice | behavior sources on the pinned master |
|---|---|
| S0 | server test `server/MediaOracleSuite.scala`, `server/media/{MediaWire,FakeMediaHttp}.scala`; server resources `oracle/media/*.txt`, `media/*.json`, `traffic/media.txt`; all media service/controller contracts |
| S1/S2 | `V/domain/{Licence,Attribution}.scala`, `V/domain/media/{Asset,MediaRole}.scala`; `C/domain/media/assets/{NewFigure,Reconciled,AssetPlan}.scala`; `D/domain/media/assets/{AssetRepo,MediaRepo,ProviderAsset,Rights,Known,SourceFigure,*Row}.scala`; `S/domain/media/{MediaState,MediaSources}.scala`, `assets/{AssetService,AssetsControllers,HeldAsset,HeldMediaLink}.scala`; `A/media/*` |
| S3 | `D/domain/media/links/{AssetLinkRepo,AssetLinkSourceReferrer}.scala`; `S/domain/media/links/{AssetLinkService,AssetLinksControllers}.scala`; `S/domain/media/assets/PictureReferable.scala`; `S/domain/media/MediaTools.scala` |
| S4 | `A/media/{Iiif,ImageSize}.scala`; `S/domain/media/assets/{IiifControllers,IiifRoutes}.scala`; API test `IiifSuite.scala` |
| S5/S6 | plugin-api `com/histmersion/plugin/Media*.scala`, `LicenceReader.scala`; plugin-host `PluginMedia.scala`, `HostLicences.scala`, `MediaSettings.scala`, `FirstPartySettings.scala`; `modules/plugins/media/src/main/` (all ten plugins, collections, settings, parsers and resources); upstreams `com/histmersion/upstreams/media/MediaText.scala` |
| S7 | `C/domain/media/imports/{LicencePolicy,MediaMatch,MediaRecord}.scala`; `D/domain/media/imports/{ImportRepo,Target,PlaceFacts}.scala`; `S/domain/media/imports/{ImportService,ImportsControllers,BuiltinMedia,MediaImporter,MediaImporters,CollectionImport,OwnImport,PluginCollection,SearchedCollection,MediaStore,MediaStep,HeldCheck}.scala`; `S/domain/media/MediaJobs.scala` |
| S8 | `C/domain/media/figures/{Figures,FigurePick}.scala`; `F/domain/media/covers/{CoverChoice,OpenLibrary}.scala`; `D/domain/media/covers/{CoverKeys,CoverRepo}.scala`, `figures/FigureRepo.scala`; `S/domain/media/covers/{CoverService,CoversControllers,SourcePictures}.scala`, `figures/{FigureService,FiguresControllers}.scala`; CLI `MediaCovers.scala`; config `Media{Config,CoversConfig,IllustrationsConfig}.scala`, `reference.conf` |
| S9 | `S/domain/media/assets/MediaMapLayer.scala`; `D/domain/media/assets/MediaRepo.scala` card and tile queries; server `MediaWiring.scala`, source/page and catalogue view composition; `MediaMapLayerSuite`, `SourcePicturesSuite` |
| S10 | `S/domain/media/{MediaData,assets/AssetsData}.scala`; `D/domain/media/MediaExchange.scala`, `assets/{AssetBundleRepo,AssetBundleRow,AssetsCarried,AssetMergeRules}.scala`, `links/{AssetLinkBundleRepo,AssetLinksCarried,AssetLinkMergeRules}.scala`; `C/domain/media/assets/AssetPlan.scala` |

## 3. First-party collections and their grants

Master has plugin defaults, but not next's attenuated manifests. Each row becomes
`META-INF/histmersion/grants/media-<id>.conf`, with registry `media-collections`, no local roots or tools.
Grant only actual API/rendition hosts used by the ported flow, including redirects; source-page/licence/gazetteer
URLs that are only stored are not permission to fetch them. Host downloads must retain the originating plugin's
grants. The host examples below come from master's defaults and fixture responses, not a fresh provider survey.
Fixture-only hosts such as `upload.example` belong to test-plugin manifests, never production wildcard grants.

| id / collection | behavior and policy from master | initial HTTP host scope for manifests |
|---|---|---|
| `wikidata` | places/events' ranked P18/image, P242/locator-map, P3311/plan, P8592/aerial-view, P15/route-map; Commons rights, batches/categories; default common four families | `www.wikidata.org`, `commons.wikimedia.org`, `upload.wikimedia.org` |
| `depicts` | events' P1299 works first, then Commons P180 search; per-event cap; own depicts allowlist, common four defaults | same Wikidata/Commons hosts |
| `met` | most-specific unambiguous place name and overlapping dates; object must state `isPublicDomain`; public domain/CC0 defaults | `collectionapi.metmuseum.org`, `images.metmuseum.org` |
| `cleveland` | own CC0/share status, specific place and dates, museum relevance order | `openaccess-api.clevelandart.org`, `openaccess-cdn.clevelandart.org` |
| `aic` | `is_public_domain`, place/date match, IIIF rendition and thumbnail | `api.artic.edu`, `www.artic.edu` |
| `loc` | maps, location match, No known restrictions advisory and max-year 1928; public-domain only; final bot refusal ends batch | `www.loc.gov`, `tile.loc.gov` |
| `pleiades` | places carrying exact Pleiades ids; linked Commons files in record order, rights checked on Commons; count but skip Flickr/categories/other sites | `pleiades.stoa.org`, `commons.wikimedia.org`, `upload.wikimedia.org` |
| `opencontext` | shared gazetteer id or unambiguous site context plus dates; record and completed media rights; withhold human-remains records; common four defaults | `opencontext.org`, `archive.org`, `iiif.archive.org`, `storage.googleapis.com` for the stored renditions master selects |
| `smithsonian` | image media item's own CC0, name/date match, max-year 1500 and natural-history unit exclusions; optional free api.data.gov key | `api.si.edu`, `ids.si.edu`; hidden key only to the API host |
| `europeana` | reusability=open search, spatial name/id and dates, max-year 1500, provider/data-provider/type exclusions; full record's rights rechecked; optional free personal key | `api.europeana.eu` for Search, Record and cached Thumbnail APIs; hidden key only to that host |

These scopes must pass recorded request/redirect tests before the manifests land; an arbitrary upstream image
URL does not expand them. Preserve canonical names, provider/check-name mappings and aliases from `BuiltinMedia`
(notably wikidata/depicts/pleiades store Commons pictures). Keyless defaults register eight collections; default
plugin status lists the two disabled keyed plugins without a contribution. Explicitly enabling one without a key
must explain that it cannot import and send nothing; failed secret resolution withdraws staged contributions.
Per-plugin own switches still apply. FirstPartySettings initially lends master's `histmersion.media` group and
reloads the affected media plugins, with tests for their retained credentials and generations.

S5/S6 compile plugin and used upstream main sources with safe mode, separation checking and explicit nulls;
test sources retain the existing test policy. No plugin retains host state outside its generation. Free-text
dates use `kindlings-parser` with master's `FreeTextDates`/parser fixtures as the oracle. Add no provider beyond
these ten in M7; the planned Rijksmuseum collection is outside this milestone's parity scope.

S8 also preserves figure discovery from the converter's `md_path`, image MIME/size filtering, safe asset names
and deterministic file order. Conversion replacement reconciles hashes so a renamed figure retains its uid,
metadata and semantic links; missing figures remove their links. Illustration choice rejects strips, small or
over-repeated figures and repeated page-scan sizes, then ranks area/early position with deterministic ties.
Thumbnail failure retains master's figure/cover fallback behavior. Calibre cover selection precedes Open Library
ISBN/OCLC fallback; read it through the collection provider, with no second Calibre parser or host-path leakage.
Figure licence filling copies only a nonblank source licence into a source figure's blank licence, leaving
explicit figure rights and provider pictures untouched; dry run reports candidates without writes.

## 4. Oracle capture and replay

The five answer files exist on master only: `pictures.txt` (2,367 lines), `imports.txt` (2,356), `covers.txt`
(197), `licences.txt` (110), `exchange.txt` (850). Acceptance records their hashes. No request/checkpoint capture
tool dedicated to media exists on next. S0 extends the existing library/catalogue fixture approach and research's
capture/finalizer pattern with a committed media capture tool and instrumentation patch. It executes pinned
master's suite on isolated port-55473 `*_test` databases with all original comparisons enabled, never setting
`HISTMERSION_UPDATE_ORACLE`. It produces new supporting artifacts, never replacement oracle answers:

1. Copy the original five answers unchanged and pin their hashes. Capture every request, method, query/body,
   relevant response headers, binary body/hash, UID identity map and pre-request generated SQL checkpoint. Dump
   the four media tables and required source/finding/catalogue/personal/identity state, including chunks and
   trigger effects. Use generated `pg_dump` fixtures, not hand-written final states. Preserve bytea, ids and times.
2. Record `MediaWire`'s fixed fake-HTTP responses, generated image inputs, converter thumbnail answers, Calibre
   fixture inputs and request trace. The imports scenario calls controllers directly: capture those inputs/results
   too, then exercise the same operations through next's HTTP composition. Use fixture credentials only; never
   capture real hidden headers. Fixture URLs may be replayed by a granted test transport without changing answers.
3. Generate an executable ledger for every step and outer/table/bundle section, with owner slice/dependency and
   `same`/`notYet`/`intended`. `intended` requires an owner-accepted migration §6 line and a precise assertion.
   Validate completeness, all artifact digests, pinned master revision and green JUnit reports; missing DB setup
   fails rather than skips. Reuse fixed clocks and port 0 servers; no sleeping tests.
4. Replay full sequences as writers arrive. Checkpoint-restored reads cannot establish writes; compare actual
   mutations, unchanged state on refusal and final rows too. Preserve master's normalizations for generated
   identity/time/merge hashes only, including its specific hash-ordered merge arrays. Never erase licence,
   rank, matching basis, thumbnail or arbitrary ordering differences.

There are two important gaps in the saved pictures scenario. Its binary requests for `/api/media/{uid}/thumb`
and `/file` record **404**, because the actual routes are `/media/{uid}/…`. Keep those old 404s; add supplementary
tests/captures of the correct URLs and thumbnail fallback, MIME and cache headers. Several IIIF requests use
`full` as a size and record **400**; valid `max`/scaling coverage must be added alongside those answers. Neither
gap permits changing the old file. Tile hashing replaces UUID text with record names before hashing while retaining
the original length and etag; reproduce that precise projection, then compare raw bytes on restored copies with
shared identities. Do not blanket-normalize vector tile content.

S6/S7 replay all eleven built-in import cases (Wikidata place and event, plus nine other provider cases), all
dry runs and the Own/searched fixture plugins; check report, trace, stored bytes/rights, links and checks.
`covers.txt` preserves the old CLI-host Calibre scenario as evidence; S8 must also prove the equivalent flow through
the selected collection provider. M8 sections of `exchange.txt` remain visible (§6), never counted as completed
because a fixture restored their final state. Supplementary captures are labeled with provenance and purpose;
existing oracle files are never re-recorded to make a port pass.

## 5. Order, equivalence and live-density budgets

```text
S0 ─► S1 ─► S2 ─► S3 ─► S4
       │     │      │
       └─► S5 ─► S6 ─► S7
             S2 + M4 collection/converter ports ─► S8
             S2/S3/S7/S8 + M6 S11 ─► S9 ─► S10
```

S1 pure work and S5 SPI work can start while dependency ports are being completed. S4's raster boundary and
native support must land before its image endpoints: existing PNG/WebP work does not prove JPEG decoding or
master-equivalent JPEG/PNG encoding, and media is not currently a raster-writer edge. Resolve that boundary in
an enforcement-only prerequisite, retaining all rules; follow it with codec/infra implementation and byte tests.
S7 needs S5/S6 and M6's actual place/event services. S8 needs M4's actual Calibre collection, converter and
source-write hooks. S9 needs the real tile service, not an empty MapLayer stub. S10 can build pure merge rules
earlier, but its final contribution proof needs all of M7. A prerequisite delay does not narrow the milestone.

For each slice's read/write evidence, following migration §§4.4–4.7:

1. Restore one identified newest backup twice on the test cluster, only loopback port **55473**, names such as
   `histmersion_m7_master_test` and `histmersion_m7_next_test`. Restore the complete relevant state, including all
   assets/bytea and catalogue density, media links/checks, source identities/aliases and referrers. Record backup
   hash, revisions, schema, table/byte counts and machine/runtime; inventory's 25.7k assets/6.1 GB are a baseline,
   not a measurement. Isolate settings, homes, directories, init and automation; servers use separate free ports.
2. Run every media read with data-derived source/asset/provider/target ids and each filter, empty/missing and tied
   pages, source/place/event cards, IIIF crops/sizes, thumb/file bytes and media tiles. Include case/accent/Unicode
   ties and extreme valid dates/boxes. Compare status, body, MIME/cache behavior and original/thumbnail hashes;
   supplement the fixed oracle, do not replace it. No provider traffic leaves the replay transport.
3. Execute every write against both copies: upload/dedupe/replace/rename/remove figure; every patch field and
   refused bound; all link targets/referrers; every provider import, refresh/revoked/failed/unanswered case;
   cover upload/Open Library/Calibre/illustration, licence fill and ingest/re-OCR hooks. Stop and restart batched
   jobs, verify checks prevent duplicate work, and test competing writes, maintenance refusal and cancellation.
4. Compare all four media tables by primary key, bytes and thumbnails by length/hash, plus affected source,
   identity, bookmark/note, jobs and `map_changes` effects through their owners. Map generated identities by record
   and exclude only listed volatile fields. Preserve preexisting identity/provenance; test it separately from
   cross-run normalization. Compare any written spool/cache trees file by file. Refusals leave state unchanged.
5. On the same restored machine measure cold and warm p50/p95/max, query counts, response sizes and sample counts
   for media list/filter/facets/show/detail/geo, source/place/event hover pictures, thumbnail and IIIF interactive
   sizes, media tile boxes/zooms at the densest regions, job admission/progress. Include concurrent map/hover
   reads during import and licence/thumbnail updates. Interactive endpoints must stay **≤100 ms**; record misses
   and fix them before acceptance. Imports/download completion is background work, not a latency exemption for
   the UI. Do not present a tiny corpus or warmed cache alone as live-density evidence.
6. Compare media tile status, raw bytes, etags and conditional requests across zooms/filters on the shared restored
   identities. Verify mutation invalidation for location, period, rights, link/thumbnail changes and deletes.
   Master's data check and read suite then cross-read next's written copy, including figures and old URLs.
   S10/M8 later cross-read bundles/backups in both directions. Drop only the scratch resources this run created;
   record exact commands/results and remaining differences in acceptance.

## 6. What M8 needs from M7

S10 ports `MediaData`: ownership of four tables; `thumbnails` cache labeled `picture thumbnails`, held in `assets`;
the `media-licence` report; no separate media disk store and master's empty media-specific figures contribution.
The check reports blank licences except Calibre/Open Library covers, and missing credit on provider pictures,
with master's ordering and wording. Run it through a test-side runner until M8 supplies the global runner.

Supply `Asset` and `AssetLink` carried records, metadata read/write and blob streaming, scope/since selection,
referable identity mapping, deletion/tombstones and pure `AssetPlan`/asset-link merge decisions. Master exports
source-linked figures through `AssetBundleRepo`'s join to sources: provider pictures (including covers), derived
thumbnails, `media_links` and `media_checks` are not new carried kinds. Preserve that boundary, existing bytea
hashes, metadata-only updates and deduplicated blobs; do not export covers just because their bytes are present.

M7 proves its contribution projections and conflicting caption/name/hash/link decisions with generated checkpoints
and both twins. **M8 owns the full `exchange.txt` execution:** shared bundle entries, import into an empty
collection, both sides' changes, whole/incremental exports, both plan rounds, apply, ledger, home's final rows and
the increment imported into a copy. Keep each section `notYet` for M8 until those real operations execute. M8 also
owns backup/restore quiescing, thumbnail cache maintenance/storage figures and the complete mirror tree; M7 gives
the mirror byte access and safe figure names, and verifies M4's note assets/normalized URLs. Registry, data-tree,
job-kind and acquisition licence lines involving media are part of the handoff, not omitted evidence.

## 7. Risks and owner decisions

- **Incomplete twins conceal behavior.** Master's `placeThumbs` returns empty in memory, and its cover/figure
  contracts cover empty states only. S8/S9 add populated source/catalogue port fixtures and same-state contracts,
  including alias/QID/nearby same-name point equivalence, own-first ranking, geometry and open periods.
- **Image bytes and native runtime.** JPEG/PNG encoding differences are observable, including IIIF digests.
  The raster prerequisite must preserve these answers and support native builds; no AWT import in safe model
  code, digest waiver or answer re-record. If the required boundary cannot retain the rules, stop for the owner.
- **Grant completeness.** Upstream image hosts/redirects and optional-key headers need recorded proofs. Refuse
  ungranted destinations; a fixture host is no reason to grant arbitrary production HTTP. Retry-After/maxlag,
  Met refusal backoff and LoC bot refusal keep master's behavior without live upstream dependence in CI.
- **Surface differences.** Generated CLI projections, combined MCP search/create, creator/permission handling
  and any newly bounded image refusal require explicit §6 proposals where they differ. Existing accepted error
  and total-order policies apply; this planning change accepts no additional difference. Raise concrete conflicts
  with evidence in the milestone issue while independent slices continue.
- **Restored data and density.** Access to a restorable backup is required for §5, not for writing the plan or
  starting pure slices. Record an unavailable backup or port as a blocker, never as passed equivalence. The
  ≤100 ms gate and cross-reading cannot be deferred to M10 or replaced by service unit tests.
