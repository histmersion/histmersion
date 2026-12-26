# M11 acceptance: Packaging

Plan: [plan.md](plan.md). Scope: every line of [inventory/packaging.md](../inventory/packaging.md) and the
packaging inputs to [migration §5](../migration.md#5-cut-over-and-rollback). Audit base `next-base` `9139487d72`,
master specification `origin/master` `f232071fa7`. A copied script, a planned check or a fixture executable is
not proof that an installed next bundle works.

## 1. Slice ledger

| slice | state | evidence still required |
|---|---|---|
| S0 plan and audit | met | source audit and complete inventory mapping below; no runtime parity claimed |
| S1 native payload stage | met locally; verification recorded in §3 | CI executes the suite after the coordinator lands the separate workflow commit |
| S2 native images/metadata/Sloth | JVM mechanics implemented; evidence in §8; native acceptance pending | native evidence comes from next's exact-head CI `native` job after the coordinator pushes this branch; record its URL, image identities and both self-check outputs; final M9 reachability remains pending |
| S3 kit/relink/JVM | notYet; native relink evidence **CI-proved** only | ordered portable kit, checksums/manifest, fake failure matrix, JVM startup, CI native swap/rollback |
| S2 native images/metadata/Sloth | notYet; native evidence **CI-proved** only | exact-head native job URLs, image identities, generated metadata, Sloth verification and self-check output |
| S3 kit/relink/JVM | local kit/resolver/JVM proof met (§5); native relink **CI-proved** only | native swap/rollback CI evidence and complete M9 plugin closure |
| S4 Maven repository/templates | notYet | next API/sources/platform/testkit artifacts; every kind built/tested/published by template check |
| S5 installers/signing/provenance | mechanics met locally; verification recorded in §7 | coordinator runs Linux CI and the guarded local macOS LaunchAgent rehearsal; full bundle integration follows S3/S4/S6 |
| S6 runtimes/complete assembly | mechanics implemented; release acceptance notYet (§8) | PostgreSQL cache access blocked locally; S2–S4 exact-head artifacts, CI relocation/offline proof and complete release archive/notices remain required |
| S4 Maven repository/templates | current SPI mechanics met locally; §4 | all eight current registries built/tested/published offline; M9 S5 runtime registry and final release composition remain pending |
| S5 installers/signing/provenance | notYet | isolated macOS/Linux install/config/env/uninstall cases and start-time signature verification |
| S5 installers/signing/provenance | mechanics met locally; verification recorded in §5 | coordinator runs Linux CI and the guarded local macOS LaunchAgent rehearsal; full bundle integration follows S3/S4/S6 |
| S6 runtimes/complete assembly | notYet | complete validated bundle, PostgreSQL/PostGIS relocation, offline converter, generated notices |
| S7 smoke beside the live install | JVM mode met locally beside the live install (§9); native mode **CI-proved** only, pending | the same `smoke.sh --mode native` (and `--native-relink`) over CI's complete bundle; the agent probe and Postgres first start wait for M9 and the supervision gap of §9 |
| S8 generated references | notYet | registry coverage/determinism/stale-page tests and current generated pages |
| S9 docs site | site/audit built; release closure pending | strict rendered-target checker and full master accounting in §7; S8 generated references, final M9 examples, S3–S7 release commands and M10 screenshots remain |
| S8 generated references | met locally against landed catalogues; §7 | regenerate against M9's completed registry, as plan §2 requires |
| S9 docs site | notYet | strict link/anchor build, full page inventory, M10 screenshots and current examples |
| S10 tooling/CI/handoff | tooling and handoff implemented; final release closure notYet | local evidence in §5; S8 generators, S6 complete bundle, exact-head CI/platform evidence and the M12 rehearsal record remain open |
| S9 docs site | site/audit built; release closure pending | strict rendered-target checker and full master accounting in §5; S8 generated references, final M9 examples, S3–S7 release commands and M10 screenshots remain |
| S10 tooling/CI/handoff | notYet | recipes, required jobs, inventory closure and reproducible M12 rehearsal inputs |

## 2. Inventory ledger

Every checkbox in the source inventory has a row. A partial row names what remains; it is not ticked on the basis
of S1 alone. Slices can start as listed in plan §2; final M9-dependent evidence remains notYet until recorded.

### 2.1 Native images and JDK

| inventory row | owner | state and acceptance proof |
|---|---|---|
| both binaries from Runtime classpath; generated per-module reachability metadata; no legacy split files | S2 | JVM mechanics: retain Runtime jar exports, validate the four consolidated module files and their packaged bytes, refuse legacy files recursively; image and pinned-agent evidence recorded separately in §8 |
| GraalVM CE 25.6, coordinated `.sdkmanrc`/URL/SHA-256 pins, full #120 validation | S2 | notYet; verify actual pinned JDK/release before CI build; #120 not closed by this plan |
| Sloth pre-3.8 lazy vals, verified by `SlothVerify.java` | S2/S3 | JVM cache, patch/verification failure and source/order laws in §8; image/relink execution **CI-proved** only |
| `--self-check`, JDK tzdb and resources | S2/S7 | JVM startup checks include winter/summer and Kathmandu offsets, linked assets and every indexed migration; native checks remain **CI-proved** only (§8) |
| Netty unpooled/pure-Java NIO, main-thread eager config | S2 | JVM guards and actual allocator/channel assertions in §8; image startup remains **CI-proved** only |
| Sloth pre-3.8 lazy vals, verified by `SlothVerify.java` | S2/S3 | partial: S3 assembled the real patched/verified kit and proved repeated byte identity; native image/relink execution remains **CI-proved** only, with exact-head evidence pending |
| `--self-check`, JDK tzdb and resources | S2/S7 | notYet; **CI-proved** native checks including non-hour-offset zone and missing-resource refusal |
| Netty unpooled/pure-Java NIO, main-thread eager config | S2 | notYet; startup/config thread and transport assertions, **CI-proved** image startup |

### 2.2 Bundle

| inventory row | owner | state and acceptance proof |
|---|---|---|
| `bin/`, `libexec/`, ordered Sloth `kit/`, args/manifest/checksums, `maven/`, runtimes, seeds, licence and third-party notices | S1/S3/S4/S6 | S6 assembler/validator/notices implemented (§8); incomplete inputs, source/target mismatch and changed layouts refuse publication; exact-head complete archive waits for S2–S4 producers and M9 composition |
| pixi conda-forge PostgreSQL/PostGIS, first-start relocation | S6/S7 | builder and disposable 55473/`*_test` query/shutdown proof implemented; real local execution blocked by pixi's cache permission (§8); CI runtime proof and S7 actual first start remain pending |
| standalone Python converter, docling/pymupdf4llm, `/convert`, `/thumbnail`, `/inspect`, `/health` | S6/S7 | relocated standalone runtime and real HTTP endpoint proof passed locally (§8), with Python socket/DNS refusal; CI kernel-level offline proof and S7 integration remain pending |
| `bin/`, `libexec/`, ordered Sloth `kit/`, args/manifest/checksums, `maven/`, runtimes, seeds, licence and third-party notices | S1/S3/S4/S6 | partial: S1 stages next-named binaries, helpers, tracked seeds, LICENSE/NOTICE; S3 proves real kit assembly and JVM health; Maven repository, runtimes and generated THIRD-PARTY remain notYet; S6 rejects an incomplete release |
| pixi conda-forge PostgreSQL/PostGIS, first-start relocation | S6/S7 | notYet; relocate a disposable runtime, init/query PostGIS on 55473 in `*_test`, clean shutdown; no live cluster |
| standalone Python converter, docling/pymupdf4llm, `/convert`, `/thumbnail`, `/inspect`, `/health` | S6/S7 | notYet; relocated offline runtime/model tests and actual endpoint fixture smoke |
| macOS LaunchAgent/environment, Linux user unit, uninstallers, user config/template; fill absent `db.url`, keep existing URL | S5 | mechanics met locally (§5): first-install/reinstall/URL/environment/backup/uninstall tests and `--no-start`; Linux CI and real macOS rehearsal pending coordinator |
| Bash 3.2 scripts and machine-isolated tests | every script slice | partial: S1 uses `/bin/bash` in disposable checkout fixtures; existing five shell suites must be adapted/run for S3/S5, with real service/keychain commands blocked |
| optional macOS local signing identity, untrusted by default; GPG provenance checked every start | S5 | mechanics met locally (§5): fake-keychain identity test, temporary-keyring positive/changed/missing/wrong-key cases, installed verified start; real macOS agent/artifact evidence pending |
| `smoke.sh` end to end beside live install | S7 | partial (§9): JVM mode passed beside the running live install with scratch state and ports only, the live install/data/settings/service compared unchanged and cleanup verified; native mode from complete CI artifacts pending |
| `plugin-template-check.sh` for every `plugin new` kind | S4 | notYet; enumerate next's complete kind registry including M9, cold-cache test/publish without warnings/skips, jar/POM contents and no host paths/dependencies |
| `.mcp.json` from configured public URL via `just mcp-json` | S10 | implemented; URL/path/trailing-slash, JSON round-trip, idempotence and symlink/refusal fixtures in `test_tooling.py`; scratch outputs only |
| `plugin-template-check.sh` for every `plugin new` kind | S4 | partial: eight current SPI registries enumerated and checked against Context; isolated offline compilation, 16 testkit tests and jar/POM publication pass; separate cold-cache Scala CLI test/publish passes for secret-vault; M9 S5 registry remains pending |
| `.mcp.json` from configured public URL via `just mcp-json` | S10 | notYet; URL/path/trailing-slash fixtures; generate in scratch, no live workspace edits |

### 2.3 Developer tooling

| inventory row | owner | state and acceptance proof |
|---|---|---|
| pinned sbt 2.1 and sbt-kubuszok, per-checkout cache, server recipes | S10 | implemented; sole pins are `project/build.properties` and `project/plugins.sbt`; duplicate SDKMAN sbt pin removed; wrapper passes checkout cache and environment; fixture checks in §5 |
| `just test-db`, `test-it`, affected `test-quick`, forked groups and TestDb refusal | S10/M1 | recipes implemented; generated build graph, uncached test calls, 55473/`*_test` guards and owned-cluster cleanup tested; inherited JVM forks remain; per-group databases and skipped-suite negative release proof remain open |
| licences/AGPL compatibility/THIRD-PARTY, fmt/fmt-check, docs, cli-docs/api-docs | S6/S8–S10 | thin recipes implemented; retained master metadata classifier adapted to next classpaths/root npm lock and missing/stale report refusal tested; actual shipped report is S6's proof, generated references are S8's proof and strict site is S9's proof |
| performance drivers on corpus copies, web budgets | S10/M10/M12 | notYet; wire existing drivers and record M10 budget evidence on restored copies; no measurement against live data |

### 2.4 CI

| inventory row | owner | state and acceptance proof |
|---|---|---|
| push/format/converter/build/lint/test/shards/native/scripts/browser/browser-shards/budgets; per-platform on-demand bundles | S10 | notYet; map inventory-era job names to required next checks, fail missing coverage; native required per PR; platform validation decision in plan §5; workflow edits separate enforcement commits |
| skipped suite fails shard; Chromium and Firefox | S10/M10 | notYet; skipped-suite negative fixture and both browser runs linked for release head |

### 2.5 Documentation site

| inventory row | owner | state and acceptance proof |
|---|---|---|
| getting-started: what-is, install, first-steps, ai-optional, glossary | S9 | notYet; page/anchor inventory and strict site build, install commands from S5/S6 |
| exploring: web UI, search, source reading, places/periods, events, media, citations/statuses, personal marks, who-created-what, settings | S9/M10 | notYet; every retained page reconciled with accepted operations/UI and strict links |
| articles: compile/review, writing by hand, goals, autopilot, approvals | S9/M5/M9 | notYet; actual goal/approval/provider semantics and screenshots |
| how-to: access, AI providers, backups/bundles, base maps, Calibre, credentials, offline, open access and open data | S9 | notYet; examples agree with S4–S7 and M1–M9 accepted behavior |
| plugins: installing/developing | S4/S9 | notYet; tested template/repo/relink instructions and current capture-checked SPI |
| reference: generated CLI, REST index, MCP, config, lint, skills, troubleshooting | S8/S9 | generated CLI/REST/MCP/config and role/tool tables met locally in §7; S9's lint/skills/troubleshooting and prose audit notYet |
| contributing: architecture/docs/native-image; ai-assistant, legal, responsible-use, llms.txt | S9 | notYet; full page inventory, license text, next commands and links |
| screenshots; `just docs-build` checks every link | S9/M10 S12 | notYet; current phone/tablet/desktop screenshots; strict clean build rejects broken links/anchors |
| writing-guide and visualization-guide | S9/M9 | notYet; preserved assets, role/workflow consumption and links checked |
| inherited ADRs | S9 | notYet; compare retained records with `design/README.md`; no inventory-era count used as an exemption |

### 2.6 Migration handoff

| requirement | owner | state and proof |
|---|---|---|
| preserve config/env, backups/bundles, user plugins and old bundle | S4–S7 | partial (§9): `handoff.py` plans the settings and environment by the decided rules, inventories backups and bundles, and its dry run on copies rebuilt, added and pre-flighted the owner's two plugins on SPI 24; their own tests wait for the security branch; M8 cross-reading evidence still to link |
| allow pre-start span correction, only V117 at normal startup | S5/S7/M12 | partial (§9): the smoke runs `--correct-spans` with the server stopped on a migrated `*_test` database and starts again; first start applied V109–V117 to an empty database |
| health/search/source/article/MCP/state/agent probe | S7 | partial (§9): all but the agent probe scripted and passed in JVM mode; the scripted agent probe waits for M9's runs |
| two side-by-side rehearsals, old app reads next writes, rollback window and workspace update | M12 with S10 artifacts | notYet; M12 owns restored-copy rehearsals and live owner session; M11 supplies exact artifacts/commands |

## 3. S1 evidence

The implementation is `scripts/bundle/stage-native.sh`; its isolated suite is
`scripts/bundle/tests/test_stage_native.py`. The stage's portable byte/mode contract and safety checks are in plan
§3. No frozen master answer is recorded or changed; frozen-answer match count is **0/0** for this filesystem-only
slice. Persistent proof is the layout/refusal/determinism suite, independent of master oracle scaffolding.

| check | result |
|---|---|
| `/bin/bash -n scripts/bundle/stage-native.sh` | passed on macOS Bash 3.2.57 |
| isolated payload suite | 10 passed, 0 failed, 0 skipped; 54.664 s |
| `architecture/testOnly *` | passed: 26 tests in 13 suites, 0 failed, 0 ignored; 618 s including dependency compilation |
| root `Test/compile` | passed; 298 s after the architecture run |
| `bash scripts/enforcement/format-check.sh` | passed with Java 25; invalid-source canary failed as required, every tracked source formatted/parseable |
| import conventions on changed Scala files | passed: 0 files inspected, 0 require changes; no Scala files changed |
| ShellCheck / actionlint | passed for the new script and changed workflow |
| relative documentation links / diff whitespace | 9 relative links resolve; `git diff --check` passed |
| `gitleaks git --log-opts="origin/next..HEAD"` | passed on implementation/enforcement commits (2 scanned, no leaks); repeated after the plan commit for handoff |
| native images and native relink | **CI-proved** evidence pending coordinator; no local native build |
| complete bundle, smoke, templates, docs build | not run by S1; owned by S2–S10, not claimed accepted |

The initial formatter used the machine's default Java 22 and stalled on
`UnsupportedClassVersionError: IsTerminal ... class file version 67.0 ... only recognizes ... 66.0`.
The successful run explicitly selected installed Java 25; no source or formatter rule changed. Stopping the
initial formatter through this lane's process IDs was blocked (`operation not permitted`; escalation:
`approval request failed`). The initial import-check attempt also hit a Bloop cache write denial; retrying with
the existing approved `scala-cli` capability completed successfully. These are execution-environment failures,
not exemptions from a failing check.

