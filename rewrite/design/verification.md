# Formal verification with Stainless

The owner (2026-12-04): "adopt stainless". This file says what Stainless is and what its sources say, where it fits
this design and where it does not (with the reasons), how the verified code is laid out, and where it meets the
unverified code. Decision D12 is updated (`../README.md`); D22–D25 are new. The mechanism that makes a failed proof fail
the build is M-VERIFY (`../enforcement.md` §2, §5.9).

## 1. What the sources say

Read on 2026-12-04: the repository README, the documentation site (introduction, installation, options, Pure Scala,
imperative features, working with existing code, the library, ghost context, limitations), the release notes of
v0.10.3–v0.11.2, `examples/README.md`, the build definition (`build.sbt`), the compiler plugin's source
(`frontends/dotty/.../StainlessPlugin.scala`), the library sources (`frontends/library/stainless/lang/package.scala`,
`StaticChecks.scala`), the Scala 3 benchmarks (`frontends/benchmarks/dotty-specific/valid/`) and the issues on enums,
opaque types and configuration. The release dates below are as the releases page shows them, without a year (2026,
from the compiler version the v0.11.0 notes name).

| question | what the sources say | source |
|---|---|---|
| What it is | "Verification framework and tool for higher-order Scala programs"; it verifies a "purely functional **subset**" of Scala ("Pure Scala"), translating some imperative features into it, and drives the solvers through Inox | README; docs, Introduction and Pure Scala |
| What it proves | that each function's postcondition (`ensuring`) holds whenever its precondition (`require`) does, that every call meets the callee's precondition, every `assert`, and termination; a verified function is "guaranteed to never crash". A result is **valid**, **invalid** (with "a concrete counterexample") or **unknown** (usually a timeout); termination is "terminates", "loops", "maybe loops" or unknown, with `decreases(…)` when the measure is not inferred; loops take `invariant(…)` | docs, Introduction, Imperative |
| Ghost code | `@ghost` definitions and `ghost(…)` exist for proofs only; Stainless checks they are used only in ghost contexts ("Should the check fail, verification will fail and compilation will be aborted") and its plugin removes them from the compiled program | docs, Ghost Context; examples README |
| Escapes | `@extern` (body not extracted, its contract trusted), `@ignore` (excluded from extraction), `@library` (specification not verified), `@dropVCs` (no verification conditions), `@pure` on an extern (assumed pure), `choose` (non-executable) | docs, Library and Working With Existing Code |
| Scala versions | "only Scala 3.5.0 and later" (the Scala 2 front end is gone; its last release is v0.9.8.7). v0.11.0 needs "this exact Scala version": `3.10.1-RC1-bin-20260903-e1f9361-NIGHTLY`, a **fork of the Scala 3 compiler published under `ch.epfl.lara`** (`scalaOrganization := "ch.epfl.lara"`), the compiler Stainless itself is built with; v0.10.3 moved to it. The plugin is published per compiler version (`stainless-dotty-plugin_<Scala version>`) | README; v0.11.0 and v0.10.3 notes; `build.sbt` (`stainlessScalaVersion`) |
| Scala 3 features | the Pure Scala page names none, but the benchmarks verify Scala 3 `enum`s, opaque types (also parameterised and with inline), `given`/`using`, extension methods, export clauses and erased terms (`dotty-specific/valid/`). epfl-lara/stainless#775 ("Scala Enums are not supported") concerns Scala 2 `Enumeration` | benchmarks; epfl-lara/stainless#775 |
| What is not supported | general concurrency ("no default encoding of concurrency with a shared mutable heap"); `try` (`throw` only where provably unreachable, since v0.10.5); fields in abstract classes; case class invariants calling methods. Strings, Scala's own collections, type classes and macros are not covered by the Pure Scala page; Stainless brings its own `List`, `Option`, `Set`, `Map`, `Bag` | docs, Introduction, Pure Scala, Imperative, Library; v0.10.5 notes |
| Integers | `Int` is 32-bit with overflow; `BigInt` is mathematical; overflow is only reported with `--strict-aritmetic` (spelt so in the options page) | docs, Pure Scala and Options |
| Limits of the guarantee | it assumes enough stack and heap: "a verified program can still crash" from stack or heap overflow; for safety-critical code use tail recursion and bound data sizes in the contracts | docs, Limitations |
| How it runs | (1) the compiler plugin from Maven Central (since 0.10.5): verification is "a phase of the compiler, on every compilation", ghost code is eliminated, the class files run as usual with `stainless-library` as a dependency; (2) `sbt-stainless`, not on Maven Central (a jar in `project/lib`), for sbt 1.7.0 or later, "no incremental compilation support yet"; (3) the standalone `stainless` command | v0.11.0 notes; examples README; docs, Installation |
| How a failure is reported | through the plugin, "the verification conditions that don't hold are reported as warnings: they don't fail the compilation"; the plugin forwards Stainless's warnings to the compiler's reporter as `Warning`s and its errors as errors. Exit codes of the standalone command are not documented | examples README; `StainlessPlugin.scala` (`ReporterAdapter`) |
| Options | the plugin itself takes only `verify:` and `ghost-elim:`; everything else comes from `stainless.conf` (HOCON, searched upward): `timeout` per VC, `solvers` (several run in parallel, the best result wins), `json` (a report with per-VC results), `fail-early`, `fail-invalid`, `check-measures`, `infer-measures`, `strict-aritmetic`, `sat-precond` (v0.11.2: preconditions must be satisfiable, because "a function whose precondition can never hold verifies vacuously"), `vc-cache` (on by default, `.stainless-cache/`; since v0.11.2 it also caches undecided VCs and replays a timeout as "timeout (from cache)", `--recheck-unknown-vcs` re-runs them) | docs, Options; `StainlessPlugin.scala`; v0.11.2 notes |
| Configuration pitfall | epfl-lara/stainless#2029 (open, 2026-12-01): under Scala CLI's Bloop server the plugin ignores `stainless.conf`, "so a single hard VC makes the compilation hang indefinitely"; under sbt it is read | epfl-lara/stainless#2029 |
| Solvers | the plugin bundles the native Z3 interface (Z3 5.4.1) for Linux x64 and ARM64 (glibc 2.39 or later), macOS ARM64 and Windows x64, so "no solver has to be installed" there; elsewhere `z3` or `cvc5` on the `PATH`; Princess is the fallback. Floating point needs `smt-z3` or `smt-cvc5` (v0.11.1) | README; v0.10.5, v0.11.0, v0.11.1 notes; docs, Installation |
| JDK | Java 21 or later | v0.11.0 notes; docs, Installation |
| Releases | v0.10.3 (16 Oct), v0.10.4 (9 Nov), v0.10.5 (24 Nov), v0.11.0 (27 Nov), v0.11.1 (29 Nov), v0.11.2 (30 Nov): six releases in seven weeks, with semantic changes (aliasing tracked instead of forbidden, exceptions, unsigned integers replacing `BitVectors`, `holds` deprecated) | releases page |
| Licences | Stainless and Inox Apache-2.0; Z3 MIT; cvc5 modified BSD (GPL libraries only if configured, "by default it is not"); Princess BSD-3-Clause | the repositories' licence files |

