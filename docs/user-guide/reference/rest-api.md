# REST API

!!! note "Generated index"
    The endpoint index between the API index markers is generated from the server's operation registry
    (`just reference-docs`; `ReferencePagesSuite` fails when it is stale). The sections around it are
    written by hand. The running server's OpenAPI description is authoritative for its routes.

On `next`, `GET /api/config` includes `doiResolver`, the existing `histmersion.ui.doi-resolver` setting. The page
appends a DOI to this prefix when linking a research goal's planned work or an acquisition-list reference.

On `next`, the durable run operations share one controller with MCP and the CLI:

| method | path | request / response |
|---|---|---|
| POST | `/api/agents/runs` | `{pipeline,target,params?,dryRun?,model?,budgetUsd?,budgetTokens?,acquireItem?,goal?,parent?,createdBy?,via?,fix?,rounds?,title?,kind?,query?,topics?,tags?,modelFor?}` → queued `RunInfo` |
| GET | `/api/agents/runs` | optional `status`, `pipeline`, `manager`, `goal`, `model`, `provider`, `origin`, `since`, `until`, `subject`, `limit`, `before`, `upTo` → `{runs: RunInfo[],page:{total,next,states,facets}}` |
| GET | `/api/agents/runs/{id}` | `RunDetail{run,steps}`; every attempt contains its ordered `trace` and optional `promptHash` |
| GET | `/api/agents/runs/{id}/status` | `RunInfo` without checkpoint traces |
| GET | `/api/agents/compare` | repeated `id`, at least two distinct runs of one pipeline and target → `{runs: RunDetail[]}` |
| POST | `/api/agents/runs/{id}/pause` | pause a queued run, or stop admission of the next step after the in-flight step; a final completion or failure keeps its result |
| POST | `/api/agents/runs/{id}/resume` | `{budgetUsd?,budgetTokens?}` → queue a paused run, keeping completed checkpoints |
| POST | `/api/agents/runs/{id}/cancel` | cancel a queued or paused run, or stop a running run's authority and owned work |
| POST | `/api/agents/run-status` | `{id?,compare:[],status?,pipeline?,goal?,filter?}` → `{runs: RunDetail[],page?}`; the combined MCP read |
| GET | `/api/agents/run-counts` | optional repeated `status` (every state when none) → `{total,states:[{status,count}]}`; counts without reading the runs (the page header's "running" pill) |

A step's `promptHash` identifies the exact system instructions it used, as SHA-256 over their UTF-8 bytes.
It lets you compare instructions across attempts and runs; validation feedback in the user prompt does not
change this hash. Older attempts may have no hash. Detail Markdown shows a recorded hash as “System prompt”.

Start accepts workflow options directly: boolean `fix`, integer `rounds`, text `title`, `kind` and `query`,
text arrays `topics` and `tags`, and `modelFor: [{role,model}]`. A model can be an ordered `>` chain.
Explicit options replace their counterparts in the text-encoded `params` object; other parameters survive.
Public text is trimmed, kind and role names are lowercased, and topic/tag arrays drop blanks and duplicates.
Duplicate normalized roles and malformed chains refuse before admission. Role overrides precede the run-wide
model, then live saved/default role chains. Both parameter documents are checked against the configured limits.

A failed step also exposes optional `errorEntries`, the complete stored array of problem entries with their
`group`, `case`, `data` and `text`. The plain `error` joins their rendered text in order. Detail Markdown includes
the structured entries so identifiers and diagnostic data remain available across all run surfaces.
Trace messages older than `agents.trace.keep-messages-days` are pruned at startup and after runs, at most once
per `agents.trace.prune-every-minutes`. Nonpositive retention keeps all messages. Pruning keeps attempts,
checkpoint outputs, errors and spending totals; an older attempt may therefore have an empty `trace`.

Reads require `research.read`; writes require `research.write`. The server must own the live agents lease to
start or control a run. A list's `status` may contain comma-separated alternatives; unknown states answer 400.
Status, pipeline, manager, model, provider and origin also accept repeated parameters. Models include the run's
configured model and the configured references used by its steps; a missing legacy origin counts as `person`
for reads. A step's `actualModel` retains the provider-reported name verbatim and does not participate in filters
or facets.
`since` is inclusive and `until` exclusive; an ISO date in `until` includes that whole UTC day. Both accept
ISO instants or relative `7d`, `12h`, `30m` forms read against one server-clock instant. Malformed bounds,
inverted ranges, unknown origins and unknown pipelines answer 400. A cursor that is not a run answers 404.
The page uses `limits.search` by default and is capped by `limits.max-page`, including `upTo` refreshes.
State counts ignore the status filter; each facet ignores only its own dimension. Facets are ordered by count
then value and capped by `agents.run-facet-values` (40). `next` is the cursor for older continuation and may
point beyond an `upTo` refresh window. Counts travel in the JSON body on `next`, rather than master's headers.
List and compact status aggregate usage and costs without reading message traces. Unknown programs are refused;
the infrastructure does not substitute a no-op workflow.
Admission records the registered pipeline version. If that program changes before execution or resume, the run
fails with `PipelineChanged` before running checkpoints; start a new run. Legacy runs without a version retain
the existing compatibility behavior.
Resume keeps recorded spending from failed and successful metered attempts, including across a server restart.
A replacement budget is the new total cap, with previous spending still counted; plan models follow their pool
readings and claim neither run tokens nor USD.
An exhausted model chain retains its earliest known reset in `observed.resumeAt`. The engine queues the run
when that instant arrives, including after restart. A person's pause keeps the run paused until explicitly resumed.
During a checked model step, a model allowance or personal-plan limit can hand the work to the next model
without spending an answer-validation retry. Provider failures and shared budgets pause the run instead.
Each limited attempt retains its selected model, usage, cost and trace; accepted checkpoints replay without a call.
Validation retries return the previous answer with the listed corrections and ask the model to preserve the rest
without repeating lookups. `agents.step.previous-answer-chars` bounds the retained answer (60000 by default);
`agents.step.retry-points` bounds the listed corrections (20 by default). Oversized answers are omitted whole.
When a chain passes over a model, a run warning names the role, reason and selected model. Repeated selections
with the same skipped-model facts add no duplicate warning. Allowance warnings include the limit, settled use,
reserve and any outstanding reservations.
Run context comes from the registered workflow target before the run is queued. Source targets set `citekey`;
goal targets set `goal` to the target goal. Other targets clear a source citekey while retaining any linked goal.
Assistant trace messages include measured latency in milliseconds. Whole-step runtimes report their total
duration on the final assistant message.
Restoring a database rebuilds model spending before calls resume. If its settings or spending history cannot be
read, model calls and budget standings return `NotRecovered` until recovery succeeds.
Wrong-state controls answer 409, unknown ids 404, negative budgets or unknown JSON fields 400, and an unavailable
local holder 503. Parameters are a JSON document encoded as text, checked against the configured document size
and number limits before admission. `RunInfo.context` carries the adopted model, budget and parent/goal/origin
fields; `observed` carries progress, warnings, resume/heartbeat times, result and complete stored error entries.
Stored JSON parameters, checkpoint outputs, skipped writes, results and error entries are represented as JSON
document strings. `dryRun` is immutable through resume. The tables later on this page retain the historical
`master` contract; pipeline-specific comparison renderers belong to the workflow implementation.

Approvals use `GET /api/agents/approvals` (research-read): `state` defaults to `open`, or accepts `all`,
`approved`, `rejected` and `failed`; `kind` and `decidedBy` accept comma-separated values. `subject` searches the
subject and source references; `goal`, `before`, `upTo` and `limit` narrow the page. The response has `approvals`,
`next`, and the `states`, `kinds` and `decidedBy` facets. Each facet omits its own filter. Equal creation times
are ordered by descending id. A cursor must name an existing approval.

`POST /api/agents/approvals/{id}/{decision}` takes `approve` or `reject` and `{note?}` (research-write).
The final decision and transactional owner changes publish together. An effect failure records `failed` and rolls
back its owner writes; a second decision returns 409 and a missing id 404. The proposal's creator supplies
attribution, while the decider supplies the owner's write permission. Blocking approvals record the decision for
the run's continuation. See [the decision protocol](https://github.com/histmersion/histmersion/blob/next/docs/adr/0099-atomic-approval-decisions.md).

`GET /api/agents/approvals/digest` groups open approvals by kind and deciding actor. Each group carries its oldest
creation instant, ids and subject counts. `POST /api/agents/approvals/decide` takes
`{decision, kind?, subject?, ids?, note?, dryRun?, limit?}` and requires at least one selection. It processes
matching open approvals oldest first, with one transaction per decision; a refusal does not stop the rest.
Its result carries `matched`, `decided`, `failed` (ids and problems), and `left`. A preview writes nothing.

Run-backed filters use the durable run owner's goal and manager facts. Blocking steps enter `waiting` and release
their worker. The worker rereads durable decisions after a restart or missed wake-up, then checkpoints the decision
before continuing. Cancelling a run rejects its open step approvals atomically with the run transition.
Configured automatic decisions inside a person's run use that run starter's current owner permissions. Missing
permission leaves the proposal open. Unattended system authority remains disabled.
Decision inputs expose `approve` and `reject` in their schemas; list states expose their closed vocabulary, and
request limits must be positive. List and detail Markdown show the decision bucket and any decide-by instant.

S9 declares `POST /api/merge/apply` with `bundle`, `planHash` and the same resolution selections
as planning, plus `GET /api/merge/apply/{job}`. The response carries `job`, `state`, `bundle`,
`planHash`, `elapsedMs`, optional `result` and `problems`. Admission requires `settings.write`
and `settings.read`; status requires `settings.read`. This draft is blocked in server composition
by capture checking and is not runnable yet; see [the S9 evidence](https://github.com/histmersion/histmersion/blob/next/rewrite/m8/acceptance.md#60-s9-empty-capture-repair-and-apply-validation-2026-12-16).

On `next`, `POST /api/bundle/import?dryRun=true` previews streamed `.hmx` bytes with `settings.write`.
Omit `dryRun` to import. `POST /api/merge/import` accepts exactly one of `bundle` (a kept SHA-256)
and `archive` (base64 bytes), plus optional `dryRun`, `resolutions`, `resolutionFile`, `resolve` and
`editions`. That operation requires `settings.read` and `settings.write`. Dry runs leave owner rows,
originals and history unchanged; prepared writes recheck the snapshot before their coordinated transaction.

On `next`, `POST /api/sources/import` accepts an optional `figures` array of `{name, base64}` beside
`text`, `citekey`, `body`, `mtime` and `force`. Figure-bearing imports require both `library.write` and
`media.write`. The server measures the images, applies its filename/MIME/size policy and publishes through
the owning source and asset services in one shared transaction. Invalid input publishes nothing; a stale
note skips both source and figures. Imports remain additive and preserve earlier figures. Body image links
are normalized to `assets/<safe-name>`, whose original bytes are served at `/source/{citekey}/assets/{name}`.
The source Markdown view makes these image addresses absolute under `histmersion.server.public-url` for
body excerpts and whole views. The stored body and JSON source retain their canonical relative addresses.

After a successful ingest or re-OCR publishes its body and figures, the worker selects an illustration and
then attempts a missing Open Library cover. Re-OCR reselects the illustration from the replacement figures;
an existing cover is reused. Selection checks `media.write` for the job's original caller. Its notes join
the completed job's page count. A picture refusal or failure leaves the completed conversion available and
adds a `pictures unavailable` note; a failed conversion never starts picture selection.

On `next`, `POST /api/media/covers` previews source covers and illustrations by default. An apply
sets `dryRun: false` and names one nonblank `citekey`; bulk applies use `POST /api/media/covers/job`,
which answers **202 Accepted** with a queued `JobInfo`. Both require `media.write`, accept `limit`,
`refresh`, `covers`, `illustrations`, `isbn`, `calibre` and `openLibrary`, and reject unknown request fields. Calibre and Open Library
acquisition use the server's owning services. The job shares admission with media imports and supports
pause, resume and cancel between complete source operations through the jobs endpoints.
Reports distinguish a Calibre book missing from the collection from a book without a cover or usable
identifier. Source ISBN/OCLC fallback remains available; unsuccessful local selection alone writes no checkpoint.
An Open Library response exceeding `media.max-bytes` is skipped with a zero-result checkpoint;
the existing cover is retained. A bounded refusal reports `cover is larger than media.max-bytes`
without claiming the length of unread bytes. An oversized thumbnail retains the downloaded original.

`PUT /api/media/sources/{citekey}/cover?key=...` requires `media.write` and accepts binary image bytes.
Its optional `provider` defaults to `calibre`; other providers are refused. The source must already exist.
JPEG, PNG, GIF and WebP signatures are accepted up to `histmersion.media.max-bytes`. The picture and its
cover selection commit together, preserving any illustration and the previous cover's original bytes.
The converter prepares thumbnails before the write transaction; a thumbnail refusal retains the original
image as the local fallback. `media.max-bytes`, `media.thumb-px` and `media.thumbnail-timeout-seconds`
(60 seconds by default, `HISTMERSION_MEDIA_THUMBNAIL_TIMEOUT_SECONDS`) are rebuilt on reload.
The response is a `Picture`. The binary upload remains an HTTP operation; collection-based acquisition
also runs through the source pictures operations described above.

On `next`, the server serves the media import operations over the collections its plugins register. Each
collection is judged by the host's licence allowlist (`histmersion.media.<collection>.licences`; for a plugin
collection, `histmersion.media.collections.per-collection.<id>`, else `histmersion.media.collections.licences`),
which reloads in place. `GET /api/media/providers` requires
`media.read`; `POST /api/media/import` and `/api/media/import/job` require `media.write`. Their JSON input
accepts `provider`, `dryRun`, `limit`, `place`, `event` and `refresh`, refusing unknown keys and simultaneous
place/event targets. Missing provider means Wikidata, missing `dryRun` means preview and missing `refresh`
means reuse. Preview answers synchronously without writes. Synchronous applies require one target;
bulk applies use the job route, which returns **202 Accepted** with the queued job. Dry-run jobs are refused.
A competing import or active covers job refuses admission. Reports retain licence refusals, revoked rights,
failures, role counts and matching samples. Production enablement and the legacy import/follow CLI flow
remain part of unfinished M7 assembly; these declarations do not establish their availability.
Own collections retain filenames derived from statement keys and use their supplied thumbnails.
Their report samples show statement notes separately from the basis stored on display links.
The `linked` count reports newly inserted links; refreshing an existing link does not increase it.
Retained collections apply the host's request timeout and retry budget to metadata and bounded renditions.
Every attempt respects both the collection's interval and the host's minimum interval. Retry-After beyond
the configured cap retains the final refusal; redirects continue to check host grants and strip cross-host
credentials. These components do not remove the production policy-reader prerequisite described above.

On `next`, `POST /api/media/fill-licences` requires `media.write`. Without `apply=true`, it previews eligible
source figures. Applying copies each nonblank source licence into its figures' blank licences in one atomic
write. Explicit figure rights and provider pictures are retained. The response is
`FigureLicenceFill{candidates, updated, applied, bySource[{key, n, allowed}]}`, ordered by count descending,
then source key in code-point order. The source records are retained.

IIIF source-figure reads require `media.read`. `GET /iiif/{citekey}/{name}/info.json` reports Image API 3
dimensions and an id based on `server.public-url`. Image requests use
`/iiif/{citekey}/{name}/{region}/{size}/{rotation}/{filename}`: regions are `full`, the legacy `square` alias,
or `x,y,width,height`; sizes are `max`, `^max`, `width,`, `,height`, `width,height`, and `!width,height`.
Percentage regions, the legacy size `full` and nonzero rotations return 400. Filenames are `default.jpg`, `default.jpeg` or
`default.png`; JPEG composites transparency onto white. Neither route answers a CORS header (the viewer is
same-origin); like every response they carry `X-Content-Type-Options: nosniff` and a sandboxing
`Content-Security-Policy`, and image responses retain `Cache-Control: public, max-age=31536000, immutable`.
The strictly positive `media.image.*` budgets bound input bytes, decoded pixels, resized pixels and
encoded bytes; a corrupt image or an exceeded budget returns 400. These budgets and the public URL are
rebuilt on reload.

On `next`, `GET /api/asset-links` requires `media.read`. Its optional filters are `citekey`, `asset`
(the figure filename), `target_type` and `target_id`. Blank filename and target filters are ignored; a blank or
padded `citekey` returns an empty page. Results are ordered by numeric
link id, with `offset: 0` and `next: null`. `POST /api/asset-links` requires `media.write` and takes
`citekey`, `assetName`, `relation`, `targetType`, `targetId`, optional `xywh`/`notes`, and optional attribution.
Relations are `depicts`, `taken_at`, `illustrates` and `page_of`; targets are places, events, findings, sources
or articles. A figure must exist; a target can be recorded before its entity exists. Source and target aliases
resolve to their current keys. An identical create returns the existing id and creator.
`DELETE /api/asset-links/{id}` requires `media.write`; deleting a missing id returns 404. Unknown relation or
target vocabulary returns 400. Figure renames retain their links, removed figures remove their links, and source
rename/delete follows source and finding references atomically. Picture bookmarks retain the picture UUID
through a figure rename and report a deleted picture after its removal.

On `next`, picture reads require `media.read`: `GET /api/media` (provider, license, place, event, q,
limit, offset), `GET /api/media/facets`, `GET /api/media/{uid}` and `GET /api/media-geo`
(kind, provider, license, from, to, limit). Lists include revisions and the next offset; metadata reads
do not load image blobs. `GET /media/{uid}/file` returns original bytes and their MIME type.
`GET /media/{uid}/thumb` returns a stored thumbnail, with original-byte fallback for source figures
and Calibre/Open Library covers. Other provider pictures without thumbnails return 404.

Source figure uploads use `POST /api/sources/{citekey}/assets` with a JSON array of base64 inputs and require
`media.write`. Admission checks the source before decoding; any invalid payload refuses the whole batch.
The legacy `stored` count counts accepted inputs after batch deduplication; an existing filename retains its
bytes and still counts as accepted.
`GET /api/sources/{citekey}/assets/{name}/detail` requires `media.read` and includes `uid`, `revision`, hash,
dimensions and creation metadata. `PATCH /api/sources/{citekey}/assets/{name}` requires `media.write` and the
current `revision`; stale writes return 409. Omitted metadata stays, JSON null clears it, and an inverted
period refuses the whole patch. Clearing either coordinate clears the point; replacing a point takes both
coordinates. The binary `/source/{citekey}/assets/{name}` read requires `media.read` and retains its immutable
cache header.

`GET /api/sources/{citekey}/assets` lists file metadata with `media.read`; an unknown source returns `200 []`.
Picture facets retain the `allowed` flag, and retrieval timestamps are emitted at whole-second precision.
Unknown `/api/…` routes return a JSON 404 problem, including the legacy incorrect picture binary prefix.

On `next`, `POST /api/site-types/refine`, `POST /api/events/import`,
`POST /api/events/rederive` and `POST /api/events/candidates` answer **202 Accepted**
with `JobInfo`, as on master. Read `/api/jobs/{id}` for progress and completion.
Refinement accepts `dryRun`, `refresh` and `limit`; its job subject identifies a
dry run. These operations require `catalogue.write`.

On `next`, `POST /api/restore` accepts `{file, force?}` and returns file, schema version, source counts,
duration and warnings. `POST /api/maintenance/vacuum` accepts `{analyze?, tables?}` and returns a job;
its stored detail records the normalized table plan. `POST /api/reindex?after=…&limit=…` returns
`{sources, chunks, lastCitekey, remaining}`. These writes require `settings.write`.
`GET /api/maintenance/status` requires `settings.read` and returns `{active}`, with `null` when idle.
During restore, admitted work drains and new database operations refuse until admission reopens.

On `next`, the acquire list uses `GET`/`POST /api/queue/acquire` and
`POST /api/queue/acquire/recheck`; its items are changed and removed with the work lists'
`PATCH`/`DELETE /api/queue/items/{id}` (library-write permission for an acquisition item); its meta file is
`GET /api/queue/acquire/export`, the work lists' shared export. Candidates use `GET /api/acquire/candidates`,
`POST /api/acquire/candidates/mark`, `POST /api/acquire/candidates/sweep` and
`GET /api/acquire/candidates/watches?goal=…`. Reads require `library.read`; writes
require `library.write`. Recheck bodies accept `dryRun`, `all`, `id`, `limit` and
`by`; sweep bodies require `goal` and accept `dryRun`.
`GET /api/research/state` combines open approvals, acquisitions, tasks and paused
runs. Filter by `kind`, `goal` or `who`; totals count both actors before `who` is
applied. `GET /api/research/state/acquisitions/{id}` reads stored acquisition evidence.
Rechecks are legal-only. Enabled manager passes respect the interval, persistent
drain and shared autopilot allowance. Queued and running recheck jobs resume after
a restart, skipping items checked since the job began.

On `next`, library reads require `library.read`. `GET /api/sources` accepts the search
filter (`q`, repeated `tag`, `author`, `place`, `topic`, `status`, publication years,
deep-time years and a bounding box), paging and sorting. `GET /api/search` serves the
search box. `GET /api/findings` returns map points; `/api/findings/page` includes paging
and a total. `/api/facets` counts field values and `/api/aggregate` returns histogram
bars or a tree grouped by time, region, or both.

`POST /api/query` takes `{"sql":"SELECT …"}` and runs one read-only statement with
the configured timeout, row cap and cell cap. `GET /api/schema/tables` lists the
relations that its dedicated role may read. Personal tables and the write log are
excluded. If the dedicated role cannot be provisioned or reached, both operations
answer 503 with group `query`, case `RoleUnavailable`.

On `next`, `GET /api/lint` runs the corpus lint through every owner's registered rules
(library, research, catalogue, media) in the registered report order. It requires
`settings.read` plus the four areas' read permissions (`library.read`, `research.read`,
`catalogue.read`, `media.read`). Each repeated `rule` names one rule; names ignore case and
surrounding blanks, come back in the order asked and once each, and none means every rule
served. An unknown name answers 400 (group `lint`, case `Unknown`) listing every unknown
and every known name. A registered rule whose owner does not serve it yet answers 503
(case `Unserved`); today these are `finding-geocode`, `finding-unplaced`,
`finding-placeholder`, `place-kind`, `place-grid-point` and `place-imported-point-area`,
and the default report leaves them out. `count` is always the true total and `items` lists
at most `lint.max-items`. `POST /api/lint/fix` requires `settings.write`, `library.write`,
`research.write` and `catalogue.write`; it runs the every-call repairs
(`unresolved-short-citekeys`, then `stale-chunks`) and, by rank, those of the rules named;
an unknown name selects nothing. The answer carries every counter, zero when untouched.
`POST /api/lint/tool` (query `rules`, `fix`, `article`, `source`) is the MCP `lint` tool's
route: it answers `{markdown}` with the tool's text. `POST /api/lint/markdown` is not served
on `next` yet.

