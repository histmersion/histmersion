# The MCP surface redesigned for the agents that use it (proposal, after M9)

Status: **proposal**, 2026-12-22, for the owner's decision. Nothing here is built. It assumes M9 has landed
(the engine, the toolbox and the agent MCP endpoint), and it changes no operation: every tool below is a projection
of operations the registry already declares, or of a small number of batched forms of them (§5.3).

Why now: the owner's decisions of 2026-12-22 make MCP tool names, CLI commands and REST shapes free ("a means to a
goal"; `git show milestone-reaudit:rewrite/milestone-status.md`, lines 11–13). That lifts decision D6(a)
(`../README.md` line 63: names and meaning kept), which is why next's MCP has so far reproduced master's tools one
operation at a time. The research workspace's skills are rewritten at the cut-over anyway (`../migration.md` §5
step 7), so the cut-over is the cheapest moment to change what they call.

Contents: §1 what exists (next, master, the agent toolbox, the skills), §2 the problems with evidence, §3 published
guidance, §4 design rules, §5 the proposed tools and their mapping onto operations, §6 roles, skills and generation,
§7 the migration path and its tests, §8 risks, §9 open questions. Appendix A lists every tool next offers today.

## 1. What exists

### 1.1 next: one MCP tool per operation, generated

- **Mechanism.** A catalogue (`api.kernel.operation.Catalogue`, `modules/wire-kernel/.../operation/Catalogue.scala`)
  declares operations; each carries `surfaces` (`Surfaces.All` or `Surfaces.Only(…, Rationale)`) and its permission
  (`Requires[Permission.X]`). `Registry.tools` (`modules/operations/.../registry/Registry.scala`, `def tools`) turns
  every operation offered on `Surface.Mcp` into a `Tool` (`Tool.of`, `Tool.scala:104`): the tool's **name is the
  operation id**, its description the catalogue's `guidance` or else the summary, its input schema is built from the
  Tapir endpoint's inputs (path captures and query parameters become top-level arguments; a request body becomes one
  argument named `body`, `Tool.scala:102,149`).
- **Call path.** A tool call is turned back into an HTTP request and answered in process by the REST endpoint
  (`Tool.request`, `Tool.scala:36–87`; `Registry.mcp` builds `InProcess(rest, …)`), then rendered as Markdown through
  the catalogue's `Rendered` (or returned as raw JSON when a catalogue gives `Tool.Rendering.json`).
- **Listing.** `/mcp` lists only the tools whose permission the principal holds (`Mcp.permitted`, `Mcp.scala:245`).
  Composition: `server/Composition.scala:1431` (`def tools`, one `registry.tools[…]` line per catalogue) and `:1480`
  (`registry.mcp`, `registry.gatedMcp`).
- **Limits.** One cap for every answer, `mcp.result-max-chars` (100 000) and one for arguments
  (`mcp.arguments-max-chars`), `reference.conf:529–534`; a longer answer is cut with one generic trailer, "ask for
  less: the tool's own paging (offset, chars, limit, before) or a narrower filter" (`Mcp.scala:178–190`).
- **Errors.** A refusal is `ToolResult.error(text)`: the problems' sentences joined by newlines, no structured
  content (`Mcp.scala:137,167`; `Tool.scala:122–123`). `outputSchema` and `annotations` are always `None`
  (`Mcp.scala:130–131,158–159`).
- **Count.** The generated reference (`docs/user-guide/reference/mcp-tools.md`, block "MCP REFERENCE",
  `tools/gen-reference-docs.sh`) lists **153 tools** at `c3864879f3`, plus **109 operations excluded** from MCP, each
  with its rationale. M9's branch (`m9-s9-snap`) adds `start_run`, `run_status`, `list_approvals`,
  `approval_digest`, `decide_approval` and `decide_approvals`: **159**. M9's later slices add the managers, the
  scheduler, the goal schedules and the activity list, so the human `/mcp` will pass 165.
- **By permission** (the 153): library.read 30, library.write 21, catalogue.read 18, settings.read 14,
  research.read 14, settings.write 12, research.write 11, catalogue.write 8, media.read 8, instance.read 7,
  media.write 7, personal.read 3.

Appendix A lists every tool with its operation, arguments and permission.

### 1.2 next: the agent toolbox, a second projection written by hand

The embedded agents do not see `/mcp`. A run token opens `/mcp/agent/<definition>` (`Mcp.gated`, `Mcp.scala:74`),
which offers that definition's tools only. They are **ten contributions written by hand**
(`domain.library.agents.LibraryAgentTools`, 279 lines; `domain.research.agents.ResearchAgentTools`, 104 lines),
with their own compact inputs (`api.library.agents.LibraryToolInput`), one-sentence descriptions, and per-tool
output shaping with a tool-specific read-on hint (`ToolResultCap`: `agents.tools.result-max-chars` 8 000,
`body-chars` 4 000, `query-max-rows` 50; `reference.conf:1692–1696`). The definitions' grants are types
(`AgentDefinition[(GetSource, Passages, …)]`, `modules/automation/model/.../agents/AgentDefinition.scala`), lent per
step by `Toolbox.lent` (`Toolbox.scala`), as `agents.md` §2 designed.

| definition | role | tools |
|---|---|---|
| article-fixer | fixer | get_source, passages, neighbors, search, query, check_edits |
| article-planner | planner | search, facets, get_article, article_coverage, get_source |
| article-rules-reviewer | reviewer | get_source, passages, neighbors, search, query, article_coverage |
| article-skeptic | skeptic | get_source, passages, neighbors, search, query, followups |
| compile-writer | writer | check_edits |
| enrich-classify | extractor | facets, search |
| filter-inferrer | planner | search, facets, get_article, get_source |
| goal-planner | planner | search, facets, get_source |
| probe | probe | get_source |
| the other six | — | none |

So next already has **two projections of the same controllers**: a generated one that is wide and shaped like
REST, and a hand-written one that is narrow and shaped for agents. The redesign makes the second shape the only one
for research work and generates it.

### 1.3 master, for comparison

Master offers **83 tools** on `/mcp` (`../inventory/mcp-tools.md`) and the same ten agent tools. Master's tools were
curated by hand and several take an `action`: `config` (get/set), `queue` (list/add/patch/…), `goals`, `agent_state`,
`job_control`, `archive`, `collection`, `merges`, `manager`, `scheduler`. Next split each into one tool per operation
(e.g. `collection` → 12 `collection_*` plus 3 `calibre_*`; `queue` → 4 `queue_*` plus `acquire_*`), so 89 of next's
names are not master's, and 13 of master's are not next's: `activity`, `archive`, `collection`, `config`,
`goal_schedule`, `ingest`, `job_control`, `job_status`, `manager`, `ping`, `queue`, `rename_label`, `scheduler`.
Two of those are capability gaps today (`ingest` of a local file, `rename_label`; milestone status item 2).

