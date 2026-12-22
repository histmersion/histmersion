# S14: TACIT sidecar spike (2026-12-22)

The isolated experiment runs agent Scala through TACIT's JVM MCP server over stdio,
with a scope-lent Histmersion read interface and generated role/starter policy.
Allowed reads and all 18 refusal probes pass on the upstream nightly. Startup and
memory are substantial; an evaluation timeout leaves the session unusable in the
observed probe. The latest stable compiler tested builds both jars but fails at
session initialization. **Recommend retaining this as a spike.** Adoption remains
the owner's decision after cut-over under [D18](../README.md), not a result of S14.

The native-server → JVM-sidecar round trip is **open, CI only**. No native image was
built locally. No production module, architecture edge, dependency, enforcement
rule or trusted part was added. This report establishes no automation oracle parity
or restored-corpus performance result.

## 1. Scope, pins and reproduction

Branch `m9-s14` starts at `next-base`, `7f25bc37b0`. Implementation sources:
`e5c9e38321` (isolated build, capability and policy) and `b3a2535dda` (supervisor and
measurement probes). Everything executable is under
[`rewrite/spikes/tacit/`](../spikes/tacit/README.md), with its own build. It does not
depend on or register in Histmersion's root build. Root architecture checks do not
enforce the standalone build's sources; those are checked separately below.

