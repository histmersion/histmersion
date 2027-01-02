# Command line (CLI)

!!! note "Generated tables"
    The command tables between the CLI reference markers are generated from the server's operation
    registry (`just reference-docs`; `ReferencePagesSuite` fails when they are stale). The prose and
    examples around them are written by hand. Your running server's `--help` is authoritative.

On `next`, durable runs use the shared REST catalogue:

```sh
histmersion agent run scripted --target book --params '{"rounds":2}' --dry-run --no-wait
histmersion agent runs --status paused --pipeline scripted --goal history
histmersion agent show <id>
histmersion agent status <id>
histmersion agent compare --id <first-id> --id <second-id>
histmersion agent pause <id>
histmersion agent resume <id> --budget-tokens 8000 --budget-usd 2.5
histmersion agent cancel <id>
```

The pipeline must be registered by the server; `scripted` above is a test fixture, not a bundled pipeline.
`agent run` follows queued and running states within the configured CLI deadline; `--no-wait` returns the queued
acknowledgement. A paused, waiting, failed or cancelled run ends following with a refusal. `show` includes every
attempt and ordered trace; `status` omits traces. All commands support `--json`; otherwise they print Markdown.
`--params` is a JSON document passed as text. Admission captures the caller independently of creation attribution,
and the configured default budgets become part of the durable run. Resume may replace those budgets and retains
the original parameters, caller and dry-run mode. Recorded metered spending still counts against a replacement
total cap, including failed attempts and spending recovered after a server restart. Reads require `research.read`; start and controls require
`research.write`. The historical generated `master` table below describes the earlier syntax.
The list's `--status` accepts comma-separated alternatives and refuses an unknown state.
`agent runs` also accepts repeated `--status`, `--pipeline`, `--manager`, `--model`, `--provider` and `--origin`,
plus `--goal`, `--since`, `--until`, `--subject`, `--limit`, `--before` and `--upTo`.
Dates use UTC; `--until 2026-12-20` includes that day, and relative bounds such as `--since 7d` use the server clock.
Lists are bounded by the shared search/page settings, include counts under the other filters, and print the next
older cursor. `--json` returns `{runs,page}` with that metadata in the body.
Model/provider filters use configured run and step references; a step's reported `actualModel` is shown separately.

`agent run` also accepts `--fix` (or `--no-fix`), `--rounds`, `--title`, `--kind`, `--query`,
comma-separated `--topics` and `--tags`, and repeated `--model-for 'role=provider:model > provider:next'`.
Explicit options replace their fields in `--params`; unspecified fields are retained. Text is trimmed,
kind and role names are folded to lowercase, and topic/tag lists drop blanks and duplicates. Repeating
a normalized role is refused. A role chain precedes `--model`, then the role's live saved/default chain.
Both the original and merged parameter documents must fit the configured limits.

Command help declares repeatable assignment options as `--option <key>=<value>`. Each occurrence becomes
one entry in the request list, in argument order. The first `=` separates the key from the value;
outer whitespace is trimmed and further `=` characters belong to the value. Empty keys or values are refused.
An explicit assignment list replaces that list in a `--body` baseline and retains unrelated fields.