What the sources do not say, and the spike establishes (§7): whether sbt 2 accepts the fork as `scalaOrganization`
and the plugin; whether a stable 3.10.x compiler reads the TASTy of `stainless-library_3` (built by the nightly fork)
and how its POM's `ch.epfl.lara` Scala library is excluded; whether the Stainless front end extracts Scala's own
`Option`/`List` or only its own; whether `-Werror` turns the plugin's VC warnings into errors; whether `json` and the
other options are honoured through the plugin; how capture-checking syntax and Iron types are treated by extraction.
The documentation also lags the releases (the Imperative page still says aliasing is forbidden, which v0.10.5
changed), so the plan relies on the release notes and on canaries, not on the pages.

## 2. The consequence that shapes the design

Stainless verifies code **as compiled by its own forked nightly compiler**. Decision D16 keeps nightlies out of the
product build, and the shipped binaries must come from the build's stable 3.10.x. So verification is a **check of the
source**, and the bytecode that ships is the product compiler's (decision D22):

- every verified part is one source tree compiled **twice**: by the product compiler, with the product's flags and the
  compiler plugin (its bytecode goes into the binaries, the native image included), and by a generated **check
  project** with the `ch.epfl.lara` compiler and `stainless-dotty-plugin`, whose output is discarded;
- the text must therefore compile under both compilers: the intersection of Stainless's subset and this design's
  rules, which §4 makes precise;
- specifications must not run in the shipped binary, and do not: verified sources take `require`, `assert` and
  `ensuring` from `stainless.lang.StaticChecks`, whose versions take their condition as a by-name ghost argument and
  do nothing at run time (`def require(@ghost pred: => Boolean): Unit = ()`), as does `ghost(…)`
  (`def ghost[A](@ghost value: => A): Unit = ()`); `forall` and `choose` throw if executed, so they may only appear
  inside such arguments (E-VERIFIED). The product compile keeps ghost definitions as dead methods; nothing calls them
  outside ghost arguments.

