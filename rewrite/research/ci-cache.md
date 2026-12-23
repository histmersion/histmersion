# Research: why CI compiles everything despite the remote cache

Follows `build-platform.md` §22.2 (branch `research-build-platform`), which listed four hypotheses. This note settles
them from the CI logs and the build definition, without running sbt.

## 1. Answer

**Root cause (high confidence): the version is a commit SHA, and it reaches almost every compile key.**

sbt-kubuszok turns on sbt-git versioning with `git describe`. CI checks out with `fetch-depth: 1` and no tags, so
describe fails and sbt-git falls back to `<head sha>-SNAPSHOT`. Every commit, and every PR merge ref, gets a new
version. The version then enters compile inputs in two ways:

1. **The rules plugin option.** Every part with `rulesPlugin = true` (the default, `newtype` and `nonempty` among
   them) compiles with
   `-Xplugin:<path of enforcement-rules packageBin>` and `-P:histmersion:rules=<hash of that jar>`
   (`project/enforcement/HistmersionBuild.scala:55-58`, used at `:80-81`). The jar is named
   `enforcement-rules_3-<version>.jar`, and its manifest carries `Implementation-Version`/`Specification-Version`, so
   both the path string and the hash change on every commit. `scalacOptions` is a compile input, so every such part
   misses.
2. **Inter-project class paths.** sbt 2 exports jars; a dependency's jar is `<part>_3-<version>.jar` with the version in
   its manifest. Every downstream compile key changes even when the upstream classes are byte-identical.

A third, smaller one: `PluginRepository.scala:209` writes `plugin-api / version` into the CLI's
`plugin-templates/build.txt` resource, which reaches the CLI's jar and everything that puts it on a class path.

**Secondary (medium confidence): an environment-dependent test resource.** `TestDatabase.scala:22-27` writes
`HISTMERSION_TEST_DB_URL` into `histmersion/test-database.tsv` in each DB part's test resources. The shards set it
(`jdbc:postgresql://127.0.0.1:55432/histmersion_test`, from `scripts/dev/test_db.py:70`); the uploader does not, so
it writes an empty file. Through `TestDatabase.sharedWith` (`Test / internalDependencyClasspath ++= Test /
exportedProducts`, `PartExtras.scala:121-133`) that test jar is on the `Test/compile` class path of about ten infra
parts and `server`, so their test compiles can never match the uploader's even with a fixed version.

**Ruled out:**

- `-Dhistmersion.verify.fresh` (§22.2 hypothesis 2): read only inside `verify` (`Verification.scala:310`), which is
  `Def.uncached`. It is not an input of any cached task.
- Different task sets (hypothesis 3): the uploader's `Test/compile` produces the same `compile`/`packageBin` keys the
  shards' `testOnly` needs. The uploader recompiles from scratch too (below), so the task set is not what misses.
- Generator nondeterminism (hypothesis 4): `Stylesheet`, `MigrationIndex` and `AgentDefinitionIndex` write sorted,
  path-free content. Nothing found that writes timestamps or absolute paths into a compile input.
- JDK or paths: every job runs temurin 25.0.5.1 from setup-scala at `/home/runner/work/histmersion/histmersion`.

## 2. Evidence

**The remote cache works where the version does not reach.** Upload runs `51387137805` (next at `3f4312d4db`) and
`51351522369` (next at `dc2065c47b`, the previous push; the five commits between change no `modules/newtype`,
`project/` or `build.sbt` file):

```
[info] [newtype] compiling 6 Scala sources to .../scala-3.10.2-RC2/newtype/classes ...
[info] [nonempty] compiling 1 Scala source to .../scala-3.10.2-RC2/nonempty/classes ...
[success] elapsed time: 762 s (0:12:42.0), cache 80%, 1481 remote cache hits, 2 disk cache hits, 366 onsite tasks
```

Both uploads compile the same 154 projects (283 `compiling` lines each). Neither compiles `enforcement-rules` nor
`stainless-library`: the two projects without the rules plugin and without an inter-project dependency. Those are
served from BuildBuddy. Every project that has either input is compiled again.

PR shards of run `51375620789` (the same tree, checked out as merge ref `73e007c1`) and of the `.jvmopts`-only PR
`51321137614`: 566 `compiling` lines over the two shards, the same 154 projects, again without `enforcement-rules` or
`stainless-library`:

