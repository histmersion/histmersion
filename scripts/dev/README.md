# Developer recipes on next

Run `just` at the checkout root to list recipes. Every recipe dispatches to a committed script. Set the active
JDK before invoking sbt; the build needs Java 25. `scripts/dev/sbt.sh` uses `sbt --server -batch`, preserving the
caller's environment, and binds the global-plugins project's disk cache to this checkout's `target/sbt-cache`,
where the build itself keeps its own however sbt is started (`HistmersionBuild`). The cache never stores or
serves a failed task, nor a compile result whose packed classes directory is empty (#860). `just cache-scrub
[--dry-run] [cache]` deletes such results from a cache written before that guard, by default sbt's shared cache of
this user; it needs no JVM and deletes only results whose packed directory's manifest lists no file. The sbt version lives only
in `project/build.properties`; sbt-kubuszok lives only in `project/plugins.sbt`. SDKMAN selects the JDK and Scala,
and the sbt launcher reads the project's pin.

`just bundle <stage-name> [native-directory]` stages **already built** native inputs with S1's contract under
`target/bundle/`. It does not build an image or produce S6's complete release archive. Use exact-head CI artifacts
as inputs. The stage must not already exist. Complete releases use S6's CI-only assembler and artifact contract in
the [bundle guide](../bundle/README.md#runtime-and-release-assembly-m11-s6). `scripts/bundle/server.sh` refuses the
retired build-during-assembly path. The `bundle.yml` workflow waits for S2–S4's exact-head producer artifacts.

`just test-db` prepares a disposable PostgreSQL cluster on 127.0.0.1:55473 and creates `histmersion_test`. When
needed it installs the pinned pixi environment in `runtime/postgres`; `HISTMERSION_PG_BIN_DIR` may instead select
the test runtime's binaries. An occupied port or existing destination refuses startup. `just test-db-down` stops
and removes only a cluster with this recipe's ownership marker below this checkout's `target/`. Stop failures
preserve the directory for inspection. It never replaces another lane's cluster.

`just test-it` runs uncached `testOnly *`; it is the full gate and needs the shared machine's memory check first.
`just test-quick [part ...]` runs the format gate and uncached tests for named parts, or for changed parts and
their transitive dependents. It asks the loaded build for parts, source directories and compile/provided/runtime/
test/canary edges instead of carrying a second architecture table. Shared JVM/JS source changes reach both
platforms. The default comparison is `next-base`, including committed, staged, unstaged and untracked paths;
`HISTMERSION_TEST_BASE` can select another ref. Unknown inputs conservatively select every part.

Both test recipes use an explicit `HISTMERSION_TEST_DB_URL` when present, preserving that cluster. The URL must
name a local database ending `_test` on 55473. Otherwise they create their own cluster and stop it even if tests
fail. To use the cluster another lane already maintains, supply its test URL and `HISTMERSION_PG_BIN_DIR`; no
automatic fallback connects to an occupied port. Database helper tests use fakes and never start PostgreSQL.

`just licences [--platform <pixi-platform>] [--out <file>] [--check]` reads next's server, CLI, plugin API/testkit
and web classpaths, the converter and PostgreSQL lockfiles, and root `package-lock.json`. The platform defaults
to the host when supported. It retains master's licence metadata/classification generator, adapts the classpath
digest format and npm location, resolves timestamped snapshot POMs from their actual repository, and rejects
empty classpaths or unrecognized external jars. `--check` refuses a missing or stale report
without overwriting it. Network access may be needed for parent POMs and PyPI metadata. Unknown licences stay
flagged for review; this report is an input to S6's release notices, not evidence that a complete bundle shipped.

`just fmt` runs scalafmt; `just fmt-check` runs the repository's E-FORMAT gate. `just docs-venv`, `docs-build` and
`docs-serve` use the pinned `docs/requirements.txt` in `docs/.venv`. Builds use `--strict --clean`; serve reads
`HISTMERSION_DOCS_PORT`. `just reference-docs [--check]` runs `tools/gen-reference-docs.sh`, which rewrites the
generated CLI, REST, MCP and configuration tables from the server's registries through sbt (`--check` refuses a
stale page without writing); it does not scrape a live service. `ReferencePagesSuite` holds the pages to a fresh
generation.

`just mcp-json [directory]` writes `.mcp.json` and `plugin/.mcp.json` from an explicit `HISTMERSION_PUBLIC_URL`
(the environment overrides `.env`). Base paths are retained and trailing slashes are removed before adding
`/mcp`. A URL with credentials, a query string or a fragment, a malformed URL and symlinked outputs are refused.
Each file sends the assistant key as `Authorization: Bearer <key>`: `$HISTMERSION_MCP_TOKEN` when set, else the first
line of `mcp.key`, which the server draws on its first start beside `owner.key` (`$HISTMERSION_CONFIG`'s folder, else
`$XDG_CONFIG_HOME/histmersion` or `~/.config/histmersion`; ADR 0102). Without a key the recipe fails and writes
nothing. The files are written with mode 0600 and are git-ignored. Pass a scratch directory to inspect the result.

`just test-scripts` runs the S10 tooling and retained licence-generator tests. It uses disposable fixtures,
including fake sbt/bundle/docs producers, and requires `just` on PATH. It does not claim coverage of every
retained packaging or oracle script; those suites belong to their owning slices.
