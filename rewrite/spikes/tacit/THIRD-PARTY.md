# Standalone experiment dependencies

These are confined to the spike. No jar is distributed or added to Histmersion's
runtime or native-image metadata. Transitive versions follow the pinned upstream
dependency graphs. These assemblies are experiment outputs, not distribution
artifacts. Adoption needs a fresh
distribution and native-supervisor review.

| direct component | pin | licence / provenance |
|---|---|---|
| TACIT server and capability library | 0.2.3, `9b036bcd25915ac26b684413b2a61b3c133963f6` | [Apache-2.0](https://github.com/lampepfl/TACIT/blob/9b036bcd25915ac26b684413b2a61b3c133963f6/LICENSE) |
| Scala compiler, REPL and library | `3.10.2-RC1-bin-20261015-88be2f5-NIGHTLY`; comparison `3.10.1` | [Apache-2.0](https://github.com/scala/scala3/blob/main/LICENSE) |
| sbt | 2.1.2 | [Apache-2.0](https://github.com/sbt/sbt/blob/develop/LICENSE) |
| sbt-assembly | 2.5.0 | [MIT](https://github.com/sbt/sbt-assembly/blob/master/LICENSE) |
| Circe core, generic and parser | 0.14.17 | [Apache-2.0](https://github.com/circe/circe/blob/series/0.14.x/LICENSE) |
| scopt | 4.2.0 | [MIT](https://github.com/scopt/scopt/blob/develop/LICENSE.md) |
| openai-java | 4.81.0 | [Apache-2.0](https://github.com/openai/openai-java/blob/main/LICENSE) |

Circe, scopt and openai-java are retained because upstream uses them. The added
read interface needs no additional Scala library. The supervisor and generator
use only Python's standard library (measured with Python 3.9.6).
