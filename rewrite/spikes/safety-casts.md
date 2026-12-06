# Written-cast migration inventory and handoff

Baseline: `79aa1359cf67859a746c2da3506ce1597e3e39f6` (`safety-casts` = `origin/next` at the start).
Owner decision: 2026-12-06, safety decision item 3; definition: `origin/spike-safety:rewrite/spikes/safety.md` §5.
Work is uncommitted. No enforcement source, build policy, dependency edge, canary, or owner file was edited.

**Status: 16 of 32 direct written calls removed. E-CAST is not ready to land universally.**
Four jsoniter sites and ten Tapir sites require the API decisions below. Two further type tests are in the
compiler plugin, which this task explicitly forbids editing. One additional textual cast is an expansion-test
library fixture, recorded separately from direct calls in the checked-in Scala sources.

## Inventory method

Read `AGENTS.md` and the owner decision before changing sources. Enumerated tracked Scala, Java, sbt, Scala script,
and shell sources with read-only `git ls-tree`/`git show`, including all module main and test directories,
first-party plugins, upstream adapters, template script, build sources and compiler-plugin sources. Searched for
both cast methods and reviewed typed patterns, including nested patterns. Generated `target/` output and library
macro expansions are not written sites. No additional cast methods occur in build sources or first-party plugins.
The 33 textual hits below account for the complete baseline method-name inventory.

No existing unchecked type pattern was found. Generic patterns use wildcards (`NonEmptyVector[?]`,
`EndpointInput.Basic[?]`, `EndpointIO.Body[?, ?]`, `EndpointIO.Empty[?]`, `EndpointInput.Auth[?, ?]`,
`EndpointIO.StreamBodyWrapper[?, ?]`, `Validator.Enumeration[?]`), or checked extractors. The SQL boundary's
`Array[AnyRef]` is reified, unlike `List[String]`. Concrete exception, problem, compiler-tree and sconfig patterns
are checked. Nested `Left(_: ConfigDecodingError.WrongType)`, `Some(block: ConfigObject)` and
`DecodeResult.Error(_, json: JsonDecodeException)` likewise test concrete classes.
No handwritten `TypeTest`, `ClassTag`, suppression, unsafe capability, or macro was added to replace a cast.
The strict compiler's unchecked diagnostics remain enabled; this inventory does not substitute for the future
compiler rule's semantic detection of patterns.

In the tables, the before line is from the baseline; the after location is in the working tree. Paths are
repository-relative. Unchanged blocked sites remain visible deliberately, rather than being hidden in helpers.

## `modules/boundary-dom/src/test/scala/com/histmersion/kernel/boundary/dom/DomValueLawSuite.scala`

| Before line / written operation | After line / replacement or blocker |
|---|---|
| 21: `private def element(): HTMLElement = document.createElement("div").asInstanceOf[HTMLElement]` | 22: Checked `HTMLElement` pattern; unexpected DOM nodes fail the test. |
| 22: `private def input(): HTMLInputElement = document.createElement("input").asInstanceOf[HTMLInputElement]` | 26: Checked `HTMLInputElement` pattern; unexpected DOM nodes fail the test. |

## `modules/boundary-json/src/main/scala/com/histmersion/kernel/boundary/json/NewtypeJson.scala`

| Before line / written operation | After line / replacement or blocker |
|---|---|
| 17: `def nullValue: T = null.asInstanceOf[T]` | 17: BLOCKED J1: unconstrained generic initialization sentinel. |
| 41: `def nullValue: String = null.asInstanceOf[String]` | 41: BLOCKED J1: null `String` sentinel with explicit nulls. |
| 66: `def nullValue: UUID = null.asInstanceOf[UUID]` | 66: BLOCKED J1: null `UUID` sentinel with explicit nulls. |
| 71: `def nullValue: Instant = null.asInstanceOf[Instant]` | 71: BLOCKED J1: null `Instant` sentinel with explicit nulls. |

## `modules/boundary-json/src/test/scala/com/histmersion/kernel/boundary/json/Keyed.scala`

| Before line / written operation | After line / replacement or blocker |
|---|---|
| 19: `def nullValue: K = null.asInstanceOf[K]` | 21: `Option[K]` carries the test codec result; `None` is its typed initialization sentinel. |

## `modules/domain-kernel/src/test/scala/com/histmersion/domain/kernel/grant/GrantedSuite.scala`

