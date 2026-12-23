# 0076. The database is the record, the source is the unit of every result, and the CLI only speaks HTTP

- Status: accepted (decided 2026-08-25; recorded from the retired `docs/plan.md` and `docs/design.md`)
- Date: 2026-12-23

## Context

Histmersion grew out of a research wiki whose rule was "Markdown is the single source of truth". When the server took
over the corpus, the owner settled how data is stored, counted, written and reached. Those decisions were scattered
through the first plan and design notes, which are gone now.

## Decision

- **Store-of-record inversion.** The database is authoritative for OCR bodies, enrichment and findings. The Markdown
  wiki is a generated mirror (export), which replaces the old wiki's rule. The compiled wiki moved into the database
  as `articles` and is exported back to Markdown for Obsidian; it is not kept as files only.
- **The source (paper or book) is the unit of every result.** Findings are the evidence that made a source match. A
  source matches a bbox, period or place if its own period overlaps, or any of its findings do. Tags match the
  source's tags together with its findings' tags. Every count (search total, facets, the timeline histogram, the
  time and region tree) is a count of distinct sources. The map still draws findings, and the sidebar lists sources.
- **Create once, patch selectively.** There are two write operations, both on every surface: a whole put that
  creates or deliberately replaces a source (what seed and ingest call; idempotent), and a selective patch where
  every top-level part is optional and, when present, replaces only that part (tags take add and remove lists).
- **Schema versioning with Flyway.** Migrations are plain SQL. The server migrates at start-up, before it binds its
  port, and refuses to start when a migration fails.
- **The CLI is a pure HTTP client**, for writes as well as reads, seed, ingest and place imports included: no JDBC
  driver in the CLI binary, no database credentials on the host, and the Postgres port not published. Work on the
  host (Calibre) uploads through endpoints.
- **Both binaries are GraalVM native images**, with the tracing-agent metadata step accepted as part of the build.
- **Hand-traced polity polygons are in scope**: one polygon set per canonical period (EBA, MBA, LBA, Iron Age I–II)
  for the corpus's core areas, each polygon citing its map source, reviewed before it is seeded.

## Consequences

- A count never double-counts a source with many findings. A query that counts findings instead is a different
  question and has to say so.
- Anything a person edits in the Markdown mirror goes back in through an import; the mirror is never read as truth.
- The CLI cannot do anything an endpoint does not offer. A command that seems to need the database needs a new
  operation instead.

## Code

- `modules/library/wire/src/main/scala/com/histmersion/api/library/search/SearchOperations.scala` and
  `modules/library/infra/src/main/scala/com/histmersion/domain/library/search/PostgresSearchRepository.scala`
  (distinct-source counting)
- `modules/util/database/infra/src/main/scala/com/histmersion/util/database/Migrator.scala` (migrate before binding)
- `modules/cli`, `modules/cli-kernel` (HTTP only, no `db` dependency)
- `db/places/polities/` (the period polygon sets)
