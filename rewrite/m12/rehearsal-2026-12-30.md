# M12 installer rehearsal of 2026-12-30 (T1's first run, the macOS installer beside the live install)

The first end-to-end run of the local release (T1, `scripts/bundle/release-local.sh`) and of the macOS installer on
the owner's Mac, as the owner decided: install into a scratch home beside the live install under a
`com.histmersion.test.*` LaunchAgent label, check health, the bundled PostgreSQL's supervision, the relink kit with
the owner's plugins and the smoke test, then uninstall. The live install, its LaunchAgent (`com.histmersion.server`),
`~/Applications/Histmersion`, `~/.config/histmersion` and the live data directory were only read: `launchctl print`,
`/api/health`, checksums of the plists and the settings file and a listing digest of the install and LaunchAgents,
taken before and after, are identical (same pid 96855). Evidence is in `$CHECKOUT/.claude/notes/m12/installer-20261230/`
(git-excluded).

## 1. What was run

| thing | value |
|---|---|
| checkout | branch `m12-installer` from next `75ac76d7fe`; the fixes of §3 on top |
| release | `release-local.sh <ref> --pg … --converter … --lock .claude/notes/native-build.lock` (the queue's native lock held for the whole run), `HISTMERSION_NATIVE_HOST=owner-mac`, GraalVM 25.6.5.1, Sloth `c721b401ae`, sbt at 4 GB, the 16 GB builder heap |
| runs | 1: `75ac76d7fe`, stopped at assemble (D1); 2: `534104bf4e` built (17 min); 3: `2d764933f3` built (23 min); 4: `0450110cda` refused at collect (HEAD amended during the build: the guard works); 5: **`52d0a06dab`** built in 20 min, the candidate of §2 |
| archives of run 5 | `histmersion-52d0a06dab-macos-arm64.tar.gz` (1.4 GB) `6bbdbd9d2019de90…`, `…-jvm.tar.gz` (1.4 GB) `67375cb481e5cafa…`; `SHA256SUMS` verified |
| images | server 165–167 s, CLI 59–61 s; builder peak RSS 13.0–13.7 GiB (server), 4.6–4.8 GiB (CLI); free memory stayed at 86–92 % |
| runtimes | PostgreSQL (pixi) 42 s, converter (uv, docling models) 125 s, built once in run 1 and passed to the later runs |

## 2. Checks and results

| check | how | result |
|---|---|---|
| self-checks | both native binaries `--self-check` under `env -i` and a scratch `HOME` | pass; the CLI's now covers the plugin templates (D3) |
| install, fresh cluster | `macos-rehearsal.py stage <native> ~/Histmersion-rehearsal-<n> histmersion_test --label com.histmersion.test.<n> --fresh-cluster` | pass in 44–67 s; scratch ports for HTTP, PostgreSQL and the converter in the plist; `plugin repo --m2` wrote the plugin repository into the scratch `~/.m2` (before D3 it failed, and it would have written the real one) |
| bundled PostgreSQL supervision | `macos-rehearsal.py correct-spans`, then `start` | `Initialised(<scratch>/data/pg)`, `Started(<port>, …)`, `Provisioned(Created)`, corrected 0 spans, `Stopped(Fast)`, no listener left (11–18 s); at the agent's start `Started`, `Provisioned(Present)`, migrations V109–V120 |
| LaunchAgent under the test label | `start --wait 300` (`launchctl bootstrap`), `status` | healthy in 6 s; `status` loaded and healthy |
| health | `/api/health`, the CLI's `health` and `about` with the scratch key; a wrong key | `{"status":"ok","db":"ok","schemaVersion":"120","converter":"ok"}` after D7; wrong key refused (exit 7, REST 403) |
| converter supervision | `lsof`, process tree | the scratch converter on its scratch port, a child of the scratch server; the live converter on 8100 untouched |
| owner's plugins | `plugin add com.histmersion:histmersion-plugin-{oabooks,scadu}_3:0.5.0 --repo <their ./repo>` | after D5: both installed (SHA-256 `b7fc9a6e…`, `273512a5…`) with scala-xml 2.4.0 and jsoup 1.22.2 resolved |
| grants | `plugin rebuild --check` | both `Unapproved` with the known digests `e13818c8…` and `eb1e1a38…`; `plugin approve` cannot approve them in a native install (O1), so the digests went into the scratch settings, as `handoff.py plugins --approve` does for the cut-over |
| native relink | `plugin rebuild` under the native lock, `HISTMERSION_SERVICE_LABEL` the test label | after D6: pre-flight, Sloth, native-image 183–204 s (peak 14.1 GiB), the new binary's self-check registers both, swap, `launchctl kickstart` of the **test** label, healthy; `histmersion plugins`: `oabooks: registered · source-fetcher:oapen, source-fetcher:doab`, `scadu: registered · …`; `plugin status`: native, relink, current |
| copy mode (runbook §8) | `stage` against a `*_test` database on 55473, `correct-spans`, `start`, `finish` | after D2: healthy in 2 s; the 55473 database used as an external one (no `data/pg`, the test cluster not supervised); converter on its scratch port |
| uninstall | `macos-rehearsal.py finish` | unloaded, uninstalled, cluster stopped, scratch home removed (10 s); afterwards no test label loaded, no listener on the scratch ports, no scratch process, no `~/Histmersion-rehearsal-*` |
| smoke, native | `scripts/bundle/smoke.sh <native> --mode native --plugin-jar <hello>` | **pass** in 236 s after D7 and D8: flag refusal, self-checks, migrations, key-only access, CLI, MCP `tools/list`, note and article, search, pages, OCR of a scanned page through the bundled converter, backup → write → restore, stop, `--correct-spans`, restart, `plugin add` hello, JVM mode with it, `rm` and rollback; live install unchanged |
| smoke, JVM | the same with `--mode jvm` on the jvm archive | **pass** in 232 s |
| GPG provenance | live: no `signing/` in the data directory, so provenance is off and the cut-over starts the binary directly; on: `scripts/bundle/tests/provenance-test.sh` (a real temporary keyring) | off path exercised by every start above; on path 39 passed, 0 failed |
| bundle script suites | `python3 -m unittest discover -s scripts/bundle/tests`, the shell suites | 196 tests OK (1 skipped) with `SLOTH_JAR` and the M11 S3 database provided (`test_relink_kit` needs both); launchagent-env 27, kit-scripts 68, relink 70, provenance 39, user-config 10 passed |

## 3. Problems found and fixed

| # | problem | fix |
|---|---|---|
| D1 | `release-local.sh` stopped at `assemble-native`: "platform POM has no managed dependencies". `server/pluginRepo` lists the shipped libraries as the platform POM's `<dependencies>`; `assemble.py` read only `<dependencyManagement>` | `534104bf4e`: the assembler reads the `<dependencies>` the producer writes; `test_release.py` (fixture in the producer's shape, a POM listing none refused) |
| D2 | T6's first `start` never answered: the scratch plist set `HISTMERSION_PG_PORT=55473`, the copy's port, so the server took the test cluster for its own bundled one and refused every start with `PortTakenByAnotherServer(55473)` (launchd restarting it every 10 s). It also set no converter port, so a scratch server would have supervised a converter on 8100, the live one's port | `95411198f4`: three distinct free scratch ports (live ports and 55473 refused); a copy on 55473 is an external database; `--fresh-cluster` installs against the bundled cluster on its scratch port; `finish` keeps the scratch home while its cluster's `postmaster.pid` remains. `test_installers.py` +4 |
| D3 | The installer's `histmersion plugin repo --m2` failed with "missing plugin templates": the image's metadata is traced from the CLI's `--self-check`, which never read the templates, so no native CLI could run `plugin repo/kinds/api-jar/new`. And the CLI took `~` from `user.home` (the account database), not `$HOME`: under a scratch `HOME` it would have written the real `~/.m2` | `d7bf5d221f`: the self-check requires the bundled templates; the entry point reads `$HOME`, falling back to `user.home`. `NativeCheckSuite` 3; proved with a native CLI built under the lock (`plugin kinds`, `plugin repo --m2` into a scratch home, the real `~/.m2` unchanged) |
| D4 | The macOS installer carries only a fixed list of the caller's variables into the plist, without `HISTMERSION_CONVERTER_PORT` (Linux carries every `HISTMERSION_*`) | `08ca78ab21`: carried; `launchagent-env-test.sh` +2 (the new check fails without the fix) |
| D5 | `plugin add` with Maven coordinates or an https URL failed on a fresh install ("curl exited 23"): curl writes into `<data>/plugins/.staging`, which only the local-jar path created | `512537a565`: the staging folder is created before any download; `PluginInstallSuite` +1 (a download that fails as curl does; red without the fix) |
| D6 | **Every plugin relink of the release failed** its new binary's self-check: `Missing(Install, db/migration/V118…V120)`. Releases and the queue's native build use the traced metadata; the relink kit carries only the committed `reachability-metadata.json`, which stopped at V117. A user's plugin install on a native release was refused (safely: the old binary stays) | `2d764933f3`: V118–V120 and the plugin templates recorded from the pinned-JDK trace; `native.py prepare` refuses traced metadata naming a module resource no committed metadata covers, so a migration without its entry fails the pre-push and nightly native builds. `test_native.py` +1 |
| D7 | `/api/health` always answered `converter: null` (master: `ok`, busy or the reason), so the smoke test, which waits for `converter: "ok"` with a bundled converter, could never pass | `52d0a06dab`: the supervisor's periodic probe answer is kept (`ConverterSupervisor.Latest`) and health reads it: `ok`, or `unreachable` with a degraded status; `null` where no converter is supervised. `InstanceControllersSuite` +1, `ConverterSupervisorSuite` +1 |
| D8 | Two stale smoke expectations: the keyless CLI check dropped only `HISTMERSION_TOKEN_FILE`, but next's CLI falls back to the `owner.key` beside its settings file; and `plugin add` now requires the plugin's POM, which `sbt package` does not write | `0aafceeccd`: the keyless check runs with neither token variable and its settings in an empty directory (refused, exit 2); smoke names a missing fixture POM, and the guide adds `plugin-fixtures-hello/makePom`. `test_smoke.py` +2 |

