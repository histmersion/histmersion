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
| DataMergePlanReplaySuite | 45.8 | 147.2 | 3 | next |
| ResearchOracleReplaySuite | 42.2 | 171.9 | 454 | |
| CatalogueReplaySuite | 40.5 | 112.6 | 3 | |
| BundleImportReplaySuite | 18.5 | 112.3 | 2 | |
| CatalogueBundleReplaySuite | 18.5 | 32.1 | 3 | |
| MediaLinkOracleSuite | 16.8 | 80.9 | 3 | |
| CatalogueOracleSuite | 14.7 | 82.9 | 5 | |
| MediaCardReplaySuite | 11.9 | 56.4 | 6 | |
| LibraryOracleSuite | 10.0 | 43.0 | 7 | |
| MediaCoverReplaySuite | 9.7 | 48.4 | 2 | |
| ResearchBundleReplaySuite | 9.7 | 16.7 | 1 | |
| AcquireWorkflowReplaySuite | 9.3 | 36.2 | 1 | |
| MediaOracleWriteSuite | 7.4 | 47.2 | 1 | |
| DataReplaySuite | 7.4 | 32.0 | 4 | |
| ResearchApplyReplaySuite | 7.3 | 49.8 | 1 | |
| AiTrafficSuite | 6.6 | 23.6 | 4 | |
| RestoreReplaySuite | 6.4 | 45.1 | 1 | |
| every other replay (38 suites) | < 6.2 each, 62.4 together | | | |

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

Oracle files: `oracle/media/http/` stays; `MediaOracleWriteSuite`, `MediaCardReplaySuite`, `MediaLinkOracleSuite`,
`MediaCoverReplaySuite`, `MediaLicenceReplaySuite`, `ServedToolReplaySuite`, `IiifHttpSuite` (two setup requests) and
`MediaContributionSuite` still read it. `MediaReadRoutesSuite` borrows `CapturedTileOrder.decoded` (a protobuf reader)
and `LibraryOracleServer.bundled` (the bundled `reference.conf`); both move to lasting helpers when their files retire.

## 3. Inventory

`rewrite/m12/oracle-inventory.tsv` is regenerated with `python3 tools/refactor/OracleRetirement.py --write` in each
retiring commit; the first regeneration also picked up drift on `next` since the inventory was written (the web
fixtures now stored uncompressed, the ai-cli suites). `oracle-coverage.json` is empty (`{}`): no entries to remove.

## 4. CI wiring

None needed so far: the retired suites run inside `server/test`, and nothing names them in `.github/` or
`project/enforcement`.
