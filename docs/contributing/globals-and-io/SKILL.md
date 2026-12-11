---
name: globals-and-io
description: Use when Histmersion code needs the time, environment, locale, files, processes, HTTP, threads or prints output.
---

# Globals and I/O (G15, G23, G81, G88, G101)

- **No globals.** Never `System.getenv`, `sys.props`, `Instant.now()`, `Clock.system*`, `user.home`, or a case
  conversion without `Locale.ROOT`. The entry point builds a `SystemContext` and passes it on; tests use
  `Clock.fixed`.
- **Time and ids:** time is an `Instant`; ids come from an injected source.
- **I/O goes through util:** files via `util.storage`, processes via `util.process`, HTTP via `util.http`, threads
  only in `util.runtime`. No I/O in domain code, and no reflection.
- **Output:** user output goes through `util.console.Console`, passed with `using`, and only in CLI command code.
  Never `println`. Diagnostics go through scribe.
- **Data on the wire** is formatted with `Locale.ROOT`.
