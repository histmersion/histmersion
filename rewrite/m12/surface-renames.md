# M12 T10: the accepted MCP and CLI renames the research workspace follows

The list `runbook.md` §9 T10 asks for: every name of master's MCP tools and CLI commands that the canonical skills,
agent definitions, fragments and the writing guide used, with next's name. The owner accepted moving the texts to
next's per-operation surfaces at the cut-over (`skills-cutover.md`, "Owner decisions (2026-12-23)", 1, 4 and 5);
the MCP redesign after the cut-over renames them again. `SkillSurfaceSuite` (server tests) holds the texts to next's
registry: every `{{tool:x}}`, every MCP call example and its top-level arguments, and every `histmersion …` command
line must exist on next. A shape that changed under a kept name is listed under "Kept names, new shapes".

## MCP tools

| master | next | notes |
|---|---|---|
| `ping` | `health` (also `version`) | |
| `config` | `settings`, `settings_write`, `config_reload` | |
| `job_status {id}` | `job {id}` | the list: `jobs {kind, status, limit, before}` |
| `job_status {}` | `jobs` | |
| `job_control {id, action}` | `job_pause`, `job_resume`, `job_cancel` | |
| `queue {action:"list"}` | `queue_list {list, all, goal, job}`; acquisition: `acquire_list` | |
| `queue {action:"add"}` | `queue_add {list, body}`; acquisition: `acquire_add {body}` | `createdBy` optional (the caller's) |
| `queue {action:"done"}` | `queue_patch {id, body:{status:"done"}}` | `queue_patch` changes any field |
| (CLI only) `queue rm` | `queue_delete {id}` | |
| `archive {query}` / `{id}` / `{id, import}` | `archive_search {q, rows}`, `archive_info {id}`, `archive_import {body}` | |
| `collection {name, action, …}` | `collection_list`, `collection_info`, `collection_search`, `collection_import`, `collection_link`, `collection_push`, `collection_update`, `collection_update_all`, `collection_set`, `collection_gaps`, `collection_sync`, `collection_audit`; Calibre's own `calibre_gaps`, `calibre_meta`, `calibre_pushed` | owner decision 4: agents may call the Calibre writes |
| `rename_label {kind, from, to}` | `rename_article {slug, body}`, `event_rename {id, body}`, `goal_rename {slug, body}`, `place_rename {id, body}` | |
| `activity` | none on MCP; `log` (the structured log) and `research_state` | `migration.md` §6, M10 S9 row |
| `assess {updateRetractions:true}` | `update_retractions` | |
| `assess {retractionsStatus:true}` | `retractions` | |
| `discover {doi}` | `work_meta {id}` | |
| `discover {wikipediaUrl}` | `wikirefs {url}` | |
| `search {groupBy, depth, samples, asOf}` | `histogram {by, depth, samples, asOf}` | the count tree |
| `place_names {placeId, name, lang}` | `place_name_add {id, body}`; `remove: true` → `place_name_remove {id, body}`; the list `place_names {place}` | |
| `place_override {mergeInto}` / `{remove}` | `place_merge {id, body}`, `place_remove {id, body}` | |
| `goal_links {remove:true}` | `goal_unlink {slug, kind, ref}` | |
| `manager {action, id, …}` | `managers`, `manager {id}`, `manager_create`, `manager_update`, `manager_items`, `manager_item`, `manager_enqueue`, `manager_hints`, `manager_hint`, `manager_unhint`, `manager_events`, `manager_pause`, `manager_resume`, `manager_stop`; `enqueue` | |
| `scheduler {action}` | `scheduler`, `scheduler_strategy`, `scheduler_why`, `stalls` | |
| `goal_schedule {remove:true}` | `goal_unschedule`; the list `goal_schedules` | |
| `decide_approval {ids}` (bulk) | `decide_approvals {body}`; the digest `approval_digest` | |
| `candidates {mark}` / `{sweep}` | `candidates_mark {body}`, `candidates_sweep {body}` | |
| `merge_plan`, `merges` | same; `merge_apply`, `merge_apply_status` are new on MCP | owner decision 4 |
| `lint {text, field}` | `lint_text {body:{text, field}}` | |

## Kept names, new shapes

- A JSON request body is one argument `body`; path captures and query parameters stay top-level (`patch_source
  {citekey, body:{…}}`, `put_article {slug, body:{…}}`, `query {body:{sql}}`, `followups {body:{id, …}}`, `refs`,
  `assess`, `ingest_doi`, `ingest`, `rename_source`, `check_edits`, `put_goal`, `patch_goal`, `goal_links`,
  `merge_plan`, `start_run`, `run_status`).
- The filter's names are REST's, singular: `query` → `q`, `tags`/`topics`/`places`/`authors` → `tag`/`topic`/`place`/
  `author`, `periodStart`/`periodEnd` → `from`/`to` (`search`, `facets`, `histogram`, `geo_when`, `list_articles`,
  `passages {citekey, q}`, `discover {q}`, `events {q}`, `places {q}`). `histogram` has no `region` (use `place`).
- `neighbors {citekey, kind}` (was `kinds`).
- Kept as master: `get_source`, `get_article`, `article_coverage`, `contradictions`, `export_source`, `assets`,
  `lint {rules, fix, article, source}`, `backup`, `merges`, `schema`.

## CLI commands

| master | next |
|---|---|
| `search "<q>" [--year-from]` | `search --q "<q>" [--yearFrom]` |
| `search --group time,region` | `histogram --by time,region` |
| `facets <field>` | `facets --field <field>` |
| `get <ck> --full` | `get <ck> --fullText true` |
| `passages <ck> "<words>"` | `passages <ck> --q "<words>"` |
| `contradictions [ck]` | `contradictions [--citekey ck]` |
| `geo-when` | `geo when` |
| `patch <ck> --status … --add-edge …` | `patch <ck> --body '<SourcePatch JSON>'` |
| `rename <old> <new>` | `rename <old> --body '{"newCitekey":"<new>"}'` |
| `delete <ck> --apply` | `delete <ck> --body '{"apply":true}'` |
| `ingest <doi>` | `ingest --body '{"id":"<doi>","legalOnly":true}'` |
| `ingest <file> --citekey …` | `ingest file <file> --citekey … [--acquireItem]` |
| `jobs <id>` / `jobs` | `jobs show <id>` / `jobs` |
| `assess <id> --apply`, `refs <id>`, `followups <id>` | `assess|refs|followups --body '{"id":…,"apply":true}'` |
| `discover search "<q>"`, `discover meta <doi>`, `discover wikirefs <url>` | `discover search --q`, `discover meta --id`, `discover wikirefs --url` |
| `archive search "<q>"`, `archive info <id>`, `archive import <id>` | `archive search --q`, `archive info --id`, `archive import --body` |
| `calibre <verb> …` | `library <verb> calibre …` (`search`, `import`, `link`, `push`, `update`, `update-all`, `set`, `audit`, `sync`, `gaps`); `calibre gaps [--quiet]` kept |
| `queue tasks|log [--all]` | `queue list tasks|log [--all true]` |
| `queue tasks|log add "<text>"` | `queue add tasks|log --text "<text>"` |
| `queue acquire` / `queue acquire add "<text>"` | `acquire list` / `acquire add --body '{"text":…}'` |
| `queue done <id>` / `queue edit <id> "<text>"` | `queue done <id> --status done` / `queue done <id> --text "<text>"` |
| `queue export <dir>` | `export <dir> --meta-dir <dir>` |
| `article list "<q>"` | `article list --q "<q>"` |
| `article lint <slug> --fix`, `lint --fix` | `article lint fix <slug>`, `lint fix` |
| `lint --article`/`--source`/`--file` | `article lint <slug>`, `lint source <ck>`, `lint repair --file <path>` |
| `article rename <old> <new>`, `events rename <old> <new>` | `… rename <old> --body '{"to":"<new>"}'` |
| `goals rename <old> <new>`, `goals link <slug> --article <a>` | `goals rename <old> --to <new>`, `goals link <slug> --kind article --ref <a>` |
| `places search "<q>"`, `places name add <id> "<n>"`, `places set|merge|rm|add …` | `places search --q`, `places name add <id> --body`, `places set|merge|rm|add … --body` |
| `events search "<q>"` | `events --q "<q>"` |
| `agent-state set <key> "<json>"` | `agent-state set <key> --value '<json>'` |
| `agent run <pipeline> <target> --follow` | `agent run <pipeline> --target <target>` (follows; `--no-wait`) |
| `agent approve <id>` | `agent decide <id> approve` |
| `agent manager <id> items|resume|events` | `agent manager items|resume|events <id>` |
| `agent manager new watch --goal <slug>` | `agent manager new --kind watch --goal <slug>` |
| `bundle export <file>` | `bundle export --output <file>` |

Unchanged: `health`, `neighbors`, `histogram`, `query "<sql>"`, `schema`, `export`, `seed`, `reocr`, `assets`,
`article get|put|patch|check|coverage|export`, `merge plan|apply|list`, `queue rm`, `queue import`, `goals list`,
`agent models`, `agent show`, `agent approvals`, `agent-state get|list`, `config reload`, `plugin …`.

## Dropped from the texts (owner decision 5)

The sentences about the hooks that are not wired: the `article-gate` reminder (`review-article`) and the `calibre
gaps --quiet` reminder hook (`sync-calibre`, `ingest-paper`, `import-archive`, `import-file`). The `--quiet` option
itself exists and stays in `sync-calibre`'s "Done means".
