# M12 S5 — retiring the master replays (running record)

Issue #626: the master oracle replays are scaffolding. Each one is retired once named law, property or contract tests
catch what it caught; the evidence is a mutation of the code it guarded that a new test fails on. This file is the
lane's record: the ranking, each component's replacement and mutations, and the time saved.

## 1. Ranking

Mean and worst wall time per suite over the last 150 pre-push logs (`.claude/notes/prepush/logs/*.log`, lines
`Test run <suite> finished: … <s>`, 2026-12-17 … 2026-12-22). Cases is the suite's test count.

| suite | mean s | worst s | cases | state |
|---|---:|---:|---:|---|
| MediaOracleReadSuite | 171.3 | 456.9 | 97 | **retired** (§2.1) |
| DataMergePlanReplaySuite | 45.8 | 147.2 | 3 | **retired** (§2.5) |
| ResearchOracleReplaySuite | 42.2 | 171.9 | 454 | **retired** (§2.6) |
| CatalogueReplaySuite | 40.5 | 112.6 | 3 | **retired** (§2.7) |
| BundleImportReplaySuite | 18.5 | 112.3 | 2 | **reduced** to `MasterArchiveImportSuite` (§2.9) |
| CatalogueBundleReplaySuite | 18.5 | 32.1 | 3 | |
| MediaLinkOracleSuite | 16.8 | 80.9 | 3 | **retired** (§2.2) |
| CatalogueOracleSuite | 14.7 | 82.9 | 5 | **retired** (§2.11) |
| MediaCardReplaySuite | 11.9 | 56.4 | 6 | **retired** (§2.3) |
| LibraryOracleSuite | 10.0 | 43.0 | 7 | **reduced** to `MasterLibraryLoadSuite` (§2.12) |
| MediaCoverReplaySuite | 9.7 | 48.4 | 2 | **retired** (§2.4) |
| ResearchBundleReplaySuite | 9.7 | 16.7 | 1 | gone from `next` (§2.15) |
| MediaContributionSuite | 9.7 | 617.2 | 4 | **retired** (§2.8) |
| AcquireWorkflowReplaySuite | 9.3 | 36.2 | 1 | **converted** to `AcquireWorkflowSuite` (§2.13) |
| MediaOracleWriteSuite | 7.4 | 47.2 | 1 | **retired** (§2.4) |
| DataReplaySuite | 7.4 | 32.0 | 4 | **retired** (§2.15) |
| ResearchApplyReplaySuite | 7.3 | 49.8 | 1 | **retired** (§2.16) |
| AiTrafficSuite | 6.6 | 23.6 | 4 | **converted** (§2.14) |
| RestoreReplaySuite | 6.4 | 45.1 | 1 | **converted** to `RestoreRoundTripSuite` (§2.17) |
| every other replay (38 suites) | < 6.2 each, 62.4 together | | | MediaLicenceReplaySuite (4.2 s) **retired** (§2.4); LibraryOracleReplaySuite, LibraryWrittenReplaySuite **retired** (§2.19, §2.20); LibraryFormatReplaySuite **converted** (§2.21); LibraryReferrersReplaySuite, LibraryLintReplaySuite **retired** (§2.22, §2.23); OcrReplaySuite **converted** (§2.24); IngestReplaySuite, IdentifierIngestReplaySuite **converted** (§2.25); AcquireOracleReplaySuite **retired** (§2.26); MediaApplyReplaySuite **converted** (§2.27); LibraryApplyReplaySuite, LibraryDomainPlanSuite **converted** (§2.29, §2.30); MergeResolutionReplaySuite **retired** (§2.31); AutomationOperationsReplaySuite, CollectionsReplaySuite, LibraryImportReplaySuite, DataTreeReplaySuite **converted** (§2.32–§2.35); BackupOracleSuite, PeriodsOracleSuite, MediaLicencesOracleSuite, BasemapCreditsOracleSuite **converted**, BasemapMasterRoutesSuite **retired** (§2.36–§2.39); BasemapOracleSuite, BasemapStorageOracleSuite, BasemapJobKindsOracleSuite **converted** (§2.40); DiscoveryReplaySuite **converted** (§2.41); RecordedRequestsSuite **converted** (§2.42); the four util-basemap byte-parity oracles **converted** (§2.43); the media import contracts, MergePlanOracleSuite, PagesOracleSuite **converted**, FindingOracleSuite **retired** (§2.45–§2.48) |

All replays together: about 562 s of mean suite time per full run. Not replays, but as heavy: the Postgres contract
suites `PostgresAssetServiceSuite` and `PostgresAsciiAssetServiceSuite` (about 125 s each, 89 cases, one scratch
database per case). They are the lasting two-twin proof and stay; their cost is a candidate for a later look at the
per-case database.

## 2. Components

### 2.1 Media HTTP reads — `MediaOracleReadSuite` (retired)

What it did: for each of 97 recorded master GETs (`oracle/media/http/captures.jsonl`) it created a scratch database,
migrated it, restored the master checkpoint before the request, served the Postgres composition and compared status,
`Content-Type`/`Cache-Control` (and `ETag` on tiles) headers, the sorted JSON body without revisions, problem texts on
refusals, raw bytes of binaries, and the feature order of tiles. Reads covered: `/api/media` (+ provider, licence,
place, text, paging), `/api/media/facets`, `/api/media/{uid}` (+ unknown and malformed), `/api/media-geo` (+ kind,
provider, licence, window), `/api/tiles/media/{z}/{x}/{y}` (+ the same filters, zoom 12 refused),
`/api/sources/{c}/assets` (+ detail, unknown figure, source without figures), `/api/asset-links` queries,
`/api/bookmarks`, `/iiif/…` (info, sizes, refusals), `/source/{c}/assets/{name}`, and the `/api/media/{uid}/file|thumb`
paths that have no route.

Replacement: `MediaReadRoutesSuite` (server, 11 cases, in-memory composition seeded over HTTP, no database), with
`AssetServiceContract` (both twins) holding the Postgres reads to the in-memory ones, and `AssetLinkRoutesSuite`,
`IiifHttpSuite` and `CapturedTileOrderSuite` already in place. Laws:

| law | case |
|---|---|
| listing order: retrieved pictures first, then a source's figures by name; duplicates by hash stored once | the listing holds every distinct figure … |
| a page is the listing's slice, total kept, an empty page reports none, `next` iff more | a page is the full listing's slice … |
| provider and licence filters are exact selections of the listing, in its order; text and place filters | provider and licence filters … |
| facets are the listing's counts, count descending then code-point key | facets count every listed picture … |
| one picture reads as its listing entry; unknown and malformed uids are 404 with their text | one picture reads as its listing entry … |
| `/media/{uid}/file` and `/thumb` serve the stored bytes, type and cache header; `/api/media/{uid}/file` has no route | picture files serve the stored bytes … |
| located pictures are the listed ones with a point, ordered by period start; each filter and window selects exactly | located pictures are the listed ones … |
| tiles hold exactly the pictures the same filter locates; empty world tile iff none; type, `no-cache`, stable `ETag`; zoom 12 refused with `ZoomWithin` | media tiles hold exactly … |
| a source's figures list by name with size and digest, read back as details and as original bytes; refusals | a source's figures list by name … |
| IIIF info is the stored size; unknown figure 404; size/format/region refusals; a width-scaled JPEG | IIIF info describes the stored size … |
| a picture bookmark reads back titled by the caption | a picture bookmark reads back … |

Not carried over, on purpose: byte-for-byte equality with master's JSON (field values such as identities and
timestamps; the wire shape is the derived codec, decoded here into the wire records) and master's exact tile byte
order (`CapturedTileOrderSuite` keeps the order proof against the in-memory twin). Recorded quirk kept as a law: an
empty page answers `total: 0` (`PictureControllers.list`).

Mutations (each applied alone, then reverted):

| # | mutation | caught by |
|---|---|---|
| 1 | `ReadService.InMemory.list` sorts in reverse `MediaItem.precedes` | MediaReadRoutesSuite: listing order |
| 2 | `MediaItem.Facet.counted` breaks count ties in reverse key order | MediaReadRoutesSuite: facets |
| 3 | `PictureControllers.list` reports the total on an empty page | MediaReadRoutesSuite: paging |
| 4 | `MediaItem.Facet.Key.includes` no longer matches `none` to an unlicensed picture | MediaReadRoutesSuite: filters, located pictures |
| 5 | picture file `Cache-Control` becomes `max-age=3600` | MediaReadRoutesSuite: files |
| 6 | `MediaMapLayer.Kind.matches` inverts the kind filter of tiles | MediaReadRoutesSuite: tiles |
| 7 | Postgres `MediaRepo.list` orders names descending | PostgresAssetServiceSuite: read pages and facet ties use code-point order |

Time: replay mean 171.3 s (worst 456.9 s) → `MediaReadRoutesSuite` 12.6 s, no database.

Oracle files: `oracle/media/http/` stays while other suites read it (§4). The helpers this suite first borrowed from
replay support now live in lasting ones (§2.4, *Lasting helpers*).

### 2.2 Media link writes — `MediaLinkOracleSuite` (retired)

What it did: on Postgres, restored the master checkpoint before each of ten recorded `/api/asset-links` writes and
five MCP link tool calls, compared answers (sorted JSON, problem texts, tool Markdown) and the whole stored state after
each write with master's next checkpoint, required the owners it must not touch (`assets`, `media_links`,
`media_checks`, `sources`, `map_changes`) to stay as they were, kept every earlier tombstone and expected the deleted
link's tombstone; and replayed the picture bookmark POST (rows, title, target identity).

Replacement, beside the existing `AssetLinkServiceContract` (both twins: figure required, five target kinds, numeric
order, idempotent create with provenance, delete once with a tombstone and no reused number, aliases, referrers,
races, picture bookmarks) and `AssetLinkRoutesSuite` (HTTP CRUD, refusals, MCP wording and attribution, permissions,
bookmark across source deletion):

| law | case |
|---|---|
| frame: a create changes only `asset_links`, its sequence and the write log; a repeated create, a refused create and a repeated delete change nothing; a delete changes only `asset_links`, `tombstones` and the write log | PostgresAssetLinkServiceSuite: link writes change only the links … |
| the MCP `assets` and `asset_links` tools answer the counts and names REST reads; a missing figure or link is a tool error with its text and changes no link | MediaReadRoutesSuite: MCP media tools read … |

Not carried over: master's exact rows and numbering per checkpoint (identities and timestamps differ by design) and
master's 500 on an unknown relation (next refuses it with 400 before SQL, `AssetLinkRoutesSuite`). Known accepted
difference kept as a law: the `assets` tool lists `0 asset(s)` for an unknown source, as REST answers `[]`.

Mutations:

| # | mutation | caught by |
|---|---|---|
| 8 | `AssetLinkService.create` also touches the source | PostgresAssetLinkServiceSuite: frame law (no other test failed) |
| 9 | the `assets` tool table counts one figure fewer | MediaReadRoutesSuite: MCP media tools |

Time: replay mean 16.8 s (worst 80.9 s) → one Postgres case (about 1 s) and one in-memory case (about 1 s).

### 2.3 Card picture projections — `MediaCardReplaySuite` (retired)

What it did: restored the master checkpoint before five recorded reads (`/api/sources/zqfig2001_tell`,
`/api/sources/zqbook1999_ships`, `/api/places/zq_tell`, `/api/places/zq_cove`, `/api/events/zq_siege`) and compared
the `illustration` (sources) or `media` (places, events) field with master's; and checked the source's `ocrMarkdown`
and that `/source/zqfig2001_tell?full=true` links its figures through their asset routes.

Replacement, beside `CardServiceContract` (both twins: role, own-before-equivalent, rank and UID order, one row per
asset, aliases, event role order, source-card thumbnail fallback, read joins uncommitted writes, tile invalidation):

| law | case |
|---|---|
| a source's uploaded cover is its card illustration: the picture's uid, role `cover`, `/media/{uid}/thumb`, its credit; a source with no display picture has none; the body keeps its Markdown; the full page links each figure's asset route | MediaReadRoutesSuite: a source's cover is its card illustration … |
| place and event cards read only display links (`media_links`, `CardRepo`); a semantic link write touches only `asset_links` | composition of `CardRepo`'s query and the frame law of §2.2 |

The in-memory test composition does not read back places imported over HTTP (the import and the place reads use
different in-memory cells), so the empty place and event cards are not replayed over HTTP; the frame law above is the
proof that semantic links cannot reach them.

Mutation:

| # | mutation | caught by |
|---|---|---|
| 10 | `PictureViews.sources` drops a source's only display picture | MediaReadRoutesSuite: card illustration |

Time: replay mean 11.9 s (worst 56.4 s) → one in-memory case (about 0.5 s).

### 2.4 Media writes — `MediaOracleWriteSuite`, `MediaCoverReplaySuite`, `MediaLicenceReplaySuite` (retired)

What they did, on Postgres with a master checkpoint restored before each request:

- `MediaOracleWriteSuite`: nine figure writes (uploads with a duplicate by hash, a second upload under a stored name,
  unreadable and empty base64, patches incl. one-sided bounds, an inverted period and a missing figure); answers and
  problem texts, the stored rows after each write against master's, refusals leave every table as it was, figure
  identity and bytes never change, the source is touched exactly when master touched it.
- `MediaCoverReplaySuite`: the Calibre cover upload and four refusals (Open Library provider, not an image, unknown
  source, empty), the cover-run preview, a single-source illustration apply and the refused bulk run; rows after each,
  one thumbnail call, 403 for a reader.
- `MediaLicenceReplaySuite`: licence-fill preview and apply answers and rows; `apply=invalid` 400; 403 for a reader.

Replacement: `MediaWriteRoutesSuite` (6 in-memory cases on the seeded scenario) beside `AssetServiceContract` (both
twins: additive figures deduplicate names and hashes, keep existing bytes and touch the source; one-sided patches keep
bounds, reject inversions atomically and stale revisions; patches keep bytes, thumbnails, identity and provenance;
cover uploads keep rights and identity and refuse invalid uploads without a picture or selection; cover runs, previews
and checkpoints; licence fill previews, copies trimmed source rights only to blank figures, applies idempotently,
rolls back, and orders its tallies).

| law | case |
|---|---|
| an upload with unreadable or empty base64 is refused by figure name and stores nothing | an upload refuses unreadable and empty figures … |
| an additive upload under a stored name keeps the stored bytes; repeating it changes nothing | an additive upload under a stored name … |
| a patch keeps uid, name, type, size, digest and period and moves the revision; an inverted period, a stale revision and a missing figure change nothing | a patch keeps a figure's identity and bytes … |
| an uploaded cover is a Calibre picture (`cover-calibre-<key>`, `calibre:book/<key>`, photo, its credit) targeting its source as `cover`; the four refusals name their problem and change nothing | an uploaded cover is a Calibre picture … |
| a cover-run preview writes nothing; a bulk run outside a job is refused; a reader gets 403 on both writes | a cover run previews without writing … |
| a licence-fill preview writes nothing, an unreadable mode is 400, a reader gets 403 | licence fill previews without writing … |

Mutations:

| # | mutation | caught by |
|---|---|---|
| 11 | the inverted-period check removed from `Asset.Period.from` and `AssetService.patched` (either alone is an equivalent mutant: the other still refuses) | MediaWriteRoutesSuite: patch |
| 12 | `CoverService` accepts any provider for an upload | MediaWriteRoutesSuite: uploaded cover |
| 13 | `CoversControllers` admits a bulk run outside a job | MediaWriteRoutesSuite: cover run |
| — | licence fill minting its own write grant instead of the authorizer's | refused at compile time by the build's grant rule; the reader-403 case holds the wiring |

Not carried over: master's stored rows per checkpoint (identities, timestamps) and the exact single thumbnail call;
the contract asserts the stored effects instead.

Time: replay means 7.4 s + 9.7 s + 4.2 s (worst 47.2 s + 48.4 s + 20.6 s) → 6 in-memory cases, about 6 s.

### Lasting helpers

`TestComposition.bundled` now holds the bundled `reference.conf`; `LibraryOracleServer.bundled` delegates to it until
its remaining 66 callers move. `VectorTileFeature` reads tile features and their text properties
(`VectorTileFeatureSuite` holds it to `MvtWriter`). `IiifHttpSuite` seeds the media scenario instead of two recorded
master requests.

### 2.5 Mixed-data merge — `DataMergePlanReplaySuite` (retired)

What it did, on two Postgres worlds (work and home): crafted the same mixed corpus master's capture had (sources with
findings and edges, a rename, articles and their versions, goals, a place, a period, events, figures, an attestation,
queue items), with identities and article-version ids taken from master's bundles; imported work into home, diverged
both, and then

- compared work's source and article notes with master's `data/notes.txt`;
- served work through the production server (bundle export whole and since, lint, note exports, About, three
  backups, the backup list, the bundle reads) and compared each answer, the restored database, an import into a fresh
  copy (answer and every table) and the safe fixes on a copy with master's `data/{bundle,backup,import,lint,storage}`,
  and cross-read master's own bundles into fresh copies;
