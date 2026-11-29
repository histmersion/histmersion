# 0036. Persistence on Postgres through JDBC and Magnum: pools, planner-shaped SQL and safe writes

- Status: accepted
- Date: 2026-11-29

## Context

The server is the only database client. It talks to PostgreSQL (with PostGIS) over pgjdbc, HikariCP and Magnum's
`sql"…"` interpolator. Several choices in the repositories exist because of how Postgres plans, stores and locks, and
because of how Magnum spells SQL; each was found by a failure or a measurement.

## Decision

**Connections**
- Connections are pooled (HikariCP): `PGSimpleDataSource` alone opens a TCP connection, a TLS handshake and a startup
  packet for every repository call, most of a cheap query's latency. The pool is small, since only a handful of netty
  threads ever ask.
- Each call builds a new pool, and whoever asked owns and closes it: the hot component graph holds the server's pools
  in the scope of the node that built them, so a configuration reload can swap the database; a suite holds its own.
  There is no process-wide pool keyed by URL, which is what once made a change of database a restart.
- After the migrations set the database-level settings, the pool's existing connections are evicted: a session opened
  before misses them.
- One server per database: a session-level advisory lock on a connection of its own (never a pooled one, which the pool
  may close and so release it), taken before migrating, reconciling or starting a worker. A server that ends, or whose
  connection dies, gives it up with its session. The key is a pair of 32-bit numbers, apart from the one-number keys of
  the transaction locks; advisory locks belong to one database, so servers on other databases of the cluster never
  meet.