```
[success] elapsed time: 239 s ..., cache 80%, 1473 remote cache hits, 711 disk cache hits, 520 onsite tasks
[success] elapsed time: 422 s ..., cache 69%, 1473 remote cache hits, 710 disk cache hits, 936 onsite tasks
```

**The version is the SHA.** Every sbt log has `[error] fatal: No names found, cannot describe anything.` after load.
The class paths name it:

```
${OUT}/jvm/scala-3.10.2-RC2/server/server_3-73e007c180aed7b5142a4db26dd751f3888e71f8-SNAPSHOT.jar      (PR merge ref)
automation-config_3-3f4312d4db0cb910925ff692b74344d529478774-SNAPSHOT.jar                              (head)
```

Where it comes from: `sbt-kubuszok` 0.2.7 `KubuszokPlugin.projectSettings` (`git.useGitDescribe := true`,
`git.uncommittedSignifier := Some("SNAPSHOT")`, `git.gitUncommittedChanges := gitCurrentTags.isEmpty`) over sbt-git
3.0.0 `versionWithGit`/`versionProjectWithGit`: `makeVersion(override, release, described, commitVersion)`, where
`commitVersion` is `formattedShaVersion` = `<sha>-SNAPSHOT`. The checkouts use `fetch-depth: 1`, `fetch-tags: false`.

sbt 2's caching guide treats a cached task as a pure function of its inputs (settings such as `name` and `version`,
files as `HashedVirtualFileRef`: path plus SHA-256), and warns that absolute paths and timestamps break hermeticity.
A version in a jar name and manifest is that case.

## 3. The fix

1. **A constant version for every untagged build** (`project/enforcement/HistmersionBuild.scala`,
   `cacheStableVersion`, on root and every part): `version` is `0.0.0-SNAPSHOT` unless HEAD carries a tag, in which
   case sbt-git's release version stays. This fixes the jar names, manifests, the rules plugin option's path and hash,
   and the CLI's `build.txt` at once. It is §22.4 item 1's first half and QCI.2's recommendation (a tag instead of a
   `HISTMERSION_RELEASE` variable: the release is the tag, and CI's shallow checkouts never see one).
2. **The uploader writes the shards' test resource** (`.github/workflows/remote-cache.yml`):
   `HISTMERSION_TEST_DB_URL` set to the value `test_db.py` prints for port 55432. The uploader needs no database; only
   the generated resource must match.

Both are enforcement paths (`.github/enforcement/paths`: `project/`, `.github/workflows/`): one commit, its own PR
under the owner's signature. This note is not.

Not changed: the absolute path in `-Xplugin:` stays. It is the same on every GitHub runner for this repository, so it
does not split CI keys; it only keeps a local machine's keys apart from CI's (local runs read the remote cache through
`HISTMERSION_REMOTE_CACHE_LOCAL`, so a follow-up could pass the jar through `${OUT}`-relative refs or put only the hash
in the option).

## 4. Verification on CI

1. After the fix lands on `next`, the first `remote-cache` upload still compiles everything (nothing under the new
   keys yet). The **second** upload (the next push) must compile only the parts whose sources changed: compare its
   `[<part>] compiling` lines with `git diff --stat` of the two commits; `newtype` and `nonempty` must not appear, and
   the `onsite tasks` count must drop from about 366 to the changed parts' tasks.
2. The next PR's shards, based on a `next` that has been uploaded: `grep -c '] compiling'` over both shards falls from
   566 to roughly the changed parts and their dependents; the sbt log shows no `_3-<sha>-SNAPSHOT.jar`, only
   `_3-0.0.0-SNAPSHOT.jar`.
3. The DB infra parts' and `server`'s `Test/compile` must also be served in the shards; if they alone still compile,
   diff the `test-database.tsv` the two jobs write (the secondary cause).
4. If a part still compiles with unchanged sources, the remaining input differs; sbt 2's `--debug` output for that
   part's `compileIncremental` in the uploader and the PR names it.

Expected time: the shards' compile phase (about 22–28 of the 28–37 minutes in `51375620789`) falls to a few minutes
for a PR that touches few parts.
