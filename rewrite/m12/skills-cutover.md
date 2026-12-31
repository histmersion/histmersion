# M12: the skills, agent prompts and research workspace at the cut-over

Goal: research continues the day `next` replaces `master`. The canonical skills and agent definitions name master's
MCP tools, CLI commands and REST paths. This document lists every such name, gives next's equivalent or the gap,
lists the behaviour differences a text relies on, and plans the rewrite. The second commit on this branch drafts
the rewritten texts (§6).

Read at: master `f232071fa7` (`origin/master`), next `84a4c71995` (this branch's base), next's generated reference
pages of `2a8bacb68a` ("Generate reference pages from the production registry": `docs/user-guide/reference/
{mcp-tools,cli,rest-api}.md` and `openapi.json`), `McpSuite`'s tool list (`modules/server/src/test/scala/com/
histmersion/server/McpSuite.scala:55-215`, 154 tools), and M9's unmerged stack `m9-s9-snap` `28c5fdf8b9` (runs and
approvals). The master MCP list is master's own contract snapshot (`git show origin/master:modules/server/src/test/
resources/contract/mcp-tools.json`, 83 tools); master's CLI is `modules/cli/src/test/resources/contract/
master-4bbd94b98/cli-help.txt` (268 commands).

Relation to `../design/mcp-redesign.md` (a proposal, not decided): it would replace next's per-operation MCP tools
with a research toolset before the cut-over (its §7, T0–T5) and rewrite the skills once, for the new tools (§6.2).
If the owner accepts it, §2's MCP targets below change; the inventory (§1), the CLI targets (the CLI stays per
operation, its §8), the behaviour differences that are not about tool shape (§3), the generation plan and the
check (§4) still hold, and the check proposed in §4.4 is the same check as its §6.3. If it is not accepted, this
document is the whole plan.

## Owner decisions (2026-12-23)

1. **The skills move to next's current per-operation tools at the cut-over.** The MCP redesign comes after the
   cut-over and rewrites them again; this branch's drafts are the basis. So §2's targets stand.
2. **G-N1–G-N5 are capability gaps under the functional bar, fixed before the cut-over**: G-N1 and G-N2 by M4 W6a,
   G-N3 by M8, G-N4 by M3, G-N5 by M6. Added to `../milestone-status.md`'s gap list (items 21–25). When each lands,
   the §6 lines it covers are rewritten.
3. **The user-level `hist-db` MCP server is removed at the cut-over**: a step in `runbook.md`. No lane touches the
   user's configuration.
4. **Agents may call `merge_apply` and the Calibre `collection_*` writes over MCP.** The drafts drop master's
   "never call `merge_apply`" and "no MCP tool for Calibre" rules and name the tools (`histmersion-ingest`,
   `import-calibre`). B16 is settled.
5. **The sentences about the unwired hooks go** (`article-gate` in `review-article`; the `calibre gaps --quiet`
   reminder in `sync-calibre`, `ingest-paper`, `import-archive`, `import-file`). Dropped from the drafts. The
   `--quiet` option itself stays a G-N2 item: `sync-calibre`'s "Done means" uses it.

`just plugin` must call next's generator. It does not today: the recipe (`justfile`, `plugin:`) runs master's
`server/Test/runMain com.histmersion.server.agents.generatePlugin`, which next does not have. Next has the pieces
(`RuntimeTrees.repository` and `TreeWriter.write` in `modules/automation/infra/.../agents/generation/`) and the
check (`AgentTreesSuite`'s plugin-tree case), ported by M9 S3 (`../m9/acceptance.md` line 825, `m9-s3d`), but no
entry point writes the repository tree. The writer and the recipe belong to M9 S3 as a follow-up (§4.2), and they
are step 2 of §4.3. (Since done: `generatePlugin` in the server's tests is the writer; T10 regenerated `plugin/`, §6.1.)

## 1. Inventory

### 1.1 The canonical texts

Method: every line of `skills/*/SKILL.md`, `agents/*.md`, `agents/_shared/*.md` and `docs/writing-guide.md` on
master, scanned for `{{tool:x}}` placeholders, frontmatter grants (`tools: histmersion: […]`), tool names in prose
(backticked, `name {…}` call forms, or containing `_`), `histmersion <words>` invocations matched against master's
command list (longest prefix), and `/api/…` or `/mcp` paths. Field names that are also tool names (`notes`, `log`,
a filter's `query`) were removed by hand. The canonical texts on next are master's, byte for byte, except
`skills/histmersion-dev/SKILL.md` (three lines about the toolchain), so the line numbers hold on this branch's base.

Legend: **G** grant in the frontmatter (`tools.histmersion`, the embedded run's toolbox), **P** `{{tool:x}}`
placeholder (rendered per runtime: `mcp__histmersion__x`, `histmersion_x` or bare `x`;
`modules/automation/model/.../generation/ToolStyle.scala`), **T** an MCP tool named in prose or in a call example,
**C** a CLI command, **R** a REST path. Numbers are line numbers.

| file | references |
|---|---|
| `skills/assess-paper/SKILL.md` | P `*` 4; P `assess` 18,40,41; P `patch_article` 62; P `patch_source` 27; P `query` 52; P `search` 55; C `histmersion assess` 12,13,14,54; C `histmersion assess update-retractions` 37,42; C `histmersion lint` 56,67; C `histmersion query` 49; C `histmersion search` 55 |
| `skills/bookkeeping/SKILL.md` | P `*` 4; P `ingest` 43; P `put_article` 62; P `queue` 10,49; T `patch_article` 62; C `histmersion calibre import` 42; C `histmersion export` 11,67; C `histmersion goals` 74; C `histmersion ingest` 42; C `histmersion jobs` 45; C `histmersion queue` 3,9; C `histmersion queue acquire` 27,82; C `histmersion queue acquire add` 32,33,58; C `histmersion queue done` 36,46,88; C `histmersion queue edit` 37; C `histmersion queue export` 11,68; C `histmersion queue import` 72; C `histmersion queue log` 29,83; C `histmersion queue log add` 34,60; C `histmersion queue rm` 38; C `histmersion queue tasks` 28,82; C `histmersion queue tasks add` 31,59 |
| `skills/enrich-calibre/SKILL.md` | C `histmersion calibre` 12; C `histmersion calibre audit` 18,19; C `histmersion calibre search` 20,149; C `histmersion calibre set` 40,137,138,139,140,141,142; C `histmersion calibre update` 134; C `histmersion discover meta` 34; C `histmersion facets` 77; C `histmersion get` 35; C `histmersion patch` 146; C `histmersion rename` 146 |
| `skills/find-followups/SKILL.md` | P `*` 4; P `followups` 15; P `get_article` 67; P `neighbors` 60; P `patch_source` 43,66; T `patch_article` 67; T `put_source` 50; C `histmersion followups` 12,35; C `histmersion lint` 85; C `histmersion neighbors` 60,84; C `histmersion patch` 49,56; C `histmersion queue tasks add` 74 |
| `skills/histmersion-compile/SKILL.md` | T `facets` 33; T `get_article` 32; T `get_source` 34; T `lint` 67,96; T `list_articles` 31; T `neighbors` 41,117; T `patch_article` 71,77,82,84,85,88,93; T `put_article` 71,77,81,83,93; T `search` 33; T `start_run` 21; C `histmersion agent approvals` 22; C `histmersion agent approve` 22; C `histmersion agent models` 15; C `histmersion agent run` 18; C `histmersion article lint` 96; C `histmersion article coverage` 74; C `histmersion article patch` 73; C `histmersion lint` 98 |
| `skills/histmersion-currency/SKILL.md` | T `assess` 17,20,84,87,88,163; T `candidates` 125,126; T `discover` 132,168; T `facets` 29,35; T `followups` 59,62,75,80,167,168; T `get_article` 146,147; T `ingest_doi` 136; T `neighbors` 48,52,81; T `patch_source` 108,109; T `queue` 139,151; T `search` 28,73,159; C `histmersion assess update-retractions` 17; C `histmersion candidates` 125; C `histmersion patch` 113 |
| `skills/histmersion-dev/SKILL.md` | P `*` 317; C `histmersion config reload` 276; C `histmersion health` 165; C `histmersion plugin add` 231,288; C `histmersion plugin api-jar` 233; C `histmersion plugin list` 289; C `histmersion plugin new` 208; C `histmersion plugin rebuild` 290; C `histmersion plugin repo` 211; C `histmersion plugin rm` 291; C `histmersion plugin rollback` 291; C `histmersion plugin status` 289; R `/mcp` 318 |
| `skills/histmersion-ingest/SKILL.md` | P `run_status` 105; T `archive` 21; T `assess` 212,213; T `assets` 47; T `export_source` 230; T `followups` 196,212; T `ingest` 17,18,24,44,110; T `ingest_doi` 16,24,27; T `job_status` 44; T `lint` 95; T `merge_plan` 180; T `merges` 180; T `neighbors` 199,203; T `patch_source` 3,112,115,154; T `put_source` 112,141,155; T `rename_label` 157; T `rename_source` 150; T `search` 227; C `histmersion agent manager` 108; C `histmersion agent show` 105; C `histmersion archive search` 21; C `histmersion article rename` 158; C `histmersion assets` 221; C `histmersion bundle export` 169; C `histmersion calibre import` 20; C `histmersion calibre link` 138; C `histmersion calibre search` 20; C `histmersion delete` 38; C `histmersion events rename` 158; C `histmersion export` 9,231; C `histmersion get` 218,219; C `histmersion goals rename` 159; C `histmersion ingest` 16,17,18,23; C `histmersion jobs` 45; C `histmersion lint` 222; C `histmersion merge apply` 172; C `histmersion merge list` 173; C `histmersion merge plan` 170,171; C `histmersion neighbors` 220; C `histmersion passages` 228; C `histmersion patch` 143; C `histmersion queue done` 36; C `histmersion rename` 151; C `histmersion search` 223; C `histmersion seed` 19,52,53,54 |
| `skills/histmersion-query/SKILL.md` | P `*` 17; P `passages` 92; T `archive` 48; T `assess` 40; T `backup` 48; T `contradictions` 34,188,191,199,211; T `discover` 41; T `facets` 31,71,72,104,106; T `followups` 39,211,213,217; T `geo_when` 35,53,54; T `get_article` 38; T `get_source` 3,32,73,84,140,261; T `histogram` 36,53,54,180; T `ingest` 47; T `ingest_doi` 47; T `lint` 43; T `list_articles` 38; T `merges` 45; T `neighbors` 33,75,122,208,210,264; T `patch_article` 47; T `patch_source` 47; T `ping` 20,29; T `places` 37,153; T `put_article` 47; T `put_source` 47; T `query` 42; T `queue` 44,239,246,247,248; T `refs` 48; T `search` 30,53,71,72,105,121,148,164,181,205,229; C `histmersion article list` 38; C `histmersion assess` 40; C `histmersion contradictions` 34; C `histmersion discover search` 41; C `histmersion facets` 31; C `histmersion followups` 39; C `histmersion geo-when` 35; C `histmersion get` 32; C `histmersion health` 20,29; C `histmersion histogram` 36; C `histmersion lint` 43; C `histmersion merge list` 45; C `histmersion neighbors` 33; C `histmersion passages` 92; C `histmersion places search` 37; C `histmersion query` 42; C `histmersion queue` 44,253; C `histmersion queue done` 248; C `histmersion queue edit` 249; C `histmersion queue export` 251; C `histmersion queue rm` 250; C `histmersion queue tasks` 246,253; C `histmersion queue tasks add` 247; C `histmersion search` 30 |
| `skills/import-archive/SKILL.md` | P `*` 4; P `archive` 20,31; P `job_status` 35,42; P `manager` 43; P `patch_source` 51; P `run_status` 46; C `histmersion agent manager` 43; C `histmersion agent show` 46; C `histmersion archive import` 28; C `histmersion archive info` 17; C `histmersion archive search` 16; C `histmersion calibre gaps` 61,81; C `histmersion calibre push` 58; C `histmersion get` 50; C `histmersion jobs` 34,41; C `histmersion queue acquire` 71; C `histmersion queue acquire add` 77; C `histmersion queue done` 72 |
| `skills/import-calibre/SKILL.md` | P `*` 4; P `job_status` 43,52; P `manager` 53; P `patch_source` 60; P `run_status` 56; C `histmersion agent manager` 53; C `histmersion agent show` 56; C `histmersion calibre` 9,13; C `histmersion calibre gaps` 84,90; C `histmersion calibre import` 37; C `histmersion calibre push` 85; C `histmersion calibre search` 19,27; C `histmersion get` 60,89; C `histmersion jobs` 43,51; C `histmersion queue acquire` 78; C `histmersion queue done` 79 |
| `skills/import-file/SKILL.md` | P `*` 4; P `ingest` 34; P `job_status` 36,44; P `manager` 45; P `patch_source` 53; P `queue` 70; P `run_status` 48; C `histmersion agent manager` 45; C `histmersion agent show` 48; C `histmersion calibre gaps` 78,83; C `histmersion calibre push` 75; C `histmersion get` 52,82; C `histmersion ingest` 19; C `histmersion jobs` 36,43,60; C `histmersion queue acquire` 11,15,66; C `histmersion queue done` 67 |
| `skills/ingest-paper/SKILL.md` | P `*` 4; P `assess` 103; P `events` 117; P `get_source` 50; P `ingest_doi` 20; P `job_status` 31,39; P `list_articles` 109; P `manager` 40; P `neighbors` 103; P `patch_source` 57; P `place_names` 138; P `places` 129; P `refs` 103; P `run_status` 43; T `patch_article` 109; T `patch_source` 53; T `put_article` 109; T `put_source` 53; C `histmersion agent manager` 40; C `histmersion agent show` 43; C `histmersion assess` 99; C `histmersion calibre gaps` 150,156; C `histmersion calibre push` 147; C `histmersion discover search` 28; C `histmersion events search` 117; C `histmersion get` 50,154; C `histmersion ingest` 15,16,17,30; C `histmersion jobs` 31,38; C `histmersion lint` 81,155; C `histmersion neighbors` 100; C `histmersion patch` 91; C `histmersion places name add` 138; C `histmersion refs` 98; R `/api/events/{id}` 118 (PATCH), 121 (PUT) |
| `skills/lint-wiki/SKILL.md` | P `*` 4; P `geo_when` 34; P `lint` 20; P `patch_article` 62; P `patch_source` 42,62; P `place_names` 46; P `place_override` 54; T `put_article` 63; T `put_source` 63; C `histmersion article get` 55; C `histmersion article list` 55,57; C `histmersion facets` 57; C `histmersion geo-when` 34; C `histmersion get` 41; C `histmersion lint` 15,16,17,44,62,66,72; C `histmersion neighbors` 40; C `histmersion places add` 47; C `histmersion places merge` 53; C `histmersion places name add` 46; C `histmersion places rm` 53; C `histmersion places search` 45; C `histmersion places set` 52; C `histmersion queue acquire add` 65; C `histmersion queue log add` 68; C `histmersion queue tasks add` 64; C `histmersion search` 35,38 |
| `skills/report/SKILL.md` | P `*` 4; P `facets` 24; P `geo_when` 44; P `histogram` 43; P `list_articles` 78; P `query` 47; P `search` 43; T `get_article` 78; T `neighbors` 60; T `patch_article` 79,85,92; T `put_article` 78,79; C `histmersion article coverage` 113; C `histmersion article get` 73; C `histmersion article list` 72; C `histmersion article patch` 75,85; C `histmersion article put` 74; C `histmersion facets` 19,20,21; C `histmersion geo-when` 40; C `histmersion get` 54,55; C `histmersion health` 109; C `histmersion histogram` 39,107; C `histmersion neighbors` 57; C `histmersion passages` 56; C `histmersion query` 47; C `histmersion queue log add` 118; C `histmersion schema` 48; C `histmersion search` 30,31,37,38; R `/api/config` 109 |
| `skills/review-article/SKILL.md` | P `*` 4; T `start_run` 31; C `histmersion agent approvals` 32; C `histmersion agent models` 28; C `histmersion agent run` 30; C `histmersion agent show` 32; C `histmersion agent-state get` 92; C `histmersion agent-state list` 95; C `histmersion agent-state set` 91; C `histmersion article check` 103; C `histmersion article coverage` 42; C `histmersion article export` 39; C `histmersion article get` 38; C `histmersion article list` 145; C `histmersion article patch` 50,55,104; C `histmersion lint` 40,60; C `histmersion passages` 126; C `histmersion patch` 106; C `histmersion query` 41; C `histmersion queue edit` 140; C `histmersion queue log add` 135; C `histmersion queue tasks` 139; C `histmersion queue tasks add` 136 |
| `skills/sync-calibre/SKILL.md` | P `*` 4; P `lint` 69; P `patch_source` 86; C `histmersion calibre` 11; C `histmersion calibre gaps` 14,20,21,93; C `histmersion calibre import` 80; C `histmersion calibre push` 37,44; C `histmersion calibre search` 77; C `histmersion calibre sync` 22,35,36; C `histmersion calibre update` 51,52,53; C `histmersion delete` 71; C `histmersion lint` 66 |
| `skills/trailhead/SKILL.md` | P `*` 4,10; P `assess` 49; P `discover` 37; P `facets` 48; P `get_article` 81; P `list_articles` 80; P `patch_article` 86; P `put_article` 84; P `queue` 61; P `search` 48; T `assess` 68; T `goal_links` 97; T `patch_source` 68; T `put_article` 86; T `put_goal` 94; T `refs` 68; C `histmersion article get` 81; C `histmersion article list` 80; C `histmersion assess` 49; C `histmersion discover meta` 30; C `histmersion discover search` 19,22,23; C `histmersion discover wikirefs` 34; C `histmersion facets` 47; C `histmersion followups` 27; C `histmersion goals link` 98; C `histmersion goals list` 97; C `histmersion ingest` 68; C `histmersion lint` 108; C `histmersion queue acquire add` 58; C `histmersion queue done` 71; C `histmersion queue tasks` 67,100,103,107; C `histmersion queue tasks add` 55; C `histmersion refs` 26; C `histmersion search` 47 |
| `skills/update-topic/SKILL.md` | P `*` 4; P `assess` 32; P `discover` 32; P `facets` 68; P `histogram` 67; P `manager` 98; P `patch_article` 77; P `query` 18; P `search` 18,67; T `goal_links` 95; T `patch_goal` 94; T `patch_source` 52; C `histmersion agent manager` 97,101; C `histmersion article get` 74; C `histmersion article list` 73; C `histmersion assess` 44; C `histmersion assess update-retractions` 29; C `histmersion discover search` 25,26; C `histmersion facets` 18,64; C `histmersion followups` 40; C `histmersion goals list` 93; C `histmersion histogram` 63; C `histmersion ingest` 52; C `histmersion patch` 54; C `histmersion query` 14; C `histmersion queue log add` 87; C `histmersion queue tasks add` 51; C `histmersion search` 15,39,62 |
| `agents/_shared/review-common.md` | P `article_coverage` 13; P `followups` 14; P `get_source` 9,11; P `neighbors` 12; P `passages` 11,16; P `query` 13,17; P `search` 12 (and the command-to-tool map of lines 8–14: `get`, `get --full \| grep`, `neighbors`, `search`, `article coverage`, `query`, `followups`) |
| `agents/_shared/review-fixer.md` | P `check_edits` 16; P `get_source` 51; P `passages` 44 |
| `agents/_shared/review-rules.md` | P `article_coverage` 6; P `get_source` 11,19; P `passages` 20 |
| `agents/_shared/review-skeptic.md` | P `get_source` 8,11; P `passages` 4 |
| `agents/article-fixer.md` | G `check_edits`, `get_source`, `neighbors`, `passages`, `query`, `search` 8; T `patch_article` 3; C `histmersion article check` 82; C `histmersion article coverage` 69; C `histmersion article patch` 72,87,105; C `histmersion get` 30,57; C `histmersion lint` 89; C `histmersion neighbors` 30; C `histmersion passages` 35,74; C `histmersion patch` 60,116; C `histmersion query` 31,35,85,90 |
| `agents/article-planner.md` | G `article_coverage`, `facets`, `get_article`, `get_source`, `search` 8; P `article_coverage` 38; P `facets` 36; P `get_article` 38; P `search` 37 |
| `agents/article-rules-reviewer.md` | G `article_coverage`, `get_source`, `neighbors`, `passages`, `query`, `search` 8; C `histmersion article coverage` 31; C `histmersion get` 48; C `histmersion passages` 35; C `histmersion search` 38 |
| `agents/article-skeptic.md` | G `followups`, `get_source`, `neighbors`, `passages`, `query`, `search` 8; T `patch_source` 112; C `histmersion article coverage` 59; C `histmersion followups` 41; C `histmersion get` 40,119; C `histmersion neighbors` 40; C `histmersion passages` 61; C `histmersion search` 41 |
| `agents/compile-writer.md` | G `check_edits` 8; P `check_edits` 54 |
| `agents/enrich-classify.md` | G `facets`, `search` 8; P `facets` 23 |
| `agents/filter-inferrer.md` | G `facets`, `get_article`, `get_source`, `search` 8; P `facets` 33; P `get_article` 36; P `get_source` 35; P `search` 34 |
| `agents/goal-planner.md` | G `facets`, `get_source`, `search` 8; P `facets` 28,32; P `get_source` 28; P `search` 27 |
| `agents/probe.md` | G `get_source` 8; P `get_source` 15 |
| `docs/writing-guide.md` | T `article_coverage` 46; T `facets` 35,209; T `get_source` 34,146; T `lint` 226; T `neighbors` 77; T `patch_article` 40; T `search` 35,216,256; C `histmersion article coverage` 45,257; C `histmersion article lint` 262; C `histmersion article patch` 40 |
| `agents/acquisition-ranker.md`, `agents/article-cold-reader.md`, `agents/compile-extractor.md`, `agents/enrich-findings.md`, `agents/enrich-notes.md`, `agents/hint-reader.md`, `agents/_shared/codex-base-instructions.md`, `agents/_shared/review-cold-reader.md` | none |

Totals: 47 distinct MCP names (46 tools and `{{tool:*}}`), 95 distinct CLI commands, 3 REST paths. The frontmatter
`allowed-tools: Bash(histmersion:*), {{tool:*}}` of 15 skills is a pattern, not a name: it follows whatever the MCP
server offers.

### 1.2 Server-written prompt text (the workflows' step prompts)

The step prompts themselves are the agent definitions above (`agents/*.md` with their includes); the engine adds
the user message. The text master's Scala writes into a step or a tool answer, naming a tool or a command:

| master (`modules/server/src/main/scala/com/histmersion/…`) | text | on next |
|---|---|---|
| `domain/automation/agents/ToolResultCap.scala:70,78` | read-on hints "get_source section=…", "passages" | ported: `modules/automation/model/.../agents/ToolResultCap.scala` |
| `domain/library/workflows/LibraryAgentTools.scala:95,96,106` | "read on with get_source section=\"body\" offset=…", "get_source heading=…" | ported: `modules/library/surface/.../library/agents/LibraryAgentTools.scala` |
| `domain/research/workflows/ResearchAgentTools.scala:94` | "read one source's record with get_source" | ported: `modules/research/surface/.../research/agents/ResearchAgentTools.scala` |
| `domain/automation/agents/AgentsControllers.scala:1568` | the probe's ask "Call get_source with citekey …" | ported: `modules/automation/surface/.../models/ProviderControllers.scala` |
| `domain/research/workflows/ReviewArticlePipeline.scala:554` | warning "set the filter (histmersion article patch <slug> --filter-…)" | with M9 S10 (review-article); the command is valid on next (§2.2) |
| `domain/library/workflows/AcquireRecheckService.scala:286,808` | "histmersion agent autopilot undrain"; "histmersion queue acquire recheck --all resumes it" | with M9 S13; next's spelling is `histmersion acquire recheck --body '{"all":true}'`, autopilot's is not declared yet |
| `domain/automation/agents/AgentsTools.scala:84–656` | MCP descriptions of `start_run`, `run_status`, `list_approvals`, `decide_approval`, `goal_links`, `goal_schedule`, `agent_models`, `set_agent_models`, `manager`, `scheduler` naming each other | regenerated from next's catalogues (`Operation.Summary`/`guidance`); `RunOperations`, `ApprovalOperations` on `m9-s9-snap`, the rest with M9 S11–S12 |

All tool names in this text are agent-toolbox names, which next keeps (§2.1, the ten `AgentTool` names in
`modules/automation/model/.../agents/AgentTool.scala:62–100`). Nothing here blocks the cut-over beyond the M9 slices
that own it.

### 1.3 How the names travel

- `{{tool:x}}` renders to `mcp__histmersion__x` (Claude Code), `histmersion_x` (opencode) or `x` (Codex, the
  interactive plugin), `ToolStyle.scala`. So a placeholder names an MCP tool of the server named `histmersion` in
  `.mcp.json`. A rename on the server is a rename in every rendered skill.
- A definition's grant (`tools.histmersion`) names agent-toolbox tools (`AgentDefinition`'s typed tuple); they reach
  the embedded run through `/mcp/agent/<definition>` with a run token, not `/mcp`.
- The interactive variants (`<!-- only:interactive -->`, the person's own Claude Code session) call the CLI in Bash
  (`histmersion …`); the headless variants call tools. That is why the agent files carry both.
- Nothing checks a name. `Canonical.refusals(known)` refuses an unknown placeholder, but every caller passes
  `canonical.known(offered)`, and `Canonical.known` (`modules/automation/model/.../generation/Canonical.scala:80–83`)
  adds every placeholder found in the texts to the known set: the check cannot fail for a skill. Master's live check
  (`tools/check_skills.sh`: every command answers `--help`, every tool is in `tools/list`) was not ported. §4.4.

## 2. Next's equivalents

Columns: master name → next's operation id (= MCP tool name when it is on MCP), MCP tool, CLI command. "via body"
means the argument moves under `body` (§3, B1). Status: **=** same name and meaning; **→** renamed or reshaped;
**M9** exists on `m9-s9-snap` or is owed by a named M9 slice; **gap** no equivalent.

### 2.1 MCP tools

| master tool (skills' use) | next MCP tool(s) | next CLI | status |
|---|---|---|---|
| `{{tool:*}}` | the whole `/mcp` list (154 at `84a4c71995`, 160 with `m9-s9-snap`) | — | = |
| `ping` | `health` (also `version`) | `histmersion health` | → |
| `search {query, tags, topics, places, authors, status, from, to, yearFrom, yearTo, verbose}` | `search {q, tag, topic, place, author, status, from, to, yearFrom, yearTo, verbose}` | `histmersion search --q … --tag … --topic … --place …` | → B2 |
| `search {groupBy, depth, samples, asOf}` (the count tree) | `histogram {by, depth, samples, asOf}` (`GET /api/aggregate`) | `histmersion histogram --by time,region --depth 2 --samples 3` | → B2 |
| `facets {field, prefix, …filter}` | `facets {field, prefix, …filter in B2's names}` | `histmersion facets --field topics --prefix …` | → B2 |
| `get_source {citekey, section, heading, offset, chars, fullText}` | `get_source` (same arguments) | `histmersion get <ck> [--section] [--heading] [--offset] [--chars] [--fullText true]` | = (CLI `--full` → `--fullText true`) |
| `passages {citekey, query, regex, limit, context}` | `passages {citekey, q, …}` | `histmersion passages <ck> --q "<words>"` | → B2 |
| `neighbors {citekey, kinds}` | `neighbors {citekey, kind}` | `histmersion neighbors <ck> --kind …` | → |
| `contradictions {citekey, since}` | `contradictions` (same) | `histmersion contradictions [--citekey ck] [--since Y]` | = (CLI positional → flag) |
| `geo_when {places, region, periodStart, periodEnd, …}` | `geo_when {place, region, from, to, …}` | `histmersion geo when …` | → B2 |
| `histogram {region, periodStart, periodEnd, …}` | `histogram {place, from, to, …}` (no `region`) | `histmersion histogram …` | → B2 |
| `places {query \| name \| id}` | `places {q, asOf, limit}`; one place `place {id}`; `place_children`, `place_tree` | `histmersion places search --q …`, `places show <id>`, `places children <id>` | → |
| `place_names {placeId, name, lang, remove}` | `place_name_add {id, body:{name, lang}}`, `place_name_remove`, list `place_names {place}` | `histmersion places name add <id> --body '{"name":…,"lang":…}'` | → B1 |
| `place_override {placeId, kind, periodStart, periodEnd, pointLat, pointLon, reason, reset, mergeInto, remove}` | `place_override {id, body:{kind, periodStart, periodEnd, pointLat, pointLon, reason, reset}}`; merge and remove `place_merge`, `place_remove` | `histmersion places set <id> --body …`, `places merge <id> --body '{"into":…}'`, `places rm <id> --body '{"reason":…}'` | → B1 (G-N5 closed) |
| `events {query, …}` | `events {q, text, title, …}`; one event `event {id}` | `histmersion events --q …`, `events show <id>` | → |
| `list_articles {query, kind, tag, title}` | `list_articles {q, kind, tag, title, text, goal, …}` | `histmersion article list --kind … --q …` | → B2 |
| `get_article {slug, parts}` | `get_article {slug, parts, brief}` | `histmersion article get <slug>` | = |
| `put_article {slug, article:{…}, strict}` | `put_article {slug, body:{…}, strict}` | `histmersion article put <file.md> [--kind] [--strict]` | → B1 |
| `patch_article {slug, patch:{…}, strict}` | `patch_article {slug, body:{…}, strict}` | `histmersion article patch <slug> …` (same flags) | → B1 |
| `check_edits {slug, edits \| body}` | `check_edits {slug, body:{edits \| body, kind}}` | `histmersion article check <slug> --edits-file \| --body-file` | → B1 |
| `article_coverage {slug}` | `article_coverage` | `histmersion article coverage <slug>` | = |
| `put_source {citekey, source}` | `put_source {citekey, body}` | `histmersion put <ck> --body …` (master: `put <file.md>` ≈ next `histmersion import <file>`) | → B1 |
| `patch_source {citekey, patch:{…}, strict}` | `patch_source {citekey, body:{…}, strict}` | `histmersion patch <ck> --body '<SourcePatch JSON>'` | → B1, B4 |
| `rename_source {citekey, newCitekey}` | `rename_source {citekey, body:{newCitekey}}` | `histmersion rename <old> --body '{"newCitekey":"<new>"}'` | → B1 |
| `rename_label {kind: article\|event\|goal\|place, from, to}` | `rename_article`, `event_rename`, `goal_rename`, `place_rename` (each `{<id>, body:{to}}`) | `histmersion article rename <slug> --body '{"to":…}'`, `events rename <id> --body '{"to":…}'`, `goals rename <slug> --to …`, `places rename <id> --body '{"to":…}'` | → (item 2 closed) |
| `export_source {citekey}` | `export_source` | `histmersion export <dir> --only <ck>` | = |
| `query {sql}` | `query {body:{sql}}` | `histmersion query --body '{"sql":"…"}'` | → B1, B3 |
| `lint {rules, fix, article, source}` | `lint {rules, fix, article, source}` | `histmersion lint [--rule]`, `lint fix [--rule]`, `article lint <slug>`, `article lint fix <slug>`, `lint source <ck>` | = (MCP); CLI → B5 |
| `lint {text, field}` | `lint_text {body:{text, field, fix}}` | `histmersion lint text --body '{"text":…,"field":"body"}'`, `lint repair --file <f>` | → (item 7 closed) |
| `followups {id, since, limit, apply}` | `followups {body:{id, since, limit, apply}}` | `histmersion followups --body '{"id":…,"since":…}'` | → B1 |
| `refs {id, apply}` | `refs {body:{id, apply}}` | `histmersion refs --body '{"id":…,"apply":true}'` | → B1 |
| `assess {id, apply, forceStatus}` | `assess {body:{id, apply, forceStatus}}` | `histmersion assess --body '{"id":…,"apply":true}'` | → B1 |
| `assess {updateRetractions: true}` | `update_retractions` | `histmersion assess update-retractions` | → |
| `assess {retractionsStatus: true}` | `retractions` | `histmersion assess retractions` | → |
| `discover {query, sort, since, notInDb, limit}` | `discover {q, sort, since, notInDb, limit}` | `histmersion discover search --q … --notInDb true` | → B2 |
| `discover {doi}` | `work_meta {id}` | `histmersion discover meta --id <doi>` | → |
| `discover {wikipediaUrl}` | `wikirefs {url}` | `histmersion discover wikirefs --url …` | → |
| `ingest_doi {id, citekey, arxiv}` | `ingest_doi {body:{id, citekey, arxiv, legalOnly, refetch}}` (agent's: legal chain) | `histmersion ingest --body '{"id":…}'` (`acquire_ingest`, a person's) | → B1, B6 |
| `ingest {citekey, path \| base64, filename, quality, force, title, authors, year, doi, provenance, acquireItem}` | `ingest {body:{citekey, path \| base64, filename, quality, …}}` | `histmersion ingest file <path> --citekey … [--quality] [--title --author --year --doi --provenance --acquireItem]`; `reocr <ck> [--quality]` | → (item 2, G-N1 closed) |
| `archive {query, rows}` / `{id}` / `{id, import, citekey, format}` | `archive_search {q, rows}`, `archive_info {id}`, `archive_import {body:{id, citekey, format}}` | `histmersion archive search --q …`, `archive info --id …`, `archive import --body …` | → |
| `assets {citekey}` | `assets {citekey}` | `histmersion assets <ck>` | = |
| `job_status {id}` | `job {id}` | `histmersion jobs show <id>` | → |
| `job_status {}` (the list) | `jobs {kind, status, limit, before}` | `histmersion jobs [--kind] [--status]` | → (item 11 closed) |
| `queue {action:"list", list, all}` | `queue_list {list, all, goal, job}`; the acquisition list also `acquire_list {all}` | `histmersion queue list <list> [--all true]`, `acquire list` | → B7 |
| `queue {action:"add", list, text, topic, createdBy}` | `queue_add {list, body:{text, topic, createdBy, …}}`; acquisition: `acquire_add {body:{text, topic, …}}` | `histmersion queue add tasks\|log --text … --topic …`, `histmersion acquire add --body …` | → B7 |
| `queue {action:"done", id}` | `queue_patch {id, body:{status:"done"}}` | `histmersion queue done <id> --status done` | → B7 |
| (CLI only) `queue rm`, `queue edit` | `queue_delete {id}`, `queue_patch {id, body:{text}}` | `histmersion queue rm <id>`, `histmersion queue done <id> --text "…"` | → |
| `candidates {goal}` / `{mark, as}` / `{sweep}` | `candidates {goal, state}`, `candidates_mark {body:{ids, state}}`, `candidates_sweep {body}` | `histmersion candidates list --goal …`, `candidates mark --body …` | → |
| `put_goal {slug, title, status, parentSlug, …}` | `put_goal {slug, body:{…}}` | `histmersion goals put <slug> --body …` | → B1 |
| `patch_goal` | `patch_goal {slug, body}` | `histmersion goals update <slug> --notes …` | → B1 |
| `goal_links {goal, kind, ref, note, remove}` | `goal_links {slug, body:{kind, ref, note}}`, `goal_unlink {slug, kind, ref}` | `histmersion goals link <slug> --kind article --ref <a>`, `goals unlink` | → B1 |
| `merge_plan {bundle, all, editions, resolve}` | `merge_plan {body}` | `histmersion merge plan <bundle> …` | → B1 |
| `merges {action, id, limit, uid}` | `merges` (same) | `histmersion merge list\|show\|ledger` | = |
| `backup` | `backup` | `histmersion backup` | = |
| `start_run {pipeline, target, fix, rounds, title, topics, query, tags, kind, …}` | `start_run {body:{pipeline, target, params (a JSON document as text), dryRun, model, budgetUsd, …}}` | `histmersion agent run <pipeline> --target … [--params …]` | → (M9 S9/S10 landed) |
| `run_status {id, …}` | `run_status {body:{…}}` (`POST /api/agents/run-status`) | `histmersion agent show <id>`, `agent runs`, `agent status` | → (M9 landed) |
| `list_approvals` / `decide_approval` | `list_approvals`, `decide_approval {id, decision: approve\|reject}`, `decide_approvals`, `approval_digest` | `histmersion agent approvals`, `histmersion agent decide <id> approve` | → (M9 landed) |
| `manager {action, id, …}` (`show` with id `enrich`, `create`) | `manager {id}`, `managers`, `manager_create {body}`, `manager_items`, `manager_events` | `histmersion agent manager status\|items\|events\|resume <id>`, `agent manager new --kind … [--goal]` | → (M9 S11 landed) |

### 2.2 CLI commands

Same columns, for the commands the texts run (option spelling in §3, B2–B5). Next's commands are generated from
the registry; the list is the generated block of `docs/user-guide/reference/cli.md` plus the client commands
(`import`, `export`, `seed`, `article put|import|export|check|patch`, `merge plan|apply|import`, `library <name> …`,
`bundle *`).

| master | next | status |
|---|---|---|
| `health` | `health` | = |
| `search "<q>" [--tag] [--topic] [--status] [--year-from] [--limit] [--offset]` | `search --q "<q>" [--tag] [--topic] [--status] [--yearFrom] [--limit] [--offset]` | → B2 |
| `search --group time,region --depth N --samples N --as-of Y` | `histogram --by time,region --depth N --samples N --asOf Y` | → B2 |
| `facets <field> [--prefix] [--topic]` | `facets --field <field> [--prefix] [--topic]` | → B2 |
| `get <ck> [--full] [--section] [--heading] [--offset] [--chars]` | `get <ck> [--fullText true] [--section] [--heading] [--offset] [--chars]` | → |
| `passages <ck> "<words>"` | `passages <ck> --q "<words>"` | → B2 |
| `neighbors <ck> [--kind]` | same | = |
| `contradictions [ck] [--since]` | `contradictions [--citekey ck] [--since]` | → |
| `geo-when [--place] [--from] [--to]` | `geo when [--place] [--from] [--to]` | → |
| `histogram [--tag] [--from] [--to]` | same | = |
| `query "<sql>"` | same, or `query --file <f>`, or `query --body '{"sql":"<sql>"}'` | = (G-N4 closed) |
| `schema` | same | = |
| `patch <ck> --status … --topics … --add-edge k:ck --add-finding '<json>' --notes-file f …` | `patch <ck> --body '<SourcePatch JSON>'` | → B4 |
| `rename <old> <new>` | `rename <old> --body '{"newCitekey":"<new>"}'` | → |
| `delete <ck> [--apply]` | `delete <ck> [--body '{"apply":true}']` | → |
| `export <dir> [--no-meta]` | same | = |
| `seed [<dir>] [--force]` | same | = |
| `ingest <doi\|arxiv:id> [--citekey] [--arxiv]` | `ingest --body '{"id":"<doi>","citekey":…,"arxiv":…,"legalOnly":true}'` | → B6 |
| `ingest <file> --citekey … [--title --author --year --doi --quality --acquire-item --no-wait]` | `ingest file <path> --citekey … [--title --author --year --doi --provenance --quality --acquireItem --no-wait]` | → (G-N1 closed) |
| `reocr <ck> [--quality]` (named in `histmersion-ingest` line 46 as `reocr <citekey>`) | same | = (G-N1 closed) |
| `jobs <id>` | `jobs show <id>` | → |
| `jobs` (the list) | `jobs [--kind] [--status] [--limit] [--before]` | = (item 11 closed) |
| `assets <ck>` | same | = |
| `assess <ck\|doi> [--apply] [--force-status]` | `assess --body '{"id":…,"apply":true,"forceStatus":true}'` | → |
| `assess update-retractions` | same; its state `assess retractions` | = |
| `refs <ck> [--apply]` | `refs --body '{"id":…,"apply":true}'` | → |
| `followups <ck> [--since] [--limit] [--apply]` | `followups --body '{"id":…,"since":…,"limit":…,"apply":true}'` | → |
| `discover search "<q>" [--since] [--sort] [--limit] [--not-in-db]` | `discover search --q "<q>" [--since] [--sort] [--limit] [--notInDb true]` | → |
| `discover meta <doi>` | `discover meta --id <doi>` | → |
| `discover wikirefs <url>` | `discover wikirefs --url <url>` | → |
| `archive search "<q>" [--rows]` | `archive search --q "<q>" [--rows]` | → |
| `archive info <id>` | `archive info --id <id>` | → |
| `archive import <id> [--citekey] [--format]` | `archive import --body '{"id":…,"citekey":…,"format":…}'` | → |
| `calibre search ["<q>"] [--unlinked] [--limit]` | `library search calibre [--q] [--unlinked true] [--limit]` | → B8 |
| `calibre import <id> [--citekey] [--format] [--no-convert] [--acquire-item]` | `library import calibre --body '{"id":…,"citekey":…,"format":…,"convert":false}'` (or `--id --citekey --format --acquire-item`) | → B8 (G-N2 closed) |
| `calibre link <ck> <id>` | `library link calibre --body '{"citekey":…,"id":…}'` | → B8 |
| `calibre push <ck> [--file] [--replace]` | `library push calibre --body '{"citekey":…,"replace":true}'` (or `--citekey --replace --file <path>`) | → B8 (G-N2 closed) |
| `calibre update <ck>` / `--all [--apply]` | `library update calibre --body '{"citekey":…}'`, `library update-all calibre --body '{"apply":true}'` | → B8 |
| `calibre set <id> --field k:v …` | `library set calibre --body '{"id":…,"fields":[…]}'` | → B8 |
| `calibre audit` | `library audit calibre` | → B8 |
| `calibre sync [--apply] [--limit]` | `library sync calibre --body '{"apply":true,"limit":N}'` | → B8 |
| `calibre gaps [--limit] [--quiet]` | `library gaps calibre [--limit]`, `calibre gaps [--limit] [--quiet]` | → B8 (G-N2 closed) |
| `queue tasks\|acquire\|log [--all]` | `queue list tasks\|log [--all true]`, `acquire list [--all true]` | → B7 |
| `queue tasks\|log add "<text>" [--topic] [--by-…]` | `queue add tasks\|log --text "<text>" [--topic]` | → B7 |
| `queue acquire add "<text>" [--topic]` | `acquire add --body '{"text":…,"topic":…}'` | → B7 |
| `queue done <id>` | `queue done <id> --status done` | → B7 |
| `queue edit <id> "<text>"` | `queue done <id> --text "<text>"` | → B7 |
| `queue rm <id>` | same | = |
| `queue export <dir>` | `export <dir>` writes `meta/`; `--meta-dir <dir>` elsewhere | → |
| `queue import <dir>` | same (`GOALS.md` is export only) | = (G-N3 closed) |
| `article list [--kind] "<q>"` | `article list [--kind] --q "<q>"` | → B2 |
| `article get <slug>` | same | = |
| `article put [--kind] <file.md>` | `article put <file.md> [--kind] [--strict]` | = |
| `article patch <slug> …` | same flags, `--body` added | = |
| `article check <slug> --edits-file\|--body-file` | same | = |
| `article coverage <slug>` | same | = |
| `article export <dir>` | same | = |
| `article lint <slug> [--fix]` | `article lint <slug>`; `article lint fix <slug>` | → B5 |
| `article rename <old> <new>` | `article rename <old> --body '{"to":"<new>"}'` | → |
| `lint [--rule]… [--fix]` | `lint [--rule]…`; `lint fix [--rule]…` | → B5 |
| `lint --file <f>`, `lint --article`, `lint --source` | `article lint <slug>`, `lint source <ck>`; `lint repair --file <f>` (repairs), `lint text --body …` (checks) | → (item 7 closed) |
| `places search "<q>"` | `places search --q "<q>"` | → |
| `places name add <id> "<name>" --lang <l>` | `places name add <id> --body '{"name":…,"lang":…}'` | → |
| `places set <id> --kind … --from … --to … --reason …` | `places set <id> --body '{"kind":…,"periodStart":…,"periodEnd":…,"reason":…}'` | → |
| `places merge <id> <into> [--reason]` | `places merge <id> --body '{"into":…,"reason":…}'` | → |
| `places rm <id> [--reason]` | `places rm <id> --body '{"reason":…}'` | → |
| `places add <label> --lon --lat --source [--kind] …` | `places add --body '{"label":…,"kind":…,"lon":…,"lat":…,"source":…}'` | → |
| `events search "<q>"` | `events --q "<q>"` | → |
| `events rename <old> <new>` | `events rename <old> --body '{"to":"<new>"}'` | → |
| `goals list` | same | = |
| `goals link <slug> --article <a> \| --item <id>` | `goals link <slug> --kind article --ref <a>` (`queue-item`) | → |
| `goals rename <old> <new>` | `goals rename <old> --to <new>` | → |
| `agent-state set <key> "<json>"` | `agent-state set <key> --value '<json>'` | → |
| `agent-state get <key>`, `agent-state list` | same | = |
| `agent models` | same | = |
| `agent run <pipeline> <target> [--fix] [--follow] …` | `agent run <pipeline> --target … [--fix] [--params …]` | → (M9 landed) |
| `agent show <id>` | same | = (M9 landed) |
| `agent approvals` / `agent approve <id>` | `agent approvals` / `agent decide <id> approve` | → (M9 landed) |
| `agent manager <id> items\|resume\|events`, `agent manager new watch --goal` | `agent manager items\|resume\|events\|status <id>`, `agent manager new --kind watch --goal <g>` | → (M9 S11 landed) |
| `merge plan <f> [--write-template]`, `merge apply <f> --resolutions --plan`, `merge list` | same | = |
| `bundle export <file>` | `bundle export [--output <file>]` | → |
| `config reload` | same | = |
| `plugin add\|list\|status\|rebuild\|rollback\|rm\|new\|repo\|api-jar` | client commands of next's CLI (`cli.md`, "Plugin commands"; `plugin repo`/`api-jar` not checked) | → (M11 landed); `histmersion-dev` only |

### 2.3 REST paths

| master | next | status |
|---|---|---|
| `PATCH /api/events/{id}` with `datings` | same path and body (`patch_event` on MCP, `events patch <id> --body`) | = |
| `PUT /api/events/{id}` (create) | same (not on MCP: `put_event` is excluded, "master had no MCP tool"); `events put <id> --body` | = |
| `GET /api/config` (the public URL) | same; also `histmersion ui config` | = |
| `/mcp` (`histmersion-dev` line 318) | same path; since ADR 0102 every caller authenticates, loopback too: `.mcp.json` sends the assistant key `mcp.key` (`Authorization: Bearer`, written by `just mcp-json`), which holds every permission but `settings.admin`; without a key only `version`, `health`, `session` answer | → (key required) |

### 2.4 The gaps

Already listed in `git show milestone-reaudit:rewrite/milestone-status.md` ("Remaining gaps"): item 2 (MCP file
ingest, MCP renames), 7 (unsaved-text lint, `lint --file`, the CLI repair loop), 11 (jobs list), 12–16 (runs,
approvals, managers, schedules, autopilot), 19 (relink kit and plugin commands). New ones this inventory finds:

| id | gap | skills it stops | proposal |
|---|---|---|---|
| **G-N1** | No CLI command uploads a local file for OCR (master `histmersion ingest <file>`), and none re-OCRs (master `reocr`). Both operations exist on REST only (`ingest_upload`, `reocr_source`, `modules/library/wire/.../ingest/IngestOperations.scala:56–59`, "the document travels as a binary upload"). The upload also lost the creation metadata master accepted (`--title --author --year --doi --provenance`) and the OCR quality (`--quality`; next takes `quality` only on re-OCR). | `import-file` (its whole step 1), `ingest-paper` ("no OA copy" fallback), `histmersion-ingest` (table rows 2–3, OCR paragraph) | a CLI file projection for `ingest_upload` and `reocr_source` (the CLI already streams files for `bundle upload` and `import`), and `quality`, `title`, `authors`, `year`, `doi`, `provenance` as upload parameters; M4 W6a owner |
| **G-N2** | Calibre: `library import` takes no acquisition item (master closed it on success) and does not follow the job; `library push` cannot push a host file (`--file`); `calibre gaps` has no `--quiet` (the reminder mode: one line, exit 1). | `import-calibre` §4, `sync-calibre` §2 and its hook | add `acquireItem` to the collection import body; a file projection on push; `--quiet` as a CLI rendering of `calibre_gaps` |
| **G-N3** | `queue import <dir>` (recovery from `meta/*.md`) and `GOALS.md` in the export are not offered (`docs/user-guide/reference/cli.md:206–207` says so) | `bookkeeping` (lines 11, 68, 72) | the CLI projection over `POST /api/queue/{list}/import`; `goals_export` into `export`'s meta folder |
| **G-N4** | `histmersion query` takes its SQL inside a JSON body, so a statement with quotes or backslashes needs JSON escaping inside shell quoting (the fixer's escaped-link check, B3) | `article-fixer` (interactive), `review-article` §1, `assess-paper`, `update-topic`, `report` | a CLI rendering `query <sql>` (positional, as master), or `--sql` |
| **G-N5** | MCP cannot merge or remove a place (master's `place_override {mergeInto \| remove}`); CLI can | `lint-wiki` (gazetteer decisions through `{{tool:place_override}}`) | include `place_merge`, `place_remove` on MCP (catalogue.write, as `place_override`), or record the decision that only a person does it |

Reconciliation note: the MCP reference's exclusion table gives wrong reasons for two renames. `rename_article`:
"renaming compiled knowledge is the person's decision; master offered agents no tool for it"
(`modules/research/wire/.../articles/ArticleOperations.scala:707`), and `event_rename`: "master had no MCP tool
for them" (`modules/catalogue/wire/.../events/EventsOperations.scala:461`, the shared rationale of the event writes).
Master's `rename_label {kind: article|event|goal|place}` renamed all four over MCP. The goal's reason
(`GoalOperations.scala:232`, "only through its generic rename_label tool") is correct. The corrected sentence for
both: "master renamed it over MCP through `rename_label`; next owes that tool (milestone-status item 2)". The
reference page is generated from these `Rationale` strings (`tools/gen-reference-docs.sh`, checked by
`ReferencePagesSuite`), so the fix is in the two Scala strings plus a regeneration, which needs a build; it goes
with item 2, which removes the exclusions altogether once the rename tools exist.

## 3. Behaviour differences a skill relies on

Each with the edit it needs. B1–B8 are drafted (§6); B9–B16 are notes for the reviewer of the drafts.

- **B1. MCP request bodies move under `body`.** Next projects each REST operation onto one tool: path captures and
  query parameters are top-level arguments, a JSON request body is one argument `body`
  (`modules/operations/src/main/scala/com/histmersion/operations/registry/Tool.scala:36–87`). Master's
  `patch_source {citekey, patch:{…}}`, `put_article {slug, article:{…}}`, `query {sql}`, `followups {id, …}`,
  `queue {action, …}` become `patch_source {citekey, body:{…}}`, `put_article {slug, body:{…}}`,
  `query {body:{sql}}`, `followups {body:{id, …}}`, `queue_add {list, body:{…}}`. The fields inside are master's
  (checked against `openapi.json` for every tool the skills call). A wrong key is refused naming the accepted keys and
  where a misplaced one belongs (`McpSuite` "a write refuses an unknown key"). **Edit:** every call example.
- **B2. The filter's names are REST's, singular.** `query` → `q`; `tags`, `topics`, `places`, `authors` → `tag`,
  `topic`, `place`, `author` (each repeatable / a list); `periodStart`/`periodEnd` → `from`/`to`; CLI
  `--year-from` → `--yearFrom`, `--bbox a,b,c,d` → `--minLon --minLat --maxLon --maxLat`; positional query words →
  `--q`. The count tree moved from `search {groupBy}` to `histogram {by}`. `histogram` lost `region` (use `place`);
  `geo_when` keeps it. **Edit:** `histmersion-query`'s parameter table and recipes, `report`, `lint-wiki`,
  `update-topic`, `histmersion-currency`, `trailhead`.
- **B3. `query` takes JSON.** `histmersion query --body '{"sql":"…"}'`; inside the shell's single quotes a SQL
  string literal `'x'` cannot appear, so the drafts use double-quoted shell with `\"` around the JSON strings, or
  read the value another way (the fixer's `updatedAt`: `histmersion article get <slug> --json`, field
  `article.updatedAt`, `openapi.json` `Row2`). G-N4 proposes the fix.
- **B4. `histmersion patch` takes the whole patch as JSON.** Master's flags (`--status`, `--topics`, `--add-edge`,
  `--add-finding`, `--notes-file`, `--period`, `--if-updated-at`) are gone; the body is the `SourcePatch` the MCP
  tool takes (`metadata.status`, `topics`, `edges.add`, `findings.add`, `notes`, `period`, `ifUpdatedAt`). A long
  notes text has no file option any more. **Edit:** every `histmersion patch` line, with its JSON form.
- **B5. Lint verbs.** `lint --fix` → `lint fix`; `article lint <slug> --fix` → `article lint fix <slug>`; `lint
  --article`/`--source` → `article lint <slug>`/`lint source <ck>`; `lint --file` is missing (item 7). The MCP `lint`
  keeps `rules`, `fix`, `article`, `source`. All 19 rule names the skills use exist on next
  (`modules/library/wire/.../checks/Check.scala`, `research/wire/.../articles/Audit.scala`,
  `library/surface/.../checks/PlacementChecks.scala`, `catalogue/surface/.../checks/CatalogueChecks.scala`); the
  skills' "13 rules" is stale (next serves 34, M8 §63). **Edit:** the counts become "every rule", the verbs change.
- **B6. Two ingests by identifier.** `ingest_doi` (MCP only) is the agent's: the legal open-access chain; the CLI's
  `histmersion ingest --body` is `acquire_ingest`, a person's, which honours `legalOnly`. The owner's standing rule
  (agents ingest with legal-only) is kept by passing `"legalOnly":true` in every CLI example. Both answer with the
  job; follow it with `histmersion jobs show <id>` / `job {id}`.
- **B7. The work lists.** Master's one `queue` tool and its CLI verbs (`queue tasks`, `queue tasks add`, `queue
  edit`) become `queue_list`, `queue_add`, `queue_patch`, `queue_delete` and the acquisition tools `acquire_add`,
  `acquire_list`, `acquire_why`, `acquire_recheck`; CLI `queue list <list>`, `queue add <list> --text`, `queue done
  <id> [--status done] [--text …]` (`queue done` is the patch: give `--status done` to close), `queue rm`, `acquire
  add|list|why|recheck`. `createdBy` is optional on next: an addition that names none is the person's (`manual` over
  MCP), where master refused an MCP add without it (`bookkeeping` lines 51–54). The acquisition add takes no
  `createdBy` (milestone-status item 10). **Edit:** `bookkeeping` (its whole commands block), `histmersion-query`'s
  queue table, every `queue …` line.
- **B8. Calibre is a collection.** `histmersion calibre <verb>` becomes `histmersion library <verb> calibre` (the
  server's collection) or `histmersion library calibre <verb>` (the CLI host's, when the CLI's settings enable the
  plugin; `modules/cli/src/main/scala/com/histmersion/cli/CollectionCommands.scala:454–472`). The owner's server and
  Calibre run on one machine, so the drafts use the generated server form. The bodies are JSON
  (`/api/collections/{name}/…` in `openapi.json`). Still "never `calibredb` directly" (the workspace denies it,
  `.claude/settings.local.json`).
- **B9. Answers are the operation's Markdown, not master's.** Shapes may differ (owner, 2026-12-22). Where a skill
  quotes output (`histmersion-query` recipes A–C, `histmersion-currency` steps 1 and 3) the drafts keep the quoted
  sample as an illustration; the first run after the cut-over replaces any that misleads. No skill parses output
  mechanically except the `grep "\*\*<slug>\*\*"` over `lint` in `review-article` §1, which depends on the corpus
  report's Markdown bolding the slug; check it once on next.
- **B10. Error text.** `histmersion-query` line 254 matches master's `_unknown action 'show' — use list, add, done
  or recheck_`; next has no `action` argument (B7), so the line goes. `get_source` returning `_No source '<key>'_`
  (line 261) is now a refusal (`isError`) with the problem's sentence; the rule "it is not there" still holds.
- **B11. Limits.** One answer cap for every tool, `mcp.result-max-chars` (100 000), with a generic trailer; master's
  `fullText` cap of 60 000 characters (`histmersion-query` line 96) is next's `get_source` default and cap from
  config. Keep the advice, drop the number.
- **B12. M9-owned steps.** `start_run`, `run_status`, approvals: exist on `m9-s9-snap` with new shapes
  (`start_run {body:{pipeline, target, params}}`, `params` a JSON document as text; decisions `approve|reject` as a
  path argument). The pipelines the skills start (`review-article`, `compile-article`) and the `enrich` and
  `watch:<goal>` managers come with M9 S10 and S11. The drafts leave these paragraphs as master wrote them; §5 of
  the plan rewrites them when those slices land.
- **B13. Places resolve the same way.** `search {place:["anatolia"]}` by id matches the polygon and everything nested
  under it, a bare name matches region text (`histmersion-query` recipe B). Next's filter keeps the distinction
  (`FilterLawSuite`); the M8 §70 triage of `/api/places?q=` result sets may change which id a name resolves to.
- **B14. Status vocabulary, edge kinds, signed years, citekey shape:** unchanged (next's `Source.Status`,
  `Edge.Kind` and the int8range encoding are master's, `migration.md` §2).
- **B15. Agent-state keys travel in a path segment.** `review-article` stores its rounds under
  `review/<slug>/round<N>`; next's `agent-state get|set <key>` puts the key in the URL path
  (`/api/agent-state/{key}`). No test covers a key holding `/` (none found under `modules/**/src/test`). The live
  `agent_state` table is empty (read-only `query`, 2026-12-23), so nothing in flight depends on it, but the skill
  does: check the round trip once on next, and if the CLI or Tapir splits the key, encode it or change the scheme.
- **B16. Next offers more writes over MCP than master did.** `merge_apply` (master: "deliberately not an MCP
  tool") and the Calibre collection tools `collection_*` (master: "no MCP tool for Calibre — host-local by
  design"). Owner decision 4: agents may call them; the drafts name the tools and drop master's prose rules.

## 4. The rewrite plan

### 4.1 Files and order

1. `agents/_shared/review-common.md`, `agents/article-fixer.md`, `agents/article-rules-reviewer.md`,
   `agents/article-skeptic.md` — the review panel; the interactive CLI lines only (B2, B3, B4). The headless text
   and the grants are unchanged: every granted tool keeps its name in next's toolbox. Drafted.
2. `docs/writing-guide.md` — two notations (`get_source --full`, `search status:[…]`). Drafted.
3. `skills/histmersion-query`, `histmersion-ingest`, `histmersion-compile`, `histmersion-currency` — the four
   reference skills the others point at. Drafted, except the M9 paragraphs (B12) and the file ingest (G-N1).
4. `skills/bookkeeping`, `find-followups`, `assess-paper`, `lint-wiki`, `report`, `review-article`, `trailhead`,
   `update-topic` — drafted, except B12 paragraphs.
5. `skills/ingest-paper`, `import-archive`, `import-calibre`, `sync-calibre`, `enrich-calibre`, `import-file` —
   drafted where an equivalent exists; `import-file` step 1 and the job-progress/manager paragraphs stay master's
   (G-N1, items 11 and 15).
6. After M9 S10–S13 land: the B12 paragraphs (`start_run`'s pipelines and `params`, `agent run`, the managers'
   commands and tools, `job` progress lines naming the enrich manager). After G-N1: `import-file` step 1.
7. `skills/histmersion-dev` — after M11 S3/S4 (the plugin commands); it is the developer's skill and does not
   block research.

### 4.2 What regenerates, and what breaks on the way

- `plugin/` (skills and the interactive review agents) and `.claude-plugin/marketplace.json` are the generator's
  repository tree. `AgentTreesSuite` "plugin/ and the marketplace are the repository tree generated from agents/ and
  skills/, file for file" fails until they are regenerated. Next has **no writer** for it: the justfile's `plugin`
  recipe still runs master's `server/Test/runMain com.histmersion.server.agents.generatePlugin`, which does not
  exist on next. The first code step is a writer: a `@main` in automation-infra's test sources that writes
  `RuntimeTrees.repository(canonical, settings, known)` with `TreeWriter.write` into the checkout, and the recipe
  pointing at it.
- The server bundles the canonical files at build time (`project/enforcement/AgentDefinitionIndex.scala`, a
  resource generator of automation-infra), so the runtime trees `histmersion agent generate` writes, and the
  embedded agents' prompts, follow the canonical files with no further step.
- `AgentTreesSuite`'s two frozen-answer cases (`agent-trees.txt` of `oracle/m9/frozen/automation/`) pin master's
  generated tree; any skill edit changes their hashes. They are oracle scaffolding (#626): retire them with the
  rewrite and keep the generated-tree laws (idempotence, pruning, the plugin-tree equality).
- `AgentGeneratorSuite` and `PromptTrimSuite` assert prompt text (`--if-updated-at <updatedAt>`, `--reason
  <citekey>=<why>`, `histmersion article coverage <slug>`, `` `mcp__histmersion__check_edits` ``, the skeptic's
  "ignore JDK `sun.misc.Unsafe` stderr warnings"). The drafts keep every asserted string.
- The `histmersion-dev` skill's `.claude/skills` links: on next `.claude/skills` holds the `docs/contributing`
  skills and links to `plugin/skills` (`rewrite/m9/acceptance.md` line 838); unchanged.

### 4.3 The commit sequence at the cut-over

1. This branch's drafts, reviewed against a running next on a restored `*_test` copy (one pass of each skill's
   commands, recorded) — the M12 S1 restored copy serves.
2. The generator writer (§4.2) and `plugin/` regenerated; the frozen tree answers retired.
3. The check of §4.4, green.
4. M12 plan §4 step 7: the research workspace's `.mcp.json` and settings (§5) in the cut-over commit.

### 4.4 The check: no text names a tool or command next lacks

A test, proposed (not written): `SkillSurfaceSuite` in the server's tests, where the production registry is built
(`TestComposition`, as `McpSuite` does). It reads the canonical files with `CanonicalFiles.read` and fails on:

1. a `{{tool:x}}` placeholder in a skill, fragment or definition body that is not a tool of `registry.tools` for the
   owner (the full `/mcp` list);
2. a grant (`tools.histmersion`) that is not an `AgentTool` name (already enforced by `DefinitionFormat`'s
   `ToolsUnoffered`; keep);
3. a backticked call example ``x {k: …}`` or a fenced line `x {k: …}` whose `x` is not a tool, or whose top-level key
   `k` is not a property of the tool's input schema (`Tool.inputSchema`) — this catches master's `patch`/`article`
   wrappers and `query`/`tags`;
4. a `histmersion <words> [--option …]` invocation (inline code or a fenced `bash` block) that
   `Invocation.of(listing, words)` does not parse against the CLI's command listing (the registry's
   `Command.Listing` plus the client commands: `import`, `export`, `seed`, `merge plan|apply|import`, `library
   <name> …`, the file projections of `article`), or whose `--option` the command does not declare.

Placeholders such as `<ck>`, `…` and `"<words>"` are accepted as values. The fix for `Canonical.known` (§1.3) goes
with it: pass the registry's tool names, not the placeholders found in the texts, so `DefinitionFormat`'s own
refusal works at generation time as well (`../design/mcp-redesign.md` §6.3 adds the argument form
`{{tool:x.arg}}`). Run against today's canonical files, rules 1–4 fail on every line §2 marks →, **gap** or
**M9**; against the drafts, only on the lines §6 lists as left.

## 5. The research workspace

The workspace is this repository's checkout (`~/Workspaces/GitHub/histmersion`; the old `~/Documents/research` is
retired). Read, not changed:

- **`.mcp.json`** (untracked, written by `just mcp-json`, `scripts/dev/recipes.sh`): one server `histmersion` at
  `http://localhost:8000/mcp`. Next serves `/mcp` at the same path, but no network is the owner any more (ADR 0102):
  every caller, loopback included, sends a key. Master's `.mcp.json` carries none, so on next its session would see
  only `version`, `health` and `session` (`KeyRequired` for the rest). At the cut-over `.mcp.json` is regenerated
  with `just mcp-json` on next, which writes the assistant key `mcp.key` (drawn beside the settings file on the
  server's first start; every permission but `settings.admin`) as `Authorization: Bearer <key>` into `.mcp.json`
  and `plugin/.mcp.json`, mode `0600`. A request must also name the server by one of its host names (`auth.hosts`):
  check that `localhost` is among them, or give `just mcp-json` the configured public URL. The skills' `{{tool:x}}` render as `mcp__histmersion__x`: the
  server's key in `.mcp.json` must stay `histmersion`.
- **A second MCP server at user scope**, `hist-db` (`~/.claude.json`), points at the same URL. Every session then
  lists each tool twice (this session shows both `mcp__hist-db__*` and `mcp__histmersion__*`); with next's 160
  tools that is about 320 tool entries in the tool search. Owner decision: remove `hist-db`, or keep it as the
  read-only alias it seems to be used as.
- **The read-only `query` tool.** Used interactively for analysis (e.g. `../design/mcp-redesign.md` §2 read the
  live `agent_messages` through it). On next it is `query {body:{sql}}`, still a read-only transaction as the
  `histmersion_query` role with `query.timeout-ms` (`reference.conf:537–549`); `schema` lists what it may read.
  The adopted schema (`migration.md` §2) keeps table and column names, so saved SQL keeps working.
- **`.claude/settings.local.json`**: allows `Bash(histmersion:*)` (all CLI calls, unchanged), denies `calibredb`
  and in-place `sed`/`perl`, enables the `.mcp.json` server `histmersion`, and runs the `deny-push-next.sh` hook.
  None of it names a tool or a command that changes.
- **Hooks**: the checkout's `.claude/hooks/deny-script-edits.sh` (next's tree adds `deny-enforcement-edits.sh`);
  the user's `~/.claude/settings.json` hooks (backup, herdr state, the text-polling guard). None names a
  Histmersion tool or command. Two skills mention hooks that are not wired anywhere today: the `article-gate`
  reminder after `article put/patch` (`review-article` line 14) and the `calibre gaps --quiet` reminder
  (`sync-calibre` line 14). Owner decision 5: the sentences are dropped from the drafts.
- **The plugin marketplace** `histmersion` (`~/.claude/settings.json` `extraKnownMarketplaces`, a directory source:
  the checkout) serves `plugin/` and `.claude-plugin/marketplace.json`; after the cut-over it serves next's
  regenerated tree (§4.2).
- **`CLAUDE.md`** of the workspace is the repository's `AGENTS.md`; next's replaces it with the tree.

## 6. The drafts (second commit)

Rewritten on this branch, behaviour-preserving, for every reference whose next equivalent exists: the 19 skills
except `histmersion-dev`, the three review-panel definitions with CLI lines (`article-fixer`,
`article-rules-reviewer`, `article-skeptic`) and `review-common`, and `docs/writing-guide.md`. The other twelve
definitions and the fragments `review-fixer`, `review-rules`, `review-skeptic` name only agent-toolbox tools, which
next keeps, and are unchanged.
Each draft changes names, argument shapes and command spellings only; no rule, step or sentence of judgement
changes. Left as master wrote them, because next has no equivalent yet:

| file | lines (master numbering) | reason |
|---|---|---|
| `skills/import-file/SKILL.md` | 13–37 (upload and OCR), 39–50 (job progress and the enrich manager) | G-N1; items 11, 15 |
| `skills/histmersion-ingest/SKILL.md` | 17–18 (the table rows for a file the server or the user can read), 23–25 (the note on two ingest tools), 45–46 (`--quality`, `reocr`), 100–108 (auto-enrich and the enrich manager), 157 (`rename_label`; the CLI forms beside it are drafted) | G-N1; items 2, 15 |
| `skills/ingest-paper/SKILL.md` | 30 (the file fallback `histmersion ingest <path>`) | G-N1 |
| `skills/bookkeeping/SKILL.md` | 43–44 (`--acquire-item` on a file ingest and a Calibre import, `acquireItem` on `{{tool:ingest}}`) | G-N1, G-N2 |
| `skills/histmersion-compile/SKILL.md` | 98 (`histmersion lint --file`) | item 7 |
| `skills/ingest-paper/SKILL.md`, `import-archive`, `import-calibre` | the "First check whether the server already queued it" paragraph (`manager`, `agent manager enrich`) | item 15 (M9 S11) |
| `skills/histmersion-compile/SKILL.md` | 13–24 ("hand the five phases to the server") | B12 (M9 S10) |
| `skills/review-article/SKILL.md` | 26–33 (§0, the server panel) | B12 (M9 S10) |
| `skills/update-topic/SKILL.md` | 97–102 (the watcher manager) | item 15 (M9 S11) |
| `skills/bookkeeping/SKILL.md` | the `queue import` sentence; `GOALS.md` in the export | G-N3 |
| `skills/sync-calibre/SKILL.md` | `push --file`; `--quiet` in "Done means" | G-N2 |
| `skills/import-calibre/SKILL.md` | `--acquire-item`, `--no-wait` on the Calibre import | G-N2 |
| `skills/lint-wiki/SKILL.md` | MCP merge/remove of a place through `{{tool:place_override}}` | G-N5 |
| `skills/histmersion-dev/SKILL.md` | all | M11 S3/S4; developer skill |

`plugin/` is **not** regenerated on this branch (no writer on next, §4.2), so `AgentTreesSuite`'s plugin-tree case
fails here by design until step 2 of §4.3.

### 6.1 T10 (2026-12-27): every row above is rewritten

G-N1–G-N5 closed on next (`../milestone-status.md` items 21–25) and M9 S10–S13 landed, so the T10 branch
(`m12-t10-skills`) rewrote every row of the table except `histmersion-dev` (the developer's skill, not a research
one; its plugin commands are client commands next has): `ingest file`, `reocr`, the positional `query "<sql>"`,
`library import calibre --acquire-item`, `library push calibre --file`, `calibre gaps --quiet`, `queue import`,
`place_merge`/`place_remove`, `rename_article`/`event_rename`/`goal_rename`/`place_rename`, `lint repair --file`
and `lint_text`, `agent run <pipeline> --target`, `start_run {body:{…}}`, `agent decide <id> approve`, `job`,
`agent manager items|resume|events <id>`, `agent manager new --kind watch`, `manager_create`, `manager_events`.
§4.2 step 2 is done: `just plugin` runs next's writer (`server/Test/runMain com.histmersion.server.generatePlugin`)
and `plugin/` is regenerated. §4.4's check is `SkillSurfaceSuite` (server tests): placeholders, MCP call examples
(a skill's top-level arguments against the public tool's schema; an agent definition, a fragment and the writing
guide speak to the agent toolbox, whose arguments are master's, so only their tool names are checked) and every
`histmersion …` line against the server's command listing and the CLI's client commands. It also refuses a tool
description or a canonical text naming `job_status`, `job_control` or `rename_label`; four answers of next's own
still told the reader to poll `job_status` and now name `job`. The accepted renames are listed once, in
`surface-renames.md`.

### 6.2 The cut-over pass (2026-12-31, branch `skills-cutover`)

Checked against next's generated reference pages (`docs/user-guide/reference/mcp-tools.md`, `cli.md`) at
`0773b7fd1f`:

- Every `{{tool:x}}` placeholder in `skills/`, `agents/` and `docs/writing-guide.md` names a tool of the MCP
  reference, and every next-side MCP name in §2.1 exists there. §2's rows that still said **gap** or **M9** for
  work T10 closed are rewritten to next's names: `place_merge`/`place_remove`, the four renames, `lint_text` and
  `lint repair --file`, `ingest` and `ingest file`/`reocr`, `jobs`, `start_run`/`agent run <pipeline>`, the
  approvals, `manager`/`manager_create`/`manager_items`/`manager_events` and `agent manager …`, `library import
  --acquire-item`, `library push --file`, `calibre gaps --quiet`, `queue import`, positional `query "<sql>"`, the
  plugin client commands. §2.3's `/mcp` row followed ADR 0102 (no network is the owner).
- Owner decisions 4 and 5 were already in the texts (T10): `histmersion-ingest` names `merge_apply`,
  `import-calibre` the `collection_*` tools, and no text mentions the `article-gate` or `calibre gaps --quiet`
  hooks. `sync-calibre`'s "Done means" keeps `calibre gaps --quiet` as a command, which next has.
- MCP authentication (owner decision after ADR 0102): `histmersion-query`, the one skill that says how an agent
  reaches the server, now says MCP needs the assistant key `mcp.key` (every permission but `settings.admin`),
  sent by `.mcp.json` as `Authorization: Bearer`, and that `just mcp-json` writes it; without it only `version`,
  `health`, `session` answer (`KeyRequired`). Next has no installer step that writes `.mcp.json`: the server
  draws `mcp.key` on its first start and `just mcp-json` copies it, so the skill names that recipe.
- Master's `just restart` and `just install` are not recipes of next's justfile: `histmersion-query`'s "server
  down" line names the service restart (launchd / systemd), `histmersion-ingest` the corpus setting
  (`histmersion.corpus.dir`) in place of "set by `just install`".
- `plugin/` regenerated with `server/Test/runMain com.histmersion.server.generatePlugin`.

Left:

- `skills/histmersion-dev/SKILL.md` still names master's `just install`, `just restart`, `just logs`, `just
  health` and `./tools/check_skills.sh` (none exist on next; the check is `SkillSurfaceSuite`). It is the developer's
  skill (§4.1 step 7), not a research one.
- `plugin/README.md` is hand-written, not generated, and kept by the writer: it still lists master's tools, says
  `just install` writes `.mcp.json` and names `./tools/check_skills.sh`. It needs a hand edit outside this lane's
  rule (canonical files only).
- `docs/user-guide/reference/mcp-tools.md` line 165 still says "**83 tools**" and "`just install` runs" `just
  mcp-json`, and "`queue` `add` refuses an item without it": master's prose around the generated table.
- `justfile`'s `plugin` recipe runs `sbt --client`; a lane under the `--server -batch` rule runs the `runMain`
  itself.
- The runbook's `hist-db` removal (owner decision 3) is not this lane's.
- When the texts take effect (runbook §5.8): the research workspace is the main checkout, on master, and its
  plugin marketplace serves that checkout's `plugin/`. These rewritten skills reach research sessions only at the
  promotion of next to master (or when that checkout switches to next), together with the regenerated `.mcp.json`;
  until then sessions keep master's skills against master's server, which is consistent.

## Open questions for the owner

None left: the five questions of the first draft are answered under "Owner decisions (2026-12-23)" at the top.
