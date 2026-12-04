# Runtime: concurrency, configuration, files, processes, logging, native image

## 1. One background runtime (G80–G82, ADR 0040)

- Direct style on Ox: virtual threads in structured scopes. **Only `util.runtime` creates threads** (`Thread`,
  `Executors`, `forkDaemon`, `forkUnsupervised`, timers); every other area asks it for a named, supervised worker
  (`Runtime.worker(name)(loop)`) that carries the configuration generation it was started under and stops with it.
  A shutdown test asserts that no `histmersion-*` thread survives `stop()`.
- **Resources are lent, never returned** (G80): a process session, a connection, a temporary directory and a store
  handle are reachable only inside `use(resource => …)` brackets; there is no public method returning an
  `AutoCloseable`.
- **Shared mutable state is confined** (G82): an `AtomicReference` over an immutable record, owned by one class; no
  `var` outside a method body, no `@volatile`, no `synchronized` outside `util.runtime`.
- **The scheduler tick never blocks** on I/O (#130): a candidate search or upstream call is a job the tick enqueues; the
  tick reads only state.
- The stall watchdog halts, interrupts, then kills (ADR 0021); a process's output is read to the end before its exit is
  reported (ADR 0022); `NonFatal` only, an interrupt is named where it is relied on.
- Background jobs run on `util.jobs`' pool and record through `JobRecords`; agent runs through `JobRuns`; both survive
  a restart through their stored state.
- No sleeping in tests (G103): tests wait on a condition with a deadline from an injected clock, or on a latch.

## 2. Configuration (G15, G121, B7, ADR 0006)

- Precedence unchanged: environment > the user file > `reference.conf`; `${?HISTMERSION_*}` per key; parsed without
  `ConfigFactory.load()`, eagerly, on the main thread (native image).
- Each area's config part reads its settings record (`derives ConfigReader`); the domain never sees config.
- **Every setting is classified** `Live` (read at use through a `Setting[A]` handle), `Rebuilt` (its components are
  rebuilt by the hot graph on change) or `SetOnce` (needs a restart) — in its declaration, which generates the
  settings page's contract (`settings.json`) and the reload plan. A component that keeps a config value beyond its
  build is a compile error: components receive `Setting[A]` handles or values of their own generation, never the
  `AppConfig` (G121).
- An unknown key is an error at load where it could turn a protection off (`auth.*`, `acquire.allow-unauthorised`,
  `query.*`), a warning elsewhere (B7).
- Every port, URL, limit and UI default is a key; the literal check for `:8000|5432|8100|unpkg` and the like is a
  compile-time rule (E-CONST).

## 3. Files and processes (G23, ADR 0037)

- Files only through `util.storage`'s named stores (`Location` as today) with rooted handles and relative paths; the
  file-system API (`java.nio.file`, `java.io.File`, channels, mapped buffers) is referenced only in
  `util.storage`'s infra part and the entry points (E-FS).
- Processes only through `util.process` (E-PROC): `ProcessBuilder`, `Runtime.exec` nowhere else.
- Outgoing HTTP only through `util.http` (one sttp backend with the proxy settings of #105, user agent, quotas, the
  record/replay hook of the testkit); `java.net` sockets and HTTP clients nowhere else (E-NET).

## 4. The structured log (ADR 0018-structured-log)

One writer, typed events (`RequestAnswered`, `ProviderCalled`, `Written`, `ProblemRaised`, `ToolCalled`, …), a
table and rolling JSON-lines files under the same ids, traced on the thread across jobs and runs. No free text, no
bodies, no secrets: events are records of newtypes and enums, so a `Secret` cannot be logged (it has no `Show`).
User output goes through `Console` (CLI) only; diagnostics through scribe; `println` and `System.out/err` nowhere
(E-OUT).

## 5. The native image (ADR 0035, G122)

- Both binaries are native images built by the project's own task on the pinned GraalVM; Sloth runs and is verified
  (ADR 0004).
- **Metadata is generated, not traced by hand** (G122): Kindlings derivations are reflection-free; the remaining
  reflective needs (Flyway's resource index, netty, pgjdbc, HikariCP) are listed by a build task from the class path
  and the bundled resources, and `--self-check` verifies the image holds every resource the list names. The tracing
  agent run remains a check in CI (its output must add nothing to the generated file), not the source.
- CI builds both images on every PR (#70); a PR that breaks the image fails.
- Reflection in our own code is a compile error (E-REFLECT): `getClass.getMethod`, `Class.forName`,
  `java.lang.reflect`, `ServiceLoader` outside `util.plugins`' discovery.
