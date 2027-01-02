# MCP tools

!!! note "Generated tables"
    The tool, exclusion and role tables under [Registry tools](#registry-tools) are generated from the
    server's registries (`just reference-docs`; `ReferencePagesSuite` fails when they are stale). The prose
    around them is written by hand. Your server's `tools/list` is authoritative; no fixed tool count applies.

On `next`, `start_run` and `run_status` retain their names and use the shared durable-run HTTP controller.
Both take their typed request inside `body`. `start_run` requires `research.write` and takes `pipeline`, `target`,
optional `params` (a JSON document as text), `dryRun`, `model`, `budgetUsd`, `budgetTokens`, `acquireItem`, `goal`,
`parent`, `createdBy` and `via`. It returns the queued id immediately, before the program runs. Only registered
programs are admitted, under the server's current agents lease. The caller's authorization principal is stored
independently of attribution. Unknown keys and negative budgets are refused without admitting a run.

`start_run` also takes optional `fix`, `rounds`, `title`, `kind`, `query`, `topics`, `tags` and
`modelFor: [{role,model}]` inside `body`. These replace their counterparts in `params`, retaining other
fields. Text is trimmed, kind and role names are lowercased, and topic/tag arrays drop blanks and duplicates.
Each model may contain an ordered `>` chain. Duplicate normalized roles refuse before admission; role
overrides precede the run-wide model and the live saved/default chain. Both parameter documents must fit
the configured limits, as on REST and the CLI.

`run_status` requires `research.read`. Its body has `id?`, `compare: []`, `status?`, `pipeline?`, `goal?` and `filter?`.
The list's `status` accepts comma-separated alternatives and refuses an unknown state.
`filter` accepts the REST list's fields, with arrays for status, pipeline, manager, model, provider and origin;
for example `{"body":{"compare":[],"filter":{"status":["paused"],"since":"7d","limit":20}}}`.
The short status, pipeline and goal fields override their counterparts in `filter` when present. Lists include
total/state/facet counts and an older cursor, with the same bounds and UTC time parsing as REST.
Model and provider filters use configured run and step references. A step's `actualModel` keeps the name reported
by its provider and remains separate from those filters and facets.
With `id` it shows one run and all attempts and ordered traces; with two or more distinct `compare` ids it compares
runs of one pipeline on one target; otherwise it lists newest runs. It prints Markdown, including usage, costs,
warnings and stored error entries. Refusals set MCP's error flag, and the ordinary MCP result limit applies.
`run_counts` (`research.read`, REST `GET /api/agents/run-counts`) takes optional `status` values and answers the
total and the count per state without reading the runs; with no status it counts every state.
Pause, resume and cancel are available through the REST and CLI run controls, as in master.
The MCP catalogue lists `start_run`, then `run_status`, after the agent-state tools and before `agent_models`.
Both remain listed when execution is disabled; `start_run` then explains that the server does not hold the agents lease.

Approvals expose `list_approvals` with `state`, `kind`, `subject`, `goal`, `decidedBy`, `limit`, `before` and `upTo`;
`approval_digest` has no arguments. Both require research-read. `decide_approval` takes `id`, `decision`
(`approve` or `reject`) and `body: {note?}`; `decide_approvals` takes the bulk request under `body`.
Both require research-write and also check the owner's permission before applying an effect. They share the
[REST approval controller and decision semantics](rest-api.md). Agent run tokens cannot authorize these writes.
Decision schemas enumerate `approve` and `reject`; list states enumerate their accepted vocabulary, and limits
are positive. Markdown includes the decision bucket and any decide-by instant. A blocking run recovers its durable
decision after a restart or missed wake-up, and cancellation closes its open step approvals atomically.

S9 declares `merge_apply` with its request under `body` and `merge_apply_status` with `job`.
Apply uses the expected `planHash`, kept `bundle` and planning resolution selections; it requires
`settings.write` and `settings.read`. Status requires `settings.read`. The MCP addition is proposed
in migration §6. This draft is blocked in server composition and is not runnable yet; see
[the S9 evidence](https://github.com/histmersion/histmersion/blob/next/rewrite/m8/acceptance.md#60-s9-empty-capture-repair-and-apply-validation-2026-12-16).

On `next`, `bundle_import` calls the coordinated bundle import operation. Pass `body` with exactly one
of `bundle` (a kept SHA-256) or `archive` (base64 bytes). Optional `dryRun: true` previews without writing
owner rows, originals or history. Resolution selections use `resolutions`, `resolutionFile`, `resolve`
and `editions`, as on REST. The tool requires `settings.read` and `settings.write`.

On `next`, `media_covers` and `media_covers_job` project the same source pictures operations as HTTP.
Both take their request in `body` and require `media.write`, including previews. The run defaults to
`dryRun: true`; an apply names one `citekey`. The job requires `dryRun: false` and returns the queued job.
Its work retains the caller's MCP provenance and uses the same worker and stop controls as HTTP.

On `next`, the server offers `media_providers`, `media_import` and `media_import_job`.
They share the HTTP import operations and Markdown reports. `media_providers` requires `media.read`;
both import tools require `media.write` and take the HTTP request fields inside `body`. A preview writes
nothing, while a job call acknowledges its queued job. Bulk synchronous applies and dry-run jobs are refused.

On `next`, `asset_links` is a read operation requiring `media.read`, with optional `citekey`, `asset`,
`targetType` and `targetId`. `create_asset_link` requires `media.write` and a `body` containing the REST create
fields (`citekey`, `assetName`, `relation`, `targetType`, `targetId`, optional `xywh` and `notes`). An identical
create retains the existing id and creator. `delete_asset_link` requires `media.write` and `id`; a missing id
is refused. These tools retain link-list and link-detail Markdown. MCP-created links record the MCP surface.
The legacy combined `asset_links` create form is split into the explicit read and write tools on `next`.

On `next`, `media`, `get_media`, `media_facets` and `media_geo` require `media.read` and share the
picture REST reads. They return Markdown; their declared arguments carry the same filters and year
types as HTTP. Binary file and thumbnail downloads use the HTTP URLs in picture records.

`get_asset` reads source figure metadata with `citekey` and `name` and requires `media.read`.

On `next`, master's one `goals` tool is three reads requiring `research.read`: `goals` lists
(`status`, `limit`, `offset`), `goal` shows one goal's record and `goal_view` one goal with its
sub-goals, links, run cap and approved plan (`slug`). `put_goal` and `patch_goal` take `slug` and the
REST body under `body`; `goal_links` adds a link (`slug`, `body: {kind, ref, note?}`) and answers the
link, and `goal_unlink` (`slug`, `kind`, `ref`) removes one. The writes require `research.write`. A goal
is deleted or renamed with the REST API or the CLI only.

On `next`, master's one `queue` tool is four: `queue_list` (`list` tasks or log, `all`, `goal`, `job`;
the log is paged with `limit` and `before`)
requires `research.read`; `queue_add` (`list` and `body: {text, topic?, status?, reason?, createdAt?,
goal?, job?, createdBy?, via?}`), `queue_patch` (`id` and `body: {status?, text?, topic?, reason?,
goal?, closedBy?, actor?}`, an item of any list) and `queue_delete` (`id`) require `research.write`. An
addition that names no `createdBy` is the person's, `manual` over MCP. Master's `agent_state` tool is
`agent_state_list`, `agent_state` (`key`) and `put_agent_state` (`key`, `body: {value}`, a JSON document
as text); `delete_agent_state` (`key`) deletes one. They read with `research.read` and write with
`research.write`.
`assets` takes `citekey` and lists the source's file metadata and binary URLs with `media.read`.
An unknown source returns an empty file table, matching the REST list operation.
`patch_asset` requires `media.write`, the same two path arguments and a `body` containing the current
`revision` plus supplied metadata. Omission retains a field and null clears it. An inverted period and
a stale revision leave the figure unchanged. Uploads and binary downloads use HTTP.

On `next`, `vacuum` takes `body: {analyze?, tables?}` and requires `settings.write`. It returns a
background job; inspect it with `job`. `maintenance_status` requires `settings.read` and reports
the current exclusive operation. Restore and reindex are available through REST and the CLI.

`event_catalogues` lists the registered event catalogues and every catalogue with stored records, with their
titles, licences, citations, home pages, record counts and plugin standing.
It requires `catalogue.read` and uses the same operation as `GET /api/events/catalogues` and
`histmersion events catalogues`.

On `next`, acquisition reads are `acquire_list`, `candidates`,
`candidate_watches`, `research_state` and `acquire_why` (`id`). They require
`library.read`. `research_state` combines open approvals, acquisitions, tasks and
paused runs, with optional `kind`, `goal` and `who` filters. `acquire_why` names each fetcher that answered
with its plugin's standing: `unpaywall (oa-unpaywall)` when installed, `pmc-text (pmc, not loaded)` for a
built-in plugin that is switched off, `doab (not installed)` for a plugin that is no longer installed; the
answers of a removed plugin are kept and shown, never hidden (JSON: `standing`). Writes require
`library.write`: `acquire_add`, `acquire_recheck`, `candidates_mark` and `candidates_sweep`. An
acquisition item is changed or removed with `queue_patch` and `queue_delete`, which need
`library.write` for it.
JSON write requests are under `body`; for example,
`candidates_sweep` takes `{"body":{"goal":"my-goal","dryRun":true}}`.
Rechecks always use the legal fetch chain. A dry recheck asks no upstream; a dry
candidate sweep reads upstreams and stores neither candidates nor watch watermarks.

On `next`, `put_source` and `patch_source` accept the optional Boolean `strict`
(default `false`). With `strict: true`, errors in supplied summary and notes refuse
the whole write; warnings are accepted and the stored scan is excluded. Successful
writes report formatting issues in their Markdown answer. The separate source lint
and repair operations are available on REST and CLI, matching the source endpoints'
scope in PR #418.

On `next`, `search`, `geo_when`, `facets`, `histogram`, `query` and `schema` require
`library.read` and share the REST implementation. Search filters use `q`, `tag`,
`author`, `place` and `topic`; list filters are arrays. `search` accepts `verbose: false`
for a brief listing. Use `histogram` with `by` for grouped counts, and `facets` with
`field` for the values still available under a filter. `query` takes
`body: {"sql":"SELECT …"}`; `schema` lists its readable relations. The acquisition
tools documented below retain their own operations and permissions.

The MCP endpoint is `<public-url>/mcp` (by default `http://localhost:8000/mcp`). How to connect an
assistant: [Using your AI assistant](../ai-assistant.md). Every tool runs the same handler as the
matching REST endpoint and CLI command, and returns Markdown.

On the `next` server, `data_credits` takes no arguments and returns a table of dataset
sources, uses, linked licences and attribution. It requires instance-read permission and
uses the same configured records as `GET /api/data/credits` and `histmersion data credits`.

On the `next` server, `lint` takes `rules`, `fix`, `article` and `source`. With neither
subject it answers the corpus report of `GET /api/lint` as Markdown, with the same
permissions, order and refusals; `fix: true` first applies the safe repairs of
`POST /api/lint/fix` (and needs their write permissions) and lists them as `fixed:` lines.
`article` (a slug) or `source` (a citekey) checks that one record's formatting, and with
`fix: true` applies its wording-safe repairs, as `article lint` and `lint source` do. The
`text` subject (Markdown not stored yet) is not offered yet. The tool answers through
`POST /api/lint/tool`, whose query takes the same four arguments.

On the `next` server, `data_storage` takes no arguments and requires settings-read permission.
It reports the configured basemap directory's size, file count, unfinished downloads,
demanded-tile caches, volume space and shrink advice. A partial size is a lower bound;
measurement problems appear in the report. It shares the implementation of
`GET /api/data/storage` and `histmersion data storage`.

Claude Code reaches the tools through `.mcp.json` (`type: http`, `<public-url>/mcp`), which sends the
assistant key `mcp.key` as `Authorization: Bearer <key>`. In a checkout, `just mcp-json` writes it, copying the key the
server drew on its first start (or `$HISTMERSION_MCP_TOKEN`); without a key only `version`, `health` and `session`
answer ([Access and keys](../how-to/access.md)). Every tool returns Markdown. The table below is generated from the
server's tool registry; your server's `tools/list`, not this file, is the authority on what exists.

Deep time everywhere is a **signed integer year**: 1200 BCE → `-1200`.

**A refusal is an error.** When a tool refuses (an unknown citekey, a missing argument, a rule that forbids
the call), its result is flagged `isError: true`. Its text is the reason in italics, sometimes followed by
where to look next; its `structuredContent` is the same `{"problems": [...], "code": ...}` body the REST
API answers with, so a client can branch on the problem's case instead of the sentence.

**Name yourself on a write.** A tool whose REST body takes `createdBy` takes it inside its `body` argument
(`put_source`, `patch_source`, `start_run`, `queue_add`, …; the [REST API](rest-api.md) lists the bodies): the `plugin`
and `workflow` you run in (both), and your agent as `agentDefinition`, `provider` and `model` (all three, or none for
code without a model). What you create is recorded as that agent's, through the MCP; without `createdBy` it is
recorded as an unnamed MCP caller's, and `queue_add` accepts the item as such.
A record's Markdown names its creator in one line, "Created by … via … at …" ([Who created a
record](../exploring/who-created-what.md)).

