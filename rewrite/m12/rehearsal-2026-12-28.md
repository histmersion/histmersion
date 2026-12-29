# M12 rehearsal of 2026-12-28 (S1 checks and the parts of S2 that run without a release)

The first run of the forward procedure on a restored copy of the owner's live data, started on the coordinator's
brief relaying the owner's "start the rehearsal" (2026-12-28). It is **not** the switch: the live install, database,
LaunchAgent, settings, data directory, backups and plugins were only read. Evidence (logs, reports, screenshots,
censuses) is in `$CHECKOUT/.claude/notes/m12/s2_20261228_test/` (git-excluded); only counts and timings are here.

## 1. What was run on

| thing | value |
|---|---|
| backup | the newest nightly, `histmersion-20261228T025740Z.dump` (8.8 GB), read in place; SHA-256 `5817c5dd5eb9cfdd12025bc67554e0230884abe0f192c31daf0aa6f7e9a601cd` |
| copy | `s2_20261228_test` on 127.0.0.1:55473: 18 GB restored, 19 GB after the first start |
| candidate | branch `m12-rehearsal` at `173b4a88e4` (next `936c59493a` plus the fix F1 below), the **jvm** variant: `assemble.py collect --origin local`, then `stage candidate-jvm --variant jvm` (payload only, no runtimes); `bin/histmersion-server` on GraalVM 25.6.5.1 with `-Xmx6g` |
| native proof | not built here (runbook §3.1); the nightly native build of `936c59493a` (2026-12-28 03:30, 21 min, peak RSS 12 746 MiB) passed |
| profile | `candidate.sh start --profile session`, `http://localhost:18800`: agents, generation and runtime off, converter unreachable, scratch stores as APFS clones of `uploads`, `agents`, `gazetteer`, `bundles` |
| settings | a scratch file with the owner's settings except the KeePassXC vault block (not used, not opened) and the public URL; plugin secrets as `env:HISTMERSION_PLUGIN_SECRET_*` with dummy values; both plugins' grant digests approved |

## 2. Steps and results

| step | how | result |
|---|---|---|
| live app before | `launchctl print`, `/api/health`, checksums of the settings file, the plist and the data and plugin folder listings | running, health ok, schema 116 |
| restore (runbook §2) | `candidate.sh restore --name s2_20261228_test --backup <dump> --pg-bin <pg>` | pass in **5 min 6 s** (`pg_restore -j 4`); history 109 110 111 112 113 115 116; 128 tables counted |
| census before | `census.sql`, the continuation plan §5 step 2 queries | 98 runs in flight with 964 checkpoints, max attempt 3 (§3) |
| assets SHA-256 (audit §4 item 2) | `encode(sha256(bytes),'hex') = sha256` over `assets` | 26 899 rows, **0 mismatched** |
| candidate build | sbt `server/relinkKit; server/pluginRepo; cli/nativeImageCommand; server/nativeImageCommand`, the resolver and web class paths, `dependencies.py`, `collect`, `stage` | pass; the relink kit needs `SLOTH_JAR` (the pinned assembly) |
| JVM self-check | `bin/histmersion-server --self-check` | pass |
| owner's plugins (T13) | `handoff.py plugins --bundle <candidate> --installed <live data dir, read only> --plugin <oabooks-next> --plugin <scadu-next>` | after F1 and the approvals: tests oabooks 51 and scadu 57, 0 failed; both publish 0.5.0; master's `oabooks-0.2.2.jar` and `scadu-0.2.1.jar` removed and the new jars added, 2 dependency jars resolved; `plugin rebuild --check` registers oabooks and refuses scadu while its key variable is unset (F3) |
| data check before | `--data-check` on a SELECT-only role | 50 `CorrectableSpan` (articles 1, periods 2, places 19, place_footprints 19, place_relations 6, place_names 3); `Refused approvals` 85 (proposal article-plan, which V118 rewrites); `Missing source_places` and `source_place_labels` (V120 creates them) |
| span correction | `--correct-spans` | **corrected 50 stored spans**, each a `Written` event, 0 left for the owner |
| data check after the correction | the same | only the 3 problems the pending migrations fix |
| first start | the session profile | V117–V120 applied in **7.9 s**; 31 of 32 plugins registered (ai-opencode switched off, as on live), oabooks and scadu among them (scadu with the dummy key); every one-piece recovery found 0 unfinished jobs |
| data check after the start | the same, 95 tables | **Clean** |
| the whole `candidate.sh start` | data checks, correction, first start, data check | pass in **67 s** |
| census after | `census.sql` | identical to before except the Flyway rows 117–120 |
| continuation (T9) | `continuation.py snapshot --server http://localhost:18800 --token-file <owner.key>` | needed F4 to authenticate; then stops at `schedules: a record without id` (F5) |
| budgets | 26 interactive reads over HTTP, a first and 5 warm calls each (§5) | misses on hover and typing paths: F6, F8 |
| MCP pass | 27 calls of the research skills' tools by next's names (`surface-renames.md`) | all answer; F9, F10, F11 |
| web page | headless Chromium with the owner key: Explore, Library, Research, Settings | renders the copy's data (map, layers, histogram, 1 464 sources, header status); no console or page error; slow header reads (F12) |
| live app after | the same checks as before | unchanged: same pid, health ok, identical checksums |

