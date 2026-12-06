# Runtime: concurrency, configuration, files, processes, logging, native image

## 1. One background runtime (G80–G82, ADR 0040)

- Direct style on Ox: virtual threads in structured scopes. **Only `util.runtime` creates threads** (`Thread`,
  `Executors`, `forkDaemon`, `forkUnsupervised`, timers); every other area asks it for a named, supervised worker
  (`Runtime.worker(name)(loop)`) that carries the configuration generation it was started under and stops with it.
  A shutdown test asserts that no `histmersion-*` thread survives `stop()`.
- **Resources are lent, never returned** (G80): a process session, a connection, a temporary directory and a store
  handle are reachable only inside `use(resource => …)` brackets; there is no public method returning an
  `AutoCloseable`, and the lent resource is a capability that cannot outlive its bracket (§2).
- **Shared mutable state is confined** (G82): an `AtomicReference` over an immutable record, owned by one class; no
  `var` outside a method body, no `@volatile`, no `synchronized` outside `util.runtime`.
- **The scheduler tick never blocks** on I/O (#130): a candidate search or upstream call is a job the tick enqueues; the
  tick reads only state.
- The stall watchdog halts, interrupts, then kills (ADR 0021); a process's output is read to the end before its exit is
  reported (ADR 0022); `NonFatal` only, an interrupt is named where it is relied on.
- Background jobs run on `util.jobs`' pool and record through `JobRecords`; agent runs through `JobRuns`; both survive
  a restart through their stored state.
- No sleeping in tests (G103): tests wait on a condition with a deadline from an injected clock, or on a latch.
- **The hot component graph** (ADR 0040; as built in M1, `util.runtime`): `Plan` is the pure part (declared nodes,
  their dependencies and settings keys; the order, a node named twice, an unknown dependency, a cycle with its path;
  the nodes a changed key rebuilds, with their dependents, keys overlapping by whole segments). `Graph[C]` holds the
  nodes (`Hot[A]`, each with its `Hot.Release[A]`); `reload(config, changed)` builds the plan into the next generation
  and publishes it whole, or publishes nothing and releases what it built (a `Left`, or a non-fatal exception, which
  is thrown on). A reader pins the current generation explicitly (`graph.pinned { hot.value }`, a context parameter
  rather than master's thread-local, so work forked inside the pin reads the same generation); a superseded value is
  released when no live generation (pinned or current) reads it. Builds and pinned work are pure functions (E-PURE),
  as worker loops are: capabilities reach them as context parameters. As built in M4 (lane 2): a `Graph[C, L]` lends
  `L` (`Graph.Unlent` for none) to every build: `node(…)(build)(using release, lent: L^)` and
  `reload(…)(using lent: L^)` take it from their caller and a build is `Hot.Building[C, A] -> L^ ?-> Either[Problems,
  A]`; the type argument names the capability's class without its capture set (`Graph[Layers, Http^{}]`), so each build
  receives the capability as its own parameter (a type argument carrying `^` is boxed, and a build using it would
  capture the caller's root). A build also reads `previous` (the value it replaces; `None` on the first build) and
  `changed` (the reload's changed keys that overlap its own). The caller that holds the lent capability is itself
  capturing: the server's `Reloading` holds `Http`, so `SettingsService`, `SettingsControllers`, `SettingsHandlers` and
  `Registry.rest`'s handlers are `^`-typed, and a pure `Scope.supervised`/`Scope.lending` body reads only values taken
  out of the composition before it (the server opens `Http` inside its supervised scope). A superseded value no
  generation reads is
  released only once its `Hot.Release.use` says `Idle` (master's `idle`: a pool with a connection out is `Busy`);
  until then it is draining (`graph.draining`), settled again on every unpin, reload and `draining` call.
  `reload(config, changed, drain)` waits up to `drain` (`config.drain-seconds`) on the graph's injected clock, woken by
  every unpin and polling the busy values, and answers `Graph.Reload` (the generation, the rebuilt nodes, what is
  still draining, the publish hooks' refusals as notes). A node's `Hot.Publish` (master's `onPublish`) runs after the
  swap, pinned to the new generation, for the nodes the reload rebuilt; a refusal is a note, never a rollback. A node's
  value is read at use through `Live[A]` (`Live.of(graph, hot)`: pinned to the current generation for that one read;
  `Live.fixed` in tests). The server's graph is a `Graph[Layers, Http^{}]`; its first node is the personal list limit
  (`Composition.listLimit`, keys `histmersion.personal`). `server.Reloading.reload()` rereads the user file
  (`Layers.reread`), takes the resolved leaves that differ as the changed keys (`Layers.changed`) and calls
  `Graph.reload` with `config.drain-seconds`; `POST /api/config/reload`, the settings write's `reload` flag and the
  watcher call it. The watcher (`util.storage.Watcher`, `config.watch`, off by default) reads the file every
  `config.watch-debounce-ms` and reports a change once it has held still for one more period; a file it cannot read
  is skipped, never read as removed.

## 2. Structured concurrency under capture checking (owner, 2026-12-04)

The structured-concurrency rules of §1 are compile errors through capabilities and capture checking, as the VirtusLab
post on Ox's `fork` shows (`capabilities.md` §1 has what it says and the flags). Ox 1.0.2 is not capture-checked yet
(the post: Ox "will become capture-checked once capture checking becomes stable"), so `util.runtime` is the only part
that names Ox and gives everyone else its own capabilities:

```scala
package com.histmersion.util.runtime

final class Scope private[runtime] (ox: ox.Ox) extends SharedCapability

def supervised[A](body: Scope ?=> A): A
def fork[A](body: ->{any.except[Control].except[Tx]} A)(using scope: Scope): Fork[A]^{scope}
def worker(name: Worker.Name)(loop: Scope ?=> Unit)(using Generation): Worker
```

| misuse | today | under capture checking |
|---|---|---|
| a fork outside a scope | E-THREAD (only `util.runtime` creates threads) | `fork` needs a `Scope` (plain Scala 3, the post's step 1) |
| the scope escaping in a closure (`supervised { () => fork(…) }`) | runtime failure after the scope ended | "Capability … outlives its scope" (step 2) |
| a `Fork` handle returned from its scope | runtime failure | the same error: `Fork[A]^{scope}` captures the scope (step 3) |
| `break` to a `boundary` outside the fork | silently lost exception | `any.except[Control]` (step 4) |
| a transaction used from a fork (another thread on the same connection) | review | `.except[Tx]` |
| a process session, temporary directory or stream used after its bracket | E-CLOSEABLE for the JDK types | the resource is a capability lent by `session`/`temporary`; returning it or a closure over it is the escape error |
| a `var` shared between the parent and a fork | E-MUTABLE | unchanged: separation checking (the post's step 5) needs a nightly compiler and is not adopted (`capabilities.md` §2) |

A worker's loop receives the `Scope` of its generation; stopping the generation ends the scope, so no worker survives
a reload or `stop()` by construction, and the shutdown test of §1 stays as its proof.

## 3. Configuration (G15, G121, B7, ADR 0006)

- Precedence unchanged: environment > the user file > `reference.conf`; `${?HISTMERSION_*}` per key; parsed without
  `ConfigFactory.load()`, eagerly, on the main thread (native image).
- Each area's config part reads its settings record (`derives ConfigReader`); the domain never sees config.
- **Every setting is classified** `Live` (read at use through a `Setting[A]` handle), `Rebuilt` (its components are
  rebuilt by the hot graph on change) or `SetOnce` (needs a restart) — in its declaration, which generates the
  settings page's contract (`settings.json`) and the reload plan. A component that keeps a config value beyond its
  build is a compile error: components receive `Setting[A]` handles or values of their own generation, never the
  `AppConfig` (G121).
- An unknown key under `histmersion` is an error at load and at reload, naming it (owner 2026-12-05, stricter than
  B7, which asked it only where it could turn a protection off); a key outside the root is a warning; an unknown
  key in a plugin's block fails that plugin. `db.url` has no default: the server starts only on a database it is
  told to use.
- Every port, URL, limit and UI default is a key; the literal check for `:8000|5432|8100|unpkg` and the like is a
  compile-time rule (E-CONST).

## 4. Files and processes (G23, ADR 0037)

- Files only through `util.storage`'s named stores (`Location` as today) with rooted handles and relative paths; the
  file-system API (`java.nio.file`, `java.io.File`, channels, mapped buffers) is referenced only in
  `util.storage`'s infra part and the entry points (E-FS).
- Processes only through `util.process` (E-PROC): `ProcessBuilder`, `Runtime.exec` nowhere else.
- Outgoing HTTP only through `util.http` (one sttp backend with the proxy settings of #105, user agent, quotas, the
  record/replay hook of the testkit); `java.net` sockets and HTTP clients nowhere else (E-NET).

### 4.1 Process time limits (lane 2, 2026-12-05; as built)

Today `ProcessSession.run` (util.process infra) reads the tool's output with `readAllBytes` and then `waitFor()`: a
tool that hangs, or that never closes its output, holds the caller's thread for ever. Master bounded every run
(the converter's, `calibredb`'s, the vault tools') with a time limit and a kill. The design:

- **What a caller states.** Each tool's `Run.Limits(time: Run.Time, output: Run.Output, grace: Run.Grace)`, from
  its own settings (each tool's `…-timeout-seconds` key, as on master; no default in code, E-CONST), given once to
  `Processes.launching(limits: Map[Tool, Run.Limits])` by the composition. A session of a tool the map does not name
  refuses every run as `Unbounded` (Fault): no tool runs without limits. `run(arguments)` keeps its signature, so the
  `SessionEscapes` capture canary, which the base branch's canary suite compiles against the pull request, still
  compiles without the flag. The model part owns `Run.Limits` and the outcomes; `Scripted` sessions answer as
  scripted.
- **Who waits, on which thread.** The session reads the output on a fork and waits for the exit on the caller's
  thread. Each run opens its own `Scope.supervised` (util.runtime; util.process already sees it), so the reader fork
  cannot outlive the run (§2: the session is a capability, and the scope's body captures nothing of it). `run` forks
  the reader (`readNBytes(output + 1)`, so an output over the limit is known without reading
  it all), then `process.waitFor(time)` — the JDK's own timed wait, no sleep (E-SLEEP) and no clock read (E-GLOBAL).
- **What a limit does** (ADR 0021's order: ask, then force). Past `time`: `destroy()` (SIGTERM), a grace of
  `Run.Grace` (the tool's, beside its time) for the tool to exit, then `destroyForcibly()`; the reader then meets end
  of stream and is joined (ADR 0022: output is read to its end before an exit is reported). A grandchild that keeps
  the pipe open after the kill still holds the reader until it exits: not bounded yet. An output over `output` is
  seen by the reader, which stops the tool the same way. A closed session (`close`, a supervised scope ending on an
  interrupt) kills what is still live, as today.
- **The outcomes** (`ProcessProblem`): `TimedOut(tool, time)` → `Unavailable` (the tool did not answer in time; a
  retry may), `OutputTooLarge(tool, output)` → `Fault` (the caller's limit is wrong for the tool, or the tool
  misbehaves), `Unbounded(tool)` → `Fault`; `NotStarted` and `Failed` stay. The output read before a kill is not
  kept: the model part, which owns the problems, cannot hold util.storage's `Content`.
- **Why not the alternatives.** Redirecting the output to a temporary file and waiting without a reader (one thread,
  no fork) needs a `java.io.File` for `ProcessBuilder.redirectOutput` in util.process, which E-FS refuses outside
  util.storage, and a store lending a redirect target is a wider API than one fork. Ox's `timeout` interrupts the
  waiting thread but neither kills the tool nor drains its output.
- **Proof.** `LaunchingProcessesSuite`: `sleep` past a 200 ms limit answers `TimedOut`; `yes` over the output limit
  answers `OutputTooLarge`; a tool that exits within its limits reports all its output, exactly at the limit too; a
  tool ignoring SIGTERM (`trap '' TERM`) is killed after the grace; a tool with no limits is `Unbounded`.

## 5. The structured log (ADR 0018-structured-log)

One writer, typed events (`RequestAnswered`, `ProviderCalled`, `Written`, `ProblemRaised`, `ToolCalled`, …), a
table and rolling JSON-lines files under the same ids, traced on the thread across jobs and runs. No free text, no
bodies, no secrets: events are records of newtypes and enums, so a `Secret` cannot be logged (it has no `Show`).
User output goes through `Console` (CLI) only; diagnostics through scribe; `println` and `System.out/err` nowhere
(E-OUT).

## 6. The native image (ADR 0035, G122)

- Both binaries are native images built by the project's own task on the pinned GraalVM; Sloth runs and is verified
  (ADR 0004).
- **Metadata is generated, not traced by hand** (G122): Kindlings derivations are reflection-free; the remaining
  reflective needs (Flyway's resource index, netty, pgjdbc, HikariCP) are listed by a build task from the class path
  and the bundled resources, and `--self-check` verifies the image holds every resource the list names. The tracing
  agent run remains a check in CI (its output must add nothing to the generated file), not the source.
- CI builds both images on every PR (#70); a PR that breaks the image fails.
- Reflection in our own code is a compile error (E-REFLECT): `getClass.getMethod`, `Class.forName`,
  `java.lang.reflect`, `ServiceLoader` outside `util.plugins`' discovery.
- Capture checking is a compile-time check; the M0 spike confirms the flag leaves the bytecode unchanged
  (`capabilities.md` §5). Code compiled at run time (a TACIT-style executor that compiles and loads an agent's code,
  `agents.md` §3) cannot run inside the closed-world image: it is a JVM sidecar process, as the converter is a Python
  one.
