# M12: live-data compatibility audit (2026-12-23)

The question: which rows of the live database would `next` refuse or misread at the cut-over? The owner's bar is no
data loss and research in flight continues ([plan §0](plan.md)). `next` decodes stored data strictly: closed
vocabularies, refined newtypes, `int8range` spans that are bounded historical years, stored JSON through Kindlings
codecs (a missing required key fails; an unknown key fails only where the codec imports `WireConfig.Strict.given`;
every other stored codec takes Kindlings' default `skipUnexpectedFields = true`).

**Base.** `next` at `3f4312d4db`; the automation tables were read on `m9-stack` at `6aa025515b` (the pending M9
stack: `PostgresApprovalRepository`, `StoredProposals`, `PostgresStepRepository`, `RunJobRow`, `GoalCheckpoints`,
`ReviewStates`, `CompileCheckpoints`, `PostgresAutopilotRepository`, …), which also contains everything on `next`.

**Method.** For every table, the row decoder (`*-infra/**/stored/*Row.scala`, the repositories' `query[...]` tuples)
and every stored JSON codec were read; the live values were collected with read-only, sampled or aggregated `SELECT`s
through the MCP `query` tool (no write, no restore, no JVM). Only counts, vocabulary words, key names and ids are
recorded here, never text.

**Not reachable from the MCP role:** `log_events`, `log_writes`, `log_counts` (permission denied). They are among the
tables `--data-check` reads through their row types (`DataCheck.Owned.Log`), so the S1 data check on the restored copy
covers them.

Verdicts:

- **fine**: every live row decodes into next's type;
- **planned**: refused today, corrected by an existing plan item (named);
- **NEW**: refused or misread and not covered by any plan item, with a proposed fix.

## 1. Summary

| # | NEW problem | rows | effect on next | proposed fix |
|---|---|---|---|---|
| N1 | `approvals.proposal` of kind `article-plan`: `dropped` holds plain strings | **85** approvals (124 string elements), all `approved`, ids 291–2328, created 2026-10-21 … 11-23 | `AdditionalProposal.Planned.dropped` is `Vector[WorkProposal.Issue]` (objects `{group, case, text, data}`); the decode fails, so `StoredProposals.read` answers `Unreadable` for these records. The approvals list is unaffected (it renders the raw JSON), but every reader of the decoded content (`AutopilotFacts.plan`, `PlanEffect`, `SeedManagerKind.planned`, `ApprovalSettlement.validate`) refuses them, and `--data-check` does not read `approvals` through its row type, so nothing reports them | a cut-over data step in the shape of `--correct-spans` (or V118): rewrite each string element `s` to `{"group":"Plan","case":"Dropped","text":s,"data":null}` (owner picks the two words; `data: null` reads as `None`). A decoder fallback would break G68 (no silent fallback); either way add `approvals` to `DataCheck.Owned` so the check would have found it |

No other live row is refused. Two items stay open and belong to existing plan checks, not to this audit:

- the full SHA-256 check of `assets.bytes` against `assets.sha256` (§3.4: 326 sampled rows match; the full table is
  6 GB and exceeds the MCP statement timeout) — run it on the restored copy in S1;
- golden reads of the in-flight `review-article` and `compile-article` checkpoints (§3.2) — continuation plan C6.

## 2. Spans (`int8range`)

next reads a span in one of two ways: `PeriodDb.period` (a bounded `[a,b)` of `Year`s, used for `sources`,
`findings`, `articles`, the article listing) and `PeriodDb.bounds` or `lower()/upper()` as `Option[Year]` (open ends
allowed: `assets`, `periods`, `places` and the whole catalogue, events, goals, gazetteer sources, overrides). `Year` is
`Historical`: no 0, −10,000,000 ≤ year ≤ 1,000,000.

| column | rows with a value | open ends | year 0 | below −10 M | next reads | verdict |
|---|---|---|---|---|---|---|
| `sources.period` | 959 | 0 | 0 | 0 | bounded | fine |
| `findings.period` | 6,741 | 0 | 0 | 0 | bounded | fine |
| `articles.period` | 56 | 0 | 1 | 0 | bounded | planned (`--correct-spans`) |
| `periods.period` | 282 | 0 | 0 | 2 | bounds | planned (`--correct-spans`) |
| `places.period` | 1,827,020 | 1,760,146 (1,689,313 fully open) | 19 | 0 | `Option[Year]` | open ends fine; zeros planned |
| `place_footprints.period` | 1,817,568 | 1,760,116 | 19 | 0 | `Option[Year]` | open ends fine; zeros planned |
| `place_names.period` | 17.8 M | 17,821,602 | 3 | 0 | `Option[Year]` | open ends fine; zeros planned |
| `place_relations.period` | 15,435 | 207 | 6 | 0 | `Option[Year]` | open ends fine; zeros planned |
| `place_links.item_period` | — | 78,523 | 0 | 0 | `Option[Year]` | fine |
| `assets.period` | 2,541 | 3 (`[901,)`, `[1262,)`) | 0 | 0 | bounds → `Asset.Period.stated` | fine |
| `events.outer_span` / `inner_span` | 4,247 / 2,772 | 0 | 0 | 0 | `Option[Year]` | fine |
| `goals.period` | 4 | 0 | 0 | 0 | `Span.from` | fine |
| `gazetteer_sources.period` | 3 | 3 | 0 | 0 | `Option[Year]` | fine |
| `place_overrides.period` / `source_period` | 2 / 17 | 1 / 4 | 0 | 0 | `Option[Year]` | fine |
| `place_types.period` | 0 rows | — | — | — | — | fine |
| `event_catalogue.record.timeSpan` (JSON years) | 4,267 | — | 0 | 0 (min −5,340,001) | `Option[Year]` | fine |

The planned rows add up to 1 + 2 + 19 + 19 + 3 + 6 = **50**, the count `--correct-spans` reported on 2026-12-19
([runbook](runbook.md)); no span needs anything beyond it. No range is empty and none has an exclusive lower bound.

## 3. Per table

### 3.1 The creator column (22 tables)

`StoredCreator` (default config: unknown keys skipped) over `sources`, `findings`, `edges`, `unresolved_edges`,
`articles`, `article_versions`, `review_ledgers`, `approvals`, `assessments`, `assets`, `attestations`,
`candidate_watches`, `source_candidates`, `events`, `event_link_candidates`, `goals`, `goal_links`, `jobs`,
`periods`, `place_overrides`, `queue_items`, `agent_managers` — about 391,000 rows in all.

Live shapes: `kind` ∈ {`unknown` (29 with a string `job`), `automated`, `manual` (282)}; `surface` ∈
{`internal`, `cli`, absent}; `plugin` ∈ {`engine`, `library`, `research`}; 19 workflow names, all `[a-z][a-z0-9_-]*`;
`agent` objects `{kind, definition, provider, model}` with `kind` `code` or `model` and nulls where unknown; models
`gpt-6.1-sol`, `gpt-6-astra` match `ModelRule`. Every combination maps to a `Creator` case (`model` with nulls is
`RunModels(None)`, a definition alone `RunModels(Some)`, `manual` without surface `Manual(Unrecorded)`). **fine**.

### 3.2 Automation (read on `m9-stack`)

| table / column | next type | live | verdict |
|---|---|---|---|
| `approvals.kind` / `state` | `Approval.Kind` (Pure), `DecisionState` {open, approved, rejected, failed} | kinds article-plan 1,451, article-publish 1,701, edge 250, goal-plan 208, status-change 30; states approved/open/rejected | fine |
| `approvals` subject | `COALESCE(subject, citekey)` must be present | 0 rows without | fine |
| `approvals.proposal`, edge/status-change | `WorkProposal.Source` (kind, citekey required) | all keys present; proposal kind and citekey equal the row's in all 280 | fine |
| `approvals.proposal`, goal-plan | `WorkProposal.Plan` | 208: works `{authors, citekey, doi, inCorpus, isOa, title, why, year}`, subGoals `{notes, slug, tags, title}`, dropped strings (fine here: `Vector[Text]`); plan goal equals the row's subject in all | fine |
| `approvals.proposal`, article-publish | `AdditionalProposal.Draft` | 1,701: all required keys; `section` null in 1,638; reasons `{citekey, reason}` | fine |
| `approvals.proposal`, article-plan | `AdditionalProposal.Planned` | articles and filters complete (`from`/`to`/`query`/`overlapWith` null where absent); **dropped: 124 strings in 85 approvals**, 9 objects | **NEW N1** |
| `agent_managers` | `ManagerRow`: `Manager.State` {active, paused, stopped}; `ConfigDocument` **Strict** | 425 active; kinds watch 214, seed 209, enrich 1, review 1 (all registered); config keys only `autoIngest` (bool), `autoIngestPerDay`, `extendMinNew`, `maxRuns` (numbers); cron 5-field or `@weekly` (parsed by `Cron`); `cursor` all `{}` | fine |
| `manager_items` | `ItemRow`: `Item.Status` (7), `Item.Origin` (6), `HoldDocument` Strict, state any object | statuses done/stopped/pending/active/failed; origins chain/selection/ingest/cron/person; `hold` null in all 5,919; kinds article-review, article-compile, source-enrich, oa-ingest, currency-check, acquisition-sweep, propose-articles, plan-goal, article-extend (all registered) | fine |
| `manager_items.state` of article-review | `ReviewStates.Row` (history marks require run, after, maxReopened, escalated, churn) | 1,892 marks, all with those keys | fine |
| `manager_events.kind` | `Manager.Event.Kind` (16) | 14 words, all known | fine |
| `agent_steps` | `AttemptRow`: `StepState` {done, failed}, `StepAttempt.Kind` {code, llm}, error `Failure` array | 147,996 done, 12,438 failed; every error an array of `{case, data, group, text}` | fine |
| `agent_messages.role`, `tool_name` | Pure | assistant, tool-call, tool, user | fine |
| `jobs`, kind `agent` | `RunJobRow`: status Pure, detail `StoredStarter`, error `StoredEntry` | detail null in all 13,731 runs; error arrays of entries; params keys all among `RunOptions` (Strict) | fine |
| in-flight runs | per-pipeline checkpoint codecs | 58 waiting + 1 paused plan-goal: `load`/`propose`/`verify` outputs match `GoalCheckpoints` (works `{doi, why}` and the full `Work`); 2 compile-article: claims, sources, snapshot keys match `CompileCheckpoints`; 2 paused review-article: not golden-read here | fine / review-article → continuation plan C6 |
| `goals` | `GoalRecordRow`: `Goal.Status` (5), plan `WorkProposal.Plan` | reviewed 119, seeding 82, compiled 13; 150 plans complete | fine |
| `goal_links.kind` | `Goal.Link.Kind` {source, article, query, queue-item} | the same four | fine |
| `queue_items` | `QueueRecordRow`: list {acquire, tasks, log}, status {open, done, note}, actor {person, agents} | log/open 20,861, tasks/done 1,050, acquire/done 470, acquire/open 450, tasks/open 110 | fine |
| `agent_role_chains` | `AgentRole.named` (8 roles), `ModelRef.Wire.parsed` (`provider:model`) | 8 rows, the eight roles, every model `codex:…`/`claude-code:…` | fine |
| `agent_autopilot` | enabled, changed_by, paused, cadences, `max_active_goals` (focus) | 1 row, all read | fine |
| `plan_pools.floors` | `PlanFloors.Spec` (`key=percent, …`) | `five_hour=25, seven_day=40`; `10080m=0, 300m=0`; refusal null | fine |
| `agent_leases`, `plan_quota_readings`, `plan_quota_refreshes`, `goal_focus`, `ui_seen` | Pure text | — | fine |
| `agent_allowances`, `agent_state`, `agent_role_fallthrough`, `manager_hints`, `manager_hint_uses`, `goal_schedules`, `goal_aliases` | — | 0 rows | fine (empty) |
| run ids cast `::uuid` | the SELECT itself fails on a non-UUID | `jobs.id` 15,172, `agent_steps.job_id` 13,731 distinct, `manager_items.run_id`/`evaluated_run`, `manager_events.run_id` 568,552, `approvals.job_id`, `queue_items.created_job`/`closed_job`, `jobs.parent_job`: all lowercase UUIDs; no step without its job | fine |

### 3.3 Library

| table / column | next type | live | verdict |
|---|---|---|---|
| every citekey column (`sources`, `findings`, `edges`, `unresolved_edges`, `source_aliases`, `approvals`, `assets`, `attestations`, `assessments`, `acquire_attempts`, `events`, `event_datings`, `event_link_candidates`, `jobs`, `article_links` (source), `article_critique_reasons`, ledger evidence/pairs/closures) | `Citekey`: `(?!.*\.\.)[a-z][a-z0-9_.-]{1,120}` | 0 refused of ~128,000 values | fine |
| `sources.status` | `SourceRow.status` (7 words) | current 1,224, foundational 128, contested 48, unassessed 40, debunked 2 | fine |
| `sources.year`, `source_candidates.year` | `Year` | 1892–2029, 1405–2036 | fine |
| `findings.confidence` / `significance` | 4 / 4 words | high, medium, low, contested / all null | fine |
| `findings`, `events`, `assets` geometry | `ST_Y/ST_X` then `Latitude`/`Longitude` | only POINTs, SRID 4326, all in range | fine |
| `edges.kind`, `unresolved_edges.kind` | `KindWord` (12) | references, challenges, updates, refutes, superseded_by | fine |
| `acquire_attempts` | `AttemptRow`: trigger (4), outcome (5), answers `Said` (9), failure/oa | triggers and outcomes all known; 14,150 answers with saids not-held, no-identifier, bot-challenge, unanswered, rate-limited, no-entitlement, licence-forbids, each with an `IssueRow`; 13 failures; oa scripts `refused` | fine |
| `assessments` | verdict (5), `StoredNotices` | current 1,241, low-impact 33; 3 crossref updates `{doi, kind, label}` | fine |
| `candidate_watches` | `WatchKind` (3), `last_error` non-empty `IssueRow` array | query/author/citing; 6,297 errors, none empty | fine |
| `source_candidates.state` | `Candidate.State` (4) | new, seen, queued | fine |
| text arrays (`sources`, `findings`, `articles`, `goals`, `jobs.warnings`, `events.names`, `event_link_candidates`, `source_candidates`, `agent_role_chains`) | `TextArrayDb` refuses a NULL element | 0 NULL elements | fine |
| nullable `created_at` (`findings` 16,133 NULL, `edges` 585, `articles` 1,370, …) | read as `Option[…]` in `FindingRow`, `EdgeRow`, `NeighborRow`, `ArticleRow`, `AssetRow` | — | fine |

### 3.4 Research, catalogue, media, personal, identity

| table / column | next type | live | verdict |
|---|---|---|---|
| article slugs (`articles`, `article_versions`, `article_links`, `review_ledgers`, `article_critique_reasons`) | `Slug`: `[a-z0-9][a-z0-9_.-]{0,120}` | 0 refused | fine |
| `articles.kind` | `Article.Kind.of` (7 + `Other`) | concept, region, culture, myth, timeline, report, index | fine |
| `articles.coverage_filter` / `coverage_reasons` | `CoverageStored` / `Map[Target, Rationale]` | 1,705 filters with the list keys, `query` in 1,615; reasons objects of strings | fine |
| `review_ledgers.ledger` | `LedgerStored` | 1,704 ledgers, 43,256 entries, 21,103 evidence items, 30,878 closures, 2,301 lessons — all required keys present; reviewers, severities, statuses (open, fixed, wont-fix, rejected, set-aside) and lesson sources (recheck, rejection) all known | fine |
| `event_catalogue.record` | `CatalogueRecordJson` (url, label, kind, historicity, names, timeSpan required) | all 4,267 have them | fine |
| `event_link_candidates.passages` | `CandidatePassageJson` | 1,900 passages `{context, end, name, quote, start}` | fine |
| `events`, `places`, `place_*`, `gazetteer_sources`, `event_*` vocabularies | Pure newtypes (`Event.Kind`, `Place.Kind`, `Relation.Kind`, `Link.Scheme`, …) | no closed set to break | fine |
| `periods` | `PeriodRow`: `PresetRegion` (17), `Dataset` | 17 preset words, all known; dataset seed | fine (spans §2) |
| `assets` | `AssetRow`: ownership, `Asset.Kind` (5), thumb pair, `Attribution` `Nonblank`, sha256 of the bytes | photo/map/plan; 0 thumb/mime mismatches; 0 blank authors or credits; 0 incomplete provider rows; sha256: 326 sampled rows match | fine; full sha256 check on the restored copy (S1) |
| `media_links.role`, `media_checks` | `MediaRole` (10), `PictureTarget` | CHECK-constrained to the same words | fine |
| `read_marks` | `ReadMarkRow`, owner `local` | 3 rows, owner local | fine |
| `bookmarks`, `notes`, `asset_links`, `corrections`, `merges`, `merge_sessions`, `merge_decisions`, `merge_ledger`, `uid_aliases`, `alias_tombstones` | — | 0 rows | fine (empty) |
| `tombstones.kind` | `Record.Kind` | queue-item, asset, finding, source | fine |
| `jobs`, one-piece kinds | `JobRow`: `StoredStage` {queued, running, paused, done, failed, cancelled}; detail/result any object; error entries | kinds all registered (`acquire_recheck`, `basemap-fetch`, `events-*`, `ingest`, `init`, `media-import`, `reocr`, `site-types`, `vacuum`); statuses done/failed; detail objects or null | fine |

## 4. Recommendation

1. Fix N1 before S1's data check: either a one-time rewrite of the 85 proposals in the cut-over data step (beside
   `--correct-spans`, logged as `Written` events), or a V118 migration; and register `approvals` (and the other
   automation tables) in `DataCheck.Owned`, so the check reads them through their row types the way it reads `jobs`
   and `sources` today. The owner's decision is only the two words that classify an old string entry.
2. In S1, run on the restored copy: the full `assets` SHA-256 comparison, and `--data-check` (which covers the three
   log tables this audit could not read).
3. The in-flight review-article checkpoints stay with continuation plan C6.
