# Packaging next

Stage the native payload from CI's two native artifacts:

```bash
bash scripts/bundle/stage-native.sh candidate
```

Inputs default to `target/native/histmersion` and `target/native/histmersion-server`. To stage downloaded artifacts:

```bash
bash scripts/bundle/stage-native.sh candidate target/downloaded-native
```

The script prints the new directory, `target/bundle/candidate`. It refuses an existing stage, unsafe names,
symlinked staging directories and missing/nonexecutable inputs. It copies bytes without building or running them.
It also stages the retained launcher/relink scripts, LICENSE/NOTICE and tracked seed assets; local extracts,
builders and test fixtures do not ship.

This is M11 S1's payload stage. It is not yet a complete installable bundle: kit, Maven repository, PostgreSQL,
converter and generated third-party notices are the later slices in [the M11 plan](../../rewrite/m11/plan.md).
The copied helper scripts' next-specific execution remains part of those slices.

The JVM launcher now verifies the kit's complete checksum inventory and classpath before selecting a JDK of the
kit's required major version. Set `HISTMERSION_JAVA_HOME` to select that JDK. It preserves the kit's classpath order
and appends user plugin jars and their resolved dependencies for next's plugin host to discover.

Run the isolated JVM checks without building or starting a native image:

```bash
python3 -m unittest discover -s scripts/bundle/tests -p 'test_jvm_preflight.py' -v
/bin/bash scripts/bundle/tests/kit-scripts-test.sh --jvm-only
```

The `server/relinkKit` producer writes `target/kit` and requires the `SLOTH_JAR` environment variable to identify
the Sloth CLI assembly. Its native arguments come from the same `nativeImageOptions` list as the native image
command. The resolver reaches files through `util.storage` and reports typed failures without printing exception
messages.

With `JAVA_HOME` selecting JDK 25 and `SLOTH_JAR` exported before the sbt server starts, assemble and test the kit:

```bash
sbt --client "server/relinkKit"
HISTMERSION_TEST_DB_URL=jdbc:postgresql://127.0.0.1:55473/histmersion_m11_s3_test \
python3 -m unittest discover -s scripts/bundle/tests -p 'test_relink_kit.py' -v
```

The real-kit suite verifies complete checksums and ordered classpaths, scans every JAR entry for checkout paths,
assembles the kit again and compares every file's bytes and mode, then starts the JVM launcher from an isolated
relocated install and requests `/api/health`. Create a disposable `histmersion_m11_s3_test` database on port 55473
before running it, or set `HISTMERSION_TEST_DB_URL` to another database ending in `_test` on that same port.
The server binds to port 0 and uses scratch home, configuration, logs and data directories. Bundled runtime
management and seed import are disabled; the converter URL points to an unavailable isolated endpoint. The test
stops its own JVM and removes the relocated files; drop the disposable database afterwards.