The trusted base is then: Stainless, Inox and Z3 (the proof), the fork's front end (it reads the source the proof is
about), and the assumption that the product compiler gives the same Scala text the same meaning (both are Scala
3.10.1 and the verified subset avoids what they could differ on: no macros, no inline beyond Stainless's, no implicit
conversions of numbers). The law suites (M-LAW) run the shipped bytecode against the same properties on generated
inputs, which covers that last assumption by testing.

## 3. Where Stainless fits, and where it does not

The guide for choosing: verify a **decision**, not a pipeline. A verified function decides one thing about plain
values (a year, a period, a state and an event, a pair of candidates, one filter); the unverified code around it reads
the inputs, iterates over the corpus, and writes the result. That keeps proofs small, keeps Stainless's lists short
(its `List` functions are recursive and the guarantee assumes enough stack, §1), and keeps every proof inside the
part that owns the rule.

### 3.1 Verified (each in its milestone, decision D23)

| what | properties proved | where | milestone |
|---|---|---|---|
| **Deep time**: historical years (no year 0) and `Year.Astronomical`, the bounds of D5, `Period` | the conversion is a bijection on the bounded range and skips 0; no arithmetic overflows within the bounds (`strict-aritmetic`); a period's `start ≤ end` holds after every operation (shift, intersection, span, contains, overlaps), and the operations meet their algebra (intersection commutative and within both, span covers both) | `kernel-verified` | M0 |
| **The `int8range` encoding** | inclusive `[a, b]` → half-open `[a, b + 1)` → `upper − 1` is the identity on every bounded period; no encoded range is empty; the off-by-one of AGENTS.md cannot be written back. Only the arithmetic: the JDBC read and write in `boundary-db` call these functions and stay unverified | `kernel-verified` | M0 |
| **Lifecycles** (G84): jobs, runs, steps, approvals, merges | each `transition(from, to)` table: terminal states have no exit, every state is reachable from the initial one, the transition a repository's compare-and-set performs is one the table allows | `<area>-verified` of `util.jobs`, `util.data`, automation | M1 (jobs), M8, M9 |
| **Histogram bins and page arithmetic** | bins of a year range are disjoint, cover it, and are within it; offsets and page sizes never overflow and the last page is never empty | `library-verified`, `kernel-verified` | M3 |
| **Filter normalisation** | normalisation is idempotent and preserves meaning: for an evaluation function over a source's fields (the model of what the SQL selects), `eval(normalise(f), s) == eval(f, s)`; the SQL text built from the normal form stays unverified (Magnum), and the SQL snapshot suite covers it | `library-verified` | M3 |
| **Critique checklist and pairing repairs** (research) | the owner's decision of 2026-12-07 (`../m5/plan.md` §2.3): the checklist lists every eligible directed disagreement exactly once (a disagreeing kind, no self pair, an end cited), in ascending order, and nothing else; each pair carries exactly the kinds of its eligible links and the state addressed (both cited in one unit) before reasoned (a reason either way round) before open; a source may be in several pairs. A prose unit's repairs name each eligible missing source once (not cited in the unit, joined to one it cites by a disagreement, with name evidence), with the lowest critic it cites and the evidence's name, mechanical exactly when the source is cited elsewhere and its name is dated right or unshared; every eligible source is named. Name, year and Markdown analysis stay outside and feed the decision as opaque tokens | `research-verified` | M5 |
| **Merge-planner decisions** | the rename map is injective and never targets a citekey taken in the bundle or the store; folds are acyclic and idempotent (a folded source is never a fold target); planning the same input twice gives the same plan. The text matching (`MergeText` similarity, strings) stays unverified and feeds the decisions as plain scores | `util.data` verified part | M8 |
| **Automation policies** | the approval, autopilot and manager state machines (a held manager never starts a run, retries are bounded, back-off is monotone, an auto-approved kind is never one the settings mark manual); allowances and quotas (spending never exceeds the allowance, a refused step spends nothing), which is TACIT's "cannot exceed the budget" proved rather than tested | `automation-verified` | M9 |

### 3.2 Not verified, and why

