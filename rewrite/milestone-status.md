# Milestone status under the functional bar (re-audit of M4–M11, 2026-12-22)

The owner's decisions of 2026-12-22 change what "accepted" means for a milestone. The cut-over bar is now
**functional parity**:

- every capability of the current app exists in next, or in its agreed replacement (the redesign's stricter checks, the
  new UI, the plugin model, the accepted `migration.md` §6 differences);
- **no data is lost**;
- **research in flight continues**: goals, managers, work lists, reviews, acquisitions and scheduled runs resume.

Identical answers, MCP tool names, CLI commands and REST shapes are not required. Master's recorded answers (the oracles
and replays) are scaffolding, and they are being retired (#626). Restored-copy *equivalence* is replaced by M12's single
restored-copy check.

This file re-reads each acceptance ledger as it stands at `next` `c3864879f3`. It does not edit the ledgers. Their
evidence stays where it is, and each row cites the section it is based on.

**Classification** of what a slice still lacks:

- **met**: nothing left under the new bar;
- **capability gap**: a master capability that next does not have yet;
- **data/continuation gap**: something that could lose data, or stop in-flight work from resuming, at the cut-over;
- **no longer required**: open only for exact-equality reasons (replay, oracle, frozen answer, cross-read, byte or shape
  parity, restored-copy equivalence). These are now covered by the functional bar, or moved to M12's single
  restored-copy check (M12 S1);
- **CI/native**: waits only on a CI run or a native-image proof;
- **budget re-run**: a latency figure to measure again. Budgets carry over as a starting point (they are not an equality
  check), so a miss stays open until it is measured again.

## M4: library writes and acquisition (`m4/acceptance.md`)

| slice | previous status | classification | what remains |
|---|---|---|---|
| W1 put and patch | landed | met | — (§1) |
| W2 findings, edges, body | landed; `finding_places` not written | **capability gap** | A source put or patch does not place its findings. Master placed them again on every write; next places them only through the gazetteer rebuild or the `finding-unplaced` lint fix. So a new finding stays off the map until one of those runs (§1, §3) |
| W3 rename and delete | landed | met | The referrers of the other areas are registered since M5–M9 (§1) |
| W4a data checks | landed | met | The global runner was delivered by M8 S11 (§1) |
| W4b source formatting | landed; page notice not built | capability gap (small) | The formatting notice on the `/source` page (§1; `migration.md` §6 source-page row) |
| W5 import | landed; 1,350-note copy comparison unverified | no longer required | The copy comparison moves to M12 S1 (§1, §4) |
| W6a upload and originals | landed; `w6a.py` copy run unverified | no longer required | The copy run moves to M12 S1 (§1) |
| W6a transport hardening | early-refusal proof blocked | capability gap (test only) | The limits exist. What is missing is the test of a never-ending upload body (§1) |
| W6b OCR and re-OCR | landed | met | The real converter suite ran in M5 R17. Figures came with M7 S8 (§1) |
| (MCP surface of W3/W6a) | — | capability gap | Master's `ingest` tool (path or base64) and its `rename_label` (article, event, goal, place) have no MCP counterpart. The renames exist only on REST and the CLI (`McpSuite` tool list against master's tools) |
| P1 SPI and host | landed | met | — |
| P2 fetchers | landed | met | — |
| A1 discovery and assessment | landed; fill-licences not built; Semantic Scholar key | met | Fill-licences was built in M7 S8 (`MediaLicenceReplaySuite`). The missing key is an accepted §6 row (`migration.md` A1) |
| A2 ingest by identifier | implemented | met | — (§5) |
| A3 collections | implemented | met | — (§7) |
| A4 acquire worklist and candidates | strict copy comparison fails on `Problem.data` | no longer required | The 454 restored reads are equal apart from the wire `Problem.data` field, and the stored problems are kept. Kindlings #415 is released, so the field can come back when the pin moves, but cut-over does not need it (§6) |

