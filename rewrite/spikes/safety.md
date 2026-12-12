# Spike: Scala safety checks beyond capture checking

The current product pin is GraalVM CE 25.6 / JDK 25.0.5.1; the versions below record the original experiment.

Run on 2026-12-06 in `spike-safety`, based on `3fe622755d9d10824f59dc010167de7baff281df`.
All experiments are outside the product build in [`spikes/safety/`](../../spikes/safety/README.md).
No product source, enforcement rule, decision, compiler pin or Git state was changed.

**The pinned compiler already implements both separation checking and safe mode. A nightly is not required.**
Enable separation checking in compatible projects, retain the existing checks, and prepare a written-cast rule.
Do not enable safe mode throughout the application: trusted implementation code and the current libraries need
different treatment from code consuming a bounded capability API. Mutation API changes also need a formatter fix.

## Method and evidence

Scala CLI 1.19.0, macOS ARM64, GraalVM CE 25.5.5, JDK 25.0.5. The product pin is
`org.scala-lang:scala3-compiler_3:3.10.2-RC2`, from `project/enforcement/Versions.scala`.
The additional compiler is **`3.11.0-RC1-bin-20261205-def595b-NIGHTLY`**, the version resolved by `3.nightly`
on the run date. [Resolution log](../../spikes/safety/results/nightly-resolution.log).
No compiler change is proposed for the product.

Each result log records the complete command, diagnostics, exit status and elapsed time. `run.py` checks expected
successes and failures, including diagnostic text. Negative fixtures deliberately contain forbidden operations;
they are compiler inputs, never product sources. Runs without `-Werror` isolate compiler warnings; they are
explicitly identified below and are not proposed build settings.
Recorded commands run from the repository root. Paths in commands and diagnostics are repository-relative;
external cache, JDK, home and temporary paths use placeholders such as `<coursier-cache>` and `<home>`.

Library probes use the full `Flags.strict` list, including `-source:future`, `-Wall`, `-Werror`,
`-Xcheck-macros`, and the two error-promoting `-Wconf` settings. Explicit nulls are tested separately.
Availability and minimal negative probes use `-Werror`, plus `-unchecked` where relevant.
These are compilation experiments, not a whole-build migration or a runtime concurrency proof. No database was
contacted. Metals was unavailable in the session; compiler diagnostics came directly from Scala CLI.

