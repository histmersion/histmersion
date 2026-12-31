# Contributing

This checkout builds **next**, the rewrite. Start with {{ repo_file("AGENTS.md") }},
{{ repo_file("rewrite/README.md") }} and the current milestone plan in {{ repo_file("rewrite") }}.
Master specifies behavior; read its sources through Git rather than copying its Scala code.

## Toolchain

Use the versions in {{ repo_file(".sdkmanrc") }} and {{ repo_file("project/build.properties") }}:

```bash
sdk env install
sdk env
```

The documentation uses Python 3.12 and the pinned Zensical in `docs/requirements.txt`.
Node and Playwright support browser checks. The pixi environment in `runtime/postgres` supplies
PostgreSQL/PostGIS for isolated database tests. `just` at the checkout root lists the recipes
(`test-db`, `test-quick`, `test-it`, `fmt-check`, `docs-build`, `reference-docs`, `plugin`, `mcp-json`, …);
each calls one committed script, described in {{ repo_file("scripts/dev/README.md") }}.

## Build and run

Drive sbt through its server:

```bash
sbt --client "server/compile; cli/compile"
sbt --client "cli/run --help"
```

The CLI is an HTTP client. For a development server, create a scratch database ending in `_test`
on port **55473**, and supply its URL explicitly. Never use your installed collection. Use
`sbt --server -batch "server/run"` when the process needs environment variables: the thin client
drops the caller's environment. `HISTMERSION_DB_URL` has no default. Choose unused HTTP and
converter ports if another server is running; do not start a development server beside a live
one with its settings or data directory.

## Checks

Run the suites for the parts you changed. `testOnly` bypasses sbt 2's result cache:

```bash
sbt --client "architecture/testOnly *; Test/compile"
bash scripts/enforcement/format-check.sh
scala-cli run tools/refactor/ImportConventions.scala -- --check
just -f docs/Justfile check
gitleaks git --log-opts="origin/next..HEAD"
```

The import audit can take explicit changed Scala files after `--check`. On a shared machine,
check `memory_pressure` before heavy jobs and run only affected suites. A skipped database suite
is not a successful check. Database fixtures use only port 55473 and names ending `_test`.

All design violations fail compile or tests. There are no suppressions, baselines, ratchets or
extensible exceptions. Stop and take a proposed rule change to the owner when a rule blocks the
design. Enforcement changes have their own PR; application code follows after they land.

## Generated files and packaging

The CLI, REST, MCP, configuration and role/tool reference tables are generated from the server's
registries: `just reference-docs` rewrites them, `--check` refuses a stale page, and
`ReferencePagesSuite` fails when they differ from a fresh generation. Do not edit generated marker
contents. `plugin/` is generated from `skills/` and `agents/` by `just plugin`; `AgentTreesSuite`
fails while it is stale.

Native images are built by the owner's pre-push queue and a nightly job, one at a time, not by
lanes or CI ([Native image](native-image.md)). Next outputs are
`target/native/histmersion` and `target/native/histmersion-server`. The staging script copies
existing outputs without building or running them:

```bash
bash scripts/bundle/stage-native.sh review-stage
```

It requires both executable inputs and a fresh destination under `target/bundle/`. It does not
create a complete release. The retained `scripts/bundle/server.sh` and old screenshot harness
still target master; do not use them to assemble or demonstrate next.

## Landing a change

Use one branch and worktree per lane. Keep commits signed, with an imperative subject and a body
explaining why. The coordinator handles pushes and landing; lanes never push to `next`. The
current milestone's brief sets the permitted scope and checks.

More: [Architecture](architecture.md), [Native image](native-image.md), and
[Working on these docs](docs.md).
