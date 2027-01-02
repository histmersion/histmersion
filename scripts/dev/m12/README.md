# Isolated M12 runners

Run with Python 3.11+ and PostgreSQL client tools. Both entry points use only 127.0.0.1:55473 and simple database
names ending `_test`; they refuse existing databases. All inputs must be staged, with no symlinks, under this
checkout's `target/`. Scratch must be a new, separate directory under `target/`. Live absolute paths, symlink
escapes and inherited Histmersion/PostgreSQL credentials/settings are refused or discarded before a child starts.
The PostgreSQL tool directory is the sole external executable path; only client tools run, never pg_ctl.

Stage a trusted custom-format V116 dump, copied next server/bundle, copied old V116 server/bundle for rollback,
and executable verification adapters. Do not stage a symlink to an installed app, an installer, or a service
launcher. The staged server command runs in the foreground, honors the supplied scratch environment and never
starts an OS service. JVM launchers must honor JAVA_TOOL_OPTIONS, which supplies scratch user.home and tmpdir.
Native launchers must use the explicit store/config paths. Release-specific adapters and dumps are trusted inputs;
this runner is path/target confinement for the rehearsal, not an OS sandbox for arbitrary executable code or SQL.

Example after staging under `target/m12-inputs/`:

```bash
bash scripts/dev/m12/rehearse.sh \
  --inputs target/m12-inputs --scratch target/m12-runs/first \
  --database histmersion_m12_first_test --backup backup.dump \
  --next-server next/bin/histmersion-server --checks verification.json \
  --pg-bin "$M12_PG_BIN" --timeout 7200

bash scripts/dev/m12/rollback-rehearse.sh \
  --inputs target/m12-inputs --scratch target/m12-runs/rollback \
  --database histmersion_m12_rollback_test --fallback-database histmersion_m12_recovery_test \
  --backup backup.dump --next-server next/bin/histmersion-server \
  --old-server old/bin/histmersion-server --checks rollback.json \
  --pg-bin "$M12_PG_BIN" --timeout 7200
```

`rehearse` also needs `--migrations`, the candidate's staged `db/migration/index.txt`: the history after the start
must equal it. Its data check is the next server's own `--data-check`, run before and after `--correct-spans` on a
read-only role the runner creates for the copy and drops at cleanup. `verification.json` maps **exactly**
`continuation`, `stores` and `budgets` (owner's bar of 2026-12-22: no master comparison) to executable paths relative
to inputs, for example `"stores": "checks/stores"`. `rollback.json` maps
exactly `data-check`, `rollback-writes`, `old-reads`, `old-data-check`, `old-exchanges`, `recovery-log`. A missing
adapter fails preflight. There is no skip flag. Each command must exit nonzero on any unmet check and write its
measurement/coverage report to stdout or scratch. Checks may be staged shell/JVM/Python launchers; no shell eval
or command strings are accepted in the JSON. The complete release adapters are S1 work dependent on M9–M11.

Every child gets M12_DATABASE, M12_SCRATCH, M12_INPUTS, HISTMERSION_DB_URL and HISTMERSION_SERVER_URL. All application
store/config/home variables point to scratch, runtime/agents/init and on-demand map fetches are disabled; the
converter points to an unreachable loopback port. An ingest check must use a stub converter through its own
isolated test harness. Paid providers and the owner's credentials are never inherited. The read/write comparison
adapters must create their own isolated old-app comparison copy on 55473 with the same `_test`/path guards and
clean it themselves; they must not use a pre-existing server. See [the full gate definitions](../../../rewrite/m12/plan.md).
Next and the normal rollback share scratch collection stores, so old reads next-written originals as well as rows.
Fallback uses a separate collection. The data-check/recovery adapters must seed any required filesystem originals
from the staged backup's matching file snapshot into those stores; pg_restore restores only the database.

Data-check runs before correction (only decided §2 refusals allowed) and afterward (no such refusals allowed).
The checker can distinguish stages from `steps.json`. Correction must leave V116 history unchanged; the next
server must add exactly V117 and both indexes. Verification runs in §4 order. Rollback runs next-written fixture
scenarios, stops next, executes §5's SQL atomically, starts old and runs its reads/data check/exchanges. It then
restores the original backup to the distinct fallback database, starts old and invokes `recovery-log` to verify
the manual owner-edit replay procedure on fixtures. Real recovery is an owner action, never an automatic replay.

Scratch retains logs, backup SHA-256 and an ordered `steps.json`; `passed` is written only after every check
succeeds. Only databases successfully created by this invocation are dropped; no FORCE, no removal of pre-existing
copies. The runner stops only the foreground process group it started. If cleanup cannot drop a database, the run
fails; inspect its sessions without terminating other lanes' work. Interrupted SIGKILL cannot run cleanup: retain
the recorded database names for manual test-copy cleanup. Ordinary interrupts and termination run cleanup.
Database copies are dropped after measurement; scratch evidence is retained until reviewed.

`candidate.sh restore|start|stop|drop --name <copy>_test` keeps one restored copy and its candidate server under
`target/m12/<copy>/` for S1's checks and the owner's side-by-side session (runbook §2–§3, T3). A jvm candidate
starts with `--java-home <jdk>`; `--env-file` passes only `HISTMERSION_PLUGIN_SECRET_*` and `HISTMERSION_JVM_OPTS`;
`--agents` (checks profile only) turns agents on for a scripted provider. `--clone-from <data dir>` clones
`uploads`, `gazetteer` and `bundles` only: never `agents` (it holds the Codex and Claude Code logins), and never a
file or directory named like a credential (`CREDENTIAL_NAMES` in `rehearsal.py`). `stop` finds the server by the
pid and start time it recorded and signals its process group, whatever the launcher's command line shows.
`continuation.py census|compare|readable` is T9: a read-only SQL census of the work in flight (the same tables in
both apps, so no REST shape is compared), the comparison of two censuses (an interrupted run paused at the start is
the one allowed move), and the new app's answer for every run in flight. `tables.py` compares every table of two
databases by row count and an order-free digest over their common columns (the import-once checks).

Fixture tests use a tiny synthetic schema/dump and staged process doubles. PostgreSQL really restores the dump,
applies the repository's exact V117 index SQL, and runs its inverse. The doubles model correction and foreground
HTTP readiness. They prove orchestration/guards, not application parity or either real-volume rehearsal.

```bash
M12_TEST_PG_BIN="$M12_PG_BIN" python3 -m unittest discover -s scripts/dev/m12 -p 'test_*.py' -v
python3 -m unittest discover -s tools/refactor -p test_oracle_retirement.py -v
python3 tools/refactor/OracleRetirement.py
shellcheck scripts/dev/m12/*.sh
```
