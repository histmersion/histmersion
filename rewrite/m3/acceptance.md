# M3 acceptance (started 2026-12-05, lane 1)

The M3 row of `../roadmap.md`, slice by slice as `plan.md` splits it: the evidence that a slice holds on `next`, what
is in flight, and what is missing and why.

## 1. Slices

| slice | state | evidence |
|---|---|---|
| S1 sources read model | in flight (this branch) | `library-model`: `Citekey` (master's rule), `Source` with `Source.Status` and `Source.Problem.Missing`, `Source.Repository`, `SourceService.get` (a former citekey reads the source under its current one) with `Implementation` and `InMemory` over `LibraryState`; `library-infra`: `SourceRow`, `PostgresSourceRepository`, `SourceTables.check`. `SourceServiceContract` on both twins (3 each), `SourceTablesSuite` (a good row read, one row per refusal counted with its reason); `library-infra` gets the test database (enforcement-only PR first) |
| S0 the oracle fixture | in flight (stacked on S1) | `scripts/dev/library-oracle-fixture.sh` with its master patch (`plan.md` §2, as built) wrote `fixture-crafted.sql` and `fixture-resolved.sql` (master `4bbd94b98`, 24 tables whose rows differ from a fresh migrate: sources, findings, finding_places, edges, unresolved_edges, source_chunks, places and their names/footprints/relations, articles and links, assets and links, attestations, events, datings, goals and links, queue items, jobs, the log, map changes, the instance; loaded with `session_replication_role = replica`, so no trigger fires), `names.tsv` and master's `sources.txt`, `citations.txt`, `search.txt` into `library-infra`'s test resources. `LibraryOracleSuite` (library-infra): both fixtures load into next's migrated schema and their 5 sources read through `SourceTables.check` with none refused; the answer files' steps are planned — citations: 13 replayed on `crafted`, 1 write, 8 replayed on `resolved`; sources: 44 replayed on `resolved`, the rest writes or reads after them (M4); search: all replayed on `resolved`; all three files `notYet` |
| S2 sources reads, part a: the body | in flight (stacked on S0) | `library-model`: `Body` (the chunks in order; `text` joined by a blank line, `toc` — each heading once at its first chunk with its characters counted as code points, as Postgres's `length` counts them —, `under` a heading prefix, ignoring case and the spaces around it; a source with no chunks reads its stored scan, `ocr_markdown`, as one chunk), `SourceService.body` (a former citekey reads the current one's), `LibraryState.bodies`; `library-infra`: `PostgresSourceRepository.body` over `source_chunks`. `BodySuite` (5), the contract on both twins (5 each), the scan fallback on Postgres, and on the S0 fixture alpha's contents equal master's `view?section=toc` answer (three headings, ord 0/1/2, 165/52/34 characters). One difference recorded: master matched a heading prefix with SQL `LIKE`, so a `%` or `_` the caller typed was a wildcard; next compares the prefix literally |
| S2, part b: slices, passages, citekeys, aliases | in flight (stacked on S2a) | `library-model`: `Body.Text.sliced` (from an offset, at most a length, in UTF-16 units as master's `offset`/`chars` count; the slice says where the next one starts and how much is left), `Passages` (master's `PassageFinder` rules: case- and accent-insensitive, master's Latin fold table and the OCR typography, a literal query's words across any white space, a pattern MULTILINE, passages widened to lines or words and merged, the heading of the chunk or the nearest Markdown heading line above; the caller's limit and context clamped by `Passages.Limits`, the settings record; a pattern still running when its time is up is refused, the time read from the service's injected `Clock` every 1,024 characters the matcher reads), `SourceService.passages`, `citekeys` (byte order, as master's `COLLATE "C"`), `aliases`, with `SourceService.Site` (clock, passage limits); `library-infra`: the repository's `citekeys` and `aliases`. `PassagesSuite` (18, master's cases), `BodySuite` (7), the contract on both twins (8 each), and on the S0 fixture: alpha's `offset=20&chars=60` slice, the passages `walls`, `sea peoples` (context 12, limit 1) and `Zq[a-z]+` (pattern), the citekeys and the aliases equal master's answers. The settings record is read from `limits.passages` when the wire lands |
| S2, a source's JSON | in flight (stacked on S7a and #314) | `GET /api/sources/{citekey}` (`body=false` leaves the scan out): `library-wire` `Source.Shown` (`source`, `findings`), `Source.Detail` (master's fields), `findings.Finding` (master's fields; no id, as master's answer has none); `SourceService.scan` (the stored `ocr_markdown`, under the current citekey) on both twins (`LibraryState.scans`; the in-memory body falls back to the scan as Postgres's does); `boundary-json` gains the `LocalDate` base codec (`NewtypeJsonLawSuite`); the composition gets `FindingService`. Tests: `SourceServiceContract` (scan, both twins), `LibraryHandlersSuite` (a former citekey, `body=false`, a missing source), `OracleAnswerSuite.without`; `LibraryOracleReplaySuite`: both GETs of alpha equal master's with `formatting` and `illustration` removed (the coordinator's decision: they come with checks, M4, and media, M7), the missing source equal in status. Counts: 21 same, 2 same without those fields, 4 status, 151 not yet |
| S2, the view | in flight (`m3-view`, stacked on `m3-library-markdown`) | `GET /api/sources/{citekey}/view` is the operation `get_source` (MCP `get_source`, CLI `get`; the coordinator's decision), the JSON one renamed `source` (REST and CLI). `library-model`: `View` (the sections; `View.planned`, master's rules for which part a request reads: the record, with the scan or a body slice as `fullText`, `offset`, `chars` and `heading` ask, or one section), `Body.read` (under a heading, from an offset, at most `chars` or the setting's cap), `Body.Text.cleaned` (master's scan shown: the boilerplate headings and the one repeating the title dropped, a picture's text folded), `ArticleMentions` (research's port, `none` until M5), `SourceService.read` and `mentions` (`Site` gains the cap, `histmersion.limits.full-text-chars`, and the port); `library-wire`: `View` and `LibraryMarkdown.view` (master's sections, slice footer, contents and mentions); the controller reads only what the planned part needs. Tests: `ViewSuite` (3), `BodySuite` (9), `LibraryMarkdownSuite` (8), `LibraryHandlersSuite` (12), `SourceServiceContract` on both twins (read, mentions), `LibraryConfigSuite` (4). Replay: all 13 `/view` GETs and the 5 `get_source` tool steps equal master's (12 and 4 byte for byte, the unknown section and the missing source refused alike): of 178 steps now 39 same, 2 without, 5 status, 6 reworded, 3 refused, 123 not yet. `McpContractSuite`: `get_source`'s arguments and description are master's. Not yet: the figure links of a scan (media, M7; migration.md §6) |
| S2, export | D21 decided (b); the export is next | `GET /api/sources/{citekey}/export` and MCP `export_source` answer the source's note: master's `SourceNote`, YAML front matter written by snakeyaml (`null` fields, block lists, its quoting) and the notes. D21's spike ran on the newest backup (`../STATUS.md`, §5 below): `kindlings-yaml-derivation` wrote none of master's 1,350 notes byte for byte, so snakeyaml 2.7 mapped by hand, in the boundary part `boundary-yaml`, which `library-infra` sees (`m3-note-yaml`, an enforcement-only PR of its own). The export itself is the next PR; its proof is the 1,350 notes master exported from the copy, compared byte for byte. The two replay steps stay `notYet` until then |
| S3 citations, the model and store | in flight (stacked on S2b) | `library-model` `domain.library.citations`: `Edge` (the kinds in their stored words' order, a kind's `stance`; `Edge.Unresolved`, the repository port), `Neighbor` (in before out, by kind, by the other's name; a listed source, an article by its title, or an unresolved name), `Cited` and `Cited.Graph` (depth as asked, else the setting, never past the deepest setting: master's literals 2 and 4 become `CitationService.Site`'s), `Contradiction` (each disagreeing edge from both sides; with no source asked, the disputed sources no such edge touches), `Articles` (the port research implements: an unresolved name that is an article's slug shows the article's title; `Articles.none` until M5), `CitationService` with `Implementation` and `InMemory` (a former citekey reads under the current one, through `SourceService.current`); `library-infra`: `PostgresEdgeRepository` over `edges`, `unresolved_edges` and `sources` (citekeys ordered `COLLATE "C"`, where master used the database's collation). `CitationServiceContract` on both twins (6 each); on S0's crafted fixture alpha's neighbors (six, in master's order and targets, the article's title from a port given master's), its graph (four nodes at master's depths, four links) and the contradictions (all, alpha's, `since=1995`) equal master's answers |
| S7, part a: a source's findings, model and store (lane 2) | in flight (stacked on #302) | `library-model` `domain.library.findings`: `Finding` (id, uid, citekey, claim, region, the point as a kernel `LatLon`, period, period name, tags, `Finding.Confidence` and `Finding.Significance` — master's words only: an unknown stored word is the column's problem, where master read an unknown confidence as none —, creator, created, updated, origin; the repository port), `FindingService.ofSource` (a former citekey reads the current source's findings; an unknown citekey is `Source.Problem.Missing`) with `Implementation` and `InMemory` over `LibraryState.findings`; `library-infra`: `FindingRow` (the stored words, a point needs both coordinates in range), `PostgresFindingRepository` (by id in byte order, `COLLATE "C"`, where master used the database's collation). `FindingServiceContract` on both twins (3 each), `FindingRowSuite` (2), a stored unknown confidence refused on Postgres, and on S0's resolved fixture alpha's three findings equal master's `GET /api/sources/zqalpha1990_tell` findings (`FindingOracleSuite`). Not yet: the data check of `findings` on a restored copy, the map feed, facets, histogram and aggregate (S7b) |
| S2/S3 on the wire: passages, citekeys, aliases, neighbors, graph, contradictions | in flight (stacked on #280) | `library-wire` `LibraryOperations` (six operations, master's paths), the records under `api.library.{sources,citations}`, `api.kernel.creator.Creation`; `library-surface` `LibraryControllers`/`LibraryHandlers` under the new grant `library.read`; `library-config` `LibraryConfig` reads `histmersion.limits.passages` and the new `histmersion.limits.graph.{depth,max-depth}`; `Composition` lists, documents and serves the catalogue (Postgres in the main, `InMemory` in `TestComposition`). `LibraryHandlersSuite` (8), `LibraryConfigSuite` (3), `OpenApiContractSuite.library` (the six paths against master's excerpt, 36 lines). Run by hand: the server on a scratch `*_test` database with S0's crafted fixture loaded answered every GET of master's `citations.txt` before the resolve equal to master's (13; the two neighbor lists that name `zq_article` differ only there: `unresolved` until research's `Articles`, M5), and `sources.txt`'s passages, citekeys and aliases lines (7 of 7 answers equal; the 3 refusals equal in status, their bodies the new `Error`). The replay is a `server` suite: `LibraryOracleReplaySuite` loads each S0 fixture into a scratch database, serves the composition over Postgres on port 0 (the shipped `reference.conf`'s limits; research's `Articles` port given master's one article) and replays every GET step planned on that fixture, its answer normalised as master's suite did (`OracleAnswer`: keys sorted, master's layout, uids named from `names.tsv`, times masked). Of the 178 replayed steps, 21 equal master's byte for byte (citations' 13 before the resolve and the one after it; passages 5, citekeys, aliases), 3 refusals equal in status (`LibraryOracleReplay.refused`: a refusal's body is next's problem), 154 not yet, each with its slice (search: lane 2; a source's JSON, view, export, lint, articles, resolve; MCP). Markdown and MCP (`m3-library-markdown`): the catalogue is `Rendered` (`LibraryMarkdown`: master's source, passages, neighbors, graph and contradictions renderings), its five reads are MCP tools, citekeys and aliases REST and CLI only; the replay calls every planned tool step over `/mcp` too: of the 178 steps now 23 equal master's byte for byte (with `graph` and `passages`), 2 without the deferred fields, 4 refusals and 2 refused tool calls equal in status, 6 tool answers equal once master's text drops the citekey asked (`LibraryOracleReplay.Reworded`, migration.md §6), 141 not yet. `LibraryMarkdownSuite` (6), `CreationLineSuite` (2), `YearReckonedSuite` (2), `McpContractSuite` (master's five library tools in its excerpt, each difference named). Not yet: the view, export, the CLI's Markdown for the library |
| S4 personal's sources | in flight (stacked on S2/S3 on the wire) | The coordinator's decision on #179: the ports move to `util.identity` (no new edge, no canary change; `../STATUS.md`). `util-identity-model`: `Reference` (kind, key, uid; `Reference.Kind` the closed vocabulary of item kinds, as master's `AliasKinds` was the identity area's), `Readable`/`Readables`, `Referable`/`Referables`, `Referable.Owner` and `Referable.Recorded` (an owner's live records and former keys, joined with the identity's merges and deletions), `RecordService` (`fates`: a uid's redirects followed, at most 16 hops, and the tombstones of the asked and the reached) with `Record.Repository`; `util-identity-infra`: `PostgresRecordRepository` (`uid_aliases` by a recursive query, as master's `RecordTable`, and `tombstones`); `boundary-db`: `UuidArrayDb` (a `uuid[]` of a UUID newtype, as `TextArrayDb`). Personal keeps `Target` (its `Key`, `Label` exported from `Reference`; `Target.Kind` is `Reference.Kind` — an export of the enum trips E-ALIAS), `Listed.Shown`, `Listed.of`, `Target.resolved`. Library: `SourceService.unread` (master's `ORDER BY lower(title), citekey`, a page and its total) and `known`, `Source.Readable` and `Source.Referable`; the composition registers both (`PersonalOwners`). Tests: `ReferableSuite` (6: the records in memory and `Recorded` over an owner and `RecordService.InMemory` describe and resolve alike), `ReferablesSuite` (3), `ReadablesSuite` (3), `ListedSuite` (5), `RecordServiceContract` on both twins (2 each), `SourceServiceContract` on both twins (12 each: unread, known, the two ports), `ColumnSuite` (`uuid[]` round trip). The side-by-side run found that a read mark was answered under the key it was made with: a mark's answer and the reading list now show the item's current key and title (`ReadingService.mark` answers a `Listed[ReadMark]`, `MarksControllers.wire` takes it; `ReadingServiceContract` and `MarksHandlersSuite` cover a renamed source). Side by side on the copy (§3): met, the articles' unread page waits for M5 |
| S5 the verified filter (lane 2) | in flight (#319, #320 on `next`; cherry-picked under S6) | `library-verified` `search.Filter.normalised` (idempotent, meaning-preserving for `selects`), `histogram.Bins` (disjoint, covering), M-VERIFY; `FilterLawSuite`, `BinsLawSuite` on the shipped bytecode. S6 adds the builders and readers the model bridges through (`Tokens.none/adding/holds`, `Bounds.open/from/until/between`, `hasLower/hasUpper/lowerOr/upperOr`, `Filter.of`), each with its `ensuring`: 421 verification conditions valid |
| S6a the place scope (lane 2) | in flight (#321, #322 on `next`; cherry-picked under S6) | `catalogue` `PlaceScopeService.scopeOf` (#322); S6 adds `named` (the places one of whose names holds a part, ILIKE with its wildcards literal, as master's `place_names` join) and `labelled` (in label order); `CatalogueState.names`; `PlaceScopeServiceContract` on both twins (7 each) |
| S6 search (lane 2) | in flight (`m3-search`, stacked on #334 with #319–#322) | `library-model` `domain.library.search`: `Filter` (master's criteria; `goal` waits for automation) normalised through the proved one (lists ranked by the key the search compares by, bounds by rank), `Search` (hits, matched findings with their places, master's reasons, computed in the model from the filter as asked), `SearchService` with `Implementation` and `InMemory`; `library-infra` `PostgresSearchRepository` (master's SQL from closed sets: full text over the source and its chunks ranked with the best chunk, ts_headline snippets, tags, authors, place ids by scope and words by name, topics, statuses, years, span, box with the antimeridian, title; every `ORDER BY` ends with the citekey); `library-wire` `SearchOperations` (`search` = `GET /api/sources`, all surfaces; `quick_search` = `GET /api/search`, REST), `SearchMarkdown` (master's listing); `library-surface` `SearchControllers`/`SearchHandlers` (the parse boundary: commas split, words trimmed, master's sort words and aliases); `library-config` reads `limits.search`, `max-page`, `snippet-chars`; the CLI renders `search`. Tests: `SearchServiceContract` on both twins (8 each), `FilterSuite` (4), `SearchSqlSuite` (every statement of 15 filters × 2 scopes planned by `EXPLAIN` on the migrated schema; every order ends with the citekey), `SearchMarkdownSuite` (3), `CatalogueRenderingSuite` (+1), `LibraryConfigSuite` (+1), `McpContractSuite` (master's `search` tool added to the excerpt, every argument difference named). Replay: every `GET /api/sources` and `GET /api/search` line of `search.txt` and the two plain `search` tool calls equal master's byte for byte (178 steps: 83 same, 79 not yet). **`search-sql.txt` (coordinator's decision, 2026-12-05):** no text snapshot (a test may not write a file, E-FS); the accepted proof is `SearchSqlSuite`'s `EXPLAIN` over every statement the filter builds, the oracle replay's byte-equal answers and read equivalence on the restored copy (§6). Read equivalence: §6, 68 REST and 10 MCP answers equal. Not yet: `verbose` (#335), `groupBy` (S7) |
| S7, part b: the findings feed (lane 2) | in flight (`m3-search`, on S6) | `library-model` `search.Spot` (a finding with its source), `SearchService.spots` on both twins (the source's criteria on the source, the finding's — period, box, tags on the finding or its source, a place id by its scope, a place word by the finding's region — on the finding; earliest first, then citekey, then id); `Search.Limits.feed` (the cap `max-page`, then the map's points, the setting `limits.findings`); `library-infra` `PostgresSearchRepository.spotted`/`spotCount`; `library-wire` `Spot` (master's `GeoHit`; its `sourceKind` by master's rule, the cover aside), `Spot.Page`, `SearchMarkdown.spots` (master's `geoPage`); the operations `findings` (`GET /api/findings`, REST) and `geo_when` (`GET /api/findings/page`, all surfaces; `region` one more place). Tests: `SearchServiceContract` (+1 each twin), `SearchSqlSuite` (the feed's two statements planned for every filter and scope; the order ends with the finding's id), `SpotSuite` (5: the kinds, the page, the Markdown), `LibraryConfigSuite` (+1: the feed's page), `McpContractSuite` (master's `geo_when` from master's own `tools/list`, every argument difference named), `McpSuite`. Replay: every `GET /api/findings` and `/api/findings/page` line and the three `geo_when` calls equal master's (97 same, 65 not yet) |
| S7, part c: facets (lane 2) | in flight (`m3-aggregate`, on S7b) | `library-model` `search.Facet` (the fields, the words naming them, `Facet.counted`: values folded by case, the spelling most sources use, most sources first, then by the folded value), `SearchService.facets` on both twins; `library-infra` one query over the chosen sources (`WITH chosen AS MATERIALIZED`), the linked places' labels asked of the catalogue (`PlaceScopeService.labelled`) and joined as an array, the gazetteer's id and contested mark asked by name (`PlaceScopeService.called`, new, `PlaceScopeServiceContract` on both twins); `kernel.Words.begins` (the prefix: case, surrounding spaces, `_` as a space); wire `search.Facet`, operation `facets` (REST, MCP, CLI); master's `facets` tool added to the MCP excerpt, its differences named in `McpContractSuite` | `SearchServiceContract` +3 on both twins, `FacetSuite` 3, `WordsSuite` +1; oracle: the 14 REST lines served alike, `field=nonsense` with master's status, the tool's refusal next's text; the two tool listings wait for the renderer's input (#335: the heading names the field asked); read equivalence on the copy: not yet |
| S7, part d: the histogram's bars (lane 2) | in flight (`m3-aggregate`, on part c) | `library-verified` `Bins.spanning` (total: a width below 1 is 1), proved with the rest of #320's bins; `domain-kernel` `Year.signed`; `library-model` `search.Histogram` (the window: the filter's span or the configured default, clamped to `ui.time`; the width adaptive as master's or asked; the bins through the proved `Bins`, refused past `ui.max-buckets`; overlaps counted in every bin, starts in one), `SearchService.histogram` on both twins (sources: their period, else their matching findings' envelope, kept when a matching finding or their own period meets the window; findings: their own period); `library-infra` master's two statements; `LibraryConfig.timeline` (`ui.time`, `ui.max-buckets`, `ui.tree-depth`); wire `search.Histogram` with master's Markdown (runs of equal counts collapsed past 12 buckets); operation `histogram` (`GET /api/aggregate`, MCP, CLI); master's `histogram` tool added to the MCP excerpt | `HistogramSuite` 5, `SearchServiceContract` +2 on both twins, `LibraryConfigSuite` +1, `SearchSqlSuite` explains the three units' statements; oracle: 4 REST lines and both tool lines served alike, `by`/`unit` nonsense and the year beyond the span with master's status, the tool's refusal next's text; read equivalence on the copy: §8 |
| S7, part e: the tree (lane 2) | in flight (`m3-aggregate`, on part d) | `catalogue` `Place.Node` (kind, span, standing, withdrawal; `rooting`: a region, polity or continent, current, its label certain), `Place.Gazetteer`, `Place.Span.bounded`, `PlaceScopeService.gazetteer` on both twins (the places asked and every place they are part of, with the part-of relations among them; `CatalogueState` gains kinds, spans, withdrawn); `library-model` `search.Tree` (master's `Tree.scala`: the time levels through the proved `Bins` and `Bins.finer`, a finer level drawn only when a child is under 0.8 of its parent, the region walk as of one year with each place drawn once and `alsoUnder` naming its other parents, the trailing `unlocated` leaf, overlaps, samples on the leaves, an explicit root when one gazetteer place is asked), `Histogram.Grouping` (the four axes), `Histogram.Depth.chosen` (1–3), `Histogram.Samples.chosen` (0–5), `SearchService.histogram` on both twins (the rows in the filter's order, the gazetteer read only for a region axis, no tree for `by=time` without `depth` or `samples`); `library-infra` master's tree-row statements (`stored.TreeRow`); `LibraryConfig.timeline` + `ui.tree-samples`; wire `Histogram.Node` in master's shape, the tree's Markdown master's | `TreeSuite` 18, `HistogramSuite` +1, `PlaceScopeServiceContract` +4 and `SearchServiceContract` +2 on both twins, `SearchSqlSuite` explains the tree rows of the three units and holds their order to end in the citekey, `SearchMarkdownSuite` +1; oracle: the tree's 8 REST lines and `search`'s 3 `groupBy` lines (replayed as the `histogram` tool, master's MCP defaults made explicit) served alike, the `groupBy` nonsense next's refusal; replay: same 129, without 2, status 9, reworded 6, refused 6, not yet 26 |
| S8 query and schema (lane 2) | in flight (`m3-query-wire`, on S7e; #324, #325 cherry-picked under it) | `util-database` `Statement` (one statement: the text split outside quotes, comments and dollar quotes; a batch `Several`, anything but SELECT/WITH `Controls`, nothing `Empty`; `Statement.Limits` from `histmersion.query`), `ReadOnlyStatements` (a read-only transaction with `SET LOCAL statement_timeout`, the row cap read one past to mark `Truncated`, the cell cap), `QueryAccess` (the dedicated role `histmersion.query.user` created when missing, its password, timeout, read-only default and `search_path`, SELECT on `public` and its future tables, the write log revoked, provisioned at start after the migrations; its own pool, or the application's read-only when it cannot log in, with a warning; `relations` from `information_schema` as that role sees it), `Statement.Reader` (the port), `Problem.sentence` (master's texts); `library-model` `query.QueryService` (`Implementation` over the reader and the clock, `InMemory` over recorded answers); `library-wire` `api.library.query.Query` (master's JSON and Markdown) and `QueryOperations` (`query` = `POST /api/query`, `schema` = `GET /api/schema/tables`, all surfaces, `library.read`); `library-surface` `QueryControllers`, `QueryHandlers`; `ServerAnswers` group `query`; the main opens `queryAccess` after the migrations; the CLI renders both | `StatementSuite` (6), `ReadOnlyStatementsSuite` (4: the cell cap, the row cap, a write refused by Postgres however dressed, the timeout), `QueryAccessSuite` (3: the role provisioned with the log closed to it, the schema it may read, the fallback), `MigratorSuite` (the role's settings before the chain), `QueryServiceSuite` (2, both twins); `McpContractSuite` (master's `query` and `schema` in the excerpt: the argument is the body, named), `OpenApiContractSuite` (both paths in the excerpt: only the schemas' titles differ), `McpSuite`; replay: the three answered statements, the tool's table and the schema listing master's (the listing without the write log, §6), every refusal with master's status: same 133, without 2, status 16, reworded 7, refused 7, not yet 13. Read equivalence on the copy: §9 |

## 2. The data check on the restored copy

The live backup `histmersion-20261204T204939Z.dump` restored by `scripts/dev/data-check.sh <dump> 55473 sources
source_aliases instance` (history 109–116), read with `SourceTables.check` (fetch size 500) and every alias through
`SourceService.get`; the copy was dropped afterwards.

| table | read | refused, with the reason |
|---|---:|---|
| `sources` (1,344 rows; statuses: current 1,126, foundational 128, contested 48, unassessed 40, debunked 2) | 1,337 | 7 `BadPeriod`: five Pleistocene spans that start before the kernel's earliest year, −1,000,000 (`krotko2026_global` `[-2800000,2027)`, `khajehpanah2026_phylogeography` `[-2600000,0)`, `sanabriaurban2025_pleistocene` `[-2598051,-9050)`, `bird2026_analogy` `[-2580000,-11499)`, `chochishvili2026_genetic` `[-1850000,2)`), and two whose stored upper bound 1 makes the inclusive end year 0, which no historical year is (`narasimhan2019_formation` `[-6400,1)`, `baumard2015_affluence` `[-3000,1)`) |
| `source_aliases` | 78 of 78 resolve to a source | none |

No status outside the seven words was found (master read an unknown one as `unassessed`; the new model refuses it).

**Decided by the owner, 2026-12-05:**

- The five Pleistocene spans: the kernel's earliest year widens to −5,000,000 (`AstronomicalYear.Earliest` in
  `kernel-verified`, re-proved: 138 verification conditions valid; `YearSpan` reaches ±6,000,000), PR #283.
  `PeriodDbSuite` reads `[-2800000,2027)`. Expected on the next copy: these five read.
- The two spans ending in year 0, and 11 findings like them: the kernel **keeps refusing year 0** (D5 (a)). An end of 0
  was master's era-boundary shorthand (an int8range upper bound of 1); another agent corrects those 2 sources and 11
  findings in the live data, so the next backup holds none. If a later copy still holds one, it is refused as
  `BadPeriod` and listed here, never read as a default.

Expected data check on the next backup: 1,344 of 1,344 `sources` rows read. Until a copy shows it, `SourceService.get`
answers a refused row as unreadable (`DatabaseProblem.Unreadable(sources, period)`), so S2's read equivalence names
any that remain.

**Re-run on `histmersion-20261205T025146Z.dump`** (after #283 and the live year-0 fix), restored the same way and read
with `SourceTables.check` (fetch size 500), `SourceService.aliases` with every alias through `SourceService.get`, and
`SourceService.citekeys`; the copy was dropped afterwards. The schema differs from a fresh migrate only by the
extensions the live database has (`tiger`, `topology`, `fuzzystrmatch`).

| table | read | refused |
|---|---:|---|
| `sources` (1,350 rows; current 1,131, foundational 128, contested 48, unassessed 41, debunked 2; no period starting before −5,000,000, none ending in year 0) | 1,350 | none |
| `source_aliases` | 78 of 78 resolve to their source | none |

**Findings, on the same backup** (`histmersion-20261205T025146Z.dump`, still the newest; restored with
`scripts/dev/data-check.sh <dump> 55473 sources findings finding_places instance`, read with `FindingTables.check`
(fetch size 500) and `FindingService.ofSource` for every citekey `SourceService.citekeys` lists; the copy was dropped
afterwards):

| table | read | refused |
|---|---:|---|
| `findings` (16,221 rows; confidence high 12,716, medium 3,037, low 275, contested 193, none absent; significance absent on every row; 5,369 without a point, 9,881 without a period; none names a source the table lacks) | 16,221 by `FindingTables.check`; 16,221 through `ofSource` over the 1,350 sources | none (the 11 findings ending in year 0 were corrected in the live data before this backup) |
| `finding_places` (1,753,827 rows) | restored, not read: the links are S7b's and S6a's (`Placement`) | — |

## 3. S4 side by side (2026-12-05)

The copy: `histmersion-20261205T025146Z.dump` restored by `scripts/dev/data-check.sh <dump> 55473 instance sources
source_aliases uid_aliases tombstones bookmarks notes read_marks ui_seen articles` (`HISTMERSION_PG_BIN` = the install's
`pg/bin`): 1,350 sources, 78 aliases, 0 uid aliases, 154 tombstones, 3 read marks (opened, none read), no bookmarks or
notes. Master: the installed native binary, isolated as M2's §2 ran it (scratch `HOME`, data, init-data and backup
folders, an empty `HISTMERSION_CONFIG`, `HISTMERSION_RUNTIME=false`, agents and the seed off), port 18474. Through
master, two sources were marked read: `pradowohlwend2026_blumen` by its citekey and `allen2019_arjuna`, a former
citekey of `allen2020_arjuna`. Then next's `sbt server/run` (an empty `HISTMERSION_CONFIG_DIR`), port 18475, on the
same copy. Bodies compared byte for byte:

| request | body |
|---|---|
| `/api/reading/unread?limit=3`, without a limit (200), `?limit=1000`, `?limit=1000&offset=1000`, `?limit=5&offset=1340`, `?kind=source&limit=0` | equal (total 1,348: both marks matched, the former citekey's by its uid) |
| `/api/reading?show=read`, `?show=opened`, `?show=all`, `?kind=source&show=all` | equal after the fix above (before it, next answered the mark made on `allen2019_arjuna` under that key; master under `allen2020_arjuna`) |
| `PUT /api/reading` `allen2019_arjuna` read | equal in shape: both answer `allen2020_arjuna` with its title (next's `readAt` the later time) |
| `/api/bookmarks`, `/api/notes` | equal (`[]`) |
| `/api/reading/unread?kind=article&limit=3` | differ: master lists 1,383 unread articles, next none until research's `Readable` (M5) |

On the older copy (`histmersion-20261204T204939Z.dump`, before the year-0 fix) the unread pages that hold one of its two
year-0 sources answered 500 (`DatabaseProblem.Unreadable(sources, period)`, which the server's answers render as
`Unclassified`): the refusal §2 records, gone on the current copy. A stored value the server cannot read is now answered
in words of its own (`database`/`Unreadable`, naming the table and column; a fault, 500). Both copies were dropped afterwards, with master's scratch folders.

## 4. The native image (2026-12-05)

`sbt server/nativeImage` on `m3-view` (2d4e7671b, the whole lane-1 chain), the pinned GraalVM CE 25.5, no metadata
added: the binary (57 MiB) started isolated (scratch `HOME`, config folder and data, `env -i`) on a scratch
`*_test` database, migrated it to 116, and with S0's resolved fixture loaded answered:

- `GET /api/sources/zqalpha1990_tell?body=false`: the `LocalDate` `createdAt` as `"2026-01-02"`, the instants as ISO
  instants (`boundary-json`'s `LocalDate` base codec holds natively);
- `GET /api/reading/unread` before and after `PUT /api/reading` marked a source read: total 5, then 4 (the `uuid[]` of
  `UuidArrayDb`, `createArrayOf("uuid")`, bound empty and with one uid, natively);
- `GET …/view?section=all&offset=10&chars=40` and MCP `get_source` with `section=toc`: master's text.

The database was dropped afterwards.

## 5. Read equivalence on the copy: the view, the source's JSON and the citations (2026-12-05)

The copy: `histmersion-20261205T025146Z.dump` (still the newest `histmersion backups` lists) restored by
`scripts/dev/data-check.sh <dump> 55473 instance sources source_aliases source_chunks findings edges unresolved_edges
articles uid_aliases tombstones` (`HISTMERSION_PG_BIN` = the install's `pg/bin`): 1,350 sources, 137,577 chunks, 2,041
edges, 1,383 articles. Master: the installed native binary, isolated as §3 ran it, port 18474. Next: the native binary
of `m3-view` (cd721a89f), isolated (scratch `HOME`, config folder and data, `env -i`), port 18475; neither migrated
anything. For every citekey `/api/citekeys` lists, the same 13 GETs to both: the view (no argument; `section=` toc,
summary, findings, notes, body, all; `fullText=true`; `offset=1000&chars=2000`), `GET /api/sources/{citekey}?body=false`,
`/api/neighbors/{citekey}`, `/api/graph/{citekey}`, `/api/contradictions?citekey=`; and once `/api/contradictions`,
`/api/citekeys`, `/api/source-aliases`. 17,553 requests each, every status 200 on both; bodies compared byte for byte:

| request (1,350 each unless named) | equal | the rest |
|---|---:|---|
| `citekeys`, `source-aliases` (1 each) | 1, 1 | — |
| view `section=` toc, summary, findings, notes | 1,350 each | — |
| `graph` | 1,350 | — |
| `contradictions?citekey=` | 1,350 | — |
| view (no argument), `section=all`, `offset=1000&chars=2000` | 1,344 each | 6: a finding's creation time, master to the second, next with its microseconds (fixed, below) |
| view `section=body`, `fullText=true` | 278, 233 | 1,072 and 1,117: only the figure links (`assets/…` as stored, where master made them absolute under `public-url`; `migration.md` §6, media M7) |
| the source's JSON | 0 | 1,350: master's `formatting` and `illustration` (`migration.md` §6: checks M4, media M7); with those two left out, the findings' `createdAt` (the creation time, fixed below) is the only other difference |
| `neighbors` | 1,203 | 145: an edge's creation time (fixed below); 2: a neighbor naming an article (`unresolved` until research's `Articles`, M5; `migration.md` §6) |
| `contradictions` (1) | 0 | the same 412 rows; the 20 disputed sources no disagreeing edge touches in another order (master's query had no `ORDER BY`; next orders them by citekey; `migration.md` §6) |

The bug the copy found: master's SQL rendered a finding's and an edge's creation time to the second
(`to_char(created_at …, 'YYYY-MM-DD"T"HH24:MI:SS"Z"')`), next answered the stored microseconds. Fixed on
`m3-creation-seconds`: `Finding.Time.toTheSecond` and `Edge.Time.toTheSecond` (the fraction dropped, as `to_char` did),
applied where the controller puts a creation on the wire, so both twins answer alike (`CreationTimeSuite` 2,
`LibraryHandlersSuite`'s neighbors case). With the fix, every difference above is a `migration.md` §6 line.

The same copy served D21's spike (`../STATUS.md`): master exported every source's note
(`GET /api/sources/{citekey}/export`, 1,350 notes). The copy was dropped afterwards, with both servers' scratch folders.

## 6. Read equivalence on the copy: search (2026-12-05, lane 2)

The copy: `histmersion-20261205T025146Z.dump` (still the newest), restored as `histmersion_searchcheck_test` (a name of
lane 2's own: the lanes share the test cluster, and `data-check.sh` now takes `HISTMERSION_DATA_CHECK_COPY`) with the
tables search reads: `instance sources source_aliases source_chunks findings finding_places places place_aliases
place_relations` whole (1,350 sources, 137,577 chunks, 16,221 findings, 1,753,827 place links, 1,818,744 places, 15,435
relations, 23 aliases), and **`place_names` reduced** to the rows of the 17,557 places `finding_places` references
(256,569 rows): the disk held 15 GB free, and both servers read a place's names only through `finding_places` (master
joins `place_names` from the links; next intersects `named` with them), so the answers are those of the whole table;
the timings of a place word are not (below). Master: the installed native binary, isolated (scratch `HOME`, data,
init-data, backup and log folders, an empty `HISTMERSION_CONFIG`, `HISTMERSION_RUNTIME=false`, agents off). Next: the
native binary of `m3-search` (with the fix below), isolated. One server at a time (the instance lock refuses two on one
database); neither migrated anything.

| requests | equal | the rest |
|---|---:|---|
| 64 `GET /api/sources` (no filter; pages up to offset 1,340 and `limit=100000`; full text: words, a phrase, `-exclude`, `or`, a stop word, nothing found; every sort; tags one and two, a case-folded tag; authors one and two parts; topics; statuses; publication years; spans open on either side, BCE and CE; a box and one across the antimeridian; a title part; place ids `anatolia`, `levant` with a span, `aegean`+`egypt`, `mesopotamia`, `eastern_mediterranean`, a cliopatria polity, a place alias; place words `Greece`, `Crete`, `Troy`, `Rome`, `steppe`, two at once; four combinations) and 4 `GET /api/search` | 68 | — |
| 10 MCP `search` calls (master's argument names on master, the REST names on next; words, tags, authors with a sort, a place id with a span, a place word, topic and status, a paged box, words with years and a sort, no argument) | 10 (the Markdown) | — |

**The bug the copy found:** next answered the same bytes but up to 25× slower whenever a filter has finding criteria:
`tag=ancient_dna&limit=200` took 11.0 s (master 0.43 s), 200 sources with 1,964 findings and 205,025 place links.
`Search.found` scanned every label for every finding and tested the place scope with `Vector.contains`. Fixed: labels
by a map from id to (label order, label), the scope's ids as sets, and only the findings with a reason are labelled
(`Search.relevant`), on both twins (`SearchServiceContract` +1: a finding's places once each, in label order). After the
fix, steady state (second pass): next 2.6 s for the 68 requests, master 13.2 s; the slowest next request 0.16 s
(`tag=ancient_dna&limit=200` 0.15 s). `place=steppe` took master 6.3 s and next 0.02 s, but that is the reduced
`place_names`: next's `named` matches a part over every name in the table, and on the whole 7.2 GB table it still has to
be measured (S7's run, with the map feed, restores it whole).

The copy was dropped afterwards, with both servers' scratch folders and the fetched answers.

## 7. Read equivalence on the copy: the findings feed (2026-12-05, lane 2)

The same backup restored again as `histmersion_searchcheck_test` with the tables the feed reads (`instance sources
source_aliases source_chunks findings finding_places places place_aliases place_relations`, all whole; the feed reads no
`place_names`: a place word matches a finding's region), the two native binaries isolated as in §6 (next's of
`m3-search` 1188c1b0e), one at a time.

| requests | equal | the rest |
|---|---:|---|
| 30 `GET /api/findings` (no filter, which is the first 500 of 16,221; pages to offset 16,150; `limit=100000`; closed and half-open spans; place ids — curated with descendants, a cliopatria polity, an alias —; `region`; a place word; `place` with `region`; one and two tags, tags on the source only; a box and one across the antimeridian; words; an author; topic and status; years with a tag; a title part; a sort; one combination) and 8 `GET /api/findings/page` (pages, a place id, a tag, a span, an offset past the end) | 38 | — |
| 8 MCP `geo_when` calls (master's argument names on master — `periodStart` among them —, the REST names on next) | 7 (the Markdown) | 1: `place=anatolia`, 500 of 2,503 findings, 186,160 characters: master's MCP cuts an answer at `histmersion.mcp.result-max-chars` (100,000) at a line with a trailer (`_…cut at 99488 of 186160 characters — ask for less…_`); next's MCP projection does not apply the setting yet. The first 385 lines are equal |

No `sourceKind` differed on these pages (a source without a DOI or a book provenance that has a cover would be `unknown`
on next until media's covers, M7). Steady-state timings were alike (the slowest next request 0.53 s, words over the
chunks, master 0.29 s). The copy was dropped afterwards, with the scratch folders and the fetched answers.

## 8. Read equivalence on the copy: facets, the histogram and the tree (2026-12-05, lane 2)

The same backup restored as `histmersion_searchcheck_test` with §6's tables (`place_names` reduced the same way, to the
256,569 names of the places `finding_places` references; the disk held 20 GB, too little for the whole 7.2 GB table
with its indexes and a margin: the measurement of `named` and `called` over the whole table is still owed). Master: the
installed native binary, isolated as in §6. Next: `m3-aggregate` on the JVM (its server class path, isolated the same
way). One server at a time.

| requests | equal | the rest |
|---|---:|---|
| 17 `GET /api/facets` (every field; prefixes; words, a place id, a tag, a span, an author as the filter; `limit` 100 and 200; `field=nonsense`) | 16 | `field=nonsense`: master's status, next's text (§6) |
| 30 `GET /api/aggregate` (the default strip; `unit=findings` and `starts`; the whole `ui.time` span by sources and by findings; `size`; a tag, a place id, words; `by=region` plain, with `asOf`/`depth=3`/`samples=5`, rooted at `anatolia` and `levant`, by tag, by findings, with words and `samples`, sorted by title and by year, over the whole span; `time,region` and `region,time` with depths and units; `by=time` with `depth`/`samples`; a place word; `by=nonsense`) | 28 | `by=nonsense`: master's status, next's text; `place=anatolia&from=-2000&to=0`: next refuses the year 0 (§6's search line), master drew it |
| 7 MCP: master's `search` with `groupBy` beside next's `histogram` with `by` (master's defaults `depth` 1, `samples` 0 given) | 5 (the Markdown) | `time,region` and `region,time` over the window: master's MCP cuts the answer at `histmersion.mcp.result-max-chars` (312,957 and 267,887 characters); the first 1,651 and 2,445 lines are equal. #338 brings the cut: then they are equal |
| 3 MCP `histogram` (the default strip, `unit=findings` over the whole span, a tag) | 3 | — |
| 3 MCP `facets` | 0 | the heading names the field asked on master (`### tags (20)`), `### values (20)` on next until the renderer sees the input (#335); the lists are equal |

**The bug the copy found:** every region tree failed on next ("a value stored in a computed value cannot be read"):
the gazetteer read a place's and a relation's period as kernel `Year`s, which refuse the year 0 a stored period may
end in. The catalogue's gazetteer now carries `Place.Bounds` of `Place.Moment`s (a signed year as stored, 0 allowed),
as master's `SignedYear`; `PlaceScopeServiceContract` checks bounds over 0. Steady state after the fix: the slowest
next request 1.97 s (`by=time,region` over 500 years, master 2.26 s), the places facet 1.55 s (master 1.60 s). The
copy was dropped afterwards, with the scratch folders.

## 9. Read equivalence on the copy: the query and the schema (2026-12-05, lane 2)

The same backup restored again as `histmersion_searchcheck_test` as in §8 (`place_names` reduced). Master: the
installed native binary, isolated as in §6, its query role `histmersion_query` ("`/api/query` runs as the read-only role
'histmersion_query'"). Next: `m3-query-wire` on the JVM, isolated the same way; it provisioned the same role after its
(empty) migration step and logged no warning. One server at a time.

| requests | equal | the rest |
|---|---:|---|
| 13 `POST /api/query` that answer (counts, a lower-case and a commented statement, ranges read as `upper - 1`, WKT, arrays and ranges as text, `SELECT *` over 600 rows, which the row cap cut at 500 with the long cells cut, three scans, numeric, boolean, NULL, jsonb and a `\|` in a cell, a `WITH`, `set_config` inside the read-only transaction) | 13 | — |
| 15 refused (the write log, `pg_read_file`, `pg_sleep(12)` past the 10 s timeout, DELETE, UPDATE, INSERT, CREATE, DROP, TRUNCATE, a batch, a DELETE inside `WITH`, `SET ROLE`, `COPY`, an unknown relation, an empty statement) | 15 in status and text | the body is next's problem (`query.Failed`, `Several`, `Controls`, `Empty`; §6) |
| `GET /api/schema/tables` | 89 of master's 92 tables, equal | `log_counts`, `log_events`, `log_writes`: master lists them through the application's role though its query role may not read them (its `SELECT count(*) FROM log_events` is refused); next lists what the query role may read (§6) |
| MCP `query` (a SELECT; a DELETE) and `schema` | the SELECT's table; `schema`'s lines | the refused DELETE answers the problem's text alone, where master appended the whole listing; `schema` heads 89 tables (§6) |

After the writes the copy held its 1,350 sources, no `ui_seen` row and no `zz_s8` table. The CLI's commands list
`query` (`POST`, a JSON body) and `schema` (`GET`) from `GET /api/commands`. The copy was dropped afterwards, with the
scratch folders and the answers.

## 10. Lane 2's M3 status (2026-12-05)

Lane 2's slices are S5, S6a, S6, S7 (parts a–e) and S8; all are in flight as one chain of pull requests stacked on
lane 1's (#319–#322 for S5/S6a, then #337 search and the feed, #340 facets, the histogram and the tree, and S8's on
#340), each with its oracle lines, its contract suites on both twins and its read equivalence on the copy (§6–§9).
The replay of master's `search.txt`, `sources.txt` and `citations.txt` now stands at 133 same, 2 without the deferred
fields, 16 with master's status, 7 reworded, 7 refused alike, 13 not yet.

What remains of lane 2's M3, each with what it waits for:

- **`verbose` and the facets heading** (two `search` tool lines with `verbose`, the two `facets` tool listings): the
  renderer must see the operation's input (#335, lane 1's chain is not on it yet); then the replay's `notYet` for them
  closes and `McpContractSuite` drops `search: argument verbose only on master`.
- **MCP answers cut at `histmersion.mcp.result-max-chars`** (#338): two tree answers (§8) and one `geo_when` page (§7)
  are longer than master's cut; they are re-checked once #337 is rebased onto #338.
- **`place_names` whole**: `named` (a place word, ILIKE over every name) is measured only on the reduced table; the
  whole 7.2 GB table needs a copy with more free disk than the machine has had (§6).
- The other `notYet` replay lines are not lane 2's: the writes and the checks (M4), a source's export (lane 1's #336),
  its articles (M5), the resolve view.
