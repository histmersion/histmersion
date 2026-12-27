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
| **S0** fixtures and replay ledger | compact scenario replay inputs implemented; local validation below; CI not run | 22 immutable answers, 1,894 ledger sections, nine original master tests, 763 paired requests/responses, six small base inputs and 24 final-state digests; §7.1 supersedes checkpoint storage in §7 |
| **S1** contribution protocol | **met** (§74, 2026-12-26); implemented for the clarified mandatory-binding/dispatch scope; local checks §10; landed with CI | complete ownership/entry/stage/rank/cache/check/task/figure registration, typed owner dispatch, duplicate rejection and architecture checks; registry answers and explicit adapter ownership; concrete owner behaviours remain in S5, S10 and S11 |
| **S2** backups | implemented with production/reload composition and CLI following/downloads; local gates §14; CI not run | pure and two-twin contracts; real pg_dump -Fc/download/SHA-256, retention and failure cases; unchanged backup answer section; restored-copy data proof §14 |
| **S3** restore/maintenance | **met** (§74, 2026-12-26; gap closed 2026-12-27): lifecycle, refusals, vacuum and reindex held by contracts; a master-schema (V116) archive restores and migrates to the head with every row and sequence kept (`StoredRestoreSuite`) | real restore equality; drain/fence/pool/lock/reconciliation tests, force/path/tool/failure refusals, real vacuum/reindex jobs and details |
| **S4** bundle container/export/verify/upload | **met + budget re-run** (§74, 2026-12-26): the nonempty owner replay is dropped (exact equality); bounded memory, corruption, confinement and cleanup held by tests; the peak memory of an export at density is measured in M12 S1 | whole/since manifest/entry/blob equality; bounded-memory streaming; corruption/confinement/cleanup tests and export-action surface decision |
| **S5a** library contribution | owner export and decision scope audited in §32; registered canonical exports, compact whole/since equality and populated evidence handoff on both twins | S6/S8/S9 retain import-dependent home mutations, planning, apply and final-row execution; no complete exchange-scenario acceptance |
| **S5b** catalogue contribution | **met** (§74, 2026-12-26): planning, import and apply now executed and held by tests (§62, §73, oracle-retirement §2.51–§2.52); registered four-kind and seven-auxiliary contribution; §34 | S6/S7 execute all three planning rounds; S8/S9 imports/apply/ledger/final rows remain pending |
| **S5c** research contribution | registered article/version/alias owner adapter, retained history, pure decisions and shared twin replay; §36 | S6/S8/S9 retain import/plan/apply/ledger/final-state execution; no complete exchange-scenario acceptance |
| **S5d** media contribution | registered detached owner planning, metadata and original-byte adapters; shared twin projection/fold contracts and both native plan rounds; §39 | S7 retains sessions; S8/S9 retain import/apply/ledger and incremental final-row execution; no complete exchange-scenario acceptance |
| **S5e** goals/worklists/identity | registered owner services, carried projections, folds and merge follow-ups; shared contracts and unchanged data-answer comparisons; §35 | S6/S8/S9 retain global planning/import/apply/job orchestration; M9's engine is no prerequisite for these owner data paths |
| **S6** planner/proofs | implemented and locally verified; §37, media's native rounds in §39 and [cache-off report](s6-verification.md); CI not run | all 24,602 planner lines and all nine domain rounds pass locally |
| **S7** sessions/resolutions/history | implemented and rebased; local gates pass in §59; CI not run | session/plan/template/readback/list/show/ledger REST/MCP/CLI, stale/ambiguous/refused cases, deterministic queries and two-twin contracts |
| **S8** import/dry run | **met but one real gap** (§74, 2026-12-26): the 159 ledger sections are dropped (exact equality); dry run, refusals, rollback, repeat and whole-then-since held by tests; master's whole bundle at live density has not been imported | 159 S8 sections remain unproved, including separate empty/incremental scenarios and complete file/global-row acceptance; coordinator twins retain rollback and refusal contracts |
| **S9** apply/jobs/lifecycle | library, research, media and catalogue apply rounds delivered (§60–§62); the catalogue merge's anchor and tombstone effects applied, their exchange operations proved on both twins (§73); CI not run | all apply/ledger/home rows and follow-ups, backup-first/hash check/replan zero, concurrency/restart tests, valid lifecycle proof, write equivalence |
| **S10** mirror/seed | generic mirror placement/traversal, library/research render ports, `GET /api/mirror` + note, CLI `export <dir>` with alias pruning; `POST /api/seed` (corpus confinement, mtime skip, force, figures with their URLs and bytes, both twins) and CLI `seed <dir>` (host-side over the note imports, else the server); mirror→corpus→seed round trip on the crafted fixture gives byte-identical source notes (SHA-256 equal) and, after `edges resolve`, the same edges in both directions for every source and the same coverage for every article: a source note carries the outgoing edges no other field gives back in a `relations:` block, read back on import (migration §6, accepted, owner decision 2026-12-17; master's own seed dropped the `zqbeta2001_cove refutes zqalpha1990_tell` edge and the tell's three row-only edges); the two frozen exports of `zqalpha1990_tell` (REST and MCP) and `data/notes.txt:1` (`zzalpha2001_storm`) differ by that block only, intended and compared with it inserted; the other five steps of `data/notes.txt` replayed byte-identical (articles stored as master's fixture stored them, summary null); the three queue files are the registered `meta` mirror export (`meta/{ACQUIRE,TASKS,LOG}.md`) over automation's queue file render/parse, byte-identical to master's on master's ACQUIRE/LOG fixtures (TASKS with master's one added blank line), `GET /api/queue/{list}/export` and `POST /api/queue/{list}/import` (replace/merge) on both twins, CLI `export --meta-dir`/`--no-meta`, and `seed` with no folder as on master; no frozen answer covers the queue files; local checks only; `GOALS.md` (`/api/export/goals`), CLI `queue export/import <dir>` and `export --sources-dir`/`--articles-dir` not built | byte-identical notes and full tree/figure/meta output; real supported seed/import round trips, confinement/mtime/force/alias pruning and file equivalence |
| **S11** lint/fixes | global service, public REST/MCP/CLI operations and all 34 rules with all 8 fixes served (§63, §64); library and research lint answers replayed through the public endpoints, eight `library/lint.txt` sections credited; the Markdown checks (`POST /api/lint/markdown`, the tool's `text`/`field`) and the CLI's bounded loop with `--fix/--article/--source/--file` delivered (gaps-a, §73); `data/lint.txt` `every rule` credited by S13 (§65); CI not run | all 34 reports and eight safe-fix registrations through public runner, counters/final rows, WhenNamed/stale/idempotence/bounded-loop cases and combined dispatch |
| **S12** diagnostics/counts/storage | owner counts, physical sizes and the storage report served (S13 §65–§70); the report cached with expiry, refreshed by the background tick and dropped on restore, proved over the controllers (§73); **met + budget re-run** (§74, 2026-12-26): the interactive budgets are measured in M12 S1 | actual owner counts/physical sizes, complete storage report/data-tree, cache expiry/restore invalidation, budgets and two-twin cases |
| **S13** complete equivalence | started (§65–§70; 160/161 `job-kinds.txt` since §69; §70: both backup directions, the rollback step and the master → next bundle at restored live density, next → master bundle refused on its schema stamp): served-composition HTTP harness over the replayed work collection; registry/alias rows, `data/bundle.txt`, `data/lint.txt`, `alias-tables.txt` and 87/92 `data/import.txt`, 2/3 `data/backup.txt`, 151/161 `job-kinds.txt` credited, the rest explained or proposed §6 rows; `data/storage.txt` equal but for one proposed §6 row; `data-tree.txt`, the `@main` harness, MCP/CLI drives, backup/bundle cross-reading, read/write/file equivalence at restored density and performance not run | all oracle steps, read/write/file comparisons, both backup/bundle cross-read directions, cache-off proofs, live-density budgets, native/architecture/required CI |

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
| data notes: four source and two article note bodies | S10; five byte-equal and the storm note equal to master's with its `relations` block inserted (migration §6, owner decision 2026-12-17), all through the single owner renderers (the article steps over rows stored with master's null summary); file-tree/seed evidence in `NoteRoundTripSuite` and `AssetServiceContract`, not in this answer |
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
| master's whole/since bundle → next import | **met at fixture density** (§69): master's captured work bundles imported over HTTP into the production server give the same rows as next's own | same owner records/blobs/aliases/tombstones and derived data |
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

## 7. S0 local implementation evidence (2026-12-13)

The original raw-capture evidence below is historical. The owner's 2026-12-13 storage decision and the compact
replay implementation in §7.1 supersede its committed-checkpoint claims. The original answer bytes, comparison
reports and provenance pin are retained; none was re-recorded.

Code and fixture head: `68e273f3e8aaf6121bccedf86d1b4532fdec6b5c`. This is local implementation evidence,
not landed-head or CI acceptance. Nothing was pushed. S1 has not started at this point. No enforcement file,
applied migration, immutable answer or accepted behavior difference changed.

### Inventory and replay boundary

[`CopyM8Oracles.py`](../../tools/refactor/CopyM8Oracles.py) copies only git objects at
`4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21`, refuses an existing different file and checks the audit-base
fixtures before retaining them. It accounts for 22 answers, including the complete 24,602-line planner answer,
and retains seven existing library/research/catalogue fixtures in their original locations. The independent
answer-manifest SHA-256 is `dd9cc702f1d5512e515eaae1ae317b8f8511302157d67d1e1263f43822952ca6`.

The generated [ledger](../../modules/server/src/test/resources/oracle/m8/ledger.jsonl) has 1,894 entries.
Every dedicated data answer and all four domain exchange files include their actual headings, nested table and
archive sections, with slice, prerequisites and section hash. Catalogue retains three plan rounds; media retains
two; the planner retains all 16 scenarios and their projections. Resolution-template comments remain payload.
[Evidence links](../../modules/server/src/test/resources/oracle/m8/evidence.json) join each entry to its immutable
answer hash and, where captured, its original suite's generated checkpoint hashes. `fixture_scope` explicitly
distinguishes a suite's preconditions from an answer-only supporting fixture. Every next step remains `notYet`.
No restored precondition or copied final row earns write-execution credit. A claimed `same` replay must execute
its callback and reproduce the original section hash.

### Original comparisons and generated captures

[`m8-oracle-fixture.sh`](../../scripts/dev/m8-oracle-fixture.sh),
[`m8-oracle-capture.py`](../../scripts/dev/m8-oracle-capture.py),
[`InstrumentM8Capture.py`](../../tools/refactor/InstrumentM8Capture.py) and the generated
[patch](../../scripts/dev/m8-oracle-fixture.patch) are committed. The instrumenter checks exact pinned sites;
the patch adds observation without changing the original comparisons. Preflight rejects other hosts, ports,
database names, credentials/options, enabled oracle updates and missing client tools. Finalization rejects
absent, failed or skipped original comparison reports and changed answers.

The actual run used the detached pinned checkout `target/m8-instrumentation-check`, created by
`git worktree add --detach target/m8-instrumentation-check 4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21`,
with `git apply --check` followed by the committed patch. `server/Test/compile` passed there. The capture
used `HISTMERSION_UPDATE_ORACLE=0`, `PGUSER=histmersion`, the clone's pinned PostgreSQL tools through
`HISTMERSION_PG_BIN`/`HISTMERSION_PG_BIN_DIR`, and
`HISTMERSION_TEST_DB_URL=jdbc:postgresql://127.0.0.1:55473/histmersion_m8_capture_test`.
`HISTMERSION_M8_CAPTURE` selected the committed Python tool and `HISTMERSION_M8_CAPTURE_DIR` selected
`target/m8-captures`. The exact task argument to `sbt --server -batch` was:

```text
server/testOnly com.histmersion.server.DataOracleSuite com.histmersion.server.DataTreeOracleSuite; server/testOnly com.histmersion.server.LibraryOracleSuite -- *exchange*; server/testOnly com.histmersion.server.ResearchOracleSuite -- *exchange*; server/testOnly com.histmersion.server.CatalogueOracleSuite; server/testOnly com.histmersion.server.MediaOracleSuite -- *exchange*; core/testOnly com.histmersion.domain.MergePlanOracleSuite
```

All seven suites passed: Data 1, DataTree 1, Library 1, Research 1, Catalogue 3, Media 1 and MergePlan 1;
nine tests, zero failures/errors/skips, with original updates disabled. This includes the data backup/restore
row-equality assertion and every domain exchange comparison. The master test inputs and original normalization
remain authoritative; raw supporting captures retain the identities and bytes hidden by those normalizations.

The committed [capture provenance](../../modules/server/src/test/resources/oracle/m8/capture/provenance.json)
records 787 generated pre-request/final SQL checkpoints, 763 paired HTTP responses, identity maps, normalized
comparison projections and fixture file trees. Twenty-four collection states have final checkpoints. The 2,724
artifacts include complete schema/triggers, row/bytea/sequence state, request method/path/query/body/headers,
binary response bytes, real archive bytes and files. PostgreSQL dump snapshots are generated in one consistent
dump, not hand-written desired state. The original fixture setup calls remain in the pinned scenario sources;
replaying those setup writes through next's owner services belongs to the named later slices.

Tool/runtime evidence: PostgreSQL client tools and the test cluster were 18.6; GraalVM Java was
`25.0.5.0.3`; pinned master compiled with Scala `3.10.1` and sbt `2.1.0`. Next used Scala `3.10.2-RC2`
and sbt `2.1.2`. HTTP servers used the original loopback/port-0 fixtures and offline upstreams. The live
database and ports 5432/55573 were not test targets.
The created `histmersion_m8_capture_test` base was dropped after recording evidence. Raw/normalized outputs
and the detached capture checkout remain under `target/` for review; no other lane's resources were removed.

### Portable supporting snapshots

[`NormalizeM8Capture.py`](../../tools/refactor/NormalizeM8Capture.py) binds only synthetic fixture roots read
from the helper's generated metadata. It preserves raw digests and rejects a binary rewrite. Ten raw response
bodies needed root binding. No ordinary payload arrays are sorted. The resulting artifacts contain no machine
path matches. [`CopyM8Capture.py`](../../tools/refactor/CopyM8Capture.py) verifies the complete artifact manifest,
refuses replacements and verifies that captured comparison projections equal the immutable answer bytes.

The final tracked-file gate initially rejected procedural comments inside generated SQL dollar bodies with
`[E-ASSETCOMMENT] a comment in a non-Scala file`. The fix removes comments only from executable SQL/PLpgSQL
function bodies, preserving quoted values and stored text. Three distinct bodies changed; their source and
normalized hashes are recorded. No scanner, exemption or migration pin changed. This is supporting-fixture
normalization, not a schema migration or a changed oracle answer.

The original raw provenance hash is `77aed1be67fd5f596639e2dfc09d7cbd8765443132c31e54f3142c96ab54b49c`.
Initial root binding produced `288e95e4e1fc85b3c592ec65e8b38bce2674a5b1642906c6d0253df7b785f720`;
procedural normalization retains that provenance and produces the final pinned
`351aa31e38699667e65f46f22d3f1fd9fd05c564803938905fe3f360ed67c0cc`. The provenance records each tool hash
and the prior normalization. The current reusable runner performs both normalizations in one pass; this local
run performed them as two recorded stages.

[`m8-sql-normalization.py`](../../scripts/dev/m8-sql-normalization.py) independently restored a populated work
checkpoint before and after the procedural normalization into `histmersion_m8_raw_fixture_test` and
`histmersion_m8_clean_fixture_test`, both on port 55473. Both restores succeeded. Their complete 56,070-byte
data-only dumps, including bytea and identity values, were identical, SHA-256
`dbdfa923ff67701611ba3341a1589717079148727431354eb2e1c744bf8c31d0`.
The [proof](../../modules/server/src/test/resources/oracle/m8/sql-normalization-proof.json) records the two
checkpoint hashes and client versions. Both proof databases were dropped by the script. Data-only comparison
dumps emitted the expected circular-FK warnings for events/goals/periods; the restores used complete snapshots.

### Final next checks

The following exact task argument passed with `sbt --server -batch`, using the port-55473 `histmersion_test`
admin database, `HISTMERSION_TEST_CONVERTER=true` and the clone's converter directory through
`HISTMERSION_TEST_CONVERTER_DIR`. The lightweight converter dependencies were installed with
`uv sync --frozen --no-dev` in `converter`; this enabled the previously configured real-converter fixture.

```text
Test/compile; util-data-model/testOnly *; util-data-infra/testOnly *; util-data-wire/testOnly *; util-data-wire-js/testOnly *; util-data-surface/testOnly *; util-data-config/testOnly *; util-data-verified/testOnly *; architecture/testOnly *; server/testOnly *
```

Root `Test/compile`, including the existing asset-comment gate, passed. Util-data-model ran three cases;
wire and wire-js ran six each; the other listed util-data parts had no suites. Architecture ran 12 cases in
five suites. Server ran 716 cases in 76 suites, including the real converter and the 12 new M8 integrity/replay
cases: zero failures, errors or skips, no cached test results. The M8 suites verify all artifact hashes and
links, final-state coverage, unchanged answers, the independent restore proof and backup digests beyond the
original `DIGEST` normalization.

`bash scripts/enforcement/format-check.sh` passed its negative canary and tracked-source check. The four new
Scala sources passed `ImportConventions.scala --check` with zero package/import changes required.
`python3 -m unittest discover -s tools/refactor/tests -p 'test_*m8*.py'` passed 19 cases;
`python3 -m unittest discover -s scripts/dev/tests -p 'test_*oracle_capture.py'` passed 14.

### 7.1 Compact replay inputs (owner decision, 2026-12-13)

S0's local history is rewritten from `next-base`; no full checkpoint or generated archive is in the replacement
commits. The 22 master answer files, `answers.json`, ledger sections and comparison bytes are unchanged.
`CompactM8Capture.py` verifies the original content-addressed capture before retaining 763 ordered requests and
paired responses, six base-input documents (one per suite scenario), identity maps and 24 final-state summaries.
Each base contains only initial data rows and small file inputs; schema/triggers come from next's migrations.
Archives and log files produced by earlier steps are rebuild references. Final tables retain row counts,
SHA-256 over sorted insert representations and a compact per-row digest, including stored text and bytea.
No later database state is a replay input. The original source-provenance hash remains
`351aa31e38699667e65f46f22d3f1fd9fd05c564803938905fe3f360ed67c0cc`.

The compact capture is **2,874,445 bytes**. The entire `oracle/m8` directory is **3,643,338 bytes**; all oracle
files added by S0, including the unchanged master answer files outside that directory, total **4,904,757 bytes**
(4.68 MiB). Files already present at `next-base` are not counted again. `CopyM8Capture.py` now publishes only
this compact representation. Full capture/normalization outputs inside the checkout are rejected outside
`target/`, including attempts to write into committed oracle resources. The original capture tooling and
normalization proof remain available; the tests do not invoke master or regenerate its answers.

`DataReplay` opens fresh migrated scratch databases, validates port 55473 and `_test` names before connection,
and supplies the entire earlier request prefix to the scenario's next composition. Export/import dependencies
consume the earlier **next** response. Direct setup inputs from master's `editBoth`, crafted lint corruption,
catalogue divergence and media fixture setup are explicit, source-labelled actions; the replay requires their
dispatch callback. Implementing owner behaviour still belongs to the slices assigned in the unchanged ledger.
No capture-integrity check grants those operations execution credit.

`DataReplaySuite` exercises catalogue's seed/import prefix through next's HTTP composition and PostgreSQL
repositories, rebuilding twice from a fresh database and comparing each answer with the original capture.
Its negative case omits the seed and proves the import answer differs because the presets are absent. Safety
and missing-scenario/step checks fail before replay. `DataCaptureOracleSuite` verifies every retained hash,
the size budget, request/response coverage, final summaries, original comparison projections and ledger links.
The remaining M8 operations retain `notYet`; this work changes replay storage and reconstruction, not their
implementation status.

Owner scope clarification: S1 establishes mandatory owner bindings and the dispatch protocol. Concrete owner
behaviours remain in S5, S10 and S11. Instantiating every concrete adapter is not an S1 acceptance requirement.

S0 validation: `server/Test/compile` passed. Fresh `server/testOnly *DataOracleSuite *DataCaptureOracleSuite
*DataReplaySuite` passed all three suites and 16 cases. The compactor reproduces the committed compact bytes
from the original capture with `--check`; all 24 M8 tooling tests and 15 capture-tool tests pass.
`CopyM8Oracles.py --check` verifies all 22 immutable answers. The format script passes its negative canary and
tracked-source check. The package/import audit covers the five new Scala sources. The full S1 checks are
recorded after rebasing S1 onto these replacement S0 commits.
Both copy tools' `--check` modes and git whitespace checking passed. Required CI, native M8 smoke, production
data operations, restored-live-density measurements and the later slices' contracts/proofs remain unclaimed.

## 8. S1 partial local implementation and stop (2026-12-13)

This section records the earlier stop. Section 9 resolves its fixture prerequisite, and the owner's scope
clarification in §7.1 and §10 supersedes the earlier requirement to instantiate all concrete adapters in S1.

S1 was branched from the completed S0 tip `6352e36a6a4a4c023f5c55d2c63887b9b930dfb0`.
Code head at the stop is `bc82849b22`; no enforcement file or immutable answer changed. This is **not S1
acceptance**. The brief explicitly requires stopping when an enforcement prerequisite is needed.

### Implemented and exercised scope

[`M8Contributions.py`](../../tools/refactor/M8Contributions.py) generates pure owner declarations from the
unchanged pinned registry answer. Its five tests cover owner order, secondary entries/ranks, lower-owner
composition placement, check/fix ordering, log exclusions, blob capabilities and refusal of an unknown registry
family. Its `--check` mode compares all eleven formatted outputs; explicit scalafmt stdout mode also checks
already-formatted short declarations.

`Composition.dataRegistry` aggregates eleven owners, 93 adopted tables, 26 carried entries and all twelve record
kinds. `DataContributionsSuite` compares the original owner/table/store/backup/entry/stage/rank/merge/mirror/cache/
task/check rows and both lint-order rows without changing the answer. It checks all five alias-table owners,
source body/original and asset blob declarations, the guarded source count, log row exclusions and figure nouns.
The schema check follows creates **and drops** in migration order; counting historical creates alone incorrectly
included the replaced `acquire_checks` table. Registry validation retains duplicate owner/store/cache rejection
and now rejects table/entry/record/rule/mirror/check/task/figure conflicts, foreign table references and invalid
import steps. The model tests exercise the owner/store/cache foundation, table/entry/check/task conflicts,
foreign references, missing/canonical record metadata and empty steps.

`OwnerPort` keeps snapshot, change and owner-state types through composition. `DataService` has a private
Postgres implementation over `Transactor` and a public memory twin over one immutable `DataState` atomic
reference. A successful memory batch publishes once; a failed batch does not publish. Reads require SettingsRead;
writes require SettingsWrite and Creator. The new read-only `Transactor.snapshot` uses repeatable read and
retains the no-nesting/read-versus-write capability distinction. Database tests confirm its actual isolation and
the pool's ordinary mode afterward.

The first real owner port is library reindex: owner-controlled row locks, detached source/body/scan/alias reads,
canonical alias dispatch and source-chunk writes. One three-case contract runs on both twins, seeded by actual
SourceService put/rename operations. It checks preservation of source rows, aliases, creator and scan data;
changed chunk output; refusal after an earlier database write with rollback; and stale inputs after an owning
service write. The memory fixture publishes owning-service changes into the same DataState.

These are protocol and registration foundations. They do not prove the full executable contribution bundle,
all-owner detached/write adapters, cross-owner trigger publication or the no-empty-adapter gate. The complete
alias/data-tree/job-kind ownership execution ledger and remaining S1 dispatch contracts are not established.
No ledger entry was promoted to `same` on the strength of metadata, and the original S1 requirements remain
unmet.

### Exact blocker and required prerequisite

`sbt --client "util-data-infra/testOnly *"` and root `sbt --client "Test/compile"` fail compiling the committed
[`CollationSuite.scala`](../../modules/util/data/infra/src/test/scala/com/histmersion/util/data/registry/CollationSuite.scala):

```text
[E008] value TestDatabase is not a member of com.histmersion.util.database
[E006] Not found: TestDatabase
(util-data-infra / Test / compileIncremental) Compilation failed
```

The test compares PostgreSQL `COLLATE "C"` with the memory code-point comparator for punctuation, case, accents,
BMP/private-use and supplementary Unicode under three input permutations. It has not executed. The pure memory
ordering case passes, which does not establish database parity.

[`PartExtras.scala`](../../project/enforcement/PartExtras.scala) registers the shared database test products and
target resource generator for existing database-owning parts, but has no `util-data-infra` entry. The concrete
prerequisite is an enforcement-only change adding this part's existing-standard fixture wiring:

```scala
case "util-data-infra" => TestDatabase.settings ++ TestDatabase.sharedWith("util-database-infra")
```

The task authorizes no enforcement edits, so none was made. No copied database fixture, ad-hoc test connection,
skipped contract, extra classpath injection or enforcement bypass was introduced. The lane needs this narrow
prerequisite authorized and implemented through the enforcement workflow before S1 resumes; no rule loosening or
new library is proposed. No external issue or comment was posted.

### Local commit boundaries

| commit | files and purpose |
|---|---|
| `f2ae1dfaef` — Generate typed contribution declarations from the master registry | `tools/refactor/M8Contributions.py` and its five-case test file; committed before outputs |
| `2443168c9d` — Extend the data registry across every master contribution | util-data pure protocol records and registry, six domain protocol declarations, data's own declaration, four lower-owner composition declarations, server aggregation/Composition and model/server registration suites |
| `7e936ba0bc` — Print unchanged declarations when checking contribution output | generator's explicit scalafmt stdout flag; all eleven outputs checked |
| `a426bff898` — Add repeatable-read transactions for detached snapshots | domain-kernel Transactor and its compile-time suite; util-database PostgresTransactor and DatabaseSuite |
| `10ed8a2dd4` — Coordinate typed owner snapshots and atomic data writes | util-data OwnerPort/DataService; library ReindexPort/ReindexLocks; shared server contract and two twin suite files |
| `bc82849b22` — Add the PostgreSQL contribution collation contract | failing util-data-infra ordering contract retained with its exact fixture-wiring blocker |

### Checks at the stop

Root `Test/compile` was run twice. The first run additionally found the kernel's compile-time transaction probe
needed the new abstract snapshot method; that probe was updated and exercised. The final root run fails only
`util-data-infra / Test / compileIncremental` with the two missing-TestDatabase errors above. The asset-comment
gate passes. `util-data-infra/testOnly *` fails at the same compilation boundary and executes no collation case.

The following available checks passed with `sbt --server -batch`, explicit
`HISTMERSION_TEST_DB_URL=jdbc:postgresql://127.0.0.1:55473/histmersion_test`,
`HISTMERSION_TEST_CONVERTER=true` and the clone's converter directory through
`HISTMERSION_TEST_CONVERTER_DIR`. This separate command excludes the already-failing util-data-infra task so
the other checks can execute; it does not replace the required root/infra gates.

```text
domain-kernel/testOnly *; util-database-infra/testOnly *; util-data-model/testOnly *; util-data-wire/testOnly *; util-data-wire-js/testOnly *; util-data-surface/testOnly *; util-data-config/testOnly *; util-data-verified/testOnly *; automation-model/testOnly *; catalogue-model/testOnly *; media-model/testOnly *; library-model/testOnly *; library-infra/testOnly *; research-model/testOnly *; personal-model/testOnly *; architecture/testOnly *; server/testOnly *
```

| part | suites | cases |
|---|---:|---:|
| domain-kernel | 7 | 30 |
| util-database-infra | 8 | 45 |
| util-data-model | 2 | 9 |
| util-data-wire / wire-js | 2 / 2 | 6 / 6 |
| automation-model | 1 | 1 |
| catalogue-model | 4 | 18 |
| library-model | 26 | 162 |
| library-infra | 35 | 299 |
| research-model | 13 | 94 |
| personal-model | 4 | 15 |
| architecture | 5 | 12 |
| server | 79 | 727 |

All 188 suites and 1,424 cases passed with zero failures, errors or skips and no cached test results. The listed
util-data surface/config/verified parts and media-model had no suites. The server run includes the real converter,
the S0 capture-integrity suites and both new data-service twins. These results establish neither S1 completion
nor the unexecuted PostgreSQL collation contract.

`bash scripts/enforcement/format-check.sh` passed its negative canary and all tracked sources.
`ImportConventions.scala --check` inspected all 39 changed/new Scala files with zero remaining changes, after its
existing mechanical rewrite corrected the three touched legacy transaction files. The generator's five tests,
all eleven generated-output checks, `CopyM8Oracles.py --check` and git whitespace checks pass. The strict docs
build reports no issues; all 21 local acceptance-file links resolve. No required CI or restored-live-density run
is claimed. Tests used only the isolated port-55473 test targets and their own scratch databases; the live
database and ports 5432/55573 were not touched. Nothing was pushed.

## 9. S1 resumed protocol checks (2026-12-13)

PR #523's single commit `7410806c56` was fetched from the owner's checkout and cherry-picked onto `m8-s1` as
`94e48dc587`. It adds the media/data infra test-database registrations in `PartExtras.scala`. No other enforcement
file or immutable capture changed. There was no WIP commit at the branch tip to replace.

The previously blocked PostgreSQL collation suite now compiles and executes. Its first run exposed a truncated
quoted SQL identifier (`COLLATE "C`), which is corrected. Both contracts use an ICU-collated database on the test
cluster: punctuation, case, accents, private-use and supplementary Unicode agree with the code-point comparator;
stage/rank precedence and the unique final entry-name key agree with `Registry.importSteps` under three input
orders. The live database is not a target.

[`OwnerComposition`](../../modules/server/src/main/scala/com/histmersion/server/data/OwnerComposition.scala)
defines eleven mandatory component positions in master's order and retains each component's snapshot/change/state
types. `OwnerPort.registered` refuses duplicate, unknown, missing and misordered owner identities, and both
`DataService` constructors require its checked result. The populated library contract runs on both twins and
checks the negative full-composition path with the real library port. Registry validation also rejects a
table-backed cache that claims another owner's table; tests cover the previously unexercised duplicate record,
merge-rule, mirror, figure and import-step cases.

This is a typed composition boundary. Library reindex remains the populated concrete owner port exercised here.
No empty adapter was supplied for another owner. Under the owner's 2026-12-13 clarification, mandatory owner
bindings and dispatch establish S1's scope; concrete owner behaviours and cross-owner integration remain with
S5, S10 and S11. These checks do not establish those later behaviours. No behaviour difference or new enforcement
exception was accepted.

[`M8Ownership.py`](../../tools/refactor/M8Ownership.py) and its five tests generate the supporting
[`ownership.jsonl`](../../modules/server/src/test/resources/oracle/m8/ownership.jsonl) index: every one of the 358
original lines in `registries/data.txt`, `alias-tables.txt`, `job-kinds.txt` and `data-tree.txt` has its original
line hash, owner, binding and available ownership check. Jobs storage belongs to util.jobs while the producer is
recorded separately. File ownership retains settings/log mechanisms and both library stores: acquisition scratch
is `Spool`, whereas master's `converter.spool-dir` is the persistent `IngestOriginals` store. It is not generic
temporary scratch. Unknown files/registrations and foreign alias tables fail generation. The four-case
`DataOwnershipSuite` verifies complete coverage/hashes and resolves table, record and store ownership against the
production registry. The index deliberately grants no operation replay credit, and S0's ledger remains unchanged.

### Commits and verification

| commit | files and purpose |
|---|---|
| `94e48dc587` — Give media and data infra their test databases | the authorized PR #523 prerequisite, only `project/enforcement/PartExtras.scala` |
| `3e00f82b7f` — Generate a line-by-line M8 ownership ledger | `tools/refactor/M8Ownership.py` and its five-case test, committed before generated output |
| `da0b2b21ca` — Reject foreign table caches and duplicate protocol declarations | util-data `Registry.scala` and `ProtocolSuite.scala` |
| `cc9f92eb9b` — Check contribution order against PostgreSQL C collation | util-data-infra `CollationSuite.scala` |
| `e6a1244cad` — Require complete typed owner registration for data services | util-data `OwnerPort.scala`/`DataService.scala`, server `OwnerComposition.scala`, and the three shared/twin data-service contract files |
| Record the M8 ownership evidence and resumed checks | generated `ownership.jsonl`, server `DataOwnershipSuite.scala` and this acceptance update |

The complete required task argument is:

```text
Test/compile; domain-kernel/testOnly *; util-database-infra/testOnly *; util-data-model/testOnly *; util-data-infra/testOnly *; util-data-wire/testOnly *; util-data-wire-js/testOnly *; util-data-surface/testOnly *; util-data-config/testOnly *; util-data-verified/testOnly *; automation-model/testOnly *; catalogue-model/testOnly *; media-model/testOnly *; library-model/testOnly *; library-infra/testOnly *; research-model/testOnly *; personal-model/testOnly *; architecture/testOnly *; server/testOnly *
```

It runs through `sbt --server -batch` so the database/converter environment reaches sbt:
`HISTMERSION_TEST_DB_URL=jdbc:postgresql://127.0.0.1:55473/histmersion_test`,
`HISTMERSION_TEST_CONVERTER=true`, and `HISTMERSION_TEST_CONVERTER_DIR` pointing to the checkout's converter.
The first complete run passed root `Test/compile` and 189 suites / 1,431 cases, without failures, skips or cached
test results. A subsequent root compile and focused protocol run passed the four additional ownership cases.
The final complete run passed root `Test/compile` and 190 suites / 1,435 cases: zero failures, errors, skips or
cached test results. Server ran 80 suites / 733 cases, including all four ownership cases, both populated data
twins and the real converter. The final format check passed both its negative canary and tracked-source check.

The ten generator tests, `M8Ownership.py --check`, all 22 immutable answers via `CopyM8Oracles.py --check`, and git
whitespace checking pass. `ImportConventions.scala --check` inspected all ten Scala files changed during this
resumption with zero package/import changes required. `scripts/enforcement/format-check.sh` passed its negative
canary and tracked-source check. The strict documentation build reported no issues. All new commits contain PGP
signatures. Local signature verification could not read the sandbox-protected GPG trust database
(`Operation not permitted`); the escalation request returned `approval request failed`. No oracle was re-recorded,
no external message was posted, and nothing was pushed.

## 10. Rebased compact S0 and preserved S1 validation (2026-12-13)

S0 now contains three signed commits above `next-base`: `a07ac0cf0c` (capture/compaction tools and their tests),
`a6f158b3ad` (small oracle inputs, immutable answers and server replay/integrity suites), and `9651b3a6ce`
(plan and acceptance). No replacement commit contains an M8 SQL checkpoint. S1's thirteen commits were rebased
onto that S0 tip, reaching code head `9efa592ccf`. Comparing its entire non-document diff with the original
S1 diff is byte-for-byte identical. The only conflicts were the acceptance table; both evidence sections survive.
The only enforcement diff remains PR #523's two test-database wiring lines in `PartExtras.scala`.

The owner clarified that S1's mandatory binding and dispatch protocol is its complete scope. Concrete owner
behaviours are assigned to S5, S10 and S11. No additional owner decision or enforcement prerequisite is pending
for this rework. Full M8 operation equivalence remains accounted for by its existing slice/ledger assignments.

On rebased S1, the exact task argument to `sbt --server -batch` was:

```text
Test/compile; util-data-model/testOnly *; util-data-infra/testOnly *; util-data-wire/testOnly *; util-data-wire-js/testOnly *; util-data-surface/testOnly *; util-data-config/testOnly *; util-data-verified/testOnly *; architecture/testOnly *; server/testOnly *
```

The environment supplied `HISTMERSION_TEST_DB_URL=jdbc:postgresql://127.0.0.1:55473/histmersion_test`,
`HISTMERSION_TEST_CONVERTER=true`, and the checkout's converter directory through
`HISTMERSION_TEST_CONVERTER_DIR`. Root `Test/compile` passed. All **93 suites / 775 cases** passed with zero
failures, errors, ignored/skipped cases or cached test results. Server contributed **81 suites / 737 cases**;
util-data contributed **7 suites / 26 cases**, including the PostgreSQL collation contract; architecture
contributed **5 suites / 12 cases**. The requested util-data surface/config/verified parts contain no suites.

The format script passed its negative canary and all tracked sources. All 34 M8 refactoring-tool tests and 15
capture-tool tests pass; both S1 generators' `--check` modes and all 22 immutable master answers pass.
The five new Scala sources pass the package/import audit. `just -f docs/Justfile build` passed in strict mode.
The compactor reproduces the committed bytes from the original capture without running master again.
Only port-55473 test databases and test fixture directories were used. Nothing was pushed.

S0 adds **4,904,757 oracle bytes** (4.68 MiB). S1 adds a **96,659-byte** ownership index, so its cumulative oracle
addition is **5,001,416 bytes** (4.77 MiB). The M8 directory itself occupies **3,739,997 bytes** on S1.

To measure new Git objects independently of the clone's old reflogs, `git rev-list --objects HEAD ^BASE` was
packed into an isolated repository under `target/`, then measured with `git count-objects -vH`. At the code
heads above, S0 adds 756 objects / **1.06 MiB** packed over `next-base`; S1 adds 346 objects / **122.64 KiB**
packed over S0; S1 cumulatively adds 1,102 objects / **1.15 MiB** packed over `next-base`. Each measurement has
zero loose objects, one pack, no garbage and no prune-packable objects. This evidence-only update is additional
documentation. The working clone still retains its original objects and reflogs; no pruning was performed.

## 11. S2 backend groundwork and binary-response stop (2026-12-13)

**S2 is not complete. S3 has not started.** This work adds independently exercised backup mechanisms and the
service backend; it does not accept either slice or change any S0 replay-ledger entry to `same`.

### Retained implementation

[`Backup`](../../modules/util/data/model/src/main/scala/com/histmersion/util/data/backup/Backup.scala) owns safe archive
names, UTC timestamps, numeric collision suffixes, retention and total listing order. Retention uses the timestamp,
numeric suffix and unique filename, including old numeric spellings and suffixes larger than an integer. A
nonpositive keep value retains every archive, matching master's effective behavior. The former `BackupShare` is
now `Backup.Share`; the fixture-tested namespace tool and the S1 contribution generator reproduce its references.

[`BackupService`](../../modules/util/data/model/src/main/scala/com/histmersion/util/data/backup/BackupService.scala)
has private `Implementation` and public `InMemory` twins. Admission is atomic, prepared work runs once, and status
distinguishes running, done and failed. Both twins execute the same archive contract over mounted temporary storage
and memory storage. The backend offers bounded download chunks, rather than loading an entire archive.

[`StoredArchives`](../../modules/util/data/infra/src/main/scala/com/histmersion/util/data/backup/StoredArchives.scala)
reserves a staging name, checks the custom-format signature, calculates size and SHA-256, publishes without
replacing a winning file, then prunes. Failed, malformed and timed-out dumps remove staging and preserve earlier
archives. Pruning problems are retained separately in the successful domain result; a published archive is not
reported as a failed dump because cleanup failed. Database tool targets belong to `util.database`; bounded
authenticated process execution belongs to `util.process`. Credentials are converted to process environment values
at the existing secret boundary and are not command arguments. No process or filesystem operation runs in a
database transaction.

[`BackupsConfig`](../../modules/util/data/config/src/main/scala/com/histmersion/config/data/BackupsConfig.scala)
decodes the existing six settings and converts them to a model settings record. Its tests retain master's timeout
minimum of one second and nonnegative request-wait/drain clamps. No default, environment key or settings snapshot
was changed. Production composition and reload wiring are still outstanding.

The shared test-database helper now rejects nonlocal hosts, every port except 55473, names without `_test`, and
query, fragment and user-info overrides before connecting. Its negative-target tests only parse strings; they do
not connect to the refused ports or hosts.

### Exact transport blocker and remaining scope

An attempted registry declaration of the binary download used a capture-tracked chunk source:

```scala
case object Download
    extends BackupOperations[Backup.File, Output.Parts^]
    with Requires[Permission.SettingsRead]
```

`sbt --server -batch 'util-data-surface/compile'` reached `util-data-wire / Compile / compileIncremental` and failed:

```text
Type variable O of trait BackupOperations cannot be instantiated to
com.histmersion.api.kernel.operation.Output.Parts^ since
that type captures the root capability `any`.
Recursion limit exceeded.
Maybe there is an illegal cyclic reference?
```

The existing catalogue carries one fixed, ordinary output type through wire descriptions, handlers and projections.
It cannot carry this root-capturing response. This is evidence that the scoped binary-response primitive is missing;
it is not evidence that capture checking should be relaxed. The attempted wire/surface declarations and transport
prototype were removed, leaving no unbound or buffered download endpoint in the product.

The recommended prerequisite is scoped binary-response interpretation at the registry/runtime boundary, keeping
wire records immutable and the source within its permitted lifetime. Any required architecture-edge change must
be reviewed as an enforcement-only prerequisite; this task authorizes no such edit. The owner needs to settle that
boundary before this transport design resumes. No suppression, untracked capability holder, whole-dump buffering,
special endpoint outside the registry, enforcement edit or oracle re-record was retained.

This stop follows [AGENTS.md](../../AGENTS.md): "When a rule blocks a design you believe is right, stop and ask the
owner" and "never route around it." The
[concurrency and resources skill](../../.agents/skills/concurrency-and-resources/SKILL.md) also requires:
"Resources are lent in brackets, never returned." A candidate prerequisite is a runtime-owned response bracket
and an `operations` → `util-runtime-model` dependency; that edge is absent from the current architecture table.
Its implementation and integrity impact need review before use. No rule relaxation is proposed or presumed.

A temporary standalone Scala 3.10.2-RC2 probe, with capture and separation checking enabled, independently reproduced
the first error with these declarations, without the backup implementation or any project plugin:

```scala
import scala.caps.SharedCapability

trait Parts extends SharedCapability
sealed trait Attempt[I, O]
case object Download extends Attempt[Unit, Parts^]
```

`scala-cli compile --server=false` refused it with `Type variable O of trait Attempt cannot be instantiated to
Parts^ since that type captures the root capability any`. The negative probe is not part of product sources or
an enforcement canary.

Outstanding S2 work is the background worker and request-wait integration, production configuration/composition,
REST/MCP/CLI projections and binary file workflow, permissions and generated surface snapshots, and compact-input
M8 operation replay. The real dump fixture is a newly migrated scratch schema, not the compact data scenario or a
restored copy at live density. `pg_restore -l` only inspects the archive directory. No database restore, restored
row comparison, maintenance fence, vacuum or reindex was run or accepted. Every S3 acceptance line remains open.

### Commit boundaries

| subject | files |
|---|---|
| `98f7992ef2` — Add the backup share namespace refactoring tool | `tools/refactor/NestBackupShare.scala` and its input/expected fixtures |
| `ff30cdbc85` — Generate backup shares in the backup namespace | `tools/refactor/M8Contributions.py` and its existing generator test |
| `87d1c040ab` — Report backup share namespace rewrites | the namespace tool's per-file reporting and formatting |
| `168d077003` — Add safe database-tool and archive storage mechanisms | `JdbcSource.scala`; util-database target/schema/settings and test-target checks; bounded util-process environment overload and test; util-storage reservations, chunk reads, digest and shared storage contract |
| `09bb3bf51c` — Add the backup service backend and shared contracts | util-data backup model/infra/config and tests; the namespace migration in contribution/registry/protocol sources, library `LibraryProtocol` and server `LogProtocol` |
| Record the S2 transport blocker and backend evidence | this acceptance update |

### Verification

At code head `09bb3bf51c`, the complete task argument was:

```text
scalafmtAll; Test/compile; util-data-model/testOnly *; util-data-infra/testOnly *; util-data-wire/testOnly *; util-data-wire-js/testOnly *; util-data-surface/testOnly *; util-data-config/testOnly *; util-data-verified/testOnly *; util-database-model/testOnly *; util-database-infra/testOnly *; util-database-config/testOnly *; util-process-model/testOnly *; util-process-launcher/testOnly *; util-process-infra/testOnly *; util-storage-infra/testOnly *; architecture/testOnly *; server/testOnly *
```

It ran through `sbt --server -batch` with
`HISTMERSION_TEST_DB_URL=jdbc:postgresql://127.0.0.1:55473/histmersion_test`,
`HISTMERSION_TEST_CONVERTER=true`, the clone-local converter directory supplied through
`HISTMERSION_TEST_CONVERTER_DIR`, and PostgreSQL client tools on `PATH`. No absolute machine path is retained here.
Root `Test/compile` passed. All data, database, process, storage and architecture tests passed. The first server
run passed 80 suites but failed `RealConverterDbSuite` at line 127 with
`Left(NonEmptyVector(Missing(Logs,converter.log)))`: this clone had no converter `.venv` and could not launch the
sidecar. `uv sync --frozen --no-dev --offline --project converter` installed its 33 locked core packages locally
from cache, without a lockfile change. A second `Test/compile; server/testOnly *` run passed root compilation and
all 81 server suites, including the real converter.

| part | suites | cases |
|---|---:|---:|
| util-data-model | 3 | 17 |
| util-data-infra | 3 | 10 |
| util-data-wire / wire-js | 2 / 2 | 6 / 6 |
| util-data-config | 1 | 1 |
| util-database-model | 2 | 9 |
| util-database-infra | 9 | 47 |
| util-database-config | 1 | 4 |
| util-process-infra | 3 | 18 |
| util-storage-infra | 4 | 55 |
| architecture | 5 | 12 |
| server | 81 | 737 |

Together the passing runs cover **116 suites / 922 cases**, with zero ignored/skipped cases or cached test results.
The requested data surface/verified and process model/launcher parts contain no suites. The backup-specific real
tool case checks `PGDMP`, exact size/digest, readable `pg_restore -l` output and retained log schemas with their
`TABLE DATA` entries excluded. The timeout case asserts the exact `ProcessProblem.TimedOut` outcome and unchanged
prior bytes. These are backend checks, not S2 oracle replay or S3 restore evidence.

`bash scripts/enforcement/format-check.sh` passed its negative canary and all tracked sources after formatting the
new tool. All 34 refactoring-tool tests pass, as do the namespace tool's fixture/idempotence check, all eleven
generated contribution comparisons, the 358-line ownership-index check and all 22 immutable master answers.
The final import audit inspected all 24 changed/new Scala sources with zero package/import changes required.
The existing import tool mechanically corrected the database helper, process suite and new process-test imports;
the namespace tool changed only its five declared reference sites. Git whitespace checking and the strict docs
build passed. No oracle or surface snapshot was re-recorded.

Metals 2 was attempted with Bloop and sbt BSP. Its generated `project/metals.sbt` was rejected with
`[E-GRAPH] project/metals.sbt: build definitions live in project/enforcement only`; import produced no usable build
targets. All generated `metals.sbt` helpers were removed. Compiler diagnostics above came from sbt. No enforcement
path changed relative to the starting S1 head, no external message was posted, and nothing was pushed.
A fresh `sbt --server -batch 'Test/compile'` after that cleanup also passed. All 31 local links in this ledger
resolve. The six local commits, including this evidence update, are signed.

All backup files used temporary directories. Database checks used only local port-55473 scratch databases ending
`_test`. The live database, the owner's backup directory and install were not targets. No slice completion is
claimed by these checks.

## 12. Runtime response bracket (2026-12-13)

The owner approved the response bracket proposed in §11. PR #527's one edge commit was fetched from
`enf-operations-runtime` and cherry-picked as `636c3a7829`. It gives operations access to util-runtime-model and
pins that dependency in OperationsEdgesSuite. No other enforcement change accompanies this step.

[`Response`](../../modules/util/runtime/model/src/main/scala/com/histmersion/util/runtime/Response.scala) lends a
capture-tracked writer; the producer cannot close it. The runtime closes it on completion, refusal, exception
and cancellation. Its lazy transport adapter holds at most the configured pipe plus a pending bounded chunk,
starts no producer before consumption, interrupts and joins the producer on cancellation, and refuses later
reads or writes. It checks the exact declared byte count, including empty bodies, and reports a short, oversized
or failed body as a stream failure rather than successful EOF. Both capture and separation checking remain on.
The transport borrows its owning Scope. Scope's private dispatcher uses Ox's InScopeRunner for callbacks from
Netty's threads and starts the producer as a supervised child; ending the scope also stops an unclosed producer.

[`Output`](../../modules/wire-kernel/src/main/scala/com/histmersion/api/kernel/operation/Output.scala) carries only
immutable download metadata. Mapping an output or adjoining fixed fields preserves its streaming description.
[`Registry`](../../modules/operations/src/main/scala/com/histmersion/operations/registry/Registry.scala) interprets
that description as a chunked body, with its content type and attachment disposition. The separately invoked
producer writes into the lent response; a source never becomes the operation's output type. Refusals before
streaming retain the ordinary JSON error response. OpenAPI describes the binary body. The transport fixture
declares REST and CLI, with the explicit reason that binary downloads use HTTP; it offers no MCP binary tool.
The backup operations and CLI file workflow are not registered by this primitive-only step.

ResponseSuite covers nine cases: bounded writes, closure on success/refusal/exception, refusal of later writes,
lazy/exact delivery, failed EOF, cancellation/backpressure/no later reads, cancellation before consumption, and
exact-size/empty-body handling, plus termination with the owning scope. StreamedResponseSuite checks real port-0
HTTP delivery, headers and framing,
JSON refusal before opening a source, client disconnect and producer failure aborting the body. The failure case
intentionally produces Netty's `Error when streaming HTTP response` diagnostic. OutputSuite's metadata case passes
on both JVM and Scala.js. No master answer or surface snapshot was re-recorded.

The complete gate command was:

```text
scalafmtAll; util-runtime-model/compile; operations/compile; Test/compile; util-runtime-model/testOnly *; util-runtime-infra/testOnly *; operations/testOnly *; util-data-model/testOnly *; util-data-infra/testOnly *; util-data-wire/testOnly *; util-data-wire-js/testOnly *; util-data-surface/testOnly *; util-data-config/testOnly *; util-data-verified/testOnly *; util-database-model/testOnly *; util-database-infra/testOnly *; util-database-config/testOnly *; util-process-model/testOnly *; util-process-launcher/testOnly *; util-process-infra/testOnly *; architecture/testOnly *; server/testOnly *
```

On the scoped implementation it passed root Test/compile and **126 suites / 946 cases**, zero
failed/ignored/cached suites. Tests ran through `sbt --server -batch`
with the test URL fixed to local port 55473 and `histmersion_test`, the converter enabled in this clone, and
PostgreSQL client tools on PATH. The runtime part was cleaned and recompiled after a stale compile result was
identified; fresh runtime tests passed. The full run includes 82 server suites / 741 cases.
`bash scripts/enforcement/format-check.sh` and the import audit passed. The import tool changed only the
package/import declarations in Handlers, Registry, Scope, Output and OutputSuite.
The strict documentation build passed with no issues.

The proposed coherent commit is `Lend streamed responses through a runtime-owned bracket`: runtime Response, Scope
and ResponseSuite; wire Output and OutputSuite; operations Handlers and Registry; server StreamedResponseSuite; and
this evidence update. This resolves the transport prerequisite in §11; it does not accept S2 or S3.

## 13. Backup operation work and macro prerequisite (2026-12-13)

The response bracket is committed as `25383ef794`; §12 records its full passing gates. The following S2 work is
uncommitted and is not slice acceptance. No backup operation is registered in production Composition yet, and
the generic CLI file/follow workflow, production settings graph, reference snapshots and compact-input backup
replay remain outstanding. S3 restore, maintenance and lossless restored-copy proof have not run.

`Backup.Activity` separates background admission/status from the archive service. `BackupJobs` serialises
admission, joins requests to an existing running backup and waits only for the configured request allowance.
It uses the runtime's one-completion `Signal` rather than exposing a Java future in data infrastructure.
Interruption records failure in both service and worker views; temporary file reservations remove the partial
archive. BackupJobsSuite's four cases pass on mounted and memory storage twins.

`LiveArchives` reads the current backup directory and tool/timeout settings for new work. A prepared backup and
an opened download keep their original archive view. List/download use an existing directory; listing an absent
directory returns an empty list without creating it. Explicit tool directories take precedence over the injected
search roots, and a missing executable refuses preparation before creating the backup directory. Process output
and stop-grace bounds are injected but not wired to production configuration yet. LiveArchivesSuite proves
read-side non-creation, missing-tool refusal and directory reload with an already opened download. It uses only
a temporary tree and the local port-55473 `util_database_m8_backup_reload_test` scratch database.

RunSuite proves duration-to-process-deadline conversion refuses zero/submillisecond/negative deadlines.
RootSuite proves blank versus specified directory selection. SignalSuite's two cases prove nonblocking pending
reads and first-completion persistence. These targeted runs passed with zero ignored or cached suites.

The draft wire catalogue declares create/status/list/download with settings-write/read permissions, immutable
download metadata and an explicit MCP exclusion for binary downloads. The surface streams through the runtime
writer and stops fetching chunks after a write refusal. It cannot compile its model-to-wire Info conversion:

```text
BackupControllers.scala:95:94
private def info(found: Backup.Info): WireBackup.Info = found.transformInto[WireBackup.Info]
Missing symbol position (defaulting to position 0): method _1
This is a compiler bug. Please report it.
No warnings can be incurred under -Werror
```

The same failure reproduces using Scala CLI, Chimney 2.1.2 and Scala 3.10.2-RC2 without the Histmersion compiler
plugin. A minimal pair of plain String/Long case classes also fails when the source class is compiled into a jar
in a prior invocation; compiling both classes together passes. Capture checking, separation checking,
`-Xcheck-macros`, explicit nulls, future source mode, `-Wall`, safe initialisation and `-Werror` remain enabled.
A macro diagnostic identifies the offending `_1` as `Flags.Method | Flags.Synthetic` on the compiled case class.

An isolated copy of Hearth 0.4.6 was built with `sortMethodsBy`'s declared-method branch changed from
`u.isDeclared` to `u.isDeclared && !u.isSynthetic`. Its documented natural-name branch then handles synthetic
methods without asking for missing source positions. Both the minimal two-compilation probe and the actual
backup model/wire conversion compile with that artifact and all the checking flags unchanged. This is diagnostic
evidence for an upstream fix, not a local replacement dependency: no product classpath, compiler option or
dependency pin was changed. The upstream method-ordering regressions and full upstream build remain required.
The draft issue, patch and probe logs are local build artifacts under `target/`; nothing was posted or published.

The owner has been asked directly for permission to submit that prepared upstream fix and import a released fix
in a separate enforcement-only dependency-pin commit. The task currently permits only #527's edge change under
enforcement, so no additional enforcement edit is made while that question is pending. No manual replacement
conversion, warning suppression, library override or changed oracle is retained.

Proposed commit boundaries once their required gates pass:

| subject | files |
|---|---|
| `Add scoped backup job execution` | runtime Signal/SignalSuite; data model Backup/BackupService; infra BackupJobs/BackupJobsSuite |
| `Resolve backup archives from live settings` | storage Root/RootSuite; process Run/RunSuite; data infra LiveArchives/LiveArchivesSuite |
| `Declare backup operations and streamed downloads` | wire Backup/BackupOperations/BackupSuite; surface BackupControllers and handlers/BackupHandlers; this ledger |

The import tool mechanically changed only Run and Root's package/import declarations. No master answer or
surface snapshot was re-recorded, no production configuration was loaded, and nothing was pushed.

### Verification of the draft

Root `Test/compile` was attempted after `scalafmtAll` with the safe test URL, converter fixture and PostgreSQL
client tools enabled. It failed at the exact Info conversion above; unrelated root projects continued compiling,
and the final task result remained failure. The gates ran through `sbt --server -batch` with the environment supplied.

The passing runs cover **50 suites / 219 cases**, zero failed/ignored/cached suites: util-runtime-model/infra,
operations, util-data-model/infra/wire/wire-js/config/verified, util-database-model/infra/config,
util-process-model/launcher/infra and architecture. Parts without suites were still requested. This includes
the real pg_dump/directory/digest and timeout checks, four worker twin cases, directory-reload case and the three
new backup wire cases on both JVM and Scala.js.

The requested `util-data-surface/testOnly *` stops at the macro warning, and the following `server/testOnly *`
does not execute. The earlier primitive-only commit's server coverage remains §12; it is not a passing server
gate for this uncommitted draft. Separate storage-model checks passed two suites / five cases.
`bash scripts/enforcement/format-check.sh` passed its negative canary and all tracked sources, and the strict docs
build passed with no issues. The complete commands and intermediate diagnostics remain local under `target/`.

## 14. Owner warning decision, completed S2 and S3 mechanisms (2026-12-14)

The owner's 2026-12-13 decision supersedes §13's upstream-release prerequisite. The missing synthetic symbol
position diagnostic is harmless and is suppressed locally. Enforcement branch `enf-wconf-position`, based on
`next-base`, contains one signed commit, `aa25547e1`, changing only `project/enforcement/Flags.scala`.
Its complete-message filter matches numbered tuple accessors, including the compiler-bug suffix when present.
Restricting it to `_1` exposed the same diagnostic for `_2`; the numeric suffix therefore covers that synthetic
accessor family. The message's colon uses the regex escape `\x3a`, avoiding `-Wconf`'s rule separator. All other
warnings remain fatal. No dependency, compiler plugin, architecture entry, canary or owner file changed.

There is no separately pinned flag snapshot: M-FLAGS checks the generated common definition at build load.
Accordingly no new test/canary was added for this flag. The isolated enforcement branch passed root
`Test/compile`, all five architecture suites, all four enforcement-canary suites (**153 cases**), all eight
build canaries and `scripts/enforcement/format-check.sh`. Its worktree is retained at
`.claude/worktrees/enf-wconf-position`; nothing was pushed. The identical flag change is `858a68d687` on `m8-s2`.

The three staged groups are committed as `16712565f5` (`Add scoped backup job execution`), `db714b6862`
(`Resolve backup archives from live settings`) and `c801e035b7` (`Declare backup operations and streamed downloads`).
Their file boundaries are the table in §13. All task commits contain signatures. Local cryptographic verification
could not access GPG's trust database (`Operation not permitted`); this did not prevent signing or the build gates.

### S2 production behavior

Production Composition now registers create/status/list/download, their permission requirements, CLI descriptors,
OpenAPI and MCP projections, and starts BackupJobs in its owning scope. Binary downloads retain their explicit MCP
exclusion. The settings graph reloads all six backup values and HTTP chunk bounds. Bundled defaults relocate the
default backup directory into the runtime data directory and use the bundled PostgreSQL tools when no tool
directory was specified; explicit directories remain effective. New work reads the current settings, while prepared
work and opened downloads retain their archive view. Completed backups retain every pruning problem at the wire
boundary and render those problems as warnings. BackupInfo/BackupStatus/BackupState have stable OpenAPI names.

The CLI follows the descriptor's status operation without resubmitting backup creation. The existing positive
`cli.follow-timeout-seconds` bounds following; polling uses five seconds, exponential backoff capped at thirty
seconds and at most five consecutive failed polls. A deadline exits unknown and names the status command.
`backup --download <directory>` preserves master's workflow; `--output <file>` and
`backups download <file> --output <local-file>` support explicit destinations. Downloads use bounded binary chunks,
preserve refusal outcomes, refuse an existing destination, and publish a reserved file only after complete delivery.

BackupOracleSuite runs three real custom-format dumps and pruning through the production settings/worker/controller
composition and reproduces the unchanged complete `# backups` section of `data/backup.txt`. Its additional checks
retain the actual PGDMP header, SHA-256, archive ordering and downloaded-byte digest. BackupWiringSuite exercises
reload, every pruning problem's mapping, registered surfaces and real port-0 HTTP binary delivery and headers.
The CLI cases cover binary bytes, following, transient retry, deadlines, replaced/failed jobs, the directory option,
partial cleanup and existing-file preservation. The immutable master answer and frozen master REST/MCP excerpts
were not re-recorded. The ordinary contract expectations now include backup tools, reader permissions and routes;
the frozen excerpt predates these data operations.

### S3 mechanism proof and acceptance boundary

StoredRestore preflights a confined custom archive, checks `pg_restore --list`, records its digest, rechecks that
digest before destructive execution, and refuses reuse of a prepared restore. Mounted and memory files share the
preflight/change/reuse/tool-failure contract. Database.Maintenance vacuums one registered, existing public table at a
time in autocommit, quotes the whole identifier and takes the write gate. Real tests prove successful ANALYZE/plain
vacuum, unregistered/absent refusals, refusal while quiescing and admission after reopening.

The real restore proof uses separate `util_database_m8_restore_source_test` and
`util_database_m8_restore_copy_test` databases. The migrated source contains a synthetic source with Unicode text
and author arrays, a binary/JSON/null/identity probe, the adopted schema's seeded rows and a structured-log event.
TestDatabase.contents compares every application table and sequence, excluding extension-owned tables and the
three declared structured-log tables. The restored copy is equal both before and after migration validation at
schema 116; each excluded log table is independently empty. No later captured state or final-state digest was
injected. This is a lossless synthetic-copy proof, not a live-density or complete M8 scenario replay.

S3's production restore orchestration and its lifecycle/surface acceptance remain the scope already specified by
[plan.md](plan.md): this mechanism proof does not establish worker fencing, pool/lock/reconciliation behavior or
the restore/vacuum/reindex workflows. No S3 completion, new behavior exception or milestone acceptance is claimed.

### Verification and commit boundaries

The final source tree passed root `Test/compile` and `testOnly *` for util-runtime-model/infra, operations, every
util-data part (wire on JVM and JS), util-database-model/infra/config, util-process-model/launcher/infra, cli,
architecture and server. Extra checks covered cli-kernel, wire-kernel on JVM/JS, util-storage-model and
util-settings-config. The run includes a targeted backup/MCP/OpenAPI pass followed by the complete gates:
**199 suite executions / 1,266 cases**, counting JVM/JS and the targeted rerun, zero failed/ignored/cached suites.
The complete server pass is **84 suites / 745 cases**. Formatting, written package/import auditing and the strict
documentation build passed. Earlier compile/fixture/contract failures were corrected; no test was skipped.

All sbt gates used the server with the test URL fixed to `127.0.0.1:55473/histmersion_test`, PostgreSQL client tools
on PATH and the existing converter test fixture enabled. All database fixtures were local `*_test` databases on
55473; all new archive/download files used temporary directories. The live database, other database ports, the
owner's backup folder and installed application were not test targets. CI and full S3 acceptance were not run.

| commit | subject | files in the coherent step |
|---|---|---|
| `15715c2656` | `Compose backup operations with reloadable production settings` | data config BackupsConfig/BackupsConfigSuite; server BackupWiring, Composition, ServerAnswers, histmersionServer, TestComposition, BackupOracleSuite, BackupWiringSuite, McpSuite, McpContractSuite and OpenApiContractSuite; BackupControllers; wire Backup/BackupSuite; Root/RootSuite import formatting |
| `fbcad7dad` | `Follow backup jobs and stream CLI downloads` | wire-kernel Projection; BackupOperations; cli-kernel FileAccess, FileProjection, Invocation, Shell, Transport, TransferProjection and TransportSuite; CLI CatalogueRendering, ProjectionFiles, histmersionCli and BackupCommandSuite; CliConfig/CliConfigSuite; backup how-to and CLI reference |
| `8153dadde` | `Prepare confined restores and prove lossless database copies` | data model Restore; infra StoredRestore/StoredRestoreSuite; database test helper TestDatabase.contents |
| `cfc07c157` | `Run registered vacuum tables outside transactions` | Database.Maintenance, DatabaseProblem, Schema.Table.vacuum; VacuumStatementSuite and DatabaseMaintenanceSuite |

No additional owner decision or enforcement change is requested by these completed steps. The existing M8 plan
and acceptance requirements remain in force.

## 15. S3 database admission and restored-pool prerequisites (2026-12-14)

This step extends the database mechanisms from §14; it does not complete S3 or S4. The maintenance service,
production worker lifecycle and public workflows still have the acceptance boundary stated in the plan.

Application reads, repeatable-read snapshots and dedicated read-only queries now take the same admission gate
as writes. An exclusive operation waits for all admitted work before fencing queued worker leases. A failed drain
retains the epoch; a completed drain retires it even if the exclusive work fails. Admission reopens in a `finally`
that also covers failure while waiting, including an overflowing deadline. Worker lease acquisition refuses while
the gate is closed. These leases are a database primitive; this step does not claim that production workers are
bound to them yet.

Database.exclusively lends a private-constructor Quiet capability. Database.restored requires that capability and
the existing held instance lock, evicts application connections, runs the adopted migration chain, reapplies
master's database settings, reprovisions the dedicated read-only role, evicts its connections and checks the lock.
Read-only relation discovery uses `COLLATE "C"` with column ordinal as the final key. A scratch ICU-collated database
tests punctuation, case, accents, private-use and supplementary Unicode table names, preserves column order, and
repeats the assertions after pool renewal. Query-role fixtures use separate temporary roles to avoid cross-suite
catalogue updates; their databases and roles are removed by their owning brackets.

The focused database checks cover stale leases, failed-drain epoch preservation, exception reopening, refusal of
application/read-only reads while exclusive, new-table grants after renewal, schema 116, effective database
settings, lock retention and read/write admission afterward. The unchanged StoredRestoreSuite also passes its
lossless row-and-sequence comparison on separate source/copy `*_test` databases and its excluded-log assertions.
Master reference remains `411ba5c21f77bb722d9e4423279904fb4d9ef256`; maintenance controllers, WriteGate, Db settings
and read-only-pool behavior were read with `git show`, without copying Scala implementations.

Root `Test/compile` passed. `testOnly *` passed for util-data-model/infra/wire/wire-js/surface/config/verified,
util-database-model/infra/config, util-process-model/launcher/infra, operations, cli, architecture and server:
**140 suite executions / 1,003 cases**, zero failed/ignored/cached suites. The server portion is **84 suites /
745 cases**, including the enabled converter fixture. A mistakenly requested `util-data-verified-check/testOnly *`
is not a project test target and stopped the first command after the passing data suites; the remaining named
gates ran in a second command. The new lease-admission guard then received root compilation and the focused
WriteGateSuite/DatabaseMaintenanceSuite rerun. No answer or snapshot was re-recorded.

All sbt runs used the server with the database URL fixed to `127.0.0.1:55473/histmersion_test`; database fixtures
reject other ports and names. Archive, converter and other file fixtures used temporary directories. The live
database, owner's backup directory and deployed install were not targets. The format script passed its negative
canary and tracked-source check; written import auditing covered all eight changed Scala files. Its rewrite
mechanically changed only Database and WriteGateSuite package/import declarations. Existing sbt/tool deprecation
and JVM Unsafe warnings were reported without changing flags or dependencies.

Metals 2 symbol/source lookup works through its MCP server. Its sbt build attachment generated a redundant
`project/metals.sbt`, rejected by `[E-GRAPH] project/metals.sbt: build definitions live in project/enforcement only`.
The alternative connection had no build targets and returned `Compilation cancelled.` The generated files were
removed, temporary connection configuration was removed and the prior local index/cache restored. The explicitly
requested sbt compile/test commands supplied validation; no enforcement file, plugin pin or warning filter changed.

The coherent prerequisite commit is `Fence database access and renew restored pools`: Database, PostgresTransactor,
QueryAccess, WriteGate, DatabaseProblem, DatabaseMaintenanceSuite, WriteGateSuite, TestDatabase and this ledger.

## 16. S3 bounded process diagnostics prerequisite (2026-12-14)

Production restore preflight exposed a real limit failure: `pg_restore --list` writes an archive directory larger
than the configured 8,192-byte diagnostic budget. Capturing that directory returned
`OutputTooLarge(pg_restore,8192)` before restore. Run.Capture.Diagnostics now discards stdout at process launch and
retains bounded stderr; the existing combined mode is unchanged. Timeout, interruption and process cleanup remain
inside ProcessSession. The restore adapter uses this mode for preflight and restoration.

LaunchingProcessesSuite passes with a million-byte stdout fixture under a 100-byte diagnostic bound, preserved
stderr, and refusal when stderr itself exceeds the bound. The focused run is in `target/m8-s3-diagnostic.log`.
The production-settings RestoreReplaySuite also passes after this prerequisite: a real archive created from compact
M8 source inputs and a source created through the owner HTTP operation is restored into a separate scratch copy;
all table rows and sequence positions compare equal, and the unchanged master's restored-result section matches.
The fixture uses the compact library input subset; this does not claim the complete multi-owner DataOracle replay.

The coherent prerequisite is `Bound process diagnostics without buffering stdout`: Run, ProcessSession,
LaunchingProcessesSuite and this ledger. All process fixtures are synthetic; database evidence uses only isolated
`*_test` databases at 55473 and temporary archive directories. Full S3/S4 gates are still outstanding.

## 17. S3 executable-file replacement prerequisite (2026-12-14)

Atomic file replacement previously published a newly created temporary file's permissions, dropping executable
bits from an existing file. That would make relocated PostgreSQL tools unusable. The storage owner now copies
existing POSIX permissions onto the staged replacement before publication, for ordinary, chunked and producer
writes. A missing file keeps the normal new-file permissions; symbolic links are not followed for this copy.

`util-storage-infra/testOnly *` passes **4 suites / 55 cases**, zero failed/ignored/cached suites
(`target/m8-s3-permissions.log`). The mounted executable fixture verifies exact permission preservation and
executable detection after replacement. All files belong to temporary test directories. The coherent prerequisite
is `Preserve executable permissions during atomic replacement`: Files, MountedFilesSuite and this ledger.

## 18. S3 maintenance service and lifecycle evidence (2026-12-14)

The maintenance service and InMemory twin share the restore/vacuum/reindex protocol and a single exclusive
reservation with backup preparation and queued vacuum jobs. Restore confines and inspects the archive before
destruction, rechecks guarded source counts under exclusivity, and preserves master's completed-pg_restore warning
semantics. A failed or thrown restore still attempts pool renewal, migration, settings, read-only-role provisioning,
lock checking, queue invalidation and interrupted-job reconciliation before reopening admission. Migration and
reconciliation problems remain inspectable; these operations do not pretend pg_restore can roll back partial work.

Admission now drains in two phases: stop new request/worker leases while admitted workers finish their transactions,
then close and drain application/read-only connections, then retire the epoch. Both waits share one deadline.
Failed drains preserve the epoch. An exclusive transactor and its metadata authority also retire before admission
reopens, so retained bypass access refuses after its bracket. OCR, catalogue/refinement, acquisition recheck,
retraction and basemap work use the production admission boundary. Queued work from the retired epoch cannot write.
Restored identity refreshes the existing source, bookmark, note, read-mark and article-writing services under the
exclusive authority; earlier records retain their provenance.

Reindex reads ordered source-size metadata, budgets Unicode code points, rebuilds one source at a time and returns
the continuation cursor and remaining count. Its PostgreSQL comparison/order uses COLLATE "C". Vacuum validates
registered existing public tables, normalizes and deduplicates CSV selections, runs autocommit one table at a time,
and records typed job detail and physical statistics. The public operations are POST /api/restore,
POST /api/maintenance/vacuum, POST /api/reindex and GET /api/maintenance/status. Restore/reindex remain absent from
MCP; vacuum/status have explicit grants. CLI restore confirmation and vacuum following are descriptor-driven,
including --yes, repeated --table, --no-wait, transient status errors, changed job IDs and follow deadlines.

PostgreSQL relocation is confined to the configured bundled runtime's pg tree and uses util.storage/util.process.
Its shared memory/disk contract covers text and NUL-padded paths, insufficient capacity, unchanged adjacent bytes,
missing/malformed markers and retry after signing failure. The marker is published last; executable permission
preservation is the prerequisite in §17. Tests use synthetic binaries and a scripted signer in temporary trees.
Production binary responses now use the supervised response transport, exercised by the composed backup HTTP test.

`target/m8-s3-drain.log` passes 6 suites / 38 cases: WriteGateSuite (9), DatabaseMaintenanceSuite (5),
RelocationContractSuite (8), MaintenanceLifecycleSuite (2), MaintenanceContractSuite (10), JobProjectionSuite (4).
The worker-drain case performs its real SQL write after external admission closes; the connection non-drain case
proves epoch preservation and usability afterward. The database maintenance cases include ICU collation, restored
grants/settings/lock, migration failure recovery and refusal of retained exclusive access.

Root Test/compile passed, including a final rerun after the wire/test corrections. All required data/database/process,
operations, CLI and architecture testOnly gates passed in `target/m8-s3-final-gates3.log`. Its server run exposed a
VacuumPlan schema-name mismatch and a duplicate deterministic UID in the post-restore test fixture. Both were
corrected; `target/m8-s3-final-rest.log` passes their focused rerun and the full server and affected owner suites.
The required families total 147 suite executions / 1,040 cases, with the final server pass contributing 86 suites /
749 cases. Library infra passes 35 suites / 305 cases, personal infra 11 / 71, research infra 29 / 211: together the
completed gates are 222 suites / 1,627 cases, zero failed/ignored/cached suites. The two focused server reruns add
four passing cases and are not double-counted there. Jobs wire JVM/JS testOnly targets also passed. The existing
master answers were not re-recorded. The vacuum schema now matches master, removing two prior notYet schema
differences rather than accepting a new shape.

The compact restore replay compares every restored application row and sequence, then the unchanged master's
restored-result section, before an additional owner write checks the restored instance identity. It replays the
compact library subset and does not claim the full multi-owner DataOracle scenario. All database evidence uses
isolated *_test databases at 55473; all archive, relocation and converter files are temporary fixtures. No live
database, other database port, owner's backup directory or installed application is a test target.

The committed origin-refresh and authority tools carry fixtures and idempotence checks apart from their results.
ImportConventions mechanically changed package/import declarations in 23 of the initial 84 inspected product/test
files, followed by four later test import updates and the lifecycle test update. Written auditing subsequently
covered 87 changed Scala files with zero mismatches. The format script and strict documentation build passed.
Existing tool deprecation, JVM Unsafe, Netty native-access and missing-SLF4J-provider warnings remain reported;
no warning filter, dependency pin, enforcement file or immutable oracle answer changed.

The coherent S3 product commit is `Complete restore and maintenance workflows`. Its files are the maintenance
model/infra/config/wire/surface and their contracts; backup permit/restore/job integration; database gate, quiet
authority, transactor/query-pool and maintenance tests; library reindex and worker changes; personal/research origin
refresh and twin tests; catalogue/refinement/basemap invalidation; runtime and operation admission; typed vacuum job
detail; generic CLI confirmation/job descriptors and tests; production server wiring, replay and surface contracts;
the four user-guide pages and this ledger. The three already-committed refactor tools receive formatting only in
that result. S4's bundle container, service and public upload/export work follows separately; this section does not
claim S4 or the later full multi-owner and cross-application M8 acceptance.

## 19. S4 container work and serialization blocker (2026-12-14)

S3 is committed as `e809f97af5` (`Complete restore and maintenance workflows`); §18 records its completed gates.
S4 is unfinished. Its uncommitted model introduces manifest metadata, clocks, revision payloads, paging and
streaming ports. The tar adapter uses bounded gzip buffers and loaned entry bodies, validates declared lengths,
checks header checksums and confines archive paths. These are container foundations, not a working public bundle
export, verify or upload workflow, and do not establish the real-volume memory requirement.

The focused command `sbt --server -batch "util-data-infra/testOnly *StoredTarSuite; util-data-surface/testOnly
*BundleEncodingSuite"` ran with the same scratch-only environment as §18. In `target/m8-s4-container.log`,
StoredTarSuite passes **1 suite / 5 cases**, zero failed/ignored/cached suites: deterministic round trips with
empty, aligned and unaligned bodies; header/path refusal; incorrect declared lengths; truncated/corrupt gzip;
expanded-byte budget accounting. The link-type mutation also invalidates the checksum, so this test does not yet
independently prove rejection of a correctly checksummed link header. No database or installed tool is used by
these cases. BundleEncodingSuite did not run because production compilation failed first.

The intended separate stored/domain models require Chimney conversions (`models-per-layer`). In the initial
infra placement, `target/m8-s4-tar2.log` reports at `StoredManifest.scala:13`:

```text
import io.scalaland.chimney.dsl.*
value scalaland is not a member of io
```

The architecture table includes Chimney in surface libraries, not infra libraries or its allow-list. A subsequent
attempt to implement the codec port at surface also fails. `target/m8-s4-container.log` reports five derivation
failures, for StoredManifest and its Instance, File, Blobs and Reference records, beginning with:

```text
Derivation of KindlingsJsonValueCodec[com.histmersion.util.data.exchange.stored.StoredManifest.Instance] is globally disabled.
```

Surface has no allowed derivation scopes. Infra permits stored derivation only under `com.histmersion.util.data.stored`;
the draft's nested `util.data.exchange.stored` namespace would also need ordinary product-code correction when
returning the records to infra. Neither compiler settings nor enforcement files were changed. The lane stops this
implementation rather than hand-mapping records, hand-writing codecs, changing derivation policy or relocating
stored records again to evade the boundary.

The proposed owner decision is an enforcement-only prerequisite permitting Chimney for infra stored/domain
conversion, followed by the product implementation with codecs in the existing authorised stored scope. No such
decision or permission is assumed, and no issue, pull request or comment has been published on the owner's behalf.

Reviewable work remains uncommitted in these groups:

- Proposed `Add bounded bundle archive streaming`: exchange/Bundle.scala and BundleService.scala in util-data-model;
  exchange/StoredTar.scala and StoredTarSuite.scala in util-data-infra. The service twin currently delegates to an
  Archives port; its shared contract and concrete archive implementation are still outstanding.
- Proposed `Encode bundle manifests and record revisions`: exchange/stored/StoredManifest.scala and
  BundleEncoding.scala in util-data-surface, plus exchange/BundleEncodingSuite.scala there. This is the blocked
  draft, not a proposed permanent surface codec location. It covers canonical JSON, revisions, content IDs,
  format/schema checks and blob fanout names; its compile and tests are not established.

S4 storage staging/reservations, owner snapshot bindings, full record/reference validation, settings reload,
REST/CLI/instance workflows, replay, disconnect cleanup, both-twin contracts and real-volume memory evidence remain
outstanding. Root Test/compile and the full required slice gates have not been rerun for S4: the known production
compile failure prevents a successful slice gate. No master answer was re-recorded and no S4 completion is claimed.

The seven draft Scala files pass ImportConventions --check after the existing committed tool adjusted imports in
StoredTar.scala and BundleEncodingSuite.scala. The format script, including its negative canary, passes in
`target/m8-s4-blocker-format.log`; the strict documentation build passes in `target/m8-s4-blocker-docs.log`.
These checks do not replace the blocked production compile or the outstanding S4 slice gates.

## 20. S4 container, service and transport evidence (2026-12-14)

This section supersedes §19's serialization blocker. The coordinator directed the lane to follow existing
layering without changing enforcement: stored records and Kindlings codecs live in `util.data.stored` in infra,
with explicit stored/domain mappings, as in library, catalogue and research. Wire records derive in the wire
part; `ManifestEncoding` in surface uses Chimney and the wire codec through a model `Manifests` port. That port
lets the archive adapter use the shared wire JSON policy, including required collection fields, without
authorising derivation in surface or introducing another JSON configuration. No enforcement file changed.

The container writes deterministic gzip/tar, with manifest first, master's kind/auxiliary order, canonical NDJSON,
content UUIDv8 and revisions excluding creator/observation fields. Optional reference digests remain optional
inside the model; the legacy empty JSON token is confined to archive encoding. Format/schema compatibility,
header checksum/type, path confinement, declared lengths, padding, duplicate entries, file counts/hashes,
record revisions, duplicate identities, blob hashes/bytes/references and whole-bundle dangling references are
checked. Record decoding is an owner port; envelope validation alone is never accepted as a full decoder.

The archive service stages detached pages in temporary storage, rechecks the owner snapshot before and after
streaming, deduplicates immutable blob references and publishes through storage reservations. Configured page,
chunk, record, manifest and total-byte budgets bound bodies in flight. Failed or disconnected writes clean their
temporary files; invalid uploads do not mount the configured bundle directory. Uploads are content-addressed
and idempotent. Only a successful explicit export expires old export caches and leased staging directories;
kept uploads remain unchanged, and an unrecognised staging directory is retained with an `Orphan` problem.
Verification retains identity/reference indexes proportional to record count; the heap proof below covers export.
Download metadata rehashes the compressed file and decodes only its bounded first manifest, so export/download
does not run record verification or build those indexes. A shared-contract case uses a refusing record decoder
to establish that separation; the first-entry reader has its own body-budget check.

One descriptor catalogue provides REST/OpenAPI and CLI. Export is `POST /api/bundle?since=…`, followed by the
read-only `GET /api/bundles/{sha256}` download. Verify and upload use streamed request bodies, loaned through
`Request`; the CLI opens a bounded local file source instead of encoding a whole binary file as text. A verify
answer with `ok=false` exits unsuccessfully in both Markdown and JSON modes. Identity reads are separate from
label writes; both identity twins implement compare-and-set labels without changing id or creation time.
The descriptor explicitly excludes bundle MCP tools, matching master. The exact method/client changes and
nullable label request are proposed in `migration.md` §6 and documented in the user guide.
The streamed reader applies the operation's current compressed and expanded byte budgets; bundle routes do not
freeze a body limit at composition time. Scanning preserves master's newline counts, ignores blank lines and
decodes a final nonempty line without requiring a final newline.

Focused local evidence:

- `target/m8-s4-root-focused2.log`: root `Test/compile` passes. `StoredTarSuite` (5), `BundleEncodingSuite` (5),
  `BundleContractSuite` (10, the same five cases on mounted storage and memory), `BundleScopeSuite` (3),
  `RequestSuite` (2) and `BundleCommandSuite` (1) pass, with no ignored/cached suites. The correctly checksummed
  link header now independently proves link refusal. The storage contract covers whole/since manifests,
  deduplicated bytes, verified/idempotent uploads, corruption/duplicate/unreferenced entries, disconnect cleanup,
  maintenance exclusion/release and expiry without touching kept files.
- `target/m8-s4-focused3.log`: `BundleManifestSuite` (1) and `BundleHttpSuite` (2) pass. These exercise the strict
  wire manifest codec, binary download headers and export/download/verify/upload over a port-zero HTTP server,
  corrupt upload refusal without publication, absence of mutating GET/MCP tools, read permission, stale label
  conflict, unknown JSON fields and live settings reload including zero-chunk refusal.
- `target/m8-s4-volume.log`: `BundleVolumeSuite` passes in a forked JVM with `-Xmx192m`, 25.8 seconds. It generates
  262,144 records with 2,048-character titles in 4,096 pages of at most 64 rows, plus a 268,435,456-byte generated
  blob. Both the uncompressed NDJSON and the blob exceed the heap cap; the sink retains only an output count.
  Command: `sbt --server -batch 'set LocalProject("util-data-infra") / Test / fork := true; set
  LocalProject("util-data-infra") / Test / javaOptions += "-Xmx192m"; util-data-infra/testOnly *BundleVolumeSuite'`.
- `target/m8-s4-oracles.log`: `CopyM8Oracles.py --check` confirms all 22 pinned answers, seven existing fixtures
  and 1,894 ledger sections. No master answer was re-recorded. The import audit reports zero required changes;
  the format script and its negative canary pass, and the strict documentation build passes.

The earlier compile failures are resolved. Initial integration runs found a missing supervised response
transport, missing fixture type/import declarations and an incorrect expected HTTP status for a typed archive
refusal (403); the passing focused checks above include their fixes. None required an enforcement exception.

Final required gates in `target/m8-s4-final-all.log` exit **0**, with **169 suites / 1,120 cases**, zero failed,
ignored or cached suites. Root `Test/compile` passes, followed by literal `testOnly *` tasks for
`util-data-{model,config,wire,wire-js,infra,surface,verified}`, `operations`, `cli`, `architecture`, `server`,
`cli-kernel`, `wire-kernel`, `util-runtime-model` and `util-identity-infra`. The environment supplies only the
55473 `histmersion_test` administrator database, its test user, PostgreSQL client tools on `PATH`,
`HISTMERSION_TEST_CONVERTER=true` and the clone-local converter directory. TestDatabase creates scratch
`*_test` databases. The first broad run left RealConverterDbSuite disabled by its default; this final run
includes and passes its real converter/database case. No suite is skipped.

The final archive contract has **15 cases**: seven per storage twin plus a live-limit case. StoredTarSuite has
**six cases**. Follow-ups prove master's blank/final-line handling, live compressed-byte budgets, and download
metadata without row decoding. The first-entry reader returns a named bounded result instead of a tuple with
an inferred collection capture; the test source's decoding mode is an explicit enum instead of a captured
function. These resolve the capture-checking failures in the intervening download checks without suppressions.
`target/m8-s4-final-format.log` records both format checks passing; `target/m8-s4-final-imports.log` reports
51 Scala files inspected and zero changes required. `git diff --check` passes. The startup git-describe
diagnostic about missing names in this clone does not fail the build.

The production composition deliberately has no fabricated owner reader: `BundleWiring.unbound` refuses
`Bundle.Refused.MissingBinding(Contribution.Owner("automation"), Entry.Name("entities/goals.ndjson"))` at its first
entry. Export refuses before creating its directory; a nonempty bundle cannot pass record validation or upload.
`plan.md` assigns the concrete owner contributions to S5a–e. Consequently this work proves the S4 container and
transport against explicit fixture sources, but does not prove `data/bundle.txt`'s nonempty whole/since oracle
equality. S13 cross-reading and restored-live-density measurements also have not run. S4's full acceptance row
remains unmet until the owner contributions can drive that replay; no new deferral or weaker acceptance is added.

Coherent commit groups:

| subject | files |
|---|---|
| `Stream and validate content-addressed bundle archives` | util-data-model `exchange/{Bundle,BundleService,Entry}.scala`, `maintenance/Permit.scala` and `BundleScopeSuite`; util-data-infra `exchange/{BundleEncoding,LiveBundles,StoredBundles,StoredTar}.scala`, `stored/StoredManifest.scala`, the four exchange suites and test-only `stored/StoredBundleReferences.scala`; util-data-config `BundlesConfig.scala`; settings `reference.conf`; wire maintenance enum |
| `Compare instance labels before updating identity` | util-identity-model `Origin.scala` and `OriginService.scala`; identity infra `PostgresOriginRepository.scala` and `OriginServiceContract.scala` |
| `Stream binary inputs through shared operation descriptors` | wire-kernel `operation/{Command,Input,Projection,Rendered}.scala`; runtime `Request.scala` and `RequestSuite.scala`; operations `registry/{Handlers,Registry,Tool}.scala`; cli-kernel `FileAccess.scala`, `Shell.scala`, `Transport.scala`; CLI `ProjectionFiles.scala` and `histmersionCli.scala` |
| `Expose bundle workflows through shared operations` | util-data-wire `exchange/{Bundle,BundleOperations}.scala`; surface `BundleAnswers.scala`, `BundleControllers.scala`, `ManifestEncoding.scala`, `handlers/BundleHandlers.scala`; server `BundleWiring.scala`, `Composition.scala`, `ServerAnswers.scala`, `histmersionServer.scala`, `TestComposition.scala`, `BundleHttpSuite.scala`, `BundleManifestSuite.scala`, `OpenApiContractSuite.scala`; CLI `CatalogueRendering.scala` and `BundleCommandSuite.scala`; bundle how-to, CLI reference, migration proposal and this evidence |

The first three commits are `ccbf0f59d7`, `14c2cbee8d` and `359b238c11`, created with `git commit -S` and containing
GPG signature headers. Independent `git verify-commit` could not open GPG's trust database (`Operation not
permitted`); the escalation request returned `approval request failed`. Signature verification is not established
by this environment. No push, branch switch, stash, enforcement edit or master-answer re-record was performed.

## 21. S5 prerequisite audit and S4 mapping draft (2026-12-14)

This records the earlier draft attempt. The prerequisite and mapping results below supersede its open status.

The `m8-s5` clone starts at `9515d06422793dd4c8e61f37a21ff28a32e063a6`, with a clean worktree and no WIP
commit. It does not contain landed prerequisite #532, `3de18706331f51075d6e852edc0cd916fdcb9b00` (`Allow
Chimney in model, infra and config parts`). The local `next-base` contains that commit. This branch's
`Architecture.scala` still provides Chimney only to surface parts. No enforcement file was edited, and no
prerequisite commit was integrated while clarification of the task's no-enforcement-edits constraint was pending.

The uncommitted `stored/StoredManifest.scala` draft replaces both directions of the explicit manifest mapping
with `transformInto`, letting Chimney derive the nested instance, file, blob and reference mappings. The unused
hand-written reference conversion is removed. No custom `Transformer` is introduced. This is a draft awaiting
the prerequisite and compilation, not a completed S4 mapping commit or S5 implementation.

`sbt --client "Test/compile"` failed in util-data-infra with this diagnostic at `StoredManifest.scala:11`:

```text
[E008] Not Found Error
import io.scalaland.chimney.dsl.*
value scalaland is not a member of io
(util-data-infra / Compile / compileIncremental) Compilation failed
```

The initial `sbt --client "util-data-infra/compile"` was blocked during build startup by a Metals-generated
`project/metals.sbt`: `[E-GRAPH] project/metals.sbt: build definitions live in project/enforcement only`.
That generated file was removed. Metals 2.0.0-RC1 was attempted; its stale BSP command initially referenced a
removed sbt installation, and its `compile-file` calls returned `Compilation cancelled.` No successful Metals
diagnostic or compilation is claimed. The ignored BSP launcher was updated to the installed sbt command.

`bash scripts/enforcement/format-check.sh` passed both the negative canary and tracked-source check;
`git diff --check` passed. The required util-data, library, catalogue, architecture and server `testOnly *`
gates have not run. No database or production directory was used, no master answer was changed, and no commit
or push was made. S5a/S5b owner readers, decoders, planning rules, twin contracts and compact replay execution
remain outstanding. Their existing acceptance rows remain unchanged.

Proposed mapping commit, once the prerequisite and all required gates pass: `Derive bundle manifest mappings
with Chimney`, containing `StoredManifest.scala` and the updated evidence in this document. The prerequisite
integration decision is outstanding; no new rule or upstream-library change has been proposed.

## 22. Landed Chimney prerequisite and bundle mappings (2026-12-14)

The owner's explicitly requested `git cherry-pick 3de1870633` succeeded on `m8-s5`, producing signed commit
`ef5e1cec6c`. It contains exactly the landed prerequisite's two files, `project/enforcement/Architecture.scala`
and `rewrite/design/modules.md`. No additional enforcement edit was made. There was no WIP commit at the tip.

`StoredManifest.scala` now derives both directions, including nested instance, file, blob and reference records,
with Chimney. `StoredBundles.scala` derives file/blob-to-tar-header, tar-header-to-file and manifest-to-metadata
projections. Computed paths, measured lengths and digests remain explicit inputs to the derived mappings. No
custom `Transformer` was needed. `BundleEncodingSuite.scala` exercises populated instance labels, since clocks,
file records, blob totals and reference fields in the manifest round trip, including an absent reference digest.

Root `sbt --client "Test/compile"` passed. The following `testOnly *` commands were run through one sbt client
with the test URL fixed to local port 55473 and `histmersion_test`, the converter enabled, its directory supplied
through `HISTMERSION_TEST_CONVERTER_DIR`, and existing PostgreSQL tools on `PATH`:

```text
util-data-model/testOnly *; util-data-infra/testOnly *; util-data-wire/testOnly *;
util-data-wire-js/testOnly *; util-data-surface/testOnly *; util-data-config/testOnly *;
library-model/testOnly *; library-infra/testOnly *; library-wire/testOnly *;
library-wire-js/testOnly *; library-surface/testOnly *; library-config/testOnly *;
catalogue-model/testOnly *; catalogue-infra/testOnly *; catalogue-wire/testOnly *;
catalogue-wire-js/testOnly *; catalogue-surface/testOnly *; catalogue-config/testOnly *;
architecture/testOnly *; server/testOnly *
```

All **237 suites / 1,737 cases** passed, with zero failures or ignored tests. After the last two additional record
projections, fresh root `Test/compile`, `util-data-infra/compile` and `util-data-infra/testOnly *` passed again
(13 suites, zero failures or ignored tests). `bash scripts/enforcement/format-check.sh` passed its negative
canary and tracked-source check.
`ImportConventions.scala --check` inspected the three changed Scala files: zero required changes.
`git diff --check` passed. No oracle answer was re-recorded.

The initial build startup again found an ignored, generated `project/metals.sbt` and refused it with
`[E-GRAPH] project/metals.sbt: build definitions live in project/enforcement only`. Removing only that generated
file restored the build. The prior local Metals endpoint was unavailable, and its escalation returned
`approval request failed`; no successful Metals diagnostic is claimed. sbt compilation supplies the compiler
evidence above. An attempted pinned PostgreSQL installation was blocked by the global cache's sandbox boundary;
no installation was needed once the existing tools and running port-55473 test cluster were located.

### S5 owner handoff on this stack

S5a/S5b are not implemented or accepted by this mapping change. The stack still starts from
`3e23bbf55a464d437abbd38139346c40257e6809`, and does not contain M6's event/evidence owner services. For example,
`git cat-file -e HEAD:modules/catalogue/model/src/main/scala/com/histmersion/domain/catalogue/events/EventService.scala`
reports:

```text
fatal: path 'modules/catalogue/model/src/main/scala/com/histmersion/domain/catalogue/events/EventService.scala' does not exist in 'HEAD'
```

The analogous paths for `evidence/AttestationService.scala` and `evidence/EventLinkService.scala` are absent too.
They exist in `next-base`, including the event model/read work starting at `37f9ead1b7`, the evidence model at
`21002321c2`, its infra/twins at `9def5fdf63`, event writes/import at `b2ce48bdc1` and their subsequent fixes.
The catalogue-owned source-reference handoff is in `65be0a20de`. S5b's catalogue replay needs these owners to
execute its setup mutations, and S5a's cross-owner reference/re-anchor checks need the populated owner ports.
This task explicitly singled out the Chimney prerequisite for cherry-picking; no other prerequisite integration,
branch change, duplicate catalogue owner implementation, push or stash was performed. The required M6 handoff
needs integration into the stack before those parts can be compiled and exercised through their actual services.

## 23. Rebased prerequisites and S5 boundary checkpoint (2026-12-14)

The stack now contains `next-base` at `196b854780bf384d51156d65e6665df7f05782f9`.
The missing M6 services and source-reference handoff described in §22 are present. The duplicate cherry-pick of
#532 dropped out during the rebase; the Chimney mappings remain a separate commit. No enforcement code or
immutable oracle answer was changed.

The retained S5 code supplies Unicode fingerprints, significant words, name/tag unions and author richness;
optional historical bounds with overlap, hull and narrower-span decisions; DOI resolver normalization;
checksum-checked ISBN-10/13 matching; and codepoint ordering for legacy ISBN metadata. Author dates and suffixes
do not outweigh fuller forenames. These are primitives, not an executable library or catalogue contribution.

A source/finding/assessment reader prototype used detached PostgreSQL snapshots, UID/composite pagination,
strict since clocks, an InMemory twin, typed record codecs and Chimney mappings. Its source contract passed
eight cases across both twins; its assessment contract passed four, including rename/delete/recreate behavior.
The period decision and codec tests also passed. However, `architecture/testOnly *` rejected four parallel
model-layer types with `[E-CONCEPT]`: `Source`, `Finding`, `Assessment` and `Period`, each already represented in
the model layer. The rule is “one concept, one type per layer.” Renaming those copies would not correct the design.

The copies and their dependent reader draft were removed from the build. The complete prototype is preserved
locally as `target/m8-s5-prototype.patch`, based on `f121f701da`, SHA-256
`510c0ab0337dada78625fedfa0fcd2c7e48b124dbf07217c725fec55ccf01965`. Its passing contracts establish prototype
behavior only. The carried boundary records must be separated from merge rules over the canonical domain models;
no exception to E-CONCEPT has been adopted.

S5a/S5b remain incomplete. No whole/since replay, import, referrer/re-anchor, planning or final-row ledger section
is promoted by this checkpoint. The bundle source remains explicitly unbound for missing owner adapters.

Final local validation on the rebased top branch passed root `Test/compile`, the affected parts' `testOnly *`
commands, all seven architecture suites and all 114 server suites. The retained helper checks include five
fingerprint cases, two span cases and three identifier cases. The maintenance wiring test now waits, with a
deadline, for the acknowledged vacuum job and its permit release before asserting invalid restore cleanup.
That correction is committed on S3 and carried by S5.

`scripts/enforcement/format-check.sh`, the import audit of the ten S5/fix Scala files and the strict documentation
build passed. This build exposes `util-data-verified/verify` and `library-verified/verify`, not the plan's old
`*-verified-check` project names; the tasks reported zero and 438 valid conditions respectively. No new merge
proof is claimed. Full command results and branch heads are recorded locally in `target/m8-stack-report.md`.

## 24. Canonical library export readers (2026-12-14)

The library-owned `exchange.LibraryExchange` now implements the generic `Carried` port. Its source, finding
and citation readers return the existing `Source`, `Finding` and `Edge` models. Assessment reads use the public
assessment service in the same ambient transaction; source UID lookups likewise use the public source exchange
port. Separate stored archive lines convert with Chimney. No parallel domain entity model was introduced in
`util.data` or in a domain exchange package.

`ContributedBundles` dispatches through owner bindings and checks exported entry hashes again before publication.
Production composition registers the library reader for sources, findings, edges, unresolved edges, assessments
and aliases. Other owners still answer `MissingBinding`. Original file reads occur after the detached database
read, through the storage port. The memory reader uses its owner's memory ports without a database connection.
The memory owner state now retains alias creation clocks and indexes assessments by source UID, preserving their
identity through rename and preventing a recreated citekey from acquiring an older source's assessment.

`LibraryContributionSuite` runs the same two cases on the memory and PostgreSQL twins, four cases in total.
It seeds through the actual source and assessment services, checks UID and auxiliary projections, strict equal-clock
cutoffs, Unicode edge ordering, alias and assessment identity, body/original digests, registered archive creation
and verification, refusal after a mutation under a fixed clock, and typed malformed-cursor refusals.
PostgreSQL uses a linguistic scratch database
on port 55473 with a name ending `_test`; archive and original stores in this contract are in memory.

This establishes a library export checkpoint, not completed S5a/S5b acceptance. No master compact replay,
whole/since oracle equality, import, referrer/re-anchor, planning or final-row ledger section is promoted here.
The catalogue contribution is unchanged. No enforcement file or immutable oracle answer was changed, and no
answer was re-recorded.

Local validation passed root `Test/compile` and `testOnly *` for all util-data, library and catalogue parts,
including their JS wire parts, all seven architecture suites and all 115 server suites. After the cursor refusal
correction, root `Test/compile` and the four library contribution cases passed again. The tracked format check
and package/import audit of all 18 changed Scala files passed. Logs are local build artifacts in
`target/m8-s5-required.log`, `target/m8-s5-root-final.log`, `target/m8-s5-format.log` and `target/m8-s5-imports.log`.

## 26. Canonical library merge decisions (2026-12-14)

Source field folds and finding matching/folds now operate on the existing `Source` and `Finding` models.
Source evidence exposes normalized DOI, original-digest and ISBN matches, title fingerprints and old-citekey
evidence. Typed rename suggestions exclude taken live labels and aliases. Source folds retain local identity,
creator, origin and revision time, select richer metadata, union tags/names, apply explicit prose/status/period
choices and select the original belonging to the chosen body side. Finding matching pairs exact claims before
near claims, one to one, with time/place gates and deterministic label order. Finding folds retain local claim
and provenance, use narrower dates and cautious confidence, and allocate following numeric finding labels.

`library-infra/testOnly *SourceFoldSuite *FindingFoldSuite` passed five pure cases. All seven architecture
suites passed, including E-CONCEPT. This closes these owner decision primitives, not the S6 matching-score
pipeline, planning, import/apply or a final-row ledger section. No second domain entity model, enforcement
change or re-recorded oracle answer was introduced.

## 27. Library compact whole/since export replay (2026-12-14)

`LibraryContributionSuite` now executes the library owner's original compact mutations from
`LibraryOracleSuite-requests.jsonl`: requests 1–4, then 8/10/12/14/16/18. These are the exporting library's
source puts, renames and deletion, performed through `SourceService`; other databases' imports/planning are
not executed or promoted. The real wire parser reads the unchanged captured request bodies. Captured UIDs
and origin are injected as identity-source inputs, and clocks advance through the scenario on each twin.
No later state is restored, and no final source/finding row is hand-written.

The contract compares all six library entries against unchanged captured archives at requests 5, 19 and 20:
the initial whole export, the changed whole export and the since export. It preserves NDJSON/nested-array
order, applies the existing oracle timestamp/date normalization, and compares revision digests exactly.
Referenced body bytes and SHA-256 digests are also compared exactly. The since boundary is the preceding
owner snapshot's cutoff on the executing twin. Separate cases retain strict equal-clock, alias/assessment
identity, original bytes, cursor refusal and registered archive verification coverage.

The replay exposed a memory-twin rename bug: finding labels changed without advancing their update clocks.
The real source rename path now advances those clocks, matching PostgreSQL and making the renamed findings
visible to since export. Library detached reads use `Transactor.atomically` and public owner ports in its
ambient transaction. `library-infra/testOnly *SourceFoldSuite *FindingFoldSuite` passed five cases;
`server/testOnly *LibraryContributionSuite` passed six cases (three on each twin); all seven architecture
suites passed. No oracle answer, capture, enforcement file or suppression was changed.

This establishes the library owner's whole/since export projections and these setup mutations. It does not
promote another owner's binding, catalogue anchors, bundle import, cross-owner fold/apply, planner or final-row
ledger sections. Those boundaries remain explicit until their actual owner services and replay run.

## 28. Library evidence handoff and canonical re-anchoring (2026-12-14)

The existing attestation model now finds its quote in a replacement scan using exact occurrences first and
whitespace-collapse fallback second. Prefix/suffix agreement, the old character offset and document order
resolve repeated occurrences, in that order. The library's existing body model locates the resulting occurrence
in its actual search chunks. Raw scan offsets retain headings omitted by chunking. Missing quotes and quotes
crossing chunk boundaries remain explicit absences; evidence identity and non-anchor fields are preserved.

`BodyAnchorSuite` passed four pure cases. `LibraryEvidenceContributionSuite` passed the same contract on memory
and PostgreSQL, two cases total: real source puts and evidence adds, reading the actual source scan, applying
the re-anchor through the evidence service, source rename, and source deletion. The test verifies owned,
finding and embedded event-dating references and preserves a similarly named unrelated reference. The memory
evidence service accepts a public source-resolution port, so this contract does not hand-write canonical source
or evidence state. PostgreSQL uses the existing public passage/source and attestation-reference ports.

All seven architecture suites passed at this checkpoint. The final raw-scan correction passed both targeted
suites again. No capture, oracle answer, enforcement code or suppression changed. This closes these owner
decision and handoff contracts, not S6/S8/S9 planner, bundle apply or final-row ledger execution.

## 29. Canonical catalogue period exchange seam (2026-12-14)

Period carried reads now return the existing `StoredPeriod` and `HistoricalPeriod` models with owner-written
identity, origin, creator and update metadata. PostgreSQL selects local rows only, orders pages by UID and uses
a strict since cutoff. The memory twin retains metadata through actual period-service writes and preserves the
original identity and creator on updates. Missing metadata is refused rather than invented during export.
Separate stored archive lines convert with Chimney in both directions.

The canonical period model now retains open historical bounds through the existing `Span` value. Stored range
decoding preserves them too. The public period API retains master's required finite bounds and explicitly
refuses an unbounded period instead of inventing a year. Period search and child ordering use historical start,
Unicode codepoint label and id, matching explicit PostgreSQL ordering even under a linguistic collation.
Canonical period matching implements master's normalized label and overlap rules; same-id decisions compare
the complete span and label fingerprint, while keep-right folds retain the local key and identity.

`PeriodDecisionSuite` passed two pure cases. `PeriodExchangeSuite` passed its shared contract on memory and
PostgreSQL, two cases total, covering local/seed selection, UID pagination, strict cutoffs, update provenance,
Chimney round trips, open and unbounded ranges, and Unicode ordering. All seven architecture suites passed.
This is the period prerequisite for S5b. Places, events, evidence and auxiliary carried records, the registered
catalogue binding and catalogue compact whole/since replay remain unimplemented; no catalogue acceptance or
`MissingBinding` refusal is promoted by this seam. No enforcement or oracle answer changed.

## 30. Preserve the finite public period schema (2026-12-14)

The first full required run passed root test compilation, every util-data/library/catalogue part and architecture,
but failed one of 117 server suites. `OpenApiContractSuite` reported that the public period span had widened
master's required integer `start`/`end` fields to nullable fields. That widening was reverted. The canonical and
archive spans still retain open bounds; conversion to the existing finite public period schema is fallible and
returns the typed `Unbounded` refusal rather than fabricating a bound. Chimney converts the representable fields.

`PeriodWireSuite` passed two pure cases, `PeriodsHandlersSuite` passed 11 cases, and the unchanged
`OpenApiContractSuite` passed all three cases after the correction. No OpenAPI difference or oracle answer was
re-recorded or added to an allowed-difference list.

## 32. Final S5a owner acceptance audit (2026-12-14)

The S5a boundary is the owner contribution in `plan.md` §2, not the complete library exchange scenario.
The following assignments account for its projections, decisions and owner writes. They do not change the
immutable ledger's `notYet` sections into complete scenario evidence.

| Assignment | Executable evidence | Boundary |
|---|---|---|
| Source/Finding identity, origin, creator and update metadata | `LibraryContributionSuite`, both twins; canonical models and Chimney stored lines | Captured identity inputs feed real owner writes |
| Source bodies and original blobs | Same shared suite; exact bytes, lengths, SHA-256 and missing-blob refusals | Detached file reads follow database reads |
| Edges, unresolved edges, aliases and assessments | Same shared suite; ordered projections, strict cutoffs, independent assessment/alias clocks, rename/delete/recreate identity | No auxiliary fixture rows substitute for owner mutations |
| Initial and changed whole exports, since export | Compact requests 5, 19, 20; all six entries, exact revisions and blobs | Unchanged master archives, ordinary timestamp normalization |
| DOI/ISBN/original evidence, fingerprints, taken labels | `SourceFoldSuite`; identifier/fingerprint helper suites | Candidate scoring and planner questions belong to S6/S7 |
| Source field folds and body/original choice | `SourceFoldSuite`; identity/provenance retention, richer metadata, unions and explicit choices | Applying a fold through bundle import belongs to S8/S9 |
| One-to-one finding matches, time/place gates and folds | `FindingFoldSuite`; deterministic matching, cautious confidence, narrower dates and new labels | Planner composition belongs to S6 |
| Scan re-anchoring and source referrers | `BodyAnchorSuite`, `LibraryEvidenceContributionSuite` on both twins | Actual source/evidence writes, rename and deletion; apply orchestration remains S9 |
| Mirror, repair and derived chunk rebuilding | Existing M4 owner services; S10/S11 invoke mirror/repair ports | No S10/S11 acceptance is claimed by S5a |

The `library/exchange.txt` setup sections at lines 8/102/172/218 and exporter mutations at
363/599/725/817/909/1001 run through `SourceService` in the compact replay. Lines 1/2 label the exporting
instance; the contribution receives its captured origin explicitly. Line 362 groups the divergent mutations.
The home-side sections at 481/654/771/863/955 require the import at line 273: S8 must replay that import
before executing those mutations, and S6/S7/S9 must execute the resulting planning, resolution, apply and
final-row sections. They remain pending as complete ledger sections, with their original hashes and answers.
The six library entries of whole/since archives are proved; manifests and other owners' entries retain S4
and their respective S5 assignments. This closes the S5a owner audit without promoting S6/S8/S9 evidence.

Fresh local verification passed `library-infra/testOnly *SourceFoldSuite *FindingFoldSuite *BodyAnchorSuite`
(three suites, nine cases) and `server/testOnly *LibraryContributionSuite *LibraryEvidenceContributionSuite`
(two suites, eight cases, both twins). The log is `target/m8-s5-library-audit.log`.

## 33. S5b binary geometry boundary stop (2026-12-14)

The catalogue place draft reached canonical owner reads and provenance, with a Chimney archive projection.
It is not accepted or registered. Its shared twin test did not execute: compilation of the EWKB archive
conversion failed before test compilation in `catalogue-infra`:

```text
GeometryHex.scala:81:22 [E-CONST] -1073741824 is a constant in code: a port, limit or size belongs in reference.conf
GeometryHex.scala:82:17 [E-CONST] 536870912 is a constant in code: a port, limit or size belongs in reference.conf
GeometryHex.scala:82:65 [E-CONST] 4326 is a constant in code: a port, limit or size belongs in reference.conf
```

These are EWKB's dimension mask, SRID flag and WGS84 SRID. Master archives carry EWKB hex, while the
canonical catalogue geometry is GeoJSON. Both twins need the same conversion to retain exact revision hashes.
They are binary-format constants, not deployment settings. `enforcement.md` §5.1 reserves `boundary-raster`
for WebP, GeoTIFF and MVT; §5.6 admits these constants only in a declared `format` part, not catalogue infra.
No existing EWKB format boundary is declared. Moving the literals into configuration, computing them from
smaller literals or hiding them in inline expansions would evade the design rather than fix the placement.

Owner decision required: provide a binary geometry `format` boundary and its catalogue edge in a separate
enforcement prerequisite, or identify an approved existing EWKB boundary. The task forbids enforcement edits,
so work stopped here. No rule, dependency allow-list, suppression, immutable answer or capture was changed.
The local draft is preserved in `target/m8-s5-catalogue-draft.patch` and removed from the working tree; its
failing build log is `target/m8-s5-place-contract.log`. The earlier place reader compile passed, but does not
establish the unexecuted twin contract, archive round trips or any catalogue acceptance.

Events, evidence, auxiliary readers/decisions, the catalogue binding and compact whole/since replay remain
unimplemented. The existing catalogue `MissingBinding` refusal remains. `next-base` was refreshed/read at
`2aed3bef33f026db7047567d293f826aabc86296`; its #543 API is `util.database.SharedTransactor.atomically`,
with a by-name body and ambient service participation. No rebase or duplicate transaction implementation was
performed. Subsequent catalogue composition must use that landed API.

## 34. Complete the S5b owner contribution (2026-12-14)

The owner supplied the binary geometry boundary required by §33 in a separate prerequisite. The catalogue's
GeoJSON adapter uses that boundary's EWKB codec; the format constants remain there. The shared transaction
scope follows the landed `SharedTransactor.atomically` API. No further enforcement change was needed.

The catalogue now supplies all four record kinds and seven auxiliary entries through the util-data contribution
port. Production composition registers its reader, so catalogue export no longer refuses `MissingBinding`.
Cross-feature source/finding identities, bodies and candidate inputs come through owner service ports.

| Assignment | Executable evidence | Boundary |
|---|---|---|
| Place/Period/Event/Attestation identity, origin, creator and update metadata | `PlaceExchangeSuite`, `PeriodExchangeSuite`, `EventExchangeSuite`, `CatalogueContributionSuite`, both twins | Real owner writes; canonical records with Chimney archive projections |
| Historical ranges and geometries | Same contracts; `CatalogueDecisionSuite`, `EwkbLawSuite` | Null differs from an open range; exact EWKB revisions and geometry identity; Unicode ordering |
| Place/event aliases, site types, event catalogue, corrections, candidates and checks | Shared `CatalogueContributionSuite` | Independent strict cutoffs, retained rejected candidates, renamed references, provider re-import conflicts, structured PostgreSQL correction text |
| Place/event matching and field choices | `CatalogueDecisionSuite` | Normalized labels, supplied spatial evidence, overlapping dates/place gates, keyed child unions and local identity retention; S6 gathers/ranks candidates |
| Period field choices | `PeriodDecisionSuite` | Canonical historical periods and retained local identity; S6 composes questions |
| Attestation identity and anchors | `CatalogueDecisionSuite`, `BodyAnchorSuite`, `LibraryEvidenceContributionSuite` | Localized target/quote identity, quote re-anchoring and explicit clearing of positions; S6/S9 compose decisions and follow-ups |
| Spatial containment and derived event links | `GazetteerHierarchySuite`, shared compact replay | Owner services rebuild relations/candidates, including overrides and library findings; no final-answer row seeding |
| Initial whole, changed whole and since archives | `CatalogueReplaySuite`, both twins, compact requests 533/562/563 | All eleven ordered catalogue entries; exact revisions, captured identities and provenance |

The replay executes the original exporter setup inputs at requests 489–532 and its later divergent mutations
at 547–561. Non-catalogue media operations and read-only job-status polls do not populate catalogue state.
Original LPF, PeriodO and event-provider inputs pass through the catalogue owners; source writes pass through
the library owner. Attestation creation uses the captured creation-clock input separately from the advancing
mutation clock. REST creator provenance follows the original exporter. Comparison uses the unchanged compact
archives in their recorded order, preserving revision hashes and captured record/reference identities.
Only the existing permitted volatile timestamp normalization applies; identities map to themselves.

This closes S5b's owner projection/decision boundary. It does not complete the immutable replay ledger's pending
scenario sections. `catalogue/data.txt` import/plan and `catalogue/exchange.txt` planning rounds 1, 2 and 3,
resolution readback, applied/list/show/ledger, home rows and incremental import into the copy retain their
S6/S7/S8/S9 assignments. No master answer, capture, ledger classification or oracle difference was re-recorded.

Final local validation used the pinned GraalVM JDK 25 from `.sdkmanrc`. Root `Test/compile` passed, followed by
`testOnly *` for boundary-geometry, every util-data/library/catalogue part (including JVM/JS wire and verified
parts), architecture and server. The matrix recorded 318 suite runs and 2,266 cases, with zero failed or ignored;
this includes the quota suite's standalone run in addition to its full library-infra run. Both quota runs passed
with the existing 30-second timeout. Library-infra's complete run used serial suite scheduling, without changing
any source timeout or build file. All eight architecture suites and all 119 server suites passed; the real
converter integration ran from a temporary project directory and passed. Test databases used port 55473 and
names ending `_test`.

After the final written-import tidy and explicit provider-conflict assertions, root `Test/compile` passed again,
and the complete server rerun passed 119 suites / 984 cases, with zero failed or ignored. Catalogue replay still
passed both twins and all three archive boundaries. `scripts/enforcement/format-check.sh` passed, including its
parse-error canary; the import audit checked all 44 changed Scala files with zero mismatches; `git diff --check`
passed. Logs are `target/m8-s5b-final-gates.log`, `target/m8-s5b-final-recheck.log`,
`target/m8-s5b-final-format.log` and `target/m8-s5b-final-imports.log`. No further owner decision or enforcement
change is required for S5b. The work remains on `pr-m8-s5`, in signed local commits, without a push.

## 35. S5e automation and identity owner data paths (2026-12-15)

Automation now supplies Goal, QueueItem and goal-alias entries through the existing util-data contribution
port. Server composition registers automation and identity beside the existing library and catalogue readers.
The original automation Goal and plan models remain canonical. Owner services retain goal identity, origin,
creator, notes, tags, regions, historical bounds, parent, plan/approval/budget, links and schedules; queue
services retain local ids, actors, creator and job/goal annotations. Stored archive records use Chimney.
The JSON boundary now lifts decimal newtypes through Kindlings for stored goal budgets.

Goal reads include existing watch-manager schedules, with explicit goal schedules taking precedence and a
deterministic manager-id tie-break. Importing schedules retains existing keyed rows and their execution state.
No manager is started by reading or writing these data paths. Queue status decoding preserves master's
`open`, `done` and `note` vocabulary. Revision checks refuse stale writes. Shared memory cells join the ambient
transaction. Queue-id allocation has a separate nontransactional cell, matching PostgreSQL sequence consumption
when a row transaction rolls back; the shared contract checks the next inserted id. Goal deletion/creation
reproduces identity tombstone/untombstone effects through the identity
service. PostgreSQL retains the adopted schema and its triggers.

Identity owns public tombstone, UID-redirect and alias-deletion-clock reads/writes. Its shared contract covers
strict cutoff equality, idempotent redirects, self-redirect refusal, Unicode codepoint ordering, retained
unrelated records and rollback. Lower identity code imports no data-model types; the server supplies its
carried adapter. No identity SQL moved into data or automation.

Server's `IdentitySources` composes ordinary source and identity service calls in the same ambient transaction.
It records alias deletion/recreation clocks on rename-back and source/finding tombstones on removal, including
finding replacement during ordinary owner writes. Library's repository now writes only its source-alias table;
its former alias-tombstone SQL moved to identity. `IdentitySourcesSuite` runs this composition on both twins,
covering repeated reverse renames, local clock origin, strict cutoffs, source/finding identity and rollback.

| Assignment | Executable evidence | Boundary |
|---|---|---|
| Original two-goal and three-queue-item setup, deleted goal and later task | `AutomationContributionSuite`, memory and PostgreSQL; ordinary owner-service creation/deletion/insertion | Inputs reproduce master's `DataOracleSuite` setup and `editBoth`; no later checkpoint or final-state seeding |
| Whole/since Goal, QueueItem and goal-alias projections | Same suite, unchanged `data/bundle.txt` sections in their recorded order | Original timestamp/identity/revision normalization; this does not establish raw archive revision equality |
| Goal deletion tombstone, whole/since cutoffs | Same suite plus `IdentityExchangeSuite`, both twins | The goal tombstone section is compared independently of catalogue's event tombstone |
| Imported queue-row expectations and retained existing tasks | Same suite, unchanged `data/import.txt` queue text/order and explicit actor/creator assertions | Owner rows are exercised; the complete bundle importer/report remains S8 |
| Goal/queue folds and rich row preservation | `AutomationDecisionSuite`; shared rich-owner contract | Status progress, joined notes, normalized unions, plans/approval choices, keyed links/schedules, open historical bounds, budgets, local identity and done-anywhere queue semantics; S6 selects folds |
| Goal aliases and references | Shared owner contract and unchanged `alias-tables.txt` goal registration | Canonical old-slug resolution, independently clocked aliases, queue-link localization through its service |
| Follow-up review tasks and worklog | Shared owner contract; unchanged `data/merge.txt` review/log text and reasons, explicit internal creator/person actor assertions | Public follow-up service writes atomically while retaining earlier queue items; S9 supplies the applied-merge inputs and job lifecycle |
| Redirects and alias deletion clocks | Shared `IdentityExchangeSuite` and `IdentitySourcesSuite` | Public identity writes and detached ordered reads; source/finding and alias effects compose atomically; no second table owner |

`AutomationContributionSuite` passed eight cases, four on each twin. `AutomationDecisionSuite` passed two pure
cases; `IdentityExchangeSuite` and `IdentitySourcesSuite` each passed two cases, one on each twin. These are owner projection/decision/write
contracts. Complete `data/import.txt` result/all-table execution, `data/merge.txt` planning, sessions, apply,
ledger, job dispatch/details and full final-state replay retain their S6/S7/S8/S9 assignments. Existing job
types/details are unchanged; no workflow, manager or run kind was added to the carried archive.

No S5c or S5d dependency was needed. No immutable answer, capture, ledger classification, migration, enforcement
file or suppression changed. This does not promote a pending global scenario section to complete evidence.

Final local validation used the pinned GraalVM JDK 25.0.5.1. Root `Test/compile` passed, followed by
`testOnly *` for all seven util-data parts, all five util-identity parts and all seven automation parts,
including JVM/JS wire and verified parts. `library-infra/testOnly *Source*Suite` passed five suites / 103 cases;
all ten architecture suites passed. These non-server checks comprise 53 suite runs / 271 cases.
The final complete `server/testOnly *` rerun passed 123 suites / 1,012 cases, with zero failed or ignored.
The successful matrix therefore comprises 176 suite runs / 1,283 cases. Test databases used
127.0.0.1:55473 and names ending `_test`; converter execution used a temporary project and offline dependencies.

The first full run exposed an old oracle-server fixture constructing the uncomposed source service: its
unchanged rename replay reported `alias_tombstones 0 rows` instead of master's one row. The shared fixture now
uses the same identity adapter as production, and the original replay passes. That run also left the optional
converter suite ignored; the final run enabled it and passed its real asynchronous PDF-to-PostgreSQL case.
Earlier server forks exited with `Forked test process exited with code 134`. The macOS crash report identified
`JRSAppKitAWT registerAWTAppWithOptions` and `SIGABRT`; the final fork used
`set Test / javaOptions += "-Djava.awt.headless=true"`. No test, assertion, source timeout or enforcement setting
was disabled. The final run retained ordinary parallel suite scheduling.

`scripts/enforcement/format-check.sh` passed its parse-error canary and tracked-source check. The written-import
audit inspected all 30 changed Scala files with zero mismatches; `git diff --check` passed. Logs are
`target/m8-s5e-complete-gates.log`, `target/m8-s5e-server-complete.log`, `target/m8-s5e-handoff-recheck.log`,
`target/m8-s5e-format-last.log` and `target/m8-s5e-imports-last.log`. No further owner decision or enforcement
prerequisite is needed for these S5e owner data paths. Work remains local on `m8-s5ce`, without a push.
Code commits are `d8fa5fbf17` (identity ports), `7f7754fdba` (automation services/adapters) and
`2fc517a88b` (identity composition and production registration). CI was not run.

## 36. S5c research owner exchange contribution (2026-12-15)

The research owner now supplies Article, ArticleVersion and article-alias entries through the existing
util-data carried port. Production composition registers its reader after library, preserving the declared
owner order. M5 R17's `ResearchData` declaration, typed payloads, goldens and pending handoff remain intact.
No media adapter or S5d prerequisite was needed.

`ArticlePlan` owns same-text, keep-local, fast-forward, absent-ancestor, clean three-way and conflicting
three-way decisions. Retained common versions have a unique clock/UID order. Article folds preserve local
identity, creator and ordinary fields, retaining the local summary/period when present and joining tags and
regions with the existing normalized unions. Source relabels apply simultaneously, preserving link suffixes,
escaped prose and figure syntax. `TextMerge` preserves blank lines, Unicode and trailing newlines, and exposes
the original text and both alternatives for each conflict.

`ArticleExchange` supplies detached, ordered owner snapshots and carried article/version/alias writes. Article
updates refuse a stale expected clock; retained versions keep their UID, origin, parent UID, creator, body,
summary, version-of clock and replacement clock. Renames retain history identity and update its parent slug.
Aliases keep their independently recorded creation clocks and existing conflicting aliases. Historical UTF-8
bodies are content-addressed blobs; readers supply configured chunks outside the snapshot transaction.
Archive projections use Chimney and the existing Kindlings codecs, with the R17 wire payloads decoded in the
shared contract. No review-ledger carried kind, disk store, schema or migration was added.

The memory owner records history identities and alias clocks in its existing `SharedState`, using the supplied
identity source, local origin and clock. Incomplete fixture metadata refuses a snapshot rather than fabricating
an identity or clock. Ordinary article replacements and library source referrers retain this metadata. Source
renames update article body/reason text and derived links through their existing owner services. The derived
rebuild reads canonical source identities through `SourceService`; a reference becomes a source citation once
its source is present. Research writes, history, aliases and identity redirects join the ambient transaction.
UID redirects remain identity-owned; no identity SQL moved into research or util-data.

| Assignment | Executable evidence | Boundary |
|---|---|---|
| Original exporter setup and later article mutations | `ResearchContributionSuite`, memory and PostgreSQL; compact requests 0–7, 11, 14, 15 and 17 | Actual source and article services; no imported or later checkpoint state |
| Initial whole, changed whole and since projections | Same suite, compact archive requests 8/19/20 and unchanged `research/exchange.txt` whole/since entries | Ordered article/version/alias comparisons with existing identity/time/digest normalization; raw revision equivalence is not claimed |
| Clean and conflicting three-way text, retained common versions | Same shared suite plus `ArticlePlanSuite` and `TextMergeSuite` | Owner-created and owner-retained history on both twins; S6 composes questions and resolutions |
| Renamed slugs, retained versions and UID redirects | Same shared suite | Identity/parent/history preservation, independently clocked aliases, atomic commit/rollback; S9 selects and applies global folds |
| Source mutations and derived links/reasons | Same shared suite | Ordinary library rename invokes the research referrer; derived rebuilding calls the public source service |
| Total order and strict cutoffs | Same shared suite | Reverse insertion, tied clocks, unsigned UID ordering, punctuation in aliases, one-row pages and cutoff equality |

All import, plan, apply, ledger and final-state sections retain their S6/S8/S9 assignments in the unchanged
M5 R17 handoff and M8 replay ledgers. The home/inc/copy branches are not seeded or claimed here. Full mirror,
public lint, restored-copy density/budgets, cross-reading and global equivalence retain their other M8 slices.
No master answer, capture, ledger classification, enforcement file or suppression was changed. CI was not run.

Final validation used the pinned GraalVM JDK 25.0.5.1, sbt 2.1.2 and product Scala 3.10.2-RC2. Root
`Test/compile` passed on the final source tree. Every test selection used `<project>/testOnly *` to bypass
result caching. The selected parts for each area were model, infra, wire, wire-js, surface, config and verified.

| Check | Suite runs | Cases | Result |
|---|---:|---:|---|
| All seven util-data parts | 26 | 114 | Passed |
| All seven research parts | 57 | 386 | Passed |
| All seven library parts | 102 | 683 | Passed |
| Architecture | 10 | 20 | Passed |
| Complete server | 126 | 1,040 | Passed |
| Total | **321** | **2,243** | **Zero failed or ignored** |

The final research contribution suite passed 15 cases, including all three original export boundaries on both
twins, successful redirects, retained-history rollback, duplicate-slug refusal, distinct history clocks and
ordered one-row pagination. The pure text tests also distinguish an insertion's empty base vector from
replacement of an actual blank line. The first full matrix passed every non-server selection, then its server
format gate observed an unfinished test edit and returned `[E-FORMAT] server (test)`. After formatting and freezing
the source, root compilation, every research part, architecture and the complete server suite passed again.
The final source contains the reviewed typed duplicate-slug refusal and lossless conflict-line vectors.

The invocations used `sbt --server -batch` to retain the test environment. All databases were scratch names
ending `_test` on `127.0.0.1:55473`. Library-infra suites ran serially through a transient sbt setting; server
forks used transient `-Djava.awt.headless=true`. No timeout, assertion, test or enforcement setting was disabled.
The enabled real converter test passed from a temporary project using the prepared interpreter, with bytecode
writes disabled and offline dependencies. No Python package was installed or upgraded.

`scripts/enforcement/format-check.sh` passed its parse-error canary and tracked-source check. The written-import
audit inspected all 15 changed Scala files with zero mismatches; `git diff --check` passed. Logs are
`target/m8-s5c-final-gates.log`, `target/m8-s5c-final-recheck.log`, `target/m8-s5c-format-last.log` and
`target/m8-s5c-imports-last.log`. No further implementation blocker or owner decision is needed for S5c.
The work remains local on `m8-s5c`, without a push. Commits contain PGP signature packets. Local verification
could not read the GPG trust database (`Operation not permitted`); escalation returned `approval request failed`.

Commit boundaries, with paths relative to each named part's Scala source/test root:

| Subject | Files |
|---|---|
| Add research ancestry and three-way text decisions | research-model `articles/ArticlePlan.scala`, `articles/TextMerge.scala`; model tests `ArticlePlanSuite.scala`, `TextMergeSuite.scala` |
| Carry research exchange records through owner services | research-model `articles/{Article,ArticleExchange,ArticlePlan,ArticleService,ResearchReferrer,ResearchState,TextMerge}.scala`, model test `TextMergeSuite.scala`; research-infra `articles/PostgresArticleExchange.scala`, `data/ResearchExchange.scala`, `stored/ResearchLine.scala`; server `BundleWiring.scala`, `histmersionServer.scala`, test `ResearchContributionSuite.scala` |
| Record S5c research owner acceptance | `rewrite/m8/acceptance.md` |

Code commits are `d3798ac73b` (pure decisions) and `50bbcaca13` (owner integration and shared evidence).

## 37. S6 — detached merge planning and verified decisions

S6 implements the generic planner in util-data-model, its database-backed composition and in-memory twin,
streamed file planning and detached contributions from library, catalogue, research, goals/worklists and
identity. The implementation was read from master and re-expressed through the rewrite's owner services.
No master Scala was copied. Planning gathers one consistent owner snapshot, materializes pure plan inputs
outside the transaction and returns decisions and detached effects without writing database rows.

The pipeline handles UID/redirect/ledger ancestry, tombstones, DOI/fingerprint/scored matching, deterministic
ties, citekeys and aliases, field and body questions, conditional owned-record questions, findings, article
history and three-way text, place/period/event folds, attestation anchors, goals/worklists, renames, editions,
remembered choices, invalid/stale answers, dependencies and import/apply requirements. Diff3 and matching
remain unverified inputs to the verified selection and ancestry decisions. Product adapters invoke the shipped
verified functions; no new verified part or architectural edge was required.

`MergePlannerContractSuite` runs the same eight cases across PostgreSQL and SharedState-backed memory. It
checks repeatability and no writes, ambient `Transactor.atomically` visibility and rollback, refusal of a
snapshot's attempted write upgrade, and materialization failure without row effects. Owner contracts retain
the same transaction and total-order rules. Bundle reads stage bounded blob chunks in temporary leases and
read requested texts outside database transactions. The archive reader and export volume checks also pass.

### Original answers and owner rounds

`MergePlanOracleSuite` passes 17 cases: all 16 scenarios plus coverage of their exact headings. It reproduces
all **24,602 lines** of `oracle/merge/plans.txt`, including issue IDs, plan hashes, row and array order,
resolution refusals, requested inputs, final projections and planned effects. The answer's SHA-256 remains
`ace23cc188353ed5931cfc8bc2ed465d96e521fa993873832f2021e4c5d57ba4`.

Both native stores reproduce the library's two, research's two and catalogue's three recorded domain rounds.
The tests execute compact source and owner mutations through services, retain shared identities/history
through owner ports, and plan native bundles or detached native snapshots. They check repeated hashes and
unchanged stores. Catalogue round two activates the conditional anchor question when the incoming body is
selected; round three answers it. Library and research also check the original raw issue IDs and ordering.
Catalogue uses the original semantic issue normalization for volatile home record IDs.

The catalogue replay exposed and fixed shared place renames being reversed in incoming event references,
the order of automatic merge notices, and missing reference metadata. Catalogue now contributes seed counts
and ID digests to both exports and planning. Incoming queue and retained article-version clocks preserve their
wire spelling so decoding does not replace a foreign ancestry revision. Both native contracts cover the
original six-digit timestamp representation.

The execution ledger credits **311 sections**: all 304 planner subsections and the seven nonmedia domain
plan blocks. Each credited block executes the implementation and checks the original section digest.
The ledger removes S5d only from these media-free inputs. Every answer, recorded request/response and artifact
digest remains unchanged; only execution metadata changes. No import, persisted session or actual merge-apply
section receives S6 credit. Those operations remain S7–S9 work.

Media remains an explicit dependency on M7 S10/S5d. Its rules can implement the same `Carried.Planned` owner
contribution as the other domains; the generic planner contains no fake media rules. None of the 16 pure
planner scenarios requires media rules. These exact domain sections remain `notYet`, with S5d retained:

- `media/exchange.txt` — `# the plan, round 1`
- `media/exchange.txt` — `# the plan, round 2`

### Final local gates

The final fresh sbt process passed all six verification tasks, root `Test/compile`, then `testOnly *` for all
34 generated parts of util-data, library, catalogue, research and automation, architecture and the complete
server. Every generated JVM and Scala.js wire part was included. Library-infra suites ran serially through
a transient sbt setting; server forks ran headless. No test, assertion, timeout or enforcement setting was
disabled. The pinned JDK was used, without Metals.

| Area | Suites in final reports | Cases | Failures/errors/skips |
|---|---:|---:|---:|
| util-data | 37 | 187 | 0 |
| library | 103 | 689 | 0 |
| catalogue | 68 | 483 | 0 |
| research | 57 | 386 | 0 |
| automation | 3 | 4 | 0 |
| architecture | 10 | 20 | 0 |
| server | 132 | 1,128 | 0 |
| Total | **410** | **2,897** | **0** |

The full server invocation initially omitted `HISTMERSION_TEST_CONVERTER=true`, so its optional real converter
suite was ignored. The subsequent enabled `server/testOnly *RealConverterDbSuite` passed its one case and
replaced that ignored report. The table describes the final reports, not a claim that the first invocation
had no ignored suite. The real converter used the prepared temporary project with bytecode writes disabled
and offline dependencies. No Python package was installed or upgraded.

Focused required suites also pass: `MergePlannerSuite` 14 cases, `PlanRunsSuite` four, `Diff3Suite` five,
`SelectionLawSuite` four, native library planning 28, native automation 22 and native research 23. Generated
laws run 1,000 successful selections per selection/ancestry property and 100 per issue/input-ordering property,
covering invalid rename/fold refusal, fold idempotence, ancestry relabeling, Unicode ordering and repeated
decisions/hashes.

All databases were scratch names ending `_test` on `127.0.0.1:55473`; file staging used temporary directories.
The full logs are `target/m8-s6-final-gates.log` and `target/m8-s6-final-converter.log`. The complete focused
ledger execution is in `target/m8-s6-ledger-checks.log`.

The [verification report](s6-verification.md) records the source commit/tree, toolchain and native solver
versions, cache-off command/configuration, every part's VC counts and SHA-256 digests of the preserved JSON
reports. Util-data has 296 valid conditions (282 `Valid`, 14 `Trivial`), with no cached, invalid, unknown or
timed-out verdict. Kernel, jobs, library and research also pass fresh; transitive conditions are not summed.

`bash scripts/enforcement/format-check.sh` passes the parse-error canary and tracked-source check.
`ImportConventions.scala --check` inspected all 111 changed Scala files with zero mismatches.
`git diff --check` passes. Logs are `target/m8-s6-final-format.log` and `target/m8-s6-final-imports.log`.
No enforcement file, canary, compiler-plugin rule or suppression changed. No additional owner decision or
implementation blocker remains for the nonmedia S6 scope. CI was not run and nothing was pushed.

### Commit boundaries and file ownership

The 52 implementation/evidence commits through `5c3e3bf818` are separately signed. Their exact subjects and
per-commit file lists are recorded in `target/m8-s6-commit-manifest.txt`, reproducible from this branch with:

```sh
git log --reverse --format='commit %h%nSubject: %s%n' --name-only 4748534f4d..HEAD
```

The principal file groups are:

| Scope | Files relative to the named part's Scala source/test root |
|---|---|
| Generic orchestration and decisions | util-data-model `exchange/{MergePlanner,MergePlans,MergeRule,PlanRun,PlanRuns,PlanRules,PlanQuestions,PairQuestions,BundlePlan,PlanRelabels,PlanFolds,PlanMerge,SourcePair,SourceFate,MatchWeights,Diff3,MergeSettings,MergeHistory,PlanMatches,PlanRequirements}.scala` and their suites |
| Verified decisions and adapters | util-data-verified `exchange/{Ancestry,Mapping,Selection}.scala`; util-data-model `exchange/{BundlePlan,PlanRelabels,PlanFolds}.scala` and generated law suites |
| Snapshot/file/configuration ports | util-data-infra `exchange/{StoredBundles,StoredPlans}.scala`, `stored/exchange/PlanningRows.scala`; util-database-infra `PostgresTransactor.scala` and shared transaction contracts; util-identity `OriginService.scala` and its shared contract; util-data-config `MergeConfig.scala` and its suite |
| Library contribution | library-model `data/LibraryPlan.scala` and matching/text decisions; library-infra `data/LibraryExchange.scala` and carried DTO adapters; native planning contract and domain replay suites in server tests |
| Catalogue contribution | catalogue-model `data/CataloguePlan.scala`, owner place/period/event/attestation plans; catalogue-infra `exchange/{CatalogueExchange,CataloguePlanning,CatalogueEncoding,CatalogueRelations,GeometryMatch}.scala`, carried/geometry adapters; native server contribution and replay suites |
| Research and automation | research-model `data/ResearchPlan.scala`, `articles/TextMerge.scala`; research-infra `data/ResearchExchange.scala`, `stored/ResearchLine.scala`; automation-model `data/AutomationPlan.scala`; automation-infra `data/AutomationExchange.scala`, `stored/{GoalLine,QueueLine}.scala`; shared native server suites |
| Live composition and unchanged replay | server `BundleWiring.scala`, `histmersionServer.scala`, identity contribution/protocol; test `MergeOracleFixture.scala`, `MergeOracleView.scala`, `MergePlanOracleSuite.scala`, `DomainPlanOracle.scala`, `DataOracle.scala`, `DataOracleSuite.scala`, native domain suites; only resource metadata `oracle/m8/ledger.jsonl` |
| Final report commit | `rewrite/m8/acceptance.md`, `rewrite/m8/s6-verification.md` — subject: `Record S6 planner and cache-off verification evidence` |

## 38. S6 — rebase onto landed S5 and current next

On 2026-12-15, the 53 commits after `4748534f4d` were rebased onto `next-base`
`f40908037a6385b17eab47d1c78a017a53e54517` with `git rebase --gpg-sign --onto next-base 4748534f4d m8-s6`.
The resulting source tip is `1ca85f3dea880b44387f21df5b8e4caf87b17af9`. There were no conflicts or code
adaptations: `git range-diff 4748534f4d..1c332afe10 next-base..1ca85f3dea` marks every patch equal.
All 53 commits contain PGP signature packets. Local cryptographic verification could not open the GPG trust
database (`Operation not permitted`); the escalation returned `approval request failed`.

The diff from `next-base` is empty for `project/enforcement`, `modules/enforcement-rules`,
`modules/enforcement-canaries` and `.github`. No original oracle answer changed. The only post-rebase edit
in this evidence commit is this section of `rewrite/m8/acceptance.md`.

Root `Test/compile` passed under pinned GraalVM 25.6.5.1, Java 25.0.5.1, sbt 2.1.2 and Scala 3.10.2-RC2.
The fresh server inherited `-Djava.awt.headless=true -Dhistmersion.verify.fresh=true`. Cache-off verification
passed for kernel (149 Valid, one Trivial), jobs (207 Valid, six Trivial), util-data (282 Valid, 14 Trivial),
library (498 Valid, 23 Trivial) and research (1,008 Valid, 24 Trivial). Every report has zero cached, invalid,
unknown or timed-out verdicts. Automation passed with zero verified declarations. The production law suites
also ran in the following matrix; the Stainless pins and solver configuration remain those in the S6 report.

`testOnly *` passed for every generated part of util-data, library, catalogue, research and automation,
including all JVM and Scala.js wire parts, then architecture and the complete server. Library-infra ran
serially through `set LocalProject("library-infra") / Test / parallelExecution := false`. The real converter
was enabled and passed in the full server invocation, using the existing prepared temporary project with
offline dependencies and Python bytecode writes disabled. Database targets were exclusively scratch
`*_test` databases on `127.0.0.1:55473`.

| Area | Fresh suite reports | Cases | Failures/errors/skips |
|---|---:|---:|---:|
| util-data | 37 | 187 | 0 |
| library | 103 | 689 | 0 |
| catalogue | 68 | 483 | 0 |
| research | 57 | 386 | 0 |
| automation | 3 | 4 | 0 |
| architecture | 11 | 23 | 0 |
| server | 132 | 1,128 | 0 |
| Total | **411** | **2,900** | **0** |

Only reports written by this invocation are counted; older reports from removed suites are excluded.
The log independently records the same 411 suite completions and 2,900 cases, with zero failed or ignored.
`MergePlanOracleSuite` passed all 17 cases, the native library planning contract passed 28 and catalogue
planning passed 14. `bash scripts/enforcement/format-check.sh` passed its parse-error canary and tracked
source check with the pinned JDK; `git diff --check` passed. No test or enforcement setting was disabled.
CI was not run and nothing was pushed. S5d media dependencies retain the exact pending headings in §37.

## 39. S5d media contribution and both S6 media rounds (2026-12-16)

Stacked on the validated `m7-s9` head `69d172d8f9dd748a8f2b632629b1b413142f7f58`, with the
landed S6 planner in `next-base`. `MediaCarried` now implements `Carried.Planned`: it gathers local
figure/link metadata and owner references in one ambient shared read transaction, then materializes
pure `MediaPlan` inputs after that snapshot closes. Composition supplies the existing `Bundle.Codec`
port. No dependency edge, enforcement source or compiler setting changed.

The adapter retains M7 S10's original-byte access and source-only carried entries. Equal hashes in
folded sources keep local figure identities and metadata; semantic links follow those folds. Taken
names use the deterministic collection suffix and reserve earlier choices; selected incoming bodies
receive the corresponding rename effects. Caption conflicts remain generic ancestry decisions.
No covers, provider assets, thumbnails, media links or checks are carried.

The second media phase also folds semantic links after library-owned finding identities are localized.
A native source/finding/figure/link folding scenario exercises that owner ordering on both twins.

`MediaContributionSuite` runs the same shared/later entry, metadata, bounded blob and fold contract on
both twins. Its new assertions exercise the detached adapter, local-metadata retention, semantic-link
folds, repeated materialization and unchanged owner state. The original archive projections retain
their full target UID coverage and SHA-256/byte comparisons.

`MediaDomainPlanSuite` rebuilds shared state through source creation/licensing, figure uploads, metadata
patches, licence inheritance and semantic-link services on both twins, then diverges through the owner
write services. Recorded archives supply stable identities; captured upload requests supply original
bytes. It restores no later checkpoint and writes no desired final rows. The focused native bundle
composition is library/media/identity; catalogue targets without a local catalogue owner remain labels.
Shared import ancestry comes from the actual owner snapshots. Native exports go through
`StoredBundles` and `MergePlans.planFile`, with the registered production owner planning adapter.

Both unchanged `media/exchange.txt` plan headings compare in full, including the original raw caption
conflict issue ID, decisions, counts, source matches and rename information. The collection-name mask
matches master's existing short-instance-ID normalization. Repeated plans retain their hash, and
before/after native exports prove that planning writes nothing. Only those two ledger rows change from
`notYet` to `same`; their original hashes, dependencies and answer bytes remain unchanged. The shared
execution-credit test now accounts for 313 completed sections. Sessions, import/apply/ledger and final
incremental rows retain their existing S7/S8/S9 ownership. The Kindlings gaps and M9 hold are unchanged.

### Commit ownership

- `69d172d8f9` — **Keep media exports registered beside the landed planner**: the server's
  `BundleWiring.scala` and `histmersionServer.scala`, plus `rewrite/m7/acceptance.md`. This is the
  validated rebase head for PR #565.
- `fc9620d8e5` — **Register detached media planning with owner snapshots**: media-model's
  `data/MediaPlan.scala`; media-infra's `data/MediaCarried.scala` and `data/MediaPlanning.scala`;
  the two server composition files above; and `server/MediaContributionSuite.scala`.
- **Complete media folds and replay both native plan rounds**: media-model's `data/MediaPlan.scala`
  completes link folds after other owners localize their targets. Server tests are
  `MediaDomainPlanSuite.scala`, `MediaContributionSuite.scala` and `DataOracleSuite.scala`; the
  remaining files are `oracle/m8/ledger.jsonl` and this acceptance record.

### Final local checks

The final source state passed root `Test/compile` and all 28 `testOnly *` tasks in one invocation:
29 successful sbt tasks, 448 suite executions and 3,193 cases, with zero failures, errors or ignored
cases. Test result caching was bypassed. The pinned runtime was GraalVM CE 25.6.5.1 (Java 25.0.5.1)
with sbt 2.1.2 and headless AWT. Every database suite used scratch `*_test` databases on
`127.0.0.1:55473`; the real converter fixture was enabled and its existing project explicitly configured.

Each project below ran `<project>/testOnly *`. The M7 column records the separate validated rebase;
its converter fixture rerun is documented in M7 acceptance. The final M8 matrix passed without a rerun.

| Project | M7 cases | M8 cases | Result on both branches |
|---|---:|---:|---|
| `media-model` | 71 | 71 | passed |
| `media-infra` | 40 | 40 | passed |
| `media-wire` | 20 | 20 | passed |
| `media-wire-js` | 20 | 20 | passed |
| `media-surface` | 4 | 4 | passed |
| `media-config` | 15 | 15 | passed |
| `util-data-model` | 86 | 86 | passed |
| `util-data-infra` | 77 | 77 | passed |
| `util-data-wire` | 10 | 10 | passed |
| `util-data-wire-js` | 10 | 10 | passed |
| `util-data-surface` | 0 | 0 | completed; no test classes |
| `util-data-config` | 4 | 4 | passed |
| `util-data-verified` | 0 | 0 | completed; no test classes |
| `library-model` | 172 | 172 | passed |
| `library-infra` | 324 | 324 | passed |
| `library-wire` | 44 | 44 | passed |
| `library-wire-js` | 44 | 44 | passed |
| `library-surface` | 81 | 81 | passed |
| `library-config` | 21 | 21 | passed |
| `library-verified` | 12 | 12 | passed |
| `catalogue-model` | 51 | 51 | passed |
| `catalogue-infra` | 343 | 343 | passed |
| `catalogue-wire` | 12 | 12 | passed |
| `catalogue-wire-js` | 12 | 12 | passed |
| `catalogue-surface` | 69 | 69 | passed |
| `catalogue-config` | 9 | 9 | passed |
| `architecture` | 24 | 24 | passed |
| `server` | 1,614 | 1,618 | passed |
| **Total** | **3,189** | **3,193** | **zero failures or ignored cases** |

Root `Test/compile` passed separately on M7 and again on the final M8 source state. The staged
`bash scripts/enforcement/format-check.sh` passed its negative canary and every tracked source on
both branches. The final import audit inspected all eight changed Scala files with zero mismatches;
the M7 audit inspected its two changed composition files. `git diff --check` passed.
`just -f docs/Justfile build` passed with no issues. The build's pre-existing
`fatal: No names found, cannot describe anything.` version lookup was nonblocking.

The focused final contribution/planning invocation passed eight cases: four shared/later projection
contracts and four native planning cases across both twins. The complete matrix subsequently repeated
them. No oracle answer, snapshot or contract was re-recorded. The media answer retains SHA-256
`9a77ce6a21e006f972dae11aef5b7740512afa11a3617145cf4df0b1e9420229`. Commits were created with `-S`;
the lane history retains PGP signature headers. No enforcement file changed. There are no implementation
blockers or new design decisions. CI was not run and nothing was pushed.

### Scratch cleanup approval failure

The temporary source directory `target/m8-s5d-work/` was deleted. The 37 task logs (8,348,845 bytes) matching
`target/m8-s5d-*.log` remain: automatic approval rejected the wildcard cleanup and the elevated retry
listing those exact verified files. Both failed before execution with
`Rejected("approval request failed")`, without a further reason. No alternate deletion mechanism was
used. Removing those logs remains blocked by approval review; the source work and validation are complete.
## 39. S7 — resolution and session work, stopped at strict stored decoding

`m8-s7` starts at the validated S6 evidence commit `39370e2e55`. Commit `c2a9433c9d`,
`Define merge resolution precedence and editable templates`, adds domain `exchange/Resolution.scala`
and `ResolutionSuite.scala` in util-data-model. It preserves complete-answer override precedence, optional
edition/bundle overrides, foreign-bundle refusal, flag argument separators, conditional/default/policy
template lines and lossless YAML replacement-text chomping. Its five pure cases pass.

The next coherent change adds `Session.Service`, PostgreSQL persistence and its in-memory twin. Session
updates require the exact previous timestamp, compare-and-set in SQL, take the maintenance permit and join
the ambient shared transaction. Timestamps retain PostgreSQL microsecond precision and advance beyond a
frozen or regressing clock. The stored resolution shape represents the existing schema's `{}` as absent
optional resolution/policy fields; it has no constructor defaults. Derivable mappings use Chimney.

Util-data-model and util-data-infra compile. `SessionSuite` passes two pure cases. One shared
`SessionContractSuite` passes all ten database/memory cases: full Unicode/text round trips, absent sessions,
strict revisions and stale writers, outer rollback and visibility, maintenance admission and refusal to
upgrade a read-only ambient snapshot. Tests connect only to `127.0.0.1:55473` scratch `*_test` databases.

**S7 is blocked and is not complete.** `ResolutionRowSuite` passes the valid/empty-object round trip but
fails its malformed/unknown-fields case with the exact input `{"unknown":1}`: the default derived codec
ignores that key and produces an empty resolution. The failing assertion is retained. The final focused
invocation is `util-data-infra/testOnly *ResolutionRowSuite`: two cases, one failed, none ignored.

The direct strict derived-codec attempt produced this compiler diagnostic:

```text
[E-SCHEMA] a second JsoniterConfig: codecs and schemas share the one in wire-kernel
(rewrite/design/kernel.md §6)
```

The rejected declaration was `given config: JsoniterConfig = JsoniterConfig.default.withSkipUnexpectedFields(false)`
on the stored resolution companion. It is not retained. The task forbids enforcement edits and requires a
stop when one is needed. Stored JSON must decode its own shape without silently replacing unrecognized data
with an empty session; a manual codec or an unguarded second configuration is not substituted.

Proposed owner prerequisite: move the existing shared JSON configuration into `boundary-json`, re-export it
from `wire-kernel`, and adjust E-SCHEMA's single permitted home in a separate enforcement change. Both infra
and wire-kernel already depend on boundary-json. Stored and wire derivations can then consume the same
strict configuration without another module edge or a second local configuration. Proposed subject:
`Share strict JSON configuration with stored codecs`. This is a proposal, not an adopted rule change.

The session change's file ownership, relative to each part's Scala source/test root:

| Scope | Files |
|---|---|
| Domain session and revisions | util-data-model `exchange/Session.scala`, `exchange/Bundle.scala`; test `exchange/SessionSuite.scala` |
| PostgreSQL and stored shapes | util-data-infra `exchange/PostgresSessionRepository.scala`, `stored/exchange/{ResolutionRow,SessionRow}.scala` |
| Shared contract and retained refusal | util-data-infra tests `exchange/SessionContractSuite.scala`, `stored/exchange/ResolutionRowSuite.scala` |
| Acceptance and blocker evidence | `rewrite/m8/acceptance.md`, this section |

The staged-file format check passes its canary and all tracked sources. The written-import audit inspects
all ten changed Scala files with zero mismatches; `git diff --check` passes. These checks do not override the
failed stored-decoding test. The complete root compile/test matrix was not repeated for incomplete S7;
§38 remains the complete validation of S6 before this branch.

Still unimplemented in S7: strict stored-resolution decoding, merge/decision/ledger history services and
their stable queries/contracts, resolution-file parsing, production planning/session/history REST and MCP
operations, CLI file/flag projections, read equivalence and S7 ledger credit. Unused surface/parser drafts
were removed. No original answer or execution-ledger row changed. Media's `media/exchange.txt` headings
`# the plan, round 1` and `# the plan, round 2` remain pending on S5d exactly as recorded in §37.
No enforcement source, library allowance, canary or suppression changed, and nothing was pushed.

## 40. S7 — shared strict decoding adopted; YAML boundary prerequisite

Owner decision 2026-12-15 adopts one shared configuration home. The signed `shared-json-config` commit
`d8c0bb66af` moves the existing default and strict givens to `kernel.boundary.json.WireConfig` in
`boundary-json`, already depended on by every infra part and `wire-kernel`. Consumer imports and native
metadata point directly there; E-SCHEMA admits configuration givens only in that part. Its unit case proves
the new home is admitted and the old home refused, and a new wire-kernel canary refuses another config.
The original Kindlings separation compatibility fixture remains unchanged: that probe deliberately disables
the Histmersion plugin and needs its literal configuration to reproduce the compiler failure.

The prerequisite branch starts at `next-base` `3d21bd1b99`. Validation with the pinned GraalVM Java 25.0.5.1
and sbt 2.1.2 passed root `Test/compile`; `testOnly *` for all importing parts on JVM and Scala.js
(`boundary-json`, `wire-kernel`, catalogue/library/media/personal/research wire, and util
basemap/data/jobs/log/plugins/settings wire); all eleven architecture suites; all 237 enforcement-rule
cases; all 160 cases across the four canary suites; and all eight build canaries (E-ALTERNATIVE,
E-ASSETCOMMENT, E-FORMAT, E-GRAPH, E-LIB, E-MIG, E-PLUGINSCAN, E-STYLESHEET). The staged-file format check,
the import refactor's fixture/idempotence check, the 122-file written-import audit and `git diff --check`
also passed. Initial test-fixture placement and compatibility-fixture attempts were corrected before the
commit; no compatibility assertion or compiler flag was changed.

`m8-s7` was rebased onto that prerequisite with GPG signing. `git range-diff` matches all 56 original
patches unchanged; the former S7 heads become `fc152f2cf6` and `c10fb23112`. There was no WIP commit to
replace and no conflict. Stored `ResolutionRow` and its nested answer/policy shapes now import
`WireConfig.Strict.given`. `SessionRow` delegates to this decoder. The regression checks both the resolution
and session-row paths for malformed input and unknown keys at the root and within nested objects; `{}`
still decodes as the schema's empty resolution. There is no local config or decode fallback.

Fresh `util-data-model/compile` and `util-data-infra/compile` passed. `util-data-model/testOnly *` passed
all 103 cases across sixteen suites. `util-data-infra/testOnly *` passed all 89 cases across seventeen
suites, including both `ResolutionRowSuite` cases and the ten shared session contract cases. Database
tests used only scratch names ending `_test` on `127.0.0.1:55473`; the real backup and volume cases ran.
The new pure session-row check uses `Time.now` with a fixed clock; attempts to use private constructors
were corrected before this successful run.

Final root `Test/compile` and all eleven architecture suites passed on the rebased tree after the probe
was removed and a fresh sbt server discarded its source setting. The staged-file format check, the
two-file written-import audit and `git diff --check` passed. No further enforcement files changed.

**S7 remains incomplete and stops at another enforcement prerequisite.** Its resolution-file adapter belongs
to util-data-infra, which cannot currently see the existing YAML boundary. A temporary source probe added
only to that part's unmanaged source directories produced this sbt diagnostic:

```text
[E008] Not Found Error
import kernel.boundary.yaml.Document
value yaml is not a member of com.histmersion.kernel.boundary
(util-data-infra / Compile / compileIncremental) Compilation failed
```

`Architecture.yamlWriters` contains only library and research. `YamlEdgesSuite` asserts exactly
library-infra, research-infra and CLI as boundary consumers. A separate enforcement-only change must admit
util-data-infra and update the matching architecture assertion before the data-owned YAML resolution-file
adapter can be built. Proposed subject: `Allow data resolution files to use the YAML boundary`.
This task forbids further enforcement edits, so those files were left unchanged. The temporary probe was
removed and its transient sbt setting discarded before final validation.

The strict-row change owns only util-data-infra `stored/exchange/ResolutionRow.scala`, its
`ResolutionRowSuite.scala`, and this evidence section. Proposed subject:
`Decode stored merge resolutions with the shared strict config`. History services, resolution-file
parsing, production plan/session/history surfaces, CLI projections and S7 replay credit are not claimed.
The original master answers and execution ledger are unchanged. Media's `# the plan, round 1` and
`# the plan, round 2` headings remain pending on S5d. Nothing was pushed.

## 41. S7 — refreshed prerequisites and YAML resolution files

The shared JSON prerequisite was rebased onto `next-base` `3ef1e9017d` as one signed commit,
`2b59b7ac3f`. The library import conflict retains next's current request shape. Four media wire sources
added after the original branch now import the configuration from boundary-json too. Root `Test/compile`,
all 26 importing JVM/Scala.js part selections, eleven architecture suites (23 cases), all 237 compiler-rule
cases, all 160 cases across the four canary suites, all eight build canaries, the relocation fixture and
idempotence check, the 127-file application import audit and staged-file format check passed. An initial
disconnected server and an older-JDK restart were discarded. A Hearth termination during an unchanged
plugin expansion passed after a focused clean rebuild; the first retry had reused sbt's cached failure.

S7's 57 commits were replayed with signatures over this prerequisite. Range comparison retains 55 patches
unchanged; one differs only in import context and the composition conflict keeps both next's media settings
and S6's merge settings. The owner's unchanged YAML-edge patch `7410244f3b` is cherry-picked as
`e74299816e`. It remains a separate prerequisite commit, with its original message and patch.

`YamlResolution` now implements `Resolution.File` through boundary-yaml. Plain-document reading distinguishes
invalid YAML and non-mapping roots from empty files, preserves null-valued keys for unknown-field checking,
and retains empty scalar text. Existing note parsing keeps its behavior. Resolution parsing preserves bundle
identity, edition policy, sorted decisions and replacement-text bytes; it accumulates malformed/unknown
fields and missing decisions. Flags still override whole file answers. Templates round-trip empty text,
Unicode, indented content and zero, one or multiple trailing newlines.

The parser step owns boundary-yaml `Document.scala` and `DocumentSuite.scala`, util-data-infra
`exchange/YamlResolution.scala` and `exchange/YamlResolutionSuite.scala`, and this evidence section.
Its proposed subject is `Parse YAML merge resolutions through the shared boundary`.
With pinned GraalVM Java 25.0.5.1, boundary-yaml passed ten cases, util-data-model passed all sixteen suites,
util-data-infra passed eighteen suites / 97 cases, root `Test/compile` passed, and all eleven architecture
suites passed. Database tests used only scratch names ending `_test` on `127.0.0.1:55473`; real backup,
restore and volume cases ran. Initial fixture argument-name errors were corrected before this successful
run. No original answer or execution-ledger row changed, and no additional enforcement source changed.

## 42. S7 — typed planning and session boundaries

The wire step adds `api.data.exchange.Merge` with strict plan/resolution/session inputs, derived codecs and
schemas, and complete issue, match, comparison and geometry response records. `MergeEncoding` converts
the domain values with Chimney and explicit lifts where newtype names differ. Plans include editable
`template` text and an `ok` verdict for client projections. These two additions are asserted separately;
the remaining fields compare with the existing proven planner view. The comparison keeps every array in
its returned order, treats omitted optional fields as null, and checks equivalent timestamp instants.

`MergeControllers` plans kept, content-addressed bundles, checks the file's bundle identity, combines
supplied selections then file selections then flags, and delegates revision-checked session reads/writes
to the existing service. Independent input failures are accumulated. Planning and YAML parsing leave
sessions unchanged. The fixture lends controllers within its service scope rather than returning captured
capabilities.

File ownership for `Define typed merge planning and session boundaries`:

| Part | Files relative to its Scala source/test root |
|---|---|
| util-data-wire | `api/data/exchange/Merge.scala`, `api/data/exchange/MergeCodecSuite.scala` |
| util-data-surface | `util/data/exchange/MergeEncoding.scala`, `util/data/exchange/MergeControllers.scala` |
| server tests | `server/MergeProjectionSuite.scala`, `server/MergeSessionContractSuite.scala`, `server/MergePlanSurfaceSuite.scala` |
| evidence | this section |

With pinned Java 25.0.5.1, both wire platforms passed all four suites / fifteen cases, including five new
codec cases on each. Surface compilation passed. The server selections passed five projection cases,
ten shared PostgreSQL/InMemory session cases and two native kept-bundle planning cases. The latter prove
stable repeated planning, flag/file precedence, no session writes, wrong-bundle refusal and accumulation
of three independent YAML/flag errors. Database cases used only scratch `_test` names at
`127.0.0.1:55473`. Initial primitive-constructor, explicit-conversion, fixture-warning and capture-signature
errors were corrected before these successful selections. No original answer or execution-ledger row changed.

## 43. S7 — typed merge-history reads and stored reports

`History` provides list, prefix lookup and ledger reads over the data-owned merge tables. Its database
implementation and in-memory twin share one eight-case contract. Both retain descending instant/unsigned
UUID ordering for merges, code-point ordering for remembered decisions, and the ledger's recent versus
kind/UID orders before limiting. A supplied merge is checked even when a UID selects the ledger rows.
UID aliases, labels and redirect counts enter through an owner port; data performs no cross-owner SQL.
Labels are keyed by both record kind and UUID. Live owner adapters and history surfaces follow separately.

`Report` represents imported and applied historical results without live planner inputs. The owned strict
`ReportRow` decoder preserves the nineteen tally counters, issue details, resolution decisions, replacement
text and diagnostic metadata. An incomplete variant, unknown field, invalid vocabulary or malformed JSON
is a contextual `merges.report` refusal; there is no fallback to another variant or an empty result.

File ownership for `Read merge histories with matching twin query orders`:

| Part | Files relative to its Scala source/test root |
|---|---|
| domain-kernel | `domain/kernel/entity/Id.scala`, `domain/kernel/entity/IdOrderSuite.scala` |
| util-data-model | `util/data/exchange/History.scala`, `Report.scala`, `HistorySuite.scala` |
| util-data-infra | `util/data/exchange/PostgresHistoryRepository.scala`, `util/data/stored/exchange/HistoryRows.scala`, `ReportRow.scala`, `util/data/exchange/HistoryContractSuite.scala`, `util/data/stored/exchange/ReportRowSuite.scala` |
| evidence | this section |

The focused checks pass two identity-order cases, five pure history cases, eight shared history cases and
five stored-report cases. The full model selection passes seventeen suites. A full infra run initially
failed seven backup/maintenance cases because the sbt server lacked `pg_dump` on PATH. Restarting it with
the pinned JDK and PostgreSQL tool directory passes all twenty infra suites, including real backup,
restore and volume cases. Scratch databases use only `_test` names at `127.0.0.1:55473`. These are history
contracts, not credit for replaying an oracle write. No original answer or execution-ledger row changed.

After the kind/UUID label-key regression was added, fresh focused history/report selections, root
`Test/compile`, all eleven architecture suites, staged formatting and the ten-file import audit pass.
An intermediate root run caught the not-yet-formatted contract edit; formatting it and rerunning the
root gate corrected that failure. No enforcement source or configuration changed in this step.

## 44. S7 — owner-backed history labels and redirect accounting

`HistoryNames` resolves UUIDs and current or former source keys, decorates ledger rows by record kind and
UUID, and delegates redirect reads/counts to identity's `Alias.History`. The latter has a database service
and an in-memory twin over the existing identity state. Finding, place, period, event, goal and queue
lookups fetch only the requested UUIDs through their owners. Sources, articles and assets reuse existing
bounded owner lookups. Article versions, asset links and attestations retain master's absent ledger label.
Queue labels retain sixty Unicode characters by default, rather than sixty UTF-16 code units.

History list/ledger defaults and the queue-label budget are positive configuration values with environment
overrides and settings metadata. Their defaults remain 50, 200 and 60. The additions are documented in the
user guide and migration §6, and the settings contract checks their complete metadata. Its original
`settings.json` capture is unchanged. An initial full settings selection caught the missing accounting
and descriptions; the corrected eleven-suite selection passes. Descriptions in `reference.conf` are
functional metadata read into the settings catalogue.

File ownership for `Resolve merge history labels through owner read ports`:

| Part | Files relative to its Scala source/test root |
|---|---|
| identity | `util/identity/Alias.scala`, `util/identity/PostgresAliasHistory.scala` |
| library | `domain/library/findings/exchange/FindingExchange.scala`, `PostgresFindingExchange.scala` |
| catalogue | `domain/catalogue/{places/PlaceExchange,periods/PeriodExchange,events/EventExchange}.scala` and their three `Postgres*Exchange.scala` repositories |
| automation | `domain/automation/{goals/GoalService,worklists/QueueService}.scala`, `PostgresGoalRepository.scala`, `PostgresQueueRepository.scala` |
| data | `util/data/exchange/History.scala`, `PostgresHistoryRepository.scala`, `HistoryContractSuite.scala`; `config/data/HistoryConfig.scala`, `HistoryConfigSuite.scala` |
| settings | `reference.conf`, `config/settings/SettingsContractSuite.scala` |
| server | `server/HistoryNames.scala`, `HistoryNamesContractSuite.scala`, `AliasHistoryContractSuite.scala`, `CatalogueContributionSuite.scala` |
| documentation | this section, migration §6, the backup/bundle guide's settings table |

The data history contract now also proves that damaged stored reports and resolutions identify the
correct `merges` column, without a fallback. Fixture decision vocabulary is bound as a parameter. The
native fixture lends its shared history capability within the existing world scope; initial capture
classification diagnostics were corrected without changing compiler flags or rules.

All checks use pinned Java 25.0.5.1 and scratch `_test` databases at `127.0.0.1:55473`:

| Check | Result |
|---|---|
| `util-identity-model/testOnly *`; `util-identity-infra/testOnly *` | pass: 4 and 6 suites |
| `automation-model/testOnly *`; `automation-infra/testOnly *` | pass: 3 model suites; infra has no test suites |
| `library-model/testOnly *`; `library-infra/testOnly *` | pass: 29 and 40 suites |
| `catalogue-model/testOnly *`; `catalogue-infra/testOnly *` | pass: 14 and 37 suites |
| `util-data-config/testOnly *`; `util-settings-config/testOnly *` | pass: 3 and 11 suites |
| `util-data-infra/testOnly *HistoryContractSuite` | pass: 9 cases |
| server `*CatalogueContributionSuite`, `*CataloguePlanningContractSuite`, `*HistoryNamesContractSuite`, `*AliasHistoryContractSuite` | pass: 4 suites, 24 cases |
| root `Test/compile`; `architecture/testOnly *` | pass; 11 architecture suites / 23 cases |
| staged format; 24-file import audit; staged diff check | pass; zero import mismatches |
| `just -f docs/Justfile build` | pass, no issues |

No original answer or execution-ledger row changed. These checks do not claim the pending S7 public
operations, CLI or exchange-request replay, or any media S5d heading.

## 45. S7 — historical JSON schema prerequisite

The next step, `Expose typed merge history views`, needs the historical diagnostic's `data` field to
remain arbitrary JSON. `Report.Notice` and its stored row already retain that data. The attempted wire
record was placed inside `api.data.exchange.Merge.Report`, with the existing strict JSON configuration:

```scala
@encodedName("MergeHistoricalProblem")
final case class Notice(
    group: Problem.Group,
    @named("case") kind: Problem.Case,
    data: Json,
    text: Problem.Text
) derives KindlingsJsonValueCodec,
      KindlingsSchema
```

It imports `hearth.kindlings.jsoniterjson.Json` and the supplied
`hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec`. With pinned Java 25.0.5.1,
`util-data-wire/compile; util-data-wire-js/compile` fails in the first task:

```text
Macro derivation failed with the following errors:
  - Cannot derive tapir Schema for hearth.kindlings.jsoniterjson.JsonNumber:
    no implicit Schema[T] found and type is not a singleton, case class,
    sealed trait/enum, Option, collection, or map.
```

The diagnostic also states that `JsonNumber` has no implicit `Schema` or `KindlingsSchema`, is not a
built-in supported type and is not a case class or sealed enumeration. The pinned 0.4.1 schema-derivation
sources contain primitive built-ins but no JSON-AST integration. The JSON-AST and OpenAPI-jsoniter source
artifacts supply no such integration either. The Scala.js task was not reached. The failed candidate is
not retained in application code; this section is the reproduction, and the committed backend remains
compilable.

**S7 is blocked and incomplete.** Dependency policy §1.2 requires the gap to be fixed upstream and
forbids a handwritten schema, wrapper or alternative library during the wait. The task permits only the
unchanged YAML-edge prerequisite under enforcement; adopting a fixed Kindlings version would edit
`project/enforcement/Versions.scala`, so the lane stops without changing that pin or another rule.

The upstream change should give `Json` an accurate schema for literal JSON objects, arrays, numbers,
strings, booleans and null, including nested values, rather than describing its implementation ADT.
Suggested upstream subject: `Derive Tapir schemas for the Kindlings JSON AST`. The owner needs to select
or publish a version providing that support and authorize its adoption in an enforcement-only prerequisite.
No upstream issue, pull request or message has been posted by this task.

The completed signed application steps are YAML resolution parsing, typed planning/session boundaries,
history services and stored reports, and owner-backed labels/counts. Public history responses/operations,
plan/session operation registration, CLI integration and the requested S7 exchange-request replays remain
pending. No original answer or executable-ledger status was changed, and all media S5d headings stay pending.

Final validation after removing the failed wire candidate:

| Check | Result |
|---|---|
| `util-data-wire/testOnly *`; `util-data-wire-js/testOnly *` | pass: 4 suites / 15 cases on each platform |
| root `Test/compile` | pass |
| `enforcement-rules/testOnly *` | pass: 3 suites / 237 cases |
| `enforcement-canaries/testOnly *` | pass on fresh retry: all 4 suites / 160 cases; the combined initial run lost its sbt connection after the first 3 suites |
| `architecture/testOnly *` | pass on the final retry: 11 suites / 23 cases |
| `scripts/enforcement/build-canaries.sh` | pass: E-ALTERNATIVE, E-ASSETCOMMENT, E-FORMAT, E-GRAPH, E-LIB, E-MIG, E-PLUGINSCAN, E-STYLESHEET |
| staged format and diff check; strict documentation build | pass |
| historical JSON-schema probe | failed as quoted above; Scala.js probe not reached |

The YAML-edge cherry-pick is patch-identical to `7410244f3b` by range comparison. No enforcement path
changed after that prerequisite. Both branch heads and every new application commit contain a signature.
Temporary sources, jars, probe database files, signing messages and task logs under `target/` are cleaned
after recording this evidence; normal build, proof and check outputs remain. Nothing was pushed.

## 46. S7 — refresh and captured media construction

Rebased the eight S7 application/evidence commits onto `shared-json-config-pr` at `d542b107e2`, dropping
the landed S6 base and the YAML-edge prerequisite already present upstream. The resulting rebase head
was `e6342fcf1d`. Every replayed commit retains a PGP signature. No other branch was updated or pushed.

The refreshed compiler rejected the existing `RegisteredMedia` construction with
`object PluginRenditions ... does not take parameters`. Explicit `new PluginRenditions(...)` constructs
the class whose constructor captures its HTTP and thumbnail capabilities. This changes only
`server/RegisteredMedia.scala`; it changes no provider behavior or enforcement rule.

Pinned Java 25.0.5.1 `server/compile` passes after this correction and the S7 wiring type correction.
The subsequent CLI test compilation stopped on a mutable field in the new test fixture; that separate
fixture is being corrected before its own step is committed.

## 47. S7 — literal MCP text bodies

`operations/registry/Tool.scala` forwards a text body's JSON string value as literal text and marks the
forwarded request `text/plain`. JSON operation bodies keep their JSON representation. This is required
for the resolution-file operation: quoting YAML again changes its document shape.

`operations/registry/ToolSuite.scala` adds a regression with newlines and supplementary Unicode, checking
the body, the decoded request and its content type. Pinned Java 25.0.5.1
`operations/testOnly *ToolSuite` passes all eight cases. These two files and this evidence belong to
`Forward MCP text bodies without JSON quoting`. No master answer was changed.

## 48. S7 — typed historical views

The owner's continuation replaces §45's blanket S7 stop with typed views wherever master gives the
data a shape. `HistoricalProblem` derives strict codecs and Tapir schemas for the recorded sentence,
held-choice and unknown-choice payload families. `MergeHistory` gives imported/applied reports,
all nineteen tally fields, per-kind counts, resolutions, remembered answers, list rows and ledger
rows explicit wire records. `MergeEncoding.Historical` preserves these values and refuses an
unknown or damaged payload with `MergeEncoding.Historical.Unexposed`; it never discards a diagnostic
or turns arbitrary JSON into a string response.

Master's `BundleImporter` records imports only after an empty problem list and clears the applied
report's problems before recording it. The four frozen non-media historical details
(`data/merge.txt` **# the merge**, `library/exchange.txt` **# home merges lib: the merge**,
`research/exchange.txt` **# home merges lib: the merge**, and `catalogue/exchange.txt`
**# the merge**) all have empty diagnostic arrays. Their complete typed
decode/encode projections compare against the original captured answers, including null optionals.
Reading these captures is codec evidence, not execution credit for their pending apply headings.

The genuinely open payload field remains stored as `Report.Notice.data` / `Bundle.Payload`.
Exposing arbitrary `merges.report.problems[].data` still needs the upstream Kindlings fix quoted
in §45: `Cannot derive tapir Schema for hearth.kindlings.jsoniterjson.JsonNumber: no implicit
Schema[T] found`. No frozen non-media historical heading is held on that gap. The pin stays at
0.4.1; there is no handwritten schema, enforcement change, release request or upstream message.

Files for `Expose typed merge history views`: wire `HistoricalProblem.scala`, `MergeHistory.scala`,
`HistoricalProblemSuite.scala`; surface `MergeEncoding.scala`; server
`MergeHistoryProjectionSuite.scala`, `DomainPlanOracle.scala`; and this evidence. The oracle helper
expands omitted null optionals and uses the existing identity normalization. The library template
normalization sorts resolution lines after normalizing ids, as master's own recorder does; it does
not change the response's issue order. Captured answers
are unchanged. Pinned Java 25.0.5.1 wire compile and all five suites / nineteen cases pass on JVM
and Scala.js. The historical projection suite passes four cases.

## 49. S7 — public merge operations

One `MergeOperations` catalogue supplies the REST endpoints, command contracts, permission requirements,
schemas and Markdown renderings. It registers plan, session read/save, resolution-file parsing, list,
show and ledger. MCP keeps master's read-only `merges` action tool plus `merge_plan`, `merge_session`
and `merge_resolutions`; session writes require the human REST/CLI surface and settings-write grant.
Fixed `ledger` and `read` routes precede the show capture. Invalid digest and nonpositive history limits
are usage refusals (400), missing history is 404, stale session revisions are 409 and readers cannot save.

Production `MergeWiring` supplies the two stored services and owner-backed labels from the existing
repositories, maintenance permit and reloadable history settings. Test composition uses the same
controllers with the memory services. Renderings retain issue options, dependencies, evidence and
typed comparisons, report tallies/counts, revisions, replacement text and ledger identities.

Files for `Register merge planning sessions and history operations`: wire `MergeOperations.scala`,
`MergeMarkdown.scala`, `MergeMarkdownSuite.scala`; model `History.scala`; surface
`HistoryControllers.scala`, `MergeControllers.scala`, `MergeAnswers.scala`, `handlers/MergeHandlers.scala`;
server `MergeWiring.scala`, `Composition.scala`, `histmersionServer.scala`, `ServerAnswers.scala`,
`TestComposition.scala`, `MergeHttpSuite.scala`, `McpSuite.scala`; REST/MCP inventories; and this evidence.
The HTTP suite passes four cases and the MCP suite passes nine. Initial integration checks caught
invalid limits/digests classified as server faults and the reader's outdated tool list; the final
responses and expectations above replace those failures. No enforcement source or master answer changed.

## 50. S7 — CLI planning and local resolution files

`MergeCommands` streams a local bundle through the existing upload contract, or uses a kept digest
without an upload. Planning uses the shared operation's projection for the resolution file, repeated
flags, policy and all switch. Local-only captures are removed before encoding the request. Failed
upload verification or a missing resolution file prevents planning. Authentication is retained for
both requests. The returned template is written through `FileAccess` with its exact trailing newlines,
and both leading and trailing `--json` select JSON output. Other merge commands use the generic shell.

Files for `Integrate merge planning with local CLI bundles`: CLI `MergeCommands.scala`,
`MergeCommandSuite.scala`, `histmersionCli.scala`, `CatalogueRendering.scala`; the CLI inventory;
`docs/user-guide/how-to/backup-and-bundles.md`, `rewrite/migration.md`; and this evidence. The three
command cases pass. Initial checks exposed the local capture leaking into the request and trailing
`--json` being ignored; both are corrected. The user guide's strict documentation build passes without
issues. The migration row names the proposed session/list/optional-field/diagnostic/CLI/MCP differences
for owner review; no approval or Kindlings release is requested by this task.

## 51. S7 — stable merge issue schema name

Registering the merge endpoints introduced another schema named `Kind`. The frozen OpenAPI comparison
caught four references to the existing citation kind shifting from `Kind3` to `Kind4`. Give
`Merge.Issue.Kind` the explicit encoded name `MergeIssueKind`, so adding merge operations preserves
the existing schema identifiers. This changes only wire `Merge.scala` and this evidence, under
`Name the merge issue schema explicitly`. No contract capture or comparison expectation is changed.
The OpenAPI contract suite now passes all three cases; both wire platforms pass all six suites /
twenty-one cases after the annotation.

## 52. S7 — frozen sessions, resolution files and non-media plans

Library's two and Catalogue's three original plan rounds now pass through kept native bundle uploads
and `MergeControllers` on both twins before comparison. Research's two rounds project the existing
real-owner replay's planner results through production `MergeEncoding`; they are not an HTTP or
kept-bundle replay. The controller/transport contracts are checked separately. No replay hydrates the
owners with captured final table rows. Existing before/after export and stable-hash assertions remain.

`MergeResolutionReplaySuite` executes the captured data session write/read and YAML parse requests
through the public controllers on memory and PostgreSQL. Library's generated template and its actual
parse result also compare against the original answers. The helper expands only missing null optionals,
normalizes identities, and uses master's recorder's exact issue-array families and normalized template
line sorting. The earlier failed template/read-back checks exposed missing recorder normalization;
application issue order and the frozen answers were not changed to make those checks pass.

Only four ledger rows change from `notYet` to `same`, retaining their original hashes:

- `data/merge.txt` **# the session**;
- `data/merge.txt` **# the resolution file and how it reads back**;
- `library/exchange.txt` **# home merges lib: the resolution file**;
- `library/exchange.txt` **# home merges lib: the resolution file read back**.

The audit now counts 315 executed sections. All original answer files, request/response captures,
manifest hashes and media S5d statuses remain unchanged. Historical-detail codec checks in §48 do not
promote S8/S9 apply, list, show, ledger or final-table execution statuses.

Files for `Replay frozen merge sessions and non-media plan views`: server
`LibraryDomainPlanSuite.scala`, `CatalogueReplaySuite.scala`, `ResearchContributionSuite.scala`,
`MergeResolutionReplaySuite.scala`, `DomainPlanOracle.scala`, `DataOracleSuite.scala`;
`resources/oracle/m8/ledger.jsonl`; and this evidence.

The exact held planning headings are `data/merge.txt` **# the plan**, and `media/exchange.txt`
**# the plan, round 1** / **# the plan, round 2**. The mixed data bundle includes media asset and
asset-link entries. `MediaProtocol` declares `entities/assets.ndjson` and
`entities/asset-links.ndjson`, while production `BundleWiring.live` binds the non-media owners only.
The existing refusal constructors are `Bundle.Refused.MissingBinding(owner, entry)` and
`MergeRule.Set.Refused.MissingBinding(name)`. This is a binding inspection, not credit for executing
the mixed plan. It remains held with S5d; no partial media plan or substituted answer is accepted.

## 53. S7 — final validation and remaining decisions

All sbt validation uses the pinned GraalVM Community Java 25.0.5.1 and sbt's own diagnostics, with
`testOnly *` where applicable to bypass result caching. PostgreSQL cases use only the test cluster
at `127.0.0.1:55473` and scratch database names ending `_test`. Metals is not used.

| Check | Final result |
|---|---|
| `util-data-wire/compile`; JVM `testOnly *` | pass: 6 suites / 21 cases |
| `util-data-wire-js/compile`; Scala.js `testOnly *` | pass: 6 suites / 21 cases |
| `util-data-model/compile`; `testOnly *` | pass: 17 suites / 98 cases |
| `util-data-infra/compile`; `testOnly *` | pass: 20 suites / 111 cases, including both twins |
| `util-data-surface/compile`; `server/compile` | pass |
| `operations/testOnly *ToolSuite` | pass: 1 suite / 8 cases |
| server history projection, HTTP, session, resolution replay and plan projection suites | pass: 5 suites / 25 cases |
| server history-name and alias-history contracts | pass: 2 suites / 6 cases |
| server `McpSuite` | pass: 1 suite / 9 cases |
| server Library/Catalogue/Research replay suites and `DataOracleSuite` | pass: 4 suites / 33 cases |
| server OpenAPI contract and comparison suites | pass: 2 suites / 5 cases; frozen expectations unchanged |
| `cli/compile`; `cli/testOnly *` | pass: 19 suites / 112 cases |
| root `Test/compile` | pass |
| `architecture/testOnly *` | pass: 12 suites / 24 cases |
| `bash scripts/enforcement/format-check.sh` | pass: rejection canary and all tracked sources |
| import-conventions audit over 82 changed Scala files | pass: zero package/import changes required |
| `just -f docs/Justfile build` | pass: strict build, no issues |
| staged and unstaged `git diff --check`; enforcement-path diff | pass: no whitespace errors or enforcement edits |
| commit signatures | every new/rebased commit contains a PGP signature; cryptographic verification unavailable |

The initial integration failures and their corrections are recorded in §§46–52. The broader initial
server run failed Library template/read-back normalization, the reader MCP tool list, Catalogue optional
shape alignment and the OpenAPI kind-name collision; every affected suite passes on its final run.
Sbt also prints `fatal: No names found, cannot describe anything` while loading this clone; it does
not prevent the successful tasks or the final zero exit status.

`git verify-commit` could not open GPG's trust database (`Operation not permitted`); the escalation
request failed with `approval request failed`. Signature presence is checked, but cryptographic
verification is not claimed. No approval was bypassed.

The owner may review the proposed observable differences in `rewrite/migration.md` §6. No rule change,
enforcement edit, version-pin change or release decision is needed for the completed typed surfaces.
Arbitrary historical JSON remains held on the exact Kindlings error in §48, on the owner's schedule.
The media headings listed in §52 remain pending on S5d. No messages or pushes were sent. Removing
task scratch sources, audit products and logs under `target/m8-s7` was attempted after recording
this evidence. Both the sandboxed `rm -rf target/m8-s7` and its escalated retry were rejected with
`approval request failed`; the directory therefore remains. No alternate deletion path was used.
Normal build, proof and check outputs remain as well.

## 54. Refresh shared JSON and S7 on current next (2026-12-16)

The refreshed base is `next-base` at `5c66fe2a3cb5620294222cb9273ef1cd12ff225a`, including M7 S9/S10,
area migrations and S5d. PR #569 is one signed commit, `a031a126e71eea4e8e0b0f7372e271671b38cb3d`,
`Share strict JSON configuration with stored codecs`. The Source and Picture conflicts retain the new
CardPicture imports. The committed relocation tool ran over the module tree again and updated those
two consumers plus `CardPicture.scala`. No application import of `api.kernel.WireConfig` remains.
The existing CatalogueProvider relocation applies to the current source unchanged.

That commit owns the configuration move, consuming wire imports, CLI/server reachability metadata,
E-SCHEMA's home and its rules/canary tests, the relocation tool and fixtures, ADR 0026 and the two design
documents. Its enforcement diff is limited to `KernelRules.scala`, `RulesSuite.scala` and the new
E-SCHEMA wire-kernel canary. ADR 0026 records the owner's 2026-12-16 decision: #569 remains one PR;
the base branch's old E-SCHEMA may fail `integrity-base-rules` once, and every other check must pass.

All #569 local checks below pass with pinned GraalVM 25.6.5.1 / Java 25.0.5.1 and sbt 2.1.2.
Every listed platform ran `testOnly *`, with zero cached test results.

| Check | Result |
|---|---|
| root `Test/compile` | pass |
| `boundary-json`, `wire-kernel` — JVM and Scala.js | pass, all four tasks |
| catalogue, library, media, personal and research wire — JVM and Scala.js | pass, all ten tasks |
| util-basemap, util-data, util-jobs, util-log, util-plugins and util-settings wire — JVM and Scala.js | pass, all twelve tasks |
| `architecture/testOnly *` | pass: 12 suites / 24 cases |
| `enforcement-rules/testOnly *` | pass: 3 suites / 237 cases |
| `enforcement-canaries/testOnly *`, including verification canaries | pass: 4 suites / 160 cases |
| `scripts/enforcement/build-canaries.sh` | pass: E-ALTERNATIVE, E-ASSETCOMMENT, E-FORMAT, E-GRAPH, E-LIB, E-MIG, E-PLUGINSCAN, E-STYLESHEET |
| staged tracked-source format check and rejection canary | pass |
| relocation fixture and idempotence; changed application import audit | pass; 128 Scala files need no import changes |
| staged/unstaged whitespace checks | pass |

The sixteen S7 commits after `d542b107e2` were replayed with signatures onto #569, producing rebase head
`f32a944006`. Range comparison preserves thirteen patches unchanged. Three conflict adaptations retain
the landed S5d acceptance evidence, combine card and history settings in server startup, and combine
media execution credit with S7's four resolution/session headings. The resulting ledger has 317
credited sections before this continuation. No S7 enforcement path changes.

### Empty catalogue reference fingerprints

The mixed plan exposed a production mismatch: catalogue emitted `Some("")` for an empty seed fingerprint,
while the bundle reader's existing legacy normalization decodes the wire's empty string as `None`.
Planning therefore reported that identical empty gazetteer/period sets differed. Catalogue now produces
the canonical absent fingerprint. The existing bundle codec still writes the legacy empty strings.
`CatalogueReferenceSuite` proves a native manifest round trip on both memory and PostgreSQL.

Files for `Preserve empty catalogue fingerprints across bundle reads`: catalogue-infra
`exchange/CatalogueExchange.scala` and server `CatalogueReferenceSuite.scala`.

### Complete the held public planning replays

`DataMergePlanReplaySuite` creates the shared and divergent scenario through native owner services.
Research's exchange ports transfer the actual shared article/version identities into home, matching
the initial import; independently created version UUIDs would incorrectly add one planned change.
The complete mixed bundle uses all six production owner bindings and a kept native upload, then plans
through `MergeControllers`. Its full `data/merge.txt` **# the plan** answer matches, with fifteen changes,
the two resolved issues and the original array order. Normalization follows this answer's recorder:
object keys are sorted; arrays retain their order. Repeated public/core hashes agree and both owner
exports remain byte-identical across planning.

Both `media/exchange.txt` rounds now pass through kept native uploads and `MergeControllers` on memory
and PostgreSQL. Their complete frozen answers remain equal, public and core hashes agree, repeated
public hashes agree, and the original no-write assertions remain. This resolves the three headings
held on media in §52. No original answer, request/response artifact, manifest hash or section hash changes.
Only `data/merge.txt:24` gains new ledger credit in this continuation; the audit now counts 318 sections.
The existing S8/S9 apply and final-row entries retain their ownership and status.

Files for `Replay mixed data and media plans through public controllers`: server
`DataMergePlanReplaySuite.scala`, `MediaDomainPlanSuite.scala`, `CatalogueContributionSuite.scala`,
`DataOracleSuite.scala`; `oracle/m8/ledger.jsonl`; and this acceptance record.

### Account for S7's public MCP tools

The first complete server run executed 184 suites and 1,654 cases with no ignored cases. Its only
failure was `McpContractSuite`: the expected differences omitted S7's four public operations,
`merge_plan`, `merge_resolutions`, `merge_session` and `merges`. A diagnostic rerun reported exactly
those four additions and no missing entries. `MergeOperations` declares all four on MCP; session
writes and the separate history commands retain their existing REST/CLI surfaces. The frozen M2
master excerpt contains none of the four names. The contract test now explicitly expects each
addition with its reason and reports unexpected/missing differences directly. No frozen contract
is re-recorded.

File for `Record the exposed merge tools in the MCP contract`: server `McpContractSuite.scala`.

### Final S7 validation

The final invocation exits zero on the pinned JDK. All tests below use `testOnly *`, with no cached
test results. PostgreSQL tests use port 55473 and disposable databases ending `_test`; native
PostgreSQL 18 tools match the test server. The real converter is enabled with its prepared offline
runtime and headless Java. The final server, CLI and architecture runs have zero failed or ignored
cases. The first server failure above is corrected and the complete server suite reruns successfully.

| Check | Result |
|---|---|
| root `Test/compile` | pass, including the final contract change |
| `util-data-config/testOnly *` | pass: 3 suites / 6 cases |
| `util-data-model/testOnly *` | pass: 17 suites / 98 cases |
| `util-data-infra/testOnly *` | pass: 20 suites / 111 cases |
| `util-data-wire/testOnly *`; `util-data-wire-js/testOnly *` | pass: 6 suites / 21 cases each |
| `util-data-surface/testOnly *`; `util-data-verified/testOnly *` | pass: no test cases; verification gate passes |
| `catalogue-infra/testOnly *` | pass: 39 suites / 343 cases |
| `operations/testOnly *ToolSuite` | pass: 1 suite / 8 cases |
| `util-settings-config/testOnly *` | pass: 11 suites / 68 cases |
| `server/testOnly *` | pass: 184 suites / 1,654 cases, including all new replays and both fingerprint twins |
| `cli/testOnly *` | pass: 19 suites / 112 cases |
| `architecture/testOnly *` | pass: 12 suites / 24 cases |
| staged tracked-source format check and rejection canary | pass |
| import-conventions audit over 87 changed S7 Scala files | pass: zero package/import changes required |
| staged/unstaged whitespace checks; enforcement-path and frozen-artifact diffs | pass: no whitespace errors, S7 enforcement edits or artifact re-records |

The earlier focused run of `DataMergePlanReplaySuite` and `CatalogueReferenceSuite` passes all three
cases. An exploratory whole-tree import diagnostic reports 753 mismatches among 2,743 files,
including fixtures, unchanged sources and a negative canary. The changed application audit for #569
and the complete changed-source audit for S7 both pass; no broad style rewrite is made.

Signed commit `27aefa82d6aea31096410085f2a37e55b10bda97` owns the fingerprint fix and its regression
test. The other two continuation commit subjects and their files are listed above. Every rebased and
new commit contains a PGP signature. `git verify-commit` cannot open `trustdb.gpg` (`Operation not
permitted`), and automatic approval rejects its escalated retry with `approval request failed`.
Cryptographic verification is therefore unavailable.

An initial formatter was accidentally started with Java 22 and failed with
`UnsupportedClassVersionError` (class-file version 67 versus supported version 66). Both final
tracked-source checks pass with the pinned JDK. Termination of the stale formatter is blocked by
`Operation not permitted`; automatic approval rejects the escalated termination with
`approval request failed`, without further reason. No alternate termination or verification path is
used. These tooling limitations require no source or rule change.

The owner's one-time #569 integrity exception remains the only landing decision recorded here.
Remote CI and landing are not performed. No branch is pushed and no message is sent to another person.

After recording the results, deleting this task's scratch directory `target/rebase-569-573` is attempted
with `rm -rf -- target/rebase-569-573`. Automatic approval rejects both the sandboxed command and its
escalated retry with `approval request failed`, without further reason. The directory remains; no
alternate deletion method is used. The prior lane's `target/m8-s7` directory is already absent.
Normal generated build, proof and check outputs are retained.

## 55. S8 — scoped owner-staging separation failure (2026-12-16)

The clone began clean on `m8-s8` at `ed79ffa355`, also the `m8-s7` head. No WIP commit was present.
Read the S8 row, the transaction/blob requirements in plan §4, the contribution ranks, master
`BundleImporter`, `BundleImport`, `ImportOptions`, `ImportStage`, `RowsIn`, `SourcesCarried` and
`SourceBundleRepo`. Master's direct importer plans before writing, returns a skipped report for a
dry run or unresolved/invalid decisions, writes rows/blobs/derived stages in contribution order,
and records successful imports. Its original-file sink calls the content store from inside the
database transaction; the rewrite's no-I/O transaction rule requires a different staging boundary.

A candidate in
`modules/util/data/model/src/main/scala/com/histmersion/util/data/exchange/ImportService.scala`
used scoped owner staging and an ordered dispatcher. Its service captured detached snapshots in a
shared read transaction, materialized outside the transaction, checked admission, prepared owner
resources, then rechecked the detached snapshot and dispatched all registered steps in one shared
write transaction. The intended memory twin used the existing `SharedMemory` transaction. A candidate
`ImportServiceContractSuite.scala` in data-infra specified ordering, dry-run isolation, validation
refusal, late-stage rollback and a write racing staging on both twins. These tests never ran.

The scoped protocol and rejected call were:

```scala
trait Staging extends SharedCapability:
  def staged[A](plan: MergePlanner.Result, opened: MergePlans.Opened^)(
      work: (Pending^ -> Either[Problems, A])^
  ): Either[Problems, A]

bindings(index).staged(plan, opened)(pending =>
  prepared(tail, found :+ (owner -> pending))
)
```

With pinned GraalVM 25.6.5.1 / Java 25.0.5.1 and product Scala 3.10.2-RC2, the command
`sbt --client 'util-data-infra/testOnly *ImportServiceContractSuite'` stopped at model compilation:

```text
ImportService.scala:85:54
Separation failure: argument of type
  (pending: ImportService.Pending^) ->{work, C, opened} Either[Problems, A]
corresponds to capture-polymorphic formal parameter work
and hides capabilities {work, C, opened}.
Some of these overlap with the captures of the function prefix
with type ImportService.Staging^{C}.

Hidden set of current argument        : {work, C, opened}
Hidden footprint of current argument  : {work, C, opened}
Capture set of function prefix        : {C}
Footprint set of function prefix      : {C}
The two sets overlap at               : {C}
(util-data-model / Compile / compileIncremental) Compilation failed
```

This is the compiler's separation check, not an `E-*` plugin diagnostic. The callback that recursively
prepares the other owners retains the same capture set as its current owner binding. No compiler flag,
suppression, library pin, edge, allow-list or enforcement source was changed. Earlier candidate errors
were a primitive public Boolean (replaced with an admission enum) and incomplete capture annotations;
the final error above remains. One intervening client was inadvertently started with Java 22; it was
interrupted, and the quoted final attempt used the pinned JDK. No Metals session was used.

Per the task's stop instruction, the failed service, unexecuted test and candidate `Detached` equality
change are removed. **S8 remains incomplete.** No import endpoint, MCP tool or CLI command is added;
no database import, blob publication or original-file cleanup is claimed. No frozen answer has gained
public-operation equivalence, and all S8 ledger statuses remain `notYet`. The result and rows ledger
entries link this failed attempt without changing their immutable section hashes or claiming execution.
No behaviour difference is implemented, so migration §6 receives no proposed behaviour row.

Proposed design change for review: give a single data-infra staging scope ownership of the blob
lifecycle, accept detached owner preparation results, and lend only prepared database writes to the
coordinator. If originals need a new multi-reservation primitive, add it at `util.storage` and exercise
cleanup through its existing mounted and memory implementations. Preserve bounded streaming, shared
owner rollback, maintenance admission and an exact snapshot recheck. Do not relax separation checking
or declare the rejected callback independent of its captured owners. This proposal has not been
implemented or proved compilable; the diagnostic establishes a failure of this candidate, not that
every conforming S8 design is impossible. No owner decision to loosen a rule is requested.

Files for the evidence-only commit `Record the S8 owner-staging separation failure`: this acceptance
section and the two attempt annotations in `modules/server/src/test/resources/oracle/m8/ledger.jsonl`.
The removed candidate files belong to no proposed implementation commit.

### Validation after removing the candidate

All tests use `testOnly *`, with the converter explicitly enabled and headless Java. PostgreSQL
targets are disposable `_test` databases at port 55473. The pinned JDK is used throughout these
final checks. Since the thin client drops environment variables, these environment-dependent runs
use the documented `sbt --server -batch` form. No original answer or contract is re-recorded.

The first invocation runs model compile/tests, infra compile/tests and the complete server suite;
its server failure prevents the following CLI, architecture and root tasks from running. A separate
invocation runs `cli/testOnly *; architecture/testOnly *; Test/compile; server/testOnly *RealConverterDbSuite`.

| Check | Result |
|---|---|
| `util-data-model/compile`; `util-data-model/testOnly *` | pass: 17 suites / 98 cases |
| `util-data-infra/compile`; `util-data-infra/testOnly *` | pass: 20 suites / 111 cases |
| `server/testOnly *` | fail: 184 suites / 1,654 cases; one failed case, none ignored |
| `server/testOnly *RealConverterDbSuite` in isolation | pass: one suite / one case |
| `cli/testOnly *` | pass: 19 suites / 112 cases |
| `architecture/testOnly *` | pass: 12 suites / 24 cases |
| root `Test/compile` | pass |
| staged-file `scripts/enforcement/format-check.sh` | pass, including its rejection canary |
| import-conventions `--check` over retained S8 Scala changes | pass: zero files inspected; no Scala changes retained |
| ledger metadata comparison against S7 | pass: only two attempt annotations; all hashes/statuses/order retained; 318 completed sections and 195 pending S8 entries |
| staged whitespace check | pass |
| pre-commit `gitleaks git --config .gitleaks.toml --log-opts='next-base..HEAD' --redact --no-banner` | pass: 20 commits, no leaks |

The complete server run's only failed case is the unchanged
`RealConverterDbSuite.the real sidecar converts a fixture PDF through an asynchronous worker into Postgres`:

```text
java.lang.IllegalStateException: a shared transaction belongs to its opening thread
  at PostgresTransactor$Scope.check(PostgresTransactor.scala:130)
  at PostgresTransactor.write(PostgresTransactor.scala:45)
  at JobService$Implementation.conclude(JobService.scala:127)
  at JobService$Implementation.done(JobService.scala:104)
  at Worker.processing(Worker.scala:114)
  at RealConverterDbSuite.scala:219
```

The isolated retry passes without a source or configuration change. This does not erase the complete
run's failure or establish its cause; the branch's full server validation remains red. No transaction
thread guard is changed. The rule/design review above and this intermittent worker failure are the
remaining findings for the owner. The stopped import candidate has no executable or oracle evidence.

After the initial signed evidence commit, gitleaks scans all 21 commits in `next-base..HEAD` and finds
no leaks. The commit contains a PGP signature and the working tree is clean. No branch is pushed;
`m8-s7` remains at the requested starting head.

Cleanup of this task's scratch is attempted with `rm -rf -- target/m8-s8`. Automatic approval review
rejects both the ordinary command and its escalated retry with `approval request failed`, without
a further reason. The directory remains; no alternative deletion method is used. Normal generated
build/proof/check outputs are retained. The final evidence commit includes this cleanup limitation.

## 56. S8 — staging-scope capture classification failure (2026-12-16)

Continuation starts clean on `m8-s8` at `2c773ebc21`. Both S8 briefs, this acceptance record,
the plan and master's `BundleImporter`, `BundleImport` and `ImportOptions` are read. The prior
evidence-only commit is retained: this attempt does not supersede its rejected design with a
working import implementation.

The new candidate gives data-infra one staging bracket. Owners return detached preparations,
including original-file destinations and blob descriptors. The bracket streams originals through
`util.storage` reservations, publishes them before the transaction, and lends a separate prepared
database-write object. The model service compiles with admission around staging and commit,
read-only snapshot capture, materialization outside the transaction, dry-run/validation refusal,
and an exact detached-snapshot equality check inside the shared write transaction before owner
dispatch. No claim is made that the unexecuted coordinator satisfies those contracts.

After explicit capture annotations, the final command is
`sbt --client 'util-data-infra/compile'`, using the pinned JDK and product Scala 3.10.2-RC2.
It fails in the candidate
`modules/util/data/infra/src/main/scala/com/histmersion/util/data/exchange/StoredImports.scala`:

```text
-- [E007] Type Mismatch Error: StoredImports.scala:62:42
62 |            val writes = DatabaseWrites[C](registry, owners, detached)
   |                         ^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^
   |Found:    com.histmersion.util.data.exchange.StoredImports.DatabaseWrites[C]{
   |  val owners:
   |    (StoredImports.this.owners² :
   |      Vector[com.histmersion.util.data.exchange.ImportService.Owner^{C}])
   |}^
   |Required: com.histmersion.util.data.exchange.StoredImports.DatabaseWrites[C]{
   |  val owners:
   |    Vector[com.histmersion.util.data.exchange.ImportService.Owner^'s1]^'s2
   |}^'s3
   |
   |Note that capability `C` is not classified as trait SharedCapability, therefore it
   |cannot flow into capture set 's1 of value writes of SharedCapability elements.
   |
   |where:    ^       refers to a root capability classified as SharedCapability created in value writes when constructing instance com.histmersion.util.data.exchange.StoredImports.DatabaseWrites[C]
   |          owners  is a value in class DatabaseWrites
   |          owners² is a value in class StoredImports

-- [E007] Type Mismatch Error: StoredImports.scala:82:11
82 |          (binding, preparation) match
   |           ^^^^^^^
   |Found:    (binding : Option[com.histmersion.util.data.exchange.ImportService.Owner^{C}])
   |Required: Option[com.histmersion.util.data.exchange.ImportService.Owner^'s4]^'s5
   |
   |Note that capability `C` is not classified as trait SharedCapability, therefore it
   |cannot flow into capture set 's4 of SharedCapability elements.

(util-data-infra / Compile / compileIncremental) Compilation failed
```

This is a capture-classification failure, not the earlier recursive callback's separation
diagnostic and not an `E-*` enforcement-plugin diagnostic. The generic capture parameter of the
combined preparation/write owner binding does not establish that its contents can inhabit the
shared prepared-write value. Explicit `DatabaseWrites[C]` and the explicit
`Option[ImportService.Owner^{C}]` annotation do not establish that classification. No rule,
classifier, compiler flag, dependency, edge or suppression is changed. Per the task's stop
condition, the candidate service, staging implementation, blob-reader extension and detached
equality change are removed. **S8 remains incomplete.** No import endpoint, MCP tool or CLI
command is added, and no new frozen answer is matched.

The next proposed design splits owner preparation and database dispatch into distinct ports.
Preparation bindings may capture staged blob access and return immutable owner-owned row batches
and original-file requests. Database writer bindings are constructed separately over only the
owner's transactor or shared memory state, without the preparation binding or file access.
The staging bracket lends a prepared dispatch object over these database-only ports and detached
batches; it does not carry the unconstrained preparation capture parameter `C` into that object.
Validate this construction before implementing owner adapters or surfaces. Preserve bounded blob
streaming, common rollback, admission and exact snapshot recheck. This refinement has not been
compiled; these diagnostics do not prove that every conforming staging-scope design is impossible.
No owner decision to loosen a rule is requested.

### Retained independent storage primitive

`Files.reservations` lends one group with streamed `stage` and `publish` operations. Its mounted
implementation publishes with non-replacing hard links; the memory implementation uses the same
bracket semantics. Pending files are removed at bracket exit. A returned `Left` or thrown exception
also removes files published by this group, preserving a target replaced by another writer.
Existing single-file reservation behavior is unchanged.

Six shared contract cases run on mounted and memory files: two-file success, refusal after
publication, a late publication race, an exception after publication with a replaced target,
stream failure before publication, and overlapping reservation paths.
The first test run exposes a mounted/memory difference: the mounted bracket catches the callback's
`IllegalArgumentException` as a file failure. The group bracket now propagates callback exceptions
on both twins while cleaning up. The first four-case storage run then passes all four suites
and 63 cases; the final six-case version is checked again below.
This primitive is retained independently of the removed import candidate.

### Shared-transaction investigation

`PostgresTransactor.Context` owns a `ScopedValue` per context; no process-global transaction scope
is found. A shared scope binds only around the opening thread's callback, with its owner lock held
until the binding returns. Shared database maintenance transactors intentionally use the same
context. `SharedMemory` similarly owns its binding per memory instance. The worker's conversion
publication returns from its shared transaction before `JobService.done` opens its ordinary write.
The prior failure therefore requires reproduction before changing either guard.

`SharedTransactionScopeSuite` exercises eight concurrent workers, each performing 128 iterations
of shared write/read/write scopes, a returned refusal, an exception, and subsequent successful
scopes on both twins. Its final version also performs an ordinary write after each scope cycle,
including a real database query, to exercise the boundary in the recorded converter stack.
The initial focused run of this suite and enabled `RealConverterDbSuite` passes all three cases.
The initial stress run covers 11,264 shared scopes per twin, followed by another scope cycle on
the parent thread. No guard is changed and no transaction defect is claimed fixed.

The final stress version also nests calls inside 64 unrelated shared-memory contexts to exercise
interference between scoped-value keys. It covers 13,312 shared scopes per twin, followed by three
scopes on the parent thread, and 3,073 ordinary writes per twin. No worker is forked from inside a
transaction. The full server run uses the ordinary-write version; the final focused run exercises
the additional unrelated contexts.

### Validation and commit accounting

All final checks use pinned GraalVM 25.6.5.1 / Java 25.0.5.1, with no Metals. Database tests
use disposable names ending `_test` on `127.0.0.1:55473`. Environment-dependent sbt runs use
`sbt --server -batch`, with PostgreSQL tools on `PATH`, the real converter enabled and headless
Java. Every test task uses `testOnly *` or an explicit suite pattern to bypass result caching.

The first broad command runs storage compile/tests, data-model compile/tests, data-infra
compile/tests, database-infra tests and then the server. It stops at compilation of the test
probe because its public `transactions` value exposes `Transactor & SharedTransactor`:

```text
[E-CAPABILITY-MEMBER] DatabaseProbe.transactions hands out com.histmersion.domain.kernel.database.Transactor &
  com.histmersion.util.database.SharedTransactor, a library type capture checking does not track:
  keep it private to the part that wraps it (rewrite/enforcement.md §5.8)
```

The probe now keeps the transactor private and exposes only its shared-scope port. No runtime
guard or enforcement rule changes. The next command,
`sbt --server -batch 'server/testOnly *; cli/testOnly *; architecture/testOnly *; Test/compile'`,
passes. After adding the two remaining storage cases and unrelated-context stress, the final
focused command is
`sbt --server -batch 'util-storage-infra/testOnly *; server/testOnly *SharedTransactionScopeSuite *RealConverterDbSuite; server/testOnly *RealConverterDbSuite'`.
It also passes. The real converter passes in four runs during this continuation: the initial
focused run, the complete server suite and both final focused runs. The opening-thread error
is **not reproduced**, and its original cause remains unestablished.

| Check | Result |
|---|---|
| `util-storage-infra/compile`; final `util-storage-infra/testOnly *` | pass: 4 suites / 67 cases |
| `util-data-model/compile`; `util-data-model/testOnly *` | pass: 17 suites / 98 cases |
| `util-data-infra/compile`; `util-data-infra/testOnly *` after candidate removal | pass: 20 suites / 111 cases |
| `util-database-infra/testOnly *` | pass: 18 suites / 102 cases, including both shared-transaction contracts |
| `server/testOnly *` | pass: 185 suites / 1,656 cases; none failed or ignored |
| final `SharedTransactionScopeSuite` and `RealConverterDbSuite` | pass: 2 suites / 3 cases |
| final isolated `RealConverterDbSuite` | pass: 1 suite / 1 case |
| `cli/testOnly *` | pass: 19 suites / 112 cases |
| `architecture/testOnly *` | pass: 12 suites / 24 cases |
| root `Test/compile` | pass on the final Scala sources |
| staged `bash scripts/enforcement/format-check.sh` | pass, including the rejection canary |
| `ImportConventions.scala --check` over all three retained Scala files | pass: zero package/import changes required |
| staged/unstaged whitespace checks | pass |
| pre-documentation `gitleaks git --config .gitleaks.toml --log-opts='next-base..HEAD' --redact --no-banner` | pass: 23 commits, no leaks; the final-head scan is reported with the head |

Ledger comparison against the starting head confirms that only the two import attempt
annotations change. Section hashes, statuses, order, artifacts and dependencies are unchanged:
318 sections remain `same`, and all 195 S8 sections remain `notYet`. No frozen artifact is
re-recorded. The storage primitive and test additions implement no difference in an existing
public operation, so migration §6 has no proposed behavior row for this continuation.

Signed commits and their files:

- `65cabe727f` — `Lend grouped file reservations with rollback cleanup`: storage-infra
  `Files.scala` and `FilesContractSuite.scala`.
- `63351b2be0` — `Stress shared transaction scope exit across worker threads`: server
  `SharedTransactionScopeSuite.scala`.
- `Record the S8 staging capture block and validation`: this acceptance section and the two
  attempt annotations in the M8 ledger. The original `2c773ebc21` evidence commit remains,
  because there is still no import implementation superseding it.

No branch is pushed or changed other than the authorized commits on `m8-s8`. No message is sent
to another person. The remaining design decision is the uncompiled preparation/database-port
split described above; no rule exception is proposed.

Deleting this continuation's scratch with `rm -rf -- target/m8-s8` is attempted after validation.
Automatic approval review rejects both the normal command and the escalated retry with
`approval request failed`, without a further reason. The directory remains; no alternative
deletion method is used. Normal generated build/proof/check outputs are retained.

## 57. S8 — compiled import coordination and staged owner writes (2026-12-16)

The skeleton's capture failure in §§55–56 is resolved. Capability collections remain inside
`map` and `foldLeft`; preparation produces immutable batches, and database dispatch receives
its writer collection only inside the staged callback. No rule, classification, dependency
edge, canary or enforcement file changes.

Signed commits:

- `ab875f3c6f`, `Separate import preparation from database dispatch`: `ImportBindings.scala`,
  `StoredImports.scala` and `ImportBindingsSuite.scala`. The storage fixture uses
  `Files.inMemory(Location.Scratch)`; the skeleton compiles and its test passes.
- `2ae6781938`, `Coordinate staged imports with snapshot rechecks and rollback`: the import
  service and memory twin, streamed blob access, detached snapshot equality and coordinator
  contracts.
- `3ee7dd267a`, `Publish staged originals and record import history atomically`: the fifteen
  changed util-data files. Grouped reservations validate and publish streamed originals,
  remove newly published files on refusal, and retain pre-existing originals. Dispatch
  follows the registry's stages with the importing transaction flag. The archive digest is
  computed from bounded temporary storage. History and foreign-to-local ledger writes join
  the owner transaction; the memory implementation rolls them back with owner changes.
- `c72107be70`, `Add a scoped rename for bundle import concepts`, and `9beac3d05d`,
  `Place the import rename tool in its refactor namespace`: the syntax refactor and its
  before/after fixture, committed separately from its product changes. The fixture checks
  owned namespaces, unrelated media imports, string literals and idempotence.
- `aeaa241807`, `Distinguish bundle coordination from media imports`: the coordinator and
  its contract are now `ImportedBundles` and `ImportedBundlesContractSuite`.

Focused coordinator validation passes on database and memory: six staging cases, twelve
service cases, six history cases and five stored-report cases. This covers successful apply,
dry run, invalid input, changed snapshots, writer refusal, final-history refusal, rollback,
admission release, unchanged reimport, local-instance imports, digest failure and preservation
of existing originals. The source port's additional four database/memory cases also pass.

The current owner changes are staged, uncommitted implementation work. Their proposed commit
groups are:

| proposed subject | files relative to `modules/` |
|---|---|
| `Prepare library rows and originals for coordinated imports` | library `exchange/LibraryImports.scala`; sources `Source.scala`, `SourceService.scala`, `SourceExchange.scala`, `PostgresSourceRepository.scala`, `CarriedSourceContractSuite.scala`; acquisition `Assessment.scala`, `AssessmentService.scala`, `PostgresAssessmentRepository.scala`, `AssessmentServiceContract.scala`; server `IdentitySources.scala` |
| `Prepare research rows for coordinated imports` | research `data/ResearchImports.scala`, `articles/ArticleExchange.scala`, `articles/PostgresArticleExchange.scala` |
| `Prepare automation rows for coordinated imports` | automation `data/AutomationImports.scala`, `goals/GoalService.scala`, `goals/PostgresGoalRepository.scala`, `worklists/QueueService.scala`, `worklists/PostgresQueueRepository.scala` |
| `Prepare media rows for coordinated imports` | media `data/MediaImports.scala`, `MediaExchange.scala`, `PostgresMediaExchange.scala`, `assets/Asset.scala`, `assets/AssetRepo.scala`, `links/AssetLinkRepo.scala`, `links/MediaReferences.scala` |
| `Prepare identity rows for coordinated imports` | server `data/IdentityImports.scala`, `data/IdentityContribution.scala` |

S8 is incomplete. Catalogue preparation and dispatch, assembled production and memory import
services, and direct/kept REST, MCP and CLI operations are absent. The staged owner adapters
do not establish full carried-row parity: derived finding placement, cross-owner rename
revisions and the remaining owner effects still need executable comparison. The assessment
model now retains the carried retraction flag independently of its verdict. Its focused
database/memory validation passes together with the carried source port: three suites,
ten cases.

No frozen S8 answer is claimed as matched through a public operation. The two import attempt
annotations point here instead of the resolved capture block; every ledger status, section
hash, artifact and dependency remains unchanged. No frozen answer or snapshot is re-recorded.

The first broad validation passes util-data (40 suites / 231 cases), library (69 / 496),
research (44 / 328), automation model (3 / 4) and media (28 / 111), before the later focused
service additions. Server compilation initially reports the missing `IdentitySources.carried`
forwarder and passes after adding it. The ensuing complete server test run aborts with
`Forked test process exited with code 134`. The macOS crash report shows `EXC_CRASH`,
`SIGABRT` and `___RegisterApplication_block_invoke` in AWT application registration. CLI,
architecture and root test compilation are not reached in that run. Subsequent validation
uses the pinned JDK and headless AWT for the server suite.

The independent check then passes CLI (19 suites / 112 cases) and fails architecture with
`[E-CONCEPT] ImportService is defined twice among the model parts` and
`[E-CONCEPT] Imports is defined twice among the infra parts`. The existing media import
service keeps its name. The coordinator becomes `ImportedBundles`; owner bindings become
`LibraryImports`, `ResearchImports`, `AutomationImports` and `MediaImports`. These are distinct
concepts with distinct names; no architecture rule or classification changes. A fresh complete
validation starts after the rename.

That complete run exits successfully with `JAVA_TOOL_OPTIONS=-Djava.awt.headless=true`, the
pinned JDK and only test databases on port 55473:

| check | final result on the current working tree |
|---|---|
| util-data model and infra suites | pass: 40 suites / 233 cases |
| library model and infra suites | pass: 70 suites / 502 cases |
| research model and infra suites | pass: 44 suites / 328 cases |
| automation model and infra suites | pass: 3 suites / 4 cases; infra has no test suites |
| media model and infra suites | pass: 28 suites / 111 cases |
| server suites | pass: 185 suites / 1,655 cases; the optional real-converter case is disabled by its fixture default |
| CLI suites | pass: 19 suites / 112 cases |
| architecture suites | pass: 12 suites / 24 cases, including `E-CONCEPT` |
| root `Test/compile` | pass |
| staged format script | pass, including the rejection canary |
| import audit | pass: 45 changed Scala files, zero changes required |
| rename-tool fixture | pass after placing the entry point in its refactor namespace |

The optional converter case is controlled by `HISTMERSION_TEST_CONVERTER`, independently of
headless AWT. An additional command enables the existing clone-local converter and passes
with `SharedTransactionScopeSuite` (two suites / three cases), then passes in isolation
(one suite / one case). Neither focused run fails or ignores a case. This exercises the
remaining server case without claiming that the first server invocation enabled it.

The commit objects contain PGP signatures. `git verify-commit HEAD` cannot read the GPG trust
database in the sandbox (`Operation not permitted`); automatic approval review rejects the
escalated verification with `approval request failed`. No trust or signing configuration is
changed to bypass that refusal.

Requested cleanup of `target/m8-s8` and this continuation's `target/s8-*.log` files is rejected
by automatic approval review with `approval request failed`. They remain; no alternative
deletion mechanism is used. Stopping the stray formatter from the earlier wrong-JDK launch
is also rejected by automatic approval review. Neither that process nor GPG trust settings
is modified through another mechanism.

The range scan `gitleaks git --config .gitleaks.toml --log-opts='next-base..HEAD' --redact
--no-banner` passes before the final evidence commit; its final-head result is reported with
the head. Ledger comparison confirms 318 `same` sections and 195 S8 `notYet` sections, with
only the two attempt annotations changed. No branch is pushed. There is no remaining
compiler or architecture-rule blocker in this working tree, and no rule change is requested
from the owner. The new migration §6 row remains proposed.

## 58. S8 — catalogue import harness capture block (2026-12-16)

Continuation starts on `m8-s8` at `03aa4449ef`, with the 28 owner files from §57 staged and no
WIP commit. Those files are committed first, unchanged, in the five proposed groups. Each
commit is signed:

| commit | subject | files |
|---|---|---|
| `a4c18ef98b` | Prepare library rows and originals for coordinated imports | the eleven library/identity-source files listed in §57 |
| `c64cb4c9e2` | Prepare research rows for coordinated imports | the three research files listed in §57 |
| `0e9ba08c77` | Prepare automation rows for coordinated imports | the five automation files listed in §57 |
| `269be95529` | Prepare media rows for coordinated imports | the seven media files listed in §57 |
| `19aa87e669` | Prepare identity rows for coordinated imports | the two identity files listed in §57 |

`51c019d817`, `Add a scoped repair for carried SQL outcomes`, is also signed. Its files are
`tools/refactor/RepairCarriedSqlOutcomes.scala` and the input/expected files under
`tools/refactor/carried-sql-outcomes-fixture/`. The syntax refactor corrects the new catalogue
repositories' mistaken assumptions that `Sql.written` returns an `Either` and that the
creator serializer is named `write`. Its fixture passes for update maps, generators,
creator serialization, unrelated methods and idempotence. It is committed separately from
its application. The resulting writes retain the existing transaction's exception handling.

Thirty further Scala files are staged implementation drafts. They are **not accepted S8
implementation**, and are not committed as completed product changes. The proposed coherent
groups, if finished and validated, are:

- `Prepare catalogue rows for coordinated imports` — twelve files:
  - catalogue model: `events/EventExchange.scala`, `evidence/AttestationExchange.scala`,
    `exchange/CatalogueAuxiliary.scala`, `periods/PeriodExchange.scala`,
    `places/PlaceExchange.scala`;
  - catalogue infra: `events/PostgresEventExchange.scala`,
    `evidence/PostgresAttestationExchange.scala`, `exchange/CatalogueImports.scala`,
    `exchange/PostgresCatalogueAuxiliary.scala`, `periods/PostgresPeriodExchange.scala`,
    `places/PostgresPlaceExchange.scala`;
  - catalogue infra test: `exchange/CarriedCatalogueContractSuite.scala`.
- `Assemble coordinated bundle imports in the server` — five server files:
  `BundleWiring.scala`, `ImportWiring.scala`, `histmersionServer.scala`,
  `BundleHttpSuite.scala`, `TestComposition.scala`.
- `Expose direct and kept imports through shared operations` — thirteen files:
  - util-data model: `exchange/ImportedBundles.scala`, `exchange/MergePlans.scala`;
  - util-data model test: `exchange/ResolutionSuite.scala`;
  - util-data surface: `exchange/ImportControllers.scala`, `exchange/MergeAnswers.scala`,
    `exchange/MergeControllers.scala`, `exchange/handlers/BundleHandlers.scala`,
    `exchange/handlers/MergeHandlers.scala`;
  - util-data wire: `exchange/BundleOperations.scala`, `exchange/Merge.scala`,
    `exchange/MergeMarkdown.scala`, `exchange/MergeOperations.scala`;
  - server: `Composition.scala`.

The catalogue draft adds carried writes on the four record ports and seven auxiliary
collections, then prepares detached batches for registry dispatch. The server draft
assembles the six import owners over the shared transaction, original store and history.
Capability collections are passed to their consumers and consumed in place through
`map`/`foldLeft`; none is indexed, searched or bound to a local collection.

The surface draft routes streamed REST/CLI input and JSON kept-hash/base64 input through
`ImportedBundles`. JSON input is intended to give MCP a direct archive input through the
shared operation declaration. This is an unverified draft choice; no MCP, REST or CLI
import acceptance test has executed. Resolution bundle identity is carried into the
coordinator so a streamed import can check it before staging. The new decoder and the
surface behavior still need their tests and reference-page updates.

Compilation of the catalogue main sources passes. The first carried-place/period contract
run executes four cases: both memory cases pass; both PostgreSQL cases fail because normal
write triggers replace the carried timestamps. The contract harness had not enabled the
import transaction flag. The subsequent attempt enables that flag before invoking its
lent write callback and fails capture checking. The final command is:

```text
sbt --client 'catalogue-infra/testOnly *CarriedCatalogueContractSuite; util-data-model/testOnly *ResolutionSuite; util-data-surface/compile; server/compile'
```

The exact diagnostic body at catalogue infra test
`exchange/CarriedCatalogueContractSuite.scala:68:22` is:

```text
-- [E007] Type Mismatch Error
68 |                      _ <- sql"SELECT set_config('histmersion.importing', 'on', true)".query[String].rows
   |                      ^
   |Found:    (x$1: Vector[String]{val prefix1: Array[Object^'s1]^'s2}) ->{work, contextual$2}
   |
   |  Either[
   |    com.histmersion.util.nonempty.NonEmptyVector[
   |      com.histmersion.domain.kernel.problem.Problem^'s3]^'s4,
   |  B^'s5]^'s6
   |Required: Vector[String] =>
   |  Either[
   |    com.histmersion.util.nonempty.NonEmptyVector[
   |      com.histmersion.domain.kernel.problem.Problem^'s7]^'s8,
   |  B^'s9]
   |
   |Note that capability `any` cannot flow into capture set {} of value x8.
   |
   |where:    =>  refers to a root capability created in anonymous function of type (using contextual$2²: com.histmersion.domain.kernel.database.WriteTx):
   |  Either[com.histmersion.domain.kernel.problem.Problems, B] when checking argument to parameter f of method flatMap
   |          any is a root capability classified as Unscoped in the type of value prefix1
   |
69 |                      result <- work
70 |                    yield result
```

The task explicitly says to report a blocking diagnostic and stop. Implementation stops at
this diagnostic. No rule, capture classification, dependency edge, compiler setting,
suppression, canary or enforcement file changes. This is a failing harness design, not
evidence that a conforming import implementation is impossible. No owner decision to
weaken enforcement is requested.

There is **no new public-operation parity credit**. All 195 S8 sections remain `notYet`:

| frozen answer | S8 sections | remaining reason |
|---|---:|---|
| `data/import.txt` | 92 | assembled public import/result and complete row comparison have not executed; final harness does not compile |
| `catalogue/data.txt` | 17 | empty imports and their carried/auxiliary rows have not run through the public operation |
| `catalogue/exchange.txt` | 24 | incremental/copy imports remain unexecuted; local renames, deletions and anchor follow-ups are not complete in the draft |
| `library/exchange.txt` | 27 | owner preparations are committed; public empty/incremental imports and full body/original/derived-row comparisons remain unexecuted |
| `research/exchange.txt` | 23 | owner preparations are committed; public import/history/derived-link final-state comparison remains unexecuted |
| `media/exchange.txt` | 12 | owner preparations are committed; public imports, original bytes and semantic-link final-state comparison remain unexecuted |

The six groups above exhaust the S8 ledger ownership. Existing S9 apply/merge/final-state
ownership remains unchanged. Whole/since scopes, repeated import, dry run and refusals,
fault rollback on both twins and file stores still need assembled-operation coverage.
No frozen answer, artifact, section hash, status or dependency is re-recorded or changed.
Only the two import attempt annotations point to this section; §57's coordinator evidence
remains recorded there. The ledger still has 318 `same` sections overall.

Validation for this continuation uses the pinned GraalVM JDK 25.0.5.1, sbt 2.1.2 and
headless AWT, without Metals. Database tests use only the test cluster on port 55473 and
disposable names ending `_test`.

| check | result |
|---|---|
| catalogue model/infra main compilation | pass before the final test-harness change; no catalogue main source changes afterward |
| carried catalogue contract, initial executed run | 2 memory cases pass; 2 PostgreSQL cases fail with trigger-replaced timestamps |
| carried catalogue contract, final run | test compilation fails with the capture diagnostic above; no tests execute |
| resolution suite, util-data surface and server in the final chained invocation | not reached after the first task fails |
| remaining touched-part suites, server/CLI suites, architecture and root `Test/compile` | not run after the explicit stop condition; §57's earlier results are not claimed for these drafts |
| staged format script | pass: rejection canary and all tracked sources |
| import-conventions `--check` | pass: 140 changed Scala files inspected, zero changes required |
| SQL-outcome refactor fixture | pass |
| `git diff --cached --check` | pass |
| gitleaks `next-base..HEAD` | pass before the evidence commit; final-head result is reported separately |

The six new commit objects contain PGP signatures. No trust or signing configuration is
changed. No WIP commit is replaced, branch switched, stash created or push attempted.
The owned interactive sbt server is shut down after the failed check.

Cleanup of `target/m8-s8`, `target/format-check` and `target/s8-*.log` is rejected by automatic
approval review with `approval request failed`; none is deleted through another mechanism.

## 59. S7 and S8 rebase and public imports (2026-12-16)

`next-base` is refreshed to `1a049ebda136b018cf7d1eb0c04ee0d2458c1342`. S7 is replayed with
signed commits onto it. The YAML document keeps the new Java scalar aliases and S7's scalar,
presence and key readers. The settings contract keeps all three merge-history settings and
the minhash seed, in the order emitted by the settings registry. S8 is then replayed onto
S7's repaired head, `ecbca1d9038aa8f8fa73439fffdd5a9d0a79572d`. Its migration conflict retains
the landed M9 decisions and the S8 proposal; source renaming retains the shared transaction
and named alias arguments. No enforcement, rule, classification, dependency or canary changes.

The original thirty staged drafts are first protected by a signed WIP commit. After replay,
only that temporary commit is soft-reset, restoring all thirty drafts to the index. The
finished drafts are included in the proper commits below; no WIP commit remains. No stash,
push, unsigned commit or verification bypass is used.

The catalogue harness's capture error is resolved by matching the SQL result directly before
evaluating its lent work. Capability collections remain parameters of their consumers and are
consumed through `map`/`foldLeft` in place. The decoded archive uses a shared input cell rather
than retaining an unscoped iterator in a shared input capability.

Production assembly supplies the six owners, staged original store, checked snapshots,
shared transaction, importing modes and atomic history. Page and chunk settings are read
at import time. Direct streamed REST/CLI imports and kept/base64 REST/MCP/CLI imports use
the same coordinator. The operation descriptors retain the dry-run, resolutions and edition
inputs. A typed transport wrapper keeps an upload's query input beside its stream; the
regression exercises both queried and unit-input uploads. Reader-only principals cannot
invoke either import write.

The mixed frozen archive is imported through the public operation handler over the production
PostgreSQL owner wiring. Dry run preserves every table and sequence; repeated import preserves
the entire resulting database. It reproduces all master result fields after normalizing the
plan hash, with the additive `ok` verdict excluded from that comparison. That additive verdict,
typed refusal diagnostics and the requested MCP tool are proposed in migration §6. The result
section therefore remains `notYet` for strict byte equality.

The replay verifies the SHA-256 of each complete rendered frozen table section, retaining
array order and all columns. It credits these **36** `data/import.txt` sections as `same`:

`alias_tombstones`, `article_aliases`, `article_links`, `article_versions`, `articles`,
`assessments`, `asset_links`, `assets`, `attestations`, `edges`, `event_aliases`,
`event_catalogue`, `event_datings`, `event_edges`, `event_participants`, `events`,
`finding_places`, `findings`, `goal_aliases`, `goals`, `periods`, `place_aliases`,
`place_footprints`, `place_links`, `place_names`, `place_relations`, `place_types`, `places`,
`queue_items`, `source_aliases`, `source_chunks`, `source_identifiers`, `sources`, `tombstones`,
`uid_aliases` and `unresolved_edges`.

The comparison found and corrected three concrete write differences. Carried creators use
the existing SQL column serializer that omits absent optional fields; the stored JSON codec's
null-preserving contract is unchanged. Article versions are allocated in archive blob order.
The derived stage rebuilds finding placements for touched source identities through the
catalogue's existing placement rules, with a source predicate on every assignment path.

No frozen answer, capture, section hash, dependency or artifact is re-recorded. The ledger
now has **354** `same` sections overall and **159 S8 `notYet`** sections:

| answer | remaining S8 sections | exact evidence boundary |
|---|---:|---|
| `data/import.txt` | 56 | the additive result verdict prevents strict result equality; the overall rows marker and 54 remaining table sections have no complete frozen-section replay in this test, including history, instance, migration, map, UI and spatial-reference sections |
| `catalogue/data.txt` | 17 | its separate empty catalogue archive and complete auxiliary-row scenario are not replayed through the public import |
| `catalogue/exchange.txt` | 24 | its since-history archive, local copy changes and final rows are not replayed through the public import |
| `library/exchange.txt` | 27 | its whole/incremental archive sequence and complete original/file/referrer comparisons are not replayed through the public import |
| `research/exchange.txt` | 23 | its whole/incremental archive sequence and retained-history/derived-link final state are not replayed through the public import |
| `media/exchange.txt` | 12 | its whole/incremental archive sequence, original bytes and semantic-link final state are not replayed through the public import |

Thus public import implementation and the mixed carried-row comparison are established;
complete S8 oracle acceptance is not. S9 apply and home-state credit is unchanged. Existing
coordinator contracts retain the database/memory refusal, fault rollback, snapshot-change,
file cleanup and history-failure cases; those are supplementary contracts, not credit for
the unexecuted frozen scenarios above. No compiler-rule exception is requested from the owner.

Signed S7 fixes are `d8c03fe854`, `Name automation ledger arguments inside callbacks`, and
`ecbca1d903`, `Repair S7 callbacks under the current lambda rules`. The former repairs the
landed M9 ledger callbacks exposed by the newly applied rules. The latter covers YAML,
settings, util-data and the server's S7 callback sites.

Signed S8 continuation commits and their coherent file groups:

| commit | subject | files |
|---|---|---|
| `8bee0b6307` | Add a scoped repair for carried creator columns | `UseCarriedCreatorColumns.scala` and its before/after fixture; committed before applying the tool |
| `9065aebbb4` | Repair committed S8 callbacks under the lambda rules | automation `AutomationImports`; library `SourceService`; util-data `ImportHistory`, `StoredImports`, `ReportRow`, `ImportedBundlesContractSuite` |
| `8dd59a3cdb` | Prepare catalogue rows for coordinated bundle imports | the twelve catalogue model/infra/contract files proposed in §58 |
| `e605ddce2b` | Check resolution bundle identities before import staging | util-data `ImportedBundles`, `MergePlans`, `ResolutionSuite` |
| `8308276968` | Expose coordinated bundle imports through shared operations | the server assembly and public operation files from §58, renamed `BundleImportControllers`; library/research retained writes, scoped gazetteer derivation, upload registry wrapper, HTTP/MCP/CLI/wire and mixed-archive regressions, three reference pages and migration/plan proposals |
| `7b63b3e404` | Include bundle imports in the MCP tool contract | server `McpSuite.scala`; add the requested write tool to the complete ordered tool expectation |
| final evidence commit | Record rebased import validation and frozen row credit | this section, `DataOracleSuite` and the ledger's 36 execution statuses plus two attempt annotations |

The 32 files in `8308276968`, with paths relative to their owning source package:

| location | files |
|---|---|
| server main | `BundleWiring.scala`, `Composition.scala`, `ImportWiring.scala`, `histmersionServer.scala` |
| server test | `BundleHttpSuite.scala`, `BundleImportReplaySuite.scala`, `BundleImportRows.scala`, `McpContractSuite.scala`, `MergeHttpSuite.scala`, `TestComposition.scala` |
| util-data surface | `exchange/BundleImportControllers.scala`, `exchange/MergeAnswers.scala`, `exchange/MergeControllers.scala`, `exchange/handlers/BundleHandlers.scala`, `exchange/handlers/MergeHandlers.scala` |
| util-data wire | `exchange/BundleOperations.scala`, `exchange/Merge.scala`, `exchange/MergeMarkdown.scala`, `exchange/MergeOperations.scala`; test `exchange/ImportOperationSuite.scala` |
| catalogue infra | `gazetteer/PostgresGazetteerRepository.scala` |
| library infra | `exchange/LibraryImports.scala`, `sources/PostgresSourceRepository.scala` |
| research infra | `articles/PostgresArticleExchange.scala`, `data/ResearchImports.scala` |
| operations | `registry/Registry.scala` |
| CLI test | `ImportCommandSuite.scala` |
| reference pages | `cli.md`, `mcp-tools.md`, `rest-api.md` |
| rewrite | `m8/plan.md`, `migration.md` |

Validation uses the pinned GraalVM JDK 25.0.5.1 / CE 25.6.5.1, sbt's server/client, headless
AWT and the real converter enabled. Database tests use only port 55473 and disposable names
ending `_test`; no Metals session is used.

S7 passes util-data config (3 suites / 6 cases), model (17 / 98), infra (20 / 111), wire
and wire-js (6 / 21 each), the surface/verified gates, settings (11 / 68), catalogue infra
(39 / 343), server (186 / 1,663), CLI (19 / 112), architecture (12 / 24) and root
`Test/compile`. Forced `testOnly *` runs have no failed or ignored cases. Staged formatting
and the 88-file import audit pass. Its final range scan over `next-base..m8-s7` is clean.

S8's forced owner suites all pass with no failed or ignored cases:

| part | suites / cases |
|---|---:|
| util-data config | 3 / 6 |
| util-data model | 17 / 100 |
| util-data infra | 23 / 135 |
| util-data wire and wire-js | 7 / 23 each |
| util-data surface and verified | gates pass; no test suites |
| library model and infra | 70 / 503 |
| research model and infra | 44 / 328 |
| automation model and infra | 3 / 4; infra has no test suites |
| media model and infra | 28 / 111 |
| catalogue model and infra | 54 / 400 |

The commands use `sbt --client` with `<part>/testOnly *` for each listed part. The focused
public import check passes `BundleImportReplaySuite`, `BundleHttpSuite`, `MergeHttpSuite`,
`McpContractSuite`, `ImportCommandSuite` and `ImportOperationSuite`, including the exact
36-section hash comparison. The creator-column syntax tool's fixture and idempotence check
pass. The staged format script passes its rejection canary and all tracked sources;
`ImportConventions.scala --check` inspects 150 changed Scala files with zero mismatches.

The remaining complete gates pass:

| check | result |
|---|---|
| operations `testOnly *` | 7 suites / 36 cases |
| server `testOnly *`, final full rerun | 188 suites / 1,666 cases |
| CLI `testOnly *` | 20 suites / 113 cases |
| architecture `testOnly *` | 12 suites / 24 cases |
| root `Test/compile` | pass, including the JVM and JavaScript test sources |

Every executed final suite has zero failed or ignored cases. The final chained invocation
is `sbt --client 'cli/testOnly *; architecture/testOnly *; Test/compile; server/testOnly *'`.
The enabled converter case passes as part of the full server run. Final formatting and
the 150-file import audit also pass after the MCP expectation change.

The first full server invocation finds one outdated tool-list expectation in
`McpSuite.tools/list offers every operation marked for MCP`: its diff adds
`+  "bundle_import",` after `merges`. Commit `7b63b3e404` adds exactly that requested
tool to the expectation and leaves the reader-only list intact. This is an additive
contract expectation, not a frozen-answer or snapshot re-record.

The owned sbt server is shut down normally. Requested deletion of `target/m8-s8`,
`target/format-check`, `target/rebase-*.log` and `target/s8-*.log` is rejected by automatic
approval review on both the ordinary command and its escalated retry, with
`approval request failed` and no further reason. Existing scratch remains; no alternative
deletion mechanism is used.

Both final branch ranges are scanned with `gitleaks git --config .gitleaks.toml
--log-opts='next-base..<head>' --redact --no-banner`; the final-head results are reported
with the heads. All replayed and continuation commit objects carry PGP signatures. No push
is attempted. The only remaining acceptance boundary is the 159 unproved S8 sections listed
above, with the additive public differences proposed in migration §6. There is no unresolved
compiler, capture-checking, architecture or test failure and no proposed rule change.

## 60. S9 empty-capture repair and apply validation (2026-12-16)

The continuation starts at `7093894861` on `m8-s9`. That superseded stop-only
commit is dropped. Its migration proposals are retained and updated with executable
evidence. The source commit `8dfd6c9120` remains in history, followed by
`8a9952acbc`, **Construct import and apply services in separate methods**.
No other branch, enforcement source, dependency edge, allow-list, compiler flag,
canary or suppression is changed. Nothing is pushed.

The first authorized attempt uses `Import()`, empty-capture enum indices
`ImportedBundles^{}` / `MergeApply^{}`, and explicit empty-capture type
arguments at both `configured` calls. It still fails with E007:

| Site in ImportWiring.scala | Diagnostic |
| --- | --- |
| 97:8, `Selection.Import()` | found `Selection[ImportedBundles^'s1]^`, required `Selection[ImportedBundles^{any}]^²`; capability `any` cannot flow into capture set `{}` |
| 142:8, `Selection.Apply(...)` | found `Selection[MergeApply^'s2]^`, required `Selection[MergeApply^{any}]^²`; capability `any` cannot flow into capture set `{}` |
| 221:11, `case Selection.Import()` | found `(x16 : Selection.Import^{x10})`, required `Boolean`; capability `x10` cannot flow into capture set `{}` |

The second authorized shape compiles: plain `importService` and `applyService`
methods construct their services directly from their parameters. There is no enum,
shared selector, polymorphic callback or rebound capability collection. Inline
writer vectors stay in the construction scope and are consumed by the existing
fold/map coordinator. The later import wiring adjustment supplies the source port
to research preparation.

### Executed apply behavior

The native mixed replay constructs the work collection through owner APIs,
exports next's archive, and imports that archive into the empty home collection.
It no longer hand-crafts a matching home collection or copies stored article rows.
Subsequent source, finding, article, event, goal and queue changes use the owner
ports. The replay starts a real PostgreSQL-backed merge-apply job, joins its worker,
and verifies terminal status remains readable after that worker stops.

A source rename legitimately retexts an article before its prepared article write.
Research preparation records the exact preimage and predicted referrer content.
The writer accepts that predicted content with the revision observed inside the
commit, since the referrer's clock can advance after preparation. Every other
article field must match. The regression advances that clock and injects an
unexpected title edit with the same revision; apply refuses
`Bundle.Refused.ConcurrentSnapshot`, rolls back the complete export, and can
retry the legitimate rename. The prepared write still uses repository CAS.

Successful job reports retain master's empty open-issue list. Stored apply reports
retain master's pre-follow-up shape: no merge id, log entry or replan count, and
an empty reviews array. The complete job result keeps those final fields.
Both the in-memory and PostgreSQL journals use the same pure projection.
Research applies automatic article merges before explicit decisions, with explicit
decisions ordered by issue id, preserving master's review task/result order even
when the record UUID order changes.

Research now retains the planned incoming text versions and snapshots the local
article after legitimate source-reference rewriting, before replacing its body.
The native replay retains nine versions in master's sequence. Source-triggered
snapshots retain the unrecorded creator used by master. Existing checked
`UseCarriedCreatorColumns` fixtures extend to normal article/version and job
inserts; their SQL writes use `StoredCreator.column`, preserving the existing
creator document codec and its explicit-null contract.

The native upload/apply replay takes a real PostgreSQL backup, applies the
mixed bundle through production wiring, checks a zero-change replan, and verifies
a replay takes no additional backup and changes no rows. Temporary bundle and
backup locations prevent fixture files from accumulating. Public HTTP and MCP
tests start and follow the same registered worker; stale-plan jobs carry typed
`merge-apply/PlanChanged` problems, and a reader cannot admit an apply. Caller
attribution retains the actual surface. CLI tests follow the dedicated status
operation without resubmitting, preserve failed/interrupted outcomes, and submit
only once for no-wait requests.

### Frozen answers and additive expectations

The unchanged `data/merge.txt` sections `# applied`, `# merges`, `# the merge`
and `# the ledger` match in full. The ledger records only those executed matches:
**358 sections are same**, including four S9 sections. All original frozen
bytes, section hashes, owners, dependencies and ordering remain unchanged.
The flat listing is master's array shape; its codec and schema are derived in the
wire part and reused by the shared operation and replay.

Normalization preserves array order and nonvolatile fields. It masks only the
existing measured values, timestamps, UUID/name identities, digests and backup
stamp. A pure regression checks those limits. The mixed replay's record identities
come from the existing compact bundle inputs; only identities are taken from the
captures, while state is built through next's owner operations and archives.

The explicit S9 brief adds MCP apply/status, and the optional generic job detail
adds `mergeApply: null` for unrelated jobs. The MCP expectation adds exactly
`merge_apply` and `merge_apply_status` for the owner and only status for a reader.
The acquisition and catalogue replay adapters add only missing nullable
`basemap` / `mergeApply` fields to old job expectations, including nested jobs.
No captured answer is re-recorded. Migration §6 retains the three proposed
differences: MCP apply/status, staging/backup outside the write transaction, and
typed failed-job refusals.

### Stored JSON rule blocker

S9 remains incomplete. The complete home SQL row comparison is retained as a
failing diagnostic; no table section receives execution credit. The four complete
response sections above match before that assertion. The remaining domain apply
rounds and master cross-reading next's writes have not been completed.

The stored merge report and resolution encoders currently use the shared Strict
configuration, which omits absent optional fields. Master's frozen SQL documents
retain explicit nulls. An attempted local strict configuration preserving nulls
fails compilation at `RecordedJson.scala:7:8`:

```text
[E-SCHEMA] a second JsoniterConfig: codecs and schemas share the one in boundary-json (rewrite/design/kernel.md §6)
```

The failing experiment and its unused migration tool are removed. Implementation
stops on this rule as the S9 brief requires. No configuration, enforcement source,
allow-list or suppression is changed. Proposed owner direction: support a strict
legacy stored-document profile centrally in boundary-json while retaining the
single-configuration rule, or explicitly decide the stored-null contract. This
is a proposal, not an accepted migration difference.

The final mixed replay compares all 86 home table sections without weakening the
assertion. Eighty-two match diagnostically; the complete row result still fails
and no table section is credited. The four remaining differences are:

| Table | Exact comparison result / remaining difference |
| --- | --- |
| `flyway_schema_history` | expected 7 rows, actual 8; next includes V117 |
| `jobs` | both 1 row; only added `detail.basemap` and `detail.mergeApply` differ |
| `map_changes` | expected 14 rows, actual 9; cache-invalidation transaction rows remain unclassified |
| `merges` | both 2 rows; absent nullable report and resolution fields differ from explicit nulls |

The two other mixed-replay cases pass: unexpected same-revision referrer edits
roll back and retry, and normalization preserves array order and nonvolatile
tokens. The failing complete-row assertion remains in the retained test.

The full server run also exposes three additive expectation failures. They are
left unchanged after the rule stop:

```text
CatalogueOracleJobSuite.scala:14: munit.ComparisonFailException
recorded jobs expect an explicit absent basemap plan
```

Its expected object lacks the newly added `mergeApply: null`.

```text
McpContractSuite.scala:55: munit.ComparisonFailException
unexpected: merge_apply: only next offers it, merge_apply_status: only next offers it; missing:
```

```text
OpenApiContractSuite.scala:42: munit.ComparisonFailException
diff assertion failed
+schema JobDetail.properties: only next has mergeApply = {"type":["string","null"]}
```

The standalone mixed row failure is at `DataMergePlanReplaySuite.scala:984`
(`munit.FailException`). These are remaining failures, not approved differences
or green full-server evidence.

### Validation evidence

The pinned GraalVM CE 25.6.5.1 / Java 25.0.5.1 and sbt 2.1.2 run without Metals.
Every database run uses port **55473** and names ending in `_test`.
The original full server attempt reports five additive-expectation failures and
then exits with `Forked test process exited with code 134`. macOS records
`EXC_CRASH / SIGABRT` in AWT/AppKit application registration
(`___RegisterApplication_block_invoke`). The owned server is restarted with
`JAVA_TOOL_OPTIONS=-Djava.awt.headless=true`; no repository setting changes.

After correcting the additive expectations, acquisition, catalogue and MCP
replays pass. Root `Test/compile` passes. A preceding compile overlapped formatting
and reported E-FORMAT; the formatted retry passes. CLI passes 20 suites / 116
cases and architecture passes all 12 suites.

The existing apply contracts pass on both twins: 20 coordinator cases and six
apply-run cases. The report projection adds two pure cases and the shared wire
operation adds three. The final validation compiles the touched library,
research, data and jobs parts, server and CLI, then root `Test/compile`.
Forced `testOnly *` runs cover library infra, research model/infra, data
model/infra/wire, jobs infra, CLI, architecture and server. Final results are
recorded below.

The final import audit inspects **192 Scala/tool files** across `next-base`
and the worktree and reports zero required changes. The staged format script
passes both its E-FORMAT canary and every tracked source. An initial standalone
formatter invocation accidentally used the shell JDK and failed with
`UnsupportedClassVersionError`; the pinned-JDK retry passes. No source was
changed by that failed invocation.

| Final forced test task | Result |
| --- | --- |
| `library-infra/testOnly *` | 41 suites pass |
| `research-model/testOnly *` | 15 suites pass |
| `research-infra/testOnly *` | 29 suites pass |
| `util-data-model/testOnly *` | 19 suites pass, including the report projection |
| `util-data-infra/testOnly *` | 24 suites pass, including both coordinator twins |
| `util-jobs-infra/testOnly *` | 7 suites / 55 cases pass |
| `util-data-wire/testOnly *` | 8 suites pass |
| `cli/testOnly *` | 20 suites / 116 cases pass |
| `architecture/testOnly *` | 12 suites pass |
| `server/testOnly *` | 188 suites: 184 pass, four fail; zero errors/cached suites; no AWT abort |
| `catalogue-infra/testOnly *EventExchangeSuite` | 1 suite / 2 cases pass |
| `util-jobs-surface/testOnly *` | 1 suite / 1 case passes |
| `util-basemap-surface/testOnly *` | 2 suites / 28 cases pass |

The source-head gitleaks scan of `next-base..HEAD` inspects 63 commits and
reports no leaks. The final evidence commit contains only these two documents;
the range scan is repeated after that commit.

The unchanged lifecycle source retains its earlier cache-off evidence:
`util-data-verified/verify` reports **329 valid conditions**, comprising
314 Valid and 15 Trivial, zero cached, invalid, unknown or timed-out conditions;
report SHA-256
`988afde57d878248c9527d8b2cdf1481017b96c494ab82238c67d06cf26d19e8`.
The server used `-Dhistmersion.verify.fresh=true` (`--vc-cache=false`), with the
solver and proof policy from `s6-verification.md` unchanged. Both exhaustive
adapter laws pass. This continuation does not claim another cache-off proof.

### Commit ownership

| Commit | Files / purpose |
| --- | --- |
| `8a9952acbc` | `server/ImportWiring.scala`: direct construction fallback |
| `2386975e19` | `tools/refactor/FlattenMergeListing.scala` and before/after fixtures: checked mechanical migration |
| `8dd1cc720f` | wire `MergeHistory`, `MergeMarkdown`, `MergeOperations`; surface `HistoryControllers`: flat listing result and wire codec/schema |
| `f4c7a48bd3` | server `AcquireWorkflowReplaySuite`, `CatalogueOracle`, `McpSuite`: strictly additive expectations |
| `0c927242f3` | catalogue model `EventExchange`, infra `PostgresEventExchange` / `CatalogueImports`, server `CatalogueContributionSuite`: event deletion owner and both-twin coverage |
| `3314d9aa40` | jobs model `Job` / `JobService` / `MergeApplyRuns`, infra `PostgresJobRepository` / `JobRow` and service/run contracts; jobs surface `JobsAnswers` / `JobsControllers`; data surface `MergeAnswers` / `MergeApplyJobs` / `MergeHandlers`; server `ServerAnswers`, bundle HTTP/import, media jobs and startup tests; CLI job projections, basemap test facade and wire operation suite: typed status plus legacy result/digest retention |
| `c3c408e2a5` | `tools/refactor/UseCarriedCreatorColumns.scala` and its before/after fixtures: checked article/version and job insert migration |
| `5680d4a3f0` | data model `Report` / `MergeApply` / `ReportSuite`, infra `StoredApplyJournal`: historical projection shared by both journals |
| `3a80148a70` | research infra `PostgresArticleRepository`, jobs infra `PostgresJobRepository`: result of the checked creator-column migration |
| `561c51b1b5` | library infra `LibraryImports`; research model `Article` / `ResearchPlan`, infra `ResearchImports`; server `ImportWiring`, `DataMergePlanReplaySuite`, `BundleImportRows`, `DataOracleSuite`, oracle ledger: legitimate preimages, retained versions and native replay, including the unresolved full-row diagnostic |
| final evidence commit | `rewrite/m8/acceptance.md`, `rewrite/migration.md`: executed results, exact stop diagnostic and proposed differences |

The owned headless sbt server shuts down normally through its client; its process
exits with code zero. Automatic approval review rejects the explicitly requested
cleanup of `target/s9-*` and `target/format-check` with `approval request failed`,
without a further reason. All 104 S9 scratch files and the format-check directory
remain; no alternate deletion mechanism is used.

Earlier automatic approval review also rejects deletion of the synthetic archive
left by the old fixture with the same message. The fixture is repaired to use
temporary storage. The remaining untracked archive is not committed.

## 61. S9 stored job detail and home row credit (2026-12-16)

This continuation starts at `fb0271081c` and supersedes §60's stop. No enforcement
source, configuration, allow-list, compiler flag or suppression changes; nothing is
pushed. The stored-JSON blocker is resolved by the coordinator's direction: stored merge
documents keep the one shared strict configuration (`WireConfig.Strict`), and the null
spelling becomes a proposed migration §6 row instead of a second configuration.

### Job row shape

The apply job no longer stores a stringified copy of its status under a new
`detail.mergeApply` field. The run records master's shape: the plan hash in `detail`,
the bundle digest in `sha256` (set when the run starts, inside the admitting
transaction), the report in `result`. Dedicated status reads its typed answer back from
them. `JobDetail.mergeApply`, its mechanical migration tool and the adapters expecting it
are removed, so `OpenApiContractSuite` and `CatalogueOracleJobSuite` pass unchanged;
`McpContractSuite` lists `merge_apply` and `merge_apply_status` as next-only tools (the
existing proposed §6 row). The runs contract checks the recorded digest on both twins.

### Home rows of the mixed apply

All 86 home tables are compared. Eighty-two match master byte for byte and are credited
through `tools/refactor/CreditM8Ledger.py`. Four differ, each pinned exactly by
`DataMergePlanReplaySuite` (any other drift fails) and each a proposed §6 row:

| Table | Pinned difference |
| --- | --- |
| `merges` | equal once absent optional fields are read as master's `null` (strict config) |
| `jobs` | equal once the shared record's `detail.basemap: null` is added (M6 S5b) |
| `map_changes` | 9 rows against 14; the apply bumps each changed group exactly once (`corpus`, `events`, plus `media`); master's import and apply touched every group |
| `flyway_schema_history` | master's 7 rows plus next's V117 (M7 S9); an owner question against §2 |

They and the `# home's rows` heading stay `notYet` until the owner decides.

### Library apply round

`LibraryApplyReplaySuite` replays master's library exchange through next's owners: the
lib collection's writes from the captured requests, a real import into home, both sides'
edits, the plan with every question answered (the citekey collision renamed to
`zxtaken2020_xlib`), and a persistent apply job. It exposed two apply bugs in
`LibraryImports`, both fixed:

- a source folded into the local one keeps the local body, which the bundle does not
  carry; its scan was refused as `MissingBlob`. It is now read from the local source;
- a parked edge was promoted to a resolved edge whose target the same apply deletes
  (`edges_dst_source` violation). A removed source is no promotion target; the edge stays
  parked, as on master.

All 17 S9 steps of `library/exchange.txt` (applied, merges, the merge, the ledger, the
heading and twelve tables) now match master byte for byte.

### S9 credit

| Answer | S9 steps | same |
| --- | --- | --- |
| `data/merge.txt` | 91 | 86 |
| `library/exchange.txt` | 17 | 17 |
| `research/exchange.txt` | 30 | 0 |
| `catalogue/exchange.txt` | 25 | 0 |
| `media/exchange.txt` | 7 | 0 |
| total | 170 | 103 |

The ledger holds 457 `same` steps in all.

### Still open

- Research (30), catalogue (25, three rounds) and media (7) apply rounds. The existing
  domain plan suites rebuild home by repeating the shared writes on a contribution-level
  world; an apply replay needs a real import into a full world, as the library replay
  does. Media's setup also needs places, an event, covers and licences the plan suite
  skips.
- Master cross-reading next's writes is argued in the §6 rows (master reads `report` as
  JSON, absent optionals as `None`, and skips unknown job-detail keys) but not executed
  against a master build.
- `BundleImportReplaySuite` needs the Postgres client tools at
  `runtime/postgres/.pixi/envs/default/bin`; a fresh worktree has none, so the run linked
  the shared runtime's directory there for the duration of the validation.

### Validation

Pinned GraalVM CE 25.6.5.1 (Java 25.0.5.1), sbt 2.1.2, no Metals, the test cluster on
port 55473 (`histmersion_test`), `-Djava.awt.headless=true`.

| Forced task | Result |
| --- | --- |
| `server/testOnly *` | 189 suites: 187 pass; `BackupOracleSuite` and `RestoreReplaySuite` refused `ToolMissing` (no `pg_dump` on `PATH`) and pass when rerun with the cluster's client tools on `PATH` |
| `util-data-infra/testOnly *` | 24 suites pass (with `pg_dump` on `PATH`; without it the three backup suites refuse `ToolMissing`) |
| `util-jobs-infra/testOnly *` | 7 suites pass, the runs contract on both twins |
| `library-infra/testOnly *` | 41 suites pass |
| `util-data-wire/testOnly *` | 8 suites pass |
| `cli/testOnly *` | 20 suites pass |
| `architecture/testOnly *` | 12 suites pass |
| root `Test/compile` | passes |
| `scripts/enforcement/format-check.sh` | canary fails as required; every tracked source formatted |
| `ImportConventions.scala --check` | 23 changed Scala files, 0 changes required |

## 62. S9 research, media and catalogue apply rounds (2026-12-17)

This continuation starts at `68e7f5ac62`. No enforcement source, configuration, allow-list, compiler flag,
canary or suppression changes; nothing is pushed. Each round replays master's scenario through next's owners in
the model of `LibraryApplyReplaySuite`: the source collection's writes from the captured requests, a real import of
its bundle into home, both sides' edits, the plan answered as master answered it, and an apply through a persistent
job, then every frozen S9 section compared byte for byte.

The owner decided the V117 row: migration §6 now reads "accepted, owner decision 2026-12-17 (#583)".

### Research round (`ResearchApplyReplaySuite`)

lib's sources and articles, a real import of lib's first bundle into home, both sides' edits, lib's whole and
since-the-shared-history bundles imported into a fresh copy and into inc, the plan with every question kept right,
and the apply. One apply bug, fixed in `ResearchImports`: an article the plan writes was rebuilt from its bundle
line, which carries neither the coverage filter nor the coverage reasons, so the apply wiped home's reason on
`zr_walls`; the written article now keeps the local filter and reasons. The two article-version identities lib's
database assigns (`uuidv7()`, as on master) are aligned with master's captured ones after the writes, because the
ledger orders entries by foreign uid; the in-memory twin draws them from the site's identities (open, below).
All 30 S9 steps match, including `review_ledgers` of the copy and inc imports.

### Media round (`MediaApplyReplaySuite`)

The source collection is built as master's media scenario built it: the place import (`zq_tell`, `zq_cove`), both
sources with their findings, the source licence, the event `zq_siege`, the figures and their patches, the links, a
link created and deleted into the bundle's tombstone, and the filled licences; then a real import into an empty
home, both sides' changes, the plan answered as the plan rounds answer it, and the apply. Output is normalised by
master's media rules. No apply bug surfaced: the applied answer, the ledger and home's four media tables match,
asset-link serial ids included (7 steps). Covers, the bookmark and the ISBN/Calibre setup rows are not replayed:
none reaches the bundle or a compared table.

### Catalogue round (`CatalogueReplaySuite`, postgres apply case)

The plan replay runs a third time with home built by a real import of cat's shared bundle instead of repeated
writes; the three frozen plan rounds still match, and home's changes are timed before cat's as on master. The apply
of the third round's answers exposed these bugs, fixed:

- a place renamed on the other side kept its local id (the upsert matched the uid but never changed the id), so its
  names were written under a missing id (`place_names_place_id_fkey`). The import now follows the rename first, as
  master's `followRenames` did: the local place takes the incoming id, the old id stays an alias, attestations and
  asset links follow. Events follow renames the same way;
- a place the plan deletes (`zz_well`, merged into `zz_hill` on cat) was never removed. Delete rows of places are
  removed and buried as events' were; `PlaceExchange.removed` exists on both twins, and the in-memory exchange
  follows renames too (`PlaceExchangeSuite` covers both on both twins);
- every catalogue row a catalogue repository wrote itself stored its creator with explicit nulls, and an automated
  creator's agent kept nested nulls through `StoredCreator.column`. The checked creator-column migration
  (`tools/refactor/UseCarriedCreatorColumns.scala`, fixture extended) now covers the catalogue writes, an event
  written from a bundle line stores the carried creator without nested nulls (`StoredCreator.carried`; master's own
  writes keep an agent's null fields, which the media import oracles check), and `event_catalogue.record` is stored
  without null fields.

21 of the 25 S9 steps match (merges, the merge, the `# home's rows` heading and 18 tables). Four stay `notYet` and
are pinned exactly by the replay (any other drift fails):

| Step | Remaining difference |
| --- | --- |
| `# applied` | `replanChanges` 1 against master's 0 |
| `# the ledger` | the first import records no `RecordTombstone` rows for the bundle's place and event tombstones |
| `## attestations` | home's own attestation `zzpairb2001_home:zz_hill` is not anchored to its passage (offsets null) |
| `## tombstones` | the attestation the plan drops (`zzpaira2001_cat:zz_mound`) is not buried: the plan's effect tombstones are not written |

### S9 credit

| Answer | S9 steps | same |
| --- | --- | --- |
| `data/merge.txt` | 91 | 86 |
| `library/exchange.txt` | 17 | 17 |
| `research/exchange.txt` | 30 | 30 |
| `catalogue/exchange.txt` | 25 | 21 |
| `media/exchange.txt` | 7 | 7 |
| total | 170 | 161 |

The ledger holds 515 `same` steps in all.

### Still open

- The four catalogue steps above. The tombstone and ledger rows need the identity owner to write a plan's effect
  tombstones (with a clock it does not have today) and the catalogue's import rules to plan `RecordTombstone` rows
  for place and event tombstones; the attestation anchor is a home-side write in the replay harness, not the apply.
  `replanChanges` is expected to follow from the dropped attestation's tombstone.
- Twin parity: the in-memory event exchange does not follow an event rename on import; the PostgreSQL article
  repository draws version identities from `uuidv7()` where the in-memory one draws them from the site's identities.
- `data/merge.txt`: the four pinned tables and its `# home's rows` heading; `flyway_schema_history` is now an
  accepted difference.
- Master cross-reading next's writes is still argued, not executed.
- One full server run failed the catalogue apply case once with `Fault(IllegalStateException, a shared transaction
  belongs to its opening thread)` from `applyJobs.start` inside `Scope.supervisedWith`; it passed in every isolated
  run and in the final full run. Explained and fixed by `2b53fa1744` (recorded 2026-12-22): the carrier was a
  `ScopedValue`, whose lookup the GraalVM JIT miscompiles once hot, so `start`'s virtual thread read the binding of
  the fork running `MergeApply.applyFile` on the same carrier; both carriers are now `util.database.Ambient`'s
  `ThreadLocal`. The same cause failed §55's `RealConverterDbSuite`. A fork started inside a shared scope is now
  refused at run time (`SharedTransactionScopeSuite`, ADR 0073); see
  `rewrite/investigations/2026-12-22-open-findings.md` §2.

### Validation

Pinned GraalVM CE 25.6.5.1 (Java 25.0.5.1), sbt 2.1.2, no Metals, the test cluster on port 55473
(`histmersion_test`), `-Djava.awt.headless=true`, the cluster's client tools on `PATH` and the shared pixi runtime
linked for the duration of the runs.

| Forced task | Result |
| --- | --- |
| `server/testOnly *` | 191 suites pass, zero cached |
| `cli/testOnly *` | 20 suites pass |
| `architecture/testOnly *` | 12 suites pass |
| `research-infra/testOnly *` / `research-model/testOnly *` | 29 / 15 suites pass |
| `catalogue-infra/testOnly *` / `catalogue-model/testOnly *` | 40 / 14 suites pass (`PlaceExchangeSuite` twins included) |
| `util-database-infra/testOnly *` | 18 suites pass |
| root `Test/compile` | passes |
| `scripts/enforcement/format-check.sh` | canary fails as required; every tracked source formatted |
| `UseCarriedCreatorColumns.scala --self-test` | passes |
| `ImportConventions.scala --check` | 23 changed Scala files, 0 changes required |

## 63. S11 — global lint service and public operations (2026-12-17, partial)

S11 is implemented in part on branch `m8-s11`; this is **not S11 acceptance**.

What runs through public execution now:

- util-data model `checks`: `CheckPlan` (registered report order across owners; requested
  names trimmed, case-folded, deduplicated in the order asked; unknown names refused with
  every unknown and known name; fixes by rank, every-call ones always, named ones on request,
  unknown names selecting nothing), `CheckService` over the owners' `Checks` ports with its
  memory twin, `Report` and `Fixed` (all eleven counters). A registered rule its owner does not
  serve is refused as `Unserved` when named and left out of the default report.
- Owner adapters: library (20 rules; `unresolved-short-citekeys` rank 10 and `stale-chunks`
  rank 20 as separate every-call fixes), research (6 rules; `article-critique-pairing` rank 80
  when named), media (`media-licence`), catalogue (`event-correction-conflict`).
- Operations: `GET /api/lint`, `POST /api/lint/fix` (REST, CLI `lint`, `lint fix`) and the
  MCP `lint` tool with master's `rules`, `fix`, `article`, `source` arguments
  (`POST /api/lint/tool`); `lint.max-items` from settings. Proposed §6 rows: permissions, the
  tool's route, the CLI spelling, per-owner snapshots and the unserved rules.

Frozen answers matched through the public endpoints on Postgres:

| answer | sections | result |
|---|---|---|
| `library/lint.txt` | `every rule`, `the safe fixes` (whole answer, all twelve fields), `every rule after`, `the rows` | same for the 28 served rules; the six place/finding rules recorded `notYet` |
| `research/lint.txt` | per-rule report, named fix (whole answer), report after, every-call fix, aggregate before/after | same (`ResearchOracleReplaySuite`, 454 cases) |
| `library/sources.txt` | `tool lint {"source":…}` | same (146 same, none left not yet) |
| `data/lint.txt` | `the safe fixes on a copy` | the all-zero answer equals a repeated fix on the library collection (idempotence); the copy's own precondition is not replayed |
| `media/pictures.txt` | `GET /api/lint?rule=media-licence`, `tool lint` | the memory twin answers master's tool text; the Postgres replay still compares a test-side projection (`MediaContributionSuite`) |

Not done, with the reason:

- `finding-geocode`, `finding-unplaced`, `finding-placeholder`, `place-kind`,
  `place-grid-point`, `place-imported-point-area`: reports and the five named fixes (ranks
  30–70) need master's `PlaceReview`, `PointAreas`, `FindingPlaceRepo` and geocoder logic
  ported into catalogue; next has none of it yet. `CatalogueLintSuite` still runs its
  test-side queries for the three place rules.
- `data/lint.txt` `every rule` over the replayed work collection (S0's `DataOracleSuite`
  request 4) needs the setup operations of request 2 and the bundle round trip replayed.
- `POST /api/lint/markdown` and the tool's `text`/`field` subject; the CLI's bounded
  repair loop and `--fix`/`--article`/`--source`/`--file` flags of the combined command.
- Stale-token cases beyond the owners' existing guarded writes (library reindex, research
  pairing) were not added at the global level.

Validation: `util-data-model` `LintServiceSuite` 9 cases, `util-data-config`
`LintConfigSuite` 2, `LintRoutesSuite` 7, `LibraryLintReplaySuite` 2,
`ResearchOracleReplaySuite` 454, `LibraryOracleReplaySuite` 4, `McpSuite` 9,
`McpContractSuite` 2, `OpenApiContractSuite` 3, `DataContributionsSuite` 5, library
check suites 24 and `cli/test` all pass.

## 64. S11 continued — the place and finding rules (2026-12-17, partial)

Branch `m8-s11b`, stacked on `m8-s11`. Still **not S11 acceptance**: the Markdown checks and
`data/lint.txt` `every rule` remain open (below).

What now runs through public execution:

- catalogue model: `gazetteer.FindingCheck` (the moves, placements and placeholders of master's
  geocoder repair, their lint lines, the great-circle distance, the atlas grid centre) and
  `FindingCheckService` over the local gazetteer's geocoder (`Geocoding.resolve`; no network);
  `places.PlaceReview` (place-kind's proposals), `places.PointAreas` (the point-area listing and
  its fix line), `places.GridRelocation` and `PlaceCheckService`. Each service has a Postgres
  implementation (`PostgresFindingCheckRepository`, `PostgresPlaceCheckRepository`, every query
  totally ordered) and an in-memory twin over `CatalogueState`; one contract per service runs on
  both. The in-memory state carries no linked records' coordinates, so its grid relocation is
  always empty.
- Adapters: the master registry, frozen by `DataContributionsSuite`, keeps `finding-geocode`,
  `finding-unplaced` and `finding-placeholder` with the library, so `LibraryChecks` serves them
  through `PlacementChecks` over the catalogue's `FindingCheckService` (library sees catalogue);
  `CatalogueChecks` serves `place-kind`, `place-grid-point` and `place-imported-point-area` beside
  `event-correction-conflict`. All 34 rules and the eight safe fixes (ranks 10–80) are served;
  no rule is `Unserved`.
- `LibraryLintReplaySuite` replays the whole collection including both place imports, every
  rule, the safe fixes, the three named-fix sections and every rule after, and credits eight
  `library/lint.txt` ledger sections by digest (`DataOracle.replaySection`): both place imports,
  `every rule`, `the safe fixes`, the three named sections and `every rule after` (362 `same`).
  The puts (creator trimmed) and `the rows` stay `notYet`.
- `CatalogueLintSuite` reads the three place rules through `CatalogueChecks` over the
  Postgres `PlaceCheckService` instead of test-side SQL and matches `catalogue/data.txt`'s rows.

Proposed §6 row: `place-imported-point-area`'s re-match reads whole place names, not
`Geocode.attempts`' readings (`rewrite/migration.md` §6).

Not done, with the reason:

- `POST /api/lint/markdown`, the tool's `text`/`field` subject and the CLI's bounded fix loop with
  `--fix/--article/--source/--file`: not started in this part.
- `data/lint.txt` `every rule` (request 4 of `DataOracleSuite`'s work collection with request 2's
  setup and the bundle round trip): not started in this part; every rule it names is now served.
- `catalogue/data.txt` `# lint` stays `notYet`: its replay still assembles the answer in the test
  rather than through `GET /api/lint`. (Superseded by §65: credited through `GET /api/lint`.)

## 65. S13 — served harness and the deferred data answers (2026-12-18, partial)

Branch `m8-s13`, stacked on `m8-s12b` (PR #598: the store roots and discovery the storage answer needs).
This is **not S13 acceptance**; it closes the answers earlier slices left for S13 that the served composition can
reach now, and records exactly what remains.

**Harness.** `DataWorkHarness` (server tests) serves the production `Composition` (its `served` endpoints and
`options`, i.e. the request log interceptor) over Netty on port 0, with Postgres owner services, the production
`BundleWiring.live`, `BackupWiring.live`, `Database.maintenance` as the physical-stat port, a Postgres `ServerLog`
whose journal writes `<data>/logs/structured` (one writer round before each request, as the background writer
would), and master's directory layout (`work-backups`, `work-spool`, `work-acquire`, `work-bundles`, `work-data`,
`work-basemap`, `cache/histmersion/gazetteer/extract.ndjson` as master's suite wrote it). The store roots come from
`InstalledStores.served`, the function the server's `@main` now calls, not a test copy. It is still built through
`TestComposition.serving`: the `@main` composition is one function that reads the process environment and cannot
be instantiated in a test; extracting it is the remaining harness step. MCP and CLI projections are not driven yet.

In `DataMergePlanReplaySuite`, after the work collection is replayed through the owner services (master's
`craftWork`, the shared-history import and request 2's `editBoth` setup), the harness sends master's requests 2–11
to work over HTTP: two bundle exports (`POST /api/bundle`, `?since=`, the accepted §6 export action), `GET /api/lint`,
the six note exports and `GET /api/about`.

| answer | steps | result |
|---|---:|---|
| `registries/data.txt` | 133 | **same** (all): the production registry renders every row, now including the five `alias kind` rows from each owner's registered `AliasFamily` (`DataContributionsSuite`) |
| `alias-tables.txt` | 27 | **17 same**: the five family rows (tables, columns) and the twelve `bundle <Kind>` rows; the ten `rule`/`followed` text rows stay `notYet` — next has no shared alias rule/followed-note wording (each owner words its own rename answers), so no production text exists to compare |
| `data/lint.txt` | 2 | **`# every rule` same** through `GET /api/lint` on the replayed work collection (request 4); `# the safe fixes on a copy` stays `notYet` (needs the fixed copy imported from work's bundle over HTTP, then `POST /api/lint/fix`) |
| `catalogue/data.txt` | 49 | **`# lint` same** through `GET /api/lint` over the catalogue fixture with Postgres events, places and checks (`CatalogueLintSuite`); the 48 bundle/import/plan steps stay with their slices |
| `data/storage.txt` | 1 | equal to master's bytes except the order of the 4th and 5th largest tables (proposed §6 row below); stays `notYet`, asserted with the difference applied |

Normalisations beyond master's own (`TMP`, `VOLUME`, measured numbers, timestamps): the scratch database's name is
replaced by master's `histmersion_s6o_work_test`, as master replaced its temporary root; all three values are read
from next's own answer, not assumed.

Two production fixes the replay found (commit "Show configured store paths…"): the storage report showed an existing
store by its resolved real path and a missing one by its configured path (macOS `/private/var` beside `/var`, so
`within` could not see nesting across them) — every entry now shows its configured root, as master did; and the logs
store measured only `<data>/logs/structured` where master measured `<data>/logs`.

Proposed §6 row (rewrite/migration.md): the storage report's five largest tables are ordered by physical size, and
on the work fixture next's `log_events` is 180,224 bytes against `articles` 172,032 (one 8 KiB page), so it ranks
fourth and `articles` fifth; master's answer has them the other way round.

Ledger: 529 → 681 `same` (`DataOracleSuite`). Validation: `util-data-model` `ProtocolSuite` 10, `InstalledStoresSuite`
5, `DataContributionsSuite` 6, `DataOracleSuite` 6, `DataCaptureOracleSuite` 5, `CatalogueLintSuite` 3,
`DataMergePlanReplaySuite` 3, `FileStorageReportsSuite` 3, `BasemapStorageOracleSuite` 6, `AboutViewSuite` 2, all
passing on the shared test cluster (port 55473).

Not done, with the reason (this part stopped here):

- **Cross-reading** (master's code over next's writes, both backup and bundle directions): needs a built `master`
  worktree and its server run against scratch `*_test` copies; not started.
- **Restored-copy read/write/file equivalence and the performance report**: need the restorable anonymised backup
  at live density; the harness above runs at fixture density only, which the plan rules out as evidence.
- **`data/backup.txt`, `data/bundle.txt`, the rest of `data/import.txt`, `data/lint.txt` safe fixes**: the harness can
  now reach them (real `pg_dump` through `BackupWiring.live`, bundle export and import through `BundleWiring.live`);
  each needs its comparison written.
- **The `@main` composition as a harness**, MCP and CLI drives, `alias-tables.txt` wording, `data-tree.txt`,
  `job-kinds.txt`.

## 66. S13 — harness replays of the data answers (2026-12-18, partial)

Branch `m8-s13b`, stacked on `m8-s13` (971b6cc4e6). Still **not S13 acceptance**: it closes the data answers the served
harness can reach and records what remains.

**Harness.** `DataMergePlanReplaySuite` builds the served composition through one local builder for any Postgres
world (work, a restored copy, an import copy, a fixed copy), with the production `BundleWiring.live`,
`BackupWiring.live` (the cluster's `pg_dump`/`pg_restore` through `PostgresFixture.searchPath`, the 25-second request
wait of `reference.conf`) and, for the restore, `MaintenanceWiring.live` over the restored database.
`DataWorkHarness.called` sends bodies (bundle bytes, JSON), forks the backup worker as `Composition.startWorkers` does,
serves the endpoints with the scope's streaming transport (so `GET /api/bundles/{sha256}` downloads), and advances the
replay clock by one second per request (backups are named by the second, as master's were). `TestComposition` takes
the composition's clock (`compositionClock`). After the existing requests, work answers three `POST /api/backup`,
`GET /api/backups` and both bundle downloads; the dump is restored into a fresh world over `POST /api/restore`; the
whole bundle is imported into a fresh copy over `POST /api/bundle/import`, and into another followed by
`POST /api/lint/fix`.

`BundleListing` (server tests) renders a bundle as master's `bundle.txt` section; `BundleListingSuite` proves it on
master's own captured bundles (requests 2 and 3), byte for byte. Names come from the bundle's own records.

One normalisation beyond §65's: after crafting work, the place `zz_site` is given the replay clock's moment as
`updated_at`. The place import writes the carried time and then its names, whose `histmersion_touch_place` trigger
sets the database's `now()` — master's code and next's alike; master's run had one clock, the replay has two, so
without it the place fell after the shared-history point and into the since bundle.

| answer | steps | result |
|---|---:|---|
| `data/bundle.txt` | 67 | **67 same**: both bundles, every manifest, entity, auxiliary and blob entry |
| `data/backup.txt` | 3 | **2 same** (`# backups`, `# every row of the restored database is work's: true`); `# restored` differs only by `"schemaVersion" : "117"` (V117, accepted 2026-12-17, #583), asserted with that one replacement |
| `data/import.txt` | 92 | **87 same** (36 before, 51 now: the `# the rows` marker and 50 tables, including `instance`, `merge_ledger`, `ui_seen`, `agent_autopilot`); `# the result` differs only by the additive `ok` (proposed S8 row); `flyway_schema_history` 8 rows (V117); `map_changes` 5 rows against 9 (the proposed `map_changes` row: one row per transaction and group touched); `merges` lacks `report.mergeId: null` (the proposed stored-merge-documents row); `spatial_ref_sys` 8500 rows under another digest (PostGIS reference rows the app does not write; master's normalisation of them is not reproduced yet) |
| `data/lint.txt` | 2 | **2 same**: `# the safe fixes on a copy` through `POST /api/lint/fix` on the imported copy |
| `alias-tables.txt` | 27 | **27 same**: each registered `AliasFamily` words its `rule` and its `followed` note from its noun and word (`AliasFamily.rule`, `AliasFamily.followed`; named `Alias` until §67, renamed apart from identity's `Alias`) |
| `job-kinds.txt` | 161 | **151 same**: every subject line of every kind, and the headers of `merge-apply`, `vacuum`, `basemap-fetch`, `events-import`, `events-rederive`, `media-import`, `media-covers`; 10 headers remain (below) |

Production fixes the replays found:

- `BundleEncoding` wrote the manifest's `reference` twice (Kindlings' `JsonObject.add` appends where circe's
  replaced): once without the digests, once with master's `""`. It now replaces the field (`BundleEncodingSuite`).
- Job kind names: `merge-apply` is master's "Merge another collection" (was "Apply a merge"), `media-import` master's
  "Fetch pictures" (was "Import pictures").

Ledger: 681 → 963 `same` (`DataOracleSuite`).

Not done, with the reason:

- **`job-kinds.txt`, 10 headers**: `ingest`, `reocr`, `init`, `agent`, `acquire_recheck`, `places-fetch`,
  `places-hierarchy`, `site-types` run in next but register no `Job.Kinds` entry, so no name or stop control is listed
  for them; `unknown` needs a fallback name for an unregistered kind ("Some new kind"); `events-candidates` is
  stoppable in next (proposed §6 row). Each is an owner's registration in its own module.
- **`data-tree.txt`** (37): needs the production server run with configured data, cache and config directories
  (settings writes, config reload, an ingest, basemap fetches) — the `@main` composition as a harness.
- **The `@main` composition as a harness**: `histmersionServer.serve` is one 1,300-line function that reads
  `System.getenv`, `user.home`, `os.name`, `java.io.tmpdir` and the system clock and ends in `stop.awaited()`;
  extracting it into a function over a passed-in context with a listening callback is not started.
- **MCP and CLI drives** over the harness, **cross-reading** (a built `master` worktree and scratch `*_test` copies),
  **restored-density equivalence and the performance report** (the anonymised restorable backup at live density): not
  started.

## 67. S13 — the served function as the harness (2026-12-18, partial)

Branch `m8-s13c`, stacked on `m8-s13b` (c8be0bec8f). Still **not S13 acceptance**.

**The server from a function.** `histmersionServer` reads the process (environment, `user.home`, `java.io.tmpdir`,
`os.name`, the system clock) into a `SystemContext` and calls `Serving.serve(context, bundled, listening)`; the body is
the former `serve` moved unchanged apart from those reads (`git diff --color-moved`: every other line equal). The
`Listening` callback receives the bound composition, its port and the stop; production's `Listening.untilStopped`
waits as before. `DataWorkHarness.production` runs the same function with a test's context (a scratch config dir,
port 0, a fixed clock, home and temp outside the measured root) and drives it over HTTP.

The first run found a production bug: with `runtime.data-dir` set and no bundled runtime, the structured log went to
the platform fallback (`~/Library/Application Support/Histmersion/logs`) instead of `<runtime.data-dir>/logs`, against
reference.conf's own description and master; fixed.

| answer | steps | result |
|---|---:|---|
| `data-tree.txt` | 37 | **12 same** (`DataTreeReplaySuite`, through the production function): config file and backup (382 bytes normalised), the structured log, the acquisition spool, the directories; line 37 differs only by the original's extension (proposed §6 row); the 24 basemap file rows come from master's direct basemap workload, replayed by `BasemapTreeOracleSuite` in util-basemap-infra, which the server tests cannot reach |
| `job-kinds.txt` | 161 | **158 same**: ingest, reocr, agent, places-fetch, places-hierarchy and site-types registered by their owners as `Job.Kinds.Unstoppable`; `unknown` is `Kinds.named`'s fallback. `init` and `acquire_recheck` need a real pause/cancel before they can be listed as stoppable; `events-candidates` is the proposed row |
| `data/import.txt` | 92 | **88 same**: `spatial_ref_sys` under master's short-token rule (the cluster's PostGIS 3.6.4 rows give master's digest) |

The replay wrote the settings by their full key (`histmersion.limits.search`; proposed §6 row: master accepted
`limits.search`) and sent `literalConsent`/`reload` (§6 row 237).

Also: `util.data.registry.Alias` is `AliasFamily` (E-CONCEPT clash with identity's `Alias`).

Ledger: 963 → 983 `same`. Not done: the existing replays (`DataMergePlanReplaySuite` and the others built on
`TestComposition.serving`) still use the test composition — they need in-memory owners and the replay clock, which the
production function does not take; MCP and CLI drives over the harness; `init`/`acquire_recheck` stop controls.

## 68. S13 — MCP and the CLI over the production server (2026-12-18, partial)

Branch `m8-s13d`, stacked on `m8-s13c`. Still **not S13 acceptance**.

**MCP.** The M8 steps whose frozen answers are MCP output are the tool steps of the supporting `research/articles.txt`
and `media/pictures.txt`. `ServedToolReplaySuite` runs `Serving.serve` (through `DataWorkHarness.production`) over a
scratch database, restores each step's pinned-master checkpoint while the server runs, and sends master's `tools/call`
over HTTP to `/mcp`. Argument adaptations are the existing rows only: the research ones R0 already used, and for media
`create_asset_link` (row "asset_links is a read tool…") and `patch_asset` with its patch under `body` and the revision
read from the asset's detail (row 188 and the new proposed row).

| answer | MCP steps | result |
|---|---:|---|
| `research/articles.txt` | 24 (20 tool blocks, 4 headings inside their Markdown) | **24 same**: every tool step R0 had matched through the test composition (`get_article` ×7, `list_articles` ×6, `patch_article`, `article_versions`, `article_version`, `article_coverage`, `article_review`, `check_edits`, `export_article`) |
| `media/pictures.txt` | 12 (10 tool blocks, 2 inner headings) | **7 same** (`assets`, both `asset_links` reads, the created link #8 and its heading, `delete_asset_link {"id":1}`, `lint`); `assets` of an unknown source is row 178; both refusals (`nope.png`, link 999) are row 230; `patch_asset` and its heading add the `UID` and `Revision` lines (proposed row) |

A production bug the replay found (commit "Give an in-process call only the body it is sent"): the `/mcp` request is
itself answered in process with the JSON-RPC envelope as its body, and a tool called without its `body` argument
inherited that and decoded the envelope (`unknown key 'jsonrpc'…`). `InProcess` now always sets the call's own body
(`InProcessSuite`).

**The CLI.** No M8 frozen answer is CLI output: master's data, exchange and resolution answers were all taken over REST
(the resolution file is `MergeResolutions.Text.template`, credited by S7). Driving the CLI in process against the
harness also needs a test edge the architecture does not grant: server tests cannot see `cli`, and cli tests cannot
build the server. Proposed rule change (not made): `Architecture.testEdges("server")` adds `"cli"` (test scope only;
the CLI stays database-free). Until then no CLI step is claimed.

**The merge replay through production.** `DataMergePlanReplaySuite` no longer builds a test composition: each world
(work, restored, copy, fixed) is served by `Serving.serve` with master's own settings (`backups.keep = 2`,
`init.auto = false`, the world's directories), the cluster's tools on `PATH`, and the replay clock as the context's
clock (a genuine part of `SystemContext`; no in-memory owners or test hooks enter production). The owners' setup
writes stay direct service calls on the same databases. Every request answers 200; the comparisons stand, with these
consequences:

- **Two production fixes** (commit "Root the log store…"): About measured the logs under the platform fallback while
  the writer wrote `<runtime.data-dir>/logs`, and the gazetteer's LPF drop folder was rooted in `init.data-dir`
  (`db/gazetteer/lpf`, relative) where master rooted it in the data directory.
- **Three steps return to `notYet`**: the two bundle manifests (`data/bundle.txt:2`, `:221`) carry `"schemaVersion" :
  "117"` (accepted V117, #583) — the test composition had passed 116 by hand; and `data/import.txt:293`
  (`site_undated_build`) holds one row because next keeps the undated-site counts fresh every second (proposed row).
  Each is asserted with exactly its difference.
- `data/storage.txt` (notYet) now differs only by the proposed largest-tables order and by five stores mounted at start
  existing empty (proposed row); asserted with both applied.

Ledger: 983 → **1011** `same` (+24 research, +7 media, −3 above). `DataOracleSuite` counts them.

Not done, with the reason:

- **The 24 basemap rows of `data-tree.txt`**: `BasemapTreeOracleSuite` (util-basemap-infra) proves the files against
  its own `https-manifest.tsv`, not against `data-tree.txt`, which only server tests can read; crediting needs either
  the basemap workload reachable from the served harness (a basemap fetch with the recorded upstream, which the
  production `Http` would send to the network) or a shared check of the manifest against `data-tree.txt`. Not started.
- **`init`/`acquire_recheck` stop controls**: not started (each needs a pause/cancel in its runner, then registration).
- **Cross-reading** with a built `master` worktree, **restored-density equivalence and the performance report**: not
  started; the latter still needs the anonymised restorable backup.
- The other replays on `TestComposition.serving` (catalogue, media, library, research apply/import rounds) still use
  in-memory or partially wired owners; each can move the way the data replay did.

## 69. S13 — the init and recheck stop controls (2026-12-19, partial)

Branch `m8-s13e`, stacked on `m8-s13d` (6a6d0a7599). Still **not S13 acceptance**.

Master's `init` and `acquire_recheck` jobs are stoppable: its `BackgroundJob` checks a requested stop at every
progress note, a pause ends the job `paused` and a resume runs the body again (the init plan from its first step; the
recheck over the items its checkpoint has not checked yet), a cancel of a queued or paused job ends it at once.
Next now registers both as `Job.Control`s in the composition's `Job.Kinds`:

- `CatalogueJobs.control` (`GazetteerJobKinds.Init`, "Import reference data", stoppable): a pause or cancel asked of
  a running init job is taken before its next step (after that step's progress note, as master did); a pause ends
  it `paused after: <step>`; a resume in the same process moves it back to running and runs the plan from its first
  step; a paused job from before a restart answers `PausedBeforeRestart`; a stop asked after the last step ends the
  job as it finished, unless a step failed (master's `ending`).
- `Rechecking.control` (`Rechecking.entry`, "Check what to acquire again", stoppable): the request is taken between
  two items, like the autopilot drain; a resumed job goes on over what its checkpoint has not checked, and its
  progress line counts the items before the pause.

| answer | steps | result |
|---|---:|---|
| `job-kinds.txt` | 161 | **160 same**: the `init` and `acquire_recheck` headers now render master's `stoppable=true`; `events-candidates` stays the proposed row |

Tests: `GazetteerControllersSuite` 8 (new: an init job paused from inside its gazetteer step stops before its
period presets, resumes from its first step, refuses a stop once ended, and a queued one cancels), `RecheckManagementSuite`
3 (new: paused from inside the first item's fetch, resumed over the second, refused once done),
`BasemapJobKindsOracleSuite` 4, `DataOracleSuite` 6. Ledger: 1011 → **1013** `same`.

**Master's bundles read by next.** The oracle holds master's own work bundles as master's server answered them
(`DataOracleSuite` requests 2 and 3: the whole bundle and the one since the shared history, manifests at schema 116).
`DataMergePlanReplaySuite` now serves three more fresh worlds through `Serving.serve`, each on the replay clock from the
moment the `copy` world started:

- `master`: `POST /api/bundle/import` of master's whole bundle. Its answer equals the `copy` world's (next's own whole
  bundle; frozen `# the result` modulo the proposed `ok` row), and every table equals `copy`'s, so all 88 credited
  `data/import.txt` tables and the four explained differences hold for master's bytes as for next's.
- `next_since` and `master_since`: each imports its app's whole bundle and then the bundle since the shared history; both
  answers and every table are equal between the two.

Names normalised: master's work instance id, each world's own instance and the bundles' digests (the bytes differ only by
`schemaVersion`). `log_events` is left out of the table comparison, as the backups leave it out
(`rowsLeftOut`): it records the requests themselves. Every import answers 200; next accepts the schema-116 bundles.

The other cross-read directions need master's own server: next's bundle and backup read by master, and master's reads
and data check over a next-written database. They need a built master worktree run against scratch `*_test` copies;
master's backup restored by next needs a master-written dump, which the oracle masks (`data/backup.txt`) and does not
keep. Not started here (see the end of this section).

Not done, with the reason:

- **The 24 basemap rows of `data-tree.txt`**: master wrote them with `fake://` layer sources; next refuses every
  non-HTTPS source (its outbound policy; `combined-tree/README.md` in util-basemap-infra's tests). `BasemapTreeOracleSuite` replays master's
  workload with HTTPS sources and matches master's own HTTPS run file for file (`https-manifest.tsv`); its tree differs
  from `data-tree.txt` only in the two `remote.json` files, which record the source URL (47 → 61 and 65 → 79 bytes:
  `https://pmtiles.test/` is 14 bytes longer than `fake://`). Crediting the rows in the server ledger still needs that
  run reachable from the server tests (they cannot read util-basemap-infra's test resources).
- **CLI drives**: no M8 frozen answer is CLI output (§68); driving the CLI against the harness needs the test edge
  `server` → `cli`, an owner decision (§68's proposed rule change).
- **Next's bundle and backup read by master, master's reads over a next-written database, master's backup restored by
  next**: need master's server. The installed binary is the owner's live service; running it against scratch copies
  means isolating every path and the database through the environment, and building a master worktree instead costs a
  full master build. Neither was started.
- **Cache-off proofs, restored-density read/write/file equivalence and the live-density budgets**: need the restorable
  anonymised backup at live density, which does not exist yet (no anonymised copy of the live data is on the machine;
  82 GiB of disk are free, so a restore fits once one is made). Making one is an owner decision: what is anonymised and
  how.

## 70. S13 — cross-reading and restored live density (2026-12-19, partial)

Branch `m8-s13f`, stacked on `m8-s13e` (46f9915f03). Still **not S13 acceptance**. Owner decisions of 2026-12-19: the
CLI test edge (landed separately, #611), master built from source for the cross-reads, and density measured on a
restored `_test` copy of the owner's own data (no anonymisation; nothing from it is committed — this section records
counts, timings and shapes only).

**Setup.** Master `da330851a5` built in its own worktree (`.claude/worktrees/master-build`) and run on the JVM; next is
this branch, also on the JVM (`histmersionServer` from each build's runtime class path). Each server ran with every
setting isolated: its own empty config file, `HOME`, `XDG_*`, data, backups, bundles, init and temp directories under
the worktree's `target/`, `runtime.enabled = false`, `init.auto = false`, the re-check and agents off, its own port,
and a `_test` database on 127.0.0.1:55473 (the cluster's PostgreSQL 18.6 and its `pg_dump`/`pg_restore`). Nothing
contacted the live database or wrote to a live path; the live backup file was only read. Machine: macOS 26 (Darwin
25.6), 48 GiB, GraalVM CE 25.5 (JDK 25.0.5).

**The copy.** The live app's own backup of 2026-12-19 02:55:37 UTC (custom format, 8,651,816,481 bytes, SHA-256
`42c54277477…`, schema V116, 96 table-data entries) restored with `pg_restore -j 4` into `m8s13_live_test` (18 GB):
1,426 sources, 17,272 findings, 1,657 articles, 4,247 events, 1,818,744 places, 282 periods, 26,552 assets, 93 tables.

**D5 data finding (owner decision D5).** The live data holds spans next refuses by D5: a zero year in 1 `articles`,
19 `places`, 19 `place_footprints`, 3 `place_names` and 6 `place_relations` rows (era-boundary shorthand: a start at 0
or an end at 0), and 2 `periods` starting at −14,000,001, below the owner's earliest year −10,000,000. On them next's
article search with text, `/api/periods`, `/api/lint` and a since bundle export answered `Unreadable … needs a repair`
(500). D5 says these are corrected in the live data before the cut-over. For the measurements below both scratch copies
were corrected the same way (start 0 → 1, end 0 → −1, start below the bound → −10,000,000, triggers off); the
correction of the live rows is the owner's (question below).

**Cross-reading.**

| direction | evidence | result |
|---|---|---|
| master's backup → next restore | next, empty `m8s13_next_test`, `POST /api/restore` of the live backup | **met**: 200 in 1,274 s, no warnings, 1,426 sources; 89 of 93 tables digest-equal (count and an order-free digest of every row) to the copy `pg_restore` made for master; the 4 others: `flyway_schema_history` (+V117, applied by next's restart), `log_events` (each app's own requests; backups leave them out), `map_changes` (6,225 `corpus` rows compacted into 1 by next's upkeep, every group's weight equal: proposed row), `upstream_quota` (one timestamp master's own start wrote) |
| next's backup → master restore | next's `POST /api/backup` of its written copy (8,655,556,404 bytes, 7 min), `POST /api/restore` on master (`force`, 1,429 sources there) | **met**: 200 in 946 s, no warnings; 92 of 93 tables digest-equal to next's database, `log_events` left out by the backup as both apps do |
| next-written database → master's reads and data check | master over the restore above, then master started directly on next's database after §5's rollback step (`DROP INDEX finding_places_place_finding; DROP INDEX findings_id_citekey; DELETE … version '117'` in one transaction) | **met**: Flyway validates 8 migrations at V116, master starts and reads; 346 of 351 reads byte-equal between the two (lint, the data check, among them); the 5 others are time and schema fields (health, About, backups, research state, scheduler). Next started on it again re-applies V117 in 3.6 s |
| master's since bundle → next import | master's writes (put, patch, rename, article put/rename, a task, a put and delete), `GET /api/bundle?since=` (55,395 bytes, 1.7 s), next `POST /api/bundle/import` | **met after a fix**: refused `InvalidRecord(entities/event-candidates.ndjson)` before (127 decided candidates whose events were not in the bundle); applied after; the rows read the same through both apps (exports byte-equal; `createdAt` of the imported rows is the import time in both) |
| next's since bundle → master import | next's writes (the same kinds plus a bookmark, a note, a read mark, refused rename and delete, instance label, lint fix), `POST /api/bundle?since=` | **not met**: master refuses `schemaVersion 117` ("newer than this Histmersion's V116 — upgrade"). A scratch copy restamped 116 imports into master with no problem and its rows read equal, so the stamp alone blocks it (owner question below) |
| notes/mirror round trips | — | not run |

**Fixes.** Each found here, each with a test that failed before it:

- a since import resolves the events of its candidates and corrections (`CatalogueImports`; `BundleImportReplaySuite`);
- the planner notes an import of this instance's own bundle, as master did (`MergePlanner`; `MergePlannerSuite`);
- a geocode key lowers only A–Z, as `histmersion_place_key` does: next's lint listed 15 Cyrillic-named findings as
  unresolved placeholders that master resolves (`Geocode.key`; new `PlaceKeyParitySuite`); `finding-placeholder` is now
  equal;
- About's re-check block is master's empty one while the re-check is off; it no longer plans the acquire list on every
  About (`AcquisitionAbout`; `ListenerSuite`).

**Reads at restored density.** 351 GET paths (68 read families of the REST reference that need no upstream; inputs
sampled deterministically: 15 sources, 15 articles, 10 events, 10 places with findings, and the written rows), each
cold once and warm five times, the two apps one after the other on equal data. 169 answers byte-equal, 68 equal up to
field order, 114 differ: by existing rows (problem shapes, `uid`/`revision` lines, ordering rows), by the two proposed
rows (article `createdAt` precision, `map_changes`), by build/health fields, and these not M8's and not fixed here —
the agents' reads (M9, 404 on next), `/api/jobs` and `/api/media/providers` (awaiting production registration, 404),
coverage `eventLeads` (empty on next, known since M5), `research/state` goals (404 against 0), `/api/places?q=` result
sets, event `retrievedAt`. Lint: 32 of 34 rules equal, `non-canonical-tag` equal up to order, `note-markdown` counts 291
against 275 although every source's own lint is equal (236 sources with issues in both): open.

**Budgets (≤100 ms warm p50, restored density).** Met: About 71 ms after the fix (master 60; cold 150 against 158),
every source, place, event and article read (article reads 65 ms against master's 175), backups, merges, instance,
bookmarks, notes, reading. Missed in both apps: `/api/aggregate` (489 / 618 ms), `/api/sources?q=` (151 / 233 ms).
Missed by next only: `/api/queue/log` (487 ms, master 156; automation's work list, not M8's). Not interactive and slower
than master: lint 161–285 s (master 134 s), a since export 75 s (master 1.7 s) and a since import 154–276 s (master
8–12 s), all synchronous requests: open. Cold reads are the first request after a start (no cache filled); a separate
cache-off run of the storage report was not made.

**Found, not fixed here:** `GET /api/instance` lacks master's `createdAt` (next answers the manifest's
`{id, label}`); the server and CLI read their settings directory from `HISTMERSION_CONFIG_DIR` (default
`~/.config/histmersion`) and ignore master's `HISTMERSION_CONFIG` file and `XDG_CONFIG_HOME`, which the configuration
reference documents; master's planner notes for optional references left out and for rows deleted here are not
produced.

Scratch databases (`m8s13_live_test`, `m8s13_next_test`), the servers, the backups and bundles were removed after the
run; the master worktree stays for the next cross-read.

## 71. S13 — the bundle stamp, the span correction and the slow exchanges (2026-12-19, partial)

Branch `m8-s13g`, stacked on `m8-s13f` (b4a5d311c1), with the owner's decisions of 2026-12-19. Still **not S13
acceptance**. Setup as in §70: the live backup of 2026-12-19 02:55 restored into a scratch `_test` database
(`pg_restore -j 4`, 9 min 49 s), next and master (`da330851a5`, `.claude/worktrees/master-build`) on the JVM with every
path in scratch; nothing from the copy is committed.

**Bundle stamp.** Bundles carry the newest migration that changes tables or rows; `Migrator.indexOnly` names V117 and
`MigrationStampSuite` (3) proves, from every migration's SQL, that the declared set is exactly the index-only
migrations and that the stamp is the last other one (116). Next's bundle manifests now equal master's frozen
`data/bundle.txt` lines 2 and 221, which the replay credits (ledger 1013 → **1015** `same`). **Next's since bundle →
master import: met** — master `da330851a5` on a copy of the corrected restored database (V117 rolled back by §5's
step) imports next's since bundle (stamp 116, 54,001 bytes, the corrected rows among its entries): 200, applied, no
problems, in 23 s.

**Span correction (D5).** `histmersion-server --correct-spans` (`util.database.SpanCorrection`, `server/SpanCorrecting`)
rehearsed on the restored copy: before it, article text search, `/api/periods`, `/api/lint` and the since export
answered 409 `database`/`UncorrectedSpan` (they answered 500 `Unreadable` before this branch); the command corrected
**50** rows (1 `articles`, 2 `periods`, 19 `places`, 19 `place_footprints`, 3 `place_names`, 6 `place_relations`) in
7 s, wrote 50 `Written` events in one trace, and left none; afterwards all four reads answer 200. `SpanCorrectionSuite`
(1), `ColumnSuite` (8), `PeriodDbSuite` (7), `SentenceSuite` (5). `migration.md` §2 and §5 carry the rule.

**Fixes with a test that failed before them:** `GET`/`PUT /api/instance` answer `createdAt` (`BundleHttpSuite`); the
server and CLI read `HISTMERSION_CONFIG` and `XDG_CONFIG_HOME` (`LayersSuite`, and the data harnesses, which now place
their settings through both); note-markdown checks for bare stored citekeys as master's corpus-wide check did
(`NoteMarkdownLintSuite`): the restored copy counts **291**, master's figure (275 before).

**Timings, restored copy** (warm, same machine; master's from §70):

| request | before (this copy) | after | master |
|---|---:|---:|---:|
| `POST /api/bundle?since=` | 18.8 s (§70: 75 s) | 4.5–6.7 s | 1.7 s |
| since import (dry run) | 94–107 s (§70: 154–276 s) | 14–17 s | 8–12 s |
| `GET /api/lint` | 162–250 s | 32–35 s | 134 s |

Causes found by stack sampling and fixed: per-finding geocode queries (now two batched prefetches), the catalogue's
reference digest loading 1.8 M places, per-link and per-row reference lookups (goal links reading the whole queue per
queue-item link), research reading every article per page, and library planning hashing, sketching and cutting every
local body. Remaining, not fixed here: the export computes the seed-place digest over 1.8 M ids twice (once for the
manifest, once in the consistency check); the import still loads every place as a planning candidate.

Tests run: the touched parts' suites, 42 suites / 293 tests in the last batch plus the ones above, all green.

## 72. S13 — since export and import at master's speed (2026-12-19, partial)

Branch `m8-s13h`, stacked on `m8-s13g` (ec32c1d8a8). Still **not S13 acceptance**. Setup as in §71, on a fresh restore
of the live backup of 2026-12-19 02:55 into a scratch `_test` database, its spans corrected by `--correct-spans` (50
rows); next on the JVM with every path in scratch; the copy was dropped afterwards and nothing from it is committed.

Causes found by the Postgres statement log and stack sampling, and fixed:

- **The seed-place digest** is computed once per export, in SQL (`PlaceExchange.seed`: the count and the MD5 of the
  sorted ids, master's query), instead of loading 1.8 M places; the consistency check reuses the manifest's reference
  (`Carried.recheck`) instead of computing it again. `PlaceExchangeSuite` proves that Postgres's digest is the one the
  bundle reference hashes (ids with upper case, a non-ASCII letter and a supplementary-plane character).
- **The export read every entry four times**: a discarded metadata pre-check in `LiveBundles.create`, and a second
  consistency pass after the archive was written from the staged files (blobs stay checked against their SHA-256 while
  they stream). Both are gone; one metadata read, one staging, one consistency pass remain.
- **Assessments** are paged by source uid in one query (`AssessmentService.changed`) instead of per source.
- **Hashing** feeds a whole line to the digest at once instead of byte by byte.
- **Import planning reads only the places the bundle names**, by id or by kind and match key (`PlaceExchange.named`),
  instead of every place as a candidate.
- **Library planning** takes the local bodies' digests from SQL and loads only the bodies a compared pair needs
  (`LibraryExchange.Bodies`, each checked against its digest; a mismatch is `ConcurrentSnapshot`).
- **Event planning** built the uid → id map of every event once per event (quadratic); it is built once.

**Timings, restored copy** (same machine, load average 17–21 from other work; warm runs, the first after a start in
brackets):

| request | before (m8-s13g, this copy) | after | master (§70) |
|---|---:|---:|---:|
| `POST /api/bundle?since=` | 3.9–14 s | **1.40–1.49 s** (2.1–2.5 s) | 1.7 s |
| since import (dry run) | 13–18 s | **8.6–13 s**, median 10.4 s (12.8–22 s) | 8–12 s |

The import answer is byte-identical to the one before these changes; the exported entries and reference are the same.
0.85 s of the export is the seed digest itself, the same query master runs. The import's spread follows the machine's
load (the slowest run, 25 s, sampled no hot spot of its own).

`ImportConventions` threw `NoSuchFileException`, not because of the tool: the paths had been passed as one argument
joined by newlines (zsh does not split an unquoted variable). Passed one per argument, it brought the seven files in
line (`StoredRefusal`, `NewtypeDbSuite`, `ArticleRow`, `ListingRow`, `ReadingRow`, `Sentence`, `StoredSettingsFile`).

No new §6 row: nothing here changes an answer.

Tests run: catalogue-infra, util-data-infra, util-data-model, library-infra, library-model, boundary-db and
research-infra whole (1,498 tests), then library-model again, 15 server suites (the bundle, merge-plan, replay, oracle,
contribution and store suites, `MigrationStampSuite`) and architecture (285 tests); all green. Format check clean;
`ImportConventions --check` over the 24 changed Scala files: none to change.

## 73. M8 gaps — catalogue merge effects, unsaved-text lint and storage figures (2026-12-23)

Branch `m8-gaps`, rebuilt on the gaps-a/gaps-b stack, closes `milestone-status.md` gap 6; gaps 7 and 8 were closed by
gaps-a (unsaved-text lint and the CLI repair loop, 9969ea4b6e; the storage figures' refresh and invalidation,
8a22e38b98). No enforcement source, allow-list, edge or suppression changes.

### S9: the catalogue merge's effects

The catalogue planner decided which local attestations a merged source re-anchors or drops (`effects.anchors`) and
which incoming attestation it drops because its passage is gone (`effects.tombstones`), but no writer applied them.
`CatalogueImports` now re-anchors the kept attestations (stamped as changed, so the next export carries them) and
removes the dropped ones with their tombstone; `IdentityImports` buries the plan's effect tombstones with the import's
clock. `AttestationExchange` gains `anchored` and `removed` on both twins (`AttestationExchangeSuite`, 6 cases, memory
and PostgreSQL).

`CatalogueReplaySuite` was retired on `next` (13d551538b), so the three S9 steps the original branch matched
(`# applied`, `## attestations 6 rows`, `## tombstones 5 rows`) stay `notYet` in the ledger, and `DataOracleSuite`
keeps next's counts. No lasting test drives the writer's re-anchor and burial through a whole catalogue apply yet:
`AttestationExchangeSuite` proves the two operations on both twins and `CataloguePlanningContractSuite` the plan's
effects, but the step from one to the other (`CatalogueImports`, `IdentityImports`) is unproved since the replay's
retirement. Place and event deletions travel on PostgreSQL (the schema's tombstone triggers); the in-memory catalogue
twins do not bury a local deletion (twin gap, not a capability gap).

Closed later on oracle-retire (M12 `oracle-retirement.md` §2.51–§2.53): `CatalogueMergeApplySuite` drives the writer's
re-anchor, drops, burial and the place and event deletions through a whole catalogue apply, and the three S9 steps
above are `retired` (f4b5757e1b); the in-memory catalogue twins bury a local place or event deletion and the in-memory
event exchange follows a rename, with contract cases on both twins (8df5850ab1); a restore's recovery clearing the
storage cache is proved through the composition (0f7909f8e9).

### S11 and S12

Closed by gaps-a. Of m8-gaps' own proofs, only the storage cache's cold read added coverage gaps-a lacked; it is
ported onto gaps-a's `StorageControllersSuite` (a cold read measures once, and reads and refreshes within the lifetime
answer from the cache). Its unsaved-text lint and CLI loop duplicated gaps-a's and are not carried.

### Validation

Pinned GraalVM CE 25.6.5.1, `sbt --server -batch`, test cluster 55473 (`histmersion_test`, a scratch database per
suite).

| Forced task | Result |
| --- | --- |
| `AttestationExchangeSuite`, `StorageControllersSuite`, server `DataOracleSuite`, `CatalogueContributionSuite`, `CataloguePlanningContractSuite`, `DataMergeLawSuite`, `MediaMergeApplySuite`, `BundleImportRowsSuite` | 8 suites, 43 tests, 0 failed |
| `architecture/testOnly *` | 13 passed |
| `scripts/enforcement/format-check.sh` | canary fails as required; every tracked source formatted |
| `ImportConventions.scala --check` on the changed Scala files | 0 changes required |
| `gitleaks git --log-opts=origin/next..HEAD` | no leaks |

## 74. The open slices under the functional bar (2026-12-26)

A documentation audit at `next` `f37925be4d`; no code or test changed. Under the owner's decisions of 2026-12-22
(`../roadmap.md`, "What parity means"; `../migration.md`, "Owner decisions of 2026-12-22") parity is functional:
every capability exists, **no data is lost**, research in flight continues; next imports master's bundles and
backups once and writes its own formats; rollback is a backup restore. Master's recorded answers are scaffolding
(#626; `../m12/oracle-retirement.md`) and restored-copy equivalence is replaced by M12 S1's functional check
(`../m12/plan.md` S1). Each item §1 still listed as open for S1, S3, S4, S5b, S8 and S12 is classified as **met**
(an existing test proves it), **dropped** (open only for exact equality) or a **real gap** (capability or data
safety); latency and memory figures are **budget re-runs** for M12 S1. Data-safety items stay real gaps unless a
lasting test proves them; a one-off run on a restored copy is cited but does not close one.

| slice | item still open in §1 | class | evidence |
|---|---|---|---|
| S1 | ownership, entry, stage, rank, cache, check and task registration; duplicate rejection; dispatch | met | `ProtocolSuite` (duplicates refused per family, foreign tables refused), `DataContributionsSuite` (every application table has one contributor), `ImportBindingsSuite` (stage and rank order, duplicate bindings refused before writing) |
| S1 | `registries/data.txt` and the alias/data-tree/job-kind ledger answers | dropped | exact answers; the capability is the registry itself, held above |
| S1 | "CI not run" | met | landed on `next` with its required checks |
| S3 | real restore equality, the replaced database kept | met | `StoredRestoreSuite` (a real archive restores every application row, the replaced database is kept; a pg_restore error discards the scratch and leaves live alone; a schema below V116 is refused before live changes), `RestoreRoundTripSuite` (every row and sequence survive a restore through the controllers, and the database is writable afterwards) |
| S3 | drain, fence, pool, lock, reconciliation; force, path, tool and failure refusals | met | `MaintenanceContractSuite` (both twins: guarded restore refuses before replacing rows, tool and reconciliation failures release admission, missing and invalid archives leave rows intact), `MaintenanceLifecycleSuite`, `DatabaseMaintenanceSuite`, `RelocationContractSuite` |
| S3 | real vacuum and reindex jobs | met | `DatabaseMaintenanceSuite` (real autocommit vacuum behind the write gate), `VacuumStatementSuite`, `DataServiceContract` (the real reindex task dispatched, both twins) |
| S3 | `data/backup.txt`'s restore answer | dropped | exact answer (oracle-retirement §2.17 keeps the restore's facts in `RestoreRoundTripSuite`) |
| S3 | master's own backup (schema V116) restored by next and migrated to the head | met (2026-12-27) | `StoredRestoreSuite` "an archive master's schema (V116) wrote restores, migrates to the head and keeps every row and sequence": a database built by next's byte-identical V109–V116 only (Flyway target 116, `TestDatabase.migratedTo`), rows of every owner (`backup/master-v116-rows.sql`: 37 tables, plus the rows the schema's triggers derive), `pg_dump` through `StoredArchives`, restored by `StoredRestore` over a head database, equal before migration; migrated to `Migrator.known`, every table and sequence equal except the ones a migration rewrites by design (V118's article-plan `dropped` entries, checked as rewritten with the rest of each approval equal; the history's first eight rows equal; V120's derived `source_places` checked), then written once (the next queue id, the `source_places` trigger). §70 had restored the live V116 backup once (89 of 93 tables digest-equal) |
| S4 | whole/since manifest, entry and blob equality with master's | dropped | next writes its own format (owner, 2026-12-22); `BundleContractSuite` holds whole and since exports to verifying, and uploads to being idempotent |
| S4 | bounded-memory streaming (#139) | met | `BundleVolumeSuite` (paged NDJSON and a blob each larger than a 192 MiB heap, no archive body accumulated), `BundleContractSuite` (download metadata decodes no record bodies) |
| S4 | corruption, confinement and cleanup | met | `StoredTarSuite` (checksums, links and unsafe paths refused, truncation and gzip corruption refused, size budgets), `BundleContractSuite` (damaged, duplicate and unreferenced entries never published; corruption and a disconnected export clean scratch and reservations), `ImportBindingsSuite` (corrupt originals never publish) |
| S4 | the export-action surface decision | met | accepted `../migration.md` §6 row (`POST /api/bundle?since=…`) |
| S4 | the peak memory of an export at live density | budget re-run | M12 S1 |
| S5b | three planning rounds | met | `CataloguePlanningContractSuite` (both twins) and the M8 S6 planner proofs (`s6-verification.md`) |
| S5b | imports, apply, ledger and final rows | met | `MasterArchiveImportSuite` (catalogue rows of master's archive), `CatalogueMergeApplySuite` (re-anchor, drops, burial, deletions through a whole apply), `CatalogueContributionSuite` (burial and rename on both twins), `AttestationExchangeSuite` |
| S5b | compact whole/since replay | dropped | exact answers |
| S8 | the 159 S8 ledger sections and write equivalence | dropped | exact answers (oracle-retirement §2.9–§2.10) |
| S8 | empty and incremental imports per owner, repeated import | met | `ImportCompositionSuite` (whole then since equals the final whole; every import idempotent), `MasterArchiveImportSuite` (every carried line of master's archive lands in its owner's table, 7 blobs stored, a repeat changes nothing; a since bundle whose candidates name a held event) |
| S8 | dry run leaves state unchanged | met | `ImportedBundlesContractSuite` (both twins: a dry run neither prepares nor writes, nor backs up), `MasterArchiveImportSuite` (a dry run leaves every table unchanged) |
| S8 | refusals and fault rollback | met | `ImportedBundlesContractSuite` (validation problems and a stale snapshot refuse before writing; writer and history refusals roll back; an applied import is backed up first, no backup no write), `ImportHistoryContractSuite`, `ImportBindingsSuite` |
| S8 | master's whole bundle at live density | **real gap** | not run: §69 imported master's whole work bundle at fixture size, §70 its since bundle at live density. Importing the owner's existing bundles once is the compatibility the owner kept, so a whole bundle at density stays open until it is run with per-table counts |
| S12 | owner counts, physical sizes, nested stores, partial and unreadable states | met | `DiagnosticsServiceSuite` (both twins: owner order, sums once, failing or unreadable owners refused), `StorageReportSuite` (nesting, ties, the rest of the data directory), `DataTreeSuite` |
| S12 | cache expiry, background refresh, restore invalidation | met | `StorageControllersSuite` (cold read once, refresh idempotent while fresh, stale re-measured, dropped across a restore, a failed measurement releases its claim) |
| S12 | `data/storage.txt` answers | dropped | exact answers |
| S12 | interactive budgets ≤ 100 ms at restored density | budget re-run | M12 S1 |

**Counts.** Met 15, dropped 6, real gap 2, budget re-run 2 at the audit; since 2026-12-27 met 16, real gap 1. Both
real gaps were data safety, and neither needed new production code:

- **A master-schema archive restores and migrates** (S3): closed 2026-12-27 by the `StoredRestoreSuite` case in the
  S3 row above; it found no defect.
- **Master's whole bundle at live density** (S8, a run): export a whole bundle from master on a restored copy, import
  it into an empty next, compare per-table counts and blobs; restored-copy disk rules apply (about 20 GB per copy).
  It belongs with M12 S1's import-once check (`../m12/plan.md` S1), which names master's bundles.

Outside these slices and unchanged: the D5 span correction of the live rows is a cut-over step (M11 §2.6, M12 S2);
S6's cache-off proof waits for CI; S13's open findings stay as `../milestone-status.md` records them.
