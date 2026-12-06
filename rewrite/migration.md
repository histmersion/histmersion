# Migration: the owner's data carries over unchanged

The rule: **user data is never at risk.** The new app is developed and verified only against test databases and
restored copies; it touches the live database for the first time at the cut-over, after a backup, with a schema it
does not change, and with the old app installed beside it so that rollback is switching binaries.

## 1. What is user data

| data | where | size / count (2026-12-04) | carried how |
|---|---|---|---|
| the corpus: sources, findings, edges, articles, versions, places, periods, events, attestations, assets (bytea), goals, queues, agent runs and messages, approvals, managers, merges, log, personal marks | the PostgreSQL cluster (bundled, `DatabaseCluster` location) | 92 tables; the largest `place_names` 17.8 M rows; `assets` 6.1 GB | the same database, opened by the new app (§2) |
| stored originals, the fetch spool, the acquisition spool | `IngestOriginals`, `Spool`, the acquire spool | files | the same directories; the new `util.storage` reads the same layout (`oracle/data-tree.txt`) |
| backups and bundles | `Backups`, `Bundles` | `pg_dump -Fc` files, `.hmx` | read by the new app (§4.6) |
| base map, gazetteer extracts and drop folder | `Basemap`, `Gazetteer*` | PMTiles, caches | same layout |
| the structured log files | `Logs` | JSON lines, 1 GB cap | same format (typed events keep their names) |
| agent homes and Codex sessions | `AgentHomes`, `CodexSessions` | files | same layout |
| the user's configuration | `histmersion.conf` (+ `.bak`), the LaunchAgent's `EnvironmentVariables` | 703 keys possible | read by the new config parts unchanged; the installer keeps the environment (ADR 0006) |
| the user's own plugins and their linked server | `Plugins`, `RelinkKit` | the owner's set | the SPI changes (`design/plugins.md`): a third-party plugin is rebuilt against the new plugin-api; first-party ones ship with the app |
| Calibre links | `sources.calibre_id` and the collection settings | per source | unchanged column; Calibre itself is never written except through the collection's push/update operations |
| the research workspace | its `CLAUDE.md`, skills, hooks, `.mcp.json` | — | updated in the cut-over commit for any intended difference of CLI or MCP names (§6) |

## 2. Schema strategy: adopt, do not convert

- The new app's migration chain begins with **byte-identical copies** of the current files V109–V116 (SHA-256 pinned
  in the enforcement plugin, `design/persistence.md` §1). Flyway on the live database therefore sees its own history.
- The live database is at **V113**; master carries V115 and V116. **Before the cut-over the current app is deployed
  with V115 and V116** (its own release, its own backup), so the new app's first start against the live database
  applies nothing. If that deploy has not happened, the new app's start refuses a database below V116 instead of
  migrating it (a release must not do two risky things at once).
- **The cut-over release adds no migration.** The first new migration (V117+) ships in a later release, after the
  rollback window (§5) has closed. Every new migration is rehearsed on a restored copy of the live database and
  carries a data check that runs before it (`§3`).
- No data is copied between schemas, no table is rewritten at the cut-over: at 25 GB with 17.8 M place names, a copy
  would be the riskiest step of the whole plan, and the adopted schema makes it unnecessary.

## 3. The data check (read-only, before the cut-over and before every migration)

A command of the new app, `histmersion-server --data-check <url>`, opens a database read-only (a `ReadTx` on a role with
`SELECT` only) and reads **every row** of every table through the new infra parts' row types and stored shapes. It
writes a report and changes nothing. It runs on a restored copy first, then on the live database.