### 1.4 How agents are told to use the tools

- Canonical texts: `agents/*.md` (15 definitions, 4 shared fragments) and `skills/*/SKILL.md` (19 skills), with
  tools named as `{{tool:x}}` placeholders the generator renders per runtime (master: `AgentDefinitions.render`;
  next: `domain.automation.agents.generation`).
- The skills name 31 distinct tools. **Five do not exist on next**: `archive` (import-archive), `ingest` (bookkeeping,
  import-file), `job_status` (ingest-paper, import-archive, import-calibre, import-file), `manager` (ingest-paper,
  update-topic, import-archive, import-calibre, import-file), `queue` (bookkeeping, trailhead, import-file). Nothing
  checks a placeholder against the tool list.
- The skills also teach **master's argument names**: `skills/histmersion-query/SKILL.md` gives the filter as `query`,
  `tags`, `authors`, `places`, `topics`; next's `search` takes `q`, `tag`, `author`, `place`, `topic`. The same skill
  says "29 tools exist" and "13 corpus-integrity rules".
- `agents/_shared/review-common.md` already carries the lessons of the run logs as prose: read narrowly, "each result
  is re-sent on every later turn", "a query names its rows, never a whole table", "never page through a body to find
  a term". Prose that a tool shape could make unnecessary.

## 2. Problems an agent hits, with evidence

The figures in this section were read on 2026-12-22 from the live (master) database's `agent_messages` and
`agent_steps` through the read-only `query` tool; sampled figures say so.

**P1. Too many tools, many near-duplicates.** 159 tools on next's `/mcp` (153 + M9), against 83 on master. Clusters
that are one intent: reading one place (`place`, `place_children`, `place_footprints`, `place_links`, `place_tree`,
`place_names`, `place_overrides`); one goal (`goal`, `goal_view`); one source (`get_source`, `export_source`,
`assets`, `get_asset`); one article (`get_article`, `export_article`, `article_coverage`, `article_review`,
`article_versions`, `article_version`); a job (`job`, `job_cancel`, `job_pause`, `job_resume`); the filter tools
(`search`, `geo_when`, `facets`, `histogram`, `list_articles`) which take the same 17-field filter. Every turn of an
interactive session re-sends the tool list, or the client hides it behind a tool search (Claude Code defers MCP tools
when there are many; this session's own `mcp__histmersion__*` tools arrived deferred), where only the name and
description are there to find the right one. Master's 23-tool snapshot
(`modules/server/src/test/resources/contract/master-4bbd94b98/mcp-tools.json`) is 46 496 characters, 2 022 a tool;
at that density next's list is around 300 000 characters (an estimate; the generated schemas are not measured).

**P2. Inconsistent naming.** 27 names are verb first (`get_source`, `put_goal`, `create_asset_link`, `add_place`,
`decide_approval`), at least 44 noun first (`place_name_add`, `acquire_add`, `queue_delete`, `goal_unlink`,
`job_cancel`, `candidates_mark`), the rest bare nouns that are sometimes a list (`places`, `goals`, `media`) and
sometimes one record (`place`, `goal`, `event`, `note`). Create is `put_`, `add_`, `create_` or `_add`; delete is
`delete_`, `_delete`, `_remove` or `_unlink`. An agent cannot guess a name from another one.

**P3. One research step takes many calls.** Per step (10 % sample of the last 45 days' steps):

| step | steps | tool calls (avg / max) | input tokens (avg) |
|---|---:|---:|---:|
| fixer-1 | 116 | 37.2 / 266 | 480 405 |
| skeptic-1 | 115 | 27.9 / 116 | 222 304 |
| skeptic-3 | 86 | 25.4 / 55 | 196 196 |
| rules-1 | 131 | 12.5 / 30 | 114 393 |
| propose | 802 | 7.6 / 102 | 46 124 |

Totals since the agents started: search 132 794 calls, get_source 124 598, passages 90 686, neighbors 34 564,
article_coverage 15 674, get_article 5 882, followups 4 344, check_edits 2 762, query 1 572, facets 1 256.
The tool-to-tool transitions inside review and propose steps (10 % sample) are dominated by **the same tool again**:
search→search 5 853, get_source→get_source 4 703, passages→passages 3 134, neighbors→neighbors 1 430, against at
most 720 for any change of tool. The inputs show why: one question asked of many sources, one call each —

```
passages {"citekey":"warbinek2024_maliya","query":"bilingual","context":500,"limit":2}
passages {"citekey":"vandemieroop2015_neareast","query":"bilingual","context":500,"limit":2}
passages {"citekey":"watkins1995_dragon","query":"bilingual","context":500,"limit":2}
passages {"citekey":"zangger2019_celestial","query":"bilingual","context":500,"limit":2}
neighbors {"citekey":"olander2022_ielanguage","kinds":["challenges","refutes","updates","superseded_by"]}
neighbors {"citekey":"haber2015_genetic","kinds":["challenges","refutes","updates","superseded_by"]}
… (the same for every cited source)
```

and the skeptic's searches for sources the article does not cite are written as negated phrases
(`"kinship" -"methodology" -"Indo-European" -"DNA"`), because no filter says "not cited by this article".
Master's commit `f026fc5de4` (2026-10-16) measured the cost: "every request of a step re-sends the fixed prompt and
every earlier tool result, so a step costs (fixed prompt + results so far) × requests"; it then moved the cited
sources' statuses into the brief instead of letting agents query for them.

**P4. Large outputs, generic truncation.** On `/mcp` the one cap is 100 000 characters, about four times what the
agent toolbox allows a call (8 000), with a trailer that names every tool's paging at once. Paging differs by tool:
`offset`/`limit` (search), `offset`/`chars` (get_source), `before` cursors (log, approvals), `rows` (archive_search),
none (place_names, contradictions). Observed today: a `query` that hits the statement timeout answers the error
**plus a 16 000-character schema dump** of all 92 tables. History: `eed6226d15` ("compact descriptions, only the
parameters steps use") and `f026fc5de4` (result caps; "211 of 1,012 batches were cut at ~41,600 characters and then
re-sent on every later request") had to fix this for the agent toolbox; the human `/mcp` has neither fix.

**P5. Unclear errors.** Next returns refusals as plain sentences (`Mcp.scala:167`); master's `1a415c181a` (G116) had
made them `isError` with `structuredContent` `{problems, code}`, so a client could branch on the case. Next lost
that. No refusal suggests the near match (an unknown citekey, a tag not in the vocabulary, an argument named `tags`
instead of `tag`): the agent has to call `search` or `facets` to find what it should have typed.

**P6. Permissions an agent cannot predict.** The listed permission is not always the one required: `lint` is listed
`settings.read` and needs `settings.read` plus all four area reads (`../migration.md` §6, line 183); `merge_apply`
needs `settings.read` and `settings.write`. `followups`, `refs` and `assess` are `library.write` because they record
what they find, so the skeptic's read-only question "who cites this?" needs a write grant on `/mcp` (the agent tool
calls it "followups without apply"). No tool carries MCP's `readOnlyHint`/`destructiveHint` annotations, so a client
cannot tell `put_source` (erases what is omitted) from `get_source` without reading prose.

**P7. Shapes leak from REST.** A tool's JSON request sits under `body` (25 tools take nothing else), path captures and
query parameters beside it; whether `slug` goes at the top or inside `body` depends on the REST route. Every call is
serialised to an HTTP request and parsed again (`Tool.request`), which is also why the inputs look like this.

**P8. Instructions drift from the tools.** §1.4: five placeholder names and the filter's argument names in the skills
are wrong for next, and nothing fails.

## 3. Published guidance this proposal follows

1. Anthropic, *Writing effective tools for agents — with agents* (engineering blog, 11 Sep 2025, re-read for this
   document): do not merely "wrap existing software functionality or API endpoints"; build a few tools for high-impact
   workflows and consolidate steps that go together; "too many tools or overlapping tools can also distract agents";
   namespace related tools; return "only high signal information" and readable names over opaque ids; a
   `response_format` (concise/detailed) parameter, concise using about a third of the tokens; pagination, filtering and
   truncation with sensible defaults (Claude Code caps a tool response at 25 000 tokens by default), and when
   truncating, steer the agent towards narrower calls; errors "specific and actionable"; unambiguous parameter names;
   evaluate with realistic multi-step tasks, tracking accuracy, tool calls, tokens and tool errors.
2. The MCP specification, 2025-06-18, *Server: Tools* (re-read): `structuredContent` with an optional `outputSchema`
   (and the serialised JSON in a text block too); errors in "invalid input data" and business logic are tool results
   with `isError: true`, so the model sees them and can correct itself, not JSON-RPC errors; tools may return
   `resource_link`s; `tools/list` pages and `listChanged` notifies; the schema's `ToolAnnotations` (`readOnlyHint`,
   `destructiveHint`, `idempotentHint`, `openWorldHint`) are hints a client "MUST consider untrusted unless they come
   from trusted servers".
3. Anthropic, *Building effective agents* (Dec 2024), appendix on the agent–computer interface: design tools so
   mistakes are hard ("poka-yoke"), and test how the model uses them.
4. From memory, not re-fetched for this document (the owner may want them checked before citing further): Anthropic's
   *Code execution with MCP* (Nov 2025: progressive disclosure, filtering data before it reaches the model; the same
   idea as TACIT, `agents.md` §3) and its advanced tool use features (deferred tool loading behind a tool search, tool
   input examples); GitHub's MCP server *toolsets* (only the enabled groups of tools are listed); OpenAI's
   function-calling guidance to keep the number of functions small and use enums.

## 4. Design rules for the new surface

R1. **A tool is an intent, an operation is an implementation.** A tool's input names *what the agent wants*; its
dispatch maps that input to one operation call, or to a fixed list of read calls (§5.3). It contains no domain rule,
no SQL, no rendering of its own: the operations' handlers and `Rendered` Markdown do the work, exactly once
(AGENTS.md "One implementation per operation" holds).

R2. **Few tools, grouped in toolsets.** A research session sees about ten tools; curation, acquisition, automation and
administration are toolsets a client enables (§5.1). The administration toolset stays the generated
one-tool-per-operation projection of today, so nothing becomes unreachable.

R3. **One naming rule.** Reads are bare verbs (`search`, `read`, `related`, `passages`, `tally`); writes are
`save_<entity>`, `link`, `rename`, `remove`; a toolset's tools share its noun where they act on it (`runs`,
`approvals`). No `get_`, `put_`, `add_`, `create_`.