**One size cap for every tool** (`mcp.result-max-chars`, default 100 000 characters): a longer answer
is cut at a line and ends with `…cut at N of M characters` and how to ask for less. A call whose
arguments are longer than `mcp.arguments-max-chars` (default 64 Mi characters, a base64 upload
included) is refused before the tool runs. A tool's own paging (`get_source`'s `offset`/`chars`,
`query`'s rows, `before` cursors) is how to read on.

## Registry tools

This reference comes from the production tools, their input schemas, declared surface exclusions and bundled
agent definitions. Regenerate it with `bash tools/gen-reference-docs.sh`; `--check` rejects stale pages.

<!-- BEGIN MCP REFERENCE (generated by tools/gen-reference-docs.sh — do not edit by hand) -->

| tool | permission | arguments (* required) | description |
| --- | --- | --- | --- |
| <code>about</code> | <code>settings.read</code> |  | the server's build, health, jobs, corpus counts, storage and configuration file, with what went wrong |
| <code>acquire&#95;add</code> | <code>library.write</code> | <code>body&#42;</code> | add an item to the acquisition list |
| <code>acquire&#95;list</code> | <code>library.read</code> | <code>all</code>, <code>before</code>, <code>limit</code> | the acquisition list, with its stored checks; paged as the log is when limit or before is given: the newest items first, older ones with before set to the answer's older |
| <code>acquire&#95;recheck</code> | <code>library.write</code> | <code>body&#42;</code> | recheck acquisition items through the legal chain, or preview the pass without writing |
| <code>acquire&#95;why</code> | <code>library.read</code> | <code>id&#42;</code> | Why one acquisition-list item is where it is: its verdict and its kept attempts |
| <code>activity</code> | <code>research.read</code> | <code>before</code>, <code>goal</code>, <code>limit</code>, <code>show</code>, <code>since</code> | What the agents, the server and the person did, as one list, newest first (by time, then by key): agent runs, background jobs, worklog notes and the approvals a person decided. Filters: &#96;show&#96; (all, the default; running — runs and jobs going now; agents — runs and the notes they wrote; jobs — jobs and the notes they wrote; yours — your decisions; problems — failed runs and jobs), &#96;goal&#96; (a research goal's slug: its runs, notes and decisions), &#96;since&#96; (a date, an ISO instant, or 7d / 12h / 30m ago), &#96;limit&#96; (default 30), &#96;before&#96; (the cursor the last page gave, for the next older page). The counts are the runs and jobs running now and those that failed in the last seven days. |
| <code>add&#95;place</code> | <code>catalogue.write</code> | <code>body&#42;</code> | Add a POINT place to the gazetteer that it does not have — only after &#96;places&#96; found nothing under any of its names (otherwise give the existing place a name with &#96;place&#95;name&#95;add&#96;). The write's JSON body carries &#96;label&#96;, &#96;kind&#96;, &#96;lon&#96;, &#96;lat&#96; and &#96;source&#96; (all required; &#96;source&#96; says where the coordinates come from: never estimate a point) plus &#96;id&#96;, &#96;names&#96;, &#96;lang&#96;, &#96;periodStart&#96;, &#96;periodEnd&#96;; the creator is the authenticated principal, not a call argument. |
| <code>agent&#95;doctor</code> | <code>settings.read</code> | <code>offline</code> | check every AI provider without spending anything: its own checks, each chained model's client, and (unless offline) its free model listing; then every role's chain and the allowances |
| <code>agent&#95;models</code> | <code>settings.read</code> |  | each step role's model chain in effect (saved over config) with every model's standing, the model a run would use now, its paid fallthrough, and the allowances |
| <code>agent&#95;probe</code> | <code>settings.write</code> | <code>body&#42;</code> | one model call offered only get&#95;source and asked for a source's citekey, exact title and year: proves the model is reachable, calls tools and answers in the schema, and checks the answer against the record |
| <code>agent&#95;provider&#95;switch</code> | <code>settings.admin</code> | <code>body&#42;</code>, <code>provider&#42;</code> | switch one AI provider on or off (plugins.&lt;plugin&gt;.enabled in the settings file), applied at once without a restart; answers the providers' new standing |
| <code>agent&#95;providers</code> | <code>settings.read</code> |  | the AI providers switched on and off, and per agent role the model that would run now or why none can (switched off, not signed in, not ready, allowance spent); says plainly when no role can run |
| <code>agent&#95;state</code> | <code>research.read</code> | <code>key&#42;</code> | one entry of the agents' state: its JSON document and when it was last set |
| <code>agent&#95;state&#95;list</code> | <code>research.read</code> |  | the agents' state: a key-value store of JSON documents that survives across sessions, every key in byte order |
| <code>approval&#95;digest</code> | <code>research.read</code> |  | open approvals grouped by kind and deciding actor |
| <code>archive&#95;import</code> | <code>library.write</code> | <code>body&#42;</code> | import a public archive.org item; lending-only items are refused |
| <code>archive&#95;info</code> | <code>library.read</code> | <code>id&#42;</code> | archive.org metadata and downloadable formats |
| <code>archive&#95;search</code> | <code>library.read</code> | <code>q&#42;</code>, <code>rows</code> | search archive.org's public texts and lending catalogue |
| <code>article&#95;coverage</code> | <code>research.read</code> | <code>slug&#42;</code> | The coverage of one article, computed by code from the filter it records: how many sources the filter returns, which of them the body cites, every other one with its stored reason (or 'not yet assessed'), the status breakdown, the disagreement edges (challenges, refutes, updates, superseded&#95;by) touching the cited sources, the further searches, and the DRIFT — sources neither cited nor given a reason, reasons that went stale; the CRITIQUE CHECKLIST (Disagreements checked: each edge touching a cited source, addressed when both sources are cited in one paragraph, reasoned when a critique reason is stored, else open). Then the Not used list and Method note exactly as the page generates them. An article that records no filter has none (set it with patch&#95;article &#96;filter&#96;). |
| <code>article&#95;review</code> | <code>research.read</code> | <code>slug&#42;</code> | Where one article stands with the review panel (rules reviewer, cold reader, skeptic, mechanical checks): its state (unreviewed, queued, in-review with the round, passed, majors-open, stopped) with what it means, the review manager's last outcome, the research goals that link the article with their stage, the approvals about it that wait for a person, and its review history from the review ledger — every finding by run and round, with reviewer, kind, place, problem and what became of it (fixed, rejected with the record's sentence, won't fix, still open). An old slug reads the article it was renamed to; a review ledger that no longer reads is a fault, never an empty history. Reading it starts no review. |
| <code>article&#95;version</code> | <code>research.read</code> | <code>slug&#42;</code>, <code>versionId&#42;</code> | Fetch the full body and summary of one historical version of an article, by the version id &#96;article&#95;versions&#96; lists. Use it to read what the article said before a rewrite, or to recover text that a bad patch overwrote. An unknown article and an unknown version are told apart. |
| <code>article&#95;versions</code> | <code>research.read</code> | <code>slug&#42;</code> | List the edit history of one article (newest first, at most limits.article-versions, 20 by default): version id, the time the replaced text was saved and archived, its word count and the first 200 characters of its summary. Use it to see how an article changed over time, or to find the version id of a body you want to recover with &#96;article&#95;version&#96;. An old slug lists the article it was renamed to; an unknown article is not found, an article never rewritten has no versions. |
| <code>assess</code> | <code>library.write</code> | <code>body&#42;</code> | a paper's retraction, correction and impact verdict, recorded for a stored source |
| <code>asset&#95;links</code> | <code>media.read</code> | <code>asset</code>, <code>citekey</code>, <code>targetId</code>, <code>targetType</code> | list semantic figure links by source, file name or target, ordered by id |
| <code>assets</code> | <code>media.read</code> | <code>citekey&#42;</code> | list a source's figure files; an unknown source has no figures |
| <code>attestations</code> | <code>catalogue.read</code> | <code>citekey</code>, <code>limit</code>, <code>offset</code>, <code>targetId</code>, <code>targetType</code> | list the attestations (granular source references linking findings, events, places and edges to passages), filtered by citekey, target type and target id |
| <code>autopilot</code> | <code>research.read</code> |  | the autopilot: its mode (working, finish = draining, pause), who changed it, the drain, the managers it paused, its housework's last runs, and the approvals its checks decide with today's caps |
| <code>autopilot&#95;mode</code> | <code>research.write</code> | <code>body&#42;</code> | set the autopilot's mode: working (on, not draining), finish (drain: nothing new starts, no approval is decided by code, drained is recorded once nothing runs) or pause (off: the goal managers it runs are paused and remembered; working resumes exactly those) |
| <code>backup</code> | <code>data.backup</code> |  | create a custom-format database backup |
| <code>backup&#95;status</code> | <code>settings.read</code> |  | inspect the most recent backup |
| <code>backups</code> | <code>settings.read</code> |  | list backup archives, newest first |
| <code>bookmarks</code> | <code>personal.read</code> | <code>kind</code>, <code>limit</code>, <code>q</code> | READ ONLY: the person's own bookmarks, newest first — the sources, articles, events, places, pictures and goals they marked, places on the map, saved views of Explore (filters, map position, span) and periods. &#96;kind&#96; narrows to one (source &#124; article &#124; event &#124; place &#124; picture &#124; goal &#124; view &#124; point &#124; period); &#96;q&#96; = words the bookmark's name or the item's title holds; &#96;limit&#96; (default 200). Use to learn what the person cares about. You cannot add, change or remove a bookmark: only the person does, in the web UI or the CLI. |
| <code>bundle&#95;import</code> | <code>settings.write</code> | <code>body&#42;</code> | import a kept bundle or a base64 archive; dryRun leaves owner rows, originals and history unchanged |
| <code>calibre&#95;gaps</code> | <code>library.read</code> | <code>limit</code> | unlinked records for a CLI-side collection provider |
| <code>calibre&#95;meta</code> | <code>library.read</code> | <code>citekey&#42;</code> | source metadata for a CLI-side collection provider |
| <code>calibre&#95;pushed</code> | <code>library.write</code> | <code>body&#42;</code> | record the id a CLI-side provider added to Calibre |
| <code>candidate&#95;watches</code> | <code>library.read</code> | <code>goal&#42;</code> | the saved watermarks and last results for a goal's watches |
| <code>candidates</code> | <code>library.read</code> | <code>goal</code>, <code>limit</code>, <code>offset</code>, <code>state</code> | a goal's or every goal's candidates in one state |
| <code>candidates&#95;mark</code> | <code>library.write</code> | <code>body&#42;</code> | mark candidates new, seen, queued or dismissed |
| <code>candidates&#95;sweep</code> | <code>library.write</code> | <code>body&#42;</code> | sweep a goal's saved queries, citations and authors for new source candidates |
| <code>check&#95;edits</code> | <code>research.read</code> | <code>body&#42;</code>, <code>slug&#42;</code> | Dry-run a change to an article and see what the review checks would say — nothing is written. &#96;edits&#96; are applied in order to the CURRENT stored body: each is {op: replace&#124;insertAfter&#124;insertBefore&#124;delete, anchor: text copied exactly from the body (it must occur once; whitespace is normalised), text}. Or pass &#96;body&#96;, a whole draft, instead (the article need not exist yet). The answer: each edit's fate (applies, or why not), then the problems of the result — links to nothing, uncited paragraphs, a Sources cited heading, banned filler, formatting errors it introduces — and whether one is fatal. These are exactly the checks code runs on a review fixer's answer. |
| <code>collection&#95;audit</code> | <code>library.read</code> | <code>name&#42;</code> | audit linked Calibre records against collection metadata |
| <code>collection&#95;gaps</code> | <code>library.read</code> | <code>limit</code>, <code>name&#42;</code> | sources with originals that are not linked to Calibre |
| <code>collection&#95;import</code> | <code>library.write</code> | <code>body&#42;</code>, <code>name&#42;</code> | import collection metadata and optionally queue its original for OCR, closing acquireItem when it is stored |
| <code>collection&#95;info</code> | <code>library.read</code> | <code>name&#42;</code> | one source collection and its capabilities |
| <code>collection&#95;link</code> | <code>library.write</code> | <code>body&#42;</code>, <code>name&#42;</code> | link a source to an existing Calibre entry |
| <code>collection&#95;list</code> | <code>library.read</code> |  | the registered source collections and their reachability |
| <code>collection&#95;push</code> | <code>library.write</code> | <code>body&#42;</code>, <code>name&#42;</code> | push a source's stored original and metadata to Calibre; the CLI's own collection pushes a local file instead |
| <code>collection&#95;search</code> | <code>library.read</code> | <code>limit</code>, <code>name&#42;</code>, <code>q</code>, <code>unlinked</code> | search a collection, optionally excluding linked entries |
| <code>collection&#95;set</code> | <code>library.write</code> | <code>body&#42;</code>, <code>name&#42;</code> | set explicit Calibre metadata fields |
| <code>collection&#95;sync</code> | <code>library.write</code> | <code>body&#42;</code>, <code>name&#42;</code> | preview or push unlinked stored originals to Calibre |
| <code>collection&#95;update</code> | <code>library.write</code> | <code>body&#42;</code>, <code>name&#42;</code> | update one linked Calibre entry from the source record |
| <code>collection&#95;update&#95;all</code> | <code>library.write</code> | <code>body&#42;</code>, <code>name&#42;</code> | preview or apply metadata updates for linked Calibre entries |
| <code>config&#95;reload</code> | <code>settings.write</code> |  | read the settings file again and switch the running server to it in place; settings only a restart applies are listed and keep their running values |
| <code>contradictions</code> | <code>library.read</code> | <code>citekey</code>, <code>since</code> | Disagreement edges and contested statuses in the corpus. With a &#96;citekey&#96;: its challenges/refutes/updates/superseded&#95;by edges in both directions, with the other side's year and status. Without: corpus-wide — every source that has such an edge OR whose status is contested&#124;superseded&#124;debunked&#124;retracted. &#96;since&#96; filters on the challenging source's publication year. An empty result is not evidence of agreement — disagreement edges are extremely sparse. |
| <code>create&#95;asset&#95;link</code> | <code>media.write</code> | <code>body&#42;</code> | create a semantic figure link; an identical create retains its id and creator |
| <code>data&#95;credits</code> | <code>instance.read</code> |  | dataset sources, uses, licences and attribution |
| <code>data&#95;storage</code> | <code>settings.read</code> |  | disk usage, volumes and cache details |
| <code>decide&#95;approval</code> | <code>research.write</code> | <code>body&#42;</code>, <code>decision&#42;</code>, <code>id&#42;</code> | approve or reject an open proposal once; an effect failure is final |
| <code>decide&#95;approvals</code> | <code>research.write</code> | <code>body&#42;</code> | decide matching open approvals oldest first, or preview without effects |
| <code>delete&#95;agent&#95;state</code> | <code>research.write</code> | <code>key&#42;</code> | delete one entry of the agents' state |
| <code>delete&#95;asset&#95;link</code> | <code>media.write</code> | <code>id&#42;</code> | delete a semantic figure link by numeric id; a missing id answers not found |
| <code>delete&#95;attestation</code> | <code>catalogue.write</code> | <code>id&#42;</code> | remove one attestation, returning the removed record |
| <code>discover</code> | <code>library.read</code> | <code>limit</code>, <code>notInDb</code>, <code>q&#42;</code>, <code>since</code>, <code>sort</code> | search OpenAlex (Crossref if it fails) for literature to ingest |
| <code>enqueue</code> | <code>research.write</code> | <code>body&#42;</code> | drive targets through the manager whose kind declares the item kind: a library-wide manager, or the goal's (the goal given, else the first target); a settled item is reopened |
| <code>event</code> | <code>catalogue.read</code> | <code>id&#42;</code> | one event: its record, geometry, hierarchy, datings, edges, participants, catalogue refs, attesting sources, findings near it, leads and corrections |
| <code>event&#95;catalogues</code> | <code>catalogue.read</code> |  | the installed and configured event catalogues and every catalogue with stored records, with licence, citation, record count, whether it is configured and plugin standing |
| <code>event&#95;corrections</code> | <code>catalogue.read</code> | <code>event</code>, <code>limit</code>, <code>offset</code>, <code>status</code> | the corrections made by hand over catalogue-imported events (active by default; status: active&#124;agreed&#124;conflict) |
| <code>event&#95;links</code> | <code>catalogue.read</code> | <code>from</code>, <code>id</code>, <code>limit</code>, <code>offset</code>, <code>to</code> | with &#96;id&#96;: the sources that may discuss the event (scored, proposed); without &#96;id&#96;: the research leads — catalogue events no source in the corpus discusses |
| <code>event&#95;links&#95;apply</code> | <code>catalogue.write</code> | <code>body&#42;</code>, <code>id&#42;</code> | apply the link decisions for one event: optionally recompute its candidates, confirm some (attesting their first passage) and reject others |
| <code>event&#95;rename</code> | <code>catalogue.write</code> | <code>body&#42;</code>, <code>id&#42;</code> | give an event a new id; the old one stays an alias and every reference is rewritten |
| <code>events</code> | <code>catalogue.read</code> | <code>area</code>, <code>author</code>, <code>context</code>, <code>from</code>, <code>goal</code>, <code>historicity</code>, <code>kind</code>, <code>limit</code>, <code>maxLat</code>, <code>maxLon</code>, <code>minLat</code>, <code>minLon</code>, <code>offset</code>, <code>place</code>, <code>placeId</code>, <code>q</code>, <code>status</code>, <code>tag</code>, <code>text</code>, <code>tier</code>, <code>title</code>, <code>to</code>, <code>topic</code>, <code>yearFrom</code>, <code>yearTo</code> | list the events (CIDOC-CRM records with four-point time-spans), filtered by text, kind, place, period, source set, tier, area |
| <code>export&#95;article</code> | <code>research.read</code> | <code>slug&#42;</code> | Export an article as the Markdown note it would be in wiki/&lt;kind&gt;/&lt;slug&gt;.md: YAML frontmatter, the body and the generated Not used and Method sections from its recorded filter. The filter, extra queries and reasons travel in the frontmatter. An old slug exports the article under its current slug; an unknown article is not found. |
| <code>export&#95;source</code> | <code>library.read</code> | <code>citekey&#42;</code> | Render a source as the Markdown note it would be on disk: YAML frontmatter (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period&#95;start/period&#95;end, summary, findings) plus the notes body. This is the git-friendly mirror of the database and it round-trips back in through seed. To add or correct findings/tags/edges/notes on a source that already exists, use patch&#95;source; never re-upload the whole source. |
| <code>facets</code> | <code>library.read</code> | <code>author</code>, <code>field&#42;</code>, <code>from</code>, <code>goal</code>, <code>limit</code>, <code>maxLat</code>, <code>maxLon</code>, <code>minLat</code>, <code>minLon</code>, <code>offset</code>, <code>place</code>, <code>prefix</code>, <code>q</code>, <code>sort</code>, <code>status</code>, <code>tag</code>, <code>title</code>, <code>to</code>, <code>topic</code>, <code>yearFrom</code>, <code>yearTo</code> | List the vocabulary of one dimension — field = tags&#124;authors&#124;places&#124;topics&#124;status — with the number of DISTINCT sources each value would leave inside the CURRENT filter. Use this before &#96;search&#96; to learn which tags/authors/places/topics actually exist (and how big each is), and after a search to see how to narrow it further. &#96;prefix&#96; does case-insensitive prefix matching for autocompletion; the other parameters are the same filter as &#96;search&#96;. |
| <code>focus</code> | <code>research.read</code> |  | the goal focus: the active goals with why each is active, the goals waiting in the order they would become active, the pins, priorities and the most active goals |
| <code>focus&#95;set</code> | <code>research.write</code> | <code>body&#42;</code> | change the goal focus: pin or unpin a goal, set its priority (value), or set the most active goals (max: value 0 = none, no value = back to agents.autopilot.max-active-goals) |
| <code>followups</code> | <code>library.write</code> | <code>body&#42;</code> | the papers citing one, with intents and a proposed edge kind |
| <code>geo&#95;when</code> | <code>library.read</code> | <code>author</code>, <code>from</code>, <code>goal</code>, <code>limit</code>, <code>maxLat</code>, <code>maxLon</code>, <code>minLat</code>, <code>minLon</code>, <code>offset</code>, <code>place</code>, <code>q</code>, <code>region</code>, <code>sort</code>, <code>status</code>, <code>tag</code>, <code>title</code>, <code>to</code>, <code>topic</code>, <code>yearFrom</code>, <code>yearTo</code> | Findings at a place and/or deep-time range, as Markdown. Takes the SAME filters as &#96;search&#96;: &#96;q&#96; (free text), &#96;tag&#96; (ALL required), &#96;author&#96;/&#96;place&#96; (any of), &#96;topic&#96;, &#96;status&#96;, &#96;yearFrom&#96;/&#96;yearTo&#96; (publication years), &#96;from&#96;/&#96;to&#96; (signed years, BCE negative), the box. &#96;region&#96; is one more &#96;place&#96; entry. A page at a time: &#96;limit&#96;, and &#96;offset&#96; from the footer's &#96;next: offset=N&#96;. Use when you need to see individual findings rather than sources — not when a source list with &#96;search&#96; would suffice. |
| <code>get&#95;article</code> | <code>research.read</code> | <code>brief</code>, <code>parts</code>, <code>slug&#42;</code> | Fetch one compiled article by slug (an old slug reads the article it was renamed to; case is ignored). &#96;parts&#96; (default: all) selects which sections to return: body (the Markdown prose), summary (the one-paragraph lede), cited (sources it cites with title/year/status — teasers truncated to 200 chars, markdown stripped), backlinks (other articles linking TO it — same teaser format), coverage (the generated Not used list and Method note, from the article's recorded filter; see article&#95;coverage). Pass a comma-separated list to get several parts (e.g. &#96;parts: "body,cited"&#96;); a part it does not know is left out. &#96;brief&#96; leaves out the formatting check and the coverage, the cheap read a preview needs. Links are Obsidian wikilinks: &#91;&#91;citekey&#93;&#93; cites a source, &#91;&#91;other&#95;slug&#93;&#93; points at another article. Read the article before patching it; extend it with patch&#95;article, never by re-uploading it. |
| <code>get&#95;asset</code> | <code>media.read</code> | <code>citekey&#42;</code>, <code>name&#42;</code> | read a source figure's metadata and revision |
| <code>get&#95;media</code> | <code>media.read</code> | <code>uid&#42;</code> | read one stored picture and its display targets |
| <code>get&#95;source</code> | <code>library.read</code> | <code>chars</code>, <code>citekey&#42;</code>, <code>fullText</code>, <code>heading</code>, <code>offset</code>, <code>section</code> | Fetch one source by citekey. &#96;section&#96; selects what to return: summary (abstract), findings, notes (the agent's article about this source), toc (table of contents: headings with byte offsets into the body), body (the full converted text, sliceable), or all. Default returns summary + findings + notes. &#96;heading&#96; returns only the body chunks under one heading (case-insensitive prefix match). &#96;offset&#96;/&#96;chars&#96; slice the body: chars characters starting at offset (0-based), with a trailing '…N more chars — pass offset=M' when truncated. &#96;fullText: true&#96; is a shorthand for section=body without offset — capped at the configured limit (default 60 000 chars). Bodies are large (mean 450 KB, max 5.7 MB) — to find a word or a quotation inside one source use &#96;passages&#96;; otherwise prefer &#96;search&#96; snippets or a &#96;section&#96;/&#96;heading&#96; slice over the full body. Use after &#96;search&#96; to read what a source says — not to discover sources. |
| <code>goal</code> | <code>research.read</code> | <code>slug&#42;</code> | one research goal's record; an old slug answers as the goal it was renamed to |
| <code>goal&#95;area</code> | <code>research.write</code> | <code>body&#42;</code> | a new research area in one operation: the goal (created, never replaced), and as asked its plan-goal run, its seeding manager seed:&lt;goal&gt; with the item proposing its articles, and its watcher watch:&lt;goal&gt; with these settings and an item per sweep; all of it or none of it |
| <code>goal&#95;links</code> | <code>research.write</code> | <code>body&#42;</code>, <code>slug&#42;</code> | link a research goal to what it is about: a source (citekey), an article (slug), a literature search query (what the goal's acquisition sweep searches for) or a queue item (id); a link already there keeps its note unless a new one is given |
| <code>goal&#95;rename</code> | <code>research.write</code> | <code>body&#42;</code>, <code>slug&#42;</code> | give a goal a new slug — sub-goals, links and schedules follow; the old slug stays an alias: every read and write that names it goes to the goal under its new slug |
| <code>goal&#95;schedule</code> | <code>research.write</code> | <code>body&#42;</code>, <code>slug&#42;</code>, <code>sweep&#42;</code> | set a goal's acquisition or currency schedule: a sweep of its watcher watch:&lt;goal&gt;, created paused, its one cron (UTC, checked against the least interval) shared by both sweeps; enabled false takes the sweep out |
| <code>goal&#95;schedules</code> | <code>research.read</code> | <code>goal</code> | the goals' schedules, every goal's or one goal's: the acquisition and currency sweeps of its watcher watch:&lt;goal&gt;, with their cron, next firing and last run, and any schedule not yet converted |
| <code>goal&#95;unlink</code> | <code>research.write</code> | <code>kind&#42;</code>, <code>ref&#42;</code>, <code>slug&#42;</code> | remove one link of a research goal |
| <code>goal&#95;unschedule</code> | <code>research.write</code> | <code>slug&#42;</code>, <code>sweep&#42;</code> | remove a goal's acquisition or currency schedule; its open item is cancelled |
| <code>goal&#95;view</code> | <code>research.read</code> | <code>slug&#42;</code> | one research goal with its sub-goals, its links (sources, articles, queries, queue items) with what each names, its run cap and its approved plan |
| <code>goals</code> | <code>research.read</code> | <code>limit</code>, <code>offset</code>, <code>status</code> | the research goals, the project's research programs and topics, by slug: of one status (planned&#124;seeding&#124;compiled&#124;reviewed&#124;done) when given, a page at a time |
| <code>graph</code> | <code>library.read</code> | <code>citekey&#42;</code>, <code>depth</code> | Source dependency GRAPH: BFS traversal of the citation/relationship network around a source, returning a D3-ready node+link structure. Each node carries citekey, title, year, status and BFS depth. Links carry the edge kind. Use &#96;depth&#96; to control how far to walk (0–4, default 2). Edge kinds include: references, challenges, refutes, updates, superseded&#95;by, supersedes, confirms, cites, foundational&#95;for, compilation&#95;of, review&#95;of, verifies. |
| <code>health</code> | <code>instance.read</code> |  | Liveness check for the Histmersion MCP server: whether the server and its database answer, and the schema version. |
| <code>histogram</code> | <code>library.read</code> | <code>asOf</code>, <code>author</code>, <code>by</code>, <code>depth</code>, <code>from</code>, <code>goal</code>, <code>limit</code>, <code>maxLat</code>, <code>maxLon</code>, <code>minLat</code>, <code>minLon</code>, <code>offset</code>, <code>place</code>, <code>q</code>, <code>samples</code>, <code>size</code>, <code>sort</code>, <code>status</code>, <code>tag</code>, <code>title</code>, <code>to</code>, <code>topic</code>, <code>unit</code>, <code>yearFrom</code>, <code>yearTo</code> | When is the evidence? Counts of sources (or findings) per adaptive time bucket across a deep-time window. Takes the SAME filters as &#96;search&#96;: &#96;q&#96;, &#96;tag&#96; (ALL required), &#96;author&#96;/&#96;place&#96; (any of), &#96;topic&#96;, &#96;status&#96;, &#96;yearFrom&#96;/&#96;yearTo&#96;, &#96;from&#96;/&#96;to&#96; (signed years, BCE negative), bbox. &#96;unit&#96; is &#96;sources&#96; (default), &#96;findings&#96; or &#96;starts&#96;. Returns a Markdown table with bar chart. Use when you need to see the temporal shape of the evidence — not when individual sources or findings are needed. USE &#96;by&#96; TO SEE &#42;&#42;WHEN&#42;&#42; AND &#42;&#42;WHERE&#42;&#42; THE EVIDENCE SITS BEFORE READING SOURCES: by = region &#124; time,region &#124; region,time (or time with a &#96;depth&#96;/&#96;samples&#96;) returns a nested tree of counts instead — adaptive time buckets, and/or the gazetteer from continents down — with a few sample sources under each leaf. &#96;depth&#96; (1-3) is how deep it nests, &#96;asOf&#96; (a signed year) is when the region hierarchy is read at (&#96;time,region&#96; reads each bucket at its own midpoint). Counts are NON-ADDITIVE: a source is counted in every bucket its period overlaps and in every place that covers it, so children never sum to their parent — the tree says how many are double-counted. Narrow &#96;from&#96;/&#96;to&#96; or &#96;place&#96; to one bucket and ask again to drill into it. What the filter selects but has no date at all is left out of the buckets and the tree, and counted in &#96;undated&#96;. |
| <code>ingest</code> | <code>library.write</code> | <code>body&#42;</code> | OCR a PDF/EPUB into a source and keep its figures. Give EITHER &#96;path&#96; (a file inside the server's corpus.dir; refused when that setting is empty or the path leaves the folder) OR &#96;base64&#96; (the document itself, for smaller files), plus a &#96;citekey&#96;. This answers at once with a job id, because converting a long scan takes minutes: follow it with &#96;job&#96;. &#96;quality&#96; runs the slow, accurate OCR (use it for image-only scans). &#96;force&#96; accepts a file already stored under another citekey; when the citekey exists only its body and figures are replaced. &#96;acquireItem&#96; names the acquisition item the document fulfils. &#96;filename&#96; names the document when the path or bytes do not. &#96;title&#96;, &#96;authors&#96;, &#96;year&#96;, &#96;doi&#96; and &#96;provenance&#96; describe the source once its text is stored. |
| <code>ingest&#95;doi</code> | <code>library.write</code> | <code>body&#42;</code> | Ingest by DOI or arXiv id through the legal open-access chain only: legalOnly false is always refused for agents. A work with no legal copy is still created from its metadata; its drop-in says how a person adds the file. |
| <code>job</code> | <code>settings.read</code> | <code>id&#42;</code> | one background job: its kind, status, progress and problems |
| <code>job&#95;cancel</code> | <code>settings.write</code> | <code>id&#42;</code> | cancel a stoppable background job |
| <code>job&#95;pause</code> | <code>settings.write</code> | <code>id&#42;</code> | request a cooperative pause of a stoppable background job |
| <code>job&#95;resume</code> | <code>settings.write</code> | <code>id&#42;</code> | resume a background job paused by this server |
| <code>jobs</code> | <code>settings.read</code> | <code>before</code>, <code>kind</code>, <code>limit</code>, <code>since</code>, <code>status</code>, <code>subject</code>, <code>until</code> | The background jobs, newest first (by when they were created, then by id): imports, OCR, backups, merges and the rest; agent runs are not listed here. Filters: &#96;kind&#96; (one job kind, e.g. ingest or events-import), &#96;status&#96; (queued, running, paused, done, failed or cancelled), &#96;limit&#96; (default 50, at most 500), &#96;before&#96; (the cursor the previous page gave, for the next older page), &#96;since&#96; and &#96;until&#96; (when it was created: a date, an ISO instant, or 7d / 12h / 30m ago; until a date includes that whole day), &#96;subject&#96; (text in its detail, such as a citekey, or the start of its id). Use &#96;job&#96; for one job's progress and problems. |
| <code>lint</code> | <code>settings.read</code> | <code>article</code>, <code>fix</code>, <code>rules</code>, <code>source</code> | health-check the corpus by rule (rules; none runs every rule), or one article (a slug) or source (a citekey) for formatting problems; fix applies the safe repairs first |
| <code>lint&#95;text</code> | <code>research.read</code> | <code>body&#42;</code> | Check Markdown that is not stored yet as the field it is about to be: &#96;field&#96; body (an article's body, the default), summary or notes, its &#91;&#91;links&#93;&#93; resolved as a stored record's are. With &#96;fix: true&#96; the wording-safe repairs are applied first and the repaired text comes back in &#96;text&#96;. Nothing is written. |
| <code>list&#95;approvals</code> | <code>research.read</code> | <code>before</code>, <code>decidedBy</code>, <code>goal</code>, <code>kind</code>, <code>limit</code>, <code>state</code>, <code>subject</code>, <code>upTo</code> | changes proposed by agent runs, newest first, with cursors and facets |
| <code>list&#95;articles</code> | <code>research.read</code> | <code>author</code>, <code>from</code>, <code>goal</code>, <code>kind</code>, <code>limit</code>, <code>maxLat</code>, <code>maxLon</code>, <code>minLat</code>, <code>minLon</code>, <code>offset</code>, <code>place</code>, <code>q</code>, <code>status</code>, <code>tag</code>, <code>text</code>, <code>title</code>, <code>to</code>, <code>topic</code>, <code>yearFrom</code>, <code>yearTo</code> | List/search the compiled articles. &#96;kind&#96; filters to concept&#124;myth&#124;culture&#124;region&#124;timeline&#124;report&#124;index, &#96;title&#96; to a title substring, &#96;text&#96; is full text over the article's title, summary and body (websearch syntax: "phrase", -not, or) plus a title substring, so an unfinished word still finds a title; the other filters (&#96;q&#96;, &#96;tag&#96;, &#96;topic&#96;, &#96;status&#96;, &#96;author&#96;, &#96;place&#96;, years, &#96;from&#96;/&#96;to&#96;) select the SOURCES as search does, and the list keeps the articles citing at least one of them. Ranked by relevance with &#96;text&#96;, else by kind and title; &#96;total&#96; counts every match, &#96;limit&#96;/&#96;offset&#96; page it. Start here before compiling anything: an article on the topic may already exist, in which case you extend it with patch&#95;article rather than starting a new one. |
| <code>log</code> | <code>settings.read</code> | <code>before</code>, <code>from</code>, <code>job</code>, <code>kind</code>, <code>label</code>, <code>limit</code>, <code>problem</code>, <code>run</code>, <code>since</code>, <code>source</code>, <code>trace</code>, <code>until</code> | The structured log: what happened, step by step — answered requests, MCP tool calls, provider calls, problems and every database write statement — each with the trace that links the steps of one request or job. Filters: &#96;trace&#96; (an answer's Histmersion-Trace), &#96;job&#96;, &#96;run&#96; (an agent run's id), &#96;source&#96; (citekey), &#96;problem&#96; (an id an answer named; alone: every step of the trace it was raised in), &#96;label&#96; (a client's Histmersion-Trace-Label), &#96;kind&#96; (one of RequestAnswered, RequestsCounted, ProviderCalled, Written, ProblemRaised, Lost, ToolCalled, WritesCounted), &#96;since&#96; / &#96;until&#96; (a date, an ISO instant, or 7d / 12h / 30m ago), &#96;limit&#96; (default 100, at most 1000), &#96;before&#96; (the cursor for the next older page), &#96;from&#96; (database, the default, falling back to the file; or file). Use to answer "what happened to job X / source Y / request Z". |
| <code>maintenance&#95;status</code> | <code>settings.read</code> |  | inspect the current exclusive maintenance operation |
| <code>manager</code> | <code>research.read</code> | <code>id&#42;</code> | one process manager: its items in flight, its live hints and its newest events |
| <code>manager&#95;create</code> | <code>research.write</code> | <code>body&#42;</code> | create a process manager of a registered kind: library-wide (its id is the kind) or for a goal (&lt;kind&gt;:&lt;goal&gt;); settings as key=value over the kind's defaults, a cron in UTC checked against the least interval; created paused unless active is true |
| <code>manager&#95;enqueue</code> | <code>research.write</code> | <code>body&#42;</code>, <code>id&#42;</code> | drive targets through one manager as items of one of its kind's item kinds; a settled item is reopened, an open one keeps the greater priority; the kind says which targets it skipped and why |
| <code>manager&#95;events</code> | <code>research.read</code> | <code>before</code>, <code>id&#42;</code>, <code>limit</code> | a manager's events, newest first, a page before an event at a time |
| <code>manager&#95;hint</code> | <code>research.write</code> | <code>body&#42;</code>, <code>id&#42;</code> | give a manager a hint its runs read (standing unless once; about one item when given). A person's hint may carry an action (prioritise, hold, skip) applied at once; with propose the effect waits for a person's approval, with suggest the hint-effect workflow proposes the action for approval |
| <code>manager&#95;hints</code> | <code>research.read</code> | <code>all</code>, <code>id&#42;</code> | a manager's live hints, or every hint it was given when all is true |
| <code>manager&#95;item</code> | <code>research.write</code> | <code>body&#42;</code>, <code>id&#42;</code>, <code>item&#42;</code> | change one item: hold (until a date, until a source with this DOI or citekey exists, or until released), release, skip (its run is cancelled), reopen (its counters reset) or priority |
| <code>manager&#95;items</code> | <code>research.read</code> | <code>id&#42;</code>, <code>limit</code>, <code>offset</code>, <code>status</code> | a manager's items, the most urgent first (priority, then not-before, then id), of one status when given (pending&#124;held&#124;active&#124;done&#124;stopped&#124;failed&#124;cancelled), a page at a time |
| <code>manager&#95;pause</code> | <code>research.write</code> | <code>id&#42;</code>, <code>runs</code> | pause a manager: it starts no new runs; its runs in flight go on unless runs is true, which pauses them too |
| <code>manager&#95;resume</code> | <code>research.write</code> | <code>id&#42;</code> | resume a manager, and the runs a pause with runs paused |
| <code>manager&#95;stop</code> | <code>research.write</code> | <code>id&#42;</code> | stop a manager: its runs in flight and its open items are cancelled |
| <code>manager&#95;unhint</code> | <code>research.write</code> | <code>hint&#42;</code>, <code>id&#42;</code> | retire one of a manager's hints: no later run reads it |
| <code>manager&#95;update</code> | <code>research.write</code> | <code>body&#42;</code>, <code>id&#42;</code> | replace a manager's settings (key=value, over its kind's defaults) and/or its cron; an empty cron clears it |
| <code>managers</code> | <code>research.read</code> |  | the process managers: each one's state, settings, items by status and by kind, runs in flight and last event |
| <code>media</code> | <code>media.read</code> | <code>event</code>, <code>license</code>, <code>limit</code>, <code>offset</code>, <code>place</code>, <code>provider</code>, <code>q</code>, <code>title</code> | list stored pictures in retrieval order |
| <code>media&#95;covers</code> | <code>media.write</code> | <code>body&#42;</code> | preview source covers and illustrations or apply one source; bulk applies require a job |
| <code>media&#95;covers&#95;job</code> | <code>media.write</code> | <code>body&#42;</code> | start a source covers and illustrations job |
| <code>media&#95;facets</code> | <code>media.read</code> |  | count stored picture providers and licenses |
| <code>media&#95;geo</code> | <code>media.read</code> | <code>from</code>, <code>kind</code>, <code>license</code>, <code>limit</code>, <code>provider</code>, <code>to</code> | read located pictures in a signed-year window |
| <code>media&#95;import</code> | <code>media.write</code> | <code>body&#42;</code> | preview an import or apply one place or event; bulk applies require a job |
| <code>media&#95;import&#95;job</code> | <code>media.write</code> | <code>body&#42;</code> | start a media import job; dry runs answer synchronously through media&#95;import |
| <code>media&#95;providers</code> | <code>media.read</code> |  | list registered media collections and their host licence policies, and every collection with stored checks whose plugin is not installed |
| <code>merge&#95;apply</code> | <code>settings.write</code> | <code>body&#42;</code> | apply the expected merge plan after a backup; refuse stale plans or unresolved questions; one apply runs at a time |
| <code>merge&#95;apply&#95;status</code> | <code>settings.read</code> | <code>job&#42;</code> | follow a merge apply job, including interruption and failure |
| <code>merge&#95;plan</code> | <code>settings.read</code> | <code>body&#42;</code> | plan a kept bundle without writing |
| <code>merge&#95;resolutions</code> | <code>settings.read</code> | <code>body&#42;</code> | parse a YAML resolution file |
| <code>merge&#95;session</code> | <code>settings.read</code> | <code>bundle&#42;</code> | read a bundle's saved resolutions |
| <code>merges</code> | <code>settings.read</code> | <code>action</code>, <code>id</code>, <code>limit</code>, <code>uid</code> | read merge histories by action: list, show or ledger |
| <code>neighbors</code> | <code>library.read</code> | <code>citekey&#42;</code>, <code>kind</code> | Typed edges to/from a source: references, challenges, refutes, updates, superseded&#95;by and the rest. The output lists the sources it cites and is cited by (with their status), the articles, and the names not in the corpus yet. &#96;kind&#96; (repeatable) filters by edge kind. An empty result is not evidence of agreement — disagreement edges are extremely sparse in the corpus. Use &#96;contradictions&#96; for a focused disagreement view, not this. |
| <code>note</code> | <code>personal.read</code> | <code>id&#42;</code> | READ ONLY: one of the person's own notes in full, by its &#96;id&#96;, with what it was left on. Read it as the person's own thought, not as a source: never cite a note as evidence. |
| <code>notes</code> | <code>personal.read</code> | <code>id</code>, <code>kind</code>, <code>limit</code>, <code>q</code> | READ ONLY: the person's own notes (Markdown), last changed first, each with what it was left on — a source, article, event, place, picture, goal, or a point on the map. &#96;kind&#96; and &#96;id&#96; (a citekey, slug or id) = the notes left on one item; &#96;q&#96; = words in the note or the item's title; &#96;limit&#96; (default 200); one note in full is the tool &#96;note&#96;. Read them as the person's own thoughts, not as sources: never cite a note as evidence. You cannot add, change or remove a note: only the person does, in the web UI or the CLI. |
| <code>passages</code> | <code>library.read</code> | <code>citekey&#42;</code>, <code>context</code>, <code>limit</code>, <code>q&#42;</code>, <code>regex</code> | Find a word, phrase or quotation inside ONE source's full text — &#96;grep&#96; over its body. Returns the passages around each match (the match in &#42;&#42;bold&#42;&#42;), each with its &#96;offset&#96; into the body and the heading it sits under, then how many more there are. &#96;q&#96; is matched LITERALLY (no stemming), case-insensitive, accents optional (&#96;Hattusa&#96; finds &#96;Ḫattuša&#96;), curly quotes and dashes as plain ones; its words may span a line break. &#96;regex: true&#96; makes it a Java regex (&#96;^&#96;/&#96;$&#96; per line). &#96;limit&#96; passages (default 10, max 50), &#96;context&#96; characters around each match (default 600, max 3000). Use it to check what a source says about a term. |
| <code>patch&#95;article</code> | <code>research.write</code> | <code>body&#42;</code>, <code>slug&#42;</code>, <code>strict</code> | Extend or correct an existing article: send ONLY what changes, everything else is left exactly as it is. &#96;append&#96; adds Markdown — at the end by default, or under a named &#96;section&#96; heading (e.g. &#96;section:"## Disagreements"&#96;; a section the body lacks is refused) so the new content lands in the right place without a full body rewrite. &#96;body&#96; rewrites the prose, &#96;title&#96;, &#96;summary&#96;, &#96;kind&#96;, &#96;regions&#96;, &#96;period{start,end}&#96; and &#96;tags{add,remove,replace}&#96; touch just themselves. &#96;filter&#96; replaces the filter the article is compiled from ({} clears it); &#96;reasons&#96; &#91;{citekey, reason}&#93; sets why each named source of that filter is left out (an empty reason removes one). &#96;critiqueReasons&#96; &#91;{src, dst, reason}&#93; sets why one disagreement of the critique checklist (an edge src→dst of kind challenges/refutes/updates/superseded&#95;by) does not bear on the article (empty removes; stored beside the article, it leaves updatedAt as it is). Pass ifUpdatedAt with the updatedAt you last read to be told — instead of silently clobbering — when someone else changed the article meanwhile. A changed article keeps its replaced body and summary as a version. With strict, a formatting error in the patched article refuses the write. An unknown key is refused, naming it. |
| <code>patch&#95;asset</code> | <code>media.write</code> | <code>body&#42;</code>, <code>citekey&#42;</code>, <code>name&#42;</code> | update figure metadata at its current revision |
| <code>patch&#95;event</code> | <code>catalogue.write</code> | <code>body&#42;</code>, <code>id&#42;</code> | change the given fields of one event (404 when it is not there): its own geometry as GeoJSON or a point as lat/lon, scale local&#124;regional&#124;auto (auto forgets the stated scale), wikidata "" clears the item; an imported event's differing fields are kept as corrections |
| <code>patch&#95;goal</code> | <code>research.write</code> | <code>body&#42;</code>, <code>slug&#42;</code> | update specific fields of a goal without replacing the whole row; a period bound given alone replaces that bound, a run cap of 0 or less clears it |
| <code>patch&#95;source</code> | <code>library.write</code> | <code>body&#42;</code>, <code>citekey&#42;</code>, <code>strict</code> | Selectively enrich an existing source: send ONLY the parts you are changing; everything else is left exactly as it is. Parts: metadata{title,authors,year,venue,doi,status,provenance,calibreId} (null CLEARS year/venue/doi/provenance/calibreId), summary, body, notes (your compiled article about the source), topics, regions (null CLEARS them), period{start,end} (signed years, BCE negative; null CLEARS it), tags{add,remove,replace}, findings{add,remove(ids),replace}, edges{add,remove} — edges FROM this source, each {dst,kind}: to record a --refutes--&gt; b, patch a (a src naming another source is refused). Findings keep stable ids '&lt;citekey&gt;#&lt;n&gt;', so one can be removed or re-added individually. Pass ifUpdatedAt with the updatedAt you last read to be told — instead of silently clobbering — when someone else changed the source meanwhile. An unknown or misplaced key (e.g. status outside metadata) is refused, naming it and where it belongs. The answer lists formatting problems in the summary and notes; &#96;strict: true&#96; refuses a patch whose summary or notes have a formatting error. To add or correct findings/tags/edges/notes on a source that already exists, use patch&#95;source; never re-upload the whole source. |
| <code>period</code> | <code>catalogue.read</code> | <code>id&#42;</code> | one period: its span, authority, what it is part of and its divisions |
| <code>periods</code> | <code>catalogue.read</code> | <code>from</code>, <code>q</code>, <code>region</code>, <code>to</code> | named periods (PeriodO definitions), searched by label, region or time span |
| <code>place</code> | <code>catalogue.read</code> | <code>asOf</code>, <code>counts</code>, <code>id&#42;</code> | one place: its record, hierarchy, footprints, links and what the corpus holds for it |
| <code>place&#95;children</code> | <code>catalogue.read</code> | <code>asOf</code>, <code>id&#42;</code> | the places directly under one place in the hierarchy |
| <code>place&#95;footprints</code> | <code>catalogue.read</code> | <code>asOf</code>, <code>id&#42;</code> | the dated footprints (Pleiades locations) of one place |
| <code>place&#95;links</code> | <code>catalogue.read</code> | <code>id&#42;</code> | the external links (Wikidata, Pleiades, …) of one place |
| <code>place&#95;merge</code> | <code>catalogue.write</code> | <code>body&#42;</code>, <code>id&#42;</code> | Merge a duplicate gazetteer place into the place it is the same as — the &#96;id&#96; argument is the duplicate, the write's JSON body carries &#96;into&#96; (the place that stays) and an optional &#96;reason&#96;. Its findings, links, children and references move, and its id resolves to &#96;into&#96; from then on. |
| <code>place&#95;name&#95;add</code> | <code>catalogue.write</code> | <code>body&#42;</code>, <code>id&#42;</code> | give a place a further name added by hand (kept by every re-seed); an imported name becomes hand-added, not removed |
| <code>place&#95;name&#95;remove</code> | <code>catalogue.write</code> | <code>body&#42;</code>, <code>id&#42;</code> | remove a name added by hand (a name the seed or an import gives is refused) |
| <code>place&#95;names</code> | <code>catalogue.read</code> | <code>place</code> | Names ADDED BY HAND to gazetteer places — list them (of &#96;place&#96;, or of every place), or add one (&#96;place&#95;name&#95;add&#96;) or remove one (&#96;place&#95;name&#95;remove&#96;); find the place id with &#96;places&#96; first. |
| <code>place&#95;override</code> | <code>catalogue.write</code> | <code>body&#42;</code>, <code>id&#42;</code> | Curate a gazetteer place by hand, over what its source says — the &#96;id&#96; argument is the place, the write's JSON body carries &#96;kind&#96; and/or &#96;periodStart&#96;/&#96;periodEnd&#96; (signed years, BCE negative; one side alone leaves the other open) and/or &#96;pointLat&#96;/&#96;pointLon&#96; with a &#96;reason&#96; naming where the point comes from, or &#96;reset: true&#96; to drop the override. &#96;place&#95;overrides&#96; lists them. |
| <code>place&#95;overrides</code> | <code>catalogue.read</code> | <code>place</code> | the kind, period or point set by hand over the gazetteer, all of them or one place's |
| <code>place&#95;remove</code> | <code>catalogue.write</code> | <code>body&#42;</code>, <code>id&#42;</code> | Remove a gazetteer place nothing refers to — the &#96;id&#96; argument is the place, the write's JSON body an optional &#96;reason&#96;. Refused while an event, attestation, child, hand-added name or a finding with no other place names it: merge it with &#96;place&#95;merge&#96; instead. |
| <code>place&#95;rename</code> | <code>catalogue.write</code> | <code>body&#42;</code>, <code>id&#42;</code> | give a place a new id; the old one stays an alias and every reference is rewritten |
| <code>place&#95;tree</code> | <code>catalogue.read</code> | <code>asOf</code>, <code>depth</code>, <code>id&#42;</code> | one place and its descendants as an indented tree, up to depth levels |
| <code>places</code> | <code>catalogue.read</code> | <code>asOf</code>, <code>limit</code>, <code>q</code> | search the gazetteer by label or name, optionally read at a year (asOf) |
| <code>places&#95;geo</code> | <code>catalogue.read</code> | <code>asOf</code>, <code>from</code>, <code>kind</code>, <code>limit</code>, <code>pick</code>, <code>to</code> | the gazetteer as GeoJSON features, optionally clipped to a time window |
| <code>places&#95;sources</code> | <code>catalogue.read</code> |  | the external gazetteer sources: the pinned extracts, the drop folder, what was imported |
| <code>plugins</code> | <code>settings.read</code> |  | the plugins, the kinds they registered in this generation and the plugin set linked in |
| <code>put&#95;agent&#95;state</code> | <code>research.write</code> | <code>body&#42;</code>, <code>key&#42;</code> | set one entry of the agents' state (an upsert): value is a JSON document as text, stored as the database normalises it (keys sorted, one space after each colon and comma) |
| <code>put&#95;article</code> | <code>research.write</code> | <code>body&#42;</code>, <code>slug&#42;</code>, <code>strict</code> | Create or REPLACE a whole article under one slug (lower-case, underscores: sea&#95;peoples). Idempotent and destructive — everything you omit is erased — so use it to CREATE an article or to deliberately rewrite one from scratch; a replaced body and summary are kept as a version. &#96;kind&#96; is concept&#124;myth&#124;culture&#124;region&#124;timeline&#124;report&#124;index, &#96;body&#96; is the Markdown, &#96;summary&#96; is the one-paragraph lede (omit it and the first paragraph is used), periodStart/periodEnd are signed years, BCE negative, &#96;filter&#96; is the search the article is compiled from and &#96;reasons&#96; say why it leaves a source of that filter out. An old slug writes the article it was renamed to. With strict, a formatting error refuses the write. An unknown key is refused, naming it. |
| <code>put&#95;attestation</code> | <code>catalogue.write</code> | <code>body&#42;</code> | attest: link a target to a passage of a source (quote, character offsets, chunk, page, canvas, CTS URN); a renamed place or event id resolves to its current record |
| <code>put&#95;goal</code> | <code>research.write</code> | <code>body&#42;</code>, <code>slug&#42;</code> | create or replace a research goal: slug (kebab-case id), title, status (planned&#124;seeding&#124;compiled&#124;reviewed&#124;done), notes (progress), tags, regions, period, parent |
| <code>put&#95;source</code> | <code>library.write</code> | <code>body&#42;</code>, <code>citekey&#42;</code>, <code>strict</code> | Create or REPLACE an entire source (metadata, summary, body, notes, topics, regions, tags, period, findings, edges) under one citekey. Idempotent, and destructive: anything you omit is erased and every finding is renumbered from #0. Edges are FROM this source, each {dst,kind} (a src naming another source, or a self-edge, is refused). An unknown key is refused, naming it. Use it only to CREATE a source or to deliberately re-import one. To add or correct findings/tags/edges/notes on a source that already exists, use patch&#95;source; never re-upload the whole source. |
| <code>query</code> | <code>library.read</code> | <code>body&#42;</code> | Run ONE read-only SQL statement against the Histmersion Postgres/PostGIS store and get columns + rows back as a Markdown table. Use it for the questions &#96;search&#96;/&#96;facets&#96;/&#96;histogram&#96; cannot express — cross-tabulations, counts by two dimensions, set differences. The statement runs in a READ ONLY transaction under a role that can only read, with a statement timeout and caps on rows and cell length, so INSERT/UPDATE/DELETE/CREATE/DROP are refused by Postgres itself; SELECT or WITH only, one statement. Deep time is an int8range of SIGNED years (BCE negative) — read the inclusive upper bound as &#96;upper(period) - 1&#96;. Geometry is PostGIS; use ST&#95;X/ST&#95;Y/ST&#95;AsText. Call &#96;schema&#96; for the tables and their columns. |
| <code>queue&#95;add</code> | <code>research.write</code> | <code>body&#42;</code>, <code>list&#42;</code> | add an item to the tasks or log list (the acquisition list is acquire&#95;add) under an optional topic; a log item given no topic joins today's entry (the UTC date); an item no caller names is the person's |
| <code>queue&#95;delete</code> | <code>research.write</code> | <code>id&#42;</code> | remove an item of any list; the answer is the item as it was |
| <code>queue&#95;list</code> | <code>research.read</code> | <code>all</code>, <code>before</code>, <code>goal</code>, <code>job</code>, <code>limit</code>, <code>list&#42;</code> | a bookkeeping list (tasks or log; the acquisition list is acquire&#95;list): its open items, or every item with all=true; with goal, the items serving that research goal (its own or linked from it); with job, the items that agent run or background job wrote or ticked off; each item with its goals. The log is paged, and the tasks list too when limit or before is given: its newest entries, older ones with before set to the answer's older |
| <code>queue&#95;patch</code> | <code>research.write</code> | <code>body&#42;</code>, <code>id&#42;</code> | change an item of any list: status (open&#124;done&#124;note; done keeps the first completion time), text, topic, reason, goal (an empty one clears it), closedBy (the run that closed it), actor (person&#124;agents) |
| <code>refs</code> | <code>library.write</code> | <code>body&#42;</code> | the reference list a paper deposited, resolved against the corpus |
| <code>rename&#95;article</code> | <code>research.write</code> | <code>body&#42;</code>, <code>slug&#42;</code> | Give an article a new slug — versions, links and every &#91;&#91;old&#93;&#93; in other articles follow. The old slug stays an alias: every read and every write that names it (put, patch, delete, rename, a reference) goes to the record under its new slug, and the answer names the new slug. |
| <code>rename&#95;source</code> | <code>library.write</code> | <code>body&#42;</code>, <code>citekey&#42;</code> | Give a source a NEW citekey — to correct a misleading one (e.g. a year that is not the publication year: page2024&#95;history for a 1959 book → page1959&#95;history). One transaction: the findings are renumbered '&lt;new&gt;#&lt;n&gt;', every table that stores the citekey follows, and every &#91;&#91;old&#93;&#93; link (labels and anchors kept, short forms like &#91;&#91;beckman2025&#93;&#93; included) is rewritten in source notes/summaries. The old citekey stays an alias: every read, URL and &#91;&#91;old&#93;&#93; still resolves to the source. Refused when the new citekey is taken (by a source, or as an old citekey of another source) or is not link-shaped. Use it only to fix an identifier; to change metadata (year, title) use patch&#95;source. |
| <code>repair&#95;acquire</code> | <code>library.write</code> | <code>body&#42;</code> | move the open acquisition items a watcher's sweep created for legal open-access works into that watcher's ingest backlog, remove the ones the corpus holds meanwhile, keep the rest (a person's, a plan's and a currency check's items are never touched); dryRun lists what it would do |
| <code>research&#95;state</code> | <code>library.read</code> | <code>goal</code>, <code>kind</code>, <code>who</code> | The research state: every open item and who acts next. Waiting for the owner, grouped by what to do (decide, download in the browser, borrow, buy or borrow, add an identifier, look at a stuck provider, resume a paused run, do a task); what the agents will handle, grouped by when (now, today, later). Filters: who (owner &#124; agents), goal (a goal's slug), kind (decision &#124; acquisition &#124; task &#124; run) |
| <code>retractions</code> | <code>library.read</code> |  | the local Retraction Watch mirror: its rows and its refresh |
| <code>run&#95;counts</code> | <code>research.read</code> | <code>status</code> | Count durable runs in the given states (every state when none is given) without reading the runs themselves. |
| <code>run&#95;status</code> | <code>research.read</code> | <code>body&#42;</code> | Read one durable run by id, compare runs by compare, or list newest runs using status, pipeline and goal. Checkpoints, usage, costs, warnings and ordered traces are included. |
| <code>schedule</code> | <code>research.read</code> |  | what runs next, per goal: the next firing of each of its managers' crons (UTC), what the last pass started, the items waiting with their place and the limit each waits on, and when the last real scheduler pass ran |
| <code>scheduler</code> | <code>research.read</code> | <code>limit</code> | the central scheduler: its strategy, the places in use, the job types, what the last pass started and the waiting items with why each waits (a dry pass when no real one ran yet), the first limit of them |
| <code>scheduler&#95;strategy</code> | <code>research.write</code> | <code>body&#42;</code> | switch the scheduler's strategy live (goal-first or type-balanced; default goes back to the configured one); kept in the database with who and when |
| <code>scheduler&#95;why</code> | <code>research.read</code> | <code>item&#42;</code> | why one manager item is where it is: by its number, or by the target of an open item |
| <code>schema</code> | <code>library.read</code> |  | List the tables, columns and types that &#96;query&#96; can read (from the live information&#95;schema). Use to check column names before writing SQL — not for searching the corpus. |
| <code>search</code> | <code>library.read</code> | <code>author</code>, <code>from</code>, <code>goal</code>, <code>limit</code>, <code>maxLat</code>, <code>maxLon</code>, <code>minLat</code>, <code>minLon</code>, <code>offset</code>, <code>place</code>, <code>q</code>, <code>sort</code>, <code>status</code>, <code>tag</code>, <code>title</code>, <code>to</code>, <code>topic</code>, <code>verbose</code>, <code>yearFrom</code>, <code>yearTo</code> | Search the corpus. The SOURCE (paper/book) is the unit of every result: each hit lists the findings that made it match (claim, place, period) and why it matched, so you can judge relevance without opening it. Combine free text (&#96;q&#96;) with any filters: &#96;tag&#96; (ALL must be present), &#96;author&#96;/&#96;place&#96; (any of), &#96;topic&#96; (all), &#96;status&#96;, publication years (&#96;yearFrom&#96;/&#96;yearTo&#96;), deep-time overlap (&#96;from&#96;/&#96;to&#96;, signed years — BCE is negative, so 1200 BCE is -1200), a lon/lat box and &#96;goal&#96; (only the sources linked to that goal). A source matches a period/box/place through its own metadata OR any of its findings. Use the &#96;facets&#96; tool FIRST to discover the tag/author/place/topic vocabulary instead of guessing terms; a filter with an unknown tag returns nothing. Page with &#96;limit&#96;/&#96;offset&#96;; &#96;sort&#96; is relevance&#124;cited&#124;period&#124;year&#124;oldest&#124;title. FTS note: an AND is evaluated within one chunk, so &#96;sea peoples pottery&#96; matches only when all three words appear in the same ~4 000-char section of one source. |
| <code>server&#95;restart</code> | <code>settings.write</code> |  | restart a server that runs under its service, for the settings only a restart applies |
| <code>session</code> | <code>instance.read</code> |  | who the request acts as and which permissions it holds |
| <code>set&#95;agent&#95;models</code> | <code>settings.write</code> | <code>body&#42;</code>, <code>role&#42;</code> | save a step role's model chain over config: models in order, each provider:model; the first usable one is used |
| <code>settings</code> | <code>settings.read</code> | <code>prefix</code> | every setting with its default, its value in the file and its effective value |
| <code>settings&#95;write</code> | <code>settings.write</code> | <code>body&#42;</code> | change settings in the settings file, keeping everything else written in it |
| <code>stalls</code> | <code>research.read</code> | <code>days</code> | every unfinished goal with no progress in the given days (agents.autopilot.stall-days), the one reason it stands still and what unblocks it |
| <code>start&#95;run</code> | <code>research.write</code> | <code>body&#42;</code> | Queue a registered server pipeline and return its durable run id immediately. Params is a JSON document as text. Unknown pipelines are refused. |
| <code>update&#95;retractions</code> | <code>library.write</code> |  | start refreshing the local Retraction Watch mirror |
| <code>vacuum</code> | <code>settings.write</code> | <code>body&#42;</code> | vacuum registered database tables in a background job |
| <code>version</code> | <code>instance.read</code> |  | the server's name and version |
| <code>wikirefs</code> | <code>library.read</code> | <code>url&#42;</code> | the DOIs and arXiv ids a Wikipedia article cites, and which the corpus holds |
| <code>work&#95;meta</code> | <code>library.read</code> | <code>id&#42;</code> | a work's normalised metadata by its DOI, arXiv id or citekey |

### Surface exclusions

| operation | reason |
| --- | --- |
| <code>acquire&#95;ingest</code> | a person's ingest, which may turn the legal-only chain off; an agent's is ingest&#95;doi |
| <code>agent&#95;cancel</code> | master exposes the combined run&#95;status MCP tool |
| <code>agent&#95;compare</code> | master exposes the combined run&#95;status MCP tool |
| <code>agent&#95;pause</code> | master exposes the combined run&#95;status MCP tool |
| <code>agent&#95;quota</code> | master exposes no MCP tool for it |
| <code>agent&#95;quota&#95;claude</code> | a runtime report authenticated by a run token or a settings writer |
| <code>agent&#95;resume</code> | master exposes the combined run&#95;status MCP tool |
| <code>agent&#95;runs</code> | master exposes the combined run&#95;status MCP tool |
| <code>agent&#95;show</code> | master exposes the combined run&#95;status MCP tool |
| <code>agent&#95;status</code> | master exposes the combined run&#95;status MCP tool |
| <code>agents&#95;generate</code> | it writes files on the server's disk; master exposes no MCP tool |
| <code>article&#95;lint</code> | master's lint tool combines subjects; its article endpoints serve scripts and the CLI |
| <code>article&#95;lint&#95;fix</code> | master's lint tool combines subjects; its article endpoints serve scripts and the CLI |
| <code>article&#95;note&#95;placement</code> | the CLI follows a note import without parsing YAML on the client |
| <code>article&#95;slugs</code> | the completion list also supplies the CLI's directory export |
| <code>asset&#95;file</code> | figure bytes travel as an HTTP binary response |
| <code>attestation</code> | the attestations and the event links are read with catalogue.read; only the list and the query are MCP tools |
| <code>backup&#95;download</code> | MCP lists archives; binary files are downloaded over HTTP |
| <code>basemap</code> | the basemap's status, fetch and remove are served over REST and the CLI; the tile is REST only |
| <code>basemap&#95;fetch</code> | the basemap's status, fetch and remove are served over REST and the CLI; the tile is REST only |
| <code>basemap&#95;remove</code> | the basemap's status, fetch and remove are served over REST and the CLI; the tile is REST only |
| <code>basemap&#95;tile</code> | a tile is binary: only REST serves it |
| <code>bookmark&#95;add</code> | a person keeps their own bookmarks; an agent reads them and never changes them |
| <code>bookmark&#95;edit</code> | a person keeps their own bookmarks; an agent reads them and never changes them |
| <code>bookmark&#95;remove</code> | a person keeps their own bookmarks; an agent reads them and never changes them |
| <code>bundle&#95;download</code> | bundle files and instance labels are human operations; master exposes no bundle MCP tool |
| <code>bundle&#95;export</code> | bundle files and instance labels are human operations; master exposes no bundle MCP tool |
| <code>bundle&#95;import&#95;file</code> | bundle files and instance labels are human operations; master exposes no bundle MCP tool |
| <code>bundle&#95;instance</code> | bundle files and instance labels are human operations; master exposes no bundle MCP tool |
| <code>bundle&#95;instance&#95;label</code> | bundle files and instance labels are human operations; master exposes no bundle MCP tool |
| <code>bundle&#95;stage</code> | bundle files and instance labels are human operations; master exposes no bundle MCP tool |
| <code>bundle&#95;upload</code> | bundle files and instance labels are human operations; master exposes no bundle MCP tool |
| <code>bundle&#95;verify</code> | bundle files and instance labels are human operations; master exposes no bundle MCP tool |
| <code>calibre&#95;audit&#95;local</code> | the CLI supplies its local provider's metadata over HTTP; file bytes use the existing ingest endpoint |
| <code>calibre&#95;receive</code> | the CLI supplies its local provider's metadata over HTTP; file bytes use the existing ingest endpoint |
| <code>citekeys</code> | the whole list serves pages and scripts; an agent finds a source with search, as on master |
| <code>commands</code> | the command line builds its commands from this answer; MCP lists its tools itself |
| <code>config</code> | the page's drawing values are no agent's concern, and master's MCP tool config is the settings, which the tools settings, settings&#95;write, config&#95;reload and server&#95;restart are |
| <code>delete&#95;article</code> | dropping compiled knowledge is the person's decision; master offered agents no tool for it |
| <code>delete&#95;source</code> | deleting a source is the person's decision, made after reading the dry run; master offered agents no tool for it |
| <code>event&#95;delete</code> | the event put, delete and the jobs need catalogue.write — master had no MCP tool for them; patch&#95;event and event&#95;rename are |
| <code>event&#95;links&#95;of</code> | the attestations and the event links are read with catalogue.read; only the list and the query are MCP tools |
| <code>events&#95;candidates</code> | the event put, delete and the jobs need catalogue.write — master had no MCP tool for them; patch&#95;event and event&#95;rename are |
| <code>events&#95;geo</code> | the events are read with catalogue.read; only the list, the show and the corrections are MCP tools |
| <code>events&#95;import</code> | the event put, delete and the jobs need catalogue.write — master had no MCP tool for them; patch&#95;event and event&#95;rename are |
| <code>events&#95;leads</code> | the events are read with catalogue.read; only the list, the show and the corrections are MCP tools |
| <code>events&#95;rederive</code> | the event put, delete and the jobs need catalogue.write — master had no MCP tool for them; patch&#95;event and event&#95;rename are |
| <code>findings</code> | the map asks it; an agent and the command line page the same findings with geo&#95;when |
| <code>fix&#95;source&#95;format</code> | master's lint tool combines subjects; its source endpoints serve scripts and the CLI |
| <code>get&#95;original</code> | the document travels as a binary upload or download over HTTP |
| <code>goal&#95;delete</code> | deleting a goal is a person's decision; master exposes no MCP tool for it |
| <code>goals&#95;export</code> | the CLI writes GOALS.md through export's meta folder, as master's queue export did; master exposes no MCP tool |
| <code>iiif&#95;image</code> | IIIF renditions travel as HTTP binary responses |
| <code>iiif&#95;info</code> | IIIF is an HTTP image protocol |
| <code>import&#95;article</code> | note imports serve the client file commands and seed; master exposes no MCP import tool |
| <code>import&#95;source</code> | a note comes from a file the person keeps, read back by the CLI; an agent writes a source with put&#95;source, and master offered agents no tool for it |
| <code>ingest&#95;upload</code> | the CLI sends a file of the person's machine; an agent sends a corpus path or base64 through ingest, and master offered re-OCR on the CLI only |
| <code>init</code> | the gazetteer's writes need catalogue.write; they are served over REST and the CLI |
| <code>lint&#95;fix</code> | MCP repairs through the combined lint tool's fix flag, as master's did |
| <code>lint&#95;report</code> | MCP reaches the corpus report through the combined lint tool, as master's did |
| <code>lint&#95;source</code> | master's lint tool combines subjects; its source endpoints serve scripts and the CLI |
| <code>log&#95;problem</code> | an agent asks the log tool with problem alone, which answers the same page |
| <code>manager&#95;delete</code> | deleting a manager is a person's decision; master exposed no MCP tool for it |
| <code>map&#95;tile</code> | vector tiles are binary map resources served over HTTP |
| <code>mark&#95;seen</code> | the web page marks a board's window read when the person opens it; master offered it to no agent and no command |
| <code>media&#95;file</code> | picture bytes travel as an HTTP binary response |
| <code>media&#95;fill&#95;licences</code> | Preserve the existing HTTP and CLI licence-fill operation |
| <code>media&#95;put&#95;cover</code> | the collection cover upload accepts an HTTP binary body |
| <code>media&#95;thumbnail</code> | picture bytes travel as an HTTP binary response |
| <code>merge&#95;ledger</code> | MCP uses the read-only merges tool; saving a session is a human action |
| <code>merge&#95;list</code> | MCP uses the read-only merges tool; saving a session is a human action |
| <code>merge&#95;session&#95;put</code> | MCP uses the read-only merges tool; saving a session is a human action |
| <code>merge&#95;show</code> | MCP uses the read-only merges tool; saving a session is a human action |
| <code>mirror&#95;index</code> | the Markdown mirror is a folder the person keeps; master exposes no mirror MCP tool |
| <code>mirror&#95;note</code> | the Markdown mirror is a folder the person keeps; master exposes no mirror MCP tool |
| <code>note&#95;add</code> | a person keeps their own bookmarks; an agent reads them and never changes them |
| <code>note&#95;edit</code> | a person keeps their own bookmarks; an agent reads them and never changes them |
| <code>note&#95;remove</code> | a person keeps their own bookmarks; an agent reads them and never changes them |
| <code>patch&#95;attestation</code> | the attestation patch is REST and CLI only; master had no patch tool |
| <code>periods&#95;fetch</code> | the timeline presets are read with catalogue.read; seeding, importing and fetching are writes |
| <code>periods&#95;import</code> | the timeline presets are read with catalogue.read; seeding, importing and fetching are writes |
| <code>periods&#95;seed</code> | the timeline presets are read with catalogue.read; seeding, importing and fetching are writes |
| <code>places&#95;build&#95;hierarchy</code> | the gazetteer's writes need catalogue.write; they are served over REST and the CLI |
| <code>places&#95;fetch</code> | the gazetteer's writes need catalogue.write; they are served over REST and the CLI |
| <code>places&#95;import</code> | the gazetteer's writes need catalogue.write; they are served over REST and the CLI |
| <code>places&#95;load</code> | the gazetteer's writes need catalogue.write; they are served over REST and the CLI |
| <code>places&#95;rebuild</code> | the gazetteer's writes need catalogue.write; they are served over REST and the CLI |
| <code>put&#95;assets</code> | the legacy upload is an HTTP JSON body of base64 files |
| <code>put&#95;event</code> | the event put, delete and the jobs need catalogue.write — master had no MCP tool for them; patch&#95;event and event&#95;rename are |
| <code>queue&#95;export</code> | the CLI reaches the queue files as a whole directory, as on master: export writes the meta folder and queue import &lt;dir&gt; reads it back; master exposes no MCP tool |
| <code>queue&#95;import</code> | the CLI reaches the queue files as a whole directory, as on master: export writes the meta folder and queue import &lt;dir&gt; reads it back; master exposes no MCP tool |
| <code>quick&#95;search</code> | the page's search box asks it; an agent and the command line search with search |
| <code>reading</code> | what a person has read guides their own pages and commands; master offered no agent a reading tool |
| <code>reading&#95;opened</code> | a person keeps their own bookmarks; an agent reads them and never changes them |
| <code>reading&#95;set</code> | a person keeps their own bookmarks; an agent reads them and never changes them |
| <code>reading&#95;unread</code> | what a person has read guides their own pages and commands; master offered no agent a reading tool |
| <code>refresh&#95;agent&#95;quota</code> | master exposes no MCP tool for it |
| <code>reindex</code> | Corpus reindexing is an operator maintenance workflow |
| <code>reocr&#95;source</code> | the CLI sends a file of the person's machine; an agent sends a corpus path or base64 through ingest, and master offered re-OCR on the CLI only |
| <code>reset&#95;agent&#95;allowance</code> | master exposes no MCP tool for it |
| <code>reset&#95;agent&#95;models</code> | master exposes no MCP tool for it |
| <code>resolve</code> | the page's identifier links ask it; agents read a source or an article by its own tool |
| <code>resolve&#95;edges</code> | a put or patch resolves the edges it writes; this sweep follows a batch of writes, and master offered agents no tool for it |
| <code>restore</code> | Restoring a database requires explicit operator confirmation |
| <code>seed&#95;notes</code> | the corpus folder is a server-side tree the person keeps; master exposes no seed MCP tool |
| <code>set&#95;agent&#95;allowance</code> | master exposes no MCP tool for it |
| <code>set&#95;agent&#95;fallthrough</code> | master exposes no MCP tool for it |
| <code>set&#95;agent&#95;quota</code> | master exposes no MCP tool for it |
| <code>site&#95;types&#95;refine</code> | the gazetteer is read with catalogue.read; the hand-curated writes need catalogue.write |
| <code>source</code> | the record as JSON serves pages and scripts; an agent reads a source with get&#95;source |
| <code>source&#95;aliases</code> | the whole list serves pages and scripts; an agent finds a source with search, as on master |
| <code>source&#95;articles</code> | the reading pane lists a source's citing articles; get&#95;source's view lists them for agents |
| <code>ui&#95;counters</code> | the web page's header polls the boards' badges; master offered them to no agent and no command |

### Bundled agent roles and tool grants

These definitions restrict embedded agents independently of the public MCP catalogue.

| definition | role | tools |
| --- | --- | --- |
| <code>acquisition-ranker</code> | <code>planner</code> |  |
| <code>article-cold-reader</code> | <code>cold-reader</code> |  |
| <code>article-fixer</code> | <code>fixer</code> | <code>check&#95;edits</code>, <code>get&#95;source</code>, <code>neighbors</code>, <code>passages</code>, <code>query</code>, <code>search</code> |
| <code>article-planner</code> | <code>planner</code> | <code>article&#95;coverage</code>, <code>facets</code>, <code>get&#95;article</code>, <code>get&#95;source</code>, <code>search</code> |
| <code>article-rules-reviewer</code> | <code>reviewer</code> | <code>article&#95;coverage</code>, <code>get&#95;source</code>, <code>neighbors</code>, <code>passages</code>, <code>query</code>, <code>search</code> |
| <code>article-skeptic</code> | <code>skeptic</code> | <code>followups</code>, <code>get&#95;source</code>, <code>neighbors</code>, <code>passages</code>, <code>query</code>, <code>search</code> |
| <code>compile-extractor</code> | <code>extractor</code> |  |
| <code>compile-writer</code> | <code>writer</code> | <code>check&#95;edits</code> |
| <code>enrich-classify</code> | <code>extractor</code> | <code>facets</code>, <code>search</code> |
| <code>enrich-findings</code> | <code>extractor</code> |  |
| <code>enrich-notes</code> | <code>extractor</code> |  |
| <code>filter-inferrer</code> | <code>planner</code> | <code>facets</code>, <code>get&#95;article</code>, <code>get&#95;source</code>, <code>search</code> |
| <code>goal-planner</code> | <code>planner</code> | <code>facets</code>, <code>get&#95;source</code>, <code>search</code> |
| <code>hint-reader</code> | <code>planner</code> |  |
| <code>probe</code> | <code>probe</code> | <code>get&#95;source</code> |

| role | definitions |
| --- | --- |
| <code>cold-reader</code> | <code>article-cold-reader</code> |
| <code>extractor</code> | <code>compile-extractor</code>, <code>enrich-classify</code>, <code>enrich-findings</code>, <code>enrich-notes</code> |
| <code>fixer</code> | <code>article-fixer</code> |
| <code>planner</code> | <code>acquisition-ranker</code>, <code>article-planner</code>, <code>filter-inferrer</code>, <code>goal-planner</code>, <code>hint-reader</code> |
| <code>probe</code> | <code>probe</code> |
| <code>reviewer</code> | <code>article-rules-reviewer</code> |
| <code>skeptic</code> | <code>article-skeptic</code> |
| <code>writer</code> | <code>compile-writer</code> |

<!-- END MCP REFERENCE -->

## Embedded agents (off unless the server enables them)

A CLI step (`claude-code`, `codex`, `opencode`) reaches a second, read-only MCP endpoint,
**`<public-url>/mcp/agent`**, with a **run token** the server issues for that one step: the endpoint
answers only to a live token and serves only the tools of the step's agent definition (`/mcp/agent/<agent>`;
the agent tools are `get_source`, `passages`, `search`, `facets`, `neighbors`, `query`, `get_article`, `followups`
without `apply`, `check_edits` and `article_coverage`). It is not meant for an interactive client.