| check | what it proves | on failure |
|---|---|---|
| every row of every table converts to its domain type | every constrained newtype, enum and record of the new model accepts the stored data | the report lists table, key, column and the refusal; the owner decides per case: fix the data with a migration in the **current** app, or widen the new type (a design change) |
| every `jsonb` value decodes into its stored shape, with no fallback | G91 holds on the real data | as above |
| every stored problem entry reads, translations included | ADR 0030's read-back on live entries, not only the frozen file | as above |
| years: no stored zero bounds, or the list of them | decision D5 (historical years without 0) can be applied | the owner decides (D5) before any write of a year by the new app |
| vocabulary columns hold only their enum's wire values | the CHECK constraints of G83 can be added later | listed; fixed by a migration in the current app |
| no stored body links a host path (#164) | normalisation at import is enough | an idempotent migration in the current app, after a backup |
| no polymorphic link dangles (G102) | the delete suite's property holds on live data | listed for the owner |
| the schema of the live database equals a fresh migrate of V109–V116 (#66) | no drift outside Flyway | the diff is listed; the cut-over waits |

## 4. Verification: the current app's proofs, run against the new app

### 4.1 Contract snapshots

`openapi.json`, `mcp-tools.json`, `cli-help.txt`, `settings.json`, `plugins.json`, `toolbox.json`, `wire.txt`,
`search-sql.txt`: the new app generates each from its registry. Every difference from the current file is either
listed in §6 with the owner's decision, or a defect. The comparison is a test in the new build that reads the current
app's files from a pinned commit (`4bbd94b98` or the last commit before the cut-over).

### 4.2 Oracles

The oracle files (`oracle/**.txt`, 52 files across acquisition, automation runs, catalogue, data, library, media,
pages, registries, research) are text renderings of scenarios. Each oracle suite is ported as a scenario over the
new app's services (or over HTTP where the scenario is a surface's), and must produce the **same text**, except for
the lines §6 lists. The agent-engine transcripts are regenerated on the current app first (#67), so the new app is
compared against reviewed, current transcripts.

### 4.3 Contract and law suites

Every service's contract suite runs on both twins; the current app's DB suites that state behaviour (not
implementation) are ported as contract cases. The generated law suites (G98) cover the new code's codecs and
conversions.

### 4.4 Read equivalence on a copy of the live database

Two copies of one restored backup; the current app on one, the new app on the other, each on its own port.
A harness calls **every read operation** of the inventory (`inventory/rest-endpoints.md`, `mcp-tools.md`) with
arguments drawn from the data (a sample of citekeys, slugs, place and event ids, every facet, every filter field,
bounding boxes and periods around the densest areas) and with the requests the structured log recorded where it
records their parameters. Answers are normalised (field order, ids generated at request time, timings) and compared;
every difference is a defect or a §6 line.

### 4.5 Write equivalence

Scripted write scenarios — each oracle's writes, every write operation with generated inputs, an ingest of a fixture
PDF through a stubbed converter, a merge of a fixture bundle, an agent run with a scripted AI provider (the
`hello-ai` fixture's kind) — run on both copies. The databases are then compared table by table (`COPY … TO` sorted by
primary key, minus volatile columns: generated uids and timestamps, log rows), and the data directories file by file.

### 4.6 Cross-reading (the rollback guarantee)

- A database written by the new app's scenarios is read by the **current** app's read suite and its data check:
  everything the new app writes during the rollback window must be readable by the old one.
- A backup taken by either app restores into the other; a bundle exported by either imports into the other.

### 4.7 Load and budgets

The web budgets and the server's interactive latencies are measured on a restored copy at live volumes (owner
feedback: "test at real volumes"), against the current app's figures on the same machine.

## 5. Cut-over and rollback

**Rehearsal** (on a restored copy, on the owner's machine, twice): install the new bundle beside the live install
(as `smoke.sh` does today), run the data check, run §4.4–4.6, stop, uninstall.

**Cut-over** (one session, the owner present):

1. Deploy the current app with V115/V116 if not done (§2); wait a day of normal use.
2. `histmersion backup` (and copy it off the machine); record its SHA-256.
3. Run the data check on the live database (read-only). Stop if it reports anything not already decided.
4. Stop the old service. Install the new bundle; it keeps the user's settings and environment (ADR 0006); the old
   bundle stays installed under its own directory.
5. Start the new service against the live database. It applies no migration (§2) and refuses to start if Flyway
   would apply one.
6. Smoke: health, a search, a source page, an article page, an MCP `tools/list`, `histmersion state`, one agent probe.
7. Update the research workspace (skills, hooks, `.mcp.json`) for §6's differences, in one commit.

**Rollback window** (two weeks, or until the owner closes it): no migration ships. Rolling back is: stop the new
service, start the old one. Because the schema did not change and the new app writes only what the old one reads
(§4.6), no restore is needed. If the new app wrote something the old one cannot read (a defect §4.6 missed), the
rollback is: stop, restore the step-2 backup into a fresh database name, point the old app at it, and replay the
owner's own changes since the cut-over from the structured log's `Written` events by hand.

**After the window:** the old bundle is removed, the current repository's `master` is replaced by the new tree (one
signed commit; `README.md` decision D1), and forward migrations (V117+) start.

## 6. Intended differences (filled during the rewrite, decided by the owner)

Each line: what differs, which surface, why (design rule or planned item), the owner's decision, and the skills or
docs the cut-over commit updates. The first candidates, all from planned items the design builds in:

| difference | surface | why | decision |
|---|---|---|---|
| patch and put inputs carry the `Revision` they were read at; a stale write answers 409 | REST, MCP, CLI | G85 (E39: before publishing) | needed |
| creating operations take an idempotency key or are idempotent by their key fields | REST, MCP, CLI | G124 | needed |
| MCP tool inputs are the API types (enums and bounds in the schema) | MCP | G115 | needed |
| every request is authenticated through the registry; the local CLI and MCP use a token file; reads are gated | all | G69–G71, G74 | needed |
| no GET writes: bundle export, event links and searches become explicit actions | REST, CLI | #133 (E43) | needed |
| `put_source`/`patch_source` take the source or the patch as the argument `body` (master: `source`, `patch`); `strict` and `createdBy` are absent until W4 and M9 | MCP | the registry's MCP projection carries a JSON body as `body` (M1) | open: rename per operation, or keep `body` and update the skills |
| a patch that adds or removes findings rewrites only the findings it writes: a finding it keeps keeps its `updated_at` (master rewrote every finding of the source, touching each); a finding a put or patch keeps by id keeps its uid, creator and creation time, as master's | REST, MCP | the store writes what changed | proposed (lane 1) |
| a finding's `confidence` or `significance` outside its words is refused by the decoder with its own sentence (master: "high \| medium \| low \| contested — another word is refused") | REST, MCP | the wire enum is the vocabulary (G115) | proposed (lane 1) |
| an edge refused on a write answers `source`/`StoredOn` (a `src` naming another source) or `source`/`ToItself` (a self-edge; a put also refuses one to its own former citekeys, as master's) in next's words; every input naming another `src` is listed, where master named the first | REST, MCP | problems are values with their own sentences (G60) | proposed (lane 1) |
| a written edge's `created_at` and the `updated_at` of a source whose parked edge a write promotes (or `edges resolve` moves) are the server's clock at the write, the same instant as the written source's; master took the database's `now()` through its triggers | REST, MCP, CLI | the service's clock is the one time source (no globals, AGENTS rule 12) | proposed (lane 1) |
| a put or patch without `createdBy` records its source, findings and edges as `manual` with the surface unrecorded; master recorded `unattributed` with the surface the request came by (`rest`, `mcp`) | REST, MCP | the controllers do not see the surface; attribution is M9's (`createdBy`, `via`) | open (M9) |
| `edges resolve` is a CLI command of its own (`POST /api/edges/resolve`, still no MCP tool); master ran it only inside `seed` | CLI | the registry renders a command per operation (M1) | proposed (lane 1) |
| `rename_source` takes `citekey` and the JSON body `{newCitekey}` as the argument `body` (master: `newCitekey` beside `citekey`); `histmersion rename <citekey> --body '{"newCitekey":"…"}'` (master: `rename <old> <new>`); a refused rename answers `source`/`Same`, `NotLinkShaped`, `Taken`, `Aliased` or `Collides` in next's words; `createdBy` is absent until M9 | REST, MCP, CLI | the registry's MCP and CLI projections (M1); next's problem entries | proposed (lane 1) |
| a rename stamps the renamed source, its findings, the sources whose text it rewrites and those whose parked edges it promotes, and the alias and alias tombstone it writes, with the server's clock at the write (master: the database's `now()`) | REST, MCP, CLI | the service's clock is the one time source (no globals, AGENTS rule 12) | proposed (lane 1) |
| `delete_source`: `histmersion delete <citekey> --body '{"apply":true}'` (master: `delete <citekey> --apply`; no body, or `apply` absent or false, is the dry run as on master); a refused delete answers 409 `source`/`Referenced` once per kind in next's words; `files` and `filesFailed` stay empty until W6a's originals store, `logEntry` is null until the automation's log (M9) records the delete, `blockers`, `coverage` and `mentions` are filled by the other areas' `Source.Referrer`s as they register (M5–M9); the Markdown's Calibre line does not check the library (master's CLI read its Calibre library for it) until the collection provider (A3) | REST, CLI | the registry's CLI projection (M1); the referrers register in their milestones | proposed (lane 1) |
| `import_source` (`POST /api/sources/import`, no MCP tool as on master): `histmersion import --body '{"text":…}'` takes the request itself (master's CLI read a note file with `put <file>` and a folder with `seed`, uploading each note's figures; reading notes from disk is the mirror's, M8); the request is `{text, citekey?, body?, mtime?, force?}` and an unknown key is refused (master also took `assets`, M7, and `createdBy`/`via`, M9); a refused import answers `note`/`Unframed`, `note`/`Unnamed`, `note`/`Malformed` (a citekey, year or coordinate the kernel cannot hold, which master stored as written) or 409 `source`/`Renamed` in next's words; a finding's `significance` is one of next's four words in any case, any other dropped (master stored the word as written, and the database's check made that a 500); a quoted `'null'` is the text `null` (master dropped it); a text the writer dumped as `!!binary` (C1 control characters) is read back as that text (master stored the byte array's name, `[B@…`); W6b implements master's import-body normalization in the library model (figure paths to safe `assets/` names, picture text collapsed into one block, boilerplate headings and the title heading dropped, the trailing line break trimmed), without media; `BodySuite` and `ReadSuite` prove the pure cases, and the coordinator must rerun the 1,350-note copy round trip to verify closure of the previous 1,285 body differences | REST, CLI | the registry's CLI projection (M1); the kernel's refined years and coordinates | proposed (lane 1) |
| `ifUpdatedAt` is compared as an instant (any ISO spelling of the stored time passes); master compared its own six-digit text. A stale write answers 409 `source`/`Stale` (master: 412 with its precondition code) | REST, MCP | compare-and-set on `updated_at` (persistence §4) | proposed |
| CLI commands rendered from server descriptors; Calibre commands become the collection's operations | CLI | #135 (E36) | needed |
| problem answers carry the new areas' problem cases | REST, MCP, CLI `--json` | G60 | needed |
| wire records without defaults (every field stated) | REST | G64, #165 | needed |
| settings the new app adds: `histmersion.db.instance-lock-space` and `histmersion.db.instance-lock-server` (the advisory lock's two keys, master's constants `0x4853544d` and `1`, `HISTMERSION_DB_INSTANCE_LOCK_SPACE`/`_SERVER`); `SettingsContractSuite.added` lists exactly these; and the roles `histmersion.people.roles.owner` (`["*"]`), `.reader` (`["instance.read", "settings.read"]`) and `.anonymous` (`["instance.read"]`), `HISTMERSION_ROLES_OWNER`/`_READER`/`_ANONYMOUS`, an open block (`features.md` §5: a role is data in settings), with `auth.trusted-as` naming the role a trusted or keyed request acts as | settings page, config reference | no constants in code (AGENTS.md *Configuration*) | coordinator; the owner may veto |
| the wire `Error` is `{outcome, problems}`: master's optional free-form `code` is replaced by the required `outcome` (`Usage`, `Refused`, `Unreachable`, `NotFound`, `Conflict`, `Unavailable`, `Fault`, `Unknown`), from which the status and the CLI's exit code follow; the `openapi.json` comparison names this difference | REST, MCP, CLI `--json` | one status and one exit code per outcome (`operations.registry.Answers`, #249) | accepted (coordinator, 2026-12-04: unreleased, only user data is protected) |
| `GET /api/session` is new: the principal the request acts as, the permissions it holds and the operation ids it may call (`OpenApiContractSuite.session`) | REST, MCP, CLI | G69–G71: a client shows what it may do before it tries | proposed (lane 2); the owner may veto |
| the web page no longer keeps the API key in `localStorage`: opening the page sets an HttpOnly session cookie, and every change the page makes carries the session's token (`X-Histmersion-Csrf`); a change carrying the cookie without it is refused | web | G106 | coordinator (lane 2); the owner may veto |
| a closed vocabulary in a wire record is an enum schema with its values (`Health.status`/`db`, the settings `Field.kind`/`source`, `Credential.rule`/`form`; `OpenApiContractSuite.enumerations`) where master's schema says `string` | REST, MCP | G115: the API types carry their vocabularies; the JSON is unchanged | proposed (lane 2); the owner may veto |
| `GET /api/about`: the schemas of its parts are named `Build`, `Jobs` and `ConfigFile` (master: `BuildStamp`, `JobCounts`, `ConfigFileInfo`; `OpenApiContractSuite.titles`), the JSON is unchanged; `jobs` counts the one-piece jobs only, so master's agent runs (kind `agent`) are no longer in it until the agent runs come back in M9; `build` names no commit until a build stamp is generated | REST, MCP, CLI | the parts are the record's own (E-PREFIX); agent runs are no `Job` (M9) | proposed (lane 2); the owner may veto |
| `GET /api/commands` is new (REST only): every CLI-offered operation as a `Command` (its words, method, path with its captures, query parameters and whether it takes a JSON body); the CLI builds its commands from it and sends each as its operation's request. A catalogue names its commands with master's words (`config get`/`set`/`reload`/`restart`, `bookmarks list`/`add`/`rm`, `notes list`/`show`/`add`/`edit`/`rm`; `bookmarks edit` is new, `ui config` names `GET /api/config`, which master's CLI had no command for); an operation it does not name has its id split at `_`. `config set` takes the write's JSON body where master took `<key> <value>`, and `config unset` is not a command of its own; the CLI prints the answer as its operation's Markdown, rendered by the catalogue in the wire from the answer and the operation's input as the command asked it (`Rendered`, `Asked`; instance and settings so far, the JSON for a catalogue without renderers), and the JSON with `--json`; it names the server with `--server`, else `cli.server-url` (`HISTMERSION_SERVER_URL` over the user's settings file over `reference.conf`, as master) and sends `HISTMERSION_TOKEN`, else the first non-blank line of the file `cli.token-file` names, as a bearer token, as master; the files are read through `util.storage` (a `${HOME}` substitution in the user's file is not resolved, on the server neither: the layers resolve without the system's variables) | REST, CLI | E36, the row above | proposed (lane 2); the owner may veto |
| `GET /api/config`: every field of `UiConfig` and its parts is stated (G64), the parts' schemas are named `Debounce`, `Time`, `Events`, `MapTiles`, `MapStart` (master: `…Config`, `…UiConfig`); `agentsEnabled`, `plugins`, `baseMapSource`, `mapLanguage` and `buildId` come with the agents, plugins, base map and web areas (`OpenApiContractSuite.uiConfigParts`) | REST, MCP, web | G64; the parts are the record's own | proposed (lane 2); the owner may veto |
| `POST /api/settings` states every field of `Write` (`literalConsent` and `reload` required, G64); with `reload: true` and a change written it answers the reload's report, as `POST /api/config/reload` does, and its warnings no longer name the key (the changed keys are listed beside them) | REST, MCP, CLI | G64; a sentence is not built from data (kernel §4) | proposed (lane 2); the owner may veto |
| `POST /api/config/reload`: the report's JSON is master's; `plugins` stays empty until the plugin host is rebuilt by a reload (M4), and its `errors`/`warnings` are the problems' sentences. A reload that changes only restart-only keys publishes nothing (as master), and those keys keep their running values in the running generation while the settings page shows the file as read (`Layers.keeping`). `POST /api/server/restart` answers master's `Restart`; under no service it is refused as Unavailable (503, case `NoService`) | REST, MCP, CLI | one report record; restart-only keys never reach a rebuilt part | proposed (lane 2); the owner may veto |
| a setting the file writes with a substitution is `locked` on the settings page with a fixed sentence (master's named the key) and a change to it is refused (Conflict); `resolved` stays `null` until the database tuning's automatic parameters come back (M8). The file's `include "name"`s are read through `util.storage` from the configuration directory (nested ones too, each file once) and read again on a reload: an included value applies and is locked as included. An include outside that directory (an absolute path or `..`) is skipped like a missing one (master read any path); `include file(…)`, `url(…)` and `classpath(…)` are left to the HOCON library, as before | REST, MCP, web | a sentence is not built from data (kernel §4); file reads only through `util.storage` | proposed (lane 2); the owner may veto |
| setting the new app adds: `histmersion.personal.list-limit` (master's literal 200, the personal lists' page size when a request names none or one below 1; at most 1000 either way) | settings page, config reference | no constants in code | coordinator 2026-12-05; the owner may veto |
| settings the new app adds (M4 P1, the plugin host): `histmersion.http.user-agent`, `.connect-timeout-seconds` (10) and `.read-timeout-seconds` (60), the server's one outbound HTTP client, opened at start for the whole run (set once: `Restart.Outbound`), `HISTMERSION_HTTP_USER_AGENT`/`_CONNECT_TIMEOUT_SECONDS`/`_READ_TIMEOUT_SECONDS` (master: one client per area, `acquire.*`, `media.*`); `histmersion.plugin-host.call-seconds` (120), the guard's time budget for one call into a plugin, `HISTMERSION_PLUGIN_CALL_SECONDS` (master: no budget) | settings page, config reference | no constants in code; design/plugins.md §3 | lane 2 (M4), proposed; the owner may veto |
| setting the new app adds: `histmersion.personal.note-length` (master's literal 50,000, the longest note in characters after tidying, `HISTMERSION_PERSONAL_NOTE_LENGTH`); a blank note answers Usage `note.Blank`, a long one Usage `note.TooLong` (master: `Missing` and `OutOfRange` with their data); a stored note that is blank or ends in a blank is no `Note.Body` and the data check counts it (`Malformed.UntidyBody`) | settings page, config reference, REST, MCP, CLI | no constants in code; `Note.Body` holds only a tidied text | proposed (lane 1); the owner may veto |
| setting the new app adds: `histmersion.ui.doi-resolver` (master's literal `https://doi.org/`, the address a source page's DOI link starts with, `HISTMERSION_UI_DOI_RESOLVER`) | settings page, config reference, the `/source` page | no constants in code | proposed (lane 1); the owner may veto |
| personal ids are UUIDs on the wire (`format: uuid`), an id that is not one answered as Usage (master: 404); times are instants (`format: date-time`); a mark with no title of its own and no item key is titled by its shape ("A place on the map", "A map view", "A period") where master described its coordinates | REST, MCP, CLI | the domain's `Id` and `Personal.Time`; a sentence is not built from data | proposed (lane 1); the owner may veto |
| a bookmark's target kind and the lists' `kind` filter are the `Kind` enum by reference (master: `string` with an `enum`, or a bare `string` for the filter); a filter word outside it answers Usage; `createdAt`/`updatedAt` are required, a note's `ifUpdatedAt` is a `date-time` (`OpenApiContractSuite.bookmarks`, `.notes`) | REST, MCP, CLI | G115, G64 | proposed (lane 1); the owner may veto |
| MCP at `/mcp` is a projection of the registry: one tool per operation that offers MCP, named by its id, its arguments the REST path captures and query parameters by their names and `body` for a JSON body, the call answered by the same handler as REST (the request is run in process with the caller's headers and connection, so authentication is the same) and, for a catalogue with renderers, as its Markdown. Against master's tools (`server/McpContractSuite.differs`, each difference named with its reason): `ping` is `health`; master's `config` with an `action` is `settings`, `settings_write` (the write's JSON body for `set`/`unset`), `config_reload`, `server_restart`; next's operation `config` (the page's values) is REST and CLI only; `version`, `session`, `about` are tools; `bookmarks` and `notes` take `q` (master: `query`); `notes` takes the item's key as `id` (master: `item`) and one note is the tool `note` (master: `notes` with `id`). A caller is offered only the tools whose operation's permission it holds (features.md §5): `tools/list` lists those, and a call of another tool is answered `Unknown tool` (master listed every tool to everyone and refused the call); `GET /api/commands` likewise lists only the commands the caller may run, each with its permission. A tool is described by its catalogue's guidance where it has one (master's long descriptions for `bookmarks`, `notes` and `note`, with next's argument names; `health` keeps `ping`'s liveness wording), else by its summary | MCP | C5, G72, G69–G71 | proposed (lane 2); the owner may veto |
| reading: the `kind` and `show` filters and every record's `kind` are enums by reference (`Kind`, `Show`), `readAt`/`openedAt` are `date-time`, `ReadMark.read`, `UnreadPage.offset` and a row's `authors` are required, the unread row's schema is `Row` (master: `UnreadRow`); a view, a point or a period answers Usage `NotAnItem`, an event, place, picture or goal Usage `Unreadable` (`OpenApiContractSuite.reading`); as on master, no MCP tool reads or marks them (REST and CLI only) | REST, CLI | G115, G64; an entity's part on its companion (`UnreadPage.Row`) | proposed (lane 1); the owner may veto |
| settings the new app adds: `histmersion.limits.graph.depth` and `.max-depth` (master's literals 2 and 4: the graph's steps when a request names none, and the most it may ask; `HISTMERSION_GRAPH_DEPTH`/`_MAX_DEPTH`); the library's reads need the permission `library.read`, which the bundled `reader` role now holds (`anonymous` does not) | settings page, config reference | no constants in code; every operation names its grant | proposed (lane 1); the owner may veto |
| a source's view (`GET /api/sources/{citekey}/view`, Markdown as text/plain, as master's) is the operation `get_source`, as master's MCP tool was, and the CLI's `get`; the source's JSON operation is `source` (REST and CLI only: an agent reads a source with `get_source`); the view's "Mentioned in articles" comes from research's port `ArticleMentions` (none until M5); a scan shown with `fullText` keeps the figure links as the converter wrote them, where master pointed `figures/…` at `assets/…` and made them absolute under `public-url`: the source's assets are served with media (M7) | REST, MCP, CLI | an area's records come with their owner | decided (coordinator, 2026-12-05) |
| a source's JSON (`GET /api/sources/{citekey}`, operation `source`) answers `source` and `findings`; master's `formatting` (always empty on a read: only a write's answer filled it) arrives with the checks (M4) and `illustration` with media (M7); a finding carries no id, as master's answer did not | REST, MCP, CLI | an area's records come with their owner | decided (coordinator, 2026-12-05) |
| library reads (passages, citekeys, source aliases, neighbors, graph, contradictions): the closed vocabularies (an edge's kind and direction, a source's status, a neighbor's target, a creator's kind, surface and runner) are enums by reference; `Neighbor.target`, `Graph.Node.depth` are required, `Neighbor.createdAt` a `date-time`; the schemas are named by the record's parts (`Neighbor`, `Node`, `Link`, `Row`, `Contradictions`, `Passages`, `Hit`, `Span`; master: `NeighborRow`, `GraphNode`, …); an unknown `kind` filter word answers Usage; a citekey or a year the library cannot hold answers Usage `Malformed`; `citekeys` and `source aliases` are CLI commands (master had none). Until research's `Articles` (M5) a neighbor that names an article is `unresolved` with no title (`OpenApiContractSuite.library`) | REST, MCP, CLI | G115, G64; an entity's part on its companion | proposed (lane 1); the owner may veto |
| the `/source/{citekey}` page (`library-surface` `page.SourcePages`, served by `server/ServerPages`): master's page, byte for byte where the parts exist (`PagesOracleSuite`, the read equivalence in `m3/acceptance.md` §6), except: a text's apostrophe is written `&#39;` (next's `html"…"` escapes it in every splice; a browser shows the same); the formatting notice waits for the checks (M4); the article parts (citing articles, a `[[slug]]` naming an article, an article neighbor) come from research's ports (M5; until then a mention is listed by its slug and an article link is marked unresolved); the figures' addresses (`/source/{citekey}/assets/…`) are master's but the assets are served with media (M7); the shell carries no favicon, no `theme.js` and no web bundle (the page's hover previews, windows and `n` key wait for the web's page script, M10), its stylesheet is `/web/style.css?v=<build>`, and it is served under the pages' `Content-Security-Policy` (`WebPage.policy`, which blocks an image from another site where master's allowed one); the page needs `library.read` (master: any admitted caller); a DOI links under `histmersion.ui.doi-resolver` (master's literal `https://doi.org/`) | web | no constants in code; one markup type; an area's parts come with their owner | proposed (lane 1); the owner may veto |
| contradictions: the disputed sources no disagreeing edge touches follow the edges' rows in citekey order (byte order); master listed them in the order Postgres happened to return them (its query had no `ORDER BY`), so the two answers hold the same rows, only that tail ordered differently (the read equivalence on the copy, `m3/acceptance.md` §5) | REST, MCP, CLI | a list's order is stated, never the store's | proposed (lane 1); the owner may veto |
| library tools: `get_source`, `passages`, `neighbors`, `graph`, `contradictions` answer master's Markdown, rendered from the operation's answer (`LibraryMarkdown`); their arguments are the REST names (`passages` takes `q`, master `query`; `neighbors` takes `kind`, repeated, master `kinds`), an array argument being the query parameter repeated; `get_source` takes master's `citekey`, `fullText`, `section`, `heading`, `offset`, `chars`; `neighbors` heads its answer `### Sources` and `contradictions` `### N contradiction(s)` without the citekey asked, and an empty answer does not name it, because a tool's Markdown is rendered from the answer alone (the answer names no citekey asked); `neighbors`' description no longer names the two sections master's answer never had; `citekeys` and `source_aliases` are REST and CLI only (master offered neither tool); a whole-number coordinate shows as `40.0` everywhere (master on the JVM; the browser wrote `40`); the CLI prints the library's answers as the same Markdown (`McpContractSuite.differs`, `LibraryOracleReplay`) | MCP | one implementation per operation; Markdown from the wire | proposed (lane 1); the owner may veto |
| the library's checks list their items in code-point order of citekey, finding id, tag, author and DOI or hash key (master's projections ordered by the database's collation); a dangling edge's or a short target's items order by kind and target, not by the rendered sentence; the stale bodies' re-cut skips a source that fails and counts it as not re-cut, as master's did, but logs nothing until M8's runner reports it | REST, MCP, CLI (`lint`, M8) | a list's order is stated, never the store's (`m4/acceptance.md` W4a) | proposed (lane 1); the owner may veto |

The `openapi.json` comparison (`server/OpenApiContractSuite`, against an excerpt of master's file at the pinned commit,
`contract/master-4bbd94b98/openapi.json`: the compared paths and their schemas) lists every difference as one line: those
above, those of G64 (`statedFields`), and the ones still to close (`notYet`: `Problem.data` until a Kindlings release gives its JSON AST a schema (kubuszok/kindlings#415), and About's parts whose areas are not on `next` yet: `counts`, `lastBackup`, `lastBackupAgeSeconds`, `agentLease`, `plugins`, `storage`, `upstreams`, `acquireRecheck`, whose schemas the excerpt adds when they are served). Closing one deletes its
line; a new difference fails the suite. A request that does not decode is answered as an `Error` with outcome `Usage`
(`operations.registry.Undecodable`), and the document describes the operations as declared
(`Registry.documented`), so it shows that `Error` only where an operation has an input that can fail, as master's does.
