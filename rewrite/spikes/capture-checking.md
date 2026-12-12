# Spike: capture checking on stable Scala 3.10 (M0, `design/capabilities.md` §5)

The current product pin is GraalVM CE 25.6 / JDK 25.0.5.1; the versions below record the original experiment.

Run on 2026-12-04, macOS ARM64, GraalVM CE 25.5.5 (JDK 25.0.5). Sources: branch `m0-spikes`,
`spikes/capture-checking/` (`caps/` the capabilities, `canaries/` one misuse per file, `libs/` the libraries' macro
output, `web/` Laminar on Scala.js, `hello/` the native image, `run-canaries.sh`, `libs.sh`).

## Versions

Scala 3.10.1 and 3.10.2-RC2 (`org.scala-lang`); Ox 1.0.2; Iron 3.4.1; Kindlings 0.4.1 (jsoniter, tapir-schema,
sconfig, optics, iron-integration; Hearth 0.4.6 transitively); jsoniter-scala 2.43.0; Tapir 1.14.1 (+ tapir-jsoniter);
Magnum 2.0.0; Chimney 2.1.1; sconfig 2.1.0; Laminar 17.2.1 on Scala.js 1.23.0; scalafmt 3.11.5 (scalameta 4.17.3).

## Results, item by item

| §5 item | result |
|---|---|
| 1. stable compiler, `-Werror`; is `-experimental` needed | **No `-experimental`.** `-language:experimental.captureChecking` alone compiles on 3.10.1 and 3.10.2-RC2, including `scala.caps.any.except[…]`, `Classifier`, `Control`, `SharedCapability` (`any` is `@experimental`, yet accepted under the language flag). Code compiled with the flag is usable from a project compiled without it (every canary's "off" compile below consumes the capability library as a jar). |
| 2. the libraries' macro output under the flag | **All compile** on 3.10.2-RC2 with the flag and the M-FLAGS set (minus the two findings below): Kindlings jsoniter, tapir-schema, sconfig, optics and iron-integration derivations, Iron refinements and `autoRefine`, Chimney `into/transform` (incl. Iron fields), Magnum `sql"…"` and `derives DbCodec`, a Tapir endpoint with `jsonBody`. Laminar 17.2.1 with a Kindlings codec compiles and links on Scala.js with the flag. The capture checker adds `@caps.internal.inferred` to the types macros see; no Kindlings or Hearth expansion was affected by it. |
| 3. types from libraries compiled without capture checking | **They are untracked, and they smuggle capabilities out.** A value of a library type (`java.sql.Connection`, a plain `Iterator[String]`, `ox.Ox`) read from a capability is seen as pure: returning it from the lending block compiles (canaries `JdbcSmuggled`, `CursorUntrackedEscapes`, `OxSmuggled` compile with the flag on). Reading a pure `val` of a capability is also not a capture (`TxEscapes`, `TxInFork` read `tx.connection: String`). The same escape is caught as soon as the type says what it captures (`Iterator[String]^{this}`: `CursorTrackedEscapes` fails) or a method of the capability is called (`TxEscapesCallingMethod`, `TxInForkCallingMethod` fail). |
| 4. bytecode identical with and without the flag | **Yes.** The `libs/` sources packaged with and without the flag: 29 classes, `javap -c -p -constants` identical for every one; only the `TASTY` attribute (the TASTy UUID) differs. A native "hello" (Ox scope and forks and the transaction capability, all capture-checked) builds with native-image in 18 s and runs. |
| 5. scalafmt and Scalafix parse the syntax | **Partly, and this is a blocker for the plan's signatures.** scalameta 4.17.3 (scalafmt 3.11.5) with `runner.dialectOverride.allowCaptureChecking = true` parses `T^`, `T^{x}`, `A -> B`, `?=>`; it refuses every `->{…}` arrow (`A ->{c} B`, `?->{c}`), the by-name `-> A` and `->{c} A`, and a capture set with `.except[C]` / `.only[C]` (`Function0[A]^{any.except[Control]}`), all with "illegal start of declaration" or "illegal start of simple expression". Without the override even `^` fails. **And `scalafmt --check` exits 0 on a file it cannot parse** (also on plainly broken syntax: `def broken = (`): the formatting check silently passes unparseable files. Scalafix uses the same parser. |
| 6. compile time with and without the flag | No measurable difference at spike scale (`libs/`: 3 s with, 4 s without, scala-cli without server). The kernel's and one area's figures are M0 lane A's, on the real projects. |
| 7. every canary fails with the flag on and compiles with it off | See the table below: every escape the design relies on fails with the capture checker's error; the "off" compile of each succeeds (except two that are plain-type errors, as expected). |

## Two findings unrelated to capture checking (they affect M-FLAGS)

1. **Scala 3.10.1 with `-Wall -Werror` rejects every `enum`** with simple cases: the compiler's own synthesized
   `fromOrdinal` (`try $values.apply(ordinal) catch { case _ => throw … }`) raises E235 "Catching everything can lead to
   unexpected behavior". Reproduced with a two-case enum and no library. **Fixed in 3.10.2-RC2.** The product build
   needs 3.10.2 (an RC today) or must leave `-Wall` off until it is released.
2. **`-Yexplicit-nulls` breaks `kindlings-jsoniter-derivation` 0.4.1**: its generated decoders contain `null` literals
   typed as `String` / `Array[Boolean]` ("Found: Null, Required: String", inlined from `DecoderHandleAsEnumRule.scala`
   lines 132, 138, 579, `DecoderHandleAsCaseClassRule.scala:453`, `DecoderHandleAsBuiltInRule.scala:59`; with
   `-Xcheck-macros` also "Malformed tree … assertion failed: Type Mismatch"). Fails with or without capture checking.
   Tapir-schema, sconfig, optics, iron-integration, Chimney and Magnum all compile under `-Yexplicit-nulls` (probe
   `nulls-probe/`). This is a Kindlings bug (D9 vs Kindlings first): an upstream issue draft is in the lane's handoff
   (`kindlings: jsoniter derivation emits null literals that fail under -Yexplicit-nulls`).

## The canaries

Capabilities as the design sketches them (`caps/Capabilities.scala`): `Scope` over `ox.Ox`, `fork(body: ->{any.except[Control].except[Tx]} A)(using scope): Fork[A]^{scope}`,
`Transactor.read(work: ReadTx ?->{any.except[Io]} A)`, `Files`/`Http` extending `Io`, `Processes.session(work: ProcessSession^ ?=> A)`,
`Granted[P]` extending `Authority`, `Secret.map(f: A -> B)`. Compiled on 3.10.1.

| canary | flag on | flag off | error with the flag on |
|---|---|---|---|
| `ForkOutsideScope` | fails | fails | E172 "No given instance of type Scope" (plain types, the post's step 1) |
| `ForkEscapes` (returns the `Fork`) | fails | compiles | E007 "Capability `contextual$1` outlives its scope: it leaks into outer capture set 's1 which is owned by value escaped" |
| `ForkingClosureEscapes` (returns `() => fork(…)`) | fails | compiles | E007 "… outlives its scope …" |
| `BreakInFork` (`boundary`/`break` across the fork) | fails | compiles | E007 "Found: () ?->{local} Nothing Required: () ?->{any.except[Control].except[Tx]} Nothing" |
| `TxInForkCallingMethod` | fails | compiles | E007 "Note that capability `contextual$1` cannot flow into capture set {any.except[Control].except[Tx]}" |
| `TxEscapesCallingMethod` (closure over the tx returned) | fails | compiles | E007 "… outlives its scope …" |
| `TxReturned` (the `ReadTx` itself returned) | fails | compiles | E007 "… outlives its scope …" |
| `CursorTrackedEscapes` (`Iterator[String]^{this}`) | fails | compiles | E007 "… outlives its scope …" |
| `IoInTx` (`Files.write` inside `read`) | fails | compiles | E223 "Reference `contextual$1` is not included in the allowed capture set {any.except[Io]}" |
| `SessionEscapes` (closure over a lent session) | fails | compiles | E007 "… outlives its scope …" |
| `GrantEscapes` (closure over `Granted[P]`) | fails | compiles | E223 "Reference `contextual$1` is not included in the allowed capture set {any} of an enclosing function literal" |
| `SecretLeaks` (`secret.map` calling `Http.get`) | fails | compiles | E007 "Found: (value: String) ->{contextual$2} String Required: String -> String" |
| `TxEscapes`, `TxInFork` (read a pure `val` of the tx) | **compiles** | compiles | none: reading a pure field is not a capture |
| `CursorUntrackedEscapes` (plain `Iterator[String]`) | **compiles** | compiles | none: untracked type |
| `JdbcSmuggled` (`java.sql.Connection` field) | **compiles** | compiles | none: untracked type |
| `OxSmuggled` (`scope.underlying: ox.Ox` returned, then `ox.fork` on it) | **compiles** | compiles | none: untracked type |

The same misuses written with class types (`Function0[A]^{…}`, `ContextFunction1[ReadTx, A]^{…}`) instead of arrows
fail with the same errors (`fmtprobe/g`), so the arrow syntax is not required by the checker.

## Decisions for the plan

1. **Capture checking stays adopted, on the stable line, with no `-experimental`** (D16 holds). The compiler pin must be
   **3.10.2** once released (3.10.1 rejects every enum under `-Wall -Werror`); until then lane A either builds on
   3.10.2-RC2 on `next` or leaves `-Wall` off.
2. **`Detached` and `NotGiven` are not removed** (`capabilities.md` §4): capture checking does not see through
   untracked library types, so a transaction result that is (or holds) a JDBC object, a plain `Iterator` or a `LazyList`
   escapes the capture checker. `Detached` (a positive list, records through their `Mirror`) catches all three
   (`detached-notgiven.md`). The two mechanisms are complementary, permanently, until the libraries are capture-checked.
3. **New compiler-plugin rule (proposed E-CAPABILITY-MEMBER):** a class extending `caps.Capability` (any of `Tx`, `Io`,
   `Authority`, `Scope`, lent resources) has no public or package-visible member whose type is a library type that is
   not capture-tracked (anything not declared `^{this}` other than the pure value types and our own records): the Ox,
   Magnum, JDBC, netty and process handles are `private[<infra part>]`. Its canaries are `OxSmuggled`, `JdbcSmuggled`,
   `CursorUntrackedEscapes`.
4. **Formatting blocks the arrow and exclusion syntax.** Until scalameta parses `->{…}`, by-name `->`, and `.except` /
   `.only` in capture sets, those forms cannot appear in formatted sources. Options for the owner (question Q1 in the
   handoff): (a) hold M-CAPTURE's `except` signatures (`fork`, `Transactor.read`) until scalameta supports them, using
   only `^`, `^{x}` and `->`, which it parses (then `except[Tx]` on forks and `except[Io]` on transactions are not
   expressible, and `NotGiven` keeps both rules); (b) keep the signatures in the few kernel files that need them and
   exclude those files from the formatter by name (an exception file, which `enforcement.md` §1 forbids); (c) wait for
   a scalameta release. The recommendation is (a) now plus an upstream scalameta issue (draft in the handoff), moving to
   the `except` forms in the scalameta upgrade PR.
5. **The formatting check must fail on a parse error.** `scalafmt --check` exits 0 on unparseable input; M-CHECK must
   run it so that a parse error fails (sbt-scalafmt's `scalafmtCheckAll` behaviour must be verified by a canary file
   that does not parse, in lane A's canaries).
6. **Web projects: capture checking on.** The Laminar page with Kindlings codecs compiles and links with the flag
   (`capabilities.md` §6 row 2 resolves to "on").
7. **`-Yexplicit-nulls` (D9) waits on Kindlings**: every other library passes it; jsoniter derivation does not. Until a
   fixed Kindlings release, D9 cannot be on in the wire parts that derive codecs; the upstream fix is the path (D20).
