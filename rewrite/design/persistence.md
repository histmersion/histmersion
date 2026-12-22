# Persistence

## 1. The schema is adopted, not redesigned

The new app opens the **same PostgreSQL database** the current app uses (`../migration.md`). Its migration chain
starts with byte-identical copies of the current applied files (`V109__schema.sql` … `V116__…`, their SHA-256 pinned
as today, G93) and continues at `V117`. A schema change is an ordinary forward migration, rehearsed on a restored copy
of the live database before it is merged. The cut-over release applies no migration of its own (rollback is then a
binary switch, `../migration.md` §5).

- Migrations live in `util.database`'s resources as one ordered chain (Flyway needs one history). Each new file names
  its owner area: `V117__library_<what>.sql`; a file whose owner is not an area, or an edit of a pinned file, fails
  the build (E-MIG). Flyway reads them through the generated `index.txt` (native-image).
- Tables keep one owner each (`modules.md` §3); only the owner's infra part names a table in SQL (E-TABLE: the
  enforcement plugin reads the table names out of every `sql"…"` literal and checks them against the owner table).

## 2. Transactions are capabilities (G13, G14, G76–G78, G89)

```scala
package com.histmersion.domain.kernel.database

sealed trait ReadTx extends Tx
sealed trait WriteTx extends ReadTx

trait Transactor:
  def read[A](work: ReadTx ?->{any.except[Io]} A)(using NotGiven[ReadTx]): A
  def write[A](work: WriteTx ?->{any.except[Io]} Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, A]
```

- `Tx` and `Io` are the kernel's capability classifiers and the project is capture-checked (`capabilities.md` §3; a
  sketch, its exact syntax settled by the M0 spike). `read` and `write` have the shape of Ox's `supervised` in the
  VirtusLab post, so the transaction is a capability that cannot outlive the block.
- A repository method that writes takes `(using WriteTx)`; a read takes `(using ReadTx)`. A write inside `read` does not
  compile; a nested transaction does not compile (`NotGiven`); a result that captures the transaction (`Iterator` over
  a cursor, `LazyList`, a `View`, a function, the capability itself) is the capture checker's "outlives its scope"
  error. Until the spike proves that error covers every case, the `Detached[A]` evidence of the earlier draft stays
  beside it (`capabilities.md` §4), then goes.
- `write` rolls back when the work answers `Left`, as when it throws; it takes the **write permit** of the maintenance
  gate first, so a restore, vacuum or merge apply waits for writes in flight and new writes wait for it (G89, A1).
- Only `util.database` builds a `Transactor`, a `DataSource` or calls Magnum's `connect`/`transact` (G78); the
  capability types are opaque to everyone else, so a repository can neither open a transaction nor hold a connection.
- One server per database: an advisory lock taken at start, refused start when held (A2, G90). **As built (M1):**
  `Database.holding` lends a `Database.Held` whose `check()` takes the lock again on a fresh session when the holding
  one died (master's renewal), or answers `Held` naming whoever took it meanwhile; the server's worker calls it every
  `db.instance-lock-check-seconds` (`DatabaseSettings.lockCheck`).
- No HTTP call, process or file I/O while a transaction is open: the work's capture set excludes `Io` (`Files`,
  `Processes`, `Http` are `Io` capabilities), and `WriteTx`/`ReadTx` are not given inside the `util.http`,
  `util.process` and `util.storage` entry points' contexts (`NotGiven[ReadTx]` on each).
- A transaction is never used from a fork: `util.runtime`'s `fork` excludes `Tx` from its body's capture set
  (`runtime.md` §2), since the connection belongs to the thread that opened it.

### 2.1 Ambient shared transactions (owner decision, 2026-12-14)

