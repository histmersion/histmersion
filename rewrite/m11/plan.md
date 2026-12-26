# M11 plan: Packaging (written 2026-12-20)

M11 delivers the Packaging row of [the roadmap](../roadmap.md) and every line of
[the packaging inventory](../inventory/packaging.md). M9 is the dependency for accepting the complete release;
artifact staging, script isolation and registry projection can start against the pieces already on next.
[acceptance.md](acceptance.md) records evidence separately from planned checks. This plan establishes no native,
installer or cut-over equivalence.

## 1. Sources and boundaries

Audit base: `next-base` at `9139487d72`; master read with `git show origin/master:<path>` at `f232071fa7`.
The specification is master's `scripts/bundle/` (including its five shell suites), `justfile`,
`project/{NativeImage,Sloth,SlothLookup,PluginRepo}.scala`, the `relinkKit` and `pluginRepo` definitions in
`build.sbt`, CLI `Plugin{Template,TemplateKinds,Repository}.scala`, `tools/gen-cli-docs.sh`,
`docs/{Justfile,mkdocs.yml,main.py,requirements.txt}`, and ADRs 0001–0008, 0012, 0013, 0031, 0033 and 0035.
Read master's Scala for behavior; do not copy it. Retained shell scripts and non-Scala assets are reusable inputs,
not evidence that they work with next's SPI or operations.

Next's `project/enforcement/NativeImage.scala` uses `Runtime / fullClasspathAsJars`; `PartExtras` names its outputs
`target/native/histmersion-server` and `target/native/histmersion`. Master instead discovers
`histmersion-cli` in `target/out`, builds while assembling, and calls `server/relinkKit` and `server/pluginRepo`.
The retained `scripts/bundle/server.sh` still does that: **do not use it to stage next**. S2/S6 replace that entry
point after its producers exist. Next has the runtime scripts, seeds, docs source, operation catalogues and a
native proof on the owner's Mac (ADR 0117; CI's `native` job was dropped on 2026-12-26), but no complete next relink-kit/repository/template production chain. `THIRD-PARTY.md`
is absent at this base; S6 must generate it from the shipped dependency set, not copy master's stale report.

All slices obey these boundaries:

- No native-image builds in a lane, including installer defaults, relink tests or smoke paths that would link an
  image. The owner's pre-push queue and nightly build of next on the owner's Mac own image builds and their
  self-checks (ADR 0117; CI no longer builds them). Native evidence names the exact head and that build's log;
  until recorded it is pending, not a lane's success. Older ledger entries say **CI-proved** for the same thing.
- Never touch the live install or live data. Staging is confined to fresh directories under `target/bundle/`.
  Installer tests use an isolated home, service files and command fakes; no real service or user keychain calls.
  Database-backed checks use only port **55473** and names ending `_test`. Master's smoke port 15433 and old
  developer port 55432 are specifications to adapt to this lane's test-cluster rule, not ports to use here.
- Generated metadata is one `reachability-metadata.json` per module on the pinned JDK. No hand-maintained split
  metadata, new reflection, suppressed diagnostics or optional failing jobs. Keep `.sdkmanrc` and the GraalVM pins
  coordinated. Sloth's output is verified before it enters the kit or an image.
- Enforcement changes under `project/`, `scripts/enforcement/`, `.github/`, `build.sbt` or architecture tests are
  separate enforcement commits/PRs. The coordinator lands and pushes; this lane does neither. No change to owner
  hooks, settings, signing keys, compiler plugin or canaries is needed by S0/S1.
