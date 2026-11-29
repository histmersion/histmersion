# 0040. Concurrency, child processes and failures at the process edge

- Status: accepted
- Date: 2026-11-29

## Context

The server is direct-style Scala on Ox: virtual threads, scopes, no effect monad. It swaps components on a
configuration reload, runs background jobs on a pool, starts command-line AI runtimes and other child processes, and
writes files other processes read. Each of these met a failure (a hang, a lost write, a process that outlived its
step) that fixed how the code is shaped.

## Decision

**The hot component graph** (`server/hot`)
- Ox has no `Hotswap`, so the server has its own. A node is built from the config and its dependencies' current values
  inside its own Ox scope, on a thread of its own; what the build acquires is released when that scope ends, which is
  when the node's value is retired (or at once, when the build fails).
- A reload builds the nodes the changed keys concern, and everything depending on them, in order into a new generation
  beside the running one, and publishes it with one `AtomicReference` swap only when every node built. A failed build
  publishes nothing and closes what the reload built.
- A user pins a generation; a retired component is closed once nobody pins it and its own `idle` check holds (a pool:
  no connection out). The reload waits for that up to a bound, then reports what is still in use, which drains in the
  background and is never closed under its user. The pin is thread-local: the HTTP layer pins each request, and work
  handed to another thread carries its pin explicitly.
- A reload rebuilds the node that watches the configuration (when `config.*` changed) and closes its scope, so the
  reload runs on a virtual thread of its own, never on the watcher's fork.

**Jobs**
- A job worker outlives one bad job, a deep recursion included: `NonFatal` and `StackOverflowError` (its stack is
  unwound by then) are recorded as the job's failure and the worker takes the next id.

**Child processes** (`CliProcess`, `Runner`)
- One CLI process per step attempt: the user message on stdin, stdout read line by line as it arrives (a quota guard can
  stop the process mid-step), stderr kept for the error, a timeout, and the whole process tree killed on cancel.
- The timeout covers everything the call waits on (#1650, a step that hung for hours past its timeout): stdin is
  written from its own thread (a CLI that never reads it, given a prompt larger than the pipe buffer, blocked the write
  before the timeout started); the stream readers are joined with a bound (a grandchild that inherited stdout keeps the
  pipe open after the CLI exits); a kill takes the descendants first, then the parent, then checks again.
- The CLI is started as the leader of its own process group where the platform allows (`setsid`, else
  `perl -e setpgrp`), so a kill reaches a grandchild that outlived its parent, which `Process.descendants` no longer
  sees. It is wrapped only when the executable resolves, so a missing one still fails at start ("cannot run …"), not as
  the wrapper's exit status.
- macOS's process-table read (`sysctl KERN_PROC`) fails now and then while processes come and go ("Cannot allocate
  memory"): that look is skipped, and the next one (every poll, and again before each kill) sees the descendants.
- stderr is drained beside stdout: a full stderr pipe would block the child.

**Failures at the process edge**
- The server's entry points catch every `Throwable` and end the process with exit 3; otherwise the threads started so
  far could keep it alive.
- Under a LaunchAgent (launchd names its job in `XPC_SERVICE_NAME`) or a systemd unit (`INVOCATION_ID`) the service
  manager starts the server again when it exits with an error, so Settings can restart the server by ending it with
  that code.
- A broken configuration file stops the start: running on settings the user did not ask for is worse than not running.
  A reload reads the file again with the start's environment. The file's own values are checked, not what the
  environment leaves of them: a mistyped setting an environment variable happens to shadow is still a broken file.
- ServiceLoader's iterator is lazy and may throw per provider: plugin discovery walks it by hand and keeps going.

**Files and determinism**
- A content-addressed file is written to a temporary file, hashed, and moved into place only when the content is the
  name's SHA-256: whoever reads the directory trusts the name.
- A bundle's ids are UUIDs of version 8 (RFC 9562 "custom") made from the SHA-256 of their parts, so the same content
  from the same instance gets the same id and the bundle file stays deterministic.
- Planning a bundle's merge terminates: every round turns at least one writing line into a non-writing one, so it ends
  within as many rounds as there are decisions.
- A base-map archive replaced while a request reads it stays readable through its old channel (macOS and Linux keep
  it until closed); the old channel is closed later, after the requests that hold it.
- `backups.pg-bin-dir` wins when set (Homebrew's libpq is keg-only, so `pg_dump` is off `PATH` on a macOS machine);
  otherwise the search path, and the failure message says what to do.

**Tests**
- munit bounds only asynchronous tests by `munitTimeout`; a synchronous body that hangs stalled a whole run for hours
  (#865). `Bounded` runs every test body on its own daemon thread and fails the test once `munitTimeout` passes; the
  body's thread completes a promise directly, because waiting on munit's own execution context would deadlock on the
  thread that waits.

## Consequences

- A reload never leaves half a generation published, and never closes a component in use.
- A hung CLI, an orphaned grandchild or a full pipe cannot hold a step past its timeout.

## Code

`modules/server/.../server/hot/Hot.scala`, `modules/server/.../server/ServerGraph.scala` (the config watcher),
`modules/server/.../util/jobs/JobPool.scala`, `modules/server/.../server/agents/CliProcess.scala`,
`modules/cli/.../cli/Runner.scala`, `modules/server/.../server/Main.scala`, `modules/config/.../config/AppConfig.scala`
(the user file's check), `modules/plugin-host/.../pluginhost/PluginHost.scala`,
`modules/db/.../util/storage/ContentDirectory.scala`, `modules/files/.../util/data/exchange/BundleFormat.scala`
(`contentUuid`), `modules/core/.../util/data/exchange/BundlePlan.scala`,
`modules/server/.../util/basemap/BasemapService.scala`, `modules/server/.../util/data/backup/BackupService.scala`,
`modules/db/src/test/.../db/Bounded.scala`.
