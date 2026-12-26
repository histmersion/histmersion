# Research: build, CI, release and deployment (themes T8 and T9)

Status: research for the post-cut-over roadmap (`plan-post-cutover-roadmap:rewrite/post-cutover-roadmap.md` §8, §9,
§10–§12), written 2026-12-23 against `origin/next` at `3f4312d4db`. Nothing here was built or run with sbt, a JVM or
native-image. CI numbers come from the `next` and `integrity` workflow runs of 2026-12-23 (`gh run view`), and issue
text from `gh issue view`. Every "recommended answer" is a proposal for the owner, not a decision.

## 0. Summary

- **The single biggest CI finding: the remote cache does not serve compiled classes.** Pull request #719 changed
  one low module, and the job compiled every project. A pull request that changed only `.jvmopts` (run
  `51321137614`) did the same. Its `build (others suites)` log has 566 `compiling` lines, `[nonempty] compiling 1
  Scala source` among them, and ends with `cache 70%, 1477 remote cache hits`. The hits are resolution and
  bookkeeping tasks, not `compile`. Each shard spends 25–30 of its 33–44 minutes before its first test runs. The
  uploader (`remote-cache.yml`) also compiles from scratch on every push (283 `compiling` lines, `2 disk cache
  hits`). Making compile hit the cache is worth more than every other CI change together (§22).
- **Today's PR feedback takes 45–55 minutes of wall time.** The slowest job of `next.yml` is `native`, at 28–53
  minutes, and it is not a required check. The slowest required job is `build (others suites)`, at 33–44 minutes.
  The integrity workflow runs the full suites a second time under the base's enforcement, which takes 36–51 minutes.
