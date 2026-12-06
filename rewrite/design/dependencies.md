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
| JSON bodies of Tapir endpoints | `tapir-jsoniter-scala` (`jsonBody` over the derived codec and schema; core only, no jsoniter-scala-macros) | yes | allowed in the wire parts (owner, 2026-12-04) instead of a hand-written body codec |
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
| YAML: front matter of the source and article notes and the mirror, the merge resolution file, the agent definitions' front matter | snakeyaml, mapped by hand, until a fix of the gaps below | no (snakeyaml, mapped by hand) | D21 (b), on the spike of 2026-12-05 (`../STATUS.md`): `kindlings-yaml-derivation` 0.4.1 over scala-yaml read 1,345 of the 1,350 live source notes as snakeyaml does and wrote none of them byte for byte; the two upstream issues are drafted in lane 1's handoff |
| Grammar-shaped text inputs | `kindlings-parser` | no (hand-written parsers: cron expressions, the media catalogues' free-text dates, the catalogue datings) | new: each is ported as a grammar in its slice, the current parser's tests as the oracle |
| circe for Chimp and sttp-ai | their adapters only (G62); any circe codec derived with `kindlings-circe-derivation` | adapter | never circe-generic |
| Mocks | none | none | `kindlings-mock` exists, but the design has no mocks at all (rule 13: `InMemory` twins) |
| Avro, XML, UBJSON, cats, cats-tagless | not used | — | no such format or effect library in Histmersion |

## 3. Libraries outside the family that stay, and why

| library | concern | why no Kindlings module replaces it |
|---|---|---|
| Scala 3, Iron, Ox | language, refinement, structured concurrency | not derivation concerns; Kindlings derives for Iron |
| jsoniter-scala core, Tapir (core, jsoniter-scala, netty-sync, sttp client), sttp client4, Chimp, sttp-ai | wire, HTTP, MCP, AI providers | Kindlings derives their instances; it has no server, client or protocol |
| Chimney (+ chimney-iron, in the repository) | conversions between layers | no Kindlings transformer module |
| Magnum, pgjdbc, HikariCP, Flyway | persistence | no Kindlings module; Magnum's `DbCodec` for newtypes comes from `boundary-db` |
| sconfig | configuration parsing | Kindlings derives its readers |
| Laminar, scala-js-dom, MapLibre | the web page | no Kindlings module |
| scribe (+ scribe-slf4j2, the SLF4J 2 provider in the server, so Flyway's, HikariCP's and netty's logs reach scribe) | diagnostic logging | no Kindlings module |
| flexmark (+ `flexmark-ext-tables`, in `boundary-markdown` only; the coordinator, 2026-12-05) | Markdown parsing and its HTML, always through `Html.sanitised` | `kindlings-parser` is LALR(1)/LL(1); CommonMark is not a context-free grammar it is meant for |
| scallop | command-line parsing | no Kindlings module |
| snakeyaml (in `boundary-yaml` only; `library-infra` writes the source note's front matter through it) | YAML, written and read by hand | D21's own fallback (b), named by the decision itself, while `kindlings-yaml-derivation` cannot write the notes as they are (field order, nulls, quoting); it goes when a Kindlings release writes them byte for byte |
| coursier interface | plugin dependency resolution | no Kindlings module |
| munit, scalacheck | test frameworks | Kindlings derives generators and diffs for them |
| scala-java-time (JS) | time on Scala.js | no Kindlings module |
| Stainless (`stainless-library` at run time; its compiler fork, plugin and solvers at build time only) | formal verification of the pure decisions (owner, 2026-12-04) | not a derivation concern; §5 |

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

## 5. Stainless (formal verification)

Adopted by the owner on 2026-12-04; the design is `verification.md`, the decisions D22–D25.

| artifact | where it is used | ships in the binaries | licence |
|---|---|---|---|
| `ch.epfl.lara:stainless-library_3` (`StaticChecks`, the annotations, `stainless.collection`) | the verified parts, product compile and check compile (or its sources built by the product compiler, D24) | **yes** (the verified parts call it; its specifications are no-ops at run time) | Apache-2.0 |
| `ch.epfl.lara:stainless-dotty-plugin_<fork version>` (bundles Inox and the native Z3 interface) | the check projects only | no | Apache-2.0 (Stainless, Inox); Z3 MIT |
| `ch.epfl.lara:scala3-compiler` and its library, the exact nightly the Stainless release names (`3.10.1-RC1-bin-20260903-e1f9361-NIGHTLY` for v0.11.0) | the check projects only (`scalaOrganization`) | no | Apache-2.0 as Scala 3; read from its POM by `just licences` in the M0 spike |
| Z3 5.4.1 (native, inside the plugin jar) | solving, on macOS ARM64, Linux x64/ARM64 with glibc ≥ 2.39, Windows x64 | no | MIT |
| cvc5 (only if D25 (b)) | a second solver in a portfolio | no | modified BSD; the released builds do not link the optional GPL libraries ("by default it is not") |
| Princess (inside Stainless, the fallback when no other solver is found) | not relied on: the generated `stainless.conf` names the solvers | no | BSD-3-Clause |

Every licence is permissive, so all are compatible with the AGPL-3.0-or-later; only `stainless-library` is distributed
(it goes into `THIRD-PARTY.md` with the commit that adds it). The build-time artifacts are pinned in the protected
enforcement plugin (`../enforcement.md` §8) beside each other, because a Stainless release names the exact compiler
it needs: they move together in one PR, with every proof and canary re-run with the cache off. Nothing is installed
on a development machine or in CI for the default solver (`verification.md` §6). `sbt-stainless` is not used: it is
not on Maven Central, targets sbt 1.7+, and has a setting that switches verification off.

Stainless is not a Kindlings concern, so §1 does not apply to it; its own rule is §1.2's spirit: a gap in Stainless
that blocks a proof is reported upstream (with a minimal reproducer, as epfl-lara/stainless#2029 is), and the decision stays
unverified-and-tested only by the owner's choice under D23, never by an `@extern`.
