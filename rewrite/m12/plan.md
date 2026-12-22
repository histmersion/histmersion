# M12 — Verification and cut-over

## 0. Owner decisions of 2026-12-22 (they override the sections below where they conflict)

- **Parity is functional** (`../roadmap.md`, "What parity means"). S1 proves that every capability exists, that every
  kind of data in a fresh restore of the live database loads and reads back, and that work in flight (goals,
  managers, work lists, reviews, acquisitions, scheduled runs) resumes. These are agent-run checks. S1 does not
  replay master's recorded answers or compare request, tool or CLI shapes.
- **Side-by-side comparison by the owner.** Before the cut-over, both apps run locally at the same time: the current
  app as installed, and the candidate on a restored copy of the live data, on its own ports and its own `*_test`
  database. The owner compares them in two browser tabs and may give feedback. That is the whole visual check; there
  is no screenshot or pixel comparison anywhere.
- **Fix forward, don't roll back.** If something does not work after the cut-over and no data is lost (the verified
  pre-cut-over backup and the regular backups stay), the fix is to look at how the current app did it (the old
  `master` history stays in git, tagged at the cut-over) and correct the new app. A restore of the pre-cut-over
  backup into the old app remains possible only as a last resort. So there is no rollback window, no rehearsal of a
  rollback, no requirement that the old app read the new schema, S4's "no migration release" and "V117 only" rules
  go, and the cut-over may carry V118+. S4 shrinks to keeping the backups and the tag, and fixing what the first
  days of use find.
- **Bundles and backups from the current app are imported once;** the new app writes its own formats.
- **When `next` becomes `master`, its CI becomes the main CI:** `.github/workflows/next.yml` is renamed `ci.yml` and
  replaces master's `ci.yml`; master's `bundle.yml` gives way to next's bundle job; the integrity workflow and the
  remote cache stay; everything that only exists to compare with master (replays, recorded answers, cross-read and
  capture scripts) is removed (issue #626).

## 1. Scope, what §0 replaces, entry gate

M12 takes the candidate built from `next` to the owner's machine: it proves on a restored copy of the live data that
every capability works, no data is lost and research in flight continues (S1); it rehearses the cut-over procedure
once or twice (S2); it lets the owner compare both apps side by side (S2b); it switches the live install over in one
owner-attended session (S3); it supports the first days with fix-forward (S4); it retires the master oracles and
promotes `next` to `master` (S5); it refreshes the docs last (S6). The step-by-step procedure with commands is the
[runbook](runbook.md); this plan holds the slices, their dependencies and their done criteria.

This plan was rewritten on 2026-12-22 for §0. It **drops** what §0 supersedes in the previous version (audit base
`a3860feb59`):

| dropped | why | what replaces it |
|---|---|---|
| the eight-adapter §4 protocol (`contracts`, `oracles`, `reads`, `writes`, `cross-read` comparing next with master on two copies) | parity is functional, not equal answers | S1's agent-run functional, data and continuation checks ([continuation plan](continuation-plan.md)) |
| two rehearsals, each with a normal rollback and a fallback-recovery run | no rollback; fix forward | S2: one rehearsal of the forward procedure, a second only if the first changed the candidate or the procedure |
| the two-week rollback window, "no migration release", "V117 only", bundle `schemaVersion` pinned at 116 | §0, migration §2 (2026-12-22) | S3 may carry V118+; S4 keeps backups and the tag and fixes forward |
| `scripts/dev/m12/rollback-rehearse.sh` and the `rollback` mode of `rehearsal.py` | no rollback rehearsal | retired in S5 with the other comparison scaffolding |
| old ↔ new cross-reading of databases, backups and bundles | master's formats are imported once; next writes its own | S1 checks the one-way import (master's backup and bundles into next) |
| owner sign-off "closing the rollback window" before promotion | no window | promotion is S5's last step, after the oracles are gone |

