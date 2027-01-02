# M12 rehearsal of 2027-01-02 (a fresh restore, S1's checks on next's head, the side-by-side session prepared)

A restore of the newest live nightly into a new copy, next's head started on it as a jvm candidate with the `session`
profile, S1's checks, and #139's open item (a cold whole-bundle export at live size through REST and the CLI). It is
**not** the switch: the live install, database, LaunchAgent, settings, data directory, backups and plugins were only
read (the backup file in place; the settings file through a filter that keeps no secret line; the stores as APFS
clones). Evidence (logs, reports, thread dumps, censuses) is in `$CHECKOUT/.claude/notes/m12/sbs_20270102_test/`
(git-excluded); only counts and timings are here. The copy of 2026-12-28, `s2_20261228_test`, was dropped first (no
connection, no candidate record left; 19 GB freed).

## 1. What was run on

| thing | value |
|---|---|
| backup | the newest nightly, `histmersion-20270101T025844Z.dump` (8.86 GB), read in place; SHA-256 `2febe7e02c6af267b90c078c74fd6fbb291f1dfa2dcd3cf286cd1888d1f457dc`. There is no nightly of 2027-01-02: the live one failed (O1) |
| copy | `sbs_20270102_test` on 127.0.0.1:55473: **18 GB** restored; 129 tables |
| candidate | next `e3a377b591`, the **jvm** variant: `sbt -mem 4096 web/fullLinkJS`, then `server/relinkKit cli/nativeImageCommand server/pluginRepo` (Sloth from `~/Workspaces/GitHub/sloth`), `stage-jvm.sh cand-e3a377b591`; `bin/histmersion-server` on GraalVM 25.6.5.1 with `-Xmx6g` (`--env-file HISTMERSION_JVM_OPTS`) |
| native proof | not built here (runbook §3.1; no native build on the shared machine) |
| profile | `candidate.sh start --profile session --java-home … --env-file …`, `http://localhost:18800`: agents, generation and runtime off, converter unreachable |
| settings | the owner's settings file without its secret and vault lines (`api-key`, `annas-archive-key`, the `keepassxc` block, `public-url`, the Claude Code `mcp-url`), kept as `target/m12-cand/candidate-settings.txt` (mode 600) and copied by `--config`; the owner's plugins are not installed in this candidate |
| stores | `uploads`, `gazetteer`, `bundles` as APFS clones in `target/m12-cand/live-stores`, given as `--clone-from`; **not** `agents` (F1) |

## 2. Steps and results

