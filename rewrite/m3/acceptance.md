# M3 acceptance (started 2026-12-05, lane 1)

The current product pin is GraalVM CE 25.6 / JDK 25.0.5.1; earlier native runs below retain their measured versions.

The port of #337 and #347 onto current `next` retains the proved filter and catalogue
scope already landed, and adds their production bridge, histogram bins, name lookup,
search/findings/facet/aggregate operations and the dedicated query role with query/schema
operations. The current renderer input also supplies brief search output and facet headings.
The database query role refuses access when unavailable; personal tables and write logs
are excluded. The dated copy checks below remain historical evidence for their original
slices. Verification of this port is recorded separately by the coordinator from the
actual build and suite results.

**Audit of 2026-12-12.** Every slice of `plan.md` is on `next`: lane 1's chain as one commit (#457, 7072e07d3), S5
(#319), page arithmetic (#318), S6a (#322), S6 and S7b (#337) and S8 (#347, with #472's fix), the last two ported onto
`next` as the commits e7b147037 … 3c6fbe2bc. No coordinator record of the port's verification was found in the
repository, and the restored-copy sections that #347's description names (§9, §10) were not carried into this file by
the port. The library replay (`LibraryOracleReplay.counted`) now reads: 139 same, 2 without `illustration` (M7), 16
same status, 7 reworded, 8 refused, 6 not yet (§7). What M3's acceptance still lacks is in §7.

The M3 row of `../roadmap.md`, slice by slice as `plan.md` splits it: the evidence that a slice holds on `next`, what
is in flight, and what is missing and why.

## 1. Slices

| slice | state | evidence |
|---|---|---|
| S1 sources read model | landed (#457) | `library-model`: `Citekey` (master's rule), `Source` with `Source.Status` and `Source.Problem.Missing`, `Source.Repository`, `SourceService.get` (a former citekey reads the source under its current one) with `Implementation` and `InMemory` over `LibraryState`; `library-infra`: `SourceRow`, `PostgresSourceRepository`, `SourceTables.check`. `SourceServiceContract` on both twins (3 each), `SourceTablesSuite` (a good row read, one row per refusal counted with its reason); `library-infra` gets the test database (enforcement-only PR first) |
| S0 the oracle fixture | landed (#457) | `scripts/dev/library-oracle-fixture.sh` with its master patch (`plan.md` §2, as built) wrote `fixture-crafted.sql` and `fixture-resolved.sql` (master `4bbd94b98`, 24 tables whose rows differ from a fresh migrate: sources, findings, finding_places, edges, unresolved_edges, source_chunks, places and their names/footprints/relations, articles and links, assets and links, attestations, events, datings, goals and links, queue items, jobs, the log, map changes, the instance; loaded with `session_replication_role = replica`, so no trigger fires), `names.tsv` and master's `sources.txt`, `citations.txt`, `search.txt` into `library-infra`'s test resources. `LibraryOracleSuite` (library-infra): both fixtures load into next's migrated schema and their 5 sources read through `SourceTables.check` with none refused; the answer files' steps are planned — citations: 13 replayed on `crafted`, 1 write, 8 replayed on `resolved`; sources: 44 replayed on `resolved`, the rest writes or reads after them (M4); search: all replayed on `resolved`; all three files `notYet` |
| S2 sources reads, part a: the body | landed (#457) | `library-model`: `Body` (the chunks in order; `text` joined by a blank line, `toc` — each heading once at its first chunk with its characters counted as code points, as Postgres's `length` counts them —, `under` a heading prefix, ignoring case and the spaces around it; a source with no chunks reads its stored scan, `ocr_markdown`, as one chunk), `SourceService.body` (a former citekey reads the current one's), `LibraryState.bodies`; `library-infra`: `PostgresSourceRepository.body` over `source_chunks`. `BodySuite` (5), the contract on both twins (5 each), the scan fallback on Postgres, and on the S0 fixture alpha's contents equal master's `view?section=toc` answer (three headings, ord 0/1/2, 165/52/34 characters). One difference recorded: master matched a heading prefix with SQL `LIKE`, so a `%` or `_` the caller typed was a wildcard; next compares the prefix literally |
| S2, part b: slices, passages, citekeys, aliases | landed (#457) | `library-model`: `Body.Text.sliced` (from an offset, at most a length, in UTF-16 units as master's `offset`/`chars` count; the slice says where the next one starts and how much is left), `Passages` (master's `PassageFinder` rules: case- and accent-insensitive, master's Latin fold table and the OCR typography, a literal query's words across any white space, a pattern MULTILINE, passages widened to lines or words and merged, the heading of the chunk or the nearest Markdown heading line above; the caller's limit and context clamped by `Passages.Limits`, the settings record; a pattern still running when its time is up is refused, the time read from the service's injected `Clock` every 1,024 characters the matcher reads), `SourceService.passages`, `citekeys` (byte order, as master's `COLLATE "C"`), `aliases`, with `SourceService.Site` (clock, passage limits); `library-infra`: the repository's `citekeys` and `aliases`. `PassagesSuite` (18, master's cases), `BodySuite` (7), the contract on both twins (8 each), and on the S0 fixture: alpha's `offset=20&chars=60` slice, the passages `walls`, `sea peoples` (context 12, limit 1) and `Zq[a-z]+` (pattern), the citekeys and the aliases equal master's answers. The settings record is read from `limits.passages` when the wire lands |
| S2, a source's JSON | landed (#457); `formatting` is no longer deferred (M4 W4b, #418), `illustration` still is (M7) | `GET /api/sources/{citekey}` (`body=false` leaves the scan out): `library-wire` `Source.Shown` (`source`, `findings`), `Source.Detail` (master's fields), `findings.Finding` (master's fields; no id, as master's answer has none); `SourceService.scan` (the stored `ocr_markdown`, under the current citekey) on both twins (`LibraryState.scans`; the in-memory body falls back to the scan as Postgres's does); `boundary-json` gains the `LocalDate` base codec (`NewtypeJsonLawSuite`); the composition gets `FindingService`. Tests: `SourceServiceContract` (scan, both twins), `LibraryHandlersSuite` (a former citekey, `body=false`, a missing source), `OracleAnswerSuite.without`; `LibraryOracleReplaySuite`: both GETs of alpha equal master's with `formatting` and `illustration` removed (the coordinator's decision: they come with checks, M4, and media, M7), the missing source equal in status. Counts: 21 same, 2 same without those fields, 4 status, 151 not yet |
| S2, the view | landed (#457) | `GET /api/sources/{citekey}/view` is the operation `get_source` (MCP `get_source`, CLI `get`; the coordinator's decision), the JSON one renamed `source` (REST and CLI). `library-model`: `View` (the sections; `View.planned`, master's rules for which part a request reads: the record, with the scan or a body slice as `fullText`, `offset`, `chars` and `heading` ask, or one section), `Body.read` (under a heading, from an offset, at most `chars` or the setting's cap), `Body.Text.cleaned` (master's scan shown: the boilerplate headings and the one repeating the title dropped, a picture's text folded), `ArticleMentions` (research's port, `none` until M5), `SourceService.read` and `mentions` (`Site` gains the cap, `histmersion.limits.full-text-chars`, and the port); `library-wire`: `View` and `LibraryMarkdown.view` (master's sections, slice footer, contents and mentions); the controller reads only what the planned part needs. Tests: `ViewSuite` (3), `BodySuite` (9), `LibraryMarkdownSuite` (8), `LibraryHandlersSuite` (12), `SourceServiceContract` on both twins (read, mentions), `LibraryConfigSuite` (4). Replay: all 13 `/view` GETs and the 5 `get_source` tool steps equal master's (12 and 4 byte for byte, the unknown section and the missing source refused alike): of 178 steps now 39 same, 2 without, 5 status, 6 reworded, 3 refused, 123 not yet. `McpContractSuite`: `get_source`'s arguments and description are master's. Not yet: the figure links of a scan (media, M7; migration.md §6) |
| S2, export | landed (#457; `boundary-yaml` with #459) | `GET /api/sources/{citekey}/export` (text/plain, as master) and MCP `export_source` (REST and MCP only: the CLI's `export` writes the whole Markdown mirror, M8) answer the source's note: master's `SourceNote`. D21's spike ran on the newest backup (`../STATUS.md`, §5 below): `kindlings-yaml-derivation` wrote none of master's 1,350 notes byte for byte, so snakeyaml 2.7 mapped by hand, in the boundary part `boundary-yaml` (`Yaml[A]` lifted over a newtype's raw value, `Yaml.Mapping` in declared order, `null` for an absent value, master's dumper options), which `library-infra` sees (`m3-note-yaml`, an enforcement-only PR of its own). `library-model` `notes.SourceNote` (the source, its findings, the first source it is `superseded_by`, the notes trimmed; not `Note`, personal's concept, E-CONCEPT) and its port `SourceNote.Format`; `library-infra` `NoteYaml` (master's fields in master's order and stored words); the controller reads the source, its findings and its `superseded_by` neighbors. Tests: `YamlSuite` (3), `NoteYamlSuite` (3), `LibraryHandlersSuite` (a former citekey, a missing source, the permission), `McpSuite`, `McpContractSuite` (master's `export_source` entry added to the excerpt from master's `LibraryTools`), `OracleAnswerSuite` (an answer ending in a line break keeps it). Replay: both export steps equal master's byte for byte, the missing source's tool call refused alike: of 178 steps now 41 same, 2 without, 5 status, 6 reworded, 4 refused, 120 not yet. **On the copy** (`histmersion-20261205T025146Z.dump`, `instance sources source_aliases findings edges unresolved_edges` restored), next's native binary (pinned GraalVM CE 25.5, no metadata added) exported all 1,350 sources byte for byte equal to the 1,350 notes master exported from the same copy (`huskey2026_socrates`'s `!!binary` venue included); the copy and master's notes were deleted afterwards |
| S3 citations, the model and store | landed (#457) | `library-model` `domain.library.citations`: `Edge` (the kinds in their stored words' order, a kind's `stance`; `Edge.Unresolved`, the repository port), `Neighbor` (in before out, by kind, by the other's name; a listed source, an article by its title, or an unresolved name), `Cited` and `Cited.Graph` (depth as asked, else the setting, never past the deepest setting: master's literals 2 and 4 become `CitationService.Site`'s), `Contradiction` (each disagreeing edge from both sides; with no source asked, the disputed sources no such edge touches), `Articles` (the port research implements: an unresolved name that is an article's slug shows the article's title; `Articles.none` until M5), `CitationService` with `Implementation` and `InMemory` (a former citekey reads under the current one, through `SourceService.current`); `library-infra`: `PostgresEdgeRepository` over `edges`, `unresolved_edges` and `sources` (citekeys ordered `COLLATE "C"`, where master used the database's collation). `CitationServiceContract` on both twins (6 each); on S0's crafted fixture alpha's neighbors (six, in master's order and targets, the article's title from a port given master's), its graph (four nodes at master's depths, four links) and the contradictions (all, alpha's, `since=1995`) equal master's answers |
| S7, part a: a source's findings, model and store (lane 2) | landed (#457; #302 closed unmerged, its commits in lane 1's chain) | `library-model` `domain.library.findings`: `Finding` (id, uid, citekey, claim, region, the point as a kernel `LatLon`, period, period name, tags, `Finding.Confidence` and `Finding.Significance` — master's words only: an unknown stored word is the column's problem, where master read an unknown confidence as none —, creator, created, updated, origin; the repository port), `FindingService.ofSource` (a former citekey reads the current source's findings; an unknown citekey is `Source.Problem.Missing`) with `Implementation` and `InMemory` over `LibraryState.findings`; `library-infra`: `FindingRow` (the stored words, a point needs both coordinates in range), `PostgresFindingRepository` (by id in byte order, `COLLATE "C"`, where master used the database's collation). `FindingServiceContract` on both twins (3 each), `FindingRowSuite` (2), a stored unknown confidence refused on Postgres, and on S0's resolved fixture alpha's three findings equal master's `GET /api/sources/zqalpha1990_tell` findings (`FindingOracleSuite`). Not yet: the data check of `findings` on a restored copy, the map feed, facets, histogram and aggregate (S7b) |
| S2/S3 on the wire: passages, citekeys, aliases, neighbors, graph, contradictions | landed (#457); the replay counts in this row are of their date, the current ones are in the audit note above | `library-wire` `LibraryOperations` (six operations, master's paths), the records under `api.library.{sources,citations}`, `api.kernel.creator.Creation`; `library-surface` `LibraryControllers`/`LibraryHandlers` under the new grant `library.read`; `library-config` `LibraryConfig` reads `histmersion.limits.passages` and the new `histmersion.limits.graph.{depth,max-depth}`; `Composition` lists, documents and serves the catalogue (Postgres in the main, `InMemory` in `TestComposition`). `LibraryHandlersSuite` (8), `LibraryConfigSuite` (3), `OpenApiContractSuite.library` (the six paths against master's excerpt, 36 lines). Run by hand: the server on a scratch `*_test` database with S0's crafted fixture loaded answered every GET of master's `citations.txt` before the resolve equal to master's (13; the two neighbor lists that name `zq_article` differ only there: `unresolved` until research's `Articles`, M5), and `sources.txt`'s passages, citekeys and aliases lines (7 of 7 answers equal; the 3 refusals equal in status, their bodies the new `Error`). The replay is a `server` suite: `LibraryOracleReplaySuite` loads each S0 fixture into a scratch database, serves the composition over Postgres on port 0 (the shipped `reference.conf`'s limits; research's `Articles` port given master's one article) and replays every GET step planned on that fixture, its answer normalised as master's suite did (`OracleAnswer`: keys sorted, master's layout, uids named from `names.tsv`, times masked). Of the 178 replayed steps, 21 equal master's byte for byte (citations' 13 before the resolve and the one after it; passages 5, citekeys, aliases), 3 refusals equal in status (`LibraryOracleReplay.refused`: a refusal's body is next's problem), 154 not yet, each with its slice (search: lane 2; a source's JSON, view, export, lint, articles, resolve; MCP). Markdown and MCP (`m3-library-markdown`): the catalogue is `Rendered` (`LibraryMarkdown`: master's source, passages, neighbors, graph and contradictions renderings), its five reads are MCP tools, citekeys and aliases REST and CLI only; the replay calls every planned tool step over `/mcp` too: of the 178 steps now 23 equal master's byte for byte (with `graph` and `passages`), 2 without the deferred fields, 4 refusals and 2 refused tool calls equal in status, 6 tool answers equal once master's text drops the citekey asked (`LibraryOracleReplay.Reworded`, migration.md §6), 141 not yet. `LibraryMarkdownSuite` (6), `CreationLineSuite` (2), `YearReckonedSuite` (2), `McpContractSuite` (master's five library tools in its excerpt, each difference named). Not yet: the view, export, the CLI's Markdown for the library |
| S4 personal's sources | landed (#457) | The coordinator's decision on #179: the ports move to `util.identity` (no new edge, no canary change; `../STATUS.md`). `util-identity-model`: `Reference` (kind, key, uid; `Reference.Kind` the closed vocabulary of item kinds, as master's `AliasKinds` was the identity area's), `Readable`/`Readables`, `Referable`/`Referables`, `Referable.Owner` and `Referable.Recorded` (an owner's live records and former keys, joined with the identity's merges and deletions), `RecordService` (`fates`: a uid's redirects followed, at most 16 hops, and the tombstones of the asked and the reached) with `Record.Repository`; `util-identity-infra`: `PostgresRecordRepository` (`uid_aliases` by a recursive query, as master's `RecordTable`, and `tombstones`); `boundary-db`: `UuidArrayDb` (a `uuid[]` of a UUID newtype, as `TextArrayDb`). Personal keeps `Target` (its `Key`, `Label` exported from `Reference`; `Target.Kind` is `Reference.Kind` — an export of the enum trips E-ALIAS), `Listed.Shown`, `Listed.of`, `Target.resolved`. Library: `SourceService.unread` (master's `ORDER BY lower(title), citekey`, a page and its total) and `known`, `Source.Readable` and `Source.Referable`; the composition registers both (`PersonalOwners`). Tests: `ReferableSuite` (6: the records in memory and `Recorded` over an owner and `RecordService.InMemory` describe and resolve alike), `ReferablesSuite` (3), `ReadablesSuite` (3), `ListedSuite` (5), `RecordServiceContract` on both twins (2 each), `SourceServiceContract` on both twins (12 each: unread, known, the two ports), `ColumnSuite` (`uuid[]` round trip). The side-by-side run found that a read mark was answered under the key it was made with: a mark's answer and the reading list now show the item's current key and title (`ReadingService.mark` answers a `Listed[ReadMark]`, `MarksControllers.wire` takes it; `ReadingServiceContract` and `MarksHandlersSuite` cover a renamed source). Side by side on the copy (§3): met, the articles' unread page waits for M5 |
| S9 the `/source` page | landed (#457); the page still renders no format notice on 2026-12-12 (W4b, #418, left it out of its wire/API slice; `PagesOracleSuite` still strips master's) | `boundary-markdown` `MarkdownHtml.tables` (flexmark with master's table options, the result through `Html.sanitised`, every image `loading="lazy"`); `wire-kernel` `Html.marked` (a search's hits wrapped in `<mark id="hlN">` in text only, master's `markText`); `library-surface` `page`: `SourcePage` (master's `Pages.source`, `HtmlRender`'s atoms, `ArticleHtml.toggle`/`matchNav`, the figure links `figures/…` → `/source/{citekey}/assets/…` numbered, a query's terms as master's `Highlight`), `Citation` (cites and cited by), `Linked` (a `[[target]]` as a source — a former citekey too —, an article by research's `Articles` port, else marked unresolved), `SourcePages` (the controller: a former citekey moves, the neighbors' records, the mentions, the scan as `Body.Text.cleaned`); `CitationService.articles` on both twins; `server/ServerPages` (`GET /source/{citekey}?full&fragment&q`: the shell, 301 with the query kept, 404 with master's body, `library.read`, the pages' CSP); `histmersion.ui.doi-resolver` (`LibraryConfig.pages`). Tests: `MarkdownHtmlSuite` (5), `MarkedSuite` (5), `PagesOracleSuite` (13: master's `pages.txt` lines for chips, statuses, confidences, identifiers, readable, dangling, findings, match nav, toggles and the three source pages, byte for byte; the format notice left out of master's text, M4; a significance stands in for master's free word `key_evidence`, which the model's enum has not), `SourcePagesSuite` (5), `ServerPagesSuite` (4), `CitationServiceContract` and `SourceServiceContract` (+1 each on both twins: `articles`, `linked`), `LinkSuite` (3), `LibraryConfigSuite` (+1); the server's metadata gains flexmark's five option enums and its entities table (§6). Read equivalence on the copy: §6. Not yet: the format notice (M4), the article parts (M5), the assets served (M7), the page's script (M10); `migration.md` §6 |
| S5 the verified filter | landed (#319) | `library-verified` `search.Filter` normalisation proved by M-VERIFY; `FilterLawSuite` on the shipped bytecode; page arithmetic in `kernel-verified` (`paging.Pages`, #318; `PagingSuite` in domain-kernel) |
| S6a the place port | landed (#322) | `PlaceScopeService` with its contract on both twins (`PlaceScopeServiceContract`), `PostgresPlaceScopeRepository` |
| S6 search | landed (#337, ported as e7b147037 and d0954b1a8) | `search`, `quick_search`; `SearchServiceContract` on both twins, `SearchSqlSuite` (`EXPLAIN` of the statements the filter builds), `FilterSuite`, `SearchMarkdownSuite`; every `search.txt` step of `GET /api/sources`, `GET /api/search` and the `search` tool `same` in the replay. Not done: the `search-sql.txt` text snapshot of the roadmap (#337's description: a test cannot write files under E-FS); read equivalence on a restored copy (not recorded; #337's description lists it as not yet) |
| S7b the map feed, facets, histogram, aggregate | landed (#337's chain, d0954b1a8, 573a9d3f9) | `findings`, `geo_when`, `facets`, `histogram`; `Facet`, `Histogram`, `Tree` with their suites; `library-verified` `histogram.Bins` proved disjoint and covering (`BinsLawSuite`); every facets, findings, aggregate and histogram step of `search.txt` `same` or named in the replay. Not done: the findings' map feed and aggregates compared on a restored copy (not recorded) |
| S8 query and schema | landed (#347, 4766b4951 and 6d01d9039; #472) | `query`, `schema` on REST, MCP, CLI; `StatementSuite`, `ReadOnlyStatementsSuite`, `QueryAccessSuite`, `QueryServiceSuite`, `QueryRoleSuite` (#472: the replay provisions the role, a missing role answers 503 `query.RoleUnavailable`); the three answered statements, the tool and the schema listing (without the write log) in the replay. #347's description reports a restored-copy comparison (13 statements equal, 15 refusals equal, the listing equal but for the three log tables) that is not recorded in this file: unverified here |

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
  The owner superseded this lower bound on 2026-12-11: the earliest year is now −10,000,000 and `YearSpan` reaches
  ±11,000,000, admitting the live Zanclean flood's inclusive years −5,340,001..−5,310,002 (D5).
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

## 6. Read equivalence on the copy: the `/source` page (2026-12-05)

The copy: `histmersion-20261205T025146Z.dump` (still the newest `histmersion backups` lists) restored by
`scripts/dev/data-check.sh <dump> 55473 instance sources source_aliases findings edges unresolved_edges` (1,350 sources,
78 aliases, 16,221 findings, 2,041 edges, 12 unresolved; the articles left out, so both servers answer the article parts
alike — empty — and those parts are M5's). Master: the installed native binary, isolated as §3 ran it, port 18474; its
answers were recorded to a file and it was stopped (one server holds a database at a time). Next: `m3-source-page`, on
the JVM under the tracing agent and then its native binary (pinned GraalVM CE 25.5), isolated, port 18475. For every
citekey `/api/citekeys` lists, three requests: `/source/{citekey}?fragment=true`, `…&full=true`, and
`…&full=true&q=the walls`; the whole page (shell included) for 20 citekeys; every former citekey with
`?full=true&q=x y`; one unknown citekey. Bodies compared byte for byte; the remainder classified:

| request (1,350 each unless named) | equal | equal once next's `&#39;` reads `'` | equal once master's formatting notice is left out (and `&#39;` read `'`) |
|---|---:|---:|---:|
| the page (fragment) | 692 | 340 | 318 |
| with the whole text | 692 | 340 | 318 |
| with the whole text, searched | 692 | 340 | 318 (the marks numbered without the notice's hits) |
| the page in its shell (20; the `<main>` compared, the shell is `ServerPagesSuite`'s) | 6 | 6 | 8 |
| a former citekey (78): 301, `Location` with the query, body | 78 | — | — |
| an unknown citekey: 404, body | 1 | — | — |

Nothing else differs, on the JVM and natively. The copy found one rule master had and next lacked: a `[[name]]` resolves
to a source by its citekey, else a former citekey, else the one citekey that begins `name_` (`[[baumard2015]]` →
`baumard2015_affluence`); next now resolves alike (`Source.Link`, `SourceService.linked` on both twins,
`SourceServiceContract`, `LinkSuite`). The native run also found that flexmark reads its option enums reflectively
(`BitFieldSet.of`): the agent's five flexmark types and `entities.properties` are in the server's
`reachability-metadata.json`. The copy was dropped afterwards, master's recorded pages deleted.

## 7. M3 status (2026-12-05, lane 1)

**Lane 1's slices are built and proved on their branches** (the chain #282 … #333 → #334 → #336 → S9's pull request,
all drafts into `next`, landing in the coordinator's merge passes):

| slice | M3 acceptance line | met by |
|---|---|---|
| S1 sources read model | the data check reads every `sources` row | §2: 1,350 of 1,350 on `histmersion-20261205T025146Z.dump`, none refused; 78 of 78 aliases |
| S0 the oracle fixture | `oracle/library/{sources,citations,search}` replayable without writes | `LibraryOracleSuite`, `LibraryOracleReplaySuite` (every step planned: replayed, a write (M4), a read after writes (M4)) |
| S2 sources reads (get, view, passages, export, aliases, citekeys) | `oracle/library/sources.txt`; read equivalence | the replay (41 same, 2 without the deferred fields, 5 status, 6 reworded, 4 refused, 120 not yet — search's and M4's); §5 (13 reads × 1,350 sources); the export 1,350 of 1,350 byte for byte |
| S3 citations | `oracle/library/citations.txt`; read equivalence | the replay (every citations read); §5 (neighbors, graph, contradictions × 1,350) |
| S4 personal's sources | M2's unread page equal | §3 |
| S9 the `/source` page | `PagesOracleSuite` for `/source`; read equivalence | `PagesOracleSuite` (13), §6 |
| page arithmetic, the native image | — | §4 (lane 1's chain natively, no metadata added) |

Every difference left is a `migration.md` §6 line with its owner milestone: the formatting checks (M4: a source's
`formatting`, the page's notice), research's ports (M5: article mentions, an article neighbor's title, the page's
article parts, the articles' unread page), media (M7: `illustration`, the figures' absolute links and served assets),
the web's page script (M10). When #335 lands, `LibraryOperations.markdown` takes the asked input and the six
`Reworded` tool answers become equal (the rebase the handoff names).

**Lane 2 still owes** (lane 2's handoff): S5 the verified filter (`library-verified` Filter normalisation, proved;
#319 and the bins #320 are in flight, page arithmetic #318); S6a the place port (#321/#322 in flight); S6 search
(`Filter → SQL`, `search-sql.txt`, `oracle/library/search.txt`, read equivalence; not started); S7b the map feed,
facets, histogram and aggregate (not started; the findings' data check is §2's); S8 query and schema (#324/#325 in
flight; the query's problems on the wire remain). Until those land, `search.txt`'s lines and the search/aggregate rows
of the replay stay `notYet`, and M3 is not accepted.

**Update, 2026-12-12 (audit).** All of the above landed (§1). #335 landed too, but the replay still counts 7 reworded
answers (neighbors, contradictions and the schema listing, each with its §6 reason). M3 is nearly met; what its
acceptance still lacks:

- `search-sql.txt`: not built. `SearchSqlSuite` runs `EXPLAIN` on the statements the filter builds, but no text
  snapshot is compared; it needs a generator script (a test cannot write files under E-FS) or an owner decision to
  accept `SearchSqlSuite` in its place.
- Read equivalence on a restored copy for search, quick search, the findings feed, `geo_when`, facets, histogram and
  aggregate: not recorded. For query and schema it is reported in #347's description only.
- The replay's 6 `not yet` steps (`LibraryOracleReplay`): a source's citing articles and the resolve view are classed
  as M5's, though M5 R1 (#474) now serves both (`source_articles`, `resolve`); the rest are writes classed as M4's.
  Re-classifying them is the next replay change.
- Not M3's to close: `illustration` and the figures (M7), the page's format notice (M4 W4b left it out), the page
  script (M10).

The read equivalence on a restored copy and the replay's backlinks and resolve steps from this audit's list are
recorded in §8.

## 8. Read equivalence on the copy: search, findings, facets, histogram, query and schema (2026-12-12)

The copy: `histmersion-20261212T025347Z.dump` (the newest `histmersion backups` lists; 78 GiB free before the restore),
restored once by `scripts/dev/search-read-equivalence.py restore` into `histmersion_m3search_test` on port 55473: the
whole schema (history 109–116, neither server migrated anything) and the data of `sources`, `source_aliases`,
`source_chunks`, `findings`, `finding_places`, `edges`, `unresolved_edges`, `instance`, `flyway_schema_history` and
every `place*` table: 1,378 sources, 138,733 chunks, 16,663 findings, 1,816,711 finding/place links, 1,818,744 places,
17,841,486 place names, 15,435 place relations. Master: the installed native server (built 2026-12-04), isolated (own
`HOME`, config, data, logs, spool and backup folders under `target/`, runtime and agents off, upstreams on a closed
loopback port), port 18480. Next: this branch's runtime class path on the pinned JDK, isolated alike with its own
instance-lock key, port 18481. Reads were trusted loopback requests. Master is started first: its start grants the
query role every table, and next's start then revokes the write log and the personal tables, as it does alone in
production. Database statistics showed no update or delete in the restored read tables. Both were stopped and the copy
and scratch tree dropped afterwards (`drop`).

The tool samples the copy's ten commonest source tags, authors (whole and as a lower-case surname), topics and
regions, the ten places with the most finding links (by id, by label and as a box around each), every status, the five
commonest finding centuries, the commonest title words, fixed phrases (a quoted phrase, `-exclusion`, `or`, a stop
word, a word matching nothing), the antimeridian and whole-world boxes, every sort, paging edges (0, past the end,
100,000) and malformed values. Each filter goes to `/api/sources`, `/api/findings`, `/api/findings/page`,
`/api/aggregate` and `/api/facets`; facets over every field with prefixes (wildcard characters included); the
histogram with every unit, axis, depth, samples and `asOf`; the MCP tools with master's argument names translated
(`query`→`q`, `tags`→`tag`, …; `search` with `groupBy` → `histogram` with `by`, master's tool defaults `depth` 1 and
`samples` 0); 15 statements to `POST /api/query` (the oracle's, three more reads, the refused ones, the write log and
a personal table) and the MCP `query`; `GET /api/schema/tables` and MCP `schema`. Status and JSON compared exactly
(member order immaterial, arrays, numbers and booleans exact); only a query's measured milliseconds are masked; any 500
fails.

| read | requests | differences left |
|---|---:|---:|
| `GET /api/sources` (search) | 141 | 0 |
| `GET /api/search` (quick search) | 20 | 0 |
| `GET /api/findings` | 124 | 0 |
| `GET /api/findings/page` (`geo_when`) | 124 | 0 |
| `GET /api/facets` | 216 | 0 |
| `GET /api/aggregate` (histogram, trees) | 179 | 0 |
| MCP `search` | 251 | 0 |
| MCP `geo_when` | 116 | 0 |
| MCP `histogram` | 117 | 0 |
| MCP `facets` | 123 | 0 |
| `POST /api/query` | 15 | 0 |
| MCP `query`, `schema` | 3 | 0 |
| `GET /api/schema/tables` | 1 | 0 |
| **total** | **1,430** | **0** |

1,394 answers are equal byte for byte as JSON; 36 differ only as `migration.md` §6 lines say: the wire `Error`
`{outcome, problems}` (26 refusals, equal in status); an invalid status, sort, year or box is refused (3: master
ignored an unknown status or sort and answered 200; the line "Search filters use `q`…"); an MCP refusal in next's
problem sentences (4); query refusals in the shared problem format (1); the query role reads neither the write log nor
the personal tables, so the schema lists 86 tables where master listed 92 (2, REST and MCP; the line "`query` takes
`body`…"). Master's `facets`, `geo_when` and `histogram` tools take no `title`, so those calls are not sent.

What the copy found, fixed on this branch:

- **A place word covering many findings timed out.** `place=Roman Empire` names 416 places with about 300,000
  finding links; next filtered sources by `s.citekey IN (SELECT … WHERE fp.place_id = ANY(…))`, which Postgres ran as a
  materialised subplan re-read per source: 16 s, past the server's 20 s request budget once the rest of the request
  was added (503 on REST and MCP `search`, where master answered in 0.3 s). The membership is now a correlated
  `EXISTS` over `findings_citekey` and `finding_places_pkey` (and the findings feed's alike): 0.12 s, the same rows.
  `SearchServiceContract` on both twins keeps the results; the copy run is the measurement.
- **An empty facet list said "No values"**; master named the field (`_No tags in the current filter._`).
  `SearchMarkdown.facets` names it again (`SearchMarkdownSuite`).
- **The refusal of an unknown status, sort, facet field, axis or unit** said "the request names a citekey or a year";
  the sentence now names the vocabulary (`SearchRefusalHttpSuite`).

The runs also showed that two servers on one copy race on the query role's grants (master's start re-grants what
next's revoked); the tool starts master first. Latency (p50/p95, ms, master/next) on the final pass: sources
37/357 and 11/138, quick search 137/1,542 and 44/671, findings 11/186 and 13/277, aggregate 11/1,475 and 11/1,300,
facets 12/884 and 13/1,285; these are the comparison's filter mix, not a budget measurement.

The replay's six `notYet` steps of `sources.txt` (§7): research's backlinks and the resolve view are on `next` now, so
`LibraryOracleServer` serves research's articles from the fixture and the two `/articles` steps (one equal, one equal in
status) and the three `/api/resolve/…` steps are replayed equal: of the 178 steps, 143 same, 2 without the deferred
fields, 17 status, 7 reworded, 8 refused, 1 not yet — `tool lint`, the combined lint tool whose routing is M8's
(`migration.md` §6, `lint_source`).

Reproduction, after `sbt --client 'server/compile; show server/Runtime/fullClasspath' > target/classpath.log`:

```bash
python3 scripts/dev/search-read-equivalence.py run \
  --pg-bin "$HOME/Applications/Histmersion/pg/bin" \
  --backup "$HOME/Library/Application Support/Histmersion/backups/<newest>.dump" \
  --java "$JAVA_HOME/bin/java" --classpath-file target/classpath.log
python3 scripts/dev/test-search-read-equivalence.py
```

`run` restores, starts master then next, compares, and drops the copy and its scratch tree whatever the outcome;
`restore`, `master`, `next`, `compare --groups …` and `drop` run the stages one by one.
