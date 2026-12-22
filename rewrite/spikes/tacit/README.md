# S14 TACIT sidecar experiment

Standalone experiment for [D18](../../README.md) and [S14](../../m9/plan.md).
It is absent from Histmersion's build graph. Do not add a production part or dependency for it.

The upstream MCP server and general capability library are **unmodified** TACIT 0.2.3,
commit `9b036bcd25915ac26b684413b2a61b3c133963f6` (Apache-2.0).
Fetch its source into ignored output before building:

```sh
cd rewrite/spikes/tacit
mkdir -p target
git clone --depth 1 --branch 0.2.3 https://github.com/lampepfl/TACIT.git target/upstream
sbt --client "library/compile; sidecar/compile; sidecar/test; bundle"
```

Own pins: sbt 2.1.2, sbt-assembly 2.5.0, Scala
`3.10.2-RC1-bin-20261015-88be2f5-NIGHTLY`, Circe 0.14.17, scopt 4.2.0,
openai-java 4.81.0. Circe and openai-java are upstream's dependencies, retained for
the unmodified upstream library; no provider is configured or called. No additional
Scala dependency was introduced for the spike's API. The compiler stays in the JVM.

`policy.py` intersects a synthetic role's declared tools with its starter's permissions.
It checks each tool's exact read declaration, generates the immutable Scala policy
compiled into the library jar, and generates empty filesystem, command and network
policies for TACIT. Each different role/starter policy requires its own library build
in this experiment. This is a feasibility fixture, not a production policy distributor.

`LibraryRead` is a scope-lent Histmersion read interface over two synthetic source
projections. It compiles in safe mode without adding a trust annotation. It has no
database, token or HTTP callback. Actual owner services and revocation must be proved
through the future run-token adapter before adoption. The original upstream trust
annotations remain upstream; this experiment changes none of Histmersion's enforcement.

Run the supervised stdio experiment on macOS or Linux:

```sh
python3 measure.py
```

The Python 3 standard-library harness bounds the JVM heap (`-Xms64m -Xmx768m`),
owns its child, enforces an outer deadline, terminates it with a 500 ms grace then
SIGKILL, reaps it with `wait4`, joins the reader and removes its temporary directory.
It tests a stopped JVM to force escalation. It records kernel peak RSS in KiB
(including the VM, native allocations and compiler), not only the Java heap.
Fresh processes holding zero through three sessions estimate the incremental peak
cost; session deletion is checked logically, not claimed to force GC or reduce RSS.
Process startup is cold with respect to the JVM, without dropping OS file caches.
The eight warm requests per trial reuse one compiler and compile each snippet again.
All agent input, role data and returned source text are synthetic.

`--only refusals|lifecycle|benchmark|memory` selects a group. JSON evidence goes
under ignored `target/`; the report preserves the measured tables and diagnostics.
The nightly refusal group asserts two positive projections before and after the
negative cases, and checks compiler diagnostics independently of TACIT's text validator.
Runtime refusal responses currently omit MCP `isError`; the report records this
upstream defect. Timeout recovery is measured and may be false: a prompt timeout
response does not prove that the abandoned evaluation stopped.

To reproduce the stable-compiler comparison, build both jars with the same version:

```sh
sbt --client 'set ThisBuild / scalaVersion := "3.10.1"; library/compile; sidecar/compile; sidecar/test; bundle'
python3 measure.py --compiler 3.10.1 --only refusals
```

The jars are kept separately in `target/bundle-3.10.1`. This probe currently fails
during session initialization with `NoClassDefFoundError: dotty/tools/repl/StopRepl`;
its nonzero exit is evidence, not a passing stable-runtime test. `reload` restores
the default nightly pin. No flag disables safe mode, capture checking or the validator.

See [the report](../../m9/s14-tacit-report.md) for measurements, refusals, compiler
feasibility and the open native-server round trip. Adoption remains the owner's
decision after cut-over.