| step | how | result |
|---|---|---|
| live app before | `launchctl print`, `/api/health`, checksums of the settings file and the plist, digests of the plugins and backups listings | running (pid 96855), health ok, schema 116 |
| precondition | `df`, `memory_pressure`, `pg_isready` | 72 GiB free after the drop, 90 % free memory, cluster up |
| restore (runbook §2) | `candidate.sh restore --name sbs_20270102_test --backup <dump> --pg-bin <pixi env>` | pass in **7 min 53 s** (`pg_restore -j 4`, empty restore log); history 109 110 111 112 113 115 116; 46 GiB free after it |
| census before | `continuation.py census` | runs 64, steps 64, one-piece jobs 0, approvals 235, managers 425, items 170, goals 214, work lists 24 313, autopilot 1 |
| runs in flight | `jobs` where `kind = 'agent'` and not finished | plan-goal v1: 58 waiting, 1 paused; compile-article v2: 1 paused; review-article v6: 4 paused. Every version is registered on next (runbook §5.1's list) |
| assets SHA-256 | `encode(sha256(bytes),'hex') = sha256` | 26 994 rows, **0 mismatched** |
| kit check (runbook §5.0) | migrations in the kit's jars against the migrations its native metadata names | equal, V109–V123, once each file is counted once: `util-database-infra` carries a byte-identical copy of V117–V123 beside their owners' jars, so the runbook's `sort` listed them twice (F2, runbook corrected) |
| JVM self-check | `bin/histmersion-server --self-check` under `env -i` and a scratch `HOME` | pass |
| data check before | `--data-check` on a SELECT-only role (inside `candidate.sh start`) | 54 problems: 50 `CorrectableSpan` (places 19, place_footprints 19, place_relations 6, place_names 3, periods 2, articles 1); `Refused approvals` 85 (proposal article-plan, which V118 rewrites); `Missing` model_cooldowns, source_places, source_place_labels (V120, V121 create them) |
| span correction | `--correct-spans` | **corrected 50 stored spans**, each a `Written` event, 0 left for the owner |
| data check after the correction | the same | only the 4 problems the pending migrations fix |
| first start | the session profile | V117–V123 applied in **31.5 s** (V120 27 s, V117 3 s, V122 1 s); 29 of 33 plugins registered (the four vaults and ai-opencode disabled: keepassxc by the filtered settings, ai-opencode as on live); every one-piece recovery found 0 unfinished jobs; listening 42 s after the migrations (F4) |
| data check after the start | the same, 96 tables | **Clean** |
| the whole `candidate.sh start` | clones, data checks, correction, first start, data check, `mcp/.mcp.json` | pass in **2 min 13 s** |
| history | `flyway_schema_history` | 109 110 111 112 113 115 116 117 118 119 120 121 122 123, all successful |
| census after, compare | `continuation.py census`, `compare` | **every section pass** (12 sections) |
| readable | `continuation.py readable --server http://localhost:18800 --token-file <candidate owner.key>` | 64 of 64 runs answered |
| health, about | `/api/health`, CLI `about` with the candidate's key in a scratch `HOME` | `{"status":"ok","db":"ok","schemaVersion":"123"}`; commit `e3a377b591`; 1 479 sources, 18 136 findings, 1 969 articles, 4 247 events, 1 818 744 places, 282 periods |
| CLI `state`, `plugins`, `agent autopilot` | the same CLI | answer; 242 waiting for the owner, 583 for the agents; `plugins` names oabooks and scadu "in a settings block" and the acquisition chain's doab, oapen, annas-archive, libgen, sci-hub as named but not installed (expected here); the autopilot reads `working` (the copy's row: the live app was not drained), with agents off nothing runs (F5) |
| MCP | `tools/list` with the candidate's `mcp.key` | 200, 198 tools, 44 ms |
| access | `/api/search?q=rome` without a key, with the owner key | 403; 200 in 0.70 s (first call) |
| bundle export (#139) | §3 | **fails**: no byte in 30 min through REST, the CLI the same (F3) |

## 3. #139: a cold whole-bundle export at live size (REST and CLI)

The candidate had made no export since its start. `POST /api/bundle` (no `since`) with the owner key, `curl` timing:

| surface | started | result |
|---|---|---|
| REST `POST /api/bundle` | 10:13:34 | **`http 000`, 0 bytes after 1 800.0 s**: the server's `request-timeout-seconds` (1 800) cut the request; no first byte was ever sent. The staged temporary directories were removed and the server stayed healthy (`Connection … marked as broken` as the interrupted read ended, then the handler's error) |
| CLI `bundle export --output <file>` | 10:44:50 | **exit 7 after 30 min 8 s**: `the server refused the download: 503`; no file written. The CLI waited the whole 30 min (its client did not give up at 60 s), but its message names the download although the export request itself was cut (F7) |
| REST `POST /api/bundle?since=2026-12-31T00:00:00Z` | 11:16:00 | **200 after 1 610 s (26 min 50 s)**, the first byte only at the end: 36 354 162 bytes, 35 entity files (316 sources, 4 122 findings), 418 blobs (80 MB), no problems; `bundle download` 5.7 s and `bundle verify` 4.4 s through the CLI: **`Bundle verified.`**, SHA-256 equal to the staged `9761ba45…` |

