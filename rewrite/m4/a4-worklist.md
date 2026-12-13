# M4 A4: acquire worklist status, 2026-12-13

Branch `m4-a4`, based on A2 commit `f1c9dbe54`. The requested implementation gaps are closed.
The acceptance evidence is [acceptance.md §6](acceptance.md#6-a4-acquire-worklist-and-candidates-2026-12-13).
Full research state, the four remaining replayable oracle blocks, scheduled/shared-allowance rechecks and
restart resumption are implemented. Strict equivalence still records the shared Kindlings `Problem.data`
limitation; it is not an exemption or a reason to change the 0.4.1 pin in this lane.

## Implemented

- Acquire-only worklist add, edit/done/reopen, remove, list and Markdown export. Other lists' ids remain absent.
- Legal recheck: dry run, forced single id, due ordering and caps, uncapped `all`, jobs and retained attempts.
  A held original closes immediately; fetched originals close only after successful conversion. Importing an
  original closes open items naming its DOI. The worker records the closing job.
  Scheduled manager passes honor the live interval and switches, persistent drain, UTC daily caps, watcher
  backlog reserve and autopilot share. Startup restores queued/running jobs from typed detail and skips
  attempts recorded since the original checkpoint; draining leaves the job resumable.
- Candidate sweep from goal queries, directly linked sources and articles' cited sources, with OpenAlex citing
  and first/last author watches. OpenAlex, Crossref, Europe PMC, arXiv and CORE read through scripted/HTTP ports.
  Candidates exclude held/queued DOIs and retractions, merge richer metadata and provenance, preserve decision
  state, and retain failed watches' watermarks. Dry runs store nothing. CORE shares the persisted host budget
  and reads its secret through the `oa-core` plugin credential.
- Complete research state combines approvals, acquisitions, tasks and paused runs on REST, MCP and CLI.
  Typed approval payloads, creators, automatic approval modes and paused-run causes are retained. Goal/kind
  filters precede totals; actor filtering follows totals. MCP `acquire_why` reads actual attempts.
- Postgres/InMemory ordering aligned with explicit total SQL order and collation-sensitive contract cases.
  Typed `JobDetail.recheck`, one registry entry per operation, and user-reference/migration updates.

## Recorded limitation

The final restored-copy comparison returns **`454 reads; 445 differences`**, exit 1. Full state now answers
200 with master's 760 items and totals (206 owner, 554 agents). All 454 reads, including every history and
full state, match after excluding only the shared wire `Problem.data` gap. That secondary check does not
change the strict failure. The complete result, hashes, restored tables, cleanup and checks are in acceptance.md §6.

The `Problem.data` gap is the already recorded Kindlings #415, with 0.4.1 pinned in
`project/enforcement/Versions.scala`. A dependency-pin change is outside the task's permitted enforcement edits.
No hand-written schema or suppression was introduced. The attempted wire defaults failed with
`[E-DEFAULT] RecheckJob has a default argument: a wire or stored record states every field` and were removed.
Every job now states its fields; G64's schema-requiredness difference is checked and recorded in migration.md §6.

The replay proves all 35 replayable blocks of the unchanged 38-block acquire oracle, including About's recheck
and upstream quotas, MCP queue listing and MCP sweep without a goal. Three goal writes remain synthetic master
prerequisites, not next endpoint proofs. Drain/restart and scheduled/shared-allowance tests pass offline.

## Commit grouping

| commit | files and purpose |
|---|---|
| `d375dae4e` — Add a syntax tool for the acquisition search port rename | `tools/refactor/RenameAcquisitionSearch.scala` and `tools/refactor/acquisition-search-fixture/{input,expected}.scala`; fixture and idempotence proof for the port name |
| `98b8cb1d4` — Add a syntax tool for the recheck job schema name | `tools/refactor/RenameJobRecheck.scala` and `tools/refactor/job-recheck-fixture/{input,expected}.scala`; owner/qualified-reference rename, leaving the domain planner and strings alone |
| `b1ffb1422` — Add legal rechecks and deterministic candidate sweeps | all A4 module changes: automation subject/goal reads; library acquisition, ingest, config, wire and surface code/tests; server composition, adapters, replay fixtures and contract tests; `util/jobs/wire` typed recheck detail; `util/settings/config/reference.conf`; `docs/user-guide/reference/{cli,mcp-tools,rest-api}.md`, `docs/research-new-source-search.md`, and `rewrite/migration.md` |
| `91cc459b0` — Record acquisition replay and restored-copy evidence | `rewrite/m4/{acceptance,a4-worklist}.md`, `scripts/dev/{acquire-read-equivalence.py,test_acquire_read_equivalence.py,acquire-oracle-prerequisites.py,write-equivalence.sh}`; strict private-data-free comparison and isolated prerequisite capture |
| `09de36a57` — Add a syntax tool for About inspection arguments | `tools/refactor/AddAboutInspections.scala` and its fixtures; explicit new inspection fields without changing unrelated constructors |
| `47714c9f4` — Add a syntax tool for recheck support fixtures | `tools/refactor/AddRecheckFixtures.scala` and its fixtures; explicit subject allowance fields and pending-job delegates |
| `00e82b2a3` — Format the About inspection refactor tool | formatter-only follow-up to the separate About syntax-tool commit |
| `4ca22f073` — Complete research state and resume legal rechecks | completion changes under `modules/automation`, `modules/library`, `modules/server`, `modules/util/{jobs,settings}`, fixture adaptations in research/basemap, and the three user-reference pages |
| Record completed A4 replay and recovery evidence | `rewrite/m4/{acceptance,a4-worklist}.md` and `rewrite/migration.md`; comparison results and the unchanged upstream limitation |

Every commit is local to `m4-a4`; none is pushed. Implementation and refactor commits carry OpenPGP signatures.
No WIP commit was present to replace. No enforcement or oracle answer file changed.