- planned work's bundle into home, answered every open question, compared the plan with master's `# the plan`, applied
  it through the persistent apply job and compared the result, the history (`# merges`, `# the merge`, `# the ledger`)
  and every home table with master's `data/merge.txt`, plus the schema history, jobs, merges and map changes;
- with an unexpected article edit injected into the rename referrer, expected `ConcurrentSnapshot` and no write, then
  the same apply.

Replacement: `DataMergeLawSuite` keeps the generated two-world fixture (deterministic name-derived identities instead
of master's) and checks laws instead of master's bytes; the per-kind merge rules stay with the planning contracts
(`LibraryPlanningContractSuite`, `CataloguePlanningContractSuite`, `MediaDomainPlanSuite`, …) and
`MergeApplyContractSuite` (apply backs up, commits history, replans to zero; failures leave nothing).

| law | where |
|---|---|
| a rename is followed in exported notes: alpha's relations name `zzbeta2005_hittites`, never the old citekey; every source exports | both cases |
| all 16 production calls answer 200; a backup taken through the server restores into a fresh database with every row of the source database | first case |
| importing the whole bundle into a fresh copy, and that bundle followed by its since-bundle into another, give identical entity tables (only bookkeeping — merges, logs, jobs, schema history, the instance row, the undated-site build — may differ); the safe fixes run on an imported copy | first case |
| planning is pure and deterministic: two plans of the same bundle and resolutions have one hash, neither store changes; resolving every open question resolves exactly those and leaves none undecided; the plan has changes; the controller's hash is the planner's | both cases |
| an unexpected concurrent edit refuses the apply with `ConcurrentSnapshot` and leaves both stores as they were | second case |
| the apply job ends `Done`, its status reads back equal, it applies the planned hash, reports zero replan changes, and source and article kinds change | both cases |
| after the apply, replanning the same bundle has zero changes and the work store is untouched | both cases |
| the history lists both merges; the merge's detail carries the apply's counts and hash; the ledger names the merge | both cases |
| only migration 117 lies above 116; the merges table holds exactly the two bundles; map changes are bumped once per group, for every changed kind's group and no other | both cases |

Mutations:

| # | mutation | caught by |
|---|---|---|
| 16 | `MergeApply` reports the plan's change count as the replan's | both cases (replan law) |
| 17 | `MergeApply` drops the last kind's writer | both cases (replan / counts) |
| 18 | `MergeEncoding.resolution` drops the last answer | both cases (resolved count) |
| — | the concurrent-snapshot guard, through the merge: `MergeApply.unchanged`, `ImportedBundles`' and `ContributedBundles`' snapshot checks and the article exchange's compare-and-set each alone, and all four together, are equivalent mutants there — the other owners' compare-and-set writes still refuse the injected edit. Each guard is therefore pinned at its building block (below) | — |

Each compare-and-set the merge relies on has a direct contract that a write whose snapshot is stale is refused with
`ConcurrentSnapshot` and changes nothing; each was shown by disabling its guard (all reverted):

| guard | contract | caught |
|---|---|---|
| `SourceService` carried source (`Import.Stored`, expected update) | `CarriedSourceContractSuite` (existing) | Database twin |
| `MediaExchange.InMemory.store` / `AssetRepo.carried` (expected revision); carried links and removals (expected update) | `MediaExchangeContractSuite` (new, both twins) | Memory and Postgres twins |
| `ArticleExchange` / `PostgresArticleExchange` store (expected update) | `ResearchContributionSuite`: a carried article whose expected update is stale … (new, both twins) | both twins (and the existing roll-back case on memory) |
| `MergeApply.unchanged` (detached snapshot before commit) | `MergeApplyContractSuite`: ConcurrentBackup / ConcurrentStage (existing) | both twins |
| `ImportedBundles` (snapshot before writer dispatch) | `ImportedBundlesContractSuite`: stale snapshot refuses before writer dispatch (existing) | both twins |
| `ContributedBundles.consistent` (export metadata) | `LibraryContributionSuite`: a stale expected metadata is refused (new assertion; before it, the per-file check made this guard unobservable) | both twins |

Finding: the new media contract showed the Postgres link store inserting a carried link whose snapshot expected it
absent although one existed, failing on the uid constraint as an exception where the in-memory twin refuses it; the
store now refuses it with `ConcurrentSnapshot` (commit "Refuse a carried link whose stale snapshot expects it
absent"). The catalogue's carried writes have no compare-and-set of their own; they rely on `MergeApply.unchanged`.

Ledger: the 214 `data/*` steps only this replay executed (`data/merge.txt` plan, applied, history and tables; all of
`data/notes.txt` and `data/bundle.txt`; the harness's `data/backup.txt`, `data/import.txt` and `data/lint.txt` steps) are
marked `retired` in `oracle/m8/ledger.jsonl` by `tools/refactor/RetireM8Ledger.py` (ids from the credit rule
`DataOracleSuite` used, with and without this replay's terms). `DataOracleSuite` now requires an executed step to be
`same` and accepts `notYet` or `retired` for the rest; it counts 801 `same` and 214 `retired` (1015 before).
`DataOracle.replay` answers a retired step with a refusal, like a `notYet` one.

Time: replay mean 45.8 s (worst 147.2 s) → `DataMergeLawSuite` about 15–19 s.

### 2.6 Research articles — `ResearchOracleReplaySuite` and `ServedToolReplaySuite` (retired)

What they did: `ResearchOracleReplaySuite` restored pinned-master research checkpoints and replayed its own ledger
(`oracle/research/ledger.tsv`, 427 entries): every article read over HTTP and MCP (R0–R2), coverage (R3), puts and
patches (R6, R7), version history (R8), article and source renames and deletes with their rows (R9a–c), the review
(R10b), draft checks (R11), per-article lint and repair (R12), the corpus lint rules (R13), mirror-note export (R14),
note import (R15a), article pages (R16) and the M4 source writes the scenario needs, comparing each answer with
master's (by sentence, or with a recorded `intended` difference). `ServedToolReplaySuite` replayed master's MCP
article and picture tool calls through the production server and credited 31 `research/articles.txt` and
`media/pictures.txt` steps in the M8 ledger.

Under the cut-over bar (functional parity, not identical answers) what they covered is the research capabilities, and
each already has a lasting contract on both twins; one gap (importing a note as a new article) was added:

| capability (replay part) | covered by |
|---|---|
| list articles, slugs, kinds, text and source/goal filters (R0, R1) | `ListingServiceContract`, `ArticleSlugsSuite`, `ArticleServiceContract` (backlinks, cites) |
| read an article in its views, by old slug, with cited records (R2) | `ArticlesControllersSuite`, `ArticleServiceContract` (canonical, load) |
| coverage of a recorded filter (R3) | `CoverageServiceContract`, `CoverageSuite` |
| write an article whole; strict formatting gate; refusals write nothing (R6) | `WritingServiceContract`, `ArticlePutSuite`, `FormattingServiceContract` |
| patch title, summary, body, reasons; ifUpdatedAt; refusals (R7) | `WritingServiceContract`, `ArticlePatchSuite`, `CritiqueServiceContract` |
| version history (R8) | `WritingServiceContract` (versions), `ArticleVersionSuite`, `PostgresVersionTextSuite` |
| rename and delete articles; links, versions, aliases follow; source renames and deletes reach articles (R9a–c) | `RenamingServiceContract`, `ResearchReferrerSuite`, `ArticleRenameSuite` |
| the review state and ledger (R10b) | `ReviewServiceContract`, `ReviewSuite`, `LedgerStoredSuite` |
| check a draft or edits without writing (R11) | `DraftServiceContract`, `DraftSuite` |
| per-article lint and its safe repair (R12); the corpus rules (R13) | `AuditServiceContract`, `AuditSuite`, `FormattingServiceContract` |
| export the mirror note, REST and MCP, by old slug (R14) | `ArticleExportSuite` |
| import a note: stale skipped, forced, strict, old slug, no frontmatter, a new article (R15a) | `ArticleExportSuite` (the new-article case added here) |
| article pages, fragments, index, permissions (R16) | `ArticlePagesSuite` |
| MCP article and picture tools through the production server (`ServedToolReplaySuite`) | the tools are the same operations as REST (`ArticleExportSuite` MCP export; `MediaReadRoutesSuite` MCP tools); production serving: `DataMergeLawSuite`'s production calls |

Ledgers: the 251 research-ledger entries the replay executed (every non-M8 entry `same` or `intended`) are marked
`retired` by `tools/refactor/RetireResearchLedger.py`; `ResearchHandoffSuite` now counts 32 `same` (M8's, credited by
M8's own replays), 251 `retired` and 144 `notYet`, and reads the M4 writes and branch markers as retired. The 31 M8
ledger steps `ServedToolReplaySuite` credited are marked `retired` with `RetireM8Ledger.py`; `DataOracleSuite` counts
770 `same` and 245 `retired`.

Mutations:

| # | mutation | caught by |
|---|---|---|
| 19 | `Listing` orders kind tallies by ascending count | `InMemoryListingServiceSuite` |
| 20 | `ImportControllers` skips a fresh note instead of a stale one | `ArticleExportSuite` |

Time: replay means 42.2 s + 4.4 s (worst 171.9 s + 20.1 s) → no added suite time beyond one case in
`ArticleExportSuite`; the contracts already ran.

### 2.7 Catalogue exchange — `CatalogueReplaySuite` (retired)

What it did: drove master's recorded catalogue mutations (`DataReplay` requests of `CatalogueOracleSuite`: place
imports, periods, events, attestations, site types) into fresh worlds with master's identities, exported native
bundles and compared them with master's archives, reproduced master's three plan rounds (`# the plan, round 1–3`) on
both twins, and on Postgres applied the plan through a real import and the persistent job and compared home's rows
with master's. (`CatalogueBundleReplaySuite`, in the ranking from older logs, no longer exists on `next`.)

Under the cut-over bar the capability is: catalogue records travel in bundles, plan against home with their questions,
and apply without loss. Covered by:

| capability | covered by |
|---|---|
| places, periods, events, attestations and site types survive owner writes and travel in (since-)bundles with their evidence and decided candidates; removal deletes an event and detaches its children idempotently | `CatalogueContributionSuite` (both twins) |
| catalogue planning: parent folds before dependent events, place and period choices, event collisions with validated names, detached optional targets, staged owner writes and ambient rollback | `CataloguePlanningContractSuite` (both twins) |
| a mixed bundle with a place, a period, events (one deleted), an attestation plans, applies through the job, replans to zero, bumps the map-change groups of the changed kinds | `DataMergeLawSuite` (now also requires the event kind to change, the deleted event to be gone at home and the kept one present) |
| the merge refuses a concurrent change (the catalogue relies on `MergeApply.unchanged`) | `MergeApplyContractSuite` |

Ledger: the 24 `catalogue/exchange.txt` steps it executed (21 S9 apply/table steps and the 3 S6 plan rounds) are
marked `retired` (`RetireM8Ledger.py`, ids in `.claude/notes/oracle-retire-catalogue-ids.txt`); `DataOracleSuite` no
longer credits catalogue S9 or S6 steps and counts 746 `same` and 269 `retired`.

Mutation:

| # | mutation | caught by |
|---|---|---|
| 21 | `PostgresEventExchange.removed` deletes nothing | `CatalogueContributionSuite` (removal case); `DataMergeLawSuite` both cases, after adding the law that an event deleted at work is gone at home after the merge (before it, the merge's replan-to-zero did not notice) |

Time: replay mean 40.5 s (worst 112.6 s) → no new suite.

### 2.8 Media bundle contribution and the media HTTP oracle — `MediaContributionSuite` (retired), `oracle/media/http/` (deleted)

What it did: for master's two recorded media archives (`DataReplay` requests 34 and 45 of `MediaOracleSuite`) it
rebuilt master's sources, figures and links through the services on both twins, paged the carried media kinds and
compared each line with master's archive byte for byte (less `updatedAt`/`rev`), streamed every blob, checked
since-scopes, the equal-hash fold of a paired source, the provider pictures kept out of the bundle, and the
media-licence check (with master's recorded `/api/lint` answer as a projection, read from `oracle/media/http/`).

Next writes its own bundle formats and imports master's once (owner, 2026-12-22), so line-for-line equality with
master's archives is no longer required; the import of master's archives stays covered by `BundleImportReplaySuite`
until its own retirement. Every other behaviour now has a generated-fixture contract on both twins:

| capability | covered by |
|---|---|
| carried figures and links page in code-point cursor order; a broken cursor is refused | `MediaCarriedContractSuite` |
| a carried figure names its blob; the blob streams in chunks of at most the bundle chunk and rebuilds the stored bytes; a blob whose size changed is refused as stale; an unknown blob is absent | `MediaCarriedContractSuite`; `MediaExchangeContractSuite` (one-byte chunks straight on `MediaExchange.bytes`) |
| a since-scope after the latest change is empty; editing a figure's caption returns only that figure and keeps its blob | `MediaCarriedContractSuite` |
| a paired source's equal-hash figure folds onto the local figure, keeps the local metadata, a name collision is renamed with its body reference, and the duplicate link folds | `MediaCarriedContractSuite`; `AssetPlanSuite`; `AssetLinkPlanSuite` |
| provider pictures (Calibre, Open Library, Wikidata) are not carried | `MediaCarriedContractSuite` |
| the media-licence check: unlicensed source figures by code point, providers' missing credit lines, book covers exempt from a licence | `MediaExchangeContractSuite`; `MediaCarriedContractSuite` |

The other readers of `oracle/media/http/` went with it:

- `AssetServiceContract`'s "original Calibre sequence" case (`CalibreOracle`) replayed master's four recorded Calibre
  cover batches. The Calibre cover laws were already contract cases (local acquisition, previews, fallbacks, skips,
  refusals, stale-link refusal, uploads); the one thing only a replay pinned was the batch's walk order, now the case
  "a Calibre-only cover batch walks its candidate sources in code-point order".
- `CheckpointRestoreLockSuite` restored one of master's recorded checkpoints beside the tile reads. It now restores a
  generated checkpoint of the four tile tables through the same `TestDatabase.emptying`; the law stays while
  `ResearchOracle` restores checkpoints that way.
- `MediaOracle` (the capture reader) is deleted. `MediaOracleServer` stays: it reads no oracle files and
  `RealConverterDbSuite` uses it as a plain Postgres server.

No ledger step credits these suites (`DataOracleSuite` unchanged).

Mutations:

| # | mutation | caught by |
|---|---|---|
| 22 | `PostgresMediaExchange.bytes` never refuses a changed size | `MediaExchangeContractSuite` (Postgres) |
| 23 | `PostgresMediaExchange.bytes` reads one byte more than the chunk | `MediaExchangeContractSuite` (Postgres) |
| 24 | `PostgresLicenceCheck` drops the item from its order | `MediaExchangeContractSuite` (Postgres) |
| 25 | `LicenceCheck.InMemory` counts any non-empty statement as no licence | `MediaExchangeContractSuite` (memory) |
| 26 | `MediaPlan.first` never folds an equal-hash figure | `MediaCarriedContractSuite` (both twins); `DataMergeLawSuite` does not catch it (its worlds share identities, so nothing folds) |
| 27 | `CoverRun.run` walks its candidates in reverse | the new code-point case (both twins); before it only the Open Library replay caught it |
| 28 | `CoverRun.acquire` reports a missing local cover as `Missing` instead of `NoKey` | "disabling Open Library retains Calibre candidates…" (memory) |
| 29 | the checkpoint restore takes an access-exclusive lock per table before emptying it | `CheckpointRestoreLockSuite` (deadlock detected) |

Time: `MediaContributionSuite` mean 9.7 s (worst 617.2 s) → `MediaCarriedContractSuite` about 3 s. The Calibre
replay case ran inside the asset contract suites; 15 MB of recorded requests and checkpoints are gone.

### 2.9 Master archive import — `BundleImportReplaySuite` (reduced, now `MasterArchiveImportSuite`)

Importing master's existing bundles once is the one compatibility requirement left (owner, 2026-12-22), so this
suite stays as that law and loses its comparisons with master's answers. Its first case compared the import's
answer and every table's rows with the frozen `data/import.txt` sections (`BundleImportRows.check`); it now states:
master's frozen mixed archive imports through the production owner dispatch; a dry run leaves every table unchanged;
every carried line of the archive lands in its owner's table (a row per line, each line with a uid found by uid, its
identifying text fields — citekey, slug, id, name, label, title, text, kind — equal to the archive's); the 12 carried
tables hold exactly the archive's line counts (sources 4, findings 5, articles 2, article versions 4, assets 2,
asset links 0, attestations 1, events 1, places 1, periods 1, goals 1, queue items 4), the 7 blobs are stored; and a
repeat import changes nothing. Its other two cases (event candidates naming an event the receiver holds; database
apply backs up the preimage, commits every owner and replays without another backup, refused for a reader) already
stated behaviour over the archive and stay unchanged.

Ledger: the 36 `data/import.txt` table sections it credited are marked `retired`; `DataOracleSuite` no longer credits
`data/import.txt` and counts 710 `same` and 305 `retired`. `BundleImportRows.check`, `section` and `tables` are
deleted (no other reader).

Mutation:

| # | mutation | caught by |
|---|---|---|
| 30 | the period import stores the period's id as its label | `MasterArchiveImportSuite` (identifying field `label` of `periods`) |

Time: unchanged (about 20 s, three cases over Postgres); the saving is the removed golden bookkeeping, not wall time.

### 2.10 PR #682 (M8 S8 import proofs) folded in

PR #682 proved the S8 imports by replaying master's captured archives through the production server
(`FrozenImportReplay`, `CatalogueBundleReplaySuite` and additions to the library, research and media bundle replays)
and crediting 103 S8 ledger sections `same` by exact equality with master's recorded rows (plus one `accepted`
status for the mixed import's envelope, and 20 research-ledger rows). Under the functional bar the requirement is
that master's archives import without loss, so the fold keeps its fixes and capabilities and drops the
exact-equality credits:

| from #682 | here |
|---|---|
| 154521ff72 carried state preserved across whole and since imports (`SourceService`, `MediaImports`, `ResearchImports`, with `CarriedSourceContractSuite` and `ImportCompositionSuite`) | taken whole (a405f32eb7) |
| 79785b23e8 rejected catalogue aliases remember their removal clock (`CatalogueImports`, `CatalogueRelations`, `CataloguePlan`, `ImportWiring`, `PlanMerge` with `PlanMergeSuite`'s composition laws) | taken without its replay and ledger parts (df620b71a0) |
| the catalogue (requests 448; 535 and 573), library (6, 21, 7, 22), research (9, 21, 10, 22) and media (36, 53) import replays | `MasterArchiveImportSuite`, one case per owner: each archive imports through the production owner dispatch, every carried line with a uid lands in its owner's table unless the same archive buries it, identifying fields match on a first import, and a repeated import leaves every entity table unchanged |
| ledger credits (`same` for S8 sections, `accepted`, the M5 research rows) and `s8-import-proofs.md` | not taken: the S8 sections stay `notYet`, no step gains exact-equality credit, `DataOracleSuite` keeps 710 `same` and 305 `retired` |

Mutation:

| # | mutation | caught by |
|---|---|---|
| 31 | revert the rejected-alias fix (df620b71a0) | `MasterArchiveImportSuite` catalogue case: the repeated since import changes rows |

### 2.11 Catalogue reads and writes over HTTP — `CatalogueOracleSuite` (retired)

What it did: loaded master's catalogue fixture (`oracle/catalogue/fixture.sql`) into next's schema and replayed every
recorded catalogue line over HTTP and MCP — the places, periods, events, evidence, passages, histogram and map reads
and tools (`periods.txt`, `places.txt`, `events.txt`, `evidence.txt`, `passages.txt`, `map.txt`), the hand-curated
writes on a rewound fixture (`written.txt`, `rewind-writes.sql`: places add/name/override/merge/remove/rename, events
put/patch/rename/delete and the GVP import, attestations, event links), and the gazetteer (`gazetteer.txt`: seed, its
sources, a pinned extract and a drop folder, the geocoder) — comparing each answer with master's.

The services under those routes already had two-twin contracts; the replay's distinct catch was the controller layer
between the wire and the service. A sweep of pass-through mutations there found the gaps below, each closed by a
controller or handler case over the in-memory services, then the suite was retired.

| capability | covered by |
|---|---|
| places: search by text and year, geo with picks and limits, show with aliases and counts, children/tree/parents as of a year, footprints, names, overrides | `PlacesControllersSuite` (now with the as-of hierarchy and the search narrowing); `PlaceServiceContract` (both twins) |
| places writes: add, names by hand, overrides, merge, remove, rename, site types | `PlacesControllersSuite`; `PlaceServiceContract` |
| periods: search by text, region and years, show, seed, import, fetch | `PeriodsHandlersSuite` (now with the year window); `PeriodServiceContract` |
| events: list by window, kind and page, show, geo, links, leads, corrections by status, patch, import | `EventsControllersSuite` (now with the list narrowing and the corrections status); `EventServiceContract`, `EventImportServiceContract`, `CorrectionSuite`, `EventLinkServiceContract` |
| attestations: list by citekey, target and page, put, patch, refusals | `EvidenceControllersSuite` (now with the list narrowing); `AttestationServiceContract`; `EvidenceHttpSuite` |
| findings, aggregate and histogram reads behind the catalogue's time views | `SearchControllersSuite` (new: every search field reaches the filter; the histogram's width); `SearchServiceContract` |
| passages of a source | `LibraryHandlersSuite` (now with the asked context); `PassagesSuite` |
| map tiles | `MapTileServiceContract` (both twins); `CapturedTileOrderSuite`, `GridTileOrderSuite` |
| gazetteer: seed, sources, pinned extract, drop folder, hierarchy, geocoder | `GazetteerControllersSuite`; `GazetteerServiceContract`; `RegisteredCataloguesSuite` |

Deleted with it: `CatalogueOracleJobSuite` (it tested the replay's job-shape normalisation), the replay-only parts of
`CatalogueOracle` (`plan`, the verdict tables, `currentJobShape`), and the recorded answers no other suite reads
(`events.txt`, `evidence.txt`, `gazetteer.txt`, `map.txt`, `passages.txt`, `places.txt`, `written.txt`,
`rewind-writes.sql`). `fixture.sql` and `data.txt` stay for `CatalogueLintSuite`, `periods.txt` for
`PeriodsOracleSuite`, `exchange.txt` for the M8 ledger.

`DataCaptureOracleSuite` still compared the M8 capture's `projections.jsonl` digests with every answer file it names,
the seven deleted ones among them. Its case now compares the kept answers as before and holds the seven retired ones
to being absent from the class path, by name: a kept answer that goes missing still fails, and so does a retired one
that comes back. The capture itself is unchanged (its artifact digests stay valid).

Mutations:

| # | mutation | caught by |
|---|---|---|
| 32 | the corrections read's default stops excluding agreed corrections (Postgres) | `PostgresEventServiceSuite` (already) |
| 33 | `PlacesControllers.tree` drops `asOf` | `PlacesControllersSuite` (new case) |
| 34 | `EventsControllers` list drops `to` | `EventsControllersSuite` (new case) |
| 35 | `EventsControllers` list drops `kind` | `EventsControllersSuite` (new case) |
| 36 | `EventsControllers` list drops `offset` | `EventsControllersSuite` (leads, already; and the new case) |
| 37 | `PeriodsControllers.search` drops `to` | `PeriodsHandlersSuite` (new case) |
| 38 | `EvidenceControllers.list` drops the target id | `EvidenceControllersSuite` (new case) |
| 39 | `SearchControllers.parsed` drops the span's upper bound | `SearchControllersSuite` (new) |
| 40 | `SearchControllers.histogram` drops the asked width | `SearchControllersSuite` (new) |
| 41 | `EventsControllers.corrections` drops the asked status | `EventsControllersSuite` (new case) |
| 42 | `LibraryControllers.passages` drops the asked context | `LibraryHandlersSuite` (new case) |
| 43 | `PlacesControllers.search` drops the text and the year | `PlacesControllersSuite` (new case) |

Mutations 33–43 were caught by no suite but the replay before their cases.

Time: replay mean 14.7 s (worst 82.9 s) → the new cases run in-memory in well under a second.

### 2.12 Library reads on master's dumps — `LibraryOracleSuite` (reduced, now `MasterLibraryLoadSuite`)

What it did (library infra): loaded master's crafted and resolved library dumps into next's schema and asserted
master's answers for one source's contents, body slice, passages, the citekeys and aliases, and its neighbors, graph
and contradictions, plus two bookkeeping cases over `LibraryOracle.planned`.

Loading master's data into next's schema is a cut-over requirement, so the two load cases stay
(`MasterLibraryLoadSuite`: each dump migrates and every source reads, none malformed). The read answers are covered
on both twins by `SourceServiceContract` (body and its table of contents, slices, passages, citekeys, aliases) and
`CitationServiceContract` (neighbors in order, the graph's depth, contradictions with `about` and `since`); the
handler layer by `LibraryHandlersSuite`. The bookkeeping cases went with the plan they counted (`notYet` deleted;
`files` and `planned` stayed for `LibraryOracleReplaySuite`, and went with it, §2.19).

| # | mutation | caught by |
|---|---|---|
| 44 | `PostgresEdgeRepository.disagreements` ignores `since` | `PostgresCitationServiceSuite` (contradictions case) |
| 45 | `PostgresSourceRepository` reads a body's chunks in reverse | `PostgresSourceServiceSuite` (four cases) |

Time: mean 10.0 s (worst 43.0 s) → about 3 s for the two load cases.

### 2.13 The acquisition workflow — `AcquireWorkflowReplaySuite` (converted, now `AcquireWorkflowSuite`)

What it did: on Postgres with recorded upstreams (no live network), drove the acquire list (add, a blank add, done,
remove twice, list, export), the legal-copy re-check (dry run, one item, all, nothing due afterwards, the list with
its checks), the candidate sweep of a goal (none yet, dry run, sweep, an absent goal, paging, marking, a bad state,
CORE's spent budget) and the MCP tools, and compared every answer with master's `acquire.txt`.

The scenario is the capability, so the suite keeps it and asserts what each step does instead of master's text: the
six adds are open with their texts and topic and a blank one is refused; a closed item is done, a removed one is gone
and a second removal is 404; the dry re-check finds 3 due and one item 1, changing nothing; the full re-check queues 4,
its jobs finish and the conversions it queued are stored; afterwards nothing is due; the open copy is fetched, the
held one closed, the two without a legal copy stay open with a no-copy check; the export carries the hand-written
item; About reports the re-check and the quotas; the dry sweep finds 8 and would add 3 without storing; the sweep adds
3, skipping the 4 already held or queued; an absent goal is 404; candidates page by id, mark and filter by state, a bad
state is refused; the next sweep finds the same 3 again and adds none; CORE's watch keeps no watermark and records its
error, no CORE request was made and no unauthorised one; the MCP tools list only new candidates, sweep, mark, explain
an item and refuse a sweep without a goal.

| # | mutation | caught by |
|---|---|---|
| 46 | the sweep keeps candidates already held or queued (`Sweeping.Found.fresh`) | `AcquireWorkflowSuite` |
| 47 | a re-check that finds the item in the corpus leaves it open (`Rechecking`) | `AcquireWorkflowSuite` |

`oracle/acquisition/acquire.txt` stayed for `AcquireOracleReplaySuite` and went with it (§2.26).

Time: unchanged (one case, about 5 s on Postgres; mean 9.3 s, worst 36.2 s, before).

### 2.14 AI provider traffic — `AiTrafficSuite` (converted)

What it did: ran 46 scenarios of the Anthropic, OpenAI and local HTTP providers against a scripted upstream (tool
loops, forced final answers, token limits, schema refusals, every error status, malformed and partial answers,
timeouts, unusable URLs, missing keys, a switched-off provider) and compared the whole transcript — every request
byte for byte and every outcome line — with master's (`traffic/ai.txt`), allowing a list of intended differences.

Under the functional bar the scenarios stay and their comparison changes. Each scenario now states its outcome
(answered, answer refused by its schema, refused before a call, HTTP status, unreadable answer, unreachable, failed),
how many requests reached the upstream, how many tool calls ran and how it finished (its stop and iterations); and a
second case holds the loop's wire law: every follow-up request carries a result for each tool call of the previous
turn (`tool_use_id` / `tool_call_id`), and the forced last turn of the limited scenario offers no tools while the
earlier ones do. The transcript is still read, only for the scenarios' inputs (the offered tools and the answer
schemas). The first-request wire shapes stay held by `RecordedRequestsSuite` (plugins/ai-http; since §2.42 by the API
rules of `ProviderRequestsSuite`), answer
reading by `AnswerReadingSuite`, the loop by `ToolLoopSuite`.

| # | mutation | caught by |
|---|---|---|
| 48 | an Anthropic follow-up names the wrong `tool_use_id` | `AiTrafficSuite` (the follow-up law; the outcome alone did not show it) |
| 49 | an Anthropic error status is read as an answer | `AiTrafficSuite` (the outcomes) |

Time: unchanged (about 6 s).

### 2.15 Periods seed replay — `DataReplaySuite` (retired)

What it did: tested the M8 replay machinery (`DataReplay.rebuild`, `replay`, `inputFor`) by sending master's first two
`CatalogueOracleSuite` requests (the periods seed, then a local import) to a served composition and comparing the
answers with master's; nothing else used that machinery. (`ResearchBundleReplaySuite`, in the ranking from older
logs, no longer exists on `next`.)

The capability is the periods seed and a later import that keeps the seed's presets. Covered by
`PeriodsHandlersSuite` (the seed's counts, an import's upsert, and a new case: the seed, then an import rewriting a
seeded period without presets, keeps the preset and reports it), `PeriodoDatasetSuite` (out-of-range periods skipped
with their reason) and the period contract (a rewrite keeps the stored preset, both twins). The replay machinery
went with it; `DataReplay` keeps the capture readers and the archive's tar reader.

| # | mutation | caught by |
|---|---|---|
| 50 | the in-memory period write drops the stored preset on a rewrite | `PeriodsHandlersSuite` (new case) |
| 51 | the Postgres upsert writes `EXCLUDED.preset` instead of keeping the stored one | `PostgresPeriodServiceSuite` (the contract's rewrite case) |

Time: replay mean 7.4 s (worst 32.0 s) → one in-memory case.

### 2.16 Research apply — `ResearchApplyReplaySuite` (retired)

What it did: drove master's research writes (sources, article puts, patches, a rename) into two Postgres collections,
exported lib whole and since a cutoff, imported into home, an empty copy and an incremental copy, planned and applied
home's merge of lib through the persistent job, and compared every answer (applied, merges, the merge, the ledger) and
every research table with master's `research/exchange.txt`.

Under the functional bar the capability is: articles, their versions and aliases travel in whole and since bundles,
import into an empty collection without loss, and merge into a diverged collection. Covered by:

| capability | covered by |
|---|---|
| a snapshot imported into an empty collection reads back equal; changed(since) is the snapshot filtered by time; the first bundle plus the part since equals the whole; removals take an article's versions and aliases; a stale write is refused; a rename travels by uid with its versions | `ArticleExchangeContract` (new, both twins) |
| carried owner writes keep identities, versions, alias clocks and strict cutoffs; article folds; the two plan rounds of `research/exchange.txt` | `ResearchContributionSuite` (both twins; it keeps the S6 plan credit) |
| a mixed bundle with articles plans, applies through the job, records its history, replans to zero, and refuses a concurrent edit | `DataMergeLawSuite` |

Ledger: its 30 S9 `research/exchange.txt` steps are marked `retired` (`RetireM8Ledger.py`, ids in
`.claude/notes/oracle-retire-research-apply-ids.txt`); `DataOracleSuite` no longer credits research S9 steps and
counts 680 `same` and 335 `retired`. `research/exchange.txt` stays for the S6 plan rounds and the M8 digests. Its tar
reader, which `MediaApplyReplaySuite` used, moved to `DataReplay.entries`.

| # | mutation | caught by |
|---|---|---|
| 52 | the in-memory exchange's version removal removes nothing | `InMemoryArticleExchangeSuite` (removals) |
| 53 | the Postgres exchange's article removal deletes nothing | `PostgresArticleExchangeSuite` (removals) |
| 54 | the Postgres store no longer moves a renamed article's slug | `PostgresArticleExchangeSuite` (rename) |
| 55 | the Postgres version keeps its saved time instead of its replacement time | `PostgresArticleExchangeSuite` (the since law) |

Time: replay mean 7.3 s (worst 49.8 s) → about 3.6 s for the Postgres contract, 0.1 s in memory.

### 2.17 Restore — `RestoreReplaySuite` (converted, now `RestoreRoundTripSuite`)

What it did: loaded master's captured source rows, wrote a source over HTTP, backed up, restored into another
database through the maintenance controllers, compared every row and sequence, checked a fresh origin and a write
after the restore, and compared the restore answer with master's text in `data/backup.txt`.

Everything but the last comparison is functional and stays. The answer is now held to its own facts: the restored
file is the archive written, no sources before, four after, no warnings. `data/backup.txt` stays for
`BackupOracleSuite`.

| # | mutation | caught by |
|---|---|---|
| 56 | the restore reports the sources before as the sources after | `RestoreRoundTripSuite`; `MaintenanceContractSuite` |

Time: unchanged (about 6 s).

### 2.18 Dev tooling of retired replays (deleted)

Deleted with nothing in CI, the justfile or the docs running them: the media restored-copy harness
(`scripts/dev/media-restored-*.py`, its tests, `media-restored-master.scala.fixture`, the server test mains
`mediaRestoredServer` and `mediaRestoredIngest`), whose write legs read the deleted `oracle/media/http/` captures;
the media HTTP capture tools (`media-oracle-capture.py`, `media-oracle-fixtures.py`, `media-oracle-fixture.patch`);
and `library-oracle-fixture.sh` with the patches it applied to master's `LibraryOracleSuite`, `CatalogueOracleSuite`
and `ResearchOracleSuite`. `research-oracle-capture.py` stays: the M8 capture and `NormalizeM8Capture.py` load it.

### 2.19 Library reads over HTTP — `LibraryOracleReplaySuite` (retired)

What it did: served master's crafted and resolved library dumps and compared about 180 REST and MCP read answers
(a source, its view, passages, export, lint; neighbors, graph, contradictions; search, findings, facets, the
histogram/aggregate, query, schema) with `sources.txt`, `citations.txt` and `search.txt`.

The reads themselves are held on both twins by `SourceServiceContract`, `CitationServiceContract` and the search
service's contract (§2.12), and the handler layer by `LibraryHandlersSuite` and `SearchControllersSuite`. Before
retiring it, a controller pass-through sweep dropped each parameter of `LibraryControllers` and `SearchControllers` on
its way to the service and ran the handler suites and the replay:

| # | mutation (the parameter dropped) | before: caught by | now caught by |
|---|---|---|---|
| 57 | a view's heading | the replay only | `LibraryHandlersSuite` (new: heading and length) |
| 58 | a view's offset | `LibraryHandlersSuite` | — |
| 59 | a view's length (`chars`) | the replay only | `LibraryHandlersSuite` (new) |
| 60 | a passage's count (`limit`) | nothing | `LibraryHandlersSuite` (new: count and regex) |
| 61 | a passage's regex flag | the replay only | `LibraryHandlersSuite` (new) |
| 62 | the graph's asked depth | the replay only | `LibraryHandlersSuite` (new) |
| 63 | the contradictions' source | the replay only | `LibraryHandlersSuite` (new: source and year) |
| 64 | the contradictions' year (`since`) | the replay only | `LibraryHandlersSuite` (new) |
| 65 | the neighbors' kinds | `LibraryHandlersSuite` | — |
| 66 | a source's `body` flag | `LibraryHandlersSuite` | — |
| 67 | a search's offset | the replay only | `SearchControllersSuite` (new: the pages) |
| 68 | a search's limit | the replay only | `SearchControllersSuite` (new) |
| 69 | a findings page's limit | the replay only | `SearchControllersSuite` (new) |
| 70 | a facet's prefix | the replay only | `SearchControllersSuite` (new: prefix and size) |
| 71 | a facet's size (`limit`) | the replay only | `SearchControllersSuite` (new) |
| 72 | a quick search's limit | nothing | `SearchControllersSuite` (new) |
| 73 | a histogram's depth | the replay only | `SearchControllersSuite` (new: depth, samples, edge) |
| 74 | a histogram's samples | the replay only | `SearchControllersSuite` (new) |
| 75 | a histogram's edge (`asOf`) | the replay only | `SearchControllersSuite` (new) |

Not mutated: a view's section and scope (the handler cases already ask `Body`, `Toc` and the full text and get
different answers). The search filter's fields, a histogram's width and a passage's context were pinned in §2.11.
`citations.txt` and `search.txt` went with the replay, and `LibraryOracle` keeps only its resource reader and the
dumps' names (`MasterLibraryLoadSuite`).

Time: mean about 3 s in the last local run (pre-push mean not ranked) → in-memory cases.

### 2.20 Library writes over HTTP — `LibraryWrittenReplaySuite` (retired)

What it did: sent master's nine source puts and refusals of `written.txt` over HTTP (18 more steps were `notYet`,
other domains' writes) and compared the answers and the stored and parked edges with master's.

Covered by `SourceServiceContract` (a put's edge stored to the source or a former citekey and parked otherwise, a
parked edge promoted by the put of its source, short forms resolved, an edge from another source refused, both twins),
`LibraryHandlersSuite` (a put's refusals, and new: a strict put with a formatting error refused and nothing written, a
lenient one written) and `McpSuite` (an unknown key refused, naming it). `written.txt` went with it.

| # | mutation | caught by |
|---|---|---|
| 76 | a put's strict flag never reaches the formatting gate | the replay; now `LibraryHandlersSuite` (new) |

### 2.21 Source formatting — `LibraryFormatReplaySuite` (converted, now `SourceFormattingSuite`)

It already drove the strict refusal, the lenient write, lint and lint/fix over HTTP; the master-specific parts were the
lint and refusal texts. It now asserts the outcomes: a strict patch with an HTML error is refused naming it and writes
nothing, a lenient one reports a formatting issue, lint/fix repairs only the notes and a second fix changes nothing.

| # | mutation | caught by |
|---|---|---|
| 77 | a patch's strict flag never reaches the formatting gate | `SourceFormattingSuite` (not the handler suite) |

### 2.22 Source renames and deletes over HTTP — `LibraryReferrersReplaySuite` (retired)

What it did: on master's referrers dump, renamed and deleted sources over REST and MCP (refusals, former-citekey reads,
a rename back, dry runs) and compared the answers and every referring table with master's `referrers.txt`.

Each referrer has its own suite on both twins: `SourceReferralContract` (articles' links, text, reasons and versions;
a failing referrer rolls the source back), the asset link suites (media's figures and links), the event, attestation
and automation referrer suites, `ResearchReferrerSuite`; the refusals are `RenameSuite`'s and the source contract's,
the former-citekey reads and the dry run `LibraryHandlersSuite`'s. `referrers.txt`, `fixture-referrers.sql` and
`names.tsv` (read by nothing else) went with it, and `OracleAnswer.names`.

| # | mutation | caught by |
|---|---|---|
| 78 | the media referrer renames to the old citekey | the replay; `PostgresAssetLinkServiceSuite` (referrers rename owned figures and links) |
| 79 | the media referrer's delete asks for no keys | the replay; `PostgresAssetLinkServiceSuite` (source deletion reports owned and incoming links) |

### 2.23 Library lint — `LibraryLintReplaySuite` (retired)

What it did: put nineteen crafted sources, imported places, and compared every rule's report, the safe fixes, the
three named finding fixes and the rows after with master's `library/lint.txt`.

The rules are held by `CheckServiceContract` (each rule, the order asked, the safe fixes, the re-cut budget) and the
catalogue's `FindingCheckServiceContract` (finding-geocode, finding-unplaced, finding-placeholder and their fixes),
both twins; the composition by `LintServiceSuite` and a new `LintControllersSuite` (the controller had no test).
Ledger: its 8 `library/lint.txt` steps are marked `retired` (ids in `.claude/notes/oracle-retire-library-lint-ids.txt`);
`DataOracleSuite` counts 672 `same` and 343 `retired`; `lint.txt` stays for the M8 digests. `LibraryLintSteps` and
`LibraryWrittenSteps` had no other user and went.

| # | mutation | caught by |
|---|---|---|
| 80 | the lint report drops the rules asked; the fix drops the named ones | the replay; now `LintControllersSuite` (new) |
| — | the report ignores the configured limit | refused by the compiler (an unused parameter) |

### 2.24 Re-OCR — `OcrReplaySuite` (converted, now `ReocrSuite`)

It already uploaded, enriched and re-OCRed a source through a stub converter; the master-specific parts were the
acceptance and job texts and a refusal's wording. It now asserts the accepted job's citekey and digest, the done job's
kind, context and progress, the fast-then-high converter passes, the enrichment kept, and 400/404 for a source without
an original or none at all.

| # | mutation | caught by |
|---|---|---|
| 81 | the re-OCR's `quality` flag never reaches the converter | `ReocrSuite` |

### 2.25 Uploads and identifier ingests — `IngestReplaySuite`, `IdentifierIngestReplaySuite` (converted)

What they did: `IngestReplaySuite` uploaded master's fixture PDFs over HTTP (a first upload, a duplicate refused and
forced, an empty and a malformed citekey refused, an upload fulfilling an acquire item, a done and a missing item
refused), compared the 202 answers and the job lines with master's `ingest.txt`, read the original back (bytes,
headers, a renamed source's former citekey, the original gone with its deleted source), plus three cases that never
read master (multipart, the upload cap, the stored kind's headers). `IdentifierIngestReplaySuite` ingested by DOI,
arXiv id and citekey on Postgres with first-party fetchers over scripted upstreams (an open copy, again, refetched; a
plugin's licensed copy, refetched; an arXiv preprint; no copy; a refusing host with its browser item; legal-only with a
citekey; an unknown DOI with and without a citekey; a source's DOI by citekey; a malformed citekey), processed each
queued OCR job, and compared the answers, the written source and the MCP `ingest_doi` Markdown with master's copy of
`ingest.txt` (projected around next's chain wording and the licence step).

Now `UploadIngestSuite` and `IdentifierIngestSuite`, the same scenarios with the outcomes asserted:

| law | where |
|---|---|
| an accepted upload names the asked citekey, `queued`, the SHA-256 of the bytes; its job is an `ingest` whose context (citekey, digest, item) and pending original match, and `/api/jobs/{id}` reads it back | UploadIngestSuite, first case |
| every refusal (duplicate 409, empty 400, malformed citekey 400, done item 409, missing item 404) queues nothing; a forced duplicate keeps the digest | UploadIngestSuite, first case |
| the original reads back byte for byte, `application/pdf`, `nosniff`, `attachment; filename="<citekey>.pdf"`; follows a rename; a source without an original is 404; deleting the source deletes the original | UploadIngestSuite, first case |
| each identifier ingest answers its citekey, whether it created the source, the copy's fetcher (or none), the edges added, the steps in order, a drop-in exactly when the chain found nothing, the fetch step's success; a queued OCR job exactly when a copy came, which completes with its pages, stores the original the source names and a chunked body | IdentifierIngestSuite |
| the written source carries the upstream metadata (title, DOI, venue, summary, year, authors, provenance, status) and the converted body; a second ingest keeps the original; a plugin's licence is recorded once and kept by a refetch | IdentifierIngestSuite |
| an unknown DOI without a citekey and a malformed citekey are 400; CORE's budget is spent once; no unauthorised fetcher is asked on the legal path; the MCP `ingest_doi` ingests and updates, and an agent asking for more is refused; the browser item and its no-copy attempt are recorded | IdentifierIngestSuite |
| new: a person's explicit `legalOnly: false` asks the unauthorised fetcher; an `arxiv` id given beside a DOI fetches the preprint | IdentifierIngestSuite |

Controller pass-through sweep (each parameter dropped on its way from the wire to the queue or the acquisition; each
mutation run against both replays and both new suites):

| # | mutation | before: caught by | now caught by |
|---|---|---|---|
| 82 | the upload's `filename` | IngestReplaySuite (stored kind case, not a master comparison) | UploadIngestSuite |
| 83 | the upload's `force` query | IngestReplaySuite | UploadIngestSuite |
| 84 | the upload's `acquireItem` query | IngestReplaySuite | UploadIngestSuite |
| 85 | the multipart `acquireItem` part | IngestReplaySuite (multipart case) | UploadIngestSuite |
| 86 | the upload's `citekey` query | IngestReplaySuite | UploadIngestSuite |
| 87 | the identifier ingest's `citekey` | IdentifierIngestReplaySuite | IdentifierIngestSuite |
| 88 | the identifier ingest's `arxiv` | nothing | IdentifierIngestSuite (new step) |
| 89 | the identifier ingest's `refetch` | IdentifierIngestReplaySuite | IdentifierIngestSuite |
| 90 | the identifier ingest's `legalOnly` | IdentifierIngestReplaySuite | IdentifierIngestSuite |
| 91 | `AgentIngest` routed as a person | IdentifierIngestReplaySuite | IdentifierIngestSuite |

Both copies of master's `ingest.txt` (server and library infra test resources) had no other reader and went. The new
identifier suite uses its own scratch database name (`a2identifier`): sharing the replay's `a2ingest` let one suite drop
the other's database mid-run when both ran.

Time: unchanged (about 6 s and 3–10 s).

### 2.26 The acquire list's writes — `AcquireOracleReplaySuite` (retired)

What it did: added six acquire items and a blank one, closed one with a reason, removed one twice over REST, and
compared each answer with master's `acquire.txt`. `AcquireWorkflowSuite` (§2.13) already sends the same ten writes; it
now also asserts the fields only the replay held: each added item is on the `acquire` list, acted by a person, created
manually over REST, with no reason or done time; the closed item carries its reason, text and done time; the removed
item answers its id and text.

| # | mutation | before: caught by | now caught by |
|---|---|---|---|
| 92 | the item patch drops the reason (`AcquisitionQueueItems.edit`) | the replay only | AcquireWorkflowSuite |
| 93 | an acquire item's answer drops its done time | the replay only | AcquireWorkflowSuite |
| 94 | an added item's answer drops its actor | the replay only | AcquireWorkflowSuite |

`acquire.txt` had no other reader and went. Time: replay about 5 s → none.

### 2.27 The media merge apply — `MediaApplyReplaySuite` (converted, now `MediaMergeApplySuite`)

What it did: built master's media scenario on two Postgres worlds from `MediaOracleSuite`'s recorded inputs (places, two
sources, an event, figure uploads and patches, five links and a deleted one, the licence fill), imported src into home,
diverged both (captions on each side, a home upload under a name src also uploads with other bytes, a src upload, a link
on each side, a link deleted at src), planned with every question answered for the bundle's side, applied through the
persistent job, and compared the apply answer, the ledger and home's `assets`, `asset_links`, `media_links` and
`media_checks` rows with master's `media/exchange.txt` (S9).

The scenario stays; the comparison is now the merge's laws: the job is done and applied, its replan has no changes and
its asset `inserted` count is the number of figures new to home; home holds exactly both sides' figures, src's with its
bytes and caption, home's own unchanged; the src figure whose name collides with a home figure of other bytes lands
under a new name of the same stem and extension, and every name is unique; home holds exactly both sides' links less
those src deleted, each pointing at its figure's name at home (the renamed figure's link follows it); `media_links` and
`media_checks` stay empty.

Ledger: its 7 `media/exchange.txt` S9 steps are marked `retired` (ids in
`.claude/notes/oracle-retire-media-apply-ids.txt`); `DataOracleSuite` no longer credits media S9 steps and counts 665
`same` and 350 `retired`. `media/exchange.txt` stays for the plan rounds (`MediaDomainPlanSuite`).

| # | mutation | caught by |
|---|---|---|
| 95 | the planner's figure rename is dropped from the planned rows (`MediaPlan`, planning stage) | MediaMergeApplySuite (the apply fails on the name conflict); not DataMergeLawSuite, MediaCarriedContractSuite |
| 96 | the Postgres exchange's carried link removal touches the row instead of deleting it | MediaMergeApplySuite only (not DataMergeLawSuite, MediaCarriedContractSuite, MediaExchangeContractSuite) |
| — | the same rename dropped at `MediaPlan`'s apply-stage rewrite | nothing: an equivalent mutant there, the planning stage's rows already carry the new name |

Time: unchanged (about 4–11 s).

### 2.28 Research ledger rows of retired M8 steps (fix)

The full check of ee7c12f000 failed `ResearchHandoffSuite` and `ResearchExchangeContractSuite`: §2.16 retired the 30
S9 `research/exchange.txt` steps in the M8 ledger, but the research ledger still held the same 30 rows as M8-credited
`same`. `RetireResearchLedger.py` now also retires an M8-owned research row whose M8 step is retired; the research
ledger counts 2 `same` (the S6 plan rounds), 281 `retired` and 144 `notYet`, and both suites accept `retired` beside
`notYet` and M8's credit.

### 2.29 The library merge apply — `LibraryApplyReplaySuite` (converted, now `LibraryMergeApplySuite`)

What it did: built master's library scenario on two Postgres worlds from `LibraryOracleSuite`'s recorded writes (three
sources, a rename), imported lib into home, diverged both (one source rewritten on each side, a rename at lib against a
tag at home, a work both add by DOI and one by fingerprint, a citekey both take for different works, a deletion at
lib), planned with every open question answered for the bundle's side and the collision renamed, applied through the
persistent job, and compared the apply answer, the merge list, the merge, the ledger and twelve of home's tables with
master's `library/exchange.txt` (S9).

The scenario stays; the comparison is now the merge's laws, read from both worlds before the plan and home after:

| law | |
|---|---|
| the job is done and applied, its replan has no changes | |
| home holds home's sources and lib's, less lib's deletion; the DOI and fingerprint works fold into home's, with uid aliases | named pairs |
| each answered question takes the bundle's side (a field for a `…-differs`, the whole record for `changed-both-sides`); the defaulted `body-differs` keeps home's | over the plan's issues |
| the colliding source arrives as `zxtaken2020_xlib` with lib's fields; home's `zxtaken2020_x` is untouched; citekeys stay unique | |
| findings: both sides' are kept; a claim one side changed since the first import takes that side, both changed takes lib's; each follows its source's citekey; home's own keep their ids; ids stay unique | three-way against the first import |
| references: each source's come from its winning side (lib's for a `changed-both-sides`, both for the rest), mapped through renames and folds; resolved exactly when the target is at home; the edge into the deleted source is parked; an edge follows the rename | |
| lib's tombstones, its citekey aliases and the folded works' citekeys arrive as aliases of home's sources; lib's work list items arrive | |
| the source, finding and work list `inserted`/`deleted` counts equal the arrivals and the deletion | |
| the merge is in the history, `show` reads it, the ledger names both uids of each fold | |

Ledger: its 17 `library/exchange.txt` S9 steps are marked `retired` (ids in
`.claude/notes/oracle-retire-library-apply-ids.txt`); `DataOracleSuite` counts 648 `same` and 367 `retired`. Its
bundle input (`Input`), which `MediaMergeApplySuite` uses, moved with it.

| # | mutation | caught by |
|---|---|---|
| 97 | an answered `keep-right` on a field keeps home's (`LibraryPlan`, `Alt.KeepRight => Source.Choice.Left`) | LibraryMergeApplySuite only (not LibraryDomainPlanSuite, DataMergeLawSuite, LibraryContributionSuite) |
| 98 | a removed source is not deleted at apply (`LibraryImports`, no `RemovedSource`) | LibraryMergeApplySuite only (not DataMergeLawSuite, LibraryContributionSuite) |
| 99 | the apply writes only promoted edges, dropping a source's resolved references (`LibraryImports`) | LibraryMergeApplySuite only (not DataMergeLawSuite, LibraryContributionSuite) |

Time: replay mean 4.9 s (worst 38.6 s) → about 6–9 s on a warm server (the same scenario; the comparisons were not the
cost).

### 2.30 The library merge plan — `LibraryDomainPlanSuite` (converted, now `LibraryMergePlanSuite`)

What it did: built the same scenario on each twin (memory, Postgres) through the owners' exchanges, planned home's
merge of lib before and after answering every question, and compared the issue ids with master's recorded answers,
the rendered plans with `library/exchange.txt`'s two plan rounds (S6), and the resolution file and its read-back with
its S7 sections.

Now one test runs the scenario on both twins and asserts: the twins' public plans are equal (both rounds); the first
plan asks exactly the seven questions the divergence raises, as (kind, decision, left, right) — the defaulted
`body-differs` of the fingerprint pair, the two `summary-differs`, the `notes-differs`, the two `changed-both-sides`,
the `citekey-collision`; the answered plan carries each answer as its decision and the same issue ids; the resolution
file the plan writes reads back (parsed and replanned) to the same decisions; replanning gives the same hash, and the
answered plan's hash differs; the exports of both worlds are unchanged by planning.

Ledger: its 4 steps (S6 plan rounds 1610 and 2384, S7 resolution file 3158 and 3173) are `retired` (ids in
`.claude/notes/oracle-retire-library-plan-ids.txt`); `DataOracleSuite` no longer credits library S6/S7 and counts 644
`same` and 371 `retired`. `library/exchange.txt` has no `same` step left; it stays as the ledger's recorded block
(the integrity test checks every answer file's digests).

| # | mutation | caught by |
|---|---|---|
| 100 | the planner never asks `notes-differs` (`LibraryPlan.fields`) | LibraryMergePlanSuite; LibraryMergeApplySuite (not DataMergeLawSuite, LibraryContributionSuite) |
| 101 | the YAML reader drops the first answer (`YamlResolution.parse`) | LibraryMergePlanSuite (read-back law); MergeSessionContractSuite; YamlResolutionSuite (3 cases); MergeResolutionReplaySuite |

Time: replay mean 3.9 s (worst 18.1 s) → about 3–4 s.

### 2.31 Merge sessions and resolution files — `MergeResolutionReplaySuite` (retired)

What it did: on both twins, saved master's recorded session selection through `MergeControllers.put`, read it back,
parsed master's resolution file, and compared both answers with `data/merge.txt`'s S7 sections. Covered by
`MergeSessionContractSuite` (complete selections kept, revisions checked, YAML parsing read-only with named errors),
`SessionContractSuite`, `YamlResolutionSuite` (the editable template reads back with identical choices and texts) and
`LibraryMergePlanSuite`'s read-back law.

| # | mutation | caught by |
|---|---|---|
| 101 | (above) the YAML reader drops the first answer | MergeSessionContractSuite; YamlResolutionSuite; LibraryMergePlanSuite; the replay |
| 102 | the session write drops the first answer (`MergeControllers.put`) | MergeSessionContractSuite (both twins); the replay; not MergePlanSurfaceSuite |

Ledger: its 2 `data/merge.txt` S7 steps are `retired` (ids in `.claude/notes/oracle-retire-merge-resolution-ids.txt`);
`DataOracleSuite` counts 642 `same` and 373 `retired`. `data/merge.txt` stays for `AutomationContributionSuite`.
Time: replay mean 1.6 s (worst 16.3 s) → none.

### 2.32 Goals, the queue and agent state over REST — `AutomationOperationsReplaySuite` (converted, now `AutomationOperationsRoutesSuite`)

What it did: sent master's 23 recorded requests of the M9 operations capture (`oracle/m9/capture/operations/`) to the
in-memory composition over HTTP and compared statuses and every 200 body, null fields dropped and times masked, with
master's answers (one accepted difference: next refuses a non-JSON agent-state value with 400 where master answered
500).

`AutomationOperationsRoutesSuite` runs the same three sequences on the same composition and asserts what they show:

| law | |
|---|---|
| a goal is absent (404, `goal`/`Missing`), put with its title, `planned`, attributed to REST, stamped by the clock; a read equals the put; a patch changes the notes and nothing else | |
| an inverted period (`period`/`EndsBeforeStart`) and an unknown body key (`request`/`Unparsable`) are refused and the goal stays absent; a delete answers `deleted: true` and the goal is gone | |
| a task for a goal is added open with its creator; the listing holds exactly it with its goal link; `done` stamps `doneAt`; an unknown status is refused naming the three; a delete answers the item, a second one is `queue`/`Missing`; the list is empty after | |
| an agent-state value that is not JSON is refused (`agentState`/`NotJson`) and nothing is stored; a document is stored normalised (`{"count": 1}`), read back equal; a non-text value is `request`/`Unparsable` and leaves it; a delete answers `deleted: true` and it is gone | |

The service contracts (`GoalServiceContract`, `QueueServiceContract`, `AgentStateServiceContract`, both twins) keep the
rules below the controllers. The capture stays for `AutomationCaptureSuite`.

| # | mutation | caught by |
|---|---|---|
| 103 | a goal patch drops its notes (`GoalControllers.patch`) | AutomationOperationsRoutesSuite; the replay; not In-memory/PostgresGoalRecordSuite |
| 104 | a queue item's wire record drops `doneAt` (`QueueControllers.wire`) | AutomationOperationsRoutesSuite; the replay; not InMemoryQueueOperationsSuite, QueueFilesSuite, AcquireWorkflowSuite |
| 105 | an agent-state delete answers `deleted: false` (`AgentStateControllers.delete`) | AutomationOperationsRoutesSuite; the replay; not In-memory/PostgresAgentStateSuite |

Time: replay mean 0.8 s (worst 4.4 s) → 5.1–6.8 s measured (three in-memory compositions, one per sequence).

### 2.33 The Calibre and archive.org collections — `CollectionsReplaySuite` (converted, now `CollectionsRoutesSuite`)

What it did: seeded a Postgres library from the rows of master's `oracle/acquisition/collections.txt` itself, served it
with the guarded Calibre plugin (scripted `calibredb`) and a scripted archive.org, and compared 18 REST answers and
5 MCP texts with master's, projected (paths, capability words, format names).

`CollectionsRoutesSuite` keeps the scenario (Postgres, the guarded plugins, HTTP, one scratch database), seeds six
sources of its own (with and without authors, DOI and stored original) and asserts:

| law | |
|---|---|
| both collections are listed reachable, archive.org read-only, Calibre at least read/add/update; one collection reads as its listing entry | |
| a Calibre search answers the scripted library's books (ids, titles, authors, years, the DOI, format extensions) and runs `calibredb list --search` | |
| the gaps are every source not in Calibre in citekey order, `count` the ones with a stored original, `uncounted` the rest, `total` all; each row's `storedOriginal`, `counted` and `original` agree with the seed | |
| a sync (dry or applied) answers the first `limit` gaps with their counts and no pushes; the acquisition gaps are the same prefix | |
| a push without an author is refused 400; without a stored original 404, naming the missing original; metadata reads the source's fields; a bad citekey is refused 400; a pushed Calibre id is recorded and read back; a push for an unknown source is 404 | |
| archive.org search and info answer the scripted items (identifier, lending flag, creator, year) and fetch exactly search + metadata; a lending-only import is refused 403 after one metadata read and no download | |
| an import creates `zqbook1911_book` through metadata, fetch and store, queues an OCR job whose original's SHA-256 is the downloaded file's, the job converts it, and the new source joins the counted gaps | |
| the MCP tools answer the same items, the lending-only refusal, both collections and the counted gaps | |

Recorded quirk kept as master answered it: a push without an author is refused with the server's generic text (the
replay checked status and a non-empty problem only).

| # | mutation | caught by |
|---|---|---|
| 106 | the gaps' `count` counts every gap (`CollectionsControllers.gaps`) | CollectionsRoutesSuite; the replay |

Time: replay mean 3.0 s (worst 18.7 s) → 4.7–7.8 s measured, one scenario (six separate scenarios took 40 s, so
the laws share one library in an order that keeps each count known).

### 2.34 Importing a new source note — `LibraryImportReplaySuite` (retired)

What it did: imported a hand-written note of a new source into the crafted Postgres library over HTTP, a text with no
frontmatter, and read the source back, comparing with three blocks of `oracle/library/sources.txt`.

`NoteRoundTripSuite` gains the case: text without frontmatter is refused 400 and leaves the citekeys unchanged; the
note creates exactly its source with the title, authors, year, tags, notes and the supplied body, its one finding
(claim, point, period) and its wikilink's `references` edge to the existing source.

| # | mutation | caught by |
|---|---|---|
| 108 | a note import drops the supplied body (`WritingControllers.planned`, `scan` emptied) | NoteRoundTripSuite (the new case and the round trip); the replay |

`sources.txt` stays for the library suites; `LibraryWrittenReplay` stayed for `DiscoveryReplaySuite` (gone in §2.41).
Time: replay mean 2.0 s (worst 15.9 s) → one more case in `NoteRoundTripSuite` (about 3 s).

### 2.35 The data tree — `DataTreeReplaySuite` (converted, now `DataTreeSuite`)

What it did: ran the production server function on a scratch install (health, About, two settings writes, a reload, a
raw upload and its OCR job), then compared the files under the run directory, with sizes, against master's
`oracle/data-tree.txt` (basemap lines left out, master's `.bin` spool name mapped to `.pdf`).

`DataTreeSuite` runs the same session and asserts the tree is exactly the acquire spool, the settings file and its
backup, the mounted gazetteer folders, the structured log of the day and the upload's original named by its SHA-256
with `.pdf`; the settings file holds the last write (`search = 9`) and the backup the one before it (`search = 7`),
otherwise equal.

| # | mutation | caught by |
|---|---|---|
| 107 | the settings backup is written with the new text instead of the old (`StoredSettingsFile.replace`) | DataTreeSuite only (not the replay: both texts have master's size) |

Ledger: its 12 `data-tree.txt` steps are `retired` (ids in `.claude/notes/oracle-retire-data-tree-ids.txt`);
`DataOracleSuite` counts 630 `same` and 385 `retired`. `data-tree.txt` stays for `DataOwnershipSuite` and
`DataOracleSuite`. Time: replay mean 2.7 s (worst 16.2 s) → 4.1–10.9 s measured (the same production run; the comparison
was not the cost).

### 2.36 Backups and retention — `BackupOracleSuite` (converted, now `BackupRetentionSuite`)

What it did: made three real backups (`keep = 2`) through `BackupControllers` with the jobs running, checked each dump
(`PGDMP` header, digest, download bytes), and compared the three answers and the listing, normalised, with the backup
section of master's `data/backup.txt` (whose ledger step was already `retired`).

The checks stay; the comparison is now: every answer has exactly master's fields, no problems, the first two prune
nothing and the third prunes the first; the file names are distinct `histmersion-….dump`; the listing holds the newest
two, each entry with its size (equal to the stored file's and to the creating answer's), its time and its name.
`data/backup.txt` stays for `DataOracleSuite`.

| # | mutation | caught by |
|---|---|---|
| 109 | the pruning deletes the old dump but reports nothing removed (`StoredArchives.prune`) | BackupRetentionSuite |

Time: replay mean 3.7 s (worst 27.3 s) → 3.2 s (the same three dumps).

### 2.37 Periods over REST and MCP — `PeriodsOracleSuite` (converted, now `PeriodsRoutesSuite`)

What it did: seeded PeriodO's bundled dataset and imported a crafted dump into Postgres, then compared nine REST reads
and three MCP tool texts with `oracle/catalogue/periods.txt` (5,782 lines, most of it the full listing).

`PeriodsRoutesSuite` keeps the seed and import and asserts: the listing has unique ids, every parent listed, every span
in order, the imported periods present; `q` selects exactly the listed periods whose label contains the text
(case-insensitive), `region` those of that region, `from`/`to` those overlapping, combinations their intersection,
each in the listing's order; one period reads as its listing entry with its parent's entry and exactly its children;
an unknown one is `period`/`Missing` 404; the `periods` tool heads with the same count and names the same ids, the
`period` tool names the period, its span and its parent. The bundled seed's own case is unchanged. The service
contract (`PeriodServiceContract`, both twins), `PeriodSearchSuite` and `PeriodoDatasetSuite` keep the rules below.

| # | mutation | caught by |
|---|---|---|
| 110 | the label search is case-sensitive (`PostgresPeriodRepository`, `ILIKE` → `LIKE`) | PeriodsRoutesSuite |

The answer file is deleted; `DataCaptureOracleSuite` lists `catalogue/periods.txt` among the retired answers.
Time: replay mean 1.9 s (worst 17.0 s) → 1.2 s.

### 2.38 Licences — `MediaLicencesOracleSuite` (converted, now `MediaLicencesSuite`)

What it did: compared seven tables of master's `oracle/media/licences.txt` (classification of 29 statements and 13
URLs, the machine/short and first-known reads, allowlists, each collection's allowlist under defaults and a configured
file, stated and the host's own attributions) with next's answers.

`MediaLicencesSuite` keeps the inputs and asserts laws instead of the table: the plugin host's reader answers every
name, URL and list exactly as the domain classifies it (id, family, attribution), each input falls in its family,
surrounding spaces never change a classification, public domain means CC0 or public domain; an allowlist admits
exactly the reusable families it names whatever its spacing; a configured allowlist replaces only its own
collection's and never admits reserved rights, the others keep their defaults; a stated attribution trims its parts,
takes the licence from a known URL, keeps an unknown URL as the document, and refuses a blank credit. `LicenceSuite`
(the normalisation of names and URLs), `LicenceConfigSuite` and `LicencePolicySuite` keep their named examples.

| # | mutation | caught by |
|---|---|---|
| 111 | the host's read waives attribution for GFDL (`HostLicences.read`) | MediaLicencesSuite (host and domain disagree) |

The answer file is deleted (the media provenance records still name it as history). Time: under 0.1 s either way.

### 2.39 Dataset credits and basemap routes — `BasemapCreditsOracleSuite` (converted, now `BasemapCreditsSuite`), `BasemapMasterRoutesSuite` (retired)

What they did: compared the 17 dataset credits with the section of master's `master-acquisition-licence.txt`, over the
handler, REST, MCP and the CLI catalogue; compared the four basemap endpoints' request descriptions with master's
registry lines.

`BasemapCreditsSuite` asserts: credit names are unique, the main datasets (OpenStreetMap, Natural Earth, Pleiades,
GeoNames, Wikidata, PeriodO) are credited, every credit has its use, licence, credit line and an `https` home page, a
credit under a CC, ODbL or ODC licence links that licence, some are shown on the map; REST answers the handler's
credits, MCP renders them, the CLI catalogue routes `data credits` to the endpoint. The routes are compared with
master's contract by `OpenApiContractSuite` (paths, parameters, responses).

| # | mutation | caught by |
|---|---|---|
| 113 | OpenStreetMap's credit loses its licence link (`reference.conf`) | BasemapCreditsSuite (both cases) |
| 114 | the fetch endpoint's `maxZoom` query is renamed (`BasemapOperations`) | OpenApiContractSuite; BasemapMasterRoutesSuite |

`master-acquisition-licence.txt` and `master-routes.txt` are deleted (`tools/refactor/CopyBasemapDataOracles.py`, which
wrote the first, is history); the basemap README loses its paragraph on the second. Time: 0.9 s and under 0.1 s →
2.4 s (the HTTP case starts a composition) and none.

### 2.40 Basemap archive, storage and job kinds — `BasemapOracleSuite`, `BasemapStorageOracleSuite`, `BasemapJobKindsOracleSuite` (converted)

What they did: `BasemapOracleSuite` fetched a crafted upstream archive over HTTP through range requests, served its
tiles, removed it, cancelled, paused and resumed fetches, and compared the written archive (twice, after an
uninterrupted and a resumed fetch) byte for byte with master's writer output (`original-vector-extract.pmtiles`).
`BasemapStorageOracleSuite` compared the catalogue's store and cache declarations and the missing-basemap report row
with master's projections (`master-data-registry.txt`, `master-storage.txt`); its other five cases were functional.
`BasemapJobKindsOracleSuite` compared the basemap kind with `master-job-kinds.txt` and replayed `job-kinds.txt` (160
credited M8 steps) through every registered kind and subject.

Now (`BasemapRoutesSuite`, `BasemapStorageSuite`, `JobSubjectsSuite`):

| law | |
|---|---|
| the written archive is a PMTiles archive that serves exactly the upstream's tiles (and 204 for a missing one); a resumed fetch writes the same bytes as an uninterrupted one and serves the same tiles | the HTTP sequence is unchanged |
| the catalogue alone owns the basemap store; its caches are relief, map and sea floor, keyed `terrain-cache`, `vector-cache`, `sea-cache`; every store is owned once | |
| a missing basemap is an absent, unmeasured, removable cache at its path (group, host, label, the `basemap rm` advice), and reporting it creates nothing | |
| every registered job kind is named once; the basemap download is stoppable; an unknown kind is named | |
| a job's subject comes from its detail or citekey alone, the same for every registered kind | eight detail variants and a citekey |

| # | mutation | caught by |
|---|---|---|
| 115 | a merge plan's subject shortens its hash (`JobInfo`) | JobSubjectsSuite (two cases) |
| 116 | the sea-floor cache is keyed `bathymetry-cache` (`Basemap.Layer.cache`) | BasemapStorageSuite (the declaration and the populated report) |
| 117 | the basemap advice is lost from both places that give it (`CatalogueData`, `StorageReport`) | BasemapStorageSuite; changing either alone is masked by the other |

Ledger: the 160 `job-kinds.txt` steps are `retired` (ids in `.claude/notes/oracle-retire-job-kinds-ids.txt`);
`DataOracleSuite` counts 470 `same` and 545 `retired`. Deleted: `master-job-kinds.txt`, `master-data-registry.txt`,
`master-storage.txt`, `original-vector-extract.pmtiles` and the unread `vector-extract.pmtiles`; the README now
describes only the crafted `vector.pmtiles`. `job-kinds.txt` stays for `DataOwnershipSuite` and `DataOracleSuite`.
Time: 0.8 + 1.0 + 0.7 s mean (worst 6.8, 4.4, 4.1 s) → 0.9 + 1.1 + 0.8 s.

### 2.41 Discovery, references, follow-ups, retractions and assessments — `DiscoveryReplaySuite` (converted, now `DiscoveryRoutesSuite`)

What it did: on a Postgres scratch library with five crafted sources, sent the 40 recorded steps of master's
`oracle/acquisition/discovery.txt` (discover, meta, wikirefs, refs, followups, retractions, assess over REST; seven MCP
tools) to the composition with scripted upstreams (`DiscoveryUpstream`), and compared each answer (puts trimmed of
`illustration` and `uid`, refusals by status only) and the exact upstream request lines with master's, then the edges
and the number of assessment rows.

`DiscoveryRoutesSuite` runs the same scenario (one scratch database, the same stub) and asserts the outcomes; each
upstream request is parsed and checked by path and parameter, not by its bytes:

| law | |
|---|---|
| a search answers the stub's works in order with their citekeys (held or proposed), `inDb`, DOI, title, authors, year, citations, venue, abstract, type, open-access status and licence; it asks OpenAlex once with the words, `per-page`, the relevance sort, a publication-date and type filter, every work field selected, the contact address | |
| `notInDb`, `since`, `sort` and `limit` reach the request (`per-page=2`, `cited_by_count:desc`, `from_publication_date:2010-01-01`) and the held works leave the answer | |
| a lookup by DOI, by DOI URL in capitals, by arXiv id or by citekey asks for the one normalised DOI and answers the same work as the search; a citekey without a DOI, an unknown citekey and a blank query are refused (group, case, text) with no upstream asked; an unknown DOI is a Crossref 404 after OpenAlex and Crossref were asked | |
| wikirefs answers the article's DOIs, the held ones, the arXiv ids and the asked URL, asking Wikipedia's parse for the page | |
| a reference list resolves the held reference, keeps the unresolved and raw ones, asks Crossref once; refused without a DOI; applied to a held source it writes one `references` edge, reported without it writes none | new step |
| follow-ups ask OpenAlex then Semantic Scholar with the asked or default limit, rank the influential one first with its contexts and intents, propose `cites`, resolve the held paper; `since` drops the older paper; applied they write the one `cites` edge | `since` narrowing is a new step |
| the retraction mirror is empty and idle, a refresh answers running, the job fetches the CSV once and the mirror holds its two rows | |
| an assessment asks Crossref then OpenAlex and answers verdict, citations, year and recommendation; reported it records the check without touching the status; applied it writes the status; a differing status is kept and named without `forceStatus` and written with it; a retraction is always written, with its Crossref notice and the mirror's row; an unheld DOI records nothing; refusals ask nothing; one assessment row per held source, with its verdict | the kept-then-forced source is a new step |
| the MCP tools answer the same works, lookup, wikirefs, references (OpenAlex fallback), assessment, mirror and follow-ups as Markdown, asking the same upstreams; `discover` and `assess` with no argument are refused before any upstream call | |

Controller pass-through sweep (each run against the replay and the new suite):

| # | mutation (`DiscoveryControllers`) | before: caught by | now caught by |
|---|---|---|---|
| 118 | discover's `notInDb` inverted | DiscoveryReplaySuite | DiscoveryRoutesSuite |
| 119 | discover's `since` dropped | nothing (the date was masked) | DiscoveryRoutesSuite |
| 120 | discover's `sort` dropped | DiscoveryReplaySuite | DiscoveryRoutesSuite |
| 121 | discover's `limit` dropped | DiscoveryReplaySuite | DiscoveryRoutesSuite |
| 122 | the references' `apply` dropped | nothing | DiscoveryRoutesSuite (new step) |
| 123 | follow-ups' `since` dropped | nothing | DiscoveryRoutesSuite (new step) |
| 124 | follow-ups' `limit` dropped | DiscoveryReplaySuite | DiscoveryRoutesSuite |
| 125 | follow-ups' `apply` dropped | DiscoveryReplaySuite | DiscoveryRoutesSuite |
| 126 | the assessment's `apply` dropped | DiscoveryReplaySuite | DiscoveryRoutesSuite |
| 127 | the assessment's `forceStatus` inverted | nothing | DiscoveryRoutesSuite (new step) |
| 128 | a refresh answers the status without starting the job | DiscoveryReplaySuite | DiscoveryRoutesSuite |
| 129 | the wikirefs answer drops the held DOIs | DiscoveryReplaySuite | DiscoveryRoutesSuite |

The grants and the refusal wording below the controllers stay with `DiscoveryHandlersSuite` and
`DiscoveryMarkdownSuite`. Deleted: `DiscoveryReplaySuite`, `DiscoveryReplay`, `discovery.txt` (the last file of
`oracle/acquisition/`) and `LibraryWrittenReplay`, whose last user it was. `DiscoveryUpstream` stays for
`AcquireReplayFixture`.
Time: replay mean 2.4 s over 225 pre-push runs (worst 20.5 s) → 4.2–9.3 s measured (six sources, 60-odd requests,
three new steps).

### 2.42 The AI providers' first requests — `RecordedRequestsSuite` (converted, now `ProviderRequestsSuite`)

What it did: rebuilt each of the 37 recorded scenarios' first request from master's transcript
(`plugins/ai-http/src/test/resources/aihttp/traffic.txt`), sent it through the provider plugin to a local upstream and
compared method, path, headers (but the host's own) and body with master's, byte for byte; plus the host's
User-Agent case and a model without structured output refused in master's words.

`ProviderRequestsSuite` builds its requests in code (two tools, one without a `type`; a typed answer with `$defs`; a
described one) and checks each first request against what the provider's API requires:

| rule | Anthropic Messages | OpenAI-compatible chat completions |
|---|---|---|
| path and method | `POST <base>/v1/messages`, a trailing slash in the base kept out | `POST <base>/chat/completions`, likewise |
| headers | `anthropic-version: 2023-06-01`, `x-api-key`, `content-type: application/json` | `Authorization: Bearer <key>` (`Bearer none` for a keyless local server), `Content-Type: application/json` |
| model and limit | `model`, `max_tokens` as asked | `model`, `max_completion_tokens` as asked |
| top-level fields | only `model`, `messages`, `system`, `max_tokens`, `tools`, `output_config` | only `model`, `messages`, `max_completion_tokens`, `tools`, `response_format` |
| roles | `system` a string; one `user` message of `text` blocks | a `system` message, then the `user` message |
| tools | `name`, `description`, `input_schema` typed `object` with `properties` | `type: function`; strict: `strict: true`, every object closed and requiring all its properties; not strict: the tool's own parameters, no `strict` |
| answer | `output_config.format` `json_schema`, every object closed; none without a schema | `response_format` `json_schema`, a valid `name`, `strict: true`, the description when given, every object closed and requiring all its properties; none without a schema |

The host's User-Agent case stays; the refusal of a model without structured output now names the model and sends
nothing (the wording is not master's claim to keep).

| # | mutation | before: caught by | now caught by |
|---|---|---|---|
| 130 | the Anthropic path loses an `s` | RecordedRequestsSuite | ProviderRequestsSuite |
| 131 | another `anthropic-version` | RecordedRequestsSuite | ProviderRequestsSuite |
| 132 | the key under `api-key` | RecordedRequestsSuite | ProviderRequestsSuite |
| 133 | `max_tokens` named `max_output_tokens` | RecordedRequestsSuite | ProviderRequestsSuite |
| 134 | the user role named `human` | RecordedRequestsSuite | ProviderRequestsSuite |
| 135 | a tool schema left without `type: object` | nothing (every recorded tool had one) | ProviderRequestsSuite |
| 136 | the Anthropic answer schema left open | RecordedRequestsSuite | ProviderRequestsSuite |
| 137 | the chat path `/completions` | RecordedRequestsSuite | ProviderRequestsSuite |
| 138 | the key under `Api-Key` | RecordedRequestsSuite | ProviderRequestsSuite |
| 139 | the system role named `developer` | RecordedRequestsSuite | ProviderRequestsSuite |
| 140 | strict tools keep their open schema | RecordedRequestsSuite | ProviderRequestsSuite |
| 141 | `strict` set on the wrong tools | RecordedRequestsSuite | ProviderRequestsSuite |
| 142 | the chat answer schema not made strict | RecordedRequestsSuite | ProviderRequestsSuite |
| 143 | `max_completion_tokens` named `max_tokens` | RecordedRequestsSuite | ProviderRequestsSuite |
| 144 | the answer's description dropped | RecordedRequestsSuite | ProviderRequestsSuite |
| 145 | the keyless placeholder without `Bearer` | RecordedRequestsSuite | ProviderRequestsSuite |

`traffic.txt` (135 KB) had no other reader and went, with `AiKit.text`. The recorded scenarios that differ only in the
upstream's answer (error statuses, malformed bodies, timeouts) are not re-sent: their first request is one of the
seven shapes above, and reading the answers is `AnswerReadingSuite`'s and `AiTrafficSuite`'s.
Time: mean 1.7 s over 28 pre-push runs (worst 8.8 s) → 0.6 s.

### 2.43 Generated basemap archives — `NaturalEarthOracleSuite`, `SeaFloorOracleSuite`, `RangeExtractOracleSuite`, `BasemapTreeOracleSuite` (converted)

What they did (util-basemap): generated the labels archive from ten synthetic features, the ETOPO1 and GEBCO
archives from synthetic PNGs and a grid, five range extracts from two synthetic inputs, and the combined workload's
whole tree (four layers, two focus archives, five demanded tiles, a removal), and compared every byte with what the
pinned master service wrote, plus the extracts' recorded range requests and the tree's job descriptions.

Now `NaturalEarthPipelineSuite`, `SeaFloorPipelineSuite`, `RangeExtractSuite` and `BasemapTreeSuite`, the same inputs,
reading each archive back through `ArchiveTiles` (every addressed tile, the header, the metadata):

| law | |
|---|---|
| the labels archive serves exactly the tiles `NaturalEarthTiles.generate` makes from the labels `NaturalEarth.parse` reads inside the region (with its margin), to the source's maximum zoom; records source, normalised bbox, fetch time and credit; deterministic | NaturalEarthPipelineSuite |
| ETOPO1 serves exactly the answered template PNGs as sent and leaves the 404 out; GEBCO serves one 256×256 PNG for each tile its region touches (edges included) and no other; both record region and fetch time, the status credits the source fetched from; deterministic | SeaFloorPipelineSuite |
| an extract serves exactly the input's tiles inside its window (a focus starts at its minimum zoom), terrain as sent, vector with the dropped layers gone and trimmed tiles that become empty left out, `keep-all` untouched; records its credit, `keepAll` and `drop`; numeric world bounds extract what the world does | RangeExtractSuite |
| tile data comes in one range from the first needed content to the end of the last, across the 257-byte gap | RangeExtractSuite |
| the combined workload's descriptions; its tree holds exactly the expected paths (no Crete after its removal); each archive's tile type, zooms and credit; terrain and focus tiles as the input's; sea-floor tiles as answered, never the 404 column; the demanded tiles cached as the input's (vector ones dropped as configured); each remote head the input's first 16 KiB, each remote record its URL (the newest listed build), size and ETag; the in-memory and mounted stores write the same tree | BasemapTreeSuite |

| # | mutation | caught by |
|---|---|---|
| 146 | labels generated to zoom 0 only (`HttpBasemapFetch.physicalNames`) | NaturalEarthPipelineSuite |
| 147 | the labels archive records the epoch as its fetch time | NaturalEarthPipelineSuite |
| 148 | range coalescing never crosses a gap (`PmTilesExtract.coalesce`) | RangeExtractSuite |
| 149 | the extract's recorded policy inverts `keepAll` | RangeExtractSuite (after adding the policy law; first only BasemapTreeSuite); lowering the overfetch to 0 is masked by the 64 KiB floor and caught by nothing, as it changes nothing |
| 150 | the demand cache's remote record loses its ETag (`DemandArchiveCache`) | BasemapTreeSuite |

Known weakness, recorded: the vector input's only layer is `physical`, so the trimmed extracts are empty and the
numeric-bounds law compares two empty sets; a crafted input with a second layer would make both laws bite.
Deleted: master's generated archives and request lists, the combined tree's recorded files, trees, manifests and job
descriptions, the three READMEs that described them (the range-extract README now describes the inputs and the
contract fixture) and the generators `MakeNaturalEarthFixtures.py`, `MakeSeaFloorFixtures.py`,
`MakeBasemapTreeFixtures.py`. `MakeRangeExtractFixtures.py` stays for the service contract's `contract.pmtiles`; it
still knows the five retired cases. ADR 0055's fixture paragraph is updated.
Time: 1.1 + 0.1 + 0.1 + 0.4 s mean → about 2.2 + 0.8 + 1.2 + 0.4 s locally (the tree suite now runs both stores in one
case).

### 2.44 Range-extract inputs in code, the contract's master extract (follow-up to §2.43)

`RangeExtractSuite` now builds its two inputs in code (three adjacent zoom-3 tile IDs, two equal contents across a
257-byte gap, an alias, data at 16 KiB); the vector tile is encoded with `Mvt` and carries a `physical` label and a
`rivers` line, so dropping `physical` leaves a non-empty tile. The window law now also requires every trimmed tile to
survive and to differ from the input's, and the numeric-bounds law compares non-empty tile sets — §2.43's recorded
weakness is gone. `BasemapServiceContract`'s fetch case compared the stored layer with master's `contract.pmtiles`;
it now reads the archive back and requires the input's two tiles, its zooms, the MVT type and the configured credit.

| # | mutation | caught by |
|---|---|---|
| 151 | a trimmed extract writes every tile empty (`HttpBasemapFetch`'s cut step), so all are left out | RangeExtractSuite (vector-trim, vector-numeric, the numeric-bounds law); with §2.43's input, whose trimmed tiles were empty anyway, nothing |
| 152 | an extract of an archive without metadata loses the added credit (`HttpBasemapFetch.metadata`) | InMemoryBasemapServiceSuite, MountedBasemapServiceSuite |

Deleted: `range-extract/` whole (the two inputs, `contract.pmtiles`, `contract-input.pmtiles`,
`contract.requests.tsv`, `cache-tree.tsv`, the README), `tools/refactor/MakeRangeExtractFixtures.py`, and the two
copiers of already deleted basemap oracles, `CopyJobKindOracle.py` and `CopyBasemapDataOracles.py`. ADR 0062's
evidence section says the byte comparisons are retired. Time: unchanged (0.3–0.7 s).

### 2.45 Media collection imports — `OwnImportOracleContract`, `BuiltinImportOracleContract` (converted, now `OwnImportContract`, `BuiltinImportContract`)

What they did (four suites, both twins): ran the `zq-own` test plugin's preview, place, event and refresh imports and
its searched preview and apply, and the ten builtin collections' 11 previews and 11 imports over the recorded upstream
inputs, and compared every import report, the formatted request trace and the stored picture, link and checkpoint
rows with master's (`oracle/media/imports.txt`; on Postgres also every stored column through `ImportRows`).

Now, on the same fixtures and both twins:

| law | |
|---|---|
| a preview reports a dry run, stores, links and checks nothing, downloads no picture and leaves its target pending | both contracts |
| a builtin preview predicts its import: the same targets, items, statements, files, licence, role and rejection tallies, failures, revocations and samples | BuiltinImportContract (11 pairs) |
| an import reports as stored and linked exactly the pictures it inserted and the links they got; every link is to the asked target, ranked 0…n−1 once; the target leaves the pending selection and its checkpoint counts what was stored | both |
| a stored picture's bytes are what the upstream served (its digest checked), its thumbnail served or converted, its licence one the report counts as allowed; a place's picture takes the place's point and period, an event's none | both |
| Own: one batch request, then a download for each newly stored picture and none on refresh; licence and role tallies each sum to the files; the refresh updates exactly the retained pictures | OwnImportContract |
| Postgres rows: every stored digest matches its bytes, no link without its picture, no semantic link | `ImportRows.intact` |

| # | mutation | caught by |
|---|---|---|
| 153 | the importer stops consulting the licence policy (`MediaImporter`) | both contracts, both twins (a disallowed licence stored; Builtin also through the rank law) |
| 154 | already known pictures are prepared again (`CollectionImport`'s fresh filter) | nothing: no scenario imports a known picture outside a refresh, which prepares them anyway; behaviour-neutral here |
| 155 | museum-rule links all get rank 0 (`CollectionImport`) | BuiltinImportContract (cleveland, two pictures) |
| 156 | an imported picture loses its target's point (`PictureService`) | both contracts |
| 157 | the report counts inserted pictures as updated (`ImportReports`) | both contracts |

`MediaTraceFixture.section`/`trace` and `BuiltinMediaFixture.sections` are gone; `ImportRows.own`/`builtins` became
`intact`. `imports.txt` stays: `ImportReportsSuite` (report codec and Markdown), `OpenLibraryOracle` (the covers
sequence in `AssetServiceContract`), `ImportRows.ofProviders` (its rows), `ImportsSurfaceContract` and
`RegisteredMediaContract` (one refusal each) still read it — the next media candidates. Time: 5.3 s mean (four
suites) → about 8.3 s locally, mostly the two Postgres scratch databases.

### 2.46 Recorded merge-plan scenarios — `MergePlanOracleSuite` (converted, now `MergePlanScenariosSuite`)

What it did: planned 16 scenarios over `MergeOracleFixture`'s frames (the main fixture with its answers, refusals and
edition policies; the findings family with near duplicates; the score's edge cases) and compared each whole rendered
plan — hash, plan JSON, rows, every apply effect, the tally and the final lines — with `merge/plans.txt` (24 602
lines, 304 ledger steps).

Now, on the same frames and scenarios:

| law | |
|---|---|
| replanning the same request gives the same hash, rows, effects, tally and final lines | every scenario |
| a row's (kind, bundle identity) appears once | every scenario |
| a valid answer becomes its question's decision and is used; the scenarios that mix in a citekey taken in the bundle (1) or stale gate answers after editions separate (3) refuse exactly those | 14 scenarios |
| a wholly refused answer set (an invalid citekey, a bad map and a stale id; a citekey taken here and a map to another source's citekey) names one error per answer, uses none, and plans exactly the unanswered plan, hash included | 2 scenarios |
| the hash identifies the plan: across the 16 plans equal plans share a hash and different plans never do; answering or choosing an edition policy changes it; a different answer to one question (the notes kept here instead of joined) changes the plan and its hash | |

| # | mutation | caught by |
|---|---|---|
| 158 | the plan hash leaves out the questions' decisions (`MergePlanner.Hash.of`) | nothing: every decision in these scenarios also changes a row revision, rename, fold or match the hash covers; masked here |
| 159 | a stale answer is dropped without an error (`PlanQuestions`) | MergePlanScenariosSuite (the score's gate-both scenario; and the wholly refused one once it counts its errors) |
| 160 | an answer the planner found invalid (a taken citekey) is accepted (`PlanQuestions`) | MergePlanScenariosSuite (every case: the fixture refuses the plan outright) |

Ledger: the 304 `merge/plans.txt` steps are `retired` (ids in `.claude/notes/oracle-retire-merge-plans-ids.txt`);
`DataOracleSuite` no longer credits the planner replay and counts 166 `same` and 849 `retired`. `merge/plans.txt`
stays as the ledger's recorded answer (the integrity test checks every answer file's digest). Time: 1.3 s mean → about
2.8 s locally (each scenario is planned twice).

### 2.47 A source's findings on master's library — `FindingOracleSuite` (retired, folded into `MasterLibraryLoadSuite`)

What it did (library infra): loaded master's resolved library dump and compared one source's three findings, field by
field and in order, with master's answer typed into the suite. The order and the field round trip are already
`FindingServiceContract`'s on both twins; what master's data adds is that its stored rows read as master meant them.
`MasterLibraryLoadSuite` now states that for both dumps: every findings row reads into the model (none malformed),
and every dated finding reads with its stored id and claim, its period starting at the range's lower bound and ending
at its upper bound − 1, in id order.

| # | mutation | caught by |
|---|---|---|
| 161 | a stored period's end is read as the exclusive upper bound (`PeriodDb.period`) | MasterLibraryLoadSuite (both dumps); PostgresFindingServiceSuite (four contract cases) |

Time: 0.3 s mean → none (the load suite already restores both dumps).

### 2.48 The source page's fragments — `PagesOracleSuite` (converted, now `SourcePageSuite`)

What it did (library surface): rendered the source page's pieces (chips, statuses, confidences, identifiers, short
citations, dangling links, findings, match navigation, toggles) and the whole page three ways (text shown, hidden,
missing), and compared each with master's markup in `oracle/pages/pages.txt` after stripping the styling hooks
master lacked.

Now `SourcePageSuite` states the rules on the same inputs: chips appear once per trimmed value in first-seen order,
carry the escaped stored value and a percent-encoded link, and show underscores as spaces; each status and confidence
has one badge whose class, title and word agree, all distinct (each confidence its own icon); a DOI is a resolver link,
else the citekey; the short citation is surname and year, else the title; dangling labels, claims, titles and venues
are escaped; a finding leads with its claim, confidence before place and significance; match navigation is empty
without a match and counts and links otherwise; the toggles link to the full text or back keeping the form-encoded
search; the whole page orders heading, findings and text, resolves wikilinks to sources and marks unknown ones,
rewrites figure paths to the source's assets, renders tables and escapes link URLs; a hidden text offers the full text,
a missing one shows none. The search-highlighting case is unchanged.

| # | mutation | caught by |
|---|---|---|
| 162 | chips no longer drop repeated values (`SourcePage.Chip`) | SourcePageSuite (chips) |
| 163 | hiding the full text drops the search (`SourcePage.toggle`) | SourcePageSuite (toggles) |

The library surface's copy of `pages.txt` is deleted; the server's copy stays for `ArticleRenderSuite` (the article
page's fragments), the next candidate. Time: 0.2 s → 0.3 s.

### 2.49 The AI traffic suite's inputs in code (follow-up to §2.14)

`AiTrafficSuite`'s assertions were already outcomes and wire laws (§2.14, §2.42); the recorded transcript
`traffic/ai.txt` only supplied what the scenarios offer the providers: the two tools (`search`, `facets`) with their
descriptions and input schemas, and the four answer schemas (the classification, the probe, the ping, the findings).
They are now literals in `AiTrafficSuite.Inputs`, taken unchanged from the transcript's first requests, and the
transcript is deleted (no other reader). No law changed, so no mutation is recorded; the suite passes unchanged.
Time: unchanged (5.5 s locally).

### 2.50 Why `MasterArchiveImportSuite` is slow on the queue

The last 22 pre-push runs took 21–118 s for the suite (mean about 49 s); locally it took 31.5 s before this change,
not the 20 s §2.9 measured — the suite has grown to seven cases since. Every import built a whole `TestComposition`
(the server's object graph) only to reach its merge handlers: 32 compositions per run, 26 of them in the per-owner
case. That is CPU-bound work, and on the queue it competes with the other forked DB groups, which explains most of the
spread. The suite now builds one composition per fixture (`importing`) and passes its import handler down; the
assertions are unchanged. Locally 31.5 s → 21.5 s. What remains is inherent to the claim: 13 master archives and a
mixed one imported into scratch databases, each import followed by whole-database snapshots (`TestDatabase.contents`)
to prove no row is lost and a repeat changes nothing. The suite stays until cut-over.

### 2.51 The catalogue merge apply — `CatalogueMergeApplySuite` (new)

M8 §73 made the catalogue writer apply the planner's anchor and tombstone effects (`CatalogueImports` re-anchors kept
attestations and removes dropped ones with their tombstone, `IdentityImports` buries the effect tombstones), but no
lasting test drove them through a whole apply since `CatalogueReplaySuite` was retired (§2.7), so master's three S9
steps on it (`# applied`, `## attestations 6 rows`, `## tombstones 5 rows`) stayed `notYet`.

`CatalogueMergeApplySuite` builds two Postgres worlds: work writes a source, two places and two events and an
attestation; home imports it whole; then work deletes a place and an event, each side adds a place and an event of
its own, and both add two sources that pair by DOI (pair A, pair B) with different bodies, home attesting a quote both
bodies share and one only its body has on pair A, work the same on pair B. The plan is answered with the bundle's body
for pair A, home's for pair B, and `drop` for the two unanchored attestations; it is applied through `MergeApply`. Laws
on the rows read before and after:

| law | |
|---|---|
| the apply is applied, its replan has no changes; the tally counts two re-anchored and two dropped attestations | |
| home's places and events are both sides' less what work deleted; the deleted uids are tombstoned at home with their kind | |
| place and event `inserted`/`deleted` counts equal the arrivals and the deletions; attestation `inserted` equals the arrivals | |
| each paired source keeps the chosen body | |
| an attestation of either side on a paired source is at home iff its quote is in the kept body, under home's citekey, its `char_start..char_end` locating the quote in that body; otherwise it is absent and its uid tombstoned as an attestation | every attestation |
| one attestation of each side actually moved, one of each side is gone; every other attestation is unchanged | |

Ledger: the three steps are `retired` (`RetireM8Ledger.py --not-yet`, a new flag for steps no replay ever matched;
ids in `.claude/notes/oracle-retire-catalogue-apply-ids.txt`); `DataOracleSuite` counts 166 `same` and 852 `retired`.

| # | mutation | caught by |
|---|---|---|
| 164 | the writer skips the kept attestations' re-anchoring (`CatalogueImports`, `anchored` empty) | CatalogueMergeApplySuite (the kept one has no position in the kept body) |
| 165 | the writer keeps the dropped local attestations (`CatalogueImports`, `unanchored` empty) | CatalogueMergeApplySuite (a dropped attestation is still at home) |
| 166 | the effect tombstones are not buried (`IdentityImports`, `dropped` empty) | CatalogueMergeApplySuite (the replan sees the dropped incoming attestation again) |

Time: about 8–16 s (two scratch databases and one apply).

### 2.52 The in-memory catalogue twins bury local deletions and follow an imported rename

On PostgreSQL the schema's triggers tombstone a deleted event and a deleted local place (outside an import), and
`PostgresEventExchange.imported` moves an event whose uid arrives under a new id (the row, its evidence, its alias).
The in-memory twins did neither. Now `EventService.InMemory` and `PlaceService.InMemory` take the identity exchange
(`identities`) and bury a local deletion (an event's delete, a local place's remove or merge) with the record's uid,
kind and origin (`Carried.Site.buried`); `EventExchange.InMemory.imported` follows a rename first, through the rename
the service already did (`EventService.renamed`, now on the companion). Two contract cases in
`CatalogueContributionSuite`, run on both twins: a removed place, a merged one and a deleted event leave exactly their
three tombstones; an imported event under a new id keeps its uid, takes its attestation along and leaves an alias.

| # | mutation | caught by |
|---|---|---|
| 167 | the in-memory event delete buries nothing | CatalogueContributionSuite (memory: the burial case) |
| 168 | the in-memory event import does not follow a rename | CatalogueContributionSuite (memory: the rename case) |
| 169 | the in-memory place remove/merge buries nothing | CatalogueContributionSuite (memory: the burial case) |

### 2.53 A restore drops the cached storage figures

The composition's restore recovery (`Maintenance.Recovery`, given to the maintenance service) is now a named member,
`Composition.maintenanceRecovery`. `MaintenanceWiringSuite` warms the composition's storage cache through the storage
controllers' refresh, runs the recovery's `invalidate` inside a real quiet database window, and checks that it reports
no problems and leaves the cache cold. `MaintenanceContractSuite` already proves that every restore that replaces rows
calls `invalidate` once and a refused one never; together they cover restore → cache.

| # | mutation | caught by |
|---|---|---|
| 170 | the recovery no longer invalidates the storage cache (`Composition`) | MaintenanceWiringSuite |

### 2.54 The last readers of the media import, cover and page answers — `oracle/media/imports.txt`, `covers.txt`, `oracle/pages/pages.txt` (deleted)

What still read them (§2.45, §2.48) and what replaces each:

| reader | what it compared | now |
|---|---|---|
| `ImportReportsSuite` | master's 28 import reports decode and round trip; the Commons dry run's Markdown | a dry Commons report and a stored museum report, written in the suite, round trip under every provider; their Markdown shows the mode, every licence row with its verdict, every refusal, revocation and failure, and the stored line; the Commons wording case keeps its literal expectation over the in-code report |
| `OpenLibraryOracle` (AssetServiceContract, both twins), now `OpenLibraryCovers` | the four cover reports, the request trace and the stored rows with master's | the same four runs; each report is the expected one written in code (a preview lists both candidates and stores and asks nothing; a found cover is one line; a 404 is one `no cover` skip; a named ISBN wins); each run asks the large then the medium cover of its ISBN only; a stored cover has the key, name, MIME, page and image of its ISBN, the bytes and thumbnail digest of what the large and medium answers served, the Open Library credit and one cover link; the checkpoints count what was found |
| `ImportRows.ofProviders` (PostgresAssetServiceSuite) | every Open Library asset, link and checkpoint column with master's rows | `ImportRows.intact`: every stored digest matches its bytes, no display link without its picture, no semantic link |
| `CoverReportsSuite` | the Calibre skip categories with master's | the two named categories, one each, written in the suite |
| `ImportsSurfaceContract`, `RegisteredMediaContract` | one refusal text each | the bulk refusal is `BulkApply` and names the job endpoint; the unknown-provider refusal is `Unknown(asked, available)` with `available` the ordered, distinct catalogue (builtins and both plugins), and its text names the asked provider and that list |
| `ArticleRenderSuite` (server views) | the article page (two variants), the review line and history with master's markup | the page orders heading, metadata, notice, prose, backlinks and footer and escapes every value; citations are numbered once per source in first-appearance order (aliases folded), the footer follows that numbering with bylines, titles, status badges and identifiers, and a missing cited source is marked; with nothing cited the footer comes from the prose and the trailing Sources list stays; the review history lists each round and finding with its outcome; a goal links with its stage badge |

The three answer files and `PageCapture` (master's page chrome adapter) are deleted; no reader is left
(`answer-provenance.json` and `master-run-provenance.json` still list them as provenance, as they list the earlier
deleted `licences.txt`; only `scripts/dev/media-oracle-answers.py` reads those).

The server suites were not run locally: since 2026-12-23 sbt is capped at a 4 GB heap machine-wide and `server/Test`
does not compile in it, so these conversions are verified by the pre-push queue. The mutations are planned and are
still to run (on a machine where `server/Test` compiles):

| # | mutation | expected to be caught by |
|---|---|---|
| 171 | the import Markdown shows an allowed licence as **no** (`MediaImport.markdown`) | ImportReportsSuite — to run |
| 172 | the article page numbers citations by citekey instead of first appearance (`ArticleLinks.numbering`) | ArticleRenderSuite — to run |
| 173 | the cover thumbnail is fetched at the large size (`CoverFiles.Remote`) | AssetServiceContract's Open Library case, both twins — to run |
| 174 | the unknown-provider refusal lists only the registered plugins (`RegisteredMedia.describe`) | RegisteredMediaContract, both twins — to run |

## 3. Inventory

`rewrite/m12/oracle-inventory.tsv` is regenerated with `python3 tools/refactor/OracleRetirement.py --write` in each
retiring commit; the first regeneration also picked up drift on `next` since the inventory was written (the web
fixtures now stored uncompressed, the ai-cli suites). `oracle-coverage.json` is empty (`{}`): no entries to remove.

## 4. Order

The media replays come first as a family although `DataMergePlanReplaySuite` (45.8 s) outweighs the rest of them:
they share one seeded composition (`MediaReadRoutesSuite`'s scenario) and one 15 MB oracle directory
(`oracle/media/http/`), deleted with its last reader (§2.8).

`DataMergePlanReplaySuite` (§2.5), `ResearchOracleReplaySuite` and `ServedToolReplaySuite` (§2.6),
`CatalogueReplaySuite` (§2.7) and `MediaContributionSuite` (§2.8) followed. Next: `BundleImportReplaySuite`,
`CatalogueOracleSuite`, `LibraryOracleSuite`, `AcquireWorkflowReplaySuite`, `AiTrafficSuite`.

## 5. Capabilities covered

The cut-over bar (owner, 2026-12-22) is functional parity: every master capability exists or has its agreed
replacement, no data is lost, and research in flight continues. Exact answers, tool names, CLI commands and REST
formats are not part of it. A replay is retired once the capabilities it exercised are covered by functional, law or
contract tests; this table is the list M12 reads.

| retired replay | capability | covered by |
|---|---|---|
| MediaOracleReadSuite | list, page, filter and facet stored pictures | MediaReadRoutesSuite; AssetServiceContract (both twins) |
| MediaOracleReadSuite | read one picture, its file and thumbnail; refuse unknown ones | MediaReadRoutesSuite |
| MediaOracleReadSuite | locate pictures in space and time; picture map tiles | MediaReadRoutesSuite; CapturedTileOrderSuite; MapTileServiceContract |
| MediaOracleReadSuite | a source's figures, their details and original bytes | MediaReadRoutesSuite; AssetServiceContract |
| MediaOracleReadSuite | IIIF image service (info, region, size, format) | MediaReadRoutesSuite; IiifHttpSuite |
| MediaOracleReadSuite | picture bookmarks | MediaReadRoutesSuite; AssetLinkRoutesSuite; AssetLinkServiceContract |
| MediaLinkOracleSuite | create, list and delete semantic picture links (REST and MCP), with refusals | AssetLinkRoutesSuite; AssetLinkServiceContract; PostgresAssetLinkServiceSuite (frame law); MediaReadRoutesSuite (MCP) |
| MediaCardReplaySuite | a source card's illustration (cover or figure) | MediaReadRoutesSuite; CardServiceContract |
| MediaCardReplaySuite | place and event cards' pictures | CardServiceContract; link frame law (semantic links never reach cards) |
| MediaOracleWriteSuite | upload and patch source figures, with refusals and no data loss | MediaWriteRoutesSuite; AssetServiceContract |
| MediaCoverReplaySuite | upload a Calibre cover; run cover and illustration selection | MediaWriteRoutesSuite; AssetServiceContract (cover runs, previews, checkpoints) |
| MediaLicenceReplaySuite | fill blank figure licences from the source | MediaWriteRoutesSuite; AssetServiceContract |
| DataMergePlanReplaySuite | export a whole and a since bundle; import it into another instance | DataMergeLawSuite; BundleContractSuite; ImportedBundlesContractSuite |
| DataMergePlanReplaySuite | back up and restore without losing a row | DataMergeLawSuite |
| DataMergePlanReplaySuite | plan a merge, answer its questions, apply it as a job, read its history and ledger | DataMergeLawSuite; MergeApplyContractSuite; MergePlannerContractSuite; per-kind planning contracts |
| DataMergePlanReplaySuite | refuse a merge over a concurrent edit without writing | DataMergeLawSuite; per-owner compare-and-set contracts (§2.5) |
| DataMergePlanReplaySuite | export source and article notes after renames | DataMergeLawSuite; NoteRoundTripSuite |
| DataMergePlanReplaySuite | lint and safe fixes on imported data | DataMergeLawSuite (runs); the lint rules' own suites |
| CatalogueReplaySuite | catalogue records in bundles: export, plan, apply, removal | §2.7 |
| MediaContributionSuite | media in bundles: paged figures and links, bounded blobs, since-scopes, folds of a paired source, provider pictures left out, the media-licence check | §2.8 |
| AssetServiceContract's Calibre sequence (`CalibreOracle`) | a Calibre cover batch | AssetServiceContract's Calibre cases (both twins), now with the walk order |
| BundleImportReplaySuite (answer comparisons) | import master's existing bundles once, without losing a row | MasterArchiveImportSuite (§2.9) |
| CatalogueOracleSuite | places, periods, events, evidence, passages, histogram and map reads and tools; the hand-curated catalogue writes; the gazetteer | §2.11 |
| LibraryOracleSuite (read answers) | a source's contents, slice, passages, citekeys, aliases; neighbors, graph, contradictions | SourceServiceContract; CitationServiceContract; LibraryHandlersSuite; master's dumps still load (MasterLibraryLoadSuite) |
| AcquireWorkflowReplaySuite | the acquire list, the legal-copy re-check, the goal's candidate sweep within the upstream budgets, their MCP tools | AcquireWorkflowSuite (§2.13); CandidateServiceContract; UpstreamQuotaServiceContract; RecheckManagementSuite |
| AiTrafficSuite (transcript comparison) | the HTTP AI providers' tool loops and every upstream failure | AiTrafficSuite's functional cases (§2.14); ProviderRequestsSuite (§2.42); AnswerReadingSuite; ToolLoopSuite |
| PR #682's S8 import replays (not merged) | import each owner's master archives whole and since, repeat-safe | MasterArchiveImportSuite (§2.10); CarriedSourceContractSuite; ImportCompositionSuite; PlanMergeSuite |
| ResearchOracleReplaySuite, ServedToolReplaySuite | every research article capability (list, read, coverage, write, patch, versions, rename/delete, review, drafts, lint/repair, note export/import, pages) | the table in §2.6 |
| DataReplaySuite | the periods seed and a later import keeping its presets | PeriodsHandlersSuite; PeriodServiceContract (§2.15) |
| ResearchApplyReplaySuite | articles, versions and aliases in whole and since bundles, into an empty collection and through a merge | ArticleExchangeContract; ResearchContributionSuite; DataMergeLawSuite (§2.16) |
| LibraryOracleReplaySuite | every library read over REST and MCP | SourceServiceContract; CitationServiceContract; the search contract; LibraryHandlersSuite; SearchControllersSuite (§2.19) |
| LibraryWrittenReplaySuite | source puts, their edges and refusals | SourceServiceContract; LibraryHandlersSuite; McpSuite (§2.20) |
| LibraryFormatReplaySuite (answer comparison) | the strict gate, formatting issues, lint and lint/fix | SourceFormattingSuite (§2.21) |
| LibraryReferrersReplaySuite | rename and delete a source with every referrer following | the referrer suites; RenameSuite; LibraryHandlersSuite (§2.22) |
| LibraryLintReplaySuite | the library's lint rules, safe and named fixes | CheckServiceContract; FindingCheckServiceContract; LintServiceSuite; LintControllersSuite (§2.23) |
| OcrReplaySuite (answer comparison) | re-OCR an upload keeping its enrichment | ReocrSuite (§2.24) |
| RestoreReplaySuite (answer comparison) | restore a backup into another database without losing a row; usable afterwards | RestoreRoundTripSuite (§2.17); StoredRestoreSuite; MaintenanceContractSuite |
| IngestReplaySuite (answer comparison) | upload a document (raw or multipart), refuse duplicates unless forced, fulfil an acquire item, serve and keep the original | UploadIngestSuite (§2.25); IngestSuite; OriginalsSuite |
| IdentifierIngestReplaySuite (answer comparison) | ingest by DOI, arXiv id or citekey through the legal fetch chain, with licences, edges, drop-ins, browser items, OCR and MCP `ingest_doi` | IdentifierIngestSuite (§2.25); AcquiringSuite; ChainFetchingSuite |
| AcquireOracleReplaySuite | add, close and remove acquire items | AcquireWorkflowSuite (§2.26); WorklistServiceContract |
| MediaApplyReplaySuite (row comparison) | merge diverged media (figures, renamed collisions, links, deletions) through the apply job | MediaMergeApplySuite (§2.27); MediaCarriedContractSuite; AssetPlanSuite; DataMergeLawSuite |
| LibraryApplyReplaySuite (answer and row comparison) | merge a diverged library (folded works, answered fields, a renamed collision, findings, references, deletions, aliases, work list items) through the apply job, with its history | LibraryMergeApplySuite (§2.29); DataMergeLawSuite; LibraryContributionSuite |
| LibraryDomainPlanSuite (plan and resolution file comparison) | plan a library merge on both twins, answer it, write and read its resolution file, without writing | LibraryMergePlanSuite (§2.30); MergeSessionContractSuite; YamlResolutionSuite |
| MergeResolutionReplaySuite | keep a merge session's selection; read a resolution file | MergeSessionContractSuite; SessionContractSuite; YamlResolutionSuite; LibraryMergePlanSuite (§2.31) |
| AutomationOperationsReplaySuite | create, read, patch and delete goals; add, list, close and delete queue items; keep agent-state documents; their refusals | AutomationOperationsRoutesSuite (§2.32); GoalServiceContract; QueueServiceContract; AgentStateServiceContract |
| CollectionsReplaySuite | list collections; search, audit and list gaps of the Calibre library; sync and push; archive.org search, info and import (lending-only refused), over REST and MCP | CollectionsRoutesSuite (§2.33); LocalCollectionsSuite |
| LibraryImportReplaySuite | import a new source note with findings and wikilinks; refuse one without frontmatter | NoteRoundTripSuite (§2.34) |
| DataTreeReplaySuite | the files a served run keeps: settings and backup, log, originals, acquire spool | DataTreeSuite (§2.35); DataOwnershipSuite |
| BackupOracleSuite | back up, keep the newest, list and download dumps | BackupRetentionSuite (§2.36); MaintenanceContractSuite |
| PeriodsOracleSuite | seed and import periods; list, search and read them over REST and MCP | PeriodsRoutesSuite (§2.37); PeriodServiceContract; PeriodSearchSuite; PeriodoDatasetSuite |
| MediaLicencesOracleSuite | classify licences, judge collections by allowlists, take stated attributions | MediaLicencesSuite (§2.38); LicenceSuite; LicenceConfigSuite; LicencePolicySuite |
| BasemapCreditsOracleSuite, BasemapMasterRoutesSuite | credit every dataset on every surface; the basemap endpoints | BasemapCreditsSuite; OpenApiContractSuite (§2.39) |
| BasemapOracleSuite | fetch, serve, remove, cancel, pause and resume a basemap layer | BasemapRoutesSuite (§2.40); the util-basemap range and service suites |
| BasemapStorageOracleSuite | report the basemap store and its caches in the storage page | BasemapStorageSuite (§2.40) |
| BasemapJobKindsOracleSuite | name every job kind and describe each job's subject | JobSubjectsSuite (§2.40); JobKindsSuite |
| NaturalEarthOracleSuite, SeaFloorOracleSuite, RangeExtractOracleSuite, BasemapTreeOracleSuite | generate the labels and sea-floor archives, extract ranges of remote archives, run the combined basemap workload with demand caches and removal | the §2.43 suites; NaturalEarthSuite; NaturalEarthTilesSuite; GebcoSeaFloorSuite; EtopoFetchSuite; BasemapServiceContract |
| RecordedRequestsSuite (byte comparison) | send each HTTP AI provider a request its API accepts (Anthropic, OpenAI, a local server; strict and open tools; typed answers) | ProviderRequestsSuite (§2.42); JsonSuite (the strict schema); AiTrafficSuite |
| DiscoveryReplaySuite | discover literature, look a work up, read a Wikipedia article's references, list and apply references and follow-ups, refresh the retraction mirror, assess and write a status, over REST and MCP | DiscoveryRoutesSuite (§2.41); DiscoveryHandlersSuite; DiscoveryMarkdownSuite |
| OwnImportOracleContract | preview, import and refresh a plugin's own picture collection; a searched collection with renditions | OwnImportContract on both twins (§2.45) |
| BuiltinImportOracleContract | preview and import each of the ten builtin picture collections, with licences, links, checkpoints and Commons categories | BuiltinImportContract on both twins (§2.45); the plugins/media parser suites |
| MergePlanOracleSuite | plan a merge with answers, refusals and edition policies; findings near duplicates; score gates | MergePlanScenariosSuite (§2.46); LibraryPlanningContractSuite; PlanQuestionsSuite; MergePlannerSuite |
| FindingOracleSuite | read master's findings with their periods | MasterLibraryLoadSuite (§2.47); FindingServiceContract |
| PagesOracleSuite | render a source's page and its fragments | SourcePageSuite (§2.48) |
| CatalogueReplaySuite (apply steps never matched) | merge a diverged catalogue: both sides' records, deletions, kept evidence re-anchored, lost evidence dropped and buried | CatalogueMergeApplySuite (§2.51); CatalogueContributionSuite's burial and rename cases on both twins (§2.52) |

## 6. CI wiring

None needed so far: the retired suites run inside `server/test`, and nothing names them in `.github/` or
`project/enforcement`.

## 7. Closing summary (2026-12-23)

Converted, reduced or retired: 55 replay suites in §2.1–§2.48 (two of them reduced to master-data loading laws, one
folded into another), with 162 recorded mutations (#1–#163, #112 unused; #154 and #158 recorded as masked); every
capability they exercised has its row in §5, held by functional, law or two-twin contract suites. §2.49 moved the AI
traffic suite's last recorded input into code, §2.50 made the master-archive import cheaper. §2.51 added the catalogue
merge apply's laws (retiring the last three catalogue S9 steps, which no replay had matched), §2.52 brought the
in-memory catalogue twins in line with PostgreSQL (local burials, an imported event rename), §2.53 proved a restore
clears the storage cache; mutations #164–#170, all caught.

**Time.** The heaviest replays, in twelve groups (MediaOracleRead, DataMergePlan, ResearchOracleReplay with ServedTool,
CatalogueReplay, MediaLinkOracle, CatalogueOracle, MediaCard, the three media writes, MediaContribution, LibraryOracle,
DataReplay, ResearchApply) took about 403 s of mean suite time per full run; their replacements take about 50 s
(§2.1–§2.16 time lines). The smaller ones roughly break even: the comparisons were cheap, and a converted suite that
asserts outcomes runs the same scenario. About 350 s of suite time per full run is saved, a little under six minutes
of CPU; the wall-clock saving in CI is smaller because the DB-backed suites run in parallel groups. The §2.43–§2.48
conversions cost a few seconds more than the comparisons did (about +5 s, mostly two Postgres scratch databases for
the media imports and replanning in the merge scenarios). `MasterArchiveImportSuite` (about 49 s mean on the queue)
no longer builds a composition per import: 31.5 s → 21.5 s locally (§2.50); the queue's figure should fall by more,
since that work was CPU-bound.

**What remains, and why** (the inventory's `replay-suite` rows and their readers):

| suite | mean s | reads | why it stays for now |
|---|---:|---|---|
| MasterArchiveImportSuite (reduced, §2.9, §2.50) | about 49 (queue), 21.5 locally | master's bundle archives | a data-survival law, not an answer comparison: master's existing archives import without losing a row. It holds until cut-over (the owner's bar: no data lost) |
| MasterLibraryLoadSuite (reduced, §2.12, §2.47) | 1.7 | master's library dumps | likewise: master's dumps, sources and findings still load as master meant them |
| ImportReportsSuite, `OpenLibraryOracle` in AssetServiceContract, `ImportRows.ofProviders`, ImportsSurfaceContract and RegisteredMediaContract (one refusal each) | small; within their suites | `oracle/media/imports.txt`, `covers.txt` | not replay suites, but the last readers of the media import answers (§2.45): a report codec sample, the Open Library covers sequence, stored rows and two refusal texts. The next media candidates |
| ArticleRenderSuite (server views) | small | the server's `oracle/pages/pages.txt` | the article page's fragments compared with master's markup, as §2.48 did for the source page; the next candidate |
| MediaTrafficSuite, RecordedAnswersSuite (plugins/media) | 2.3 together | recorded upstream answers of the media collections | recorded upstream fixtures rather than master answers (what Met, Cleveland, AIC, LoC answered); they test reading real upstream shapes and stay as fixtures unless a provider's answer is better written as a crafted one |
| DataOracleSuite, DataCaptureOracleSuite, AutomationCaptureSuite, OracleAnswerSuite | 4.7 together | the M8 ledger, the capture and its provenance, the answer helper | bookkeeping of the replays, not replays: they keep the ledger (166 `same`, 852 `retired`) and the capture honest, and go when the last ledger reader goes |

**Capability rows held by laws**: all of §5 (the 64 rows as of §2.51). None of them depends on a master answer any more,
except through `MasterArchiveImportSuite` and `MasterLibraryLoadSuite`, whose claim is that master's data survives.