R4. **One way to name a record.** Every record is a reference `<kind>:<key>` (`source:renfrew1987_archaeology`,
`article:sea_peoples`, `place:pleiades-579885`, `event:…`, `period:…`, `goal:…`, `picture:<uid>`,
`figure:<citekey>/<name>`, `job:…`, `run:…`, `approval:…`, `item:<id>`). Every answer prints references in that form, so
an answer's reference is the next call's input. Old keys resolve through the alias tables; resolution already exists
as the `resolve` operation (`api.research.resolve.ResolveOperations`).

R5. **Batch where agents repeat.** Inputs that name records take a list (`refs`, 1–20) and answer per record under one
budget (P3).

R6. **One paging and budget scheme.** Every list answers with a first line `N of TOTAL · next: <cursor>`; `cursor` is
opaque and `limit` bounded; every tool takes `detail: brief | standard | full` and an optional `budget` (characters)
below the server's cap. A cut never splits a record; the trailer is the tool's own next call
(`read {refs:[…], cursor:"…"}`), not a list of every tool's paging.

R7. **Structured, steering errors.** A refusal is `isError: true` with `structuredContent` `{problems:[{outcome,
group, case, field?, message, hint?, suggestions?}]}` and the same sentences as text; an unknown key, citekey, slug,
tag or argument name suggests the nearest accepted values; an invalid argument is a tool result, never a JSON-RPC
error; a failure never appends unrelated context (the 16 000-character schema of P4).

R8. **Permissions you can read.** `tools/list` lists a tool when at least one of its kinds or parts is callable; the
description lists each kind with its permission; the annotations come from the operations (`readOnlyHint` when every
target is a read, `destructiveHint` for replace and remove, `idempotentHint` from G124, `openWorldHint` for upstream
calls); a refusal for a missing permission names it (`Forbidden(library.write)`). Reads never need a write grant: an
operation that reads *and* records is split into the read and a separate record step.

R9. **Generated, not written.** Input schemas come from Kindlings-derived wire types (enums and bounds in the schema,
G115); descriptions from the typed operation docs (one filter description, as `FilterDocs` did on master); tool
names in skills and agent bodies are checked at build time.

## 5. The proposed tool set

### 5.1 Toolsets

| toolset | who gets it | tools |
|---|---|---|
| `research` (default) | every interactive session; the embedded roles take subsets | `search`, `tally`, `read`, `related`, `passages`, `places`, `sql`, `check`, `memory` |
| `curation` | sessions that write the corpus (the compile and ingest skills) | `save_source`, `save_article`, `save_goal`, `save_place`, `save_event`, `save_figure`, `link`, `rename`, `worklist`, `repair` |
| `acquisition` | the acquisition skills | `discover`, `acquire`, `candidates` |
| `automation` | the person's session | `runs`, `approvals`, `managers` |
| `admin` | the person, rarely | today's generated per-operation tools for instance, settings, jobs, backups, maintenance, bundles, merges, log, plugins, data (Appendix A's `settings.*` and `instance.read` rows) |