| what | why |
|---|---|
| infra, wire, surface, config parts; `server`, `cli`, `web` | I/O, Magnum's `sql"…"`, Tapir, Kindlings and Chimney macro output, sconfig: none is in Stainless's subset; their correctness is the contract suites', oracles' and law suites' |
| Iron newtypes, the kernel's `Newtype` | Iron is inline and macro refinement; the Pure Scala page and the benchmarks cover Stainless's own opaque types and refinements, not Iron's. The verified parts use Stainless opaque types; the kernel companions bridge them (§5) |
| Kindlings-derived code (codecs, schemas, config readers, optics, generators) | macro-generated; outside the subset. Its correctness comes from Kindlings' own tests and our law suites |
| capability code: `util.runtime` scopes and forks, transactions, `Io`, grants, secrets | the properties there are type-level and capture checking proves them (`capabilities.md`); Stainless has no concurrency model and its support for capture types is unknown |
| parsers (cron, free-text dates, catalogue datings, the CLI's arguments) | they are `kindlings-parser` grammars (macro-generated) or scallop; their round trips are law suites. The data they produce (a cron record, a dating) can feed a verified decision |
| problem → outcome → exit code, HTTP status, MCP flag | the compiler's exhaustivity already proves totality and the table is a snapshot; a proof would restate the table |
| bbox and map maths over `Double` | floating-point proofs need `smt-z3`/`smt-cvc5` and are slow; candidates only if expressed in integer micro-degrees, decided in M6 |
| strings: Markdown, the chunker, slugs, citekey text | Stainless's string support is minimal (`StrOps`); the verified merge decisions take citekeys as opaque tokens with numeric suffixes |
| plugins, `plugin-api`, upstreams | published to plugin authors and outside the application's model |
| anything over the whole corpus at once | the guarantee assumes enough stack and heap (§1); the loop stays unverified, the per-item decision is verified |

## 4. The verified parts

### 4.1 Projects

- A new part kind **`verified`**: `kernel-verified` and `<area>-verified` for the areas of §3.1, JVM only. An area's
  verified part is visible only to that area's model part and to the verified parts of higher areas (M-GRAPH); it
  depends on lower verified parts and on the Stainless library, nothing else (M-LIB: no Iron, ox, Kindlings or any
  other library; the allow-list is the Scala library and `ch.epfl.lara:stainless-library`).
- For each, the enforcement plugin **generates** the check project `<x>-verified-check`: the same source directories
  (M-GRAPH compares them), `scalaOrganization := "ch.epfl.lara"`, the pinned fork version, the pinned
  `stainless-dotty-plugin`, the generated `stainless.conf` (§6), `-Werror`, no dependents. No hand-written setting may
  touch either project (M-GRAPH, as for every part).
- `Compile / compile` of the product `<x>-verified` depends on its check project's verification task (M-VERIFY), so no
  model part compiles against code whose proof failed, and `sbt test` and CI include it.

### 4.2 What verified sources may contain

The intersection of Stainless's subset and this design's rules; the compiler plugin's E-VERIFIED (`../enforcement.md`
§5.9) checks it in the product compile, and Stainless refuses the rest in the check compile.

- Pure functional code only: case classes, enums, Stainless opaque types with their companions, sealed hierarchies,
  pattern matching, recursion (`@tailrec` where a list can be long), `stainless.collection.List`, `stainless.lang`'s
  `Option`, `Set`, `Map`; no `var`, `while`, arrays, `throw`, `try`, `null`, `Double`/`Float`, `String` beyond
  equality.
- Specifications from `stainless.lang.StaticChecks` (`require`, `assert`, `ensuring`), never `Predef`'s; `forall`,
  `old`, `snapshot` and calls of `@ghost` definitions only inside a specification, `ghost(…)` or `decreases(…)`
  argument or a ghost body.
- No escape: `@extern`, `@ignore`, `@library`, `@dropVCs`, `@pure` on an extern, `choose`, `???`, `assume`,
  `sys.error` are compile errors in a verified part. The rule's definition may name a **package** where one is allowed
  (an owner-signed enforcement change); it names none, because verified code calls nothing outside the verified parts.
- Every public function has an `ensuring` (a public function with nothing to prove does not belong here), and no
  public function has a `require`: the functions unverified code calls are total and return `Option`/`Either`-shaped
  results, so no precondition can fail at run time in the binary, where the specifications are no-ops. Preconditions
  are for the verified part's private functions, whose every caller is proved.
