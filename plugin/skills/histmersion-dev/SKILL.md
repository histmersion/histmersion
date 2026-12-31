---
name: histmersion-dev
description: Build, test and package the Histmersion Scala codebase on next — the parts and the enforcement that fails the build, sbt 2 under a 4 GB heap, the test cluster, migrations, the native proof on the owner's Mac and its tracing-agent metadata, the relink kit and release, and plugins (SPI 26, the testkit, plugin add/rebuild). Use when changing Histmersion's Scala sources, adding a dependency or a migration, writing a plugin, or when a native image, relink or bundle build fails.
---

# Developing Histmersion

The rules: **`AGENTS.md`** and **`CONTRIBUTING.md`** (one short skill per rule in `docs/contributing/`). The design
is `rewrite/`; the contributor pages of the documentation site are `docs/user-guide/contributing/`. This skill is
the mechanical workflow and points at the pages that hold the details.

## Toolchain

`.sdkmanrc` pins the JDK (GraalVM CE, JDK 25.0.5.1) and Scala; `project/build.properties` pins sbt.
`scripts/bundle/graalvm-pins.txt` holds the same GraalVM per platform with its SHA-256, for machines without sdkman
(ADR 0083). Moving the pin is one commit: the pins file, `.sdkmanrc`, the docs naming it and the re-traced metadata.

```bash
sdk env install && sdk env   # once per checkout, then `sdk env` per shell
```

## The build is the enforcement

`build.sbt` declares no project: `project/enforcement/` generates every part (an area's model, wire, infra and
surface parts, the clients, the plugins) and its edges from the architecture table, checks each part's resolved
libraries against its allow-list, sets the compiler flags and pins the applied migrations. The compiler plugin
`histmersion-rules` (`modules/enforcement-rules`) refuses the rest at compile time, `modules/enforcement-canaries`
holds one failing source per rule, and `modules/architecture` tests the whole build. A violation fails `sbt compile`
or `sbt test`; there is no suppression of any kind. Every rule and its mechanism: `rewrite/enforcement.md`.
Enforcement changes go in an enforcement-only pull request, and may only add or tighten a rule
(`docs/contributing/changing-rules/SKILL.md`).

## sbt

- `sbt --server -batch <task>` when the environment matters (the thin client drops the caller's environment, so
  `HISTMERSION_TEST_DB_URL` goes missing); `sbt --client "a; b"` otherwise. One sbt server per checkout; shut it
  down when you are done.
- Heap: 4 GB on the shared machine (`-mem 4096` in `~/.config/sbt/sbtopts`). The repository's `.sbtopts` adds
  `-J-Xss16m -J-Xms1g` back after it. Outside CI, `project/enforcement/LocalLimits.scala` allows 3 compiles,
  2 forked test JVMs (`-Xmx2g` each) and 1 Stainless fork (`-Xmx4g`) at a time (ADR 0085). A build that runs out
  of memory once may pass on a retry with the cache warm; do not raise the cap.
- `sbt "testOnly *"` is the only proof that tests ran: sbt 2 caches results. The disk cache is per checkout
  (`target/sbt-cache`).
- Output is under `target/out/jvm/<scalaVersion>/<name>/`, not `modules/<m>/target/`.
- Formatting: scalafmt formats on compile; `just fmt-check` is the gate (`scripts/enforcement/format-check.sh`).

## Recipes

`just` lists them; each dispatches to `scripts/dev/recipes.sh` (details in `scripts/dev/README.md`).

```bash
just test-db              # a disposable cluster on 127.0.0.1:55473 with histmersion_test
just test-db-down         # stops and removes only the cluster this recipe made
just test-quick [part …]  # format gate + uncached tests of the changed parts and their dependents (base next-base)
just test-it              # every suite, uncached, on the test cluster: the gate (10–11 GB peak)
just test-scripts         # the tooling's own tests, on fakes
just fmt · just fmt-check
just docs-build · just docs-serve   # the documentation site (Zensical), every link checked
just plugin               # regenerate plugin/ from skills/ and agents/
just mcp-json             # .mcp.json and plugin/.mcp.json with the server's mcp.key (HISTMERSION_PUBLIC_URL)
just licences [--check]   # THIRD-PARTY report
just reference-docs [--check]   # the generated CLI, REST, MCP and configuration tables (tools/gen-reference-docs.sh)
just bundle <name>        # stage already-built native binaries under target/bundle/<name>
```

## Tests

- Every pure function gets a test with no database; services run on their `InMemory` twins, and contract suites run
  on both (`docs/contributing/testing/SKILL.md`, `services/SKILL.md`).
- Database suites need `HISTMERSION_TEST_DB_URL`, a database ending in `_test` on the test cluster (55473); a skipped
  database suite fails the run. Never point them at the live corpus. A suite that creates a scratch database names it
  its own (`TestDatabase.scopedName`).
- Snapshots (`openapi.json`, `mcp-tools.json`, `cli-help.txt`, …) are re-recorded only on purpose, with the
  `HISTMERSION_UPDATE_*` variable the failing suite names, and the diff is checked.
- Check free memory before a heavy job (`docs/contributing/shared-machine/SKILL.md`).

## Migrations

