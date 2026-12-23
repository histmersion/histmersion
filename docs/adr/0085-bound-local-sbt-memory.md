# 0085. Bound local sbt memory by concurrency, not by a bigger heap

- Status: accepted
- Date: 2026-12-23

## Context

On the owner's 48 GiB Mac every sbt server grew to about 10 GiB (an 8 GiB heap from `.jvmopts`). With eight lanes
and the pre-push queue, the machine went into compression and swap. The owner capped sbt for the whole machine with
`-mem 4096` in `~/.config/sbt/sbtopts` and said: "if 4GB is tight for running a suite, then we have a problem to solve
with our setup". CI keeps its 8 GiB heap.

A clean root `Test/compile` under that cap, measured on 2026-12-23 on a busy machine (35–45 % free memory), showed:

- **The heap filled.** There was a Full GC at `4096M->2252M`, a 1.6 s pause. The live set was about 2.3 GiB, and the
  rest was garbage from many compiles running together. sbt's default allows one compile per core, so up to 14.
- **Metaspace was about 1 GiB on top of the heap** (`jcmd VM.metaspace`: 1350 class loaders, 133k classes).
  `VM.classloader_stats` traced about 690 MB of it to 58 live `dotty.tools.io.AbstractFileClassLoader`s. These are the
  Scala 3 macro class loaders: one per compiler run, each loading the macro libraries (Kindlings, Hearth, Iron,
  Chimney) again. The number alive at once follows the number of compiles running together. sbt's cached compiler
  loaders held another 165 MB.
- **The footprint reached 6.2 GiB** (top's MEM, which counts compressed pages): 4 GiB of heap, about 1 GiB of
  metaspace, up to 0.5 GiB of code cache and about 108 threads. `ps` RSS is useless on macOS under pressure. It showed
  69–900 MB for the same process, because compressed pages are not resident.
- **The launcher drops the repository's settings.** The sbt launcher's `-mem N` strips `-Xmx`, `-Xms` and `-Xss` from
  `.jvmopts` and adds `-Xms=N -Xmx=N -Xss4M`. The server compile crashed with SIGSEGV on 4 MB stacks. Because `-Xms`
  equals `-Xmx`, an idle server can never give its heap back.
- **Stainless forks are unbounded.** `Verification` forks `stainless.Main` (z3 inside it) for every verified part and
  canary directory, with no `-Xmx` and no limit on how many run at once. The JVM's default heap is a quarter of RAM:
  about 12 GiB here, and 4 GiB on CI's 16 GB runners.
- Forked test JVMs were already bounded: `-Xmx2g` each, at most 3 at once (`Tags.ForkedTestGroup`). The test
  database's Hikari pools were already small (`minimumIdle=1`, test pools of 4, a session pool of 1).

Another lane's clean root `Test/compile` under the same cap compiled every module except `server/Test` (352 sources),
which ran out of heap.

## Decision

When `CI` is unset, `LocalLimits` in `project/enforcement` restricts sbt to:

- 3 compiles at once (`Tags.Compile`). This bounds both the compilers' heap and the macro class loaders' metaspace.
- 2 forked test JVMs at once (`Tags.ForkedTestGroup`). Their heap stays 2 GiB, so tests take at most about
  2 × 2.5 GiB.
- 1 Stainless fork at once (the `stainless-fork` tag on `verify` and `verifyCanaries`), with `-Xmx4g`. That is the
  heap CI's runners already give Stainless by default, and CI proves it enough.

CI keeps its values: 3 forked test groups, compiles and Stainless forks bounded only by sbt's defaults, and
Stainless's default heap.

A repository `.sbtopts` adds `-J-Xss16m -J-Xms1g`. The launcher reads it after the machine's sbtopts, so it overrides
the `-Xss4M` and `-Xms` that a machine `-mem` sets. On CI, which has no machine sbtopts, `.jvmopts` still gives the
8 GiB ceiling; only the initial heap rises to 1 GiB.

A `-mem` given on the command line is read after `.sbtopts` and evicts these flags again. Anyone who passes one must
put `-J-Xss16m` after it, as the pre-push queue does.

We do not raise the heap. If `server/Test` still does not compile in 4 GiB once the concurrency limits apply, the
fix is structural: split the server's test sources into smaller compile units (separate test projects along the
server's features) until each compiles within the cap. The measurement on a quiet machine decides this.

## Consequences

A local clean build compiles fewer modules in parallel, so it takes longer on an idle machine. In exchange it fits
under the cap beside other lanes. The total local budget stated for a full check is about 5–6 GiB for the sbt server,
about 5 GiB for at most two test JVMs, and 4 GiB plus z3 for at most one Stainless fork. Not all three peak together,
because compiles, proofs and tests mostly run in different phases. Before/after measurements of the full check (wall
time, peaks, Postgres backends) are still to be taken on a quiet machine.

## Code

`project/enforcement/LocalLimits.scala`, `project/enforcement/HistmersionBuild.scala` (`concurrentRestrictions`),
`project/enforcement/Verification.scala` (the Stainless fork's heap and tag), `.sbtopts`, `.jvmopts`.