How a client picks toolsets is open question Q2 (a path per toolset, `/mcp/research`, or one path with a
`toolsets` query parameter; the generated `.mcp.json` names them).

### 5.2 The tools and the operations each projects

Each row is complete for the research and curation toolsets; operation names are `<Catalogue>.<Case>`.

| tool | input (beyond `detail`, `budget`, `cursor`, `limit`) | dispatches to | replaces |
|---|---|---|---|
| `search` | `kind: sources (default) \| findings \| articles \| goals`; `filter` (the one shared filter: `q`, `tags`, `topics`, `status`, `authors`, `places`, `from`/`to`, `published` years, `box`); new: `cited: { by: article:…, not: true }` | `SearchOperations.Sources`, `SearchOperations.Spots`, `ArticleOperations.ListArticles`, `GoalOperations.ListGoals` | `search`, `geo_when`, `list_articles`, `goals` |
| `tally` | `by: tags \| topics \| authors \| places \| status \| time \| tree`, `filter`, `prefix` | `SearchOperations.Labels`, `SearchOperations.Timeline` (with `by`, `depth`) | `facets`, `histogram`, `search groupBy` |
| `read` | `refs` (1–10), `parts` per kind (source: `summary`, `findings`, `notes`, `toc`, `body`, `figures`, `note-file`; article: `body`, `summary`, `coverage`, `review`, `versions`, `version:<id>`, `note-file`; place: `record`, `children`, `tree`, `footprints`, `links`, `names`, `overrides`; …), `body: {heading \| offset, chars}` | `LibraryOperations.ShowView`, `.ExportSource`; `ArticleOperations.GetArticle`, `.CoverageOf`, `.ArticleReview`, `.ArticleVersions`, `.ArticleVersion`, `.ExportArticle`; `PlacesOperations.Show`, `.Children`, `.Tree`, `.Footprints`, `.Links`, `.Names`, `.Overrides`; `EventsOperations.Show`; `PeriodsOperations.Show`; `GoalOperations.ViewGoal`; `PictureOperations.Show`; `AssetOperations.Figures`, `.Detail`; `PersonalOperations.ShowNote`; `AcquisitionOperations.Why`; `JobsOperations.Show`; M9's run and approval reads; `ResolveOperations` for every ref | `get_source`, `export_source`, `get_article`, `export_article`, `article_coverage`, `article_review`, `article_versions`, `article_version`, `place`, `place_*` reads, `event`, `period`, `goal`, `goal_view`, `get_media`, `assets`, `get_asset`, `note`, `acquire_why`, `job` |
| `related` | `refs` (1–20), `relations: disagreement \| citations \| all \| articles \| attestations \| figures \| events`, `depth` (graph) | `LibraryOperations.Neighbors`, `.ShowGraph`, `.ShowContradictions`, `ArticleOperations.SourceArticles`, `EvidenceOperations` (attestations, event links), `AssetLinkOperations.List` | `neighbors`, `graph`, `contradictions`, `attestations`, `event_links` (read), `asset_links` |
| `passages` | `q`, `regex`, `context`, `perSource`; `refs` (1–20 sources) **or** `filter` (the first N sources it finds) | `LibraryOperations.ShowPassages` (batched, §5.3) | `passages` |
| `places` | `kind: place \| event \| period \| picture`, `q`, `at` (year), `from`/`to`, `area`, `kinds` | `PlacesOperations.Search`, `.Geo`; `EventsOperations.Events`; `PeriodsOperations.Search`; `PictureOperations.List`, `.Geo`, `.Facets` | `places`, `places_geo`, `events`, `periods`, `media`, `media_geo`, `media_facets` |
| `sql` | `sql` or `describe: true` | `QueryOperations.Run`, `.Schema` | `query`, `schema` |
| `check` | `article: <slug>` with `edits` (dry run) or nothing (its lint); `source: <citekey>`; `rules` (corpus); later `text` | `ArticleOperations.CheckDraft`, `LintOperations.Tool` (read form) | `check_edits`, `lint` (without `fix`) |
| `memory` | `key`, `value` (absent: read; `null`: delete), or nothing (list) | `AgentStateOperations.*` | `agent_state`, `agent_state_list`, `put_agent_state`, `delete_agent_state` |
| `save_source` | `citekey`, `mode: patch (default) \| replace \| create`, `revision` (G85), the source or patch, `strict` | `LibraryOperations.PatchSource`, `.PutSource` | `put_source`, `patch_source` |
| `save_article` | as `save_source` | `ArticleOperations.PatchArticle`, `.PutArticle` | `put_article`, `patch_article` |
| `save_goal` | as `save_source` | `GoalOperations.PatchGoal`, `.PutGoal` | `put_goal`, `patch_goal` |
| `save_place` | `ref` or a new point; `kind`, `period`, `point`, `names: {add, remove}` | `PlacesOperations.AddPlace`, `.Override`, `.NameAdd`, `.NameRemove` | `add_place`, `place_override`, `place_name_add`, `place_name_remove` |
| `save_event`, `save_figure` | `ref`, `revision`, the patch | `EventsOperations.Patch`; `AssetOperations.Patch` | `patch_event`, `patch_asset` |
| `link` | `from`, `to`, `relation`, `passage?`, `note?`, `remove: true` | `GoalOperations.LinkGoal`, `.UnlinkGoal`; `AssetLinkOperations.Create`, `.Delete`; `EvidenceOperations` put/delete attestation and the event-link decisions | `goal_links`, `goal_unlink`, `create_asset_link`, `delete_asset_link`, `put_attestation`, `delete_attestation`, `event_links_apply` |
| `rename` | `ref`, `to` | `LibraryOperations.RenameSource` and the article, goal, event and place renames | `rename_source`; closes the `rename_label` gap |
| `worklist` | `list: tasks \| log \| acquire`, `add`, `update: {item, …}`, `remove: item`, `goal`, `who` | `QueueOperations.*`, `AcquisitionOperations.Add`, `.List`, `.State` | `queue_*`, `acquire_add`, `acquire_list`, `research_state` |
| `repair` | `article` \| `source` \| `rules` | `LintOperations.Tool` with `fix` | `lint fix: true` |
| `discover` | `q` with `in: literature \| archive \| collection:<name>`; or `work: <doi \| arXiv \| citekey>` with `want: meta \| references \| citing \| assessment \| wikipedia-refs`; never writes | `DiscoveryOperations.Discover`, `.Meta`, `.References`, `.Followups`, `.Assess` (read forms, §5.3), `.Wikirefs`; `CollectionsOperations` searches and infos | `discover`, `work_meta`, `refs`, `followups`, `assess`, `wikirefs`, `archive_search`, `archive_info`, `collection_search`, `collection_info`, `collection_list` |
| `acquire` | `work` (legal chain only), `archive`, `collection` + entry, `record: assessment \| references \| citing`, `recheck` | `AcquireOperations.AgentIngest`, `CollectionsOperations` imports, the recording forms of `.Assess`/`.References`/`.Followups`, `RecheckOperations.Run` | `ingest_doi`, `archive_import`, `collection_import`, `acquire_recheck`, the recording halves of `refs`/`followups`/`assess` |
| `candidates` | `goal`, `state`, `mark`, `sweep` | `AcquisitionOperations.Candidates`, `.Mark`, `.Watches`; `SweepOperations.Run` | `candidates*`, `candidate_watches` |
| `runs`, `approvals`, `managers` | M9's run, approval, manager and scheduler operations | M9 catalogues | `start_run`, `run_status`, `*_approval*`, master's `manager`, `scheduler` |

