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
| live config | `~/.config/histmersion/histmersion.conf` and the LaunchAgent's `EnvironmentVariables` (ADR 0006). On 2026-12-31 it names no `oa-index` key and no `env:` secret reference; `plugins.scadu.annas-archive-key` is a `keepassxc` vault reference; `auth.trusted-networks` lists the tailnet |
| keys after the switch | next writes `owner.key` (the CLI and the browser) and `mcp.key` (the assistants' `.mcp.json`) beside the settings file, `~/.config/histmersion/`, at its first start; every request but the public operations needs one, loopback included |
| off-machine backup | `~/Nextcloud/Backups/histmersion-cutover-<yyyymmdd>/` (the owner's Nextcloud folder, synced off the machine), kept three months after the cut-over (plan §9) |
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
for store in uploads gazetteer bundles; do cp -cR "$LIVE/$store" "$S/collection/$store"; done   # never agents/
cp "$HOME/.config/histmersion/histmersion.conf" "$S/config/histmersion.conf"   # the owner's settings; env below wins
```

The base map and Calibre library are cloned the same way from the directories the live config names (T3 resolves
them). The LaunchAgent's environment is **not** copied: it may hold credentials. Nor is `agents/` (F1: it holds the
Codex and Claude Code logins); the candidate's agents store starts empty. `--clone-from` also leaves out any file or
directory named like a credential (`auth.json`, `.credentials.json`, `*.key`, `.env`, … — `CREDENTIAL_NAMES` in
`rehearsal.py`); the manual loop above has no such filter, so use it only on stores checked to hold none.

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

Next takes its settings directory (where it keeps `owner.key` and `mcp.key`) from `HISTMERSION_CONFIG`'s parent, else
`$XDG_CONFIG_HOME/histmersion` (`Layers.UserFile.located`); `HISTMERSION_CONFIG_DIR`, which m8 acceptance §70 needed,
is read by nothing on next any more. The authoritative isolation list is `rehearsal.py`'s `isolated` (it also turns
off the base map's on-demand fetches and points the base map, places, gazetteer drop folder, Calibre originals, agent
prompts and Claude config into scratch); prefer `candidate.sh` to this block. The `checks` profile (S1) adds a scripted AI provider for agent
runs; the `session` profile (S2b) keeps agents and the scheduler off, so the owner sees goals, managers and queues as
they stand, without anything firing on the copy. Neither profile reaches a paid provider or the owner's vaults.

**3.4 Correct, check, start.**

```bash
run() { env -i $(cat "$S/env") "$CAND/bin/histmersion-server" "$@"; }
run --correct-spans > "$EV/correct-spans.log" 2>&1           # "corrected N stored spans" (50 on 2026-12-19); stops, exit 0
run --data-check "jdbc:postgresql://127.0.0.1:55473/$DB?user=<select-only role>&password=<its password>" "$EV/data-check.json"
# exit 2 listing only CorrectableSpan before the correction; exit 0 (Clean) after it; a role that can write: exit 3
run > "$EV/server.log" 2>&1 &  echo $! > "$S/server.pid"     # or in its own terminal tab, in the foreground
curl -fsS http://localhost:18800/api/health                  # repeat until 200; the first start runs V117–V123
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
mkdir -p "$S/mcp" && HISTMERSION_CONFIG="$S/config/histmersion.conf" HISTMERSION_PUBLIC_URL=http://localhost:18800 \
  python3 "$CHECKOUT/scripts/dev/mcp_json.py" "$S/mcp"
HISTMERSION_SERVER_URL=http://localhost:18800 HISTMERSION_TOKEN_FILE="$S/config/owner.key" "$CAND/bin/histmersion" state
```

(`just mcp-json <dir>` wraps the first. `mcp_json.py` reads the assistant key `mcp.key` beside `HISTMERSION_CONFIG`,
which the candidate writes at its first start; without `HISTMERSION_CONFIG` it reads `~/.config/histmersion/mcp.key`,
the live one. Next asks for a key on every request, loopback included, so the CLI needs the candidate's `owner.key`.
`candidate.sh start` writes `target/m12/<copy>/mcp/.mcp.json` itself, and its key is
`target/m12/<copy>/candidate/owner.key`. The agents of S1 are started in the `mcp` directory.)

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
directory `$CHECKOUT/.claude/notes/m12/cutover-<yyyymmdd>`. Rollback means restoring the verified pre-cut-over backup
(§6.4, the owner's decision alone): problems after the first start are fixed forward, and there is no rollback window.
Automation is drained across the cut-over: the old app is drained before the backup, and the new app starts drained
(it reads the same `agent_autopilot.drain_since`) until the owner lifts it in §5.7.

In this section `histmersion` is whatever `~/bin/histmersion` points at: the **old** CLI up to §5.5's install, the
new one after it. Where it matters the commands name the binary: `OLD="$HOME/Applications/Histmersion/bin/histmersion"`
before the install, `NEW="$HOME/Applications/Histmersion/bin/histmersion"` after it.

**Preconditions** (each recorded in `acceptance.md`; a missing one is a no-go, not a step to improvise):

- S2's rehearsal record and the owner's **go** from the side-by-side session (§4: the two tabs, live
  `http://127.0.0.1:8000` and candidate `http://localhost:18800`), both on the candidate digest used today.
- S1 green on that candidate: among its checks, every in-flight run's workflow and version registered on next (plan
  §9), re-checked today in §5.1.
- The live-density whole-bundle import passed (owner, 2026-12-30; rehearsal-2026-12-29 §9) on a commit the candidate
  contains.
- The candidate was built by `release-local.sh` on this Mac (the native proof is on the Mac, ADR 0117 and the owner's
  decision of 2026-12-26) from a `next` that carries rehearsal-2026-12-30's D1–D8.
- The owner's plugins oabooks 0.6.0 and scadu 0.6.0 (plugin interface 26, released 2026-12-30 into their `./repo`) are
  checked out at those tags' commits: `~/Workspaces/GitHub/histmersion-plugin-oabooks-next` at `2d707fc`,
  `~/Workspaces/GitHub/histmersion-plugin-scadu-next` at `5079222`, branch `next-spi`.

**5.0 Preflight** (abort here costs nothing):

```bash
mkdir -p "$SESSION"
shasum -a 256 "$ARCHIVE"                                                   # equals the digest S2 and S2b used; §3.1 unpacked it to $CAND
"$CAND/bin/histmersion-server" --self-check | tail -3                      # passes
for j in "$CAND"/kit/lib/*.jar; do unzip -Z1 "$j" 'db/migration/V*.sql' 2>/dev/null; done | xargs -n1 basename | sort > "$SESSION/kit-migrations.txt"
for j in "$CAND"/kit/lib/*.jar; do unzip -p "$j" 'META-INF/native-image/*reachability-metadata.json' 2>/dev/null; done \
  | grep -o 'V1[0-9][0-9]__[a-z_]*\.sql' | sort -u > "$SESSION/kit-metadata-migrations.txt"
diff "$SESSION/kit-migrations.txt" "$SESSION/kit-metadata-migrations.txt"  # empty: the relink kit carries native metadata for every migration (V109–V123 today; the 2026-12-30 CHECK)
df -g "$HOME" | awk 'NR==2 {print $4 " GiB free"}'                         # ≥ 40 (5.3 restores a copy)
memory_pressure | tail -1                                                  # ≥ 25 % free; §5.5's native relink peaks at ~14 GiB
"$JAVA_HOME/bin/java" -version 2>&1 | head -1                              # the pinned GraalVM (sdk env): handoff.py plugins tests and publishes on it
env | grep '^HISTMERSION_'                                                 # nothing: the installer carries some of the caller's HISTMERSION_* over the plist's
curl -fsS http://127.0.0.1:8000/api/health
"$OLD" about | tee "$SESSION/about-old.txt"                                # the old app's build commit
OLD_COMMIT=$(awk '/^- commit:/ {print $3; exit}' "$SESSION/about-old.txt")
ls "$LIVE/plugins"                                                         # oabooks-0.2.2.jar, scadu-0.2.1.jar (+ .pom, index.json, lib/)
grep -c 'oa-index' "$HOME/.config/histmersion/histmersion.conf"            # 0 on 2026-12-31; otherwise 5.0a's plan carries the keys to the successors
```

**5.0a The handoff, prepared while the old app still runs.** `plan` and `plugins` write only into `$SESSION`; `apply`
(§5.5) later refuses a settings file or plist changed since the plan, so do not change settings in between.

```bash
cp "$HOME/Library/LaunchAgents/com.histmersion.server.plist" "$SESSION/old-service.plist"
cp "$HOME/.config/histmersion/histmersion.conf" "$SESSION/old-histmersion.conf"
OABOOKS=~/Workspaces/GitHub/histmersion-plugin-oabooks-next; SCADU=~/Workspaces/GitHub/histmersion-plugin-scadu-next
python3 -B "$CHECKOUT/scripts/bundle/handoff.py" plan --config "$SESSION/old-histmersion.conf" \
  --environment "$SESSION/old-service.plist" --kit "$CAND/kit" --data "$LIVE" --plugin "$OABOOKS" --plugin "$SCADU" \
  --validate-with "$CAND" --out "$SESSION/handoff" | tee "$SESSION/handoff.txt"   # exit 3: the candidate refuses them
python3 -B "$CHECKOUT/scripts/bundle/handoff.py" plugins --bundle "$CAND" --config "$SESSION/handoff/histmersion.conf" \
  --installed "$LIVE" --plugin "$OABOOKS" --plugin "$SCADU" --java-home "$JAVA_HOME" --out "$SESSION/plugins" \
  --approve oabooks=e13818c8b86b1cf7966d42b7eea529289b547822abd06ba17283b7dcefcbe5ec \
  --approve scadu=eb1e1a38a0dbdc15dc87de0c050a0b1033939fb64eec0d17c74292061bf77eeb > "$SESSION/plugins.json"
```

`plan`'s report (`handoff.txt`) must show: the config `changed` only by the access lines below (and an `oa-index`
line if the key ever appears); `plugin oabooks-0.2.2.jar (oabooks): replaced by the rebuilt oabooks` and the same for
scadu; `rebuild histmersion-plugin-oabooks 0.6.0 … (next-spi 2d707fc…)` and scadu `0.6.0 … 5079222…`; `candidate
server --plugins: read the settings; SPI 26`; and one `CHECK:` line about `auth.trusted-networks`, which stays as it
is (owner decision of 2026-12-30: the tailnet stays trusted, so only the public reads are keyless from it).