| Before line / written operation | After line / replacement or blocker |
|---|---|
| 21: `val forged = read.asInstanceOf[Granted[Permission.SettingsWrite]]` | 19–22: Compile-negative test: a general grant cannot satisfy the concrete case required by the writer. |
| 23: `intercept[ClassCastException](writer(using forged.asInstanceOf[Granted.SettingsWrite]))` | 19–22: Same compile-negative test; the existing wrong-permission rejection test remains. |

## `modules/enforcement-rules/src/main/scala/com/histmersion/enforcement/rules/CapabilityRules.scala`

| Before line / written operation | After line / replacement or blocker |
|---|---|
| 92: `if written && !parameter.symbol.info.isInstanceOf[ExprType] &&` | 92: BLOCKED S1: compiler plugin edits expressly excluded from this slice. |

## `modules/enforcement-rules/src/main/scala/com/histmersion/enforcement/rules/TypedRules.scala`

| Before line / written operation | After line / replacement or blocker |
|---|---|
| 142: `if symbol.name.toString == "derived" && tree.isInstanceOf[Select] then` | 142: BLOCKED S1: compiler plugin edits expressly excluded from this slice. |

## `modules/enforcement-rules/src/test/scala/com/histmersion/enforcement/rules/ExpansionSuite.scala`

| Before line / written operation | After line / replacement or blocker |
|---|---|
| 60: `Example("cast", "(1: Any).asInstanceOf[Int]", Set.empty)` | 60: Protected fixture text, used both as written source and as a macro body; see S1. |

## `modules/web-kernel/src/main/scala/com/histmersion/web/kernel/request/Encoding.scala`

| Before line / written operation | After line / replacement or blocker |
|---|---|
| 20: `encode(pair, ParamsAsAny(mapping.asInstanceOf[Mapping[Any, Any]].encode(params.asAny)), call)` | 20: BLOCKED T1: input mapped-pair encoding from erased `Params`. |
| 22: `encode(pair, ParamsAsAny(mapping.asInstanceOf[Mapping[Any, Any]].encode(params.asAny)), call)` | 22: BLOCKED T1: IO mapped-pair encoding from erased `Params`. |
| 27: `Some(call.parameters(name, codec.asInstanceOf[Codec[List[String], Any, ?]].encode(params.asAny)))` | 27: BLOCKED T1: query codec high-level input erased by `Params`. |
| 33: `codec.asInstanceOf[Codec[String, Any, ?]].encode(params.asAny)` | 33: BLOCKED T1: capture/body codec raw and high-level types erased. |

## `modules/wire-kernel/src/main/scala/com/histmersion/api/kernel/operation/Answer.scala`

| Before line / written operation | After line / replacement or blocker |
|---|---|
| 17: `case DecodeResult.Value(params) => Answered(params.asAny.asInstanceOf[O])` | 17: BLOCKED T1: final `Any` → `O`. |
| 21: `case DecodeResult.Value(params) => Refused(params.asAny.asInstanceOf[(StatusCode, Error)]._2)` | 21: BLOCKED T1: final error tuple erased by `Params`. |
| 31: `mapping.asInstanceOf[Mapping[Any, Any]].decode(params.asAny).map(ParamsAsAny(_))` | 31: BLOCKED T1: output mapped-pair input erased by `Params`. |
| 35: `mapping.asInstanceOf[Mapping[Any, Any]].decode(params.asAny).map(ParamsAsAny(_))` | 35: BLOCKED T1: IO mapped-pair input erased by `Params`. |
| 38: `codec.asInstanceOf[Codec[String, Any, ?]].decode(body).map(ParamsAsAny(_))` | 37–38: Match `RawBodyType.StringBody`, then decode the `String` directly. |
| 39: `case EndpointIO.Empty(codec, _) => codec.asInstanceOf[Codec[Unit, Any, ?]].decode(()).map(ParamsAsAny(_))` | 39: Call the empty codec with `Unit` directly. |
| 41: `codec.asInstanceOf[Codec[StatusCode, Any, ?]].decode(StatusCode(status)).map(ParamsAsAny(_))` | 41: Call the status codec with `StatusCode` directly. |
| 43: `codec.asInstanceOf[Codec[Unit, Any, ?]].decode(()).map(ParamsAsAny(_))` | 43: Call the fixed-status codec with `Unit` directly. |

## `modules/wire-kernel/src/main/scala/com/histmersion/api/kernel/operation/Asked.scala`