What **stays**: migration §2's adopted schema (V109–V116 byte-identical) and the one-time `--correct-spans` before
the first start; migration §3's read-only data check (now run on a restore, S1 and S3); the interactive budgets at
restored density, measured on the candidate against their absolute limits (owner rule: ≤100 ms for hover/typing;
master's figures are no longer the yardstick); S0's guarded restore and isolation mechanics, which the new tools
reuse.

**Entry gate.** M12 S1 starts when the re-audit's capability and continuation gaps
(`milestone-status.md`, "Remaining gaps, by milestone", on branch `milestone-reaudit`) are closed or the owner has
moved each remaining one past the cut-over in writing; and when a candidate bundle for the owner's platform
(macOS arm64) exists from next's bundle job (runbook §9, tool T1). The plan does not authorise a lane to touch the
live install, the live database or the live service; S3 and the promotion are run by the owner (or the coordinator in
the owner's presence).

## 2. Slices

| slice | what it does | depends on | done when |
|---|---|---|---|
| **S0 — Guarded tooling and retirement inventory** (delivered, base `a3860feb59`) | `scripts/dev/m12/rehearsal.py` (restore into a fresh `*_test` database on 55473 with disk checks, isolated environment, foreground server); `tools/refactor/OracleRetirement.py` and `oracle-inventory.tsv` | — | done ([acceptance §2](acceptance.md#2-tooling-evidence)); its `rehearse` mode is adapted in S1 (T4), its `rollback` mode retired in S5 |
| **S1 — Functional, data and continuation checks on a restored copy** | agents run the checks of the [continuation plan](continuation-plan.md) against the exact candidate on a fresh restore of a recent live backup: every capability exists, every kind of stored data loads and reads back, in-flight work resumes; plus the migration §3 data check before and after `--correct-spans`, the import-once paths (master's backup through next's restore, master's bundles through next's import), the owner's own plugins (`oabooks`, `scadu`) rebuilt against next's SPI and loaded, and the interactive budgets at restored density | the entry gate; continuation plan's check list; T1 candidate bundle (or the JVM launcher, T2); T3 restored-copy launcher; T4; T5 data check; T13 the owner's plugins | every check of the continuation plan passes on one candidate commit and one backup, recorded in `acceptance.md` with the backup's SHA-256, the candidate's commit and bundle digest, counts per table before/after, and the failures fixed (each with its test on `next`); no unexplained refusal in the data check; budgets met or each miss accepted by the owner |
| **S2 — Rehearsal of the forward procedure** | the cut-over procedure (runbook §5) end to end on a restored copy, through the real installer into a scratch home under a test LaunchAgent label: install with `--no-start`, `--correct-spans`, first start (V117 and any V118+), smoke and continuation quick checks, stop, uninstall; timings of every step at live volume. **One run; a second only if the first changed the candidate or the runbook.** No rollback run | S1 green on the same candidate; T1; T6 (installer rehearsal that stays up for checks); T7 (one-shot command under the service's environment); T8 (the pre-first-start abort command) | a rehearsal record (date, backup SHA-256, candidate digest, each command with exit status and duration, the migrations applied, rows corrected, smoke results, cleanup confirmed, live install untouched) with no open defect; the runbook updated from what the run taught |
| **S2b — Side-by-side session** | the owner compares the current app (as installed, live data) with the candidate on a restored copy (own ports, own `*_test` database) in two browser tabs, and gives feedback | S1 green (so the owner does not spend time on known breakage); T3 started in its "session" profile; may run in parallel with S2 | the owner's feedback recorded as issues, each marked "before cut-over" or "after"; every "before" issue fixed on `next` and shown to the owner (a repeat session or a narrower look); the owner's explicit go for S3 recorded in `acceptance.md` |
| **S3 — Cut-over** | one owner-attended session (runbook §5): drain automation, backup, verify the backup by restoring it and running the data check, stop the old service, install the candidate keeping settings and environment, `--correct-spans`, start (V117, V118+), checks, undrain, update the research workspace, tag `master` at the commit the old app was built from | S2 record; S2b go; T7; the candidate identical (digest) to the one rehearsed, or a re-run of the affected S1/S2 checks | the new app serves the live database; the checks of runbook §5.6 pass; the pre-cut-over backup is verified and kept in two places; the tag is pushed; the session log is in `acceptance.md` |
| **S4 — Fix-forward support** | the first days of use (runbook §6): daily health and log review, backups kept, the owner's reports triaged, fixes on `next` shipped as new candidate bundles, each with any new migration rehearsed on a restored copy; the last-resort restore documented and never needed by default | S3 | two weeks after S3, or earlier on the owner's word: no open issue labelled `cut-over` of severity "data" or "blocks research"; the pre-cut-over backup and the tag retained (the backup's retention is the owner's call); the regular backup has run on the new app and its restore checked once |
| **S5 — Retire the master oracles (#626) and promote `next`** | case by case, replace each replay with lasting law, property or two-twin contract tests, then delete every master-answer reader, recorded answer, capture script, cross-read script, the rollback runner and the ledgers' bookkeeping; then the promotion (runbook §7): `next.yml` → `ci.yml`, next's bundle job replaces master's `bundle.yml`, integrity and remote cache kept, `master` set to `next`'s tree in one owner-signed snapshot commit, the `master` ruleset applied | inventory from S0; the running record `oracle-retirement.md` (branch `oracle-retire`); T1 for the bundle job; can start now; the promotion needs S3 | `python3 tools/refactor/OracleRetirement.py` lists no master-answer reader; no test reads a recorded master answer; uncached tests green; `master`'s head is the promotion commit, its required checks come from `ci.yml` and the integrity app, and the `master: enforcement` ruleset is active |
| **S6 — Refresh the docs (#87)** | every guide and tour reviewed against the released app; screenshots retaken from it; generated CLI/REST/config references regenerated; strict docs build | all code tasks, S5 included; M11 S8/S9 generators | every page checked against the released candidate; generated references equal what the released build generates; `just docs-build` strict passes; #87 closed |

Slice order: S0 → S1 → (S2 ∥ S2b) → S3 → S4. S5's retirement runs alongside from now; its promotion step waits for
S3. S6 is last.

## 3. S1 — what the agents check and on what

The checks themselves are the [continuation plan](continuation-plan.md)'s (another lane writes it); this plan does not
restate them. S1 provides their ground and their record:

- **The copy.** A fresh restore of the newest live backup (the server's nightly `histmersion-*.dump` in
  `~/Library/Application Support/Histmersion/backups`, read in place, never moved) into a new `*_test` database on
  127.0.0.1:55473, with the disk checks of runbook §2. Each S1 run uses its own database name and drops it when its
  measurements are recorded. Restore time at live volume is about 10 minutes with `pg_restore -j 4` (m8 acceptance
  §71: 9 min 49 s, 18 GB database).
- **The candidate.** The exact bundle S2 and S3 will use (digest recorded), started by T3 against the copy in its
  "checks" profile: every store in scratch (APFS clones of the live stores, so they cost no space until written), its
  own HTTP port, the bundled runtime off, no paid provider and none of the owner's credentials, agent runs only
  through a scripted provider (the `hello-ai` fixture's kind), Calibre write-back pointed at a scratch clone.
- **The order.** Data check (T5) on the restored copy → `histmersion-server --correct-spans` → data check again (no
  span refusal left) → first start (V117 and any V118+ applied; record which and how long) → the continuation plan's
  checks → the import-once checks (next's `histmersion restore` of master's backup into a second empty `*_test`
  database; next's `bundle import` of the owner's existing `.hmx` bundles) → the budgets at restored density with
  all map layers on (owner rule "test at real volumes").
- **The record.** `acceptance.md` gets one S1 section per run: candidate commit and bundle digest, backup SHA-256 and
  date, row counts per table before and after (the only changed rows are the corrected spans and what migrations
  V117+ add), the checks' pass/fail list as the continuation plan names them, the data-check report's summary, the
  budget figures, and the defects found with their fixing commits. No restored data, personal text or private path
  goes into git.

A failed check is fixed on `next` with a test that fails before the fix; the affected checks re-run on the next
candidate. A candidate change after S1 passed re-runs the checks the change can affect (the coordinator decides
which and records it).

## 4. S2 and S2b — rehearsal and the side-by-side session

**S2** rehearses the forward procedure only. It runs the real installer, not a process double, but into a scratch home
under a `com.histmersion.test.*` label (the guards of `scripts/bundle/macos-rehearsal.py`), with the database a fresh
`*_test` restore on 55473. It measures what the owner will wait for in S3: the backup, its verification restore, the
correction, the first start's migrations at live volume, the checks. It also proves the steps that only the installed
layout can: `--no-start` leaves the service unloaded, `--correct-spans` runs with the service's own settings and
environment (T7), the first start applies the migrations and refuses nothing, the old bundle stays at
`~/Applications/Histmersion.old` in the real layout (here: inside the scratch home). Uninstall and the removal of the
scratch home end it; the live install, LaunchAgent, config and data are checked unchanged (file listing and the
service's `launchctl print` before and after).

**S2b** is the owner's session (runbook §4). The current app runs as installed, unchanged (`http://127.0.0.1:8000`);
the candidate runs on a restored copy on its own ports (`http://localhost:18800`, T3's "session" profile: automation
paused, as in the S1 profile otherwise). The copy shows the data as of the backup's time, not the live moment. The
owner works through both in two tabs and says what is missing, wrong or worse. The coordinator writes each remark as
an issue (label `cut-over`, "before" or "after"). A remark about looks or layout is weighed against roadmap "What
parity means" (UX work carried over, not pixels). A repeat session after fixes uses a fresh restore only if the data
changed meaningfully; otherwise the same copy is restarted with the new candidate.

## 5. S3 and S4 — cut-over and fix-forward

The commands are the runbook's (§5, §6). The plan's rules:

- The session starts only with S2's record and S2b's go, on the candidate digest they used. Automation is drained on
  the old app first, so no run is mid-step when it stops; the new app resumes from that state (the continuation
  check's subject).
- The pre-cut-over backup is the safety net. It is taken after the drain, its SHA-256 recorded, copied off the
  machine, and verified by restoring it into a `*_test` database and running the data check there (this replaces the
  previous plan's read-only check on the live database: the same data, no new binary touching live).
- Before the new app's first start, switching back is reinstalling the old bundle (the corrected spans are years the
  old app reads; nothing else changed). After the first start (V117+ applied), there is no switching back: problems
  are fixed forward. The last resort, a restore of the pre-cut-over backup into the old app in a **fresh** database,
  loses everything written since and is the owner's decision alone (runbook §6.4).
- `master` is tagged (signed, annotated) at the commit the old installed app was built from, at the session, so "how
  did the current app do it" stays one `git show <tag>:<path>` away after the promotion.
- S4 has no window to close and no monitoring of the old app; it is the routine of runbook §6 until its done
  criterion. Migrations V118+ may ship in a fix; each is rehearsed on a restored copy with the data check first.

## 6. S5 — oracle retirement and the promotion

The retirement follows #626 and the S0 inventory: [oracle-inventory.tsv](oracle-inventory.tsv), regenerated and
checked by `python3 tools/refactor/OracleRetirement.py --write` / without `--write`;
[oracle-coverage.json](oracle-coverage.json) for case-level certifications. Each replay is retired once named law,
property or contract tests catch what it caught, shown by a mutation of the guarded code that a new test fails on;
the lane's running record is `oracle-retirement.md` (branch `oracle-retire`, not yet on `next`). Useful synthetic
inputs move out of `oracle/` paths; frozen master answers, capture tools and patches (`scripts/dev/*-oracle-*`,
`*read-equivalence*`, `write-equivalence/`, `media-restored-*`, `catalogue-copy-equivalence.py`, the M10 frozen
traffic, the M12 rollback runner) and the ledgers' replay bookkeeping go. Contract snapshots generated from the
current registry stay as functional checks of the current release. Done: the inventory lists no master-answer
reader, no test reads a recorded master answer, uncached tests pass.

The **promotion** (runbook §7) is S5's last step: the CI rename and workflow changes land on `next` first, as an
enforcement change in its own pull request; then the owner promotes `next`'s tree to `master` in one signed snapshot
commit (the flow of [integrity](../m0/integrity.md), "The owner's flow for a batch into `master`"), and applies the
`master` ruleset. `next` stays the integration branch afterwards (integrity.md's model: lanes merge into `next`,
the owner promotes batches); see open question 3.

## 7. S6 — docs

Only after all code work, S5 included. Every user-guide page, welcome tour and plain-language feature page is read
against the released app; screenshots are retaken from it (M11 S9's entry point); the CLI, REST and configuration
references are regenerated with M11 S8's generators (`just cli-docs`, `just api-docs`) and checked against the
released build's own help, OpenAPI and `reference.conf`; `just docs-build` passes strict. A successful site build alone
is not "refreshed".

## 8. Tooling still to build

The list, with each tool's owning slice, is the [runbook's §9](runbook.md#9-tooling-still-to-build).

## 9. Decisions and defaults (2026-12-22)

Owner's decisions:

- **In-flight runs:** the cut-over waits until every run in flight in the live data has its workflow and version
  registered on next, so all of them resume (S1 checks it; no run is failed for a changed workflow).
- **The owner's plugins** (`oabooks` 0.2.2, `scadu` 0.2.1): a lane ports both to next's `plugin-api` in their own
  repositories, the owner reviews and publishes them, and the candidate is **relinked natively** with them.
- **The off-machine backup:** the verified pre-cut-over `pg_dump` and the file stores' manifest go to the owner's
  Nextcloud folder, kept three months after the cut-over.
- **The MCP redesign** (`../design/mcp-redesign.md`) comes after the cut-over; the cut-over uses next's generated
  tools and rewrites the workspace's skills for them.

Coordinator's defaults, unless the owner says otherwise:

- **Disk:** restored copies need about 40 GiB free; the lanes free their own scratch first, and a restore waits
  until the space is there (the long-lived caches — Coursier, JetBrains, the app's basemap — are the owner's to clear).
- **After the promotion `next` stays the integration branch** (lanes into `next`, the owner batches into `master`).
- **The macOS candidate** is a CI artifact: next's bundle job runs on demand and on `v*` tags with a macos-arm64
  runner.
- **Budgets** are absolute (the interactive budgets), not comparisons with master; a miss needs the owner's acceptance.
- **Paused one-piece jobs** (an OCR or import paused at shutdown) are resumed by next at start rather than failed as
  master did — research in flight continues.
- **Every table is fully decoded by next before the cut-over** (S11–S13 landed), so no unreadable value surfaces
  after it.
