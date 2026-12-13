# M4 A4: acquire worklist status, 2026-12-13

Branch `m4-a4`, based on A2 commit `f1c9dbe54`. **Not ready to enqueue.**
The acceptance evidence is [acceptance.md §6](acceptance.md#6-a4-acquire-worklist-and-candidates-2026-12-13).
The old draft's missing fetch host, manual recheck and candidate sweep are now implemented. Complete
research state and all oracle blocks are not proven, so this is not a completed A4 slice.

## Implemented

- Acquire-only worklist add, edit/done/reopen, remove, list and Markdown export. Other lists' ids remain absent.
- Manual legal recheck: dry run, forced single id, due ordering and caps, uncapped `all`, jobs and retained attempts.
  A held original closes immediately; fetched originals close only after successful conversion. Importing an
  original closes open items naming its DOI. The worker records the closing job.
- Candidate sweep from goal queries, directly linked sources and articles' cited sources, with OpenAlex citing
  and first/last author watches. OpenAlex, Crossref, Europe PMC, arXiv and CORE read through scripted/HTTP ports.
  Candidates exclude held/queued DOIs and retractions, merge richer metadata and provenance, preserve decision
  state, and retain failed watches' watermarks. Dry runs store nothing. CORE shares the persisted host budget
  and reads its secret through the `oa-core` plugin credential.
- Current-generation acquisition state/history, including corpus/original matching, on REST, MCP and CLI.
  `research_state` requires `kind=acquisition`. Unfiltered, decision, task and run requests answer 503
  `IncompleteState`; they cannot report a successful partial state. MCP `acquire_why` reads actual attempts.
- Postgres/InMemory ordering aligned with explicit total SQL order and collation-sensitive contract cases.
  Typed `JobDetail.recheck`, one registry entry per operation, and user-reference/migration updates.

## Acceptance still fails

The final restored-copy comparison returns **`454 reads; 445 differences`**, exit 1. Acquisition state and its
owner/agents filters match. All 450 histories match after excluding only the shared wire `Problem.data` gap,
but that secondary check does not change the strict failure. Full state remains 503 instead of master's 760
items, because decisions, tasks and paused runs are not connected. The complete result, hashes, restored tables,
database cleanup and test counts are in acceptance.md §6.

The `Problem.data` gap is the already recorded Kindlings #415, with 0.4.1 pinned in
`project/enforcement/Versions.scala`. A dependency-pin change is outside the task's permitted enforcement edits.
No hand-written schema or suppression was introduced. The attempted wire defaults failed with
`[E-DEFAULT] RecheckJob has a default argument: a wire or stored record states every field` and were removed.
Every job now states its fields; G64's schema-requiredness difference is checked and recorded in migration.md §6.

The replay proves 31 blocks of the unchanged 38-block acquire oracle. Three goal writes are synthetic master
prerequisites, not next endpoint proofs. Four blocks remain unproven: About's recheck and upstream-quota parts,
MCP queue listing, and MCP sweep without a goal. Manual-job restart resumption, scheduled manager passes and
the shared autopilot allowance are absent. These are acceptance gaps, not intended differences or exemptions.

## Commit grouping

| commit | files and purpose |
|---|---|
| `d375dae4e` — Add a syntax tool for the acquisition search port rename | `tools/refactor/RenameAcquisitionSearch.scala` and `tools/refactor/acquisition-search-fixture/{input,expected}.scala`; fixture and idempotence proof for the port name |
| `98b8cb1d4` — Add a syntax tool for the recheck job schema name | `tools/refactor/RenameJobRecheck.scala` and `tools/refactor/job-recheck-fixture/{input,expected}.scala`; owner/qualified-reference rename, leaving the domain planner and strings alone |
| `b1ffb1422` — Add legal rechecks and deterministic candidate sweeps | all A4 module changes: automation subject/goal reads; library acquisition, ingest, config, wire and surface code/tests; server composition, adapters, replay fixtures and contract tests; `util/jobs/wire` typed recheck detail; `util/settings/config/reference.conf`; `docs/user-guide/reference/{cli,mcp-tools,rest-api}.md`, `docs/research-new-source-search.md`, and `rewrite/migration.md` |
| Record acquisition replay and restored-copy evidence | `rewrite/m4/{acceptance,a4-worklist}.md`, `scripts/dev/{acquire-read-equivalence.py,test_acquire_read_equivalence.py,acquire-oracle-prerequisites.py,write-equivalence.sh}`; strict private-data-free comparison and isolated prerequisite capture |

Every commit is local to `m4-a4`; none is pushed. The three implementation/tool commits carry OpenPGP
signatures. No WIP commit was present to replace. No enforcement or oracle answer file changed.