| Before line / written operation | After line / replacement or blocker |
|---|---|
| 9: `case DecodeResult.Value((params, Nil)) => Some(params.asAny.asInstanceOf[I])` | 9: BLOCKED T1: final `Any` → `I`. |
| 22: `case EndpointInput.FixedMethod(_, codec, _)  => value(codec.asInstanceOf[Codec[Unit, Any, ?]].decode(()), captures)` | 22: Call the fixed-method codec with `Unit` directly. |
| 23: `case EndpointInput.FixedPath(_, codec, _)    => value(codec.asInstanceOf[Codec[Unit, Any, ?]].decode(()), captures)` | 23: Call the fixed-path codec with `Unit` directly. |
| 26: `case text :: rest => value(codec.asInstanceOf[Codec[String, Any, ?]].decode(text), rest)` | 26: Call the capture codec with `String` directly. |
| 30: `value(codec.asInstanceOf[Codec[List[String], Any, ?]].decode(written), captures)` | 30: Call the query codec with `List[String]` directly. |
| 33: `value(codec.asInstanceOf[Codec[String, Any, ?]].decode(text), captures)` | 31–32: Match `RawBodyType.StringBody` to retain the codec’s raw `String` type. |
| 35: `case EndpointIO.Empty(codec, _) => value(codec.asInstanceOf[Codec[Unit, Any, ?]].decode(()), captures)` | 33: Call the empty codec with `Unit` directly. |
| 51: `mapping.asInstanceOf[Mapping[Any, Any]].decode(params.asAny).map(decoded => (ParamsAsAny(decoded), rest))` | 49: BLOCKED T1: `Mapping` input erased by `Params`. |

## `modules/wire-kernel/src/test/scala/com/histmersion/api/kernel/problem/ErrorWireSuite.scala`

| Before line / written operation | After line / replacement or blocker |
|---|---|
| 43: `assert(problems.schemaType.isInstanceOf[SchemaType.SArray[?, ?]], problems.show)` | 43–45: Match the `SchemaType.SArray` constructor with its checked extractor. |

## T1 — Tapir 1.14.1 erases parameter composition

Remaining current sites:

- `modules/wire-kernel/src/main/scala/com/histmersion/api/kernel/operation/Asked.scala`: 9, 49.
- `modules/wire-kernel/src/main/scala/com/histmersion/api/kernel/operation/Answer.scala`: 17, 21, 31, 35.
- `modules/web-kernel/src/main/scala/com/histmersion/web/kernel/request/Encoding.scala`: 20, 22, 27, 33.

The endpoint in `Operation[I, O]` already is a typed `PublicEndpoint[I, (StatusCode, Error), O, Any]`.
The lost information is in Tapir's composition API, not the declared endpoint type:

```scala
sealed trait Params:
  def asAny: Any
  def asVector: Vector[Any]
type CombineParams = (Params, Params) => Params
type SplitParams = Params => (Params, Params)
```

In `sttp/tapir/EndpointIO.scala`, `EndpointInput.Pair[T, U, TU]`, `EndpointOutput.Pair[T, U, TU]` and
`EndpointIO.Pair[T, U, TU]` retain these erased combine/split functions. Their `MappedPair` wrappers retain
`Mapping[TU, V]`, whose `decode` requires `TU` and whose `encode` requires `V`. `Params.asAny` provides neither.
An `EndpointInput[I]`/`EndpointOutput[O]` method signature alone cannot recover the missing typed combination.
Similarly, after splitting an encoding input, the codec requires its hidden high-level type, not `Any`.
Wildcard pattern matching cannot establish arbitrary `I`, `O`, `TU` or `V`; a checked concrete tuple match would
not solve generic operations. These signatures were verified in the cached pinned Tapir source jar, including
`sttp/tapir/internal/package.scala`.

Six input leaf casts and four output leaf casts were removable independently. Their codecs already expose the
raw input type. For bodies, matching `RawBodyType.StringBody` supplies that type; the current textual/JSON endpoints
continue through their original codec. Non-string body shapes now take the existing unsupported-shape branch
rather than an invalid raw-body cast. Composite and mapped behavior is otherwise unchanged.

**Owner decision needed:** obtain a typed interpreter/composition API upstream in Tapir, or approve an appropriate
interpreter dependency/architecture change before replacing these three interpreters. `wire-kernel` and
`web-kernel` currently receive Tapir core/JSON support, not a server/client interpreter (`Architecture.scala`
`wireLibraries`, `wireAllowed`, and the `web-kernel` part). No new dependency or duplicated endpoint/codec
representation was introduced here. A cast hidden in a locally written macro would violate the decision.
No API failure is being reported as a compiler-rule rejection; this is a demonstrated erased API boundary.