Not run, with the reason:

- **The installer rehearsal** (`macos-rehearsal.py stage/correct-spans/start/finish`, smoke native and jvm). It
  needs a full release with the PostgreSQL and converter runtimes; the converter build asks for a 15 GiB reserve
  plus 12 GiB, and 14 GiB were free with the copy in place. T1 (`release-local.sh` on the owner's Mac) has not had
  its first run, which the runbook leaves to the owner. Run it on T1's archive beside a fresh copy, with 40 GiB free
  after the restore.
- **The M8 whole-bundle import at live density.** It needs master built in its own worktree, a master server on a
  second copy to export the bundle, and an empty database to import into: more than the 14 GiB left. Run it after
  this copy is dropped.
- **Resume of the in-flight runs.** The `checks` profile has no scripted provider yet (T3, "not yet"), so agents
  stayed off and no run moved. The stored runs, steps and approvals read back through next and the first start left
  them unchanged; the resume paths themselves are proved by tests (live-inflight.md L1–L6, `m9-resume-gate`). L20
  (all seven pipelines registered under the owner's settings) could not be observed: next has no listing of
  registered workflows.
- **`handoff.py plan` on the owner's settings and plist.** The plist holds the plugins' secrets; this lane does not
  copy it or the settings file. It stays the owner's step in S3 §5.5.

## 3. Work in flight on the copy

| pipeline | version | waiting | paused | running |
|---|---|---|---|---|
| plan-goal | 1 | 58 | 1 | – |
| compile-article | 2 | 31 | 1 | 3 |
| review-article | 6 | – | 4 | – |

Every version is the one next registers (live-inflight.md §1.2). Open approvals: goal-plan 58, article-publish 31
(one per waiting compile run), edge 158, status-change 11. Managers: 425 active (seed 209, watch 214, enrich 1,
review 1); active items: plan-goal 59, article-compile 34, article-review 4, article-extend 1; 103 propose-articles
items pending. Goals 214 (seeding 79, reviewed 122, compiled 13). Work lists open: acquire 460, tasks 115, log 22 366.
Hints, goal schedules and active focus rows: 0.

Against the 2026-12-23 census, compile-article now has 31 waiting runs (2 then) and review-article 4 paused (2
then). The candidate's header shows "3 running": the compile runs that were running when the backup was taken. With
agents off nothing reconciles them; with agents on, `Engine.reconcile` pauses them as interrupted (L6).

## 4. Problems found

| # | problem | state |
|---|---|---|
| F1 | **The CLI's relink child lost the kit's variables.** `PluginInstall.Live` starts `bin/histmersion-relink` from the minimal child environment, which dropped `HISTMERSION_SERVICE`, `HISTMERSION_SERVICE_LABEL`, `HISTMERSION_CONFIG`, `HISTMERSION_JAVA_HOME`, `JAVA_HOME`, `SDKMAN_DIR` and the rest. `plugin add` failed with "no JDK 25 found" in `handoff.py`'s scratch home; and a `plugin rebuild` from a scratch install (`HISTMERSION_SERVICE=none`, or a `com.histmersion.test.*` label) would fall back to `launchctl kickstart -k …/com.histmersion.server`, the live service | fixed in `173b4a88e4`, with a test |
| F2 | The runner refused every copy for next's head: it admitted only spans before the start, while V118 and V120 fix three data-check problems at the start | fixed in `f70d89c7b9`: before the start a `Missing` or `Refused` is admitted only for a table a migration after V116 creates or writes; a third data check after the first start must be clean |
| F3 | `handoff.py plugins` carries no grant approval: both plugins are `Unapproved` until `plugin-host.approved-grants.<id>` holds their digest (oabooks `e13818c8…`, scadu `eb1e1a38…`), and `plugin approve` needs a running server. scadu also needs its key resolvable to register | fixed in `9f3f596c55` as `handoff.py plugins --approve <id>=<digest>` ([2026-12-29](rehearsal-2026-12-29.md) §5). Was recommended: `handoff.py plan` shows each rebuilt plugin's grants and, once the owner confirms, writes the digests into the planned settings; the owner's settings keep the key as a vault reference, which the handoff keeps |
| F4 | `continuation.py snapshot` sent no key; next answers 403 | fixed in `4f5aad0d3c` (`--token-file`) |
| F5 | T9 compares records in master's REST shapes: next's schedules have no `id` (they are the watchers' sweeps, keyed by goal and sweep), its run list has no `pipelineVersion` or `resumeAt`, its managers say `goal` and `nextTick`, its autopilot answer carries a `goals` list the reader takes for its records, and a tasks item is `{item, goals}` | fixed in `92a457f370` ([2026-12-29](rehearsal-2026-12-29.md) §5): `continuation.py census`, `compare`, `readable`. Was recommended: compare work in flight by the SQL census, run on the same database before the old app stops and after the new one starts (both apps use it); it is shape-free and is what §3 used. Keep `continuation.py` for goals and work lists |
| F6 | Place search while typing, 3 letters or more (what the page sends): "san" 236 ms, "sant" 175 ms, "santa" 155 ms, "ale" 115 ms, "san m" 180–396 ms, warm, on every call | fixed in two steps. "Plan every statement for its own values in each pooled session" ends the slide into a generic plan ("san" with `asOf` −200 went from 10 ms to 260–290 ms after six calls; now 9.5 ms on every call). "Read a page of place hits' names in one pass" stops the matched-name lookup from searching the trigram index once per hit ("ale" with `asOf` −200 took 120–137 ms; now 10–11 ms). Warm figures after both, repository level on the copy, 10 calls each: "san" 14–21 ms, "sant" 6 ms, "santa" 5–6 ms, "ale" 10–11 ms, "san m" 8–14 ms, "rome" 3–4 ms; "san" with no limit (1 054 hits, REST/MCP) went from 12.8–14.7 s to 67–72 ms |
| F7 | The same search over REST, MCP or CLI with 1–2 letters and no `asOf`: "ro" 13.9 s, "a" 11.6 s, "sa" 6.8 s, "r" 2.3 s; the page never sends them (`ui.place-search-letters` = 3) | fixed ("Plan every statement for its own values in each pooled session"): the cause was PostgreSQL's generic plan, which a warm prepared statement falls into, so the `$x IS NULL OR …` branches could not be pruned and the ranking read every place; on the restored copy under a generic plan "ro" took 21.1 s, "a" 13.2 s, "san" 11.1 s. Every pooled session now plans each statement for its own values (`plan_cache_mode = force_custom_plan`, with the SSD page cost, which a restored copy loses): "ro" 2.3 ms, "a" 2.4 ms, "sa" 2.1 ms, "r" 1.4 ms, "ur" 1.4 ms warm. Short queries are answered, not refused (a name like "Ur" stays findable) |
| F8 | The place card of the largest polity: 374 ms warm, 435 ms first (169 KB) | fixed. "Compute a shapeless place's union once for its card": the card's shape (the union of its parts' shapes) was computed twice per call. The page always asks with the year shown (`asOf`); at the repository on the copy (a loaded machine), British Empire at 1900 (138 KB shape) 57–86 → 28–39 ms, and every other polity and year 3–43 ms; with the counts (20–58 ms) the card stays under 100 ms. Without `asOf` (REST, MCP, CLI) the union spans every period: Holy Roman Empire 411–418 → 214–220 ms, Kingdom of France 183–194 → 99–112 ms, British Empire 1.6 s → 0.9–2.5 s under load; "Keep a shapeless place's union until the places change" keeps the union in memory (`places.shape-cache-bytes`, 32 MiB), keyed by the place, the year and the places' map version, which every write to places or their relations now moves (V123): after the first call British Empire 17–21 ms, Kingdom of France 16–25 ms, Holy Roman Empire 14–27 ms warm |
| F9 | `queue_list` ignores `limit` for acquire and tasks (`limit: 5` answered all 460 acquire items, 100 k characters, 331 ms) | done (branch `fix-f9-list-paging`): `queue_list tasks` and `acquire_list` page as the log does when `limit` or `before` is given (newest first, `older` the next cursor); without either they answer the whole list as master did |
| F10 | `article_coverage` renders a stored coverage filter in master's argument names (`search {query: …, tags: […]}`), which next's `search` does not accept (`q`, `tag`) | done (branch `fix-f10-coverage-filter`): the coverage Method line and the compile workflow's filter line name `search`'s own arguments (`q`, `topic`, `tag`, `status`, `place`, `author`, `from`, `to`); a test holds them to the operation's declared parameters |
| F11 | `lint` with every rule took 36 s on the copy (43 624 findings over 24 of 35 rules) | recorded; not interactive |
| F12 | The page's header reads at load: `/api/agents/autopilot` 846–914 ms, `/api/agents/scheduler?limit=0` 669 ms, `/api/agents/runs?status=queued&status=running&limit=1` 587 ms, `/api/agents/approvals?state=open&limit=20` 587 ms, `/api/agents/approvals/digest` 284 ms | partly fixed. "Read only the open and today's approvals for the autopilot status": the status read all 3 985 approvals with their proposals (115–137 ms warm at the repository, 30 MB of text) to count the open ones and today's decisions; it now reads those 293 (5.5–7.3 ms). "Count the moving runs for the header without listing them": the header asked the runs list, which reads every run (14 736, 114–300 ms) and the step totals of every run (138–160 ms) for one count; it now asks `GET /api/agents/run-counts` (MCP `run_counts`), one grouped count (0.23 ms warm in SQL, 15 ms cold). "Read the scheduler's and the autopilot's goal progress in a few queries": broken down at the repository on the copy (214 goals, 1 839 linked articles, 106 managed runs on the rehearsal day), the article progress parsed every linked article's review ledger (22 MB of JSON) to see whether it still had an open major finding (articles finished 440–520 ms, the article facts 500–540 ms), the open compiles read each goal's seeding manager in its own query (52–90 ms), and the scheduler's spending read every attempt with its trace for each of today's managed runs (170–650 ms). Now a stored column counts each ledger's open majors (V122; the settled read 1.2 ms warm), the compiles are one query for every goal (38–60 ms on a loaded machine), and the spending reads the runs' step totals (2–5 ms); the article facts come to about 125 ms. "Build the approvals digest from the open ones and parse only a list page's proposals": the digest read and parsed every approval's proposal (126–210 ms at the controller on the copy); it now reads the 258 open ones without parsing (3.9–4.9 ms). The list (`state=open&limit=20`) parsed all 3 985 proposals to filter and count; it now filters and counts without them and parses only the page's (225–260 → 121–170 ms; the rest is reading every row's proposal text, which a narrower list read would save). Still open: that narrower read for the list |
| F13 | `candidate.sh start` left its read-only role behind after a refused data check, and the next start refused | fixed in `73ba265973` |
| F14 | `candidate.sh` cannot start a jvm candidate by itself: its isolated environment hides every JDK (scratch `HOME`, no `HISTMERSION_JAVA_HOME`), so the run used a scratch wrapper that sets the JDK and the dummy plugin keys and execs `bin/histmersion-server`. `stop` then matched the process by the wrapper's path, which the JVM's command line does not show, reported success and left the server running (stopped by hand, `kill -TERM -<pid>`) | fixed in `1ca6dc8c18` ([2026-12-29](rehearsal-2026-12-29.md) §5). Was recommended: `candidate.sh start --java-home <jdk>` (as `macos-rehearsal.py stage` has) and `--env-file` for the scratch plugin keys; `stop` keys the process by the pid and process group it started, not by its command line |

## 5. Budgets at restored density (JVM candidate)

| read | first | warm median | verdict |
|---|---|---|---|
| tiles: sites z4, window −500…−300 at z6, undated z7 (two dense tiles), events z4, media z0 | 22–122 ms | 2.2–2.7 ms | meets |
| place search "rome" | 23 ms | 20 ms | meets |
| place search "san" | 27 ms | 230 ms | **miss** (F6) |
| place card, largest polity | 435 ms | 374 ms | **miss** (F8) |
| event card | 62 ms | 7 ms | meets |
| source search: no words, "site", "pottery" | 29, 162, 60 ms | 4, 16, 11 ms | meets warm; "site" over on its first call |
| facets: tags, tags with a prefix, places, places with a prefix | 6–108 ms | 3–4 ms | meets (places' first call 108 ms) |
| histogram | 37 ms | 14 ms | meets |
| article list "roman" | 131 ms | 36 ms | meets warm |
| jobs, log page, goals | 13–31 ms | 3–15 ms | meets |
| acquire list (600 KB) | 290 ms | 181 ms | over; a list, not hover |
| approvals, autopilot, managers | 177–864 ms | 143–632 ms | over; page loads (F12) |

These are the JVM candidate's figures; the reads are bound by PostgreSQL, but F6 and F8 should be measured again on
the native candidate.

## 6. Disk and memory

Free disk went from 43 GiB to 14 GiB (the copy 19 GB, the worktree's build output the rest). The candidate held
about 1.1 GB resident; free memory stayed at 88–89 %. One sbt server at `-mem 6144` for the builds.

## 7. Kept for the side-by-side session (S2b)

The copy and the staged candidate are kept for the owner's session; the server is stopped. To start it (5 s, the
copy is already migrated), from `$CHECKOUT/.claude/worktrees/m12-rehearsal`:

```bash
bash scripts/dev/m12/candidate.sh start --name s2_20261228_test --profile session \
  --server target/m12-cand/server/histmersion-server --config target/m12-cand/histmersion.conf \
  --pg-bin "$HOME/Applications/Histmersion/pg/bin"
```

Open `http://localhost:18800` beside the live `http://127.0.0.1:8000` and paste the candidate's key
(`target/m12/s2_20261228_test/candidate/owner.key`) into the page's "API key" box once. The copy holds the data of
2026-12-28 02:57 UTC; agents are off on purpose. Afterwards stop it with `kill -TERM -<pid>` (the pid
`candidate.json` names; F14) and then `candidate.sh stop --name s2_20261228_test` to clear the record, and drop the
copy with `candidate.sh drop --name s2_20261228_test --pg-bin …` (runbook §2.5).
