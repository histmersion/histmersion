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
apart and prints its inventory; `--status` compares the plugins folder with the binary's build record. The CLI's
`histmersion plugin add|rm|list|status|rebuild|rollback` drive it. Run its fault-injected suite (fake JDK, GraalVM,
service and GPG; no native-image) with `/bin/bash scripts/bundle/tests/relink-test.sh`.

Run the isolated tests on the stock Bash and Python:

```bash
/bin/bash -n scripts/bundle/stage-native.sh
python3 -m unittest discover -s scripts/bundle/tests -p 'test_stage_native.py' -v
```

`server.sh` refuses the retired build-during-assembly entry point. Native images are built only by CI's
`native` job; record their evidence as **CI-proved** with the
job and artifact identity. No staging, installer test or smoke run may touch the live install or its data.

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

### Producer handoff

S2–S4 are not producers on this lane's base. The following is the explicit handoff contract for their queued
implementation, not a claim that those artifacts already exist. The workflow consumes two artifacts from one
successful `next` CI run at the exact assembly head:

| artifact | payload |
|---|---|
| `m11-native-linux-64` | `native.tar`, holding `native/histmersion` and `native/histmersion-server`, preserving executable modes |
| `m11-release-support-linux-64` | `release-support.tar`, holding `kit/`, `maven/`, `records/` and `dependencies.json` |

`next.yml` uploads the native tar after its existing native check. S3/S4 must produce the support artifact in that
same run; a missing support artifact fails before runtimes are built. S6 adds no sbt producer or architecture edge.
Linux x64 is the only assembly runner declared here. The validator also understands `osx-arm64` and
`linux-aarch64`; their same-platform native/runtime producers and artifact validation remain release gates. No
local assembly or native linking is substituted for a missing platform job.

The support kit has `lib/*.jar`, ordered `classpath`, `native-image.args`, `main-class`, `graalvm-version`,
`kit.json`, `tools/sloth.jar`, resolver jars in `tools/resolver/`, and `SHA256SUMS` covering every other kit file.
`kit.json` carries `mainClass`, the exact ordered `classpath` array, `graalvmVersion` equal to the pin and positive
`spiVersion`. Metadata/arguments use portable paths. The validator refuses omitted/duplicate classpath jars,
checksum gaps, stale GraalVM versions and checkout paths. Sloth verification and actual native relink are S2/S3
proofs, not established by this layout check.

The Maven tree contains only jars, POMs and their `.sha256` sidecars. API, API sources, testkit, testkit sources and
the platform POM are required under their standard coordinates, at one release version. The platform's managed
versions must match the repository or the shipped JVM dependency inventory. S4 owns external consumer/template
compilation and the complete kind matrix.

`records/histmersion-server.build` is the CI builder's record in the existing launcher's key/value format. It must
declare `mode=native`, `origin=ci`, the SHA-256 of `kit/SHA256SUMS` and the empty plugin-set digest. The accompanying
`histmersion-server.plugin-set.json` has the empty digest/jars, native mode and kit SPI version. Assembly copies
these records unchanged; it does not fabricate a local build record or run either application image.

`dependencies.json` is generated by the producers from the dependencies actually compiled into the native images
and web UI, and all kit/resolver/Sloth jars. Each row has `scope` (`jvm`, `native` or `web`), `name`, `version`,
`license` and a nonempty `files` array of **release-relative** paths. JVM names use Maven `group:artifact` coordinates
when they participate in platform version management. Every kit jar must have a row; native runtime and web notices
must be present. The list includes first-party jars under their own AGPL licence to make coverage total. It must
cover the CLI's dependency closure too, even where it differs from the server kit. The native producer is responsible
for that closure; assembly cannot recover a linked binary's dependency inventory. Test/dev dependencies are absent.
The downloaded artifact's identity/digest and the extracted input inventory travel in `release-inputs.json`.

### CI assembly and validation

