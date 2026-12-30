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

## 8. The blockers' fixes, the import with originals, and remote rehearsals (later the same evening)

Each fix is on its own branch from `next`, queued separately. Evidence beside the rest
(`$CHECKOUT/.claude/notes/m12/m12ds-20261229/`, files `b3-*`, `b2-*`).

### 8.1 B3: the agents lease through a long backup (`fix-b3-backup-lease`, `cb94e64d14`)

Reproduced on a fresh restore (`b3_copy_test`) with agents on and the backup due, with thread dumps every 10 s. The
backup itself is not in the lease's way (it runs on its own fork, as on master, which also takes a due backup at its
first tick after a gap). The review manager's refill scores every article's coverage inside **one** lease-fenced
transaction, which holds `FOR SHARE` on the lease row; under the dump's I/O it outlasted the TTL, and the keeper's
renewal (`FOR UPDATE`) waited on it: lock waits at 20:58:40, lease lapsed at 20:58:55, HTTP down at 20:59:36. When the
renewal finally ran, its write **deadlocked** in the `log_counts` trigger; that `SqlException` escaped the run
supervisor's loop and ended the top-level scope, which then waited for `pg_dump` (the server exited only when the dump
finished, rethrowing it).

Fix: fenced work takes `FOR KEY SHARE`; the holder's renewal `FOR NO KEY UPDATE` and an in-place `UPDATE`, which do
not conflict; a claim that changes the holder, a takeover and a release keep `FOR UPDATE` and still wait for the old
holder's fenced work. A claim that throws stops the owned work and answers `RunSupervisor.Refused.Faulted` (logged as
"run supervision failed"), and the next poll takes the lease again; a failure in one round of the supervisor loop is
reported, never ends it. Tests: `PostgresLeaseSuite` "the holder renews while its own fenced work runs longer than the
lease; a takeover waits for that work" (fails on the old locking), `LeaseKeeperSuite` "a claim that throws (a deadlock)
stops the work and answers a problem; the next poll takes the lease again"; `InMemoryLeaseSuite` 7, `DurableWorkerSuite`
1 unchanged. On the copy with the fix: the lease renewed through the whole live-size dump, health 200 throughout, the
review run's resume was accepted during the dump (no `Fenced`), an approved plan-goal run finished, no fault logged.

Found, not fixed: the `log_counts` trigger can deadlock two writers (it upserts one counter row per table and
operation); a renewal no longer waits minutes, so it is rare, and it is now contained. A server stopped while a backup
runs leaves its `pg_dump` child running (seen twice; stopped by hand).

### 8.2 B1: an upload's body read as the handler asks (`fix-b1-streamed-upload`, `16cac8721b`)

`BodyCap` turns netty's auto-read off for the body of a request to an upload route (ingest and bundle operations) and
on again after its last content, so tapir's reactive-streams publisher reads only as the handler consumes, the mode it
is built for; a body refused for its size and any failure on the connection are logged. Tests (`BodyCapSuite`, 9): the
route paces and frees the channel; a 256 MiB upload to a handler that stops after 1 MiB is held back (under 48 MiB
taken; the old handler took all of it) and then read whole. On the live-density import below, a 9.3 GB body was
received with the server at about 1 GB resident (6.4 GB for a 5 GB body before) and no direct-memory flag.

### 8.3 B2: the whole bundle with the originals (approved clone)

With the owner's approval, one APFS clone of the live `uploads/` (1,185 files) served as master's originals store
(`HISTMERSION_SPOOL_DIR`; master reads originals from `converter.spool-dir`, not the data directory). Master's whole
bundle: **200, 9,325,709,861 bytes** in 6 min 44 s, 26 entities. Imported on next (B1 fix, `-Xmx4g`):

