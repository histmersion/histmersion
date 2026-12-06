# M4 A4: acquire worklist draft, lane 2, 2026-12-06

Status: incomplete and blocked. This is not A4 acceptance evidence and is not ready to enqueue.
The worktree is `m3-search`, branch `m4-acquire-worklist`, based on `ef7753295` / PR #402.
Git remains read-only. The coordinator owns commits, checks and PRs.

## Implemented in this draft

- The library's acquire-only `queue_items` service, Postgres repository and in-memory twin: add, list, find,
  edit/done/reopen, remove and Markdown export. SQL reads and writes constrain `list = acquire`; an id from a
  different list is absent. Edits lock the row; completion preserves its first timestamp and reopening clears it.
- Candidates: normalized DOI per goal, upsert with preserved metadata/id/state/creator/first-seen, merged provenance,
  fill-only abstract and sticky open access; list, counts, pagination and mark. Watch persistence retains the last
  watermark on failure, clears an error on success, and preserves every stored problem in a non-empty vector.
- Retained acquisition attempts: typed outcomes, triggers, provider answers, OA/script facts and legacy checks;
  Postgres retention ordered by `at DESC, id DESC`, with an in-memory twin. Stored problem `data` remains structured
  and round-trips through its own stored shape, including nested objects/arrays and numeric values. Malformed stored
  rows return `DatabaseProblem.Unreadable`, without a fallback attempt or creator.
- Pure research verdicts from current-generation attempts: unchecked, converting, retrying, stuck, manual download,
  lending, no-free-copy and no-identifier. The new config reader uses the existing recheck settings and a reloadable
  node. Candidate pagination reads `limits.search` (20) and `limits.max-page` (500) through a second reloadable node,
  with the kernel paging type retaining its 1000 upper bound. The controller accepts a supplied current generation; the production composition explicitly withholds it.
- One ten-operation catalogue for REST, MCP and CLI, wire records and Markdown, library read/write grants and
  server/CLI composition. Reads accept a read or write grant; writes require the write grant. The controller/handler
  authorization tests pass. Production research state/history answer 503 until the fetch-generation host is wired;
  a generation is never invented from the installed plugin names.
- Shared contract sources on both twins for each of the three services; they pass on the in-memory twins and on
  Postgres (the Kindlings optic defect below was avoided by a rename).

## Not implemented or not proven

1. W1/W2/W6a-dependent work: corpus/original matching, source patches, source/edge/linked-article watch planning,
   fetch-and-ingest recheck, ingest-driven closure and the corresponding jobs. No library-write substitute was added.
2. Candidate sweep: there is no goal service, candidate search-index host/registration SPI, citation-alert adapter,
   or article/source planning service on this branch. Existing plugins offer fetchers and collections, not candidate
   searches. No direct edge to an upstream part was added. The sweep endpoint/command/tool is not advertised.
3. Current fetch generation: no acquisition host on this branch supplies it. The research controller can be exercised
   with an explicit fixture generation; the production composition passes `Live.fixed(None)` and returns Unavailable.
   The complete research state's decisions, tasks and runs, and goal annotations on queue lists, need their owning
   services (M9). A fixture generation exposes the acquisition projection only; it is not the full research state.
4. Recheck, including dry run, and the about-page recheck projection are absent. They are not successful no-ops.
5. The full acquire oracle has not replayed. Its unchanged master answer file is copied into server test resources.
   The replay suite exercises the first ten queue writes, naming creator-surface/error-wire differences, and names
   all 28 remaining steps as blocked. Candidate list/mark behavior has contract test sources, and export/mark Markdown has passing wire tests; the oracle's later
   versions of these steps need the upstream/ingest/goal state established by earlier blocked steps.
6. The HTTP replay suite replays the first ten oracle steps (queue add/done/remove) and passes; the 28 remaining
   steps are named as blocked. No restored-copy run was performed. No CI, native-image or live upstream check is
   claimed.

## Kindlings optics 0.4.1: the `at` field (decision: renamed)

The domain member `Attempt.at` was parsed as the indexed optic marker:

```text
`modify`: `.at`/`.index`/`.atOrElse` is not supported on
[com.histmersion.domain.library.acquisition.Attempt] — it must be a Seq, Map or Option.
```