`plugins` tests and publishes both plugins against the candidate's `maven/`, removes master's jars and adds the new
ones in a scratch data directory, and with `--approve` writes `histmersion.plugin-host.approved-grants."oabooks"` and
`."scadu"` into `$SESSION/handoff/histmersion.conf` (the planned file `apply` installs), then runs `plugin rebuild
--check`. The digests above are the grants of 0.6.0, unchanged since 0.5.0; read the grants it reports, and if it
answers "the grants of … are sha256:<other> now", stop and read the new grants with the owner before approving that
digest in a fresh `--out`. Exit 0 and `"preflight": 0` in `plugins.json`; the jars to install are
`$SESSION/plugins/repo/com/histmersion/histmersion-plugin-{oabooks,scadu}_3/0.6.0/…-0.6.0.jar`. scadu registers
only with `annas-archive-key` resolvable through the `keepassxc` vault: the report's grants line for scadu must not
name a vault failure.

**5.1 Drain the old app**, and the in-flight gate. Nothing may be mid-step when it stops.

```bash
"$OLD" agent autopilot drain
"$OLD" agent autopilot                          # repeat until the status says DRAINED: nothing queued or running
"$OLD" state --json      > "$SESSION/state-before.json"
"$OLD" agent approvals   > "$SESSION/approvals-before.txt"
OLDPG="$HOME/Applications/Histmersion/pg/bin"
PGOPTIONS='-c default_transaction_read_only=on' "$OLDPG/psql" -X -w -h 127.0.0.1 -p 5433 -U histmersion -d histmersion \
  -At -F ' ' -c "SELECT pipeline, pipeline_version, count(*) FROM jobs WHERE kind = 'agent'
                 AND status NOT IN ('done', 'failed', 'cancelled') GROUP BY 1, 2 ORDER BY 1, 2" | tee "$SESSION/inflight.txt"
awk 'BEGIN { n = split("acquisition-sweep:1 compile-article:2 currency-check:1 enrich-source:2 hint-effect:1 infer-filter:1 plan-goal:1 propose-articles:1 review-article:6", r, " ")
             for (i = 1; i <= n; i++) ok[r[i]] = 1 }
     !ok[$1 ":" $2] { print "NOT REGISTERED ON NEXT: " $0; bad = 1 } END { exit bad }' "$SESSION/inflight.txt"
```

