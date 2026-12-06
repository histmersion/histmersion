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
| CLI commands rendered from server descriptors; Calibre commands become the collection's operations | CLI | #135 (E36) | needed |
| problem answers carry the new areas' problem cases | REST, MCP, CLI `--json` | G60 | needed |
| wire records without defaults (every field stated) | REST | G64, #165 | needed |
| settings the new app adds: `histmersion.db.instance-lock-space` and `histmersion.db.instance-lock-server` (the advisory lock's two keys, master's constants `0x4853544d` and `1`, `HISTMERSION_DB_INSTANCE_LOCK_SPACE`/`_SERVER`); `SettingsContractSuite.added` lists exactly these; and the roles `histmersion.people.roles.owner` (`["*"]`), `.reader` (`[\"instance.read\", \"settings.read\", \"catalogue.read\"]`) and `.anonymous` (`["instance.read"]`), `HISTMERSION_ROLES_OWNER`/`_READER`/`_ANONYMOUS`, an open block (`features.md` §5: a role is data in settings), with `auth.trusted-as` naming the role a trusted or keyed request acts as | settings page, config reference | no constants in code (AGENTS.md *Configuration*) | coordinator; the owner may veto |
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
| settings the new app adds: `histmersion.periods.min-year` (-3000000) and `histmersion.periods.max-year` (2100), the bounds an imported PeriodO period's span must lie within or the period is skipped (OutOfRange), where master kept two private vals; `HISTMERSION_PERIODS_MIN_YEAR`/`HISTMERSION_PERIODS_MAX_YEAR`; `SettingsContractSuite.added` lists exactly these | settings page, config reference | no constants in code (AGENTS.md *Configuration*) | proposed (lane 3, #392); the owner may veto |
| an open-access fetcher names its copies (`Elsewhere`) and the server downloads them itself: https only, every address of the host public (no loopback, private, link-local, CGNAT, multicast or documentation range), each redirect judged alike, at most five; the new setting `histmersion.acquire.download.max-bytes` (200 MiB) bounds a copy. Master's plugins downloaded any URL, http too, over their own client | acquisition chain, config reference | plugins keep fixed-host grants; no plugin reaches the open web | coordinator 2026-12-05 (option c); the owner may veto |
| the setting `histmersion.acquire.landing.max-head-bytes` (400000) bounds the HTML prefix of a landing page that `oa-landing` parses; master's plugin read the whole page | acquisition chain, config reference | the response itself stays bounded by the host's page limits | coordinator 2026-12-06 |
| settings the new app adds (M4 P1, the plugin host): `histmersion.http.user-agent`, `.connect-timeout-seconds` (10) and `.read-timeout-seconds` (60), the server's one outbound HTTP client, opened at start for the whole run (set once: `Restart.Outbound`), `HISTMERSION_HTTP_USER_AGENT`/`_CONNECT_TIMEOUT_SECONDS`/`_READ_TIMEOUT_SECONDS` (master: one client per area, `acquire.*`, `media.*`); `histmersion.plugin-host.call-seconds` (120), the guard's time budget for one call into a plugin, `HISTMERSION_PLUGIN_CALL_SECONDS` (master: no budget) | settings page, config reference | no constants in code; design/plugins.md §3 | lane 2 (M4), proposed; the owner may veto |
| settings the new app adds (M4, the Calibre plugin): `histmersion.plugin-host.tools.calibredb` and `.sqlite3`, each with `time` (milliseconds; 20000 and 10000), `output` (bytes, 16777216) and `grace` (milliseconds, 250), `HISTMERSION_PLUGIN_HOST_TOOLS_<TOOL>_TIME`/`_OUTPUT`/`_GRACE`: the bounds of the one program run a granted tool may make (master's plugin ran them unbounded) | settings page, config reference | a plugin's process is bounded by the host | coordinator 2026-12-06 |
| a default the new app drops: `histmersion.db.url` has none (master: `jdbc:postgresql://localhost:5432/histmersion`, the live database's address); the server does not start until it is set (the file or `HISTMERSION_DB_URL`; a blank one counts as unset), naming the key; `--self-check` fails if `reference.conf` gives it a default; `SettingsContractSuite.withoutDefault` lists exactly this key. The installers (M11) write it into the user file | settings page, config reference, start | a misnamed block (`database { … }`) fell back to the live database (lane 2's end-to-end run, 2026-12-05) | owner 2026-12-05 |
| an unknown key under `histmersion { … }` in the user file refuses the start, and a reload, naming every such key (`Setting.Problem.Undeclared`, "… is no setting: the settings are not read with a key they do not know"); master logged a warning and ignored it (B7 made it an error only for keys that switch a protection off). A key outside the root stays a warning. An unknown key in a plugin's block leaves that plugin `Failed` with `UnknownSetting` (master: noted); the environment layer reads only the variables the settings declare, so it cannot add a key | start, reload, settings page, plugins | same | owner 2026-12-05 |
| personal ids are UUIDs on the wire (`format: uuid`), an id that is not one answered as Usage (master: 404); times are instants (`format: date-time`); a mark with no title of its own and no item key is titled by its shape ("A place on the map", "A map view", "A period") where master described its coordinates | REST, MCP, CLI | the domain's `Id` and `Personal.Time`; a sentence is not built from data | proposed (lane 1); the owner may veto |
| a bookmark's target kind and the lists' `kind` filter are the `Kind` enum by reference (master: `string` with an `enum`, or a bare `string` for the filter); a filter word outside it answers Usage; `createdAt`/`updatedAt` are required, a note's `ifUpdatedAt` is a `date-time` (`OpenApiContractSuite.bookmarks`, `.notes`) | REST, MCP, CLI | G115, G64 | proposed (lane 1); the owner may veto |
| period reads are gated by `catalogue.read`, where master was public to anyone using the app: the `reader` role holds it, `anonymous` does not (it stays as the library anonymous access is) | REST, MCP, CLI | G69-G71 (reads are gated); the web timeline presets were readable without signing in | coordinator 2026-12-06, recorded in #390 |
| the periods records on the wire: `POST /api/periods/seed`'s `replace` is the enum `true`/`false` (master: a boolean defaulting to false); `POST /api/periods/import`'s `dataset` is the enum `seed`/`local` (master: an optional string); a period's `preset` and a skipped definition's `reason` are enum schemas by reference (master: inline string enums); the span's schema is named `Span` (master: `Period`); `Detail` and `ImportResult` state every field (G64: `children`; `roots`, `presets`, `skipped`, `skippedCount`, `removed` required); the periods operations describe their query parameters (`OpenApiContractSuite.periods`) | REST, MCP | G115, G64, E-PREFIX | proposed (lane 3, #399); the owner may veto |
| the places reads on the wire (`OpenApiContractSuite.places`): the places operations describe their query parameters, where master's did not; `Detail` and the records state every field (G64: `contested`, `footprints`, `links`, `types`, `hasBoundary`, `descriptions`, `timeBasis`, `locationPrecision`, `media`, `record` required in `Detail`; `contested`, `dating` in `Summary` and `Hit`; `role`, `period` in `Footprint`; `relation` in `Link`; `lang`, `source` in `Description`; `designations`, `periods`, `registers` in `Record`; `contested` in `TreeRow`); `dating`, `timeBasis` and `locationPrecision` are enum schemas by reference (master: inline string enums); a footprint's `period` is the nullable `Period`, where master's required `start` and `end`; `accuracyM` is `double` (master: `float`); the schemas are named `Detail` (master: `PlaceDetail`), `ManualName` (master: `ManualPlaceName`), `Media` (master: `MediaThumb`), `Creator` (master: `Creation`, with `agent` a plain string where master referred to `Agent`) | REST | G64, G115, E-PREFIX; the parts are the record's own | proposed (lane 3, #412); the owner may veto |
| a place `merge` or `rename` with a malformed `into`/`to` answers 400 `MalformedId`, where master answered 404 `NotFound` | REST, MCP, CLI | the id shape is checked at the boundary with one problem case | proposed (lane 3, #429); the owner may veto |
| the places tools: master's one `places` tool (`query`/`name`/`id`/`asOf`/`limit`) is next's `places` (the search, taking `q` where master's tool said `query`, no `name` alias, no `id`) and `place` (one place by id, master's `places` with `id`); `place_names` takes `place` (master's `placeId`) and lists the hand-added names — master's tool also added a name (`name`, `lang`) and removed one (`remove`), which next serves as the tools `place_name_add`/`place_name_remove`; master's `place_override` (list and write) is next's `place_overrides` (list) and `place_override` (the write); `add_place` is the write as master's tool was; `places_geo`, `place_children`, `place_tree`, `place_footprints`, `place_links` are new tools, one per read operation (`McpContractSuite.differs`) | MCP | one tool per operation (C5); the place writes are S3 | proposed (lane 3, #412); the owner may veto |
| the places' hand-curated writes (`add_place`, `place_name_add`, `place_name_remove`, `place_override`, `place_merge`, `place_remove`, `place_rename`, `site_types_refine`) each require the `catalogue.write` permission (`Granted.CatalogueWrite` on the controllers and the services; `ListenerSuite` adds a place over HTTP as the owner and is refused 403 to the reader) — master's MCP tools wrote with no separate permission; `add_place`, `place_name_add`, `place_name_remove` and `place_override` are on MCP too, as master's tools were, the other four stay REST and CLI only | REST, MCP, CLI | C5: an operation declares the surfaces it is served on; writes gate on the permission (G69-G71) | proposed (lane 3, #429); the owner may veto |
| the places' write bodies carry no `createdBy`/`via`: the creator is derived from the authenticated principal, and persons and the local CLI alike map to `Creator.Manual(Unrecorded)`, as in periods — neither the person nor the surface is recorded — where master's `Add`/`OverrideSet` bodies carried them (`OpenApiContractSuite.placeWrites`) | REST | the principal is the only source of attribution (G69) | proposed (lane 3, #429); the owner may veto |
| the places' write answers: `NameChanged` states `wasImported`, where master's did not; `Renamed` (master's `LabelRenamed`) names the one entity kind `place` and requires `rewritten`, the labels the referrers rewrote; `Add`'s `names` is a nullable array (master's: required array); `OverrideSet`'s `reset` is a nullable boolean (master's: boolean); the request schemas are named `AddBody`/`NameBody`/`OverrideBody`/`MergeBody`/`RemoveBody`/`RenameBody` (master: `Add`/`NameAdd`/`NameRemove`/`OverrideSet`/`MergeIn`/`RemoveIn`/`LabelRename`) (`OpenApiContractSuite.placeWrites`) | REST | the write answers say what the hand-curated write touched; G64's stated fields | proposed (lane 3, #429); the owner may veto |
| `POST /api/site-types/refine` answers 200 with `{pending, job, applied}` (pending 0, applied false) — the named stub `siteTypesRefineStub`; master answered 202 with a `JobInfo` and took a request body (`OpenApiContractSuite.placeWrites`) | REST, CLI | the real refine job is deferred to the plugin slices S6/S7 (coordinator decision, #446); until then the stub answers pending 0, applied false | proposed (lane 3, #429, #446); the owner may veto |
| a place `rename` rewrites the referrers through the `Referrer` registry (`PlaceReferable` for bookmarks and notes, `PlaceSourceReferrer` for sources, registered per M4 W3), not the cross-area rows directly; until the corpus areas land (S8/S9), `rewritten` lists what the registered referrers rewrote | REST, CLI | G102: no dangling reference after a rename; one registry | proposed (lane 3, #423); the owner may veto |
| a place `override` does not re-materialise the findings: `OverrideChanged.unlocated` and `Gone.unlocated` answer 0 until the corpus lane (S8), where master recomputed the place's findings on an override | REST, CLI | the findings come with the corpus | proposed (lane 3, #423); the owner may veto |
| the places' write refusals answer the new `place` problem cases (`MissingField`, `UnknownKind`, `MalformedId`, `PointOutOfRange`, `InvertedPeriod`, `Claimed`/`Clash`, `AlreadyExists`, `Aliased`, `MissingName`, `NameByHand`, `PointOnly`, `Referred`/`Reference`, `NoOverride`, `Inconsistent`, `TooLong`, `BadLang`) as `{group, case, text}` with no `data` object, like every problem answer (`OpenApiContractSuite.problemData` until kubuszok/kindlings#415) | REST, MCP, CLI `--json` | G60; the wire `Problem` carries no data yet | proposed (lane 3, #423); the owner may veto |
| the gazetteer's operations on the wire: `GET /api/places/sources`, `POST /api/init`, `POST /api/places/load`, `POST /api/places/fetch`, `POST /api/places/import`, `POST /api/places/rebuild`, `POST /api/places/build-hierarchy` and `GET /api/jobs/{id}`; on MCP only `places_sources` and `job` are tools, the gazetteer's writes are REST/CLI only (`McpContractSuite.differs`; `OpenApiContractSuite` once the gazetteer is served) | REST, MCP, CLI | one tool per operation that offers MCP (C5); the gazetteer's writes are REST and CLI only (S4) | proposed (lane 3, #438); the owner may veto |
| the gazetteer's folders are read only through `util.storage`, at master's paths: the extracts at `places.sources.dir` (`HISTMERSION_GAZETTEER_DIR`, default the XDG cache directory `histmersion/gazetteer`), the manifest at `<data dir>/<places.sources.manifest>` (default `manifest.json`), the LPF drop at `places.sources.lpf-dir` (`HISTMERSION_GAZETTEER_LPF_DIR`, default `<data dir>/gazetteer/lpf`) and the seed at `places.seed-dir` (`HISTMERSION_PLACES_DIR`, default `db/places`); a pinned extract with a download url is not fetched (the grants are none: the extracts are not hosted), the load fails with `ExtractMissing` naming the file, its sha256 and where to put it | server | file reads only through `util.storage`; no network fetch without a granted host | proposed (lane 3, #438); the owner may veto |
| the gazetteer's wire paths — a source's `file` and a problem's `at` — are the storage mount names (`GazetteerExtracts/<file>`, `GazetteerDrop/<file>`, `GazetteerFolder/…`, `GazetteerSeed/…`), not the host paths master showed | REST | file reads only through `util.storage`; the mount name is the path | proposed (lane 3, m6-s4-4); the owner may veto |
| a job's `problems` on the wire are `{group, case, text}` entries with no `data` object, like every problem answer, and the loader's damage for an unreadable file is the constant `not a JSON document` (or the JSON reader's kind), not the exception's message | REST, MCP, CLI `--json` | the wire `Problem` carries no data yet (kubuszok/kindlings#415); no exception messages out of the boundary | proposed (lane 3, #438); the owner may veto |
| the point-area kinds the loader prunes are the server's default set, not the `places.point-area-kinds` setting's string (not parsed yet) | server | settings strings are parsed at the boundary (S4 defers it) | proposed (lane 3, #438); the owner may veto |

| a periods search `from`/`to` that is not a historical year (0, or outside -5000000..1000000) is answered 400 with outcome `Usage` and the reason, where master accepted any long and filtered | REST, MCP, CLI | the bound is part of the wire year type | proposed (lane 3, #392); the owner may veto |
| the CLI's `periods import <file>` and `periods seed --file <file>` read the file on the CLI side and send its text as the import's `text/plain` body, as master's CLI did; `--body` still sends the operation's body | CLI | file reads only through `util.storage`, on the caller's side | proposed (lane 3, #392); the owner may veto |
| MCP at `/mcp` is a projection of the registry: one tool per operation that offers MCP, named by its id, its arguments the REST path captures and query parameters by their names and `body` for a JSON body, the call answered by the same handler as REST (the request is run in process with the caller's headers and connection, so authentication is the same) and, for a catalogue with renderers, as its Markdown. Against master's tools (`server/McpContractSuite.differs`, each difference named with its reason): `ping` is `health`; master's `config` with an `action` is `settings`, `settings_write` (the write's JSON body for `set`/`unset`), `config_reload`, `server_restart`; next's operation `config` (the page's values) is REST and CLI only; `version`, `session`, `about` are tools; `bookmarks` and `notes` take `q` (master: `query`); `notes` takes the item's key as `id` (master: `item`) and one note is the tool `note` (master: `notes` with `id`); master's one `periods` tool is next's `periods` (the search, taking `q` where master's tool said `query`) and `period` (one period by id, master's `periods` with `id`) (`McpContractSuite.differs`). A caller is offered only the tools whose operation's permission it holds (features.md §5): `tools/list` lists those, and a call of another tool is answered `Unknown tool` (master listed every tool to everyone and refused the call); `GET /api/commands` likewise lists only the commands the caller may run, each with its permission. A tool is described by its catalogue's guidance where it has one (master's long descriptions for `bookmarks`, `notes` and `note`, with next's argument names; `health` keeps `ping`'s liveness wording), else by its summary | MCP | C5, G72, G69–G71 | proposed (lane 2); the owner may veto |

| A4 draft queue additions record `Manual(Unrecorded)` until transport-origin provenance is lent by the registry; master accepted `createdBy` / `via` and recorded the REST surface. The shared catalogue exposes the acquire operations with body inputs as in M2 | REST, MCP, CLI | current handler API lacks transport provenance; `rewrite/m4/a4-worklist.md` lists the unfinished input port | proposed, incomplete (lane 2, 2026-12-06); owner review required |
| A4 draft candidate-watch `lastError`, when present, is a non-empty vector of wire problems instead of master's single collapsed problem; every stored problem and its structured data remains retained. Production research-state/history reads are Unavailable until the actual fetch generation and the remaining state ports are connected | REST, MCP, CLI | keep every problem; do not invent a generation or report a complete research state before its ports exist | proposed, incomplete (lane 2, 2026-12-06); owner review required |

The `openapi.json` comparison (`server/OpenApiContractSuite`, against an excerpt of master's file at the pinned commit,
`contract/master-4bbd94b98/openapi.json`: the compared paths and their schemas) lists every difference as one line: those
above, those of G64 (`statedFields`), and the ones still to close (`notYet`: `Problem.data` until a Kindlings release gives its JSON AST a schema (kubuszok/kindlings#415), and About's parts whose areas are not on `next` yet: `counts`, `lastBackup`, `lastBackupAgeSeconds`, `agentLease`, `plugins`, `storage`, `upstreams`, `acquireRecheck`, whose schemas the excerpt adds when they are served). Closing one deletes its
line; a new difference fails the suite. A request that does not decode is answered as an `Error` with outcome `Usage`
(`operations.registry.Undecodable`), and the document describes the operations as declared
(`Registry.documented`), so it shows that `Error` only where an operation has an input that can fail, as master's does.