This occurs at `VerdictSuite.scala`'s old-attempt fixture and twice in `AttemptServiceContract.scala` (the outcome
round-trip and retention fixtures). Inspection of the pinned source confirms marker recognition by method name.
Coordinator decision (2026-12-06): the domain field is renamed `attemptedAt`, and only that field. The wire record
(`api.library.acquisition.Research.Attempt.at`), the JSON name and the `acquire_attempts.at` column are unchanged;
`AttemptRow` and the controllers map between them. The minimal reproducer
(`case class Attempt(at: Time)` + `value.modify(_.at).setTo(next)`) may still be taken upstream.

## Proposed wire differences for owner review

These are proposals, not accepted changes:

- Creation records preserve stored creators, but a newly added item uses the registry's current M2 convention:
  `Manual(Unrecorded)`. The REST/MCP/CLI handler API does not lend a transport-origin context. Master recorded
  `surface = rest` for a REST add and accepted `createdBy` / `via`. This draft has not ported that input provenance.
- `acquire done` uses the queue edit request, including `status`; `acquire rm`/export/list use the common catalogue.
  The MCP tool ids are `acquire_list`, `acquire_add`, `acquire_edit`, `acquire_remove`, `acquire_export`, `candidates`,
  `candidates_mark`, `candidate_watches`, `research_state`, `acquire_why`. Body inputs are under `body`, as in M2.
- Watch `lastError` is a non-empty vector of wire problems when present, preserving all stored entries; master
  collapsed them to one problem. Wire problems follow the already recorded `Problem.data` gap (#415), whereas the
  stored problem data is retained. The existing outcome-based wire Error convention is unchanged.
- No date strings are fabricated: new wire timestamps are typed instants. These schema details need a dedicated A4
  OpenAPI/MCP comparison against a current master excerpt; the frozen M2 excerpt contains no acquisition tools.

## Coordinator verification after the upstream fix

Configure the sbt server's environment for the existing cluster on **55473**, database names ending `_test`:
`HISTMERSION_TEST_DB_URL=jdbc:postgresql://127.0.0.1:55473/histmersion_test`, user `histmersion`.
The thin client does not transfer its caller's environment. This session could use approved `sbt --client` calls,
but the approval tool rejected the environment-configured launch with `Rejected("approval request failed")`.
Do not change test sources or generators to bypass that configuration.

Run:

```sh
sbt --client "library-model/compile; library-model/test; library-infra/compile; library-infra/test; library-wire/compile; library-wire/test; library-config/compile; library-config/test; library-surface/compile; library-surface/test; server/compile; server/test; cli/compile; cli/test; architecture/testOnly *"
bash scripts/enforcement/format-check.sh
```

The three new Postgres suites use `TestDatabase.scratch` with `a4_worklist`, `a4_candidates` and `a4_attempts`;
those helpers create only `util_database_<suite>_test` databases on the configured cluster. The candidate contract
inserts only two synthetic goal prerequisites. No test DB was created during this session.

For research read equivalence, first connect the actual generation host and other research-state ports. Follow
`plan.md` §4 and `migration.md`: restore two scratch copies on 55473 named
`histmersion_l2acq_master_test` and `histmersion_l2acq_next_test`; start isolated master/next servers on loopback
18476/18477, recorded upstreams only. Export the open acquire ids on the master copy:

```sh
psql -h 127.0.0.1 -p 55473 -U histmersion -d histmersion_l2acq_master_test -Atc "SELECT id FROM queue_items WHERE list = 'acquire' AND status = 'open' ORDER BY id" > target/a4-open-ids.txt
python3 scripts/dev/acquire-read-equivalence.py --ids-file target/a4-open-ids.txt --output target/a4-read-equivalence
```

Optional authentication is read from `HISTMERSION_MASTER_TOKEN` / `HISTMERSION_NEXT_TOKEN`, never printed.
The script compares the full state, acquisition-filtered state, owner/agents filters and each open item's history.
It normalizes only the report's current `at` and an Unchecked due time proven to lie within that request's time
window; stored timestamps and attempt evidence remain compared. Every mismatch, including a 503, makes it exit 1.
It writes both normalized responses and per-endpoint diffs. The copy run is the coordinator's; this script was only
syntax-checked and its help invoked here. Record actual acceptance separately after resolving every difference.
