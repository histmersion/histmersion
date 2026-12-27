# Enforcement: a violation fails the build

The owner (2026-12-04): "No stupid shit like measuring how many violations we have in this new code base. If you
violate the design, build should fail and I am doing absolutely nothing to help you bypass the rule."

This file is the plan's core. For every design rule it names the mechanism that makes a violation **fail
`sbt compile` or `sbt test`** in every checkout and in CI, and marks the rule **compile** (the compiler refuses the
code), **build** (a task `compile` or `test` depends on fails) or **review** (no mechanism; §7 lists them and how to
shrink the list).

## 1. What is not allowed anywhere in the build

Rules judge code written in our source files, never the implementation a macro or inline expansion supplies.
Macros need unsafe constructs and suppressions to implement safe APIs; their generated `@unchecked`, casts, nulls
and other implementation details are not violations by the caller. This boundary is independent of the producer's
package: it applies to library expansions and our own macros and inline methods alike. Written definitions, call
sites and arguments remain checked, including arguments substituted into expansions. It is not a suppression or a
site exception: it defines whose code the rules judge. The typed rules covered are listed in §3.

- No written `asInstanceOf`, `isInstanceOf` or unchecked type pattern, including a pattern nested in an extractor
  (E-CAST, owner decision 2026-12-06/07). Checked patterns such as `case text: String` remain permitted. The rule
  applies to every part, test sources and first-party plugins without exceptions. Macro and inline implementations
  supplied at a call site are expansions; a cast written in an argument remains written code and is refused.