- **A history purge (#52) saves less than its issue says.** `refactor-audit/` is 5.2 GiB raw but **34.8 MiB on
  disk** in the packs, because it compresses and deduplicates well. The research documents are 5.9 MiB on disk.
  Together they are about 40 MiB of a 220 MiB pack. The costs are a rewrite of 10,848 commits across 324 remote
  branches, re-signing every one of them, and a force-push of `master`. GitHub also keeps the old objects through
  `refs/pull/*` until its support team runs a GC. The recommendation is still yes, because the owner asked for it,
  but only once, after the cut-over, with a non-hardware signing key (Q52.2).
- **Six of the T8 items are small and need no JVM:** #9, the #120 test fixture, #137, #111's checker, #70's canary
  and #51. They fit lane D in the first weeks. The rest need either the owner (#52, #80, #81, #76) or a native build
  (#136).
- **T9 has three items that build on each other** (#103 external PostgreSQL, #108 S3 storage, #110 Docker), plus
  three independent ones (#105 proxy, #109 OTEL, #104 desktop wrapper) and the large security item #99. Next's code
  already has the single gates these items need: one outbound `HttpClient` builder (`util/http/transport/Http.scala:43`),
  one storage trait (`util/storage/infra/Files.scala:23`), and the principal and role model (`reference.conf` `auth`
  and `people`).

## 1. #9 Legacy installer flags

**Problem.** Installer flags are kept "so older command lines still work". Nothing has been published, so there are
no older command lines to support.

**State on next.** `scripts/bundle/install-common.sh:27` (the usage text) and `:41` (`--local-build) mode=local`).
Local is already the default through `ib_mode`. `scripts/bundle/codesign-identity-macos.sh:4` accepts `--no-trust`.
`scripts/bundle/signing.sh:83` parses `--no-trust`, and `:94` passes `--no-trust` to the identity script.
`scripts/bundle/tcc-check.sh:21,128` uses `--no-trust`. Tests: `scripts/bundle/tests/kit-scripts-test.sh:114-117`
asserts "--no-trust is still accepted", and `scripts/bundle/tests/test_installers.py:245,252` installs with
`--local-build`. No page under `docs/user-guide` names either flag. Only `docs/research-plugins.md` does, and #51
deletes it.

**Design.**
- Delete the `--local-build)` case. The usage line becomes `[--prebuilt | --jvm] [--no-start]`.
- In `codesign-identity-macos.sh`, accept `--trust` only, and make any other argument starting with `--` exit 2.
- In `signing.sh`, delete the `--no-trust)` arm. Line 94 calls the script without the flag when trust is off.
- In `tcc-check.sh:128`, drop the flag.
- Turn the two tests around. `kit-scripts-test.sh` asserts that `setup-macos --no-trust` exits 2 with "unknown
  argument". `test_installers.py` asserts that `--local-build` exits 2, and keeps its relink case under
  `HISTMERSION_BUILD=local`.

**Size** 0.5 lane-day, no JVM. **Order:** any time; it could land before the cut-over. **Owner:** none.

## 2. #120 GraalVM 25.6 (remaining work)

**State on next.** The pin has moved: `.sdkmanrc` has `java=25.6.5.1-graalce`, and `scripts/bundle/graalvm-pins.txt`
has three platform lines for 25.0.5.1. The CI `native` job provisions the pinned GraalVM through
`scripts/bundle/toolchain.sh install` (`next.yml:118-121`), builds both images and runs `--self-check`. Two things
remain:
1. `scripts/bundle/tests/kit-scripts-test.sh:30,70-90` still writes a fake `25.0.5.0.3` /
   `graalvm-community-25.5.5.0.3+1.1` toolchain.
2. No bundle built on 25.6 has passed `smoke.sh`, because next has no bundle workflow yet (M11 S6/S7).

**Design.**
- Make the fixture version-free: read the version from the first non-comment line of `graalvm-pins.txt`, so the
  test never names a release again. This takes 0.25 day and needs no JVM.
- The smoke test is M11 S7's acceptance. Close #120 with the first `bundle.yml` run whose smoke passes, and record
  the run URL in the issue.
- Add a standing **"GraalVM bump" checklist** to `docs/contributing/native-image/SKILL.md`: pins, `.sdkmanrc`,
  metadata re-trace, the #136 Crema re-run, the #137 upstream re-check, the smoke run. That way #136 and #137 stop
  being separate issues for each release.

**Size** 0.5–1 day (fixture plus checklist), with the smoke folded into M11 S7. **Order:** week 1, lane D.
**Owner:** none.

## 3. #69 sbt-kubuszok (remaining work)

**State on next.** `project/plugins.sbt:1` names only `sbt-kubuszok` 0.2.7 (and `addRemoteCachePlugin`).
`organization := "com.histmersion"` is set in `project/enforcement/HistmersionBuild.scala:67`. `build.sbt` is one
line, and the build lives in `project/enforcement/`, an enforcement path. There is no `projectType`, no
`KubuszokRootPlugin`, and no homepage, licence, developers or `scmInfo`. CI already uses
`kubuszok/github-actions/setup-scala`. Git-describe versioning is active: the log shows `[error] fatal: No names
found, cannot describe anything.`, because there are no tags.

**Design.**
- In `HistmersionBuild`, every part gets `projectType := NonPublished` by default. `plugin-api`, `plugin-testkit` and
  the plugin-platform POM project get `ScalaLibrary`, but only in #80's pull request, so nothing becomes publishable
  before signing exists.
- `KubuszokRootPlugin` goes on `root`. `root` aggregates every part, which it already does, so the plugin's aliases
  work.
- Set the POM metadata once, in `ThisBuild`:
  - `homepage` is the GitHub URL;
  - `licenses` is AGPL-3.0-or-later, the same value as `LICENSE`;
  - `developers` is the owner's public GitHub handle only, with no e-mail address;
  - `scmInfo` points at the repository.
- A build-rule canary: `publishLocal` on root may publish only the `ScalaLibrary` set. The check compares
  `~/.ivy2/local/com.histmersion/*` against the declared list in a scratch `ivy-home`.
- **Tie this to §22.** If git-describe versioning makes the version part of a cache key (see §22.2), a non-release
  build needs a fixed version. Do this in the same pull request.

**Size** 1 day, as an enforcement pull request the owner signs. **Order:** after the cache diagnosis (§22.2), and
the ScalaLibrary half with #80. **Owner:** none beyond signing.

## 4. #70 CI native image (remaining work)

**Superseded (2026-12-26, ADR 0117).** With M9 in, the server's image ran out of heap on the 16 GB runner even at
`-Ob`, and the owner moved the native proof to the Mac's pre-push queue and a nightly build of next. CI keeps only
`native.py check` and the Sloth/verification tests (`native-scripts`). The canary, the smoke and the stale-entry
check below now belong in those local builds, not in a CI job. The text below is the plan as it stood before.

**State on next.** The `native` job (`next.yml:105-175`) runs on every pull request, push and merge group:
- pinned GraalVM;
- Sloth assembly;
- `nativeImageCommand` for both binaries;
- Sloth patch and verify;
- traced metadata;
- both images with `--self-check`;
- the artifact uploaded.

It takes 28–53 minutes. Step times in run `51375620789`: sbt compile and commands 19.3 min, Sloth prepare 8.5, both
image builds 23.4. It is not a required check (ruleset "next: enforcement" requires `format`, `build`,
`build-canaries` and the integrity jobs). Two things are missing: no `smoke.sh` runs, and no canary proves that broken
metadata turns the job red. `native.py build` checks the self-check output for the literal `"hello from the
capture-checked native"` (`scripts/bundle/native.py:207`).

**Design.**
1. **Canary.** In `test_native.py`, add a test that builds the real CLI image with the reflection entry its
   `--self-check` needs removed. The build runs in CI only, so it is a `native` job step, not a unit test. Use a
   `native.py canary` action: copy the traced CLI metadata, delete the entry for one known record type (say
   `com.histmersion.api.kernel.problem.Problem$`, which the CLI's self-check decodes), build to
   `target/native/canary/histmersion`, run `--self-check`, and **require** it to fail. Use the CLI because it links in
   about 4 minutes, against about 19 for the server.
2. **Smoke.** Once M11 S7 has adapted `smoke.sh` to next, the native job runs it against the two just-built binaries
   with the throwaway test cluster (`scripts/dev/test-db.sh up 55432 /dev/shm/test-db`, as the build shards do). It
   uses a scratch `HISTMERSION_HOME`, so no live state exists on the runner.
3. **Self-check text.** Replace the "hello" literal with a structured self-check line that both binaries print, such
   as `self-check: ok <name> <build-id>`, and compare against that.
4. **When it runs** (see §22.4): on `merge_group` and `push` always. On a pull request, only when a native-relevant
   path changed or the PR has the `native` label. That takes it off every PR's runner budget, and a native break is
   still caught before the merge lands.

**Size** 1–2 days. **Order:** the canary in week 1–2 (no dependency); the smoke after M11 S7. **Owner:** Q70: may
the native job leave the PR trigger for path-filtered and label-triggered runs, while staying on the merge queue?
Recommended: yes.

## 5. #111 Stale entries in the reachability metadata

**State on next.** The master-era stale entries (`db.JobRepo$package$`, the old lazy-val fields) do not exist on
next: its server metadata was traced fresh. It holds 356 reflection records, 109 of them `com.histmersion.*`, and 49
resources. But the risk the issue names is still there:
- `native.py trace` runs the agent in `config-merge-dir` mode when given `--merge-from`;
- M11 S2 retained "all prior registrations" when it merged (`rewrite/m11/acceptance.md` §8);
- so a record whose class has been renamed survives indefinitely.

Native-image skips a missing type without an error.

**Design.** Add a `native.py stale` action that needs no JVM. It runs in the `native` job after `prepare`, and also
locally from the exported command file:
- Read the prepared command's class path (the Runtime jars, already parsed by `command()`), and build the set of class
  names from every jar's `*.class` entries, plus the JDK's names from `$JAVA_HOME/lib/modules`
  (`jimage list`, which ships with GraalVM).
- For each `reflection[*].type` (a string, or `{"proxy": [...]}`), each `fields[*].name` (checked by loading nothing:
  the field's existence is left to the agent), and each `resources[*].glob`, fail when the type is in neither set, or
  when a `com.histmersion/**` resource glob matches no jar entry.
- Write the report into the evidence JSON.
- Field-level staleness, such as the lazy-val `$lzy` names, needs a class-file reader. `SlothVerify.java` already
  parses class files. Extend it with a `--fields` mode in a second step if type-level checking proves insufficient.

Done-when maps to the issue: the check fails on a seeded stale entry (a Python unit test with a fixture jar), server
and CLI metadata pass, and the native job stays green.

**Size** 1–1.5 days. **Order:** week 2–3, lane D for the Python part; one native CI run proves it. **Owner:** none.

## 6. #136 Crema re-test and #137 upstream check (one lane, one ADR)

**State.**
- The spike notes (`notes/crema-spike-s7.md`) are on the unmerged branch `origin/contracts3-crema-spike2` and are
  not in git on next. No ADR exists.
- The two observed failures are `-H:Preserve=all` failing on Scala macro jars, and an unreached method aborting the
  process instead of throwing `LinkageError`.
- #137, checked today: the search of `oracle/graal` issues found no exact match for either. Close candidates:
  - [#15240](https://github.com/oracle/graal/issues/15240) (open): `-H:Preserve=path=` fails the build when a
    preserved lambda captures a class whose field type is missing. This is the same family as a macro jar's
    compile-only references.
  - [#13990](https://github.com/oracle/graal/issues/13990) (open): `Preserve=package=` HostedError.
  - [#13783](https://github.com/oracle/graal/issues/13783) (open): "Crema: interpret non-AOT methods in partial
    types". This is the mechanism behind an unreached method.
  - [#14598](https://github.com/oracle/graal/issues/14598) (open): Crema aborts the VM on a constant-folded static
    field.
  - [#14810](https://github.com/oracle/graal/issues/14810) (closed): "Linkage errors from preserved types are not
    being ignored".

  Each needs comparing with the spike's exact error text before the ADR says "known (#…)" or "not known".

**Design.**
1. Bring the spike record onto next as `docs/adr/00NN-runtime-plugin-loading.md`. Its decision is "Rebuild and JVM
   mode stay (E24). Crema is re-tested at each GraalVM release." Its verdict table has one row per GraalVM release
   (25.4, 25.5, 25.6) and one per variant. Its "Upstream" section has the links above, each marked confirmed or
   unrelated. No other notes file.
2. The re-test is a `workflow_dispatch` job `crema` in `ci.yml`, not a run on the owner's Mac (memory, roadmap §13). It
   builds the hello plugin fixture into a Crema-enabled server image (`-H:+RuntimeClassLoading` and the spike's
   flags) and runs the spike's three probes: a plugin loads, a reached method runs, an unreached method throws or
   aborts. Its output is one line per probe, which the ADR quotes.
3. The bump checklist (§2) names the job.

**Size** 2–3 days for #136 (most of it the CI job), 0.5 for #137. **Order:** after §2's checklist; not before
week 5. **Owner:** none. E24 and E25 are decided: "don't report upstream; check if known".

## 7. #51 Docs are the user guide and ADRs

**State on next.**
- 24 `docs/research-*.md` files, `docs/research-domain-model/` (23 files), `docs/research-assets/` (2 left on next),
  `docs/plan.md` and `docs/design.md`.
- 79 ADRs, the newest `0075`.
- 30 tracked files outside `docs/research*` still name `docs/research-`, `docs/plan.md` or `docs/design.md`.
- `map-layers.md`, `media-providers.md` and `visualization-guide.md` sit at the top of `docs/`.

**Design.** A no-JVM lane in three passes.
1. **Extract.** For each research document, list the decisions its "as built" or "decided" sections record that no
   ADR covers. A grep for "owner", "decided", "E<n>" and "D<n>" finds the candidates. Write one ADR per decision, in
   the owner's quoted words with the rejected options, and one pull request per group of about five ADRs so the owner
   can check the wording (the roadmap's decision column).
2. **Move or drop.** `visualization-guide.md` and `map-layers.md` describe the app, so they go into
   `docs/user-guide/` (map pages). `media-providers.md` becomes part of the media reference page.
3. **Delete and guard.** Delete everything else. A build rule `E-DOCLINKS` greps tracked files, outside the ADRs that
   record history, for the deleted paths. It gets a canary file that names `docs/plan.md`.

AGENTS.md (on master) names `docs/research-*.md` many times, but next has its own contributor docs, so only next's
references matter.

**Size** 3–5 days, plus the owner's review of each ADR batch. **Order:** week 4 (as planned), before #52. **Owner:**
Q51: is an ADR worded from the owner's quoted words enough, or does each ADR need an explicit approval? Recommended: a
batch pull request per theme that the owner approves as a whole.

## 8. #52 Purge refactor-audit/ and the research docs from history

**Measured today** (local clone, every remote ref):

| what | blobs | raw | on disk |
|---|---:|---:|---:|
| `refactor-audit/**` | 11,114 | 5,222.7 MiB | 34.8 MiB |
| research docs, `plan.md`, `design.md` | 366 | 30.6 MiB | 5.9 MiB |
| whole pack | | | 219.7 MiB |
| commits on all refs | 10,848 | | |
| remote branches | 324 | | |

The purge saves about 40 MiB, 18 % of a clone. The "6.1 GiB" in the issue is the working-tree size, not what history
costs.

**What a rewrite costs here.**
- **Every rewritten commit must be signed** (ruleset "Linear signed", 27730048). The owner's enforcement signature is
  a hardware security key (`id_ed25519_sk`, one touch per signature), and 10,848 touches are impossible. So the
  re-signing must use a software key registered on the owner's account, or a bot account's key. The integrity job
  checks the owner's enforcement signature only on new commits into `master`, so rewritten old commits do not trip
  it. But `allowed_signers` must list the re-signing key if any future check walks history.
- `git filter-repo` drops signatures. Re-signing is a second pass: `git rebase --root --exec 'git commit --amend
  --no-edit -S'` per branch on a linear history, or filter-repo's `--commit-callback` followed by `git -c
  gpg.format=ssh commit-tree -S` driven by a script.
- **GitHub keeps old objects** reachable from `refs/pull/*` and cached views. Only GitHub Support can remove them
  (their "removing sensitive data" procedure). Without that step, the server-side repository size does not shrink.
- Every clone and worktree must be re-cloned: the owner's, the lanes', Codex's separate-git-dir clones, and
  `.claude/worktrees/*`. Open pull requests built on old SHAs break.

**Design.**
- One owner session, after the cut-over and after #51, when the active branch set is small.
- **Prune first.** Most of the 324 remote branches (`contracts3-*`, lane branches) are merged or abandoned. Before
  the rewrite, keep only `master`, `next` if it still exists, the `pre-rewrite` tag and the owner's named branches.
  Archive the rest in a verified `git bundle` (`git bundle create all.bundle --all && git bundle verify`), kept
  outside the repository. Fewer than ten refs then need rewriting.
- **Rewrite:** `git filter-repo --invert-paths --path refactor-audit --path-glob 'docs/research-*' --path
  docs/plan.md --path docs/design.md`.
- **Verify, with no JVM:** a script walks old and new commits in parallel and checks that each new tree equals the
  old tree minus those paths (`git ls-tree -r` diff). It also checks that `git log --all -- refactor-audit` is empty
  and that no commit has two parents.
- **Re-sign** with the software key and verify with `git verify-commit` on every commit.
- The owner force-pushes `master` and the other kept refs: the "next: enforcement" ruleset forbids force pushes, so
  the owner lifts it for that minute. Then ask GitHub Support to GC.

**Size** 1–2 days of preparation (prune list, bundle, verify script), plus a 1–2 hour owner session. **Order:** after
#51 and the cut-over's fix-forward week; prepared in week 6 (as planned), run whenever the owner chooses.

**Owner questions.**
- **Q52.1: when?** Recommended: in the first quiet week after the fix-forward, once lanes are between slices.
  Never while a lane has an open stack.
- **Q52.2: which key re-signs ~10,800 commits?** Recommended: a dedicated software SSH signing key on the owner's
  account, used only for this rewrite and then removed from the account. Commits signed by it stay "Verified" only
  while the key is registered, so either keep it registered with a "history rewrite 2026" title, or accept
  "Unverified" on old commits. Recommended: keep it registered.
- **Q52.3: is the gain still worth it, at 40 MiB?** It is the owner's request from 2026-11-23/24. Recommended: yes,
  because it also removes the research documents the owner wants gone. If the owner's goal was clone size alone, a
  partial-clone hint (`--filter=blob:none`) achieves the same with no rewrite.
- **Q52.4: archive or delete the 300+ stale branches?** Recommended: archive them in the bundle and delete them on
  GitHub.

## 9. #80 Snapshot publication and signing

**Design.**
- **Where:** Sonatype Central Portal snapshots (`https://central.sonatype.com/repository/maven-snapshots/`), which
  serve `-SNAPSHOT` versions of a verified namespace. `com.histmersion` is the owner's.
- **What:** `plugin-api`, `plugin-testkit` and the plugin-platform POM. Those modules get `projectType :=
  ScalaLibrary` in this pull request (§3).
- **How:** sbt-kubuszok's `ci-release` alias. A new `publish.yml` runs on `push` to `master` only. It uses `environment:
  publish`, which has a deployment-branch rule that allows `master` and nothing else. The environment holds
  `SONATYPE_USERNAME`, `SONATYPE_PASSWORD` (a Central Portal **user token**, not the account password),
  `PGP_SECRET` (a signing subkey with no passphrase-less copy elsewhere) and `PGP_PASSPHRASE`. `pull_request` and
  `pull_request_target` jobs never name the environment. A secret in an environment is not exposed to a job that does
  not reference it, and the branch rule refuses refs other than `master`.
- **Proof that the secrets cannot leak:** a `workflow_dispatch` job `publish-probe`, run once from a non-master
  branch, references `environment: publish` and must fail at environment protection. Record the run in the issue.
  This is the issue's "verified by a run that tries".
- **Signed automation commits:** the issue says the same key also signs commits from automation. Recommend **not**
  reusing the release key for commits. Use a separate SSH signing key for a bot, so a compromised commit-signing path
  cannot sign artifacts.

**Size** 2–3 days after the credentials exist. **Order:** after #69's metadata, and only when the plugin SPI is meant
to be consumed externally (it is still pre-release). **Owner questions.**
- **Q80.1: credentials.** The owner creates a Central Portal user token and a GPG signing subkey (ed25519, two-year
  expiry) and enters them into the `publish` environment through the GitHub UI. No agent handles them.
  Recommended: do it when the first external plugin author appears, not before.
- **Q80.2: one key for artifacts and commits, or two?** Recommended: two.

## 10. #86 MiMa on plugin-api at the first release

**Design.** Nothing until a release tag exists. At the first `v*` tag:
- `mimaPreviousArtifacts := Set("com.histmersion" %% "plugin-api" % <previous release>)` on `plugin-api` (and the
  testkit);
- `mimaReportBinaryIssues` in the release job;
- a canary: a removed public method fails.

The G99 SPI version rule and MiMa agree when the build checks that an SPI-version bump happens if and only if MiMa
reports a problem since the last release tag.

**Size** 1–2 days, at the first release. **Order:** last. **Owner:** none (the issue title says when).

## 11. #81 One memory budget for the bundled Postgres

**State on next.** `modules/util/settings/config/src/main/resources/reference.conf:1998-2009`:
- `shared-buffers = "auto"` (RAM/16, 128 MB…2 GB);
- `effective-cache-size = "auto"` (RAM/2);
- `work-mem = "16MB"`;
- `maintenance-work-mem = "64MB"`;
- `max-connections = 100`.

On an 8 GB machine that is 512 + 16 × 100 + 64 = 2,176 MB of worst case, against a RAM/8 = 1,024 MB budget. The
JDBC pool is `db.pool.max = 8`, so 100 connections is far more than the server ever opens: 2 × (8 + the query pool) +
5 per the comment.

**Design (the issue's step one, recommended).**
- `runtime.postgres.memory = "auto"`, which is RAM/8 clamped to [512 MB, 8 GB], or an explicit size.
- A pure function `PostgresBudget.check(memory, settings): Vector[Warning]` in the runtime area's model computes the
  worst case: `shared_buffers + work_mem × max_connections + maintenance_work_mem × autovacuum_max_workers(3)`.
  `effective_cache_size` is a planner hint and allocates nothing. The function returns a warning when the worst case
  exceeds the budget.
- The settings page and `histmersion about` show "budget X, settings use up to Y".
- **Also fix the default that causes the warning:** `max-connections = "auto"` = `2 × (db.pool.max +
  query.pool.max) + 5`, which is about 30 with today's pools. That brings the 8 GB worst case to 512 + 480 + 192 =
  1,184 MB. Then the derived `work-mem` = (budget − shared − maintenance × 3) / connections, floored at 4 MB, makes
  "auto" fit by construction. Step two in one go.
- A settings test for 8, 16 and 64 GB machines (a pure table test, no database).
- An ADR records the rule.

**Size** 2–3 days. **Order:** weeks 2–4, any sbt lane. **Owner questions.**
- **Q81.1: warn only, or derive?** Recommended: derive `max-connections` and `work-mem` when they are "auto", warn
  when explicit values exceed the budget. A warning for a default the app itself chose is noise.
- **Q81.2: a machine budget (JVM, converter, Postgres)?** Recommended: not now. It needs the converter's measured
  peak (docling) first; open it as its own issue.

## 12. #76 PostgreSQL 19

**State.**
- The bundled runtime is `runtime/postgres/pixi.toml` with `postgresql = "18.*"`, `postgis = "3.6.*"`, conda-forge,
  for osx-arm64, linux-64 and linux-aarch64, and macOS ≥ 13.3.
- conda-forge now has **postgresql 19.0** on all three platforms (builds `_4` and `_5`, about three weeks old) and
  **postgis 3.7.0** builds from the same days. Whether those PostGIS builds link against PG 19 must be read from the
  solve: `pixi add postgresql=19.* postgis=3.7.*` and the lock's `depends`.
- CI builds the test cluster from the same pixi file (`next.yml:69-76`), so CI moves with the runtime.
- Backups use the bundled `pg_dump` (`util/data/infra/.../LiveArchives.scala:62`).

**Options for the live data.**
- **A. `pg_upgrade --link`.** Minutes, almost no extra disk. It needs both 18 and 19 binaries side by side, and the
  same PostGIS library version available in both, or PostGIS upgraded first in 18 (3.6 → 3.7 exists for 18). The
  rollback is the pre-upgrade backup, because `--link` makes the old cluster unusable once 19 starts.
- **B. Dump and restore with the app's own backup** (`pg_dump -Fc` from 18, `pg_restore` into 19). It takes the
  corpus size in extra disk and tens of minutes. It is the path the app already tests, it handles the PostGIS version
  jump naturally, and the old cluster stays untouched as the rollback.
- **C. Logical replication.** Not needed for a single-user local install.

**Design (recommended B).**
1. A pixi environment change, landed with the bundle and CI moving together.
2. `histmersion runtime upgrade-postgres`, a server or runtime operation run at start:
   - when the data directory's `PG_VERSION` is 18 and the binaries are 19, take a backup with the *previous* bundle's
     `pg_dump`;
   - keep the 18 binaries for one release under `runtime/pg-previous/` (about 40 MB);
   - `initdb` 19 into a new directory and restore;
   - run the data check (`scripts/dev/data-check.sh`: counts, checksums and the schema diff);
   - switch the directory, keeping the old one until the user deletes it.
3. **Rehearsal:** on a restored `*_test` copy on 55473. Record the method, time and disk use, as the issue asks.

**Size** 4–6 days. **Order:** not in the first six weeks; after #81, because the memory settings move with the
cluster. **Owner question Q76: `pg_upgrade` or dump/restore?** Recommended: dump/restore (B), with the old cluster
kept until deleted by hand. The live corpus is small enough for minutes, not hours (measure it in the rehearsal), and
B reuses the tested backup path.

## 13. #77 Windows bundles

**Needed pieces and their state.**
- **native-image on Windows:** GraalVM CE 25.6 ships `windows-x64`. Building needs MSVC, which the
  `windows-2025`/`windows-latest` runners have. Sloth and the relink kit are JVM and run unchanged. A pins line for
  `windows-x64` is needed.
- **PostgreSQL and PostGIS:** conda-forge has `postgresql` for `win-64`, 19.0 included. Add `win-64` to
  `pixi.toml` platforms and check that PostGIS solves on `win-64`.
- **The converter:** the heaviest part (Python with docling and models, about 1 GB). #101, a JVM OCR, would remove it
  (roadmap §10: spike #101 before #77).
- **Installer and service:** every kit script is bash (`install-common.sh`, `kit-common.sh`, `relink.sh`,
  `toolchain.sh`), and that is the bulk of the work. A per-user service, the equivalent of the LaunchAgent, is a
  Task Scheduler task "at logon" running the server, not a Windows Service, which would run as SYSTEM, away from the
  user's data directory.

**Design.** Phase 1:
- a zip plus `install.ps1`/`uninstall.ps1` (PowerShell 5.1, which every Windows has);
- the kit's bash helpers ported to PowerShell only where Windows runs them (install, start, relink);
- `smoke.ps1` on a clean `windows-2025` runner in `bundle.yml`'s matrix (`workflow_dispatch` and tags only).

Phase 2, at release: an MSI, through WiX, and code signing.

**Size** 15–25 days. **Order:** after #101's spike; optional until a release (owner, 2026-11-23). **Owner:** none
now. Q77 at release: buy a Windows code-signing certificate, or ship unsigned with SmartScreen warnings? Recommended:
unsigned until there are users.

## 14. #99 Accounts and sign-in

**State on next.**
- The access model is built: trusted, authenticated and refused networks, proxy networks, Host and Origin checks
  (`reference.conf:1220-1258`).
- One shared `auth.api-key` acts as `trusted-as = "owner"`.
- Roles are permission lists (`people.roles`).
- `ui_seen` has no user column (`V109__schema.sql:2277`).

**Design (accounts first, OIDC later).**
- **Storage:** `accounts(id, name, role, created_at, disabled_at)` and `account_credentials(account_id,
  password_hash, updated_at)`. Hash with **PBKDF2-HMAC-SHA256 at 600,000 iterations** from the JDK
  (`javax.crypto`), which needs no dependency and no native-image metadata, and is acceptable under NIST SP 800-63B
  and OWASP. Argon2id would mean BouncyCastle in the image (Q99.1).
- **Sessions:** server-side. `sessions(id_hash, account_id, created_at, last_seen_at, expires_at)`. The cookie is
  `__Host-hm-session`: HttpOnly, Secure, SameSite=Lax, a random 256-bit token whose SHA-256 is stored. There is an
  idle timeout and an absolute timeout, and rotation on sign-in. CSRF is covered by the existing Origin check plus
  SameSite.
- **CLI and MCP:** per-account API tokens, sent as `Authorization: Bearer` (RFC 6750). The token is hashed in the
  same way, can be named and revoked, and replaces the single `api-key`.
- **The single-person rule:** a trusted network still acts as the owner with no sign-in. Accounts matter only on
  authenticated networks and in an "institutional" profile with no trusted networks. That profile is a start-up check
  that refuses a trusted network.
- **Per-user state:** an `account_id` column on `ui_seen`, bookmarks, notes and read marks. The migration backfills
  the owner's account.
- **Agents** run as the account that started them, with the role's permissions as the cap (G114).
- **Tests:** the generated operation × principal matrix (G70), requirement-tagged ASVS L2 tests, and a threat-model
  ADR.
- **Later (OIDC):** authorization code with PKCE, mapping `sub` and issuer to an account.

**Size** 15–25 days. **Order:** after week 12. **Owner questions.**
- **Q99.1: PBKDF2 (JDK) or Argon2id (BouncyCastle)?** Recommended: PBKDF2-SHA256 at 600k.
- **Q99.2: session lifetime.** Recommended: 12 h idle, 30 days absolute, "remember me" off.
- **Q99.3: does Tailscale identity map to accounts in phase 1?** Recommended: no, later, through `tailscale whois`
  on the peer address.

## 15. #103 Use an existing PostgreSQL

**State.**
- `runtime.enabled` is false by default, and the bundle sets it. With it off, the server already connects to
  `db.url` and starts no cluster.
- What is missing:
  - `db.password` is a plain string (`reference.conf:41`), not a secret reference;
  - `pg_dump` comes from the bundle's tool directory, and **must be at least as new as the server's major
    version**, so an external 19 server breaks an 18 bundle's backups;
  - `V109__schema.sql:59,72,85` runs `CREATE EXTENSION postgis`, which on a server where the app is not superuser
    needs the extension created beforehand. `pg_trgm` and `btree_gist` are trusted extensions since PG 13; PostGIS
    is not.

**Design.**
- `db.password` accepts a secret reference (`value:`, `env:`, `vault:`), the same syntax plugins use.
- A start-up preflight in the database area runs before Flyway and reports each failure as a typed problem:
  - the server version is at least 16;
  - the `postgis`, `pg_trgm` and `btree_gist` extensions exist or can be created;
  - the role owns the schema.
- Backups check `pg_dump --version` against `server_version_num`. When the tool is older, they report a problem
  naming the fix ("set `backups.pg-dump` to a pg_dump ≥ 19").
- The settings page shows "database: external (host)" or "bundled".
- **CI:** one job runs the DB suites against a `postgis/postgis:18-3.6` service container instead of the pixi
  cluster. This also answers "existing PostgreSQL" for #110.

**Size** 4–6 days. **Order:** first of the remote-deployment trio. **Owner:** none.

## 16. #108 S3-compatible storage

**State.**
- `util.storage.Files` (`modules/util/storage/infra/.../Files.scala:23-48`) is the one gate.
- But its trait exposes local-file concepts: `path(key): Root` (22 main call sites hand a local path to a process,
  such as the converter or `pg_dump`), `directory`, `executable`, `reserve`, `touch`.

**Design.** Split the trait:
- `Blobs`: `read`, `readRange`, `write`, `writeStreaming`, `writeChunks`, `stat`, `list`, `listed`, `delete`, `move`
  (copy and delete on S3), `exists`, `sha256`.
- `Files extends Blobs` with the local-only members.
- Stores that hold user data use `Blobs`: originals, figures, thumbnails, caches.
- A `S3Blobs` implementation goes over the existing `Http` client with AWS SigV4. That is about 200 lines of pure
  signing code, and avoids the AWS SDK (reflection, netty, large native-image metadata). Path-style addressing is
  for MinIO and R2.
- A local-path consumer, such as the converter reading an original, gets `Blobs.materialize(key): Files^ ?=> Root`,
  which copies to a temporary local file on S3 and is free locally.
- The `util.storage` contract suite runs against `InMemory`, local and MinIO (service container in CI).
- Backups stay local and are then uploaded as one blob.

**Size** 6–10 days. **Order:** after #103. **Owner:** Q108: build it now, or wait for a real remote-deployment
need? The issue says "maybe". Recommended: wait. Do the `Blobs`/`Files` split only (2 days) when #110 starts, because
it makes the dependency explicit at no cost.

## 17. #110 Docker images

**Design.**
- **`histmersion-server` image:** `debian:stable-slim` plus the Linux native binary from the `native` job's
  artifact, built in `bundle.yml`. The page, the seeds and the kit come from the bundle tree. It runs as a non-root
  user, with `/data` as a volume. Configuration comes from `HISTMERSION_*` variables, with secrets through `env:`
  references.
- **`histmersion-converter` image:** the converter's Python environment as its own image (about 1–1.5 GB), so the
  server image stays at about 100 MB.
- **`compose.yaml`:** server, converter and `postgis/postgis:18-3.6` with a named volume. It uses #103's external
  mode, so no `runtime.enabled`, and a health check on `/api/health`.
- **CI:** `bundle.yml` builds the images, runs `docker compose up -d`, runs `smoke.sh` against it, restarts the
  containers, checks that the data survived, and pushes to `ghcr.io/histmersion/*` on tags only.
- The repository already has `docs/Dockerfile` for the docs site. Name the new files `deploy/docker/*` to avoid
  confusion.

**Size** 4–6 days. **Order:** after #103 (and the `Blobs` split, if #108 is in). **Owner:** none.

## 18. #109 OpenTelemetry with a lean local viewer

**State.** The structured log (`reference.conf:103-120`, a table and rolling files with correlation ids) is the record
of what happens.

**Design.** Export, not a second logging path.
- An `OtlpExport` log consumer turns structured events into OTLP **JSON over HTTP** (`/v1/traces`, `/v1/logs`),
  sent through the existing `Http` client.
- No OpenTelemetry SDK: the SDK and its exporters add a sizeable dependency and native-image surface for what is a
  JSON mapping. Trace id = correlation id (16 bytes, hex), and span id = the event's id.
- Requests, jobs and agent runs already have start and end events, so they become spans with parents.
- With `otel.endpoint = ""`, the consumer is not registered: nothing is exported, and no cost.
- **Viewer** (Q109). The candidates are single-binary and need no Grafana or Kibana:
  - **otel-desktop-viewer** (Apache-2.0; one binary with embedded DuckDB, made for "my machine");
  - **Jaeger v2** (Apache-2.0; one binary with an in-memory or Badger store, traces only);
  - **OpenObserve** (AGPL-3.0; one binary covering logs, metrics and traces, heavier).

**Size** 6–10 days. **Order:** after week 12. **Owner question Q109: which viewer?** Recommended:
otel-desktop-viewer for the documented local setup. The export is standard OTLP, so any backend works.

## 19. #105 Outgoing HTTP through a proxy

**State.**
- One builder: `Http.open` builds `java.net.http.HttpClient.newBuilder()` (`util/http/transport/Http.scala:43-47`).
- Plugins get HTTP through the SPI's client (G120), so they cannot open their own connection without breaking the
  plugin rules.
- `Pinned` (`Http.scala:48`, the address pinning against DNS rebinding) resolves hosts itself. A proxy changes who
  resolves.

**Design.**
- `http.proxy { url = "", no-proxy = [], per-host { "api.example.org" = "socks5://…" } }`.
- The builder sets `.proxy(ProxySelector)` with a selector built from that config: a per-host override first, then
  the default, with `no-proxy` going direct.
- With a proxy set, address pinning applies to the proxy's address, and the destination's resolution is the proxy's.
  An ADR records this.
- SOCKS: `java.net.http` supports HTTP CONNECT proxies only, not SOCKS. SOCKS would need a different transport.
  Recommended: HTTP(S) proxies only, and document VPNs and SOCKS through a local HTTP-to-SOCKS bridge, or the OS-level
  VPN.
- **Test:** a recording proxy fixture in `util-http-fixtures` (a tiny CONNECT proxy on port 0). The suite proves
  that every request goes through it and that a per-host override takes only its host.
- **The plugin proof:** `plugin-testkit` runs a fixture plugin's request and asserts that it passed through the
  proxy.

**Size** 3–5 days (SOCKS excluded). **Order:** any time after week 6. **Owner:** Q105: is HTTP CONNECT only enough,
or is SOCKS required? Recommended: HTTP CONNECT only.

## 20. #104 Evaluate a desktop wrapper

**Options.**

| option | size | how it fits | notes |
|---|---|---|---|
| Tauri 2 | about 3–10 MB plus the server | the system webview (WKWebView, WebView2, WebKitGTK); a Rust shell that supervises the native server as a sidecar | signing and notarisation through its bundler; WebKitGTK version drift on Linux |
| Electron | 100 MB or more | its own Chromium | heavy, and a second runtime to patch |
| Wails / Neutralino | small | Go or C++ shells | less ecosystem for tray, updates and signing |
| **no wrapper: an installable web app (PWA) and the existing service** | 0 | `manifest.webmanifest` plus icons; Chrome, Edge and Safari 17+ "Add to Dock" give a standalone window; the LaunchAgent and systemd unit already auto-start the server | no tray icon and no auto-update; updates stay with the bundle installer |

**Recommendation.** An ADR that says "no wrapper before a release; add a web manifest now (0.5 day)". Revisit Tauri
when Windows (#77) ships, because that is where a tray and installer integration matter most. **Size** 2–3 days for
the ADR (with a 1-day Tauri sidecar prototype on macOS). **Owner question Q104:** accept "PWA now, Tauri reconsidered
with Windows"? Recommended: yes.

## 21. #82 Local models (llama-server or Laya)

**State.** The `ai-local` plugin (`plugins/ai-http`) speaks OpenAI-compatible `/v1`. It is tested only against a
scripted server (`ProviderRequestsSuite.scala:170-220`).

**Finding on Laya.** What is published under that name is a small Apache-2.0 *decision model* with a demo runner, not
a general inference server for the extractor's role. Its server's licence could not be confirmed. `llama-server`
(llama.cpp, MIT; one binary; Metal, CUDA, Vulkan; GGUF) fits the issue's "lean server" and the existing `/v1` client.

**Design (M1).**
- A live suite tagged `local-model`, skipped with a visible reason when `HISTMERSION_LOCAL_MODEL_URL` is unset, runs
  the extractor role over a fixed set of about 30 sources with gold quotes.
- It records the quote-check pass rate, time and peak RSS per source, and compares them with the current provider's
  recorded run (#48's tooling if landed).
- Models to try: Qwen3-8B Q4_K_M, and a 14B Q4 if 32 GB or more is free. The memory rule (§13 of the roadmap) means
  this runs only when free RAM exceeds the model plus the server.
- An ADR records the result and the decision.

**Size** 3–4 days plus the owner's machine time. **Owner question Q82:** llama.cpp's server, or Laya? Recommended:
`llama-server`, and drop Laya unless the owner meant a different project.

## 22. CI after the cut-over

### 22.1 What runs today (next, PR #719, run `51375620789` and integrity `51375620883`)

| job | minutes | required | what dominates |
|---|---:|---|---|
| `format` | 1.2–1.7 | yes | — |
| `build (server suites)` | 28–38 | yes, through `build` | about 24 min compile and verify, then 4 min of tests |
| `build (others suites)` | 33–44 | yes, through `build` | about 30 min compile and verify, then 6 min of tests |
| `build-canaries` | 19–27 | yes | each canary is its own compile |
| `browser` | 11–17 | no | 10 min of `fullLinkJS` and server class path, i.e. compile |
| `native` | 28–53 | no | compile 19, Sloth 8.5, two images 23 |
| `integrity-base-rules` ×3 | 18 / 36–42 / 37–51 | yes | the same suites again, under the base's enforcement |
| `integrity-signatures`, `-base-canaries` | under 1 | yes | — |
| `remote-cache` (push to next) | 12–19 | — | `Test/compile` from scratch |

Wall time to a green PR: **45–55 min**. Thirteen jobs per pull request. The free plan's 20 concurrent Linux jobs
means a second PR in flight queues.

### 22.2 Why compile is not cached

A PR whose only change was `.jvmopts` (`51321137614`) recompiled `nonempty`, `newtype`, `kernel-verified`, and every
other project. Hypotheses, most likely first. All are diagnosable without changing behaviour.

1. **The version is in the key.** sbt-kubuszok derives `version` from `git describe` (and falls back to a SHA, as the
   log's `fatal: No names found` shows). Every commit has a new version. `PluginRepository.scala:209` writes
   `plugin-api / version` into a generated resource, and if inter-project class paths are jars with
   version-dependent names or manifests, every downstream compile key changes.
2. **`-Dhistmersion.verify.fresh=true`** (`scripts/enforcement/suites.sh:16`) is set by the shards but not by the
   uploader (`remote-cache.yml:31`). If it reaches a setting that feeds compile, the shards and the uploader never
   share keys.
3. **The uploader runs a different task set** (`Test/compile`) from the shards (`testOnly` with verification and
   generators), so generated sources such as `Verification.scala:262` or `Stylesheet.scala:120` may differ.
4. A generator writes non-deterministic content: timestamps, absolute paths, unordered sets.

**Diagnosis (half a day, no code change).** On a branch, run the same commit twice through a `workflow_dispatch`
copy of the build job. The second run must say `0 compiling`. If it does not, sbt 2's cache debug output (the
action-cache key inputs per task) diffed between the two runs names the input that changed. Then repeat with a commit
that changes only a doc file.

### 22.3 Which jobs retire at the cut-over

Most of this is already decided in `rewrite/m12/plan.md` §0 and `runbook.md` §7.1:
- **Retire:** master's `ci.yml` (`converter`, `build`, `lint`, `test`, `shards`, `native` on demand, `scripts`,
  `browser`, `browser-shards`, `budgets`) and master's `bundle.yml`. They are replaced by next's `next.yml`, renamed
  `ci.yml`, and next's bundle workflow (M11 S6/S10).
- **Retire with #626:** every step that compares with master. This covers the replay fixture database step in
  `browser` (`next.yml:215-229`) and the server's 22 MiB `src/test/resources/oracle/` suites. That shortens
  `build (server suites)` test time.
- **Stay:** `format`, `build` (shards), `build-canaries`, `native`, `browser`, the integrity workflow, `remote-cache`
  (re-pointed at `master` if `next` retires).
- **Add:** `bundle.yml` (dispatch and tags), `publish.yml` (#80, later), `crema` (dispatch, #136).

### 22.4 Expected CI time and the fastest path to < 20 minutes

Ordered by gain per day. Each item is an enforcement-path change the owner signs.

| # | change | gain | size |
|---|---|---|---|
| 1 | **Make compile hit the remote cache** (§22.2): a fixed non-release version (`0.0.0-SNAPSHOT` unless `HISTMERSION_RELEASE`), the same JVM system properties in the uploader and the shards, and the uploader running what the PRs run (`Test/compile`, `web/fullLinkJS`, the verification tasks) | build shards 33–44 → about 10–12 min; browser 12 → about 4; native's compile 19 → about 3 | 1–2 days |
| 2 | **Integrity short-circuit:** when `git diff base..head` touches no enforcement path (the list `integrity.sh` already holds), the base's enforcement equals the head's, and `ci.yml`'s `build` proves exactly what `integrity-base-rules` would. `integrity-base-rules` then reports success after the path check (trusted base code, no PR code run). For an enforcement change it runs as today. | takes a 36–51 min duplicate off most PRs; frees 3 runners | 1 day |
| 3 | **Native off the PR critical path:** `merge_group` and `push` always; PR on a path filter or a label (§4) | frees a runner for 30–50 min per PR; the merge queue still blocks a native break | 0.25 day |
| 4 | **Cacheable canaries:** each canary is a cached sbt task keyed on its rule's sources and its fixture | `build-canaries` 19–27 → about 3–5 min when no rule changed | 1–2 days |
| 5 | **Shard by the server parts** (after the split, `server-modules.md`): a 4-way matrix (util to automation, catalogue and media, library and research, data and root plus the others), each running `<part>/test` for its own parts | each shard compiles only its closure; tests about 3 min | 0.5 day after the split |

**Expected after 1–3:** format 1.5; build shards about 12 (cache-hit compile 3–4, M-VERIFY cached, tests 4–7);
canaries about 20 until item 4 lands; browser about 5; integrity about 1 (short-circuited); native on the queue only.
**PR feedback is then about 20 minutes, bounded by `build-canaries`. With item 4 it is about 12–14 minutes.** The
merge queue adds native's 30–40 minutes to landing time, not to feedback time.

The fastest path to under 20 minutes is **items 1, 2 and 4, in that order**. Item 3 is a quarter-day and frees
runners at once.

**Owner questions for CI.**
- **QCI.1:** may `integrity-base-rules` pass by path check when no enforcement path changed (item 2)? Recommended:
  yes, with a canary PR that touches an enforcement path and must run the full job.
- **QCI.2:** may non-release builds use a fixed version, with git-describe only for a tag build (item 1)?
  Recommended: yes.
- **QCI.3:** larger paid runners? Recommended: no. Items 1–4 make them unnecessary, and the public repository's free
  standard runners (4 vCPU, 16 GB) fit a 4 GB-heap build after the server split.

## 23. Implementation order

| order | items | lane | needs the owner |
|---|---|---|---|
| 1 | §22.2 cache diagnosis; #9 flags; #120 fixture and bump checklist; #137 upstream check | lane D (no JVM) and a CI dispatch run | — |
| 2 | §22.4 item 1 (cache), item 3 (native trigger), #69 metadata and version | enforcement pull request | signature; QCI.2, Q70 |
| 3 | §22.4 item 2 (integrity short-circuit), #70 canary, #111 stale check | enforcement pull request and lane D | signature; QCI.1 |
| 4 | §22.4 item 4 (cacheable canaries); item 5 after the server split | enforcement pull request | signature |
| 5 | #51 docs to ADRs (week 4) | lane D | ADR wording batches (Q51) |
| 6 | #81 Postgres budget | an sbt lane, weeks 2–4 | Q81.1 |
| 7 | #136 Crema job and ADR (week 5 or later) | lane D plus a CI dispatch run | — |
| 8 | #52 preparation (week 6), then the owner's session | lane D, then the owner | Q52.1–Q52.4 |
| 9 | #70 smoke (with M11 S7), #120 close | — | — |
| 10 | #105 proxy; #103 external PostgreSQL; #110 Docker (and the `Blobs` split) | sbt lanes after week 12 | Q105, Q108 |
| 11 | #76 PostgreSQL 19 (rehearsed); #109 OTEL; #82 local model trial | sbt lanes | Q76, Q109, Q82 |
| 12 | #99 accounts | sbt lane, 3–5 weeks | Q99.1–Q99.3 |
| 13 | #104 ADR (PWA now); #77 Windows after #101; #80 snapshots when the SPI opens; #86 at the first release | — | Q104, Q80.1–2, Q77 |

## 24. Decisions needed (crisp list)

| id | question | recommended |
|---|---|---|
| QCI.1 | integrity base-rules passes by path check when no enforcement path changed | yes, with a canary |
| QCI.2 | fixed version for non-release builds | yes |
| QCI.3 | paid larger runners | no |
| Q70 | native job: merge queue and push always, PR by path or label | yes |
| Q51 | ADR wording approved per batch | yes, one batch per theme |
| Q52.1 | when to purge | first quiet week after fix-forward, no open stacks |
| Q52.2 | re-signing key | a dedicated software SSH key on the owner's account, kept registered |
| Q52.3 | purge at all, for about 40 MiB | yes (also removes the research documents) |
| Q52.4 | 300+ stale branches | archive in a verified bundle, delete on GitHub |
| Q80.1 | when to create the Central token and GPG subkey | when the first external plugin author appears |
| Q80.2 | one key for artifacts and commits | no, two keys |
| Q81.1 | warn or derive | derive "auto" values (max-connections from the pools, work-mem from the budget); warn on explicit overshoot |
| Q81.2 | machine-wide budget | later, its own issue |
| Q76 | upgrade method | dump and restore, old cluster kept |
| Q77 | Windows code signing | unsigned until users exist |
| Q99.1 | password hash | PBKDF2-SHA256 at 600k (JDK) |
| Q99.2 | session lifetime | 12 h idle, 30 d absolute |
| Q99.3 | Tailscale identity in phase 1 | no |
| Q105 | SOCKS | HTTP CONNECT only |
| Q108 | S3 now | no; the `Blobs` split only, with #110 |
| Q109 | local viewer | otel-desktop-viewer |
| Q104 | desktop wrapper | PWA manifest now, Tauri reconsidered with Windows |
| Q82 | local server | llama.cpp `llama-server`; Laya dropped |

## Sources (web)

- conda-forge PostgreSQL files: <https://anaconda.org/conda-forge/postgresql/files>; PostGIS:
  <https://anaconda.org/conda-forge/postgis/files>
- oracle/graal issues cited in §6 (searched with `gh search issues --repo oracle/graal`).
- Laya search: <https://huggingface.co/AXERA-TECH/Laya>, <https://hyper.ai/en/stories/45a03e4068a2825d4ef86c7ca5fc4b41>
