# 0044. Storage lends process working directories as tracked capabilities

- Status: implemented coordinator decision, subject to owner review
- Date: 2026-12-06

## Context

The bundled converter runs Python in its installation directory. `ProcessBuilder` takes a `java.io.File`, which
capture checking does not track. Exporting that handle from `Files` fails E-CAPABILITY-MEMBER; constructing one in
util.process fails E-FS. The coordinator authorized a tracked directory bridge without changing either rule.

## Decision

`Files.directory(key)(work)` lends `Directory^` to a block. Its constructor belongs to util.storage infra. A mounted
store resolves the requested directory against its canonical granted root and refuses missing directories, files
and symlinks leading outside that root. Keys already reject absolute paths and parent traversal. The in-memory
store refuses a native process directory.

`Directory` extends the I/O capability classifier. Returning it or a closure retaining it from the lending block
fails capture checking. It carries a JVM handle visible only within `com.histmersion.util`; util.process passes
that handle directly to its private process builder. Neither util.storage nor util.process exports a public JVM
filesystem handle. No dependency edge, rule, suppression or shell working-directory substitute is needed.

The native working-directory API consumes a pathname. This does not provide an operating-system directory lock:
the bundle and its directory ancestors must remain stable while a child starts. Canonical resolution rejects
existing symlink escapes; it does not claim protection against concurrent filesystem replacement by another process.

The converter supervisor holds its granted store and borrows a directory for each child lifetime. Its server scope
owns the restart loop, health probes, output drain and child shutdown. Normal exit and cancellation stop the child;
the configured ten-second grace precedes forced termination. Exit retries double from one second to sixty seconds,
reset after more than a minute of life measured with monotonic time. Output is appended across restarts.
As on master, a refused process launch ends the supervisor loop; only a child that started and exited is restarted.

Standalone mode retains its configured HTTP converter. Enabled or detected bundled mode uses the bundled Python,
loopback port, offline-model environment, data directory and uploads directory. An explicitly supplied
`HISTMERSION_RUNTIME` prevents automatic bundle detection; its configured true value still enables supervision.

## Evidence

Storage and process suites cover containment, interpreter symlinks, append behavior and the actual child working
directory. The supervisor suite covers restart, refused starts, health/log failures, absent Python and a bundled
stub executable's complete arguments, environment and log output. Server startup tests exercise the composition
hook. The opt-in real-converter database suite uses the supervisor, converts the synthetic PDF into stored text and
chunks, and verifies that the HTTP sidecar stops when the scope ends.
