# Dependency policy: Kindlings first

The owner (2026-12-04): "Plan should also prioritize Kindlings libraries instead of alternatives when considering
external dependencies (I control these libraries)."

## 1. The rule

1. **When a concern has a Kindlings module, the Kindlings module is the choice.** An alternative (an upstream
   generic-derivation module, a lens, mock, DI, diff or generator library) is not added, whatever its merits.
2. **A gap or a bug in Kindlings or Hearth is fixed upstream**, never worked around in Histmersion: the lane opens an
   issue and a pull request in the library's repository and carries on with other work of its milestone until a
   version with the fix is published; on the `next` branch a snapshot of it may be used, at the cut-over only released
   versions (decision D20, `../README.md`). No hand-written instance, wrapper or alternative library bridges the wait: E-DERIVE already
   refuses a hand-written codec, schema or config reader, and E-ALTERNATIVE refuses the alternative libraries
   (`../enforcement.md` §5.2).
3. **Our own macros are written on Hearth** (the owner's macro toolkit Kindlings is built on): the newtype's
   `requireConst` constructor, `html"…"`, the operation registry's handler binding, the role → toolbox derivation of
   `agents.md` §2. A macro that needs something Hearth lacks is a Hearth issue first.
4. **A library outside the family stays only where the family has no module for the concern**, listed in §3 with the
   reason. Adding one is an edit of the protected allow-list (`modules.md` §5), i.e. an owner decision.

The family as published (Kindlings 0.4.x, `com.kubuszok`, packages `hearth.kindlings.*`): derivation modules
`kindlings-jsoniter-derivation`, `-circe-derivation`, `-tapir-schema-derivation`, `-sconfig-derivation`,
`-pureconfig-derivation` (JVM only), `-yaml-derivation` (scala-yaml), `-xml-derivation`, `-ubjson-derivation`,
`-avro-derivation` (JVM only), `-cats-derivation`, `-cats-tagless-derivation`, `-scalacheck-derivation`,
`-diff-derivation`; libraries `kindlings-fast-show-pretty`, `kindlings-di` (and `-di-cats`), `kindlings-mock`,
`kindlings-optics`, `kindlings-parser` (and `-cats-effect`, `-fs2`); integrations `kindlings-iron-integration`,
`-cats-`, `-refined-`, `-neotype-`, `-newtype-integration`; extras `kindlings-jsoniter-json` and
`kindlings-tapir-openapi-jsoniter`. Hearth (`hearth`, `hearth-cross-quotes`) is the macro toolkit. The owner also
maintains sbt-kubuszok (the build plugin, ADR 0033) and Sloth (lazy-val patching before native-image, ADR 0004), both
already part of the build.

## 2. The choices, concern by concern

| concern | choice | in the current app | change |
|---|---|---|---|
| JSON codecs | `kindlings-jsoniter-derivation` over jsoniter-scala core | yes | — |
| JSON without a record | `kindlings-jsoniter-json` (AST) | yes | — |
| Tapir schemas | `kindlings-tapir-schema-derivation`, one `JsoniterConfig` (ADR 0026) | yes | — |
| OpenAPI rendering | `kindlings-tapir-openapi-jsoniter` | yes | keeps circe out of the OpenAPI path |
| Iron types in every derivation | `kindlings-iron-integration` | yes | — |
| Configuration | `kindlings-sconfig-derivation` over sconfig | yes | — (pureconfig is the alternative Kindlings also serves; sconfig stays because it is parsed without `ConfigFactory.load()` for native-image) |
| Field updates (no `.copy`, G19) | `kindlings-optics` | yes | now allowed in model parts, where the updates are (`modules.md` §5) |
| Property-test generators (law suites, G98) | `kindlings-scalacheck-derivation` over scalacheck | yes | — |
| Structural diffs in test failures | `kindlings-diff-derivation` (`Diff.assertNoDiff`) in contract, oracle and law suites | no | new, test scope |
| Rendering values in test and diagnostic output | `kindlings-fast-show-pretty` | no | new, test scope; a record holding a `Secret` has no instance and does not compile (the `Secret` rule holds) |
| The composition's object graph | `kindlings-di` (`autowire`) in `server` | no (hand-wired `ServerWiring`) | new: the M1 spike wires the server shell with it; the start-up order with side effects (config → data source → migrate → graph → bind) stays explicit code; adopted if capability parameters and the `Store` facades wire cleanly, otherwise a Kindlings issue (§1.2) |
| YAML: front matter of the source and article notes and the mirror, the merge resolution file, the agent definitions' front matter | `kindlings-yaml-derivation` over scala-yaml | no (snakeyaml, mapped by hand) | proposed: decision D21 |
| Grammar-shaped text inputs | `kindlings-parser` | no (hand-written parsers: cron expressions, the media catalogues' free-text dates, the catalogue datings) | new: each is ported as a grammar in its slice, the current parser's tests as the oracle |
| circe for Chimp and sttp-ai | their adapters only (G62); any circe codec derived with `kindlings-circe-derivation` | adapter | never circe-generic |
| Mocks | none | none | `kindlings-mock` exists, but the design has no mocks at all (rule 13: `InMemory` twins) |
| Avro, XML, UBJSON, cats, cats-tagless | not used | — | no such format or effect library in Histmersion |

## 3. Libraries outside the family that stay, and why

| library | concern | why no Kindlings module replaces it |
|---|---|---|
| Scala 3, Iron, Ox | language, refinement, structured concurrency | not derivation concerns; Kindlings derives for Iron |
| jsoniter-scala core, Tapir (core, netty-sync, sttp client), sttp client4, Chimp, sttp-ai | wire, HTTP, MCP, AI providers | Kindlings derives their instances; it has no server, client or protocol |
| Chimney (+ chimney-iron, in the repository) | conversions between layers | no Kindlings transformer module |
| Magnum, pgjdbc, HikariCP, Flyway | persistence | no Kindlings module; Magnum's `DbCodec` for newtypes comes from `boundary-db` |
| sconfig | configuration parsing | Kindlings derives its readers |
| Laminar, scala-js-dom, MapLibre | the web page | no Kindlings module |
| scribe | diagnostic logging | no Kindlings module |
| flexmark | Markdown parsing | `kindlings-parser` is LALR(1)/LL(1); CommonMark is not a context-free grammar it is meant for |
| scallop | command-line parsing | no Kindlings module |
| coursier interface | plugin dependency resolution | no Kindlings module |
| munit, scalacheck | test frameworks | Kindlings derives generators and diffs for them |
| scala-java-time (JS) | time on Scala.js | no Kindlings module |

## 4. How it is checked

- **E-LIB** (`../enforcement.md` §2, `modules.md` §5): each part's allow-list names the family modules it may use;
  nothing else resolves.
- **E-ALTERNATIVE** (build, at `update`): a resolved class path holding a known alternative of a family module fails
  with the module to use instead: circe-generic(-extras) → `kindlings-circe-derivation`, jsoniter-scala-macros
  (`JsonCodecMaker`) → `kindlings-jsoniter-derivation`, pureconfig-generic → `kindlings-pureconfig-derivation`,
  scalacheck-shapeless and scalacheck-derived → `kindlings-scalacheck-derivation`, quicklens and Monocle →
  `kindlings-optics`, macwire → `kindlings-di`, ScalaMock and Mockito → none (no mocks), difflicious and diffx →
  `kindlings-diff-derivation`, avro4s → `kindlings-avro-derivation`, kittens → `kindlings-cats-derivation`. The
  table is part of the protected enforcement code.
- **E-DERIVE** (compile) is widened to name the upstream derivations that live inside core artifacts and so cannot be
  refused by the class path: `Schema.derived` and `sttp.tapir.generic.auto`, scala-yaml's own `derives YamlCodec`.
- **Review:** "fixed upstream rather than worked around" is judged in review; E-DERIVE and E-ALTERNATIVE remove the two
  usual workarounds, so what is left is a lane waiting for a release, which shows in its issue.
