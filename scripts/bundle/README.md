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

Run the isolated tests on the stock Bash and Python:

```bash
/bin/bash -n scripts/bundle/stage-native.sh
python3 -m unittest discover -s scripts/bundle/tests -p 'test_stage_native.py' -v
```

Do not run the retained `server.sh` to build next. It still invokes master's removed task names and starts local
native builds. Native images are built only by CI's `native` job; record their evidence as **CI-proved** with the
job and artifact identity. No staging, installer test or smoke run may touch the live install or its data.

## Installers and the macOS rehearsal (M11 S5)

The installers require Bash 3.2 or newer and Python 3.9 or newer (standard library only). They consume an already
assembled bundle; they do not assemble one. S1's payload alone is not installable. S3/S4/S6 supply the kit, Maven
repository and runtimes. Native execution and real relinking remain **CI-proved** evidence, not local fixture proof.

Run `bash scripts/bundle/install-linux.sh <bundle> --prebuilt`, or the corresponding `install-macos.sh` on macOS.
`--jvm` selects the JVM kit; the default or `--local-build` selects local linking with prebuilt fallback. The tests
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
