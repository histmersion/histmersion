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
| S2 native images/metadata/Sloth | notYet; native evidence **CI-proved** only | exact-head native job URLs, image identities, generated metadata, Sloth verification and self-check output |
| S3 kit/relink/JVM | notYet; native relink evidence **CI-proved** only | ordered portable kit, checksums/manifest, fake failure matrix, JVM startup, CI native swap/rollback |
| S4 Maven repository/templates | notYet | next API/sources/platform/testkit artifacts; every kind built/tested/published by template check |
| S5 installers/signing/provenance | notYet | isolated macOS/Linux install/config/env/uninstall cases and start-time signature verification |
| S6 runtimes/complete assembly | notYet | complete validated bundle, PostgreSQL/PostGIS relocation, offline converter, generated notices |
| S7 smoke beside the live install | notYet | isolated next bundle native/JVM smoke, preserved existing install/service/config, recorded cleanup |
| S8 generated references | notYet | registry coverage/determinism/stale-page tests and current generated pages |
| S9 docs site | notYet | strict link/anchor build, full page inventory, M10 screenshots and current examples |
| S10 tooling/CI/handoff | notYet | recipes, required jobs, inventory closure and reproducible M12 rehearsal inputs |

## 2. Inventory ledger

Every checkbox in the source inventory has a row. A partial row names what remains; it is not ticked on the basis
of S1 alone. Slices can start as listed in plan §2; final M9-dependent evidence remains notYet until recorded.

### 2.1 Native images and JDK

| inventory row | owner | state and acceptance proof |
|---|---|---|
| both binaries from Runtime classpath; generated per-module reachability metadata; no legacy split files | S2 | notYet; **CI-proved**: both application images, exact-head artifacts, tracing-agent/generated-metadata validation and legacy-file refusal |
| GraalVM CE 25.6, coordinated `.sdkmanrc`/URL/SHA-256 pins, full #120 validation | S2 | notYet; verify actual pinned JDK/release before CI build; #120 not closed by this plan |
| Sloth pre-3.8 lazy vals, verified by `SlothVerify.java` | S2/S3 | notYet; patch/verification fixture failures, input+Sloth cache invalidation; image/relink execution **CI-proved** |
| `--self-check`, JDK tzdb and resources | S2/S7 | notYet; **CI-proved** native checks including non-hour-offset zone and missing-resource refusal |
| Netty unpooled/pure-Java NIO, main-thread eager config | S2 | notYet; startup/config thread and transport assertions, **CI-proved** image startup |

### 2.2 Bundle

| inventory row | owner | state and acceptance proof |
|---|---|---|
| `bin/`, `libexec/`, ordered Sloth `kit/`, args/manifest/checksums, `maven/`, runtimes, seeds, licence and third-party notices | S1/S3/S4/S6 | partial: S1 stages next-named binaries, helpers, tracked seeds, LICENSE/NOTICE; kit, Maven repository, runtimes and generated THIRD-PARTY remain notYet; S6 rejects an incomplete release |
| pixi conda-forge PostgreSQL/PostGIS, first-start relocation | S6/S7 | notYet; relocate a disposable runtime, init/query PostGIS on 55473 in `*_test`, clean shutdown; no live cluster |
| standalone Python converter, docling/pymupdf4llm, `/convert`, `/thumbnail`, `/inspect`, `/health` | S6/S7 | notYet; relocated offline runtime/model tests and actual endpoint fixture smoke |
| macOS LaunchAgent/environment, Linux user unit, uninstallers, user config/template; fill absent `db.url`, keep existing URL | S5 | notYet; isolated first-install/reinstall/explicit-and-absent URL/environment/backup/uninstall tests; preserve effective settings and permit pre-start span correction |
| Bash 3.2 scripts and machine-isolated tests | every script slice | partial: S1 uses `/bin/bash` in disposable checkout fixtures; existing five shell suites must be adapted/run for S3/S5, with real service/keychain commands blocked |
| optional macOS local signing identity, untrusted by default; GPG provenance checked every start | S5 | notYet; fake-keychain isolation, temporary keyring positive/changed/missing/wrong-key cases; verification on the installed service path |
| `smoke.sh` end to end beside live install | S7 | notYet; native and JVM smoke from complete CI artifacts, scratch state/ports only, original install/service/config unchanged, cleanup verified |
| `plugin-template-check.sh` for every `plugin new` kind | S4 | notYet; enumerate next's complete kind registry including M9, cold-cache test/publish without warnings/skips, jar/POM contents and no host paths/dependencies |
| `.mcp.json` from configured public URL via `just mcp-json` | S10 | notYet; URL/path/trailing-slash fixtures; generate in scratch, no live workspace edits |

### 2.3 Developer tooling

| inventory row | owner | state and acceptance proof |
|---|---|---|
| pinned sbt 2.1 and sbt-kubuszok, per-checkout cache, server recipes | S10 | notYet; generated build/settings and recipe checks; follow current pins rather than regress to inventory-era patch versions |
| `just test-db`, `test-it`, affected `test-quick`, forked groups and TestDb refusal | S10/M1 | notYet; task checks and invalid DB/port refusal; this lane uses only 55473 and `*_test`, not inventory-era 55432 |
| licences/AGPL compatibility/THIRD-PARTY, fmt/fmt-check, docs, cli-docs/api-docs | S6/S8–S10 | notYet; notices from actual shipped dependencies, license check and runnable recipes with stale-output refusal |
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
| reference: generated CLI, REST index, MCP, config, lint, skills, troubleshooting | S8/S9 | notYet; registry/settings/role coverage and determinism/stale-output checks, prose links validated |
| contributing: architecture/docs/native-image; ai-assistant, legal, responsible-use, llms.txt | S9 | notYet; full page inventory, license text, next commands and links |
| screenshots; `just docs-build` checks every link | S9/M10 S12 | notYet; current phone/tablet/desktop screenshots; strict clean build rejects broken links/anchors |
| writing-guide and visualization-guide | S9/M9 | notYet; preserved assets, role/workflow consumption and links checked |
| inherited ADRs | S9 | notYet; compare retained records with `design/README.md`; no inventory-era count used as an exemption |

### 2.6 Migration handoff

| requirement | owner | state and proof |
|---|---|---|
| preserve config/env, backups/bundles, user plugins and old bundle | S4–S7 | notYet; isolated reinstall and SPI rebuild tests; M8 cross-reading evidence linked |
| allow pre-start span correction, only V117 at normal startup | S5/S7/M12 | notYet; isolated installer/start ordering and existing migration guard; no live operation here |
| health/search/source/article/MCP/state/agent probe | S7 | notYet; scripted, isolated smoke over actual complete artifact |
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

## 4. Differences and owner decisions

No migration §6 differences proposed by S0/S1. No owner decision blocks the built slice. The macOS artifact/CI
policy decision and exact-head native artifact evidence are in plan §5; neither is silently treated as proved by
staging fixture binaries. The separate enforcement commit changes only `.github/workflows/next.yml` to run S1's
syntax check and suite in the required `format` job; it must follow the staging implementation when landed.