`agent approvals [--state open|all|approved|rejected|failed] [--kind <kinds>] [--subject <text>] [--goal <goal>]`
accepts `--decidedBy`, `--limit`, `--before` and `--upTo` too. `agent digest` reads the open-decision digest.
`agent decide <id> approve|reject [--note <text>]` makes one final decision. `agent decide-all --decision approve|reject`
requires a `--kind`, `--subject` or `--ids '[1,2]'` selection and accepts `--note`, `--limit` and
`--dry-run true`. These commands use the same permission checks and atomic decisions as REST and MCP.
Lists and decision detail show the decision bucket and any decide-by instant. Limits must be positive. A blocking
run releases its worker while waiting and recovers a durable decision after restart; cancelling the run rejects
its open step approvals in the same transaction.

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
`--q`, `--title` (a case-insensitive part of the picture's title: its caption, else its file name), `--limit`
and `--offset`; geo accepts `--kind`, `--provider`, `--license`, `--from`, `--to`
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
`POST /api/lint/fix` and prints what it did. `lint fix` makes one bounded pass.
`histmersion lint repair [--rule <name>]...` repeats that pass while it still reindexes
stale sources (or removes point-only areas) and prints the sum of every pass; it stops at
a pass that makes no progress. `lint repair --article <slug>` and `--source <citekey>`
apply one record's wording-safe formatting repairs, and `--file <path>` sends a local
Markdown file's body (its frontmatter kept aside) to `POST /api/lint/text` with `fix` and
writes the repaired text back when it changed. All take `--json`. One article or source
is checked without repairs by `article lint` and `lint source`, unsaved text by
`lint text --body '{"text":"…","field":"body"}'` (`field`: body, summary or notes).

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
`queue list tasks` shows the open items (`--all` every item and the prose blocks; the log is paged with
`--limit` and `--before <older>`, and so are the tasks list and `acquire list` when either is given, newest
first; `--goal <slug>` the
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
and `meta/LOG.md`, as `GET /api/queue/{list}/export` renders them, and the research goals to `meta/GOALS.md`;
`--meta-dir <directory>` writes them there instead and `--no-meta` leaves them out. `histmersion mirror note
<name> <record>` prints one mirror note. Both require settings-read permission. `histmersion queue import <dir>`
reads `ACQUIRE.md`, `TASKS.md` and `LOG.md` back from `<dir>` (or its `meta/` folder), each replacing its list
through `POST /api/queue/{list}/import`; `GOALS.md` is an export only.

`histmersion ingest file <path> --citekey <key>` uploads a PDF or EPUB of this machine and queues its OCR, then
follows the job (`--no-wait` returns at once); `--quality` runs the slow, accurate OCR, and `--title`, `--author`
(repeatable), `--year`, `--doi` and `--provenance` describe the source it becomes. `histmersion reocr <citekey>
[--quality]` OCRs a stored original again. `histmersion query "<sql>"` takes the statement as a plain argument,
or `--file <path>` reads it from a file. `histmersion calibre gaps --quiet` prints one line and exits 1 while
sources with a stored original are not in Calibre, and nothing (exit 0) when none are; `library <name> push
--file <path>` pushes a local file instead of the stored original, and `library import <name> --acquire-item
<id>` closes that acquisition item when the imported original is stored.

On the `next` server, `histmersion seed <dir>` imports a folder of notes. When `<dir>` is a folder on
this machine, the CLI reads it like `histmersion import`: the source notes of `<dir>/sources` (or of
`<dir>` itself), with their bodies and figures, then `edges resolve`, then the article notes of the
folder around the sources. Otherwise the server seeds `<dir>` inside its corpus folder
(`histmersion.corpus.dir`, `HISTMERSION_CORPUS_DIR`); with no `<dir>`, the whole corpus folder. A note
older than its stored source is skipped unless `--force`. The per-kind directory options of master's
`export` are not yet available.

On the `next` server, `histmersion events` lists events. Use `--text siege` for
event labels and descriptions, `--title <text>` for labels, and `--tag` or `--place`
for the linked sources. `--from` and `--to` accept either order. The related commands
are `events show <id>`, `events geo`, `events leads`, `events corrections` and
`events catalogues`; each supports `--json`.

### Plugins on this machine

These `plugin` commands act on the Histmersion installed on the machine the CLI runs on, never through a
server, so they are not in the tables below (`histmersion plugins` and `plugin approve <id>` are the server's;
`plugin approve` reads an added, not yet linked plugin's digest from this machine's plugins, then writes through
the server).

| usage | what it does |
|---|---|
| `histmersion plugin add <jar\|https-url\|group:artifact:version> [--yes] [--rebuild] [--repo <url\|dir>]...` | copies a plugin jar (and its POM) into the data directory's plugins folder and resolves its dependencies; `--rebuild` relinks the server after |
| `histmersion plugin rm <id\|file> [--rebuild]` | removes an installed plugin |
| `histmersion plugin list` | the installed plugins, their versions, SPI and what each provides |
| `histmersion plugin status` | whether the running binary holds the installed plugins, or needs a rebuild |
| `histmersion plugin rebuild [--jvm] [--check] [--no-restart] [--unsigned] [--ignore-memory]` | relinks the server binary with the installed plugins (`--jvm` runs them on the JVM instead, `--check` only says what a rebuild would do) |
| `histmersion plugin rollback [--no-restart]` | goes back to the binary before the last rebuild |
| `histmersion plugin kinds` | the kinds of plugin `plugin new` can generate |
| `histmersion plugin new <id> [--kind kind] [--dir directory] [--package package]` | writes a scala-cli plugin project of that kind, its tests and its grants |
| `histmersion plugin repo [--m2]` | the install's Maven repository a plugin compiles against; `--m2` copies it into `~/.m2/repository` |
| `histmersion plugin api-jar [--sources]` | the path of the plugin API jar in that repository; `--sources`: of its sources jar, with the Scaladoc |

The tables below come from the server's declared operation catalogues and the CLI's usage renderer.
Regenerate all reference blocks with `bash tools/gen-reference-docs.sh`; use `--check` to reject stale pages.
The generator runs on the JVM and needs no running server or native binary.

<!-- BEGIN CLI REFERENCE (generated by tools/gen-reference-docs.sh — do not edit by hand) -->

| usage | permission | description |
| --- | --- | --- |
| <code>histmersion about</code> | <code>settings.read</code> | the server's build, health, jobs, corpus counts, storage and configuration file, with what went wrong |
| <code>histmersion acquire add &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | add an item to the acquisition list |
| <code>histmersion acquire list &#91;--all &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--before &lt;value&gt;&#93;</code> | <code>library.read</code> | the acquisition list, with its stored checks; paged as the log is when limit or before is given: the newest items first, older ones with before set to the answer's older |
| <code>histmersion acquire recheck &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | recheck acquisition items through the legal chain, or preview the pass without writing |
| <code>histmersion acquire why &lt;id&gt;</code> | <code>library.read</code> | Why one acquisition-list item is where it is: its verdict and its kept attempts |
| <code>histmersion activity &#91;--show &lt;value&gt;&#93; &#91;--since &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--before &lt;value&gt;&#93;</code> | <code>research.read</code> | runs, jobs, worklog notes and decisions as one list, newest first, a page at a time |
| <code>histmersion agent allowance &#91;--target &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--reserve &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>settings.write</code> | save a model's or a provider's (provider:&#42;) allowance over config: limits like 500k tokens/5h or 5 usd/day, and a reserve percent kept back |
| <code>histmersion agent allowance reset --target &lt;value&gt;</code> | <code>settings.write</code> | drop a target's saved allowance, so config's applies again |
| <code>histmersion agent approvals &#91;--state &lt;value&gt;&#93; &#91;--kind &lt;value&gt;&#93; &#91;--subject &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93; &#91;--decidedBy &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--before &lt;value&gt;&#93; &#91;--upTo &lt;value&gt;&#93;</code> | <code>research.read</code> | changes proposed by agent runs, newest first, with cursors and facets |
| <code>histmersion agent autopilot</code> | <code>research.read</code> | the autopilot: its mode (working, finish = draining, pause), who changed it, the drain, the managers it paused, its housework's last runs, and the approvals its checks decide with today's caps |
| <code>histmersion agent autopilot mode &#91;--mode &lt;value&gt;&#93; &#91;--by &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | set the autopilot's mode: working (on, not draining), finish (drain: nothing new starts, no approval is decided by code, drained is recorded once nothing runs) or pause (off: the goal managers it runs are paused and remembered; working resumes exactly those) |
| <code>histmersion agent autopilot repair-acquire &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | move the open acquisition items a watcher's sweep created for legal open-access works into that watcher's ingest backlog, remove the ones the corpus holds meanwhile, keep the rest (a person's, a plan's and a currency check's items are never touched); dryRun lists what it would do |
| <code>histmersion agent cancel &lt;id&gt;</code> | <code>research.write</code> | Cancel a run; a running step loses its authority before its owned processes are stopped. |
| <code>histmersion agent compare &#91;--id &lt;value&gt;&#93;</code> | <code>research.read</code> | Compare at least two distinct runs of the same pipeline on the same target, including all attempts and outputs. |
| <code>histmersion agent decide &lt;id&gt; &lt;decision&gt; &#91;--note &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | approve or reject an open proposal once; an effect failure is final |
| <code>histmersion agent decide-all &#91;--decision &lt;value&gt;&#93; &#91;--kind &lt;value&gt;&#93; &#91;--subject &lt;value&gt;&#93; &#91;--ids &lt;value&gt;&#93; &#91;--note &lt;value&gt;&#93; &#91;--dry-run &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | decide matching open approvals oldest first, or preview without effects |
| <code>histmersion agent digest</code> | <code>research.read</code> | open approvals grouped by kind and deciding actor |
| <code>histmersion agent doctor &#91;--offline &lt;value&gt;&#93;</code> | <code>settings.read</code> | check every AI provider without spending anything: its own checks, each chained model's client, and (unless offline) its free model listing; then every role's chain and the allowances |
| <code>histmersion agent enqueue &#91;--kind &lt;value&gt;&#93; &#91;--target &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93; &#91;--priority &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | drive targets through the manager whose kind declares the item kind: a library-wide manager, or the goal's (the goal given, else the first target); a settled item is reopened |
| <code>histmersion agent focus</code> | <code>research.read</code> | the goal focus: the active goals with why each is active, the goals waiting in the order they would become active, the pins, priorities and the most active goals |
| <code>histmersion agent focus set &#91;--action &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93; &#91;--value &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | change the goal focus: pin or unpin a goal, set its priority (value), or set the most active goals (max: value 0 = none, no value = back to agents.autopilot.max-active-goals) |
| <code>histmersion agent generate &#91;--runtime &lt;value&gt;&#93; &#91;--out &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>settings.write</code> | write the per-runtime agent definitions (Claude Code plugins, Codex home, opencode config) from the server's bundled agents and skills, on the server's disk: runtimes claude-code, codex or opencode (default all three), out a directory on the server instead of its runtimes directory |
| <code>histmersion agent manager config &lt;id&gt; &#91;--set &lt;value&gt;&#93; &#91;--cron &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | replace a manager's settings (key=value, over its kind's defaults) and/or its cron; an empty cron clears it |
| <code>histmersion agent manager delete &lt;id&gt;</code> | <code>research.write</code> | delete a manager with its items, hints and events; its runs in flight are cancelled |
| <code>histmersion agent manager enqueue &lt;id&gt; &#91;--kind &lt;value&gt;&#93; &#91;--target &lt;value&gt;&#93; &#91;--priority &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | drive targets through one manager as items of one of its kind's item kinds; a settled item is reopened, an open one keeps the greater priority; the kind says which targets it skipped and why |
| <code>histmersion agent manager events &lt;id&gt; &#91;--before &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93;</code> | <code>research.read</code> | a manager's events, newest first, a page before an event at a time |
| <code>histmersion agent manager hint &lt;id&gt; &#91;--text &lt;value&gt;&#93; &#91;--item &lt;value&gt;&#93; &#91;--once &lt;value&gt;&#93; &#91;--author &lt;value&gt;&#93; &#91;--propose &lt;value&gt;&#93; &#91;--suggest &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | give a manager a hint its runs read (standing unless once; about one item when given). A person's hint may carry an action (prioritise, hold, skip) applied at once; with propose the effect waits for a person's approval, with suggest the hint-effect workflow proposes the action for approval |
| <code>histmersion agent manager hints &lt;id&gt; &#91;--all &lt;value&gt;&#93;</code> | <code>research.read</code> | a manager's live hints, or every hint it was given when all is true |
| <code>histmersion agent manager item &lt;id&gt; &lt;item&gt; &#91;--action &lt;value&gt;&#93; &#91;--priority &lt;value&gt;&#93; &#91;--until &lt;value&gt;&#93; &#91;--until-source &lt;value&gt;&#93; &#91;--reason &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | change one item: hold (until a date, until a source with this DOI or citekey exists, or until released), release, skip (its run is cancelled), reopen (its counters reset) or priority |
| <code>histmersion agent manager items &lt;id&gt; &#91;--status &lt;value&gt;&#93; &#91;--offset &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93;</code> | <code>research.read</code> | a manager's items, the most urgent first (priority, then not-before, then id), of one status when given (pending&#124;held&#124;active&#124;done&#124;stopped&#124;failed&#124;cancelled), a page at a time |
| <code>histmersion agent manager new &#91;--kind &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93; &#91;--set &lt;value&gt;&#93; &#91;--active &lt;value&gt;&#93; &#91;--cron &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | create a process manager of a registered kind: library-wide (its id is the kind) or for a goal (&lt;kind&gt;:&lt;goal&gt;); settings as key=value over the kind's defaults, a cron in UTC checked against the least interval; created paused unless active is true |
| <code>histmersion agent manager pause &lt;id&gt; &#91;--runs &lt;value&gt;&#93;</code> | <code>research.write</code> | pause a manager: it starts no new runs; its runs in flight go on unless runs is true, which pauses them too |
| <code>histmersion agent manager resume &lt;id&gt;</code> | <code>research.write</code> | resume a manager, and the runs a pause with runs paused |
| <code>histmersion agent manager status &lt;id&gt;</code> | <code>research.read</code> | one process manager: its items in flight, its live hints and its newest events |
| <code>histmersion agent manager stop &lt;id&gt;</code> | <code>research.write</code> | stop a manager: its runs in flight and its open items are cancelled |
| <code>histmersion agent manager unhint &lt;id&gt; &lt;hint&gt;</code> | <code>research.write</code> | retire one of a manager's hints: no later run reads it |
| <code>histmersion agent managers</code> | <code>research.read</code> | the process managers: each one's state, settings, items by status and by kind, runs in flight and last event |
| <code>histmersion agent models</code> | <code>settings.read</code> | each step role's model chain in effect (saved over config) with every model's standing, the model a run would use now, its paid fallthrough, and the allowances |
| <code>histmersion agent models reset &lt;role&gt;</code> | <code>settings.write</code> | drop a step role's saved model chain, so config's applies again |
| <code>histmersion agent models set &lt;role&gt; &#91;--model &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>settings.write</code> | save a step role's model chain over config: models in order, each provider:model; the first usable one is used |
| <code>histmersion agent pause &lt;id&gt;</code> | <code>research.write</code> | Pause a queued run or request a running run to pause after its current step. |
| <code>histmersion agent probe &#91;--citekey &lt;value&gt;&#93; &#91;--model &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>settings.write</code> | one model call offered only get&#95;source and asked for a source's citekey, exact title and year: proves the model is reachable, calls tools and answers in the schema, and checks the answer against the record |
| <code>histmersion agent providers</code> | <code>settings.read</code> | the AI providers switched on and off, and per agent role the model that would run now or why none can (switched off, not signed in, not ready, allowance spent); says plainly when no role can run |
| <code>histmersion agent providers switch &lt;provider&gt; &#91;--on &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>settings.admin</code> | switch one AI provider on or off (plugins.&lt;plugin&gt;.enabled in the settings file), applied at once without a restart; answers the providers' new standing |
| <code>histmersion agent quota</code> | <code>settings.read</code> | the plan pools (claude-plan, chatgpt-plan): each window's last reading against its floor, the hold, the provider's refusal, today's refreshes, and which roles may fall through to a paid key |
| <code>histmersion agent quota fallthrough &lt;role&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>settings.write</code> | let a role's chain fall from a plan below its floor to a paid key, or stop it there; saved over config |
| <code>histmersion agent quota refresh &#91;--body &lt;json&gt;&#93;</code> | <code>settings.write</code> | take a fresh reading of one plan pool, or of both |
| <code>histmersion agent quota set &lt;pool&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>settings.write</code> | hold or release a plan pool (a held pool is used by no run), and save its floors over config (window=percent, …; empty drops the saved floors) |
| <code>histmersion agent resume &lt;id&gt; &#91;--budget-usd &lt;value&gt;&#93; &#91;--budget-tokens &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | Queue a paused run again, optionally replacing its token and USD budgets; completed checkpoints are reused. |
| <code>histmersion agent run &lt;pipeline&gt; &#91;--dry-run&#93; &#91;--fix&#93; &#91;--target &lt;value&gt;&#93; &#91;--params &lt;value&gt;&#93; &#91;--model &lt;value&gt;&#93; &#91;--budget-usd &lt;value&gt;&#93; &#91;--budget-tokens &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93; &#91;--parent &lt;value&gt;&#93; &#91;--acquire-item &lt;value&gt;&#93; &#91;--fix &lt;value&gt;&#93; &#91;--rounds &lt;value&gt;&#93; &#91;--title &lt;value&gt;&#93; &#91;--kind &lt;value&gt;&#93; &#91;--query &lt;value&gt;&#93; &#91;--topics &lt;value&gt;&#93; &#91;--tags &lt;value&gt;&#93; &#91;--dry-run &lt;value&gt;&#93; &#91;--model-for &lt;role&gt;=&lt;model&gt;&#93; &#91;--json&#93; &#91;--no-wait&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | Queue a registered server pipeline and return its durable run id immediately. Params is a JSON document as text. Unknown pipelines are refused. |
| <code>histmersion agent runs &#91;--status &lt;value&gt;&#93; &#91;--pipeline &lt;value&gt;&#93; &#91;--manager &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93; &#91;--model &lt;value&gt;&#93; &#91;--provider &lt;value&gt;&#93; &#91;--origin &lt;value&gt;&#93; &#91;--since &lt;value&gt;&#93; &#91;--until &lt;value&gt;&#93; &#91;--subject &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--before &lt;value&gt;&#93; &#91;--upTo &lt;value&gt;&#93;</code> | <code>research.read</code> | List durable runs newest first, filtered by status, pipeline, manager, goal, model, provider, origin, time and target text; returns bounded keyset pages and counts under every filter but each count's own dimension. |
| <code>histmersion agent schedule</code> | <code>research.read</code> | what runs next, per goal: the next firing of each of its managers' crons (UTC), what the last pass started, the items waiting with their place and the limit each waits on, and when the last real scheduler pass ran |
| <code>histmersion agent scheduler &#91;--limit &lt;value&gt;&#93;</code> | <code>research.read</code> | the central scheduler: its strategy, the places in use, the job types, what the last pass started and the waiting items with why each waits (a dry pass when no real one ran yet), the first limit of them |
| <code>histmersion agent scheduler strategy &#91;--strategy &lt;value&gt;&#93; &#91;--by &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | switch the scheduler's strategy live (goal-first or type-balanced; default goes back to the configured one); kept in the database with who and when |
| <code>histmersion agent scheduler why &lt;item&gt;</code> | <code>research.read</code> | why one manager item is where it is: by its number, or by the target of an open item |
| <code>histmersion agent show &lt;id&gt;</code> | <code>research.read</code> | Read a durable run with every checkpoint attempt and its ordered trace. |
| <code>histmersion agent stalls &#91;--days &lt;value&gt;&#93;</code> | <code>research.read</code> | every unfinished goal with no progress in the given days (agents.autopilot.stall-days), the one reason it stands still and what unblocks it |
| <code>histmersion agent status &lt;id&gt;</code> | <code>research.read</code> | Read a run's current state, context, usage and observations without checkpoint traces. |
| <code>histmersion agent-state delete &lt;key&gt;</code> | <code>research.write</code> | delete one entry of the agents' state |
| <code>histmersion agent-state get &lt;key&gt;</code> | <code>research.read</code> | one entry of the agents' state: its JSON document and when it was last set |
| <code>histmersion agent-state list</code> | <code>research.read</code> | the agents' state: a key-value store of JSON documents that survives across sessions, every key in byte order |
| <code>histmersion agent-state set &lt;key&gt; &#91;--value &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | set one entry of the agents' state (an upsert): value is a JSON document as text, stored as the database normalises it (keys sorted, one space after each colon and comma) |
| <code>histmersion archive import &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | import a public archive.org item; lending-only items are refused |
| <code>histmersion archive info --id &lt;value&gt;</code> | <code>library.read</code> | archive.org metadata and downloadable formats |
| <code>histmersion archive search --q &lt;value&gt; &#91;--rows &lt;value&gt;&#93;</code> | <code>library.read</code> | search archive.org's public texts and lending catalogue |
| <code>histmersion article check &lt;slug&gt; &#91;--edits-file &lt;value&gt;&#93; &#91;--body-file &lt;value&gt;&#93; &#91;--kind &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.read</code> | check edits to an article, or a whole draft, as the review checks a fixer's answer; nothing is written |
| <code>histmersion article coverage &lt;slug&gt;</code> | <code>research.read</code> | the article's filter against the corpus: sources cited, not used (with reasons), statuses, edges, drift, the critique checklist (disagreements checked), and the generated sections |
| <code>histmersion article delete &lt;slug&gt;</code> | <code>research.write</code> | delete an article with its versions, links, old slugs and critique reasons |
| <code>histmersion article export &lt;dir&gt; &#91;--json&#93;</code> | <code>research.read</code> | the article as its Markdown note, with frontmatter and generated coverage |
| <code>histmersion article get &lt;slug&gt; &#91;--brief &lt;value&gt;&#93; &#91;--parts &lt;value&gt;&#93;</code> | <code>research.read</code> | one article with its backlinks, the sources it cites, its formatting and coverage |
| <code>histmersion article import &lt;dir&gt; &#91;--force&#93; &#91;--json&#93;</code> | <code>research.write</code> | import one article note; skip a newer stored article unless force is true |
| <code>histmersion article lint &lt;slug&gt;</code> | <code>research.read</code> | formatting problems in an article's body and summary, its wikilinks resolved as its page resolves them |
| <code>histmersion article lint fix &lt;slug&gt;</code> | <code>research.write</code> | apply wording-safe formatting repairs to an article's body and summary, written only if it is unchanged |
| <code>histmersion article list &#91;--q &lt;value&gt;&#93; &#91;--tag &lt;value&gt;&#93; &#91;--author &lt;value&gt;&#93; &#91;--place &lt;value&gt;&#93; &#91;--topic &lt;value&gt;&#93; &#91;--status &lt;value&gt;&#93; &#91;--yearFrom &lt;value&gt;&#93; &#91;--yearTo &lt;value&gt;&#93; &#91;--from &lt;value&gt;&#93; &#91;--to &lt;value&gt;&#93; &#91;--minLon &lt;value&gt;&#93; &#91;--minLat &lt;value&gt;&#93; &#91;--maxLon &lt;value&gt;&#93; &#91;--maxLat &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--offset &lt;value&gt;&#93; &#91;--title &lt;value&gt;&#93; &#91;--kind &lt;value&gt;&#93; &#91;--text &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93;</code> | <code>research.read</code> | the compiled articles by kind, title and full text, or citing the sources a filter selects, with the total |
| <code>histmersion article note placement &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | read a note's slug and kind through the shared note reader without writing |
| <code>histmersion article patch &lt;slug&gt; &#91;--strict&#93; &#91;--clear-filter&#93; &#91;--title &lt;value&gt;&#93; &#91;--summary &lt;value&gt;&#93; &#91;--kind &lt;value&gt;&#93; &#91;--body-file &lt;value&gt;&#93; &#91;--append-file &lt;value&gt;&#93; &#91;--tags-add &lt;value&gt;&#93; &#91;--tags-remove &lt;value&gt;&#93; &#91;--tags-replace &lt;value&gt;&#93; &#91;--regions &lt;value&gt;&#93; &#91;--period &lt;value&gt;&#93; &#91;--if-updated-at &lt;value&gt;&#93; &#91;--filter-query &lt;value&gt;&#93; &#91;--filter-topics &lt;value&gt;&#93; &#91;--filter-tags &lt;value&gt;&#93; &#91;--filter-status &lt;value&gt;&#93; &#91;--filter-places &lt;value&gt;&#93; &#91;--filter-period &lt;value&gt;&#93; &#91;--extra-query &lt;value&gt;&#93; &#91;--reason &lt;value&gt;&#93; &#91;--critique-reason &lt;value&gt;&#93; &#91;--json &lt;json&gt;&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | change only the named parts of an article |
| <code>histmersion article put &lt;file.md&gt; &#91;--strict&#93; &#91;--kind &lt;value&gt;&#93; &#91;--json&#93;</code> | <code>research.write</code> | create an article, or replace the whole of one, under a slug |
| <code>histmersion article rename &lt;slug&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | give an article a new slug; the old one stays its alias |
| <code>histmersion article review &lt;slug&gt;</code> | <code>research.read</code> | an article's review state, the review manager's last word, its goals, the approvals waiting for a person and its review history by run and round |
| <code>histmersion article slugs</code> | <code>research.read</code> | every article slug in byte order |
| <code>histmersion article version &lt;slug&gt; &lt;versionId&gt;</code> | <code>research.read</code> | one saved version of an article, its whole body |
| <code>histmersion article versions &lt;slug&gt;</code> | <code>research.read</code> | the newest saved versions of an article, newest first |
| <code>histmersion assess &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | a paper's retraction, correction and impact verdict, recorded for a stored source |
| <code>histmersion assess retractions</code> | <code>library.read</code> | the local Retraction Watch mirror: its rows and its refresh |
| <code>histmersion assess update-retractions</code> | <code>library.write</code> | start refreshing the local Retraction Watch mirror |
| <code>histmersion asset patch &lt;citekey&gt; &lt;name&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>media.write</code> | update figure metadata at its current revision |
| <code>histmersion asset show &lt;citekey&gt; &lt;name&gt;</code> | <code>media.read</code> | read a source figure's metadata and revision |
| <code>histmersion asset-links add &#91;--body &lt;json&gt;&#93;</code> | <code>media.write</code> | create a semantic figure link; an identical create retains its id and creator |
| <code>histmersion asset-links rm &lt;id&gt;</code> | <code>media.write</code> | delete a semantic figure link by numeric id; a missing id answers not found |
| <code>histmersion asset-links search &#91;--citekey &lt;value&gt;&#93; &#91;--asset &lt;value&gt;&#93; &#91;--target&#95;type &lt;value&gt;&#93; &#91;--target&#95;id &lt;value&gt;&#93;</code> | <code>media.read</code> | list semantic figure links by source, file name or target, ordered by id |
| <code>histmersion assets &lt;citekey&gt;</code> | <code>media.read</code> | list a source's figure files; an unknown source has no figures |
| <code>histmersion attestations &#91;--citekey &lt;value&gt;&#93; &#91;--targetType &lt;value&gt;&#93; &#91;--targetId &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--offset &lt;value&gt;&#93;</code> | <code>catalogue.read</code> | list the attestations (granular source references linking findings, events, places and edges to passages), filtered by citekey, target type and target id |
| <code>histmersion attestations delete &lt;id&gt;</code> | <code>catalogue.write</code> | remove one attestation, returning the removed record |
| <code>histmersion attestations patch &lt;id&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>catalogue.write</code> | patch the given fields of one attestation |
| <code>histmersion attestations put &#91;--body &lt;json&gt;&#93;</code> | <code>catalogue.write</code> | attest: link a target to a passage of a source (quote, character offsets, chunk, page, canvas, CTS URN); a renamed place or event id resolves to its current record |
| <code>histmersion attestations show &lt;id&gt;</code> | <code>catalogue.read</code> | one attestation with every selector it carries |
| <code>histmersion backup &#91;--json&#93; &#91;--output &lt;file&gt;&#93; &#91;--download &lt;directory&gt;&#93;</code> | <code>data.backup</code> | create a custom-format database backup |
| <code>histmersion backup status</code> | <code>settings.read</code> | inspect the most recent backup |
| <code>histmersion backups</code> | <code>settings.read</code> | list backup archives, newest first |
| <code>histmersion backups download &lt;file&gt; &#91;--json&#93; &#91;--output &lt;file&gt;&#93;</code> | <code>settings.read</code> | download a backup archive |
| <code>histmersion basemap fetch &#91;--layer &lt;value&gt;&#93; &#91;--maxZoom &lt;value&gt;&#93; &#91;--terrainMaxZoom &lt;value&gt;&#93; &#91;--bbox &lt;value&gt;&#93; &#91;--dryRun &lt;value&gt;&#93; &#91;--keepAll &lt;value&gt;&#93; &#91;--focus &lt;value&gt;&#93;</code> | <code>settings.write</code> | download the background map's layers (job kind basemap-fetch, stoppable) |
| <code>histmersion basemap rm &#91;--layer &lt;value&gt;&#93; &#91;--focus &lt;value&gt;&#93; &#91;--cache &lt;value&gt;&#93;</code> | <code>settings.write</code> | delete downloaded basemap layers from the cache |
| <code>histmersion basemap status</code> | <code>instance.read</code> | what of the background map is downloaded, where, and at which zooms |
| <code>histmersion bookmarks add &#91;--body &lt;json&gt;&#93;</code> | <code>personal.write</code> | bookmark an item, a place on the map, a map view or a period |
| <code>histmersion bookmarks edit &lt;id&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>personal.write</code> | change a bookmark's label |
| <code>histmersion bookmarks list &#91;--kind &lt;value&gt;&#93; &#91;--q &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93;</code> | <code>personal.read</code> | the person's bookmarks, newest first |
| <code>histmersion bookmarks rm &lt;id&gt;</code> | <code>personal.write</code> | remove a bookmark; it is answered as it was |
| <code>histmersion bundle download &lt;sha256&gt; &#91;--json&#93; &#91;--output &lt;file&gt;&#93;</code> | <code>settings.read</code> | download a staged bundle |
| <code>histmersion bundle export &#91;--since &lt;value&gt;&#93; &#91;--json&#93; &#91;--output &lt;file&gt;&#93;</code> | <code>settings.write</code> | stream a consistent bundle export as it is written, from the first byte |
| <code>histmersion bundle import &lt;file&gt; &#91;--dryRun&#93; &#91;--json&#93; &#91;--body &lt;file&gt;&#93;</code> | <code>settings.write</code> | import a streamed bundle, or preview it with dryRun |
| <code>histmersion bundle instance</code> | <code>settings.read</code> | read the instance identity and label |
| <code>histmersion bundle instance set &#91;--label &lt;value&gt;&#93; &#91;--expected &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>settings.write</code> | set or clear the instance label with a comparison |
| <code>histmersion bundle stage &#91;--since &lt;value&gt;&#93; &#91;--json&#93; &#91;--output &lt;file&gt;&#93;</code> | <code>settings.write</code> | stage a consistent bundle export on the server, kept by its digest for a download |
| <code>histmersion bundle upload &lt;file&gt; &#91;--json&#93; &#91;--body &lt;file&gt;&#93;</code> | <code>settings.write</code> | verify and keep a content-addressed bundle |
| <code>histmersion bundle verify &lt;file&gt; &#91;--json&#93; &#91;--body &lt;file&gt;&#93;</code> | <code>settings.read</code> | verify a bundle without keeping it |
| <code>histmersion calibre gaps &#91;--limit &lt;value&gt;&#93;</code> | <code>library.read</code> | unlinked records for a CLI-side collection provider |
| <code>histmersion calibre meta --citekey &lt;value&gt;</code> | <code>library.read</code> | source metadata for a CLI-side collection provider |
| <code>histmersion calibre pushed &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | record the id a CLI-side provider added to Calibre |
| <code>histmersion candidates list &#91;--goal &lt;value&gt;&#93; &#91;--state &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--offset &lt;value&gt;&#93;</code> | <code>library.read</code> | a goal's or every goal's candidates in one state |
| <code>histmersion candidates mark &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | mark candidates new, seen, queued or dismissed |
| <code>histmersion candidates sweep &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | sweep a goal's saved queries, citations and authors for new source candidates |
| <code>histmersion candidates watches --goal &lt;value&gt;</code> | <code>library.read</code> | the saved watermarks and last results for a goal's watches |
| <code>histmersion citekeys</code> | <code>library.read</code> | every source's citekey, in byte order |
| <code>histmersion config get &#91;--prefix &lt;value&gt;&#93;</code> | <code>settings.read</code> | every setting with its default, its value in the file and its effective value |
| <code>histmersion config reload</code> | <code>settings.write</code> | read the settings file again and switch the running server to it in place; settings only a restart applies are listed and keep their running values |
| <code>histmersion config restart</code> | <code>settings.write</code> | restart a server that runs under its service, for the settings only a restart applies |
| <code>histmersion config set &#91;--body &lt;json&gt;&#93;</code> | <code>settings.write</code> | change settings in the settings file, keeping everything else written in it |
| <code>histmersion contradictions &#91;--citekey &lt;value&gt;&#93; &#91;--since &lt;value&gt;&#93;</code> | <code>library.read</code> | the disagreeing edges, and the disputed sources no such edge touches |
| <code>histmersion data credits</code> | <code>instance.read</code> | dataset sources, uses, licences and attribution |
| <code>histmersion data storage</code> | <code>settings.read</code> | disk usage, volumes and cache details |
| <code>histmersion delete &lt;citekey&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | delete a source with its findings, edges and chunks: a dry run unless apply is true; refused while another area's rows refer to it |
| <code>histmersion discover meta --id &lt;value&gt;</code> | <code>library.read</code> | a work's normalised metadata by its DOI, arXiv id or citekey |
| <code>histmersion discover search --q &lt;value&gt; &#91;--notInDb &lt;value&gt;&#93; &#91;--since &lt;value&gt;&#93; &#91;--sort &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93;</code> | <code>library.read</code> | search OpenAlex (Crossref if it fails) for literature to ingest |
| <code>histmersion discover wikirefs --url &lt;value&gt;</code> | <code>library.read</code> | the DOIs and arXiv ids a Wikipedia article cites, and which the corpus holds |
| <code>histmersion edges resolve</code> | <code>library.write</code> | promote the unresolved edges whose target now names one stored source, exactly, as a former citekey or as the one citekey it begins |
| <code>histmersion event&#95;links &#91;--id &lt;value&gt;&#93; &#91;--from &lt;value&gt;&#93; &#91;--to &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--offset &lt;value&gt;&#93;</code> | <code>catalogue.read</code> | with &#96;id&#96;: the sources that may discuss the event (scored, proposed); without &#96;id&#96;: the research leads — catalogue events no source in the corpus discusses |
| <code>histmersion events &#91;--q &lt;value&gt;&#93; &#91;--tag &lt;value&gt;&#93; &#91;--place &lt;value&gt;&#93; &#91;--from &lt;value&gt;&#93; &#91;--to &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--offset &lt;value&gt;&#93; &#91;--title &lt;value&gt;&#93; &#91;--text &lt;value&gt;&#93; &#91;--kind &lt;value&gt;&#93; &#91;--historicity &lt;value&gt;&#93; &#91;--placeId &lt;value&gt;&#93; &#91;--tier &lt;value&gt;&#93; &#91;--context &lt;value&gt;&#93; &#91;--area &lt;value&gt;&#93; &#91;--author &lt;value&gt;&#93; &#91;--topic &lt;value&gt;&#93; &#91;--status &lt;value&gt;&#93; &#91;--yearFrom &lt;value&gt;&#93; &#91;--yearTo &lt;value&gt;&#93; &#91;--minLon &lt;value&gt;&#93; &#91;--minLat &lt;value&gt;&#93; &#91;--maxLon &lt;value&gt;&#93; &#91;--maxLat &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93;</code> | <code>catalogue.read</code> | list the events (CIDOC-CRM records with four-point time-spans), filtered by text, kind, place, period, source set, tier, area |
| <code>histmersion events candidates &#91;--body &lt;json&gt;&#93;</code> | <code>catalogue.write</code> | compute the candidate sources of events (job events-candidates): those never checked, or all, through the event source filter |
| <code>histmersion events catalogues</code> | <code>catalogue.read</code> | the installed and configured event catalogues and every catalogue with stored records, with licence, citation, record count, whether it is configured and plugin standing |
| <code>histmersion events corrections &#91;--event &lt;value&gt;&#93; &#91;--status &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--offset &lt;value&gt;&#93;</code> | <code>catalogue.read</code> | the corrections made by hand over catalogue-imported events (active by default; status: active&#124;agreed&#124;conflict) |
| <code>histmersion events delete &lt;id&gt;</code> | <code>catalogue.write</code> | delete one event (404 when it is not there) |
| <code>histmersion events geo &#91;--q &lt;value&gt;&#93; &#91;--tag &lt;value&gt;&#93; &#91;--place &lt;value&gt;&#93; &#91;--from &lt;value&gt;&#93; &#91;--to &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--offset &lt;value&gt;&#93; &#91;--title &lt;value&gt;&#93; &#91;--text &lt;value&gt;&#93; &#91;--kind &lt;value&gt;&#93; &#91;--historicity &lt;value&gt;&#93; &#91;--placeId &lt;value&gt;&#93; &#91;--tier &lt;value&gt;&#93; &#91;--context &lt;value&gt;&#93; &#91;--area &lt;value&gt;&#93; &#91;--author &lt;value&gt;&#93; &#91;--topic &lt;value&gt;&#93; &#91;--status &lt;value&gt;&#93; &#91;--yearFrom &lt;value&gt;&#93; &#91;--yearTo &lt;value&gt;&#93; &#91;--minLon &lt;value&gt;&#93; &#91;--minLat &lt;value&gt;&#93; &#91;--maxLon &lt;value&gt;&#93; &#91;--maxLat &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93;</code> | <code>catalogue.read</code> | the events as map anchors (lat/lon, outline for regional ones), same filters as the list |
| <code>histmersion events import &#91;--body &lt;json&gt;&#93;</code> | <code>catalogue.write</code> | import one event catalogue (a stoppable job, kind events-import): read its parts, keep what passes the years and thresholds, create or match events, keep the corrections made by hand over its records |
| <code>histmersion events leads &#91;--q &lt;value&gt;&#93; &#91;--tag &lt;value&gt;&#93; &#91;--place &lt;value&gt;&#93; &#91;--from &lt;value&gt;&#93; &#91;--to &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--offset &lt;value&gt;&#93; &#91;--title &lt;value&gt;&#93; &#91;--text &lt;value&gt;&#93; &#91;--kind &lt;value&gt;&#93; &#91;--historicity &lt;value&gt;&#93; &#91;--placeId &lt;value&gt;&#93; &#91;--tier &lt;value&gt;&#93; &#91;--context &lt;value&gt;&#93; &#91;--area &lt;value&gt;&#93; &#91;--author &lt;value&gt;&#93; &#91;--topic &lt;value&gt;&#93; &#91;--status &lt;value&gt;&#93; &#91;--yearFrom &lt;value&gt;&#93; &#91;--yearTo &lt;value&gt;&#93; &#91;--minLon &lt;value&gt;&#93; &#91;--minLat &lt;value&gt;&#93; &#91;--maxLon &lt;value&gt;&#93; &#91;--maxLat &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93;</code> | <code>catalogue.read</code> | the research leads: catalogue-tier events no source in the corpus attests, with suggested actions |
| <code>histmersion events links &lt;id&gt;</code> | <code>catalogue.read</code> | the sources that may discuss this event: findings near it in time and space, passages of their text naming it — scored and proposed, unconfirmed |
| <code>histmersion events links apply &lt;id&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>catalogue.write</code> | apply the link decisions for one event: optionally recompute its candidates, confirm some (attesting their first passage) and reject others |
| <code>histmersion events patch &lt;id&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>catalogue.write</code> | change the given fields of one event (404 when it is not there): its own geometry as GeoJSON or a point as lat/lon, scale local&#124;regional&#124;auto (auto forgets the stated scale), wikidata "" clears the item; an imported event's differing fields are kept as corrections |
| <code>histmersion events put &lt;id&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>catalogue.write</code> | create or replace one event (label, kind, four-point time-span, and optionally place, parent, description, citekey, scale, geometry, datings, edges, participants); an imported event's differing fields are kept as corrections |
| <code>histmersion events rederive &#91;--body &lt;json&gt;&#93;</code> | <code>catalogue.write</code> | re-derive the stored catalogue events' dating from their stored records (job events-rederive; nothing is downloaded) |
| <code>histmersion events rename &lt;id&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>catalogue.write</code> | give an event a new id; the old one stays an alias and every reference is rewritten |
| <code>histmersion events show &lt;id&gt;</code> | <code>catalogue.read</code> | one event: its record, geometry, hierarchy, datings, edges, participants, catalogue refs, attesting sources, findings near it, leads and corrections |
| <code>histmersion export &lt;dir&gt; &#91;--only &lt;value&gt;&#93; &#91;--json&#93; &#91;--meta-dir &lt;directory&gt;&#93; &#91;--no-meta&#93;</code> | <code>settings.read</code> | every note file of the Markdown mirror with its owner and record, and the files of known old names a full export removes; only restricts the files and prunes nothing |
| <code>histmersion facets --field &lt;value&gt; &#91;--prefix &lt;value&gt;&#93; &#91;--q &lt;value&gt;&#93; &#91;--tag &lt;value&gt;&#93; &#91;--author &lt;value&gt;&#93; &#91;--place &lt;value&gt;&#93; &#91;--topic &lt;value&gt;&#93; &#91;--status &lt;value&gt;&#93; &#91;--yearFrom &lt;value&gt;&#93; &#91;--yearTo &lt;value&gt;&#93; &#91;--from &lt;value&gt;&#93; &#91;--to &lt;value&gt;&#93; &#91;--minLon &lt;value&gt;&#93; &#91;--minLat &lt;value&gt;&#93; &#91;--maxLon &lt;value&gt;&#93; &#91;--maxLat &lt;value&gt;&#93; &#91;--sort &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--offset &lt;value&gt;&#93; &#91;--title &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93;</code> | <code>library.read</code> | the values of one field, with how many of the filter's sources each leaves |
| <code>histmersion fix source format &lt;citekey&gt;</code> | <code>library.write</code> | apply wording-safe formatting repairs to a source's summary and notes |
| <code>histmersion followups &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | the papers citing one, with intents and a proposed edge kind |
| <code>histmersion geo when &#91;--q &lt;value&gt;&#93; &#91;--tag &lt;value&gt;&#93; &#91;--author &lt;value&gt;&#93; &#91;--place &lt;value&gt;&#93; &#91;--topic &lt;value&gt;&#93; &#91;--status &lt;value&gt;&#93; &#91;--yearFrom &lt;value&gt;&#93; &#91;--yearTo &lt;value&gt;&#93; &#91;--from &lt;value&gt;&#93; &#91;--to &lt;value&gt;&#93; &#91;--minLon &lt;value&gt;&#93; &#91;--minLat &lt;value&gt;&#93; &#91;--maxLon &lt;value&gt;&#93; &#91;--maxLat &lt;value&gt;&#93; &#91;--sort &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--offset &lt;value&gt;&#93; &#91;--title &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93; &#91;--region &lt;value&gt;&#93;</code> | <code>library.read</code> | a page of the findings a filter selects, earliest first, with the total |
| <code>histmersion get &lt;citekey&gt; &#91;--fullText &lt;value&gt;&#93; &#91;--section &lt;value&gt;&#93; &#91;--heading &lt;value&gt;&#93; &#91;--offset &lt;value&gt;&#93; &#91;--chars &lt;value&gt;&#93;</code> | <code>library.read</code> | one source as Markdown: its record, one section, or a slice of its body |
| <code>histmersion goals area &#91;--slug &lt;value&gt;&#93; &#91;--title &lt;value&gt;&#93; &#91;--plan &lt;value&gt;&#93; &#91;--seed &lt;value&gt;&#93; &#91;--watch &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | a new research area in one operation: the goal (created, never replaced), and as asked its plan-goal run, its seeding manager seed:&lt;goal&gt; with the item proposing its articles, and its watcher watch:&lt;goal&gt; with these settings and an item per sweep; all of it or none of it |
| <code>histmersion goals delete &lt;slug&gt;</code> | <code>research.write</code> | delete a research goal; its links and old slugs go with it, its sub-goals stay |
| <code>histmersion goals get &lt;slug&gt;</code> | <code>research.read</code> | one research goal with its sub-goals, its links (sources, articles, queries, queue items) with what each names, its run cap and its approved plan |
| <code>histmersion goals link &lt;slug&gt; &#91;--kind &lt;value&gt;&#93; &#91;--ref &lt;value&gt;&#93; &#91;--note &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | link a research goal to what it is about: a source (citekey), an article (slug), a literature search query (what the goal's acquisition sweep searches for) or a queue item (id); a link already there keeps its note unless a new one is given |
| <code>histmersion goals list &#91;--status &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--offset &lt;value&gt;&#93;</code> | <code>research.read</code> | the research goals, the project's research programs and topics, by slug: of one status (planned&#124;seeding&#124;compiled&#124;reviewed&#124;done) when given, a page at a time |
| <code>histmersion goals put &lt;slug&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | create or replace a research goal: slug (kebab-case id), title, status (planned&#124;seeding&#124;compiled&#124;reviewed&#124;done), notes (progress), tags, regions, period, parent |
| <code>histmersion goals rename &lt;slug&gt; &#91;--to &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | give a goal a new slug — sub-goals, links and schedules follow; the old slug stays an alias: every read and write that names it goes to the goal under its new slug |
| <code>histmersion goals schedule &lt;slug&gt; &lt;sweep&gt; &#91;--cron &lt;value&gt;&#93; &#91;--enabled &lt;value&gt;&#93; &#91;--budget-usd &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | set a goal's acquisition or currency schedule: a sweep of its watcher watch:&lt;goal&gt;, created paused, its one cron (UTC, checked against the least interval) shared by both sweeps; enabled false takes the sweep out |
| <code>histmersion goals schedules &#91;--goal &lt;value&gt;&#93;</code> | <code>research.read</code> | the goals' schedules, every goal's or one goal's: the acquisition and currency sweeps of its watcher watch:&lt;goal&gt;, with their cron, next firing and last run, and any schedule not yet converted |
| <code>histmersion goals show &lt;slug&gt;</code> | <code>research.read</code> | one research goal's record; an old slug answers as the goal it was renamed to |
| <code>histmersion goals unlink &lt;slug&gt; --kind &lt;value&gt; --ref &lt;value&gt;</code> | <code>research.write</code> | remove one link of a research goal |
| <code>histmersion goals unschedule &lt;slug&gt; &lt;sweep&gt;</code> | <code>research.write</code> | remove a goal's acquisition or currency schedule; its open item is cancelled |
| <code>histmersion goals update &lt;slug&gt; &#91;--title &lt;value&gt;&#93; &#91;--status &lt;value&gt;&#93; &#91;--notes &lt;value&gt;&#93; &#91;--budget-usd &lt;value&gt;&#93; &#91;--from &lt;value&gt;&#93; &#91;--to &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | update specific fields of a goal without replacing the whole row; a period bound given alone replaces that bound, a run cap of 0 or less clears it |
| <code>histmersion graph &lt;citekey&gt; &#91;--depth &lt;value&gt;&#93;</code> | <code>library.read</code> | the sources around one, as nodes and links, to a depth |
| <code>histmersion health</code> | <code>instance.read</code> | whether the server and its database answer, and the schema version |
| <code>histmersion histogram &#91;--by &lt;value&gt;&#93; &#91;--unit &lt;value&gt;&#93; &#91;--q &lt;value&gt;&#93; &#91;--tag &lt;value&gt;&#93; &#91;--author &lt;value&gt;&#93; &#91;--place &lt;value&gt;&#93; &#91;--topic &lt;value&gt;&#93; &#91;--status &lt;value&gt;&#93; &#91;--yearFrom &lt;value&gt;&#93; &#91;--yearTo &lt;value&gt;&#93; &#91;--from &lt;value&gt;&#93; &#91;--to &lt;value&gt;&#93; &#91;--minLon &lt;value&gt;&#93; &#91;--minLat &lt;value&gt;&#93; &#91;--maxLon &lt;value&gt;&#93; &#91;--maxLat &lt;value&gt;&#93; &#91;--sort &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--offset &lt;value&gt;&#93; &#91;--title &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93; &#91;--depth &lt;value&gt;&#93; &#91;--asOf &lt;value&gt;&#93; &#91;--samples &lt;value&gt;&#93; &#91;--size &lt;value&gt;&#93;</code> | <code>library.read</code> | how many of the filter's sources or findings each time bucket of a window holds |
| <code>histmersion import &lt;file-or-dir&gt; &#91;--force&#93; &#91;--json&#93;</code> | <code>library.write</code> | write a source from its Markdown note: the YAML front matter, the notes after it and the links in it; skipped when the stored source changed after mtime, unless force |
| <code>histmersion ingest &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | ingest a work by DOI, arXiv id or citekey: its metadata, a legal copy queued for OCR, edges, assessment |
| <code>histmersion ingest file &lt;file&gt; &#91;--citekey &lt;value&gt;&#93; &#91;--filename &lt;value&gt;&#93; &#91;--quality&#93; &#91;--force&#93; &#91;--acquireItem &lt;value&gt;&#93; &#91;--title &lt;value&gt;&#93; &#91;--author &lt;value&gt;&#93; &#91;--year &lt;value&gt;&#93; &#91;--doi &lt;value&gt;&#93; &#91;--provenance &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;file&gt;&#93;</code> | <code>library.write</code> | store a local PDF or EPUB as a source's original and queue its OCR; title, author, year, doi and provenance describe the source it becomes |
| <code>histmersion init &#91;--fetch &lt;value&gt;&#93;</code> | <code>catalogue.write</code> | import the bundled gazetteer and period presets, optionally also fetching the network sources |
| <code>histmersion jobs &#91;--kind &lt;value&gt;&#93; &#91;--status &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--before &lt;value&gt;&#93; &#91;--since &lt;value&gt;&#93; &#91;--until &lt;value&gt;&#93; &#91;--subject &lt;value&gt;&#93;</code> | <code>settings.read</code> | the background jobs, newest first, by kind, status, time and subject, a page at a time |
| <code>histmersion jobs cancel &lt;id&gt;</code> | <code>settings.write</code> | cancel a stoppable background job |
| <code>histmersion jobs pause &lt;id&gt;</code> | <code>settings.write</code> | request a cooperative pause of a stoppable background job |
| <code>histmersion jobs resume &lt;id&gt;</code> | <code>settings.write</code> | resume a background job paused by this server |
| <code>histmersion jobs show &lt;id&gt;</code> | <code>settings.read</code> | one background job: its kind, status, progress and problems |
| <code>histmersion library audit &lt;name&gt;</code> | <code>library.read</code> | audit linked Calibre records against collection metadata |
| <code>histmersion library gaps &lt;name&gt; &#91;--limit &lt;value&gt;&#93;</code> | <code>library.read</code> | sources with originals that are not linked to Calibre |
| <code>histmersion library import &lt;name&gt; &#91;--convert&#93; &#91;--id &lt;value&gt;&#93; &#91;--citekey &lt;value&gt;&#93; &#91;--format &lt;value&gt;&#93; &#91;--acquire-item &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | import collection metadata and optionally queue its original for OCR, closing acquireItem when it is stored |
| <code>histmersion library info &lt;name&gt;</code> | <code>library.read</code> | one source collection and its capabilities |
| <code>histmersion library link &lt;name&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | link a source to an existing Calibre entry |
| <code>histmersion library list</code> | <code>library.read</code> | the registered source collections and their reachability |
| <code>histmersion library push &lt;name&gt; &#91;--replace&#93; &#91;--citekey &lt;value&gt;&#93; &#91;--file &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | push a source's stored original and metadata to Calibre; the CLI's own collection pushes a local file instead |
| <code>histmersion library search &lt;name&gt; &#91;--q &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--unlinked &lt;value&gt;&#93;</code> | <code>library.read</code> | search a collection, optionally excluding linked entries |
| <code>histmersion library set &lt;name&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | set explicit Calibre metadata fields |
| <code>histmersion library sync &lt;name&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | preview or push unlinked stored originals to Calibre |
| <code>histmersion library update &lt;name&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | update one linked Calibre entry from the source record |
| <code>histmersion library update-all &lt;name&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | preview or apply metadata updates for linked Calibre entries |
| <code>histmersion lint &#91;--rule &lt;value&gt;&#93;</code> | <code>settings.read</code> | health-check the corpus: every owner's lint rules, or the named ones, each with its true count and the first items |
| <code>histmersion lint fix &#91;--rule &lt;value&gt;&#93;</code> | <code>lint.fix</code> | apply the repairs that are safe without a person: the ones every call runs, and those of the named rules; remaining &gt; 0 means call again |
| <code>histmersion lint source &lt;citekey&gt;</code> | <code>library.read</code> | formatting problems in a source's summary and notes |
| <code>histmersion lint text &#91;--body &lt;json&gt;&#93;</code> | <code>research.read</code> | check unsaved Markdown as an article's body, a summary or a source's notes; fix returns the repaired text |
| <code>histmersion log &#91;--trace &lt;value&gt;&#93; &#91;--label &lt;value&gt;&#93; &#91;--job &lt;value&gt;&#93; &#91;--run &lt;value&gt;&#93; &#91;--source &lt;value&gt;&#93; &#91;--problem &lt;value&gt;&#93; &#91;--kind &lt;value&gt;&#93; &#91;--since &lt;value&gt;&#93; &#91;--until &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--before &lt;value&gt;&#93; &#91;--from &lt;value&gt;&#93;</code> | <code>settings.read</code> | the structured log, newest first: requests, provider calls, problems and database writes |
| <code>histmersion log problem &lt;id&gt;</code> | <code>settings.read</code> | every step of the trace a problem was raised in, oldest first |
| <code>histmersion maintenance status</code> | <code>settings.read</code> | inspect the current exclusive maintenance operation |
| <code>histmersion maintenance vacuum &#91;--analyze&#93; &#91;--table &lt;value&gt;&#93; &#91;--json&#93; &#91;--no-wait&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>settings.write</code> | vacuum registered database tables in a background job |
| <code>histmersion media covers &#91;--apply&#93; &#91;--dry-run&#93; &#91;--follow&#93; &#91;--refresh&#93; &#91;--covers&#93; &#91;--illustrations&#93; &#91;--calibre&#93; &#91;--open-library&#93; &#91;--dry-run &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--citekey &lt;value&gt;&#93; &#91;--refresh &lt;value&gt;&#93; &#91;--covers &lt;value&gt;&#93; &#91;--illustrations &lt;value&gt;&#93; &#91;--isbn &lt;value&gt;&#93; &#91;--calibre &lt;value&gt;&#93; &#91;--open-library &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>media.write</code> | preview source covers and illustrations or apply one source; bulk applies require a job |
| <code>histmersion media covers-job &#91;--body &lt;json&gt;&#93;</code> | <code>media.write</code> | start a source covers and illustrations job |
| <code>histmersion media facets</code> | <code>media.read</code> | count stored picture providers and licenses |
| <code>histmersion media fill-licences &#91;--apply &lt;value&gt;&#93;</code> | <code>media.write</code> | fill blank source figure licences from nonblank source rights; preview unless apply is true |
| <code>histmersion media geo &#91;--kind &lt;value&gt;&#93; &#91;--provider &lt;value&gt;&#93; &#91;--license &lt;value&gt;&#93; &#91;--from &lt;value&gt;&#93; &#91;--to &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93;</code> | <code>media.read</code> | read located pictures in a signed-year window |
| <code>histmersion media import &lt;provider&gt; &#91;--apply&#93; &#91;--dry-run&#93; &#91;--follow&#93; &#91;--refresh&#93; &#91;--limit &lt;value&gt;&#93; &#91;--place &lt;value&gt;&#93; &#91;--event &lt;value&gt;&#93; &#91;--refresh &lt;value&gt;&#93; &#91;--dry-run &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>media.write</code> | preview an import or apply one place or event; bulk applies require a job |
| <code>histmersion media import-job &#91;--body &lt;json&gt;&#93;</code> | <code>media.write</code> | start a media import job; dry runs answer synchronously through media&#95;import |
| <code>histmersion media list &#91;--provider &lt;value&gt;&#93; &#91;--license &lt;value&gt;&#93; &#91;--place &lt;value&gt;&#93; &#91;--event &lt;value&gt;&#93; &#91;--q &lt;value&gt;&#93; &#91;--title &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--offset &lt;value&gt;&#93;</code> | <code>media.read</code> | list stored pictures in retrieval order |
| <code>histmersion media providers</code> | <code>media.read</code> | list registered media collections and their host licence policies, and every collection with stored checks whose plugin is not installed |
| <code>histmersion media show &lt;uid&gt;</code> | <code>media.read</code> | read one stored picture and its display targets |
| <code>histmersion merge apply &lt;bundle&gt; &#91;--plan &lt;value&gt;&#93; &#91;--resolutions &lt;value&gt;&#93; &#91;--resolve &lt;value&gt;&#93; &#91;--editions &lt;value&gt;&#93; &#91;--json&#93; &#91;--yes&#93; &#91;--no-wait&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>settings.write</code> | apply the expected merge plan after a backup; refuse stale plans or unresolved questions; one apply runs at a time |
| <code>histmersion merge apply-status &lt;job&gt;</code> | <code>settings.read</code> | follow a merge apply job, including interruption and failure |
| <code>histmersion merge import &lt;bundle&gt; &#91;--dryRun&#93; &#91;--resolutions &lt;value&gt;&#93; &#91;--resolve &lt;value&gt;&#93; &#91;--editions &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>settings.write</code> | import a kept bundle or a base64 archive; dryRun leaves owner rows, originals and history unchanged |
| <code>histmersion merge ledger &#91;--uid &lt;value&gt;&#93; &#91;--merge &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93;</code> | <code>settings.read</code> | read the merge ledger by UID, source key or merge |
| <code>histmersion merge list &#91;--limit &lt;value&gt;&#93;</code> | <code>settings.read</code> | list merge history, newest first |
| <code>histmersion merge plan &lt;bundle&gt; &#91;--all&#93; &#91;--resolutions &lt;value&gt;&#93; &#91;--resolve &lt;value&gt;&#93; &#91;--editions &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>settings.read</code> | plan a kept bundle without writing |
| <code>histmersion merge resolutions &#91;--body &lt;text&gt;&#93;</code> | <code>settings.read</code> | parse a YAML resolution file |
| <code>histmersion merge session &lt;bundle&gt;</code> | <code>settings.read</code> | read a bundle's saved resolutions |
| <code>histmersion merge session put &lt;bundle&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>settings.write</code> | save resolutions if the session revision still matches |
| <code>histmersion merge show &lt;id&gt;</code> | <code>settings.read</code> | show a merge by unique id prefix |
| <code>histmersion mirror note &lt;name&gt; &lt;record&gt;</code> | <code>settings.read</code> | one mirror file's Markdown note, rendered by the record's owner |
| <code>histmersion neighbors &lt;citekey&gt; &#91;--kind &lt;value&gt;&#93;</code> | <code>library.read</code> | the sources, articles and names a source cites or is cited by |
| <code>histmersion notes add &#91;--body &lt;json&gt;&#93;</code> | <code>personal.write</code> | write a note on an item or a place on the map |
| <code>histmersion notes edit &lt;id&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>personal.write</code> | replace a note's text; refused if it changed since ifUpdatedAt |
| <code>histmersion notes list &#91;--kind &lt;value&gt;&#93; &#91;--id &lt;value&gt;&#93; &#91;--q &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93;</code> | <code>personal.read</code> | the person's notes, the latest edited first |
| <code>histmersion notes rm &lt;id&gt;</code> | <code>personal.write</code> | remove a note; it is answered as it was |
| <code>histmersion notes show &lt;id&gt;</code> | <code>personal.read</code> | one of the person's notes |
| <code>histmersion passages &lt;citekey&gt; --q &lt;value&gt; &#91;--regex &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--context &lt;value&gt;&#93;</code> | <code>library.read</code> | find text inside one source's body: the passages around each match |
| <code>histmersion patch &lt;citekey&gt; &#91;--strict &lt;value&gt;&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | change only the named parts of a source |
| <code>histmersion periods fetch --source &lt;value&gt; &#91;--collection &lt;value&gt;&#93;</code> | <code>catalogue.write</code> | download PeriodO and import collections, each under one node; re-runnable and idempotent |
| <code>histmersion periods import &#91;--collection &lt;value&gt;&#93; &#91;--dataset &lt;value&gt;&#93; &#91;--body &lt;text&gt;&#93;</code> | <code>catalogue.write</code> | upsert a PeriodO dataset of your own (a dump or a subset); its periods are this collection's |
| <code>histmersion periods search &#91;--q &lt;value&gt;&#93; &#91;--region &lt;value&gt;&#93; &#91;--from &lt;value&gt;&#93; &#91;--to &lt;value&gt;&#93;</code> | <code>catalogue.read</code> | named periods (PeriodO definitions), searched by label, region or time span |
| <code>histmersion periods seed &#91;--replace &lt;value&gt;&#93;</code> | <code>catalogue.write</code> | import the period presets bundled with the server (a curated PeriodO subset); idempotent |
| <code>histmersion periods show &lt;id&gt;</code> | <code>catalogue.read</code> | one period: its span, authority, what it is part of and its divisions |
| <code>histmersion places add &#91;--body &lt;json&gt;&#93;</code> | <code>catalogue.write</code> | add a point place of this collection's own (never touched by a re-seed); --source says where the point comes from |
| <code>histmersion places build-hierarchy</code> | <code>catalogue.write</code> | compute parent-child edges from spatial containment, as a job (kind places-hierarchy) |
| <code>histmersion places children &lt;id&gt; &#91;--asOf &lt;value&gt;&#93;</code> | <code>catalogue.read</code> | the places directly under one place in the hierarchy |
| <code>histmersion places fetch --source &lt;value&gt; &#91;--dryRun &lt;value&gt;&#93;</code> | <code>catalogue.write</code> | download an external gazetteer source's extract and load it (job kind places-fetch); with dryRun, report what it would load and keep nothing |
| <code>histmersion places footprints &lt;id&gt; &#91;--asOf &lt;value&gt;&#93;</code> | <code>catalogue.read</code> | the dated footprints (Pleiades locations) of one place |
| <code>histmersion places geo &#91;--kind &lt;value&gt;&#93; &#91;--asOf &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--from &lt;value&gt;&#93; &#91;--to &lt;value&gt;&#93; &#91;--pick &lt;value&gt;&#93;</code> | <code>catalogue.read</code> | the gazetteer as GeoJSON features, optionally clipped to a time window |
| <code>histmersion places import &#91;--kind &lt;value&gt;&#93; &#91;--batch &lt;value&gt;&#93; &#91;--dataset &lt;value&gt;&#93; &#91;--body &lt;text&gt;&#93;</code> | <code>catalogue.write</code> | upsert a Linked Places / GeoJSON document into the gazetteer |
| <code>histmersion places links &lt;id&gt;</code> | <code>catalogue.read</code> | the external links (Wikidata, Pleiades, …) of one place |
| <code>histmersion places load --source &lt;value&gt; &#91;--apply &lt;value&gt;&#93;</code> | <code>catalogue.write</code> | load one external gazetteer source (geonames, wikidata, tgn, lpf) as a job; a dry run unless apply is set |
| <code>histmersion places merge &lt;id&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>catalogue.write</code> | merge a place into the one it is the same as — findings, links, children and references move; its id resolves there, and no re-seed brings it back |
| <code>histmersion places name add &lt;id&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>catalogue.write</code> | give a place a further name added by hand (kept by every re-seed); an imported name becomes hand-added, not removed |
| <code>histmersion places name rm &lt;id&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>catalogue.write</code> | remove a name added by hand (a name the seed or an import gives is refused) |
| <code>histmersion places names &#91;--place &lt;value&gt;&#93;</code> | <code>catalogue.read</code> | the names added by hand to the gazetteer, all of them or one place's |
| <code>histmersion places overrides &#91;--place &lt;value&gt;&#93;</code> | <code>catalogue.read</code> | the kind, period or point set by hand over the gazetteer, all of them or one place's |
| <code>histmersion places rebuild</code> | <code>catalogue.write</code> | re-materialise which findings fall in which places |
| <code>histmersion places rename &lt;id&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>catalogue.write</code> | give a place a new id; the old one stays an alias and every reference is rewritten |
| <code>histmersion places rm &lt;id&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>catalogue.write</code> | remove a place nothing refers to (refused while an event, attestation, child, hand-added name or a finding with no other place does); no re-seed brings it back |
| <code>histmersion places search &#91;--q &lt;value&gt;&#93; &#91;--asOf &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93;</code> | <code>catalogue.read</code> | search the gazetteer by label or name, optionally read at a year (asOf) |
| <code>histmersion places set &lt;id&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>catalogue.write</code> | set what a place IS over what its source says — kind, period and/or point; kept by every re-seed, its findings matched again |
| <code>histmersion places show &lt;id&gt; &#91;--asOf &lt;value&gt;&#93; &#91;--counts &lt;value&gt;&#93;</code> | <code>catalogue.read</code> | one place: its record, hierarchy, footprints, links and what the corpus holds for it |
| <code>histmersion places site-types &#91;--body &lt;json&gt;&#93;</code> | <code>catalogue.write</code> | refine the type (settlement, fortification, burial…) of the Wikidata sites on the map from their items |
| <code>histmersion places sources</code> | <code>catalogue.read</code> | the external gazetteer sources: the pinned extracts, the drop folder, what was imported |
| <code>histmersion places tree &lt;id&gt; &#91;--asOf &lt;value&gt;&#93; &#91;--depth &lt;value&gt;&#93;</code> | <code>catalogue.read</code> | one place and its descendants as an indented tree, up to depth levels |
| <code>histmersion plugins</code> | <code>settings.read</code> | the plugins, the kinds they registered in this generation and the plugin set linked in |
| <code>histmersion put &lt;citekey&gt; &#91;--strict &lt;value&gt;&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | create a source, or replace the whole of one, under a citekey |
| <code>histmersion query &#91;&lt;sql&gt;&#93; &#91;--file &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>library.read</code> | the rows one read-only SQL statement answers |
| <code>histmersion queue add &lt;list&gt; &#91;--text &lt;value&gt;&#93; &#91;--topic &lt;value&gt;&#93; &#91;--status &lt;value&gt;&#93; &#91;--reason &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93; &#91;--job &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | add an item to the tasks or log list (the acquisition list is acquire&#95;add) under an optional topic; a log item given no topic joins today's entry (the UTC date); an item no caller names is the person's |
| <code>histmersion queue done &lt;id&gt; &#91;--status &lt;value&gt;&#93; &#91;--text &lt;value&gt;&#93; &#91;--topic &lt;value&gt;&#93; &#91;--reason &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93; &#91;--closed-by &lt;value&gt;&#93; &#91;--actor &lt;value&gt;&#93; &#91;--json&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>research.write</code> | change an item of any list: status (open&#124;done&#124;note; done keeps the first completion time), text, topic, reason, goal (an empty one clears it), closedBy (the run that closed it), actor (person&#124;agents) |
| <code>histmersion queue list &lt;list&gt; &#91;--all &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93; &#91;--job &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--before &lt;value&gt;&#93;</code> | <code>research.read</code> | a bookkeeping list (tasks or log; the acquisition list is acquire&#95;list): its open items, or every item with all=true; with goal, the items serving that research goal (its own or linked from it); with job, the items that agent run or background job wrote or ticked off; each item with its goals. The log is paged, and the tasks list too when limit or before is given: its newest entries, older ones with before set to the answer's older |
| <code>histmersion queue rm &lt;id&gt;</code> | <code>research.write</code> | remove an item of any list; the answer is the item as it was |
| <code>histmersion reading &#91;--kind &lt;value&gt;&#93; &#91;--show &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93;</code> | <code>personal.read</code> | what the person has read or opened, the latest first |
| <code>histmersion reading opened &#91;--body &lt;json&gt;&#93;</code> | <code>personal.write</code> | record that a source or an article was opened |
| <code>histmersion reading set &#91;--body &lt;json&gt;&#93;</code> | <code>personal.write</code> | mark a source or an article read or unread |
| <code>histmersion reading unread &#91;--kind &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--offset &lt;value&gt;&#93;</code> | <code>personal.read</code> | the sources or articles the person has not read, by title |
| <code>histmersion refs &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | the reference list a paper deposited, resolved against the corpus |
| <code>histmersion reindex &#91;--after &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93;</code> | <code>settings.write</code> | rebuild a bounded, resumable slice of source search chunks |
| <code>histmersion rename &lt;citekey&gt; &#91;--body &lt;json&gt;&#93;</code> | <code>library.write</code> | give a source a new citekey; the old one stays its alias |
| <code>histmersion reocr &lt;citekey&gt; &#91;--quality&#93; &#91;--json&#93;</code> | <code>library.write</code> | queue OCR of a stored original; quality runs the slow, accurate OCR |
| <code>histmersion restore &lt;file&gt; &#91;--force&#93; &#91;--json&#93; &#91;--yes&#93; &#91;--body &lt;json&gt;&#93;</code> | <code>settings.write</code> | restore a confined database backup after draining workers |
| <code>histmersion schema</code> | <code>library.read</code> | the tables and views a query may read, with their columns |
| <code>histmersion search &#91;--q &lt;value&gt;&#93; &#91;--tag &lt;value&gt;&#93; &#91;--author &lt;value&gt;&#93; &#91;--place &lt;value&gt;&#93; &#91;--topic &lt;value&gt;&#93; &#91;--status &lt;value&gt;&#93; &#91;--yearFrom &lt;value&gt;&#93; &#91;--yearTo &lt;value&gt;&#93; &#91;--from &lt;value&gt;&#93; &#91;--to &lt;value&gt;&#93; &#91;--minLon &lt;value&gt;&#93; &#91;--minLat &lt;value&gt;&#93; &#91;--maxLon &lt;value&gt;&#93; &#91;--maxLat &lt;value&gt;&#93; &#91;--sort &lt;value&gt;&#93; &#91;--limit &lt;value&gt;&#93; &#91;--offset &lt;value&gt;&#93; &#91;--title &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93; &#91;--verbose &lt;value&gt;&#93;</code> | <code>library.read</code> | the sources a filter selects, with the findings that matched and why |
| <code>histmersion seed &#91;&lt;dir&gt;&#93; &#91;--force&#93; &#91;--json&#93;</code> | <code>library.write</code> | import every source note of a folder inside the server's corpus folder (the whole corpus when dir is absent), with the figures beside each note; a note older than its stored source is skipped unless force |
| <code>histmersion session</code> | <code>instance.read</code> | who the request acts as and which permissions it holds |
| <code>histmersion source &lt;citekey&gt; &#91;--body &lt;value&gt;&#93;</code> | <code>library.read</code> | one source with its findings, by citekey or a former citekey |
| <code>histmersion source aliases</code> | <code>library.read</code> | the former citekeys and the sources they name now |
| <code>histmersion state &#91;--who &lt;value&gt;&#93; &#91;--goal &lt;value&gt;&#93; &#91;--kind &lt;value&gt;&#93;</code> | <code>library.read</code> | The research state: every open item and who acts next. Waiting for the owner, grouped by what to do (decide, download in the browser, borrow, buy or borrow, add an identifier, look at a stuck provider, resume a paused run, do a task); what the agents will handle, grouped by when (now, today, later). Filters: who (owner &#124; agents), goal (a goal's slug), kind (decision &#124; acquisition &#124; task &#124; run) |
| <code>histmersion ui config</code> | <code>instance.read</code> | what the web page is drawn with: tiles, limits, delays, the time range, the map |
| <code>histmersion version</code> | <code>instance.read</code> | the server's name and version |

Global options: `--server <url>`, `--json`, `--help`; automated caller options: `--by-plugin`, `--by-workflow`, `--by-agent`, `--by-provider`, `--by-model`.

| command | query argument | required | description |
| --- | --- | --- | --- |
| <code>acquire list</code> | <code>--all</code> | Optional |  |
| <code>acquire list</code> | <code>--before</code> | Optional | the items older than this one |
| <code>acquire list</code> | <code>--limit</code> | Optional | how many items a page holds |
| <code>activity</code> | <code>--before</code> | Optional | the next older page: the cursor the last page gave |
| <code>activity</code> | <code>--goal</code> | Optional | one research goal's slug: its runs, notes and decisions |
| <code>activity</code> | <code>--limit</code> | Optional | entries per page (default 30) |
| <code>activity</code> | <code>--show</code> | Optional | all (the default), running, agents, jobs, yours or problems |
| <code>activity</code> | <code>--since</code> | Optional | from: an ISO instant, a date, or 7d / 12h / 30m ago |
| <code>agent allowance reset</code> | <code>--target</code> | Required | provider:model or provider:&#42; |
| <code>agent approvals</code> | <code>--before</code> | Optional |  |
| <code>agent approvals</code> | <code>--decidedBy</code> | Optional |  |
| <code>agent approvals</code> | <code>--goal</code> | Optional |  |
| <code>agent approvals</code> | <code>--kind</code> | Optional |  |
| <code>agent approvals</code> | <code>--limit</code> | Optional |  |
| <code>agent approvals</code> | <code>--state</code> | Optional |  |
| <code>agent approvals</code> | <code>--subject</code> | Optional |  |
| <code>agent approvals</code> | <code>--upTo</code> | Optional |  |
| <code>agent compare</code> | <code>--id</code> | Optional |  |
| <code>agent doctor</code> | <code>--offline</code> | Optional | skip the providers' model listings |
| <code>agent manager events</code> | <code>--before</code> | Optional | only events older than this one |
| <code>agent manager events</code> | <code>--limit</code> | Optional | how many events to return |
| <code>agent manager hints</code> | <code>--all</code> | Optional | include retired and used hints |
| <code>agent manager items</code> | <code>--limit</code> | Optional | how many items to return |
| <code>agent manager items</code> | <code>--offset</code> | Optional | how many items to skip |
| <code>agent manager items</code> | <code>--status</code> | Optional | only items of this status |
| <code>agent manager pause</code> | <code>--runs</code> | Optional | pause its runs in flight as well |
| <code>agent runs</code> | <code>--before</code> | Optional |  |
| <code>agent runs</code> | <code>--goal</code> | Optional |  |
| <code>agent runs</code> | <code>--limit</code> | Optional |  |
| <code>agent runs</code> | <code>--manager</code> | Optional |  |
| <code>agent runs</code> | <code>--model</code> | Optional |  |
| <code>agent runs</code> | <code>--origin</code> | Optional |  |
| <code>agent runs</code> | <code>--pipeline</code> | Optional |  |
| <code>agent runs</code> | <code>--provider</code> | Optional |  |
| <code>agent runs</code> | <code>--since</code> | Optional |  |
| <code>agent runs</code> | <code>--status</code> | Optional |  |
| <code>agent runs</code> | <code>--subject</code> | Optional |  |
| <code>agent runs</code> | <code>--until</code> | Optional |  |
| <code>agent runs</code> | <code>--upTo</code> | Optional |  |
| <code>agent scheduler</code> | <code>--limit</code> | Optional | how many waiting items to show (50) |
| <code>agent stalls</code> | <code>--days</code> | Optional | days without progress that make a stall |
| <code>archive info</code> | <code>--id</code> | Required |  |
| <code>archive search</code> | <code>--q</code> | Required |  |
| <code>archive search</code> | <code>--rows</code> | Optional |  |
| <code>article get</code> | <code>--brief</code> | Optional | true leaves out the formatting check and the coverage |
| <code>article get</code> | <code>--parts</code> | Optional | body, summary, coverage, cited, backlinks: the Markdown's parts, comma-separated |
| <code>article list</code> | <code>--author</code> | Optional | A cited source's author, ANY of them |
| <code>article list</code> | <code>--from</code> | Optional | A cited source's deep-time start, signed year |
| <code>article list</code> | <code>--goal</code> | Optional | A cited source is linked to this goal |
| <code>article list</code> | <code>--kind</code> | Optional | concept&#124;myth&#124;culture&#124;region&#124;timeline&#124;… |
| <code>article list</code> | <code>--limit</code> | Optional | Articles per page, capped by configuration |
| <code>article list</code> | <code>--maxLat</code> | Optional | North latitude of a cited finding |
| <code>article list</code> | <code>--maxLon</code> | Optional | East longitude of a cited finding |
| <code>article list</code> | <code>--minLat</code> | Optional | South latitude of a cited finding |
| <code>article list</code> | <code>--minLon</code> | Optional | West longitude of a cited finding |
| <code>article list</code> | <code>--offset</code> | Optional | Skip this many articles |
| <code>article list</code> | <code>--place</code> | Optional | A cited source's place, ANY of them |
| <code>article list</code> | <code>--q</code> | Optional | The cited sources' full text, as search's q |
| <code>article list</code> | <code>--status</code> | Optional | A cited source's status, ANY of them |
| <code>article list</code> | <code>--tag</code> | Optional | A cited source carries ALL of them |
| <code>article list</code> | <code>--text</code> | Optional | Full text over the article's title, summary and body |
| <code>article list</code> | <code>--title</code> | Optional | The article's title, a substring |
| <code>article list</code> | <code>--to</code> | Optional | A cited source's deep-time end, signed year |
| <code>article list</code> | <code>--topic</code> | Optional | A cited source's topics, ALL of them |
| <code>article list</code> | <code>--yearFrom</code> | Optional | A cited source's earliest publication year |
| <code>article list</code> | <code>--yearTo</code> | Optional | A cited source's latest publication year |
| <code>article patch</code> | <code>--strict</code> | Optional |  |
| <code>article put</code> | <code>--strict</code> | Optional |  |
| <code>asset-links search</code> | <code>--asset</code> | Optional |  |
| <code>asset-links search</code> | <code>--citekey</code> | Optional |  |
| <code>asset-links search</code> | <code>--target&#95;id</code> | Optional |  |
| <code>asset-links search</code> | <code>--target&#95;type</code> | Optional |  |
| <code>attestations</code> | <code>--citekey</code> | Optional | only attestations of this source |
| <code>attestations</code> | <code>--limit</code> | Optional | how many attestations to return |
| <code>attestations</code> | <code>--offset</code> | Optional | how many attestations to skip |
| <code>attestations</code> | <code>--targetId</code> | Optional | only attestations of this target |
| <code>attestations</code> | <code>--targetType</code> | Optional | finding&#124;event&#124;event&#95;dating&#124;place&#124;edge |
| <code>basemap fetch</code> | <code>--bbox</code> | Optional |  |
| <code>basemap fetch</code> | <code>--dryRun</code> | Optional |  |
| <code>basemap fetch</code> | <code>--focus</code> | Optional |  |
| <code>basemap fetch</code> | <code>--keepAll</code> | Optional |  |
| <code>basemap fetch</code> | <code>--layer</code> | Optional |  |
| <code>basemap fetch</code> | <code>--maxZoom</code> | Optional |  |
| <code>basemap fetch</code> | <code>--terrainMaxZoom</code> | Optional |  |
| <code>basemap rm</code> | <code>--cache</code> | Optional |  |
| <code>basemap rm</code> | <code>--focus</code> | Optional |  |
| <code>basemap rm</code> | <code>--layer</code> | Optional |  |
| <code>bookmarks list</code> | <code>--kind</code> | Optional | only these: source, article, event, place, picture, goal, view, point, period |
| <code>bookmarks list</code> | <code>--limit</code> | Optional | how many (default 200, at most 1000) |
| <code>bookmarks list</code> | <code>--q</code> | Optional | words its name, its label or its text holds |
| <code>bundle export</code> | <code>--since</code> | Optional |  |
| <code>bundle import</code> | <code>--dryRun</code> | Optional |  |
| <code>bundle stage</code> | <code>--since</code> | Optional |  |
| <code>calibre gaps</code> | <code>--limit</code> | Optional |  |
| <code>calibre meta</code> | <code>--citekey</code> | Required |  |
| <code>candidates list</code> | <code>--goal</code> | Optional |  |
| <code>candidates list</code> | <code>--limit</code> | Optional |  |
| <code>candidates list</code> | <code>--offset</code> | Optional |  |
| <code>candidates list</code> | <code>--state</code> | Optional |  |
| <code>candidates watches</code> | <code>--goal</code> | Required |  |
| <code>config get</code> | <code>--prefix</code> | Optional |  |
| <code>contradictions</code> | <code>--citekey</code> | Optional |  |
| <code>contradictions</code> | <code>--since</code> | Optional |  |
| <code>discover meta</code> | <code>--id</code> | Required |  |
| <code>discover search</code> | <code>--limit</code> | Optional |  |
| <code>discover search</code> | <code>--notInDb</code> | Optional |  |
| <code>discover search</code> | <code>--q</code> | Required |  |
| <code>discover search</code> | <code>--since</code> | Optional |  |
| <code>discover search</code> | <code>--sort</code> | Optional |  |
| <code>discover wikirefs</code> | <code>--url</code> | Required |  |
| <code>event&#95;links</code> | <code>--from</code> | Optional | leads: events overlapping from this signed year |
| <code>event&#95;links</code> | <code>--id</code> | Optional | the event; omit to list the leads |
| <code>event&#95;links</code> | <code>--limit</code> | Optional | how many rows to return |
| <code>event&#95;links</code> | <code>--offset</code> | Optional | how many rows to skip |
| <code>event&#95;links</code> | <code>--to</code> | Optional | leads: events overlapping up to this signed year |
| <code>events</code> | <code>--area</code> | Optional | only events in this lon/lat box: minLon,minLat,maxLon,maxLat |
| <code>events</code> | <code>--author</code> | Optional | only events linked to sources by ANY of these authors (substring, repeatable) |
| <code>events</code> | <code>--context</code> | Optional | also include catalogue-tier events in the period, not only the source-linked ones |
| <code>events</code> | <code>--from</code> | Optional | overlap: the event's outer span reaches at or after this signed year (BCE negative) |
| <code>events</code> | <code>--goal</code> | Optional | only events linked to this goal's linked sources |
| <code>events</code> | <code>--historicity</code> | Optional | attested&#124;inferred&#124;contested&#124;legendary&#124;mythic |
| <code>events</code> | <code>--kind</code> | Optional | a kind (eruption, battle, war, …) or a group: natural &#124; human |
| <code>events</code> | <code>--limit</code> | Optional | how many events to return |
| <code>events</code> | <code>--maxLat</code> | Optional | the findings' box: north latitude |
| <code>events</code> | <code>--maxLon</code> | Optional | the findings' box: east longitude |
| <code>events</code> | <code>--minLat</code> | Optional | the findings' box: south latitude |
| <code>events</code> | <code>--minLon</code> | Optional | only events linked to sources with a finding in this box: west longitude |
| <code>events</code> | <code>--offset</code> | Optional | how many events to skip |
| <code>events</code> | <code>--place</code> | Optional | only events linked to findings in this place (repeatable) |
| <code>events</code> | <code>--placeId</code> | Optional | only events at this gazetteer place |
| <code>events</code> | <code>--q</code> | Optional | full-text over the sources the events are linked to |
| <code>events</code> | <code>--status</code> | Optional | only events linked to sources of ANY of these statuses (repeatable) |
| <code>events</code> | <code>--tag</code> | Optional | only events linked to sources carrying this tag (repeatable) |
| <code>events</code> | <code>--text</code> | Optional | case-insensitive substring of the event's label or description |
| <code>events</code> | <code>--tier</code> | Optional | attested (a source in the corpus attests it) or catalogue (known only from a catalogue) |
| <code>events</code> | <code>--title</code> | Optional | case-insensitive substring of the event's label |
| <code>events</code> | <code>--to</code> | Optional | overlap: the event's outer span reaches at or before this signed year |
| <code>events</code> | <code>--topic</code> | Optional | only events linked to sources on ALL of these topics (repeatable) |
| <code>events</code> | <code>--yearFrom</code> | Optional | only events linked to sources published in or after this year |
| <code>events</code> | <code>--yearTo</code> | Optional | only events linked to sources published in or before this year |
| <code>events corrections</code> | <code>--event</code> | Optional | only this event's corrections |
| <code>events corrections</code> | <code>--limit</code> | Optional | how many corrections to return |
| <code>events corrections</code> | <code>--offset</code> | Optional | how many corrections to skip |
| <code>events corrections</code> | <code>--status</code> | Optional | active&#124;agreed&#124;conflict (default: all but agreed) |
| <code>events geo</code> | <code>--area</code> | Optional | only events in this lon/lat box: minLon,minLat,maxLon,maxLat |
| <code>events geo</code> | <code>--author</code> | Optional | only events linked to sources by ANY of these authors (substring, repeatable) |
| <code>events geo</code> | <code>--context</code> | Optional | also include catalogue-tier events in the period, not only the source-linked ones |
| <code>events geo</code> | <code>--from</code> | Optional | overlap: the event's outer span reaches at or after this signed year (BCE negative) |
| <code>events geo</code> | <code>--goal</code> | Optional | only events linked to this goal's linked sources |
| <code>events geo</code> | <code>--historicity</code> | Optional | attested&#124;inferred&#124;contested&#124;legendary&#124;mythic |
| <code>events geo</code> | <code>--kind</code> | Optional | a kind (eruption, battle, war, …) or a group: natural &#124; human |
| <code>events geo</code> | <code>--limit</code> | Optional | how many events to return |
| <code>events geo</code> | <code>--maxLat</code> | Optional | the findings' box: north latitude |
| <code>events geo</code> | <code>--maxLon</code> | Optional | the findings' box: east longitude |
| <code>events geo</code> | <code>--minLat</code> | Optional | the findings' box: south latitude |
| <code>events geo</code> | <code>--minLon</code> | Optional | only events linked to sources with a finding in this box: west longitude |
| <code>events geo</code> | <code>--offset</code> | Optional | how many events to skip |
| <code>events geo</code> | <code>--place</code> | Optional | only events linked to findings in this place (repeatable) |
| <code>events geo</code> | <code>--placeId</code> | Optional | only events at this gazetteer place |
| <code>events geo</code> | <code>--q</code> | Optional | full-text over the sources the events are linked to |
| <code>events geo</code> | <code>--status</code> | Optional | only events linked to sources of ANY of these statuses (repeatable) |
| <code>events geo</code> | <code>--tag</code> | Optional | only events linked to sources carrying this tag (repeatable) |
| <code>events geo</code> | <code>--text</code> | Optional | case-insensitive substring of the event's label or description |
| <code>events geo</code> | <code>--tier</code> | Optional | attested (a source in the corpus attests it) or catalogue (known only from a catalogue) |
| <code>events geo</code> | <code>--title</code> | Optional | case-insensitive substring of the event's label |
| <code>events geo</code> | <code>--to</code> | Optional | overlap: the event's outer span reaches at or before this signed year |
| <code>events geo</code> | <code>--topic</code> | Optional | only events linked to sources on ALL of these topics (repeatable) |
| <code>events geo</code> | <code>--yearFrom</code> | Optional | only events linked to sources published in or after this year |
| <code>events geo</code> | <code>--yearTo</code> | Optional | only events linked to sources published in or before this year |
| <code>events leads</code> | <code>--area</code> | Optional | only events in this lon/lat box: minLon,minLat,maxLon,maxLat |
| <code>events leads</code> | <code>--author</code> | Optional | only events linked to sources by ANY of these authors (substring, repeatable) |
| <code>events leads</code> | <code>--context</code> | Optional | also include catalogue-tier events in the period, not only the source-linked ones |
| <code>events leads</code> | <code>--from</code> | Optional | overlap: the event's outer span reaches at or after this signed year (BCE negative) |
| <code>events leads</code> | <code>--goal</code> | Optional | only events linked to this goal's linked sources |
| <code>events leads</code> | <code>--historicity</code> | Optional | attested&#124;inferred&#124;contested&#124;legendary&#124;mythic |
| <code>events leads</code> | <code>--kind</code> | Optional | a kind (eruption, battle, war, …) or a group: natural &#124; human |
| <code>events leads</code> | <code>--limit</code> | Optional | how many events to return |
| <code>events leads</code> | <code>--maxLat</code> | Optional | the findings' box: north latitude |
| <code>events leads</code> | <code>--maxLon</code> | Optional | the findings' box: east longitude |
| <code>events leads</code> | <code>--minLat</code> | Optional | the findings' box: south latitude |
| <code>events leads</code> | <code>--minLon</code> | Optional | only events linked to sources with a finding in this box: west longitude |
| <code>events leads</code> | <code>--offset</code> | Optional | how many events to skip |
| <code>events leads</code> | <code>--place</code> | Optional | only events linked to findings in this place (repeatable) |
| <code>events leads</code> | <code>--placeId</code> | Optional | only events at this gazetteer place |
| <code>events leads</code> | <code>--q</code> | Optional | full-text over the sources the events are linked to |
| <code>events leads</code> | <code>--status</code> | Optional | only events linked to sources of ANY of these statuses (repeatable) |
| <code>events leads</code> | <code>--tag</code> | Optional | only events linked to sources carrying this tag (repeatable) |
| <code>events leads</code> | <code>--text</code> | Optional | case-insensitive substring of the event's label or description |
| <code>events leads</code> | <code>--tier</code> | Optional | attested (a source in the corpus attests it) or catalogue (known only from a catalogue) |
| <code>events leads</code> | <code>--title</code> | Optional | case-insensitive substring of the event's label |
| <code>events leads</code> | <code>--to</code> | Optional | overlap: the event's outer span reaches at or before this signed year |
| <code>events leads</code> | <code>--topic</code> | Optional | only events linked to sources on ALL of these topics (repeatable) |
| <code>events leads</code> | <code>--yearFrom</code> | Optional | only events linked to sources published in or after this year |
| <code>events leads</code> | <code>--yearTo</code> | Optional | only events linked to sources published in or before this year |
| <code>export</code> | <code>--only</code> | Optional | records to export; all when absent |
| <code>facets</code> | <code>--author</code> | Optional | ANY author substring, ignoring case |
| <code>facets</code> | <code>--field</code> | Required | tags&#124;authors&#124;places&#124;topics&#124;status&#124;provenance |
| <code>facets</code> | <code>--from</code> | Optional | Deep-time start, signed year (BCE negative) |
| <code>facets</code> | <code>--goal</code> | Optional | Only the sources linked to this goal (its slug) |
| <code>facets</code> | <code>--limit</code> | Optional | Results per page, capped by configuration |
| <code>facets</code> | <code>--maxLat</code> | Optional | North latitude |
| <code>facets</code> | <code>--maxLon</code> | Optional | East longitude |
| <code>facets</code> | <code>--minLat</code> | Optional | South latitude |
| <code>facets</code> | <code>--minLon</code> | Optional | West longitude; west above east crosses the antimeridian |
| <code>facets</code> | <code>--offset</code> | Optional | Skip this many results |
| <code>facets</code> | <code>--place</code> | Optional | ANY place id by hierarchy or name by text |
| <code>facets</code> | <code>--prefix</code> | Optional | Case-insensitive prefix of the values listed |
| <code>facets</code> | <code>--q</code> | Optional | Full text: words, phrases, -exclude and or within one chunk |
| <code>facets</code> | <code>--sort</code> | Optional | relevance&#124;cited&#124;period&#124;year&#124;oldest&#124;title |
| <code>facets</code> | <code>--status</code> | Optional | ANY source status |
| <code>facets</code> | <code>--tag</code> | Optional | ALL required, on the source or its findings |
| <code>facets</code> | <code>--title</code> | Optional | Title substring, ignoring case |
| <code>facets</code> | <code>--to</code> | Optional | Deep-time end, signed year (BCE negative) |
| <code>facets</code> | <code>--topic</code> | Optional | ALL required on the source |
| <code>facets</code> | <code>--yearFrom</code> | Optional | Earliest publication year, inclusive |
| <code>facets</code> | <code>--yearTo</code> | Optional | Latest publication year, inclusive |
| <code>geo when</code> | <code>--author</code> | Optional | ANY author substring, ignoring case |
| <code>geo when</code> | <code>--from</code> | Optional | Deep-time start, signed year (BCE negative) |
| <code>geo when</code> | <code>--goal</code> | Optional | Only the sources linked to this goal (its slug) |
| <code>geo when</code> | <code>--limit</code> | Optional | Results per page, capped by configuration |
| <code>geo when</code> | <code>--maxLat</code> | Optional | North latitude |
| <code>geo when</code> | <code>--maxLon</code> | Optional | East longitude |
| <code>geo when</code> | <code>--minLat</code> | Optional | South latitude |
| <code>geo when</code> | <code>--minLon</code> | Optional | West longitude; west above east crosses the antimeridian |
| <code>geo when</code> | <code>--offset</code> | Optional | Skip this many results |
| <code>geo when</code> | <code>--place</code> | Optional | ANY place id by hierarchy or name by text |
| <code>geo when</code> | <code>--q</code> | Optional | Full text: words, phrases, -exclude and or within one chunk |
| <code>geo when</code> | <code>--region</code> | Optional | A place word or id, added to place |
| <code>geo when</code> | <code>--sort</code> | Optional | relevance&#124;cited&#124;period&#124;year&#124;oldest&#124;title |
| <code>geo when</code> | <code>--status</code> | Optional | ANY source status |
| <code>geo when</code> | <code>--tag</code> | Optional | ALL required, on the source or its findings |
| <code>geo when</code> | <code>--title</code> | Optional | Title substring, ignoring case |
| <code>geo when</code> | <code>--to</code> | Optional | Deep-time end, signed year (BCE negative) |
| <code>geo when</code> | <code>--topic</code> | Optional | ALL required on the source |
| <code>geo when</code> | <code>--yearFrom</code> | Optional | Earliest publication year, inclusive |
| <code>geo when</code> | <code>--yearTo</code> | Optional | Latest publication year, inclusive |
| <code>get</code> | <code>--chars</code> | Optional | how much of the body (default and cap from config) |
| <code>get</code> | <code>--fullText</code> | Optional | true adds the stored scan, or with offset or chars a slice of the body |
| <code>get</code> | <code>--heading</code> | Optional | only the body under headings with this prefix |
| <code>get</code> | <code>--offset</code> | Optional | where the body slice starts |
| <code>get</code> | <code>--section</code> | Optional |  |
| <code>goals list</code> | <code>--limit</code> | Optional | how many goals to return |
| <code>goals list</code> | <code>--offset</code> | Optional | how many goals to skip |
| <code>goals list</code> | <code>--status</code> | Optional | planned&#124;seeding&#124;compiled&#124;reviewed&#124;done |
| <code>goals schedules</code> | <code>--goal</code> | Optional | only this goal's schedules |
| <code>goals unlink</code> | <code>--kind</code> | Required | source, article, query or queue-item |
| <code>goals unlink</code> | <code>--ref</code> | Required | the citekey, slug, query or item id |
| <code>graph</code> | <code>--depth</code> | Optional |  |
| <code>histogram</code> | <code>--asOf</code> | Optional | Signed year for the region hierarchy |
| <code>histogram</code> | <code>--author</code> | Optional | ANY author substring, ignoring case |
| <code>histogram</code> | <code>--by</code> | Optional | time &#124; region &#124; time,region &#124; region,time |
| <code>histogram</code> | <code>--depth</code> | Optional | Tree depth, 1-3 (default: configured) |
| <code>histogram</code> | <code>--from</code> | Optional | Deep-time start, signed year (BCE negative) |
| <code>histogram</code> | <code>--goal</code> | Optional | Only the sources linked to this goal (its slug) |
| <code>histogram</code> | <code>--limit</code> | Optional | Results per page, capped by configuration |
| <code>histogram</code> | <code>--maxLat</code> | Optional | North latitude |
| <code>histogram</code> | <code>--maxLon</code> | Optional | East longitude |
| <code>histogram</code> | <code>--minLat</code> | Optional | South latitude |
| <code>histogram</code> | <code>--minLon</code> | Optional | West longitude; west above east crosses the antimeridian |
| <code>histogram</code> | <code>--offset</code> | Optional | Skip this many results |
| <code>histogram</code> | <code>--place</code> | Optional | ANY place id by hierarchy or name by text |
| <code>histogram</code> | <code>--q</code> | Optional | Full text: words, phrases, -exclude and or within one chunk |
| <code>histogram</code> | <code>--samples</code> | Optional | Sources per leaf, 0-5 (default: configured) |
| <code>histogram</code> | <code>--size</code> | Optional | Years per bucket (default: adaptive) |
| <code>histogram</code> | <code>--sort</code> | Optional | relevance&#124;cited&#124;period&#124;year&#124;oldest&#124;title |
| <code>histogram</code> | <code>--status</code> | Optional | ANY source status |
| <code>histogram</code> | <code>--tag</code> | Optional | ALL required, on the source or its findings |
| <code>histogram</code> | <code>--title</code> | Optional | Title substring, ignoring case |
| <code>histogram</code> | <code>--to</code> | Optional | Deep-time end, signed year (BCE negative) |
| <code>histogram</code> | <code>--topic</code> | Optional | ALL required on the source |
| <code>histogram</code> | <code>--unit</code> | Optional | sources (default), findings or starts |
| <code>histogram</code> | <code>--yearFrom</code> | Optional | Earliest publication year, inclusive |
| <code>histogram</code> | <code>--yearTo</code> | Optional | Latest publication year, inclusive |
| <code>ingest file</code> | <code>--acquireItem</code> | Optional |  |
| <code>ingest file</code> | <code>--author</code> | Optional |  |
| <code>ingest file</code> | <code>--citekey</code> | Optional |  |
| <code>ingest file</code> | <code>--doi</code> | Optional |  |
| <code>ingest file</code> | <code>--filename</code> | Optional |  |
| <code>ingest file</code> | <code>--force</code> | Optional |  |
| <code>ingest file</code> | <code>--provenance</code> | Optional |  |
| <code>ingest file</code> | <code>--quality</code> | Optional |  |
| <code>ingest file</code> | <code>--title</code> | Optional |  |
| <code>ingest file</code> | <code>--year</code> | Optional |  |
| <code>init</code> | <code>--fetch</code> | Optional | also download the configured network sources |
| <code>jobs</code> | <code>--before</code> | Optional | the next older page: the cursor the last page gave |
| <code>jobs</code> | <code>--kind</code> | Optional | one job kind, e.g. ingest or events-import |
| <code>jobs</code> | <code>--limit</code> | Optional | jobs per page (default 50, at most 500) |
| <code>jobs</code> | <code>--since</code> | Optional | created at or after: 2026-10-01, an ISO instant, or 7d / 12h / 30m ago |
| <code>jobs</code> | <code>--status</code> | Optional | queued, running, paused, done, failed or cancelled |
| <code>jobs</code> | <code>--subject</code> | Optional | text in what it is about (citekey, source, detail), or the start of its id |
| <code>jobs</code> | <code>--until</code> | Optional | created before the end of: 2026-10-01, or an ISO instant |
| <code>library gaps</code> | <code>--limit</code> | Optional |  |
| <code>library search</code> | <code>--limit</code> | Optional |  |
| <code>library search</code> | <code>--q</code> | Optional |  |
| <code>library search</code> | <code>--unlinked</code> | Optional |  |
| <code>lint</code> | <code>--rule</code> | Optional | A rule to run, repeated; none runs every rule. Names ignore case and surrounding blanks |
| <code>lint fix</code> | <code>--rule</code> | Optional | A rule to run, repeated; none runs every rule. Names ignore case and surrounding blanks |
| <code>log</code> | <code>--before</code> | Optional | the next older page: the cursor the last page gave |
| <code>log</code> | <code>--from</code> | Optional | database (the default; the file when the database cannot answer) or file |
| <code>log</code> | <code>--job</code> | Optional | steps concerning this job |
| <code>log</code> | <code>--kind</code> | Optional | one of: RequestAnswered, RequestsCounted, ProviderCalled, Written, ProblemRaised, Lost, ToolCalled, WritesCounted |
| <code>log</code> | <code>--label</code> | Optional | the label a client gave its calls (Histmersion-Trace-Label) |
| <code>log</code> | <code>--limit</code> | Optional | events per page (default 100, at most 1000) |
| <code>log</code> | <code>--problem</code> | Optional | steps concerning this problem (its id) |
| <code>log</code> | <code>--run</code> | Optional | steps concerning this agent run |
| <code>log</code> | <code>--since</code> | Optional | from: an ISO instant, a date, or 7d / 12h / 30m ago |
| <code>log</code> | <code>--source</code> | Optional | steps concerning this source (its citekey) |
| <code>log</code> | <code>--trace</code> | Optional | one trace: every step of one request or job |
| <code>log</code> | <code>--until</code> | Optional | up to: an ISO instant or a date |
| <code>media fill-licences</code> | <code>--apply</code> | Optional |  |
| <code>media geo</code> | <code>--from</code> | Optional |  |
| <code>media geo</code> | <code>--kind</code> | Optional |  |
| <code>media geo</code> | <code>--license</code> | Optional |  |
| <code>media geo</code> | <code>--limit</code> | Optional |  |
| <code>media geo</code> | <code>--provider</code> | Optional |  |
| <code>media geo</code> | <code>--to</code> | Optional |  |
| <code>media list</code> | <code>--event</code> | Optional |  |
| <code>media list</code> | <code>--license</code> | Optional |  |
| <code>media list</code> | <code>--limit</code> | Optional |  |
| <code>media list</code> | <code>--offset</code> | Optional |  |
| <code>media list</code> | <code>--place</code> | Optional |  |
| <code>media list</code> | <code>--provider</code> | Optional |  |
| <code>media list</code> | <code>--q</code> | Optional |  |
| <code>media list</code> | <code>--title</code> | Optional |  |
| <code>merge ledger</code> | <code>--limit</code> | Optional |  |
| <code>merge ledger</code> | <code>--merge</code> | Optional |  |
| <code>merge ledger</code> | <code>--uid</code> | Optional |  |
| <code>merge list</code> | <code>--limit</code> | Optional |  |
| <code>neighbors</code> | <code>--kind</code> | Optional |  |
| <code>notes list</code> | <code>--id</code> | Optional | the item's key |
| <code>notes list</code> | <code>--kind</code> | Optional | only these: source, article, event, place, picture, goal, view, point, period |
| <code>notes list</code> | <code>--limit</code> | Optional | how many (default 200, at most 1000) |
| <code>notes list</code> | <code>--q</code> | Optional | words its name, its label or its text holds |
| <code>passages</code> | <code>--context</code> | Optional | characters of context around a match |
| <code>passages</code> | <code>--limit</code> | Optional | passages shown (default and cap from config) |
| <code>passages</code> | <code>--q</code> | Required | the text to find (literal, case- and accent-insensitive), or a regex with regex=true |
| <code>passages</code> | <code>--regex</code> | Optional |  |
| <code>patch</code> | <code>--strict</code> | Optional |  |
| <code>periods fetch</code> | <code>--collection</code> | Optional | a PeriodO authority id, e.g. p0ds9qj (repeatable; default: the configured collections) |
| <code>periods fetch</code> | <code>--source</code> | Required | the source to fetch: periodo |
| <code>periods import</code> | <code>--collection</code> | Optional | keep only this PeriodO authority id (repeatable) |
| <code>periods import</code> | <code>--dataset</code> | Optional | seed or local (default local) |
| <code>periods search</code> | <code>--from</code> | Optional | signed year the period must reach (BCE negative) |
| <code>periods search</code> | <code>--q</code> | Optional | label substring, case-insensitive, e.g. Minoan |
| <code>periods search</code> | <code>--region</code> | Optional | exact region, case-insensitive, e.g. Crete |
| <code>periods search</code> | <code>--to</code> | Optional | signed year the period must start by |
| <code>periods seed</code> | <code>--replace</code> | Optional | also delete the seed periods the bundled seed no longer has |
| <code>places children</code> | <code>--asOf</code> | Optional | signed year the hierarchy is read at (BCE negative) |
| <code>places fetch</code> | <code>--dryRun</code> | Optional | fetch and count without importing: the job reports and keeps nothing |
| <code>places fetch</code> | <code>--source</code> | Required | which external source to fetch and load |
| <code>places footprints</code> | <code>--asOf</code> | Optional | only footprints covering this signed year (BCE negative) |
| <code>places geo</code> | <code>--asOf</code> | Optional | signed year the shapes are shown at (BCE negative) |
| <code>places geo</code> | <code>--from</code> | Optional | signed window start (BCE negative) |
| <code>places geo</code> | <code>--kind</code> | Optional | only places of this kind, e.g. region or site |
| <code>places geo</code> | <code>--limit</code> | Optional | how many features to return |
| <code>places geo</code> | <code>--pick</code> | Optional | which moment of the window to show: mid, start, end, earliest, latest |
| <code>places geo</code> | <code>--to</code> | Optional | signed window end (BCE negative) |
| <code>places import</code> | <code>--batch</code> | Optional | features per batch |
| <code>places import</code> | <code>--dataset</code> | Optional | the dataset the document belongs to (seed or local) |
| <code>places import</code> | <code>--kind</code> | Optional | fallback kind for features that declare none |
| <code>places load</code> | <code>--apply</code> | Optional | import for real (without it: a dry run that reports and keeps nothing) |
| <code>places load</code> | <code>--source</code> | Required | which external source: geonames, wikidata, tgn or lpf |
| <code>places names</code> | <code>--place</code> | Optional | only this place's names added by hand |
| <code>places overrides</code> | <code>--place</code> | Optional | only this place's override |
| <code>places search</code> | <code>--asOf</code> | Optional | signed year the gazetteer is read at (BCE negative) |
| <code>places search</code> | <code>--limit</code> | Optional | how many hits to return |
| <code>places search</code> | <code>--q</code> | Optional | label or name substring, case-insensitive; under 3 chars matches the folded key |
| <code>places show</code> | <code>--asOf</code> | Optional | signed year the hierarchy is read at (BCE negative) |
| <code>places show</code> | <code>--counts</code> | Optional | also answer what the corpus holds for the place and its descendants |
| <code>places tree</code> | <code>--asOf</code> | Optional | signed year the hierarchy is read at (BCE negative) |
| <code>places tree</code> | <code>--depth</code> | Optional | how many levels of descendants to include |
| <code>put</code> | <code>--strict</code> | Optional |  |
| <code>queue list</code> | <code>--all</code> | Optional | include done items and prose blocks |
| <code>queue list</code> | <code>--before</code> | Optional | the entries older than this one |
| <code>queue list</code> | <code>--goal</code> | Optional | only the items serving this goal |
| <code>queue list</code> | <code>--job</code> | Optional | only the items this run or job wrote or ticked off |
| <code>queue list</code> | <code>--limit</code> | Optional | how many entries a page holds |
| <code>reading</code> | <code>--kind</code> | Optional | only these: source, article, event, place, picture, goal, view, point, period |
| <code>reading</code> | <code>--limit</code> | Optional | how many (default 200, at most 1000) |
| <code>reading</code> | <code>--show</code> | Optional | read (default), opened or all |
| <code>reading unread</code> | <code>--kind</code> | Optional | only these: source, article, event, place, picture, goal, view, point, period |
| <code>reading unread</code> | <code>--limit</code> | Optional | how many (default 200, at most 1000) |
| <code>reading unread</code> | <code>--offset</code> | Optional | the first row of the page |
| <code>reindex</code> | <code>--after</code> | Optional |  |
| <code>reindex</code> | <code>--limit</code> | Optional |  |
| <code>reocr</code> | <code>--quality</code> | Optional |  |
| <code>search</code> | <code>--author</code> | Optional | ANY author substring, ignoring case |
| <code>search</code> | <code>--from</code> | Optional | Deep-time start, signed year (BCE negative) |
| <code>search</code> | <code>--goal</code> | Optional | Only the sources linked to this goal (its slug) |
| <code>search</code> | <code>--limit</code> | Optional | Results per page, capped by configuration |
| <code>search</code> | <code>--maxLat</code> | Optional | North latitude |
| <code>search</code> | <code>--maxLon</code> | Optional | East longitude |
| <code>search</code> | <code>--minLat</code> | Optional | South latitude |
| <code>search</code> | <code>--minLon</code> | Optional | West longitude; west above east crosses the antimeridian |
| <code>search</code> | <code>--offset</code> | Optional | Skip this many results |
| <code>search</code> | <code>--place</code> | Optional | ANY place id by hierarchy or name by text |
| <code>search</code> | <code>--q</code> | Optional | Full text: words, phrases, -exclude and or within one chunk |
| <code>search</code> | <code>--sort</code> | Optional | relevance&#124;cited&#124;period&#124;year&#124;oldest&#124;title |
| <code>search</code> | <code>--status</code> | Optional | ANY source status |
| <code>search</code> | <code>--tag</code> | Optional | ALL required, on the source or its findings |
| <code>search</code> | <code>--title</code> | Optional | Title substring, ignoring case |
| <code>search</code> | <code>--to</code> | Optional | Deep-time end, signed year (BCE negative) |
| <code>search</code> | <code>--topic</code> | Optional | ALL required on the source |
| <code>search</code> | <code>--verbose</code> | Optional | Include snippets, summaries and findings (default: true) |
| <code>search</code> | <code>--yearFrom</code> | Optional | Earliest publication year, inclusive |
| <code>search</code> | <code>--yearTo</code> | Optional | Latest publication year, inclusive |
| <code>source</code> | <code>--body</code> | Optional | false leaves the stored scan (ocrMarkdown) out |
| <code>state</code> | <code>--goal</code> | Optional |  |
| <code>state</code> | <code>--kind</code> | Optional |  |
| <code>state</code> | <code>--who</code> | Optional |  |

### Surface exclusions

| operation | reason |
| --- | --- |
| <code>agent&#95;quota&#95;claude</code> | a runtime report authenticated by a run token or a settings writer |
| <code>asset&#95;file</code> | figure bytes travel as an HTTP binary response |
| <code>basemap&#95;tile</code> | a tile is binary: only REST serves it |
| <code>calibre&#95;audit&#95;local</code> | the CLI supplies its local provider's metadata over HTTP; file bytes use the existing ingest endpoint |
| <code>calibre&#95;receive</code> | the CLI supplies its local provider's metadata over HTTP; file bytes use the existing ingest endpoint |
| <code>commands</code> | the command line builds its commands from this answer; MCP lists its tools itself |
| <code>export&#95;source</code> | the CLI writes every note into a folder with export, the Markdown mirror (M8), as on master |
| <code>findings</code> | the map asks it; an agent and the command line page the same findings with geo&#95;when |
| <code>get&#95;original</code> | the document travels as a binary upload or download over HTTP |
| <code>goals&#95;export</code> | the CLI writes GOALS.md through export's meta folder, as master's queue export did; master exposes no MCP tool |
| <code>iiif&#95;image</code> | IIIF renditions travel as HTTP binary responses |
| <code>iiif&#95;info</code> | IIIF is an HTTP image protocol |
| <code>ingest</code> | the CLI uploads the file itself through ingest&#95;upload (ingest file); an agent names a file or sends it inline |
| <code>ingest&#95;doi</code> | an agent's ingest, held to the legal chain; a person's is acquire&#95;ingest |
| <code>lint</code> | master's lint tool dispatches corpus, article and source subjects in one tool; MCP answers through its REST route |
| <code>map&#95;tile</code> | vector tiles are binary map resources served over HTTP |
| <code>mark&#95;seen</code> | the web page marks a board's window read when the person opens it; master offered it to no agent and no command |
| <code>media&#95;file</code> | picture bytes travel as an HTTP binary response |
| <code>media&#95;put&#95;cover</code> | the collection cover upload accepts an HTTP binary body |
| <code>media&#95;thumbnail</code> | picture bytes travel as an HTTP binary response |
| <code>merges</code> | preserve master's read-only merges tool over the shared history services |
| <code>put&#95;assets</code> | the legacy upload is an HTTP JSON body of base64 files |
| <code>queue&#95;export</code> | the CLI reaches the queue files as a whole directory, as on master: export writes the meta folder and queue import &lt;dir&gt; reads it back; master exposes no MCP tool |
| <code>queue&#95;import</code> | the CLI reaches the queue files as a whole directory, as on master: export writes the meta folder and queue import &lt;dir&gt; reads it back; master exposes no MCP tool |
| <code>quick&#95;search</code> | the page's search box asks it; an agent and the command line search with search |
| <code>resolve</code> | the page's identifier links ask it; agents read a source or an article by its own tool |
| <code>run&#95;counts</code> | the CLI's agent runs command lists the runs with their counts |
| <code>run&#95;status</code> | the CLI has dedicated runs, show and compare commands |
| <code>source&#95;articles</code> | the reading pane lists a source's citing articles; get&#95;source's view lists them for agents |
| <code>ui&#95;counters</code> | the web page's header polls the boards' badges; master offered them to no agent and no command |

<!-- END CLI REFERENCE -->

Regenerate that table from the server's operation registry with `just reference-docs`
(`tools/gen-reference-docs.sh`); `--check` fails if it is stale.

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
