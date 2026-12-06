# M3 plan: Library, read side (written 2026-12-05, lane 1)

The M3 row of `../roadmap.md`: sources (get, view, passages, export, aliases), findings and the map feed, citations
(neighbors, graph, contradictions), labels (facets), search, histogram, aggregate, query and schema, the `/source`
page; `library-verified` (filter normalisation, histogram bins) and page arithmetic in `kernel-verified`. Acceptance:
`search-sql.txt`, `oracle/library/{search,citations,sources}`, read equivalence for every library read,
`PagesOracleSuite` for `/source`, normalisation proved idempotent and meaning-preserving, bins disjoint and covering.

This file splits it into slices for two lanes. Each slice is one PR into `next` (or a short stack), carries the
inventory lines it ticks, the oracle or snapshot it makes pass and its contract suites on both twins, and adds its
`../migration.md` §6 lines. `acceptance.md` beside this file records the evidence as slices land, as M2's does.

## 1. What M3 reads, and what it does not own

The library's tables (`../design/modules.md` §3) that the read side reads:

| table | rows (live, 2026-12-04) | read by |
|---|---:|---|
| `sources` (+ the generated `tsv`) | 1,344 | every slice |
| `source_aliases` | small | S1 (an old citekey resolves), S2 |
| `source_identifiers` | ~ sources × schemes | S1 (DOI, sha256, ISBN, OpenAlex, OCLC lookups) |
| `source_chunks` (+ `tsv`) | 137 k, 1.2 GB | S2 (passages, the body by part), S6 (search ranks by chunk) |
| `findings`, `finding_places` | 1.75 M places links, 0.5 GB | S7 |
| `edges`, `unresolved_edges` | small | S3 |

What the read side needs from areas it does not own, each through a port the library owns and the owner implements
(`../design/features.md` §6), with an empty implementation until the owner's milestone:

- **places** (catalogue, M6): a search by place (`place=`), a bounding box, the map feed's coordinates and the
  finding's place names. The port `library.findings.Placement` (place keys → ids, a box → ids, ids → names and points)
  is implemented in M3 by a read-only `catalogue-infra` repository over `places`/`place_names`/`place_footprints`
  (a narrow catalogue slice, S6a, by the lane that needs it first): without it `search.txt`'s place lines cannot pass.
- **articles** (research, M5): "Mentioned in articles" on `view`, `/api/sources/{citekey}/articles`, the
  `/source` page's links. A port `library.sources.ArticleMentions` with `none` until M5; the oracle lines that name an
  article are listed as `notYet` until then (one line each, as `OpenApiContractSuite.notYet`).
- **media** (M7): a source's figures and cover on `view` and the page; same pattern, `notYet` lines.
- **personal** (done): S4 implements personal's `Readable` and `Referable` for sources, which closes M2's one open read
  difference (the unread page).

## 2. The oracle fixture without writes

Master's oracles (`LibraryOracleSuite`) build their corpus through the write operations (PUT a source, its findings,
its edges), which arrive in M4. The read side's oracles take the same rows as **data**: a one-time tool run on master
(`4bbd94b98`) plays the oracle suite's `craft` steps on a scratch `*_test` database and dumps the library tables'
rows (`pg_dump --data-only --inserts` of the tables above, plus the `places` rows the fixture creates) into
`modules/server/src/test/resources/oracle/library/fixture.sql`; the oracle answers are master's files, copied
unchanged. Next's `LibraryOracleSuite` loads the fixture into a scratch database, starts the composition on it and
replays the GET lines of `sources.txt`, `search.txt` and `citations.txt`; a write line (PUT, `edges resolve`) is
skipped by name, listed in the suite, and comes back in M4. The tool and the dump are slice S0's; regenerating it is a
documented command, never a hand edit.

As built (S0): `scripts/dev/library-oracle-fixture.sh [port]` checks master `4bbd94b98` out under `target/`, applies
`scripts/dev/library-oracle-fixture.patch` to its `LibraryOracleSuite` and runs it on the test cluster with
`HISTMERSION_ORACLE_FIXTURE_DIR` set. The patched suite dumps the scratch database twice — `crafted` after the craft,
`resolved` after the citations' `edges resolve` (the state `search.txt` and `sources.txt`'s reads see) — with
`pg_dump --data-only --column-inserts --on-conflict-do-nothing`, keeps only the tables whose rows differ from the
freshly migrated template, and writes `fixture-crafted.sql`, `fixture-resolved.sql` and `names.tsv` (master's uid →
name map, which normalises the answers) into `modules/library/infra/src/test/resources/oracle/library/`, beside the
three answer files copied from master. The fixtures live in `library-infra`, which has the test database; the replay
over HTTP moves to `server` with S2, once the server's tests get the test database (an enforcement-only PR, as
`library-infra`'s did). Next's `LibraryOracleSuite` (library-infra) loads each fixture into next's migrated schema
and reads every source row through S1's `SourceTables.check`, and plans every step of the answer files: replayed on
`crafted` (the citations before the resolve), replayed on `resolved`, a write (M4), or a read after writes (M4).

## 3. Slices

Lane 1 owns the database and model side and the per-source reads; lane 2 owns the filter, search and aggregate side.
Both build on S1's model; the order below is the merge order inside each lane.

### Lane 1