The entity files were written in the first **2 minutes** (36 files, 173 MB: articles 38 MB, article reviews 76 MB,
queue 17 MB, findings 12 MB, assets 10 MB, …). The archive then grew by about **1.3 MB a minute** (47 MB at
10:18, 63 MB at 10:37) towards the 9.3 GB the whole bundle weighs with its originals (rehearsal-2026-12-29 §8.3:
master wrote it in 6 min 44 s). Both thread dumps (`export-threads-1.txt`, `export-vthreads-2.txt`) show the export
in the library's blob lookup:

- `ContributedBundles.blob` asks each data contribution in turn; `LibraryExchange.blob`
  (`modules/library/infra/…/exchange/LibraryExchange.scala` lines 472–505), for a blob with no original file on disk
  — every source's OCR text, 1 448 of the 1 479 sources, 343 MB in all — walks **every source one at a time**
  (`sources(…, after, PageSize(1))`, a new read-only snapshot per source), reads its whole `ocr_markdown`, boxes it
  into a `Vector[Byte]` (`Text.body`) and hashes it, until one matches. The sources table's index scans rose by
  about 25 000 a minute during the export (682 018 → 707 004 from 10:21 to 10:22), i.e. ~12 500 sources read and
  hashed a minute; with ~1 448 text blobs each searched from the start, that is ~1 M reads of texts up to 5.5 MB.
- Peak resident memory of the candidate during the export: 2.5 GiB (`rss-samples.txt`, `-Xmx6g`); it is bounded,
  but the work is quadratic in the number of sources.

The `since` export shows the same shape at a smaller size: 316 changed sources took 27 minutes for a 36 MB bundle,
close to the request timeout, and its bytes verify. A whole export would need about 20 times that. Master answered a
since export in 1.7 s (m8 acceptance §70).

For #139: its "done when" (a cold export of the live-size test copy through REST and the CLI) is **not met** on
`e3a377b591`; the cause is F3, not the transport: the response cannot start before the whole archive is staged, and
staging is quadratic in the sources with OCR text.

## 4. Problems found