- **64 `MissingBlob`**: 64 live sources record an original digest with **no extension**, and no such file exists in the
  live store (1,179 of the 1,243 recorded originals are there). Master only expects an original blob when the digest
  comes with an extension (`originalSha256.zip(originalExt)`), so its own reader accepts the bundle; next expected one
  for every digest, and next's **export** refused such a source outright, so a whole export of the live data would fail
  after the cut-over. Fixed on `fix-b2-lost-originals` (`d3c3868c27`): an export carries an original only when its file
  is there and keeps the digest otherwise; an import expects and writes an original blob only for a digest with an
  extension (`LibraryContributionSuite` "a source whose original file is gone keeps its digest and carries no original
  blob", both twins). With it the plan had no problem and the import went on to apply.
- **B4, open — the media import holds every picture in memory.** The apply failed after 16 min with
  `OutOfMemoryError: Java heap space` in `MediaImports.Preparation.prepare`: it reads all 23,573 pictures (5.3 GB)
  into the batch, each through a boxed `Vector[Byte]`, before writing any. Bounding it needs the pictures read one at a
  time at write time (the writers get the `ImportBindings.Blobs` at write time, or the media writer stages pictures to
  files first), a change to the contract every domain's writer implements.
- **B5, open — a fault answered "Unclassified" and not logged.** A run with a 10 GB heap got past the memory error and
  failed 12 min in with 500 `server.Unclassified`; neither the server log nor the structured log says what it was.

Proof 2's apply at live density is therefore still unproved (B4, B5). The clone, the bundle and both databases were
deleted after these results were recorded.

### 8.4 Remote rehearsals over Tailscale

`candidate.sh start … --remote 100.64.0.1` (runbook §3.4a) binds loopback and the tailnet address, puts the tailnet
ranges in `authenticated-networks` (the key is needed for every request from there), lists `cp-m4.mjk-empire`,
`macbook-chili-piper.taila0b104.ts.net` and the address in `hosts` and their origins on the candidate's port in
`origins`, and sets `public-url` to `http://cp-m4.mjk-empire:<port>`; it refuses an address outside the tailnet and
touches nothing of Tailscale. Testing it against a real next server found two next defects, fixed on
`fix-bind-every-address` (`92d77b75d1`, `9b7982937d`):

- next bound only the **first** address `server.host` lists while logging all of them (`ServingListenedSuite`);
- next compared `auth.hosts` with the whole Host header, port included, while master compared the name: behind
  `tailscale serve` on `:8443`, every request to the tailnet names would have been refused `UnknownHost` after the
  switch (`AccessSuite` "a listed host is named with whatever port the request came to").

With both fixes, from this Mac to 100.64.0.1: health without the key 403 `KeyRequired`; sources with the key 200, by
either name; an unknown Host 403 `UnknownHost`; a change from the candidate's page 200, from a foreign page 403
`ForeignOrigin`; loopback health without the key 200 and loopback sources without it 403.

**The handoff's access settings** (runbook §5, "Access settings in the plan"; `handoff.py plan`, `test_handoff.py`
20): master admitted `public-url`'s host and origin by itself and next does not, so the plan appends the public-url
host to `auth.hosts` when missing and `auth.origins` for it and every listed name on public-url's scheme and port
(for the owner: `https://macbook-chili-piper.taila0b104.ts.net:8443` and `https://cp-m4.mjk-empire:8443`).
**Flagged, not changed:** the owner's `auth.trusted-networks` includes the tailnet. On master that meant keyless
**owner** access from the tailnet (`trusted-as = owner`); on next a trusted network gets only the anonymous public
operations, and the owner key (or a session it opened) is needed for everything else from every network. So nothing
weakens, and the owner's other devices will ask for the key once after the switch. To make the tailnet need the key
even for the public operations, move its ranges to `auth.authenticated-networks`: the owner's call.

### 8.5 Still blocking the cut-over