Dispatch `bundle.yml` with the green source run ID and its full commit. It downloads artifacts using GitHub's API,
checks the run's head/conclusion and each artifact's source run/head/digest, refuses unexpected archive members,
and records the extracted bytes/modes. Only CI may record a handoff or assemble a complete release:

```bash
python3 scripts/bundle/assemble.py unpack-inputs target/ci-download target/ci-inputs
python3 scripts/bundle/assemble.py record-inputs target/ci-inputs --source-run target/ci-source/run.json --artifacts target/ci-source/artifacts.json
python3 scripts/bundle/assemble.py assemble release --inputs target/ci-inputs --pg target/bundle-runtimes/pg --converter target/bundle-runtimes/converter
python3 scripts/bundle/assemble.py validate target/bundle/release
```

The assembler invokes S1, copies the kit/repository/build records and runtimes, adds portable installers and their
helpers, and generates `THIRD-PARTY.md` from producer and installed-runtime metadata. Model versions are their
content-inventory digests; CPython's licence and model/package licence files remain in their runtime trees. Root
`LICENSE`/`NOTICE` come from this checkout. Only S1's tracked seeds, readmes/licences and extract pins enter `db/`;
builders, testdata, downloaded extracts and caches do not. `release.json` records the source commit/platform,
tracked seed inventory and every shipped file's digest/mode or internal symlink target.

The validator checks these components, provenance, image/PG/Python platform, lock/app freshness and exact seed/file
inventory. It rejects missing, additional, changed and wrongly permissioned assets. A successful validation precedes
`release.tar.gz`; the tar normalizes ownership/timestamps and gzip timestamps, while preserving file modes and
internal links. CI validates again before uploading the archive, digest, manifest and third-party report. It installs
no service and runs no application self-check; S2/S7 supply those exact-image proofs. An archive alone does not close
S6/S7 or M9 final composition.

Run the S6 isolated suites with:

```bash
python3 -B -m unittest discover -s scripts/bundle/tests -p test_runtimes.py -v
python3 -B -m unittest discover -s scripts/bundle/tests -p test_release.py -v
```

## Installers and the macOS rehearsal (M11 S5)

The installers require Bash 3.2 or newer and Python 3.9 or newer (standard library only). They consume an already
assembled bundle; they do not assemble one. S1's payload alone is not installable. S3/S4/S6 supply the kit, Maven
repository and runtimes. Native execution and real relinking remain **CI-proved** evidence, not local fixture proof.

Run `bash scripts/bundle/install-linux.sh <bundle> --prebuilt`, or the corresponding `install-macos.sh` on macOS.
`--jvm` selects the JVM kit; the default selects local linking with prebuilt fallback. The tests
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
python3 -B scripts/bundle/macos-rehearsal.py target/bundle/release \
  "$HOME/Histmersion-rehearsal-s5" histmersion_rehearsal_test
```

The script obtains the real home from the account database, requires a fresh `Histmersion-rehearsal-*` child,
rejects symlinks/traversal, live bundle paths, escaping bundle links, occupied labels and any label outside
`com.histmersion.test.*`. It constructs all install/config/data/plist paths below that scratch home, clears inherited
installer overrides, allocates a free loopback HTTP port and fixes PostgreSQL to 55473 with a `*_test` name.
It loads the test agent, checks `/api/health`, unloads/uninstalls in cleanup, verifies removal, then removes the scratch
home. A cleanup failure retains the scratch home for inspection. It never uses the live label or live LaunchAgents
directory. This lane does not execute the script; only its pure refusal logic runs in unit tests.

Run `python3 -B -m unittest discover -s scripts/bundle/tests -p test_installers.py -v` for portable installer,
config, quoting, fallback, uninstall and rehearsal-refusal tests. Linux CI runs that suite and the real temporary-keyring
`provenance-test.sh`; service commands are fakes, so neither needs a user session or database.