## J1 — jsoniter 2.43.0 requires a non-nullable initialization sentinel

Remaining current sites, all in
`modules/boundary-json/src/main/scala/com/histmersion/kernel/boundary/json/NewtypeJson.scala`:
17 (`T`), 41 (`String`), 66 (`UUID`), 71 (`Instant`).

The pinned `com/github/plokhotnyuk/jsoniter_scala/core/JsonCodec.scala` declares
`JsonValueCodec[A].nullValue: A` and `decodeValue(in: JsonReader, default: A): A`.
Its documentation says that generated codecs use `nullValue` to initialize fields. In this part,
`-Yexplicit-nulls` is enabled (`Flags.nullsExplicit`: no JSON derivation dependency). `Null` is not a `String`,
`UUID`, `Instant`, or unconstrained `T`. `Newtype.Lift[T, A, C]` exposes validated parsing and wrapping a refined
value, not a valid inhabitant for an arbitrary constraint `C`. Parsing the base codec's sentinel would reject
constraints such as positive `Copies` at initialization, before decoding valid input. Substituting empty strings,
epochs or zero UUIDs changes the sentinel contract, and cannot solve arbitrary constrained `T`.
Returning a thrown exception or an uninitialized value would break normal codec initialization.

**Owner decision needed:** upstream nullable/optional initialization support through jsoniter and its Kindlings
integration, or another reviewed typed codec boundary that preserves validated newtypes and decoding behavior.
Kindlings-first policy requires its derivation/integration gaps to be fixed upstream. `boundary-json` has no
Kindlings derivation dependency; adding one also needs a separate policy change. No local derivation, trust bridge,
null-check relaxation or sentinel fabrication was added.

The test-only `Keyed[K]` helper could change independently: its payload is now `Option[K]`, with `None` only as the
initialization sentinel and `Some(key)` for a decoded key. Encoding still writes exactly one key and the same
value `1`; encoding an absent key fails. The law suite compares the same accepted/refused constraints and JSON.
This does not solve the production codec API above.

## S1 — protected compiler-plugin sites

`modules/enforcement-rules/src/main/scala/com/histmersion/enforcement/rules/CapabilityRules.scala:92` tests
`parameter.symbol.info.isInstanceOf[ExprType]`.
`modules/enforcement-rules/src/main/scala/com/histmersion/enforcement/rules/TypedRules.scala:142` tests
`tree.isInstanceOf[Select]`.
Both admit checked-pattern replacements, but compiler-plugin edits are expressly forbidden by this task.
The coordinator must arrange their removal in the appropriate enforcement-only slice before universal E-CAST.

`modules/enforcement-rules/src/test/scala/com/histmersion/enforcement/rules/ExpansionSuite.scala:60` contains a
cast in a string. The suite injects it both into written source (`check` in the `for example` loop) and into a
separately compiled macro body. The written-source case currently expects no rule (`Set.empty`); it must expect
E-CAST when the rule lands, while the macro expansion must continue to pass. That protected rule-test migration
belongs in the enforcement slice; the string and its current expectation are unchanged here.
Existing suppression canaries and their expansion-test strings were inventoried as intentional rule fixtures,
not removed or modified.

## Behavior reference

Read from `origin/master`, without copying its Scala:

- `modules/api/src/main/scala/com/histmersion/api/json/NewtypeCodecs.scala`.
- `modules/core/src/test/scala/com/histmersion/util/json/NewtypeCodecsSuite.scala`.
- `modules/api/src/main/scala/com/histmersion/api/json/TapirJson.scala`.
- `modules/server/src/test/resources/oracle/registries/routes.txt` (version, bookmarks, notes, captures, queries,
  status and JSON bodies).

The replacements retain the current endpoint codecs and the original law assertions about accepted/refused
values and wire representations. Grant misuse is checked at compile time instead of manufacturing an invalid
value at runtime. Checked DOM matches retain the same browser-created elements.

## Validation and environment

All product validation finished successfully on Scala `3.10.2-RC2` via the sbt 2.1.0 server/thin client.

| Project | Compile | Uncached `testOnly *` result |
|---|---|---|
| `boundary-dom` | passed | 1 suite, 6 tests passed |
| `web-kernel` | passed | 4 suites, 11 tests passed |
| `boundary-json-js` | passed | 1 suite, 8 tests passed |
| `wire-kernel-js` | passed as the web dependency | 10 suites, 43 tests passed |
| `domain-kernel` | passed | 7 suites, 26 tests passed |
| `boundary-json` | passed | 1 suite, 8 tests passed |
| `wire-kernel` | passed | 10 suites, 43 tests passed |
| `architecture` | passed | 1 suite, 5 tests passed |

