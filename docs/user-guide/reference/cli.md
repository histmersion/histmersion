# Command line (CLI)

!!! note "Reference generation pending"
    M11 S8 will regenerate this inventory from next's operation registry. Inherited examples and
    generated blocks below may still describe master. Use your running next server's `--help`.

S9 declares `merge apply <bundle> --plan <hash>`, with planning's `--resolutions`, repeated
`--resolve` and `--editions` selections, confirmation, `--json` and bounded job following.
`--no-wait` returns the acknowledgement; `merge apply-status <job>` reads its status.
This draft is blocked in server composition and is not runnable yet; see
[the S9 evidence](https://github.com/histmersion/histmersion/blob/next/rewrite/m8/acceptance.md#60-s9-empty-capture-repair-and-apply-validation-2026-12-16).

On `next`, `histmersion bundle import collection.hmx --dryRun` streams a local bundle and previews it.
Omit `--dryRun` to import. `histmersion merge import <sha256> --dryRun` previews a previously uploaded
bundle; it also accepts `--resolutions file.yaml`, repeated `--resolve issue=decision` and
`--editions merge|separate`. Both commands support `--json`. A dry run leaves owner rows, originals
and merge history unchanged. Imports refuse a snapshot changed during preparation and clean up new originals.

On `next`, `histmersion import <file-or-dir> [--force]` reads source notes on the caller's machine.
It sends each note's YAML and notes text, file mtime, optional converted body and sibling images to
`POST /api/sources/import`. Relative `md_path` values resolve from the corpus root, three parents above
the note file; otherwise figures come from `md/<citekey>/figures`. Missing converted files are optional;
empty, oversized and non-image figure files are omitted. The server validates and publishes the source
and its additive figures atomically. Import requires `library.write`, plus `media.write` when it includes
figures. Newer stored sources are skipped unless `--force` is given. `import --body '<request JSON>'`
retains the direct HTTP form.

On `next`, the server publishes the generated `media providers`, `media import <provider>` and
`media import-job --body '<request JSON>'` commands. The import action
starts and follows a job by default; `--dry-run` previews synchronously and `--no-wait` returns its acknowledgement.
They support `--json` and the same grants as their HTTP operations.

On `next`, `media covers` starts and follows a source pictures job with `media.write`.
`--dry-run` previews its candidates; `--no-wait` returns the queued job. `--citekey`, `--isbn`, `--limit`
and `--refresh` restrict the request. `--no-covers` and `--no-illustrations` exclude either role;
`--no-calibre` and `--no-open-library` select the cover providers independently.
With a nonblank `--citekey`, an apply answers synchronously with the detailed report; `--follow` explicitly
selects the job instead. Bulk applies still start a job.
Calibre covers precede Open Library fallback; illustrations come from the source's stored figures.
The report and acknowledgement support `--json`. `media covers-job --body '<request JSON>'` exposes
the underlying job operation directly. Collection reads use the server's retained plugin authority.

On `next`, `media fill-licences` requires `media.write` and previews the number of blank source-figure
licences that can inherit nonblank source rights. Pass `--apply true` to write them atomically. Explicit figure
rights and provider pictures are retained; the response includes counts per source and supports `--json`.

On `next`, `asset-links search` requires `media.read` and accepts `--citekey`, `--asset`, `--target_type`
and `--target_id`. `asset-links add --body '{"citekey":"source2001_x","assetName":"figure.png","relation":"depicts","targetType":"place","targetId":"some_place"}'`
requires `media.write`; an identical create retains its id and creator. `asset-links rm <id>` requires
`media.write` and refuses a missing link. All three commands support `--json` and use the same operations
as HTTP and MCP. Their generated argument names and JSON body form above are the `next` syntax.

On `next`, `media list`, `media show --uid <uuid>`, `media facets` and `media geo` require
`media.read` and support `--json`. List filters are `--provider`, `--license`, `--place`, `--event`,
`--q`, `--limit` and `--offset`; geo accepts `--kind`, `--provider`, `--license`, `--from`, `--to`
and `--limit`. All use the server's declared picture operations.

`asset show --citekey <key> --name <name>` reads metadata with `media.read`.
`assets --citekey <key>` lists file metadata and URLs with the same grant; an unknown source has no files.
`asset patch --citekey <key> --name <name> --body '{"revision":1,"caption":null}'` requires
`media.write`; read the current revision before patching. These commands support `--json`.

On `next`, `restore <file> [--force]` asks for confirmation; `--yes` confirms without an interactive
terminal. `maintenance vacuum [--analyze] [--table <name>]...` follows the returned job unless
`--no-wait` is supplied. `maintenance status` inspects the exclusive operation. Restore, vacuum and
`reindex [--after <citekey>] [--limit <sources>]` require `settings.write`; status requires `settings.read`.
Reindex returns a continuation cursor and remaining source count. Confirmation and job following use
the server's command descriptors.

On `next`, `histmersion article put file.md` deliberately imports one note with force,
then reports its formatting. `--kind` supplies a fallback and `--strict` refuses formatting
errors. `article import dir` visits sorted top-level and one-level child `.md` files,
skipping `sources`; filenames and directory kinds supply fallbacks, while frontmatter wins.
Import sends file mtimes and respects newer stored articles unless `--force` is given.
Individual failures are reported while the remaining files continue. `article export dir`
writes every note verbatim to `<dir>/<kind>/<slug>.md`; a partial export fails the command.

`article patch slug --json '<patch>'` supplies a baseline; named flags and body/append
files override their parts. Tag and filter flags replace those groups. `--reason`,
`--critique-reason` and `--extra-query` are repeatable. `--clear-filter` conflicts with
filter flags. `article check slug` takes exactly one of `--edits-file edits.json` and
`--body-file draft.md`, with optional `--kind`; the latter drops frontmatter and preserves
the draft body. Use `--json` for raw HTTP output; on patch, it takes the baseline JSON,
so prefix the command with `--json` to select raw output. All file operations
run on the client through the server's command descriptors and require the same HTTP permissions.

On `next`, the acquire commands are `acquire add`, `acquire list`, `acquire recheck` and
`acquire why`; `ACQUIRE.md` is written by `histmersion export` into its meta folder. Writes take
their JSON request under `--body`. An item of any list is marked done, edited or removed with the
queue commands: `histmersion queue done 6 --status done --reason bought`, `histmersion queue rm 6`.
Preview a legal recheck with `histmersion acquire recheck --body '{"dryRun":true}'`.
Candidates use `candidates list`, `candidates sweep --body '{"goal":"my-goal"}'`,
`candidates mark --body '{"ids":[1],"state":"seen"}'` and `candidates watches --goal my-goal`.
`histmersion state` combines open approvals, acquisitions, tasks and paused runs;
use `--kind acquisition` for acquisition evidence alone, or filter by `--who` and
`--goal`. All commands support `--json`.

On `next`, `histmersion log` takes the REST filter names (`--trace`, `--label`, `--job`,
`--run`, `--source`, `--problem`, `--kind`, `--since`, `--until`, `--limit`, `--before`) and
reads the log file with `--from file` in place of `--file`. `histmersion log problem <id>`
prints every step of the trace a problem was raised in, oldest first, as
`GET /api/problems/{id}` does. Reading the log needs the settings-read permission.

On `next`, `histmersion lint [--rule <name>]...` prints the corpus report of
`GET /api/lint`, and `histmersion lint fix [--rule <name>]...` applies the safe repairs of
`POST /api/lint/fix` and prints what it did. `lint fix` makes one bounded pass; run it
again while it reports sources still stale. The `--fix`, `--article`, `--source` and
`--file` flags of the combined command are not offered yet; one article or source is
checked by `article lint` and `lint source`.

On `next`, `histmersion lint source --citekey <key>` reports formatting issues in
a source's summary and notes. `histmersion fix source format --citekey <key>`
applies safe repairs and reports what remains. Both support `--json`. Source
`put` and `patch` accept `--strict true` to refuse formatting errors before writing;
warnings are accepted. Their successful answers include a formatting notice when
issues remain. The CLI uses the same REST operations and permissions.

On `next`, `histmersion search`, `geo when`, `facets`, `histogram`, `query` and `schema`
use the library's shared operations. The filter options use the REST names (`--q`,
`--tag`, `--author`, `--place`, `--topic`); repeat list options. Use
`histmersion query --body '{"sql":"SELECT citekey FROM sources ORDER BY citekey LIMIT 10"}'`
for a statement, and `histmersion schema` for the relations it may read. Each command
supports `--json` and otherwise prints the same Markdown as MCP.

`histmersion` is the command-line front door. It is a **pure HTTP client** of the server: it holds
no database password, and everything it does goes through the same handlers as the web page and the
MCP tools. Every command prints the **same Markdown** the matching MCP tool returns. Every command
takes `--json` for scripts: most then print the server's JSON answer, and on **any** failure every
command prints, on stdout, the body a failed API request answers — `{"problems": [{"group", "case",
"data", "text"}]}` — beside the exit code. (`patch` and `article patch` are the exception: their
`--json` takes the whole patch as JSON.)