On `next`, `GET /api/sources/{citekey}/lint` requires `library.read` and reports
formatting issues in the source's summary and notes. `POST /api/sources/{citekey}/lint/fix`
requires `library.write`, applies safe repairs, and returns the remaining issues and
the repairs made. Both accept former citekeys. The report contains `subject`,
`issues`, `fixed` and `text`; each issue names its rule, severity, field, line,
column, excerpt, message and optional fix.

Source PUT and PATCH accept `strict=true` (default `false`). A strict write refuses
formatting errors in supplied summary and notes before writing any field; warnings
are accepted, and the stored scan is excluded. Successful PUT and PATCH answers
include `formatting` issues. Source GET answers carry an empty `formatting` vector;
use the lint endpoint for a fresh report.

On `next`, `GET /api/articles/{slug}/lint` requires `research.read` and reports the
formatting issues of the article's body and summary, its wikilinks resolved as its page
resolves them (a source by citekey, former citekey or unique short form; an article by slug
or old slug). `POST /api/articles/{slug}/lint/fix` requires `research.write`: it applies the
safe repairs, writes the body and summary only if the article is unchanged since it was read
(the replaced text becomes a version and the article's links are derived again), and returns
the remaining issues and the repairs made. A concurrent edit wins: the repair is refused with
409 (`article`, `Stale`) and writes nothing. Both accept old slugs; the CLI commands are
`article lint <slug>` and `article lint fix <slug>`.

On `next`, `PUT /api/articles/{slug}` (MCP `put_article`, CLI `article put <slug>`) requires
`research.write`. It creates the article or replaces all of it: the title and kind are required,
a missing summary is the body's first paragraph, generated sections are dropped, tags and regions
are trimmed, `periodStart`/`periodEnd` come together, the filter is tidied (an empty one records
none) and each reason is stored under its source's current citekey, at most
`limits.coverage-reason-chars` characters. A replacement keeps the article's uid, creator and
creation time, saves the replaced body and summary as a version and derives its links again, all
in one transaction; an old slug writes the article it was renamed to. `strict=true` refuses a
formatting error and writes nothing. The answer is the article's full view. An unknown key is
refused; `createdBy` and `via` are not accepted yet, and the MCP tool takes the article as its
`body` argument.

On `next`, `PATCH /api/articles/{slug}` (MCP `patch_article`, CLI `article patch <slug>`)
requires `research.write` and changes only the parts it names: `title` and `summary` (a blank
one keeps the stored one, a stand-in summary is refused), `body`, `append` (at the end, or under
the heading `section` names; a section the body lacks is refused with 404), `tags`
`{add, remove, replace}`, `regions`, `period{start, end}`, `kind`, `filter` (`{}` clears it),
`reasons` (merged into the stored ones under each source's current citekey; an empty one removes
it) and `critiqueReasons` `[{src, dst, reason, by}]` (both sources must exist; the reason is kept
under the direction of the challenges/refutes/updates/superseded_by edge joining them, refused
without one; an empty reason removes the pair's; `by` defaults to `person`). The article as
patched is written only if it is unchanged since it was read: with `ifUpdatedAt` a changed
article is refused with 409 (`article`, `Stale`) and nothing is written; without it the patch
is applied again to the newer article. A changed article keeps its replaced body and summary as
a version, its links are derived again and its `updatedAt` moves on; a patch of critique reasons
alone leaves the article, its versions and its `updatedAt` as they are. `strict=true` refuses a
formatting error in the article as patched. The answer is the article's full view; an old slug
patches the article it was renamed to. An unknown key is refused; the MCP tool takes the patch
as its `body` argument.

On `next`, `GET /api/articles/{slug}/export` (MCP `export_article`, CLI `article export <slug>`)
requires `research.read` and returns the Markdown note: frontmatter in stable order, the trimmed body,
and the marked generated Not used and Method sections when a filter is recorded. The frontmatter
preserves the filter, including `extra_queries`, and reasons sorted by citekey. Old slugs export the
current article under its current slug; an unknown article is 404 (`article`, `Missing`). Reading an
export changes no article or version.

`POST /api/articles/import` requires `research.write`. Send `text` (a Markdown note), optional
`slug` and `kind` fallbacks, optional `mtime` in epoch milliseconds, and optional `force` and
`strict` booleans. Frontmatter wins over fallbacks; `type` wins over `kind`, `question` supplies
an absent summary, and legacy `topics` and `cultures` join the tags. Missing frontmatter is
400. Old slugs are refused with 400. Unless forced, an article newer than the note's mtime is
skipped before the formatting gate. A write uses the same atomic replacement as PUT, with
generated blocks removed. Inverted note period bounds are swapped; an invalid filter is
dropped. Complete note periods containing a year outside the historical-year type are refused.
The result contains `imported`, `failed`, `edgesResolved` and `skipped`. Unknown keys are refused.
The operation has no MCP projection.

`POST /api/articles/note-placement` accepts the same note input and requires `research.write`.
It returns `{slug, kind}` from the shared note reader without writing. The CLI uses this
read-only projection after an explicit put to ask for formatting under the frontmatter slug.
It has no MCP projection and does not change ordinary import answers.

On `next`, `GET /api/articles/{slug}/versions` (MCP `article_versions`, CLI `article versions
<slug>`) requires `research.read` and lists the text an article's writes replaced, newest first
(the time it was archived, then the later id), at most `limits.article-versions` (20): each
version's `id`, `slug`, the first 200 characters of its `summary`, `updatedAt` (when the replaced
text was saved), `createdAt` (when it was archived) and `wordCount`. Creating an article saves no
version; a patch of critique reasons alone saves none. `GET /api/articles/{slug}/versions/{versionId}`
(MCP `article_version`, CLI `article version <slug> <versionId>`) answers one version whole, its
body included. An old slug reads the article it was renamed to; an unknown article is 404
(`article`, `Missing`), an unknown version of a known article 404 (`article`, `Unversioned`).

On `next`, `GET /api/articles/{slug}/review` (MCP `article_review`, CLI `article review <slug>`)
requires `research.read` and answers where the article stands with the review panel: its `badge`
(`state` unreviewed, queued, in-review, passed, majors-open or stopped, a `label`, a `detail`
sentence, the open MAJOR and minor findings, all findings, the runs that raised or closed one, and
the `round` of a run in progress), the review manager's last `outcome` and the time it was written
(`updatedAt`, to the second), the `rounds` of its review history by run and pass (each finding with
its reviewer, severity, kind, place, problem and what became of it), the research `goals` linking it
and the `approvals` about it waiting for a person. It only reads: no review is started. An old slug
reads the article it was renamed to; an unknown article is 404 (`article`, `Missing`); a stored
review ledger that no longer reads is a fault (`review`, `Unreadable`), never an empty history.

On `next`, `POST /api/articles/{slug}/check` (MCP `check_edits`, CLI `article check <slug> --body
'{…}'`) requires `research.read` and checks a draft as the review checks a fixer's answer, writing
nothing. The body is `{edits, body, kind}` with exactly one of `edits` and `body` (else 400, `draft`,
`Undrafted` or `Overdrafted`; a blank `body` counts as none). `edits` (`{op: replace | insertAfter |
insertBefore | delete, anchor, text}`) apply in order to the stored body, an old slug naming the
article it was renamed to; an anchor must occur once, matched exactly or else with its whitespace
normalised; an edit whose anchor is missing or ambiguous, a replace without text, an insert without
text or a text linking to nothing is reported and skipped. Edits to an article not stored are 404
(`article`, `Missing`); a whole `body` may be a new article's. The answer's `kind` is the one asked,
else the stored kind, else `concept`; no check depends on it. The answer is `{slug, kind, body, edits[{index, op,
anchor, text, problem}], problems, fatal, wordsBefore, wordsAfter}`: each problem is `{group: draft,
case, text}` — links to nothing and escaped links, a hand-written Sources cited heading, a
hand-written Not used section or Method note when the article records a filter (or is new), up to
three uncited paragraphs, banned filler, and the formatting errors the draft brings — and `fatal`
says the draft would never be written (an empty body, or a link problem the stored body did not
have). The MCP tool takes the request as its argument `body`, beside `slug`.

On `next`, `GET /api/articles` (MCP `list_articles`, CLI `article list`) requires `research.read`
and lists the compiled articles: `kind` (any case), `title` (a substring of the article's own
title, `%` and `_` taken literally), `text` (full text over the article's title, summary and body
in websearch syntax, or a substring of its title, so an unfinished word still finds a title) and
search's source filter (`q`, `tag`, `author`, `place`, `topic`, `status`, `yearFrom`/`yearTo`,
`from`/`to`, the box), which keeps the articles citing at least one source it selects. With `text`
the rows are ranked by relevance, else ordered by kind; then by title in code point order and by
slug. The answer is `{articles[], kinds[{kind, count}], next, offset, total}`: `total` and `kinds`
count every match, `limit`/`offset` page the rows (the page size is search's), and each row carries
its review `badge` as `review`. The MCP tool's full-text argument is `text`.
`GET /api/articles/{slug}` (MCP `get_article`, CLI `article get <slug>`) requires `research.read`
and answers the article's full view, the slug read in any case and an old slug read as the article
it was renamed to: its `backlinks` are the other articles linking to it, by slug, then the sources
whose notes hold `[[slug]]` or `[[slug|…]]` (`kind` `source`), by citekey; `brief=true` leaves the formatting check and the coverage out; an unknown article
is 404 (`article`, `Missing`). `parts` (`body`, `summary`, `coverage`, `cited`, `backlinks`,
comma-separated) selects the sections of the Markdown answer, in the article's order; a part it does
not know is left out.

`GET /api/articles/{slug}/coverage` (`article_coverage`) answers `eventLeads`: catalogue events the
article's period and region hold that its body never names. A lead is a catalogue event (with an own
or a place's point) overlapping the filter's period, large enough (`events.leads.large-vei`,
`large-magnitude`, or a war), within `events.leads.article-km` of a bounded, dated finding of a
source the coverage names (cited, not used or cited outside the filter); the count of such findings
ranks them. The first three times `events.leads.article-limit` are considered, those whose label or
another name of four letters or more the body contains are dropped, and at most `article-limit` are
answered — a lead, not evidence.

On `next`, `POST /api/articles/{slug}/rename` with `{"to": "<new slug>"}` (CLI `article rename
<slug> --body '{"to":"…"}'`, MCP `rename_article`) requires `research.write` and gives an article a new
slug: its versions, links, critique reasons, review ledger and old slugs move with it, every
`[[old]]` in an article's body or summary (and a reason keyed by it) is rewritten, each rewritten
article keeping its replaced text as a version, and the old slug stays an alias. The answer is
`{entity, from, to, rewritten}`. The new slug is trimmed but not lower-cased; a malformed one is
400 (`research`, `Malformed`), a slug another article has (the same slug included) 409
(`article`, `Taken`), an old slug that still names another article 409 (`article`, `Aliased`), an
unknown article 404 (`article`, `Missing`); an old slug renames the article it names.
`DELETE /api/articles/{slug}` (CLI `article delete <slug>`, no MCP tool) requires
`research.write` and deletes the article with its versions, links, old slugs and critique
reasons, answering `{slug, deleted: true}`; an old slug deletes the article it names, other
articles' text and links are left as written, and a second delete is 404 (`article`, `Missing`).
Bookmarks, notes and read marks of a deleted article show it as deleted.

The server's HTTP API, under `<public-url>/api`. The web page, the CLI and the MCP tools all use it.
A request from a trusted network (this computer, by default) needs nothing; one from an authenticated
network needs `Authorization: Bearer <auth.api-key>` for every method, reads included (401 otherwise), except
`GET /api/health`, `GET /api/version` and the web page and its files. A request from a refused network
(`auth.refused-networks`), or from one no list names, is refused (403) whatever it carries, and so is one that carries
`Forwarded`, `X-Forwarded-For`, `X-Forwarded-Host`, `X-Forwarded-Proto`, `X-Real-IP` or `Via` from a peer in no
network of `auth.proxy-networks` (`UndeclaredProxy`; from a peer in one, the client address the proxy reports is
judged as a direct connection from it would be, and a request it reports no usable address for needs the key). Every
request must name
the server by one of its own host names (421 otherwise), and a change sent by another site's page is refused (403).
No `GET` or `HEAD` endpoint is meant to change anything (a check over the compiled routes holds them to it; the ones
that still do are listed in `architecture/get-writes.tsv`). See [Who can reach your server](../how-to/access.md).

From [`modules/api/src/main/scala/com/histmersion/api/Api.scala`](https://github.com/histmersion/histmersion/blob/master/modules/api/src/main/scala/com/histmersion/api/Api.scala) —
the single definition the server interprets and the CLI derives its client from.

On the `next` server, `GET /api/data/credits` requires instance-read permission and returns
`{values: [{name, usedFor, licence, licenceUrl, credit, url, onMap}]}` in configured order.
`licenceUrl` may be null. The matching MCP tool is `data_credits` and the CLI command is
`histmersion data credits`.

On the `next` server, `GET /api/data/storage` requires settings-read permission and returns
`{entries, volumes, problems}` for configured storage locations. The basemap entry includes
bytes, file count, existence, partial-measurement status, archive and cache details, shrink
advice and its volume. Volumes report total and free bytes. Measurements are bounded by
`histmersion.storage.max-entries` and `histmersion.storage.max-millis`; partial counts are
lower bounds. The matching MCP tool is `data_storage` and the CLI command is
`histmersion data storage`. This report currently measures the configured basemap directory.

On the `next` server, `GET /api/mirror` requires settings-read permission and returns
`{files: [{name, record, path}], prune: [path]}`: every file of the Markdown mirror in the
owners' registration order (sources under `sources/`, articles under their kind's directory, the work
lists under `meta/` as `ACQUIRE.md`, `TASKS.md` and `LOG.md`) and
the files of known old citekeys a full export removes. Repeated `only` parameters restrict the
files to those records and empty `prune`. `GET /api/mirror/{name}/{record}` returns one file's
Markdown note, rendered by its owner; an unregistered name answers 404. There is no MCP tool; the
CLI commands are `histmersion export <dir>` and `histmersion mirror note`.

On the `next` server, `GET /api/queue/{list}/export` (`acquire`, `tasks` or `log`) requires
research-read permission and returns the work list as its meta file, `ACQUIRE.md`, `TASKS.md` or
`LOG.md`: headings for the topics, `- [ ]`/`- [x]` items (plain bullets in the log, newest entry
first) and the notes as the file's prose. `POST /api/queue/{list}/import` with `{text, replace?}`
requires research-write permission and reads such a file back: its items and prose blocks replace the
list, or are added to it when `replace` is false; the answer is `{list, items, notes, replaced}`. An
unknown list answers 400 `queue`/`UnknownList`. There is no MCP tool; the CLI reaches the files
through `histmersion export`.

On the `next` server, `GET /api/export/goals` requires research-read permission and returns every
goal as `GOALS.md`: the summary, the tree (sub-goals nested by heading), status, period, regions,
tags, run cap, the parent of a goal in a parent cycle, the notes, the links (articles and sources as
`[[…]]` with their titles or `(not found)`, searches, queue items with their open or done state) and
the approved plan. The same file is the mirror's `meta/GOALS.md` (`GET /api/mirror/meta/GOALS`),
which `histmersion export` writes beside the queue files. It is an export only; nothing reads it
back. A goal's schedules are not rendered yet. There is no MCP tool.

On the `next` server, the goals' own operations read with research-read and write with
research-write permission. `GET /api/goals?status&limit&offset` (`goals`) pages the goals by slug,
`{total, goals, offset, next?}`; an unknown status answers 400 `goal`/`UnknownStatus`.
`GET /api/goals/{slug}` (`goal`) answers `Goal{slug, title, status, notes?, tags, regions,
periodStart?, periodEnd?, parentSlug?, updatedAt, creator, createdAt}` and
`GET /api/goals/{slug}/view` (`goal_view`) adds the sub-goals, the links with the title of what each
names (and a queue item's list), the run cap and the approved plan; a goal's schedules are not
answered yet. `PUT /api/goals/{slug}` (`put_goal`, `{title, status?, notes?, tags?, regions?,
periodStart?, periodEnd?, parentSlug?, createdBy?, via?}`) creates a goal attributed to the request
or replaces one's fields, keeping its creator; `PATCH` (`patch_goal`) changes only the fields it names
(a period bound alone replaces that bound, `budgetUsd` 0 or less clears the run cap).
`DELETE /api/goals/{slug}` (`goal_delete`) answers `{slug, deleted}`;
`POST /api/goals/{slug}/rename` (`goal_rename`, `{to}`) answers `{entity: "goal", from, to,
rewritten}`. `POST /api/goals/{slug}/links` (`goal_links`, `{kind, ref, note?, createdBy?, via?}`)
answers the link; `DELETE /api/goals/{slug}/links?kind&ref` (`goal_unlink`) answers `{removed}`. An
old slug answers and is written as the goal it was renamed to. Refusals: 404 `goal`/`Missing`, 400
`goal`/`Unnamed` (a new slug outside lower-case letters, digits, `_`, `.`, `-`), `goal`/`Orphaned` (an
unknown parent), `period`/`EndsBeforeStart`, 409 `goal`/`Taken`. `goal_delete` is
REST and CLI only; `goal_rename` is also an MCP tool.

On the `next` server, the work lists' operations read with research-read and write with
research-write permission. `GET /api/queue/{list}?all&goal&job&limit&before` (`queue_list`, tasks or log) answers
`{list, items, checks, goals, older?}`: the open items by id (`all=true` every item and prose block), with
`goal` the items serving that goal (its own or linked from it, done ones with `all`), with `job` those
a run or job wrote or ticked off, and for each item the goals it belongs to: its own goal first, then
the linked goals by title in byte order, with slug breaking ties. Goal labels and links are read only
for the listed items; goal filtering follows a goal's old slug for its links. The log alone is paged
(`limit`, default and cap `limits.max-page`): its newest entries by creation time, shown oldest first, and
`older`, the entry to pass as `before` for the page before them. `POST /api/queue/{list}`
(`queue_add`, `{text, topic?, status?, reason?, createdAt?, goal?, job?, createdBy?, via?}`) answers the
item; an addition that names no creator is `manual` on its surface, and a log item given no topic
joins today's entry (the UTC date). `PATCH /api/queue/items/{id}` (`queue_patch`, `{status?, text?,
topic?, reason?, goal?, closedBy?, actor?}`) changes an item of any list (done keeps the first
completion time, any other status clears it; an empty topic, reason or goal clears it) and
`DELETE /api/queue/items/{id}` (`queue_delete`) answers the item removed; an acquisition item is
changed by the library under library-write permission. The acquisition list itself is
`GET`/`POST /api/queue/acquire`. Refusals: 404 `queue`/`Missing`, 400 `queue`/`UnknownList`,
`queue`/`AcquisitionList`, `queue`/`UnknownStatus`, `queue`/`UnknownActor`, `queue`/`BlankText`.

The agents' scratch state: `GET /api/agent-state` (`agent_state_list`) lists `[{key, value,
updatedAt}]` by key in byte order; `GET /api/agent-state/{key}` (`agent_state`) answers one entry;
`PUT /api/agent-state/{key}` (`put_agent_state`, `{value}`) stores `value`, a JSON document as text, as
the database normalises it (`{"count": 1}`), and answers the entry; `DELETE /api/agent-state/{key}`
(`delete_agent_state`) answers `{key, deleted}`. Refusals: 404 `agentState`/`Missing`, 400
`agentState`/`NotJson`. Reads need research-read and writes research-write permission.

On the `next` server, `POST /api/seed` with `{dir?, force?}` imports every source note (`*.md`) of a
folder inside the server's corpus folder (`histmersion.corpus.dir`), each with its body (`md_path`) and
the figures beside it, then unifies the unresolved edges; it requires library-write and media-write
permission. `dir` is relative to the corpus folder or an absolute path inside it; absent, the corpus
folder itself. A folder outside it answers 400 `seed`/`Outside`, a missing one 404, an unconfigured
corpus folder 503 `seed`/`Unconfigured`. A note older than its stored source is listed under
`skipped` unless `force` is true; the answer is the note import's `{imported, failed, edgesResolved,
skipped}`. There is no MCP tool; the CLI command is `histmersion seed`.

**Unknown query parameters.** Every endpoint refuses a query parameter it does not take, before it reads
anything: 400, group `request`, case `UnknownParameter`, naming the parameter and the ones the endpoint takes. A
misspelt filter therefore never answers as if it were absent. The tile URLs' `v` (the page's cache key) is a
declared parameter of the base map's tiles.

**Unknown body keys.** A JSON body is read strictly: a key the operation does not declare is refused with 400,
group `request`. A key declared elsewhere in the same body (a `status` sent at the top of a source patch instead
of under `metadata`) is case `Misplaced`; any other unknown key is case `Undeclared`. A body with both answers
both problems. Each problem names the keys it refuses in `at`, as JSON Pointers (RFC 6901) into the body, with
the index of an array element as a step (`/findings/add/1/date`). Its `text` names the keys the object takes, and
for a misplaced key, where the key belongs. The CLI, the MCP tools and the web page print the pointers after the
problem's sentence (`… (at /status)`).

**Errors.** Every endpoint fails the same way: the body is `{"outcome", "problems": [{group, case, text, at?}, …], "code"?}` —
one or more problems, each with its group and case, its English sentence (`text`) and, when it is about fields of
the request's body, their JSON Pointers (`at`, left out when empty) — and the
status is the first problem's group's: 400 invalid input (a request body that is not a document of its format
included), 401 the API key (or an agent's run token) missing or wrong, 403 refused (a policy, another site's change,
a network not accepted or refused, a path outside the directory it is confined to, a feature switched off), 404 not found,
421 a host name the server does not answer to, 409 a conflict (taken, renamed, an old key of another, the wrong
state, referred to), 412 changed since `ifUpdatedAt`, 422 content or a plugin's item refused, 429 an allowance spent
(with `Retry-After` when its end is known), 500 a failure of the server or of a file, 502/504 an upstream failed or did
not answer, 503 busy (a backup, a restore) or a setting missing. A `code` some answers still carry (`not_found`,
`precondition_failed`, `conflict`, `maintenance`, `settings_changed`, `settings_unavailable`, `basemap_busy`) answers
with its own status until it is retired; a refused settings change (`settings_refused`) is a 400.

Tile requests accept `undated=true` to include sites or events whose dates are unknown.
The ETag identifies the canonical request and the versions of the layer's inputs; two
requests can return the same bytes with different tags. `If-None-Match` accepts weak
tags, comma-separated tags and `*`; a matching tag returns 304 with an empty body.

**The time rule** (`asOf` on the place endpoints above; `PlaceTimeBasis`): a view at a time shows what
was there then. A place whose own period overlaps the year is shown (`dated`; an unknown start uses its
stored window); a physical feature — a seed place of kind `feature` or a Natural Earth physical region —
at any time (`timeless`); a present-day place (`properties.modern`: the Natural Earth cities, undated
GeoNames/Wikidata places) only from `places.modern-from` on (`modern`); an undated place with no shape
(a continent, a Natural Earth subregion) as a tree node (`grouping`); any other undated place — a
curated region, an undated Pleiades site, a Natural Earth country — only when a finding or an event
dated within the window is attached to it (`findings`; its card says "dated by its findings"). Without
`asOf` nothing is filtered. The map across all time draws no present-day place, and an undated
GeoNames/Wikidata place is on no time-sliced map.

**Who creates a record** (ADR 0029): every write body whose endpoint creates a record — a source's put and patch, an
article's, an ingest, a goal, a place, an event, an attestation, an asset link, a run, a manager, an approval's
decision, an import — takes `createdBy?{plugin, workflow, agentDefinition?, provider?, model?}` and
`via?` (`rest` · `cli` · `web`). With `createdBy` (plugin and workflow both; the agent's three names all or none — else a
400) the records it creates are that workflow's, through `via`; with `via` alone they are the person's, through it;
with neither they are recorded as made by an unnamed caller of the REST API. An upload (`POST /api/ingest`) takes them
as query parameters: `via`, `byPlugin`, `byWorkflow`, `byAgentDefinition`, `byProvider`, `byModel`. The CLI sends
`via=cli` and its caller's identity, the web page `via=web`. An endpoint with no body names no creator. A record's
view answers `creator{kind, surface?, plugin?, workflow?, agent?, job?}` and `createdAt` ([Who created a
record](../exploring/who-created-what.md)).

**Filter params** (shared by `/api/sources`, `/api/facets`, `/api/findings`, `/api/aggregate`, `/api/articles`, `/api/events`, and mirrored one-to-one by the CLI flags and the web UI URL hash): `q`, `tag`*, `author`*, `place`*, `topic`*, `status`*, `yearFrom`, `yearTo`, `from`, `to`, `minLon`, `minLat`, `maxLon`, `maxLat`, `sort` (`relevance|cited|period|year|oldest|title`; `year` is the newest first), `limit`, `offset`, `title` (`*` = repeatable). `title` is a case-insensitive substring of the LISTED item's own title — a source's, an article's, an event's label. On `/api/articles` and `/api/events` the other params select SOURCES, and the list is what relates to them (one rule, the `/api/sources` predicate as a sub-select), so the web UI's Articles and Events tabs follow the same filter as its Sources tab.

**Offset paging** (`core.OffsetPage`): every offset-paged list — `/api/sources`, `/api/events`, `/api/goals`, `/api/attestations`, `/api/asset-links`, `/api/media`, `/api/findings/page` — answers `{total, …, offset, next?}`: `total` ignores `limit`/`offset`, `next` is the offset of the next page and is absent on the last. The Markdown every MCP tool and CLI command prints heads a cut list `### 50 of 412 event(s)` and ends it `_showing 51–100 of 412 — next: offset=100_`. The newest-first lists (jobs, agent runs, approvals) page by keyset instead (`before=<id>`, the `X-Next-Before` header).

**Grouping** (plan §1.6, `/api/aggregate` only, on top of the filter params): `by` (`time` — the default — or `region` / `time,region` / `region,time`), `unit` (`sources` — the default — `findings`, or `starts`: sources counted ONCE, in the bucket their period *begins* in, which is what the web UI's timeline strip draws — counting every overlapped bucket makes a corpus of long-range syntheses look flat), `depth` (1–3; `0` = `ui.tree-depth`), `asOf` (signed year the gazetteer hierarchy is read at; `time,region` ignores it and reads each time bucket at its own midpoint), `samples` (0–5 sample sources per leaf, default `ui.tree-samples`).

`by=time` **with no `depth`/`samples` at all** is the flat §1.7 strip and nothing else — that is what the timeline asks for on every span change, and it must not pay for a tree it does not draw. Any other combination fills `tree`. Deeper levels are fetched lazily by re-asking the same query with `from`/`to` narrowed to a time bucket, or `place=<gazetteer id>` set to a region node — a single resolved `place` **roots the region tree at that node**, so the answer is its subtree rather than the whole forest.

A `place=` value that is a **gazetteer id** (`GET /api/places?q=…`) matches through the materialised
`finding_places` *and the hierarchy as of the window* — so `place=continent_asia&from=-1500&to=-1200`
finds a Hattusa dig through Turkey. Anything else is matched as a name against
`sources.regions ∪ findings.region_name`, exactly as before the gazetteer existed, and the two are
OR'ed so seeding places can only ever add hits. `/api/facets?field=places` reports the `id` behind a
label so a chip can filter by it, and `contested: true` for a hand-traced shape whose extent is
disputed. See [`db/places/README.md`](https://github.com/histmersion/histmersion/blob/master/db/places/README.md) for the seed data and its licences.

`POST /api/ingest` takes the document as the **raw request body** rather than a multipart part:
tapir's netty backend does not implement multipart request bodies (`RawBodyType.MultipartBody` throws),
so the file is the body and everything else is a query parameter. The CLI derives its uploader from
that same endpoint definition. `POST /api/ingest/local` (`ingest`, also the MCP tool) queues the same
OCR from a JSON body: `citekey`, exactly one of `path` (a file inside `corpus.dir`, which the server
reads itself) or `base64` (the document's bytes), and optional `filename`, `quality`, `force` and
`acquireItem`. `quality: true` (on an upload the `quality` query parameter or form part) runs the slow,
accurate OCR, as `POST /api/sources/{citekey}/reocr?quality=true` does; without it the OCR is the fast one.
It answers 202 with the queued job, as an upload does. An empty `corpus.dir` refuses a `path` (503), a
path outside it is 400, a missing file 404, a file over `limits.upload-bytes` 400.

A request to either route whose body passes `limits.upload-bytes` — declared in `Content-Length`, or
counted as a chunked body arrives — is refused by the transport at that point: 413 with the usual
error body (`body`, more than the limit) and `Connection: close`, without reading the rest of the body.

`from`/`to` are signed years. `POST /api/seed` resolves `dir` **on the server**; an empty `dir` means
`corpus.dir`, which `just install` sets from `HISTMERSION_CORPUS_DIR`. A `dir` must lie inside `corpus.dir`, and
while `corpus.dir` is empty every seed is refused (503, "histmersion.corpus.dir is empty").

## List filters

`/api/jobs`, `/api/agents/runs` and `/api/agents/approvals` are filtered **on the server**
(`core/ListFilters.scala`), so a client never pages thousands of rows to narrow them:

- a list parameter (`status`, `kind`, `pipeline`, `manager`, `model`, `provider`, `origin`, `decidedBy`)
  matches **any** of its values, given repeated (`kind=edge&kind=goal-plan`) or comma-separated
  (`kind=edge,goal-plan`); different parameters must **all** match;
- a closed vocabulary (a state, an approval kind, a pipeline, an origin, a decider) refuses an unknown
  value with a 400 that names the allowed words; job kinds, managers and models are open;
- `since` / `until` bound when a row was created: `2026-10-01` (UTC; `until` a date includes that day),
  an ISO instant (`2026-10-01T12:00:00Z`), or a time ago (`7d`, `12h`, `30m`);
- `subject` is text found anywhere in what a row is about (`%` and `_` are literal);
- the body stays the plain JSON array; the counts cross in headers. `X-State-Counts` counts each state
  over every other filter; `X-Facet-Counts` counts each value of the other facets the same way — under
  every filter but its own, so a person who picked one kind still sees what each other kind would add.
  It is `facet=value=count` triples, comma-separated, the value percent-escaped (`%`, `,`, `=` and
  anything outside printable ASCII), at most 40 values per facet, largest first:
  `kind=goal-plan=64,kind=article-publish=30,kind=edge=3,decidedBy=autopilot=148`.

## Every endpoint

The index is generated from the same declared catalogues as the server's OpenAPI projection.
Regenerate it with `bash tools/gen-reference-docs.sh`; `--check` rejects stale pages.

<!-- BEGIN API INDEX (generated by tools/gen-reference-docs.sh — do not edit by hand) -->

[Download the OpenAPI description](openapi.json). The index uses the same endpoints as the server.

| operation | method | path | permission | description |
| --- | --- | --- | --- | --- |
| <code>about</code> | <code>GET</code> | <code>/api/about</code> | <code>settings.read</code> | the server's build, health, jobs, corpus counts, storage and configuration file, with what went wrong |
| <code>archive&#95;import</code> | <code>POST</code> | <code>/api/acquire/archive/import</code> | <code>library.write</code> | import a public archive.org item; lending-only items are refused |
| <code>archive&#95;info</code> | <code>GET</code> | <code>/api/acquire/archive/info</code> | <code>library.read</code> | archive.org metadata and downloadable formats |
| <code>archive&#95;search</code> | <code>GET</code> | <code>/api/acquire/archive/search</code> | <code>library.read</code> | search archive.org's public texts and lending catalogue |
| <code>assess</code> | <code>POST</code> | <code>/api/acquire/assess</code> | <code>library.write</code> | a paper's retraction, correction and impact verdict, recorded for a stored source |
| <code>calibre&#95;audit&#95;local</code> | <code>POST</code> | <code>/api/acquire/calibre/audit</code> | <code>library.read</code> | audit corpus links against a CLI-side collection snapshot |
| <code>calibre&#95;gaps</code> | <code>GET</code> | <code>/api/acquire/calibre/gaps</code> | <code>library.read</code> | unlinked records for a CLI-side collection provider |
| <code>calibre&#95;meta</code> | <code>GET</code> | <code>/api/acquire/calibre/meta</code> | <code>library.read</code> | source metadata for a CLI-side collection provider |
| <code>calibre&#95;pushed</code> | <code>POST</code> | <code>/api/acquire/calibre/pushed</code> | <code>library.write</code> | record the id a CLI-side provider added to Calibre |
| <code>calibre&#95;receive</code> | <code>POST</code> | <code>/api/acquire/calibre/receive</code> | <code>library.write</code> | import metadata supplied by a CLI-side collection provider |
| <code>candidates</code> | <code>GET</code> | <code>/api/acquire/candidates</code> | <code>library.read</code> | a goal's or every goal's candidates in one state |
| <code>candidates&#95;mark</code> | <code>POST</code> | <code>/api/acquire/candidates/mark</code> | <code>library.write</code> | mark candidates new, seen, queued or dismissed |
| <code>candidates&#95;sweep</code> | <code>POST</code> | <code>/api/acquire/candidates/sweep</code> | <code>library.write</code> | sweep a goal's saved queries, citations and authors for new source candidates |
| <code>candidate&#95;watches</code> | <code>GET</code> | <code>/api/acquire/candidates/watches</code> | <code>library.read</code> | the saved watermarks and last results for a goal's watches |
| <code>discover</code> | <code>GET</code> | <code>/api/acquire/discover</code> | <code>library.read</code> | search OpenAlex (Crossref if it fails) for literature to ingest |
| <code>followups</code> | <code>POST</code> | <code>/api/acquire/followups</code> | <code>library.write</code> | the papers citing one, with intents and a proposed edge kind |
| <code>acquire&#95;ingest</code> | <code>POST</code> | <code>/api/acquire/ingest</code> | <code>library.write</code> | ingest a work by DOI, arXiv id or citekey: its metadata, a legal copy queued for OCR, edges, assessment |
| <code>ingest&#95;doi</code> | <code>POST</code> | <code>/api/acquire/ingest/agent</code> | <code>library.write</code> | ingest a work by DOI or arXiv id through the legal open-access chain, as an agent may |
| <code>work&#95;meta</code> | <code>GET</code> | <code>/api/acquire/meta</code> | <code>library.read</code> | a work's normalised metadata by its DOI, arXiv id or citekey |
| <code>refs</code> | <code>POST</code> | <code>/api/acquire/refs</code> | <code>library.write</code> | the reference list a paper deposited, resolved against the corpus |
| <code>retractions</code> | <code>GET</code> | <code>/api/acquire/retractions</code> | <code>library.read</code> | the local Retraction Watch mirror: its rows and its refresh |
| <code>update&#95;retractions</code> | <code>POST</code> | <code>/api/acquire/retractions</code> | <code>library.write</code> | start refreshing the local Retraction Watch mirror |
| <code>wikirefs</code> | <code>GET</code> | <code>/api/acquire/wikirefs</code> | <code>library.read</code> | the DOIs and arXiv ids a Wikipedia article cites, and which the corpus holds |
| <code>activity</code> | <code>GET</code> | <code>/api/activity</code> | <code>research.read</code> | runs, jobs, worklog notes and decisions as one list, newest first, a page at a time |
| <code>agent&#95;state&#95;list</code> | <code>GET</code> | <code>/api/agent-state</code> | <code>research.read</code> | the agents' state: a key-value store of JSON documents that survives across sessions, every key in byte order |
| <code>delete&#95;agent&#95;state</code> | <code>DELETE</code> | <code>/api/agent-state/{key}</code> | <code>research.write</code> | delete one entry of the agents' state |
| <code>agent&#95;state</code> | <code>GET</code> | <code>/api/agent-state/{key}</code> | <code>research.read</code> | one entry of the agents' state: its JSON document and when it was last set |
| <code>put&#95;agent&#95;state</code> | <code>PUT</code> | <code>/api/agent-state/{key}</code> | <code>research.write</code> | set one entry of the agents' state (an upsert): value is a JSON document as text, stored as the database normalises it (keys sorted, one space after each colon and comma) |
| <code>reset&#95;agent&#95;allowance</code> | <code>DELETE</code> | <code>/api/agents/allowances</code> | <code>settings.write</code> | drop a target's saved allowance, so config's applies again |
| <code>set&#95;agent&#95;allowance</code> | <code>PUT</code> | <code>/api/agents/allowances</code> | <code>settings.write</code> | save a model's or a provider's (provider:&#42;) allowance over config: limits like 500k tokens/5h or 5 usd/day, and a reserve percent kept back |
| <code>list&#95;approvals</code> | <code>GET</code> | <code>/api/agents/approvals</code> | <code>research.read</code> | changes proposed by agent runs, newest first, with cursors and facets |
| <code>decide&#95;approvals</code> | <code>POST</code> | <code>/api/agents/approvals/decide</code> | <code>research.write</code> | decide matching open approvals oldest first, or preview without effects |
| <code>approval&#95;digest</code> | <code>GET</code> | <code>/api/agents/approvals/digest</code> | <code>research.read</code> | open approvals grouped by kind and deciding actor |
| <code>decide&#95;approval</code> | <code>POST</code> | <code>/api/agents/approvals/{id}/{decision}</code> | <code>research.write</code> | approve or reject an open proposal once; an effect failure is final |
| <code>autopilot</code> | <code>GET</code> | <code>/api/agents/autopilot</code> | <code>research.read</code> | the autopilot: its mode (working, finish = draining, pause), who changed it, the drain, the managers it paused, its housework's last runs, and the approvals its checks decide with today's caps |
| <code>focus</code> | <code>GET</code> | <code>/api/agents/autopilot/focus</code> | <code>research.read</code> | the goal focus: the active goals with why each is active, the goals waiting in the order they would become active, the pins, priorities and the most active goals |
| <code>focus&#95;set</code> | <code>POST</code> | <code>/api/agents/autopilot/focus</code> | <code>research.write</code> | change the goal focus: pin or unpin a goal, set its priority (value), or set the most active goals (max: value 0 = none, no value = back to agents.autopilot.max-active-goals) |
| <code>autopilot&#95;mode</code> | <code>POST</code> | <code>/api/agents/autopilot/mode</code> | <code>research.write</code> | set the autopilot's mode: working (on, not draining), finish (drain: nothing new starts, no approval is decided by code, drained is recorded once nothing runs) or pause (off: the goal managers it runs are paused and remembered; working resumes exactly those) |
| <code>repair&#95;acquire</code> | <code>POST</code> | <code>/api/agents/autopilot/repair-acquire</code> | <code>library.write</code> | move the open acquisition items a watcher's sweep created for legal open-access works into that watcher's ingest backlog, remove the ones the corpus holds meanwhile, keep the rest (a person's, a plan's and a currency check's items are never touched); dryRun lists what it would do |
| <code>agent&#95;compare</code> | <code>GET</code> | <code>/api/agents/compare</code> | <code>research.read</code> | Compare at least two distinct runs of the same pipeline on the same target, including all attempts and outputs. |
| <code>agent&#95;doctor</code> | <code>GET</code> | <code>/api/agents/doctor</code> | <code>settings.read</code> | check every AI provider without spending anything: its own checks, each chained model's client, and (unless offline) its free model listing; then every role's chain and the allowances |
| <code>enqueue</code> | <code>POST</code> | <code>/api/agents/enqueue</code> | <code>research.write</code> | drive targets through the manager whose kind declares the item kind: a library-wide manager, or the goal's (the goal given, else the first target); a settled item is reopened |
| <code>agents&#95;generate</code> | <code>POST</code> | <code>/api/agents/generate</code> | <code>settings.write</code> | write the per-runtime agent definitions (Claude Code plugins, Codex home, opencode config) from the server's bundled agents and skills, on the server's disk: runtimes claude-code, codex or opencode (default all three), out a directory on the server instead of its runtimes directory |
| <code>managers</code> | <code>GET</code> | <code>/api/agents/managers</code> | <code>research.read</code> | the process managers: each one's state, settings, items by status and by kind, runs in flight and last event |
| <code>manager&#95;create</code> | <code>POST</code> | <code>/api/agents/managers</code> | <code>research.write</code> | create a process manager of a registered kind: library-wide (its id is the kind) or for a goal (&lt;kind&gt;:&lt;goal&gt;); settings as key=value over the kind's defaults, a cron in UTC checked against the least interval; created paused unless active is true |
| <code>manager&#95;delete</code> | <code>DELETE</code> | <code>/api/agents/managers/{id}</code> | <code>research.write</code> | delete a manager with its items, hints and events; its runs in flight are cancelled |
| <code>manager</code> | <code>GET</code> | <code>/api/agents/managers/{id}</code> | <code>research.read</code> | one process manager: its items in flight, its live hints and its newest events |
| <code>manager&#95;update</code> | <code>PUT</code> | <code>/api/agents/managers/{id}</code> | <code>research.write</code> | replace a manager's settings (key=value, over its kind's defaults) and/or its cron; an empty cron clears it |
| <code>manager&#95;events</code> | <code>GET</code> | <code>/api/agents/managers/{id}/events</code> | <code>research.read</code> | a manager's events, newest first, a page before an event at a time |
| <code>manager&#95;hints</code> | <code>GET</code> | <code>/api/agents/managers/{id}/hints</code> | <code>research.read</code> | a manager's live hints, or every hint it was given when all is true |
| <code>manager&#95;hint</code> | <code>POST</code> | <code>/api/agents/managers/{id}/hints</code> | <code>research.write</code> | give a manager a hint its runs read (standing unless once; about one item when given). A person's hint may carry an action (prioritise, hold, skip) applied at once; with propose the effect waits for a person's approval, with suggest the hint-effect workflow proposes the action for approval |
| <code>manager&#95;unhint</code> | <code>DELETE</code> | <code>/api/agents/managers/{id}/hints/{hint}</code> | <code>research.write</code> | retire one of a manager's hints: no later run reads it |
| <code>manager&#95;items</code> | <code>GET</code> | <code>/api/agents/managers/{id}/items</code> | <code>research.read</code> | a manager's items, the most urgent first (priority, then not-before, then id), of one status when given (pending&#124;held&#124;active&#124;done&#124;stopped&#124;failed&#124;cancelled), a page at a time |
| <code>manager&#95;enqueue</code> | <code>POST</code> | <code>/api/agents/managers/{id}/items</code> | <code>research.write</code> | drive targets through one manager as items of one of its kind's item kinds; a settled item is reopened, an open one keeps the greater priority; the kind says which targets it skipped and why |
| <code>manager&#95;item</code> | <code>PATCH</code> | <code>/api/agents/managers/{id}/items/{item}</code> | <code>research.write</code> | change one item: hold (until a date, until a source with this DOI or citekey exists, or until released), release, skip (its run is cancelled), reopen (its counters reset) or priority |
| <code>manager&#95;pause</code> | <code>POST</code> | <code>/api/agents/managers/{id}/pause</code> | <code>research.write</code> | pause a manager: it starts no new runs; its runs in flight go on unless runs is true, which pauses them too |
| <code>manager&#95;resume</code> | <code>POST</code> | <code>/api/agents/managers/{id}/resume</code> | <code>research.write</code> | resume a manager, and the runs a pause with runs paused |
| <code>manager&#95;stop</code> | <code>POST</code> | <code>/api/agents/managers/{id}/stop</code> | <code>research.write</code> | stop a manager: its runs in flight and its open items are cancelled |
| <code>agent&#95;models</code> | <code>GET</code> | <code>/api/agents/models</code> | <code>settings.read</code> | each step role's model chain in effect (saved over config) with every model's standing, the model a run would use now, its paid fallthrough, and the allowances |
| <code>reset&#95;agent&#95;models</code> | <code>DELETE</code> | <code>/api/agents/models/{role}</code> | <code>settings.write</code> | drop a step role's saved model chain, so config's applies again |
| <code>set&#95;agent&#95;models</code> | <code>PUT</code> | <code>/api/agents/models/{role}</code> | <code>settings.write</code> | save a step role's model chain over config: models in order, each provider:model; the first usable one is used |
| <code>agent&#95;probe</code> | <code>POST</code> | <code>/api/agents/probe</code> | <code>settings.write</code> | one model call offered only get&#95;source and asked for a source's citekey, exact title and year: proves the model is reachable, calls tools and answers in the schema, and checks the answer against the record |
| <code>agent&#95;providers</code> | <code>GET</code> | <code>/api/agents/providers</code> | <code>settings.read</code> | the AI providers switched on and off, and per agent role the model that would run now or why none can (switched off, not signed in, not ready, allowance spent); says plainly when no role can run |
| <code>agent&#95;provider&#95;switch</code> | <code>PUT</code> | <code>/api/agents/providers/{provider}</code> | <code>settings.admin</code> | switch one AI provider on or off (plugins.&lt;plugin&gt;.enabled in the settings file), applied at once without a restart; answers the providers' new standing |
| <code>agent&#95;quota</code> | <code>GET</code> | <code>/api/agents/quota</code> | <code>settings.read</code> | the plan pools (claude-plan, chatgpt-plan): each window's last reading against its floor, the hold, the provider's refusal, today's refreshes, and which roles may fall through to a paid key |
| <code>agent&#95;quota&#95;claude</code> | <code>POST</code> | <code>/api/agents/quota/claude</code> | <code>settings.write</code> | record Claude plan readings and tell the reporting session whether it may continue |
| <code>set&#95;agent&#95;fallthrough</code> | <code>PUT</code> | <code>/api/agents/quota/fallthrough/{role}</code> | <code>settings.write</code> | let a role's chain fall from a plan below its floor to a paid key, or stop it there; saved over config |
| <code>refresh&#95;agent&#95;quota</code> | <code>POST</code> | <code>/api/agents/quota/refresh</code> | <code>settings.write</code> | take a fresh reading of one plan pool, or of both |
| <code>set&#95;agent&#95;quota</code> | <code>PUT</code> | <code>/api/agents/quota/{pool}</code> | <code>settings.write</code> | hold or release a plan pool (a held pool is used by no run), and save its floors over config (window=percent, …; empty drops the saved floors) |
| <code>run&#95;counts</code> | <code>GET</code> | <code>/api/agents/run-counts</code> | <code>research.read</code> | Count durable runs in the given states (every state when none is given) without reading the runs themselves. |
| <code>run&#95;status</code> | <code>POST</code> | <code>/api/agents/run-status</code> | <code>research.read</code> | Read one durable run by id, compare runs by compare, or list newest runs using status, pipeline and goal. Checkpoints, usage, costs, warnings and ordered traces are included. |
| <code>agent&#95;runs</code> | <code>GET</code> | <code>/api/agents/runs</code> | <code>research.read</code> | List durable runs newest first, filtered by status, pipeline, manager, goal, model, provider, origin, time and target text; returns bounded keyset pages and counts under every filter but each count's own dimension. |
| <code>start&#95;run</code> | <code>POST</code> | <code>/api/agents/runs</code> | <code>research.write</code> | Queue a registered server pipeline and return its durable run id immediately. Params is a JSON document as text. Unknown pipelines are refused. |
| <code>agent&#95;show</code> | <code>GET</code> | <code>/api/agents/runs/{id}</code> | <code>research.read</code> | Read a durable run with every checkpoint attempt and its ordered trace. |
| <code>agent&#95;cancel</code> | <code>POST</code> | <code>/api/agents/runs/{id}/cancel</code> | <code>research.write</code> | Cancel a run; a running step loses its authority before its owned processes are stopped. |
| <code>agent&#95;pause</code> | <code>POST</code> | <code>/api/agents/runs/{id}/pause</code> | <code>research.write</code> | Pause a queued run or request a running run to pause after its current step. |
| <code>agent&#95;resume</code> | <code>POST</code> | <code>/api/agents/runs/{id}/resume</code> | <code>research.write</code> | Queue a paused run again, optionally replacing its token and USD budgets; completed checkpoints are reused. |
| <code>agent&#95;status</code> | <code>GET</code> | <code>/api/agents/runs/{id}/status</code> | <code>research.read</code> | Read a run's current state, context, usage and observations without checkpoint traces. |
| <code>schedule</code> | <code>GET</code> | <code>/api/agents/schedule</code> | <code>research.read</code> | what runs next, per goal: the next firing of each of its managers' crons (UTC), what the last pass started, the items waiting with their place and the limit each waits on, and when the last real scheduler pass ran |
| <code>scheduler</code> | <code>GET</code> | <code>/api/agents/scheduler</code> | <code>research.read</code> | the central scheduler: its strategy, the places in use, the job types, what the last pass started and the waiting items with why each waits (a dry pass when no real one ran yet), the first limit of them |
| <code>scheduler&#95;strategy</code> | <code>POST</code> | <code>/api/agents/scheduler</code> | <code>research.write</code> | switch the scheduler's strategy live (goal-first or type-balanced; default goes back to the configured one); kept in the database with who and when |
| <code>scheduler&#95;why</code> | <code>GET</code> | <code>/api/agents/scheduler/why/{item}</code> | <code>research.read</code> | why one manager item is where it is: by its number, or by the target of an open item |
| <code>goal&#95;schedules</code> | <code>GET</code> | <code>/api/agents/schedules</code> | <code>research.read</code> | the goals' schedules, every goal's or one goal's: the acquisition and currency sweeps of its watcher watch:&lt;goal&gt;, with their cron, next firing and last run, and any schedule not yet converted |
| <code>stalls</code> | <code>GET</code> | <code>/api/agents/stalls</code> | <code>research.read</code> | every unfinished goal with no progress in the given days (agents.autopilot.stall-days), the one reason it stands still and what unblocks it |
| <code>histogram</code> | <code>GET</code> | <code>/api/aggregate</code> | <code>library.read</code> | how many of the filter's sources or findings each time bucket of a window holds |
| <code>article&#95;slugs</code> | <code>GET</code> | <code>/api/article-slugs</code> | <code>research.read</code> | every article slug in byte order |
| <code>list&#95;articles</code> | <code>GET</code> | <code>/api/articles</code> | <code>research.read</code> | the compiled articles by kind, title and full text, or citing the sources a filter selects, with the total |
| <code>import&#95;article</code> | <code>POST</code> | <code>/api/articles/import</code> | <code>research.write</code> | import one article note; skip a newer stored article unless force is true |
| <code>article&#95;note&#95;placement</code> | <code>POST</code> | <code>/api/articles/note-placement</code> | <code>research.write</code> | read a note's slug and kind through the shared note reader without writing |
| <code>delete&#95;article</code> | <code>DELETE</code> | <code>/api/articles/{slug}</code> | <code>research.write</code> | delete an article with its versions, links, old slugs and critique reasons |
| <code>get&#95;article</code> | <code>GET</code> | <code>/api/articles/{slug}</code> | <code>research.read</code> | one article with its backlinks, the sources it cites, its formatting and coverage |
| <code>patch&#95;article</code> | <code>PATCH</code> | <code>/api/articles/{slug}</code> | <code>research.write</code> | change only the named parts of an article |
| <code>put&#95;article</code> | <code>PUT</code> | <code>/api/articles/{slug}</code> | <code>research.write</code> | create an article, or replace the whole of one, under a slug |
| <code>check&#95;edits</code> | <code>POST</code> | <code>/api/articles/{slug}/check</code> | <code>research.read</code> | check edits to an article, or a whole draft, as the review checks a fixer's answer; nothing is written |
| <code>article&#95;coverage</code> | <code>GET</code> | <code>/api/articles/{slug}/coverage</code> | <code>research.read</code> | the article's filter against the corpus: sources cited, not used (with reasons), statuses, edges, drift, the critique checklist (disagreements checked), and the generated sections |
| <code>export&#95;article</code> | <code>GET</code> | <code>/api/articles/{slug}/export</code> | <code>research.read</code> | the article as its Markdown note, with frontmatter and generated coverage |
| <code>article&#95;lint</code> | <code>GET</code> | <code>/api/articles/{slug}/lint</code> | <code>research.read</code> | formatting problems in an article's body and summary, its wikilinks resolved as its page resolves them |
| <code>article&#95;lint&#95;fix</code> | <code>POST</code> | <code>/api/articles/{slug}/lint/fix</code> | <code>research.write</code> | apply wording-safe formatting repairs to an article's body and summary, written only if it is unchanged |
| <code>rename&#95;article</code> | <code>POST</code> | <code>/api/articles/{slug}/rename</code> | <code>research.write</code> | give an article a new slug; the old one stays its alias |
| <code>article&#95;review</code> | <code>GET</code> | <code>/api/articles/{slug}/review</code> | <code>research.read</code> | an article's review state, the review manager's last word, its goals, the approvals waiting for a person and its review history by run and round |
| <code>article&#95;versions</code> | <code>GET</code> | <code>/api/articles/{slug}/versions</code> | <code>research.read</code> | the newest saved versions of an article, newest first |
| <code>article&#95;version</code> | <code>GET</code> | <code>/api/articles/{slug}/versions/{versionId}</code> | <code>research.read</code> | one saved version of an article, its whole body |
| <code>asset&#95;links</code> | <code>GET</code> | <code>/api/asset-links</code> | <code>media.read</code> | list semantic figure links by source, file name or target, ordered by id |
| <code>create&#95;asset&#95;link</code> | <code>POST</code> | <code>/api/asset-links</code> | <code>media.write</code> | create a semantic figure link; an identical create retains its id and creator |
| <code>delete&#95;asset&#95;link</code> | <code>DELETE</code> | <code>/api/asset-links/{id}</code> | <code>media.write</code> | delete a semantic figure link by numeric id; a missing id answers not found |
| <code>attestations</code> | <code>GET</code> | <code>/api/attestations</code> | <code>catalogue.read</code> | list the attestations (granular source references linking findings, events, places and edges to passages), filtered by citekey, target type and target id |
| <code>put&#95;attestation</code> | <code>POST</code> | <code>/api/attestations</code> | <code>catalogue.write</code> | attest: link a target to a passage of a source (quote, character offsets, chunk, page, canvas, CTS URN); a renamed place or event id resolves to its current record |
| <code>delete&#95;attestation</code> | <code>DELETE</code> | <code>/api/attestations/{id}</code> | <code>catalogue.write</code> | remove one attestation, returning the removed record |
| <code>attestation</code> | <code>GET</code> | <code>/api/attestations/{id}</code> | <code>catalogue.read</code> | one attestation with every selector it carries |
| <code>patch&#95;attestation</code> | <code>PATCH</code> | <code>/api/attestations/{id}</code> | <code>catalogue.write</code> | patch the given fields of one attestation |
| <code>backup</code> | <code>POST</code> | <code>/api/backup</code> | <code>data.backup</code> | create a custom-format database backup |
| <code>backup&#95;status</code> | <code>GET</code> | <code>/api/backup/status</code> | <code>settings.read</code> | inspect the most recent backup |
| <code>backups</code> | <code>GET</code> | <code>/api/backups</code> | <code>settings.read</code> | list backup archives, newest first |
| <code>backup&#95;download</code> | <code>GET</code> | <code>/api/backups/{file}</code> | <code>settings.read</code> | download a backup archive |
| <code>basemap&#95;remove</code> | <code>DELETE</code> | <code>/api/basemap</code> | <code>settings.write</code> | delete downloaded basemap layers from the cache |
| <code>basemap</code> | <code>GET</code> | <code>/api/basemap</code> | <code>instance.read</code> | what of the background map is downloaded, where, and at which zooms |
| <code>basemap&#95;fetch</code> | <code>POST</code> | <code>/api/basemap/fetch</code> | <code>settings.write</code> | download the background map's layers (job kind basemap-fetch, stoppable) |
| <code>basemap&#95;tile</code> | <code>GET</code> | <code>/api/basemap/{layer}/{z}/{x}/{y}</code> | <code>instance.read</code> | one stored tile of a basemap layer |
| <code>bookmarks</code> | <code>GET</code> | <code>/api/bookmarks</code> | <code>personal.read</code> | the person's bookmarks, newest first |
| <code>bookmark&#95;add</code> | <code>POST</code> | <code>/api/bookmarks</code> | <code>personal.write</code> | bookmark an item, a place on the map, a map view or a period |
| <code>bookmark&#95;remove</code> | <code>DELETE</code> | <code>/api/bookmarks/{id}</code> | <code>personal.write</code> | remove a bookmark; it is answered as it was |
| <code>bookmark&#95;edit</code> | <code>PATCH</code> | <code>/api/bookmarks/{id}</code> | <code>personal.write</code> | change a bookmark's label |
| <code>bundle&#95;export</code> | <code>POST</code> | <code>/api/bundle</code> | <code>settings.write</code> | stream a consistent bundle export as it is written, from the first byte |
| <code>bundle&#95;import&#95;file</code> | <code>POST</code> | <code>/api/bundle/import</code> | <code>settings.write</code> | import a streamed bundle, or preview it with dryRun |
| <code>bundle&#95;stage</code> | <code>POST</code> | <code>/api/bundle/stage</code> | <code>settings.write</code> | stage a consistent bundle export on the server, kept by its digest for a download |
| <code>bundle&#95;upload</code> | <code>POST</code> | <code>/api/bundle/upload</code> | <code>settings.write</code> | verify and keep a content-addressed bundle |
| <code>bundle&#95;verify</code> | <code>POST</code> | <code>/api/bundle/verify</code> | <code>settings.read</code> | verify a bundle without keeping it |
| <code>bundle&#95;download</code> | <code>GET</code> | <code>/api/bundles/{sha256}</code> | <code>settings.read</code> | download a staged bundle |
| <code>citekeys</code> | <code>GET</code> | <code>/api/citekeys</code> | <code>library.read</code> | every source's citekey, in byte order |
| <code>collection&#95;list</code> | <code>GET</code> | <code>/api/collections</code> | <code>library.read</code> | the registered source collections and their reachability |
| <code>collection&#95;info</code> | <code>GET</code> | <code>/api/collections/{name}</code> | <code>library.read</code> | one source collection and its capabilities |
| <code>collection&#95;audit</code> | <code>GET</code> | <code>/api/collections/{name}/audit</code> | <code>library.read</code> | audit linked Calibre records against collection metadata |
| <code>collection&#95;gaps</code> | <code>GET</code> | <code>/api/collections/{name}/gaps</code> | <code>library.read</code> | sources with originals that are not linked to Calibre |
| <code>collection&#95;import</code> | <code>POST</code> | <code>/api/collections/{name}/import</code> | <code>library.write</code> | import collection metadata and optionally queue its original for OCR, closing acquireItem when it is stored |
| <code>collection&#95;link</code> | <code>POST</code> | <code>/api/collections/{name}/link</code> | <code>library.write</code> | link a source to an existing Calibre entry |
| <code>collection&#95;push</code> | <code>POST</code> | <code>/api/collections/{name}/push</code> | <code>library.write</code> | push a source's stored original and metadata to Calibre; the CLI's own collection pushes a local file instead |
| <code>collection&#95;search</code> | <code>GET</code> | <code>/api/collections/{name}/search</code> | <code>library.read</code> | search a collection, optionally excluding linked entries |
| <code>collection&#95;set</code> | <code>POST</code> | <code>/api/collections/{name}/set</code> | <code>library.write</code> | set explicit Calibre metadata fields |
| <code>collection&#95;sync</code> | <code>POST</code> | <code>/api/collections/{name}/sync</code> | <code>library.write</code> | preview or push unlinked stored originals to Calibre |
| <code>collection&#95;update</code> | <code>POST</code> | <code>/api/collections/{name}/update</code> | <code>library.write</code> | update one linked Calibre entry from the source record |
| <code>collection&#95;update&#95;all</code> | <code>POST</code> | <code>/api/collections/{name}/update-all</code> | <code>library.write</code> | preview or apply metadata updates for linked Calibre entries |
| <code>commands</code> | <code>GET</code> | <code>/api/commands</code> | <code>instance.read</code> | the commands the command line offers: their words, inputs and requests |
| <code>config</code> | <code>GET</code> | <code>/api/config</code> | <code>instance.read</code> | what the web page is drawn with: tiles, limits, delays, the time range, the map |
| <code>config&#95;reload</code> | <code>POST</code> | <code>/api/config/reload</code> | <code>settings.write</code> | read the settings file again and switch the running server to it in place; settings only a restart applies are listed and keep their running values |
| <code>contradictions</code> | <code>GET</code> | <code>/api/contradictions</code> | <code>library.read</code> | the disagreeing edges, and the disputed sources no such edge touches |
| <code>data&#95;credits</code> | <code>GET</code> | <code>/api/data/credits</code> | <code>instance.read</code> | dataset sources, uses, licences and attribution |
| <code>data&#95;storage</code> | <code>GET</code> | <code>/api/data/storage</code> | <code>settings.read</code> | disk usage, volumes and cache details |
| <code>resolve&#95;edges</code> | <code>POST</code> | <code>/api/edges/resolve</code> | <code>library.write</code> | promote the unresolved edges whose target now names one stored source, exactly, as a former citekey or as the one citekey it begins |
| <code>events</code> | <code>GET</code> | <code>/api/events</code> | <code>catalogue.read</code> | list the events (CIDOC-CRM records with four-point time-spans), filtered by text, kind, place, period, source set, tier, area |
| <code>events&#95;candidates</code> | <code>POST</code> | <code>/api/events/candidates</code> | <code>catalogue.write</code> | compute the candidate sources of events (job events-candidates): those never checked, or all, through the event source filter |
| <code>event&#95;catalogues</code> | <code>GET</code> | <code>/api/events/catalogues</code> | <code>catalogue.read</code> | the installed and configured event catalogues and every catalogue with stored records, with licence, citation, record count, whether it is configured and plugin standing |
| <code>event&#95;corrections</code> | <code>GET</code> | <code>/api/events/corrections</code> | <code>catalogue.read</code> | the corrections made by hand over catalogue-imported events (active by default; status: active&#124;agreed&#124;conflict) |
| <code>events&#95;geo</code> | <code>GET</code> | <code>/api/events/geo</code> | <code>catalogue.read</code> | the events as map anchors (lat/lon, outline for regional ones), same filters as the list |
| <code>events&#95;import</code> | <code>POST</code> | <code>/api/events/import</code> | <code>catalogue.write</code> | import one event catalogue (a stoppable job, kind events-import): read its parts, keep what passes the years and thresholds, create or match events, keep the corrections made by hand over its records |
| <code>events&#95;leads</code> | <code>GET</code> | <code>/api/events/leads</code> | <code>catalogue.read</code> | the research leads: catalogue-tier events no source in the corpus attests, with suggested actions |
| <code>event&#95;links</code> | <code>GET</code> | <code>/api/events/links</code> | <code>catalogue.read</code> | with &#96;id&#96;: the sources that may discuss the event (scored, proposed); without &#96;id&#96;: the research leads — catalogue events no source in the corpus discusses |
| <code>events&#95;rederive</code> | <code>POST</code> | <code>/api/events/rederive</code> | <code>catalogue.write</code> | re-derive the stored catalogue events' dating from their stored records (job events-rederive; nothing is downloaded) |
| <code>event&#95;delete</code> | <code>DELETE</code> | <code>/api/events/{id}</code> | <code>catalogue.write</code> | delete one event (404 when it is not there) |
| <code>event</code> | <code>GET</code> | <code>/api/events/{id}</code> | <code>catalogue.read</code> | one event: its record, geometry, hierarchy, datings, edges, participants, catalogue refs, attesting sources, findings near it, leads and corrections |
| <code>patch&#95;event</code> | <code>PATCH</code> | <code>/api/events/{id}</code> | <code>catalogue.write</code> | change the given fields of one event (404 when it is not there): its own geometry as GeoJSON or a point as lat/lon, scale local&#124;regional&#124;auto (auto forgets the stated scale), wikidata "" clears the item; an imported event's differing fields are kept as corrections |
| <code>put&#95;event</code> | <code>PUT</code> | <code>/api/events/{id}</code> | <code>catalogue.write</code> | create or replace one event (label, kind, four-point time-span, and optionally place, parent, description, citekey, scale, geometry, datings, edges, participants); an imported event's differing fields are kept as corrections |
| <code>event&#95;links&#95;of</code> | <code>GET</code> | <code>/api/events/{id}/links</code> | <code>catalogue.read</code> | the sources that may discuss this event: findings near it in time and space, passages of their text naming it — scored and proposed, unconfirmed |
| <code>event&#95;links&#95;apply</code> | <code>POST</code> | <code>/api/events/{id}/links</code> | <code>catalogue.write</code> | apply the link decisions for one event: optionally recompute its candidates, confirm some (attesting their first passage) and reject others |
| <code>event&#95;rename</code> | <code>POST</code> | <code>/api/events/{id}/rename</code> | <code>catalogue.write</code> | give an event a new id; the old one stays an alias and every reference is rewritten |
| <code>goals&#95;export</code> | <code>GET</code> | <code>/api/export/goals</code> | <code>research.read</code> | every goal rendered as the meta file GOALS.md: the tree, the summary, the links with their titles and the approved plans; an export only, never read back |
| <code>facets</code> | <code>GET</code> | <code>/api/facets</code> | <code>library.read</code> | the values of one field, with how many of the filter's sources each leaves |
| <code>findings</code> | <code>GET</code> | <code>/api/findings</code> | <code>library.read</code> | the findings a filter selects, as map points, earliest first |
| <code>geo&#95;when</code> | <code>GET</code> | <code>/api/findings/page</code> | <code>library.read</code> | a page of the findings a filter selects, earliest first, with the total |
| <code>goals</code> | <code>GET</code> | <code>/api/goals</code> | <code>research.read</code> | the research goals, the project's research programs and topics, by slug: of one status (planned&#124;seeding&#124;compiled&#124;reviewed&#124;done) when given, a page at a time |
| <code>goal&#95;area</code> | <code>POST</code> | <code>/api/goals/areas</code> | <code>research.write</code> | a new research area in one operation: the goal (created, never replaced), and as asked its plan-goal run, its seeding manager seed:&lt;goal&gt; with the item proposing its articles, and its watcher watch:&lt;goal&gt; with these settings and an item per sweep; all of it or none of it |
| <code>goal&#95;delete</code> | <code>DELETE</code> | <code>/api/goals/{slug}</code> | <code>research.write</code> | delete a research goal; its links and old slugs go with it, its sub-goals stay |
| <code>goal</code> | <code>GET</code> | <code>/api/goals/{slug}</code> | <code>research.read</code> | one research goal's record; an old slug answers as the goal it was renamed to |
| <code>patch&#95;goal</code> | <code>PATCH</code> | <code>/api/goals/{slug}</code> | <code>research.write</code> | update specific fields of a goal without replacing the whole row; a period bound given alone replaces that bound, a run cap of 0 or less clears it |
| <code>put&#95;goal</code> | <code>PUT</code> | <code>/api/goals/{slug}</code> | <code>research.write</code> | create or replace a research goal: slug (kebab-case id), title, status (planned&#124;seeding&#124;compiled&#124;reviewed&#124;done), notes (progress), tags, regions, period, parent |
| <code>goal&#95;unlink</code> | <code>DELETE</code> | <code>/api/goals/{slug}/links</code> | <code>research.write</code> | remove one link of a research goal |
| <code>goal&#95;links</code> | <code>POST</code> | <code>/api/goals/{slug}/links</code> | <code>research.write</code> | link a research goal to what it is about: a source (citekey), an article (slug), a literature search query (what the goal's acquisition sweep searches for) or a queue item (id); a link already there keeps its note unless a new one is given |
| <code>goal&#95;rename</code> | <code>POST</code> | <code>/api/goals/{slug}/rename</code> | <code>research.write</code> | give a goal a new slug — sub-goals, links and schedules follow; the old slug stays an alias: every read and write that names it goes to the goal under its new slug |
| <code>goal&#95;unschedule</code> | <code>DELETE</code> | <code>/api/goals/{slug}/schedules/{sweep}</code> | <code>research.write</code> | remove a goal's acquisition or currency schedule; its open item is cancelled |
| <code>goal&#95;schedule</code> | <code>PUT</code> | <code>/api/goals/{slug}/schedules/{sweep}</code> | <code>research.write</code> | set a goal's acquisition or currency schedule: a sweep of its watcher watch:&lt;goal&gt;, created paused, its one cron (UTC, checked against the least interval) shared by both sweeps; enabled false takes the sweep out |
| <code>goal&#95;view</code> | <code>GET</code> | <code>/api/goals/{slug}/view</code> | <code>research.read</code> | one research goal with its sub-goals, its links (sources, articles, queries, queue items) with what each names, its run cap and its approved plan |
| <code>graph</code> | <code>GET</code> | <code>/api/graph/{citekey}</code> | <code>library.read</code> | the sources around one, as nodes and links, to a depth |
| <code>health</code> | <code>GET</code> | <code>/api/health</code> | <code>instance.read</code> | whether the server and its database answer, and the schema version |
| <code>ingest&#95;upload</code> | <code>POST</code> | <code>/api/ingest</code> | <code>library.write</code> | store a local PDF or EPUB as a source's original and queue its OCR; title, author, year, doi and provenance describe the source it becomes |
| <code>ingest</code> | <code>POST</code> | <code>/api/ingest/local</code> | <code>library.write</code> | queue the OCR of a document the server reads from its corpus folder, or of one sent in the call as base64 |
| <code>init</code> | <code>POST</code> | <code>/api/init</code> | <code>catalogue.write</code> | import the bundled gazetteer and period presets, optionally also fetching the network sources |
| <code>bundle&#95;instance</code> | <code>GET</code> | <code>/api/instance</code> | <code>settings.read</code> | read the instance identity and label |
| <code>bundle&#95;instance&#95;label</code> | <code>PUT</code> | <code>/api/instance</code> | <code>settings.write</code> | set or clear the instance label with a comparison |
| <code>jobs</code> | <code>GET</code> | <code>/api/jobs</code> | <code>settings.read</code> | the background jobs, newest first, by kind, status, time and subject, a page at a time |
| <code>job</code> | <code>GET</code> | <code>/api/jobs/{id}</code> | <code>settings.read</code> | one background job: its kind, status, progress and problems |
| <code>job&#95;cancel</code> | <code>POST</code> | <code>/api/jobs/{id}/cancel</code> | <code>settings.write</code> | cancel a stoppable background job |
| <code>job&#95;pause</code> | <code>POST</code> | <code>/api/jobs/{id}/pause</code> | <code>settings.write</code> | request a cooperative pause of a stoppable background job |
| <code>job&#95;resume</code> | <code>POST</code> | <code>/api/jobs/{id}/resume</code> | <code>settings.write</code> | resume a background job paused by this server |
| <code>lint&#95;report</code> | <code>GET</code> | <code>/api/lint</code> | <code>settings.read</code> | health-check the corpus: every owner's lint rules, or the named ones, each with its true count and the first items |
| <code>lint&#95;fix</code> | <code>POST</code> | <code>/api/lint/fix</code> | <code>lint.fix</code> | apply the repairs that are safe without a person: the ones every call runs, and those of the named rules; remaining &gt; 0 means call again |
| <code>lint&#95;text</code> | <code>POST</code> | <code>/api/lint/text</code> | <code>research.read</code> | check unsaved Markdown as an article's body, a summary or a source's notes; fix returns the repaired text |
| <code>lint</code> | <code>POST</code> | <code>/api/lint/tool</code> | <code>settings.read</code> | health-check the corpus by rule (rules; none runs every rule), or one article (a slug) or source (a citekey) for formatting problems; fix applies the safe repairs first |
| <code>log</code> | <code>GET</code> | <code>/api/log</code> | <code>settings.read</code> | the structured log, newest first: requests, provider calls, problems and database writes |
| <code>maintenance&#95;status</code> | <code>GET</code> | <code>/api/maintenance/status</code> | <code>settings.read</code> | inspect the current exclusive maintenance operation |
| <code>vacuum</code> | <code>POST</code> | <code>/api/maintenance/vacuum</code> | <code>settings.write</code> | vacuum registered database tables in a background job |
| <code>media</code> | <code>GET</code> | <code>/api/media</code> | <code>media.read</code> | list stored pictures in retrieval order |
| <code>media&#95;geo</code> | <code>GET</code> | <code>/api/media-geo</code> | <code>media.read</code> | read located pictures in a signed-year window |
| <code>media&#95;covers</code> | <code>POST</code> | <code>/api/media/covers</code> | <code>media.write</code> | preview source covers and illustrations or apply one source; bulk applies require a job |
| <code>media&#95;covers&#95;job</code> | <code>POST</code> | <code>/api/media/covers/job</code> | <code>media.write</code> | start a source covers and illustrations job |
| <code>media&#95;facets</code> | <code>GET</code> | <code>/api/media/facets</code> | <code>media.read</code> | count stored picture providers and licenses |
| <code>media&#95;fill&#95;licences</code> | <code>POST</code> | <code>/api/media/fill-licences</code> | <code>media.write</code> | fill blank source figure licences from nonblank source rights; preview unless apply is true |
| <code>media&#95;import</code> | <code>POST</code> | <code>/api/media/import</code> | <code>media.write</code> | preview an import or apply one place or event; bulk applies require a job |
| <code>media&#95;import&#95;job</code> | <code>POST</code> | <code>/api/media/import/job</code> | <code>media.write</code> | start a media import job; dry runs answer synchronously through media&#95;import |
| <code>media&#95;providers</code> | <code>GET</code> | <code>/api/media/providers</code> | <code>media.read</code> | list registered media collections and their host licence policies, and every collection with stored checks whose plugin is not installed |
| <code>media&#95;put&#95;cover</code> | <code>PUT</code> | <code>/api/media/sources/{citekey}/cover</code> | <code>media.write</code> | upload a local Calibre cover and select it for an existing source |
| <code>get&#95;media</code> | <code>GET</code> | <code>/api/media/{uid}</code> | <code>media.read</code> | read one stored picture and its display targets |
| <code>merge&#95;apply</code> | <code>POST</code> | <code>/api/merge/apply</code> | <code>settings.write</code> | apply the expected merge plan after a backup; refuse stale plans or unresolved questions; one apply runs at a time |
| <code>merge&#95;apply&#95;status</code> | <code>GET</code> | <code>/api/merge/apply/{job}</code> | <code>settings.read</code> | follow a merge apply job, including interruption and failure |
| <code>bundle&#95;import</code> | <code>POST</code> | <code>/api/merge/import</code> | <code>settings.write</code> | import a kept bundle or a base64 archive; dryRun leaves owner rows, originals and history unchanged |
| <code>merge&#95;plan</code> | <code>POST</code> | <code>/api/merge/plan</code> | <code>settings.read</code> | plan a kept bundle without writing |
| <code>merge&#95;resolutions</code> | <code>POST</code> | <code>/api/merge/resolutions</code> | <code>settings.read</code> | parse a YAML resolution file |
| <code>merge&#95;session</code> | <code>GET</code> | <code>/api/merge/sessions/{bundle}</code> | <code>settings.read</code> | read a bundle's saved resolutions |
| <code>merge&#95;session&#95;put</code> | <code>PUT</code> | <code>/api/merge/sessions/{bundle}</code> | <code>settings.write</code> | save resolutions if the session revision still matches |
| <code>merge&#95;list</code> | <code>GET</code> | <code>/api/merges</code> | <code>settings.read</code> | list merge history, newest first |
| <code>merge&#95;ledger</code> | <code>GET</code> | <code>/api/merges/ledger</code> | <code>settings.read</code> | read the merge ledger by UID, source key or merge |
| <code>merges</code> | <code>GET</code> | <code>/api/merges/read</code> | <code>settings.read</code> | read merge histories by action: list, show or ledger |
| <code>merge&#95;show</code> | <code>GET</code> | <code>/api/merges/{id}</code> | <code>settings.read</code> | show a merge by unique id prefix |
| <code>mirror&#95;index</code> | <code>GET</code> | <code>/api/mirror</code> | <code>settings.read</code> | every note file of the Markdown mirror with its owner and record, and the files of known old names a full export removes; only restricts the files and prunes nothing |
| <code>mirror&#95;note</code> | <code>GET</code> | <code>/api/mirror/{name}/{record}</code> | <code>settings.read</code> | one mirror file's Markdown note, rendered by the record's owner |
| <code>neighbors</code> | <code>GET</code> | <code>/api/neighbors/{citekey}</code> | <code>library.read</code> | the sources, articles and names a source cites or is cited by |
| <code>notes</code> | <code>GET</code> | <code>/api/notes</code> | <code>personal.read</code> | the person's notes, the latest edited first |
| <code>note&#95;add</code> | <code>POST</code> | <code>/api/notes</code> | <code>personal.write</code> | write a note on an item or a place on the map |
| <code>note&#95;remove</code> | <code>DELETE</code> | <code>/api/notes/{id}</code> | <code>personal.write</code> | remove a note; it is answered as it was |
| <code>note</code> | <code>GET</code> | <code>/api/notes/{id}</code> | <code>personal.read</code> | one of the person's notes |
| <code>note&#95;edit</code> | <code>PATCH</code> | <code>/api/notes/{id}</code> | <code>personal.write</code> | replace a note's text; refused if it changed since ifUpdatedAt |
| <code>periods</code> | <code>GET</code> | <code>/api/periods</code> | <code>catalogue.read</code> | named periods (PeriodO definitions), searched by label, region or time span |
| <code>periods&#95;fetch</code> | <code>POST</code> | <code>/api/periods/fetch</code> | <code>catalogue.write</code> | download PeriodO and import collections, each under one node; re-runnable and idempotent |
| <code>periods&#95;import</code> | <code>POST</code> | <code>/api/periods/import</code> | <code>catalogue.write</code> | upsert a PeriodO dataset of your own (a dump or a subset); its periods are this collection's |
| <code>periods&#95;seed</code> | <code>POST</code> | <code>/api/periods/seed</code> | <code>catalogue.write</code> | import the period presets bundled with the server (a curated PeriodO subset); idempotent |
| <code>period</code> | <code>GET</code> | <code>/api/periods/{id}</code> | <code>catalogue.read</code> | one period: its span, authority, what it is part of and its divisions |
| <code>places</code> | <code>GET</code> | <code>/api/places</code> | <code>catalogue.read</code> | search the gazetteer by label or name, optionally read at a year (asOf) |
| <code>add&#95;place</code> | <code>POST</code> | <code>/api/places</code> | <code>catalogue.write</code> | add a point place of this collection's own (never touched by a re-seed); --source says where the point comes from |
| <code>places&#95;build&#95;hierarchy</code> | <code>POST</code> | <code>/api/places/build-hierarchy</code> | <code>catalogue.write</code> | compute parent-child edges from spatial containment, as a job (kind places-hierarchy) |
| <code>places&#95;fetch</code> | <code>POST</code> | <code>/api/places/fetch</code> | <code>catalogue.write</code> | download an external gazetteer source's extract and load it (job kind places-fetch); with dryRun, report what it would load and keep nothing |
| <code>places&#95;geo</code> | <code>GET</code> | <code>/api/places/geo</code> | <code>catalogue.read</code> | the gazetteer as GeoJSON features, optionally clipped to a time window |
| <code>places&#95;import</code> | <code>POST</code> | <code>/api/places/import</code> | <code>catalogue.write</code> | upsert a Linked Places / GeoJSON document into the gazetteer |
| <code>places&#95;load</code> | <code>POST</code> | <code>/api/places/load</code> | <code>catalogue.write</code> | load one external gazetteer source (geonames, wikidata, tgn, lpf) as a job; a dry run unless apply is set |
| <code>place&#95;names</code> | <code>GET</code> | <code>/api/places/names</code> | <code>catalogue.read</code> | the names added by hand to the gazetteer, all of them or one place's |
| <code>place&#95;overrides</code> | <code>GET</code> | <code>/api/places/overrides</code> | <code>catalogue.read</code> | the kind, period or point set by hand over the gazetteer, all of them or one place's |
| <code>places&#95;rebuild</code> | <code>POST</code> | <code>/api/places/rebuild</code> | <code>catalogue.write</code> | re-materialise which findings fall in which places |
| <code>places&#95;sources</code> | <code>GET</code> | <code>/api/places/sources</code> | <code>catalogue.read</code> | the external gazetteer sources: the pinned extracts, the drop folder, what was imported |
| <code>place</code> | <code>GET</code> | <code>/api/places/{id}</code> | <code>catalogue.read</code> | one place: its record, hierarchy, footprints, links and what the corpus holds for it |
| <code>place&#95;children</code> | <code>GET</code> | <code>/api/places/{id}/children</code> | <code>catalogue.read</code> | the places directly under one place in the hierarchy |
| <code>place&#95;footprints</code> | <code>GET</code> | <code>/api/places/{id}/footprints</code> | <code>catalogue.read</code> | the dated footprints (Pleiades locations) of one place |
| <code>place&#95;links</code> | <code>GET</code> | <code>/api/places/{id}/links</code> | <code>catalogue.read</code> | the external links (Wikidata, Pleiades, …) of one place |
| <code>place&#95;merge</code> | <code>POST</code> | <code>/api/places/{id}/merge</code> | <code>catalogue.write</code> | merge a place into the one it is the same as — findings, links, children and references move; its id resolves there, and no re-seed brings it back |
| <code>place&#95;name&#95;add</code> | <code>POST</code> | <code>/api/places/{id}/names</code> | <code>catalogue.write</code> | give a place a further name added by hand (kept by every re-seed); an imported name becomes hand-added, not removed |
| <code>place&#95;name&#95;remove</code> | <code>POST</code> | <code>/api/places/{id}/names/remove</code> | <code>catalogue.write</code> | remove a name added by hand (a name the seed or an import gives is refused) |
| <code>place&#95;override</code> | <code>POST</code> | <code>/api/places/{id}/override</code> | <code>catalogue.write</code> | set what a place IS over what its source says — kind, period and/or point; kept by every re-seed, its findings matched again |
| <code>place&#95;remove</code> | <code>POST</code> | <code>/api/places/{id}/remove</code> | <code>catalogue.write</code> | remove a place nothing refers to (refused while an event, attestation, child, hand-added name or a finding with no other place does); no re-seed brings it back |
| <code>place&#95;rename</code> | <code>POST</code> | <code>/api/places/{id}/rename</code> | <code>catalogue.write</code> | give a place a new id; the old one stays an alias and every reference is rewritten |
| <code>place&#95;tree</code> | <code>GET</code> | <code>/api/places/{id}/tree</code> | <code>catalogue.read</code> | one place and its descendants as an indented tree, up to depth levels |
| <code>plugins</code> | <code>GET</code> | <code>/api/plugins</code> | <code>settings.read</code> | the plugins, the kinds they registered in this generation and the plugin set linked in |
| <code>log&#95;problem</code> | <code>GET</code> | <code>/api/problems/{id}</code> | <code>settings.read</code> | every step of the trace a problem was raised in, oldest first |
| <code>query</code> | <code>POST</code> | <code>/api/query</code> | <code>library.read</code> | the rows one read-only SQL statement answers |
| <code>acquire&#95;list</code> | <code>GET</code> | <code>/api/queue/acquire</code> | <code>library.read</code> | the acquisition list, with its stored checks; paged as the log is when limit or before is given: the newest items first, older ones with before set to the answer's older |
| <code>acquire&#95;add</code> | <code>POST</code> | <code>/api/queue/acquire</code> | <code>library.write</code> | add an item to the acquisition list |
| <code>acquire&#95;recheck</code> | <code>POST</code> | <code>/api/queue/acquire/recheck</code> | <code>library.write</code> | recheck acquisition items through the legal chain, or preview the pass without writing |
| <code>queue&#95;delete</code> | <code>DELETE</code> | <code>/api/queue/items/{id}</code> | <code>research.write</code> | remove an item of any list; the answer is the item as it was |
| <code>queue&#95;patch</code> | <code>PATCH</code> | <code>/api/queue/items/{id}</code> | <code>research.write</code> | change an item of any list: status (open&#124;done&#124;note; done keeps the first completion time), text, topic, reason, goal (an empty one clears it), closedBy (the run that closed it), actor (person&#124;agents) |
| <code>queue&#95;list</code> | <code>GET</code> | <code>/api/queue/{list}</code> | <code>research.read</code> | a bookkeeping list (tasks or log; the acquisition list is acquire&#95;list): its open items, or every item with all=true; with goal, the items serving that research goal (its own or linked from it); with job, the items that agent run or background job wrote or ticked off; each item with its goals. The log is paged, and the tasks list too when limit or before is given: its newest entries, older ones with before set to the answer's older |
| <code>queue&#95;add</code> | <code>POST</code> | <code>/api/queue/{list}</code> | <code>research.write</code> | add an item to the tasks or log list (the acquisition list is acquire&#95;add) under an optional topic; a log item given no topic joins today's entry (the UTC date); an item no caller names is the person's |
| <code>queue&#95;export</code> | <code>GET</code> | <code>/api/queue/{list}/export</code> | <code>research.read</code> | the work list rendered as its meta file (ACQUIRE.md, TASKS.md or LOG.md), its notes as the file's prose |
| <code>queue&#95;import</code> | <code>POST</code> | <code>/api/queue/{list}/import</code> | <code>research.write</code> | read a work list's meta file back: its items and prose blocks replace the list, or are added to it when replace is false |
| <code>reading</code> | <code>GET</code> | <code>/api/reading</code> | <code>personal.read</code> | what the person has read or opened, the latest first |
| <code>reading&#95;set</code> | <code>PUT</code> | <code>/api/reading</code> | <code>personal.write</code> | mark a source or an article read or unread |
| <code>reading&#95;opened</code> | <code>POST</code> | <code>/api/reading/opened</code> | <code>personal.write</code> | record that a source or an article was opened |
| <code>reading&#95;unread</code> | <code>GET</code> | <code>/api/reading/unread</code> | <code>personal.read</code> | the sources or articles the person has not read, by title |
| <code>reindex</code> | <code>POST</code> | <code>/api/reindex</code> | <code>settings.write</code> | rebuild a bounded, resumable slice of source search chunks |
| <code>research&#95;state</code> | <code>GET</code> | <code>/api/research/state</code> | <code>library.read</code> | The research state: every open item and who acts next. Waiting for the owner, grouped by what to do (decide, download in the browser, borrow, buy or borrow, add an identifier, look at a stuck provider, resume a paused run, do a task); what the agents will handle, grouped by when (now, today, later). Filters: who (owner &#124; agents), goal (a goal's slug), kind (decision &#124; acquisition &#124; task &#124; run) |
| <code>acquire&#95;why</code> | <code>GET</code> | <code>/api/research/state/acquisitions/{id}</code> | <code>library.read</code> | Why one acquisition-list item is where it is: its verdict and its kept attempts |
| <code>resolve</code> | <code>GET</code> | <code>/api/resolve/{id}</code> | <code>research.read</code> | what an identifier names: a source first, else an article, else nothing |
| <code>restore</code> | <code>POST</code> | <code>/api/restore</code> | <code>settings.write</code> | restore a confined database backup after draining workers |
| <code>schema</code> | <code>GET</code> | <code>/api/schema/tables</code> | <code>library.read</code> | the tables and views a query may read, with their columns |
| <code>quick&#95;search</code> | <code>GET</code> | <code>/api/search</code> | <code>library.read</code> | the sources a text query finds, without the reasons, for the search box |
| <code>seed&#95;notes</code> | <code>POST</code> | <code>/api/seed</code> | <code>library.write</code> | import every source note of a folder inside the server's corpus folder (the whole corpus when dir is absent), with the figures beside each note; a note older than its stored source is skipped unless force |
| <code>server&#95;restart</code> | <code>POST</code> | <code>/api/server/restart</code> | <code>settings.write</code> | restart a server that runs under its service, for the settings only a restart applies |
| <code>session</code> | <code>GET</code> | <code>/api/session</code> | <code>instance.read</code> | who the request acts as and which permissions it holds |
| <code>settings</code> | <code>GET</code> | <code>/api/settings</code> | <code>settings.read</code> | every setting with its default, its value in the file and its effective value |
| <code>settings&#95;write</code> | <code>POST</code> | <code>/api/settings</code> | <code>settings.write</code> | change settings in the settings file, keeping everything else written in it |
| <code>site&#95;types&#95;refine</code> | <code>POST</code> | <code>/api/site-types/refine</code> | <code>catalogue.write</code> | refine the type (settlement, fortification, burial…) of the Wikidata sites on the map from their items |
| <code>source&#95;aliases</code> | <code>GET</code> | <code>/api/source-aliases</code> | <code>library.read</code> | the former citekeys and the sources they name now |
| <code>search</code> | <code>GET</code> | <code>/api/sources</code> | <code>library.read</code> | the sources a filter selects, with the findings that matched and why |
| <code>import&#95;source</code> | <code>POST</code> | <code>/api/sources/import</code> | <code>library.write</code> | write a source from its Markdown note: the YAML front matter, the notes after it and the links in it; skipped when the stored source changed after mtime, unless force |
| <code>source</code> | <code>GET</code> | <code>/api/sources/{citekey}</code> | <code>library.read</code> | one source with its findings, by citekey or a former citekey |
| <code>patch&#95;source</code> | <code>PATCH</code> | <code>/api/sources/{citekey}</code> | <code>library.write</code> | change only the named parts of a source |
| <code>put&#95;source</code> | <code>PUT</code> | <code>/api/sources/{citekey}</code> | <code>library.write</code> | create a source, or replace the whole of one, under a citekey |
| <code>source&#95;articles</code> | <code>GET</code> | <code>/api/sources/{citekey}/articles</code> | <code>research.read</code> | the articles that cite a source, by title; an unknown citekey is not found |
| <code>assets</code> | <code>GET</code> | <code>/api/sources/{citekey}/assets</code> | <code>media.read</code> | list a source's figure files; an unknown source has no figures |
| <code>put&#95;assets</code> | <code>POST</code> | <code>/api/sources/{citekey}/assets</code> | <code>media.write</code> | add figures to an existing source as one batch |
| <code>patch&#95;asset</code> | <code>PATCH</code> | <code>/api/sources/{citekey}/assets/{name}</code> | <code>media.write</code> | update figure metadata at its current revision |
| <code>get&#95;asset</code> | <code>GET</code> | <code>/api/sources/{citekey}/assets/{name}/detail</code> | <code>media.read</code> | read a source figure's metadata and revision |
| <code>delete&#95;source</code> | <code>POST</code> | <code>/api/sources/{citekey}/delete</code> | <code>library.write</code> | delete a source with its findings, edges and chunks: a dry run unless apply is true; refused while another area's rows refer to it |
| <code>export&#95;source</code> | <code>GET</code> | <code>/api/sources/{citekey}/export</code> | <code>library.read</code> | one source as its Markdown note: YAML front matter and the notes |
| <code>lint&#95;source</code> | <code>GET</code> | <code>/api/sources/{citekey}/lint</code> | <code>library.read</code> | formatting problems in a source's summary and notes |
| <code>fix&#95;source&#95;format</code> | <code>POST</code> | <code>/api/sources/{citekey}/lint/fix</code> | <code>library.write</code> | apply wording-safe formatting repairs to a source's summary and notes |
| <code>get&#95;original</code> | <code>GET</code> | <code>/api/sources/{citekey}/original</code> | <code>library.read</code> | download a source's stored original |
| <code>passages</code> | <code>GET</code> | <code>/api/sources/{citekey}/passages</code> | <code>library.read</code> | find text inside one source's body: the passages around each match |
| <code>rename&#95;source</code> | <code>POST</code> | <code>/api/sources/{citekey}/rename</code> | <code>library.write</code> | give a source a new citekey; the old one stays its alias |
| <code>reocr&#95;source</code> | <code>POST</code> | <code>/api/sources/{citekey}/reocr</code> | <code>library.write</code> | queue OCR of a stored original; quality runs the slow, accurate OCR |
| <code>get&#95;source</code> | <code>GET</code> | <code>/api/sources/{citekey}/view</code> | <code>library.read</code> | one source as Markdown: its record, one section, or a slice of its body |
| <code>map&#95;tile</code> | <code>GET</code> | <code>/api/tiles/{layer}/{z}/{x}/{y}</code> | <code>catalogue.read</code> | a vector tile of catalogue sites or events |
| <code>ui&#95;counters</code> | <code>GET</code> | <code>/api/ui/counters</code> | <code>personal.read</code> | the header's board badges: for each board its count (tasks, approvals, acquire), when it last changed, when the person last opened it and whether it changed since |
| <code>mark&#95;seen</code> | <code>POST</code> | <code>/api/ui/seen/{board}</code> | <code>personal.write</code> | mark a board's window read at a time, now if none; a mark only moves forward |
| <code>version</code> | <code>GET</code> | <code>/api/version</code> | <code>instance.read</code> | the server's name and version |
| <code>iiif&#95;info</code> | <code>GET</code> | <code>/iiif/{citekey}/{name}/info.json</code> | <code>media.read</code> | read IIIF Image API 3 information for a source figure |
| <code>iiif&#95;image</code> | <code>GET</code> | <code>/iiif/{citekey}/{name}/{region}/{size}/{rotation}/{filename}</code> | <code>media.read</code> | crop and resize a source figure through IIIF |
| <code>media&#95;file</code> | <code>GET</code> | <code>/media/{uid}/file</code> | <code>media.read</code> | download original picture bytes |
| <code>media&#95;thumbnail</code> | <code>GET</code> | <code>/media/{uid}/thumb</code> | <code>media.read</code> | download a stored thumbnail or its figure fallback |
| <code>asset&#95;file</code> | <code>GET</code> | <code>/source/{citekey}/assets/{name}</code> | <code>media.read</code> | download original source figure bytes |

### Surface exclusions

Every declared operation is offered on this surface.

<!-- END API INDEX -->