The API/fetcher fixture comes from `m4-fetcher-arxiv` commit
`73c1c12efe86988d8920916f1909fdc895e1e9c6`; this checkout predates that plugin and its `SourceFetcher` API.
The newtype fixture comes from this checkout. Only Scaladoc was removed from the original fixtures.
[`provenance.json`](../../spikes/safety/provenance.json) records every origin.
The copied `WrittenCode` is from commit `851b25874fe35a98a61b908dc6f164686ca8c4a2`,
[PR #394](https://github.com/histmersion/histmersion/pull/394). Nothing was copied from `master`.

## 1. Availability, flags and imports

| feature | exact project flag | equivalent file import | pinned compiler, `-Werror` |
|---|---|---|---|
| capture checking | `-language:experimental.captureChecking` | `import scala.language.experimental.captureChecking` | passes |
| separation checking | `-language:experimental.separationChecking` | `import scala.language.experimental.separationChecking` | passes; implies capture checking |
| safe mode | `-language:experimental.safe` | `import scala.language.experimental.safe` | passes; implies capture checking and mutation tracking |
| mutation API | use either capture or separation checking; `import scala.caps.Mutable` | `class Ref(...) extends Mutable`, `update def set(...)` | passes, including `consume` parameters with separation checking |

None of these feature flags/imports requires `-experimental`. Adding `-experimental` also compiles, but is unnecessary
and has a publication cost: it marks the compilation's definitions experimental. Compare
[safe availability](../../spikes/safety/results/availability-safe.log),
[separation availability](../../spikes/safety/results/availability-separation.log),
[file import](../../spikes/safety/results/ImportSeparation.log), and the
[experimental API consumer failure](../../spikes/safety/results/plugin-arxiv-safe-assumed-api.log).
Language flags for capture/separation/safe are nonviral in this compiler; consuming a capture-checked API does not
itself force an experimental flag. The final API's
[ordinary Scala consumer compiles](../../spikes/safety/results/plugin-arxiv-capturing-registry-plain.log).

**Do not treat `safe` as shorthand for all the flags.** On this pin:

| probe | `safe` alone | required additional check |
|---|---|---|
| `String = null` | compiles | `-Yexplicit-nulls` rejects it |
| aliased mutable input/output | compiles | `separationChecking` rejects it |
| use after `consume` | compiles | `separationChecking` rejects it |
| `value.isInstanceOf[String]` | compiles | E-CAST, if the policy bans all written type tests |
| unchecked `case xs: List[String]` | warning; compiles without `-Werror` | keep `-unchecked -Werror`; E-CAST can give a rule-specific error |

Evidence: [null](../../spikes/safety/results/safe-safe-Null.log),
[explicit nulls](../../spikes/safety/results/safe-nulls.log),
[alias accepted](../../spikes/safety/results/mutation-safe-Aliased.log),
[alias rejected](../../spikes/safety/results/safe-separation.log),
[checked type test](../../spikes/safety/results/safe-safe-TypeTest.log), and
[unchecked warning without Werror](../../spikes/safety/results/safe-unchecked-without-werror.log).
The same null/alias outcomes persist on the tested nightly.

The [Scala usage reference](https://docs.scala-lang.org/scala3/reference/experimental/capture-checking/how-to-use.html)
documents the imports. The April 2026
[VirtusLab introduction](https://virtuslab.com/blog/scala/safe-scala-an-introduction) described safe mode as
nightly-only then; it is not evidence that today's pin lacks it. Its statement about explicit null checking also
does not describe the observed `safe` flag by itself on either tested compiler.

## 2. Mutation and separation: what they catch

[`mutation/Ref.scala`](../../spikes/safety/mutation/Ref.scala) uses `caps.Mutable`, a private field, a normal
getter, and an `update` setter. `Mutable` combines `Stateful` and `Unscoped`; it is exclusive, rather than shared.
A plain `Ref` parameter is read-only; `Ref^` admits updates. These distinctions already work under capture checking.

| misuse | capture only | separation | diagnostic/evidence |
|---|---|---|---|
| update through `ref: Ref` | rejects | rejects | [read-only access](../../spikes/safety/results/mutation-capture-ReadOnly.log) |
| assign a tracked field from a normal method | rejects | rejects | [not an update method](../../spikes/safety/results/mutation-capture-BadMethod.log) |
| field `var` in an unmarked class | accepts | rejects | [must extend Stateful or Mutable](../../spikes/safety/results/mutation-separation-Unmarked.log) |
| same value passed as read input and mutable output | accepts | rejects | [Separation failure: hidden sets overlap](../../spikes/safety/results/mutation-separation-Aliased.log) |
| read an old reference after passing it to `consume` | accepts | rejects | [no longer available](../../spikes/safety/results/mutation-separation-Consumed.log) |
| same array in two exclusive argument positions | accepts | rejects | [array alias](../../spikes/safety/results/mutation-separation-ArrayAlias.log) |
| retain a scoped capability in an unscoped cell | rejects under the relevant capture restrictions | rejects | [not classified as Unscoped](../../spikes/safety/results/mutation-separation-Unscoped.log) |

Positive getters, exclusive updates, read/read aliases, fresh cells and ownership transfer compile with `-Werror`.
[`Shared.scala`](../../spikes/safety/mutation/Shared.scala) also shows that a `Stateful` **shared** capability can
still be aliased. Sharing is a deliberate API classification, not a race-freedom proof. The
[stateful reference](https://www.scala-lang.org/api/3.10.1/docs/experimental/capture-checking/mutability.html) and
[separation reference](https://www.scala-lang.org/api/3.10.1/docs/experimental/capture-checking/separation-checking.html)
explain these distinctions; the executable outcomes above are the basis for adoption.

### Consequences for today's state and Ox design

* Keep `AtomicReference` over an immutable record. Separation checking neither implements atomic publication nor
  proves compare-and-set loops, graph generation lifetimes, shutdown, or consistency between multiple atomics.
* The existing `Scope`/`Fork` plus `ReadTx`/`Tx` sources compile unchanged under separation checking, explicit nulls,
  and every strict flag. [Actual-source compile](../../spikes/safety/results/util-runtime-separation.log).
  The actual `newtype` source directory also passes. [Kernel compile](../../spikes/safety/results/kernel-separation.log).
* Unannotated Java state stays untracked: [`AtomicGap`](../../spikes/safety/mutation/AtomicGap.scala) permits aliasing
  and writes under separation checking. Even extending `Mutable` does not infer the effect of `AtomicReference.set`:
  [`AtomicHidden`](../../spikes/safety/mutation/AtomicHidden.scala) has a normal mutating method callable through a
  read-only reference, and [compiles](../../spikes/safety/results/mutation-separation-AtomicHidden.log).
  An explicitly declared `update` method gives the read-only restriction, as `AtomicTracked` demonstrates.
* Ox 1.0.2 does not consume/track a fork body. A local `var` used by both parent and child still
  [compiles under separation checking](../../spikes/safety/results/mutation-separation-OxLocalVar.log).
  A consuming wrapper rejects the parent read, both for a function argument and a by-name body:
  [function](../../spikes/safety/results/mutation-separation-ConsumeFork.log),
  [by-name](../../spikes/safety/results/mutation-separation-ConsumeByName.log).
  This is the concrete strengthening to investigate for `Scope.fork`; merely adding the project flag does not do it.
* Do not classify the shared runtime graph as exclusive `Mutable` just to gain checks. Its intended use involves
  many readers and workers. A tracked `Stateful`/shared facade would need explicit effects and correct retained
  capture sets; separation deliberately permits shared aliases. It still needs its atomics, locks and lifecycle tests.
* Keep E-MUTABLE. The present rule disallows member `var`s; separation allows them in `Stateful` classes. Replacing
  the rule would weaken the design. Local vars, Java state and unannotated library mutators also prevent a claim that
  either mechanism alone catches every shared-state mistake. Do not introduce the compiler-suggested
  `untrackedCaptures` escape: E-SUPPRESS continues to forbid it.

Cost: annotations and ownership-aware signatures for mutable APIs; consuming APIs can reject later uses even after
a programmer knows a worker has finished. The benefit is strongest for owned buffers, cells, arrays and fork-local
state. Pure immutable models mostly gain a preventive check against future mutations.

### Formatter blocker

The repository's scalafmt 3.11.5 configuration rejects both `update def` and `consume` parameters:
[exact invocation and parse errors](../../spikes/safety/results/formatter.log). This invocation exits 2.
The older capture spike's arrow/parser findings remain relevant as well.
The separation flag can be enabled on existing compatible sources without writing either new construct;
introducing mutation/consumption syntax must await formatter/parser support. No formatting exclusion or alternate
spelling that hides an unchecked effect is proposed.

## 3. Libraries and macro output

All versions match the product pins: Ox 1.0.2, Magnum 2.0.0, Tapir 1.14.1, sttp 4.1.3, Kindlings 0.4.1,
Hearth 0.4.6 in the kernel fixture, Iron 3.4.1, jsoniter 2.43.0, sconfig 2.1.0; Scala.js 1.23.0 and Laminar 17.2.1.

| source exercise | capture + strict | separation + strict | safe + strict |
|---|---|---|---|
| Ox supervised fork/join | passes | passes | refuses unsafe global `supervised` |
| Magnum `derives DbCodec` and `sql` | passes | **fails in DbCodec's inline output** | refuses unsafe `DbCodec`/SQL globals |
| Tapir string endpoint/path/body | passes | passes | refuses unsafe `endpoint`/DSL globals |
| sttp request and URI interpolation | passes | passes | refuses unsafe request/interpolation globals |
| Kindlings jsoniter codec + read/write | passes | passes | refuses derivation and jsoniter globals |
| Kindlings Tapir schema | passes | passes | refuses derivation/config globals |
| Kindlings optics field update | passes | passes | refuses `OpticsSyntax.modify` |
| Iron literal and runtime refinement | passes | passes | refuses Iron globals/givens |
| Kindlings sconfig derivation/read | passes | passes | refuses derivation/config globals |
| Laminar element with Kindlings codec, Scala.js compile | existing spike | passes | refuses Laminar/Kindlings globals |

Sources and exact per-library logs are in [`libraries/`](../../spikes/safety/libraries) and
[`results/`](../../spikes/safety/results); names are `library-<name>-<mode>.log`.
[Web compile](../../spikes/safety/results/web-separation.log). This spike does not claim a browser runtime or
Scala.js linking test; it tests compilation of the new checks.

Magnum's separation failure is reproducible with a two-field record:

```text
Found:    (iArrays : Seq[IArray[Int]])
Required: Seq[Array[? <: Int]^{any.rd}]
inlined from DbCodec.scala:729

Found:    IArray[Int]^{any}
Required: IArray[Int]
inlined from DbCodec.scala:633
```

[Pinned failure](../../spikes/safety/results/library-magnum-separation.log).
The tested 3.11 nightly produces the same two errors:
[nightly failure](../../spikes/safety/results/nightly-magnum.log). There is no demonstrated compiler X that fixes it.
Do not replace the derivation by hand or hide its captures; report/fix the interaction upstream.

Explicit nulls continue to fail for Kindlings jsoniter's generated `null` values, independently of separation.
[Combined probe](../../spikes/safety/results/library-jsoniter-separation-nulls.log).
All the other JVM library separation probes above pass with explicit nulls except Magnum, which retains its
separation errors. The schema probe supplies its required `JsoniterConfig`; a missing configuration is not counted
as a safety-check incompatibility.

**Does macro output pass safe mode?** Ordinary calls cannot reach the untrusted library entry points in the first
place. A separately compiled, capture-checked `@assumeSafe` inline
[`Bridge`](../../spikes/safety/libraries/trust/Bridge.scala) exposes Kindlings jsoniter/schema derivation;
its consumer passes safe mode, and safe plus separation, under every strict flag.
[Safe+separation consumer](../../spikes/safety/results/library-trusted-safe-separation.log).
Thus these generated instances can compile in a safe unit once the entry point is trusted. This does not certify
arbitrary macro expansions: safe reference checking deliberately trusts the inline entry point, and the trusted
macro remains part of the authority boundary. The bridge is an experiment, not a proposed local replacement for
Kindlings. Kindlings/Hearth compatibility and safe entry points must be addressed upstream under D20.

Cost: little observable compile-time change at this scale; the material costs are Magnum's inline-array
compatibility, explicit-null support, and reviewing/publishing genuinely safe library APIs. Successful isolated
library compiles take roughly 1–3 seconds after dependency downloads. These interleaved Scala CLI runs are not a
benchmark of incremental sbt compilation, runtime overhead, native-image output or the entire application.

## 4. Safe plugins and D17

The [safe-mode reference](https://docs.scala-lang.org/scala3/reference/experimental/capture-checking/safe.html)
distinguishes global access from capabilities passed as parameters. An unchecked interface passed to a safe function
can be called: [parameter probe](../../spikes/safety/results/safe-safe-UntrustedParameter.log).
That makes API design and host enforcement part of the guarantee.

| arXiv/API experiment | result |
|---|---|
| original plugin, capture checking, original unchecked API jar | passes with full strict flags and explicit nulls |
| original plugin, safe mode, original API jar | fails: `Plugin.Info`, ID/newtype companions, Iron givens and other globals are not trusted |
| original API compiled safe | fails: untrusted Iron runtime constraints and the newtype inline interaction |
| original API compiled capture-checked | fails in `Plugin.Value.plain`, inlined `Newtype.unwrap`: found `Value.this.T`, required `A` |
| copied kernel with non-inline protected `unwrap`; API capture-checked | passes |
| API globals explicitly trusted, capture-checked; plugin uses `.of` for literals | fails: `Downloads` is declared pure but retains `Http` |
| additionally type the `downloads` parameter as `Downloads^` | fails at registry addition: `SourceFetcher` contribution is declared pure |
| additionally change `Registry.add` to accept `contribution: A^` | **passes safe mode + separation + explicit nulls + full strict flags** |

The successful sources are [`api-capturing-registry`](../../spikes/safety/plugins/api-capturing-registry),
[`kernel-noninline`](../../spikes/safety/plugins/kernel-noninline), and
[`arxiv-tracked`](../../spikes/safety/plugins/arxiv-tracked).
[Final successful compile](../../spikes/safety/results/plugin-arxiv-capturing-registry-safe-separation.log).
These are alternative API designs in scratch, not changes to the SPI or host implementation.

The exact changes in that successful path are:

1. Make protected `Newtype.unwrap` non-inline in the copied kernel. This resolves the observed opaque-type/capture
   interaction without a cast or suppression; it introduces a method call whose performance has not been measured.
2. Annotate each top-level API companion object `@scala.caps.assumeSafe`. Its nested value constructors, enum cases
   and helpers are then trusted. This is intentionally a broad experimental trust surface, requiring review before
   any production adoption. Do not mark the whole host, libraries or plugin implementations trusted.
3. Use non-inline `.of` at plugin literal construction sites. Otherwise the caller resolves an untrusted Iron
   `Constraint` given even with trusted API companions. `.of` already exists in the SPI and the host validates values.
4. Reflect retained authority in `Downloads^` and `Registry.add(..., contribution: A^)`. Registration intentionally
   retains a fetcher with HTTP authority for a generation. The host must still prove/restrict that lifetime;
   the compiler's acceptance of an abstract trusted registry is not that proof.

Capture-checking the API is **not a syntactic prerequisite** of safe consumers. Another positive path annotates the
unchecked API using `-experimental` and compiles the `.of` plugin with `safe -experimental`:
[successful compile](../../spikes/safety/results/plugin-arxiv-safe-assumed-experimental.log).
It keeps the unchecked retention gaps and makes the SPI experimental for consumers. It is not the recommended path.
Conversely, an ordinary consumer of the final capture-checked API passes without any experimental flag.

**D17's original publication argument needs revision.** Capture/separation/safe no longer require a nightly and
their language flags do not automatically mark every published definition experimental. First-party plugins can be
capture-checked against the existing API now, but that cannot reconstruct missing captures in its signatures.
Safe first-party plugins are feasible after deliberate API/trust changes; the copied arXiv experiment proves this.
External authors can consume the API without opting into checks, so the host must retain its guard, manifests,
attenuation, grants and scanner. Loading their jars does not run the Scala checker.

There is also a concrete safe-mode limitation on both tested compilers: `new AtomicReference(0)` with inferred type
arguments compiles where `new AtomicReference[Int](0)` is refused. A separate unchecked jar containing a generic
constructor that calls `println` reproduces this more directly:
[inferred call accepted](../../spikes/safety/results/untrusted-generic-Inferred.log),
[explicit call refused](../../spikes/safety/results/untrusted-generic-Explicit.log).
Only compilation was performed; the constructor was not executed. This is a candidate upstream compiler bug,
not evidence that arbitrary untrusted constructors are intended to be safe. Safe mode is useful additional
enforcement, but should not be advertised as a complete sandbox on these observations.

Cost: SPI/type changes, host lifetime review, upstream fixes, and a new trust definition. E-SUPPRESS currently
permits `@assumeSafe` only in `agent-sandbox`: trusting SPI companions would change that rule. The owner must decide
that rule change in the milestone issue; it cannot be smuggled in as a per-symbol exception or annotation waiver.

## 5. Casts: source enforcement versus jars

### E-CAST is implementable with the WrittenCode boundary

[`casts/plugin/CastPlugin.scala`](../../spikes/safety/casts/plugin/CastPlugin.scala) is a working standalone compiler
plugin, not a change to `histmersion-rules`:

* After pickling, before staging, resolve calls by the compiler's `Any_asInstanceOf` and `Any_isInstanceOf` symbols.
  Use the PR #394 `WrittenCode` predicate, inline traversal and synthetic-definition boundary.
* After pattern matching, before erasure, inspect `Any_typeTest` trees originating in written code. Ask the
  compiler's own `TypeTestsCasts.whyUncheckable`, preserving its trusted-extractor attachment. This catches nested
  extractor patterns without inventing a second approximation of erasure/type-test rules.

| fixture | result |
|---|---|
| written `asInstanceOf` | E-CAST |
| written checked `isInstanceOf[String]` | E-CAST; stronger policy than safe mode |
| written unchecked `case xs: List[String]` | E-CAST |
| nested `case Some(xs: List[String])` | E-CAST |
| ordinary checked `case text: String` and erased generic `List[String].head` | passes with `-Werror` |
| cast generated by a separately compiled macro | passes with `-Werror` |
| written cast supplied as an inline argument | E-CAST |
| Kindlings jsoniter/optics expansions | pass with `-Werror` |

Logs are `ecast-*.log`, including
[nested pattern](../../spikes/safety/results/ecast-Nested.log),
[macro cast](../../spikes/safety/results/ecast-ExpandedCast.log), and
[inline argument](../../spikes/safety/results/ecast-InlineArgument.log).
The inline-argument prototype currently reports the same position twice; production integration should deduplicate
diagnostics, not weaken detection.

The written-only boundary does **not** disable Scala's own warnings on generated code. A macro-generated unchecked
match has no E-CAST but still produces E092; the
[Werror compile fails](../../spikes/safety/results/ecast-expanded-werror.log).
The paired run without Werror proves which checker reports it. Do not suppress that warning.

Keep E-SUPPRESS for `@unchecked` and related escapes. Production canaries should additionally cover inferred/GADT
patterns, `TypeTest`-supported patterns, opaque types, alternatives, catches, same-file inline methods, macro argument
bindings, user methods with cast-like names and generated case-class methods. The prototype establishes feasibility;
it is not a complete replacement for those rule tests.

There is real migration work before a universal E-CAST can go green: today's `boundary-json/NewtypeJson.scala`
uses cast-based `nullValue`, and `wire-kernel`'s `Asked`/`Answer` and `web-kernel`'s `Encoding` interpret erased Tapir
values with written casts. DOM and grant-forgery tests also contain deliberate casts. Replace the adapters through
typed APIs/upstream support, and convert deliberate misuse into compile-negative canaries where appropriate.
Do not exempt those files, move the casts into a homegrown macro, or introduce a baseline. If the required upstream
API cannot support the cast-free design, take that concrete rule/design conflict to the owner before adoption.

### PluginScan cannot recover written-cast provenance

The current `PluginScan.names` reads the constant pool, not method opcodes. Even a new instruction scan cannot
classify all casts by provenance. [`bytecode/Casts.scala`](../../spikes/safety/bytecode/Casts.scala) produces:

```text
written(Object):      checkcast java/lang/String
generated(List):      List.head(): Object; checkcast java/lang/String
typeTest(Object):     instanceof java/lang/String
checked(Object):      instanceof java/lang/String; checkcast java/lang/String
```

[Full javap output](../../spikes/safety/results/bytecode-javap.log).
These casts appear in ordinary methods; a method's `ACC_SYNTHETIC` flag cannot distinguish them. Debug lines do not
encode whether a source expression wrote a cast. An all-`checkcast` ban rejects valid generic access, pattern
matching, case-class machinery and macro output. A source upcast can also disappear during compilation.

For third-party plugins, require the template to compile source under E-CAST and the chosen safety flags, and run
that build in a controlled verification pipeline if source-level assurance is required. TASTy/source inspection can
assist Scala rebuilds but is not a universal proof for an arbitrary or modified jar, and Java jars may have no TASTy.
A manifest claim or safe annotation is not evidence that the submitted bytes came from the verified build.
Retain PluginScan for its existing ambient-authority checks and retain host runtime protection. Do not claim it
enforces a written-cast policy on opaque third-party bytecode.

Cost: two compiler-plugin phases tied to the compiler pin, canaries for source provenance and compiler upgrades,
plus the existing adapter migration. No runtime scan or opcode prohibition is needed for first-party source checks.

## 6. Recommendation matrix

**Now** means the current compiler supports an adoption slice; existing rules still apply. **Defer** names an
unresolved prerequisite. **N/A** means the check is unsuitable for that part's role or unavailable as a source check
on a supplied binary. There is deliberately no invented “adopt on compiler X” version: neither tested compiler
removes the material blockers. This is more precise than promising an untested 3.11 release.

| project kind | capture checking | separation flag | Mutable/update/consume API | safe mode | written E-CAST |
|---|---|---|---|---|---|
| kernel | Now, retain | Now; actual newtype sources pass | Defer formatter; mainly N/A for immutable values | Candidate for separate closed pure projects; N/A for macro implementation/newtype project | Defer cast-free boundary adapters, then universal source rule |
| util | Now, retain | Now where compatible; defer Magnum-using database parts | Defer formatter and owned/shared API design; keep atomics | N/A for authority-minting implementations; possible pure leaves | Defer universal rule until adapter migration |
| domain model | Now, retain | Now; preserves immutable design | N/A for immutable records; prevent accidental mutation | Defer untrusted Iron/optics entry points where used | Defer universal rule until adapter migration |
| domain infra | Now, retain | Defer Magnum compatibility in DbCodec users; Now for compatible libraries | Defer formatter; effects need explicit wrappers | N/A for direct I/O implementation code | Defer universal rule until adapter migration |
| domain wire | Now, retain | Now; jsoniter derivation passes without explicit nulls | N/A for immutable DTOs | Defer Kindlings/jsoniter trusted entry points | Defer universal rule until adapter migration |
| domain surface | Now, retain | Now; Tapir endpoint probe passes | N/A for endpoint descriptions | Defer safe Tapir API | Defer universal rule until adapter migration |
| server | Now, retain | Now after project compatibility canaries | Defer formatter for consuming fork APIs | N/A for composition that mints world authority | Defer universal rule until adapter migration |
| cli | Now, retain | Now after project compatibility canaries | Usually N/A; consuming workers await formatter | N/A for direct console/process composition | Defer universal rule until adapter migration |
| web / Scala.js | Now, retain | Now for compatible parts; Laminar+codec compile passes | Defer formatter; do not model shared DOM as an owned cell | Defer Laminar/DOM safe APIs | Defer erased Tapir/DOM cast migration, then universal rule |
| plugin-api | Revisit D17; defer unwrap/retention API changes first | Same prerequisite; compile separately from trusted implementation | Defer formatter if ownership APIs are introduced | Defer reviewed trust definition and upstream support; prefer safe pure definitions over assumptions | Defer universal rule until adapter migration; keep SPI cast-free |
| first-party plugins | Now against existing API; stronger after SPI captures fixed | Now for compatible sources; safe+separation arXiv proof after SPI changes | Defer formatter when needed | Defer SPI/trust decision; then adopt as additional defense with separation, Werror, explicit nulls | Defer universal migration, then compiler plugin/template; no exemption |
| third-party plugins | Now in verified source builds; N/A at jar load | Now in verified compatible source builds; N/A at jar load | Author API design; N/A as a jar-load proof | Defer safe SPI/template; verified build only, retain runtime guard | After source-rule/template adoption in verified builds; N/A as an opcode policy |

“Where compatible” must be expressed as part/library policy in the architecture table, with a failing compatibility
canary, not a list of files allowed to bypass a flag. The product's existing explicit-null decisions remain until
the Kindlings fix; enabling `safe` must not silently change or replace them. Verified source should remain free of
new syntax incompatible with Stainless's second compiler; its product compile can gain the flag without changing
the shared source text.

## 7. Proposed adoption plan and decisions for the owner

1. **Correct D16's availability statement.** Keep the product pin/no-nightly policy. Remove the obsolete assertion
   that separation requires a nightly. Record that safe does not imply separation, explicit nulls or fatal unchecked
   matches on the tested compilers. Keep the existing capture, warning, null and plugin checks.
2. **Prepare compatible separation slices.** Add a generated part-level policy and load verification in
   `project/enforcement/Flags.scala`/`LoadCheck.scala`, rather than per-source imports. Start with pure kernel/model
   parts and compatible util/wire/surface parts; run their actual compiles/tests before enabling the policy.
   Keep a Magnum inline-array compile canary and an explicit-null/jsoniter canary. Do not enable a flag by bypassing
   M-GRAPH or a formatting failure. Enforcement changes stay in enforcement-only PRs.
3. **Resolve upstream/tooling blockers.** Prepare reproductions for scalafmt/scalameta `update`/`consume`, Magnum's
   IArray derivation interaction, newtype inline unwrap/capture behavior, and safe inferred generic construction.
   Keep Kindlings explicit-null work upstream. Ask Kindlings/Hearth about reviewed safe macro entry points rather
   than shipping local derivation bridges. No upstream issue or message was sent by this spike.
4. **Design ownership where it adds a guarantee.** After parser support, spike a consuming `Scope.fork` with a
   parent-after-fork canary, alias/array/readonly canaries, and positive independent/read-only fork cases. Keep
   `.except[Control]`/`.except[Tx]`, transaction evidence, Detached and resource boundaries: separation is additional.
   Keep E-MUTABLE and atomic publication. Any proposal to permit Stateful member vars is a rule change for the owner.
5. **Revisit D17 and E-SUPPRESS together.** Decide whether the SPI exposes retained contributions/capabilities and
   which *category of trusted API implementation* may declare reviewed safe entry points. The existing
   `@assumeSafe` ban cannot be loosened by a lane. The all-companions annotation in this experiment is not an
   owner-approved trust policy. A safe/checked SPI may need a new SPI generation and corresponding host adaptations.
   Only then add first-party-plugin flags and the equivalent plugin template, with tests proving that unsafe globals,
   casts, reflection, suppression annotations and grant escapes fail. Preserve a plain external consumer canary.
6. **Adopt E-CAST without exceptions.** First replace current written-cast adapters under existing enforcement;
   resolve any impossible upstream API conflict in the milestone issue. Then add the rule and canaries in an
   enforcement-only PR. Include both positive macro expansions and negative written inline arguments, checked
   patterns, nested unchecked patterns, casts in tests and case-class synthesis. Keep unchecked warnings fatal even
   in macro expansions. The base-enforcement integrity jobs must stay green.
7. **Retain the binary boundary.** Keep PluginScan's authority bans and the host guard/grants/attenuation. If the
   owner wants source-level guarantees for external jars, specify source verification/rebuild provenance separately
   from runtime plugin loading. Do not add a blanket bytecode-cast ban or trust self-declared compiler flags.

The owner decisions are whether to adopt compatible separation flags now, how the SPI's retained authority is
represented, whether a reviewed SPI trust category is justified, and how to replace the current cast-based adapters.
There is no need to change D16 to a nightly, relax E-MUTABLE, or create a suppression mechanism.

## Summary and proposed commit subjects

Separation and safe mode are available on the pin. Separation usefully strengthens ownership but does not track
unannotated Java/Ox effects. Kindlings output largely passes separation; Magnum does not. Safe plugins are feasible
with an explicit trusted SPI and honest capture types, while safe mode itself still has gaps. A written-only E-CAST
is feasible; bytecode cannot establish written-cast provenance. Formatter/library/API prerequisites determine scope.

Proposed subjects, split into the required slices and dependent on the owner's decisions:

* `Record Scala separation, safe mode and cast enforcement experiments`
* `Enable separation checking for compatible project kinds`
* `Model retained plugin authority in the published SPI`
* `Compile first-party plugins with the approved safety policy`
* `Replace cast-based boundary and endpoint adapters`
* `Reject written casts and unchecked patterns in application sources`

This work remains uncommitted for the coordinator.
