# M0 acceptance (2026-12-04)

The M0 row of `../roadmap.md`, item by item: the evidence that it holds on `next`, what is in flight, and what is
missing and why. "CI" is the `next` workflow (`.github/workflows/next.yml`): `format`, `build` (`sbt
-Dhistmersion.verify.fresh=true -batch "testOnly *"`, so every suite and canary and M-VERIFY with the proof cache off)
and `build-canaries`; runs on pushes to `next` and on every pull request into it.

Status in one line: the compile-time enforcement, the canaries, the verification skeleton and the kernel's first types
are on `next` and green; the native hello images, the boundaries and the remaining kernel types are in pull requests
#197–#201; the integrity job has never run, for reasons only the owner can remove (§4).

## 1. The acceptance criteria

| criterion | evidence | state |
|---|---|---|
| every canary fails with its id | `CanarySuite` (`enforcement-canaries`): one compile canary per rule of `Rule.values` under `canaries/compile/<id>/<part>/`, each must fail with exactly its id; `build-canaries.sh` for the build rules (`canaries/builds/<id>`, each with its `command`). CI run [47374155072](https://github.com/histmersion/histmersion/actions/runs/47374155072) (next at 822f676, after #195) and the run of #196's merge; locally 82/82 on next, 83/83 with #197's type canary, 84/84 with #201's E-TX | met |
| every capture canary fails with the capture checker's error, and compiles with the flag off | `CanarySuite`'s capture tests (`canaries/capture/<name>/<part>`): each must fail with a capture error and no rule id under `-language:experimental.captureChecking`, and compile without it. `TxReturned` and `TxClosureEscapes` run on the real `Transactor`; `SecretLeaks` on the real `Secret` in #198 | met, with stubs (§2) |
| every §5.9 canary fails with its verdict or id | `verifyCanaries` (`Verification.scala`), a dependency of `enforcement-canaries`' `test`: `V-POSTCONDITION`, `V-PRECONDITION`, `V-OVERFLOW`, `V-TIMEOUT`, `V-MEASURE-MISSING`, `V-MEASURE-DECREASES`, `V-VACUOUS`, `V-EXTRACTION`; E-VERIFIED's escapes are compile canaries. #200 adds `V-RESOURCE-LIMIT` and makes `V-TIMEOUT` require the reason "timeout" (it accepted any inconclusive verdict) | met; #200 tightens it |
| `kernel-verified` is proved in CI with the cache off, and its law suites pass on the shipped bytecode | CI's `build` step sets `histmersion.verify.fresh`; M-VERIFY reads Stainless's JSON report ("kernel-verified: proved: 111 verification conditions valid" on next; 125 with #198's `Uuid7`). `DeepTimeLawSuite` (kernel-verified), `YearLawSuite` (domain-kernel: `Historical`'s run-time test is the proved predicate), `EntityLawSuite` (#198: `Id.v7` through the proved layout) run on the product's bytecode | met |
| a native "hello" server and CLI build in CI with capture checking on and `kernel-verified` linked in | #199: `nativeImage`/`nativeHello` (M-NATIVE, `project/enforcement/NativeImage.scala`) on the `server` and `cli` parts, CI job `native` provisioning the pinned GraalVM CE with `scripts/bundle/toolchain.sh` (SHA-256 checked). The server's hello calls kernel-verified's `Uuid7`; both parts carry the capture-checking flag. Locally (GraalVM CE 25.5, macOS arm64): CLI 6 MiB in 15.5 s, server 14 MiB in 20.5 s, both run and say hello | in flight (#199; its first CI runs failed on the job's own wiring, fixed) |
| the kernel's law suites pass | `NewtypeSuite` 9/9 and `NonEmptyVectorLawSuite` 6/6 (JVM and JS), `TransactorSuite` 3/3, `YearLawSuite` 4/4, `DeepTimeLawSuite` 9/9 on next; #197: `NewtypeJsonLawSuite` 8/8 and `ShowLawSuite` 3/3 (JVM and JS), `NewtypeCliLawSuite` 4/4, `NewtypeDbSuite` 2/2; #198: `EntityLawSuite` 5/5, `SecretSuite` 4/4 | met for what exists; the missing kernel types have none yet (§2) |
| a PR that edits enforcement paths without the owner's enforcement signature, or loosens a rule, fails the integrity job; one that adds a rule, signed by the owner, passes it | `integrity.yml` and `scripts/enforcement/integrity.sh` exist on `next`; their behaviour is tested by `scripts/enforcement/tests/integrity-test.sh` in CI's `format` job. **The job itself has never run**: GitHub takes a `pull_request_target` workflow from the default branch, `master`, where the file is absent (`integrity.md`, "Why it never ran") | **not met**: owner steps (§4) |

## 2. M0 scope still open

| item | state | why / next |
|---|---|---|
| `wire-kernel`: the `Pure` client copies of the shared values, `Html` and `html"…"`, `Markdown`, the JSON AST, `Operation` and `Surfaces` descriptors, the problem entry, `Outcome` on the wire, the one `JsoniterConfig` | not started | the next slice; `Wording[P]` (the sentence of a problem case) is in it, so E-TEXTBRANCH's `Wording` branch has nothing to bite on yet |
| `boundary-json`, `-text`, `-cli`, `-db` | #197 | the lifted instances through `Newtype.Lift`; a constrained `DbCodec` waits for `util.database` (M1), which alone can name the table and column of a refused stored value |
| `boundary-config` | not started | its `ConfigReader` is Kindlings' (`kindlings-sconfig-derivation`), which the part's allow-list does not list (iron and sconfig only): an owner decision on `Libraries`/`Architecture` |
| `boundary-dom` | not started | Scala.js; its tests need a DOM in the JS test environment (jsdom), which the build does not have yet |
| `Secret`, `Id[E]`, `Revision[E]`, `EntityNewtype` | #198 | `IdSource`'s implementation is `util.identity`'s (M1); `util.http`'s request signing will reveal a secret through a boundary of its own (M1) |
| `Faults` and E-PROBLEM's second clause (`Fault`/`Unrecognised` built outside the kernel) | not started | `Problem` lives in `domain-kernel` (`com.histmersion.domain.kernel`), but E-EXTERNAL admits `getMessage` only under `com.histmersion.kernel` and in boundaries, so `Faults.of(NonFatal)` has no admitted home: either `Faults` moves to a boundary that depends on `domain-kernel`, or E-EXTERNAL names `domain.kernel.problem.Faults`; an owner call on the rule |
| capture canaries on stubs: `ForkEscapes` (Scope, fork), `SessionEscapes` (ProcessSession), `GrantEscapes` (Granted), `CursorEscapes` (a cursor of `ReadTx`) | stubs in `canaries/capture/support` | the real types are M1's (`util.runtime`, `util.process`, `operations`, `util.database`); each canary moves when its type lands |
| only `util.database` mints a transaction | #201 (E-TX) | proposed for M0: one class-definition check, a canary and an admitted case |
| M-ARCH beyond E-CONCEPT: unused public members, the permission matrix, contract suites, golden rows | not started | each reads a registry (operations, permissions, stored shapes) that M1 builds |

## 3. CI's flakes: Maven Central's rate limit

The build job of #194 that "hung" for 25 minutes was not the Scala.js test hang: sbt was retrying
`scala3-library_3-3.10.2-RC2.pom` against `repo1.maven.org`, which answered HTTP 429 with `Retry-After` of about 60 s,
twelve times, then failed resolution (job 145164103046). The same 429 failed the `format` job of #198 and #199 in
`coursier/setup-action` (`io.get-coursier:apps:latest.release`). Every job that misses the coursier cache (a pull
request that changes `project/` gets a new cache key) downloads from Maven Central and can meet it. The remedy is a
workflow change (an enforcement path): a Maven Central mirror for coursier (`COURSIER_REPOSITORIES`) and sbt in CI, a
pinned scalafmt version in the `format` job instead of `latest.release`, and the coursier cache in that job too.

## 4. Owner-only items

- **The enforcement key bootstrap** (`integrity.md`): the owner's `ed25519-sk` key in the base's `allowed_signers` and
  `owner-fingerprints`; until then the signature job only warns.
- **`integrity.yml` on the default branch**: a pull request into `master` adding the launcher copy, or making `next`
  the default branch; without it no integrity job runs, so the last acceptance criterion cannot be shown.
- **The ruleset** (`.github/enforcement/ruleset-next.json`): required checks (format, build, build-canaries, native,
  the three integrity jobs) and signed, linear history on `next`, applied by the owner.
- **#188** (the owner's issue on the integrity bootstrap).
- **`git signed-merge`'s fast-forward**: the helper re-signs and cherry-picks every commit, so a merged PR's commits get
  new SHAs and every stacked PR must be rebased and re-run; a fast-forward when the PR is already on top of the base
  would keep them.
- **Enforcement changes awaiting the owner's signature**: #199 (M-NATIVE, the `native` job), #200 (the resource-limit
  canary), #201 (E-TX), and the `boundary-config` allow-list above.
