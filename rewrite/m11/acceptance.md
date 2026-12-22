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
| S8 generated references | met locally against landed catalogues; §7 | regenerate against M9's completed registry, as plan §2 requires |
| S9 docs site | notYet | strict link/anchor build, full page inventory, M10 screenshots and current examples |
| S10 tooling/CI/handoff | tooling and handoff implemented; final release closure notYet | local evidence in §5; S8 generators, S6 complete bundle, exact-head CI/platform evidence and the M12 rehearsal record remain open |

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
| `.mcp.json` from configured public URL via `just mcp-json` | S10 | implemented; URL/path/trailing-slash, JSON round-trip, idempotence and symlink/refusal fixtures in `test_tooling.py`; scratch outputs only |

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