Set `HISTMERSION_KIT_BUILD_LOG` to the lane's sbt log location for the second assembly. Native relink remains
**CI-proved** only; [S3 acceptance](../../rewrite/m11/acceptance.md#5-s3-kit-resolver-and-jvm-evidence) records the
local checks and remaining CI evidence.

`bin/histmersion-relink` links the server again with the user's plugins. It no longer calls master's removed
`pluginTool`: the server itself describes the plugins on its class path with `histmersion-server --plugins
<report.tsv>` (one `plugin`, `grant` and `provides` row per user plugin, then `bundled` and `spi`). The pre-flight
resolves the plugins' dependencies, writes that inventory on the JVM and refuses a plugin that fails or is refused;
after native-image the new binary writes its own inventory, and a plugin that registers on the JVM but not in the
binary (missing reachability metadata) keeps the current binary. `--describe <jar>` resolves one jar's dependencies
apart and prints its inventory; `--inventory` prints the inventory of the added plugins (with their resolved
dependencies and the user's settings, so an `approval` row names each digest awaiting approval) for
`histmersion plugin approve`; `--status` compares the plugins folder with the binary's build record. The CLI's
`histmersion plugin add|rm|list|status|rebuild|rollback` drive it. Run its fault-injected suite (fake JDK, GraalVM,
service and GPG; no native-image) with `/bin/bash scripts/bundle/tests/relink-test.sh`.

Run the isolated tests on the stock Bash and Python:

```bash
/bin/bash -n scripts/bundle/stage-native.sh
python3 -m unittest discover -s scripts/bundle/tests -p 'test_stage_native.py' -v
```

`server.sh` refuses the retired build-during-assembly entry point. Native images are built only on the owner's Mac
(the pre-push queue, the nightly build of next and `release-local.sh`; ADR 0117, ADR 0123); record their evidence with
the head and log of that build. No staging, installer test or smoke run may touch the live install or its data.

## Runtime and release assembly (M11 S6)

The assembly tools require Python 3.11 or newer. The shipped standalone interpreter is Python 3.12 from
python-build-standalone; converter dependencies come from `converter/uv.lock`, with the `ocr` extra and no dev
group. Both runtime builders require a fresh destination below this checkout's `target/`. They check disk before
downloads and copies, reserving 15 GiB plus a build budget (3 GiB for PostgreSQL, 12 GiB for the converter), and
check the reserve again before returning. Existing outputs, symlinked parents and destinations outside `target/`
are refused. Only newly created outputs are removed after a build failure. No installed application is used.

```bash
bash scripts/bundle/postgres.sh target/bundle-runtimes/pg
bash scripts/bundle/converter.sh target/bundle-runtimes/converter
python3 scripts/bundle/runtimes.py prove-postgres target/bundle-runtimes/pg
python3 scripts/bundle/runtimes.py prove-converter target/bundle-runtimes/converter
```

PostgreSQL uses `pixi install --locked` and copies `bin`, `lib` and `share`, the lock and installed conda licence
metadata. Its `.prefix` retains `pg_config --configure`'s prefix so M1's `StoredRelocation` can patch the installed
runtime on first start, including ad hoc signing of changed Mach-O files. Assembly never rewrites that marker to
claim an install happened. The disposable proof copies the runtime again, applies bounded prefix relocation,
initializes a fresh cluster, creates `histmersion_bundle_test`, enables PostGIS/pg_trgm/btree_gist and checks
`ST_AsText` and `PostGIS_Full_Version()`. It binds only 127.0.0.1:55473, refuses an occupied port and performs a
fast, waited shutdown in cleanup. A failed shutdown retains the disposable directory for inspection. This helper
checks runtime relocation mechanics; S7 proves M1's actual first-start path with CI images.

The converter builder installs locked wheel hashes, uses the declared CPU index on Linux, rewrites console-script
shebangs to use the adjacent interpreter, and downloads layout, tableformer and RapidOCR models. Missing model
families, small weights, download error bodies and escaping links refuse the build. `models.json` binds every model
file's bytes and mode. Download caches and generated Python bytecode are removed before sealing the runtime.
`runtime.json` records installed distributions, exact interpreter version, host platform and source-lock digest.
Model cards and RapidOCR's distributed model-licence notice supply model notices; unidentified model licences
refuse assembly. Missing package licence metadata is explicitly reported as `(none stated in package metadata)`
for review, never replaced with an inferred licence. This includes the metadata-only `pymupdf4llm` and
`pymupdf_layout` 2.2 distribution shims; their actual code is in the `pymupdf` distribution.

The converter proof moves a copy to a path containing spaces, uses a cold temporary model cache, blocks external
Python socket connections/DNS, and serves the real app on an ephemeral loopback port. It calls `/health`, both
text and scanned `/convert` paths, `/inspect` and `/thumbnail`, then stops the server. The scanned PDF must yield
text through docling; a missing docling import or its fallback cannot pass. Linux bundle CI additionally runs this
proof in a network namespace with only loopback, so native-library downloads cannot bypass the socket check.
Models and dependencies are downloaded during construction, before the offline proof.

### Releases: native on the owner's Mac, JVM anywhere (ADR 0123)

A release has a **variant**, `native` (both images) or `jvm` (no image: `bin/histmersion-server` is the JVM launcher
over `kit/`, `bin/histmersion` is `cli-jvm.sh` over the CLI's jars in `cli-jvm/`), and an **origin**: `owner-mac`
(needs `HISTMERSION_NATIVE_HOST=owner-mac`; the only origin of a native release), `ci` (only under `GITHUB_ACTIONS`)
or `local` (a developer's JVM candidate, never published). Every native release also carries the JVM fallback,
`bin/histmersion-server-jvm` over the same kit. The installer installs a jvm release in JVM mode whatever mode is asked.

On the owner's Mac, `release-local.sh` makes both macOS arm64 releases of a clean commit:

```bash
export HISTMERSION_NATIVE_HOST=owner-mac JAVA_HOME=~/.sdkman/candidates/java/25.6.5.1-graalce SLOTH_JAR=<sloth.jar>
bash scripts/bundle/release-local.sh v0.1.0 --smoke            # --jvm-only, --pg/--converter <built runtime>, --lock <dir>
```

It runs the producers (`server/relinkKit`, `server/pluginRepo`, both `nativeImageCommand`s), the native path the
pre-push queue proves (`native.py` check, prepare, trace, prepare with metadata, build and self-check), builds the
runtimes unless given, writes the licence inventory (`dependencies.py`), collects the inputs, assembles and validates
`histmersion-<ref>-macos-arm64` and `histmersion-<ref>-macos-arm64-jvm`, smokes each with `--smoke`, and leaves both
archives, their `.sha256` and `SHA256SUMS` in `target/release/<ref>/`, with one log per step under `logs/`. CI's
`bundle.yml` builds and smokes the jvm release for linux-x64 and linux-arm64 the same way, with `--origin ci` and no
native image. The steps, by hand:

```bash
python3 scripts/bundle/dependencies.py --server-command target/native/histmersion-server.command \
  --cli-command target/native/histmersion.command --resolver-export <sbt show plugin-resolver/Runtime/fullClasspathAsJars> \
  --web-export <sbt export web/Compile/fullClasspath> --sloth-version <id> --out target/licences.json
python3 scripts/bundle/assemble.py collect target/inputs --kit target/kit --maven target/bundle/plugin-repository/maven \
  --cli-command target/native/histmersion.command --licences target/licences.json --java-home "$JAVA_HOME" \
  --origin local                                                  # owner-mac adds --native target/native
python3 scripts/bundle/assemble.py stage candidate-jvm --inputs target/inputs --variant jvm      # payload only, to smoke
python3 scripts/bundle/assemble.py assemble release-jvm --variant jvm --inputs target/inputs \
  --pg target/bundle-runtimes/pg --converter target/bundle-runtimes/converter
python3 scripts/bundle/assemble.py validate target/bundle/release-jvm
```

`collect` refuses an unclean checkout, native images whose evidence (`native.py build`'s `.evidence.json`) names
another commit or other bytes, and a server whose `--plugins` inventory names no single SPI generation. It writes the
build records with `kit-common.sh`'s `hk_write_build_record` (mode, origin, kit, empty plugin set) and
`release-inputs.json` (commit, platform, origin, SPI generation, variants, every input's digest and mode).

The kit has `lib/*.jar`, ordered `classpath`, `native-image.args`, `main-class`, `graalvm-version`,
`kit.json`, `tools/sloth.jar`, resolver jars in `tools/resolver/`, and `SHA256SUMS` covering every other kit file.
`kit.json` carries `mainClass`, the exact ordered `classpath` array and `graalvmVersion` equal to the pin (the SPI
generation comes from the server, above). Metadata/arguments use portable paths. The validator refuses omitted/duplicate classpath jars,
checksum gaps, stale GraalVM versions and checkout paths. Sloth verification and actual native relink are S2/S3
proofs, not established by this layout check.

The Maven tree contains only jars, POMs and their `.sha256` sidecars. API, API sources, testkit, testkit sources and
the platform POM are required under their standard coordinates, at one release version. The platform POM lists the
shipped libraries as its `<dependencies>` (as `server/pluginRepo` writes it), and their versions must match the repository or the shipped JVM dependency inventory. S4 owns external consumer/template
compilation and the complete kind matrix.

`bin/histmersion-server.build` is the build record in the launcher's key/value format: the variant as `mode`, the
origin, the SHA-256 of `kit/SHA256SUMS` and the empty plugin-set digest. `histmersion-server.plugin-set.json` has the
empty digest/jars, the variant as mode and the SPI generation. An installer on the Mac that built a native release
keeps its image (the record names this machine); elsewhere it links locally by default or takes the image with
`--prebuilt`.

`licences.json` (`dependencies.py`) lists every jar of the server's and the CLI's image commands, the resolver and the
web page's Scala.js class path once, with the parts that use it and its licence from its POM (parents followed); a jar
built in this checkout is first-party (AGPL-3.0-or-later; the repackaged Stainless library Apache-2.0). An unattributed
jar or one classified incompatible with the AGPL refuses the release; one whose POM states none says so. Assembly maps
it to the variant's `dependencies.json`: each row has `scope` (`jvm`, `native` or `web`), `name`, `version`, `license`
and the **release-relative** `files` it ships in. Every kit and JVM CLI jar must be covered; a native release needs
native rows, every release web rows. Test/dev dependencies are absent.

### Assembly and validation

The assembler invokes S1, copies the kit/repository/build records and runtimes, adds portable installers and their
helpers, and generates `THIRD-PARTY.md` from producer and installed-runtime metadata. Model versions are their
content-inventory digests; CPython's licence and model/package licence files remain in their runtime trees. Root
`LICENSE`/`NOTICE` come from this checkout. Only S1's tracked seeds, readmes/licences and extract pins enter `db/`;
builders, testdata, downloaded extracts and caches do not. `release.json` records the source commit, platform,
origin and variant, the tracked seed inventory and every shipped file's digest/mode or internal symlink target.

The validator checks these components, provenance (a native release only from `owner-mac`), image/PG/Python platform,
for a jvm release that both launchers are the JVM ones and the CLI's jars are complete, lock/app freshness and exact
seed/file inventory. It rejects missing, additional, changed and wrongly permissioned assets. A successful validation
precedes `<name>.tar.gz` and its `<name>.tar.gz.sha256`; the tar normalizes ownership/timestamps and gzip timestamps,
while preserving file modes and internal links. Assembly installs no service and runs no application; smoke
(`--smoke`, S7) does.

Run the S6 isolated suites with:

```bash
python3 -B -m unittest discover -s scripts/bundle/tests -p test_runtimes.py -v
python3 -B -m unittest discover -s scripts/bundle/tests -p test_release.py -v
python3 -B -m unittest discover -s scripts/bundle/tests -p test_release_local.py -v
```

## Installers and the macOS rehearsal (M11 S5)

The installers require Bash 3.2 or newer and Python 3.9 or newer (standard library only). They consume an already
assembled bundle; they do not assemble one. S1's payload alone is not installable. S3/S4/S6 supply the kit, Maven
repository and runtimes. Native execution and real relinking are proved on the owner's Mac, not by local fixtures.

Run `bash scripts/bundle/install-linux.sh <bundle> --prebuilt`, or the corresponding `install-macos.sh` on macOS.
`--jvm` selects the JVM kit; the default selects local linking with prebuilt fallback. A jvm release is always
installed in JVM mode, on any JDK of the kit's major (`HISTMERSION_JAVA_HOME`, sdkman, a provisioned GraalVM) before
`histmersion-toolchain install` is asked for one. The tests
replace all toolchain/relink commands. Never use local linking on this shared development machine.
`--move` transfers the source bundle. `--no-start` installs config and service files without enabling/loading them,
so the one-time span correction can run before normal startup. Enable the Linux user unit with
`systemctl --user enable --now histmersion.service`; load the macOS plist with
`launchctl bootstrap gui/$(id -u) "$HOME/Library/LaunchAgents/com.histmersion.server.plist"`.

Defaults are `~/.local/opt/histmersion`, `~/.local/bin`, XDG config/data and a systemd user unit on Linux;
`~/Applications/Histmersion`, `~/bin`, `~/.config/histmersion/histmersion.conf`,
`~/Library/Application Support/Histmersion` and a LaunchAgent on macOS. `HISTMERSION_INSTALL_DIR`,
`HISTMERSION_BIN_DIR`, `HISTMERSION_DATA_DIR` and `HISTMERSION_CONFIG` override their paths. The service records its
data and config paths. Linux also honors `HISTMERSION_SERVICE_UNIT`/`HISTMERSION_SERVICE_FILE`; macOS honors
`HISTMERSION_SERVICE_LABEL`/`HISTMERSION_SERVICE_FILE`. Reinstall preserves existing Histmersion/provider environment
settings; caller settings take precedence. Shell text in values is never evaluated. Service files contain settings
and may contain credentials, so they are written with mode 0600. Linux `EnvironmentFile=` requires explicit
migration to `Environment=` before reinstall; it is refused rather than silently discarded.

The config template is written only on first install. If neither the effective environment nor the user file
supplies `histmersion.db.url`, the installer appends the bundled loopback URL, port 5433 or `HISTMERSION_PG_PORT`.
An existing file gets a `.bak` before modification, with numbered backups if that name is already taken. Dotted,
nested and quoted URL keys are preserved. Includes/object substitutions whose URL cannot be determined require an
explicit URL before installing. `HISTMERSION_DB_URL` is passed to the service. `HISTMERSION_PORT` controls the health
check port; `HISTMERSION_SERVER_URL` can name a different health URL when the listener is configured in the file.
Previous bundles remain at `.old` and numbered older paths. A failure before writing the new service restores the
previous bundle. Uninstall removes the service, current bundle and its CLI symlink, retaining config, data and older
bundles; `--purge` additionally removes the service's data directory.

Code signing is optional: an existing macOS identity is used, otherwise the copied binaries are signed ad hoc.
`histmersion-signing setup-macos` creates an identity without trusting it; trust requires `--trust`.
With GPG provenance off the service starts `bin/histmersion-server` directly. `histmersion-signing use-gpg <key>` signs
the binary's SHA-256 and the plugin set, including an empty set. With provenance on the service starts
`libexec/histmersion-server-verified`: every start verifies the signed binary digest and plugin manifest before
executing the binary. Changed/missing signatures, a different signer, changed plugins or a removed plugin directory
refuse startup. An installer signing failure refuses to install an unverified service. Existing GPG users without
an empty-set manifest can run `histmersion-signing use-gpg <key>` again after checking the plugin set.

The coordinator runs this **before each cut-over rehearsal**, using a complete macOS bundle and a prepared test DB:

```bash
python3 -B scripts/bundle/macos-rehearsal.py run target/bundle/release \
  "$HOME/Histmersion-rehearsal-s5" histmersion_rehearsal_test
```

The cut-over rehearsal (runbook §8, 5.5–5.7) goes in phases instead, the scratch home holding the state between them
(`rehearsal.json`, mode 0600):

```bash
R="python3 -B scripts/bundle/macos-rehearsal.py"; S="$HOME/Histmersion-rehearsal-2"
$R stage "$CAND" "$S" s2_20261227_test [--java-home <JDK 25>]   # install --no-start; the agent is not loaded
$R correct-spans "$S"            # service_run.py -- --correct-spans under the scratch plist's environment
$R start "$S" [--wait 900]       # launchctl bootstrap of the test label, then /api/health
$R status "$S"                   # loaded, healthy, URL, install and plist, for the checks
$R finish "$S"                   # bootout, uninstall, verify removal, remove the scratch home
```

`correct-spans` refuses while the test agent is loaded; `start` leaves it loaded when health never answers, for a
look; every phase re-validates that the state names a `com.histmersion.test.*` label in a rehearsal child of the real
home. `--java-home` is for a jvm candidate: the scratch `HOME` hides sdkman. `--fresh-cluster` (on `run` or `stage`)
installs against the bundled PostgreSQL instead of a database on the test cluster: the server initialises it in the
scratch data directory on a scratch port, supervises it, and stops it with the agent; `finish` refuses to remove a
scratch home whose cluster still runs.

The script obtains the real home from the account database, requires a fresh `Histmersion-rehearsal-*` child,
rejects symlinks/traversal, live bundle paths, escaping bundle links, occupied labels and any label outside
`com.histmersion.test.*`. It constructs all install/config/data/plist paths below that scratch home, clears inherited
installer overrides and allocates three distinct free loopback ports, never a live one (8000, 5432, 5433, 8100) or
the test cluster's: HTTP, the bundled PostgreSQL's and the converter's. The database is a `*_test` name on 55473,
whose port differs from the bundled cluster's, so the server uses it as an external database and never supervises
the test cluster (with `--fresh-cluster`, the same name in the bundled cluster).
It loads the test agent, checks `/api/health`, unloads/uninstalls in cleanup, verifies removal, then removes the scratch
home. A cleanup failure retains the scratch home for inspection. It never uses the live label or live LaunchAgents
directory. Its unit tests run the refusals and the phases with `launchctl` and the installer replaced.

Run `python3 -B -m unittest discover -s scripts/bundle/tests -p test_installers.py -v` for portable installer,
config, quoting, fallback, uninstall and rehearsal-refusal tests. Linux CI runs that suite and the real temporary-keyring
`provenance-test.sh`; service commands are fakes, so neither needs a user session or database.

## Smoke test beside the live install (M11 S7)

`scripts/bundle/smoke.sh <bundle> [--mode native|jvm]` (a wrapper of `smoke.py`) runs a bundle end to end next to an
installed Histmersion without touching it. Every port, the test cluster and the live paths it protects come from
`smoke.json`; `HISTMERSION_SMOKE_<KEY>` overrides a key (`HISTMERSION_SMOKE_HTTP_PORT=18555`). It refuses, before
anything starts:

- a bundle or scratch directory that is, contains or lies inside the live install, data, settings or service paths
  (macOS and Linux both), and the live ports (8000, 5433, 8100), the test cluster's port, or a port already in use;
- any database but a fresh `smoke_<UTC>_<pid>_test` on 127.0.0.1:55473 (`--pg-bin` names the PostgreSQL client tools;
  the bundle's `pg/bin` or this checkout's `runtime/postgres` pixi environment otherwise).

It copies the bundle into `target/smoke/<UTC>-<pid>/install` (an APFS or reflink clone), so relinking and runtime
relocation change only the copy, and runs every program under `env -i` with a scratch `HOME`, `TMPDIR`, XDG
directories, GnuPG home, settings file, token file and data directory, `HISTMERSION_SERVICE=none` and the label
`com.histmersion.test.smoke`; no LaunchAgent or unit is installed, nothing of the caller's environment is inherited.
Before and after it records the live install's `bin/`, the data directory's entries and plugins, the settings
directory, the service file, the service's state and pid and the live `/api/health`, and fails when any changed.

The run, in order: an unknown server flag exits 1 without a listener; `--self-check` of server and CLI; the scratch
database; first start (migrations); access by key only (`auth.api-key` in the scratch settings, loopback an
authenticated network: no key and a wrong key are refused, the CLI without its token file exits 2); `health` and
`about` through the CLI; MCP `tools/list`; a source note imported, an article citing it, search, the `/source` and
`/article` pages and `state`; with a bundled converter, `ingest file` of a generated PDF and search of its OCR text;
`backup`, a later write, `restore --force`: the later source is gone and the fixture stays; stop, `--correct-spans`
with the server stopped, start again; `plugin add` of the hello fixture plugin, `plugin rebuild --jvm`, a restart in
JVM mode with the plugin registered (`histmersion plugins`), `plugin rm` and `plugin rollback` back to the bundle's
server; stop, with no process of the server's group left. Cleanup drops the database and the restore's
`_restoring_test`/`_replaced_test` names and removes the scratch directory (`--keep` keeps it).

**JVM mode, locally** (no native image is built on the shared machine). Stage a JVM bundle from the relink kit, the
CLI's class path and the plugin repository, then run it:

```bash
export JAVA_HOME=~/.sdkman/candidates/java/25.6.5.1-graalce SLOTH_JAR=<sloth.jar>
sbt --server -batch server/relinkKit cli/nativeImageCommand server/pluginRepo plugin-fixtures-hello/package \
  plugin-fixtures-hello/makePom
bash scripts/bundle/stage-jvm.sh jvm-smoke
bash scripts/bundle/smoke.sh target/bundle/jvm-smoke --mode jvm --pg-bin <pixi env>/bin
```

`stage-jvm.sh` lays out `bin/histmersion` as `cli-jvm.sh` over the CLI's jars in `cli-jvm/` and
`bin/histmersion-server` as the JVM launcher, beside `kit/`, `maven/`, the relink and signing scripts: the layout a jvm
release ships (`assemble.py stage --variant jvm` stages the same from collected inputs, with the seeds and build
records). `--mode native` on such a stage runs the native-mode path with the JVM launcher standing in for the image.

**Native mode** needs the two images, built only on the owner's Mac. `release-local.sh --smoke` smokes the native and
the jvm release it assembles; by hand, run `bash scripts/bundle/smoke.sh <bundle> --mode native` with the test cluster on 55473;
`--native-relink` also relinks the server with the hello plugin and checks that the new binary registers it (the
pinned GraalVM, a C toolchain and about 12 GB). Run the suite of the pure guards with
`python3 -B -m unittest discover -s scripts/bundle/tests -p test_smoke.py -v`.

**A server that is already running** (#78): `scripts/bundle/smoke.sh --url <base URL> [--key-file <file>]` takes no
bundle and starts, stops and writes nothing. It reads `/api/health` (with the owner's key from the file, if given),
checks that a wrong key is refused when a key was given, and lists the MCP tools; it exits 0 when all pass, 1 when one
fails and 2 when the URL or the key file is refused. It suits a deployment rehearsal, or a check of an install after an
upgrade.

## The cut-over handoff of settings, environment and plugins (M11 §2.6)

`scripts/bundle/handoff.py` prepares what the cut-over keeps: the user's settings file and the service's environment,
their backups and bundles, and the user's own plugins rebuilt against the candidate's SPI. `plan` and `plugins` write
only into a fresh output directory (refused inside the live paths); `apply` is the one step that writes the settings
file and the service file, and it is run by the owner in the cut-over session (runbook §5.5).

```bash
python3 -B scripts/bundle/handoff.py plan --config <copy of histmersion.conf> --environment <copy of the plist> \
  --kit <candidate>/kit --data "$HOME/Library/Application Support/Histmersion" \
  --plugin ~/Workspaces/GitHub/histmersion-plugin-oabooks-next --plugin ~/Workspaces/GitHub/histmersion-plugin-scadu-next \
  --validate-with <candidate> --out target/handoff/plan
python3 -B scripts/bundle/handoff.py plugins --bundle <candidate> --config target/handoff/plan/histmersion.conf \
  --installed "$HOME/Library/Application Support/Histmersion" --plugin <repository>… --java-home "$JAVA_HOME" \
  --out target/handoff/plugins [--approve <id>=<sha256>]…
python3 -B scripts/bundle/handoff.py apply --plan target/handoff/plan --config-target <settings file> \
  --plist-target <service plist>
```

`plan` rewrites by the decided rules: a plugin secret written `env:NAME` names `HISTMERSION_PLUGIN_SECRET_*` (the
security review's rule, owner decision 4), so other names are renamed and their variable moved in the environment
(kept as well when one of the candidate's settings reads it); `--secrets list` instead lists them in
`plugin-host.secret-variables`, refused while the candidate has no such setting. The former `oa-index` plugin's
settings are carried to the four successors that declare each key (`enabled` to all four; a key none declares is left
and named), `oa-index` in `plugins.order` and `HISTMERSION_PLUGIN_OA_INDEX_ENABLED` likewise (owner decision of
2026-12-23: dropped, the candidate ignores them; this does the hand edit). Everything else stays byte for byte. It
names every service variable no setting of the candidate reads, lists the backups and bundles (and any backup name the
candidate cannot list), the installed plugin jars and the repository that rebuilds each, writes `histmersion.conf`,
`environment.json` (mode 0600, values never printed) and `plan.json`, and with `--validate-with` has the candidate
server read the planned settings (`--plugins`): exit 3 when it refuses them. `plugins` copies each repository's
tracked files, points its `m2Local` at the candidate's `maven/` copied into the output, runs `scala-cli test` and
`publish` in a scratch `HOME`, and works in a scratch data directory: with `--installed` it copies the installed jars
there (read only), `plugin rm`s each one a rebuilt plugin replaces (master's `index.json` is not next's `index.tsv`, so
`plugin add` would leave them), `plugin add`s the new jars and runs `plugin rebuild --check`, the relink's pre-flight.
It needs the pinned JDK (`--java-home`, else `JAVA_HOME`) and refuses without one. It reports each rebuilt plugin's
grants and the digest awaiting approval; after reading them, run it again into a fresh `--out` with
`--approve <id>=<sha256>`, which writes `plugin-host.approved-grants."<id>"` into the planned settings (only a
`--config` inside a plan directory, only for the digest the candidate names), so `apply` installs the approvals with
the rest. Run `plugins` before `apply`.
`apply` refuses a settings or service file changed since the plan, or a loaded service, and keeps a
`.before-next-<UTC>` copy of each file it writes. Run its suite with
`python3 -B -m unittest discover -s scripts/bundle/tests -p test_handoff.py -v`.
