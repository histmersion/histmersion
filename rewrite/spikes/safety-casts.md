# Written-cast migration inventory and handoff

## Integration update, 2026-12-10

The stack is rebased onto the merged library lane. PR #422's typed exchanges now cover catalogue,
basemap, jobs, library and reading operations, including multipart uploads, byte-buffer downloads,
binary replies, fixed response fields, PUT and six-component queries. Its tested Scalafix migration
checks formatted expected outputs and unrelated lookalikes. Newly added enum type tests in catalogue,
basemap and converter code use checked patterns. `Finding.Input` lives in its companion and retains
strict JSON decoding, including nested unknown keys. The exchange decision is ADR 0046.

The library lane added a fifth JSON sentinel cast in its LocalDate codec. The product commit below
E-CAST now derives that codec with Kindlings too, after the separate approved dependency edge #424.
No written casts remain in application code. Full-stack validation with E-CAST is being rerun.

The remainder records the original 2026-12-07 inventory, ownership and validation.

## Original handoff

Original inventory baseline: `79aa1359cf67859a746c2da3506ce1597e3e39f6`.
Current work starts at `3e7350079` on `safety-ecast`, stacked on PR #422.
Owner decisions: 2026-12-06/07, remove all written casts and enforce E-CAST without exceptions;
2026-12-07, permit Kindlings JSON derivation and its AST in boundary-json.

**Status: all 32 baseline direct written calls are resolved. J1 is complete. E-CAST is implemented and the whole
build's production and test sources compile with it enabled. The selected 60 suites passed 583 tests, with zero
failures, errors or skips.**

Changes are uncommitted for the coordinator. Git was used read-only. Work stayed in the safety-casts worktree.
The only build-enforcement edit is the expressly authorized boundary-json dependency/allow-list/scope addition in
`project/enforcement/Architecture.scala`. No `.github/`, owner file, compiler flag, suppression, exclusion or
exception list was changed. The three proposed commits are listed below in dependency order.

## The three steps

### 1. Permit the boundary-json derivation

`boundary-json` and its JS twin now declare `L.jsonDerivation`. Their allowed libraries additionally include
`L.jsonDerivation` and `L.jsonAst`, admitting the AST brought by Kindlings. Derivation scopes include only their own
`com.histmersion.kernel.boundary.json` package. Existing generated platform/dependency handling is unchanged.
`rewrite/design/modules.md` records the owner decision.

This step was validated before changing NewtypeJson or introducing E-CAST:

```sh
sbt --client 'boundary-json/compile; boundary-json/test; boundary-json-js/compile; boundary-json-js/test; architecture/test'
```

Both JSON law suites passed eight tests each; architecture passed (its result was cached at this checkpoint).

### 2. Finish J1 with Kindlings codecs

`NewtypeJson` requests Kindlings-derived codecs for String, Int, Long, Double, Boolean, UUID and Instant.
Its generic newtype instance uses Kindlings' `JsonValueCodecExtensions.mapDecode` with the existing
`Newtype.Lift.parse` and `raw`. Refusals still name the newtype and its constraint reason. There is no handwritten
value codec, `nullValue`, cast, alternate sentinel, local derivation or new macro in this implementation.
The existing key, schema and plain-text boundary instances retain their behavior.

Before E-CAST was added, this step compiled and passed the unchanged JVM/JS JSON laws, all wire-kernel tests and
all server suites, including OpenAPI and MCP contracts:

```sh
sbt --client 'boundary-json/compile; boundary-json/testOnly *; boundary-json-js/compile; boundary-json-js/testOnly *; wire-kernel/testOnly *; server/testOnly *'
```

The final checks below additionally run all existing wire suites and the affected clients under E-CAST.
No contract assertion, oracle or snapshot was changed.

### 3. Enforce E-CAST

The existing after-inlining/before-staging phase checks written calls against the compiler's `Any_asInstanceOf`
and `Any_isInstanceOf` symbols. A second phase runs after pattern matching and before erasure. It asks the
compiler's `TypeTestsCasts.whyUncheckable` about written `Any_typeTest` trees, preserving the trusted-extractor
attachment, and about retained catch type patterns against `Throwable`. Both checks use `WrittenCode` and its
inline traversal. Reports are deduplicated by source span per phase.

There is no placement, package, production/test or first-party-plugin exemption. Checked type patterns remain
permitted. Macro and inline implementations supplied at a call site remain expansions; written arguments remain
checked, including strict/by-name bindings and substituted, nested, spliced and wrapped inline arguments.
Written macro definitions are still written source. The cast-generating macro in the canaries is a separately
compiled test fixture proving this boundary; application code does not use it.