The collection writes (`collection_link`, `_push`, `_set`, `_sync`, `_update`, `_update_all`, the `calibre_*` CLI
helpers), the media imports and covers, the bundle and merge tools and the jobs' controls stay in `admin` as they are.

### 5.3 What the tools need from the operations

The rule is R1: a tool calls operations. Four changes to operations follow from it; each is an ordinary operation
change (REST and CLI get it too) in its owner's area, with its contract suites:

1. **Batched reads.** `ShowPassages`, `Neighbors` and `ShowView` take a non-empty list of citekeys
   (`NonEmptyVector[Citekey]`, at most 20) and answer per source; the single form is the list of one. The CLI gains
   `histmersion passages "<q>" ck1 ck2 …` for free. (Alternative, if the owner prefers no operation change: the tool's
   dispatch issues one call per ref. That is allowed by R1 because it is a fixed fan-out of reads, but it keeps the
   cost in the server and not in the model only.)
2. **The "not cited by" filter.** The shared filter gains `cited: {by: <slug>, not: Boolean}`, so the skeptic's
   negated-phrase searches (P3) become `search {filter:{…, cited:{by:"x", not:true}}}`. This is a library filter
   change (`FilterSql`), with its normalisation law in `library-verified` (`../roadmap.md` M3).
3. **Read and record split.** `Followups`, `References` and `Assess` become a read (library.read, nothing stored) and
   a record operation (library.write), so P6's grant problem disappears and the skeptic's `followups` is a plain read.
4. **Resolution of every reference kind.** `ResolveOperations` resolves the `<kind>:<key>` grammar of R4 for every
   kind `read` accepts, including old keys.

### 5.4 The projection in the `operations` module

```scala
package com.histmersion
package operations.tools

final case class ToolDeclaration[In](
    name: Tool.Name,
    toolsets: NonEmptyVector[Toolset],
    input: Tool.Input[In],
    dispatch: In => Either[Problems, NonEmptyVector[Tool.Call]],
    shaping: Tool.Shaping
)

final case class Call[Op[_, _], I, O](catalogue: Catalogue[Op], handlers: Handlers[Op], operation: Op[I, O], input: I)
```

- `dispatch` is pure, so every tool's mapping is unit-tested without a server (input → calls).
- Execution goes **straight to `Handlers.answerFrom`** with a `Caller(principal, Surface.Mcp, requested)`, not through
  an HTTP request re-parsed in process (`Tool.request`); the `body` wrapper of P7 disappears with it, and the
  admission, attribution and permission checks are the handler's, as they are for REST.
- Rendering is the operation's own `Rendered.markdown`; `shaping` only joins answers, applies the budget and writes
  the trailer. `ToolResultCap` moves from `automation` into `operations` so the human and agent endpoints share one
  shaping (today the human one has none, P4).
- Annotations, the per-kind permission list in the description and the `listed` rule (R8) are derived from the
  `Requires` of the calls a tool can make.
- `structuredContent`: always for refusals (R7); for answers when the caller asks `format: json`, with the
  operation's wire record as the content and its `outputSchema` derived by Kindlings. Markdown stays the default
  text (open question Q4).
- The `admin` toolset is `Registry.tools` as it is today.

## 6. Agents, skills and generation

### 6.1 The roles' grants

The typed grants of `agents.md` §2 stay; the tool traits become the new tools, and a grant can narrow a tool to some
kinds or parts (a `read` lent to the probe reads sources only):

| definition | tools (new) | was |
|---|---|---|
| article-fixer | `read`, `passages`, `related`, `search`, `sql`, `check` | get_source, passages, neighbors, search, query, check_edits |
| article-planner | `search`, `tally`, `read` (sources, articles incl. coverage) | search, facets, get_article, article_coverage, get_source |
| article-rules-reviewer | `read` (incl. coverage), `passages`, `related`, `search`, `sql` | get_source, passages, neighbors, search, query, article_coverage |
| article-skeptic | `read`, `passages`, `related`, `search`, `sql`, `discover` (`want: citing`) | get_source, passages, neighbors, search, query, followups |
| compile-writer | `check` | check_edits |
| enrich-classify | `tally`, `search` | facets, search |
| filter-inferrer | `search`, `tally`, `read` (sources, articles) | search, facets, get_article, get_source |
| goal-planner | `search`, `tally`, `read` (sources) | search, facets, get_source |
| probe | `read` (sources) | get_source |

`AgentTool.Contribution`'s hand-written tools (`LibraryAgentTools`, `ResearchAgentTools`) are deleted: the agent
endpoint serves the same `ToolDeclaration`s with the role's narrowing and the `agents.tools.*` budgets. The §5.8
tool-grant canaries of `enforcement.md` keep their meaning (a grant per tool type, lent per step).

### 6.2 Prompts and skills

- `agents/_shared/review-common.md`: the mapping of `histmersion` commands onto tools shrinks to five lines; "read
  narrowly", "never page through a body" and "a query names its rows" become tool behaviour (budgets, `passages`
  over many refs) and leave the prompt, which every turn re-sends.
- The skeptic and rules reviewer get "ask `related {refs: <all cited>, relations: disagreement}` once" in place of the
  per-source neighbors walk, and `search` with `cited.not` in place of negated phrases.
- `skills/histmersion-query/SKILL.md` is rewritten around the research toolset (the loop becomes `tally` → `search` →
  `read` batch → `related` → `passages`); the parameter table goes, because there is one filter shape.
- The ingest and import skills use `acquire`, `worklist` and `runs` (fixing the five missing names of §1.4).

### 6.3 What stays generated, and the new checks

- Generated: every tool's input schema, description, annotations and permission list; `tools/list` per toolset;
  the reference page (`tools/gen-reference-docs.sh`); the agent trees per runtime.
- New check: the generator refuses a `{{tool:x}}` that names no tool, and a `{{tool:x.arg}}` form (used where a skill
  names an argument) that names no argument of it. Today's five broken names would fail it.