- No suppression: `@nowarn`, `@SuppressWarnings`, `@unchecked`, `@uncheckedVariance`, `-Wconf` entries that silence or
  demote, `scalafix:off`, `scalafmt: off`, `// format: off`, a `@tolerated`-like annotation, `import
  scala.language.unsafeNulls`, anything from the `caps.unsafe` module (it "explicitly escapes capture checking", as
  TACIT's validator puts it), `@assumeSafe` outside the `agent-sandbox` part (`design/agents.md` §3). Each is itself a
  compile error (E-SUPPRESS). Stainless's escapes (`@extern`, `@ignore`, `@library`, `@dropVCs`, `assume`, `choose`)
  are the verified parts' suppressions and are refused the same way (E-VERIFIED, §5.9).
- No baseline, ratchet, count, allow-list or exception file that names an application file, symbol or line. A rule's
  **definition** (which areas exist and what each may see, which libraries a part may use, which tables an area owns)
  says what the design is for everybody; it lives in the protected enforcement code (§8) and changing it is changing
  the design. An **exception** (a named site allowed to break a rule) does not exist.
- No "warn first, error later": every rule is an error from the commit that introduces it. Rules are introduced in
  milestone M0 before any feature code exists (`roadmap.md`), so there is never existing code to grandfather.
- Snapshots are not baselines. A contract snapshot (`openapi.json`, `mcp-tools.json`, `cli-help.txt`, `settings.json`,
  the SQL snapshot, the oracles) records **behaviour** and is rewritten by a command when behaviour changes on purpose;
  no snapshot lists a violation of a design rule or makes one pass.

## 2. The mechanisms

The database-free plugin host is `util-plugins-host`, using `util-http-transport` and `util-process-launcher`.
The existing infra parts depend on these implementations. `PluginHostStructureSuite` pins the split and refuses
database implementation reachability from the host. All three new parts receive the generated
capture and separation policy without a deferral; `Architecture.databaseFree` remains unchanged.
The host retains the existing plugin source directory so the generation canary continues compiling the real
generation bracket at its stable path. The generated `util-plugins-infra` wrapper is based in
`modules/util/plugins/persistence`; policy follows the part identity rather than its directory name.
The CLI compiles against `util-plugins-host` and `util-plugins-config`; `plugins-calibre` is a runtime edge only.
`PluginEdgesSuite` pins those edges and refuses database or plugin implementation reachability at CLI compile time.
The cross-built test fixture `wire-samples` / `wire-samples-js` (sample wire records built from every wire part,
owner decision 2026-12-27) is a test edge of `server`, of every domain surface and, on Scala.js, of `web`, never a
main or runtime one; `FixtureEdgesSuite` pins exactly those edges.

Strict integrity requires the declarations to land before the implementation split. `enf-cli-parts` declares
the three parts empty and adds dependencies from the existing infra parts, leaving every source in place.
Its empty host uses `modules/util/plugins/host`. The subsequent split assigns the existing plugin infra
source root to the host and the empty persistence root to the infra wrapper. Under the declaration build,
the plugin sources still compile as infra and see the moved transport and launcher through those dependencies.
The original `SessionEscapes` failure came from the base-build judge: its undeclared launcher left `Processes`,
`ProcessSession` and `Ran` absent from the canary classpath. Staging restores these types to that judge;
the unchanged canary must still reject the session escape with capture checking and compile without it.

| id | mechanism | runs in | what it can see |
|---|---|---|---|
| **M-GRAPH** | the build's enforcement plugin (`project/enforcement/`) **generates** every area project and its `dependsOn` edges from the architecture table (`design/modules.md`); at load it compares each project's actual dependencies, `scalacOptions`, `libraryDependencies`, compiler plugins and resolvers with what it generated and fails the load on any difference | `sbt` load | the build definition |
| **M-LIB** | the same plugin checks each project's **resolved** classpath (`update`) against its part's library allow-list (`design/modules.md` §5), transitively; a jar only the `test` configuration resolves may also be one the part's test edges (`Architecture.testEdges`) allow, transitively | `update` (every compile depends on it) | every jar on the classpath |
| **M-VIS** | Scala visibility: `private[feature]`, `protected` unwrap, opaque types, sealed hierarchies, private constructors | `compile` | one compilation unit's references |
| **M-TYPE** | capabilities and evidence: `ReadTx`/`WriteTx`, `NotGiven`, `Detached[A]`, `Granted[P]`, `ToolGrant[T]`, `Self`, `Allowed[P]`, `Secret.Use`, the boundary instances, exhaustive operation binding | `compile` | types |
| **M-CAPTURE** | Scala 3 **capture checking** (`-language:experimental.captureChecking`, `design/capabilities.md`): the kernel's capabilities (`Scope`, `Fork^{scope}`, `ReadTx`/`WriteTx`, `Files`/`Processes`/`Http`, `Granted[P]`, `ToolGrant[T]`, `Secret`) cannot outlive the block that lends them, and a block's capture set excludes what it must not touch (`.except[Control]`, `.except[Tx]`, `.except[Io]`) | `compile` | what every value retains |
| **M-FLAGS** | Scala 3 compiler flags, set by the plugin and verified at load (§4) | `compile` | the compiler's own checks |
| **M-RULES** | **`histmersion-rules`, our Scala 3 compiler plugin** (§3): typed-tree rules after `typer` and `inlining`, reported with `report.error` | `compile` of every project | the typed trees and the source text of the unit |
| **M-DERIVE** | Kindlings' derivation policy `opt-in` with `allowedScopes` set to the wire, stored, config and boundary-json packages and the plugin testkit's `recorded` package (`kindlings-derivation-policy`): a derivation outside them is a compile error ("Derivation of X is enabled only in the following scopes") | `compile` | macro expansion sites |
| **M-CHECK** | build tasks `compile` or `test` depends on: `scalafmtCheckAll`, the non-Scala comment scan, the migration pins, the CSS class/token generator, the SPI surface, the native metadata coverage, the skills/agents tree generator | `compile` / `test` | files |
| **M-ARCH** | the `architecture` test project: cross-project source/graph checks, arch4s over compiled JVM main/test TASTy (§5.10), and registry checks; the remaining contract, permission-matrix, unused-public-member and golden-row work is recorded in `m0/acceptance.md` and `m0/arch4s.md` | `test` | the whole build |
| **M-LAW** | generated law suites (G98): codecs, rows, conversions, parsers, lifecycles, twins | `test` | values |
| **M-VERIFY** | **Stainless** (`design/verification.md`): each verified part's generated check project compiles the same sources with Stainless's pinned compiler and plugin and the generated `stainless.conf`; the task reads the JSON report and fails unless every verification condition is valid and every function terminates (invalid, unknown and timed-out, cached or not, all fail); the product part's `compile` depends on it | `compile` of a verified part (so every `compile` and `test` above it) | the verified parts' sources, as Stainless extracts them |
| **M-NATIVE** | `nativeImage` and `nativeHello` on the `server` and `cli` parts (`project/enforcement/NativeImage.scala`): `native-image` from the active JDK, which must be the pinned GraalVM CE (`.sdkmanrc`; `scripts/bundle/graalvm-pins.txt`, SHA-256 checked, for a machine without sdkman), over the part's runtime class path, capture-checked as every part is, with `kernel-verified` linked; the binary is run once with `--self-check` and must say hello (a server given no arguments serves); netty's JNI transports are excluded, so NIO is the only transport in the image | the owner's pre-push queue (a change to the server, native metadata, build or plugin SPI/host) and a nightly build of next, on the owner's Mac (ADR 0117); CI job `native-scripts` for `native.py check` and the Sloth/verification tests | the shipped binaries |

`server/relinkKit` assembles `target/kit` without invoking native-image. Its ordered Runtime jars are patched with
the required `SLOTH_JAR` assembly and verified by `SlothVerify.java`; the cache identifies the input jar, Sloth and
verifier bytes, and verifies cached output digests. Native image commands and the kit read one
`nativeImageOptions` list. The kit includes its exact GraalVM pin, main class, resolver Runtime jars, module and
exclusion manifests, `kit.json` and a complete `SHA256SUMS`. Duplicate or unsafe jar names and checkout-dependent
native arguments refuse production. M11 S2 owns connecting the native image classpath to the patched task; lanes
build no native images, only the owner's pre-push queue and nightly build do (ADR 0117). M11 S3's acceptance ledger records the resolver integration separately.
| **M-CANARY** | the `enforcement-canaries` project: one small source per rule that **must not compile**, each with the rule id it must fail with; the build compiles each in isolation and fails if any compiles or fails with another id | `test` | the enforcement itself |
| **M-GUARD** | protection of the enforcement code itself (§8) | CI, GitHub, agent hooks | the repository |

Why a compiler plugin rather than Scalafix: it runs inside every `compile` (no second tool, no stale SemanticDB, no
separate CI job to skip), sees the typed trees of Scala 3 directly (Scalafix runs on Scala 2.13 and loses opaque types
and Scala 3 signatures, ADR 0041), and reports **errors**, which neither `@nowarn` nor `-Wconf` can silence.
Standard (non-research) Scala 3 plugins may add phases after `typer`; they cannot rewrite code, which is all a checker
needs. Mechanical rewrites stay Scalafix rules in `tools/refactor` when they are needed.

## 3. `histmersion-rules`, the compiler plugin

The build also supplies `-P:histmersion:configuration=main` or `test` on the corresponding sources.
This preparatory build flag lets the base canary build run the stricter plugin that requires an explicit
configuration for the plugin-API trust boundary. It changes no current rule or admission.

- A project of the build (`enforcement-rules`), added to every other project as a compiler plugin by M-GRAPH, with
  `-P:histmersion:area=<area>`, `-P:histmersion:part=<part>`, `-P:histmersion:configuration=<main|test>` and
  `-P:histmersion:roots=<package roots>` computed from
  the architecture table. A project cannot leave it out or pass other options (M-GRAPH verifies `scalacOptions`).
- Two phases: `histmersion-rules` after pickling and inlining, before staging (references, calls, definitions,
  annotations, matches and the unit's source token checks), and `histmersion-cast-patterns` after pattern matching,
  before erasure. E-CAST resolves direct calls by the compiler's `Any_asInstanceOf` and `Any_isInstanceOf` symbols;
  it asks `TypeTestsCasts.whyUncheckable` about written `Any_typeTest` trees, preserving the compiler's trusted
  extractor attachment, and about retained catch type patterns against `Throwable`. It uses `WrittenCode` in both
  phases and reports each source span once per phase.
- Every error names its rule id and the design section: `[E-RAW] … (rewrite/design/kernel.md §1)`.
- It has no configuration file, no annotation it honours and no list of sites. Its only inputs are the three options
  above and the application's own types (it recognises a newtype by its `Newtype` base, a repository by its port, an
  operation by `Operation`).
- Its own tests: unit tests per rule over small sources (positive and negative), plus the canaries (M-CANARY) that
  prove each rule is wired into the real build.
- Every typed-tree rule checks written code only (§1). An `Inlined` with a call marks generated implementation;
  an empty-call `Inlined` returns to the caller's argument context. Expansion positions and trees from another
  source are not written code of the compilation unit. Argument bindings are checked in the caller's context.
  A compiler-made member (a `Synthetic` definition: case-class methods, `derives` instances, inline proxies) is
  skipped with everything inside it, but the body of a lambda is written code: the anonymous function a written
  lambda, placeholder function, partial-function literal or context-function body desugars to is `Synthetic` too,
  and is traversed whenever it covers source text; a closure the compiler synthesizes from no text (a summoned
  `TypeTest`) has an empty span and stays skipped. A default argument the compiler fills in is not a written
  argument (E-ARG). Each typed rule that can be written inside a lambda has a `compile/<rule>/<part>/lambda`
  canary, and `ExpansionSuite` checks every expansion example inside a written lambda (refused) and inside a
  macro-generated one (admitted).
  The boundary covers E-SUPPRESS (annotations and unsafe references), E-PKG, E-ONETYPE, E-HELPER, E-MAIN,
  E-PRIMITIVE, E-CLIENT, E-DERIVE, E-COPY, E-FOLD, E-CANEQUAL, E-EMPTY, E-DEFAULT, E-GLOBAL, E-WILDCARD,
  E-SERVICE, E-ASSUME, E-CONST, E-THREAD, E-CARRIER, E-CLOSEABLE, E-MUTABLE, E-FS, E-PROC, E-NET, E-REFLECT, E-OUT,
  E-SLEEP, E-CIRCE, E-VERIFIED, E-INIT, E-ARG, E-PREFIX, E-FQN, E-ALIAS, E-CAPABILITY-MEMBER, E-IO, E-PURE,
  E-SMART, E-PROBLEM, E-NONEMPTY, E-VOCAB, E-TEXTBRANCH, E-EXTERNAL, E-SCHEMA, E-NULL, E-TX, E-CATCH,
  E-RAWREQ, E-STYLE, E-HTML and E-CAST. E-COMMENT, E-DOC and E-SUPPRESS's formatter/linter switches already scan only
  the original source text.
  `enforcement-rules/test` tests written refusals against macro and inline output, and
  `enforcement-canaries/testOnly *` runs every canary. `admitted/MacroExpansion` includes an enum with a wire
  value and a derived type class whose expansion emits `@unchecked`, `@nowarn` and null; the handwritten
  `compile/E-SUPPRESS` sources still fail with E-SUPPRESS.
- E-CAST's negative canaries cover a written cast, a written type test, an unchecked pattern, a nested unchecked
  pattern and a written cast passed to an inline method. `admitted/CheckedPattern` and `admitted/CastExpansion`
  prove that checked patterns and a separately compiled macro emitting a cast pass under the part's strict flags.
  Expansion tests cover strict, by-name, substituted, nested, spliced and wrapped arguments, including diagnostic
  deduplication. Rule tests cover generic/GADT/TypeTest patterns, opaque types, alternatives, catches, same-file
  inline definitions, cast-like overloads and generated case-class methods. `CastSuite` also recompiles the
  bootstrap compiler plugin's own main and test sources with the same E-CAST checks during `test`, so bootstrapping
  does not exempt its written code. Scala's own unchecked warnings still apply to expansions; none is suppressed.

## 4. Compiler flags (M-FLAGS)

**Pending safe-plugin migration (owner, 2026-12-06, D17):** generate capture checking for `plugin-api` and safe mode,
separation checking and explicit nulls for first-party plugin parts and the plugin template. Verify the policy at
load for the applicable main and test configurations; per-source imports are not the policy mechanism. Safe mode
does not imply separation checking or explicit nulls on the pin. The current plugin architecture rows still disable
capture checking, so these requirements are not yet implemented. The SPI and shared newtype prerequisites are in
`design/plugins.md` §1, "Safe plugin migration".

The independent enforcement-only trust-category slice admits exactly `scala.caps.assumeSafe` in `plugin-api` main
sources and rejects it with E-SUPPRESS in every other category, including API tests, plugin sources and plugin tests.
Admission depends on generated placement and the source configuration, not the written package name. It does not
admit other suppression annotations, unsafe capture operations or `unsafeNulls`. Prove both the admitted category
and the forbidden categories with canaries before using the annotation in the SPI. Those category canaries are
implemented, including API main refusals of `nowarn` and `unsafeNulls`. The API-owned JSON facility uses the
approved annotation in main sources; its file-local capture-checking import enables that annotation while the
whole-part SPI migration remains pending. It does not enable the first-party plugin policy. The generation design
is blocked by the formatter's unsupported capture-set-member syntax; see `design/plugins.md` §1. No check is
bypassed to validate that draft. Plugin canaries must also
exercise unsafe global calls, written casts, reflection, suppressions and grant escape, together with a positive
ordinary external API consumer. Keep the existing guard, manifest grants and PluginScan checks. The trust-category
change is the owner's explicit exception to the no-loosening policy and stays separate from its consumers.

**Reviewed external entries (owner decision, 2026-12-14):** first-party plugin and upstream main compilations
also trust exactly `hearth.kindlings.parser.Grammar`, `hearth.kindlings.parser.ParserEngine`,
`io.scalaland.chimney.dsl.dsl$package`, and `io.scalaland.chimney.dsl.TransformerConfiguration`.
`SafeLibraryPhase` adds `defn.AssumeSafeAnnot` to those external module classes between `typer` and
`posttyper`, before the compiler's `SafeRefs` check. The list has no package-prefix matching or configurable
extensions. It grants no right to write annotations, use other library entry points, or escape captures/null
checking. PluginSafetySuite compiles real parser/transformer fixtures with the generated main policy, proves
the same fixtures are refused without this trust phase, and keeps unlisted parser, unlisted Chimney and
unrelated ScalaCheck calls refused. The existing suppression and capability-escape canaries remain required.

Set for every project by the enforcement plugin and verified at load:

```
-source:future  -deprecation  -feature  -unchecked  -language:strictEquality
-Werror  -Wall  -Wunused:all  -Wvalue-discard  -Wnonunit-statement  -Wimplausible-patterns
-Wsafe-init  -Wshadow:all  -Wtostring-interpolated  -Wrecurse-with-default  -Winfer-union
-Wenum-comment-discard  -WunstableInlineAccessors  -Wwrong-arrow
-Yexplicit-nulls  -Xcheck-macros
-language:experimental.captureChecking          (the projects of design/capabilities.md §6)
-language:experimental.separationChecking       (compatible part kinds, design/capabilities.md §6)
-Wconf:id=E165:e  -Wconf:id=E235:e
-Xmacro-settings:<kindlings derivation policy and timeouts>
-P:histmersion:area=…  -P:histmersion:part=…  -P:histmersion:configuration=…  -P:histmersion:roots=…
```

The M0 spike confirms each flag on Scala 3.10.x with Kindlings, Iron, Chimney, Tapir, Magnum and Laminar, and adds
`-Ysafe-init-global` and `-Ycheck-all-patmat` if they hold. A flag a library's macro output cannot pass is not
dropped: the plugin's own rule replaces it for our code, recorded in an ADR.

Capture and separation checking run on the pinned Scala 3.10.2-RC2 compiler, without a nightly or `-experimental`
(owner decision 2026-12-06; [`spikes/safety.md`](spikes/safety.md) §1–§3). `SeparationChecking` in
`project/enforcement/Flags.scala` generates the additional flag per part kind for both main and test sources;
`LoadCheck` evaluates the actual compiler options against the generated policy at load. No per-file import enables
or bypasses the policy. Named part deferrals record the incompatible library and its diagnostic.

The `separation` canaries prove aliased mutable input/output and an unmarked class field `var` fail under the
separation flag, and pass under capture checking alone. These compiler-only probes retain the part's compiler flags
while isolating the native checker from E-MUTABLE, which continues to reject member vars in application code.
The `compatibility/MagnumDbCodec` canary compiles a two-field `derives DbCodec` record with capture checking, then
requires the two inline `IArray` capture mismatches with separation checking. A successful separation compile fails
the test: the deferral must then be revisited. A `compatibility/KindlingsDecoder` probe likewise requires the
read-only `_seen` mutation error from Kindlings output with the application's collection decoding configuration.
The `compatibility/ArrayBoundaries` probes similarly retain each deferred array boundary's refusal and its
capture-only success. The full deferral table and byte-array boundary diagnostics are in
`design/capabilities.md` §6. No hand-written
replacement derivation or capture escape is allowed.

A use-after-`consume` canary remains blocked by scalafmt 3.11.5: `consume ref: Ref^` reports
``identifier expected but ':' found`` (`ParseError=2`), as recorded in `spikes/safety.md` §2. No formatter exemption or
hidden ownership effect is introduced. Safe mode is separate and is not enabled by this part-kind policy; it implies
neither separation nor explicit nulls on this pin. The safe-plugin policy above enables it, with separation checking
and explicit nulls, for first-party plugin and used-upstream main sources. Existing strict flags, capture checking, E-MUTABLE, E-SUPPRESS and explicit
null decisions remain. Compiler upgrades must preserve every existing canary and the new separation refusals.

The verified parts' **check projects** (M-VERIFY) are the one place another compiler runs: Stainless's fork
(`scalaOrganization` `ch.epfl.lara`, the exact version its release names), with the Stainless plugin, `-Werror` and
nothing else; their output is discarded, so no byte of it ships (decision D22). The plugin's options
(`-P:stainless:verify:false`, `-P:stainless:ghost-elim:…`) and `stainless.conf` are the enforcement plugin's, verified
at load like every flag: verification cannot be turned off in the build definition, `sbt-stainless` (whose
`stainlessEnabled` setting switches it off) is not used, and CI runs the build as checked in.

## 5. Every rule and its mechanism

Ids `E-…` are the compiler plugin's or the build's error ids. "Current check" is the rule's name in today's
`tools/lint` (`LintRule`) or test suite, for traceability.

### 5.1 Structure and layers

`Architecture.scala` declares the part kinds: `model`, `infra`, `wire`, `surface`, `config`, `verified`, `kernel`,
`boundary`, `format`, `runtime`, `client`, `plugin-api`, `upstream`, `plugin`, `plugin-testkit`, `plugin-fixture`,
`plugin-resolver`, `compiler-plugin`, `tool` and `third-party`. The `format` kind is a boundary for binary file
formats only (owner decision 2026-12-07): its first part, `boundary-raster`, is reserved for WebP, GeoTIFF and MVT
codecs; its second, `boundary-geometry` (owner decision 2026-12-14), is reserved for binary geometry codecs (EWKB and
WKB, as master's bundle archives carry them) and is used by `catalogue-infra` and, since the owner's decision of 2026-12-15, `media-infra` (located figures in
bundles) only. Each depends only on `newtype` and `domain-kernel`, with the model-level Scala, Iron and optics libraries;
capture checking, separation checking and every rule other than E-CONST remain enabled.

| rule | source | mechanism | class | current check |
|---|---|---|---|---|
| A domain sees only lower areas; clients never see model/infra/surface; plugins never see the app | AGENTS.md module boundaries, rule 10 table, G12, G24, G25, G87 | M-GRAPH: edges generated, hand edges a load error (E-GRAPH) | compile | Direction, Layer, module-deps, G87 |
| No database, HTTP, file or codec library in a model part; no database in the CLI | AGENTS.md, rule 3, G7 | M-LIB per part kind (E-LIB) | build | Layer, ClasspathSuite |
| A file declares only its project's package roots; no type in a root package; no layer bucket | rule 10, G10, G37, G38 | M-RULES E-PKG | compile | Placement, Bucket |
| What only a feature uses is package-private | rule 10, G11 | M-ARCH E-VIS (public member referenced only from its own feature) | build | Visibility |
| Another feature only through its service, types and interfaces | G12 | M-VIS (ports and rows `private[feature]`) + M-LIB (infra parts don't see each other) | compile | FeatureBoundary, Repository |
| One top-level type per file | rule 9, G21 | M-RULES E-ONETYPE | compile | OneType |
| No free-standing helper objects; functions on their type | rule 14, G3, G34, G63 | M-RULES E-HELPER (top-level object without a same-named type that is not a repository, operations catalogue, view group, given holder, format codec or store facade) | compile | Helper, G3Misplaced |
| Entry points are `@main def`, named unlike any type of the package | rule 14, G27 | M-RULES E-MAIN (`def main` in an object; a `@main` outside `server`, `cli`, `web` and the tool projects) | compile | main |
| One concept, one type per layer | G5 | M-ARCH E-CONCEPT (a top-level type name defined twice among the main sources of one part kind, the JVM and JS rows of a project counted once; `architecture`'s `ConceptSuite`, its canary a test over two model parts naming one type) | build | Concept |
| Namespaces, not prefixes (`Approval.Kind`) | rule 5, G9 | M-RULES E-PREFIX (a type `<Entity><Property>` beside type `<Entity>` in a part) | compile | Prefix, G9Prefix, G9PrefixRole |
| Re-export, don't alias; no FQN noise; one package clause chain | G46, G47 | M-RULES E-ALIAS, E-FQN (a fully qualified reference to a symbol the file could import; a `type X = other.X` alias outside a re-export) | compile | G46, G47Root, G47Fqn, G47Self, G47Package |
| Config split by area; the domain never reads config | AGENTS.md, G31 | M-GRAPH (config parts depend on model, never the reverse) | compile | config-place |
| Upstreams dissolved into plugins | G32 | M-GRAPH (upstreams projects see plugin-api only; no area sees them) | compile | bucket on upstreams |
| The CLI is a pure HTTP client | AGENTS.md | M-LIB (no pgjdbc, Magnum, Flyway in `cli`'s classpath) + M-GRAPH | build | — |
| Kindlings first: where a concern has a Kindlings module, no alternative library | owner, 2026-12-04; `design/dependencies.md` | M-LIB E-ALTERNATIVE (a resolved class path holding circe-generic, jsoniter-scala-macros, pureconfig-generic, scalacheck-shapeless or -derived, quicklens, Monocle, macwire, ScalaMock, Mockito, difflicious, diffx, avro4s or kittens fails `update`, naming the Kindlings module to use) | build | — |

### 5.2 Values and models

| rule | source | mechanism | class | current check |
|---|---|---|---|---|
| No primitive for a concept that has a newtype; no Boolean in a public model or wire signature | rule 1, G1, ADR 0027 | M-RULES E-PRIMITIVE (a public def of a model, wire or surface part whose parameter or result is `String`/`Int`/`Long`/`Double`/`Boolean`/`UUID`/`Instant` raw) | compile | Primitive, BooleanParam, G44PlainDef |
| The raw value only in the companion or a boundary instance | rule 1, G2, G44, G45 | M-VIS: no public unwrap exists; `raw`/`parse` are `private[kernel]`; E-PKG stops anyone declaring `kernel` | compile | G44, G45Boundary, G44Conversion |
| A newtype from a runtime value only in its companion or a boundary | rule 1, G44 | M-TYPE: `apply` is a Hearth macro that refuses anything but a literal (`design/kernel.md` §1 as built); canaries `types/<case>/` fail with the type's error and no rule id, and `admitted/<case>/` compile under every rule of their part | compile | G44 construct |
| A grant is minted only by the operations registry | `design/features.md` §5, `spikes/granted.md` (design 3) | M-TYPE: each `Granted` case is a final class with a kernel-private constructor whose inline factory is a Hearth macro refusing an expansion outside `com.histmersion.operations` and test sources; canaries `types/Grant*/` (the factory outside operations, through an inline wrapper, `new`, `fromProduct`, a subclass, a supplied evidence) and `admitted/GrantMintedByOperations/`; E-CAST refuses written cast-based forgery (`GrantedSuite`) | compile | — |
| Client newtypes are `Pure` | rule 2, G8 | M-RULES E-CLIENT (a `Newtype[_, C]` with `C` other than `Pure` in a wire part, `plugin-api`, `cli`, `web`) | compile | ClientRefined |
| A record with an invariant has a private constructor | rule 2, G6 | M-RULES E-SMART (a case class with a constrained field whose companion has a smart constructor but the constructor is public; a public constructor of a type whose companion returns `Either` from `from`/`parse`) | compile | smart-constructor (G59 had no check) |
| Separate models per layer; codecs only in wire, stored and config packages | rule 3, G7, G18 | M-LIB (no codec library in model) + M-DERIVE + M-RULES E-DERIVE (a hand-written `given` — a definition, not a `using` parameter that asks for one — of `JsonValueCodec`, `Schema`, `DbCodec`, `ConfigReader` outside `boundary-*`; an upstream derivation that lives in a core artifact — `Schema.derived`, `sttp.tapir.generic.auto`, `JsonCodecMaker.make`, scala-yaml's `derives YamlCodec` — naming the Kindlings replacement) | compile | Layer, Derives |
| `derives`, not a separate `given … = derived` line | rule 7, G18 | M-RULES E-DERIVE (`.derived` call outside a `derives` clause) | compile | Derives |
| Lenses, not `.copy`; `@tailrec` loops, not allocating folds | rule 8, G19, G20 | M-RULES E-COPY (`.copy(` on our case classes), E-FOLD (`foldLeft`/`foldRight` whose accumulator is a case class or tuple) | compile | Copy, fold |
| Strict equality; no comparison of unrelated types | G53, G67 | M-FLAGS `-language:strictEquality`; `CanEqual` only from `derives` or `Newtype` (E-CANEQUAL for a hand-written `CanEqual` given) | compile | SilentCompare, CanEqualHome |
| Vocabularies are enums with wire strings; render through the wire string | G35, G28 | M-RULES E-VOCAB (an object whose members are only string constants; a string interpolation of an enum value without its `wire`/label) | compile | vocabulary, SilentInterp |
| A `Pure` newtype's `option`/`either` never fails | G44 | M-TYPE: the kernel has no `option`/`either` for `Pure` types | compile | SilentPure |
| No empty string for "absent" | G100 | M-RULES E-EMPTY (`getOrElse("")`, `""` as an argument where a newtype is expected); SQL snapshot rejects `coalesce(…, '')` | compile + build | — |
| No default arguments in wire records; a caller states every field | G64 | M-RULES E-DEFAULT (a default parameter value in a wire or stored record) | compile | CaseDefault |
| Arguments of the same type are passed by name | G55, ADR 0027, C6 | M-RULES E-ARG (a call passing positionally to a method with two parameters of one type, or a Boolean literal positionally) | compile | G55Positional, UnnamedBoolean |
| Years have stated semantics; time is `Instant`; ids from an injected source | G86, G101, G88 | M-TYPE (`Year` constraint, `Year.Astronomical`) + M-RULES E-GLOBAL (`UUID.randomUUID`, `Instant.now`) | compile | — |
| Secrets cannot be printed or serialised | G73 | M-TYPE (`Secret` has no `Show`, codec or `CanEqual`; `toString` constant) + E-DERIVE refuses a codec for it | compile | — |
| One markup type; markup reaches the DOM only through the sink | G96, ADR 0016 | M-TYPE (`Html` only from `html"…"`) + M-RULES E-HTML (`innerHTML`, `outerHTML`, `insertAdjacentHTML`, `document.write`, Laminar's `htmlProp`, `htmlAttr` and `foreign…Element` outside `web-kernel`, where the sink lives; any other `…Html` newtype) | compile | HtmlSink, HtmlNewtype |
| The page sends every request through one type | G105, G107, W3 | M-RULES E-RAWREQ (`fetch`, `XMLHttpRequest`, `WebSocket`, scala-js-dom's `Ajax` outside `web-kernel`) | compile | — |
| Schemas from Kindlings annotations; one Jsoniter config home in boundary-json for wire and stored codecs and schemas | G48, ADR 0026 | M-DERIVE + M-RULES E-SCHEMA (a `Schema` built by hand or a `JsoniterConfig` given outside boundary-json) | compile | G48, SchemaConfig |
| `NonEmptyVector` for "at least one" | G66 | M-RULES E-NONEMPTY (`.head` on a `List`/`Vector`; a pattern on a `NonEmptyVector`'s structure) | compile | NonEmptyPattern |

### 5.3 Problems

| rule | source | mechanism | class | current check |
|---|---|---|---|---|
| One typed problem ADT per area; no problem built from a string | G60, ADR 0030 | M-TYPE (problem cases take newtypes and enums) + M-RULES E-PROBLEM (a `String`/`Throwable` field in a `Problem` case; `Fault`/`Unrecognised` built outside the kernel) | compile | G5Problem, G60FromString, ProblemField, Unrecognised, Relayed |
| A caller branches on the case, never the sentence or other text | G60 | M-RULES E-TEXTBRANCH (a `match`/`if` on a `String` produced by `getMessage`, a `Wording`, or a wire text) | compile | G5ProblemText, G5TextBranch |
| Outside text shown only at an edge | G60 | M-RULES E-EXTERNAL (`getMessage` outside `Faults`) | compile | G60External, Unclassified |
| Java nulls met only at the edges | D9 | M-RULES E-NULL (`.nn`, seen as its expansion's `Scala3RunTime.nnFail`, and a `null` literal outside inlined code, except in `boundary-*`, the `util.*` infra parts, the tool projects and the web map facade, the package `com.histmersion.web.kernel.map` of `web-kernel` and none of its subpackages (owner, 2026-12-20); `compile/E-NULL/web-kernel` and `compile/E-NULL/web` prove every other web package still refused, `admitted/NullInMapFacade` the facade admitted; E-CAST keeps no exception there) | compile | — |
| Only `util.database` mints a transaction | `design/capabilities.md` §3.3 | M-RULES E-TX (a class, object or anonymous class that is a `ReadTx` or `WriteTx` outside the `util.database` parts; `ReadTx`/`WriteTx` stay open traits because no Scala visibility reaches `util.database` from `domain.kernel.database`; test sources may fake one) | compile | — |
| Every problem kept | G60 | M-TYPE (`Problems` is non-empty, services return all) + E-NONEMPTY | compile | FirstProblem |
| Outcome decides HTTP status, MCP error flag and exit code | ADR 0014, G111, G116 | M-TYPE (total matches over `Outcome`) + M-FLAGS (exhaustivity) | compile | ExitOnProblemsSuite |
| Catch `NonFatal`, never `Throwable` | AGENTS.md | M-FLAGS `-Wconf:id=E235:e` with no `@nowarn` possible, and M-RULES E-CATCH: a catch case every `Throwable` matches (`_`, a bare name, a type test on `Throwable` or a supertype), guarded or after other cases — which E235 does not see (`case NonFatal(_)` then `case _: Throwable` compiles under it) —, outside `boundary-faults`; the two process edges that must catch everything are `util.runtime`'s worker shell and the entry points, which use the kernel's `Faults.last(…)` — a method, not a suppression | compile | E235 |
| No wildcard `case _` on our sealed types | G92 | M-RULES E-WILDCARD (known limit: a typed pattern `case x: T` counts as a wildcard whatever `T` is, so `collect { case a: T => a }` over our sealed types is refused too; match the case by its extractor, `case a @ T(_)`) | compile | — |

### 5.4 Services, transactions, persistence

| rule | source | mechanism | class | current check |
|---|---|---|---|---|
| A service is a trait with `Implementation` and `InMemory` in its companion | rule 13, G16, G42 | M-RULES E-SERVICE (a `…Service` trait whose companion lacks a private `Implementation` or a public `InMemory`, or a `…Service` class) | compile | Service |
| Tests run on `InMemory`; every service has one contract suite on both | G17, B4 | M-ARCH (every service trait has a suite extending its contract and instantiated with both twins; a non-contract suite that opens a database fails) | build | test-db |
| Controllers, not handlers; controllers never call repositories | G26, G79 | M-GRAPH (surface parts do not depend on infra parts, so a port's Postgres implementation and the `…Store` facades are out of reach) + M-RULES E-CONTROLLER (a `…Controllers` class referencing a repository port or a `Transactor`, which share its package) | compile | — |
| Repositories never own transactions | rule 11, G13, G14, G78 | M-TYPE (`ReadTx`/`WriteTx` opaque; only `util.database` builds a `Transactor`) + M-LIB (Magnum's `connect`/`transact` hidden behind `private[database]`) | compile | Transaction, datasource |
| Writes need a write transaction; no nested or escaping transactions | G76, G77 | M-TYPE (`WriteTx`, `NotGiven[ReadTx]`) + M-CAPTURE (a result capturing the transaction outlives its scope; `Detached[A]` beside it until the M0 spike retires it) | compile | — |
| No I/O while a transaction is open; no transaction used from a fork | G76, `design/persistence.md` §2 | M-CAPTURE (the work's capture set excludes `Io`; `fork`'s body excludes `Tx`) + M-TYPE (`NotGiven[ReadTx]` on the I/O entry points) | compile | — |
| Every write takes the maintenance permit | G89 | M-TYPE (`Transactor.write` takes it; nothing else writes) | compile | G89Unguarded |
| No discarded outcome of a write | G94 | M-FLAGS `-Wnonunit-statement`, `-Wvalue-discard` | compile | DiscardedOutcome |
| No String reaches SQL text | G58, #53 | M-VIS (raw Magnum constructors behind `private[database]`) + M-RULES E-SQL | compile | G58Raw |
| No vocabulary literal in SQL; `ORDER BY` ends with a unique key | G97, TotalOrder | M-RULES E-SQLVOCAB (source phase over `sql"…"` literals) + the SQL snapshot suite with `EXPLAIN` | compile + build | TotalOrder |
| A table is named in SQL only by its owner's infra part | rule 10 | M-RULES E-TABLE (table names in `sql` literals vs the owner table) | compile | — |
| Applied migrations are immutable; new ones name their owner | G93, A5 | M-CHECK E-MIG (the pins of the copied V109–V116 are constants in the enforcement plugin; all pins must remain; a new file must be `V<next>__<area>_…` in its owning infra resources; versions are unique across areas and consecutive from V117, preserving the adopted gap at V114). The runtime index discovers all infra resources in numeric version order + the restored-copy schema diff (#66) | build | MigratorSuite; `scripts/enforcement/tests/migrations-test.py` |
| Every stored JSON column has its own shape, decoded without fallback | G91, G68 | M-ARCH (every `jsonb` column of the migrated schema has a stored type and golden rows) + M-RULES E-ASSUME (`.assume`, `refineUnsafe` outside the kernel) | build + compile | G68 |
| Vocabulary columns carry a CHECK of the enum's wire values | G83 | M-ARCH generated DB suite | build | — |
| Lifecycle columns change only through `transition(from, to)` | G84 | M-RULES E-LIFECYCLE (an `UPDATE … SET <lifecycle column>` in a `sql` literal outside a `transition` method) + exhaustive transition tests (M-LAW) | compile + build | — |
| Concurrent edits cannot overwrite each other | G85, B5 | M-TYPE (every write operation's input type has a `Revision` field — the registry refuses to build otherwise, E-REVISION at registry construction in a test) | build | — |
| Polymorphic links cannot dangle | G102 | M-ARCH generated delete suite | build | — |
| `jobs` is a sealed ADT | G95 | M-TYPE (stored shape per kind) | compile | — |
| No GET writes except named caches and the log | #133, E43 | M-TYPE (an `Operation.read` handler receives only `ReadTx`; caches and the log are `util` services without a `WriteTx`) | compile | GetWrites |
| One server per database; a restore quiesces workers | G90, G123 | M-ARCH second-start and restore-drain suites | build | — |

### 5.5 Surfaces: operations, security, CLI, MCP

| rule | source | mechanism | class | current check |
|---|---|---|---|---|
| Every operation implemented once; REST, MCP, CLI from one registry | AGENTS.md, G72 | M-TYPE (exhaustive handler match per catalogue) + M-RULES E-SURFACE (a Tapir endpoint, Chimp tool or scallop command defined outside `operations`, `cli-kernel` and the catalogues) | compile | Scallop, routes registry |
| Every request has a resolved principal; reads gated like writes; Host/Origin checked | G69–G71 | M-TYPE (`Granted[P]` minted only by the registry) + M-ARCH matrix test (every operation × principal) + the HTTP suite for Host/Origin | compile + build | — |
| A permission is required by type | G114 | M-TYPE (service write methods require `Granted[P]`) | compile | — |
| CLI credentials never on the command line | G74 | M-ARCH (the generated command tree has no option whose type is `Secret`) | build | — |
| The SQL hatch cannot read authentication or personal tables | G75 | M-ARCH DB suite (`permission denied` for the `query` role on every table an area marks personal or authentication in its `DataContribution`) | build | — |
| MCP inputs are the API types; one size cap; refusals are errors | G115–G117 | M-TYPE (tools generated from operations) + M-ARCH suite over all tools | compile + build | — |
| Rule sentences in descriptions tied to tests | G118 | M-TYPE (`RuleRef` in the typed docs) + M-ARCH (every `RuleRef` names an existing test) | build | — |
| Creating POSTs are idempotent | G124 | M-TYPE (a `create` operation needs an `Idempotency` declaration) | compile | — |
| `--json` everywhere, exit codes from problems, bounded following | G111–G113 | M-TYPE (generic in `cli-kernel`) + M-ARCH generated command-tree suite | compile + build | JsonEverywhereSuite |
| Every operation documented in the reference pages | AGENTS.md "Docs and skills" | M-CHECK (the reference pages' generated sections are regenerated and compared in `test`) | build | CliHelpSnapshotSuite |

### 5.6 Runtime, configuration, files, processes, plugins

| rule | source | mechanism | class | current check |
|---|---|---|---|---|
| No globals: environment, properties, clock, default locale, working directory | rule 12, G15 | M-RULES E-GLOBAL (`System.getenv`, `sys.env`, `sys.props`, `System.getProperty`, `user.home`/`user.dir`, `currentTimeMillis`, `.now()`, `Clock.system*`, `toLowerCase`/`toUpperCase`/`format` without a `Locale`) outside the entry points | compile | Global |
| No side effects in object initialisers | AGENTS.md | M-RULES E-INIT (a `val` in a top-level object whose right side is not a literal, a pure constructor call or a function) + `-Wsafe-init` | compile | — |
| No constants in code: ports, URLs, limits | AGENTS.md | M-RULES E-CONST (a written integer literal > 1024 or URL literal outside the config parts, the verified parts — whose bounds are proved constants — the binary file-format parts of kind `format`, and tests; the kind is declared in `Architecture.scala`, never inferred from a path or annotation: `compile/E-CONST` still refuses 8080 in an ordinary part and `admitted/FormatConstant` admits the same literal in `boundary-raster`; every macro or inline expansion is excluded by §1, regardless of its producer: canaries `admitted/LibraryExpansion` and `admitted/MacroExpansion`) | compile | the reference.conf grep test |
| Threads only in `util.runtime`; resources lent in brackets; mutable state confined | G80–G82 | M-RULES E-THREAD (also: `ox.` named outside `util.runtime`), E-CLOSEABLE (a public method returning `AutoCloseable` outside `util.runtime`), E-MUTABLE (`var` outside a method body, `@volatile`, `synchronized`) + M-CAPTURE (§5.8) | compile | — |
| A shared transaction's binding never crosses threads | ADR 0073 | M-RULES E-CARRIER (java.lang.ScopedValue, java.lang.InheritableThreadLocal, main and test) | compile | — |
| No I/O in domain code | AGENTS.md "core: no side effects", owner 2026-12-04 | M-GRAPH (model parts do not see infra) + M-RULES E-IO (a parameter, field or `using` clause of an `Io` capability type in a model or surface part) + E-PURE (a function-typed parameter of a model part's public method written with the impure `=>` instead of `->` or `->{…}`) + M-CAPTURE | compile | — |
| Files only through `util.storage`; processes only through `util.process`; HTTP only through `util.http` | G23, G39, rule 10 | M-RULES E-FS, E-PROC, E-NET by reference to the JDK types, per area/part (the tool projects, which run the canaries and the architecture tests, may read files and start processes) | compile | FileSystem, Process |
| No reflection in our code | AGENTS.md native image | M-RULES E-REFLECT | compile | — |
| No `println`; user output through `Console`; console only in CLI command code | AGENTS.md | M-RULES E-OUT | compile | — |
| Every setting classified live/rebuilt/set-once; no long-lived captured config | G121 | M-TYPE (components receive `Setting[A]` handles; `AppConfig` is visible only to `server` and config parts) | compile | — |
| An unknown key that disables a protection is an error | B7 | M-TYPE (protection settings are read by a strict reader) + M-ARCH suite | build | — |
| Plugins see only plugin-api | AGENTS.md | M-GRAPH + M-LIB | compile | — |
| One guard around every plugin call | G119 | M-RULES E-PLUGINCALL | compile | — |
| A plugin reaches the world only through its Context | `design/plugins.md` §2, G120, E35 | M-CHECK E-PLUGINSCAN (after `compile` of every first-party plugin, upstream and plugin fixture, `project/enforcement/PluginScan.scala` reads the constant pools of its class files and fails on a class or member that reaches files, sockets, an HTTP client or an sttp backend, processes, reflection, a class loader, threads, `Unsafe` or the JDK's internals, the environment or `java.sql`; a build canary adds a class file naming `java.io.File` to `plugin-fixtures-hello`). The host runs the same scan at `plugin add` and relink pre-flight (M4 P1, with the testkit) | build | — |
| A plugin gets only what it declares | G120 | M-CHECK bytecode scan of every first-party plugin, upstream and fixture at compile; the six gazetteer/event, ten media, three HTTP AI provider and the command-line runtime entrypoints are listed additively in `PluginScan.firstPartyEntrypoints`; unapproved service entries fail compilation. Every class still passes the world-access scan. E-PLUGINSCAN's build canary adds `java.io.File` to all five first-party parts and the external fixture. Manifest grants attenuate every testkit and host call. | build | E-PLUGINSCAN on the external fixture, gazetteers, events, media, AI providers and AI runtimes |
| The SPI version tied to the SPI surface | G99 | M-CHECK (generated surface compared with the stored one for the declared version) | build | SpiSurfaceSuite |
| The plugin testkit's public JVM API is recorded deliberately | `design/plugins.md` §4, `modules/plugin-testkit/api/README.md` | M-CHECK E-TESTKITAPI (`project/enforcement/TestkitApi.scala` reads class files after every `plugin-testkit/compile`, including cached compilation, and compares public/protected class and member signatures with `modules/plugin-testkit/api/public-api.txt`; a mismatch fails until `plugin-testkit/testkitApiUpdate` deliberately records it; class-file reader and mismatch regression checks run with compilation) | build | TestkitApiChecks |
| Native metadata generated or verified | G122 | M-CHECK (generated list vs class path and resources; `--self-check` in the owner's pre-push and nightly native builds, ADR 0117) | build | NativeMetadataSuite |
| No sleeping tests; a skipped DB suite fails | G103, B8, G125 | M-RULES E-SLEEP (`Thread.sleep`, `Ox.sleep` in test sources); the test framework's skip hook fails the run in CI | compile + build | — |

### 5.7 Text, style, comments, formatting

| rule | source | mechanism | class | current check |
|---|---|---|---|---|
| No comments in code | rule 6, G22 | M-RULES E-COMMENT (source phase: any comment token, except Scaladoc on public definitions of `plugin-api` and `plugin-testkit`); M-CHECK E-ASSETCOMMENT for SQL, CSS, JS, HTML, shell and Python, Python docstrings included (the build runs `scripts/comments/comments.py check` over every tracked file before the tests; a build canary adds a commented file). Exempt by form, as rule 6 of the old AGENTS.md (coordinator call, 2026-12-04): functional directives — shebang, `//> using`, the PEP 723 header, `# noqa`, `# type: ignore`, `# shellcheck` (prose after a directive is not exempt) —, help text a script prints from its own header (a shell header in a `sed -n 'A,Bp' "$0"` range, a module docstring the file reads through `__doc__`), and heredoc bodies, which are data; the applied migrations V109–V116 while their bytes equal E-MIG's pins (proposed by M1 lane 1, for the owner: their comments are part of the pinned bytes, so E-MIG and E-ASSETCOMMENT cannot both hold otherwise; an edited copy loses the exemption and fails both) | compile + build | CommentGrowthSuite |
| Public-API Scaladoc names no excuse and does not restate the signature | rule 6 | M-RULES E-DOC (the excuse words; ≥ 80 % content-word overlap with the signature; a `@param` that repeats its name) | compile | ApiDoc |
| Styling in CSS; states are classes; colours are tokens; one control look | AGENTS.md "Styling" | M-TYPE (class and token names generated from `modules/web-kernel/src/main/css/style.css` as the enums `Class` and `Token` into `wire-kernel` (`api.kernel.style`, JVM and JS), the server's pages and the web page seeing the same names) + M-RULES E-STYLE (Laminar style properties and `style`, a colour literal in `web` or `web-kernel`) + M-CHECK E-STYLESHEET (`web/compile` compiles every part that sees `wire-kernel` and fails on a class or token whose generated case no compiled main class of those parts references, a token also counting as used by a `var()` (`StyleUses` reads the class files' constant pools; a word in a source, a string or a test does not count), on a `var()` naming no token, and on two names one Scala case would stand for; a build canary adds an unused class) | compile + build | StyleLintSuite, CssTokensSuite |
| Markup names a class only through the generated `Class` | `design/web.md` §7 | M-RULES E-CLASSTEXT (in all main code and in `web`'s and `web-kernel`'s tests: `class=` in a literal part of an `html"…"`, where `Html.classes` splices the attribute from `Class` cases; everywhere: Laminar's `cls`/`className` outside `web-kernel`, whose `markup.Classes` takes `Class` cases, a literal string given to them in `web-kernel`, and `fromOrdinal`/`valueOf` on a generated `Class` or `Token`); a canary per form | compile | — |
| circe only where Chimp (MCP) and sttp-ai (agents) need it, each behind one adapter | G62 | M-LIB (circe only on the `operations` and `automation-infra` classpaths) + M-RULES E-CIRCE (a circe reference outside the adapter's package) | compile | Circe |
| Formatted | AGENTS.md "Formatting" | M-CHECK `scalafmtCheckAll` as a dependency of `compile` (format-on-compile off, so a CI checkout cannot silently fix it); a source scalafmt cannot parse fails the check as well (`scalafmt --check` exits 0 on one, `spikes/capture-checking.md`), proved by a build canary | build | fmt-check |
| No licence headers | AGENTS.md | E-COMMENT already refuses them | compile | — |
| Prose of the writing guide in agents' prompts | `PromptTrimSuite` | M-CHECK (as today, ported) | build | PromptTrimSuite |

### 5.8 Capabilities (capture checking) and agents

From the owner's decision of 2026-12-04 (`design/capabilities.md`, `design/agents.md`). Every row has a canary that
must fail with the capture checker's error and must compile with the flag off, so a project that loses the flag fails
the build.

| rule | source | mechanism | class | current check |
|---|---|---|---|---|
| Capture checking is on in the projects the design lists, on a stable compiler | owner; D16, D17 | M-FLAGS (verified at load per project) + M-CANARY | compile | — |
| A capability does not hand out what capture checking cannot see | M0 spike (`spikes/capture-checking.md`: `ox.Ox`, JDBC objects and plain iterators are untracked and leave a lending block unnoticed) | M-RULES E-CAPABILITY-MEMBER (a public or package-visible member of a class extending `caps.Capability` whose type is a library type other than the pure value types; the wrapped handles stay private to the part that wraps them) | compile | — |
| A fork only inside a scope; neither the scope nor a `Fork` escapes it; no `break` across threads | VirtusLab post, steps 1–4; G80 | M-CAPTURE (`supervised(body: Scope ?=> A)`, `fork(body: ->{any.except[Control].except[Tx]} A)(using scope: Scope): Fork[A]^{scope}`) | compile | — |
| A lent resource (process session, temporary directory, stream, store handle) is not used after its bracket | G80 | M-CAPTURE (the resource type is a capability; the bracket's result cannot capture it) + E-CLOSEABLE | compile | — |
| A request's grant does not outlive the request | G114, E34 | M-CAPTURE (`Granted[P]` extends `Authority`) | compile | — |
| A secret is transformed only by pure functions and revealed only at the boundary | G73; TACIT `Classified` | M-CAPTURE (`Secret.map(f: A -> B)`) + M-TYPE (`Secret.Use`) | compile | — |
| An agent tool is callable only with its grant; grants are minted only by the engine and only for the role's tools | ADR 0037; TACIT | M-VIS (`ToolGrant` constructor `private[agents]`) + M-TYPE (`Toolbox[R]` derived from the role's tool types) + M-ARCH (the registry refuses a workflow naming a tool no area contributes) | compile + build | the run-token allowlist (run time) |
| A tool grant does not outlive its step | TACIT | M-CAPTURE (`ToolGrant[T]` extends `Authority`) | compile | — |
| Agent tools cannot write | ADR 0037, approvals | M-TYPE (write methods need a write `Granted[P]`; a step lends only the read grants its tools declare) + M-ARCH (the operation × principal matrix includes `Principal.Agent`) | compile + build | — |
| Command-line runtimes start with their built-in tools off | TACIT's "disable built-in tools"; today's `ClaudeCode`/Codex flags | M-ARCH (a suite renders each runtime plugin's command line for every role and asserts the built-in tool set is empty or the role's declared web tools) | build | — |

### 5.9 Formal verification (Stainless)

From the owner's decision of 2026-12-04 (`design/verification.md`). Every row has a canary in `enforcement-canaries`,
compiled in a check configuration of its own: it must fail with the expected verdict in the JSON report (or the
expected rule id), and the canary runner derives the expected set from M-VERIFY's verdict kinds and E-VERIFIED's
cases, so a verdict or a case without a canary fails, as in §8.1.

| rule | source | mechanism | class | canary |
|---|---|---|---|---|
| Every verification condition of a verified part is proved: postconditions, preconditions at every call, assertions, pattern-match exhaustiveness, arithmetic without overflow (`strict-aritmetic`), measures | owner; D22, D23 | M-VERIFY (any VC not valid fails, with its counterexample) | build | a false `ensuring`; a call breaking a callee's `require`; an `Int` sum that overflows within its stated bounds |
| A timed-out or undecided proof fails like a false one | owner | M-VERIFY (unknown and timeout, from the cache or not, are failures; a per-VC timeout set in the generated `stainless.conf`) | build | `V-TIMEOUT`: a VC no solver proves (Fermat for n = 3) with a two-second timeout and no resource limit, which must come back inconclusive for the reason "timeout", not hang (this also proves `stainless.conf` is read); `V-RESOURCE-LIMIT`: the same VC with the build's timeout and its `--z3-rlimit`, which must come back inconclusive for the reason "resource limit reached" (this proves the deterministic limit is passed) |
| Every verified function terminates | owner | M-VERIFY (`check-measures`, `infer-measures`; any status other than "terminates" fails) | build | a recursion without a decreasing measure; a `decreases` that does not decrease |
| No vacuous proof | Stainless v0.11.2 notes | M-VERIFY (`sat-precond = all`: an unsatisfiable precondition fails) | build | a function whose `require` is `x > 0 && x < 0` and whose false `ensuring` would otherwise verify |
| No escape in a verified part: `@extern`, `@ignore`, `@library`, `@dropVCs`, `@pure` on an extern, `choose`, `???`, `assume`, `sys.error`; the rule's definition may name a package where one is allowed, never a file, and names none | owner; `design/verification.md` §4.2 | M-RULES E-VERIFIED (product compile of every verified part) | compile | one per construct |
| Specifications do not run in the binary and cannot fail there: `require`/`assert`/`ensuring` only from `stainless.lang.StaticChecks`; `forall`, `old`, `snapshot` and `@ghost` definitions only inside a specification, `ghost(…)` or `decreases(…)` argument; no `require` on a public function; every public function has an `ensuring` whose receiver is the whole body, written `{ body }.ensuring(…)` (scalafmt re-attaches a bare method-level `.ensuring` to the body's last line, silently weakening the contract); no `scala.Option` or `scala.collection` | `design/verification.md` §2, §4.2 | M-RULES E-VERIFIED + Stainless's own ghost check in the check compile | compile | `Predef.require` in a verified part; `forall` in a function body; a public function with a `require` (as built: one canary per case, `canaries/compile/E-VERIFIED/kernel-verified/<case>/`: no postcondition, an unbraced multi-line body, a nested `ensuring`, `require` in a public function, `forall`/`old`/`snapshot`/a ghost call in a body, `scala.Option`, `scala.collection`, each escape annotation, `choose`, `???`, `sys.error`; `library-model/stainless-outside`) |
| The proof is about the source that ships | D22 | M-GRAPH (the check project is generated; its source directories equal the product part's; it has no dependents; its compiler, plugin and conf are the pinned ones) | compile | a check project with a source directory of its own; the plugin's `verify:false` |
| Verified parts are pure and see nothing but lower verified parts and the Stainless library; the library is named only in verified parts | `design/verification.md` §4.1 | M-GRAPH + M-LIB (allow-list: the Scala library and `ch.epfl.lara:stainless-library`; on a model part's class path only through its verified part) + M-RULES E-VERIFIED (a reference to `stainless.*` outside a verified part) | compile + build | a verified part depending on Iron or a model part; `import stainless.annotation.*` in a model part |
| The proof cache cannot make a false proof pass where it counts | `design/verification.md` §6 | M-CHECK (`.stainless-cache/` tracked by git is an error) + the integrity job verifies with the cache off | build | a committed cache entry |

### 5.10 TASTy architecture checks (arch4s, #539)

`architecture` alone resolves arch4s core/lang/library/importer 0.1.0 in test scope,
with Scala's compiler and TASTy inspector pinned to 3.10.2-RC2. The generated test
edges include the JVM application parts. Their compiled main/test directories and
the build root are provided as `histmersion/tasty-products.tsv`; the forked test JVM
also receives their dependency classpaths. Sources must compile before inspection.
Empty inputs and missing compiled products fail with **M-ARCH-INPUT**.
The architecture suites run serially and import directories together.

| id | what fails | canary / control |
|---|---|---|
| **M-ARCH-CONVERSION** | A method/extension with exactly one case-class parameter and a case-class return type in a different model, wire or infra/stored source root records an instantiation of that returned class without a Chimney dependency in the same member. The input classification comes from the generated source layout. The rule also fails if it finds no eligible mappings. | `ConversionSuite`, compiled fixture `architecture/canaries/conversions/Mapping.scala`: explicit domain → wire and domain → stored constructors fail with this id; actual `transformInto` expansions for domain → wire and stored → domain pass. |

The detector covers direct product mappings. It cannot prove collection, sum or
wrapped-result mappings, synthetic factory calls the importer omits, or a mixture
of Chimney and manual construction in one member. It does not infer a constructor
from an arbitrary call edge: arch4s 0.1.0 records the callee type, not its member.
No source or symbol exemption, frozen result, or alternate TASTy walker is used.

`TastyImportSuite` imports next's compiled `TopLevel`, `BookmarkService`, and
`BookmarkServiceContract` to verify version compatibility and both input scopes.
Its compiled `imports/Port.scala` fixture also records the upstream companion
representation limit: nested twins survive, but the trait replaces its companion's
members, preventing reliable tracing through service factories.

E-SERVICE and E-GRAPH remain compile/build checks. `Catalogue.Declared` already
requires `Requires[?]`, making a registered operation without a declared permission
unrepresentable. Repository confinement, transaction callers, package cycles,
contract wiring, and SPI annotations have not been enabled by this slice: the exact
findings and owner/upstream decisions are in [the #539 audit](m0/arch4s.md).
Those findings are a report, never a baseline read by the checks.

## 6. What the build prints: examples

**The raw value in the domain** (`library-model`):

```scala
package com.histmersion.domain.library.sources
def shortKey(citekey: Citekey): String = citekey.value.take(8)
```
```
[error] -- [E008] Not Found Error: …/library/sources/Short.scala:2:57
[error] 2 |def shortKey(citekey: Citekey): String = citekey.value.take(8)
[error]   |                                         ^^^^^^^^^^^^^
[error]   |value value is not a member of com.histmersion.domain.library.sources.Citekey.T
[error] -- [E-PRIMITIVE] …/library/sources/Short.scala:2:34
[error]   |a public definition of a model part returns String for a concept: return a newtype (rewrite/design/kernel.md §1)
```

**Reaching for the kernel package to unwrap** (any area):

```scala
package com.histmersion.kernel.sneaky
```
```
[error] -- [E-PKG] …/library/sources/Sneaky.scala:1:9
[error]   |project library-model may declare packages under com.histmersion.domain.library and com.histmersion.config.library only
```

**A domain importing the database** (`library-model`):

```scala
import com.augustnagro.magnum.*
```
```
[error] -- [E008] Not Found Error: …/library/sources/SourceRules.scala:3:11
[error]   |value augustnagro is not a member of com
```
(and `sbt update` already failed if someone added Magnum to the part: `[error] [E-LIB] library-model may not depend on com.augustnagro:magnum_3 (part model allows: scala, iron, ox)`.)

**An upward dependency in the build** (`build.sbt`):

```scala
libraryModel.dependsOn(researchModel)
```
```
[error] [E-GRAPH] library-model depends on research-model; library may see util.*, automation, catalogue, media (rewrite/design/modules.md §3)
```

**A write inside a read transaction:**

```scala
db.read:
  repo.save(source)
```
```
[error] -- [E172] Type Error: …/library/sources/SourceService.scala:41:16
[error]   |No given instance of type com.histmersion.kernel.database.WriteTx was found for parameter x$2 of method save
```

**A transaction escaping in a lazy result** (capture checking; the message is the one the VirtusLab post shows on Scala
3.10.0 for its escaping `Ox`, here for the context parameter of `read`):

```scala
val rows: Iterator[Source] = db.read(repo.cursor(filter))
```
```
[error] -- Error: …/library/search/SearchService.scala:27:22
[error]   |Capability `contextual$1` outlives its scope
```

**A transaction used from a fork** (the message below is illustrative, not quoted from a compiler run):

```scala
db.write:
  supervised:
    fork(repo.save(source))
```
```
[error]   |the argument of fork may not capture ReadTx: its capture set is {any.except[Control].except[Tx]}
```
(The canary asserts that compilation fails in the capture checker at that position, not the sentence; the M0 spike
records the real wording.)

**A tool call without its grant** (an agent step whose role does not have `followups`):

```scala
step(ArticleFixer):
  followups.call(FollowupsInput(citekey))
```
```
[error]   |No given instance of type com.histmersion.domain.automation.agents.ToolGrant[Followups] was found for parameter of method call
```

**An alternative to a Kindlings module** (`build.sbt` of any part):

```scala
libraryDependencies += "com.softwaremill.quicklens" %% "quicklens" % "1.9.12"
```
```
[error] [E-ALTERNATIVE] library-model resolves com.softwaremill.quicklens:quicklens_3: use kindlings-optics (rewrite/design/dependencies.md §4)
```

**A service write without its permission:**

```scala
def rename(from: Citekey, to: Citekey): Either[Problems, Source] = sources.rename(from = from, to = to)
```
```
[error]   |No given instance of type com.histmersion.kernel.Granted[com.histmersion.kernel.Permission.SourcesWrite] was found for parameter of method rename
```

**An operation without a handler:**

```
[error] -- [E029] Pattern Match Exhaustivity Warning: …/library/sources/SourceHandlers.scala:12:59
[error]   |match may not be exhaustive. It would fail on pattern case: SourceOperations.Rename
[error] No warnings can be incurred under -Werror (or -Xfatal-warnings)
```

**A suppression:**

```scala
@nowarn("msg=unused") private val cache = …
```
```
[error] -- [E-SUPPRESS] …/media/assets/Thumbnails.scala:9:1
[error]   |@nowarn is not allowed: fix the warning (rewrite/enforcement.md §1)
```

**A comment:**

```scala
val limit = settings.pageSize // the UI asks for 20
```
```
[error] -- [E-COMMENT] …/personal/BookmarkService.scala:22:31
[error]   |a comment in code: say it with a name or a type; a decision goes in docs/adr, a shortcut in an issue
```

**The system clock:**

```
[error] -- [E-GLOBAL] …/automation/scheduler/Tick.scala:17:22
[error]   |Instant.now reads the system clock: take the Clock the composition gives you
```

**A false proof in a verified part** (`kernel-verified`; Stainless's own report shows "=> INVALID" and "Found
counter-example:" for a failed VC, Getting Started page; the M-VERIFY line is illustrative, the spike records the
report's real fields):

```scala
private[kernel] def toHistorical(year: AstronomicalYear): Long =
  if year < 0L then year - 1L else year
.ensuring(historical => historical != 0L)
```
```
[error] [E-VERIFY] kernel-verified-check: postcondition of AstronomicalYear.toHistorical is INVALID
[error]   counterexample: year = 0
[error]   (rewrite/design/verification.md §3.1)
```

**An escape in a verified part:**

```scala
@extern def mergeKey(left: Citekey, right: Citekey): Citekey = …
```
```
[error] -- [E-VERIFIED] …/data/verified/merge/Renames.scala:12:1
[error]   |@extern is not allowed in a verified part: prove it, or move it out of the verified part (rewrite/design/verification.md §4.2)
```

**A vocabulary in SQL:**

```scala
sql"SELECT citekey FROM sources WHERE status = 'contested'"
```
```
[error] -- [E-SQLVOCAB] …/library/sources/SourceQueries.scala:30:47
[error]   |'contested' is a wire value of Source.Status: bind the enum ($status), never write it into SQL text
```

## 7. Rules only review can judge, and how to shrink the list

| rule | why no mechanism | what shrinks it |
|---|---|---|
| Names say what code does (rule 5) | meaning is not decidable | E-ARG, E-PREFIX, E-PRIMITIVE and a banned-name list in public signatures (`data`, `info`, `value`, `tmp`, `x`, `util`, `helper`, `manager` as a type suffix, `_1`-style positional names, G55) |
| Scaladoc says what the signature cannot | judgement | E-DOC's mechanical parts; Scaladoc only in two modules |
| A non-obvious decision has an ADR | judgement | a PR template question; the review agent's checklist |
| The right area and feature for a new type | domain judgement | E-PKG, E-GRAPH and E-VIS make every wrong choice that crosses a boundary fail; the rest is naming |
| Each operation's permission is the right one | `Granted[P]` proves a check for `P`, not that `P` fits | the generated operation × permission table, a snapshot the owner reads on every change |
| A newtype's constraint is the domain's | judgement | M-LAW property tests from the constraint; the review of the companion |
| Tests are meaningful | coverage is not correctness | generated law suites, contract suites on both twins, oracles against the current app |
| InMemory matches the database beyond the contract suites | equivalence is undecidable | generated operation sequences run on both twins (M-LAW) |
| User-facing wording | judgement | the sentence ledger pins every sentence; the writing guide |
| The UI's look and interaction | judgement | browser tests, budgets, screenshots in the docs build |
| A plugin's manifest grants are reasonable | judgement at `plugin add` | the allow-list scan and the attenuated context bound what a grant can do |
| A role's tools are the right ones for its job | judgement, as for permissions | the role → tool table is generated from the role types and read by the owner on every change; `ToolGrant` makes the table the whole truth |
| A verified part proves what matters | a proof shows the specification holds, not that it is the right one | every public function must carry an `ensuring` (E-VERIFIED); the specifications are read in review like a newtype's constraint; the law suites check the same properties on the shipped bytecode |
| A Kindlings gap was fixed upstream, not worked around | intent is not decidable | E-DERIVE and E-ALTERNATIVE refuse the two usual workarounds (a hand-written instance, another library); what remains is a lane waiting for a release, visible in its issue |

## 8. Protecting the enforcement itself

The enforcement code is: `project/enforcement/**` (the sbt plugin: architecture table, library allow-lists, flags,
migration pins, the Stainless pins — fork compiler, plugin, library — and the generated `stainless.conf`), `modules/enforcement-rules/**` (the compiler plugin), `modules/enforcement-canaries/**`,
`modules/architecture/**` (the cross-project tests), `.scalafmt.conf`, `.github/workflows/**`, `.github/CODEOWNERS`,
and the agent hooks in the research workspace's `.claude/`.

1. **Canaries prove it is on.** Each rule has a canary source that must fail with its id (M-CANARY). Disabling a
   rule, removing the plugin from a project or loosening a flag makes a canary compile, and the build fails. A
   canary cannot be deleted silently: the canary runner derives the expected set from the rule ids the compiler
   plugin and the sbt plugin declare, so a rule without a canary fails, and a canary without a rule fails.
2. **The integrity job reads the policy from the base branch.** A CI job that runs on `pull_request_target` checks out
   the **base** commit's enforcement code and runs its canaries, its load-time checks and the verification (with the
   proof cache off) against the PR's sources. A
   PR that edits the enforcement code therefore still meets the old rules in CI, and the job fails it until the
   enforcement change is merged on its own. A PR that changes enforcement paths also runs the base's canaries
   under its own enforcement: every one must still fail, so a rule can be added or tightened, never removed or
   loosened. GitHub reads a `pull_request_target` workflow from the default branch only, so the workflow file is on
   the default branch too. `next` merges through GitHub's merge queue (squash; decided 2026-12-05): the queue's
   `merge_group` runs would take their workflows from the pull request being merged, so the integrity jobs judge a
   merge group from the default branch's workflow instead (`workflow_run` of the `next` workflow), and report as a
   GitHub App whose key only the default branch's runs can reach; the ruleset requires the integrity checks from that
   app, so no workflow a pull request edits can post them. As built: `m0/integrity.md`.
3. **A batch into `master` needs the owner's hardware key; a lane never waits for it** (decided 2026-12-05). Into
   `next` and the lane and feature branches, an enforcement change merges on green like any other: points 1 and 2 make
   loosening fail there without a signature. Into `master`, the protected branch (the cut-over and each later
   promotion), a commit that touches an enforcement path must be signed by the owner's enforcement key (a FIDO2 SSH
   signing key, `ed25519-sk`, not resident, a touch per signature: an agent can read the key handle on disk but cannot
   sign without the token); the integrity job verifies the SSH signature against the base branch's
   `.github/enforcement/allowed_signers` and accepts only a security key whose `SHA256:` fingerprint the base's
   `owner-fingerprints` lists. The owner's everyday GPG key does not count, so agents cannot promote enforcement into
   `master`. A batch is one snapshot commit of `next`'s tree (`m0/integrity.md`).
4. **GitHub rulesets:** on `next`, the merge queue (squash, every group green), required status checks (format,
   build, build-canaries, and the base-rules and base-canaries integrity results from the integrity app), required
   linear history and signatures, no force push, no deletion, no bypass actors
   (`.github/enforcement/ruleset-next.json`); on `master`, the same checks by job name plus the signature job, no queue
   (`ruleset-master.json`);
   CODEOWNERS on the enforcement paths.
5. **Agent hooks** (decided 2026-12-05): `.claude/hooks/deny-enforcement-edits.sh`, a `PreToolUse` hook, refuses
   agent writes to the owner's files — those that take effect only on `master` (`ruleset-master.json`, the key's
   `owner-fingerprints` and `allowed_signers`), the hooks themselves and `.claude/settings.json` — and the use of
   `--no-verify`, unsigned commits and force pushes of `next` or `master`. A lane edits the rules, canaries,
   `project/`, `build.sbt`, the architecture tests and the workflows on its branch: points 1–2 judge that change.
   Hooks are a convenience, not the guarantee: points 1–4 hold without them.
6. **Nothing to edit to pass.** There is no list a PR could extend to make a violation pass: rule definitions name
   areas, parts and libraries, never application files or symbols, and the only way to change them is an enforcement
   pull request on its own, checked by points 1–3.
