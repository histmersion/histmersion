# MCP tools (83), agent tools (10), agent roles (15)

Sources: `modules/server/src/test/resources/contract/mcp-tools.json` (the `tools/list` answer, `ContractSnapshotSuite`),
`contract/toolbox.json` (the engine's toolbox and roles), `oracle/automation/workflows.txt` and
`oracle/registries/engine.txt`; master `4bbd94b98`. Descriptions are the first line of each tool's description, cut.

The research workspace's skills and agents call these by name; the names and their semantics are part of the
cut-over acceptance (`../migration.md` §6 decides what may change).

## The MCP endpoint `/mcp` (83 tools, in `tools/list` order)

- [ ] `ping` — Liveness check for the Histmersion MCP server
- [ ] `search` — Search the corpus. The SOURCE (paper/book) is the unit of every result
- [ ] `facets` — List the vocabulary of one dimension (tags, authors, places, topics, status)
- [ ] `get_source` — Fetch one source by citekey; `section` selects what to return
- [ ] `passages` — Find a word, phrase or quotation inside ONE source's full text
- [ ] `geo_when` — Findings at a place and/or deep-time range, as Markdown
- [ ] `histogram` — Counts of sources (or findings) per adaptive time bucket
- [ ] `neighbors` — Typed edges to/from a source
- [ ] `graph` — BFS traversal of the citation/relationship network around a source
- [ ] `contradictions` — Disagreement edges and contested statuses in the corpus
- [ ] `put_source` — Create or REPLACE an entire source
- [ ] `patch_source` — Selectively enrich an existing source
- [ ] `rename_source` — Give a source a NEW citekey
- [ ] `export_source` — Render a source as the Markdown note it would be on disk
- [ ] `backup` — Take a full pg_dump backup, server-side
- [ ] `config` — The server's own settings (get, set)
- [ ] `vacuum` — Run PostgreSQL VACUUM (ANALYZE)
- [ ] `list_articles` — List/search the compiled articles
- [ ] `get_article` — Fetch one compiled article by slug, by parts
- [ ] `put_article` — Create or REPLACE a whole article
- [ ] `patch_article` — Extend or correct an existing article
- [ ] `check_edits` — Dry-run a change to an article against the review checks
- [ ] `article_coverage` — The coverage of one article from the filter it records
- [ ] `article_review` — Where one article stands with the review panel
- [ ] `export_article` — Render an article as its Markdown note
- [ ] `article_versions` — The edit history of one article
- [ ] `article_version` — The full body of one historical version
- [ ] `places` — The gazetteer: places, names, temporally scoped hierarchy
- [ ] `place_names` — Names added by hand to gazetteer places
- [ ] `place_override` — Curate a gazetteer place by hand (kind, …)
- [ ] `add_place` — Add a point place the gazetteer does not have
- [ ] `periods` — Named periods (PeriodO)
- [ ] `events` — Events database (CIDOC-CRM compatible, four-point time-spans)
- [ ] `patch_event` — Update fields of one event
- [ ] `attestations` — Source references linking entities to passages
- [ ] `put_attestation` — Create an attestation
- [ ] `delete_attestation` — Delete an attestation
- [ ] `goals` — Research goals: list or one
- [ ] `put_goal` — Create or replace a research goal
- [ ] `patch_goal` — Update fields of a goal
- [ ] `agent_state` — Key-value store that survives across sessions
- [ ] `delete_agent_state` — Delete an agent state key
- [ ] `ingest` — OCR a PDF/EPUB into a source and keep its figures
- [ ] `job_status` — Where an OCR job got to
- [ ] `job_control` — Pause, resume or cancel a job
- [ ] `activity` — Agent runs, jobs, worklog lines and decisions in one list
- [ ] `log` — The structured log, step by step
- [ ] `assets` — The figures stored with a source
- [ ] `patch_asset` — Update metadata on an asset
- [ ] `asset_links` — Search/show asset links
- [ ] `delete_asset_link` — Delete an asset link
- [x] `merge_plan` — Plan the import of another collection's bundle (read-only), M8 S7
- [x] `merges` — What this collection took in from other collections (read-only), M8 S7
- [ ] `rename_label` — New slug or id for an article, event, goal or place
- [ ] `lint` — Health-check the corpus, 34 rules
- [ ] `queue` — The three lists: acquire, tasks, log
- [ ] `query` — One read-only SQL statement
- [ ] `schema` — Tables, columns and types `query` can read
- [ ] `backups` — List the backup archives
- [ ] `bookmarks` — The person's bookmarks (read only)
- [ ] `notes` — The person's notes (read only)
- [ ] `event_links` — Link events to the corpus without guessing
- [ ] `event_corrections` — Catalogue event fields corrected by hand
- [ ] `start_run` — Start an embedded agent pipeline on the server
- [ ] `run_status` — Embedded agent runs: one or the list
- [ ] `list_approvals` — Changes agent runs proposed, for a person to decide
- [ ] `decide_approval` — Approve or reject one approval
- [ ] `goal_links` — Link or unlink a goal to a source, article, search, …
- [ ] `goal_schedule` — A goal's watcher schedules
- [ ] `agent_models` — Each step role's model chain
- [ ] `set_agent_models` — Change the agents' models
- [ ] `manager` — The persistent process managers
- [ ] `scheduler` — The central agent scheduler
- [ ] `discover` — Literature not in the corpus yet (OpenAlex, Crossref, Wikipedia)
- [ ] `refs` — A paper's deposited reference list, resolved
- [ ] `assess` — Retraction, correction and impact verdict
- [ ] `followups` — Papers citing this one, with intents
- [ ] `ingest_doi` — Bring a paper in from its identifier (legal OA)
- [ ] `archive` — Internet Archive search, info, import
- [ ] `candidates` — New sources found for the goals by the deterministic search
- [ ] `collection` — The source collections (Calibre, archive.org)
- [ ] `research_state` — Every open item and who acts next
- [ ] `acquire_why` — Why one acquisition item is where it is

## The agent MCP endpoint `/mcp/agent` and the engine's toolbox (10 tools)

A run's token selects its agent; the endpoint offers only that agent's allowlisted tools (ADR 0037).

- [ ] `get_source` · `passages` · `search` · `facets` · `neighbors` · `query` (library contributes)
- [ ] `get_article` · `check_edits` · `article_coverage` (research contributes)
- [ ] `followups` (library acquisition contributes)

## Agent roles (15, `toolbox.json` `roles`) and their tool allowlists (`workflows.txt`)

- [ ] `acquisition-ranker` — none
- [ ] `article-cold-reader` — none
- [ ] `article-fixer` — get_source, passages, neighbors, search, query, check_edits
- [ ] `article-planner` — search, facets, get_article, article_coverage, get_source
- [ ] `article-rules-reviewer` — get_source, passages, neighbors, search, query, article_coverage
- [ ] `article-skeptic` — get_source, passages, neighbors, search, query, followups
- [ ] `compile-extractor` — none
- [ ] `compile-writer` — check_edits
- [ ] `enrich-classify` — facets, search
- [ ] `enrich-findings` — none
- [ ] `enrich-notes` — none
- [ ] `filter-inferrer` — search, facets, get_article, get_source
- [ ] `goal-planner` — search, facets, get_source
- [ ] `hint-reader` — none
- [ ] `probe` — get_source

The canonical agent and skill texts (`skills/`, `agents/`) and the generated plugin tree (`plugin/`,
`.claude-plugin/marketplace.json`, `PluginTreeSuite`) are part of this surface: the new app's generator renders the same
trees for Claude Code, Codex and opencode (`background.md`, "agent definitions").
