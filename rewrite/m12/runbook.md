# M12 runbook — restored copies, the side-by-side session, the cut-over, fix-forward, the promotion

The procedure behind [M12's plan](plan.md) (§0's decisions of 2026-12-22). Commands are given where they exist today;
a step whose tool does not exist yet says **to build (Tn)** and names the tool of [§9](#9-tooling-still-to-build).
Lanes run §2–§4 and §8 on copies only. §5, §6.4 and §7's owner steps are run by the owner, or by the coordinator with
the owner present. Nothing here is run against the live database, the live install, the live LaunchAgent or the live
data directory except where §5 says so.

Command names of the **old** app below are master's (`modules/cli/src/test/resources/contract/cli-help.txt` on
`origin/master`); those of the **candidate** are next's. Where next names an operation differently, the S1 record
says which, and this page is corrected in the same commit.

## 1. Names, places and ports

| thing | value |
|---|---|
| live install | `~/Applications/Histmersion` (bundle), LaunchAgent `com.histmersion.server` (`~/Library/LaunchAgents/com.histmersion.server.plist`) |
| live data | `LIVE="$HOME/Library/Application Support/Histmersion"`: `pg/` (24 GB on 2026-12-22), `backups/` (nightly `histmersion-<UTC>.dump`, about 8.7 GB each), `uploads/`, `agents/`, `gazetteer/`, `bundles/`, `logs/`, `plugins/` (the owner's `oabooks` 0.2.2 and `scadu` 0.2.1 with their `lib/`) |
| live config | `~/.config/histmersion/histmersion.conf` and the LaunchAgent's `EnvironmentVariables` (ADR 0006) |
| live ports | HTTP 8000, PostgreSQL 5433 (supervised by the server), converter 8100 |
| test cluster | 127.0.0.1:55473, user `histmersion`, trust auth, data in `$CHECKOUT/.claude/test-db/55473` (shared by every lane; `scripts/dev/test-db.sh up 55473 …` **wipes it** — never run it while a copy is in use) |
| candidate ports | HTTP **18800** (`http://localhost:18800`; the live tab stays `http://127.0.0.1:8000`, so the two never share cookies or local storage), converter off unless a check needs it (then 18810). Not 18000/18100: `scripts/bundle/smoke.sh` uses those (`scripts/bundle/smoke.json`) |
| copy names | `<purpose>_<yyyymmdd>[_<n>]_test`, e.g. `s1_20270105_test`, `sbs_20270108_test`, `cutover_verify_test` |
| scratch | `$CHECKOUT/target/m12/<copy name>/` (`rehearsal.py` refuses inputs or scratch outside the checkout's `target/`) |
| evidence | `$CHECKOUT/.claude/notes/m12/<copy name>/` (git-excluded): logs, step list, SHA-256s, reports. Counts and timings go into `acceptance.md`; nothing restored goes into git |

`CHECKOUT` is the coordinator's checkout of `next` (`~/Workspaces/GitHub/histmersion` or a worktree of it).
`PG="$CHECKOUT/runtime/postgres/.pixi/envs/default/bin"` (the client tools `scripts/dev/data-check.sh` uses; only
`psql`, `pg_restore` and `pg_dump` run, never `pg_ctl` against the test cluster).

## 2. Restore a copy into a `*_test` database on 55473

Used by S1 (checks), S2b (session), S3 (verifying the cut-over backup) and S4 (rehearsing a migration).

**2.1 Disk and memory first.** A restored copy took 18 GB at 2026-12-19's volume (m8 acceptance §70); with WAL during
the restore, the candidate's first-start migrations and a 10 GiB reserve, ask for **40 GiB free** on the data
volume (the test cluster's directory and the scratch are on it).

```bash
df -g "$HOME" | awk 'NR==2 {print $4 " GiB free"}'          # stop below 40
memory_pressure | tail -1                                     # stop if free memory is below 25 %
"$PG/pg_isready" -h 127.0.0.1 -p 55473                       # the test cluster is up
```

On 2026-12-22 the volume had **7.8 GiB** free: no copy fits until space is freed (plan §9, question 1).

**2.2 Pick the backup and record it.** The nightly backup is read in place; it is never moved or written.

```bash
DUMP=$(ls -t "$LIVE/backups"/histmersion-*.dump | head -1)
DB=s1_$(date +%Y%m%d)_test
EV="$CHECKOUT/.claude/notes/m12/$DB"; mkdir -p "$EV"
shasum -a 256 "$DUMP" | tee "$EV/backup.sha256"
"$PG/pg_restore" -l "$DUMP" > "$EV/backup.toc"                # readable, and its table list
```

**2.3 Restore.** Refuse an existing name; never `DROP … WITH (FORCE)` someone else's copy.

```bash
psql() { "$PG/psql" -X -w -h 127.0.0.1 -p 55473 -U histmersion -v ON_ERROR_STOP=1 "$@"; }
test -z "$(psql -d postgres -At -c "SELECT 1 FROM pg_database WHERE datname = '$DB'")"
psql -d postgres -c "CREATE DATABASE $DB TEMPLATE template0"
time "$PG/pg_restore" -w -h 127.0.0.1 -p 55473 -U histmersion -d "$DB" \
  --no-owner --no-privileges --exit-on-error -j 4 "$DUMP" > "$EV/restore.log" 2>&1
psql -d "$DB" -At -c "SELECT string_agg(version, ' ' ORDER BY installed_rank) FROM flyway_schema_history WHERE success"
# expect: 109 110 111 112 113 115 116
df -g "$HOME" | awk 'NR==2 {print $4 " GiB free"}'          # still above 10
```

About 10 minutes at today's volume (5 min 6 s on 2026-12-28, an 8.8 GB dump). `scripts/dev/m12/rehearse.sh` does 2.1–2.3 with the same guards (fresh name,
55473 only, 10 GiB check before and after), then checks the history after the start against the candidate's
`--migrations` list and runs the `continuation`, `stores` and `budgets` adapters (T4, built).
`scripts/dev/m12/candidate.sh restore --name "$DB" --backup "$DUMP" --pg-bin "$PG"` does 2.1–2.4 with the 40 GiB
reserve (T3, built).

**2.4 Counts before anything runs** (the S1 record's "before"):

```bash
psql -d "$DB" -c "ANALYZE"
psql -d "$DB" -At -c "SELECT relname, n_live_tup FROM pg_stat_user_tables ORDER BY relname" > "$EV/counts-restored.tsv"
```

For exact counts the continuation plan's data checks count rows themselves; this file is the quick before/after.

**2.5 Drop when done.** After the evidence is copied out:

```bash
psql -d postgres -c "DROP DATABASE $DB"
rm -rf "$CHECKOUT/target/m12/$DB"
```

## 3. Start the candidate beside the live install

The live app keeps running and is not touched. The candidate is a foreground process (never a LaunchAgent in this
section), with every path in scratch and its database the copy from §2.

**3.1 The candidate bundle.** The macOS arm64 native archive `release-local.sh` built on the owner's Mac (T1,
ADR 0123), or its jvm twin `histmersion-<ref>-macos-arm64-jvm` (T2): no native image, the kit and the CLI on the
pinned JDK (`--java-home` where the scratch `HOME` hides sdkman). Every native archive also carries the JVM fallback
`bin/histmersion-server-jvm`. A lane without the owner's Mac makes a jvm candidate with `assemble.py collect --origin
local` (scripts/bundle/README.md). Never a local native build on the shared machine.

```bash
ARCHIVE="$CHECKOUT/target/release/<ref>/histmersion-<ref>-macos-arm64.tar.gz"   # release-local.sh's output
(cd "$(dirname "$ARCHIVE")" && shasum -a 256 -c SHA256SUMS)
CAND="$CHECKOUT/target/m12/candidate"; mkdir -p "$CAND"
shasum -a 256 "$ARCHIVE" | tee "$EV/candidate.sha256"
tar -xf "$ARCHIVE" -C "$CAND" --strip-components 1             # the archive's top directory is the bundle
"$CAND/bin/histmersion-server" --self-check > "$EV/self-check.txt"   # first-party plugins, tzdb, resources
```

**3.2 Scratch stores as APFS clones.** `cp -c` clones on APFS: no space is used until the candidate writes.

```bash
S="$CHECKOUT/target/m12/$DB"; mkdir -p "$S/home" "$S/collection" "$S/config"
for store in uploads agents gazetteer bundles; do cp -cR "$LIVE/$store" "$S/collection/$store"; done
cp "$HOME/.config/histmersion/histmersion.conf" "$S/config/histmersion.conf"   # the owner's settings; env below wins
```

The base map and Calibre library are cloned the same way from the directories the live config names (T3 resolves
them). The LaunchAgent's environment is **not** copied: it may hold credentials.

**3.3 Profiles.** **Built (T3)**: `scripts/dev/m12/candidate.sh start --name "$DB" --profile session --server
"$CAND/bin/histmersion-server" --config "$HOME/.config/histmersion/histmersion.conf" --clone-from "$LIVE" --pg-bin "$PG"`
does 3.2–3.5 with `rehearsal.py`'s guards and its isolation list (`Rehearsal.isolated`); `stop` and `drop` are §3.7
and §2.5. The base map and Calibre clones and the `checks` profile's scripted provider are still manual. The manual
equivalent:

```bash
cat > "$S/env" <<EOF
PATH=$PG:/usr/bin:/bin
HOME=$S/home
TMPDIR=$S/home
LANG=C
HISTMERSION_CONFIG=$S/config/histmersion.conf
HISTMERSION_CONFIG_DIR=$S/config
HISTMERSION_BIND=127.0.0.1
HISTMERSION_PORT=18800
HISTMERSION_PUBLIC_URL=http://localhost:18800
HISTMERSION_SERVER_URL=http://localhost:18800
HISTMERSION_DB_URL=jdbc:postgresql://127.0.0.1:55473/$DB
HISTMERSION_DB_USER=histmersion
HISTMERSION_DB_PASS=
HISTMERSION_RUNTIME=false
HISTMERSION_SERVICE=none
HISTMERSION_INIT_AUTO=false
HISTMERSION_AGENTS_ENABLED=false
HISTMERSION_AGENTS_GENERATE=false
HISTMERSION_CONVERTER_URL=http://127.0.0.1:1
HISTMERSION_DATA_DIR=$S/collection
HISTMERSION_SPOOL_DIR=$S/collection/spool
HISTMERSION_ACQUIRE_SPOOL_DIR=$S/collection/acquire-spool
HISTMERSION_CORPUS_DIR=$S/collection/corpus
HISTMERSION_BACKUPS_DIR=$S/collection/backups
HISTMERSION_BUNDLES_DIR=$S/collection/bundles
HISTMERSION_LOG_DIR=$S/collection/logs
HISTMERSION_GAZETTEER_DIR=$S/collection/gazetteer
HISTMERSION_CALIBRE_LIBRARY_DIR=$S/collection/calibre
HISTMERSION_AGENTS_RUNTIMES_DIR=$S/collection/agents
HF_HUB_OFFLINE=1
EOF
```

`HISTMERSION_CONFIG_DIR` is set as well as `HISTMERSION_CONFIG` because next read its settings directory from the
former (m8 acceptance §70, "Found, not fixed here"). The `checks` profile (S1) adds a scripted AI provider for agent
runs; the `session` profile (S2b) keeps agents and the scheduler off, so the owner sees goals, managers and queues as
they stand, without anything firing on the copy. Neither profile reaches a paid provider or the owner's vaults.

**3.4 Correct, check, start.**

```bash
run() { env -i $(cat "$S/env") "$CAND/bin/histmersion-server" "$@"; }
run --correct-spans > "$EV/correct-spans.log" 2>&1           # "corrected N stored spans" (50 on 2026-12-19); stops, exit 0
run --data-check "jdbc:postgresql://127.0.0.1:55473/$DB?user=<select-only role>&password=<its password>" "$EV/data-check.json"
# exit 2 listing only CorrectableSpan before the correction; exit 0 (Clean) after it; a role that can write: exit 3
run > "$EV/server.log" 2>&1 &  echo $! > "$S/server.pid"     # or in its own terminal tab, in the foreground
curl -fsS http://localhost:18800/api/health                  # repeat until 200; the first start runs V117 and V118+
psql -d "$DB" -At -c "SELECT version, success FROM flyway_schema_history ORDER BY installed_rank" > "$EV/history.txt"
```

**3.4a Opening the candidate from another device (Tailscale).** `candidate.sh start … --remote 100.64.0.1` also
listens on this Mac's tailnet address (`HISTMERSION_BIND=127.0.0.1,<address>`; an address outside 100.64.0.0/10 and
fd7a:115c:a1e0::/48 is refused) and appends to the candidate's own copy of the settings: `trusted-networks` loopback
only, `authenticated-networks` the two tailnet ranges (every request from the tailnet needs the owner key, the public
operations included), no proxy and no refused network, `hosts` the tailnet names (`cp-m4.mjk-empire`,
`macbook-chili-piper.taila0b104.ts.net`; `--remote-name` replaces them) and the address, `origins` each of those on the
candidate's port, and `public-url` `http://cp-m4.mjk-empire:<port>`. The owner opens that URL on the other device and
pastes the candidate's key (`target/m12/<copy>/candidate/owner.key`) once. Nothing of Tailscale is touched: no
`tailscale serve`, no setting changed; the live app keeps its own `:8443` serve URL. Owner access needs the key from
every network, loopback included (next's rule); loopback alone may call the public operations (version, health, the
page settings) without it, which the readiness probe uses.

**3.5 The candidate's own MCP and CLI**, for agents running S1's checks (never the owner's `.mcp.json`):

```bash
mkdir -p "$S/mcp" && HISTMERSION_PUBLIC_URL=http://localhost:18800 python3 "$CHECKOUT/scripts/dev/mcp_json.py" "$S/mcp"
HISTMERSION_SERVER_URL=http://localhost:18800 "$CAND/bin/histmersion" state
```

(`just mcp-json <dir>` wraps the first; the agents of S1 are started in `$S/mcp`.)

**3.6 The live app is unchanged.** Before and after every session:

```bash
launchctl print "gui/$(id -u)/com.histmersion.server" | grep -E '^\s*(state|pid) ='
curl -fsS http://127.0.0.1:8000/api/health
```

**3.7 Stop.** `kill "$(cat "$S/server.pid")"`, then §2.5.

## 4. The side-by-side session (S2b)

Preconditions: S1 green on this candidate; §2.1's space; the owner has an hour or more.

1. Coordinator: §2 with `DB=sbs_<yyyymmdd>_test` on the newest nightly backup (or, if the owner wants today's data,
   a backup the owner takes first with the live app's own `histmersion backup`; it lands in `$LIVE/backups` and
   needs another 8.7 GB).
2. Coordinator: §3 with the `session` profile; `--correct-spans`; start; health 200.
3. Coordinator: §3.6 shows the live app as before.
4. Owner: two tabs, **live** `http://127.0.0.1:8000` and **candidate** `http://localhost:18800`. The candidate shows
   the data as of the backup's time (`$EV/backup.sha256` names the file and so the time). Suggested path, the owner
   free to leave it: the map and timeline at the densest areas with every layer on; search and the filters; a source
   page, an article page and its review state; places, periods, events and their cards with pictures; goals,
   managers, the work lists (acquire, tasks, log), approvals and the autopilot status; settings; the phone and tablet
   layouts (browser device mode). Automation is paused in the candidate on purpose.
5. Coordinator, live during the session: each remark as an issue, label `cut-over`, with "before" or "after" in the
   title prefix, a screenshot only if the owner offers one. Nothing is fixed during the session.
6. End: the owner says go, no-go, or "again after these". Recorded in `acceptance.md` (date, candidate digest,
   backup SHA-256, issues, decision). §3.7, §2.5.

A repeat session restarts the same copy with a new candidate when the data need not be fresher: drop and restore
only if the new candidate's migrations differ (a migrated copy cannot be migrated again from V116).

## 5. The cut-over session (S3)

Owner present throughout. Plan for half a day; S2's record gives the expected durations. `SESSION` is the evidence
directory `$CHECKOUT/.claude/notes/m12/cutover-<yyyymmdd>`.

**5.0 Preflight** (abort here costs nothing):

```bash
mkdir -p "$SESSION"
shasum -a 256 "$ARCHIVE"                                                   # equals the digest S2 and S2b used; §3.1 unpacked it to $CAND
df -g "$HOME" | awk 'NR==2 {print $4 " GiB free"}'                         # ≥ 40 (5.3 restores a copy)
curl -fsS http://127.0.0.1:8000/api/health
histmersion about | tee "$SESSION/about-old.txt"                            # the old app's build commit → OLD_COMMIT
ls "$LIVE/plugins"                                                          # the owner's plugins; their next builds are ready (S1)
```

**5.1 Drain the old app.** Nothing may be mid-step when it stops.

```bash
histmersion agent autopilot drain
histmersion agent autopilot                       # repeat until the status says DRAINED: nothing queued or running
histmersion state --json      > "$SESSION/state-before.json"
histmersion agent approvals   > "$SESSION/approvals-before.txt"
```

Close the owner's other clients of the live app (Claude sessions using its MCP server, open web tabs that edit). The
continuation plan names any further "before" snapshot its checks compare with after the start (**its tool, T9**).

**5.2 The pre-cut-over backup**, kept in two places:

```bash
histmersion backup | tee "$SESSION/backup.txt"                 # prints the file; BK=<that path>
shasum -a 256 "$BK" | tee "$SESSION/backup.sha256"
cp "$BK" "<off-machine target>/"                               # plan §9, question 2
shasum -a 256 "<off-machine target>/$(basename "$BK")"         # equal
cp -c "$BK" "$HOME/Histmersion-cutover/"                       # out of the nightly rotation; an APFS clone
cp -c "$BK" "$(dirname "$BK")/pinned-$(basename "$BK")"        # pinned: next's keep never deletes a pinned- name
```

The `pinned-` copy stays restorable from the server (`histmersion restore pinned-<name>`) while the new app's nightly
backups, merge applies and bundle imports rotate the others (data-safety review F8).

**5.3 Verify the backup** by restoring it: §2.2–2.3 with `DUMP="$BK"`, `DB=cutover_verify_test`; then the data
check (T5) on that copy. Stop on any refusal not already decided (span cases are decided; the correction handles them).
Then §2.5. This is the read-only data check of migration §3, run on the backup instead of the live database.

**5.4 Stop the old service.**

```bash
launchctl bootout "gui/$(id -u)/com.histmersion.server"
launchctl print "gui/$(id -u)/com.histmersion.server" 2>&1 | head -1      # "Could not find service"
lsof -nP -iTCP:8000 -iTCP:5433 -iTCP:8100 -sTCP:LISTEN                  # nothing
"$HOME/Applications/Histmersion/pg/bin/pg_ctl" -D "$LIVE/pg" status      # "no server running"; else stop -m fast
```

Abort from here to 5.6's first start: §5.9 (a).

**5.5 Install the candidate**, keeping config, environment, backups, plugins and the old bundle. First the settings
and the service's environment, by the decided rules (plugin `env:` secrets under `HISTMERSION_PLUGIN_SECRET_`, the
former `oa-index` carried to its successors; `scripts/bundle/README.md`, "The cut-over handoff"); `plan` writes only
into `$SESSION/handoff`, and has the candidate's server read the planned settings:

```bash
cp -cR "$HOME/Applications/Histmersion" "$SESSION/old-bundle"            # for §5.9 (a) and §6; an APFS clone
cp "$HOME/Library/LaunchAgents/com.histmersion.server.plist" "$SESSION/old-service.plist"
cp "$HOME/.config/histmersion/histmersion.conf" "$SESSION/old-histmersion.conf"
python3 -B "$CHECKOUT/scripts/bundle/handoff.py" plan --config "$SESSION/old-histmersion.conf" \
  --environment "$SESSION/old-service.plist" --kit "$CAND/kit" --data "$LIVE" \
  --plugin ~/Workspaces/GitHub/histmersion-plugin-oabooks-next --plugin ~/Workspaces/GitHub/histmersion-plugin-scadu-next \
  --validate-with "$CAND" --out "$SESSION/handoff" | tee "$SESSION/handoff.txt"   # exit 3: the candidate refuses them
python3 -B "$CHECKOUT/scripts/bundle/handoff.py" apply --plan "$SESSION/handoff" \
  --config-target "$HOME/.config/histmersion/histmersion.conf" \
  --plist-target "$HOME/Library/LaunchAgents/com.histmersion.server.plist"   # refuses a loaded service or a changed file
bash "$CAND/installers/install-macos.sh" "$CAND" --no-start              # default: local relink of the owner's plugins,
                                                                         # prebuilt fallback; --jvm if S2 chose it
ls -d "$HOME/Applications/Histmersion.old"                               # the old bundle, kept by the installer
```

**Access settings in the plan.** Next keeps master's `auth.*` keys, but two meanings changed, and `plan` handles both
(its report lists every line it adds):

- Master admitted `server.public-url`'s host and page origin by itself; next admits only loopback and what `auth.hosts`
  and `auth.origins` list. `plan` appends `histmersion.auth.hosts += "<public-url host>"` when it is missing, and
  `histmersion.auth.origins += "<scheme>://<name>[:<port>]"` for the public-url host and every name in `auth.hosts`
  (with the owner's settings: `https://macbook-chili-piper.taila0b104.ts.net:8443` and `https://cp-m4.mjk-empire:8443`),
  so the page served by `tailscale serve` keeps sending changes and `cp-m4.mjk-empire` keeps working. The service's
  `HISTMERSION_PUBLIC_URL`, when set, wins over the file.
- Master let a request from `auth.trusted-networks` act as the owner without the key (`trusted-as`); next lets it in
  only as anonymous (the public operations), and the key, or a browser session it opened, is needed for everything
  else, from every network. The owner's settings trust the tailnet, so after the switch the owner's other devices ask
  for the key once. `plan` reports this as `CHECK:` and does not change it: nothing is let in more than before; to have
  the tailnet need the key for the public operations too, move its ranges to `auth.authenticated-networks`. `proxy-
  networks` (loopback, for `tailscale serve`) carries over unchanged and is required by next when public-url is https.

The owner's plugins must be in the next-built form S1 checked (plan §9, question 6). Check memory before a local
relink (§2.1's `memory_pressure`). Master's plugin jars are not in next's plugin index (`index.tsv`; master kept
`index.json`), so `plugin add` does not replace them, and an SPI-4 jar left in the folder fails the relink's
pre-flight. Remove them by file name (`$SESSION/handoff.txt` lists them), then add the jars `handoff.py plugins`
built and tested (T13), and check the set before the first start:

```bash
histmersion plugin rm oabooks-0.2.2.jar && histmersion plugin rm scadu-0.2.1.jar
histmersion plugin add "$SESSION/plugins/repo/com/histmersion/histmersion-plugin-oabooks_3/0.4.1/histmersion-plugin-oabooks_3-0.4.1.jar" --yes
histmersion plugin add "$SESSION/plugins/repo/com/histmersion/histmersion-plugin-scadu_3/0.4.1/histmersion-plugin-scadu_3-0.4.1.jar" --yes
histmersion plugin rebuild --check                                       # both register on the JVM with the candidate's kit
histmersion plugin rebuild --no-restart                                  # or --jvm; the service is still unloaded
```

`$SESSION/plugins` is the output of `handoff.py plugins --bundle "$CAND" --config "$SESSION/handoff/histmersion.conf"
--installed "$LIVE" --plugin <each repository> --out "$SESSION/plugins"`, run in S1 against copies: it tests and
publishes each plugin with the candidate's `maven/`, then removes the copied master jars and adds the new ones in a
scratch data directory and runs the same `plugin rebuild --check`.

**5.6 Correct the spans, then start.**

```bash
# the one-time correction with the service's own settings and environment: to build (T7)
"$HOME/Applications/Histmersion/bin/histmersion-service-run" --correct-spans | tee "$SESSION/correct-spans.log"
launchctl bootstrap "gui/$(id -u)" "$HOME/Library/LaunchAgents/com.histmersion.server.plist"
curl -fsS http://127.0.0.1:8000/api/health                              # repeat until 200; migrations V117+ run first
```

The correction starts the bundled PostgreSQL itself (the service is still unloaded) and stops without migrating; S2
proves both. From the first successful start on, problems are fixed forward (§6).

**5.7 Checks** (failure: §5.9 (b)):

```bash
"$HOME/Applications/Histmersion/pg/bin/psql" -h 127.0.0.1 -p 5433 -U histmersion -d histmersion -At \
  -c "SELECT version, success FROM flyway_schema_history ORDER BY installed_rank" | tee "$SESSION/history.txt"
histmersion about | tee "$SESSION/about-new.txt"                         # the candidate's commit
histmersion state --json > "$SESSION/state-after.json"
curl -fsS -X POST http://127.0.0.1:8000/mcp -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}' | head -c 300
"$HOME/Applications/Histmersion/bin/histmersion-server" --self-check | tail -5   # the owner's plugins registered
```

Then the continuation plan's quick checks against the live app (T9: state, approvals, goals, managers and schedules
equal to the "before" snapshot), a search, a source page, an article page and the map in the browser, one agent
probe, and finally the undrain (`histmersion agent autopilot undrain`, or next's name for it).

**5.8 Workspace and tag.**

- The research workspace: regenerate `.mcp.json` (`just mcp-json <workspace>`, unchanged URL) and the skills and hooks
  for the accepted CLI/MCP differences (migration §6), as one commit in that workspace. Next's generator for the
  skill tree is M9's (`histmersion agent generate` on master): **to confirm (T10)**. The skills' rewrite for next's
  tools is `skills-cutover.md`.
- Remove the user-level `hist-db` MCP server (owner decision 2026-12-23): it duplicates the workspace's `histmersion`
  server at the same URL, so every session lists each tool twice. `claude mcp remove --scope user hist-db`, then
  `claude mcp list` shows only `histmersion` (the skills render their tools as `mcp__histmersion__…`).
- Tag the old app's commit (owner's key):

  ```bash
  git fetch origin && git merge-base --is-ancestor "$OLD_COMMIT" origin/master
  git tag -s pre-rewrite -m "The app as installed until the cut-over of <yyyy-mm-dd>" "$OLD_COMMIT"
  git push origin pre-rewrite
  ```

- The session record in `acceptance.md`: times, digests, backup SHA-256 and its two locations, migrations applied,
  spans corrected, check results, the owner's acceptance.

**5.9 Abort paths.**

- **(a) Before the new app's first start** (from 5.4 up to 5.6's `bootstrap`): the database is V116 with only the
  corrected spans, which the old app reads (m8 acceptance §70). Unload any new service, put the old bundle and the
  old plist back (`~/Applications/Histmersion.old`, `$SESSION/old-service.plist`), `launchctl bootstrap` it, check
  health, undrain. **To build and test with fakes (T8)**: one command for this, run once in S2; until then these
  steps by hand, the new bundle moved aside (not deleted) for the record.
- **(b) After the first start**: no switching back. Leave the app running if it serves reads, or stop it; record the
  failure; fix forward (§6.2). Only the owner may choose §6.4.

## 6. The first days: fix-forward (S4)

**6.1 Daily**, for two weeks or until the owner ends it:

```bash
curl -fsS http://127.0.0.1:8000/api/health
histmersion about                                     # the installed commit
histmersion state                                     # runs moving, nothing stuck
histmersion backups | head -3                         # the nightly backup ran, its size near yesterday's
grep -c '"level":"ERROR"' "$LIVE/logs/server.log"     # errors since the last look; read the new ones
```

**To build, optional (T11)**: `scripts/dev/m12/daily.sh` printing these as one report.

**6.2 A problem found.**

1. Issue, label `cut-over`, severity `data` (something lost or wrong in storage), `blocks research`, or `annoyance`.
2. How the old app did it: `git show pre-rewrite:<path>`, `git log pre-rewrite -- <path>`; if behaviour must be seen,
   the old bundle (`$SESSION/old-bundle`) runs on a restored copy of the pre-cut-over backup exactly as §3 runs the
   candidate (T3 takes `--server <bundle>`).
3. Fix on `next` with a test that fails before it; a lane's normal PR.
4. A new candidate bundle (T1). If it carries a migration: rehearse it on a restored copy of a **post-cut-over**
   backup (§2, §3, T5 before and after) first.
5. Install: `histmersion backup` first (§5.2's checksum), then `bash "$CAND/installers/install-macos.sh" "$CAND"`
   (it stops, replaces and restarts the service; old bundle kept as `.old`); §5.7's checks.

**6.3 Backups.** The pre-cut-over backup stays in both places (§5.2) until the owner releases it. The nightly backups
of the new app are checked once in the first week: §2 restore of the newest into `s4_<yyyymmdd>_test`, the candidate
of §3 started on it, health 200, §2.5.

**6.4 Last resort (owner's decision only).** Everything written since the cut-over is lost unless re-entered. Keep the
new app's database (do not drop or overwrite it); install the old bundle (`$SESSION/old-bundle`) with master's
installer from a worktree of `pre-rewrite`, pointed at a **fresh** database name in the bundled cluster; restore the
pre-cut-over backup into it with the old app's `histmersion restore`; start; re-enter the owner's own changes by hand
from the new app's structured log (`Written` events) or by reading the kept database with the new app. Not rehearsed
(plan §0); written out in full only if it is ever chosen.

## 7. Promotion of `next` to `master` (S5's last step)

Preconditions: S3 done; S5's retirement done (`python3 tools/refactor/OracleRetirement.py` lists no master-answer
reader); the `pre-rewrite` tag pushed. Live state checked on 2026-12-22: the default branch is `master`; `master` has
no classic branch protection; two rulesets — 27730048 "Linear signed" (every branch: signed commits, linear history)
and 28794170 "next: enforcement" (`next`: no deletion, no force push, linear, signed, required checks `format`,
`build`, `build-canaries`, `integrity-base-rules`, `integrity-base-canaries`; no merge queue).

**7.1 On `next`, one enforcement-only pull request** (`.github/workflows/` is an enforcement path):

| file | change |
|---|---|
| `.github/workflows/next.yml` | `git mv` to `ci.yml`; `name: ci` (line 1); concurrency group `ci-${{ github.ref }}` (line 14); triggers stay `[next, master]` (lines 3–9). Job names stay (`format`, `build`, `build-canaries`, `native`, `browser`): the rulesets match job names, so they need no change |
| `.github/workflows/integrity.yml` | `workflow_run.workflows: [next]` → `[ci]` (lines 6–8). It only matters once this file is `master`'s: `workflow_run` and `pull_request_target` take the default branch's copy. Same commit as the rename |
| `.github/workflows/bundle.yml` | next's bundle workflow (T1, ADR 0123): on `workflow_dispatch` and `v*` tags only (ADR 0031), the jvm release for linux-x64 / linux-arm64 (no native image: CI cannot build one, ADR 0117): collect, assemble, smoke (`smoke.sh --mode jvm`), archive + SHA-256 as artifacts or release assets. The macOS archives come from `release-local.sh` on the owner's Mac. The promotion's tree replaces master's file with it |
| `.github/workflows/remote-cache.yml` | unchanged while `next` stays the integration branch (uploads on push to `next`); if `next` is retired, `branches: [master]` and `refs/heads/master` |
| `ci.yml`'s `browser` job | drop the "fixture replay" database step and wording (lines 219–229 of today's `next.yml`) if S5 removed the replay |
| `.github/enforcement/ruleset-master.json` | required contexts made consistent with what the integrity workflow reports at that time (job-name contexts as the live `next` ruleset, or the app's `integrity/…` statuses with `integration_id`, rewrite/m0/integrity.md step 7); keep `integrity-signatures` (T12) |
| names of `next.yml` elsewhere | `docs/adr/0075-…md` (lines 16, 53), `scripts/bundle/README.md` (line 88), `rewrite/m0/integrity.md`, `rewrite/m11/acceptance.md` (history: leave), the contributing skills that name it |

The owner-local automation (`.claude/notes/merge-auto.sh`, the pre-push queue) is checked for the workflow name
`next` and adjusted outside git.

**As prepared (T12, ADR 0124 on the branch).** Two branches from `next`, held with `merge-train.skip` until the
cut-over day:

- `m12-t12-promotion`: the rename with integrity's `workflow_run` (one commit); `bundle.yml`'s `release-tag` job,
  which refuses a `v*` tag whose commit `master` does not contain, while `workflow_dispatch` still builds any ref; the
  docs (ADR 0124, ADRs 0075 and 0117, `rewrite/m0/integrity.md`). `scripts/bundle/README.md` no longer names
  `next.yml`, and no contributing skill does.
- `m12-t12-browser`, stacked on it: the browser job without the database. Its first step refuses any suite under
  `modules/web/test` that reads `HISTMERSION_TEST_DB_URL`, so it stays red until S5 has removed `replay.test.mjs` and
  `oracle.test.mjs`. Enqueue it after that.
- `ruleset-master.json` already mirrors the live `next` ruleset 28794170 (job-name contexts, strict, no merge queue)
  and adds `integrity-signatures`, so it needs no change.

When `m12-t12-promotion` lands, the same moment, outside git: `merge-auto.sh` step 0's two
`gh run list --workflow next.yml` calls read `--workflow ci.yml`. Otherwise they read only the runs from before the
rename and hold every landing. Its branch names (`--base next`, `origin/next`, `next-batch`) stay, because `next` stays
the integration branch. `prepush.sh` and `merge-stacks.sh` name no workflow.

**7.2 The promotion commit** (owner, security key; rewrite/m0/integrity.md, "The owner's flow for a batch into
`master`"):

```bash
git fetch origin
batch=promote-cutover-$(date +%Y-%m-%d)
commit=$(SSH_AUTH_SOCK= git -c gpg.format=ssh -c user.signingkey=$HOME/.ssh/id_ed25519_sk \
  commit-tree -S -p origin/master -m "Promote next at $(git rev-parse --short origin/next)" 'origin/next^{tree}')
git -c gpg.ssh.allowedSignersFile=<(git show origin/next:.github/enforcement/allowed_signers) verify-commit "$commit"
git push origin "$commit:refs/heads/$batch"
gh pr create --base master --head "$batch" --title "Promote next at $(git rev-parse --short origin/next)" --body ""
```

The tree is `next`'s, so master's `ci.yml` and `bundle.yml` are replaced by next's in this one commit, and master's
history (and `pre-rewrite`) stays below it.

**7.3 Its checks.** The pull request runs `ci.yml` from the merge ref (`format`, `build`, `build-canaries`, `native`,
`browser`). The integrity jobs come from `master`'s current `integrity.yml` (`pull_request_target`), which does not
carry `scripts/enforcement/` yet: this first promotion is trusted on the owner's review (integrity.md). Green →

```bash
git fetch origin && git merge-base --is-ancestor origin/master "$commit" && git push origin "$commit:master"
```

**7.4 Rulesets, after the push** (before it, required contexts master's old workflows do not produce would block the
promotion itself):

```bash
gh api repos/histmersion/histmersion/rulesets -X POST --input .github/enforcement/ruleset-master.json
gh api repos/histmersion/histmersion/rulesets --jq '.[] | [.id, .name, .enforcement] | @tsv'
```

"Linear signed" and "next: enforcement" stay. The default branch stays `master`.

**7.5 Verify.** A trivial pull request into `next`: `ci` jobs report `format`, `build`, `build-canaries`; the
integrity statuses now come from `master`'s (= next's) `integrity.yml`, including the `workflow_run` path on a merge
group. A push to `next` runs `remote-cache`. A `workflow_dispatch` of `bundle` produces the three archives. Then close
#626 (if S5's record is complete) and record the promotion commit in `acceptance.md`.

## 8. The rehearsal (S2)

§5 on a restored copy, in a scratch home, with the real installer. Substitutions:

| §5 step | in the rehearsal |
|---|---|
| 5.0–5.1 | the old app is the live one, untouched: no drain; record §3.6 before |
| 5.2–5.3 | §2 restore of the newest nightly backup into `s2_<yyyymmdd>_test`; time a `pg_restore` of it as the stand-in for 5.3 |
| 5.4 | nothing to stop |
| 5.5 | `python3 -B scripts/bundle/macos-rehearsal.py stage "$CAND" "$HOME/Histmersion-rehearsal-<n>" s2_<yyyymmdd>_test` installs into the scratch home under `com.histmersion.test.rehearsal` with `--no-start` (T6); the agent stays unloaded for 5.6, `start` loads it for 5.7, `finish` unloads, uninstalls and removes the scratch home. `handoff.py plan` and `plugins` run on copies (`--out` under `target/`); `apply` targets copies of the settings file and plist, never the live ones |
| 5.7 (smoke) | `bash scripts/bundle/smoke.sh "$CAND" --mode native` and `--mode jvm` beside the live install: its own ports (`smoke.json`), a `smoke_*_test` database on 55473, the live install, data, settings and service checked unchanged afterwards (`scripts/bundle/README.md`, "Smoke test beside the live install") |
| 5.6 | `macos-rehearsal.py correct-spans <scratch>` (T7 under the scratch service's environment), then `macos-rehearsal.py start <scratch>` (`launchctl bootstrap` of the test label, health wait) |
| 5.7 | the same checks against the scratch port; the continuation quick checks (T9); `--self-check` lists the owner's plugins in their next form |
| 5.8 | `.mcp.json` generated into scratch and compared with the workspace's; no tag |
| 5.9 (a) | nothing to rehearse: T8 is obsolete under fix-forward |

Record each command, exit status and duration; the migrations applied and their time at live volume; spans
corrected; uninstall and scratch removal; §3.6 after. A second rehearsal only if the first changed the candidate or
this runbook.

The first run, on 2026-12-28, is [rehearsal-2026-12-28.md](rehearsal-2026-12-28.md): the restore, both data checks,
the correction, the first start (V117–V120) and the checks on a jvm candidate, without the installer steps, which
wait for T1's first release. What it changed here: the data check before the start admits what the candidate's own
migrations fix and a third one after the start must be clean (T4); T9's snapshot takes `--token-file`; the owner's
plugins need their grant digests in `plugin-host.approved-grants` before `plugin rebuild --check` passes (its F3).

The installer steps ran on 2026-12-30, [rehearsal-2026-12-30.md](rehearsal-2026-12-30.md): T1's first release, 5.5–5.7
with the real installer under test labels (a fresh bundled cluster and a database on 55473), the owner's plugins
relinked into the native binary, both smoke runs, and `finish`. What it changed here: `macos-rehearsal.py` gives the
scratch install its own PostgreSQL and converter ports and takes `--fresh-cluster` (T6).

## 9. Tooling still to build

| id | tool | why | owning slice (builder) |
|---|---|---|---|
| T1 | **built** (branch `t-bundle-release`, ADR 0123): `scripts/bundle/release-local.sh <ref> [--smoke] [--jvm-only] [--pg/--converter <runtime>] [--lock <dir>]` on the owner's Mac (`HISTMERSION_NATIVE_HOST=owner-mac`, the pinned GraalVM, `SLOTH_JAR`, a clean checkout): producers, the queue's native path through `native.py`, runtimes, licence inventory (`dependencies.py`), `assemble.py collect`, the native and the jvm macos-arm64 release, smoke, archives + `.sha256` + `SHA256SUMS` in `target/release/<ref>/`. CI's `bundle.yml` (`workflow_dispatch` + `v*` tags) builds and smokes the jvm release for linux-x64 / linux-arm64 only, no native image (its own enforcement commit). **First run end to end on 2026-12-30** ([rehearsal-2026-12-30.md](rehearsal-2026-12-30.md)): 20–23 min with the runtimes reused, after its fixes D1–D8; a release-sized converter build needs ~12 GiB of disk beyond the 15 GiB reserve | the macOS candidate for S1–S3 and every fix in S4; replaces master's `bundle.yml` at the promotion | M12 S1 needs it; built by M11 S6/S10 |
| T2 | **built** (`t-bundle-release`): the jvm release variant (`bin/histmersion-server` = the JVM launcher over `kit/`, `bin/histmersion` = `cli-jvm.sh` over `cli-jvm/`; build record `mode=jvm`), assembled from the same inputs as T1 by any machine (`--origin local` for a lane's candidate), and `bin/histmersion-server-jvm` in every native release; the installer installs a jvm release in JVM mode on any JDK of the kit's major. Preflight suite `test_jvm_preflight.py` (kit checks, order, plugins and their resolved dependencies, provenance refusal, exported install/runtime, the JVM CLI) | candidate without a native image (fallback for T1, and the owner's plugins without relink) | M12 S1 needs it; M11 S3 |
| T3 | **built** (branch `m12-tools`): `scripts/dev/m12/candidate.sh restore\|start\|stop\|drop --name <copy>_test [--profile checks\|session]` over `rehearsal.py`'s guards. `restore --backup <dump> --pg-bin <dir>`: 40 GiB free before and 10 after, 25 % free memory, fresh name, backup read in place, `pg_restore -j 4`, adopted history checked, SHA-256 and restored counts recorded. `start --server <bin> [--config <file>] [--clone-from <data dir>]`: refuses a server inside `~/Applications/Histmersion` and the ports 8000/5433/8100/18000/15433/18100; `session` listens on 18800, `checks` on an ephemeral port; APFS clones of `uploads`, `agents`, `gazetteer` and `bundles`, a copy of the config, the isolation env of §3.3, data check → `--correct-spans` → data check (once per copy), detached start, health wait, `mcp/.mcp.json`. `stop` signals only the process group it started, found by its recorded pid and start time (F14: a jvm launcher's command line does not name the launcher). `--java-home <jdk>` runs a jvm candidate, `--env-file` passes only `HISTMERSION_PLUGIN_SECRET_*` and `HISTMERSION_JVM_OPTS` (the scratch plugin keys), `--agents` turns agents on in the `checks` profile for a scripted provider (the isolated environment has no provider CLI, login or key). `drop` refuses a running candidate, drops the copy and its read-only role, removes the clones and keeps the evidence (`target/m12/<copy>/`). **Not yet**: base map and Calibre library clones (their directories come from the live config), §3.6's live-app check | §2–§4, S4's look at the old app | **S1** |
| T4 | **built** (`m12-tools`): `rehearse` takes `--migrations <the candidate's db/migration/index.txt>` (must begin with V109–V116) and checks the history after the start against it; the V117 indexes only when 117 is listed. The adapters are `continuation`, `stores` and `budgets`; the master-comparison ones are gone. The data check is the server's own `--data-check` on a read-only role the runner creates and drops: before the correction only `CorrectableSpan` may be listed, after it the report must be clean | S1 runs through it | **S1** (removal of the `rollback` mode and `rollback-rehearse.sh`: S5) |
| T5 | **built** (`m12-tools`): `histmersion-server --data-check <jdbc-url> <report.json>`. The URL may carry `user=`/`password=` of a SELECT-only role; a role that can write is refused before anything is read (exit 3). It counts every row of every base table with its registered owner (Unowned, Missing, Unreadable are problems), reads 13 tables through their owners' row types (`jobs`, the personal, identity and log tables, `findings`, `sources`; refusals by reason and count), lists every span outside history keyed with its correction (`CorrectableSpan`) or `UncorrectableSpan`, and records the Flyway history. Strict JSON to the file; exit 0 clean, 2 problems, 3 refused or failed. **Not yet**: the other tables are `CountOnly` until their owners add table checks (the gap rows of the continuation plan §1.6), jsonb shapes, vocabularies, host links, dangling links, schema-vs-fresh-migrate (`scripts/dev/data-check.sh` still compares the schema) | S1, S3's 5.3, S4's migrations | **S1** |
| T6 | **built** (`t-bundle-release`): `macos-rehearsal.py stage <bundle> <scratch> <db> [--java-home]` installs with `--no-start` and writes a private `rehearsal.json`; `correct-spans <scratch>` runs `service_run.py -- --correct-spans` against the scratch plist while unloaded; `start <scratch> [--wait]` bootstraps the test label and waits for health (left loaded when it never answers); `status`; `finish` unloads, uninstalls, verifies removal and removes the scratch home. `run` keeps the one-shot load, health, unload. Since 2026-12-30 (installer rehearsal D3): scratch ports for the bundled PostgreSQL and the converter, so the copy on 55473 is an external database and the live converter's 8100 is never supervised; `--fresh-cluster` installs against the bundled cluster (initdb in the scratch data directory) | S2 | **S2** |
| T7 | **built** (`m12-tools`): `python3 <bundle>/installers/service_run.py [--service-file F] [--label L] [--program P] -- --correct-spans` (or `-- --data-check <url> <report>`). It reads the plist or unit the installer wrote, refuses while the service runs, and runs the command in the foreground with exactly that environment and working directory; it exits with the command's status (2 when it cannot run it) | S2, S3's 5.6 | **S2** |
| T8 | **obsolete** under fix-forward (plan §0, 2026-12-22): no rollback before or after the first start; the pre-cut-over backup and the tag are the last resort (§6) | — | — |
| T9 | **built**, functional since F5 (`m12-data-safety`): `python3 scripts/dev/m12/continuation.py census --psql <psql> --dsn <database> --out <file>` before the old app stops and after the new one starts, on the same database, then `compare <before> <after>`, then `readable <after> --server <url> --token-file <owner.key>`. The census is SELECTs in a read-only transaction over the tables both apps use (runs, their checkpoints, one-piece jobs, open approvals, managers and their open items and hints, goals, schedules, focus, open work-list items, the autopilot), keyed by id, so no REST shape is compared; the one move the start may make is an interrupted run `running` → `paused`. `readable` asks the new app for every run in flight (`GET /api/agents/runs/{id}/status`) | S1, S3's 5.1/5.7 | the [continuation plan](continuation-plan.md)'s (S1) |
| T10 | **built** (branch `m12-t10-skills`): `just plugin` runs next's writer (`generatePlugin`, server tests) and `histmersion agent generate` the runtime trees; the canonical skills, the review panel's CLI lines and the writing guide name next's tools and commands, and `plugin/` is regenerated from them; `SkillSurfaceSuite` fails on a placeholder, call example or `histmersion …` line next lacks; the accepted renames are `surface-renames.md`. The hooks the skills mentioned were never wired and their sentences are gone (owner decision 5); no hook is generated | S3's 5.8 | **S3** (generator from M9) |
| T11 | `scripts/dev/m12/daily.sh` (optional): §6.1 as one report | S4 | **S4** |
| T12 | **prepared, held** (branches `m12-t12-promotion` and `m12-t12-browser`, §7.1 "As prepared"): the promotion change set of §7.1 (CI rename, integrity `workflow_run`, bundle workflow wired, browser job's replay step, `ruleset-master.json` contexts, references to `next.yml`) | §7 | **S5** |
| T13 | the owner's plugins `oabooks` and `scadu` rebuilt against next's `plugin-api`, tested with `plugin-testkit`, installed in the candidate's form | without them the candidate loses two of the owner's collections | **S1** (in the plugins' own repositories). Checked by `scripts/bundle/handoff.py plugins` (M11 §2.6): 0.4.1 of both publishes against next's `maven/`, both register on SPI 24 and pass the relink pre-flight after master's jars are removed; their own tests need the security branch's grant-approval API (`Grants.Digest`, `plugin-host.approved-grants`), which is not on `next` yet |
