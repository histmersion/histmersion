# M0 acceptance (2026-12-04, updated by lane H; audited against `next` on 2026-12-12)

The M0 row of `../roadmap.md`, item by item: the evidence that it holds on `next`, what is in flight, and what is
missing and why. "CI" is the `next` workflow (`.github/workflows/next.yml`): `format`, `build` (`sbt
-Dhistmersion.verify.fresh=true -batch "testOnly *"`, so every suite and canary and M-VERIFY with the proof cache off),
`build-canaries` and `native`; runs on pushes to `next` and on every pull request into it.

Status in one line: the compile-time enforcement, the canaries, the verification skeleton, the native hello images,
every boundary, the kernel's types up to `Faults` and the wire kernel's first slice (#209) are on `next` and green.
Since 2026-12-05 the integrity job runs on every pull request into `next` (#188 put its launcher on `master`) and the
`next` ruleset requires its two base jobs; what is left is the owner's ruleset with the integrity app, and a recorded
pull request that shows the criterion's two cases (§1, §4). Audit of 2026-12-12: every capture canary now runs on the
real types (§2).

## 1. The acceptance criteria

| criterion | evidence | state |
|---|---|---|
| every canary fails with its id | `CanarySuite` (`enforcement-canaries`): one compile canary per rule of `Rule.values` under `canaries/compile/<id>/<part>/` (a part directory may hold several cases, e.g. `E-PROBLEM/library-infra` and its `FaultBuilt` case), each must fail with exactly its id; `build-canaries.sh` for the build rules (`canaries/builds/<id>`, each with its `command`). Locally 86/86 with #207 (E-PROBLEM's second clause); CI's `build` and `build-canaries` green on every merge of lane H | met |
| every capture canary fails with the capture checker's error, and compiles with the flag off | `CanarySuite`'s capture tests (`canaries/capture/<name>/<part>`): each must fail with a capture error and no rule id under `-language:experimental.captureChecking`, and compile without it. `TxReturned`, `TxClosureEscapes` (the real `Transactor`) and `SecretLeaks` (the real `Secret`, #198) run on real types; since M1 so do the other four (§2) | met |
| every §5.9 canary fails with its verdict or id | `verifyCanaries` (`Verification.scala`), a dependency of `enforcement-canaries`' `test`: `V-POSTCONDITION`, `V-PRECONDITION`, `V-OVERFLOW`, `V-TIMEOUT` (only the reason "timeout", #200), `V-RESOURCE-LIMIT` (#200), `V-MEASURE-MISSING`, `V-MEASURE-DECREASES`, `V-VACUOUS`, `V-EXTRACTION`; E-VERIFIED's escapes are compile canaries | met |
| `kernel-verified` is proved in CI with the cache off, and its law suites pass on the shipped bytecode | CI's `build` step sets `histmersion.verify.fresh`; M-VERIFY reads Stainless's JSON report (125 verification conditions valid with #198's `Uuid7`). `DeepTimeLawSuite` (kernel-verified), `YearLawSuite` (domain-kernel), `EntityLawSuite` (`Id.v7` through the proved layout) run on the product's bytecode | met |
| a native "hello" server and CLI build in CI with capture checking on and `kernel-verified` linked in | #199 (merged): `nativeImage`/`nativeHello` (M-NATIVE, `project/enforcement/NativeImage.scala`) on the `server` and `cli` parts; CI job `native` provisions the pinned GraalVM CE with `scripts/bundle/toolchain.sh` (SHA-256 checked) and builds and runs both; green on #199's last run (3m59s) | met |
| the kernel's law suites pass | `NewtypeSuite`, `NonEmptyVectorLawSuite` (JVM and JS), `TransactorSuite`, `YearLawSuite`, `DeepTimeLawSuite`, `EntityLawSuite`, `SecretSuite`; the boundaries: `NewtypeJsonLawSuite` and `ShowLawSuite` (JVM and JS), `NewtypeCliLawSuite`, `NewtypeDbSuite`, `NewtypeConfigLawSuite` 4/4 (#205), `FaultsLawSuite` 4/4 (#207), `DomValueLawSuite` 6/6 on jsdom (#208); the wire kernel (#209): `HtmlLawSuite` 4/4, `OutcomeWireSuite` 3/3, `YearWireLawSuite` 2/2 (JVM and JS) | met for what exists; the wire kernel's later types have none yet (§2) |
| a PR that edits enforcement paths without the owner's enforcement signature, or loosens a rule, fails the integrity job; one that adds a rule, signed by the owner, passes it | `integrity.yml` and `scripts/enforcement/integrity.sh` exist on `next`; their behaviour is tested by `scripts/enforcement/tests/integrity-test.sh` in CI's `format` job. Until 2026-12-05 the job never ran (`integrity.md`, "Why it never ran"); #188 added the launcher to `master`, and since then `integrity.yml` runs on every pull request into `next` (`subject`, `integrity-signatures`, `integrity-base-rules`, `integrity-base-canaries`); the live `next` ruleset requires `integrity-base-rules` and `integrity-base-canaries` by name. The owner's key is named on the base (#225). `integrity-signatures` requires the signature only into `master` (`integrity.md`). Not recorded in the repository, so unverified: a real pull request that loosens a rule failing, and an owner-signed rule addition passing | **partly met**: the job runs and is required; the two cases are shown only by `integrity-test.sh`; the ruleset with the integrity app is the owner's (§4) |

## 2. M0 scope still open

| item | state | why / next |
|---|---|---|
| `wire-kernel` | first slice merged (#209): `WireConfig.json` (the one `JsoniterConfig`), `Outcome` on the wire, `Html` and `html"…"`, `Wording[P]`, the client `Year`; E-CONCEPT now reads `domain-kernel` as the model layer and `wire-kernel` as the wire layer, so a client copy keeps its name | landed since (M1): `Markdown`, the `Operation`/`Surfaces`/`Catalogue` descriptors and the problem entry (`api.kernel.operation`, `api.kernel.problem`), `Creation`, `Href`, `BuildId`, `SessionToken`; E-HTML's sink rule with `web-kernel`'s `HtmlSink` (#292, #308). Still not in `wire-kernel` (2026-12-12): client copies of `Period`, `LatLon`, `Id`, `Revision`, and the JSON AST |
| `boundary-json`, `-text`, `-cli`, `-db` | merged (#197) | the constrained `DbCodec` landed with `util.database` (#241) |
| `boundary-config` | merged (#205) | `kindlings-sconfig-derivation` on its allow-list (coordinator call, `../STATUS.md`) |
| `boundary-dom` | merged (#208) | its Scala.js suites run on jsdom (`scalajs-env-jsdom-nodejs`, jsdom pinned in `package.json`, `npm ci` in CI). Locally a fresh checkout needs `npm ci` first, or the suite ends with `JSEnvRPC$RunTerminatedException` |
| `Faults` and E-PROBLEM's second clause | merged (#207) | `boundary-faults` (coordinator call); `Faults.last(…)` landed (#228); the stored-entry reader reads `Unrecognised` entries (#244, `../m1/acceptance.md` §3) |
| `Secret`, `Id[E]`, `Revision[E]`, `EntityNewtype` | merged (#198) | `IdSource`'s implementation is in `util.identity` (`Ids`); `util.http` signs requests through `boundary-http` (#359, #360) |
| only `util.database` mints a transaction | merged (#201, E-TX) | — |
| capture canaries on stubs: `ForkEscapes` (Scope, fork), `SessionEscapes` (ProcessSession), `GrantEscapes` (Granted), `CursorEscapes` (a cursor of `ReadTx`) | done: each now imports the real type (`util.runtime.Scope`, `util.process.ProcessSession`, `domain.kernel.grant.Granted`, `util.database.Sql.streamed`); `canaries/capture/support` keeps only `Grants` and `Resources` (#250, #256) | — |
| M-ARCH beyond E-CONCEPT: unused public members, the permission matrix, contract suites, golden rows | partly implemented (#539, 2026-12-14): arch4s imports the JVM main/test products with the matching 3.10.2-RC2 inspector; M-ARCH-CONVERSION checks detectable direct product mappings with compiled negative/positive fixtures and zero application violations. E-SERVICE and E-GRAPH remain in place; registered permissions already follow from `Requires[?]`. | [The #539 audit](arch4s.md) records repository, transaction-caller and package-cycle design conflicts; contract wiring needs retained companion edges upstream, SPI annotations need a production annotation policy/dependency. No baseline or exemption was added. The principal matrix, unused public members and golden rows are still open. |

## 3. CI's flakes: Maven Central's rate limit (fixed)

Maven Central answered the shared runners with HTTP 429 (`Retry-After` about 60 s): #194's 25-minute "hang", the
`format` failures of #198 and #199 in `coursier/setup-action`, the E-ALTERNATIVE canary stalls. #203 (merged): every sbt
job runs with `sbt.override.build.repos` over `.github/sbt-repositories` (local, Google's Central mirror, Central as
the fallback; sbt 2.1.2 honours it in client and server mode), the coursier CLI with `COURSIER_MIRRORS`
(`.github/coursier-mirrors.properties`; `cs install` ignores `COURSIER_REPOSITORIES` for app descriptors), and the
`format` job installs scalafmt at the version `.scalafmt.conf` pins, with the coursier cache. The integrity jobs read
the same files from the base checkout and restore no cache (`pull_request_target` runs the head's code). Evidence: run
47379192730 loaded its jars from `maven-central.storage-download.googleapis.com`; no 429 since. A run started on a base
older than #203 still stalls (#204's first run): rebase it.

A second, local-only flake: the rules plugin reached scalac as a path, so sbt 2's compile cache replayed a part's old
verdict after a rule changed. #206 (merged) adds `-P:histmersion:rules=<the jar's SHA-1>`, putting the plugin's
content into the compile key.

## 4. Owner-only items

- **The enforcement key bootstrap** (`integrity.md`): the owner's `ed25519-sk` key in the base's `allowed_signers` and
  `owner-fingerprints`; until then the signature job only warns. **Done**: both files name one key (#225,
  2026-12-04).
- **`integrity.yml` on the default branch**: a pull request into `master` adding the launcher copy, or making `next`
  the default branch; without it no integrity job runs, so the last acceptance criterion cannot be shown. **Done**:
  #188 (merged); the job has run on pull requests into `next` since 2026-12-05.
- **The rulesets** (`.github/enforcement/ruleset-next.json`, `ruleset-master.json`): required checks (format, build,
  build-canaries, integrity-base-rules, integrity-base-canaries; on `master` also integrity-signatures) and signed,
  linear history, applied by the owner (`master`'s at the cut-over). Since 2026-12-05 the owner's key is needed only
  for a batch into `master` (`integrity.md`). **State on 2026-12-12**: two live rulesets, "Linear signed" (every
  branch: signed, linear) and "next: enforcement" (`next`: no deletion, no force push, signed, linear, the five checks
  above required by name, strict). The committed `ruleset-next.json` (the merge queue and the checks bound to the
  integrity app's `integration_id`) is not applied, so a status of those names from another source would still count.
- **`git signed-merge`'s fast-forward**: the helper re-signs and cherry-picks every commit, so a merged PR's commits get
  new SHAs and every stacked PR must be rebased and re-run; a fast-forward when the PR is already on top of the base
  would keep them. Superseded on 2026-12-05 by the merge queue (`integrity.md`, "Merging into `next`"): open until the
  owner creates the integrity app and applies the new `ruleset-next.json`. **State on 2026-12-12**: pull requests land
  as signed fast-forwards (`../../docs/contributing/branches-and-landing/SKILL.md`), one commit per step; the merge
  queue is not in use.
- **Enforcement changes merged before the key exists** (the coordinator's call: the integrity check is not running
  yet), for the owner to review or veto: #199 (M-NATIVE), #200 (the resource-limit canary), #201 (E-TX), #203 (the
  Central mirror), #205 (`boundary-config`'s allow-list), #206 (the rules plugin in the compile key), #207
  (`boundary-faults`, E-PROBLEM's second clause), #208 (jsdom), #209 (E-CONCEPT's layers). The
  coordinator calls are in `../STATUS.md`. No record of the owner's review of this list was found in the repository.
