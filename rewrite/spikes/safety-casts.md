# Written-cast migration inventory and handoff

Original inventory baseline: `79aa1359cf67859a746c2da3506ce1597e3e39f6`.
Redesign starts at `a1dce1700`, on `safety-casts-redesign`, stacked on PR #421.
Owner decision: 2026-12-07, redesign away the remaining written casts.

**Current integration status (2026-12-10): typed exchanges cover the operations added by the catalogue,
basemap and library lanes, including multipart uploads and byte-buffer downloads. New catalogue, basemap
and converter type tests use checked patterns. The five remaining written casts are JSON sentinels
(the original four plus the library lane's LocalDate codec). They follow the approved Kindlings
dependency edge in PR #424 and the JSON feature commit below PR #426. E-CAST is added by #426.**

The remainder records the original 2026-12-07 inventory and validation; its dependency blocker has
since received the owner's approval recorded in the handoff.

Changes in this redesign are uncommitted for the coordinator. Git was used read-only. No `.github/`,
`project/enforcement/`, canary, compiler-plugin test, owner file, dependency declaration or policy was edited.
The only compiler-plugin edits are the two checked-pattern replacements expressly authorized for S1.

## Inventory

The baseline inventory covered tracked Scala, Java, sbt, Scala script and shell sources, including module main and
test directories, first-party plugins, upstream adapters, build sources and compiler-plugin sources. Generated
`target/` output and library macro expansions are not written sites. The final scan includes the new Scala files.

| Baseline source | Direct written calls | Current replacement or blocker |
|---|---:|---|
| `modules/boundary-dom/src/test/scala/com/histmersion/kernel/boundary/dom/DomValueLawSuite.scala` | 2 | PR #421: checked `HTMLElement` and `HTMLInputElement` matches. |
| `modules/boundary-json/src/test/scala/com/histmersion/kernel/boundary/json/Keyed.scala` | 1 | PR #421: typed `Option[K]` initialization sentinel. |
| `modules/domain-kernel/src/test/scala/com/histmersion/domain/kernel/grant/GrantedSuite.scala` | 2 | PR #421: compile-negative grant misuse test. |
| `modules/wire-kernel/src/test/scala/com/histmersion/api/kernel/problem/ErrorWireSuite.scala` | 1 | PR #421: checked `SchemaType.SArray` extractor. |
| `modules/wire-kernel/src/main/scala/com/histmersion/api/kernel/operation/Asked.scala` | 8 | All resolved: typed input adapter; no erased Tapir traversal. Six leaf casts were already removed by PR #421. |
| `modules/wire-kernel/src/main/scala/com/histmersion/api/kernel/operation/Answer.scala` | 8 | All resolved: typed output adapter and the existing JSON `Error` body codec. Four leaf casts were already removed by PR #421. |
| `modules/web-kernel/src/main/scala/com/histmersion/web/kernel/request/Encoding.scala` | 4 | All resolved: encode the operation's typed input directly. |
| `modules/enforcement-rules/src/main/scala/com/histmersion/enforcement/rules/CapabilityRules.scala` | 1 | Checked `ExprType` match; keep evaluation behind the original `written` short circuit. |
| `modules/enforcement-rules/src/main/scala/com/histmersion/enforcement/rules/TypedRules.scala` | 1 | Checked `Select` match with the original `derived` name condition. |
| `modules/boundary-json/src/main/scala/com/histmersion/kernel/boundary/json/NewtypeJson.scala` | 4 | BLOCKED J1: lines 17, 41, 66, 71 still contain the original generic, String, UUID and Instant initialization sentinels. |
| **Total** | **32** | **28 resolved, 4 blocked.** |

A 33rd textual occurrence is the protected expansion-test string at
`modules/enforcement-rules/src/test/scala/com/histmersion/enforcement/rules/ExpansionSuite.scala:60`:
`Example("cast", "(1: Any).asInstanceOf[Int]", Set.empty)`. It is unchanged. The suite injects it into written source
and a macro body; its written-source expectation must change in the future E-CAST slice, while macro expansions
remain permitted. This redesign does not modify rule tests or introduce E-CAST.

The final method-name scan finds only those four J1 calls and the expansion-test string. No handwritten
`TypeTest`, `ClassTag`, unchecked generic pattern, suppression, unsafe capability or cast-generating macro was added.
The original checked/wildcard-pattern review still applies; strict unchecked diagnostics remain enabled.

## T1 — resolved with typed operation shapes

`Operation[I, O]` now holds `Exchange[I, O]`, which builds the public Tapir endpoint from its method, `Input[I]` and
`Output[O]`. Every production operation and the affected test declarations use these shapes. REST serving,
documentation, CLI discovery and MCP schema generation continue to use `operation.endpoint`.

Each input adapter owns its typed Tapir leaf and uses that leaf's codec in both directions. Supported shapes cover
empty inputs, captures, queries, string bodies, pairs, triples, quadruples and typed mappings. Fixed path segments
feed both the endpoint and the encoded request. Output adapters cover the existing empty and string-body shapes,
including JSON. Decoding failure remains `None` for an asked input or `Answer.Garbled` for an answer.

`Asked`, `Answer` and browser `Encoding` no longer inspect Tapir's erased `Params`, `combine`, `split` or mappings.
The registry still has one declaration per operation: its method, paths, query names, descriptions, schemas and
codecs are not duplicated for REST/MCP/CLI/web. No new dependency or handwritten codec was introduced.
Stored functions use pure arrows, as required by capture checking.

The existing asked/command/web/registry assertions remain the same; only their declarations were migrated.
`PersonalExchangeSuite` adds boundary assertions for the real four-field note filter, repeated/unknown query
rejection, UUID capture, exact edit JSON, missing required body field and vector response shape.
The design decision is recorded in `docs/adr/0046-typed-operation-inputs-and-outputs.md`.

## J1 — stopped at the dependency-policy boundary

The owner selected Kindlings derivation or its JSON AST to replace the handwritten codecs. Neither is currently
available to `boundary-json`:

- `project/enforcement/Architecture.scala:409–416` declares only `newtype` as a project dependency;
  its libraries are `Seq(L.iron, L.jsoniter, L.tapirCore)` and its allowed libraries are
  `Seq(L.scala, L.iron, L.jsoniter, L.tapirCore)`.
- Both JVM and JS projects use that declaration. `L.jsonDerivation`, `L.ironIntegration` and `L.jsonAst` are absent.
- `rewrite/design/dependencies.md` §1 requires a Kindlings integration gap to be fixed upstream and forbids a local
  handwritten bridge. This task disallows an upstream wait and says to stop an item needing a dependency edge or
  allow-list change.

This is a demonstrated policy blocker, not a reported compiler failure. No forbidden dependency was imported to
manufacture an error, and no policy was changed. The four original casts remain visible in `NewtypeJson.scala`.
No alternate sentinel, local derivation or macro was introduced.

**Decision for the owner/coordinator:** arrange the permitted Kindlings dependency and allow-list change in an
appropriate enforcement-only slice, and select how generic validated `Newtype.Lift` values enter Kindlings
without another handwritten `nullValue`. A dependency change alone is not proof that the generic integration
exists. The unchanged JSON law, wire and master-contract assertions must validate the eventual implementation.
Until then, do not report all 32 resolved or land universal E-CAST.

## S1 — resolved within the explicit exception

Only the two authorized main-source sites changed. `CapabilityRules` uses a local checked `ExprType` predicate;
its evaluation stays after `written`, preserving the original short circuit. `TypedRules` matches `Select` before
reporting the existing `derived` diagnostic. Rule ids, messages, conditions, canaries and test fixtures are unchanged.
The coordinator must keep this pair in an enforcement-only commit/PR, separate from the operation redesign.

## Behavior reference

Read `AGENTS.md` first. Located master files with read-only `git ls-tree -r --name-only origin/master` and read:

- `modules/api/src/main/scala/com/histmersion/api/json/NewtypeCodecs.scala`.
- `modules/core/src/test/scala/com/histmersion/util/json/NewtypeCodecsSuite.scala`.
- `modules/server/src/test/resources/oracle/registries/routes.txt` (version, settings, bookmarks and notes; path,
  query, status and JSON body shapes).

The prior slice also read `modules/api/src/main/scala/com/histmersion/api/json/TapirJson.scala`.
No master Scala implementation was copied. Contract resources and oracle assertions are unchanged.

## Validation

Validated with Scala `3.10.2-RC2`, sbt `2.1.0`, the repository's existing flags, compiler plugin and dependency
policy. Explicit compile/test runs covered the affected projects; final `testOnly *` runs bypassed sbt 2's result
cache. Every row below ran uncached successfully against the final Scala sources.

| Project / selection | Suites | Tests | Result |
|---|---:|---:|---|
| `wire-kernel` | 10 | 43 | passed |
| `wire-kernel-js` | 10 | 43 | passed |
| `boundary-json` | 1 | 8 | passed |
| `boundary-json-js` | 1 | 8 | passed |
| `personal-wire` | 2 | 6 | passed |
| `personal-wire-js` | 2 | 6 | passed |
| `util-settings-wire` | 1 | 3 | passed |
| `util-settings-wire-js` | 1 | 3 | passed |
| `operations` | 6 | 30 | passed |
| `web-kernel` | 4 | 11 | passed |
| `web` | 2 | 6 | passed |
| `server` | 12 | 54 | passed |
| `architecture` | 1 | 5 | passed |
| `enforcement-rules` | 2 | 179 | passed |
| `enforcement-canaries` | 1 | 103 | passed |
| `cli` | 2 | 8 | passed |
| `util-settings-config` / `*SettingsContractSuite` | 1 | 6 | passed |
| **Total** | **59** | **522** | **zero failed, zero skipped** |

The unchanged `OpenApiContractSuite`, `McpContractSuite` and settings snapshot assertions passed. The server suite
also exercises live HTTP bookmark/note operations, refusals, malformed requests and MCP rendering. There is no
separate oracle-named suite in this worktree; the existing master-snapshot contract suites are the oracle checks
available for this slice. No oracle resource or contract assertion was modified.

The canary task also passed all nine Stainless negative canaries. Dependencies reported 138 kernel and 201 jobs
verification conditions valid. No database was contacted or provisioned; server HTTP tests use in-memory test
composition and ephemeral loopback listeners. No use of ports 5432 or 55573 occurred.

`bash scripts/enforcement/format-check.sh` passed its negative canary and full tracked-source check. A separate
explicit `scalafmt --check --non-interactive` over the four new Scala files passed, because they remain untracked.
`git diff --check` passed.

The successful uncached checks were spread across these client invocations, after the affected compile/test runs:

```sh
sbt --client 'personal-wire/testOnly *; operations/testOnly *; web-kernel/compile; web-kernel/test; web/compile; web/test; server/compile; server/test; architecture/compile; architecture/test; enforcement-rules/testOnly *; enforcement-canaries/compile; enforcement-canaries/testOnly *'
sbt --client 'wire-kernel/testOnly *; wire-kernel-js/compile; wire-kernel-js/testOnly *; boundary-json/compile; boundary-json/testOnly *; boundary-json-js/compile; boundary-json-js/testOnly *; util-settings-wire/testOnly *; personal-wire-js/testOnly *; util-settings-wire-js/testOnly *; web-kernel/testOnly *; web/testOnly *; server/testOnly *; architecture/testOnly *; util-settings-config/testOnly *SettingsContractSuite; cli/compile; cli/testOnly *'
```

Earlier implementation checks caught stored impure callbacks (`capability Input.this.read cannot flow into
capture set {}`); the adapters now require pure callbacks. An obsolete `stringToPath` import failed `-Werror`,
and an incorrectly migrated test capture description failed two unchanged `ToolSuite` assertions. Both were
corrected; all final checks above passed. None is an outstanding blocker.

Environment: sandboxed server startup initially failed with
`Could not create directory` under the user's sbt staging directory and
`Operation not permitted`. Approved sbt escalation resolved it. Startup still prints
`fatal: No names found, cannot describe anything.` from version discovery, but all final commands exited zero.
Metals was not exposed among session tools; compiler diagnostics came from the pinned compiler through sbt.
The only outstanding blocker is J1's explicit dependency-policy restriction described above.

## Proposed commits and ownership

All paths below are repository-relative. These are proposals only; the coordinator commits and opens PRs.
PR #421 already contains the first 16 removals and its original inventory.

1. **`Replace compiler rule type tests with checked patterns`** — enforcement-only commit/PR:
   - `modules/enforcement-rules/src/main/scala/com/histmersion/enforcement/rules/CapabilityRules.scala`
   - `modules/enforcement-rules/src/main/scala/com/histmersion/enforcement/rules/TypedRules.scala`
2. **`Build operation endpoints from typed input and output shapes`** — product commit/PR:
   - New `Exchange.scala`, `Input.scala`, `Output.scala` under
     `modules/wire-kernel/src/main/scala/com/histmersion/api/kernel/operation/`.
   - `Operation.scala`, `Asked.scala`, `Answer.scala` in that same directory.
   - `modules/web-kernel/src/main/scala/com/histmersion/web/kernel/request/Encoding.scala`
   - `modules/personal/wire/src/main/scala/com/histmersion/api/personal/PersonalOperations.scala`
   - `modules/util/settings/wire/src/main/scala/com/histmersion/api/settings/SettingsOperations.scala`
   - `modules/util/settings/wire/src/main/scala/com/histmersion/api/settings/instance/InstanceOperations.scala`
   - `modules/wire-kernel/src/test/scala/com/histmersion/api/kernel/operation/AskedSuite.scala`
   - `modules/wire-kernel/src/test/scala/com/histmersion/api/kernel/operation/CommandSuite.scala`
   - `modules/web-kernel/src/test/scala/com/histmersion/web/kernel/request/RequestSuite.scala`
   - `modules/operations/src/test/scala/com/histmersion/operations/registry/RegistrySuite.scala`
   - `modules/operations/src/test/scala/com/histmersion/operations/registry/ToolSuite.scala`
   - New `modules/personal/wire/src/test/scala/com/histmersion/api/personal/PersonalExchangeSuite.scala`
   - New `docs/adr/0046-typed-operation-inputs-and-outputs.md`
3. **`Record typed cast removal and the JSON policy blocker`** — handoff with the product slice:
   - `rewrite/spikes/safety-casts.md`