Plain SQL in the owning area's infra part, `modules/<area>/infra/src/main/resources/db/migration/`, named
`V<n>__<area>_<what>.sql`, numbered consecutively across the build (V117 onwards; the next is one above the highest
present). V109–V116 are applied and pinned by SHA-256 in `util-database-infra`; an applied migration is never
edited. `project/enforcement/Migrations.scala` fails the build on any of it, and `MigrationIndex` writes the index
Flyway reads in a native image. The server migrates before it binds its port. Stored data rules:
`docs/contributing/stored-data/SKILL.md`.

## Native images

Only the owner's Mac builds images (ADR 0117): its pre-push queue builds and self-checks both for a branch that
touches the server, the native metadata, the build or the plugin SPI and host, and a nightly job builds `next`.
`native.py build` refuses to run elsewhere (`HISTMERSION_NATIVE_HOST=owner-mac`). The builder heap is
`-J-Xmx16g`, one build at a time. **A lane never runs native-image on the shared machine.**

- `sbt --client "cli/nativeImageCommand; server/nativeImageCommand"` writes the commands without linking;
  `nativeImage` and `nativeHello` (`project/enforcement/NativeImage.scala`) link and self-check.
- Metadata is one `reachability-metadata.json` per module under `META-INF/native-image/`; never the legacy split
  files (`python3 scripts/bundle/native.py check`). After adding or upgrading a dependency, regenerate it with the
  pinned tracing agent: `native.py prepare` (Sloth-patched jars), `native.py trace`, review, commit.
- Code constraints: configuration loads eagerly on the main thread, netty is unpooled over NIO, logging is scribe,
  no reflection.

The steps in full: `docs/user-guide/contributing/native-image.md` and `docs/contributing/native-image/SKILL.md`.

## Bundle, relink kit, release

`scripts/bundle/README.md` is the reference.

- `just bundle <name>` (`stage-native.sh`) stages built binaries with the launcher and relink scripts.
- `server/relinkKit` writes `target/kit` (the server's Sloth-patched jars, `nativeImageOptions`, checksums) without
  linking; it needs `SLOTH_JAR` exported before the sbt server starts.
- `scripts/bundle/postgres.sh` and `converter.sh` build the runtimes into a fresh directory below `target/`.
- `bash scripts/bundle/release-local.sh <ref>` builds the macOS arm64 native and JVM releases on the owner's Mac
  (ADR 0123), with `--jvm-only`, `--smoke`, `--prove-runtimes`.
- `scripts/bundle/smoke.sh` runs a bundle on offset ports beside the live install; no staging or smoke run may touch
  the live install or its data.
- Script suites run on fakes: `python3 -m unittest discover -s scripts/bundle/tests -p 'test_*.py'` and
  `/bin/bash scripts/bundle/tests/relink-test.sh`.

## Plugins

The SPI is `modules/plugin-api` (`com.histmersion.plugin.api`), generation 26 (`Plugin.Spi.current`). A plugin
implements `Plugin` with `register(settings, context)`, reaches HTTP, files and processes only through the
capture-checked `Plugin.Context` and only as its grants (`META-INF/histmersion/grants/<id>.conf`) allow. First-party
plugins live in `modules/plugins/` (fetchers, events, media, gazetteers, ai-http, ai-cli, calibre, vaults), fixtures
in `modules/plugin-fixtures/`. A public-surface change bumps the generation and records its API
(`modules/plugin-api/spi/README.md`; `SpiSurfaceSuite`). Tests go through `PluginHarness.run`
(`modules/plugin-testkit`):

```bash
sbt --client "plugin-api/compile; plugin-testkit/testOnly *"
```

Installing and linking act on the local install, never the database:

```bash
histmersion plugin add <jar|https-url|group:artifact:version> [--rebuild]
histmersion plugin status
histmersion plugin rebuild [--jvm] [--check]
histmersion plugin rollback
```

A native binary cannot load classes, so a changed plugin set needs a relink (`bin/histmersion-relink` over the kit);
JVM mode finds plugins at each start. Details: `docs/user-guide/plugins/developing.md`, `installing.md`,
`rewrite/design/plugins.md`, `docs/contributing/plugins/SKILL.md`.

## Skills, agents and reference pages

- `skills/<name>/SKILL.md` and `agents/<name>.md` are canonical; `plugin/` is generated from them (`just plugin`,
  or `sbt --server -batch "server/Test/runMain com.histmersion.server.generatePlugin <checkout>"`), and `AgentTreesSuite`
  fails while it is stale. `plugin/README.md` is written by hand.
- `SkillSurfaceSuite` (server tests) checks every tool placeholder, MCP call example and `histmersion …`
  line in the canonical texts against the server's tools and commands; `PromptTrimSuite` holds each role's prompt.
- Adding or renaming an MCP tool, a command, an endpoint or a setting updates `docs/user-guide/reference/` in the
  same commit (`just reference-docs`; `ReferencePagesSuite` fails when they are stale).

## Before you push

```bash
just fmt-check
just test-it            # or the parts you touched, uncached, with memory checked first
just docs-build         # when docs changed
git status              # no agent-pid*/ dirs, no stray files
```

Then the pre-push gates (`docs/contributing/push-gates/SKILL.md`); the native proof runs in the owner's queue.
