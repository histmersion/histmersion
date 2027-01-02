# 0126. Link Scala.js in batch mode on CI, so the sbt server keeps no linker state

- Status: accepted
- Date: 2027-01-01

## Context

CI's server shard kept failing on munit's 30 s timeout, in tests that normally take well under a second: first
`LabelRenameMcpSuite`, `InMemoryCurrencyWorkflowSuite` and `InMemoryResearchWorkflowSuite`, then
`RequestAttributionSuite` and `RestoreRoundTripSuite` (next's run 53182470505, at bab6ae8c89). The thread dumps that
`TimeoutThreadDump` logs showed no deadlock, no blocked pool and no stuck test thread in either forked JVM. The dumps
are taken when sbt receives the suite's events, after the suite has finished, so they show the next suites running.

The job log showed where the time went:

- For 32 s before the failure, nothing at all was logged: no forked JVM and not sbt. The normal rate is several lines a
  second.
- The silence ended with sbt's GC warning: `In the last 92 seconds, 31.046 CPU seconds (34.1%) of GC pause were spent
  in GC. [Heap: 0.49GB free of 8.00GB, max 8.00GB]`.
- Earlier in the same test phase, the sbt server spent 85–97 % of its time in GC, with 0.17–0.49 GB of its 8 GB heap
  free. The green runs before it show the same thrashing (12 warnings in run 53150346548). That run ended with
  1.2 GiB of swap in use on the 16 GB runner.

A pause that long means a full GC over a heap that was partly swapped out. While sbt is paused, it stops reading the
forked JVMs' output. Those JVMs log a lot, through Hikari, Flyway and Netty, so they block writing to the full pipe,
and whichever test is running at that moment times out.

The test phase is a separate sbt invocation (`scripts/enforcement/suites.sh`). It compiles nothing; the cache serves
the classes. It does link the test programs of all 24 Scala.js modules, in both shards, because `testOnly` runs on the
root aggregate. On CI every link runs: the remote cache does not hold link outputs. sbt-scalajs keeps each module's
linker in a `CacheBox`, together with its incremental state (the analyzer's infos and the optimizer's trees), for the
whole sbt session. Measured on 2027-01-01 with a 4 GiB sbt server, as a `GC.class_histogram` after a full GC:

| | heap after loading the build | after linking `web`'s tests once |
|---|---|---|
| incremental linking (the default) | 529 MB | 1,829 MB |
| batch mode | 589 MB | 1,311 MB |

In an earlier run, a session that had linked 14 of the smaller modules grew from 1.3 GB to 3.0 GB live, and then ran
out of heap. The part batch mode does not free is the IR cache (`org.scalajs.ir.Trees`). The modules share it, so it
grows with the distinct IR they read, not with the number of modules.

## Decision

When `CI` is set, every Scala.js part links in batch mode
(`scalaJSLinkerConfig ~= (_.withBatchMode(LocalLimits.linkerBatchMode(sys.env)))`). The linker then drops its
incremental state after each link. A CI run links each program only once, so it loses nothing.

Locally, linking stays incremental: a developer relinks the same module many times in one session, and the local sbt
cache serves most links anyway.

We do not raise munit's timeout and do not raise sbt's heap. The runner has 16 GB for sbt, three forked test JVMs of
2 GiB each and the test database. A bigger heap only adds to the swap.

## Consequences

The sbt server of each CI shard keeps several GB less, so it should not need full GCs, or swap, in the test phase. A
link's output on CI is the same as before. The linker configuration's fingerprint changes, so the next CI run relinks
every module once.

If the server shard still thrashes, the next step is to stop it from linking the JS modules at all. Its filter selects
none of their suites, and the others shard runs them.

## Code

`project/enforcement/LocalLimits.scala` (`linkerBatchMode`), `project/enforcement/HistmersionBuild.scala` (the Scala.js
parts' settings).