- New check: the research toolset's `tools/list` and each role's first call stay under a size budget
  (the successor of master's `PromptBudget` and next's `PromptTrimSuite`).

## 7. Migration path after M9

Each step is one slice (one pull request into `next`), in this order:

| # | slice | contents | proof | estimate |
|---|---|---|---|---:|
| T0 | Baseline and eval set | 20–30 research tasks with checkable answers, written from the run logs (P3) and the skills' recipes: "which sources contest X", "find the passage where Y says Z", "list the uncited sources a filter returns", "fix this article's uncited paragraph", "propose an article from goal G". A probe runner that plays them with a scripted model (deterministic: a recorded call script, for CI) and with real models (a manual or nightly run on a restored `*_test` copy) against the current tools, recording calls, input tokens, tool errors and success | the baseline table committed beside the eval set | 0.5–1 |
| T1 | The projection | `operations.tools`: `ToolDeclaration`, direct dispatch, shaping and budgets shared with the agent endpoint, structured refusals with suggestions, annotations, toolsets; `admin` = today's per-operation tools | pure dispatch and shaping laws (a budget is never exceeded; reading on with the trailer's cursor yields exactly the rest; a cut never splits a record); refusal shape tests; annotation = `Requires` law | 1 |
| T2 | The research toolset | `search`, `tally`, `read`, `related`, `passages`, `places`, `sql`, `check`, `memory`; the operation changes of §5.3 (batched reads, `cited` filter, resolution); the roles' grants switched (§6.1), the hand-written agent tools deleted | per tool: its answer for one ref equals the operation's own Markdown (no second rendering); the T0 eval re-run: success not lower, input tokens per review step down by at least a third, tool errors down | 1–1.5 |
| T3 | Curation | `save_*`, `link`, `rename`, `worklist`, `repair`; the read/record split of §5.3 | write tests per tool against both service twins; revision and idempotency refusals; attribution (`createdBy`) kept | 1 |
| T4 | Acquisition and automation | `discover`, `acquire`, `candidates`, `runs`, `approvals`, `managers` | the acquisition and run probes of T0 | 0.5–1 |
| T5 | Instructions and docs | agent bodies, fragments and skills rewritten (§6.2), the placeholder check, the reference page, the size budgets; the per-operation tools of non-admin areas leave `/mcp` | generator check green; eval re-run recorded; `PluginTreeSuite`/agent-tree snapshots regenerated | 0.5 |

Total about **4.5–6 lane-weeks**. It fits between M9 and M12: the cut-over rewrites the research workspace's skills
in one commit anyway, so they are rewritten once, for the new tools. M9's acceptance ("the generated role → tool
table equals today's `workflows.txt` allowlists") is unaffected because the redesign starts after M9 is accepted;
that equality then becomes the §6.1 table.

## 8. Risks

- **Composite tools hide permissions.** Mitigated by R8 (per-kind permission in the description, listing rule,
  typed `Forbidden`) and by keeping writes one operation per call.
- **Union schemas are harder for small models.** `read`'s `parts` and `places`' `kind` are enums, not `oneOf`
  objects; writes stay one tool per entity. The T0 eval runs the local provider (`ai-local`) too; if it fails where
  frontier models pass, split the tool.
- **Logic creeping into the MCP layer.** An architecture test: a `ToolDeclaration`'s dispatch may only build `Call`s
  of declared operations (no service, repository or SQL type is visible from `operations.tools`); batching and
  filtering live in operations (§5.3).
- **Two surfaces during the transition.** Until T5, `/mcp` lists the new tools and the old per-operation ones;
  interactive sessions see both. Keep the old ones in a `legacy` toolset off by default from T2.
- **The CLI diverges from MCP.** The CLI stays per operation (generated from descriptors); the batched operations
  of §5.3 reach it, the consolidation does not. Acceptable: a person types commands, an agent calls tools; open
  question Q7.
- **TACIT or code execution may replace tool calls** (`agents.md` §3, D18). The same declarations are the natural
  capability library for it (`requestLibraryRead { search(…); passages(…) }`), so the work is not lost.
- **The eval set overfits.** Hold out a third of the tasks (guidance §3.1), and add every task a real session
  struggled with after the cut-over.

## 9. Open questions for the owner

- **Q1.** Confirm that D6(a) is superseded for MCP and the skills (tool names and shapes free), and that this redesign
  is wanted **before** the cut-over (recommended, §7) rather than in M13+.
- **Q2.** Toolsets: one path per toolset (`/mcp/research`, `/mcp/curation`, …) or one `/mcp` with a `toolsets`
  parameter? Which toolsets does the generated `.mcp.json` enable for the research workspace by default? (Proposal:
  research + curation + acquisition; automation and admin on request.)
- **Q3.** Interactive sessions write the corpus directly today (`put_source`, `patch_article`); embedded agents only
  propose (`agents.md` §2, "agents read; people write"). Should interactive sessions keep direct writes, or propose
  through approvals as embedded runs do?
- **Q4.** Output: Markdown text only (today), or Markdown plus `structuredContent` on request (`format: json`)?
  Refusals get `structuredContent` in both cases (R7).
- **Q5.** Keep raw `sql` in the research toolset and for the reviewer, fixer and skeptic roles? It is the escape
  hatch for questions the tools cannot express (1 572 agent calls so far), and the place agents read whole tables.
- **Q6.** The naming rule R3 (bare verbs for reads, `save_<entity>` for writes): accept, or prefer entity-first
  names (`source_read`, `source_save`) that group by entity in a tool search?
- **Q7.** Should the CLI follow the same consolidation (`histmersion read source:x source:y`), or stay per operation?
- **Q8.** Batched reads as operation changes (§5.3 item 1, recommended) or as a fan-out inside the tool?
- **Q9.** Attribution: keep `createdBy` per write call, or let a session declare its creator once (an MCP header the
  generated `.mcp.json` sets) and let a call override it?

## Appendix A. next's MCP tools at `c3864879f3` (and M9's six)

From the generated reference page; the operation is `<Catalogue>.<Case>` (the case where the catalogue's source
names it plainly, else the catalogue). `*` marks a required argument; `body` is the REST request body.