**M4: met except** two things. A source write does not place its findings (W2). The file ingest and the renames have no
MCP tools (W6a, W3). Smaller: the `/source` formatting notice and the never-ending-body test.

## M5: research (`m5/acceptance.md`, `m5/r17-handoff.md`)

| slice | previous status | classification | what remains |
|---|---|---|---|
| R0 harness and ledger | present | no longer required | Oracle scaffolding (#626) |
| R1 records and slugs | met | met | — |
| R2 list and get | implemented | met | — |
| R3 coverage | landed | **capability gap** | `eventLeads` is always empty (`CoverageControllers`). Master joined the catalogue's leads into an article's coverage. This needs M6's `LeadService` wired into R3 (R3; `m5/plan.md` M6 → R3/R16) |
| R4 critique and pairing inputs | landed | met | — |
| R5 verified pairing | proved; native image not rebuilt | CI/native | The native build of the head (R5) |
| R6 whole writes, R7 patch | landed | met | Attribution was delivered by M9 S1 (§8) |
| R8 versions | landed | met | — |
| R9a/b rename and delete | implemented | met | The article rename has no MCP tool; see M4's MCP row |
| R9c source referrers | implemented; article citations for acquisition open | met | `server/ArticleCandidates` now implements `Sweeping.Articles`. The `delete eps` `logEntry` is matched (M9 §9.5) |
| R10 review ledger and state | implemented; page and list rows owed | met | The page came with R16 and the list badge with R2 |
| R11 check a draft | met | met | — |
| R12 formatting lint | landed | met | — |
| R13 corpus checks | implemented | met | Run through M8 S11's public runner (M8 §63) |
| R14, R15a, R15b notes | met; R15a decisions accepted 2026-12-13 | met | — |
| R16 article pages | implemented | met | The list, modal and Explore screens are M10's |
| R17 audit | 144 `notYet`, all M8's; restored-copy, density, cross-read and native not measured | no longer required + CI/native | The 144 entries are oracle credit for exchange, mirror and lint that M8 executes functionally. The copy and density checks move to M12 S1. The native images wait for CI |

**M5: met except** the coverage event leads (R3).

## M6: catalogue (`m6/acceptance.md`)

| slice | previous status | classification | what remains |
|---|---|---|---|
| periods, S1, S2 | met | met | — (§1) |
| S3 curated writes | landed; full-copy proof passes | met | In-memory placement parity for overrides is unverified: a twin-test gap, not a capability gap (§11) |
| S4 gazetteer | landed; point-area pruning wired | met | — (§1, §11) |
| S5/S5b basemap | met | met | — |
| S6 plugin kinds, S7 first-party plugins | met | met | Wikidata name enrichment was restored in §11 |
| S8 events reads | met | met | — |
| S9 events writes and import | landed; production adapter supplied | met | Job starts answer 202 (§13). The restored import and patch is copy equivalence, which moves to M12 S1 |
| S10 attestations, leads, passages | met | met | The leads still have to reach research's coverage (M5 R3) |
| S11 tiles | p95 met on the newest backup | met + budget re-run | The first-read maxima are 1.05 s (sites) and 1.84 s (events). The changed-cell read after an edit takes 1.78 s, against master's 12 ms. Both are recorded apart from the p95 gate (§13) |
| owner acceptance | pending | — | Formal acceptance of #536's evidence (`STATUS.md`) |

**M6: met under the new bar.** Left: the owner's formal acceptance and a look at the slow changed-cell read. Also to
triage: `/api/places?q=` returns different result sets than master on the restored copy (M8 §70). Decide whether that is a
functional difference or an ordering one.

## M7: media (`m7/acceptance.md`)

| slice | previous status | classification | what remains |
|---|---|---|---|
| S0 capture and replay | unfinished | no longer required | Oracle scaffolding (§1, #626) |
| S1 records and rights | all 103 `licences.txt` lines replayed | met | — (§1, "S7 licence allowlists") |
| S2 assets and pictures | met locally | met | — (§40) |
| S3 semantic links | validated; §6 proposals; cold misses on a loaded host | met + budget re-run | The §6 proposals were accepted in bulk on 2026-12-20. The cold misses need a quiet-machine run (§45) |
| S4 IIIF | live-density p95 met for real figures | met + budget re-run + CI/native | Synthetic figures above about 4 MP are over budget. Native coverage is CI-proved ("S4 latency follow-up") |
| S5 media SPI | validated | CI/native | — (§49) |
| S6 ten plugins | met locally (2026-12-22) | CI/native | — ("S6 dating, S7 lease, S8 stored rows") |
| S7 imports and jobs | production wiring, maintenance lease, all 22 builtin sections | met | The restored-copy write and latency comparison moves to M12 S1 ("Still open", 2026-12-22) |
| S8 covers, figures, ingest hooks | replays and stored rows equal | met | Ingest, re-OCR and note assets on a restored copy move to M12 S1 |
| S9 cards and the map layer | accepted cohort on 2026-12-16 (all p95 met); loaded rerun on 2026-12-20 missed place cards (231 ms) | budget re-run | A quiet-machine rerun on the current backup ("S4 latency follow-up") |
| S10 data contribution | delivered | met | Executed by M8 S9 (M8 §62) |

**M7: met except** the budget re-runs (S3, S4 large images, S9 place cards on a quiet machine) and the CI/native proofs.

## M8: data management (`m8/acceptance.md`)

| slice | previous status | classification | what remains |
|---|---|---|---|
| S0 fixtures and ledger | implemented | no longer required | Oracle scaffolding |
| S1 contribution protocol | implemented | met | — |
| S2 backups | implemented | met | Both backup directions work on the live copy (§70) |
| S3 restore and maintenance | mechanisms proved | met | Master's live backup restores into next (§70) |
| S4 bundle container | implemented | met | `data/bundle.txt` is equal (§66). The peak memory of a streamed export is not measured; that goes to M12 S1 |
| S5a–S5e owner contributions | delivered | met | Execution belongs to S8/S9 |
| S6 planner and proofs | verified locally | CI/native | The cache-off proof in CI (`s6-verification.md`) |
| S7 sessions and resolutions | implemented | met | — (§59) |
| S8 import and dry run | 159 sections unproved | no longer required | Master's whole and since bundles import into next at live density (§69, §70) |
| S9 apply and jobs | research, media and catalogue rounds delivered | met | A catalogue merge now applies its anchor and tombstone effects; a place or event deleted on the other side is deleted here and its tombstone kept, and the first import records the bundle's tombstones as `RecordTombstone` (§73). Its test gaps are closed (oracle-retire, M12 oracle-retirement §2.51–§2.53): `CatalogueMergeApplySuite` drives the re-anchor, the drops and their burial, and the deletions through a whole catalogue apply (f4b5757e1b); the in-memory catalogue twins bury a local place or event deletion and the in-memory event exchange follows a rename, proved on both twins (8df5850ab1); a restore's recovery clearing the storage cache is proved through the composition (0f7909f8e9). The shared-transaction failure is explained and fixed (§62) |
| S10 mirror and seed | delivered | met | The mirror round trip at density moves to M12 S1 (§4) |
| S11 lint and fixes | 34 rules and 8 fixes served | met | The check of unsaved text (`POST /api/lint/markdown`, the `lint` tool's `text`/`field`) and the CLI's bounded repair loop with `--fix/--article/--source/--file` are delivered (gaps-a) |
| S12 diagnostics and storage | foundation and counts | budget re-run | The storage figures are cached, refreshed by the background tick and dropped on restore (gaps-a, §73). The interactive budgets remain (§1) |
| S13 complete equivalence | partial | no longer required + budget re-run | Equivalence is replaced by the functional bar. These findings stay open: `/api/aggregate` and `/api/sources?q=` are over 100 ms in both apps; `/api/queue/log` takes 487 ms (next only, M9/M10); master's planner notes for optional references left out are not produced (§70) |
| #514 bundle upgrade chains | open owner question | no longer required | Master's bundles and backups are imported once, and next writes its own formats |
| D5 live spans | `--correct-spans` delivered (§71) | **data/continuation gap** (cut-over step) | The 50 live rows must be corrected before next starts on V117. Without that, article text search, `/api/periods`, `/api/lint` and the since export answer 409. The step belongs to the installer and rehearsal order (M11 §2.6, M12 S2) |

**M8: met** (2026-12-23, §73) but for the budget re-runs and the CI/native proofs. The span correction also has to be
part of the cut-over procedure.

## M9: automation (`m9/acceptance.md`)

| slice | previous status | classification | what remains |
|---|---|---|---|
| S0 capture | reference selected | no longer required | The transcripts stay as a specification only (Q4, #626) |
| S1 attribution | partly met | capability gap | The write bodies of places, attestations, events, site-type refine, queue additions, acquisition and collections do not carry `createdBy`/`via`, so an MCP caller cannot name itself on them. The run and approval fallbacks wait for S7/S8 (§8.1) |
| S2 goals, worklists, scratch, activity | goals, queue and scratch delivered | **capability gap** | Missing: the activity list (master's `activity`), the jobs list (`GET /api/jobs`, master's `job_status` listing; next has only `jobs show/pause/resume/cancel`), the run context on jobs, and the board counters. Status history (#124) is an owner decision (§9.5) |
| S3 registry and tool grants | met on branch | CI/native | Required CI on the landed head (§10) |
| S4 HTTP AI plugins | met on branch | CI/native | — (§11) |
| S5 CLI runtime plugins | own share met | CI/native | The native smoke of one step, after S7 (§12) |
| S6 models and allowances | own share met | met | The quota guard `POST /api/agents/quota/claude` moves to S7 (§13) |
| S7 runs, steps, leases | first part (tables, leases) | **capability gap + continuation gap** | Missing: the run service, engine, worker, tokens, watchdog, retention and run surfaces (master's `start_run`, `run_status`). Master's paused and running runs must resume from their checkpoints on next (§14) |
| S8 approvals | not started | **capability gap + continuation gap** | Approvals with their effects (master's `list_approvals`, `decide_approval`). Approvals open at the cut-over must stay decidable (master's copy had 201 open: M4 §6) |
| S9 library workflows | not started | capability gap | enrich-source, currency-check, acquisition-sweep, plan-goal |
| S10 research workflows | not started | capability gap | review-article, compile-article, infer-filter, propose-articles; the review ledger's continuation |
| S11 managers, holds, cron | built on `m9-stack` (2026-12-23), queue pending | queue-verified pending | The library (enrich, watch) and research (review, seed) kinds, holds, cron, hints with master's prioritise boost and model overrides (m9 §18.4–18.5); server suites run in the pre-push queue |
| S12 scheduler and focus | built on `m9-stack`, queue pending | queue-verified pending | The scheduler with the budget, daily-cap, starved and plan-pool blocks from a pure model-standing reading (m9 §18.2, §18.5) |
| S13 autopilot and housework | built on `m9-stack`, queue pending | capability gap (narrow) | Decisions, digest (with person holds), drain, housekeeping, the ensure/advance/next-article upkeep are built (m9 §18.3–18.5); the status's per-goal stage, pace and ETA are not |
| S14 TACIT spike | not started | not a master capability | D18's spike; whether it must precede the cut-over is the owner's call |
| S15 complete equivalence | not started | no longer required | Replaced by functional checks of every master capability and M12 S1 |
| Q6 parity+ | decided; moved (owner, 2026-12-23) | after cut-over | #121, #124–#129, #131, #148, #72, #11, #116 move to after the cut-over (s11-s13-plan §9.4); #130 stays (§5) |

**M9: open.** It is the main remaining work: the engine (S7), approvals (S8), the workflows (S9, S10), managers and
schedules (S11, S12), autopilot (S13), activity and the jobs list (S2).

## M10: web UI (`m10/acceptance.md`)

| slice | previous status | classification | what remains |
|---|---|---|---|
| S0 capture | met | met | Kept as the UX reference: scenarios, master's budgets, screenshots (§2, §4) |
| S1 windows and hash | in progress | capability gap | (§5) |
| S2 harness and budgets | in review | no longer required (as a gate) | Request-set and accessibility-snapshot equality with master stops being a gate. Functional browser tests and master's budgets stay (§7) |
| S3 map and base maps | notYet | capability gap | — |
| S4 point layers and legend | notYet | capability gap | Includes "undated hidden in period views" |
| S5 filters, timeline, results | notYet | capability gap | — |
| S6 Library and My library | notYet | capability gap | — |
| S7 Settings and Setup | notYet | capability gap | — |
| S8 goals and lists | notYet | capability gap | The schedules come after M9 S11 |
| S9 activity and item pages | notYet | capability gap | Depends on M9 S2/S7/S11 |
| S10 research overview and decisions | notYet | capability gap | Depends on M9 S6–S12 |
| S11 phone and tablet | notYet | capability gap | — |
| S12 closure | notYet | capability gap + budget re-run | The functional checks, budgets at live density and screenshots for the docs. Scenario replay equality is not required |

**M10: open.** Next serves the shell only (§4). Every page and window is still to build.

## M11: packaging (`m11/acceptance.md`)

| slice | previous status | classification | what remains |
|---|---|---|---|
| S0 plan and audit | met | met | — |
| S1 native payload stage | met locally | CI/native | (§3) |
| S2 native images and metadata | JVM mechanics done; native pending | CI/native | The CI `native` job's result (commit `e8084fe20d` builds the images in CI) and the final M9 reachability (§8) |
| S3 kit, relink, JVM mode | notYet | **capability gap** | The relink kit and JVM mode (`bin/histmersion-relink`, `histmersion-server-jvm`) (§1, §2.2) |
| S4 Maven repository and templates | notYet | **capability gap** | The install's `maven/`, the plugin templates and `plugin-template-check.sh` |
| S5 installers and signing | mechanics met locally | CI/native | Linux CI and the macOS LaunchAgent rehearsal (§7) |
| S6 runtimes and assembly | mechanics done | CI/native | The PostgreSQL and converter runtime proof in CI. The complete archive waits for S2–S4 (§8) |
| S7 smoke beside the live install | notYet | capability gap | `smoke.sh` for next's bundle, native and JVM |
| S8 generated references | met locally | met | Regenerate after M9 |
| S9 docs site | site built | capability gap | The pages reconciled with next's behaviour, M10's screenshots, M9's examples |
| S10 tooling and CI | implemented | CI/native | Exact-head CI evidence and the rehearsal inputs (§5) |
| §2.6 migration handoff | notYet | **data/continuation gap** | Keep the user's config and environment, backups and bundles. Rebuild the user's own plugins against next's SPI. Run the span correction before the V117 start (S4–S7) |

**M11: open.** Missing: relink and JVM mode, the Maven repository and templates, the smoke run and the docs. Most of the
rest waits on CI evidence.

## Remaining gaps, by milestone

The real capability and continuation gaps across M4–M11. The no-longer-required, CI/native and budget items are
excluded.

1. **M4 W2**: a source put or patch does not place its findings on the map (master re-placed them on every write).
2. **M4 W3/W6a (and M5 R9, M6, M9 S2)**: no MCP tool for ingesting a local file, and none for renaming an article,
   event, place or goal. Master had `ingest` and `rename_label`. Agents and skills that use them need a replacement.
3. **M4 W4b**: the `/source` page's formatting notice.
4. **M4 W6a**: a test that a never-ending upload body is refused early.
5. **M5 R3**: article coverage's event leads are always empty.
6. ~~**M8 S9**: a catalogue merge carries no place or event tombstones, so a deletion on the other side does not
   propagate.~~ Closed 2026-12-23 (M8 §73): the merge applies its anchor and tombstone effects; place and event
   deletions travel and are recorded. Its test gaps were closed by oracle-retire (M12 oracle-retirement §2.51–§2.52):
   a whole-apply law suite (f4b5757e1b) and the in-memory twins' burial and rename on both twins (8df5850ab1).
7. ~~**M8 S11**: the lint of unsaved text (`POST /api/lint/markdown`, the tool's `text`/`field`), and the CLI's bounded
   repair loop with `--fix/--article/--source/--file`.~~ Closed 2026-12-23 by gaps-a (9969ea4b6e).
8. ~~**M8 S12**: the storage figures' cache, background refresh and invalidation on restore.~~ Closed 2026-12-23
   by gaps-a (8a22e38b98): present since 2026-12-18, now proved by a suite. The restore → cache wiring through the
   composition is proved by oracle-retire (0f7909f8e9, M12 oracle-retirement §2.53).
9. **M8 D5 (continuation)**: the 50 live rows with out-of-range spans must be corrected (`--correct-spans`) before
   next starts on V117. This is a cut-over step in M11 §2.6 and M12 S2.
10. **M9 S1**: places, attestations, events, refine, queue, acquisition and collections writes cannot name their
    creator in the body (`createdBy`/`via`).
11. **M9 S2**: the activity list, the jobs list (`GET /api/jobs`), the run context on jobs and the board counters.
12. **M9 S7 (continuation)**: the run engine and its surfaces. Master's paused and running runs must resume.
13. **M9 S8 (continuation)**: approvals and their effects. The approvals open at the cut-over must stay decidable.
14. **M9 S9, S10**: the library and research workflows.
15. **M9 S11, S12 (continuation)**: managers, holds, cron and goal schedules, the scheduler and focus. Existing managers
    and scheduled runs must keep firing.
16. **M9 S13 (continuation)**: autopilot, drain, digest and ingest backlog, with their settings carried over.
17. **M9 Q6**: the parity+ issues decided for before the cut-over (#121, #124–#129, #131, #148, #72, #11, #116, #130).
18. **M10 S1, S3–S12**: every page and window of the web UI beyond the shell, the phone and tablet layouts included.
19. **M11 S3, S4, S7, S9**: the relink kit and JVM mode, the install's Maven repository and plugin templates, the smoke
    run beside the live install, and the docs reconciled with next.
20. **M11 §2.6 (continuation)**: user config, backups and bundles kept by the installer, and user plugins rebuilt
    against next's SPI.
21. ~~**G-N1**~~ closed (`gaps-b`): `histmersion ingest file <path>` uploads a local PDF/EPUB with `--quality`,
    `--title`, `--author`, `--year`, `--doi`, `--provenance` and follows the job; `histmersion reocr <citekey>
    [--quality]`. The description reaches the source after conversion (MCP `ingest` takes the same fields).
22. ~~**G-N2**~~ closed (`gaps-b`): `library import --acquire-item`, `library <name> push --file`, `calibre gaps
    --quiet` (one line, exit 1 while gaps remain); a push of a source without authors is refused as `NoAuthors`.
23. ~~**G-N3**~~ closed (`gaps-b`): `histmersion queue import <dir>`; `GOALS.md` was already in export's meta folder.
24. ~~**G-N4**~~ closed (`gaps-b`): `histmersion query "<sql>"` or `--file <path>`.
25. ~~**G-N5**~~ closed (`gaps-b`): `place_merge` and `place_remove` are MCP tools.

To triage, not yet classified: `/api/places?q=` returns different result sets than master on the restored copy
(M8 §70), and the catalogue apply's one failure on a shared transaction seen from another thread (M8 §62).