The gate (owner decision, plan §9): the cut-over waits until every run in flight has its workflow and version
registered on next, so none is failed with `PipelineChanged` at its resume. The list in the `awk` is next's
registrations at `0773b7fd1f`; re-read it from the candidate's commit with
`git grep -n 'def version: WorkflowDefinition.Version' <commit> -- modules` and the workflow's `Id("…")` in each file. A line
`NOT REGISTERED ON NEXT` is a no-go: undrain (`"$OLD" agent autopilot undrain`) and end the session.

Close the owner's other clients of the live app (Claude sessions using its MCP server, open web tabs that edit). A
drained app may still write (ingestion is not drained, a person's actions are not): anything written after §5.2's
backup is in the database the new app migrates, but not in the backup.

**5.2 The pre-cut-over backup**, kept on this machine and off it:

```bash
"$OLD" backup | tee "$SESSION/backup.txt"                     # "- **file:** histmersion-<UTC>.dump": a name, not a path
BK="$LIVE/backups/$(awk '/\*\*file:\*\*/ {print $NF; exit}' "$SESSION/backup.txt")"
shasum -a 256 "$BK" | tee "$SESSION/backup.sha256"            # equals the sha256 line of backup.txt
NC="$HOME/Nextcloud/Backups/histmersion-cutover-$(date +%Y%m%d)"; mkdir -p "$NC" "$HOME/Histmersion-cutover"
(cd "$LIVE" && find uploads bundles gazetteer plugins -type f -print0 | sort -z | xargs -0 shasum -a 256) > "$SESSION/stores.sha256"
cp -c "$BK" "$SESSION/stores.sha256" "$SESSION/backup.sha256" "$NC/"    # APFS clones; the Nextcloud client uploads them
shasum -a 256 "$NC/$(basename "$BK")"                         # equal
cp -c "$BK" "$HOME/Histmersion-cutover/"                      # out of the nightly rotation
cp -c "$BK" "$(dirname "$BK")/pinned-$(basename "$BK")"       # pinned: next's keep never deletes a pinned- name
```

The Nextcloud copy (the dump, the file stores' manifest and the checksum) is off the machine only once the Nextcloud
client shows the folder synced (about 9 GB): wait for it before §5.4. It is kept three months: record the date it may
go (cut-over + 3 months) in `acceptance.md`. The `pinned-` copy stays restorable from the server
(`histmersion restore pinned-<name>`) while the new app's nightly backups, merge applies and bundle imports rotate the
others (data-safety review F8).

**5.3 Verify the backup** by restoring it and starting the candidate on it: the data check (T5) before and after the
span correction, and every migration (V117–V123) applied to exactly this data, before the live database meets them.

```bash
CV=cutover_verify_test
"$CHECKOUT/scripts/dev/m12/candidate.sh" restore --name $CV --backup "$BK" --pg-bin "$PG"
"$CHECKOUT/scripts/dev/m12/candidate.sh" start --name $CV --profile session --server "$CAND/bin/histmersion-server" \
  --config "$HOME/.config/histmersion/histmersion.conf" --pg-bin "$PG"            # data check, --correct-spans, data check, start, health
"$PG/psql" -X -w -h 127.0.0.1 -p 55473 -U histmersion -d $CV -At \
  -c "SELECT string_agg(version, ' ' ORDER BY installed_rank) FROM flyway_schema_history WHERE success"
# expect: 109 110 111 112 113 115 116 117 118 119 120 121 122 123
python3 "$CHECKOUT/scripts/dev/m12/continuation.py" census --psql "$PG/psql" \
  --dsn "postgresql://histmersion@127.0.0.1:55473/$CV" --out "$SESSION/census-verify.json"
python3 "$CHECKOUT/scripts/dev/m12/continuation.py" readable "$SESSION/census-verify.json" --server http://localhost:18800 \
  --token-file "$CHECKOUT/target/m12/$CV/candidate/owner.key"                    # every run in flight answered, none finished
cp -R "$CHECKOUT/target/m12/$CV" "$SESSION/verify"                              # the evidence
"$CHECKOUT/scripts/dev/m12/candidate.sh" stop --name $CV
"$CHECKOUT/scripts/dev/m12/candidate.sh" drop --name $CV --pg-bin "$PG"
```

Stop on any data-check refusal not already decided (span cases are decided; the correction handles them), on a failed
migration (V119 refuses manager vocabularies it does not know, before changing anything: correct those rows on the
live app first), or on a run `readable` fails. This is the read-only data check of migration §3, run on the backup
instead of the live database.

**5.4 Stop the old service.** First the census of the work in flight, on the same database the new app will migrate
(T9, compared after the start in §5.7):

```bash
python3 "$CHECKOUT/scripts/dev/m12/continuation.py" census --psql "$OLDPG/psql" \
  --dsn "postgresql://histmersion@127.0.0.1:5433/histmersion" --out "$SESSION/census-before.json"
launchctl bootout "gui/$(id -u)/com.histmersion.server"
launchctl print "gui/$(id -u)/com.histmersion.server" 2>&1 | head -1      # "Could not find service"
lsof -nP -iTCP:8000 -iTCP:5433 -iTCP:8100 -sTCP:LISTEN                  # nothing
"$HOME/Applications/Histmersion/pg/bin/pg_ctl" -D "$LIVE/pg" status      # "no server running"; else stop -m fast
```

Abort from here to 5.6's first start: §5.9 (a).

**5.5 Install the candidate**, keeping config, environment, backups, plugins and the old bundle. The settings and
the service's environment go in by the plan of §5.0a (plugin `env:` secrets under `HISTMERSION_PLUGIN_SECRET_`, the
former `oa-index` carried to its successors, the access lines below, the two grant approvals; `scripts/bundle/README.md`,
"The cut-over handoff"). The installer runs `--prebuilt`: master's SPI-4 jars are still in `$LIVE/plugins` at that
point, so a local relink would only fail their pre-flight and fall back to the prebuilt binary anyway; the relink with
the owner's plugins comes once they are replaced.

```bash
cp -cR "$HOME/Applications/Histmersion" "$SESSION/old-bundle"            # for §5.9 (a) and §6; an APFS clone
cp -cR "$LIVE/plugins" "$SESSION/old-plugins"                            # plugin rm deletes; §5.9 (a) puts these back
python3 -B "$CHECKOUT/scripts/bundle/handoff.py" apply --plan "$SESSION/handoff" \
  --config-target "$HOME/.config/histmersion/histmersion.conf" \
  --plist-target "$HOME/Library/LaunchAgents/com.histmersion.server.plist"   # refuses a loaded service or a changed file
grep -c 'approved-grants' "$HOME/.config/histmersion/histmersion.conf"   # 2
bash "$CAND/installers/install-macos.sh" "$CAND" --prebuilt --no-start   # "installed without starting; run --correct-spans …"
ls -d "$HOME/Applications/Histmersion.old"                               # the old bundle, kept by the installer
NEW="$HOME/Applications/Histmersion/bin/histmersion"; readlink "$HOME/bin/histmersion"   # → the new bundle's CLI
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
  for the key once. `plan` reports this as `CHECK:` and does not change it: nothing is let in more than before.
  **Owner decision of 2026-12-30: the tailnet stays in `auth.trusted-networks`** (only the public reads keyless from
  it, the key for everything else); do not move its ranges to `auth.authenticated-networks`. `proxy-networks`
  (loopback, for `tailscale serve`) carries over unchanged and is required by next when public-url is https.

The owner's plugins go in the next-built form `handoff.py plugins` tested in §5.0a (T13). Master's plugin jars are not
in next's plugin index (`index.tsv`; master kept `index.json`), so `plugin add` does not replace them, and an SPI-4
jar left in the folder fails the relink's pre-flight. Remove them by file name (`$SESSION/handoff.txt` lists them),
add the 0.6.0 jars (each with its POM beside it in the published repository), check the set, and relink natively (the
owner's decision: the candidate is relinked with his plugins). The relink peaks at ~14 GiB: check memory first.

```bash
REPO="$SESSION/plugins/repo/com/histmersion"
"$NEW" plugin rm oabooks-0.2.2.jar && "$NEW" plugin rm scadu-0.2.1.jar
"$NEW" plugin add "$REPO/histmersion-plugin-oabooks_3/0.6.0/histmersion-plugin-oabooks_3-0.6.0.jar" --yes
"$NEW" plugin add "$REPO/histmersion-plugin-scadu_3/0.6.0/histmersion-plugin-scadu_3-0.6.0.jar" --yes
"$NEW" plugin list                                                       # oabooks 0.6.0, scadu 0.6.0, SPI 26
"$NEW" plugin rebuild --check                                            # both register with the candidate's kit, grants approved
memory_pressure | tail -1                                                # ≥ 25 % free, nothing else building
"$NEW" plugin rebuild --no-restart                                       # native relink; the service is still unloaded
"$HOME/Applications/Histmersion/bin/histmersion-server" --self-check | tail -5   # passes: every migration resource, both plugins
"$NEW" plugin status                                                     # native, relink, current
```

A relinked binary that fails its self-check is not swapped in (the old one stays; rehearsal-2026-12-30 D6 was
`Missing(Install, db/migration/V118…)`). Then stop: the §5.0 metadata check should have caught it. The fallback the
owner may choose instead is JVM mode, `"$NEW" plugin rebuild --jvm --no-restart`.

**5.6 Correct the spans, then start.**

```bash
python3 "$HOME/Applications/Histmersion/installers/service_run.py" -- --correct-spans 2>&1 | tee "$SESSION/correct-spans.log"
# "corrected N stored spans" (49–50 on the copies), exit 0; a second run corrects 0
launchctl bootstrap "gui/$(id -u)" "$HOME/Library/LaunchAgents/com.histmersion.server.plist"
curl -fsS http://127.0.0.1:8000/api/health        # repeat until 200; V117–V123 run first; then "schemaVersion":"123"
```

`service_run.py` (T7) runs the command in the foreground with exactly the plist's environment and working directory,
refuses while the service runs, and exits with the command's status. The correction starts the bundled PostgreSQL
itself (the service is still unloaded) and stops without migrating; S2 proves both. From the first successful start
on, problems are fixed forward (§6).

**5.7 Checks** (failure: §5.9 (b)). The CLI finds `owner.key` beside the settings file by itself; `curl` and the
continuation check need it named:

```bash
"$HOME/Applications/Histmersion/pg/bin/psql" -X -w -h 127.0.0.1 -p 5433 -U histmersion -d histmersion -At \
  -c "SELECT version, success FROM flyway_schema_history ORDER BY installed_rank" | tee "$SESSION/history.txt"
"$NEW" about | tee "$SESSION/about-new.txt"                              # the candidate's commit
"$NEW" state --json > "$SESSION/state-after.json"
"$NEW" plugins                                                           # oabooks: registered …, scadu: registered …
curl -fsS -X POST http://127.0.0.1:8000/mcp -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' -H "Authorization: Bearer $(cat "$HOME/.config/histmersion/mcp.key")" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}' | head -c 300
python3 "$CHECKOUT/scripts/dev/m12/continuation.py" census --psql "$HOME/Applications/Histmersion/pg/bin/psql" \
  --dsn "postgresql://histmersion@127.0.0.1:5433/histmersion" --out "$SESSION/census-after.json"
python3 "$CHECKOUT/scripts/dev/m12/continuation.py" compare "$SESSION/census-before.json" "$SESSION/census-after.json" \
  --out "$SESSION/census-compare.json"                                   # every section pass (an interrupted run paused is allowed)
python3 "$CHECKOUT/scripts/dev/m12/continuation.py" readable "$SESSION/census-before.json" --server http://127.0.0.1:8000 \
  --token-file "$HOME/.config/histmersion/owner.key" --out "$SESSION/readable.json"
"$NEW" agent autopilot                                                   # mode finish (or pause if it was off): still drained
```

Then a search, a source page, an article page and the map in the browser (the key once per browser), and one agent
probe. The new app is still drained: nothing new starts. **The owner lifts it** when satisfied, on his word only:
`"$NEW" agent autopilot mode --mode working` (or the web page's one choice). Next has no `undrain`: `working` lifts the
drain **and turns the autopilot on**; if `state-before.json` shows it was off before the drain, the owner chooses
whether that is wanted.

**5.8 Workspace and tag.**

- The research workspace is this repository's main checkout (`~/Workspaces/GitHub/histmersion`). Regenerate its
  `.mcp.json` after the first start, when `mcp.key` exists: `HISTMERSION_PUBLIC_URL=<the URL the current .mcp.json
  names, without /mcp> just mcp-json ~/Workspaces/GitHub/histmersion` (it writes `.mcp.json` and `plugin/.mcp.json`,
  both git-ignored, with the key as a bearer header). The old keyless `.mcp.json` is refused by next. The skills, agent
  definitions and `CLAUDE.md` the sessions read come from the checked-out branch (`plugin/`, `.claude/skills`, the
  marketplace's directory source): on `master` they stay master's until the promotion (§7). Either promote the same
  day, or switch the checkout to `next` after a clean `git status`. T10 built next's tree (`plugin/` is regenerated
  on `next`); the skills' rewrite for next's tools is `skills-cutover.md`.
- Remove the user-level `hist-db` MCP server (owner decision 2026-12-23): it duplicates the workspace's `histmersion`
  server at the same URL, so every session lists each tool twice. `claude mcp remove --scope user hist-db`, then
  `claude mcp list` shows only `histmersion` (the skills render their tools as `mcp__histmersion__…`).
- Tag the old app's commit (owner's key):

  ```bash
  git fetch origin && git merge-base --is-ancestor "$OLD_COMMIT" origin/master
  git tag -s pre-rewrite -m "The app as installed until the cut-over of <yyyy-mm-dd>" "$OLD_COMMIT"
  git push origin pre-rewrite
  ```

- The session record in `acceptance.md`: times, digests, backup SHA-256 and its three locations (Nextcloud with the
  date it may go, `~/Histmersion-cutover/`, the `pinned-` copy), migrations applied, spans corrected, the census
  comparison, check results, the plugin digests approved, when the owner lifted the drain, the owner's acceptance.

**5.9 Abort paths.**

- **(a) Before the new app's first start** (from 5.4 up to 5.6's `bootstrap`; not a rollback, nothing has run): the
  database is V116 with at most the corrected spans, which the old app reads (m8 acceptance §70). Put back what §5.5
  changed, keeping the new pieces aside for the record:

  ```bash
  launchctl bootout "gui/$(id -u)/com.histmersion.server" 2>/dev/null       # only if 5.6 loaded it
  mv "$HOME/Applications/Histmersion" "$SESSION/new-bundle"
  mv "$HOME/Applications/Histmersion.old" "$HOME/Applications/Histmersion"
  ln -sf "$HOME/Applications/Histmersion/bin/histmersion" "$HOME/bin/histmersion"
  mv "$LIVE/plugins" "$SESSION/new-plugins" && cp -cR "$SESSION/old-plugins" "$LIVE/plugins"
  cp "$SESSION/old-histmersion.conf" "$HOME/.config/histmersion/histmersion.conf"
  cp "$SESSION/old-service.plist" "$HOME/Library/LaunchAgents/com.histmersion.server.plist"
  launchctl bootstrap "gui/$(id -u)" "$HOME/Library/LaunchAgents/com.histmersion.server.plist"
  curl -fsS http://127.0.0.1:8000/api/health && "$OLD" agent autopilot undrain
  ```

  (`apply` also left `histmersion.conf.before-next-<UTC>` and `….plist.before-next-<UTC>` beside the files: the same
  bytes as the `$SESSION/old-*` copies.)
- **(b) After the first start**: no switching back. Leave the app running if it serves reads, or stop it; record the
  failure; fix forward (§6.2). Rollback means only §6.4, the restore of the verified pre-cut-over backup, and only the
  owner may choose it.

## 6. The first days: fix-forward (S4)

**6.1 Daily**, for two weeks or until the owner ends it:

```bash
curl -fsS http://127.0.0.1:8000/api/health
histmersion about                                     # the installed commit
histmersion state                                     # runs moving, nothing stuck
histmersion backups | head -3                         # the nightly backup ran, its size near yesterday's
grep -c ' ERROR ' "$LIVE/logs/server.log"            # scribe's text lines ("<date> <time> ERROR <where>"); read the new ones
histmersion agent autopilot                           # the mode the owner left it in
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

**6.4 Last resort (owner's decision only).** This is what "rollback" means after the cut-over: restoring the verified
pre-cut-over backup (§5.2, from `~/Histmersion-cutover/` or the Nextcloud copy, checked against `backup.sha256`).
There is no rollback window and no other way back. Everything written since the cut-over is lost unless re-entered. Keep the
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
| `.github/workflows/next.yml` | `git mv` to `ci.yml`; `name: ci` (line 1); concurrency group `ci-${{ github.ref }}` (line 14); triggers stay `[next, master]` (lines 3–9). Job names stay (`format`, `build-suites`, `build`, `native-scripts`, `build-canaries`, `browser`; there is no `native` job since the native proof moved to the owner's Mac on 2026-12-26, ADR 0117): the rulesets match job names, so they need no change |
| `.github/workflows/integrity.yml` | `workflow_run.workflows: [next]` → `[ci]` (lines 6–8). It only matters once this file is `master`'s: `workflow_run` and `pull_request_target` take the default branch's copy. Same commit as the rename |
| `.github/workflows/bundle.yml` | next's bundle workflow (T1, ADR 0123): on `workflow_dispatch` and `v*` tags only (ADR 0031), the jvm release for linux-x64 / linux-arm64 (no native image: CI cannot build one, ADR 0117): collect, assemble, smoke (`smoke.sh --mode jvm`), archive + SHA-256 as artifacts or release assets. The macOS archives come from `release-local.sh` on the owner's Mac. The promotion's tree replaces master's file with it |
| `.github/workflows/remote-cache.yml` | unchanged while `next` stays the integration branch (uploads on push to `next`); if `next` is retired, `branches: [master]` and `refs/heads/master` |
| `ci.yml`'s `browser` job | drop the "fixture replay" database step and wording (lines 174–185 of `next.yml` on 2026-12-31) if S5 removed the replay |
| `.github/enforcement/ruleset-master.json` | required contexts made consistent with what the integrity workflow reports at that time (job-name contexts as the live `next` ruleset, or the app's `integrity/…` statuses with `integration_id`, rewrite/m0/integrity.md step 7); keep `integrity-signatures` (T12) |
| names of `next.yml` elsewhere | `docs/adr/0075-…md` (lines 16, 53), `rewrite/m0/integrity.md` (`scripts/bundle/README.md` and the contributing skills no longer name it), `rewrite/m11/acceptance.md` (history: leave), the contributing skills that name it |

The owner-local automation (`.claude/notes/merge-auto.sh`, the pre-push queue) is checked for the workflow name
`next` and adjusted outside git.

**As prepared (T12, ADR "next's CI becomes the main CI at the promotion" on the branch).** Two branches from `next`,
local only (not pushed; `m12-t12-promotion` at `9ffcb1b512`, 151 commits behind `next` on 2026-12-31), held until the
cut-over day. On the day: rebase onto `origin/next` (a three-way merge with today's `next` is clean), **renumber its
ADR** from 0124 to the next free number (next took 0124 for "secret vaults launch their CLI through the host" on
2026-12-31; at the time of writing 0125) in the file name, `docs/adr/README.md` and every reference, then enqueue it
and add its PR to `merge-train.skip` at once, or land it deliberately that day:

- `m12-t12-promotion`: the rename with integrity's `workflow_run` (one commit); `bundle.yml`'s `release-tag` job,
  which refuses a `v*` tag whose commit `master` does not contain, while `workflow_dispatch` still builds any ref; the
  docs (the ADR above, ADRs 0075 and 0117, `rewrite/m0/integrity.md`). `scripts/bundle/README.md` no longer names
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

**7.3 Its checks.** The pull request runs `ci.yml` from the merge ref (`format`, `build-suites`, `build`,
`native-scripts`, `build-canaries`, `browser`). CI builds no native image: the native proof of the promoted tree is
on the owner's Mac, the pre-push queue's or the nightly native build of that `next` commit (both images built and
self-checked), or `release-local.sh <commit>`; record which one in `acceptance.md` before the push. The integrity jobs come from `master`'s current `integrity.yml` (`pull_request_target`), which does not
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
| 5.9 (a) | the manual steps against the scratch home's copies (bundle, plugins folder, settings, plist), once; T8's one command stays obsolete |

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
| T3 | **built** (branch `m12-tools`): `scripts/dev/m12/candidate.sh restore\|start\|stop\|drop --name <copy>_test [--profile checks\|session]` over `rehearsal.py`'s guards. `restore --backup <dump> --pg-bin <dir>`: 40 GiB free before and 10 after, 25 % free memory, fresh name, backup read in place, `pg_restore -j 4`, adopted history checked, SHA-256 and restored counts recorded. `start --server <bin> [--config <file>] [--clone-from <data dir>]`: refuses a server inside `~/Applications/Histmersion` and the ports 8000/5433/8100/18000/15433/18100; `session` listens on 18800, `checks` on an ephemeral port; APFS clones of `uploads`, `gazetteer` and `bundles` (never `agents`, nor a file named like a credential: F1), a copy of the config, the isolation env of §3.3, data check → `--correct-spans` → data check (once per copy), detached start, health wait, `mcp/.mcp.json`. `stop` signals only the process group it started, found by its recorded pid and start time (F14: a jvm launcher's command line does not name the launcher). `--java-home <jdk>` runs a jvm candidate, `--env-file` passes only `HISTMERSION_PLUGIN_SECRET_*` and `HISTMERSION_JVM_OPTS` (the scratch plugin keys), `--agents` turns agents on in the `checks` profile for a scripted provider (the isolated environment has no provider CLI, login or key). `drop` refuses a running candidate, drops the copy and its read-only role, removes the clones and keeps the evidence (`target/m12/<copy>/`). **Not yet**: base map and Calibre library clones (their directories come from the live config), §3.6's live-app check | §2–§4, S4's look at the old app | **S1** |
| T4 | **built** (`m12-tools`): `rehearse` takes `--migrations <the candidate's db/migration/index.txt>` (must begin with V109–V116) and checks the history after the start against it; the V117 indexes only when 117 is listed. The adapters are `continuation`, `stores` and `budgets`; the master-comparison ones are gone. The data check is the server's own `--data-check` on a read-only role the runner creates and drops: before the correction only `CorrectableSpan` may be listed, after it the report must be clean | S1 runs through it | **S1** (removal of the `rollback` mode and `rollback-rehearse.sh`: S5) |
| T5 | **built** (`m12-tools`): `histmersion-server --data-check <jdbc-url> <report.json>`. The URL may carry `user=`/`password=` of a SELECT-only role; a role that can write is refused before anything is read (exit 3). It counts every row of every base table with its registered owner (Unowned, Missing, Unreadable are problems), reads 13 tables through their owners' row types (`jobs`, the personal, identity and log tables, `findings`, `sources`; refusals by reason and count), lists every span outside history keyed with its correction (`CorrectableSpan`) or `UncorrectableSpan`, and records the Flyway history. Strict JSON to the file; exit 0 clean, 2 problems, 3 refused or failed. **Not yet**: the other tables are `CountOnly` until their owners add table checks (the gap rows of the continuation plan §1.6), jsonb shapes, vocabularies, host links, dangling links, schema-vs-fresh-migrate (`scripts/dev/data-check.sh` still compares the schema) | S1, S3's 5.3, S4's migrations | **S1** |
| T6 | **built** (`t-bundle-release`): `macos-rehearsal.py stage <bundle> <scratch> <db> [--java-home]` installs with `--no-start` and writes a private `rehearsal.json`; `correct-spans <scratch>` runs `service_run.py -- --correct-spans` against the scratch plist while unloaded; `start <scratch> [--wait]` bootstraps the test label and waits for health (left loaded when it never answers); `status`; `finish` unloads, uninstalls, verifies removal and removes the scratch home. `run` keeps the one-shot load, health, unload. Since 2026-12-30 (installer rehearsal D3): scratch ports for the bundled PostgreSQL and the converter, so the copy on 55473 is an external database and the live converter's 8100 is never supervised; `--fresh-cluster` installs against the bundled cluster (initdb in the scratch data directory) | S2 | **S2** |
| T7 | **built** (`m12-tools`): `python3 <bundle>/installers/service_run.py [--service-file F] [--label L] [--program P] -- --correct-spans` (or `-- --data-check <url> <report>`). It reads the plist or unit the installer wrote, refuses while the service runs, and runs the command in the foreground with exactly that environment and working directory; it exits with the command's status (2 when it cannot run it) | S2, S3's 5.6 | **S2** |
| T8 | **obsolete** under fix-forward (plan §0, 2026-12-22): no rollback after the first start; before it, §5.9 (a) is a manual abort (nothing has run); the pre-cut-over backup and the tag are the last resort (§6.4) | — | — |
| T9 | **built**, functional since F5 (`m12-data-safety`): `python3 scripts/dev/m12/continuation.py census --psql <psql> --dsn <database> --out <file>` before the old app stops and after the new one starts, on the same database, then `compare <before> <after>`, then `readable <after> --server <url> --token-file <owner.key>`. The census is SELECTs in a read-only transaction over the tables both apps use (runs, their checkpoints, one-piece jobs, open approvals, managers and their open items and hints, goals, schedules, focus, open work-list items, the autopilot), keyed by id, so no REST shape is compared; the one move the start may make is an interrupted run `running` → `paused`. `readable` asks the new app for every run in flight (`GET /api/agents/runs/{id}/status`) | S1, S3's 5.3/5.4/5.7 | the [continuation plan](continuation-plan.md)'s (S1) |
| T10 | **built** (branch `m12-t10-skills`): `just plugin` runs next's writer (`generatePlugin`, server tests) and `histmersion agent generate` the runtime trees; the canonical skills, the review panel's CLI lines and the writing guide name next's tools and commands, and `plugin/` is regenerated from them; `SkillSurfaceSuite` fails on a placeholder, call example or `histmersion …` line next lacks; the accepted renames are `surface-renames.md`. The hooks the skills mentioned were never wired and their sentences are gone (owner decision 5); no hook is generated | S3's 5.8 | **S3** (generator from M9) |
| T11 | `scripts/dev/m12/daily.sh` (optional): §6.1 as one report | S4 | **S4** |
| T12 | **prepared, held** (branches `m12-t12-promotion` and `m12-t12-browser`, §7.1 "As prepared"): the promotion change set of §7.1 (CI rename, integrity `workflow_run`, bundle workflow wired, browser job's replay step, `ruleset-master.json` contexts, references to `next.yml`) | §7 | **S5** |
| T13 | the owner's plugins `oabooks` and `scadu` rebuilt against next's `plugin-api`, tested with `plugin-testkit`, installed in the candidate's form | without them the candidate loses two of the owner's collections | **S1** (in the plugins' own repositories). **Released**: oabooks 0.6.0 (`2d707fc`) and scadu 0.6.0 (`5079222`), plugin interface 26 (next's `Plugin.Spi.current`), published 2026-12-30 into each repository's `./repo`; grant digests unchanged since 0.5.0, oabooks `e13818c8…cbe5ec`, scadu `eb1e1a38…bf77eeb` (full values in §5.0a). `handoff.py plugins` (M11 §2.6, F3) tests and publishes both against the candidate's `maven/`, replaces master's jars, writes the approvals with `--approve`, and runs the relink pre-flight; rehearsal-2026-12-30 relinked 0.5.0 of both into the native binary. scadu needs `annas-archive-key` resolvable (a `keepassxc` vault reference) |

## 10. What this page was checked against (2026-12-31), and the rehearsal-2 checks

A read-through of every step against `next` at `0773b7fd1f` and `master` at `da330851a5`, without running the
candidate, an installer, sbt or anything against the live install.

**Checked against the code, and corrected where it differed:**

- **The old app's commands** (master's `cli-help.txt`): `about` (prints `- commit: <sha>`, which §5.0 reads into
  `OLD_COMMIT`), `agent autopilot drain|undrain` and its `DRAINED` status, `state --json`, `agent approvals`, `backup`
  (prints the file **name**, not a path: §5.2 builds `BK` from it), `restore <file>`, `backups`. The old bundle's
  `pg/bin/{psql,pg_ctl,pg_dump,pg_restore,pg_isready}`, its LaunchAgent label and plist, the data directory's folders
  and the plugins folder (`oabooks-0.2.2.jar`, `scadu-0.2.1.jar`, their POMs, `index.json`, `lib/`).
- **Next's CLI** (`docs/user-guide/reference/cli.md`): `plugin rm|add --yes|list|status|rebuild --check|--no-restart|--jvm`,
  `plugins`, `about`, `state`, `health`, `agent autopilot` and `agent autopilot mode --mode working|finish|pause`.
  Next has **no `undrain`**: §5.7 lifts the drain with `mode --mode working`, which also turns the autopilot on
  (`AutopilotService.Record.switched`). `plugin approve` writes through a running server, so the approvals go in
  through `handoff.py plugins --approve` before `apply` (rehearsal-2026-12-30 O1).
- **Drain across the cut-over**: both apps keep the drain in `agent_autopilot.drain_since` (V109; next's
  `PostgresAutopilotRepository`), so the new app starts in mode `finish` (or `pause` if the autopilot was off) until
  the owner sets `working`.
- **The in-flight gate**: next's registered workflow versions (`def version` in `GoalPlanning`, `HintReading`,
  `EnrichSource`, `CurrencyCheck`, `AcquisitionSweep`, `CompileArticle`, `InferFilter`, `ProposeArticles`,
  `ReviewArticle`) and `RunPrograms.run`, which fails a run whose stored version differs (`PipelineChanged`); master's
  versions are the same (`domain/automation/Pipeline.scala`).
- **Migrations**: next carries V117–V123 (V118 approvals' dropped issues, V119 manager vocabularies with a refusal
  before any change, V120 source places, V121 model cool-downs, V122 the ledger's open majors, V123 a map trigger);
  the server's committed `reachability-metadata.json` names every one of V109–V123 and `index.txt`, so a kit built
  from today's `next` relinks with them (the 2026-12-30 CHECK; §5.0 checks the candidate's kit itself).
- **Scripts**: `handoff.py plan|plugins|apply` (flags, the plan directory rule, the approvals, the access lines, the
  `oa-index` rewrite, apply's refusals and `.before-next-<UTC>` copies); `install-macos.sh <bundle> [--move]
  [--prebuilt|--jvm] [--no-start]` (keeps `Histmersion.old`, rewrites the plist from the old plist's `HISTMERSION_*`
  plus some of the caller's, `plugin repo --m2`); `service_run.py` (T7, inside the bundle's `installers/`: there is no
  `bin/histmersion-service-run`); `candidate.sh`/`rehearsal.py candidate` (names, profiles, port 18800, the
  candidate's `owner.key` and `mcp/.mcp.json`); `continuation.py census|compare|readable`; `mcp_json.py` (needs
  `HISTMERSION_PUBLIC_URL` and `mcp.key`); `release-local.sh` (output path and archive names); `macos-rehearsal.py`.
- **Settings and environment**: every `HISTMERSION_*` variable of §3.3 against `reference.conf` and
  `rehearsal.py`'s isolation list (`HISTMERSION_CONFIG_DIR` is read by nothing on next any more); `auth.*` and
  `plugin-host.approved-grants`; `owner.key`/`mcp.key` beside the settings file; next requires a key on loopback, so
  §5.7's MCP call sends `mcp.key`; the server log is scribe text, not JSON (§6.1).
- **The live settings' key names only** (no value copied): no `oa-index` key and no `env:` secret reference today,
  `auth.trusted-networks` with the tailnet, `plugins.keepassxc` and `plugins.scadu.annas-archive-key`; the plist sets
  only `HISTMERSION_AGENTS_*` and `HISTMERSION_CORPUS_DIR`.
- **The promotion**: `next.yml` jobs today (`format`, `build-suites`, `build`, `native-scripts`, `build-canaries`,
  `browser`; no `native`), the live rulesets 27730048 and 28794170 and `ruleset-master.json`'s contexts,
  `m12-t12-promotion` (local, `9ffcb1b512`, merges cleanly with today's `next` but its ADR number 0124 is taken).
- **The owner's plugins**: both repositories on `next-spi` at 0.6.0 (`2d707fc`, `5079222`), `//> using repository
  m2Local` and `publish.name histmersion-plugin-<id>`, as `handoff.py` requires; next's `Plugin.Spi.current` is 26.

**Fixed in the scripts:** `handoff.py plugins` passed the text `None` as the JDK when neither `--java-home` nor
`JAVA_HOME` was set, failing late inside `scala-cli`; it now refuses before writing anything
(`test_handoff.py` "rebuilding plugins needs a JDK"). `scripts/bundle/README.md` documents `--approve`, the JDK and the
order (`plan`, `plugins`, `apply`).

**Rehearsal-2 checks** (they cannot be settled without running the step; each goes into the rehearsal record):

1. §5.0's kit check on the real candidate archive: the two lists equal, V109–V123.
2. `handoff.py plugins … --approve` with the full digests in one run: exit 0, `"preflight": 0`, both grants approved in
   the planned file; scadu registers in the isolated inventory, i.e. its `keepassxc` reference resolves there (the
   vault's CLI path, database and unlock under a scratch `HOME`), and whether a YubiKey touch is asked for.
3. `install-macos.sh --prebuilt --no-start` over a copy of the real plist: the resulting plist's environment equals
   `environment.json`, and no caller variable leaked in.
4. `plugin rm` of master's jars beside master's `index.json` and `lib/` in a copy of the real plugins folder, then
   `plugin add` of the 0.6.0 jars, `rebuild --check` and the **native** relink: the relinked binary's `--self-check`
   passes (every migration resource), `plugin status` current; the toolchain in `<data>/toolchain` is reused or
   provisioned (its GraalVM against `kit/graalvm-version`); time and memory peak.
5. `service_run.py -- --correct-spans` against the installed plist while unloaded: the bundled cluster started and
   stopped by the command, the corrected count, exit 0; a second run corrects 0.
6. §5.3 end to end on a restored nightly: `candidate.sh restore` and `start --profile session` with the owner's
   settings copy, history 109–123, `continuation.py readable` on that copy with the candidate's key, `stop`, `drop`;
   its duration (it lengthens the window between the backup and the stop).
7. The drain carried over: after the first start, `agent autopilot` shows `finish` (or `pause`), no new run, no
   approval decided by code, no manager item started, until `mode --mode working`; then work resumes.
8. `continuation.py census` against the old app's database through the old bundle's `psql` (no password on 5433)
   and `compare` with the census after the start: every section passes.
9. The MCP call of §5.7 with `mcp.key` answers `tools/list`; `just mcp-json` with the workspace's URL writes a working
   `.mcp.json`; a Claude session in the checkout lists only `mcp__histmersion__*` after `hist-db` is removed.
10. The owner's other devices: through `tailscale serve` (`https://…:8443`) the page asks for the key once, then
    works; a public read without the key works from the tailnet (trusted), a write without it is refused.
11. The Nextcloud copy: a 9 GB dump and the manifest upload completely (the client's state, and a size check in the
    web interface); the account has room for three months of it.
12. §5.9 (a)'s manual steps against the scratch home's copies: the old bundle starts on the restored copy with the
    old plugins folder, settings and plist put back.
13. The promotion branch rebased onto the cut-over day's `next`, its ADR renumbered, `ci.yml` green, and the Mac's
    native build of that commit recorded.