- The design's other rules apply as everywhere: newtypes rather than primitives in public signatures (the part's own
  opaque types; the functions that take or give an opaque type's raw value are package-private to the area, §4.3),
  no comments, no `.copy` (construct), exhaustive matches, one top-level type per file. Capture
  checking is on in the product compile (pure code passes it trivially, D17 unchanged); the sources contain no capture
  syntax, so the check compile needs no capture-checking flag.

### 4.3 An example

```scala
package com.histmersion.kernel.verified.time

import stainless.lang.StaticChecks.*

opaque type AstronomicalYear = Long

object AstronomicalYear:
  private val bound: Long = 1_000_000L

  private[kernel] def fromHistorical(year: Long): Option[AstronomicalYear] =
    if year == 0L || year < -bound || year > bound then None
    else Some(if year < 0L then year + 1L else year)
  .ensuring(result => result.isEmpty || toHistorical(result.get) == year)

  private[kernel] def toHistorical(year: AstronomicalYear): Long =
    if year <= 0L then year - 1L else year
  .ensuring(historical => historical != 0L)
```

The two functions that take or give the raw `Long` are the opaque type's doors, visible only under
`com.histmersion.kernel` (an area's verified part: only under the area's package), as the kernel's `raw` and `parse`
are (`kernel.md` §1); the rest of the part's public functions take and return its opaque types. (`Option` is the one
Stainless can extract; whether that is Scala's or `stainless.lang.Option` is a spike question, §7.) The kernel's
`Year` companion is the bridge: it unwraps its Iron value (only it can), calls `AstronomicalYear.fromHistorical`, and
wraps the result.

## 5. The boundary with unverified code

- **Kernel newtypes.** A kernel newtype whose rule is verified uses an Iron constraint whose run-time test calls the
  verified predicate, so the predicate Iron checks at the parse boundary is the one Stainless proved things about,
  defined once. Its companion converts to and from the verified opaque type (the only code that can unwrap, unchanged).
- **Area rules.** The area's model part calls its verified part from the service's pure rules or the companions of its
  types, converting Iron newtypes and `Vector`s to the verified types and Stainless `List`s and back. The conversion is
  unverified, small and covered by a law suite per bridge (M-LAW: the shipped bytecode of the verified function, called
  through the bridge, meets the same postcondition on generated inputs).
- **Storage.** `boundary-db` calls the verified `int8range` encoding; the read of the column itself is unverified.
- **No `require` crosses the boundary** (§4.2), so the binary never relies on a precondition the unverified caller
  might break.

## 6. Running it