- B4 and B5 (the bundle import's apply at live density), unless the owner moves the whole-bundle import after it:
  the cut-over itself restores no bundle. Proved fixed in §9 (2026-12-30), pending `fix-bundle-stream` landing.
- The four queued branches (`fix-b3-backup-lease`, `fix-b1-streamed-upload`, `fix-b2-lost-originals`,
  `fix-bind-every-address`) landing on `next`.

## 9. Proof 2 at live density: **pass** after B4, B5 and B6 (2026-12-30)

Branch `fix-bundle-stream`, stacked on `fix-b2-lost-originals` (`d3c3868c27`); the run also carried B1
(`16cac8721b`) applied locally. Evidence: `.claude/notes/m12/m12ds-20261230-proof2/` (git-excluded).

### 9.1 The fixes

- **B4, the media import held every picture.** `23116c3808`: the writer contract changed once for every carried kind:
  `ImportBindings.Writer.write` receives the bundle's `Blobs`, and a preparation only describes a blob (size, digest)
  instead of reading it. Media reads each picture at write time, library and research read a body or a text only when
  the row is written. Blob bytes move as `Bundle.Part` (an unboxed `ArraySeq[Byte]`), never `Vector[Byte]`, through
  the tar reader, the spool, the hash and the originals. `BundleImportVolumeSuite` imports a generated bundle whose
  pictures of 1 MiB add up to three times the heap, in its own fork at `-Xmx512m` (`enf-volume-heap`, #841), and
  checks every picture byte for byte: 1,537 pictures, 1.61 GB, peak heap 838 MB across pools, 57 s (a fixed 3.49 GB
  run passed the same way, 847 MB). In a JVM whose heap is over 1 GiB it skips, visibly.
- **B5, the 500 nobody logged.** `227d00edd2`: an answer of `server.Unclassified` is logged at error with its
  problem, and a `Fault` now carries the stack of its failure and of every cause (`Fault.Trace`, filled at the one
  boundary that builds faults). `ServerLogSuite`, `FaultsLawSuite`. With it the 500 showed its cause:
  `events_place_id_fkey`, `Key (place_id)=(pleiades_599971)`. The bundle's 4,247 events name 26 seed places it does not
  carry (it carries 2 places); the receiver here held no gazetteer. `4dd047da73`: such a bundle is refused before any
  write with `MissingReference` (409, "load the same gazetteer first, then import"), not a 500.
  `BundleImportVolumeSuite` "a bundle whose events point at a place neither carried nor held here is refused".
- **B6, found by the comparison: goals lost their links to work-list items.** `a193b88497`, `a1b5e91997`: the
  automation preparation resolved a goal's queue-item link only against the receiver's queue before the import, so
  all 1,240 links to items arriving in the same bundle were dropped. The goals' work-list links are now written at
  the end of the work-list step, against the queue as written; the registry's steps stay master's. `AutomationContributionSuite` "a goal's links to work-list items its
  bundle brings point at those items once applied" (both twins; red without the change).

### 9.2 The run

- Copy A: `m12b4_master_test`, restored from the live `histmersion-20261228T025740Z.dump` in 6.5 min (history
  109–116). Master `da330851a5` (JDK 25.5) on it, with one approved read-only APFS clone of `uploads/` (1,186
  entries, 4.5 GB) as its originals store. Whole bundle: **200, 9,325,709,861 bytes** in 5 min 10 s
  (sha256 `3c2f6c3a…dedd1`). Master stopped, the clone deleted at once.
- Next (this branch + B1) on a fresh `m12b4_next_test`:
  - `-Xmx2g` dry run: out of heap while planning (`ResearchExchange.planned`); planning holds the bundle's records,
    not its blobs. `-Xmx4g` used from then on.
  - `-Xmx4g` dry run: 200 in 5 min 13 s, no conflict, issue or problem. The plan: sources 1,464, findings 17,940,
    articles 1,855, versions 2,980, assets 23,573, attestations 127, events 4,247, goals 214, work-list items 24,503,
    places 2.
  - First apply: 500 after 7 min 18 s, now logged (B5's cause above). The seed reference data was copied from copy A
    (gazetteer sources 3, periods 282, places 1,818,742 with names, descriptions, footprints, links, relations), then
    `--correct-spans` corrected 49 year-0 spans the copy carried (409 `UncorrectedSpan` before).
  - **Apply: 200 in 22 min 8 s, `applied: true`, 28,106 blobs, no problem or conflict** (`mergeId 01a2c4d9-…`).
    Peak RSS 4.82 GB at `-Xmx4g`. Before: out of heap at 4 GB (16 min), and the 10 GB run ended in B5.

### 9.3 The comparison (copy A against the import)

33 of 95 tables are equal (`tables.py`), among them attestations, goals, aliases, article links, asset links, event
datings, event edges and participants, corrections, source chunks and identifiers, tombstones. Per column, the
carried tables differ only where expected: `created_at` (findings, events, articles), `calibre_id` (sources), the 49
corrected spans (periods, places), one article period read without a year 0 (noted by the import), local ids
(versions, work-list items), `edges` 2,361 against 2,363 (two self-edges dropped by design). Asset bytes are equal; 23,573 of 26,899 assets are carried (provider pictures are not).
Goal links 3,658 against 4,898: B6, fixed above (not re-run at live density; covered by its suite).

**Not carried by master's bundle format** (so no import can bring them; the cut-over restores a backup, which holds
them): articles' coverage filters (1,854) and critique reasons (8,580), review ledgers (1,853), media links (4,888),
the work-list items' goal (`goal_slug`, 9,899), the creators of assessments (94 automated, now unknown). A whole
bundle is therefore not a full transfer of the live data; a bundle made by next after the cut-over is judged by
next's own format.

Cleanup: both scratch databases dropped; the bundle, the frozen jars and master's proof worktree deleted.