- `histmersion --help` lists the commands, `histmersion <command> --help` one command's options.
- `--server <url>` (or `HISTMERSION_SERVER_URL`, or `cli.server-url` in the settings file) points it
  at another server.
- Years are signed integers: 3300 BCE is `-3300`.
- A command that waits for a job or a backup (an ingest, `backup`, `vacuum`…) waits at most six hours,
  or `cli.follow-timeout-seconds` (`HISTMERSION_FOLLOW_TIMEOUT`) seconds; a status check that fails for a moment (the server
  restarting) is asked again after 1, 2, 4, 8 s, up to five times in a row. Work still running at the
  end of the wait, or checks that keep failing, exit 8 (outcome unknown) with the last state seen: the
  job goes on on the server, and `histmersion jobs` shows how it ends. `--no-wait` prints the job
  as it started and returns at once. The checks' interval, their longest wait and how many may fail
  are `cli.follow-poll-millis`, `cli.follow-backoff-seconds` and `cli.follow-failed-polls`.
- Exit codes: see below. Each failure's code follows from the kind of problem it is, so a script can
  tell what to do next.

## Exit codes

| code | name | what to do next |
|---|---|---|
| `0` | success | — |
| `1` | usage | The command, its input or this machine's setup is wrong (a bad flag, a missing local file, a broken settings file). Fix it; sent again unchanged it fails again. |
| `2` | refused | The server refused the request, or the work failed (a rule, a policy, a failed job, a tool that exited badly). Sending it again unchanged does not help. |
| `3` | unreachable | The server could not be reached, and nothing was sent or nothing changed. Sending it again is safe. |
| `4` | not found | What the command names does not exist. |
| `5` | conflict | The record is not in the state the command expects: changed since it was read (`--if-updated-at`), already there, or in use. Read it again, then decide. |
| `6` | unavailable | The server, or a service it needs, is busy, under maintenance, out of allowance or down for now. Try again later. |
| `7` | fault | A bug, damaged stored data, or a server that cannot work as it is set up. The message and the server's log say what failed. |
| `8` | outcome unknown | A write was sent and no final answer came (the connection ended, or the job was still running when the wait ran out). It may have been applied: check before sending it again. |

Among several problems, an unknown outcome decides the code first, then "unreachable", else the
first problem's code.

## Every command

On the `next` server, `histmersion data credits` lists dataset sources, uses, licences and
attribution. `--json` retains the source URL, optional licence URL and `onMap` flag for each
record. The command is discovered from the server and requires instance-read permission.

On the `next` server, `histmersion goals list|show|get|put|update|delete|rename|link|unlink` are the
goal operations of the REST API: `get` prints a goal with its sub-goals, links and approved plan,
`show` its record; `update` takes `--title`, `--status`, `--notes`, `--budget-usd`, `--from`, `--to`;
`link` takes `--kind`, `--ref` and `--note`; `rename` takes `--to`; `put` takes the goal as `--body`.
Reads need research-read and writes research-write permission. `goals plan`, `schedule` and
`schedules` wait for the engine.

On the `next` server, `histmersion queue list|add|done|rm` are the work lists' operations:
`queue list tasks` shows the open items (`--all` every item and the prose blocks, `--goal <slug>` the
items serving a goal, `--job <id>` those a run or job wrote or ticked off); `queue add tasks --text …`
takes `--topic`, `--status`, `--reason`, `--goal` and `--job` (a log item given no topic joins today's
entry); `queue done <id>` changes an item of any list (`--status done|open|note`, `--text`, `--topic`,
`--reason`, `--goal`, `--closed-by`, `--actor person|agents`; an empty value clears a topic, reason or
goal); `queue rm <id>` removes one. The acquisition list is read and added to with `acquire list` and
`acquire add`. `histmersion agent-state list|get|set|delete` reads and writes the agents' scratch state:
`set <key> --value '<json>'` stores a JSON document as the database normalises it. Reads need
research-read and writes research-write permission.

On the `next` server, `histmersion data storage` reports the configured basemap directory's
size, file count, archive and cache details, volume space and shrink advice. It requires
settings-read permission. `--json` returns entries, volumes and measurement problems;
partial byte and file counts are lower bounds.

On the `next` server, `histmersion export <dir>` writes the Markdown mirror into `<dir>`: every
source note under `sources/<citekey>.md` and every article note under `<kind>/<slug>.md`, each
rendered by the same renderer as `export_source` and `article export`. A full export removes the
notes of known old citekeys from `sources/` and nothing else; `--only <record>` (repeatable) writes
just the named records and removes nothing. The work lists go to `meta/ACQUIRE.md`, `meta/TASKS.md`
and `meta/LOG.md`, as `GET /api/queue/{list}/export` renders them; `--meta-dir <directory>` writes them there instead
and `--no-meta` leaves them out. `histmersion mirror note <name> <record>` prints one
mirror note. Both require settings-read permission.

On the `next` server, `histmersion seed <dir>` imports a folder of notes. When `<dir>` is a folder on
this machine, the CLI reads it like `histmersion import`: the source notes of `<dir>/sources` (or of
`<dir>` itself), with their bodies and figures, then `edges resolve`, then the article notes of the
folder around the sources. Otherwise the server seeds `<dir>` inside its corpus folder
(`histmersion.corpus.dir`, `HISTMERSION_CORPUS_DIR`); with no `<dir>`, the whole corpus folder. A note
older than its stored source is skipped unless `--force`. `GOALS.md`, `queue export`/`queue import
<dir>` and the per-kind directory options of master's `export` are not yet available.

On the `next` server, `histmersion events` lists events. Use `--text siege` for
event labels and descriptions, `--title <text>` for labels, and `--tag` or `--place`
for the linked sources. `--from` and `--to` accept either order. The related commands
are `events show <id>`, `events geo`, `events leads`, `events corrections` and
`events catalogues`; each supports `--json`.

The table below describes the `master` CLI. It is **generated** from that CLI's
`--help` (`just cli-docs`); the `next` commands described above supersede those rows.

<!-- BEGIN CLI REFERENCE (generated by tools/gen-cli-docs.sh — do not edit by hand) -->

