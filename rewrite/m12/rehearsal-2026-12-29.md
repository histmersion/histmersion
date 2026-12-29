# M12 data-safety checks of 2026-12-29 (import once, resume with agents on, rehearsal tooling)

The cut-over data-safety lane (branch `m12-data-safety`, from next `cfd357adab`). It proves on restored copies of the
owner's live data what the cut-over relies on: that a backup today's app wrote restores on next, that a whole bundle
today's app wrote imports on next, and that the runs in flight resume with agents on. It also closes the first
rehearsal's tooling findings F3, F5 and F14. Nothing live was connected to, written, stopped or started: the live
backup was cloned (APFS, read only) into scratch, and every database was a `*_test` database on 127.0.0.1:55473,
dropped when its figures were recorded. No AI provider was called: the agent runs answered through the `hello-ai`
fixture, with every real provider switched off. Evidence (logs, censuses, table reports, the thread dump) is in
`$CHECKOUT/.claude/notes/m12/m12ds-20261229/` (git-excluded); only counts and timings are here.

## 1. What was run on

| thing | value |
|---|---|
| backup | the nightly `histmersion-20261228T025740Z.dump` (8,798,334,357 bytes, SHA-256 `5817c5dd5eb9cfdd12025bc67554e0230884abe0f192c31daf0aa6f7e9a601cd`, schema V116), cloned read only into scratch |
| copy A | `m12ds_master_test`: `candidate.sh restore` of that backup (`pg_restore -j 4`, 6 min 32 s, history 109–116), 18 GB |
| next | `cfd357adab` on the JVM, from `server/Runtime/fullClasspathAsJars` (GraalVM 25.6.5.1, `-Xmx4g`), every path in scratch |
| master | `f232071fa7` (the live app's `da330851a5` plus one CI-only commit) on the JVM in a scratch worktree (GraalVM 25.5), every path in scratch, its uploads store empty |
| machine | 48 GiB; free memory stayed above 75 %; one sbt at `-mem 4096` |

## 2. Proof 1 — next restores a backup today's app wrote: **pass**, one defect fixed

Next on an empty `*_test` database, `POST /api/restore {"file": …, "force": true}` of the backup: **200 in 6 min 4 s**,
schema 120 after V117–V120, 1,464 sources, one warning (the replaced database is kept). `scripts/dev/m12/tables.py`
compared every table with copy A (count and an order-free digest of every row over the common columns):

| result | tables |
|---|---|
| equal | **87 of 95** |
| `approvals` | only the 1,592 `article-plan` proposals differ (V118 rewrites their `dropped` list); every other column and every other kind's proposals equal |
| `flyway_schema_history` | 117–120 added |
| `source_places`, `source_place_labels` | created and filled by V120 (derived) |
| `log_events` | next's own 2 request rows (backups leave the log out) |
| `map_changes` | `corpus` 3,341 rows compacted into 1 by next's upkeep, every group's weight equal (accepted §6 row) |
| `site_undated_build`, `site_undated_cells` | the derived cache rebuilt by next's upkeep (accepted §6 row) |

The work in flight compared equal: `continuation.py census` on copy A and on next's restore, **12 of 12 sections pass**
(98 runs in flight, their checkpoints, 258 open approvals, 425 managers, 201 open manager items, 214 goals, 22,941 open
work-list items, the autopilot), and `continuation.py readable` found **98 of 98** runs served by next.

**R1, fixed** (`e55f0f19bc`). The restored master backup keeps the 50 spans D5 refuses, so `/api/lint` answered 409
`UncorrectedSpan` (23 s) while the restore had answered with no warning. The restore now names each column holding
such spans in its warnings, the same problem the reads give (`StoredMaintenance`; test
`MaintenanceContractSuite` "Postgres: a restored archive holding spans this version refuses names each column to
correct"). After restoring the pre-cut-over backup, run `histmersion-server --correct-spans` once, as at the cut-over.

## 3. Proof 2 — a whole bundle today's app wrote, imported on next: **not proved; two blockers**

Master on copy A, `GET /api/bundle`: **200, 5,010,061,994 bytes in 2 min 49 s**, 26 entity files and 26,927 blobs
(5.28 GB). Next on an empty `*_test` database, `POST /api/bundle/import`:

**B1 — a streamed upload larger than the JVM's direct memory is cut (blocker).** The 5.0 GB body was reset after
about 4 GiB; 4.2 GB imported (dry run, 8 min), 4.3 GB was reset. With `-XX:MaxDirectMemorySize=1g` a 0.9 GB body
passed and a 1.5 GB one was cut after 1.03 GB in 0.86 s; `bundle/verify` behaves the same. Nothing is logged and no
answer is sent. The server's resident memory rose to 6.4 GB during the import with the cap raised. Cause: nothing in
the pipeline turns netty's auto-read off, so the reactive-streams publisher queues the whole body in direct memory
while the handler reads it slowly; the JVM caps direct memory at `-Xmx` by default. So in JVM mode no bundle above
the heap size imports, and in either mode an upload holds its whole size in memory (the bundle limit is 16 GiB).
Proposed fix: back-pressure the streamed routes (auto-read off with demand-driven reads on them, or spool the body to
the bundles directory as it arrives), with a test that uploads more than a small `MaxDirectMemorySize` in a forked JVM.

With `-XX:MaxDirectMemorySize=8g` the import answered **200 in 12 min 12 s** and planned every kind (sources 1,464,
findings 17,940, articles 1,855, article versions 2,980, assets 23,573, attestations 127, events 4,247, goals 214,
work-list items 24,503, places 2), with **0 conflicts and 0 issues**, but did not apply: **1,243 `MissingBlob`**, one
per source original (`originalSha256`). Master's export writes the reference even when the original file is absent,
and master's own reader refuses the same bundle (`Problem.Io.Fault.Dangling`), so next's refusal is right; the
originals were missing because master ran on an empty scratch uploads store.

**B2 — the apply at live density needs the live originals (blocked by auto mode).** Giving master an APFS clone of the
live `uploads/` store, as the first rehearsal did, was refused by Claude Code's auto-mode check ("Unauthorized
Access"); it was not attempted another way. To finish proof 2: allow that read-only clone into scratch (or have the
owner export the bundle from the live app), then import it into an empty `*_test` database on next once B1 is fixed,
and compare with `tables.py` (expected: the carried tables equal copy A's, nothing else written).

## 4. Proof 3 — runs in flight resume with agents on: **pass on a second start; one blocker found**

On copy A after the export: every role chain set to `hello-ai:echo` and the 425 managers paused (so nothing reaches
outside the machine), the `hello-ai` fixture on the class path (`answer = "{}"`), `ai-claude-code`, `ai-codex`,
`ai-opencode`, `ai-anthropic`, `ai-openai` and `ai-local` switched off, the quota probes off. `candidate.sh start
--profile checks --agents --java-home … --env-file …` (F14 below): data check (53 problems: 50 spans and 3 that
V118/V120 fix), **50 spans corrected**, V117–V120 applied, data check **Clean**, 23 of 31 plugins registered,
`hello-ai` among them. No in-flight run pins a model.

| check | result |
|---|---|
| census before vs after the start | **pass**; the 3 `running` compile runs moved to `paused` with an automatic resume (L6) |
| `readable` | 98 of 98 runs served by next |
| the 3 interrupted compile runs (`compile-article` v2) | resumed by themselves at their checkpoints (e.g. step 14 `extract-12`, its 13 finished steps kept), called only `hello-ai:echo` (served `echo-scripted`), failed on the stub's `{}`: the expected end of a stub answer |
| paused `review-article` v6 run, `POST …/resume` | second start: queued, resumed at `fixer-1` with its 13 checkpoints kept, `hello-ai:echo` only, failed on the stub |
| waiting `plan-goal` v1 run, its `goal-plan` approval approved | continued and finished: **done** |
| waiting `compile-article` v2 run, its `article-publish` approval approved | continued and finished: **done** |

Every stored version in flight (`plan-goal` 1, `compile-article` 2, `review-article` 6) is registered: no run was
failed for a changed workflow.

**B3 — a backup the autopilot takes at start fences the agents and stops the server (blocker).** On the first start
the autopilot's housework found the last backup older than its cadence and started one 29 s after boot (a live-size
`pg_dump`, minutes). The agents lease then lapsed (19:38:52) and was not renewed, the review run's resume was refused
409 `Fenced`, and at 19:39:16 the server's top-level scope ended: HTTP down, the process held open by the running
`pg_dump` (thread dump in the evidence). On a second start with the copy's `last_backup_at` set to now, the same
resumes worked and the server stayed healthy with the lease renewed. The manager round holds the lease and runs the
housework chores, and the backup chore waits for the whole backup (`BackupJobs.start` awaits the result up to the
backup timeout), which is the likely cause. At the cut-over the live autopilot's last backup will be older than a day,
so the new app's first start would take this path. Fix on next before the cut-over: start the backup chore without
waiting for it in the lease holder, and make a lost lease refuse agent work without ending the server; test with a
backup that outlasts the lease.

## 5. The first rehearsal's tooling findings

| # | fix | proof |
|---|---|---|
| F3 | `9f3f596c55`: `handoff.py plugins` reads the candidate's `--plugins` inventory, reports each rebuilt plugin's grants and the digest awaiting approval, and with `--approve <id>=<digest>` writes the approval into the planned settings (only inside a plan directory, only for the digest the candidate names), then takes the inventory again before the relink pre-flight | `test_handoff.py` 19 (2 new) |
| F5 | `92a457f370` and the moves follow-up: `continuation.py census` is a read-only SQL census of the work in flight keyed by id, the same tables in both apps; `compare` allows only the start's move (an interrupted run paused, with or without its automatic resume); `readable` asks the new app for every run in flight | `test_continuation.py` 6; used for proofs 1 and 3 above |
| F14 | `1ca6dc8c18`: `candidate.sh start --java-home --env-file --agents`; the candidate is found by its recorded pid and start time, `stop` signals its process group | `test_rehearsal.py` 21 (2 new); started the jvm candidate of proof 3 and stopped it with its `pg_dump` child |

`scripts/dev/m12/tables.py` (`26ad3363d4`, `test_tables.py` 4) is the table comparison of proofs 1 and 2.

## 6. The owner's plugins after G1

The ports `histmersion-plugin-oabooks-next` and `histmersion-plugin-scadu-next` are 0.5.0, built for plugin interface
25. G1 (`fix-g1-vaults`, #802 and #808) moves it to 26 and adds only `Processes`' own command launch and
`SecretVault.resolveAll` (with a default); neither plugin uses them, but the host refuses another generation
(`PluginSet.Problem.OtherSpi`). Once G1 is on next: bump both versions, change their tests' `Plugin.Spi(25)` to 26,
publish next's `plugin-api` to `m2Local` and rebuild. `handoff.py plugins --bundle <candidate> --installed <data dir>
--plugin <repo> …` expects each repository to name `histmersion-plugin-<id>` and `//> using repository m2Local`, and
replaces master's `oabooks-0.2.2.jar` and `scadu-0.2.1.jar`; then rerun it with `--approve oabooks=<digest>
--approve scadu=<digest>` after reading the grants it lists (unchanged manifests keep `e13818c8…` and `eb1e1a38…`).
scadu still needs its key resolvable at registration (a vault reference in the owner's settings).

## 7. What blocks the cut-over

- **B3** (proof 3): the autopilot's start-time backup fences the agents and ends the server. Must be fixed first.
- **B1** (proof 2): the owner's 5 GB whole bundle cannot be imported in JVM mode, and an import holds its size in
  memory.
- **B2** (proof 2): the import's apply at live density is unproved until the bundle carries the originals.

Scratch databases `m12ds_master_test`, `m12ds_restore_test` (and its replaced twin) and `m12ds_import_test` were
dropped; the scratch worktree, the backup clone and the bundle were removed.