**Magnum**
- Every `LIKE`/`ILIKE` escapes with `\`, so a user's `%` and `_` are literal. Inside `sql"…"` the clause is spelt
  `ESCAPE '\\'`: the interpolator processes escapes like `s"…"`, so a bare `'\'` reached Postgres as `ESCAPE ''` and a
  search for `ZZR_` matched nothing (#769). A suite searches every repository for the spelling that loses the
  backslash.
- Magnum 2.0 nests an interpolated `Frag` and needs a `DbCodec` for every value. Iron's `.value` of a newtype is an
  `IronType`, which has no codec: a newtype binds through `NewtypeColumns` (its base type's codec).
- Vocabularies are stored as their lowercase wire words. A stored word the vocabulary does not know reads as its
  UNKNOWN member, the one that claims nothing, never as a confident member; confidence has no such member, so an
  unknown confidence reads as not stated (`None`), never as `high`, which the store once did. Writes are checked where
  they enter: an unknown word is refused.

**SQL shaped for the planner**
- A set the planner must not re-evaluate is an `ARRAY(…)` computed once per statement (an init-plan), matched with
  `x = ANY(…)`. Written as `IN (sub-select)`, the planner pulled the sources into a nested loop and evaluated the
  filter's correlated sub-plans once per article link (164 to 1 955 times instead of once per source): a free-text
  place chip's article list took 240 ms, a polity's 15 s (2026-10-09). The set is at most the corpus' citekeys.
- A large scope is one array parameter, not one `?` per value: a generic plan of 451 parameters went bad, and JDBC caps
  a statement at 32 767.
- A CTE that ranks matching chunks is `MATERIALIZED`, so Postgres does not inline it back into the sort key:
  `ts_rank_cd` de-TOASTs each chunk's tsvector, and evaluating it three times per chunk tripled the cost of a common
  word (6.7k chunks for "bronze").
- A number the planner must see (a map tile's arithmetic, a deep-time window the partial indexes match) is written into
  the statement as a literal (`SqlNumber`); everything else is bound. A switch that guards a `NOT EXISTS` is written as
  the literal `true` or `false`, so the planner drops the clause when it is `true`.
- A freshly loaded `land` table is analysed before clipping runs, so the planner uses the index instead of guessing.
  Postgres's cumulative statistics are reset by a crash (a full disk), after which autovacuum leaves tables
  unanalysed until enough new writes accumulate, so maintenance lists the tables never seen analysed.
- `VACUUM` cannot run inside a transaction block: it runs on a connection in autocommit mode.

**Text and ranges**
- Postgres caps one `tsvector` at about 1 MB, and an OCR body often exceeds it, so a body is indexed as chunks: cut on
  Markdown headings first (each chunk keeps a title for snippets), then on paragraph boundaries, never mid-word unless
  one token is longer than the limit (an OCR artefact, hard-split). `ord` is 0-based and increasing; no chunk is
  blank; a heading with no text of its own makes no chunk.
- Postgres `text` rejects NUL bytes, which some OCR output holds: they are stripped where a body enters.
- Full-text search is a set of composable fragments, not a query: each takes the alias the `sources` table is bound
  to and uses private aliases (`fts`, `fts_*`), and each occurrence carries its own bind parameter in textual order.
  The syntax is `websearch_to_tsquery`; a query of stop-words only matches nothing. An AND is evaluated within one
  vector, so all terms must be in the title and summary or in the same chunk: the price of the 1 MB cap.
- Postgres rejects an inverted range, so a nonsense bound is clamped before a range is built.
- A map tile's PostGIS envelope at the grid's top or bottom edge reaches the pole, so a place beyond Web Mercator's last
  latitude is drawn on the edge rather than nowhere.

**Safe writes**
- `ifUpdatedAt` is a compare-and-swap: the row is locked (`FOR UPDATE`) before the token is compared. With a plain read
  under READ COMMITTED, two patches that both read the row before either wrote both succeeded and the second silently
  discarded the first. `WriteRaceSuite` repeats the race 20 rounds, because one round can pass when the threads do not
  overlap.
- A source's findings are upserted, and only the ids the write no longer carries are deleted. Delete-everything-then-
  insert cascaded (`finding_places.finding_id … ON DELETE CASCADE`) and dropped every finding's gazetteer assignment on
  every write, `patch_source {notes}` included.
- A time compared with stored stamps comes from the database: the process clock has whole milliseconds, the database
  stamps microseconds, so a check made in the same millisecond counted as newer (#1567). A refresh with no job start
  asks every item again.
- Every write transaction takes a `WritePermit`, which only the gate issues, so a write cannot be opened without one (a
  compile error). It runs inside an operation a restore waits for, or inside a unit of a registered worker, which a
  restore quiesces, waits for (bounded) and fences off. A permit kept past its block no longer writes.
- A transaction's failure handler and its cleanup catch every `Throwable`: the first so a fatal error is not replaced by
  a cleanup failure, the second so each cleanup step still runs (failures are rethrown or suppressed on the primary).
  A history change in `Migrate` rolls back and rethrows on any `Throwable`, so none is left half done.

**Migrations and restore**
- The migration chain was squashed into `V109__schema.sql` on 2026-11-02; a database the older chain built is given a
  baseline at 109.
- A collision with a concurrent writer of the same cluster catalog row (a role created twice: `23505`, `42710`; a
  serialization failure `40001`; a deadlock `40P01`; Postgres's "tuple concurrently updated", `XX000`, what two
  `ALTER ROLE … SET` on one role meet) is retried.
- A restore runs `--no-privileges`, so a dump taken under other role names still loads, and a migration recorded as
  applied never runs again. The server therefore creates the read-only role when it is missing (a restore into a fresh
  cluster finds V011 applied but no role, since roles live in the cluster) and repeats V011's grants, so the read-only
  query hatch never silently runs as the application role.

## Consequences

- A repository query that looks roundabout (an array, a literal, a materialised CTE) is shaped so on purpose; the
  measurement above is what a rewrite must beat.
- Search cannot match terms spread over a whole paper; a phrase or a topical query is unaffected.

## Code

`modules/db/.../util/database/` (`Db`, `InstanceLock`, `LikePattern`, `Migrate`, `SqlNumber`, `Transactor`, `Vocab`,
`WritePermit`), `modules/db/.../util/data/maintenance/VacuumRepo.scala`, `modules/db/.../domain/library/search/`
(`FilterSql`, `QueryAccess`, `Search`), `modules/db/.../domain/library/sources/SourceRepo.scala`,
`modules/db/.../domain/media/imports/ImportRepo.scala`, `modules/db/.../domain/catalogue/maptiles/TileRepo.scala`,
`modules/db/.../domain/catalogue/places/LandRepo.scala`, `modules/core/.../util/ocr/Chunker.scala`,
`modules/files/.../domain/library/sources/SourceNote.scala`, `modules/api/.../api/library/Filter.scala`,
`modules/server/.../server/ServerGraph.scala` (the migrations node), `tools/refactor/Magnum2Frag.scala`; the suites
`FilterSqlSuite`, `PlaceRepoSuite`, `WriteRaceSuite`.