| slice | scope | proof it must pass |
|---|---|---|
| **S1** sources read model (this lane, started) | `library-model`: `Source` (the read model: citekey, title, authors, year, venue, status, topics, regions, tags, period, counts, summary, licence, identifiers, provenance, the creator, `uid`, `origin`, `updated`), `Citekey`, `Source.Status` (no fallback: an unknown word is a stored-data problem, where master read it as `unassessed`), `SourceService` read methods (`get`, `resolve` an alias) with `Implementation` and `InMemory`; `library-infra`: `SourceRow` over `sources`, `PostgresSourceRepository`, `SourceTables.check` reading every `sources` row with its reasons (the `PersonalTables` shape) | `SourceServiceContract` on both twins; golden rows; the data check on the restored live copy reads all 1,344 `sources` rows (refused rows listed with their reason in `acceptance.md`, or none) |
| **S0** the oracle fixture | the tool of §2 and `fixture.sql`; next's `LibraryOracleSuite` skeleton (load, start, replay, the skip list) | the suite runs and every replayed line is listed as `notYet` (it passes trivially; each later slice deletes lines) |
| **S2** sources reads | `/api/sources/{citekey}` GET (`body=`), `/view` (sections, offsets, headings, `fullText`), `/passages`, `/export`, `/api/source-aliases`, `/api/citekeys`; MCP `get_source`, `passages`, `export_source`; the CLI's `get`, `passages`; `source_chunks` read | `oracle/library/sources.txt` lines pass (article and media lines `notYet`); `openapi.json` comparison of the paths; read equivalence on the copy (`source_chunks` restored) |
| **S3** citations | `edges`, `unresolved_edges`; `/api/neighbors/{citekey}`, `/api/graph/{citekey}`, `/api/contradictions`; MCP `neighbors`, `graph`, `contradictions`; CLI the same | `oracle/library/citations.txt` read lines pass; graph depth bounds a setting, not a literal |
| **S4** personal's sources | `Readable` and `Referable` for sources registered in the composition | M2's unread page equal to master's on the copy (`../m2/acceptance.md` §2: total 1,344 with the three marks) |
| **S9** the `/source` page | the server-rendered page over S2 and S3 (`PagesOracleSuite` for `/source`) | `PagesOracleSuite` `/source` lines pass; the page's assets served |

### Lane 2

| slice | scope | proof it must pass |
|---|---|---|
| **S5** the verified filter | `library-verified`: the `Filter` ADT (words, tags, authors, places, topics, statuses, years, deep-time span, box, title, sort, page) and its normalisation, proved idempotent and meaning-preserving; `kernel-verified`: page arithmetic (offset, size, the last page); the law suites on the shipped bytecode | M-VERIFY proves both (cache off in CI); `FilterLawSuite` |
| **S6a** the place port | `library.findings.Placement` and its catalogue implementation over `places`, `place_names`, `place_footprints` (read only) | `PlacementContract` on both twins; the place lines of `search.txt` can be replayed |
| **S6** search | `Filter → SQL` (fragments from closed sets, the `ORDER BY` ending in a unique key), `/api/sources` GET, `/api/search` GET; MCP `search`; CLI `search` | `search-sql.txt` (every query the filter can build, checked by `EXPLAIN`); `oracle/library/search.txt`; read equivalence on the copy for the oracle's queries |
| **S7** labels, findings, histogram, aggregate | `/api/facets`, `/api/findings`, `/api/findings/page`, `/api/aggregate`, the histogram (bins in `library-verified`: disjoint and covering); MCP `facets`, `geo_when`, `histogram`; CLI the same | the bins proved; the oracle lines for facets, findings and histogram; read equivalence on the copy (`findings`, `finding_places` restored) |
| **S8** query and schema | `/api/query` POST (read-only transaction, statement timeout a setting), `/api/schema/tables` GET; MCP `query`, `schema`; CLI the same | a write statement refused inside the read transaction (test); the schema listing equal to master's on the copy |

MCP, CLI and web follow M1 lane 2's projections (operations rendered from the registry); a slice exposes its operations
on every surface the projections exist for when it lands and lists the rest in `acceptance.md`.

## 4. Read equivalence on the copy

Per slice, as M2's §2: restore the tables the slice reads (`scripts/dev/data-check.sh <dump> 55473 <tables…>`, plus
`instance`; each lane names its own copy, `HISTMERSION_DATA_CHECK_COPY=<lane's name>_test`, as the lanes share the
test cluster), run master's installed server isolated (scratch `HOME`, data, cache, init-data and backup folders, empty
config, `HISTMERSION_RUNTIME=false`, agents off) and next's on it in turn, replay the slice's GETs and compare bodies
byte for byte; every difference is a §6 line or a bug. `source_chunks` (1.2 GB) and `findings`/`finding_places`
(~1 GB) fit the disk; `place_names` (7.2 GB) is restored only for S6a's and S7's runs, and dropped right after.

## 5. Risks and open questions

- The catalogue slice S6a pulls a piece of M6 forward; if the owner prefers to keep catalogue untouched until M6, the
  place lines of `search.txt` and the map feed stay `notYet` and M3's acceptance names them.
- Master reads an unknown `sources.status` as `unassessed`; the new model refuses it (data check first). The copy decides
  whether a migration is needed before the cut-over (`../migration.md` §3).
- `/api/query` runs a caller's SQL; its read-only guard is the transaction (`SET TRANSACTION READ ONLY`) and a timeout,
  never a parser; E-SQL allows the one raw entry point in `util.database` only.
