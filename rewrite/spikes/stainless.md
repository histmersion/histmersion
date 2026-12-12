# Spike: Stainless beside the stable compiler (M0, `design/verification.md` §7)

The current product pin is GraalVM CE 25.6 / JDK 25.0.5.1; the versions below record the original experiment.

Run on 2026-12-04, macOS ARM64, sbt 2.1.0 (now pinned to 2.1.2), GraalVM CE 25.5.5 (JDK 25.0.5). Sources: branch `m0-spikes`,
`spikes/stainless/` (`build.sbt`, `kernel-verified/` the proved deep time, `law-suites/`, `canaries/` with
`canary.conf`, `run-canaries.sh`, `Verdict.scala` the JSON reader, `verified-hello/`).

## Versions and coordinates

| artifact | coordinates |
|---|---|
| Stainless | 0.11.2 |
| fork compiler | `ch.epfl.lara:scala3-compiler_3:3.10.1-RC1-bin-20260903-e1f9361-NIGHTLY` (via `scalaOrganization := "ch.epfl.lara"`) |
| plugin | `ch.epfl.lara:stainless-dotty-plugin_3.10.1-RC1-bin-20260903-e1f9361-NIGHTLY:0.11.2` (150 MB, bundles Inox, Z3 5.4.1 natives for linux-x64/arm64, osx-arm64, win-x64, and `stainless.Main`) |
| library | `ch.epfl.lara:stainless-library_3:0.11.2` (depends on the fork's `scala3-library_3`) |
| product compiler | `org.scala-lang` 3.10.2-RC2 (see `capture-checking.md` for why not 3.10.1) |

## Results, item by item (§7)

| §7 item | result |
|---|---|
| 1. sbt 2 with the fork and the plugin beside stable projects | **Works.** `scalaOrganization := "ch.epfl.lara"`, `scalaVersion := <fork>`, `libraryDependencies += compilerPlugin("ch.epfl.lara" % s"stainless-dotty-plugin_$fork" % "0.11.2")`, `Compile / unmanagedSourceDirectories` pointing at the product part's sources; the other projects of the same build stay on `org.scala-lang` 3.10.2-RC2. First run 13 s (resolution included), then 5–10 s wall per check of the kernel. |
| 2. the run-time library (D24) | **(a) fails, (b) works.** The stable compiler refuses the Maven jar: `UnpickleException: Backward incompatible TASTy file has version 28.10-experimental-1, produced by Scala 3.10.1-RC1-bin-20260903-e1f9361-NIGHTLY…, expected stable TASTy from 28.0 to 28.10`. Its sources jar (47 files, 11.4 k lines, Apache-2.0) compiles with stable 3.10.2-RC2 after **one** change: `lang/package.scala` line 307, `type UInt31 = {v: BigInt with 0 <= v && v <= IntMaxValue}`, needs qualified types, which the stable compiler does not offer (`invalid choice(s) for -language: experimental.qualifiedTypes`). The spike builds a `stainlessLibrary` project from the official sources jar by a source generator that drops `io/` and `util/` (stdin, files, random: side effects the verified parts never need) and that one alias. It compiles with 7 E235 warnings (its own `catch Throwable`), so it cannot take the product's `-Werror` and rule plugin: it is third-party code built by us. |
| 3. which `Option`/`List` extraction accepts | **Only Stainless's.** `scala.Option` fails extraction: "fromHistorical depends on missing dependencies: Class None … Hint: this class comes from the Scala standard library and is currently not supported"; the standalone command says "Scala API `scala.Option` is not directly supported, please use `stainless.lang.Option` instead". The verified parts use `stainless.lang.{Option, Some, None}` and `stainless.collection.List`; the kernel companions convert (§5 bridges). |
| 4. the same source under both compilers | **Yes**, with the product's `-source:future -Werror -Wall -Wunused:all -Wvalue-discard -Wnonunit-statement -Wsafe-init -Yexplicit-nulls -language:strictEquality -language:experimental.captureChecking`, and the check's `-Werror`. One construct differs: the product compiler refuses the pattern `case None() =>` on Stainless's zero-field case class ("Found: (x14 : stainless.lang.None[…]) Required: Boolean"); verified code uses `isEmpty`/`get` (both proved) or `isDefined`. |
| 5. `-Werror` and the JSON report fail the check | **`-Werror` does, in plugin mode**, for invalid and for timed-out VCs ("No warnings can be incurred under -Werror", the INVALID or timeout warning at the position). **The plugin ignores `json`** (its only options are `verify:` and `ghost-elim:`; no report file is written). **The standalone command writes it**: `java -cp <fork compiler + plugin + library> stainless.Main --config-file=<conf> --json=<file> <sources>` exits 0 when all VCs are valid, 1 when one is invalid or inconclusive, 2 on an extraction error, and writes `{"stainless": [["verification", [[<VC record>…], [<function id>…]]]]}` with each record's `kind` ("postcondition", "body assertion: Addition overflow", "measure decreases", "precondition satisfiability", …) and `status` (`Valid`, `Trivial`, `Invalid{reason: "counter-example: …"}`, `Inconclusive`). |
| 6. every §5.9 canary | See below. The timeout canary comes back `Inconclusive` in 4 s with `timeout = 2`, so the conf is read; in plugin mode `stainless.conf` is read from the sbt server's working directory (the build root) and `.stainless-cache/` is written there too. |
| 7. the kernel's deep time proved | **Proved**: `AstronomicalYear` (historical ↔ astronomical without year 0, bounds ±1,000,000 as a case-class invariant), `Period` (`from`, `contains`, `intersection` within both, `overlaps` iff the intersection exists, `span` covers both), `Int8Range` (`encode` gives `lower < upper` and `upper − 1` = the end; `decode` inverts it; `roundTrips(p)` proved `true` for every period). 69 VCs valid, 1.1 s solver time, cold, cache off; every arithmetic step overflow-checked (on by default in 0.11.2, without `strict-aritmetic`). The law suite (munit-scalacheck on the product bytecode) passes: round trip of every historical year, refusal of 0 and out-of-range years, period ↔ int8range round trip. |
| 8. licences from the POMs | Apache-2.0: plugin, fork `scala3-compiler_3` and `scala3-library_3`, `stainless-library_3`. Z3 natives MIT (`META-INF/z3/LICENSE.txt` in the plugin jar). |
| native image | `verified-hello` (the kernel part plus the source-built library) builds with native-image 25.5 in 15 s and 25.6 in 14 s, no reachability metadata needed, prints `[-1274, -1179) round-trips: true`. |

## The canaries (standalone command, `canaries/canary.conf`: `timeout = 2`, `check-measures`, `infer-measures`, `sat-precond = all`, `vc-cache = false`)

| canary | exit | verdict in the JSON |
|---|---|---|
| `FalsePostcondition` | 1 | `Invalid[postcondition]` |
| `BrokenPrecondition` (a private `require` broken by a call) | 1 | `Invalid[precond. (call positive(BigInt("0")))]` |
| `Overflow` (`Int` sum) | 1 | `Invalid[body assertion: Addition overflow]` |
| `Timeout` (Fermat n = 3) | 1 | `Inconclusive[postcondition]`, after 4 s |
| `NonTermination` (no measure) | 1 | `Invalid[measure missing]` |
| `BadDecreases` | 1 | `Invalid[measure decreases]`, `Invalid[non-negative measure]` |
| `VacuousPrecondition` (`require(x > 0 && x < 0)`, false `ensuring`) | 1 | `Invalid[precondition satisfiability]` |
| `ScalaOption` | 2 | no report: extraction error |
| `ExternHidesFalseSpec` (`@extern` over a false `ensuring`) | **0** | `Valid[postcondition]`: Stainless trusts it |
| `ForallInBody` (`forall` executed in a body) | **0** | `Valid`: Stainless accepts it; the product binary would throw |
| `PredefRequire` (`Predef.require`) | **0** | `Trivial[postcondition]`: treated as a precondition; the product binary would throw |

The last three confirm that E-VERIFIED (the compiler plugin, product compile) is the only thing that refuses them:
Stainless itself verifies them.

## Decisions for the plan

1. **D24 → (b).** `stainless-library` is built from its official sources jar by the product compiler, as a project the
   enforcement plugin generates (pinned version, the sources jar's SHA-256 pinned beside it, `io/` and `util/` dropped,
   the one qualified-type alias removed by the generator, not by a committed copy). It is third-party code: its own
   flags (no `-Werror`, no rule plugin), its own allow-list row, on the class path of verified parts only. Upstream
   draft (handoff): ask Stainless to publish the library compiled to stable TASTy.
2. **M-VERIFY runs the standalone `stainless.Main`, not the plugin** (the §7.1 fallback becomes the design): an sbt task
   per verified part resolves the pinned fork compiler, plugin jar and library through a dedicated configuration,
   forks `java -cp … stainless.Main --config-file=<generated conf> --json=<target>/stainless.json --cache-dir=<target>/stainless-cache <the part's sources and its lower verified parts' sources>`,
   and fails unless the exit code is 0 **and** every record's status is `Valid`, `ValidFromCache` or `Trivial`
   (`Inconclusive`, `Invalid`, `Unknown`, any other or a missing report fail). Reasons: the plugin ignores `json`, reads
   `stainless.conf` from the sbt server's working directory and writes its cache into the build root; the standalone
   command takes the conf, report and cache paths explicitly. No `scalaOrganization` override is then needed anywhere in
   the build, so "a hand-made check project" cannot exist (M-GRAPH's check is simpler). The plugin route works too
   (with `-Werror`) and remains the fallback.
3. **Verified parts use `stainless.lang.Option`/`stainless.collection.List`**; bridges convert at the kernel companions,
   each with a law suite (as `verification.md` §5 already plans).
4. **Overflow checks are on by default** in 0.11.2; the conf still names them if a key exists, so a default change in a
   Stainless upgrade fails the `Overflow` canary rather than passing silently.
5. **Proof brittleness:** the standalone command offers `--z3-rlimit` (a deterministic resource limit instead of a
   wall-clock timeout); M-VERIFY should use it beside `timeout` so a loaded CI machine cannot turn a valid VC unknown.
   To decide in M0 with the first real proofs.
6. Time: the deep-time kernel verifies in ~1 s of solver time, ~5 s per standalone run; the budget per verified part
   can be 60 s wall without strain.
7. **Contracts are written `{ body }.ensuring(…)`** (found while building the skeleton on `next`). The usual Scala 3
   spelling, a method-level `.ensuring(…)` under an indented body, is re-indented by scalafmt (the repository's
   `.scalafmt.conf`) onto the body's **last line**: in `fromHistorical` the postcondition then covered only the
   `else` branch. Stainless still verifies the weakened contract, so nothing would fail. With braces the formatter
   leaves the contract on the whole body. E-VERIFIED should refuse a public function whose `ensuring` receiver is not
   the whole body (a braced block or a single expression).
