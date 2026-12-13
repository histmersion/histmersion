# M8 acceptance skeleton (started 2026-12-13)

The M8 row of [the roadmap](../roadmap.md), split by [plan.md](plan.md). This records what data management has
proved on `next`, not an implementation acceptance. Audit base: `3e23bbf55a464d437abbd38139346c40257e6809`
(`next-base` and starting HEAD). Master inspected at `411ba5c21f77bb722d9e4423279904fb4d9ef256`; the answer
files below are byte-identical to oracle pin `4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21`.

Next already has credit/storage declarations, file storage reports, a store/cache registry and some domain oracle
fixtures. None proves global backup/restore, exchange/merge, mirror/seed, lint or planner verification. No M8
capture tool, dedicated data answer replay, planner proof or restored-copy M8 measurement was produced by this
planning change. No answer was re-recorded, enforcement changed or behavioral difference accepted. “Met” requires
the named proof on the landed head; local evidence retains revision/limitations. CI means required `next` checks.

## 1. Slice state

| slice | state | evidence required before met |
|---|---|---|
| **S0** fixtures and replay ledger | not started | unchanged answers and hash manifest, passing pinned-master original suites, request/process/file/SQL checkpoints and identities, executable complete dependency ledger |
| **S1** contribution protocol | existing store/cache foundation only | complete ownership/entry/stage/rank/cache/check/task/figure registration, typed owner dispatch, duplicate rejection and architecture checks; registry answers and explicit adapter ownership |
| **S2** backups | not started | pure and two-twin contracts; real pg_dump -Fc/download/SHA-256, retention and failure cases; backup section and matching archived contents |
| **S3** restore/maintenance | M1 database/gate prerequisites only | real restore equality; drain/fence/pool/lock/reconciliation tests, force/path/tool/failure refusals, real vacuum/reindex jobs and details |
| **S4** bundle container/export/verify/upload | not started | whole/since manifest/entry/blob equality; bounded-memory streaming; corruption/confinement/cleanup tests and export-action surface decision |
| **S5a** library contribution | M4 handoff; inspect landed services before use | actual Source/Finding/auxiliary/blob/rule/referrer projections and writes on both twins, library exchange sections assigned/executed |
| **S5b** catalogue contribution | copied data/exchange answers present | actual four kinds and auxiliary imports/rules, periods' M8 seam, all three plan rounds and final rows; no fixture-only write acceptance |
| **S5c** research contribution | copied exchange/lint answers present | actual Article/ArticleVersion/aliases/history/derived link adapters; M5 R17 integration and final rows on both twins |
| **S5d** media contribution | M7 S10 handoff planned | source-figure Asset/AssetLink/blob/rule adapters and exclusions; caption/name/hash/link conflicts, both plan rounds and incremental copy rows |
| **S5e** goals/worklists/identity | later engine work is no prerequisite for data preservation | existing Goal/QueueItem/aliases/tombstones and follow-up services, twin contracts and original reports/rows; no empty M9 placeholder |
| **S6** planner/proofs | not started | complete 24,602-line planner answer, production decision adapters, generated laws and valid cache-off Stainless rename/fold/determinism verdicts |
| **S7** sessions/resolutions/history | not started | session/plan/template/readback/list/show/ledger REST/MCP/CLI, stale/ambiguous/refused cases, deterministic queries and two-twin contracts |
| **S8** import/dry run | not started | every empty/incremental import result and final row, whole/since scopes, repeated import/dry-run/refusal/fault rollback on both twins and file stores |
| **S9** apply/jobs/lifecycle | not started | all apply/ledger/home rows and follow-ups, backup-first/hash check/replan zero, concurrency/restart tests, valid lifecycle proof, write equivalence |
| **S10** mirror/seed | owner note foundations only | byte-identical notes and full tree/figure/meta output; real supported seed/import round trips, confinement/mtime/force/alias pruning and file equivalence |
| **S11** lint/fixes | domain fixtures/test-side runners are partial proof boundaries | all 34 reports and eight safe-fix registrations through public runner, counters/final rows, WhenNamed/stale/idempotence/bounded-loop cases and combined dispatch |
| **S12** diagnostics/counts/storage | existing credit/storage/file-report foundation only | actual owner counts/physical sizes, complete storage report/data-tree, cache expiry/restore invalidation, budgets and two-twin cases |
| **S13** complete equivalence | not run | all oracle steps, read/write/file comparisons, both backup/bundle cross-read directions, cache-off proofs, live-density budgets, native/architecture/required CI |

No dedicated M8 roadmap acceptance is established by this planning commit. Dependencies remain named in plan §2
and [M4](../m4/acceptance.md), [M5](../m5/acceptance.md), [M6](../m6/acceptance.md),
[M7](../m7/acceptance.md); their fixture/projection evidence cannot stand in for M8 production execution.

