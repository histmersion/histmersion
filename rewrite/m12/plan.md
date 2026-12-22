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

## 1. Scope and entry gate

M12 proves [migration §4 and §5](../migration.md) on a fresh restore, rehearses twice on the owner's machine,
and conducts one owner-attended cut-over followed by its rollback window. Parity scaffolding is retired under
[#626](https://github.com/histmersion/histmersion/issues/626); the final task is the docs refresh
[#87](https://github.com/histmersion/histmersion/issues/87). This plan does not authorize a live cut-over from a lane.
The coordinator pushes and lands the slices. Each slice is one PR into `next`; no lane pushes or queues itself.

Audit base: `a3860feb59` on `m12-plan`. [STATUS](../STATUS.md) still records unfinished M9 and M10; no
`rewrite/m11/plan.md` exists at this base. The layout follows [M10](../m10/plan.md). The M11 deliverables below
are concrete packaging gates from the roadmap and [packaging inventory](../inventory/packaging.md), to reconcile
with M11's plan when it lands. Their absence is a dependency, not evidence that packaging passed.

No frozen answer is re-recorded. Every unexplained difference blocks release. Every difference accepted for release
must name the precise [§6](../migration.md#6-intended-differences-filled-during-the-rewrite-decided-by-the-owner)
row and owner decision. The bulk acceptance of 2026-12-20 does not decide `needed`, `open`, incomplete changes or
later proposals. Reconcile stale acceptance classifications with the code and current decisions before counting.

## 2. Slices and exact dependencies

| slice | builds and mechanical exit gate | needs from M9 | needs from M10 | needs from M11 | can start |
|---|---|---|---|---|---|
| **S0 — Independent tooling and retirement inventory** | guarded rehearsal and rollback runners; tiny-database integration tests; per-file retirement inventory, reproducible drift check | none: staged process doubles test orchestration | none | none: staged process doubles exercise the future bundle interface | now; this lane |
| **S1 — Full §4 on a fresh restore** | every gate in §3 below, with complete operation/scenario coverage and zero unexplained differences; immutable evidence tied to dump and release commits | S4/S5 provider/runtime fixtures, S6 bounds/settlement, S7 run/lease recovery, S8 approvals, S9–S11 step/manager/scheduler scenarios, S12 state/explanations, S13 autopilot, S14 settings/reload integration, S15 complete contracts, replays, restored-density/cross-read closure and selected-addition audit; S1 attribution and S2 goals/queues/state already carried must remain covered | S0 frozen browser traffic and same-machine baseline, S2 runnable browser/budget harness, S1/S3–S11 complete routes and layouts, S12 closure including unreachable state, CSP and source/article scripts | reproducible candidate server/CLI plus first-party plugins, generated registries/reference artifacts and native metadata; both native images **CI-proved**; JVM launch command; staging-only smoke entry point and old V116 bundle | after those deliverables and M0–M8 acceptance gaps in STATUS close |
| **S2 — Two rehearsals** | two separately recorded fresh restores on the owner's machine, each full §4.4–4.6 plus §3/data check, correction, V117, smoke, normal rollback and fallback recovery; staging install/start/stop/uninstall proved twice | S15's frozen scripted AI/run/approval/manager probes and safe stopped-run recovery; S6/S7 prove budget/lease safety under restart; no real provider or owner's login used by the rehearsal | S12 browser/surface smoke and density budgets on the exact candidate; S2 harness records desktop/tablet/phone results | candidate bundle installed beside the live bundle in scratch, installer preserves settings/environment in a fixture, uninstall removes only that staging install, isolated smoke and old-bundle launch, signatures/provenance and relink/plugin-template checks | after S1; repeat after any candidate change affecting a release gate |
| **S3 — Cut-over session** | §4 below, owner present, signed off-machine backup and live read-only check, correction log, V117-only startup, smoke and workspace commit; abort/rollback triggers recorded | S15 accepted §6 automation/CLI/MCP differences and one scripted agent probe; S7 drain/stop/fencing procedure; S6 spending state retained; S8 pending decisions readable across restart | S12 accepted web differences and smoke of search, source/article pages and research controls, final release assets | verified candidate installer preserving the real config and LaunchAgent environment (ADR 0006), old V116 bundle retained, signed provenance verified, documented service stop/start and staged rehearsal evidence | after S2 twice and owner accepts the evidence |
| **S4 — Rollback window and closure** | two weeks or until the owner explicitly closes it; no migration release, cross-read monitoring, exercised §5 fallback; closure signed by owner before removing old bundle or enabling V118+ | S7 recovery/run fencing, S8 approvals and S15 compatibility checks remain green for writes made during the window; Q6 #124 history stays absent until V118 after closure | S12 smoke and error reporting continue on release fixes; any changed write surface reruns cross-read | old bundle remains runnable; backup/restore and service switch instructions; retention of cut-over backup and structured Written events; owner performs final snapshot promotion per D1/integrity flow | after S3; closes only on owner's decision |
| **S5 — Retire master oracles (#626)** | add every missing law first, preserve generated current-contract checks, remove all master-answer readers/resources/captures and ledger bookkeeping; uncached tests and clean-reader audit (§5) | S15 and individual owners supply lasting composition/two-twin laws for provider chains, quotas, lease loss, runs, approvals, managers, scheduler, autopilot; migrate useful fixtures out of oracle paths | S12 supplies hash/window/filter/paging/year/date-selection laws and lasting browser behavior tests independent of master's frozen traffic | release contract/reference checks compare the current registry/artifacts, plugin loading and native smoke survive without frozen answers or capture patches | inventory now; deletion when next becomes master, after S4 closure, coordinated with snapshot promotion |
| **S6 — Refresh docs last (#87)** | every guide and tour rechecked; screenshots retaken from final candidate; generated CLI/REST/config references equal release artifacts; strict docs build passes | S15 final automation/provider/goal/scheduler/approval guidance and accepted §6 command/tool changes | S12 screenshot scenarios and final desktop/phone/tablet page state: Sea depth, styles, credits, filters, About Storage included | docs site/reference generation and release build stamp; exact candidate CLI help, OpenAPI and reference.conf; working docs screenshot/build entry points | last, after all code tasks including S5; regenerate if release behavior changes |

## 3. S1: full verification protocol

Record the old commit (the pinned `4bbd94b98` or explicitly reviewed final pre-cut-over master), next commit,
bundle hashes, dump SHA-256, machine/tool versions and evidence directory. Keep personal data and restore outputs
outside tracked files. Check disk before restoring and before starting either server; retain at least 10 GiB free,
and drop each owned copy immediately after its measurements. This lane tests only the small fixture.

Restore the same V116 backup into two fresh, distinct `*_test` databases on **127.0.0.1:55473**. Never reuse the shared
`histmersion_test`. Stage copies of both bundles and needed data trees under `target/`; every store, config, log,
agent home, spool, plugin and cache uses scratch. Record row counts and store digests before comparison. The old
copy remains at V116; the next copy is span-corrected and receives V117 only. Account for the exact correction rows
as the approved §2 difference; verify every other user row survives. Do not copy Scala from master.

| migration gate | required measurement / pass condition | owning executable adapter in the runner |
|---|---|---|
| **§3 and schema** | SELECT-only role reads every row through every owner's row/stored types; strict JSON, problems/translations, years, vocabulary, host-body links, dangling polymorphic links; compare schema with fresh V109–V116, then account for V117's two indexes only. Before correction only decided span cases may remain; afterward none. Include all automation rows rather than treating agent jobs as one-piece jobs | `data-check` before and after correction; S1 binds the complete checker (the server does not yet expose the planned `--data-check` command) |
| **§4.1 contracts** | generate all eight snapshots: OpenAPI, MCP, CLI help, settings, plugins, toolbox, wire, search SQL; compare every difference with approved §6. Resolve M3's search-SQL generator decision; excerpts with `notYet` are not completion | `contracts` |
| **§4.2 oracles** | all scenario blocks executed, no `notYet`, counts reconciled, #67's current reviewed engine transcripts used; exact text except narrowly decided §6 changes | `oracles` |
| **§4.3 contracts and laws** | both in-memory and PostgreSQL twins for every service, ported behavior contracts, G98 generated codec/conversion laws; no skipped DB suite; property/composition proofs independent of recorded answers | `laws` |
| **§4.4 read equivalence** | inventory manifest covers every REST and MCP read; arguments drawn from this dump and recorded structured-log parameters where present: citekeys, slugs, place/event ids, every facet/filter, dense boxes/periods. Save coverage counts and normalizations for field order, request-generated ids and timings; no broad deletion of Problem.data | `reads` |
| **§4.5 write equivalence** | every write operation with generated inputs, each oracle's writes, fixture PDF via stub converter, fixture-bundle merge, scripted hello-ai-style run. Compare every table via sorted COPY with explicitly enumerated volatile fields (uids, timestamps, log rows); compare directories file by file. Unclassified field differences fail | `writes` |
| **§4.6 cross-reading** | old read suite AND old data check accept next-written database after V117 removal; old→new and new→old backups restore, and both directions of bundle export/import pass. Bundle schemaVersion stays 116 while health says 117; test spans remain corrected | `cross-read` |
| **§4.7 load/budgets** | same machine, same live-volume dump and all map layers, compare old/new interactive latencies, web event-to-visible-change ≤100 ms, full speed/CPU ×3, memory/frame/soak figures and cold/warm distributions. Tiny fixture results do not satisfy this gate | `budgets` |

S1 implements the operation coverage manifest and release-specific adapters over the existing area tools
(`scripts/dev/*read-equivalence*`, `write-equivalence/`, M10 harness). An adapter exits nonzero for missing operations,
unclassified differences, missing density or failed assertions; emits counts and evidence tied to the candidate.
The independent runner requires all adapters and checks their exit codes. It does not invent substitutes for
unfinished M9/M10 verification or claim that a successful health request proves parity.

## 4. S2–S4: rehearsal, cut-over and recovery

For **each** rehearsal, record a new backup identity, fresh database names, exact candidate hashes and start/end
times; install beside the live app in staging, run the data check, correction and V117 startup, §4.4–4.6 and smoke,
then run rollback and uninstall staging. Rehearsal two repeats independently, using experience from rehearsal one;
a changed candidate invalidates affected proof and requires reruns. M11 owns installation/removal; the runners
only operate staged executables and their own processes/databases, never system services or the live install.

Cut-over checklist, in order (owner/coordinator run the live commands, never these test-only scripts):

1. Deploy current master with V115/V116 under its own backup; wait **one day of normal use**. Confirm live history
   is V116; stop if V118+ is packaged, history differs or an unresolved §6 choice remains.
2. Take `histmersion backup`, copy off machine, verify its SHA-256 and restore evidence. Preserve it for recovery.
3. Run the complete live **read-only** data check. Stop on any refusal not explicitly decided, including unexpected
   span corrections or schema drift.
4. Stop old service and drain/fence automation. Install next preserving settings/environment, retain old bundle.
   Before starting the service run `histmersion-server --correct-spans`: one transaction with triggers on,
   Written events recording table/key/before→after. An inverted correction aborts everything; do not disable triggers.
5. Start next. Verify V117 alone was added: `finding_places_place_finding`, `findings_id_citekey`, no changed tables.
   Retain correction logs and rerun data check. Do not change bundle schemaVersion from 116.
6. Smoke health, search, source page, article page, MCP `tools/list`, `histmersion state`, one scripted agent probe;
   failure stops the session and invokes the rehearsed rollback. Record owner acceptance before normal use.
7. Commit the research workspace's skills, hooks and `.mcp.json` changes for every accepted §6 CLI/MCP difference.
   This is a separate owner workspace, not a lane edit to this repository's protected hooks.

During the window, ship **no migration**, including V118 goal history. Keep old bundle, backup and Written events.
For normal rollback: stop next; in **one transaction** drop `finding_places_place_finding` and
`findings_id_citekey`, delete history version `117`; start old. Do not restore or undo corrected spans. Verify the
old read suite, data check, backups and bundles on next-written data.

If old cannot read a next write: stop, preserve failing database/logs, restore the cut-over backup into a **fresh**
database name, point old there, and manually replay only the owner's changes since cut-over from Written events.
Never silently restore over the failed database or automatically replay arbitrary logged operations. The rollback
runner rehearses this with fixture edits; real manual recovery is owner-reviewed. Close the window only on the
owner's explicit decision; then remove old bundle, promote next's tree as the owner's signed snapshot into master
per [integrity](../m0/integrity.md), retire oracles with that transition, and permit V118+ in a later release.

## 5. S5 and S6: lasting proofs and docs

[oracle-inventory.tsv](oracle-inventory.tsv) lists each frozen file (including binary captures, checkpoints,
traffic and contract excerpts), replay/support source and capture tool individually. Regenerate and check it with
`python3 tools/refactor/OracleRetirement.py --write` / without `--write`. The inventory follows source references
transitively, including ordinary suite names; it also conservatively includes handcrafted suites whose names look
like replays. Review those before deletion. Never delete a useful algebra test merely because its name says Oracle.
It also lists every other test resource as `resource-review`: master bytes live in innocently named `seafloor/`,
`naturalearth/`, `range-extract/` and `combined-tree/` folders too. Synthetic inputs in that conservative set are
retained or relocated after review; membership is not an instruction to delete every fixture.

`needs a law` means removal is blocked until an owner audits all cases and names adequate lasting tests. It does
not assert the feature has no tests today. Coverage certification in [oracle-coverage.json](oracle-coverage.json)
must name an existing non-replay test file and exact case; the drift check validates both. No whole replay has
yet been certified at this audit base. S5 splits mixed suites, moves reusable synthetic inputs out of `oracle/`,
and retains useful law/contract cases while removing only master-answer assertions. Examples to audit first:

| replay area | existing lasting proof to build on | remaining audit / law |
|---|---|---|
| search/library | `SearchServiceContract`: capped selection follows twin citekey order; `FilterLawSuite`, `BinsLawSuite` | all query projections, formatting, referrers and request/CLI composition |
| notes/data | `NoteRoundTripSuite`: mirror→seed preserves notes, edges and coverage; `MergeApplyContractSuite`: apply→replan is zero changes; `MigrationStampSuite` | detach note tests from `LibraryOracle`/`OracleAnswer` fixtures; complete backup/bundle/merge transport composition and cross-reading |
| catalogue/map | `MapTileServiceContract`: crowded cells conserve counts, deepest zoom returns every item, rebuild preserves content/generations | every catalogue write/read, imports, renames/deletes and semantic tile equivalence |
| spans | `SpanCorrectionSuite`: correction is idempotent and reports every change | preserve production Written-event and transactional-refusal coverage |
| media/plugins | two-twin `AssetServiceContract`, `AssetLinkServiceContract`, `CardServiceContract`; image header/decoded extent in `ImageSuite` | import/link/cover/IIIF composition, bounds, licensing and plugin traffic semantics |
| automation | goals/queue/agent-state two-twin contracts on next; M9 S6–S15 laws | quotas, lease fencing, approvals, engine/manager/scheduler/autopilot compositions and generated tree schemas |
| web/contracts | kernel HTML sanitisation and year laws; M10 §5 laws; current-registry schema/reference checks | browser interactions, accessibility and budgets; replace frozen input/output transcripts with invariant assertions |

Before removing each inventory row, connect every replay case to those tests or add the missing property. Remove
oracle-only scripts/capture patches and bookkeeping portions of every `rewrite/*/acceptance.md`, preserving useful
release evidence. Audit remaining test resource reads and transitive helpers for master answers, not just filenames.
Completion requires **no test reads a recorded master answer**, with a case-level removal report and green uncached
lasting tests. Keep current-release contract snapshots generated from the current registry as functional checks.

Only after all code tasks, S6 retakes **every** screenshot from the release candidate (`just docs-screenshots`, or
M11's implemented equivalent), reviews every guide, welcome tour and plain-language feature page, regenerates CLI,
REST and config references (`just api-docs`, `gen-cli-docs` equivalents), and runs strict `just docs-build`. Compare
against that candidate's own help/OpenAPI/reference.conf. Verify links, screenshot coverage and §6 workspace/docs
updates. Never label the docs refreshed based only on a successful site build.