| command | what it does |
|---|---|
| `histmersion version [--json]` | Print the CLI and server versions |
| `histmersion health [--json]` | Server health (db, schema version) |
| `histmersion about [--json]` | Server build (version, commit), health, job queue, last backup, store counts and storage on disk |
| `histmersion seed [--force] [--json] [<dir>]` | Import a wiki/ or wiki/sources directory (articles beside it come too) — read on the HOST when that path exists here, otherwise asked of the SERVER (empty = configured corpus dir) |
| `histmersion reindex [--json]` | Rebuild the full-text chunk index for every source |
| `histmersion search [--group <string>] [--depth <integer>] [--as-of <integer>] [--samples <integer>] [--unit <string>] [--brief] [--tag <string>]... [--author <string>]... [--place <string>]... [--topic <string>]... [--status <string>]... [--year-from <integer>] [--year-to <integer>] [--from <integer>] [--to <integer>] [--bbox <string>] [--sort <string>] [--limit <integer>] [--offset <integer>] [--title <string>] [--goal <string>] [--json] [<query>]` | Search the corpus (websearch syntax: "phrase", -not, or): sources with the findings that matched |
| `histmersion facets [--prefix <string>] [--tag <string>]... [--author <string>]... [--place <string>]... [--topic <string>]... [--status <string>]... [--year-from <integer>] [--year-to <integer>] [--from <integer>] [--to <integer>] [--bbox <string>] [--sort <string>] [--limit <integer>] [--offset <integer>] [--title <string>] [--goal <string>] [--json] <field> [<query>]` | Vocabulary of a dimension (tags\|authors\|places\|topics\|status\|provenance) with distinct-source counts |
| `histmersion get [--full] [--section <string>] [--heading <string>] [--offset <integer>] [--chars <integer>] [--json] <citekey>` | Show one source as Markdown (section: summary\|findings\|notes\|toc\|body\|all) |
| `histmersion passages [--regex] [--limit <integer>] [--context <integer>] [--json] <citekey> <query>` | Find a word, phrase or regex inside one source's full text: the passages around each match, with offsets for get --offset |
| `histmersion geo-when [--region <string>] [--tag <string>]... [--author <string>]... [--place <string>]... [--topic <string>]... [--status <string>]... [--year-from <integer>] [--year-to <integer>] [--from <integer>] [--to <integer>] [--bbox <string>] [--sort <string>] [--limit <integer>] [--offset <integer>] [--title <string>] [--goal <string>] [--json]` | Findings (the map feed) by place, deep time, bbox — the same filters as `search` |
| `histmersion histogram [--region <string>] [--unit <string>] [--tag <string>]... [--author <string>]... [--place <string>]... [--topic <string>]... [--status <string>]... [--year-from <integer>] [--year-to <integer>] [--from <integer>] [--to <integer>] [--bbox <string>] [--sort <string>] [--limit <integer>] [--offset <integer>] [--title <string>] [--goal <string>] [--json] [<query>]` | When is the evidence? Sources per adaptive time bucket (Markdown table + bar chart), for the same filters as search |
| `histmersion neighbors [--kind <string>]... [--json] <citekey>` | Typed references to/from a source (references, challenges, refutes, updates, superseded_by) |
| `histmersion graph [--depth <integer>] [--json] <citekey>` | Source dependency graph: BFS traversal returning D3-ready nodes + links |
| `histmersion contradictions [--since <integer>] [--json] [<citekey>]` | Disagreement edges (challenges, refutes, updates, superseded_by) and contested/superseded/debunked/retracted statuses |
| `histmersion put [--json] <file.md>` | Send ONE note file (frontmatter + body) as a full create/replace |
| `histmersion patch [--json <string>] [--tags-add <string>] [--tags-remove <string>] [--tags-replace <string>] [--topics <string>] [--regions <string>] [--summary <string>] [--status <string>] [--title <string>] [--notes-file <string>] [--period <string>] [--body-file <string>] [--add-finding <string>]... [--remove-finding <string>]... [--if-updated-at <string>] [--add-edge <string>]... [--remove-edge <string>]... [--strict] <citekey>` | Selectively enrich one source — only the parts you pass are changed |
| `histmersion rename [--json] <old> <new>` | Give a source a new citekey — findings, links in articles/notes and every table follow. The old citekey stays an alias: every read and every write that names it (put, patch, delete, rename, a reference) goes to the record under its new citekey, and the answer names the new citekey. |
| `histmersion delete [--apply] [--json] <citekey>` | Delete a source with its findings, edges, figures and stored original — a dry run unless --apply; refused while an article cites it; Calibre is never touched |
| `histmersion export [--sources-dir <string>] [--articles-dir <string>] [--meta-dir <string>] [--no-meta] [--json] <dir> [<citekey>...]` | Write sources to &lt;dir&gt;/sources/, articles to &lt;dir&gt;/&lt;kind&gt;/, bookkeeping to &lt;dir&gt;/meta/ — the seed layout |
| `histmersion backup [--download <directory> \| --output <file>] [--json]` | Take a pg_dump backup, follow it to completion, and optionally copy it here |
| `histmersion backup status [--json]` | Inspect the server's most recent backup |
| `histmersion backups [--json]` | List the backups on the server, newest first |
| `histmersion backups download <file> --output <local-file>` | Stream a listed server archive into a new local file |
| `histmersion restore [--force] [--yes] [--json] <file>` | Restore a server-side backup (pg_restore --clean); refuses a non-empty database without --force |
| `histmersion maintenance vacuum [--analyze] [--table <string>]... [--no-wait] [--json]` | VACUUM the tables a re-seed rewrites (or --table …) as a server job, outside any transaction; --analyze also refreshes planner statistics |
| `histmersion bundle export [--since <string>] [--output <file.hmx>] [--json]` | Stage a portable bundle on the server and optionally stream it into a new local file |
| `histmersion bundle download <sha256> --output <file.hmx>` | Download a staged or kept bundle without creating an export |
| `histmersion bundle verify [--json] <file.hmx>` | Check a bundle against this server: format, schema, every checksum, record and blob — every problem listed |
| `histmersion bundle upload [--json] <file.hmx>` | Verify a streamed bundle before keeping it on the server; identical uploads reuse the kept file |
| `histmersion bundle import [--dry-run] [--resolutions <string>] [--resolve <string>]... [--editions <string>] [--json] <file.hmx>` | Import a bundle: what the merge plan says is new or changed, after every open issue is decided (--resolutions); refused while one is open |
| `histmersion bundle instance [--json]` | Read this collection's identity and label |
| `histmersion bundle instance set [--expected <string>] [--label <string>] [--body <json>] [--json]` | Change the label only if its current value matches expected; JSON null clears a label |
| `histmersion merge plan [--resolutions <string>] [--resolve <string>]... [--editions <string>] [--write-template <string>] [--all] [--json] <file.hmx>` | Dry run of importing a bundle into this collection: every match and every issue in one run, with stable ids to decide them by |
| `histmersion merge apply [--resolutions <string>] [--resolve <string>]... [--editions <string>] [--plan <string>] [--yes] [--json] <file.hmx>` | Carry out the merge of a bundle into this collection, as planned: a backup first, then one transaction |
| `histmersion merge list [--limit <integer>] [--json]` | The merges this collection took in, newest first |
| `histmersion merge show [--json] <merge-id>` | One merge: its report, the resolutions it was given, the decisions it remembers |
| `histmersion merge ledger [--uid <string>] [--merge <string>] [--limit <integer>] [--json]` | The merge ledger: which record of another collection each record here came from (one record with --uid, one merge with --merge) |
| `histmersion article list [--kind <string>] [--tag <string>]... [--author <string>]... [--place <string>]... [--topic <string>]... [--status <string>]... [--year-from <integer>] [--year-to <integer>] [--from <integer>] [--to <integer>] [--bbox <string>] [--sort <string>] [--limit <integer>] [--offset <integer>] [--title <string>] [--goal <string>] [--json] [<query>]` | List/search compiled articles (the filter flags select the sources they cite) |
| `histmersion article get [--parts <string>] [--json] <slug>` | Show one article (parts: body,summary,coverage,cited,backlinks — default all) |
| `histmersion article slugs [--json]` | On `next`, list every article slug for completion and directory export. |
| `histmersion article note placement --body '<json>' [--json]` | On `next`, read a note's slug and kind through the shared server reader without writing. |
| `histmersion article put [--kind <string>] [--strict] [--json] <file.md>` | Send ONE article note file (frontmatter + body) as a full create/replace |
| `histmersion article patch [--json <string>] [--title <string>] [--summary <string>] [--kind <string>] [--body-file <string>] [--append-file <string>] [--tags-add <string>] [--tags-remove <string>] [--tags-replace <string>] [--regions <string>] [--period <string>] [--if-updated-at <string>] [--strict] [--filter-query <string>] [--filter-topics <string>] [--filter-tags <string>] [--filter-status <string>] [--filter-places <string>] [--filter-period <string>] [--extra-query <string>]... [--clear-filter] [--reason <string>]... [--critique-reason <string>]... <slug>` | Extend or correct one article — only the parts you pass change |
| `histmersion article lint [--fix] [--json] <slug>` | Formatting problems of one article's body and summary (--fix applies the wording-safe repairs) |
| `histmersion article check [--edits-file <string>] [--body-file <string>] [--kind <string>] [--json] <slug>` | Dry-run edits to an article (or a whole draft body) and list the problems the review checks would find — writes nothing |
| `histmersion article coverage [--json] <slug>` | The article's filter against the corpus: sources cited, not used (with reasons), statuses, edges, drift, the critique checklist (disagreements checked), and the generated sections |
| `histmersion article review [--json] <slug>` | The article's review state (unreviewed, queued, in review, passed, majors open, stopped), the goals linking it, and every review finding by run and round with what became of it |
| `histmersion article delete [--json] <slug>` | Remove one article (its links go with it) |
| `histmersion article export [--json] <dir>` | Write every article's Markdown note, including frontmatter and generated coverage, to &lt;dir&gt;/&lt;kind&gt;/&lt;slug&gt;.md. |
| `histmersion article import [--force] [--json] <dir>` | Import &lt;dir&gt;/&lt;kind&gt;/*.md (and any *.md in &lt;dir&gt; itself) |
| `histmersion article versions [--json] <slug>` | Show the edit history of one article |
| `histmersion article version [--json] <slug> <id>` | Show one historical version's full body |
| `histmersion article rename [--json] <old> <new>` | Give an article a new slug — versions, links and every [[old]] in other articles follow. The old slug stays an alias: every read and every write that names it (put, patch, delete, rename, a reference) goes to the record under its new slug, and the answer names the new slug. |
| `histmersion places search [--as-of <integer>] [--limit <integer>] [--json] [<query>]` | Find places by name; the `id` it prints is what `--place` wants |
| `histmersion places show [--as-of <integer>] [--depth <integer>] [--no-tree] [--json] <id>` | One place: geometry, validity, parents and the subtree |
| `histmersion places children [--as-of <integer>] [--json] <id>` | What one place contains, as of a year |
| `histmersion places site-types --body '<JSON>' [--json]` | Queue refinement of mapped Wikidata sites. The JSON body accepts `dryRun`, `refresh` and a positive `limit`; omitted flags mean false. Dry runs count pending sites without HTTP or writes. Read completion through the returned job id. |
| `histmersion places rename [--json] <old> <new>` | Give a place a new gazetteer id — names, parents, events and finding assignments follow. The old id stays an alias: every read and every write that names it (put, patch, delete, rename, a reference) goes to the record under its new id, and the answer names the new id. |
| `histmersion places name add [--lang <string>] [--json] <place-id> <name>` | Give a place a further name (kept by every re-seed): `places name add pleiades_678430 'Lake Kinneret' --lang en` |
| `histmersion places name rm [--lang <string>] [--json] <place-id> <name>` | Remove a name added by hand (a name the seed gives cannot be removed) |
| `histmersion places name list [--place <string>] [--csv] [--json]` | The names added by hand; --csv prints them as db/places/supplement/names.csv lines, to promote into the seed |
| `histmersion places set [--kind <string>] [--from <integer>] [--to <integer>] [--point <string>] [--reason <string>] [--reset] [--json] <place-id>` | Set what a place IS over what its source says — kind, period and/or point; kept by every re-seed, its findings matched again: `places set pleiades_886355306 --kind region --reason 'one of the 14 Augustan regiones'` |
| `histmersion places overrides [--place <string>] [--json]` | The kinds, periods and points set by hand (`places set`), with what each source says |
| `histmersion places merge [--reason <string>] [--json] <place-id> <into-id>` | Merge a place into the one it is the same as — findings, links, children and references move; its id resolves there, and no re-seed brings it back |
| `histmersion places rm [--reason <string>] [--json] <place-id>` | Remove a place nothing refers to (refused while an event, attestation, child, hand-added name or a finding with no other place does); no re-seed brings it back |
| `histmersion places add [--kind <string>] --lon <floating-point> --lat <floating-point> --source <string> [--id <string>] [--name <string>]... [--lang <string>] [--from <integer>] [--to <integer>] [--json] <label>` | Add a point place of this collection's own (never touched by a re-seed); --source says where the point comes from |
| `histmersion places import [--kind <string>] [--batch <integer>] [--dataset <string>] [--json] <file.json>` | Upsert a Linked Places / GeoJSON file into the gazetteer |
| `histmersion places seed [--dir <string>] [--batch <integer>] [--no-rebuild] [--json]` | Import every gazetteer file under db/places (Natural Earth, Pleiades, traced polities) |
| `histmersion places fetch [--dry-run] [--no-wait] [--json] <source>` | Download and import an external gazetteer (cliopatria, awmc, chronontology) or the coastline (land). Re-runnable and idempotent. |
| `histmersion places sources [--json]` | The external gazetteer sources: the pinned GeoNames and Wikidata extracts, the LPF files in the drop folder, and what was imported |
| `histmersion places load [--apply] [--no-wait] [--json] <geonames|wikidata|tgn|lpf>` | Import an external source — geonames, wikidata, tgn (Getty) or lpf (the drop folder) — joined to the gazetteer by shared ids; a dry run unless --apply |
| `histmersion places rebuild [--json]` | Re-materialise which findings fall in which places |
| `histmersion places build-hierarchy [--no-wait] [--json]` | Compute parent-child edges from spatial containment (point inside polygon). Idempotent. |
| `histmersion periods search [--region <string>] [--from <integer>] [--to <integer>] [--json] [<query>]` | Find named periods by label, region or time span |
| `histmersion periods show [--json] <id>` | One period: its span, authority, what it is part of and its divisions |
| `histmersion periods seed [--file <string>] [--replace] [--json]` | Import the period presets bundled with the server (a curated PeriodO subset); idempotent |
| `histmersion periods import [--collection <string>]... [--dataset <string>] [--json] <file.json>` | Upsert a PeriodO dataset of your own (a dump or a subset); its periods are this collection's and travel in a bundle |
| `histmersion periods fetch [--collection <string>]... [--json] <source>` | Download PeriodO and import collections, each under one node; re-runnable and idempotent |
| `histmersion init [--fetch] [--no-wait] [--json]` | Import the bundled gazetteer and period presets (a server job); --fetch adds the network sources |
| `histmersion events search [--kind <string>] [--historicity <string>] [--place-id <string>] [--tier <string>] [--with-catalogue] [--tag <string>]... [--author <string>]... [--place <string>]... [--topic <string>]... [--status <string>]... [--year-from <integer>] [--year-to <integer>] [--from <integer>] [--to <integer>] [--bbox <string>] [--sort <string>] [--limit <integer>] [--offset <integer>] [--title <string>] [--goal <string>] [--json] [<query>]` | Find events by label or description (the filter flags select their sources) |
| `histmersion events show [--json] <id>` | One event: datings, edges, participants |
| `histmersion events patch [--scale <string>] [--place-id <string>] [--lat <floating-point>] [--lon <floating-point>] [--geometry <string>] [--kind <string>] [--historicity <string>] [--label <string>] [--parent-id <string>] [--description <string>] [--citekey <string>] [--wikidata <string>] [--json] <id>` | Change fields of one event: its scale, place, point, kind, label… (the rest stay); on a catalogue event the changes are kept across re-imports (`events corrections` lists them) |
| `histmersion events rename [--json] <old> <new>` | Give an event a new id — attestations and asset links follow. The old id stays an alias: every read and every write that names it (put, patch, delete, rename, a reference) goes to the record under its new id, and the answer names the new id. |
| `histmersion events import [--dry-run] [--limit <integer>] [--bbox <string>] [--from <integer>] [--to <integer>] [--min-vei <integer>] [--min-magnitude <floating-point>] [--refresh] [--no-wait] [--json] <provider>` | Bring in every event a catalogue knows — gvp (Smithsonian Holocene eruptions), noaa (NCEI earthquakes, eruptions, tsunamis), wikidata (battles, sieges, wars, treaties, revolts, disasters), or a plugin's catalogue (`histmersion events catalogues` lists them) — merged with the events there (never overwriting a compiled one). A server job; resumable; --dry-run stores nothing and prints what it would import |
| `histmersion events rederive [--provider <string>] [--dry-run] [--no-wait] [--json]` | Compute the dating of the stored catalogue records again from the records as read — NO network — and refresh the events the catalogues created (corrections by hand kept): the step after an importer's dating rules change. A server job; --dry-run counts what would change |
| `histmersion events corrections [--status <string>] [--event <string>] [--limit <integer>] [--json]` | The fields of catalogue events corrected by hand (kept over the catalogue on a re-import): conflicts first — the catalogue changed a corrected field to something else |
| `histmersion events catalogues [--json]` | The event catalogues `events import` can read on this server (the built-in ones and any a plugin registered), their licences and how to cite them |
| `histmersion events links [--recompute] [--apply <string>]... [--reject <string>]... [--json] <event>` | The sources that may discuss an event (findings near it, passages naming it) — proposed, unconfirmed; --apply confirms one (an attestation from a passage naming the event), --reject stops proposing one |
| `histmersion events candidates [--all] [--event <string>] [--limit <integer>] [--no-wait] [--json]` | Compute the proposed links of the events not checked yet (--all: every event), as a server job |
| `histmersion events leads [--kind <string>] [--tier <string>] [--area <string>] [--tag <string>]... [--author <string>]... [--place <string>]... [--topic <string>]... [--status <string>]... [--year-from <integer>] [--year-to <integer>] [--from <integer>] [--to <integer>] [--bbox <string>] [--sort <string>] [--limit <integer>] [--offset <integer>] [--title <string>] [--goal <string>] [--json]` | Questions the events raise: catalogue events no source in the corpus discusses, with the findings around them counted and the commands that act on them (the filter flags select as for search) |
| `histmersion attestations search [--citekey <string>] [--target-type <string>] [--target-id <string>] [--limit <integer>] [--offset <integer>] [--json]` | Find attestations by source or target |
| `histmersion attestations show [--json] <id>` | One attestation by id |
| `histmersion attestations add --citekey <string> --target-type <string> --target-id <string> [--quote <string>] [--page <string>] [--chunk <integer>] [--note <string>] [--json]` | Create an attestation linking an entity to a source passage |
| `histmersion attestations rm [--json] <id>` | Delete an attestation by id |
| `histmersion candidates sweep [--dry-run] [--json] <goal>` | Read a goal's saved queries, citation and author alerts from their watermarks now (no model) |
| `histmersion candidates mark [--as <string>] [--json] <id>...` | Record a decision on candidates by id: seen, queued, dismissed (or new again) |
| `histmersion candidates [--goal <string>] [--state <string>] [--limit <integer>] [--offset <integer>] [--json]` | New sources found for the research goals without a model: list, sweep, mark |
| `histmersion goals list [--status <string>] [--limit <integer>] [--offset <integer>] [--json]` | List research goals |
| `histmersion goals get [--json] <slug>` | Show one goal: sub-goals, links, schedules, approved plan |
| `histmersion goals update [--title <string>] [--status <string>] [--notes <string>] [--budget-usd <floating-point>] [--from <integer>] [--to <integer>] [--json] <slug>` | Update goal fields (patch) |
| `histmersion goals plan [--model <string>] [--budget-usd <floating-point>] [--follow] [--json] <slug>` | Ask the server's planner for sub-goals, search queries and works (DOIs checked upstream); nothing is created until you approve the plan (histmersion agent approve) |
| `histmersion goals link [--source <string>] [--article <string>] [--query <string>] [--item <integer>] [--note <string>] [--json] <slug>` | Link a goal to a source, an article, a search query or a queue item |
| `histmersion goals unlink [--json] <slug> <kind> <ref>` | Remove one link of a goal |
| `histmersion goals schedule [--remove] [--cron <string>] [--off] [--budget-usd <floating-point>] [--json] <slug> <kind>` | Set (or --remove) a goal's currency or acquisition schedule: a sweep of its watcher watch:&lt;goal&gt; (created paused — resume it with `agent manager watch:<goal> resume`; its one cron is shared by both sweeps); runs only while the server's agents are enabled |
| `histmersion goals schedules [--json]` | Every goal's schedules, the next due first |
| `histmersion goals rename [--json] <old> <new>` | Give a goal a new slug — sub-goals, links and schedules follow. The old slug stays an alias: every read and every write that names it (put, patch, delete, rename, a reference) goes to the record under its new slug, and the answer names the new slug. |
| `histmersion agent-state list [--json]` | List all agent state keys |
| `histmersion agent-state get [--json] <key>` | Get one agent state entry |
| `histmersion agent-state set [--json] <key> <value>` | Set an agent state key (value as JSON) |
| `histmersion agent models set <role> [--model <value>]... [--json]` | Save a role's chain over the config: the models tried in order, first choice first |
| `histmersion agent models reset <role>` | Drop a role's saved chain: the server's config (agents.roles.&lt;role&gt;) applies again |
| `histmersion agent models` | Each step role's model chain, every model's standing, the model its next call would use, and the allowances |
| `histmersion agent allowance [--target <value>] [--limit <value>]... [--reserve <value>] [--json]` | Save the allowance of a model (provider:model) or of a provider (provider:*): tokens and/or USD per window ('500k tokens/5h', '5 usd/day') and a reserve kept back |
| `histmersion agent allowance reset --target <value>` | Drop a target's saved allowance: config's applies again |
| `histmersion agent quota set <pool> --body '{"hold": "Held"\|"Free", "floors": "five_hour=30, seven_day=25"}'` | Hold or release a plan pool (claude-plan, chatgpt-plan: a held pool is used by no run) and save its floors over config (`""` goes back to config) |
| `histmersion agent quota fallthrough <role> --body '{"fallthrough": "Allowed"\|"Refused"}'` | Whether a role's chain may fall from a plan below its floor to a PAID key (Refused: the run pauses until the reset) |
| `histmersion agent quota refresh [--body '{"pool": …}']` | Take a fresh reading of a plan pool now, or of every pool, through its runtime plugin: the ChatGPT plan through `codex app-server` (spends nothing), the Claude plan through one minimal `claude -p` turn (spends a little of the plan); a pool whose runtime plugin is not registered is not read |
| `histmersion agent quota` | Subscription pools (Claude plan, ChatGPT plan): each window's use, its floor, reset and reading age; the hold; today's refreshes; each role's fallthrough |
| `histmersion agent generate [--runtime <string>]... [--out <string>] [--json]` | Write the per-runtime agent definitions (Claude Code plugins, Codex home, opencode config) from the server's bundled agents and skills — on the SERVER's disk |
| `histmersion agent doctor [--offline <value>]` | Check every AI provider without spending anything: its own checks, each chained model's price and client, and (unless `--offline true`) its free model listing; then every role's chain and the spending settings |
| `histmersion agent probe [--citekey <value>] [--model <value>] [--json]` | One live model call (asked again up to `agents.step.max-retries` times while its answer leaves a field empty) offered one read-only tool (get_source) and asked for a source's citekey, exact title and year, checked against the record |
| `histmersion agent run [--model <string>] [--budget-usd <floating-point>] [--budget-tokens <integer>] [--fix] [--rounds <integer>] [--acquire-item <integer>] [--title <string>] [--kind <string>] [--query <string>] [--topic <string>]... [--tag <string>]... [--goal <string>] [--dry-run] [--model-for <string>]... [--follow] [--json] <pipeline> <target>` | Start a pipeline on a target (enrich-source &lt;source&gt;, review-article &lt;article&gt;, plan-goal &lt;goal&gt;, compile-article &lt;article&gt;, currency-check &lt;goal&gt;, acquisition-sweep &lt;goal&gt;, infer-filter &lt;article&gt;, hint-effect &lt;manager&gt;, propose-articles &lt;goal&gt;) |
| `histmersion agent runs [--status <string>]... [--pipeline <string>]... [--manager <string>]... [--goal <string>] [--model <string>]... [--provider <string>]... [--origin <string>]... [--since <string>] [--until <string>] [--subject <string>] [--limit <integer>] [--before <string>] [--json]` | Agent runs, newest first, filtered on the server |
| `histmersion agent show [--messages] [--follow] [--json] <id>` | One run: its steps — tokens (with the first call's input and the turns), cost — and warnings (and --messages: the trace) |
| `histmersion agent compare [--json] <run-id>...` | Runs of one pipeline on one target side by side: per step the model (configured → reported), tokens, the first call's input and the turns, cost or plan pool, time and attempts; then the outputs (enrich-source: findings, quote check, places, periods, summary and notes, the claims only one run made; review-article: verdicts, findings per reviewer and kind, the major findings runs share) |
| `histmersion agent pause [--json] <id>` | Pause a run before its next step |
| `histmersion agent resume [--budget-usd <floating-point>] [--budget-tokens <integer>] [--json] <id>` | Resume a paused run (finished steps are replayed, not re-run) |
| `histmersion agent cancel [--json] <id>` | Cancel a run |
| `histmersion agent approvals [--state <string>] [--kind <string>]... [--subject <string>] [--goal <string>] [--decided-by <string>]... [--limit <integer>] [--before <string>] [--json]` | Changes runs proposed for a person to decide (statuses, disagreement edges, goal plans, articles to publish, …), filtered on the server; the open ones by default |
| `histmersion agent approve [--note <string>] [--json] <id>...` | Approve proposed changes (one or more ids): a source change is applied through the ordinary patch; a plan or an article lets its waiting run go on and apply it |
| `histmersion agent reject [--note <string>] [--json] <id>...` | Reject proposed changes (one or more ids; they stay on record) |
| `histmersion agent digest [--json]` | Everything waiting for a person in one view: the open approvals by kind (how many, the oldest, who decides them now, the subjects with the most, the ids) and the manager items held for a person; once a day it is also written to the worklog (agents.autopilot.digest-hour) |
| `histmersion agent decide-all [--kind <string>] [--subject <string>] [--id <integer>]... [--note <string>] [--limit <integer>] [--dry-run] [--json] <approve|reject>` | Approve or reject every OPEN approval that matches at once — of a kind, about a subject, or the ids given (they narrow together; one is needed), the oldest first, each through the same decision a single one takes |
| `histmersion agent managers [--json]` | The process managers: each one's state, items, runs in flight, status line and last event |
| `histmersion agent manager new [--goal <string>] [--config <string>]... [--cron <string>] [--active] [--json] <review|enrich|seed|watch>` | Create a manager: review (library-wide, id 'review'), enrich (library-wide, id 'enrich'), seed --goal g (id 'seed:g'; starts by proposing the area's articles), watch --goal g (id 'watch:g'; an acquisition sweep and a currency check on its cron, weekly by default; auto-ingest of legal open access only with --config auto-ingest=on); created paused |
| `histmersion agent manager <id> status [--json]` | The manager: items in flight with their runs, hints, newest events |
| `histmersion agent manager <id> items [--status <string>] [--offset <integer>] [--limit <integer>] [--json]` | Its items, the most urgent first |
| `histmersion agent manager <id> events [--before <integer>] [--limit <integer>] [--json]` | Its events, newest first |
| `histmersion agent manager <id> pause [--runs] [--json]` | Start no new runs (its runs in flight go on, unless --runs) |
| `histmersion agent manager <id> resume [--json]` | Start runs again (and resume the runs a pause --runs paused) |
| `histmersion agent manager <id> stop [--json]` | Cancel its runs in flight and its open items |
| `histmersion agent manager <id> hint [--item <string>] [--once] [--suggest] [--json] <text>` | A note its runs' fixer and skeptic read (standing unless --once); --suggest: the server's model proposes the action it asks for (hold, prioritise, skip, settings), applied only when you approve it |
| `histmersion agent manager <id> enqueue [--priority <integer>] [--json] <kind> <target>` | Drive a target: kind review\|filter\|extend &lt;article&gt; (review manager), enrich &lt;citekey&gt; (enrich), propose &lt;goal&gt; (seed), sweep\|currency &lt;goal&gt; (watch); a settled one is re-opened |
| `histmersion agent manager <id> hold [--until <string>] [--until-source <string>] [--reason <string>] [--json] <target>` | Hold an item: until a date, until a source (DOI or citekey) is in the corpus, or until released |
| `histmersion agent manager <id> release [--json] <target>` | Release a held item |
| `histmersion agent manager <id> skip [--reason <string>] [--json] <target>` | Stop an item as skipped (its run, if any, is cancelled) |
| `histmersion agent manager <id> reopen [--json] <target>` | Bring a settled item back (its runs counted from zero) |
| `histmersion agent manager <id> priority [--json] <target> <priority>` | Set an item's priority (higher first) |
| `histmersion agent manager <id> cron [--json] <cron>` | When it fires (UTC): five fields, or @daily/@weekly/@monthly; "" clears it. A watcher re-opens its sweeps, the review manager refills, a seeding manager proposes again |
| `histmersion agent manager <id> config [--json] [<key=value>...]` | Replace its settings: key=value pairs (none: back to the server's defaults): max-runs, rounds, max-runs-per-article, no-progress-runs, reopen-limit, cooldown-minutes, low-water, refill-batch, max-failures, budget-usd, tags, goal, models, stale-after-days, infer-filter, min-sources, max-articles, sweeps, auto-ingest, auto-ingest-per-day, daily-usd (metered spend; 0 = none), auto-approve (its runs' plans and drafts decided by code checks), extend-min-new |
| `histmersion agent manager <id> status` | One process manager: new, or &lt;id&gt; status\|items\|events\|pause\|resume\|stop\|hint\|enqueue\|hold\|release\|skip\|reopen\|priority\|cron\|config |
| `histmersion agent manager <id> items` | One process manager: new, or &lt;id&gt; status\|items\|events\|pause\|resume\|stop\|hint\|enqueue\|hold\|release\|skip\|reopen\|priority\|cron\|config |
| `histmersion agent manager <id> events` | One process manager: new, or &lt;id&gt; status\|items\|events\|pause\|resume\|stop\|hint\|enqueue\|hold\|release\|skip\|reopen\|priority\|cron\|config |
| `histmersion agent manager <id> pause` | One process manager: new, or &lt;id&gt; status\|items\|events\|pause\|resume\|stop\|hint\|enqueue\|hold\|release\|skip\|reopen\|priority\|cron\|config |
| `histmersion agent manager <id> resume` | One process manager: new, or &lt;id&gt; status\|items\|events\|pause\|resume\|stop\|hint\|enqueue\|hold\|release\|skip\|reopen\|priority\|cron\|config |
| `histmersion agent manager <id> stop` | One process manager: new, or &lt;id&gt; status\|items\|events\|pause\|resume\|stop\|hint\|enqueue\|hold\|release\|skip\|reopen\|priority\|cron\|config |
| `histmersion agent manager <id> hint` | One process manager: new, or &lt;id&gt; status\|items\|events\|pause\|resume\|stop\|hint\|enqueue\|hold\|release\|skip\|reopen\|priority\|cron\|config |
| `histmersion agent manager <id> enqueue` | One process manager: new, or &lt;id&gt; status\|items\|events\|pause\|resume\|stop\|hint\|enqueue\|hold\|release\|skip\|reopen\|priority\|cron\|config |
| `histmersion agent manager <id> hold` | One process manager: new, or &lt;id&gt; status\|items\|events\|pause\|resume\|stop\|hint\|enqueue\|hold\|release\|skip\|reopen\|priority\|cron\|config |
| `histmersion agent manager <id> release` | One process manager: new, or &lt;id&gt; status\|items\|events\|pause\|resume\|stop\|hint\|enqueue\|hold\|release\|skip\|reopen\|priority\|cron\|config |
| `histmersion agent manager <id> skip` | One process manager: new, or &lt;id&gt; status\|items\|events\|pause\|resume\|stop\|hint\|enqueue\|hold\|release\|skip\|reopen\|priority\|cron\|config |
| `histmersion agent manager <id> reopen` | One process manager: new, or &lt;id&gt; status\|items\|events\|pause\|resume\|stop\|hint\|enqueue\|hold\|release\|skip\|reopen\|priority\|cron\|config |
| `histmersion agent manager <id> priority` | One process manager: new, or &lt;id&gt; status\|items\|events\|pause\|resume\|stop\|hint\|enqueue\|hold\|release\|skip\|reopen\|priority\|cron\|config |
| `histmersion agent manager <id> cron` | One process manager: new, or &lt;id&gt; status\|items\|events\|pause\|resume\|stop\|hint\|enqueue\|hold\|release\|skip\|reopen\|priority\|cron\|config |
| `histmersion agent manager <id> config` | One process manager: new, or &lt;id&gt; status\|items\|events\|pause\|resume\|stop\|hint\|enqueue\|hold\|release\|skip\|reopen\|priority\|cron\|config |
| `histmersion agent manager [--json] [<id>]` | One process manager: new, or &lt;id&gt; status\|items\|events\|pause\|resume\|stop\|hint\|enqueue\|hold\|release\|skip\|reopen\|priority\|cron\|config |
| `histmersion agent enqueue [--priority <integer>] [--json] <kind> <target>` | Hand a target to its manager, as the page buttons do: review\|extend &lt;article&gt;, enrich &lt;citekey\|article\|goal&gt; (the unenriched sources it cites or links), seed &lt;goal&gt; (propose its next articles); a missing manager is created paused |
| `histmersion agent autopilot status [--json]` | Per research goal its stage, managers, sources, articles, approvals, activity and pace |
| `histmersion agent autopilot on [--json]` | Every goal gets an active seeding manager and watcher |
| `histmersion agent autopilot off [--json]` | Pause the seeding managers and watchers it runs |
| `histmersion agent autopilot drain [--json]` | Nothing new starts while the runs in flight finish |
| `histmersion agent autopilot undrain [--json]` | Lift the drain |
| `histmersion agent autopilot repair-acquire [--json] [--dry-run]` | Move the acquisition items a watcher's sweep created for legal open-access works into the ingest backlog |
| `histmersion agent autopilot focus [--json] [<list|pin|unpin|priority|max [goal] [n]>...]` | The goals active for model work: list \| pin &lt;goal&gt; \| unpin &lt;goal&gt; \| priority &lt;goal&gt; &lt;n&gt; \| max &lt;n\|default&gt; |
| `histmersion agent autopilot mode [--json] <working|finish|pause>` | working, finish (current work, then pause) or pause (now) |
| `histmersion agent autopilot [--json]` | The autopilot: status (default) — per research goal its stage, managers, sources, articles, open approvals, last activity and pace, and the watchers' ingest backlog; on — every goal gets an active seeding manager and watcher and moves from planned to reviewed by itself (within every cap, budget and plan floor); off — the seeding managers and watchers it runs are paused; repair-acquire [--dry-run] — move the acquisition items a watcher's sweep created for legal open-access works into the watchers' ingest backlog (a person's items are never touched); focus [list\|pin &lt;goal&gt;\|unpin &lt;goal&gt;\|priority &lt;goal&gt; &lt;n&gt;\|max &lt;n\|default&gt;] — at most max-active-goals goals are active for model work (finish-first: articles to review, then to compile, then enough sources; depth-first within a tree; a person's pins and priority; then the oldest), the others' model-using items wait; ingestion is not capped; drain — nothing new starts while the runs in flight finish (the status says DRAINED once none is queued or running: safe to stop the server for a deploy); undrain — lift it (turning it on lifts it too); mode &lt;working\|finish\|pause&gt; — the two switches as the web UI's one choice: working, finish current work then pause (on and draining), pause now (off) |
| `histmersion agent scheduler status [--limit <integer>] [--json]` | The strategy, pools, shares, the last pass and the queue |
| `histmersion agent scheduler queue [--limit <integer>] [--json]` | Only the waiting items, in the order they would start |
| `histmersion agent scheduler why [--json] <item>` | One item (its id, or the target of an open item): why it waits |
| `histmersion agent scheduler strategy [--json] <name>` | Switch the strategy live: type-balanced, goal-first or default (back to agents.scheduler.strategy) |
| `histmersion agent scheduler [--limit <integer>] [--json]` | The central scheduler that admits the managers' work across every job type: status (default) — the strategy, the runs at once and plan pools, the job types' shares, what the last pass started and the queue with why each item waits; queue — only the waiting items, in the order they would start; why &lt;item&gt; — one item (its id, or the target of an open item): waiting behind what, running, waiting for a person, held, settled; strategy &lt;type-balanced\|goal-first\|default&gt; — switch it live (default: back to agents.scheduler.strategy) |
| `histmersion agent stalls [--days <integer>] [--json]` | The unfinished research goals with no progress in N days (default agents.autopilot.stall-days), each with the one reason it stands still — draining, waiting for a person, held, paused, a budget, quota, the scheduler's queue, a block, a failed item, no candidates, idle — and the command that unblocks it |
| `histmersion media import [--dry-run] [--limit <integer>] [--place <string>] [--event <string>] [--refresh] [--no-wait] [--json] <provider>` | Bring in pictures from an outside provider (legally reusable only): wikidata (the default), depicts, met, cleveland, aic, loc, pleiades, opencontext, smithsonian and europeana (off by default: a key of your own), or a plugin's collection — `histmersion media providers` lists them with their terms. --dry-run asks about one batch and prints the counts per licence (and a collection's matches, with their reasons); otherwise a server JOB asks about every place (or event) not asked yet, batch by batch, and resumes where it stopped |
| `histmersion media providers [--json]` | The providers `media import` can run on this server: the built-in ones and any a plugin registered, with what each asks about, the plugin that provides it and the licences it may store |
| `histmersion media covers [--dry-run] [--limit <integer>] [--citekey <string>] [--refresh] [--no-calibre] [--no-open-library] [--no-illustrations] [--no-wait] [--json]` | Pictures for the sources' hover cards: a book's cover from the local Calibre library (read-only), else Open Library's by ISBN/OCLC; a paper's illustration chosen among its own figures. --dry-run says what would be linked; otherwise the server part runs as a job |
| `histmersion media list [--provider <string>] [--licence <string>] [--place <string>] [--event <string>] [--q <string>] [--limit <integer>] [--offset <integer>] [--facets] [--json]` | Stored pictures — source figures and providers' — with licence and credit |
| `histmersion media show [--json] <uid>` | One picture: origin, licence, credit, and what it shows |
| `histmersion media fill-licences [--apply] [--json]` | Give a source's figures the licence the source records (only figures with none); counts unless --apply |
| `histmersion media detail [--json] <citekey> <name>` | Show asset metadata including spatial/temporal |
| `histmersion media patch [--kind <string>] [--caption <string>] [--license <string>] [--lat <floating-point>] [--lon <floating-point>] [--period-start <integer>] [--period-end <integer>] [--json] <citekey> <name>` | Update asset metadata |
| `histmersion asset-links search [--citekey <string>] [--asset <string>] [--target-type <string>] [--target-id <string>] [--json]` | Find asset links |
| `histmersion asset-links add --citekey <string> --asset <string> --relation <string> --target-type <string> --target-id <string> [--xywh <string>] [--notes <string>] [--json]` | Create an asset link |
| `histmersion asset-links rm [--json] <id>` | Delete an asset link by id |
| `histmersion lint [--rule <string>]... [--fix] [--article <string>] [--source <string>] [--file <string>] [--json]` | Health-check the corpus (34 rules: dangling-edges, unresolved-short-citekeys, no-findings, no-period, no-regions, empty-summary, unassessed-status, duplicate-doi, duplicate-sha256, orphan-sources, stale-chunks, undated-findings, unlocated-findings, legacy-figure-links, dangling-article-links, non-canonical-tag, missing-year, year-citekey-mismatch, author-pipe, article-filler, article-uncited-paragraph, article-thin-summary, article-critique-pairing, superseded-without-edge, article-markdown, note-markdown, finding-geocode, finding-unplaced, place-kind, place-grid-point, place-imported-point-area, finding-placeholder, media-licence, event-correction-conflict) |
| `histmersion queue acquire add [--topic <string>] [--reason <string>] [--by-plugin <string>] [--by-workflow <string>] [--by-agent <string>] [--by-provider <string>] [--by-model <string>] [--json] <text>` | Add an item to the acquire list |
| `histmersion queue acquire recheck [--all] [--dry-run] [--limit <integer>] [--id <integer>] [--no-wait] [--json]` | The legal re-check of the acquisition list now: the due items the caps allow, or --all (more than one item runs as a server job it follows) |
| `histmersion queue acquire why [--json] <id>` | Why an acquisition item is where it is: its verdict and what each provider answered at each attempt |
| `histmersion queue acquire [--all] [--json]` | Show the acquire list (add: put an item on it) |
| `histmersion queue tasks add [--topic <string>] [--reason <string>] [--by-plugin <string>] [--by-workflow <string>] [--by-agent <string>] [--by-provider <string>] [--by-model <string>] [--json] <text>` | Add an item to the tasks list |
| `histmersion queue tasks [--all] [--json]` | Show the tasks list (add: put an item on it) |
| `histmersion queue log add [--topic <string>] [--reason <string>] [--by-plugin <string>] [--by-workflow <string>] [--by-agent <string>] [--by-provider <string>] [--by-model <string>] [--json] <text>` | Add an item to the log list |
| `histmersion queue log [--all] [--json]` | Show the log list (add: put an item on it) |
| `histmersion queue done [--json] <id>` | Mark an item done |
| `histmersion queue edit [--json] <id> <text>` | Replace an item's text |
| `histmersion queue patch [--actor <string>] [--json] <id>` | Change who acts on an item |
| `histmersion queue rm [--json] <id>` | Remove an item |
| `histmersion queue export [--json] <dir>` | Write ACQUIRE.md, TASKS.md, LOG.md and GOALS.md into a directory |
| `histmersion queue import [--json] <dir>` | Read ACQUIRE.md, TASKS.md and LOG.md back from a directory (replacing the lists) |
| `histmersion query [--json] <sql>` | Run ONE read-only SQL statement (a write is refused by Postgres itself) |
| `histmersion schema [--json]` | List the tables and columns `query` can read (from information_schema) |
| `histmersion discover search [--since <integer>] [--sort <string>] [--limit <integer>] [--not-in-db] [--json] <query>` | OpenAlex search for literature to ingest |
| `histmersion discover meta [--json] <doi>` | Normalised metadata for one DOI |
| `histmersion discover wikirefs [--json] <wikipedia-url>` | Harvest the DOIs a Wikipedia article cites (the trailhead) |
| `histmersion refs [--apply] [--json] <citekey|doi>` | The reference list a paper deposited, resolved against the corpus |
| `histmersion assess update-retractions [--json]` | Refresh the local Retraction Watch mirror (~60 000 rows) |
| `histmersion assess [--apply] [--force-status] [--json] <citekey|doi>` | Retraction / correction / impact verdict for a paper (retracted\|corrected\|current\|low-impact) |
| `histmersion followups [--since <integer>] [--limit <integer>] [--apply] [--json] <citekey|doi>` | Papers citing this one, with intents and a proposed edge kind (confirms\|challenges\|refutes\|supersedes\|cites) |
| `histmersion ingest [--citekey <string>] [--arxiv <string>] [--quality] [--force] [--title <string>] [--author <string>]... [--year <integer>] [--doi <string>] [--provenance <string>] [--no-wait] [--refetch] [--legal-only] [--allow-unauthorised] [--acquire-item <integer>] [--json] <file|doi|arxiv:id>` | Bring a paper in: a local PDF/EPUB (uploaded and OCR'd, keeping its figures) or an identifier (metadata → legal OA PDF → the same OCR job → reference edges → assessment) |
| `histmersion archive search [--rows <integer>] [--json] <query>` | Search archive.org texts |
| `histmersion archive info [--json] <identifier>` | One archive.org item: files and lending restriction |
| `histmersion archive import [--citekey <string>] [--format <string>] [--json] <identifier>` | Import a PUBLIC archive.org item (lending-only is refused) |
| `histmersion calibre search [--unlinked] [--limit <integer>] [--json] [<query>]` | Search the local Calibre library (read-only); --unlinked lists the entries no source links yet, newest first |
| `histmersion calibre import [--citekey <string>] [--format <string>] [--no-convert] [--no-wait] [--acquire-item <integer>] [--json] <calibre-id>` | Import a purchased book from Calibre into the corpus and convert it (the Calibre original is never touched) |
| `histmersion calibre link [--json] <citekey> <calibre-id>` | Link a source to an existing Calibre entry (checks the entry exists; Calibre itself is not changed) |
| `histmersion calibre push [--file <string>] [--replace] [--json] <citekey>` | Add a stored source's file to Calibre with title/authors/DOI/tags; --replace swaps the file of its linked entry instead (Calibre GUI must be closed) |
| `histmersion calibre update [--all] [--apply] [--json] [<citekey>]` | Rewrite a source's Calibre entry from the corpus: title, authors, year, identifiers, tags (and publisher/comments where empty); --all for every linked entry (Calibre GUI must be closed) |
| `histmersion calibre set --field <string> [--field <string>]... [--json] <calibre-id>` | Set fields on a Calibre entry, e.g. --field languages:eng (settable: title, authors, publisher, pubdate, languages, identifiers, tags, comments, series; Calibre GUI must be closed) |
| `histmersion calibre audit [--json]` | Compare every source's Calibre entry with the corpus record (title, authors, year) — read-only |
| `histmersion calibre sync [--apply] [--limit <integer>] [--json]` | Push every source with a fetched file that is not in Calibre yet (dry run unless --apply) |
| `histmersion calibre gaps [--quiet] [--limit <integer>] [--json]` | List sources with a fetched file that are missing from Calibre; --quiet prints one line and exits 1 when there are any (the reminder hook) |
| `histmersion reocr [--quality] [--no-wait] [--json] <citekey>` | Convert a source's stored original again (e.g. under the slow, accurate OCR path) |
| `histmersion assets [--json] <citekey>` | The figures stored with a source, and the URLs they are served at |
| `histmersion jobs pause [--json] <id>` | Pause a long background job (a picture or event import, a base-map download, an acquisition re-check, the init job's gazetteer loads) after the part it is on — or an agent run; it keeps what it did |
| `histmersion jobs resume [--json] <id>` | Resume a paused job: it goes on with the parts it had not done |
| `histmersion jobs cancel [--json] <id>` | Cancel a job: a background job stops after the part it is on and is recorded as cancelled |
| `histmersion jobs [--status <string>]... [--kind <string>]... [--since <string>] [--until <string>] [--subject <string>] [--limit <integer>] [--before <string>] [--json] [<id>]` | Recent background jobs (OCR, imports, agent runs, …), filtered on the server, or one job by id; `jobs pause|resume|cancel <id>` controls one |
| `histmersion activity [--kind <string>] [--running] [--since <string>] [--goal <string>] [--limit <integer>] [--before <string>] [--json]` | What the agents, the server and you did, one list, newest first: agent runs, background jobs, worklog lines and your decisions, each with what it touched |
| `histmersion log [--trace <string>] [--job <string>] [--run <string>] [--source <string>] [--problem <string>] [--label <string>] [--kind <string>] [--since <string>] [--until <string>] [--limit <integer>] [--before <string>] [--file] [--json]` | What happened, step by step: answered requests, provider calls, problems and database writes, each with the trace that links one request's or job's steps |
| `histmersion state [--who <string>] [--goal <string>] [--kind <string>] [--json]` | The research state: what waits for you (decisions, acquisitions, tasks, paused runs) and what the agents will handle |
| `histmersion bookmarks list [--kind <string>] [--query <string>] [--limit <integer>] [--json]` | Your bookmarks, newest first |
| `histmersion bookmarks add [--lat <floating-point>] [--lon <floating-point>] [--zoom <floating-point>] [--from <integer>] [--to <integer>] [--view <string>] [--label <string>] [--title <string>] [--json] <kind (source | article | event | place | picture | goal | view | point | period)> [<id>]` | Bookmark an item (`source anthony2007_horse`), a place on the map (`point --lat 37.73 --lon 22.75`), a view (`view --view 'from=-1300&to=-1100' --lat .. --lon .. --zoom 6`) or a period (`period --from -1200 --to -1150 --label 'the crisis years'`) |
| `histmersion bookmarks rm [--json] <id>` | Remove a bookmark (its id, from `bookmarks list`) |
| `histmersion notes list [--kind <string>] [--item <string>] [--query <string>] [--limit <integer>] [--json]` | Your notes, last changed first |
| `histmersion notes show [--json] <id>` | One note in full |
| `histmersion notes add [--lat <floating-point>] [--lon <floating-point>] [--from <integer>] [--to <integer>] [--text <string>] [--file <string>] [--title <string>] [--json] <kind (source | article | event | place | picture | goal | point)> [<id>]` | Leave a note on an item (`source anthony2007_horse --text …`) or on a place on the map (`point --lat 37.73 --lon 22.75 [--from -1300 --to -1100] --text …`) |
| `histmersion notes edit [--text <string>] [--file <string>] [--json] <id>` | Replace a note's text |
| `histmersion notes rm [--json] <id>` | Remove a note (its id, from `notes list`) |
| `histmersion config path [--json]` | Where the user config file is on this machine (printed alone on stdout), whether it exists and reads cleanly; the running server's file is in histmersion about |
| `histmersion config reload [--json]` | Make the server read its config file again and apply it in place, no restart (restart-only settings are listed, not applied) |
| `histmersion config get [--prefix <string>] [--local] [--json] [<key>]` | A setting (or every setting, or those under --prefix): what the settings file says, what applies and from where, its default and what it does — a credential only as set or not |
| `histmersion config set [--local] [--no-reload] [--literal-secret] [--json] <key> <value>` | Change a setting in the settings file, in place (comments, order, includes and anything written by hand are kept, the old file is kept as .bak), checked first; then the server applies it |
| `histmersion config unset [--local] [--no-reload] [--json] <key>` | Take a setting out of the settings file (back to its default), in place; then the server applies it |
| `histmersion config restart [--json]` | Restart the server, for the settings only a restart applies (where it runs under its service: LaunchAgent, systemd) |
| `histmersion basemap status [--json]` | What is downloaded, where, the free space there, and which styles lack data |
| `histmersion basemap fetch [--layer <string>] [--max-zoom <integer>] [--terrain-max-zoom <integer>] [--bbox <string>] [--focus <string>] [--dry-run] [--keep-all] [--no-wait] [--json]` | Download the local base map (coast, water, rivers, land cover; relief; physical names; sea floor; with --keep-all roads, places and borders) as a server job — resumable; refused when the disk would be left with less than basemap.min-free-gb |
| `histmersion basemap rm [--layer <string>] [--focus <string>] [--cache] [--json]` | Remove the downloaded base-map files (and an unfinished download), focus regions, the on-demand relief cache |
| `histmersion plugin add [--yes] [--rebuild] [--verify] [--unsigned] [--sha256 <string>] [--repo <string>]... [--json] <path|url|group:artifact:version>` | Install a plugin on this machine: a local path (copied, with the .pom beside it), an https URL (downloaded, SHA-256 shown) or group:artifact:version from Maven (group::artifact:version = a Scala 3 artifact); the dependencies its POM lists are installed with it, except what Histmersion ships; shows its id, version, SPI, access and dependencies first |
| `histmersion plugin rm [--rebuild] [--json] <id|file>` | Remove an installed plugin (by id or jar file name) from this machine's plugins directory |
| `histmersion plugin list [--json]` | The plugin jars in this machine's plugins directory, and whether the installed binary was linked with each |
| `histmersion plugin status [--json]` | Compare the plugins directory's digest with the installed binary's and the running server's: is a rebuild (relink) or restart needed? Also the kit and signing |
| `histmersion plugin rebuild [--no-restart] [--unsigned] [--ignore-memory] [--jvm] [--check] [--json]` | Relink the server with the plugins directory (bin/histmersion-relink: pre-flight, native-image, self-check, swap, restart, health; the previous binary comes back on failure) |
| `histmersion plugin rollback [--no-restart] [--json]` | Put the previous server binary back (the one before the last relink) and restart |
| `histmersion plugin new [--kind <string>] [--dir <string>] [--package <string>] [--repo <string>] [--with-agent-notes] [--json] <id>` | Write a new plugin project for scala-cli: project.scala (the build), &lt;Name&gt;.scala (the plugin), &lt;Name&gt;.test.scala (its tests) and resources/ (its services file, defaults, native-image metadata) |
| `histmersion plugin repo [--url] [--m2] [--json]` | The Maven repository of this machine's install that a plugin compiles against: the plugin API, histmersion-plugin-platform (the libraries Histmersion provides, at the versions it ships) and the plugin testkit; --url: as a file: URL; --m2: copy it into the local Maven repository (~/.m2/repository), which a build names as m2Local (scala-cli) or Resolver.mavenLocal (sbt) |
| `histmersion plugin api-jar [--sources] [--json]` | The path of the plugin API jar in this machine's install's Maven repository; --sources: of its sources jar, with the Scaladoc |

Global: `--server <url>` overrides the configured server (`$HISTMERSION_SERVER_URL`).

Global, before the command: `--by-plugin <name> --by-workflow <name>` and `--by-agent <definition> --by-provider <name> --by-model <name>` name an automated caller (an agent: all five; a workflow's code: the first two), recorded as the creator of every record the command creates (else `cli.agent.*`, `$HISTMERSION_AGENT_*`); without them a write is the person's, through the command line.

<!-- END CLI REFERENCE -->

Regenerate that table from the CLI's own `--help` with `just cli-docs`
([`tools/gen-cli-docs.sh`](https://github.com/histmersion/histmersion/blob/master/tools/gen-cli-docs.sh)); `--check` fails if it is stale.

Every command prints the **same Markdown** the matching MCP tool returns. Deep time is a **signed
integer year**: 3300 BCE → `-3300`.

```bash
histmersion search "sea peoples" --limit 30
histmersion get cline2014 --full
histmersion geo-when --region Levant --from -1250 --to -1100
histmersion geo-when --bbox 25,35,40,42 --from -1400 --to -1100
histmersion neighbors cline2014

histmersion init                                          # the bundled gazetteer + period presets (a server job)
histmersion places seed                                   # the same gazetteer, from a checkout's db/places
histmersion places search Anatolia                        # → the id `--place` wants
histmersion search --place anatolia --from -1500 --to -1200
histmersion places show continent_asia --as-of -1400      # the hierarchy as it stood then
histmersion periods search Minoan                         # PeriodO definitions → spans to pass as --from/--to
histmersion periods show p0ds9qjh4dh                      # Late Minoan: authority, parent, divisions
histmersion periods seed --replace                        # re-apply the bundled presets, dropping seed periods it no longer has
```