- A packaged helper is not accepted merely because its bytes were copied. Laws and failure tests accompany each
  producer, and runtime checks accompany the slice that connects it. Any behavioral difference needs an owner
  decision in [migration §6](../migration.md#6-intended-differences-filled-during-the-rewrite-decided-by-the-owner).

## 2. Slices and dependencies

Each slice is a PR into `next`, split into enforcement and implementation PRs where necessary. “Now” permits the
named independent work; it does not waive later acceptance dependencies. Milestone numbers refer to their plans.

| slice | builds and mechanical proof | dependencies outside M11 | M11 dependencies; start |
|---|---|---|---|
| **S0 — Plan and source audit** | this plan; inventory-to-proof ledger; explicit migration/cut-over handoff | roadmap, packaging inventory, migration §4–6, master's packaging and M10's plan template | **now; delivered here** |
| **S1 — Stage next's native payload** | `stage-native.sh`: copy next's two existing native output names, launch/relink helpers, licence/notices and tracked seed assets into a fresh stage; no build or execution; isolated tests of layout, modes, identical repeated outputs, source preservation, path refusal and failure cleanup | M0/M1's existing native output contract; existing M6 seed assets; **no M9 dependency** | **now; built here**. This is a payload stage, not a complete installable bundle |
| **S2 — Native images, metadata and Sloth** | both application images over Runtime jars; tracing-agent regeneration/check of one metadata file per module; fail on legacy files; Sloth before native-image, verified output and cache keyed by input plus Sloth; server/CLI `--self-check`, JDK tzdb/resources, eager main-thread config, Netty unpooled NIO; CI evidence per image | M0 native infrastructure; M1 startup/resources; M4/M6/M7 plugins; final M9 S4/S5 providers/runtimes and S15 composition | **now** for build/metadata/Sloth mechanics; final reachability and application self-checks **wait for M9**. Enforcement changes land first in their own commits |
| **S3 — Relink kit and JVM mode** | ordered Sloth-patched jars, native args, `kit.json`, `SHA256SUMS`, exact GraalVM version, main class and resolver tools; portable kit with no checkout paths; JVM preflight; local/prebuilt/JVM choice, previous-binary reuse, one relink lock, self-check before swap, records travel with binary, rollback on health/digest mismatch; deterministic kit and classpath laws plus fault-injected shell suites; actual native relink CI-proved | M4 host, scanner, dependency resolution and current capture-checked SPI; M9 S4/S5 runtime/provider jars and S15 composition | S2; **now** for kit format/JVM/fake-toolchain tests; complete plugin/classpath closure **waits for M9** |
| **S4 — Installed Maven repository and plugin templates** | produce API jar/sources, platform POM and testkit with checksums from next's build; platform versions equal shipped versions; copy/install into the user's Maven repository; `plugin new` for every registered kind; `plugin-template-check.sh` compiles, tests and publishes every kind in an isolated home/cold cache, with no machine paths or accidental host dependencies; ordinary external consumer compiles without experimental publication flags | M4 API/host/testkit and collection kinds; M6 gazetteer/event kinds; M7 media kinds; M9 S4 HTTP AI and S5 CLI runtime kinds; current `design/plugins.md` compiler policy | S3; repository/template mechanics can start **now**; complete kind matrix **waits for M9 S4/S5**. Do not retain master's fixed five-kind list as the coverage proof |
| **S5 — Installers, signing and provenance** | macOS LaunchAgent, Linux user unit, uninstall, config/template paths and environment preservation; insert bundled `db.url` only if absent, keep an explicit URL and backup; local/prebuilt/JVM install and fallback; macOS optional local identity, untrusted by default; optional GPG provenance verified on every start; reject changed binary/plugin manifest; isolated Bash 3.2 tests for first install, reinstall, failure and uninstall | M1 config precedence and explicit database URL; M4 plugin provenance/guard; no M9 dependency for mechanics | S1/S3/S4 for full installer integration; **now** for config/service/signing tests. Local native mode tested with fakes; real native mode CI-proved |
| **S6 — Runtimes and complete bundle assembly** | connect S1 to CI artifacts, kit and Maven outputs; relocatable pixi PostgreSQL/PostGIS, first-start relocation; standalone Python converter with docling/pymupdf4llm/models, offline conversion/thumbnail/inspect/health; seed data/pins only, no builders/testdata/external extracts; licence and generated third-party notices; validate complete layout before publishing an archive; source/target platform match and missing-input refusal; retire master's build-during-assembly path | M1 runtime supervision/relocation, M4 converter/ingest, M6 seeds, M7 figures/thumbnails; M9 final dependency/plugin set | S1–S5; runtime/assembly mechanics **now**; release-complete artifact and notices **wait for M9 S15** |
| **S7 — Bundle smoke beside the live install** | adapt `smoke.sh` to next's operations and test-cluster guard; isolated install/config/home/keyring, non-live HTTP/converter ports and only `*_test` DBs on 55473; self-check before runtime, health, CLI, source/article pages, MCP tools/list, `state`, scripted agent probe, offline converter, plugins, clean shutdown and cleanup; native and JVM mode; preservation of pre-existing install/config/service state | M1 lifecycle/health; M3 source; M5 article; M8 backup/bundle cross-reading; M9 S7 runs, S12 state, S15 integration; M10 final web assets | S2–S6; harness can start **now**; end-to-end acceptance **waits for M9/M10** and CI-built artifacts. No real provider/vault credentials |
| **S8 — Reference pages from the registry** | generate CLI usage/arguments, REST operation index/OpenAPI links, MCP tools, configuration and role/tool tables from the same declared catalogues/settings/roles used in production; generator/check mode, total stable order, surface exclusions with reasons, descriptions/Markdown escaping; tests prove registry coverage, determinism and stale-page refusal; no native binary required | M1 operation/settings registries already available; M2–M8 owner catalogues; M9 S3 tool grants/roles and S15 final registry | **now** against landed catalogues; final regeneration **waits for M9**. No second handwritten endpoint/command inventory |
| **S9 — Docs site and screenshots** | strict Zensical build and every link/anchor checked; all user-guide sections, `llms.txt`, writing/visualization guides and inherited ADRs accounted for; install/plugin/native/contributing guides use next's actual commands; M10 screenshots; clean-tree stale-generation/link check | M9 final automation behavior, M10 S12 screenshots and layouts, M12 #87 refresh; M1–M8 accepted operations/settings | S4/S5/S7/S8 for final examples; site/link infrastructure and retained prose audit **now**; automation prose/screenshots **wait for M9/M10** |
| **S10 — Developer tooling, CI and cut-over handoff** | restore next recipes for bundle, test DB, affected tests, licences, format, docs, cli/api docs and `.mcp.json` from configured public URL; pinned sbt/sbt-kubuszok and per-checkout cache; forked `*_test` groups and no skipped tests; converter/scripts/build/lint/test/shards/browser/Chromium+Firefox/budgets/native-scripts jobs and on-demand platform bundles; inventory closure check and M12 rehearsal inputs | M0 enforcement/CI, M1 DB guard, M10 browser/budgets; all M9 integration and M12 rehearsal owner | tooling/CI audit **now**, final closure after S0–S9 and M9. Every workflow/build/enforcement change has its own commit; native images built by the owner's pre-push and nightly builds (ADR 0117), never in a lane |

Start order: S0/S1, then independent S2 mechanics, S5 isolation, S8 generation and S9 link checks. S3 and S4 follow
their producers; S6 integrates them. S7 and S10 close the release after M9's final composition and M10's assets.
There is no need to block S1 on an unfinished automation operation or a new build rule.

## 3. S1 contract and proof

Run `bash scripts/bundle/stage-native.sh <stage-name> [native-dir]`. The default input is `target/native/`;
an explicit input directory allows CI artifacts unpacked elsewhere. Both inputs must be nonempty regular executable
files named `histmersion` and `histmersion-server`. No name search, image build, self-check, service, network or
signing command runs. The copied scripts are reused assets; S3/S5 prove their next-specific execution later.

The destination is exactly `target/bundle/<stage-name>` within this checkout. Names cannot start with a dot or contain
path separators, whitespace or shell syntax. Existing destinations and symlinked staging parents are refused.
Only a newly created stage is removed after failure. The binary bytes are preserved; executable assets get 0755,
data 0644. The inputs are not changed and repeating into another fresh name yields identical bytes and modes.

Seeds come from Git's tracked `db/{places,periods,gazetteer}` inventory, excluding builders, Python caches and
`testdata`. This preserves seed data, licence/readme files and extract pins while excluding local downloads that
must not ship. A missing tracked asset refuses staging. The three required root seed assets are checked explicitly.
The stage includes `LICENSE` and `NOTICE`; it intentionally cannot be called a finished release until S6 adds the
generated third-party report, runtimes, kit and repository. No build record falsely claims this machine linked a
downloaded binary. No fixture executable is native evidence.

Proof: `/bin/bash -n scripts/bundle/stage-native.sh` and
`python3 -m unittest discover -s scripts/bundle/tests -p 'test_stage_native.py' -v`. The suite makes disposable Git
fixtures under `target/`, uses `/bin/bash` (Bash 3.2 on macOS), space-containing paths and executable inputs that
exit with an error if run. It checks the complete staged file set, output modes, copy determinism and refusal
invariants. It needs no database, native artifacts, user settings or external service.
The required `format` CI job invokes the syntax check and suite in a separate enforcement commit. It adds no
architecture edge or library change; the coordinator can land that commit after the staging implementation.

## 4. Cut-over and rollback handoff

[Migration §5](../migration.md#5-cut-over-and-rollback) stays authoritative. M11 supplies independently installable
old/new bundles, explicit install/config/data/service locations, prebuilt and JVM selection, exact image/kit/repo
identities and checksums, and smoke commands usable on a fresh restored copy. It preserves the user's config,
LaunchAgent environment, backups, plugins and old binary. Third-party plugins rebuild against next's SPI; retained
first-party jars and generated role/tool definitions must match the shipped registry.

M12 performs two rehearsals: side-by-side install, read-only data check, §4.4–4.6 read/write and cross-reading proof,
stop/uninstall, and old-app rollback. Packaging must allow the one-time `--correct-spans` command **before** the
service starts, V117-only startup, health/search/source/article/MCP/state/scripted agent smoke, workspace
skills/hooks/`.mcp.json` update and the two-week rollback window. No installer here runs those live-data steps.
The old/new backup and bundle formats remain cross-readable; packaging must neither relocate the live database
nor silently initialize a replacement one. M12 owns the live session and §6 decisions; M11 provides the artifacts
and isolated commands, not a claim that cut-over has happened.

## 5. Owner questions and risks

No owner decision blocks S0/S1. S1 changes no application operation, stored shape or installed behavior, so it
proposes no migration §6 row. Record any later incompatibility in the owning slice before closure.

The outstanding decisions are release-time evidence and coordination: the coordinator must attach the native build's
log and image identities for the exact release head, and M12 must schedule its owner-present rehearsals. Master's
on-demand macOS/Linux bundle matrix and next's Linux-only CI policy need reconciling in S10: propose Linux required
CI plus owner-run macOS artifact validation, or take an explicit macOS runner policy change to the owner. Never add
a macOS workflow contrary to the current rule. A Linux green job alone does not prove a macOS installer/native
artifact.

Primary risks are omitted runtime dependencies in generated metadata, stale classpath/SPI versions in the kit and
platform POM, a template kind missing from the old script's fixed list, source paths or external extracts leaking
into a release, service start before span correction, and a smoke script accidentally reaching a live service.
S2–S10 each carry the corresponding failing check; none is resolved by marking the inventory complete early.