## 2. Oracle inventory and evidence ledger

Hashes/line counts were read from git objects, not a new scenario run. Paths in the first table are under
master's `modules/server/src/test/resources/oracle/`. **Absent** means no file at that path on next's audit base;
**same** means identical bytes, not a passing replay.

| answer | lines | SHA-256 | next |
|---|---:|---|---|
| `data/backup.txt` | 55 | `02c49e16eb85728ba67057a8e317e51b64223a5ef6b3b8fa4019b3dcdd8618d8` | absent |
| `data/bundle.txt` | 423 | `b40b620e3eb30fdaf4cb51584cb48193b7223b0d307d09921aff45722c0aa9f5` | absent |
| `data/import.txt` | 320 | `042bca55c5bda539ca3740ba2cd4d3f63e2e47cdbc78e2dce39dc02f6f8dbb66` | absent |
| `data/merge.txt` | 1,187 | `71484e6ca2b64fa4a0a2a2a8c1d4d6805519d63f6faeb6c768ebdf33e2ff46c0` | absent |
| `data/lint.txt` | 347 | `3d7d322fec7eecd2582cc7677632db1549a90f9b030429df963bdf3c8b191f17` | absent |
| `data/notes.txt` | 196 | `46575d057d6812e9a11521d9bee6b91050e0ad7c49d3bdcdd7d749117fce5d24` | absent |
| `data/storage.txt` | 277 | `61cf0a15b9a215ce97acbffbcab344632063bbe241b5886c5b89465d54b54ad9` | absent |
| `data-tree.txt` | 37 | `0a257035ca74ab32aebfffcdec6ff0741e034e9992c96f1dc7dfaf88132b292d` | absent |
| `alias-tables.txt` | 27 | `82627ac6dcb75388d835ce002f12aac42c1ab3a4b6a25e5a0f40c7b7b679bd9b` | absent |
| `job-kinds.txt` | 161 | `189334d2648ca010a0d1eca1e50a7376cf9bc113c026de640abd1d723aab61d5` | absent |
| `registries/data.txt` | 133 | `325485db3a6b474a455626e8a3bdbfd30b0603e57409c444235e22b196882faf` | absent |
| `library/exchange.txt` | 3,662 | `fe56a22d417b30ee61f55d00d188e62b1cd18e89223ee0b0cc959e78ac876df5` | absent |
| `research/exchange.txt` | 2,145 | `36994a9cc3e2dcd46cdfa9c0f3c4395462ca55e9b9b6a8800aa56fe7cb3e9085` | same |
| `catalogue/exchange.txt` | 4,542 | `52dd1b3a3a4798727e45898d27eb564880be001dd8033e8755a6383ea918ad13` | same |
| `catalogue/data.txt` | 567 | `14bbe15a30a038c62f59384e09be3a151657a00e5f51a247aceeddde33da10e4` | same |
| `media/exchange.txt` | 850 | `9a77ce6a21e006f972dae11aef5b7740512afa11a3617145cf4df0b1e9420229` | absent |

Master's separate `modules/core/src/test/resources/oracle/merge/plans.txt`: 24,602 lines,
SHA-256 `ace23cc188353ed5931cfc8bc2ed465d96e521fa993873832f2021e4c5d57ba4`, absent on next.
Supporting lint/note answers: next retains `library/lint.txt` in library-infra test resources, and
`research/{lint,links,articles}.txt`/catalogue answers under server resources. M7's `media/pictures.txt` and M4's
library exchange still need their unchanged master copies. Their milestone acceptance files pin supporting
answers; S0 checks those hashes too and does not create a second edited copy.

S0 turns the following ownership outline into an executable per-step ledger. Every unexecuted M8 step begins
`notYet`; fixture restoration or an owner's local projection test is not `same` for global operations.

