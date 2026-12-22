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

See [the report](../../m9/s14-tacit-report.md) for measurements, refusals, compiler
feasibility and the open native-server round trip. Adoption remains the owner's
decision after cut-over.