Services retain `Transactor.read` and `write`. An orchestrator uses the
`SharedTransactor` port in `util.database`'s model part to run
`transactor.atomically { … }`. The default scope permits writes; the explicit
`ReadOnly` mode opens a shared read transaction. This supersedes the prohibition
on dynamically nested transactions above: the lexical `NotGiven[ReadTx]` guard
still prevents opening a transaction while directly holding its capability.

The carrier is a thread-local binding (`util.database.Ambient`), set for the outermost
`atomically` call and removed when it returns or throws. It was JDK 25 `ScopedValue` until
2026-12-17: on the GraalVM JVM (CE 25.5 and 25.6), once the Graal JIT compiles `ScopedValue`'s
lookup, a virtual thread can read the binding another virtual thread made on the same carrier,
and the opening thread can lose its own (C2, the interpreter, Temurin and native images are
unaffected). The JVM-mode server and the test suites run that JIT, so the full server suite saw
`a shared transaction belongs to its opening thread` once the lookup was hot.
A fork inherits nothing, so a fork started inside the block would run its own transaction outside
the scope's rollback and wait on the row locks the opener holds: `Ambient.binding` marks the thread
(`domain.kernel.database.SharedScope`) and `util.runtime.Scope` refuses to fork or schedule while
the mark is set.
It carries private transaction machinery, never a public connection or a returned
transaction capability. Each joined `read` or `write` lends its capture-checked
`ReadTx` or `WriteTx` only to its existing callback. The atomic block receives no
transaction capability, so it can call services through their ordinary APIs.
Returning a transaction or a closure retaining one remains a capture error.

The binding belongs to one database and one opening thread. A nested atomic block
uses the composition's `PostgresTransactor.Context`; `Database` shares that context
with its maintenance transactor. A composition opening several database handles
passes the same context to them, so crossing to another connection pool is refused.
Independent compositions have independent carriers. A nested atomic block
joins it; joined service calls neither commit nor acquire another maintenance
permit. A read may join a write scope. A write in a read-only scope is refused,
without upgrading it. A different database is refused rather than silently
starting a second transaction. No other thread inherits the binding: a fork, structured
or not, has none, and its transaction is its own, because JDBC connections are confined
to the opening thread. Cancellation and every
exception leave through the outer transaction's rollback path.

Only the outermost block commits. A returned `Left` or a failed joined write marks
the entire scope for rollback; catching a write failure does not allow an earlier
write to commit. Nested blocks have no savepoint or independent commit semantics.
The tracing decorator forwards the shared-scope port and continues to set trace
configuration in the joined transaction.

In-memory twins use scope-aware state cells over their immutable `…State` records.
A shared scope stages reads and writes in a private snapshot, with read-your-writes
across service instances sharing the same cell. A successful outer block publishes
all enlisted cells together; a failure drops them all. A common lock covers reads,
standalone updates and atomic publication, so observers cannot see a partially
published scope and concurrent writers cannot lose updates. Read-only and nesting
have the same semantics as PostgreSQL. Ordinary calls retain immediate publication.
An in-memory operation that opens an explicit atomic or read-only scope in its SQL
twin opens the same scope on its state cell. Ordinary write joins retain their
standalone behaviour until an orchestrator explicitly opens a shared scope.

Repositories remain confined to their feature. Cross-feature operations call the
other feature's service within the shared scope. Event-link confirmation retains
one commit for candidate status and attestations. Identity and place alias lookups
use their owning services. Map tiles retain events-owned read queries where the
spatial SQL must stay together for the tile latency budget; that read port exposes
neither an events repository nor writes.

Enforcement combines capture checking and the existing transaction-minting rule,
one contract run against PostgreSQL and in-memory twins, and arch4s architecture
tests with compiled canaries. The strict repository rule permits construction only
in the composition root, never repository use by a foreign feature. Transaction
decorators implement the transaction port and count as machinery; ordinary
adapters such as acquisition item checks delegate to a named service.

See [ADR 0073](../../docs/adr/0073-ambient-shared-transactions.md).