| answer sections / stable heading families | owner and evidence boundary |
|---|---|
| data bundle: `work, whole`; `work, since the shared history`, every manifest/entity/auxiliary/blob entry | S4/S5/S13; same scope, clocks, hashes and bytes, no inference from record-kind counts |
| data import: `the result`; `the rows` | S8; actual writes to empty copy, all tables and files, repeated import and dry-run separately |
| data merge: `the session`; `the plan`; `the resolution file and how it reads back` | S6/S7; original resolution template's comment lines are payload, not additional scenario steps |
| data merge: `applied`; `merges`; `the merge`; `the ledger`; `home's rows` | S9; real backup/job/owner writes/follow-ups and post-apply replan, no final-state injection |
| data backup: `backups`; `restored`; `every row of the restored database is work's: true` | S2/S3; real tools, pruning and restored data; verify raw digest beyond normalized answer |
| data lint: `every rule`; `the safe fixes on a copy` | S11, all owners; compare original report plus supplementary post-fix rows/guard tests |
| data notes: four source and two article note bodies | S10; byte equality through single owner renderers, plus full file-tree/seed evidence absent from this answer |
| data storage: counts, jobs, storage | S12; real registered figures plus budgets, sizes, nested-store/volume coverage and cache behavior |
| library exchange: `lib, crafted`; `home and inc imported lib`; `both went on`; whole/since bundle; empty whole import; part imported into inc | M4 setup/S5a/S4/S8; actual source/finding/referrer writes and complete row/blob projections |
| library exchange: first plan; plan every issue answered; resolution file; file read back; applied; merges; merge; ledger; home's rows | S6/S7/S9; DOI/fingerprint/collision/rename/fold conflicts and actual final state |
| research exchange: crafted; home/inc imported; both went on; whole/since; whole into empty; part into inc | M5 R17 and M4 source setup/S5c/S4/S8; real history and derived links |
| research exchange: first plan; every issue answered; applied; merges; merge; ledger; home's rows; lib's rows | S6/S7/S9; three-way text/history/aliases and unchanged exporting side |
| catalogue data: lint; bundle catalogue entries; empty import; next bundle's merge plan | S5b/S11/S4/S8/S6; actual catalogue contributions |
| catalogue exchange: both sides' changes; catalogue entries; plan rounds **1, 2, 3**; applied; merges; merge; ledger; home's rows; since-history import into copy; copy's rows | M6 setup/S5b/S4/S6/S7/S8/S9; all three rounds remain visible until executed |
| media exchange: shared entries; empty import; its rows; both sides' changes; later entries; plan rounds **1, 2**; applied; ledger; home's rows; since-history import into copy; copy's rows | M7 S10/S5d/S4/S6/S7/S8/S9; full sequence includes actual figures, bytes and semantic links |
| merge plans: every fixture scenario, issue/default/conditional decision, localized row and apply projection | S6; complete original MergePlanOracleSuite, no invented reduced fixture count or normalization of arbitrary arrays |
| registries/data; alias-tables; job-kinds; data-tree | S1 plus S2/S3/S5/S9/S10/S12/S13; inspect all rows, including util.log, unknown job kind, inactive/empty contributions and config/log/spool/basemap files |
| library/research lint, catalogue lint and pictures media-licence; research links' mirror bodies | S11/S10; close test-side global runner and mirror boundaries, preserve owning milestone evidence |

Supporting captures require passing original master comparisons with updates disabled, generated SQL/bytea and
file checkpoints, artifact/tool/patch hashes and fixture-only external effects. Normalized sizes, clocks and
digests do not prove corruption detection, raw ordering, archive completeness or bounded streaming; record
those separate tests. Missing DB/tools must fail rather than reproduce master's skipped-suite behavior.

## 3. Contracts, grants, proofs and contribution gates

Each landed slice records PR/commit, exact commands, suite/case counts and failures. Every service contract runs
on Postgres `Implementation` and `InMemory` with populated owner fixtures and shared state. Supplement master's
empty/minimal twins with concurrent changes, alias/tombstone/creator preservation and rollback tests.

| gate | evidence to attach |
|---|---|
| ownership | all domain/util contributions and table sets; import stage/rank/auxiliary/blob completeness; no higher-domain import from util.data and no data-owned SQL against domain/identity/jobs/log tables |
| backup/restore | real -Fc archives and checksum/download; safe names/retention; force refusal; drain, fencing, pool eviction, schema/settings/read-only role, instance hold, cache/reconcile/resume and exact failure states |
| exchange | whole/incremental/scoped and repeated import, corrupt/missing/truncated/oversized entries, safe tar paths, blob deduplication, bounded memory, staged-file cleanup and no partial referenced files |
| planner | entire oracle and production verified call path; injective collision-free renames, acyclic/idempotent folds, deterministic plans/hashes and issue IDs, stale/conditional/remembered resolution handling |
| proof report | source/tool/compiler/solver pin, cache-off command, every VC/termination valid, no unknown/timeout/vacuity; generated laws on product bytecode and actual adapter/pipeline results |
| sessions/apply | revision/lost-race cases, expected hash recheck, backup before mutation, single admission, atomic owner/ledger/follow-up commit, session removal, no-op/replay and replan zero; failed/interrupted/restart lifecycle proof and tests |
| mirror/seed | actual source/article/figure/meta trees and hashes, frontmatter/legacy input parity, path/size/mtime/force behavior; known alias pruning, partial export, queue prose; GOALS.md export-only |
| lint | exact 34 report names/order, 23 library + six research + four catalogue + one media; eight fix ranks, EveryFix versus WhenNamed; unknown/select semantics, counts/truncation/suggestions, stale guard, no-op and bounded progress |
| ordering | code-point text comparator and COLLATE C, unique keys/null placement, Unicode/tied-rank/tied-clock tests, repeated/permuted construction, stable nested arrays and hashes on both twins |
| operations | REST/OpenAPI/MCP/CLI/settings/permission snapshots; human-only restore/apply, gated reads/writes, binary/file/template/confirmation/JSON/failure/polling behavior; export explicit action and no read-side housekeeping |
| diagnostics | exact owner figures/jobs counts, physical-stat owner port, storage nesting/volumes, partial/error budgets, TTL/background refresh and restore invalidation, prompt cached and uncached UI reads |
| build | affected compile/test and fresh architecture tests, compiler/canary/integrity checks, native CLI/server PG/archive/YAML/process smoke; format and docs build; no enforcement loosening |

