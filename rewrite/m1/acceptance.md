# M1 acceptance (2026-12-04, lane 1; audited against `next` on 2026-12-12)

The current product pin is GraalVM CE 25.6 / JDK 25.0.5.1; earlier native runs below retain their measured versions.

The M1 row of `../roadmap.md`, item by item: the evidence that it holds on `next`, what is in flight, and what is
missing and why. "CI" is the `next` workflow, as in `../m0/acceptance.md`.

Status on 2026-12-12: every criterion is met; `merge_*` belong to M8. `util.log` landed with its data check of `log_*`
(§3): backups carry no log rows, so the check reads the live journal, whose lines are the table's `event` documents, and
its reader is proved on a scratch database. Of the scope, the CLI's job following is missing; the 14 `notYet`
differences of the instance operations wait for the areas that own them (§4).

## 1. The acceptance criteria

| criterion | evidence | state |
|---|---|---|
| `settings.json` matches | `SettingsContractSuite` (util-settings-config): master's 706 settings unchanged and in order; the settings the new app adds are listed once (`added`, `../migration.md` §6) | met; the settings page's operations are served over the registry (§4) |
| the instance operations of `openapi.json` match | lane 2: the instance and settings operations served over the registry (#253, on `next`); `OpenApiContractSuite` compares them with master's document (#258) | met with 14 `notYet` differences, each waiting for the area that owns it (§4: `Problem.data`, About's and UiConfig's master-only parts); the rest `intended` (`../migration.md` §6) |
| the new server starts on a restored live copy and Flyway applies nothing | §2 | met: the native server binary served the instance and settings operations on the copy, Flyway applied nothing |
| the data check reads every row of the util tables | §3 | met for jobs, identity and the log (and personal, ahead of M2); `merge_*` are M8's |
| the jobs' lifecycle table is proved | `util-jobs-verified`: M-VERIFY proves `Stage` (201 verification conditions valid with the stack of #245); `StageLawSuite` runs the shipped bytecode | met |

## 2. A restored live copy: Flyway applies nothing

The copy: the live backup `histmersion-20261204T204939Z.dump` (8.4 GB, taken by the owner), restored by
`scripts/dev/data-check.sh <dump> 55473 jobs bookmarks notes read_marks ui_seen instance uid_aliases tombstones
alias_tombstones` into `histmersion_datacheck_test` on the test cluster: the whole schema, the data of the tables listed
and the Flyway history. The code: the head of the stack #241 → #244 → #245 → #254 (`m2-personal-db` 4478ac99f).

- History: versions 109 110 111 112 113 115 116, the chain `next` ships, in the same order.
- Schema: equal to a fresh migrate of those versions except three extensions the live database carries and the chain
  never creates (`fuzzystrmatch`, `postgis_tiger_geocoder` in schema `tiger`, `postgis_topology` in schema `topology`,
  with the schemas `tiger`, `tiger_data`, `topology`). Nothing of the chain or the code uses them; they come with the
  live cluster's PostGIS install, not with Histmersion.
- `Database.open` on the copy (the instance lock taken), then `migrate()`: history 7 rows, highest rank 7 before;
  `Right(116)`; 7 rows, highest rank 7 after. Flyway applied nothing.

### The server binary on the copy (2026-12-05)

The same backup restored again the same way (history 109 110 111 112 113 115 116; the schema differs from a fresh
migrate only by the three extensions above). The binary: `server/nativeHello` on macOS with the pinned GraalVM CE
25.5, built from `m1-db-open` 85a38354e (#263, on `next` 9d0714aec with lane 2's server shell #253 and the stack
#244 → #245 → #254 below it), started with `HISTMERSION_DB_URL` on the copy, an empty configuration directory and
port 18473.

- Flyway: "Successfully validated 8 migrations", "Schema "public" is up to date. No migration necessary." History
  7 rows, highest rank 7, version 116 before and after.
- The instance lock: one granted advisory lock held by the session named `histmersion-server` on the copy while it
  served.
- `GET /api/version` `{"name":"Histmersion","version":"next"}`, `GET /api/health` `{"status":"ok","db":"ok",
  "schemaVersion":"116",…}`, `/api/session` and `/api/settings` 200.
- Stopped with SIGTERM (exit 143); the copy and the fresh database were dropped afterwards.

The same binary against an unreachable database logs `DatabaseProblem.Unreachable` with HikariCP's cause and no stack
trace (#263).

## 3. The data check on the restored copy

Every row read through the stored shapes the new code reads them with (`JobTable`, `IdentityTables`,
`PersonalTables`, `SeenService.marks`), fetch size 500:

| tables | read | apart | refused / unreadable |
|---|---|---|---|
| `jobs` (one-piece jobs; agent runs counted apart, M9) | 1338 | 10329 agent runs | none (`refused` and `unreadable` empty: every status, every `jobs.error` entry, every `creator`) |
| `instance`, `uid_aliases`, `tombstones`, `alias_tombstones` | 1 origin, 0 aliases, 154 tombstones, 0 removed aliases | — | none |
| `bookmarks`, `notes`, `read_marks` | 0, 0, 3 | 0 removed | none |
| `ui_seen` | 5 boards | — | none |

The V113 copy of the same check had 118 `jobs.error` arrays whose entries were Stored.Unrecognised 65,
Run.Interrupted 27, Run.Draining 21, Run.Halted 4, Unclassified.Unclassified 1; all are read now (#244).

The log (`util.log`, 2026-12-12): `LogTables` reads every row of `log_events` (the `event` document through the
stored shape, and its `kind`, `problem`, `subjects`, id, time and trace columns against it), `log_writes` and
`log_counts` (each `op` against the vocabulary), naming each column it cannot read; `LogTablesDbSuite` proves it on a
scratch database (a foreign kind, a row whose columns disagree with its document, an unknown `op`). A restored copy
holds no log rows: every backup leaves them out (`pg_restore -l` of `histmersion-20261212T025347Z.dump` lists no
`TABLE DATA` for `log_*`), so the copy's check reads nothing. The rows' documents are the lines the server also
appends to its journal, under the same ids: the stored shape read all 1 641 327 lines of the live journal (37 files,
2026-11-23 to 2026-12-12: RequestAnswered 224 648, Written 1 094 163, ToolCalled 132 219, WritesCounted 104 898,
ProviderCalled 85 328, RequestsCounted 71), with none unreadable.

Not checked, and why: `merges`, `merge_*` (util.data, M-later); they get their row here when their stored shapes exist.

## 4. Lane 2: the operations runtime and the three shells (2026-12-05)

The lane-2 items of the M1 row, on `next` 9f7025209 and the chain #292 → #294 → #296 → #297 above it.

| item | evidence | state |
|---|---|---|
| operations runtime: registry, REST projection, decode failures | `operations` (`Registry`, `Undecodable`, `Answers`): `RegistrySuite`, `UndecodableSuite`, `AnswersSuite` | met for REST |
| authentication (G69–G71) | `ServerAuthentication`: the connection's address, `Forwarded`/`X-Forwarded-*`, Host and Origin checks and the bearer key through `Access`, the trusted network's role (`people.roles.*`) through `ServerPolicy`; `ListenerSuite` over HTTP | met for the owner on a trusted network and the bearer key; run tokens, personal access tokens, session cookie + CSRF and the local token file wait for their milestones (`design/features.md` §5) |
| `Granted`, permissions | `Grant`/`Authorizer` mint `Granted[P]`; every handler lends its grant; the wire declares each operation's permission (`Requires[P]`, #294) and `SettingsHandlersSuite` holds every settings handler to its declaration and the names to `Grant.all` | met for instance, settings and personal (`MarksHandlersSuite` holds every personal handler to its declaration; the personal catalogue is `Rendered` too: `PersonalMarkdown`, master's lines, for the CLI and MCP); the generated operation → permission table and the full G70 matrix come with the larger catalogues |
| `/api/session` | `InstanceOperations.Session`: principal and permissions; the web page derives its entitlements from it | met |
| server shell: version, health, about, config, settings, restart, reload | `InstanceOperations` and `SettingsOperations` served over the registry; `OpenApiContractSuite` compares the twelve paths with master's document: every difference is `intended` (recorded in `migration.md` §6) or `notYet` | met, with `notYet` 14: `Problem.data` (2), About's master-only parts (8: acquireRecheck, agentLease, counts, lastBackup, lastBackupAgeSeconds, plugins, storage, upstreams) and UiConfig's (4: agentsEnabled, baseMapSource, mapLanguage, plugins); each arrives with the area that owns it (backups, plugins, agents, library, basemap). `buildId` is served (the web build's id, ADR 0015 on master) |
| CLI shell from descriptors | `GET /api/commands` → `cli-kernel` `Invocation`/`Shell`, master's words (#291), exit codes from outcomes; answers printed as the catalogue's Markdown, `--json` the JSON (#297); the native CLI ran `version`, `health`, `session`, `config get`, `config reload`, `bookmarks list` against the native server | met; `cli.server-url` and `cli.token-file` are read from the user's settings file through `util.storage` (#299 the edge, with E-LIB refusing a JDBC driver, pool or Flyway on the CLI's class path; then the use): the native CLI read both and was let in by the server's API key from the token file, refused with a wrong `HISTMERSION_TOKEN` (exit 2) and without a key (exit 2). Job following (2026-12-12): `cli.JobFollowing` follows the jobs `init`, `places load`, `places fetch` and `basemap fetch` start (typed: only an operation answering `JobInfo` can be listed) over `jobs show`, unless `--no-wait` (`Shell.Options`, `Shell.Following`); bounded as ADR 0014 says, by `cli.follow-timeout-seconds` and the added `cli.follow-poll-millis`, `.follow-backoff-seconds`, `.follow-failed-polls` (`CliConfigSuite`, `SettingsContractSuite.added`, `../migration.md` §6); `JobFollowingSuite` drives the real `Shell` over the catalogue's own command descriptors with a scripted server and an injected pause, no sleep: done exits 0 after 1 s polls, failed exits 7 with its problems, a 503 or an unreachable server is asked again after 1, 2, 4 s, five failed checks or the timeout exit 8 with the last state, a refused check its own code, `--no-wait` and `--json` as master. Not run against a live server and native CLI yet |
| web shell: routing, request type, entitlements, CSS generation | #292 (E-RAWREQ, E-STYLE, E-HTML, E-STYLESHEET with canaries) and #294: `Request`/`Loaded`/`Fetcher`, `Entitlements`/`Allowed[P]`, `Addressed`/`Router` with every inventory place and section, `style.Class`/`Token` generated from `style.css`; the server answers the page on each path with a CSP and the assets under `/web/`, in the JVM and the native binary | met; the session cookie with its token (G106, owner-only: `SessionSuite`; the native binary issued, opened and proved sessions with `javax.crypto.Mac` and no added metadata, 2026-12-05) and the key gate for networks that need the key, the build-id reload since, `HtmlSink` and `Html.sanitised` (`SanitisedSuite`, `SanitisedPropertySuite`); M10: the hash state, budgets; the page was checked over HTTP and by unit suites, not in a browser |
| MCP | `Registry.tools`/`Registry.mcp` (Chimp at `/mcp`): every operation that offers MCP is a tool, its call run in process through the REST endpoints (`InProcess`), so the handler, authentication and decode failures are REST's; answers are the catalogue's Markdown (`Rendered`, given the operation's input read back from what the call asked: `Asked`, so a header can name the citekey asked; the JSON when that input cannot be read), JSON for a catalogue without renderers; `ToolSuite`, `McpSuite` (tools/list, calls, a refusal as `isError`), `McpContractSuite` (every difference from master's `mcp-tools.json` named, `migration.md` §6) | met for the instance, settings and personal tools; each catalogue's operations declare their permission (`Catalogue.declare` takes only an operation that `Requires` one), `tools/list` and `GET /api/commands` list only what the caller's permissions allow (`McpSuite`, `ListenerSuite`, `RegistrySuite`), and tools carry master's long descriptions where the catalogue gives guidance (`McpContractSuite`); the session's list of the operation ids the caller may call landed with #313 (`GET /api/session`, `../migration.md` §6) |