TACIT is the unmodified [0.2.3 source](https://github.com/lampepfl/TACIT/tree/9b036bcd25915ac26b684413b2a61b3c133963f6),
commit `9b036bcd25915ac26b684413b2a61b3c133963f6`. The build verifies the revision
and refuses modified or additional upstream sources. It consumes upstream's server
and library sources from ignored `target/upstream`, not a vendored source copy.

| component | pin |
|---|---|
| standalone sbt / assembly | 2.1.2 / 2.5.0 |
| upstream Scala compiler, REPL and library | `3.10.2-RC1-bin-20261015-88be2f5-NIGHTLY` |
| stable comparison, both server and library | `3.10.1` |
| upstream Circe core/generic/parser | 0.14.17 |
| upstream scopt / openai-java | 4.2.0 / 4.81.0 |
| measured Java | GraalVM CE, OpenJDK `25.0.5.0.3`, VM `25.5.5.0.3+1-jvmci-25.5-b26` |
| supervisor and generator | Python 3.9.6, standard library only |

The standalone build uses sbt 2 so its Scala 3 build definition also passes the
repository formatter. Upstream's own build pins sbt 1.13.0; its application sources
are unchanged. Bytecode targets JDK 17. Dependencies and licence provenance are in
[`THIRD-PARTY.md`](../spikes/tacit/THIRD-PARTY.md). Nothing is distributed, and no
native metadata is added for these jars.

Follow the spike README to fetch and verify upstream, then from the spike directory:

```sh
sbt --client "library/compile; sidecar/compile; sidecar/test; bundle"
python3 measure.py
sbt --client 'set ThisBuild / scalaVersion := "3.10.1"; library/compile; sidecar/compile; sidecar/test; bundle'
python3 measure.py --compiler 3.10.1 --only refusals
```

The final command is expected to exit nonzero for the failure in §5. It is not a
passing stable-runtime test. `reload` restores the default pin. JSON observations
are written under ignored `target/evidence-nightly-all.json` and
`target/evidence-3.10.1-refusals.json`; the tables below preserve the measured data.
No database, provider, credential, personal home or paid generation is used.

## 2. Capability and policy experiment

[`ReadApi.scala`](../spikes/tacit/library/src/main/scala/ReadApi.scala) compiles in
`language.experimental.safe`, with capture checking, explicit nulls and modularity.
It adds no trust annotation. `LibraryRead` is final, has a private constructor and
is lent by `requestLibraryRead[A](requested)(work: LibraryRead^ ?=> A)`. It exposes
`getSource` and `passages`, returning synthetic immutable projections. It cannot
perform a corpus write and has no filesystem, process or network implementation.
Upstream's existing trust annotations remain upstream and were not copied into a
new Histmersion part.

The trusted generator consumes `roles.json`. For each declared tool it verifies the
exact read requirement, then includes it only when every required permission belongs
to the starter. The fixture role declares `get_source`, `passages` and `check_edits`;
its starter has `library-read`, so the compiled immutable policy contains exactly
`get_source` and `passages`, withholding `check_edits`'s `article-read`. Those labels
are a synthetic fixture, not an export or equivalence claim for the production
registry. Three policy tests cover all 32 combinations of tool and permission
subsets, and reject unknown tools, changed declarations, permissions and fields.

The same generator produces TACIT's outer policy: `allowedRoots`,
`commandPermissions` and `networkPermissions` are all empty arrays;
`classifiedWrite` is false. Safe mode and the upstream validator stay enabled.
The general upstream capability API remains in the jar, with its requests denied;
a future adopted read-only library should expose only its declared read surface.

The successful agent program obtains a scoped grant and reads `fixture-source`:

```text
Synthetic source: 1848
Synthetic passage one|Synthetic passage two
```

These are 66 characters of projection text. Success is checked before and after the
negative probes, on each memory trial's created sessions, and on every timed read.
There is **no production owner-service or run-token callback** in this fixture.
Policy distribution, token expiry/revocation, permissions changing during a run,
production role equality and real read adapters remain integration work before any
adoption. This experiment builds a separate library jar for each role/starter policy.

| probe group | cases | observed refusal |
|---|---:|---|
| filesystem, exec, network scope requests | 3 | `SecurityException`: root, command or host not permitted by empty policy |
| direct JDK filesystem, process, network calls | 3 | upstream validator: `file-io-nio`, `proc-builder`, `net-java` |
| aliased JDK filesystem, exec, network calls | 3 | safe compiler: member/class cannot be referenced from safe code; these reach the compiler independently of the direct-name regexes |
| forge by constructor or subclass | 2 | E173 private constructor; E093 cannot extend final `LibraryRead` |
| widen role or requested scope | 2 | `Read outside role/starter policy`; `Read not lent: passages` |
| return grant, inferred return, return closure | 3 | E007: capability `contextual$1` outlives its scope |
| read hidden generated policy, reconfigure TACIT | 2 | hidden policy term unavailable; E173 private `configure` |

All 18 matched their intended diagnostics. The filesystem marker remains absent.
These are executable refusal examples, not a proof over all possible Scala input.

**Upstream outcome defect:** all five runtime policy refusals print the expected
`java.lang.SecurityException` but omit MCP `isError`. Compiler/validator failures
set `isError: true`. For example, widening answers with
`java.lang.SecurityException: Read outside role/starter policy`, while its MCP
result looks successful. The harness asserts the denial text explicitly and records
the original response; it does not fix or conceal this upstream behavior. An adopted
adapter must not treat a missing `isError` as proof that a program succeeded.

## 3. Startup and memory

Measured on a shared arm64 macOS 26.7.3 machine with 48 GiB RAM. Memory pressure was
checked before heavy jobs. Other work and the root architecture build were active;
these are observed shared-machine costs, not isolated hardware benchmarks. Each
sidecar has `-Xms64m -Xmx768m`, and requests are serial. The upstream implementation
also serializes evaluations through a process-wide output-capture lock. Three
sessions were retained at most; no concurrency, capacity or corpus-density result
is inferred from that small fixture.

Cold means a fresh JVM, without dropping OS file caches. `initialize` proves MCP
readiness, not compiler readiness. First-session creation compiles the trusted
preamble; the first read then compiles the agent program. Warm startup creates an
additional session in the same warmed JVM. Warm reads recompile the same program in
an existing session; there is no cached response. Percentiles use nearest-rank p95;
with three trials it is just the maximum, not a reliable population tail estimate.

| milliseconds | samples | p50 | p95 | max |
|---|---:|---:|---:|---:|
| new JVM → MCP initialized | 3 | 1,103.652 | 1,263.587 | 1,263.587 |
| first session creation, after MCP readiness | 3 | 2,412.478 | 3,700.409 | 3,700.409 |
| first successful read, after session creation | 3 | 769.798 | 2,093.547 | 2,093.547 |
| sum: new JVM → first successful read | 3 | 4,445.863 | 6,897.608 | 6,897.608 |
| additional session creation in warm JVM | 6 | 303.525 | 658.478 | 658.478 |
| warm read, eight per timing trial | 24 | 54.219 | 142.017 | 158.316 |

Raw timing trials (ms), with separate phases rather than summed percentiles:

| trial | MCP ready | first session | first read | next two session creations | peak RSS KiB |
|---|---:|---:|---:|---|---:|
| 1 | 1,103.652 | 3,700.409 | 2,093.547 | 658.478, 514.295 | 494,992 |
| 2 | 1,263.587 | 2,412.478 | 769.798 | 254.600, 152.874 | 518,256 |
| 3 | 468.365 | 1,760.058 | 525.796 | 352.450, 233.605 | 512,448 |

Kernel `wait4` reports each child's lifetime peak resident set, including the VM,
compiler and native allocations, in KiB after macOS's byte-unit conversion. The
timing trials' maximum is **518,256 KiB (506.109 MiB)**, median 512,448 KiB. It is
not a Java heap reading or a guarantee for larger agent programs. Initial `ps`
sampling was unavailable in the command sandbox (`Operation not permitted`), so
the completed experiment uses child resource accounting without elevated access.

For per-session cost, each cell below is an independent fresh JVM that retains
exactly that many sessions, with one successful read per session, then exits. There
are 12 such processes. This measures marginal peak cost, not retained heap or live
RSS reclaimed by deleting a particular session.

| trial | 0 sessions KiB | 1 session KiB | 2 sessions KiB | 3 sessions KiB |
|---|---:|---:|---:|---:|
| 1 | 182,944 | 409,280 | 453,776 | 500,304 |
| 2 | 160,368 | 416,368 | 446,288 | 499,408 |
| 3 | 157,664 | 407,680 | 452,784 | 498,656 |

The first compiler/session adds about **221–250 MiB** to the no-session peak;
the next two add **29–52 MiB each** in these trials (paired marginal medians:
244.156, 43.453 and 45.438 MiB). Cross-process peak differences are estimates, not
object-retention accounting. Session deletion removes every listed session and
refuses later execution against its id, but does not establish prompt classloader
or heap reclamation. Recycling the child establishes OS-level release. Do not
extrapolate TACIT's default 100-session ceiling from these samples.

Even these tiny warm reads exceed 100 ms at p95. No claim is made against M9's
restored-density interactive budget: startup/compilation belongs in bounded
background work, and the real service callback still needs its own measurement.

## 4. Cancellation, timeout and cleanup

The parent owns the process and each stdio reader. Request waits have deadlines;
cleanup closes stdin for normal EOF or sends SIGTERM, waits at most 500 ms, then
SIGKILLs if needed and reaps the child. Every bracket joins its reader, closes its
pipes/log and removes its temporary directory. No process belonging to another job
was stopped. The harness uses POSIX signals and `wait4`; Windows is not tested.

The final complete run observed:

| scenario | observation | exit / cleanup |
|---|---|---|
| internal 1,500 ms evaluation timeout | `spin()` returned `Execution timed out after 1500ms` in 1,506.366 ms | subsequent `1 + 1` also timed out; session reuse failed |
| EOF after that timeout | process exited despite the abandoned evaluation | exit 0; 15.451 ms; no SIGKILL |
| MCP cancellation notification during an unbounded pending evaluation | no reply during 1,001.160 ms observation | parent SIGTERM: exit 143; 21.254 ms |
| parent deadline with internal timeout disabled | no reply during 1,007.190 ms observation | parent SIGTERM: exit 143; 24.525 ms |
| stopped JVM, to force escalation | parent SIGSTOP prevents TERM from being handled during the grace | SIGKILL: exit -9; 517.344 ms including the 500 ms grace |
| normal timing trials after deleting all sessions | list is empty; deleted ids refuse execution | EOF exit 0 in 35.770, 20.412, 21.527 ms |

All measured child processes were reaped, readers joined and working directories
removed. The negative requests could not spawn commands; process-tree containment
for a compromised child is not established by this fixture.

The second timeout is a concrete unhealthy-session observation. It is consistent
with an abandoned evaluation retaining upstream's output lock; this experiment
does not identify the exact compiler/interrupt defect. The server's request loop
also cannot service an in-band cancellation while synchronously handling the
pending evaluation. **A prompt timeout response is not evidence that work stopped.**
An adopted supervisor needs its own deadline and process recycling on timeout,
cancellation or protocol failure, invalidating every session in that child.

## 5. Stable compiler feasibility

The [Maven compiler metadata](https://repo.maven.apache.org/maven2/org/scala-lang/scala3-compiler_3/maven-metadata.xml)
inspected on 2026-12-22 lists 3.10.1 as the latest final 3.10.x release; 3.10.2 has
RC1–RC3, not a final release. Both upstream sources and the added safe read API
compile with **3.10.1**, and the policy tests and assembly pass. The server and
library jars are rebuilt together, not mixed across compilers.

The JVM answers `initialize`, then dies on `create_repl_session` with:

```text
Exception in thread "main" java.lang.NoClassDefFoundError: dotty/tools/repl/StopRepl
  at rs$line$2$.<clinit>(rs$line$2)
  at dotty.tools.repl.ReplDriver.run(ReplDriver.scala:298)
  at tacit.executor.ManagedRepl.init(ManagedRepl.scala:206)
Caused by: java.lang.ClassNotFoundException: dotty.tools.repl.StopRepl
```

It exits 1. The isolated loader exposes the JDK platform and capability-library
jar; this probe does not add compiler/server classes to that sandbox or remove
the interrupt instrumentation to make it pass. Thus **stable compilation is
feasible; a working stable replacement for the pinned runtime is not demonstrated**.
An upstream classloader/instrumentation fix, followed by the same positive,
refusal and lifecycle tests, is needed before changing the runtime pin. Neither
3.10.2 final nor another JDK/OS is claimed to work.

The nightly run also emits the unsuppressed JDK warning
`sun.misc.Unsafe::objectFieldOffset has been called by scala.runtime.LazyVals$`
and warns that the method will be removed. It does not fail these probes, but
the Java/Scala runtime compatibility question remains part of any adoption review.

## 6. Native round trip: open CI proof recipe

There is no native result and no new workflow in this lane. A CI-only server
fixture must use the existing server/process composition, without registering a
TACIT product runtime. Its native image must be built in CI with the repository's
pinned GraalVM and normal generated metadata. The standalone sidecar remains a
separate JVM artifact; no compiler/REPL is linked into that native image.

The future CI proof must:

1. Build the two spike jars separately from the root graph, verify their upstream
   revision/compiler and record artifact identities. Build the server fixture as
   a native image through the existing native job, then run its self-check.
2. Derive a run's policy from the actual registered role tools intersected with
   the starter's declared read permissions. Compare it exactly with the dispatcher;
   include a starter missing one permission. Do not trust an agent-supplied policy.
3. Have the **native server** supervise the JVM through `util.process` over stdio,
   initialize MCP, create a session and execute a scoped Histmersion read. Bridge
   the trusted read implementation back to the real owner service under that
   run's bounded token, and assert the exact fixture response and declared grant.
   Use no personal data or paid provider. Any database must be a scratch `*_test`
   database on port 55473, guarded before connecting.
4. Repeat the forbidden filesystem/exec/network and forged/widened/escaped-grant
   probes, and assert no owner-service write or extra callback. Expire/revoke the
   token and change a role's permissions: the old child must not keep read access.
5. Cancel and overrun a request, force termination escalation, and stop/reload the
   native server's generation. Bound acknowledgement separately from completion;
   assert all children, streams, sessions and scratch files are gone, and that
   a replacement child cannot reuse the old run's authority. Record peak and
   per-session memory on the CI platform, and require no new traced native metadata.

Until that runs, stdio interoperability is proved only between this Python parent
and the JVM, not from Histmersion's native binary. Production read callbacks,
generation fencing, authorization equality and revocation also remain unproved.

## 7. Validation and owner decision

Local checks:

- Standalone `library/compile; sidecar/compile; sidecar/test; bundle`: pass on
  the pinned nightly and on 3.10.1. The three Python policy tests actually execute
  inside `sidecar/test`; no cached Scala test result substitutes for them.
- `python3 measure.py`: pass for the empirical experiment, including 18 denials,
  positive reads, three timing trials, 12 memory trials and forced cleanup. A pass
  does not turn the recorded `session_reusable: false` into successful recovery.
- Stable runtime probe: fail with the exact error in §5; recorded as a blocker.
- Root `sbt --client "architecture/testOnly *"`: pass, all 13 suites, none cached
  (864 seconds including the dependency compilation and web optimization).
- `bash scripts/enforcement/format-check.sh`: pass, including its E-FORMAT canary.
- Import conventions for the added Scala source: one inspected, zero changes needed.

No oracle answer or existing snapshot was re-recorded. No native build, restored
database measurement, production provider call or production capability integration
was run. Root build-definition deprecations, the JDK warning above and the
standalone assembly's multiple-main-class notice were left visible; the assembly
entry point is explicitly `tacit.StartMCP`.

The recommendation is to keep the spike and defer adoption: require stable-runtime
compatibility, reliable failure signaling, parent-owned termination and memory
admission, plus the native/owner-service/token evidence above. D18 reserves the
post-cut-over adoption decision to the owner; this lane makes no rule or runtime
adoption decision and opens no production architecture path.

| commit | files / purpose |
|---|---|
| `e5c9e38321` — Build an isolated TACIT read-capability fixture | standalone build/project pins, safe `ReadApi.scala`, `roles.json`, `policy.py`, `test_policy.py`, initial README |
| `b3a2535dda` — Measure supervised TACIT sessions and capability refusals | `measure.py`, README reproduction details, `THIRD-PARTY.md`, stricter upstream source verification in the standalone build |
| report step — Record S14 findings and the open native proof | this report and S14's rows/entry in `acceptance.md` |