Reference pages and generated records change with the implementing operation/setting. Record contract-snapshot
diffs separately from immutable answers. No fixture name, migration pin or live-data preservation obligation
is relaxed merely because no API compatibility programme is needed.

## 4. Restored-copy equivalence and budgets

**Not run.** This documentation change contacts no database or provider and restores no backup. Implementation
evidence must include the backup hash/date, master/next revisions, schema/tool/runtime/machine versions, actual
table/blob/file counts, anonymisation and isolated port-55473 `_test` targets. Reject any other database target
before connecting; the live database is never a test target.

Record read operation/input coverage, scripted writes and per-table/file comparisons, normalization fields,
remaining differences and refused-write states. The scripts include whole/since export, imports/conflicts,
renames/folds/deletes/aliases, repeated apply, lint/fixes, mirror/seed, vacuum/reindex, backup/restore and fault
injection. Check identity and provenance separately where cross-run volatile fields were normalized.

| cross-read direction | state | required result |
|---|---|---|
| master's backup → next restore | not run | all retained rows/schema/bytea readable, log-row exclusion explicit, restore reconciliation correct |
| next's backup → master restore | not run | original app's reads/data check and table/bytea equality |
| master's whole/since bundle → next import | not run | same owner records/blobs/aliases/tombstones and derived data |
| next's whole/since bundle → master import | not run | original app imports and reads results without data loss |
| next-written database → master's reads/data check | not run | all written stored shapes and relationships readable during rollback window |
| notes/mirror round trips | not run | single source/article renderers preserve exported text and supported imports; full tree/figure/meta comparison |

Measure cold/warm p50/p95/max, query/sample counts, concurrency, response sizes and background contention for
admission/progress, sessions/history/ledger, About/storage and ordinary page reads. Interactive target: **≤100 ms**
at restored live density. Record planner/scan/export/import completion separately and measure peak memory for
streamed NDJSON/blobs. A passing small fixture, warmed cache or compile is not this evidence. List/fix misses,
then record cleanup of only the created scratch resources and the exact scope not exercised.

## 5. Owner questions and accepted differences

**Accepted M8 differences: none added.** Existing migration §6 decisions, including total ordering, gated
registry operations and export as an explicit action, require concrete surface proposals/assertions in their
slices. D21's current YAML boundary remains in force. A changed oracle answer is never a decision mechanism.

**Open, not decided:** [issue #514](https://github.com/histmersion/histmersion/issues/514). Plan §7 records coded
shared database/bundle migrations versus separately versioned pure bundle upgrades, version mapping and complete
upgrade chains, golden old-bundle fixtures tested by later imports, completeness enforcement and cut-over/rollback
interaction. No alternative is selected and no migration chain is changed. After an owner decision, attach the
ADR/design update and concrete upgrade/fixture tests to its implementation slice; current parity work continues.

Implementation prerequisites needing evidence: real M4/M5/M6/M7 owner ports and contributions; minimal M8 goals/
queue/follow-up adapters; snapshot/streaming/staged-publication design under the transaction rule; maintenance
failure recovery; generic CLI file flows; and production planner/proof integration. Missing restored data or
tools blocks the corresponding acceptance, never authorises live tests. None blocks this planning-only change.

## 6. Planning-change verification (2026-12-13)

This change contains only `rewrite/m8/plan.md` and this file, in one signed commit titled
`Plan M8: data management`. `bash scripts/enforcement/format-check.sh` passed its unparseable-source canary and
the tracked-source check. `just -f docs/Justfile build` passed the strict Zensical build with “No issues found”.
The docs site excludes `rewrite/`; a separate check passed all 27 local Markdown link targets, and git whitespace
checking passed. No Scala compile/test, architecture,
native, proof or database run is claimed for a documentation-only change; their implementation gates remain
unproved above.