## 4. S4 evidence

Contract and commands: [plugin-repository.md](plugin-repository.md). `server/pluginRepo` builds the API, sources,
platform POM and testkit with its full Histmersion dependency closure. The initial stage has 102 next-built
jar/source/POM artifacts, plus the platform POM and original resolved upstream snapshot jars/POMs. SHA-256,
SHA-1 and MD5 sidecars cover every artifact; `SHA256SUMS` covers the complete Maven and offline-toolchain stage.
The platform contract compares every recorded version with the server's Runtime resolution and refuses drift.

The CLI adds `plugin kinds`, `plugin repo [--m2]` and `plugin new`. The eight current kinds include source
collections, gazetteers and site refiners, rather than inheriting master's five-kind check list. CLI resource
generation compares the table with the SPI's registries. A future M9 S5 registry therefore requires its own
template before compilation succeeds. No API generation or frozen master answer changed: match count **0/0**.

| check | result |
|---|---|
| CLI generation, naming, install location, input refusal, determinism and source preservation | 7 tests passed, 0 failed or ignored |
| offline verifier failure tests | 9 tests passed, including damaged/missing/unlisted files, path/symlink refusal and missing transitive Maven artifacts |
| `server/pluginRepositoryTest` and `server/pluginPlatformCheck` | passed: malformed/duplicate/missing/drifting contracts refused; current versions match the server |
| repeated repository staging | passed: two complete `SHA256SUMS` manifests are byte-identical |
| eight-kind offline template matrix | passed: all main/test sources compiled, 16 testkit tests ran, ordinary consumers compiled without experimental flags, jars/POMs published in scratch repositories |
| relocated stage in a path containing spaces | passed for all eight kinds, including scratch-path scans of the published classes and ordinary consumers of generated plugins |
| Scala CLI resolver/publisher interoperability | 1.19.0: secret-vault test and publish passed, with an isolated home/Maven repository and cold Coursier cache; this separate check downloaded public dependencies |
| plugin API and testkit suites | 20 API tests in 7 suites and 24 testkit tests in 5 suites passed, 0 failed or ignored |
| `architecture/testOnly *` and root `Test/compile` | passed: 26 tests in 13 architecture suites, 0 failed or ignored; root test compilation passed |
| format, import conventions, ShellCheck and actionlint | passed on the final sources; 3 Scala files inspected, 0 import changes required |
| gitleaks | passed: 5 commits scanned, no leaks; repeated after the evidence commit |
| commit signing | commits contain PGP signatures from `git commit -S`; verification is blocked by sandbox access to the existing GPG trust database |