## 3. SQL (G58, G97, TotalOrder, ADR 0036)

- Only Magnum's `sql"…"` with bound parameters. Fragments compose by nesting; a list joins with `sql" AND "`. A dynamic
  part is a fragment chosen from a closed enum (`case SortBy.Created => sql"created_at"`). There is no API that turns
  a `String` into SQL text in the build at all: Magnum's raw constructors are behind `private[database]` wrappers, and
  the enforcement plugin refuses references to `SqlLiteral`/`Frag` constructors outside `util.database` (E-SQL).
- An enum or newtype binds through its `DbCodec` (`$kind`), never `${kind.toString}`; a vocabulary value never appears
  as a literal inside SQL text (G97, E-SQLVOCAB: the plugin scans `sql` literals for quoted words that are a
  vocabulary's wire values).
- Every `ORDER BY` ends with a unique key (TotalOrder) — checked by the SQL snapshot suite, which renders every query
  the repositories can build and asserts it with the Postgres parser (`EXPLAIN` on a test database).
- Deep time is `int8range` (`[a,b]` read back as `upper − 1`, in `boundary-db` only); geometry crosses as WKT;
  `text[]` as arrays; `timestamptz` as `Instant` (G101), never text.

## 4. Stored shapes (G91, G68, A3)

- Every `jsonb` column (31, `../inventory/database.md`) has its own stored type in the owner's infra part
  (`domain.<area>.<feature>.stored`), decoded without fallback; a value that does not decode is a stored-data problem
  naming table, column and key, never a default. Golden rows per column, taken from the live database's actual values
  (anonymised where needed), are part of the infra part's tests.
- Problem entries keep their `{group, case, data, text}` shape and the translation of former cases (ADR 0030).
- Every vocabulary column has a `CHECK` equal to its enum's wire values (G83); a generated DB suite compares each
  `CHECK` with `Enum.values.map(_.wire)`. Columns that lack one get it in a forward migration after the cut-over,
  preceded by a data check (`../migration.md` §3).
- Every lifecycle column (job state, run state, manager item state, approval state, queue item status, goal status, …)
  is written only by its feature's `transition(from, to)` repository method, a compare-and-set on the current value;
  the allowed pairs are an exhaustive function over the enum pair, tested exhaustively (G84).
- Polymorphic references (goal links, bookmarks, notes, asset links, attestations) are checked on delete through the
  `SourceReferrer`/`Referable` contributions, and a generated suite deletes every referable kind and asserts that no
  link dangles (G102).
- The `jobs` table's three kinds of row become a sealed ADT over the stored shape (`jobs.params/detail/result` per
  kind), with per-kind constraints (G95).
- **Runs are split from jobs (G95, M9).** Agent runs (`kind = 'agent'`) share the `jobs` table with their own
  lifecycle (`waiting` for an approval among others), so `util.jobs`' `Job` and its `Stage` describe only the one-piece
  and background jobs and are not widened for them. Automation reads its runs through its own row type in M9; until
  then the data check counts them apart as "runs, read in M9" (`JobTable.Report.runs`), not as refused rows. The
  2026-12-04 backup: 11,532 rows, 58 of them runs in `waiting` that no job stage reads.
- Read-modify-write is compare-and-set on the row's `Revision` (G85, B5); a lost race is `Conflict`, never a silent
  overwrite.
- No write outcome is discarded: a repository write returns its row count or the row, and `-Wnonunit-statement` with
  `-Wvalue-discard` make ignoring it a compile error (G94).

## 5. Tests on the database

As today: DB suites run only against a database named `*_test` (refused otherwise, the live one above all), in forked
groups each with its own database; `just test-db` starts a throwaway cluster from the bundled runtime. A DB suite that
skips fails its run (B8). A suite gets its schema by running the real migration chain on an empty database, and a
second job runs the chain on a restored, anonymised copy of the live schema (`../migration.md` §4).