| # | problem | evidence | state |
|---|---|---|---|
| F1 | **`candidate.sh start --clone-from "$LIVE"` (runbook §3.3, §4 step 2, §5.3) clones the live `agents` store, which holds the Codex login** (`agents/codex/home/auth.json`) and the Claude Code login directory, into scratch. A session candidate with agents off needs neither. This run cloned `uploads`, `gazetteer` and `bundles` by hand into `target/m12-cand/live-stores` and passed that as `--clone-from` | names listed only (`find -iname '*auth*'`), nothing read | open: `rehearsal.py`'s `STORES` should leave out `agents` for the `session` profile (or every secret file in it); until then use the manual clone above |
| F2 | The runbook's §5.0 kit check lists each of V117–V123 twice, because `util-database-infra_3` carries a byte-identical copy of the feature-owned migrations beside `library-infra`, `automation-infra`, `research-infra` and `catalogue-infra`; `diff` against the metadata's `sort -u` list then fails on a correct kit | `kit-migrations.txt`, the SHA-256 of each pair equal | runbook corrected (`sort -u`); whether the duplicate resources are wanted is a question for the migration index's owner (Flyway validated 15 migrations and applied 7, so the index resolves them once) |
| F3 | **A whole-bundle export at live size never completes**: `POST /api/bundle` and the CLI are cut at 30 min with no byte, because `LibraryExchange.blob` searches all sources one by one for each OCR-text blob (§3) | `export-rest-timing.txt`, `export-threads-1.txt`, `export-vthreads-2.txt`, the index-scan counts above | open, blocks #139; fix on next: look a text blob up by its digest (one query, or a digest → citekey map built once per export pass), and read the text without boxing it into `Vector[Byte]` |
| F7 | The CLI reports a cut export request as `the server refused the download: 503` (exit 7), although it never got to the download; REST saw no reply at all (`http 000`) for the same cut | `export-cli.txt`, `export-rest-timing.txt` | open, wording: name the export request and the timeout |
| F4 | First start: 42 s between plugin registration (10:10:41) and the one-piece recoveries (10:11:23), with nothing logged in between; health answered after it | `server.log` | recorded; the second start of a migrated copy should be measured before calling it a budget miss |
| F5 | The session candidate shows the autopilot as `working` (the copy's row; the live app was not drained when the backup was taken), while the session profile keeps agents off; the owner may read the header as "automation running" | CLI `agent autopilot` | recorded for the session: nothing runs, agents are off by profile |
| F6 | `codex home retention: no Codex home yet` is logged at INFO once a second (205 lines in the first 4.5 min, ~86 000 a day) when the Codex home does not exist | `server.log` | open: log it once, or at DEBUG |

## 5. Observations on the live app (read only, nothing changed)

- **O1: the live nightly backup of 2027-01-02 failed**: `autopilot: the scheduled backup
  histmersion-20270102T025909Z.dump ended failed: …/pg_dump timed out after 1800s` (started 03:59, cut 04:29 CET;
  the one of 2026-12-29 failed too, `pg_dump failed (exit 1)`). The backups of 12-30, 12-31 and 01-01 took 8–12 min.
  The nightly native build also runs at 03:30 (21 min, ~13 GiB peak), which may be the contention. The newest backup
  is therefore a day old; the owner decides whether to take one. Not triggered here.

## 6. Disk and memory

Free disk: 54 GiB at the start, 72 GiB after dropping `s2_20261228_test`, 46 GiB after the restore, 43–44 GiB with
the candidate running (the clones take no space). Free memory stayed at ~90 %. sbt at 4 GB: the first build (cold
compile plus `web/fullLinkJS` in one JVM) ran out of heap in the Scala.js optimiser; splitting it into `web/fullLinkJS`
(4 min) and the kit tasks (6 min 45 s) in two fresh 4 GB JVMs passed. The candidate held 0.7–1.0 GiB resident when
idle.

## 7. Left running for the side-by-side session (S2b)

The candidate runs as pid `75904` on `http://localhost:18800`, on `sbs_20270102_test` (data as of 2027-01-01 02:58
UTC), agents off. The owner opens two tabs:

- **live**: `http://127.0.0.1:8000` (read only for this session: look, do not act);
- **candidate**: `http://localhost:18800` — paste the candidate's key once into the page's "API key" box, from
  `$CHECKOUT/.claude/worktrees/rehearsal-2/target/m12/sbs_20270102_test/candidate/owner.key`
  (`pbcopy < …/owner.key`). The two hosts differ, so the tabs share no cookie or local storage.

To stop it, from `$CHECKOUT/.claude/worktrees/rehearsal-2`:

```bash
bash scripts/dev/m12/candidate.sh stop --name sbs_20270102_test      # SIGTERM to its process group, SIGKILL after 60 s
bash scripts/dev/m12/candidate.sh drop --name sbs_20270102_test \
  --pg-bin "$CHECKOUT/runtime/postgres/.pixi/envs/default/bin"      # after the session: drops the copy and its clones
```

To start it again on the migrated copy (the data checks and the correction are not repeated):

```bash
bash scripts/dev/m12/candidate.sh start --name sbs_20270102_test --profile session \
  --server "$PWD/target/bundle/cand-e3a377b591/bin/histmersion-server" \
  --config target/m12-cand/candidate-settings.txt --java-home ~/.sdkman/candidates/java/25.6.5.1-graalce \
  --env-file target/m12-cand/candidate.env --pg-bin "$CHECKOUT/runtime/postgres/.pixi/envs/default/bin"
```

Still for the owner's side-by-side (runbook §4 step 4): the map and timeline at the densest areas, search and
filters, a source, an article and its review state, places, periods, events and their cards, goals, managers, the
work lists, approvals and the autopilot, settings, the phone and tablet layouts. A bundle export is not part of it
until F3 is fixed.