The offline checker calls the staged compiler and JUnit directly with a disposable home and empty caches; it
invokes no dependency resolver and reaches no Maven repository on the caller's machine. It checks generated
source and JVM packaging. The separate Scala CLI interoperability check above covers its resolver and publisher
for a representative kind. M9's runtime kind and CI-proved native loading/relinking remain pending. No native image was built
locally and no live install or database was touched.

The producer initially exposed two packaging cases: sbt 2 update reports include internal project entries, and
upstream snapshot jar/POM names include their resolved timestamp. Own projects now come only from the build's
artifact tasks, and upstream POMs are paired with the exact resolved jar name. Neither case is hidden behind a
fallback to the developer's Maven cache.

Signature verification reported `gpg: Fatal: can't open` the existing `trustdb.gpg`: `Operation not permitted`.
The escalation for `git verify-commit HEAD HEAD~1 HEAD~2` was rejected with `approval request failed`. No signing
configuration, key, hook or trust database was changed. The coordinator must verify the signatures outside this
sandbox. One concurrent thin client also disconnected while waiting for the architecture run; its CLI/repository
checks were rerun successfully after the first client finished.

## 5. Differences and owner decisions

No migration §6 differences proposed by S0/S1. No owner decision blocks the built slice. The macOS artifact/CI
policy decision and exact-head native artifact evidence are in plan §5; neither is silently treated as proved by
staging fixture binaries. The separate enforcement commit changes only `.github/workflows/next.yml` to run S1's
syntax check and suite in the required `format` job; it must follow the staging implementation when landed.

## 5. S10 tooling and CI audit

The developer entry point is the root `justfile`; its scripts and usage are documented in
[`scripts/dev/README.md`](../../scripts/dev/README.md). Master was read through `origin/master:justfile` and
`origin/master:scripts/dev/`. No master Scala implementation or oracle was copied. Frozen-answer count is **0/0**:
this slice changes developer tooling and the release handoff, not application answers. No migration §6 row is
proposed by S10.

The implementation commit contains `justfile`, `.sdkmanrc`, the developer dispatch/docs/sbt/MCP/licence/test
scripts and their tests. A follow-up changes only the licence generator, its tests and developer README to cover
the snapshot dependencies found in a real next classpath. The separate enforcement commit contains
**only `.github/workflows/next.yml`**: it adds
S10's isolated suite and ShellCheck to `format`, and changes CI's database setup to the guarded 55473 helper
under `target/`. It does not change architecture, dependency pins, compiler rules or canaries. The handoff record
is a separate documentation commit. The coordinator owns pushing, PR creation and landing.

| check | evidence |
|---|---|
| `just test-scripts` | 50 tests passed, 0 failures, 0 skips; includes retained licence-classifier tests, snapshot POM/repository resolution, refusal of unknown external jars, graph closure/order/union laws, shared JVM/JS sources, Git space paths, test URL/path/ownership/refusal and failure cleanup, MCP JSON round-trip/idempotence, strict docs/port forwarding, formatter failure propagation, thin recipes and argument forwarding |
| live build metadata query | passed on Java 25: 169 generated parts; a CLI source change selects `architecture`, `cli`, `server`; no duplicated module graph |
| real CLI classpath / licence metadata | passed on Java 25: 81 classpath entries, 31 distinct external Maven dependencies including 13 snapshots, 0 unrecognized external jars; all 31 POM licences resolved offline from Coursier, 0 cache misses and 0 unknown licences |
| ShellCheck, Bash syntax and actionlint | passed for all four S10 shell entry points and the changed workflow |
| E-FORMAT | passed on Java 25, including invalid-source canary |
| `architecture/testOnly *` | passed in the final serialized Java 25 run: 26 tests in 13 suites, 0 failed, 0 ignored; 680 s including dependency compilation |
| root `Test/compile` | passed in the same Java 25 process; 73 s |
| import conventions | passed: 0 files inspected, 0 require changes; no Scala source changed |
| diff whitespace / relative links | `git diff --check` passed; all 5 relative links in this acceptance file resolve |
| `gitleaks git --log-opts="origin/next..HEAD"` | passed on implementation/enforcement/follow-up commits, no leaks; the final documentation head is also scanned for lane handoff |
| actual DB service, complete bundle, generated references, strict site and dependency-notice generation | not executed here; isolated developer tests use fakes; integration evidence remains with M1/S6/S8/S9 |
| native images/relink and platform installs | **CI-proved** evidence pending; no local image build and no live install touched |

Execution notes: the initial thin client used the machine's default Java 22 and passed the 26 architecture
tests plus root `Test/compile`. An overlapping Java 25 attempt later failed with
`java.nio.file.NoSuchFileException` while moving a `research-wire` class into `classes.bak`, and missing-symbol
errors in `automation-wire` tests. The final serialized Java 25 run passed both required tasks, as recorded above.
No Scala source, compiler option or enforcement rule was changed to address that output race. Startup also
prints `fatal: No names found, cannot describe anything.` from Git describe in this clone; it did not fail the
successful required tasks.

Every lane commit is made with `git commit -S` and has a `gpgsig` header. Independent `git verify-commit` could
not read the GPG trust database (`Operation not permitted`); escalation was rejected with
`approval request failed`. The initial attempt to stop the Java 22 processes received the same approval error.
Signature verification therefore remains a coordinator-side check; no signing or verification setting was
changed to bypass the sandbox.

CI coverage at this audit base is below. This is a closure queue, not a claim that inventory-era jobs already
exist under their old names. Before release, the coordinator records the exact head, check URL and result for
each row. A required check cannot become optional to close the ledger.

| inventory coverage | current next mechanism | remaining release evidence / owner |
|---|---|---|
| format and script tooling | `format`, including S10's tests and ShellCheck | exact-head CI result; packaging suites remain with S1/S3/S5/S6 |
| build/lint/test/shards | `build-suites` server/others matrix, `build` aggregate gate, `build-canaries`; compiler and architecture enforcement replace master's lint scripts | verify every suite belongs to a shard, no skipped database suite, fork/group isolation; M0/M1/S10 final closure |
| converter | no dedicated converter job in this workflow at the audit base | S6/S7 add/run converter tests and offline runtime smoke; do not call Scala shards equivalent |
| browser/browser-shards/budgets | `browser` installs Chromium and runs `npm run test:browser` | M10 must link Chromium **and Firefox**, shard coverage and budget evidence; Chromium alone is partial |
| native | required Linux `native` job writes commands and runs `native-hello.sh` | S2/S3/S7 replace hello-stage evidence with both complete application images, metadata/Sloth/self-check and relink/rollback; exact-head artifacts and URLs required |
| on-demand platform bundles | no complete platform bundle producer at the audit base | S6/S7 complete archive and smoke; Linux required CI plus owner-run macOS validation is the proposal from plan §5, still awaiting owner policy decision; no macOS workflow added |
| pushed head / merge integrity | existing next workflow and integrity checks; lane cannot push | coordinator supplies signed landed head, required checks and unchanged enforcement guarantees |

S8 must supply `scripts/docs/references.sh cli|api [--check]`; the restored recipes fail explicitly until it
exists. `just bundle` deliberately uses S1's next payload-stage producer; S6 must connect complete assembly
before it can be a release recipe. These are named integration dependencies, not passing stand-ins for missing
producers. The final closure gate is: every §2 row has accepted evidence for the same release head, every
`notYet`/partial row has been resolved, and the following packet is complete. A local S10 green does not close M11.

## 6. M12 cut-over handoff checklist