- **Configuration.** The enforcement plugin writes each check project's `stainless.conf` (protected, §8 of
  `../enforcement.md`): `timeout` per VC, `solvers = nativez3` (decision D25), `strict-aritmetic`, `sat-precond = all`
  (no vacuous proofs), `check-measures` and `infer-measures` on, `json` to the project's target directory. Under sbt
  the plugin reads it (epfl-lara/stainless#2029 is about Bloop); the spike proves it with the timeout canary (§7, item 6).
  As built (M0): beside the wall-clock `timeout`, the command line passes `--z3-rlimit=50` (millions of z3 resource
  units per solver query, `Verification.Conf.z3MillionsOfResourceUnits`), so a loaded machine cannot turn a valid VC
  unknown and a proof that outgrows it fails the same everywhere. The deep-time kernel's costliest query takes 5.4
  million; at a limit of 1 million three of its conditions are "Inconclusive (resource limit reached)".
- **The verdict.** M-VERIFY does not trust the warning stream alone: after the check compile it reads the JSON report
  and fails unless every VC is valid and every function terminates; an invalid VC prints its counterexample, an
  unknown or timed-out one (cached or not) its function and kind. `-Werror` makes the plugin's warnings errors as
  well, if the spike shows it does.
- **The cache.** `.stainless-cache/` is ignored by git and is an M-CHECK error if tracked. Locally it keeps re-runs
  fast (valid VCs are reused; v0.11.2 replays a cached timeout as a failure). In CI the build job may restore a cache
  saved by a base-branch run; the integrity job runs with the cache off, so a poisoned cache cannot make a false proof
  pass where it counts.
- **Solvers on the machines.** The plugin's native Z3 covers macOS ARM64 (the development Macs) and Linux x64 with
  glibc 2.39 or later (CI's `ubuntu-24.04` ships 2.39), so nothing is installed. The native library's cache directory
  is set inside `target/` (`-Dz3.nativeCacheDir`), so a run writes nothing outside the checkout. A second solver
  (cvc5) is added only by D25, pinned with its SHA-256 in a pins file as GraalVM is, and provisioned by
  `histmersion-toolchain`.
- **Time.** The plugin is not incremental: every compile of a check project re-extracts it. Verified parts stay
  small (a decision per part, §3), and the VC cache makes an unchanged proof cheap. The spike records the time of
  `kernel-verified`; a verified part whose check exceeds the budget the spike sets is split.

## 7. The M0 spike: what must be true before the first verified part

1. sbt 2.1 builds a project with `scalaOrganization := "ch.epfl.lara"`, the pinned fork and the plugin, beside
   projects on the stable compiler, and the enforcement plugin generates it; if not, the check runs the standalone
   `stainless` command on the same sources (pinned, with the JSON report as the verdict) and the rest of this file holds.
2. The runtime library: whether the stable 3.10.x compiler reads `stainless-library_3`'s TASTy and its POM's
   `ch.epfl.lara` Scala library can be excluded (D24 (a)); otherwise the library's sources (Apache-2.0) are compiled
   by the product compiler as a project of the build (D24 (b)). Either way the native image builds with it and its
   metadata (expected empty: no reflection) is generated.
3. Which `Option` and `List` extraction accepts (Scala's or Stainless's), which decides the bridges of §5.
4. The same source compiles under both compilers with each one's flags (the product's: `-Yexplicit-nulls`,
   `-Werror`, `-Wunused:all`, capture checking, the compiler plugin; the check's: the Stainless plugin's own).
5. `-Werror` and the JSON report each fail the check on an invalid VC; the report's format is pinned by a parser test.
6. Every canary of `../enforcement.md` §5.9 fails as expected, the timeout canary within its own short timeout (which
   also proves the generated `stainless.conf` is read).
7. The kernel's deep-time functions (§3.1, first two rows) are proved, with the time of a cold and a cached check.
8. The fork's and the plugin's licences are read from their POMs (`just licences`).

**Outcome (2026-12-04, `../spikes/stainless.md`).** All eight hold, with three changes to this file's design:
(1) the verdict comes from the **standalone `stainless.Main`** (it is inside the plugin jar) run by the M-VERIFY task in
a forked JVM with explicit `--config-file`, `--json` and `--cache-dir`; the plugin ignores `json`, reads
`stainless.conf` from the sbt server's working directory and caches into the build root, so the generated
`scalaOrganization` check project of §4.1 is replaced by that task (the plugin route works with `-Werror` and is the
fallback); (2) D24 is (b), the library built from its sources jar; (3) only `stainless.lang.Option` and
`stainless.collection.List` are extracted, and the product compiler refuses the pattern `case None()` on Stainless's
`None`, so verified code uses `isEmpty`/`get`. Overflow checks are on by default in 0.11.2. The deep-time kernel
(years without 0, `Period`, the `int8range` round trip) is proved: 69 VCs in about a second of solver time.

## 8. Risks

- **The compiler lag.** Stainless pins one nightly of a fork, which moves with Stainless's releases, not with ours.
  When the product moves to Scala 3.11, the check keeps Stainless's compiler and the shared sources must still parse
  under both; verified sources use only the subset, so this is expected to hold, and an upgrade of either compiler is
  merged only with every proof and canary green. If Stainless stops following Scala 3, the verified parts stay as
  ordinary code under law suites and the check is retired by an owner decision, never silently.
- **A fast-moving tool.** Six releases in seven weeks, with semantic changes; the documentation lags. Each Stainless
  upgrade is its own PR, with the canaries and every proof re-run with the cache off.
- **Proof brittleness.** A solver upgrade, a timeout on a loaded machine or a harmless refactor can turn a valid VC
  unknown. Generous per-VC timeouts, small lemmas, the cache locally, and CI as the authority; an unknown VC fails the
  build like an invalid one, and the fix is a better proof, never an escape (none exists, §4.2).
- **What a proof does not cover.** Stack and heap exhaustion (Limitations page), the bridges (law suites), and the
  meaning the product compiler gives the same source (§2). Verified functions are tail-recursive where a list can be
  long, and the contracts bound sizes where it matters.
- **CI time and memory.** Z3 and a second compiler per verified part; the spike measures it, and the parts are
  small by construction.
- **Effort.** Specifications and proofs cost several times the code they verify; the roadmap adds about five to seven
  and a half lane-weeks over M0–M9 (`../roadmap.md`). A candidate of §3.1 whose proof costs more than its milestone's
  allowance goes to the owner (D23); it is never left half-verified behind an escape.