## 4. Open

| # | finding | recommendation |
|---|---|---|
| O1 | In a native install a newly added plugin is not in the running binary, so `histmersion plugin approve <id>` answers "the server has no plugin oabooks", while `plugin rebuild` refuses to link an unapproved plugin: the documented order (add, `plugins` shows the digest, approve, rebuild) cannot complete without editing `plugin-host.approved-grants.<id>` by hand. The cut-over is covered by `handoff.py plugins --approve` (12-29's F3) | the relink pre-flight prints each unapproved plugin's grants and digest, and a local `plugin approve <id>` (as `plugin add` is local) writes the digest into the settings file after showing the grants; or the server lists the data directory's unlinked plugins for approval |
| O2 | About shows `commit: unknown`: `Serving` passes `gitCommit = None` to `About.Build`; `release.json` and the kit's build record carry the commit | a build stamp resource from `build.sbt` (an enforcement PR) read into `About.Build` |
| O3 | The repository's `~/.claude/hooks/deny-text-polling.sh` resolves a relative `*.sh` in a command against the main checkout (master), so naming next's `scripts/bundle/smoke.sh` or `kit-common.sh` from a worktree is refused for master's loops; an absolute path to the worktree's script is scanned correctly | resolve relative script paths against the command's working directory |
| O4 | The CLI's `--self-check` fails under an unwritable `HOME` (`/var/empty`): it creates `~/.config/histmersion` before checking. No install path does this | none needed now |
| O5 | The real `~/.m2/repository/com/histmersion` was rewritten at 07:35:44 by another process on the machine (not this lane's commands, which checked it unchanged after each install) | — |

## 5. What this means for the cut-over

- T1 has had its first full run on the owner's Mac. With D1–D8 the release builds, installs under a test label,
  initialises, starts and stops its bundled PostgreSQL, relinks the owner's two plugins, passes both smoke runs and
  uninstalls without trace. The cut-over's candidate must be built from a `next` that carries these fixes: before
  them a native release could not be assembled (D1), and once assembled it could not relink a plugin (D6).
- The owner's oabooks and scadu 0.5.0 (plugin interface 25) register in next's native binary. When G1 moves the
  interface to 26 they need the rebuild of rehearsal-2026-12-29 §6.
- O1 does not block the cut-over (`handoff.py --approve` writes the digests), but every later plugin a user adds to
  a native install meets it.