Total: **35 suites, 150 tests, zero failures, zero ignored, zero cached test results** in the final run.
The domain dependency also reported 138 Stainless verification conditions valid.
`bash scripts/enforcement/format-check.sh` passed its negative canary and the full tracked-source check.
`git diff --check` passed. No database was contacted or provisioned.

Initial `<project>/compile; <project>/test` runs covered `boundary-json`, `domain-kernel`, `wire-kernel`, and
`boundary-dom`; the final command explicitly bypassed sbt's test result cache:

```sh
sbt --client 'boundary-dom/testOnly *; web-kernel/testOnly *; boundary-json-js/testOnly *; wire-kernel-js/testOnly *; domain-kernel/testOnly *; boundary-json/testOnly *; wire-kernel/testOnly *; architecture/testOnly *'
```

The first DOM runtime attempt failed with `Error: Cannot find module 'jsdom'`, followed by
`(boundary-dom / Test / loadedTestFrameworks) org.scalajs.testing.common.RPCCore$ClosedException`.
Installed the existing lockfile's `jsdom` 26.1.0 using
`npm ci --no-audit --no-fund --ignore-scripts --cache <npm cache>`; all JS suites then passed.
Neither package manifest nor lockfile changed. Early sandboxed sbt startup failed creating
the sbt staging plugins directory under the user config with `Operation not permitted`;
using the approved sbt escalation resolved it. Startup also printed
`fatal: No names found, cannot describe anything.`; task execution still completed successfully.
Metals was not exposed among session tools; compiler diagnostics came from the pinned compiler through sbt.

To verify the API blockers independently, compiled a small, deliberately invalid probe under
`target/cast-api-probes/ApiBlockers.scala`, outside all product source roots:

```sh
scala-cli compile target/cast-api-probes/ApiBlockers.scala --server=false --scala 3.10.2-RC2 --dependency com.softwaremill.sttp.tapir::tapir-core:1.14.1 --scalac-option -Yexplicit-nulls
```

It exited 1 with exactly seven **E007 Type Mismatch Error** diagnostics:

| Expression | Exact found / required types |
|---|---|
| `def input[I](params: Params): I = params.asAny` | `Found: Any`, `Required: I` |
| `mapping.decode(params.asAny)` with `Mapping[A, B]` | `Found: Any`, `Required: A` |
| `codec.encode(params.asAny)` with `Codec[L, H, F]` | `Found: Any`, `Required: H` |
| `def genericNull[T]: T = null` | `Found: Null`, `Required: T` |
| `def stringNull: String = null` | `Found: Null`, `Required: String` |
| `def uuidNull: UUID = null` | `Found: Null`, `Required: java.util.UUID` |
| `def instantNull: Instant = null` | `Found: Null`, `Required: java.time.Instant` |

This negative probe isolates the language/API conflicts; it is not a product test, enforcement bypass, or proposed
build configuration. Production validation above retains all repository flags and enforcement rules.

## Proposed commits and ownership

All edits remain uncommitted for the coordinator. Suggested split:

1. **`Replace cast-based boundary and grant test fixtures`**
   - `modules/boundary-dom/src/test/scala/com/histmersion/kernel/boundary/dom/DomValueLawSuite.scala`
   - `modules/boundary-json/src/test/scala/com/histmersion/kernel/boundary/json/Keyed.scala`
   - `modules/boundary-json/src/test/scala/com/histmersion/kernel/boundary/json/NewtypeJsonLawSuite.scala`
   - `modules/domain-kernel/src/test/scala/com/histmersion/domain/kernel/grant/GrantedSuite.scala`
   - `modules/wire-kernel/src/test/scala/com/histmersion/api/kernel/problem/ErrorWireSuite.scala`
2. **`Decode Tapir leaf inputs and outputs without written casts`**
   - `modules/wire-kernel/src/main/scala/com/histmersion/api/kernel/operation/Asked.scala`
   - `modules/wire-kernel/src/main/scala/com/histmersion/api/kernel/operation/Answer.scala`
3. **`Record the written-cast inventory and remaining API blockers`**
   - `rewrite/spikes/safety-casts.md` (this inventory and handoff).

The blocker decisions above are required before promising a cast-free branch or landing E-CAST everywhere.