[Migration §5](../migration.md#5-cut-over-and-rollback) is authoritative for the owner-present cut-over and
rollback. M12 consumes this checklist twice on restored copies before scheduling that session. All unchecked
items are release blockers. M11 does not run these operations against live data.

### 6.1 Freeze the handoff packet

- [ ] Record signed old and new commit IDs, bundle versions, platform/architecture, archive locations and SHA-256
  digests. Preserve the old independently installable bundle and its required runtime/toolchain.
- [ ] Attach the exact new head's required CI check URLs and identities/digests for **both** native images,
  metadata, verified Sloth outputs, kit, Maven repository, converter/PostgreSQL runtimes and seed pins. Native
  execution/relink evidence is labelled **CI-proved**; fixtures and downloaded bytes are not build evidence.
- [ ] Include ordered portable `kit.json`, `SHA256SUMS`, native arguments, main class, pinned GraalVM, resolver
  tools, plugin API/sources/platform/testkit artifacts and generated third-party notices. Check no checkout path,
  external data extract, builder, test corpus or credential enters the archive.
- [ ] Close S0–S9 and M9 composition/M10 UI evidence in §2 against that head: complete layout, platform refusal,
  startup/resources, install/config/environment/uninstall, JVM/prebuilt choice, signing/provenance, template kind
  matrix, runtime relocation/offline conversion, generated references, strict docs and browser budgets.
- [ ] Record Linux required CI and the owner's macOS artifact-validation decision, runner/OS/CPU, archive digest
  and isolated installer/smoke result. A Linux green alone does not accept a macOS artifact.
- [ ] Attach the rehearsal command sheet from S5/S7 with explicit install/config/corpus/service locations,
  isolated HOME/keyring, non-live HTTP/converter ports and `*_test` databases on 55473. Include self-check,
  JVM/prebuilt smoke, stop/uninstall and cleanup commands; do not use master's unadapted smoke defaults.

### 6.2 Complete two independent rehearsals

For **rehearsal A and rehearsal B**, record date, operator, old/new heads and artifact digests, restored-backup
identity, database/corpus copy names, service/config paths, each command and exit status, timings, report links
and cleanup confirmation. Repeat from fresh copies; reusing the first run's corrected database is not a second
rehearsal. All service/keychain/process calls must stay isolated from the installed application.

- [ ] Check free disk before restore and again before server startup; retain at least 10 GiB free. Restore a fresh
  copy of a known old backup on 55473 with a name ending `_test`; inventory corpus and configuration copies.
- [ ] Install old and new side by side in scratch homes without replacing the live bundle, service, config,
  environment, plugins, backups or data. Record resolved database URLs and paths before starting either.
- [ ] Run the read-only data check and record every refusal. With both scratch services stopped, run the one-time
  `--correct-spans` command **before** starting the new service; retain changed-row counts, per-row log and
  transaction/refusal evidence. Follow migration §5 for the exact accepted correction behavior.
- [ ] Start next against the copy; prove normal startup applies **V117 only**, refuses any other migration and
  never initializes or silently replaces a database. Keep schema-history and index evidence.
- [ ] Run migration §4.4 read equivalence, §4.5 write equivalence and §4.6 cross-reading, using their frozen inputs
  and current difference decisions. Old must read next's writes and next must read old's writes, including
  backup/bundle formats. Retain all diffs; do not re-record oracle answers to make a run pass.
- [ ] Run S7's full actual-artifact smoke: health, search, source, article, MCP `tools/list`, CLI `state`, scripted
  agent probe, converter and relocated PostgreSQL/PostGIS checks. Record native **and JVM** paths and the tested
  plugin manifests. Rebuild user plugins against next's SPI and compile/test/publish every registered kind.
- [ ] Stop next; exercise migration §5's V117 rollback transaction on the copy, then start the preserved old app
  on next-written data. Verify health/read/write smoke and corrected spans. Also rehearse the backup-restore
  fallback into a **fresh** test database and the owner's structured `Written`-event recovery procedure.
- [ ] Exercise scratch uninstall/reinstall, failed health/digest rollback and cleanup. Prove the existing live
  installation/service/config remained unchanged; shut down and remove the restored copies promptly.

### 6.3 Owner session and rollback window

- [ ] M12 schedules the owner-present live session only after both rehearsal records and all owner decisions are
  accepted. Record the owner, planned start, backup identity, rollback trigger, operator and preserved old bundle.
- [ ] Follow migration §5's sequence: stop old, backup, read-only check, explicit correction while stopped, then
  new service with V117-only startup and full smoke. Installer defaults must permit this ordering.
- [ ] Prepare one reviewed research-workspace commit updating skills, hooks and `.mcp.json` for accepted §6
  differences. Generate `.mcp.json` in scratch from the configured public URL, inspect both outputs, then let
  M12 apply it to the real workspace during the owner session.
- [ ] Record the two-week rollback-window start/end (or the owner's explicit closure), monitoring and old-bundle
  location. Ship no migration during that window. Keep config/environment, backups/bundles, plugins and old
  artifacts available, plus the tested stop/V117 rollback/start-old and backup-restore fallback command sheets.
- [ ] After owner closure, M12 records removal of the old bundle and the owner's signed promotion into `master`.
  Forward migrations V118+ begin only after the rollback window. No lane pushes to `next` or promotes `master`.
## 7. S5 evidence (2026-12-21)
## 5. S5 evidence (2026-12-21)

The common installers use `installer_state.py` for config preservation and service serialization. Production shell
entry points remain Bash 3.2 compatible. Both the direct binary and verified service paths are covered. Config and
service paths are recorded in the service, and `--no-start` permits the pre-start span correction. Earlier bundles,
config backups, plugins and data survive reinstall/uninstall. A signing/setup failure before service replacement
restores the previous bundle. The tests use fakes for services, linking and keychains; GPG tests use real disposable
keys. They do not prove a complete next bundle or native execution. Frozen answers matched: **0/0**; no oracle or
snapshot was re-recorded.

| check | result |
|---|---|
| portable installer/config/environment/refusal suite | 27 passed, 0 failed, 0 skipped; 15.345 s on final run |
| real-GPG provenance suite, including installed startup | 39 passed, 0 failed, 0 skipped |
| retained relink suite with fake builders | 57 passed, 0 failed; includes refusal of an unsigned changed plugin set at service startup |
| retained kit/JVM/install suite | 65 passed, 0 failed; 1 optional real-keychain check unrun; the new identity test uses a fake keychain |
| retained LaunchAgent environment suite | 25 passed, 0 failed; real service/keychain commands are fakes |
| retained user-config template suite | 10 passed, 0 failed |
| `architecture/testOnly *` | 26 tests in 13 suites, 0 failed/ignored; sbt reports 13 suite tasks, none cached; 1143 s including fresh compilation |
| root `Test/compile` | passed; 61 s |
| format check with installed Java 25 | passed, including the failing invalid-source canary |
| import conventions | passed; 0 changed Scala files inspected, 0 changes needed |
| ShellCheck, production installers and signing launchers with sourced helpers | passed, no suppressions |
| actionlint, changed workflow; `git diff --check` | passed |
| gitleaks | passed on implementation/workflow commits: 4 commits scanned, no leaks; repeated for the final handoff |
| local native builds, real native relinking | not run; **CI-proved** evidence remains pending exact-head artifacts |
| real macOS LaunchAgent rehearsal | not run by this lane, as instructed; coordinator owns execution before each cut-over rehearsal |

The new Linux CI step runs the portable installer/refusal suite plus temporary-keyring provenance and config tests;
its workflow change is an enforcement-only commit. It uses no real user service, keychain or database. There is no
macOS CI job. The owner's 2026-12-21 decision selects the local
[`macos-rehearsal.py`](../../scripts/bundle/macos-rehearsal.py) script instead. Its usage, safety boundary and cleanup
are in the [bundle guide](../../scripts/bundle/README.md#installers-and-the-macos-rehearsal-m11-s5).

One migration §6 proposal awaits owner review: an enabled provenance policy refuses an unverified service when
installer signing fails, and verifies the plugin manifest at each start. The direct path remains available when
provenance is off. This also means `relink --unsigned` cannot bypass the verified service's plugin check; explicitly
signing the inspected plugin set makes it start again. Older provenance installations without an empty-set manifest
need to run `histmersion-signing use-gpg <key>` again after inspecting the set. No other §6 difference is proposed.

Initial checks exposed the empty-directory Bash `errexit` behavior, source-script recursive execution without an
executable bit, and old help/unsigned-start expectations. They were fixed and the suites rerun. An intermediate
installer run hit a 30-second timeout while macOS Python wrote fresh stdlib caches into the isolated home; helpers
now run with `-B`, and the final suite passes. Broad linting of inherited shell test assertions reports their existing
`eval`-string SC2016/SC2034 diagnostics; the production ShellCheck invocation above is clean. No rule was suppressed.
The build printed `fatal: No names found, cannot describe anything.` while deriving a version in this untagged clone;
both requested sbt tasks completed successfully.

Commit split: `28aa7a8936` contains the installer/signing implementation, its tests, bundle guide and proposed migration
row; `dbf4445755` (**Check Linux installers and provenance in required CI**) changes only
`.github/workflows/next.yml`; the final evidence commit changes this acceptance ledger. All were created with
`git commit -S`. The implementation/workflow commits contain GPG signature headers, but local signature verification
cannot read the user's `trustdb.gpg`: `Operation not permitted`.
The requested escalation was rejected with `approval request failed`. The coordinator must verify the signatures
outside this sandbox; no signing-key or trust settings were changed.
## 5. S9 docs evidence and screenshot handoff
## 7. S9 docs evidence and screenshot handoff
## 5. S9 docs evidence and screenshot handoff

[docs-audit.md](docs-audit.md) accounts for all **48** master user-guide text files, both writing/
visualization specifications and all **43** inherited ADR files. No user-guide page was removed.
It records retained sections, retired master-only instructions, current next sources and release
dependencies. The site now links repository files to next by default and names AGPL-3.0-or-later.
Obsolete plugin SPI examples, source-install recipes, offline settings commands and native build
claims are replaced with next's actual interface and present packaging status. Generated blocks
are unchanged. Broken M8 acceptance anchors outside those blocks are repaired.

`scripts/docs/check.py` runs `zensical build --strict --clean` with the pinned requirements, then
checks built HTML links, images and anchors, GitHub next/master file targets and Markdown heading
anchors, and links in `llms.txt`. Relative paths cannot escape the site. `just -f docs/Justfile check`
also runs negative fixtures, including real strict builds that must reject a missing page and a
missing anchor. Checks do not rewrite tracked files. Historical master links need `origin/master`;
CI fetches history and Read the Docs explicitly fetches that ref. No external service is probed.

The separate enforcement commit **Run strict documentation checks in the format gate** changes
only `.github/workflows/next.yml`: its required format job installs the docs requirements and runs
the checker and fixtures. `.readthedocs.yaml` belongs to the site implementation commit and uses
the same checker and fixtures. Neither path publishes from this lane. S8 must connect its own
registry stale-generation check when its generator lands; this link check cannot prove registry
freshness before that work exists.

### Local verification

Frozen-answer count is **0/0**: S9 changes documentation and its checker, not application behavior.
No oracle was recorded or changed. Native images/relink remain **CI-proved** only, pending their
own slices; no native image, installer, live service, database or provider was run by this lane.

| check | result |
|---|---|
| strict site and rendered-target check | passed: Zensical 0.1.6, no warnings; clean build 5.18 s; rendered links/anchors, images, GitHub files/headings and `llms.txt` passed |
| docs negative fixtures and inventory accounting | 16 passed, 0 failed, 0 skipped; 2.447 s; real strict builds reject missing page and missing anchor; audit covers all 48 guide text files |
| `architecture/testOnly *` | passed: 26 tests in 13 suites, 0 failed, 0 ignored; 798 s including cold compilation |
| root `Test/compile` | passed: 98 s after architecture; no database suite or server started |
| `bash scripts/enforcement/format-check.sh` | passed: invalid-source canary rejected; all tracked sources formatted/parseable, Java 25 |
| import conventions | passed: 0 files inspected, 0 require changes; no Scala files changed |
| actionlint / diff whitespace | passed for `.github/workflows/next.yml`; `git diff --check` passed |
| generated blocks / writing and visualization guides | CLI/REST marker bytes unchanged; both guides unchanged from master |
| gitleaks | passed after site/workflow commits: 4 commits scanned, no leaks; final evidence head rechecked at handoff |

Implementation commit: `c125ff03a6` (**Build strict next docs and account for inherited guidance**),
covering `docs/`, `.readthedocs.yaml`, `scripts/docs/check.py`, its tests and `docs-audit.md`.
Enforcement-only workflow commit: `bb452d6d6d` (**Run strict documentation checks in the format gate**),
covering only `.github/workflows/next.yml`. This acceptance/screenshot record has its own evidence
commit. All are signed; the coordinator owns pushes and separate enforcement PR ordering.

### Screenshots waiting for M10

All existing PNGs are master's historical illustrations, not evidence for next. S9 does not run
the old screenshot script: it uses the wrong DB port and an absent browser script. M10 S12 owns
the replacement capture harness and ready pages. Use a scratch `*_test` database on port 55473,
scratch home/settings/data, unused HTTP port, fixed demo/clock, fake providers and retained map
attribution. No installed collection or live account. Capture the release head after S8/M9 examples
and M10 layouts are ready; record the commit, harness command and reviewed image set here.

Paths in the table are relative to `docs/user-guide/`; image names are the existing replacement
slots under `assets/screenshots/`. Every page that currently embeds a screenshot is listed.

| pages | required captures / replacement slots |
|---|---|
| `index.md` | home light/dark/muted; one-source map; source details/findings/standalone page; article coverage/standalone page/citation; period map: `home-{light,dark,muted}.png`, `tour-source-map.png`, `source.png`, `source-findings.png`, `source-page.png`, `article-coverage.png`, `article-page.png`, `tour-article-cite.png`, `timeline-period.png` |
| `getting-started/what-is-histmersion.md`, `getting-started/first-steps.md` | fresh/loaded home and source findings: `home-light.png`, `source-findings.png`; add next first-run setup once its steps are final |
| `exploring/web-ui.md` | desktop home, source window, about, map options, readable/physical detail, presets, phone: `home-light.png`, `source.png`, `about.png`, `map-options.png`, `basemap-readable.png`, `physical-mycenae.png`, `timeline-presets.png`, `phone.png`; add tablet and narrow list/detail views |
| `exploring/searching.md` | text search, active filters and matching findings: `search.png` |
| `exploring/reading-sources.md` | summary, findings, matched passages: `source.png`, `source-findings.png`, `passages.png`; add original/figure controls once final |
| `exploring/places-and-periods.md` | place card and selected period preset: `place.png`, `timeline-period.png` |
| `exploring/events.md` | event card distinguishes catalogue lead and attested evidence: `event.png` |
| `exploring/media.md` | picture provenance/licence, thumbnails and links: `media.png` |
| `exploring/citations-and-statuses.md` | source edges/statuses and citation graph: `source-citations.png`, `graph.png` |
| `articles/index.md` | article window and cited/not-used coverage: `article.png`, `article-coverage.png` |
| `articles/goals.md` | goal scope/links/progress: `goal.png`; planning/schedule state awaits M9 |
| `articles/approvals.md` | open/decided proposal with evidence and human decision: `approvals.png`; waits for M9 effects |
| `articles/autopilot.md` | manager state, pause/drain and pending decisions: `managers.png`; waits for M9 runtime |
| `how-to/base-maps.md`, `how-to/offline.md` | readable/physical overview and detail, controls: `basemap-readable.png`, `basemap-physical.png`, `readable-mycenae.png`, `physical-mycenae.png`, `map-options.png` |
| `exploring/settings.md`, `plugins/installing.md` (new images) | next setup/settings/secret-reference/reload views and actual registered plugin kinds; reuse or retire currently unreferenced `about-plugins.png` after M10 review |

### Remaining release gates

S9's independent site/checker/audit work is deliverable now. Final S9 release acceptance remains
open for S8 generated references and stale-output proof, S3–S7 tested installer/plugin/native
examples, M9 final workflow/provider/approval behavior, M10 screenshots and M12's #87 refresh.
Pending automation pages say that their retained workflows are specifications, not passing runtime
evidence. No new owner decision or migration §6 difference is proposed by this slice.

## 7. S8 evidence (2026-12-21)

`bash tools/gen-reference-docs.sh` regenerates the CLI, REST, MCP and configuration reference blocks and
`docs/user-guide/reference/openapi.json`; `--check` compares fresh output without writing. Generation runs on
the JVM, with no server, database, native image or provider credentials. `ReferencePagesSuite` runs this check
against the checked-in pages, so an operation, setting, schema or tool change requires regeneration in the same
commit. Missing, reversed or repeated markers are refused before writes; prose outside the markers is preserved.

`Composition.references` supplies both the production OpenAPI endpoint projection and the generator's
operation metadata through `Registry.references`. CLI usage uses the production command listing and
`Shell.usage`, including the server's file projections. MCP descriptions and argument names come from the
production tools and their serialized input schemas; Circe remains inside the operations adapter. Configuration
uses the production `ReferenceConf` catalogue and credential disclosure policy. Access roles are validated by
`RolesConfig`, and embedded roles/tool grants come from `AgentRole` and `AgentDefinition.bundled`.

The initial generated snapshot contained 224 CLI descriptors, 251 REST declarations, 149 MCP tools and 781 settings,
plus open configuration prefixes, default access roles, eight embedded roles and 15 bundled agent definitions.
The REST declarations occupy 250 method/path pairs on 215 paths: `event_catalogues` and `events_catalogues`
both declare `GET /api/events/catalogues`. The index records both ids. CLI ordering uses the complete serialized
descriptor to break equal command-word ties; every other generated inventory is ordered by its declared key.
Descriptions and table cells escape Markdown and HTML. The OpenAPI artifact has sorted object keys and a fixed
documentation version; its 1,161 internal references resolve.

The coverage test compares declarations with production REST endpoints, CLI discovery, MCP tools and permission
requirements, including every exclusion's declared rationale. It found missing lint CLI discovery and permission
requirements; both are now registered. The generator needs no second command or endpoint inventory. Existing
hand-written inventory tables were replaced by generated blocks; surrounding explanatory prose remains outside
them. No master oracle was recorded or changed: the slice's frozen-answer count is **0/0**.

| check | result |
|---|---|
| `operations/testOnly *` | 42 passed in 8 suites; 0 failed or ignored |
| `server/testOnly *ReferencePagesSuite` | 9 passed; registry coverage, deterministic generation, JSON ordering, escaping, prose preservation, marker refusal, stale-page/schema refusal and repository discovery |
| `server/testOnly *OpenApiContractSuite *StreamedResponseSuite` | 7 passed in 2 suites; 0 failed or ignored |
| `cli/testOnly *CliHelpSnapshotSuite *CatalogueRenderingSuite` | 21 passed in 2 suites; 0 failed or ignored |
| `architecture/testOnly *` | 26 passed in 13 suites; 0 failed or ignored; 213 s including dependency compilation |
| root `Test/compile` | passed; 39 s |
| generator `--check` | passed against all four generated blocks and the OpenAPI artifact |
| strict documentation build | `just -f docs/Justfile build` passed: no issues found |
| full format check | passed, including the invalid-source canary |
| import conventions | 9 final Scala files inspected, 0 require changes |
| Bash syntax / ShellCheck | passed for `tools/gen-reference-docs.sh` |
| OpenAPI internal links | all 1,161 JSON references resolve |

Early compile attempts rejected runtime strings passed to literal-only newtype constructors, direct record
copies, positional string arguments, a second top-level entry point and Circe outside its adapter. The final
implementation uses typed file keys, boundary parsing, lenses, named arguments, a separate entry-point file and
Kindlings JSON. The determinism/projection tests also caught equal CLI command-word ties and the distinction
between a catalogue's default descriptor and the server's file projection; the final tests cover both.

An optional JVM thread inspection was denied (`Operation not permitted`; escalation: `approval request failed`).
The slow build subsequently completed normally. Repeating the import audit through Scala CLI encountered a
Bloop cache write denial (`Operation not permitted`; escalation: `approval request failed`). An earlier Scala CLI
audit passed all nine files; the final sources also passed the same compiled `ImportConventions --check` tool
directly, without starting Bloop. These execution failures change no enforcement rule or required check.

No migration §6 difference or owner decision is proposed by S8. Final regeneration against M9's completed
registry remains the dependency already recorded in plan §2; this evidence covers the catalogues landed here.

### 7.1 Rebase onto current next (2026-12-22)

S8 was rebased as `ad62d31c2a` onto `next-base` `c62a6604db`. The production composition retains next's complete wiring,
including `ModelOperations`, and adds S8's shared reference projection and lint discovery/permission registration.
The four reference blocks and `openapi.json` were regenerated with S8's JVM entry point; no generated table was
merged by hand. Next's worklist prose was retained outside the generated block. Every other slice's ledger rows
remain, S10's sections 5 and 6 are unchanged, and S8 follows them in section 7.

The refreshed output contains 235 CLI descriptors, 262 REST declarations, 153 MCP tools and 788 settings. The
REST declarations cover 261 method/path pairs on 224 paths, retaining both catalogue declarations for
`GET /api/events/catalogues`. All 1,223 internal OpenAPI references resolve. No frozen master oracle or test
contract snapshot was re-recorded; `HISTMERSION_UPDATE_CONTRACT` was not needed.

| check | result |
|---|---|
| `server/compile` and `server/Test/runMain com.histmersion.server.generateReferencePages . --write` | passed on Java 25; compile 520 s, generator and its test-classpath build 792 s |
| `operations/compile; operations/testOnly *` | passed; 42 tests in 8 suites, 0 failed or ignored |
| `server/testOnly *ReferencePagesSuite *OpenApiContractSuite *McpContractSuite *StreamedResponseSuite` | passed; 18 tests in 4 suites, 0 failed or ignored; includes coverage, determinism, stale-page/schema refusal and a fresh check of the committed output |
| `cli/compile; cli/testOnly *CliHelpSnapshotSuite *CatalogueRenderingSuite` | passed; 22 tests in 2 suites, 0 failed or ignored |
| `util-settings-config/testOnly *SettingsContractSuite` | passed; 9 tests, 0 failed or ignored |
| `architecture/testOnly *` | passed; 26 tests in 13 suites, 0 failed or ignored; 273 s including cross-project test compilation |
| `bash scripts/enforcement/format-check.sh` | passed on Java 25, including the invalid-source canary |
| import conventions | 9 Scala files inspected, 0 require changes |
| Bash syntax / ShellCheck | passed for `tools/gen-reference-docs.sh` |
| diff whitespace / OpenAPI links | `git diff --check` passed; all 1,223 internal references resolve |

The test client started a new server under the machine's default Java 22 after the Java 25 generator completed.
All `testOnly` tasks in this rebase check ran on Java 22. Stopping that lane-owned server was denied
(`Operation not permitted`; escalation: `approval request failed`), so it was allowed to finish. Build startup's
existing `fatal: No names found, cannot describe anything.` Git-describe message did not fail the successful tasks.

The rebased implementation commit was signed successfully and has a `gpgsig` header. Independent
`git verify-commit HEAD` could not read the GPG trust database (`Operation not permitted`); escalation was rejected
with `approval request failed`. No signing or verification setting was changed. No local native build, database
operation or push was performed. No design decision is requested from the owner.
## 8. S6 runtime and complete-assembly evidence (2026-12-22)

S6 starts from `next-base` `dc228f5aee`; the master specification read here is `f232071fa7`. S1 and S10 are
available. S2/S3/S4 are still `notYet` in this ledger, with no kit or Maven producer on this base. The explicit
[producer handoff](../../scripts/bundle/README.md#producer-handoff) is therefore an integration assumption for
those queued slices. It is not replaced with master task names, fixture application images or invented build
records. The assembly job refuses missing inputs before building runtimes. M9's final dependency/plugin closure
and actual exact-head release acceptance remain open.

`runtimes.py` replaces the destructive runtime builders with fresh-target, locked-input builders and a 15 GiB
reserve. PostgreSQL retains its first-start `.prefix` for M1, installed conda notices and the lock. The guarded
proof copies it, relocates the copy, initializes only `histmersion_bundle_test` on 127.0.0.1:55473, creates/query-checks
PostGIS, pg_trgm and btree_gist, and waits for shutdown. Failure to stop, including a remaining postmaster marker,
retains the disposable directory. Unit tests use fake processes; they are not PostgreSQL execution evidence.

The converter is python-build-standalone CPython **3.12.16**, with the unchanged `uv.lock` OCR closure. Wheel hashes
are checked; no dev group is installed. Installed metadata inventories **123 distributions** (including the
standalone interpreter's pip), and the actual model/Python notice inventory has **5 rows**. Docling **2.158.0**,
PyMuPDF/PyMuPDF4LLM **2.2**, layout/tableformer/RapidOCR models and relocatable console scripts are present. Model
cards and RapidOCR's packaged model-licence notice are retained. The metadata-only PyMuPDF4LLM/layout distribution
shims declare no licence of their own; the generated report explicitly flags that fact for release review. No
licence is guessed. No dependency, JDK pin, reachability metadata or application source changed in S6.

`assemble.py` connects S1 to CI image artifacts, the portable kit, Maven outputs and the two runtimes. It preserves
the producer's native build/plugin records, stages installers and helpers, generates third-party notices and
records source/artifact identities plus file/seed inventories. It checks kit closure/order/checksums/GraalVM,
Maven checksums/API/testkit contents/platform versions, image/PG/Python platform, runtime locks/app/models,
tracked seed bytes and exact release layout before producing a normalized tar/gzip archive. The retired
`server.sh` refuses local build-during-assembly. It does not create an image, self-check an application binary,
install a service or use an installed bundle. Fixtures use executable-format headers that are never executed.

| check | result |
|---|---|
| S6 runtime/refusal suite | 13 passed, 0 failed, 0 skipped; 1.469 s; includes model-cache sealing order, failed-shutdown preservation, prefix capacity, moved Python launchers and disk/output/network refusal |
| S6 complete-layout/artifact/refusal suite | 15 passed, 0 failed, 0 skipped; 12.637 s; includes deterministic archives, source preservation, incomplete/changed/wrong-platform inputs, jar contents, notices and helper omission despite a self-consistent manifest |
| retained S1 stage suite | 10 passed, 0 failed, 0 skipped; 5.927 s |
| actual standalone converter construction | passed on Darwin arm64; CPython 3.12.16, locked OCR dependencies and all model families; final runtime preflight validates 123 distributions and 5 model/Python notice rows |
| moved converter, real HTTP endpoints | passed on both the initial and final sealed runtimes: text conversion, docling OCR of a scanned PDF, thumbnail, inspection and health; cold temporary model cache, external Python socket/DNS refusal; the final proof exited 0 after stopping its HTTP server and removing its moved copy |
| PostgreSQL/PostGIS construction and actual relocation/query | blocked locally by shared pixi cache permission, exact error below; no database initialized or queried |
| `architecture/compile; architecture/testOnly *` | passed: compile 9 s; 26 tests in 13 suites, 0 failed/ignored, no cached suites; 1533 s including cold compilation; inherited sbt server uses Java 22 |
| root `Test/compile` | passed in that server, 142 s; repeated after new assets were staged: passed, 921 s including compilation against the new Git-derived version |
| `bash scripts/enforcement/format-check.sh` | passed with installed Java 25, including invalid-source canary; no Scala formatting change |
| ShellCheck, Bash syntax, actionlint, diff whitespace | passed for changed shell entry points and both workflows; `git diff --check` passed |
| import conventions | not applicable: 0 Scala source files changed |
| gitleaks | implementation commits passed: 2 commits scanned, no leaks; final head checked at handoff |
| frozen master answers / snapshots / contracts | 0/0; none recorded or changed |
| native images/relink, complete real archive, S7 install/smoke | not run locally; exact-image evidence is **CI-proved** only; S7's live-adjacent installation is outside this lane |

Free disk was checked before runtime construction: **48 GiB** initially. Subsequent checks stayed at or above
**29 GiB**, above the required reserve. Builders and proof copies check their own budgets and reserve; no local
native-image build was attempted. Converter proof processes are bounded and shut down their HTTP server. No real
PostgreSQL process was started by S6, and no live service, install, cluster, user configuration or data was changed.

The real PostgreSQL attempt failed before installing its environment:

```text
failed to acquire global cache lock
failed to interact with the package cache layer.
Operation not permitted (os error 1)
```

The refused file is pixi's shared rattler `pkgs/.cache.lock`, outside this sandbox. Escalation returned
`approval request failed`. No alternate cache or runtime was substituted after that refusal. The initial converter
run exposed a standalone-install `.pbs/.lock` cleanup issue, fixed and covered by the sealed-manifest test. A
review also caught model hashes being recorded before cache removal; the final builder seals them afterward.
An initial formatter on default Java 22 stalled on `UnsupportedClassVersionError` (`class file version 67.0`,
runtime supports `66.0`); the explicit Java 25 invocation passes. Stopping only that lane-owned failed formatter
was denied with `operation not permitted`, and escalation returned `approval request failed`. An attempted cleanup
of earlier lane-created target runtimes was also refused with `approval request failed`; those scratch outputs
remain under `target/`. The validated final runtime is `target/bundle-runtimes/converter-checked`.
The macOS converter runs also reported a denied telemetry-device-ID write and native cache `Error=14` with
`unable to open database file`; both real HTTP proofs still completed successfully. CI's loopback-only network
namespace remains the stronger offline gate for native-library traffic.

CI must still show all of the following before this row can be accepted as a complete release:

- Required `format` runs S1 and both S6 suites. Required `native` succeeds for both exact-head images and uploads
  `m11-native-linux-64` with executable modes preserved in `native.tar`; S2 supplies its full self-check/metadata
  evidence, not just S6's copied bytes.
- S3/S4 publish `m11-release-support-linux-64` from the **same successful source run and commit**: verified kit,
  matching native records, API/sources/testkit/platform Maven outputs and generated shipped-dependency metadata.
  Their relink/template/consumer proofs remain their own gates. The handoff schema is in the bundle guide.
- Dispatch `bundle.yml` for that head/run. It must build and relocate the actual locked PostgreSQL/PostGIS runtime,
  initialize/query only the 55473 `*_test` cluster and stop cleanly; run all converter endpoints inside a Linux
  network namespace with only loopback; validate the real complete layout; and upload the archive, archive digest,
  release manifest and generated notices. Record the job URL and artifact identity/digest here.
- Finish M9's dependency/plugin composition and S7's actual first-start/native/JVM installation proof. This workflow
  declares Linux x64 only; the existing macOS artifact-validation handoff and other platform producer evidence stay
  open. A Linux result alone does not accept a macOS artifact. Review explicit unstated package metadata before
  release; this generated report is not a legal compatibility decision.

Commit split: `25c971b6e4` (**Build isolated PostgreSQL and converter runtimes**) owns the two runtime wrappers,
`bundle_common.py`, `runtimes.py`, `offline_converter.py` and `test_runtimes.py`. `96341b84b6`
(**Assemble complete releases from CI producer artifacts**) owns `assemble.py`, `release_layout.py`, the retired
`server.sh`, `test_release.py`, the bundle guide and developer-guide link. This ledger is its own evidence commit.
The final enforcement-only commit **Assemble validated Linux bundles from CI artifacts** owns only
`.github/workflows/{next,bundle}.yml` and must land as the coordinator's separate PR. No `project/enforcement`,
compiler plugin, canary, architecture suite or owner file changed. No additional enforcement edit or migration §6
decision is required by S6. All lane commits are signed; the coordinator owns pushes and exact-head CI evidence.

## 8. S2 evidence

S2 retains the build's two Runtime jar command exports and implements preparation in `scripts/bundle/native.py`.
It refuses legacy metadata recursively, duplicate module files, malformed documents and stale metadata bytes in
Runtime jars. Sloth is mandatory; original jars and classpath order are preserved. The cache key includes input,
Sloth, verifier and the ordered hierarchy digests. Cache hits are checked against output digests and verified again.
Only verified outputs receive receipts and a prepared command. The builder checks those receipts before invoking
native-image, including the digest of each image's consolidated tracing output passed to the builder.
`SlothVerify.java` restores invalid rewrites, rechecks them, and fails on unresolved changed classes or
a changed class inventory. ADR [0075](../../docs/adr/0075-prepare-verified-runtime-jars-for-ci-native-images.md)
records the route and boundaries.

Both application entry points guard configuration loading on the main platform thread. The server sets Netty's
unpooled allocator before initialization and uses NIO; its self-check examines the actual allocator/channel classes,
requires the web assets/build id and reads every indexed migration. Both self-checks resolve the JDK's winter and
summer rules for Warsaw and New York and Kathmandu's +05:45 offset. CLI checks its reference configuration and wire
records. The resource reader is storage's existing typed API, now public; it closes its stream and reports absence.
The existing module edges suffice. No `project/enforcement/` file, architecture suite, compiler plugin or canary
changed.

| local JVM check | result |
|---|---|
| pinned GraalVM toolchain provision | downloaded macOS aarch64 JDK 25.0.5.1 (GraalVM 25.6.5.1); SHA-256 matched the existing pin; no pin change |
| `native.py check` | passed: CLI, server, plugins-media and plugins-ai-http each own one consolidated file |
| native mechanics suite (Python with pinned JVM fixtures) | 16 passed, 0 failed, 0 skipped; 164.167 s; includes the tracing-to-builder handoff and changed-metadata refusal; fake builders are orchestration evidence only |
| runtime model suites including startup thread/tzdb | 49 passed in 9 suites, 0 failed, 0 ignored; sbt client initially started on Java 22 |
| startup thread/tzdb suite on the pinned JVM | 2 passed, 0 failed, 0 ignored; JUnit records JDK 25.0.5.1 |
| `bash scripts/enforcement/format-check.sh` | passed with Java 25; invalid-source canary failed as required; all 3,244 sources formatted/parseable |
| workflow lint / diff whitespace / mechanics secret scan | `actionlint`, `git diff --check` and gitleaks passed |
| import-conventions audit | passed: 10 changed Scala files inspected, 0 require package/import changes; the original sandboxed invocation passed on retry after an initial BSP startup timeout |
| documentation targets | passed: all 6 relative links and repository-file macro targets resolve |
| CLI compile and self-check suite on the pinned JVM | passed: 2 tests, 0 failed, 0 ignored |
| server compile and self-check suite on the pinned JVM | passed: 5 tests, 0 failed, 0 ignored |
| storage resource suite on the pinned JVM | passed: 2 tests, 0 failed, 0 ignored |
| `architecture/testOnly *` on the pinned JVM | passed: 26 tests in 13 suites, 0 failed, 0 ignored; 104 s including dependency test compilation |
| pinned Sloth assembly and real Runtime jar preparation | built Sloth `ed68a4abad1f5c098a7ff48a30c273b8791e5a69` on JDK 25.0.5.1; verified all 81 CLI and 249 server jars; 0 restored classes |
| real Sloth cache reuse | both classpaths reused cached output and verified it again; neither cache run invoked the patcher |
| tracing-agent runs over original and Sloth-patched Runtime jars | both JVM entry points passed `--self-check` on both classpaths; one consolidated output per run; no database or server required |
| per-module metadata regeneration | committed the pinned-agent merged output from the patched JVM checks: CLI 728 reflection records/8 resource records; server 356/49; no local paths in either document |
| regenerated metadata diff and Runtime packaging | all prior registrations retained, with additions and agent ordering; adds JDK timezone-provider discovery and V117's indexed migration resource; refreshed Runtime jars match the source metadata bytes for both applications |
| native images and binary self-checks | not built locally; evidence must come from CI as specified below |

The initial server test compile reported `E007: Found: Null; Required: java.io.InputStream` in a classloader
fixture. The fixture now declares the JDK's nullable return type, `InputStream | Null`; all targeted application,
resource and architecture checks above reran successfully on the pinned JVM. No suppression or rule edit was used.

The separate final workflow commit changes only the `native` job in `.github/workflows/next.yml`. After the
coordinator pushes this branch and opens its PR, that job must select the exact branch head, provision 8 GB of swap
before JVM compilation, build the pinned Sloth assembly, run the mechanics suite, prepare and verify both Runtime
jar classpaths, then trace both JVM self-checks on those patched classpaths. A second preparation uses and verifies
the cache and attaches the tracing output: the patched server trace registered `moduload.Priority$`, which the
unpatched trace had not registered. The job then builds `histmersion` and `histmersion-server` sequentially and runs
each binary's `--self-check`. The uploaded
`native-linux-x64-<head>` artifact contains the two executable images in a tar archive, consolidated tracing output
and per-image evidence JSON with head, binary SHA-256, ordered Sloth input/output identities and self-check output.

Native evidence is **pending** until the coordinator records the exact head, `native` job URL, artifact identity
and both binary digests/output here. No local image build or branch push was performed. A green JVM run or a fake
builder does not satisfy this native acceptance. Self-check tracing covers startup; M9's final application closure,
full #120 validation and S7's installed smoke remain pending. No new owner decision or migration §6 difference is
proposed by these mechanics.
S4 proposes no migration §6 difference. Its producer/enforcement commit includes the platform contract and kind
table needed by that build. The CLI/template/offline-check implementation follows it. A separate enforcement
commit then wires the implementation into CI. The coordinator owns pushing and landing these changes; this lane
does neither.

S4's commit file groups, in landing order:

1. **Stage the plugin repository and enforce platform parity**: `project/enforcement/PartExtras.scala`,
   `PluginRepository.scala`, `PluginRepositoryChecks.scala`; `modules/plugin-api/plugin-platform.txt`;
   `modules/cli/src/main/resources/plugin-templates/kinds.tsv`.
2. **Generate next plugin projects and verify them offline**: the remaining `plugin-templates/` resources;
   CLI `PluginProjects.scala`, `histmersionCli.scala` and `PluginProjectsSuite.scala`;
   `scripts/bundle/plugin-template-check.sh`, `plugin_template_check.py`, `tests/test_plugin_templates.py`;
   this acceptance ledger and `rewrite/m11/plugin-repository.md`.
3. **Check installed plugin templates in the required CI jobs**: `.github/workflows/next.yml` only.
4. **Record the completed S4 checks and signing limitation**: this acceptance ledger only.
## 5. S3 partial implementation and resolver blocker
## 5. S3 kit, resolver and JVM evidence

Enforcement commits `b25c4b15ff` and `696c955119` add the kit producer and require the resolver entry point.
Owner-approved edge commit `72774e50cc` (2026-12-21) adds only `plugin-resolver` → `util-storage-infra`, its
architecture assertion and the modules table line. The coordinator lands that edge separately first.
Storage commit `54686cfd42` keeps foreign file references, repository URIs and file names inside `util.storage`.
Resolver commit `27269c338d` reads, stages, copies, hashes and records files through storage. XML and ZIP parsing
consume bytes already read through storage, with external XML access disabled. Expected refusals are typed problems;
unexpected exceptions become faults only through `Faults.Caught`. CLI output never renders exception messages.

The real producer assembled **249 ordered Runtime jars**, patched by Sloth and verified before inclusion.
It emits portable metadata, complete checksums, the exact GraalVM pin, main class, native options and resolver
Runtime jars. S2 still owns using the patched classpath for native-image commands.

Launcher commit `5ced3a76a1` validates complete checksum coverage, safe paths, regular files, classpath closure
and the required JDK major before launching Java. It preserves classpath order and uses next's existing host
for provider discovery. The real-kit suite additionally checks every checksum, inventory/classpath closure,
every uncompressed JAR entry for checkout paths, repeated assembly byte/mode identity, and the shipped resolver
on its declared classpath alone. Its HTTP test relocates the kit under a path with spaces, uses scratch home,
config, logs and data, disables bundled runtimes and seed import, binds to port 0 and requests `/api/health`
against a disposable `*_test` database on port 55473. The converter URL cannot reach an existing converter.

| local check | result |
|---|---|
| resolver compile and tests | passed; 9 tests, 0 failed, 0 ignored |
| storage model tests | passed; 10 tests in 3 suites, 0 failed, 0 ignored |
| real kit assembly | passed; 249 ordered jars; first full assembly 757 s |
| complete kit checkout-path scan | passed, including uncompressed JAR entries |
| `test_jvm_preflight.py` | passed; 15 tests, 0 failed, 0 skipped |
| `kit-scripts-test.sh --jvm-only` | passed; 7 checks, 0 failed, 0 skipped on stock Bash 3.2 |
| Bash syntax / ShellCheck | passed for the launcher and shared helper (`shellcheck -s bash -x -P scripts/bundle`) |
| format check | passed, including the failing format canary |
| import conventions | passed; 6 changed Scala files inspected, 0 require changes |
| final real-kit suite and repeated assembly | passed; 6 tests, 0 failed, 0 skipped; 281.517 s; every file's bytes and mode identical across builds |
| `architecture/testOnly *` | passed; 27 tests in 13 suites, 0 failed, 0 ignored; 608 s including dependency compilation |
| root `Test/compile` | passed; 145 s |
| gitleaks | passed; no leaks in `origin/next..HEAD`; repeated after the evidence commit |
| native image/relink | **CI-proved** only; evidence pending; no local native-image invocation |

The health check also passed separately with the explicit lane URL for `histmersion_m11_s3_test` on port 55473
(14.295 s). The test terminated its own JVM and removed its relocated install. The lane database was dropped,
and the test-cluster catalogue confirmed it absent. The lane's sbt server was shut down.

No frozen master answer was recorded or changed: **0/0**. No migration §6 difference is proposed. The broader
plan's native swap/rollback and complete M9 plugin closure remain pending. The signing/TCC/install sections of
the retained shell suite belong to S5 and are not claimed proved by its scoped JVM run. No push, local native
build or live-install change was performed.

## 9. S7 smoke and §2.6 handoff evidence (2026-12-26)

Base `next` at `e54dd8ca52` (M11 S3's portable kits and JVM mode, the plugin inventory, relink through it, CLI
plugin management, SPI 24). The commands, the isolation and the order of the run are in
[the bundle guide](../../scripts/bundle/README.md#smoke-test-beside-the-live-install-m11-s7); the handoff's rules
and steps in [its section](../../scripts/bundle/README.md#the-cut-over-handoff-of-settings-environment-and-plugins-m11-26)
and the runbook's §5.5. Frozen-answer count **0/0**; no migration §6 difference is proposed.

| check | result |
|---|---|
| inputs, built on the pinned JDK with sbt at 4 GB | `server/relinkKit` (249 jars, Sloth `ed68a4abad`), `cli/nativeImageCommand` (the CLI's class path, nothing linked), `plugin-fixtures-hello/package`: 449 s; `server/pluginRepo`: 102 artifacts, 20 s |
| `smoke.sh --mode jvm` over `stage-jvm.sh`'s bundle, beside the running live install | passed, 52 s: unknown flag exit 1, both self-checks, V109–V117 on a fresh `smoke_*_test`, no key and a wrong key 403, CLI without token exit 2, `health`/`about`, 161 MCP tools, note import, article, search, `/source` and `/article` pages 200, `state`, backup and `restore --force` (the later source answers 4), `--correct-spans` (0 corrected) with the server stopped, `plugin add` hello (SPI 24, registered), `rebuild --jvm`, restart with hello registered, `rm`, `rollback` to the bundle's server, stop with no process left |
| `smoke.sh --mode native` over the same stage (the JVM launcher standing in for the image) | passed, 53 s: the native-mode path, including the rollback's byte comparison of `bin/histmersion-server` |
| the live install | after every run: `bin/`, plugins, settings directory, LaunchAgent plist, launchd state and pid, `/api/health` 200 compared unchanged by the script; the settings file, plist, both plugin jars and the server binary also checked by SHA-256 outside it (5/5 OK); no scratch database or directory left |
| refusals | the live bundle path and `HISTMERSION_SMOKE_HTTP_PORT=8000` exit 2 before anything starts |
| `test_smoke.py` / `test_handoff.py` | 17 and 17 passed, 0 failed, on Python 3.15.3 and macOS's 3.9.6 |
| `handoff.py plan` on the owner-shaped fixture | `env:` secrets renamed under `HISTMERSION_PLUGIN_SECRET_` and their variable moved; `oa-index` carried to the four successors (a key none declares left and named), its `plugins.order` entry and variable likewise; a commented-out line untouched; the candidate's server read the planned settings (`--plugins`, SPI 24); a settings file with an unknown key: exit 3 |
| `handoff.py plan` on a copy of the live settings and plist | nothing to rewrite (no `env:` reference, no `oa-index`), all 5 service variables read by next's settings, 2 backups and 1 bundle kept, both installed jars matched to their rebuilds; the candidate read the settings; live files unchanged by SHA-256 |
| `handoff.py plugins` (oabooks and scadu 0.4.1, `next-spi`) | publish against next's `maven/` passed; copies of master's `oabooks-0.2.2.jar` and `scadu-0.2.1.jar` removed, the new jars added: both `registered` on SPI 24, `plugin rebuild --check` passed with 2 dependency jars; **their own tests fail to compile** (5 errors each) on `Grants.Digest` and `plugin-host.approved-grants`, the security branch's grant approval, not on `next` |
| ShellCheck, `bash -n`, actionlint, `git diff --check`, gitleaks | passed |
| native images, native relink, converter OCR, Postgres first start | not run locally: **CI-proved** only, pending |

**Native mode.** CI's bundle job (runbook T1), or the owner on a Mac, assembles the complete bundle from the exact
head's `native` artifacts with `assemble.py`, unpacks it under `target/`, starts the test cluster on 55473 and runs
`bash scripts/bundle/smoke.sh <bundle> --mode native --native-relink`. The converter step runs only when the bundle
carries `converter/`. The format job's enforcement commit runs the two pure suites; wiring the full smoke into the
bundle workflow is T1's.

**Found, not fixed here (the owner's decision is needed).**

- **No PostgreSQL supervision on `next`.** `runtime.*` relocates the bundled `pg/` but nothing starts it: there is no
  `initdb`/`pg_ctl` in `next`'s modules, and the inventory's `histmersion-pg-*` loop is unticked
  (`inventory/background.md`). The installer writes the bundled `db.url` on 5433, which master's server starts today;
  after the cut-over nothing would. The smoke therefore uses only the test cluster. Either M1 supervision lands before
  the cut-over, or the cluster gets its own LaunchAgent.
- **The owner's plugins and the security branch.** 0.4.1 targets the grant approval and secret prefix of the
  unlanded security branch. Against `next` they build and register, but their tests do not compile; when that branch
  lands, each plugin will need the owner's grant approval (`plugin-host.approved-grants.<id>`), which `handoff.py`
does not write yet.
- The smoke's key-based access uses `next`'s `auth.api-key` with loopback authenticated; it already holds for the
  security branch's `owner.key` flow, whose MCP assistant key it does not check yet.