Six negative canaries cover the requested five cases plus an unchecked catch. Two admitted canaries prove a
checked String pattern and a macro-generated cast pass with the real part flags. Expansion tests now expect
E-CAST for written casts/type tests and check one diagnostic per site. Rule tests cover inferred/GADT/TypeTest
patterns, opaque types, alternatives, catches, same-file inline definitions, cast-like overloads and generated
case-class methods.

The compiler plugin cannot load itself while bootstrapping. `CastSuite` therefore recompiles its own main and test
sources with the same E-CAST checks during `test`. Negative bootstrap probes prove both the call and pattern
checks are active. This adds enforcement for those sources without a self-dependency or a build-policy exception.

## Inventory reconciliation

| Baseline source | Calls | Resolution |
|---|---:|---|
| `boundary-dom/.../DomValueLawSuite.scala` | 2 | PR #421 checked DOM patterns |
| `boundary-json/.../Keyed.scala` | 1 | PR #421 typed Option initialization |
| `domain-kernel/.../GrantedSuite.scala` | 2 | PR #421 compile-negative grant misuse |
| `wire-kernel/.../ErrorWireSuite.scala` | 1 | PR #421 checked schema extractor |
| `wire-kernel/.../Asked.scala` | 8 | PRs #421/#422 typed input adapters |
| `wire-kernel/.../Answer.scala` | 8 | PRs #421/#422 typed outputs and JSON error body |
| `web-kernel/.../Encoding.scala` | 4 | PR #422 direct typed input encoding |
| `enforcement-rules/.../CapabilityRules.scala` | 1 | PR #422 checked ExprType match |
| `enforcement-rules/.../TypedRules.scala` | 1 | PR #422 checked Select match |
| `boundary-json/.../NewtypeJson.scala` | 4 | This slice: Kindlings-derived value codecs and validated mapping |
| **Total** | **32** | **All resolved** |

A final textual scan finds cast calls only in rule-test source strings, negative canaries and the separately
compiled macro-expansion fixture. No production source contains a written cast/type-test call. Existing
`@unchecked` and related escapes remain refused by E-SUPPRESS; compiler warnings about generated unchecked code
remain enabled. This rule makes no claim to recover written-source provenance from opaque third-party bytecode.

The inherited typed operation redesign and ADR 0046 are already committed in PR #422. They are not part of this
uncommitted change. The earlier handoff remains available at `3e7350079:rewrite/spikes/safety-casts.md`.

## Behavior references

Read `AGENTS.md` first and the historical `rewrite/spikes/safety.md` §5 at `da1a86f6e`; that file no longer exists
at this branch's tip. The prototype was a reference for compiler phase placement and checkability, not an
application-code replacement.

Located master files using read-only `git ls-tree -r --name-only origin/master` and read:

- `modules/api/src/main/scala/com/histmersion/api/json/NewtypeCodecs.scala`.
- `modules/core/src/test/scala/com/histmersion/util/json/NewtypeCodecsSuite.scala`.
- `modules/server/src/test/resources/oracle/registries/routes.txt`.

No master Scala implementation was copied. The existing master-snapshot OpenAPI/MCP/settings contract suites and
personal operation wire assertions passed unchanged. There is no separate oracle-named suite in this worktree.

## Final validation

Scala `3.10.2-RC2`, sbt `2.1.0` (now pinned to `2.1.2`), existing strict flags and dependency policy. All final test selections used
`testOnly *` to bypass sbt 2's result cache. Counts were checked against generated JUnit XML reports.

| Project / selection | Suites | Tests | Result |
|---|---:|---:|---|
| boundary-json / boundary-json-js | 2 | 16 | passed |
| wire-kernel / wire-kernel-js | 20 | 86 | passed |
| personal-wire / personal-wire-js | 4 | 12 | passed |
| util-settings-wire / util-settings-wire-js | 2 | 6 | passed |
| operations | 6 | 30 | passed |
| web-kernel | 4 | 11 | passed |
| web | 2 | 6 | passed |
| server | 12 | 54 | passed |
| cli | 2 | 8 | passed |
| util-settings-config / *SettingsContractSuite | 1 | 6 | passed |
| architecture | 1 | 5 | passed |
| enforcement-rules | 3 | 232 | passed |
| enforcement-canaries | 1 | 111 | passed |
| **Total** | **60** | **583** | **zero failed, errored or skipped** |

The successful final invocations were:

```sh
sbt --client 'enforcement-rules/testOnly *; enforcement-canaries/compile; enforcement-canaries/testOnly *; compile; Test/compile; architecture/testOnly *'
sbt --client 'boundary-json/testOnly *; boundary-json-js/testOnly *; wire-kernel/testOnly *; wire-kernel-js/testOnly *; personal-wire/testOnly *; personal-wire-js/testOnly *; util-settings-wire/testOnly *; util-settings-wire-js/testOnly *; operations/testOnly *; web-kernel/testOnly *; web/testOnly *; server/testOnly *; cli/testOnly *; util-settings-config/testOnly *SettingsContractSuite'
bash scripts/enforcement/format-check.sh
```

The aggregate `compile` and `Test/compile` passed for the whole build, including first-party plugins and their tests.
The canary task also passed all nine Stainless negative canaries; kernel and jobs dependencies proved 138 and 201
verification conditions respectively. Full tracked-source formatting and its negative canary passed. An additional
explicit `scalafmt --check --non-interactive` over every new Scala source passed, because those files are untracked.
`git diff --check` passed.

No database was contacted or provisioned. The server tests use their existing in-memory composition and ephemeral
HTTP listeners. No use of database ports 5432 or 55573 occurred. Database integration suites outside the selections
above were not executed; their sources compiled in the aggregate test compilation.

## Diagnostics resolved and remaining work

No implementation or policy blocker remains, and no new owner decision is needed. The earlier J1 dependency-policy
blocker is resolved by the explicit 2026-12-07 approval.

During implementation, strict equality refused comparing `Set[Rule]` with `==`; the assertion now uses membership
and cardinality. Extending the compiler Driver/Compiler required the standard `adhocExtensions` feature import.
Strict `-source:future` exposed Any selectors in pattern fixtures; their selectors now use Matchable (including
nested Option selectors). These are fixture corrections, not relaxed flags. The catch probe exposed a retained
catch pattern without an `Any_typeTest`; the rule now checks it explicitly using the compiler's checkability API.
All final tests above passed after those corrections. A temporary diagnostic change to Probe was fully reverted.

One sandboxed sbt startup failed with `FileSystemException` on the sbt staging directory:
`Operation not permitted` and `failed to connect to server`. Running the approved sbt command with escalation
resolved it. Version discovery still prints `fatal: No names found, cannot describe anything.` on startup; successful
final invocations exited zero. Metals was not exposed among session tools, so compile diagnostics came from the
pinned compiler through sbt. No enforcement check was bypassed.

## Proposed commits and exact file ownership

The coordinator should create these in order, keeping the allow-list, product and tightening slices separate.
All paths are repository-relative; directory entries include all new Scala files below that directory.

1. **`Permit Kindlings JSON derivation in boundary-json`** (enforcement-only):
   - `project/enforcement/Architecture.scala`
   - `rewrite/design/modules.md`
2. **`Derive boundary JSON codecs without written casts`** (product, after step 1):
   - `modules/boundary-json/src/main/scala/com/histmersion/kernel/boundary/json/NewtypeJson.scala`
3. **`Reject written casts and unchecked type patterns`** (enforcement-only tightening, after step 2):
   - `modules/enforcement-rules/src/main/scala/com/histmersion/enforcement/rules/CastRules.scala` (new)
   - `modules/enforcement-rules/src/main/scala/com/histmersion/enforcement/rules/CastPatternPhase.scala` (new)
   - `modules/enforcement-rules/src/main/scala/com/histmersion/enforcement/rules/HistmersionRules.scala`
   - `modules/enforcement-rules/src/main/scala/com/histmersion/enforcement/rules/Rule.scala`
   - `modules/enforcement-rules/src/main/scala/com/histmersion/enforcement/rules/RulesPhase.scala`
   - `modules/enforcement-rules/src/test/scala/com/histmersion/enforcement/rules/CastSuite.scala` (new)
   - `modules/enforcement-rules/src/test/scala/com/histmersion/enforcement/rules/ExpansionSuite.scala`
   - `modules/enforcement-canaries/src/test/scala/com/histmersion/enforcement/canaries/CanarySuite.scala`
   - `modules/enforcement-canaries/canaries/compile/E-CAST/` (new: cast, type-test, pattern, nested,
     inline-argument plus its support, catch)
   - `modules/enforcement-canaries/canaries/admitted/CheckedPattern/` (new)
   - `modules/enforcement-canaries/canaries/admitted/CastExpansion/` (new, including support)
   - `rewrite/enforcement.md`
   - `rewrite/spikes/safety-casts.md` (this handoff)

Each checkpoint compiled and passed before the next change was enabled; the final aggregate compile and checks
validate the complete stack. Step 3 requires the preceding cast removal. Commits, CI integrity jobs and PR creation
remain the coordinator's work under the read-only-git instruction.