| tool | operation | permission | arguments |
|---|---|---|---|
| `about` | `AboutOperations.Read` | instance.read |  |
| `acquire_add` | `AcquisitionOperations.Add` | library.write | body\* |
| `acquire_list` | `AcquisitionOperations.List` | library.read | all |
| `acquire_recheck` | `RecheckOperations.Run` | library.write | body\* |
| `acquire_why` | `AcquisitionOperations.Why` | library.read | id\* |
| `add_place` | `PlacesOperations.AddPlace` | catalogue.write | body\* |
| `agent_doctor` | `ModelOperations.Doctor` | settings.read | offline |
| `agent_models` | `ModelOperations.Models` | settings.read |  |
| `agent_probe` | `ModelOperations.Probe` | settings.write | body\* |
| `agent_state` | `AgentStateOperations.GetState` | research.read | key\* |
| `agent_state_list` | `AgentStateOperations.ListStates` | research.read |  |
| `approval_digest` | M9 approvals (branch) | research.read |  |
| `archive_import` | `CollectionsOperations` | library.write | body\* |
| `archive_info` | `CollectionsOperations` | library.read | id\* |
| `archive_search` | `CollectionsOperations` | library.read | q\*, rows |
| `article_coverage` | `ArticleOperations.CoverageOf` | research.read | slug\* |
| `article_review` | `ArticleOperations.ArticleReview` | research.read | slug\* |
| `article_version` | `ArticleOperations.ArticleVersion` | research.read | slug\*, versionId\* |
| `article_versions` | `ArticleOperations.ArticleVersions` | research.read | slug\* |
| `assess` | `DiscoveryOperations.Assess` | library.write | body\* |
| `asset_links` | `AssetLinkOperations.List` | media.read | asset, citekey, targetId, targetType |
| `assets` | `AssetOperations.Figures` | media.read | citekey\* |
| `attestations` | `EvidenceOperations` | catalogue.read | citekey, limit, offset, targetId, targetType |
| `backup` | `BackupOperations` | settings.write |  |
| `backup_status` | `BackupOperations` | settings.read |  |
| `backups` | `BackupOperations` | settings.read |  |
| `bookmarks` | `PersonalOperations.Bookmarks` | personal.read | kind, limit, q |
| `bundle_import` | `MergeOperations` | settings.write | body\* |
| `calibre_gaps` | `CollectionsOperations` | library.read | limit |
| `calibre_meta` | `CollectionsOperations` | library.read | citekey\* |
| `calibre_pushed` | `CollectionsOperations` | library.write | body\* |
| `candidate_watches` | `AcquisitionOperations.Watches` | library.read | goal\* |
| `candidates` | `AcquisitionOperations.Candidates` | library.read | goal, limit, offset, state |
| `candidates_mark` | `AcquisitionOperations.Mark` | library.write | body\* |
| `candidates_sweep` | `SweepOperations.Run` | library.write | body\* |
| `check_edits` | `ArticleOperations.CheckDraft` | research.read | body\*, slug\* |
| `collection_audit` | `CollectionsOperations` | library.read | name\* |
| `collection_gaps` | `CollectionsOperations` | library.read | limit, name\* |
| `collection_import` | `CollectionsOperations` | library.write | body\*, name\* |
| `collection_info` | `CollectionsOperations` | library.read | name\* |
| `collection_link` | `CollectionsOperations` | library.write | body\*, name\* |
| `collection_list` | `CollectionsOperations` | library.read |  |
| `collection_push` | `CollectionsOperations` | library.write | body\*, name\* |
| `collection_search` | `CollectionsOperations` | library.read | limit, name\*, q, unlinked |
| `collection_set` | `CollectionsOperations` | library.write | body\*, name\* |
| `collection_sync` | `CollectionsOperations` | library.write | body\*, name\* |
| `collection_update` | `CollectionsOperations` | library.write | body\*, name\* |
| `collection_update_all` | `CollectionsOperations` | library.write | body\*, name\* |
| `config_reload` | `SettingsOperations.Reload` | settings.write |  |
| `contradictions` | `LibraryOperations.ShowContradictions` | library.read | citekey, since |
| `create_asset_link` | `AssetLinkOperations.Create` | media.write | body\* |
| `data_credits` | `CreditOperations.List` | instance.read |  |
| `data_storage` | `StorageOperations.Read` | settings.read |  |
| `decide_approval` | M9 approvals (branch) | research.write | body\*, decision\*, id\* |
| `decide_approvals` | M9 approvals (branch) | research.write | body\* |
| `delete_agent_state` | `AgentStateOperations.DeleteState` | research.write | key\* |
| `delete_asset_link` | `AssetLinkOperations.Delete` | media.write | id\* |
| `delete_attestation` | `EvidenceOperations` | catalogue.write | id\* |
| `discover` | `DiscoveryOperations.Discover` | library.read | limit, notInDb, q\*, since, sort |
| `event` | `EventsOperations.Show` | catalogue.read | id\* |
| `event_catalogues` | `EventCataloguesOperations` | catalogue.read |  |
| `event_corrections` | `EventsOperations.Corrections` | catalogue.read | event, limit, offset, status |
| `event_links` | `EvidenceOperations` | catalogue.read | from, id, limit, offset, to |
| `event_links_apply` | `EvidenceOperations` | catalogue.write | body\*, id\* |
| `events` | `EventsOperations.Events` | catalogue.read | area, context, from, historicity, kind, limit, offset, place, placeId, q, tag, text, tier, title, to |
| `export_article` | `ArticleOperations.ExportArticle` | research.read | slug\* |
| `export_source` | `LibraryOperations.ExportSource` | library.read | citekey\* |
| `facets` | `SearchOperations.Labels` | library.read | author, field\*, from, limit, maxLat, maxLon, minLat, minLon, offset, place, prefix, q, sort, status, tag, title, to, topic, yearFrom, yearTo |
| `followups` | `DiscoveryOperations.Followups` | library.write | body\* |
| `geo_when` | `SearchOperations.Spots` | library.read | author, from, limit, maxLat, maxLon, minLat, minLon, offset, place, q, region, sort, status, tag, title, to, topic, yearFrom, yearTo |
| `get_article` | `ArticleOperations.GetArticle` | research.read | brief, parts, slug\* |
| `get_asset` | `AssetOperations.Detail` | media.read | citekey\*, name\* |
| `get_media` | `PictureOperations.Show` | media.read | uid\* |
| `get_source` | `LibraryOperations.ShowView` | library.read | chars, citekey\*, fullText, heading, offset, section |
| `goal` | `GoalOperations.GetGoal` | research.read | slug\* |
| `goal_links` | `GoalOperations.LinkGoal` | research.write | body\*, slug\* |
| `goal_unlink` | `GoalOperations.UnlinkGoal` | research.write | kind\*, ref\*, slug\* |
| `goal_view` | `GoalOperations.ViewGoal` | research.read | slug\* |
| `goals` | `GoalOperations.ListGoals` | research.read | limit, offset, status |
| `graph` | `LibraryOperations.ShowGraph` | library.read | citekey\*, depth |
| `health` | `InstanceOperations.Health` | instance.read |  |
| `histogram` | `SearchOperations.Timeline` | library.read | asOf, author, by, depth, from, limit, maxLat, maxLon, minLat, minLon, offset, place, q, samples, size, sort, status, tag, title, to, topic, unit, yearFrom, yearTo |
| `ingest_doi` | `AcquireOperations.AgentIngest` | library.write | body\* |
| `job` | `JobsOperations.Show` | instance.read | id\* |
| `job_cancel` | `JobsOperations` | settings.write | id\* |
| `job_pause` | `JobsOperations` | settings.write | id\* |
| `job_resume` | `JobsOperations` | settings.write | id\* |
| `lint` | `LintOperations.Tool` | settings.read (and the four area reads) | article, fix, rules, source |
| `list_approvals` | M9 approvals (branch) | research.read | before, decidedBy, goal, kind, limit, state, subject, upTo |
| `list_articles` | `ArticleOperations.ListArticles` | research.read | author, from, goal, kind, limit, maxLat, maxLon, minLat, minLon, offset, place, q, status, tag, text, title, to, topic, yearFrom, yearTo |
| `log` | `LogOperations.Events` | settings.read | before, from, job, kind, label, limit, problem, run, since, source, trace, until |
| `maintenance_status` | `MaintenanceOperations` | settings.read |  |
| `media` | `PictureOperations.List` | media.read | event, license, limit, offset, place, provider, q |
| `media_covers` | `CoverOperations` | media.write | body\* |
| `media_covers_job` | `CoverOperations` | media.write | body\* |
| `media_facets` | `PictureOperations.Facets` | media.read |  |
| `media_geo` | `PictureOperations.Geo` | media.read | from, kind, license, limit, provider, to |
| `media_import` | `ImportOperations` | media.write | body\* |
| `media_import_job` | `ImportOperations` | media.write | body\* |
| `media_providers` | `ImportOperations` | media.read |  |
| `merge_apply` | `MergeOperations` | settings.write (and settings.read) | body\* |
| `merge_apply_status` | `MergeOperations` | settings.read | job\* |
| `merge_plan` | `MergeOperations` | settings.read | body\* |
| `merge_resolutions` | `MergeOperations` | settings.read | body\* |
| `merge_session` | `MergeOperations` | settings.read | bundle\* |
| `merges` | `MergeOperations` | settings.read | action, id, limit, uid |
| `neighbors` | `LibraryOperations.Neighbors` | library.read | citekey\*, kind |
| `note` | `PersonalOperations.ShowNote` | personal.read | id\* |
| `notes` | `PersonalOperations.Notes` | personal.read | id, kind, limit, q |
| `passages` | `LibraryOperations.ShowPassages` | library.read | citekey\*, context, limit, q\*, regex |
| `patch_article` | `ArticleOperations.PatchArticle` | research.write | body\*, slug\*, strict |
| `patch_asset` | `AssetOperations.Patch` | media.write | body\*, citekey\*, name\* |
| `patch_event` | `EventsOperations.Patch` | catalogue.write | body\*, id\* |
| `patch_goal` | `GoalOperations.PatchGoal` | research.write | body\*, slug\* |
| `patch_source` | `LibraryOperations.PatchSource` | library.write | body\*, citekey\*, strict |
| `period` | `PeriodsOperations.Show` | catalogue.read | id\* |
| `periods` | `PeriodsOperations.Search` | catalogue.read | from, q, region, to |
| `place` | `PlacesOperations.Show` | catalogue.read | asOf, counts, id\* |
| `place_children` | `PlacesOperations.Children` | catalogue.read | asOf, id\* |
| `place_footprints` | `PlacesOperations.Footprints` | catalogue.read | asOf, id\* |
| `place_links` | `PlacesOperations.Links` | catalogue.read | id\* |
| `place_name_add` | `PlacesOperations.NameAdd` | catalogue.write | body\*, id\* |
| `place_name_remove` | `PlacesOperations.NameRemove` | catalogue.write | body\*, id\* |
| `place_names` | `PlacesOperations.Names` | catalogue.read | place |
| `place_override` | `PlacesOperations.Override` | catalogue.write | body\*, id\* |
| `place_overrides` | `PlacesOperations.Overrides` | catalogue.read | place |
| `place_tree` | `PlacesOperations.Tree` | catalogue.read | asOf, depth, id\* |
| `places` | `PlacesOperations.Search` | catalogue.read | asOf, limit, q |
| `places_geo` | `PlacesOperations.Geo` | catalogue.read | asOf, from, kind, limit, pick, to |
| `places_sources` | `GazetteerOperations.Sources` | catalogue.read |  |
| `plugins` | `PluginsOperations.List` | instance.read |  |
| `put_agent_state` | `AgentStateOperations.PutState` | research.write | body\*, key\* |
| `put_article` | `ArticleOperations.PutArticle` | research.write | body\*, slug\*, strict |
| `put_attestation` | `EvidenceOperations` | catalogue.write | body\* |
| `put_goal` | `GoalOperations.PutGoal` | research.write | body\*, slug\* |
| `put_source` | `LibraryOperations.PutSource` | library.write | body\*, citekey\*, strict |
| `query` | `QueryOperations.Run` | library.read | body\* |
| `queue_add` | `QueueOperations.AddItem` | research.write | body\*, list\* |
| `queue_delete` | `QueueOperations.DeleteItem` | research.write | id\* |
| `queue_list` | `QueueOperations.ListQueue` | research.read | all, goal, job, list\* |
| `queue_patch` | `QueueOperations.PatchItem` | research.write | body\*, id\* |
| `refs` | `DiscoveryOperations.References` | library.write | body\* |
| `rename_source` | `LibraryOperations.RenameSource` | library.write | body\*, citekey\* |
| `research_state` | `AcquisitionOperations.State` | library.read | goal, kind, who |
| `retractions` | `DiscoveryOperations.Retractions` | library.read |  |
| `run_status` | M9 runs (branch) | research.read | body\* |
| `schema` | `QueryOperations.Schema` | library.read |  |
| `search` | `SearchOperations.Sources` | library.read | author, from, limit, maxLat, maxLon, minLat, minLon, offset, place, q, sort, status, tag, title, to, topic, verbose, yearFrom, yearTo |
| `server_restart` | `SettingsOperations.RestartServer` | settings.write |  |
| `session` | `InstanceOperations.Session` | instance.read |  |
| `set_agent_models` | `ModelOperations.SetChain` | settings.write | body\*, role\* |
| `settings` | `SettingsOperations.Read` | settings.read | prefix |
| `settings_write` | `SettingsOperations.Save` | settings.write | body\* |
| `start_run` | M9 runs (branch) | research.write | body\* |
| `update_retractions` | `DiscoveryOperations.Refresh` | library.write |  |
| `vacuum` | `MaintenanceOperations` | settings.write | body\* |
| `version` | `InstanceOperations.Version` | instance.read |  |
| `wikirefs` | `DiscoveryOperations.Wikirefs` | library.read | url\* |
| `work_meta` | `DiscoveryOperations.Meta` | library.read | id\* |

The 109 operations offered on REST and the CLI but not on MCP, each with its rationale, are in the same reference
page's "Surface exclusions" table.
