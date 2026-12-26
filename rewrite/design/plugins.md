# Plugins

What stays from today (ADRs 0001, 0003, 0008, 0011, 0078): one `Plugin` service found by
`ServiceLoader`, typed per-plugin config with secret references, staged registries, per-jar reachability metadata, the
relink kit with pre-flight and rollback, JVM mode, optional GPG provenance, the testkit on the real host, the install's
Maven repository, plugins never shade. What changes is the authority a plugin gets and the surface it sees.

## 1. The SPI surface (G87, G99, #134)

- `plugin-api` depends on `newtype`, Iron, the Scala library, Kindlings' JSON AST and jsoniter core: no kernel
  problems or upstream services. Its newtypes are its own (`Pure`); the host converts them (chimney-iron, same names).
  The owner-approved JSON libraries stay behind the API's own value wrappers.
- **Its own small error type** (E38): `PluginFailure` = `Unreachable | RateLimited(retryAfter) | Refused(reason) |
  NotFound | Invalid(field) | Broken(kind)`, with the fetcher's typed `Miss`/`Refused` answers of ADR 0119. The host's
  guard translates a `PluginFailure` into the area's problem.
- The SPI surface is generated from `plugin-api`'s public signatures (as `plugin-api-api.txt` is today) and stored under
  the SPI version; a surface that changes without a version change fails the build (G99). Before the first release the
  version moves freely (owner, 8 Nov); MiMa starts at the release (#86).
- Kinds: source fetcher, source collection (with `options` as data, #135), event catalogue, gazetteer source, media
  collection, AI provider (HTTP), AI runtime (command line, SPI-9: `ai-claude-code`, `ai-codex`, `ai-opencode`, G40),
  secret vault, and reserved for after the cut-over: OCR provider (#107), notification sink (#95).

### Safe plugin migration (owner and coordinator decisions, 2026-12-06–07)

D17 requires a capture-checked SPI with honest generation retention and a new SPI generation. First-party plugin
main sources and the upstream parts those plugins use must compile with safe mode, separation checking and
explicit nulls. First-party plugin and used-upstream test sources get capture checking, separation checking and
explicit nulls, with safe mode absent so they can use the host testkit and test framework. Generate the policy in
`project/enforcement` and verify it by LoadCheck against the effective Compile and Test options. The replacement plugin template must adopt the same policy.

The safety spike on `origin/spike-safety`, `rewrite/spikes/safety.md` §4 and §7.5, demonstrates the language flags
on the pinned compiler without `-experimental`; a positive ordinary external consumer must preserve that publication
property. This supersedes the publication argument for leaving the SPI unchecked in `capabilities.md` §6.

Registration deliberately retains authority: fetchers, vaults and collections may keep their plugin's HTTP, files
or processes for their generation. Registry parameters, host storage, retained helper parameters and deferred
`AfterCopies` fallbacks must expose those captures. A successful abstract SPI compile is insufficient: the real
retaining implementation and its adapters must compile together. The scoped generation design below replaces the
formatter-blocked capture-set-member proposal.

Only `plugin-api` main sources form the reviewed trust category for `scala.caps.assumeSafe`. Generated placement
and configuration identify that category; a package name grants no trust. API tests, first-party plugins, plugin
tests, upstream parts and every other part remain forbidden to use the annotation. All other suppression
annotations and unsafe capture/null escapes remain forbidden in the API too. API entries must be reviewed for
the authority they obtain and retain; storage, plugin and upstream implementations gain no exemption.

The owner decision of 2026-12-14 also trusts four external API objects for first-party plugin and upstream main
compilations: `hearth.kindlings.parser.Grammar`, `hearth.kindlings.parser.ParserEngine`,
`io.scalaland.chimney.dsl.dsl$package` (the top-level transformer DSL), and
`io.scalaland.chimney.dsl.TransformerConfiguration`. No enclosing package, other Kindlings/Hearth API, or other
Chimney entry is trusted. The compiler plugin adds the compiler's safety annotation to these external module
classes before `PostTyper` checks safe references. This uses the pinned compiler's symbol annotation API; it
does not edit or republish the libraries. Source-written assumptions remain restricted to plugin-api main.
Real dependency canaries admit the grammar and transformer calls, refuse unlisted entries in both libraries,
and refuse an unrelated library. Each admitted fixture also fails without the compiler plugin's trust phase.

Canaries must reject unsafe global access, written casts, reflection, suppressions and grant escapes under the
actual generated plugin policy, including refusal of `assumeSafe` in plugins and API tests. E-CAST remains the
written-cast rule; this migration does not replace it or PluginScan with a bytecode cast ban. Runtime grant checks
continue to decide which hosts, roots, tools and registries are available. Source checks cannot prove the policy
used to build an arbitrary external jar, termination, shutdown or release.

**Implementation status (2026-12-07):** SPI generation 11 exposes generation-scoped registration and deferred
fetch captures. The retaining model, guarded host, testkit and first-party implementations compile together.
The host/model/testkit suites and the first-party plugin integration suites pass. Safe main compilation covers
first-party plugins and all used upstreams. The coordinator decision (2026-12-07) applies the same Test policy
to both: capture checking, separation checking and explicit nulls, with safe mode absent for test infrastructure.
LoadCheck verifies both configurations against that policy.

The full build compiles, and all 129 enforcement canaries and all plugin/upstream tests pass. The forced whole-build
run executes 1,329 tests; two unchanged `SettingsContractSuite` assertions fail because its expected catalog omits
six existing Calibre/SQLite tool settings. This is a separate baseline failure, so the complete stack is not green.

E-SUPPRESS now inspects the annotation's own written source span at the `WrittenCode` boundary. Safe mode's
compiler-added markers are ignored; a written assumption outside API main remains refused. Safe mode itself
refuses a written `assumeSafe` before the rules plugin runs. Positive annotation-free code and both written
annotation controls are exercised separately.

SPI generation 10 provides URI parsing/resolution, UTF-8/Latin-1 decoding, immutable UTF-8 bytes, form encoding,
and the upstream MD5 checksum through reviewed API entries. They operate only on supplied values in memory;
they obtain no host authority. Upstreams no longer invoke URI constructors, encoders, charsets or digest factories
directly. The value facade keeps its opaque type in the reviewed API, delegates validation-free wrapping and
host conversion to Newtype, and inherits equality through its Newtype bound. Its ordering has the facade's exact
type; calls such as `sorted[Log.Line]` avoid inference widening to that bound. The SPI declarations themselves
are checked; only these value facilities and JSON are trusted. No plugin or upstream trust annotation is added.

The template generator exists on `master` at `modules/cli/.../PluginTemplate.scala`; it has not been re-implemented
on this `next` chain. The retained bundle template-check script is not a generator. Its replacement must adopt
the policy when implemented; no Scala is copied from `master`.

### JSON facility (SPI generation 9)

SPI generation 13 also supplies `Zip.first` and root-locale `Text.lower`. Like JSON and text decoding, these
reviewed API main entries operate only on supplied in-memory values. ZIP decoding skips directories and Mac
metadata, returns the first usable entry as immutable bytes, and closes its stream before returning. It obtains
no file, network, process or registry authority and retains no callback or grant. A missing usable entry or corrupt
archive returns `Broken(Garbled)`. Plugins call this value facility under their existing safe-mode policy; no
plugin or upstream is granted a trust annotation. Generation 12's public surface record remains unchanged.

Generation 14 adds `SiteTypeRefiner` and a generation-scoped `siteTypeRefiners` registry, attenuated by the
`site-type-refiners` manifest grant. The Wikidata event plugin contributes this independent kind. The host lends
the implementation only within the guard, checks returned item ids for membership and uniqueness, and lends a
paced, granted HTTP client for the whole run. The catalogue's refinement service selects mapped places and
persists the typed results; neither the server nor the catalogue imports an upstream implementation.

`Json.parse` accepts immutable bytes or text and returns `Either[Plugin.Failure, Json]`; malformed JSON is
`Broken(Garbled)`. The API wraps Kindlings' JSON AST and uses its codec with jsoniter core. Callers navigate
objects and arrays and read strings, booleans, integral `Int`/`Long` values and exact decimals through API-owned
wrappers. Missing fields, wrong leaf types, fractional integers and numeric overflow return `None`. Constructors
and text/byte rendering use the same AST and codec. No upstream AST or codec type appears in a public signature.

The wrapper classes and companion are reviewed `@assumeSafe` entries in API main sources. They parse, inspect,
construct and render caller-supplied values in memory, obtain no host capability, perform no external I/O, and
retain no callback or grant. Byte parsing copies the immutable input into jsoniter's array argument; byte rendering
returns an immutable copy. The API allow-list gains only the already approved AST and core libraries, without
derivation. Calibre and the OpenAlex, CORE, Unpaywall, Europe PMC, PMC, archive.org and landing readers use this
facility. Their surrounding request, parsing and fallback behavior stays the same.

### Scoped generation lifetime (SPI generation 11)

The host owns each registration context and stages its grants and registries together. `Plugin.register` receives
`Plugin.Context^`; its grants capture that context, and each registry refines `scope` to `Context.this.type`.
`Registry.add` accepts `A^{scope}`. A contribution can retain that generation's grants but cannot retain an
unrelated shorter-lived capability. Missing manifest grants still refuse every registry addition at run time.

`Staged.Contribution[A]` keeps metadata outside a `NonEmptyVector[A^]` containing its implementation. The boxed
payload is exposed to the host through a package-private method returning `NonEmptyVector[A^]`. The method
result introduces a fresh boxed capture scope on each access. A field accessor instead kept the root tied to its
declaring class and charged that inaccessible root to the caller. `PluginGeneration.lend` accepts
`[C^] => A^{C} => B`: the capture set belongs to the callback, while `B` is data. Both this syntax and the singleton
registry refinements parse with scalafmt 3.11.5. No abstract capture-set member, alias or internal encoding is used.
The failed `C <: A^` method bound is absent. Cross-module host compilation, rather than a same-file probe,
validates the boxed result and its caller. Capture-checking imports enable the written syntax in the implementation
slice before the policy PR. They do not define policy coverage: the generated flags and LoadCheck enforce every
source and configuration once the policy is activated.

Every vault, fetcher and collection operation borrows its implementation through this bracket. `Fetched` and
`Fallback` carry their retained captures. The host checks a deferred answer, tries its copies and runs its fallback
inside the same borrow, preserving the existing separate guarded calls and their budgets. It reconstructs a data
answer before returning to the acquisition chain; a deferred callback cannot escape as a completed result.

Failed registration or credential resolution discards the associated contributions. A targeted rebuild carries
the original records, retaining their original contexts and grants. Once neither an active plugin set nor an
in-flight borrow owns those records, their contributions and grants can be released together. This does not claim
that capture checking closes a class loader, interrupts a running call or proves termination. The host guard,
manifest grant checks and PluginScan remain necessary for external jars.

The generated policy requires capture checking, safe mode, separation checking and explicit nulls for first-party
plugin and used-upstream main sources. Their Test sources keep capture checking, separation checking and
explicit nulls, with safe mode absent for the host testkit and test framework. LoadCheck inspects the effective
Compile and Test tasks.
The isolated canaries compile the actual SPI and host storage/lending sources. They admit registration retaining
a generation grant and borrowed data results. They reject unrelated grants, contribution/closure/fallback escapes
and attempts to hide authority in a value facade. An ordinary external consumer compiles without `-experimental`.
Unsafe globals, casts, reflection, nulls and written suppressions also have refusals. The policy canary verifies
the generated main and Test flags for plugins and used upstreams.

### Collection prerequisite (M4, SPI generation 7)

`SourceCollection` is a separate extension point, registered through `Context.sourceCollections` with the fixed
`source-collections` manifest grant. Its `Options` are data: title, description and the declared read/write
capabilities. Queries, item metadata, format lists and changes use SPI values; the plugin returns the original or
cover bytes through the existing SPI file shape. Items carry opaque collection ids and formats, rather than file
paths the host could open. A collection resolves its own id on every read through its granted files/processes.

The host stages collections with the other contributions. A failed registration or credential resolution withdraws
them; a targeted generation rebuild carries only the contributions of retained plugins, and disabling a collection's
plugin removes it from the new generation. `Guarded.collection` lends a `CollectionCall`; every operation runs inside
`PluginCall.guarded` and records `collection.<operation>`. Write operations check the advertised capability inside
the same guarded call before invoking the writer. Non-positive search limits are refused as invalid. The testkit's
`collection(id)` exposes this host wrapper, and reports `NoCollection` for an absent registration.

The fixture collection is crafted in memory. It verifies reads, all four write operations, read-only refusals, plugin
exceptions/linkage failures and disabled registrations. Host tests cover withholding the registry, staged rollback,
credential withdrawal and targeted reloads. This prerequisite does not provide the Calibre implementation, batch
sync/audit operations, or a library ingest caller.

### Calibre collection (M4, SPI generation 8)

The owner-approved 2026-12-06 allowance gives `plugins-calibre` jsoniter core and `kindlings-jsoniter-json`
(AST only, no derivation). `Calibre.Plugin` registers `calibre` when `library-path` names an explicit absolute
folder. The default is unset: there is no HOME expansion, library discovery or executable-path setting. The
manifest grants only the `library-path` file root, `calibredb` and `sqlite3` tools, and `source-collections`.
`write-back` retains master's true default; setting it false withholds Add, Replace, Update and Set. No collection
exists until a library folder is configured explicitly.

Reads use `calibredb list --for-machine`; unavailable, busy or malformed answers fall back to `sqlite3 -readonly
-json` over the same library's `metadata.db`. A withheld tool does not trigger a fallback. Search defaults to
`search-limit = 20`; an unfiltered enumeration defaults to `all-limit = 1000000`; explicit positive query limits
win. The sqlite query quotes search literals and admits only numeric ids. Metadata includes publication date,
publisher, description, tags, identifiers, formats and cover availability. Original and cover reads resolve the id
again, strip only the exact configured root from machine paths, and read relative paths through the granted files.
Original preference is the requested format, then PDF, then EPUB; unsupported-only entries have no default original.

Every write requires the advertised write-back capability and a successful machine read without a sqlite fallback.
Calibre's own local-library refusal while its GUI is running stops the write; no `--enable-local-write` or extra
process probe is used. Writes use only `calibredb add`, `add_format` and `set_metadata`. Updates retain existing nonblank publisher
and description, preserve an existing ISBN and unrelated identifiers, and replace a changed DOI. Explicit Set
accepts only the declared Calibre fields and refuses blank titles/authors. Batch sync/audit and an ingest caller
remain outside this collection slice.

SPI generation 8 adds `Files.readable` and `Files.staged`. Readability opens and reads at most one byte, so checking
`metadata.db` never copies the database into memory. Staging validates the root and a single relative filename,
writes into a unique folder beneath that root, lends the input path to the process call, and cleans up on success,
failure or exception. Rooted storage refuses symlink leaves and ancestors for reads, writes, probes and lists;
move checks both paths. These path checks do not claim protection against concurrent filesystem replacement.

The server's typed `histmersion.plugin-host.tools` settings bound the two fixed tools: calibredb 20 seconds, sqlite3
10 seconds, each with a 16 MiB output ceiling and 250 ms termination grace by default (`time` and `grace` are
milliseconds, `output` is bytes).
Missing tool settings withhold all process execution. The settings cannot add tool names; every other tool remains
unbounded and refused. The testkit's `Site.processes` defaults to withholding every tool; tests can lend controlled
launchers. Calibre's suite crafts
small SQLite libraries under this worktree's `target/`, uses a bounded fixture calibredb process and real read-only
sqlite3, and exercises reads, fallback, write-back, busy/read-only refusal and unsafe paths. No personal library
is a fixture.

## 2. Authority: a plugin gets only what it declares (G120, E35)

- **Manifest grants** in `META-INF/histmersion/plugin.conf`: HTTP hosts, file roots (by config key), tools it runs, the
  registries it adds to, image hosts for the CSP (#63). `histmersion plugin add` shows them and asks.
- **An attenuated `Context` per plugin**: `http` refuses hosts outside the grant; `files` is a rooted handle with
  relative paths; `processes` is `tool(name)` resolved by the host; secrets only those of its own settings.
- **A bytecode allow-list scan** at `plugin add`, at relink pre-flight, in the testkit and in this build for every
  first-party plugin: no `java.io.File*`, `java.nio.file.Files`, sockets or HTTP clients, `ProcessBuilder`,
  `Runtime.exec`, reflection, `Unsafe`, class loaders, `System.getenv`, `Thread`, `java.sql`. In the native image's
  closed world nothing loads code around it. (Not a boundary against a determined attacker in JVM mode; untrusted
  plugins out of process are a later option.)
- First-party plugins pass the same scan: Calibre and the vaults use `ctx.files` and `ctx.processes`, not the JDK.
- As built (M4 P1): the manifest is one file per plugin, `META-INF/histmersion/grants/<id>.conf` (a jar may hold
  several plugins, as `plugins-fetchers` does), read by `PluginsConfig.grants`; the user's settings never widen it.
  It lists `hosts` (`["api.example.org", "*.example.org"]`), `roots` (settings keys whose values are directories),
  `tools` (program names) and `registries` (the host's extension points: `secret-vaults` so far); each is empty when
  absent. `guard.GrantedFiles` is the Context's `files`: a root outside the grants is `Broken(Ungranted)`, an unset
  one `Invalid` naming its key; the directory is read from the plugin's settings at each call and opened through
  util.storage (`Files.existing`, `Location.PluginRoot`): a directory that does not exist is `Invalid` naming the root's
  key and is never made (a mistyped setting fails, it does not create a folder), a path is util.storage's `Key` (relative, no `..`), else `Invalid("path")`.
  `guard.GrantedProcesses` is `processes`: a tool outside the grants is `Ungranted` and never starts; the tool name is
  util.process's `Tool` of the same name, run under the host's bounds (no bounds: `Ungranted`; overrun or not
  started: `Unreachable`; too much output: `Broken(Garbled)`). A registry the manifest does not name is `Withheld`:
  every addition answers `Broken(Ungranted)`. `guard.GrantedHttp` is the Context's `http`: a host outside the grants is refused as
  `Broken(Ungranted)` without sending; 2xx is the answer (header names lowered), 404/410 `NotFound`, 429/503
  `RateLimited` with `Retry-After`, 401/402/403 `Refused`, anything else `Unreachable`. A `Hidden` header (a
  credential) is looked up in the plugin's `Keyring`, which the host settles from the generation once its credentials
  are resolved, and leaves as util.http's `Header.Hidden` (a `Secret`); only `boundary-http`'s `SecretHeader` reveals
  it, into the sttp header, as the request is sent (`kernel.md` §5). A credential the plugin's settings did not ask
  for (or that has not resolved) is `Invalid` naming it, and nothing is sent. `Plugin.Context`, `Http`, `Files` and `Processes` extend `SharedCapability`: the host lends its capture-checked `util.http`
  capability through them, which capture checking refuses for a plain trait; a plugin is not capture-checked, so
  keeping `context.http` past the server's `Http.open` block is not caught (the server opens it for its whole run).
- **The `endpoints` grant** (M9 S4, approved as built by the owner, 2026-12-19): a manifest may list `endpoints`,
  settings keys whose values are URLs (an AI provider's `base-url`). The plugin may reach exactly the host named by
  one of those URLs, read from the plugin's settings when the call is made, not when the plugin is loaded; nothing
  else widens. A host that neither `hosts` nor a current `endpoints` URL names is refused unsent, as an ungranted
  host is. So a user who points `agents.providers.local.base-url` at another server moves the provider there
  without a new grant, and a plugin cannot reach a host its user did not write into its own settings.
  As built (SPI generation 24, user plugins): the registration context's `http` honours `endpoints` too
  (`GrantedHttp.reaches`, shared with `GrantedAiHttp`), each hop judged again, so a fetcher whose mirror is a setting
  (`oapen-url`) reaches the host it names without a fixed grant.
- **Credentials in a query, pacing and denials** (SPI generation 24, user plugins, from the owner's ported plugins):
  `Http.get(url, headers, parameters)` takes `Http.Parameter`s whose values are the plugin's credentials; the host
  fills them into the query as the request leaves (util.http's `Request.parameters`, revealed only by `boundary-http`'s
  `SecretQuery`, in the sttp and the pinned client alike), so the plugin never sees the key and the URL logged or
  recorded holds none; a hop to another host drops them. `Plugin.Context.pacing` is the host's clock and wait
  (`guard.HostPacing`: per plugin and generation, a slot reserved per key before the wait, the server's clock and
  util.runtime's `Scope.sleep`; the testkit's `HostPacing.Virtual` only counts). A 401, 402 or 403, or a 403/503 marked
  `cf-mitigated: challenge`, is `Refused` with a `Plugin.Failure.Denial`'s reason; `SourceFetcher.Refusal.of` maps it
  to `NoEntitlement` or `BotChallenge`, and the host's downloads and the first-party `Downloads` use it.
  `SourceFetcher.Work.format` names the kind of copy asked for (no next operation asks for one yet; master's only caller
  was archive.org's import). The testkit's `acquire(order, work, path, unauthorised)` runs the whole chain, and
  `waits` lists the pacing's waits.
- **The `commands` grant** (M9 S5, approved by the owner, 2026-12-19): a manifest may list `commands`, settings keys
  whose values name an executable (a command-line AI runtime's `agents.providers.claude-code.command`). The plugin may
  run exactly the program one of those settings names, read from the plugin's settings when the call is made and
  resolved on PATH by the host; nothing else widens, and a program no current `commands` setting names is refused
  unstarted. The run's time bound is the provider's own `timeout-seconds`; its output bound and termination grace are
  the host's `plugin-host` settings. The host runs it through util.process's streamed run (the server's environment
  with the plugin's changes, its input, a scratch working folder, each output line as it arrives, the owned process
  tree killed on overrun, cancel or a stop the host's watch decides). A path the program needs (a scratch file, a
  generated tree, a home) is a host-rendered reference, so the plugin never sees or names an absolute path.

## 3. One guard (G119)

Every call into a plugin goes through `PluginCall.guarded`: it contains `LinkageError`, `NoClassDefFoundError`,
`AbstractMethodError`, a `null` answer, an exception and an overrun of its time budget, records a `ProviderCalled`
event, and answers `Either[PluginFailure, A]`. Nothing else in the host may invoke a plugin type's method (E-PLUGINCALL:
the enforcement plugin refuses a call on a `com.histmersion.plugin` type outside `util.plugins.guard`).

As built (M4 P1): the time budget is util.runtime's `Budget`: the call runs on a virtual thread named after the plugin,
the caller waits at most the budget, and an overrun interrupts that thread and is answered at once
(`PluginCall.Problem.Overran`, outcome `Unavailable`) without waiting for the plugin to stop. The abandoned thread is
deliberately outside any structured scope: a plugin that ignores the interrupt keeps only its own thread, never the
caller. A plugin's exception or linkage error is thrown back to the caller's thread and contained there; a fatal error
on the plugin's thread answers `Unanswered`. Each call records a `ProviderCalled` (plugin, operation, time taken,
outcome) through the `ProviderCalled.Journal` the composition gives; the structured log's writer (`runtime.md` §5)
takes it when it is built.

## 4. The host

- Discovery, config, registration, generations of the plugin set rebuilt by the hot graph on a settings change (only
  the plugins a key concerns), the fetch chain (order, legal gate, quotas, ADR 0038), first-party settings paths.
- As built (M4 P1): `util.plugins.guard.Guarded` is the one place the host calls a plugin (discovery through
  `ServiceLoader`, `info`, `register`, a vault's `resolve`), each through `PluginCall`. `Lineup` (model) admits the
  discovered plugins (a duplicated id, another SPI generation, an id not `[a-z0-9][a-z0-9-]*`, the reserved `order` are
  refused) in `histmersion.plugins.order`'s order, the rest by id. `PluginsConfig` (config part) reads each plugin's
  block, the user's `histmersion.plugins.<id>` over the jar's `META-INF/histmersion/plugins/<id>.conf` (resolved
  against the environment), notes keys the defaults do not name, and is the plugin's `Settings` (typed lookups;
  plugin-api never sees sconfig). A plugin registers into staged registries (`Staged`: an id taken earlier in the
  generation is refused); its additions count only when `register` answers `Right`. The credentials it asked for are
  references (`env:NAME`, `value:<literal>`, `<vault>:<reference>`), resolved once every plugin has registered, so a
  vault may come later in the order; a reference that does not resolve fails its plugin and withdraws its
  contributions. `PluginHost.generation(…, Rebuild.Only(ids))` re-registers only the plugins a settings change
  concerns and carries the others (status, contributions, credentials) without calling them.
- As built (M4 P1, the server): the server opens util.http's `Http` once for its whole run (`histmersion.http.*`,
  set once) and builds the first plugin generation at start (`server.PluginBoot`: the guard's budget is
  `histmersion.plugin-host.call-seconds`, the plugins' log lines go to the server's log through `guard.PluginLog`,
  processes use the host's typed bounds for the fixed `calibredb` and `sqlite3` tools (every other tool is `Ungranted`), and `ProviderCalled` goes to
  `Journal.none` until the structured log's writer exists).
- As built (M4 P1, the rebuild; coordinator's option (a)): the plugin set is a hot node (`plugins`, key
  `histmersion.plugins`, `server.PluginBoot.node`): the graph lends the build the server's `Http` as a context parameter
  (`runtime.md` §1), the first build registers everything, and a reload rebuilds only the plugins its changed keys name
  (`PluginsConfig.rebuild`: every key under `histmersion.plugins.<id>` → `Rebuild.Only(ids)`; the order, the whole block
  or any other key → `Everything`), carrying the others from the previous set. Not yet: a plugin set's release (the
  SPI has no close).
- As built (M4 P2, first-party settings): `config.plugins.FirstPartySettings` is master's table of the host paths a
  first-party plugin reads (the fetchers: `histmersion.acquire`; `oa-landing` also
  `histmersion.plugins.oa-unpaywall.contact-email`). Its block reads them under their own keys without the
  `histmersion.` prefix (`acquire.arxiv.url`), below its defaults and the user's block, and they are never unknown
  keys. The plugins node declares them as its keys (`PluginsConfig.keys`), and a change under one rebuilds only the
  plugins that read it (with those a `histmersion.plugins.<id>` key names); a change of a parent of them, or of any
  other key, rebuilds every plugin. The events', media's and AI providers' paths join the table with their plugins.
- As built (M4 P2, the first fetcher): `plugins-fetchers` holds `arxiv` (`ArxivPlugin`: the fetcher `arxiv`, open
  access, `<acquire.arxiv.url>/pdf/<id>`; no arXiv id is `Miss(NoIdentifier)`; without the host's URL the plugin does
  not register) and `Downloads`, the fetchers' shared GET of a copy and the mapping of the SPI's failures to a fetch's
  answer (not found → `Miss(NotHeld)`, rate-limited → `Miss(RateLimited)`, unreachable or broken →
  `Miss(Unanswered)`, refused → `Refused(BotChallenge)`, invalid → `Miss(Unconfigured)`). Its grants name
  `arxiv.org` and `export.arxiv.org`, so `acquire.arxiv.url` pointed at a mirror is refused as ungranted until the
  grants follow the setting. Its suite runs it through the testkit (`FetcherPluginsKitSuite`, stubbed answers);
  `PluginHarness.Site.host` gives a first-party plugin the server's own settings. The later P2 slices below add the
  other six plugins and their upstreams.
- As built (M4 P2, the server's runtime edge): every first-party plugin part is on the server's runtime class path,
  through the architecture's `runtime->compile` edges, without exposing its classes to server compilation. The
  existing `PluginBoot` discovers them through the guard's ServiceLoader path, registers their manifests and
  defaults, and rebuilds them through the hot graph. `Composition.plugins` retains that live set; callers supply one
  generation to `Composition.fetchChain`, which lends that generation's registered ids and the composition's shared
  upstream budgets. The server integration suite registers all seven first-party plugins and their eight fetchers,
  downloads a scripted arXiv PDF through the guarded chain, and disables that plugin through a settings reload.
- As built (M4 P2, recording mode): a first-party plugin's tests read no environment (E-GLOBAL), so the build writes
  `HISTMERSION_PLUGIN_HTTP` and `HISTMERSION_PLUGIN_LIVE`, and nothing else, into the test resource
  `histmersion/plugin-http.tsv` of every `plugins-<kind>` part (`project/enforcement/PluginRecordings.scala`, as
  `TestDatabase` passes the test database's URL), and the suites hand that table to `HttpMode.chosen`. Recording is
  a fresh sbt server started with `HISTMERSION_PLUGIN_HTTP=record` running the suite (`plugins-fetchers/testOnly
  *ArchiveOrgKitSuite`); CI replays the committed recordings offline.
- As built (M4 P2, redirects): util.http's client never follows a redirect itself (`followRedirects(false)`);
  `Response.redirect` reads a 301, 302, 303, 307 or 308's `Location` resolved against the URL it answered
  (`Url.resolved`: http or https only). `GrantedHttp` follows it as a new GET, judging every hop by the plugin's grants
  again (a hop outside them is `Broken(Ungranted)` and never sent), keeps the plugin's credential headers only on a hop
  to the same host, and answers `Unreachable` after five hops. A host download (`Elsewhere`, next) judges each hop by
  the host's policy instead.
- As built (M4 P2, host downloads; coordinator's option (c), the owner may veto): plugins keep fixed-host grants; a
  fetcher whose copy is on the open web answers `Fetched.Elsewhere(copies)` (SPI generation 3), each `Copy` a source,
  URL, extension and licence. The host downloads them itself (`guard.HostDownload`, called by `FetchChain` and the
  testkit's `fetch` after the guarded call): in order, the first copy wins; only `https`, only a host every address of
  which is public (`util.http.Address.reach`: loopback, private, link-local, CGNAT, multicast, reserved and
  documentation ranges, IPv4-mapped and NAT64 by their IPv4 address, are internal), resolved through util.http
  (`Http.addresses`) before each hop; every redirect judged alike, five at most; no credential; a copy larger than
  `histmersion.acquire.download.max-bytes` (`CopyLimit`), or named a PDF and none, is `Miss(NotHeld, Garbled)`; a
  refused URL `Miss(NotHeld, Ungranted)`; the HTTP answers mapped as `Downloads` maps them. The legal gate applies to
  the fetcher as before.
- As built (M4 P2, bounded downloads): `Http.download` reads the body as a stream and stops at `Response.Largest` + 1
  bytes (`HttpProblem.Oversized`, never the whole body read; a `Content-Length` over the limit is refused unread); the
  scripted twin holds its answers to the same limit. `HostDownload` downloads every hop through it with
  `acquire.download.max-bytes`.
- As built (M4 P2, pinned downloads): `Http.download(request, at, largest)` connects to the address it is given
  (`util.http.Pinned`: HTTP/1.1 over a socket to that address, TLS with the URL's host as SNI and checked against the
  certificate, `Host` the URL's authority, `Connection: close`, `Content-Length`, chunked or read to close, interim
  answers skipped, the head bounded by the same limit; a header that would break the head is `Malformed`). It never
  resolves the name itself, so `HostDownload` resolves each hop once, checks every address public, and connects to
  the first of them: a DNS answer that changes after the check (public, then private) cannot redirect the
  connection. A plugin's own requests (`GrantedHttp`) keep sttp's client: their hosts are the fixed grants.
- As built (M4 P2, archive.org): `upstreams-archiveorg` (`ArchiveOrg`: `<acquire.archive-org.url>/metadata/<id>` read
  into an `Item` through the JSON AST, `Item.preferred` an EPUB, then a `_text.pdf`, then any PDF; the download, below
  the plugin's `smallest-copy` bytes `Broken(Garbled)`) and the `archive-org` plugin (fetcher `archive-org`, open
  access; a lending-only or dark item is `Refused(LendingOnly)` and never downloaded; an item without an EPUB or PDF,
  or an identifier archive.org does not hold — it answers `{}` — is `Miss(NotHeld)`). Master's `format` preference is
  gone with `Work.format`; master's archive.org collection waits for the collection kind. Its grants name
  `archive.org` and `*.archive.org`: a download is redirected to a storage host (`dnNNN.eu.archive.org`), a hop the
  guard judges by those grants. The suites replay real answers recorded from arXiv and archive.org
  (`src/test/recordings`, with `ATTRIBUTION.txt`; e-mail addresses in text answers redacted), the redirect among them.
- As built (M4 P2, pmc): `upstreams-europepmc` (`EuropePmc.hit`: `<acquire.europepmc.url>/search` by DOI, the result
  with the work's DOI read into a `Hit`: its PMCID and its free `OA`/`F` PDF links), `upstreams-pmc` (`PmcDataset`:
  the bucket's listing gives the latest metadata version, the record (`Record`) its licence and its PDF and XML copies
  as S3 keys inside the article's folder with their MD5; `download` refuses a copy whose MD5 differs as
  `Broken(Garbled)`), `upstreams-jats` (`Jats.article`: master's prolog check). The `pmc` plugin registers two
  fetchers, both open access: `pmc` answers the dataset's PDF (with the record's licence), else Europe PMC's free PDF
  links as `Elsewhere` (the host downloads them; master tried those links first), else `Miss(NotHeld)`; `pmc-text`
  answers the dataset's JATS XML when it is a JATS article. A work's own PMCID serves when Europe PMC names none or the
  work has no DOI. Its grants are fixed: `www.ebi.ac.uk` and `pmc-oa-opendata.s3.amazonaws.com`. Its requests carry
  the server's `http.user-agent`; `acquire.public-user-agent` is read by nothing. Without an SPI `memo`, the two
  fetchers each search and read the record once per chain run. The suites replay real answers recorded from Europe
  PMC and the dataset (a CC BY PLoS ONE correction, PMC6936844).
- As built (M4 P2, oa-openalex and oa-unpaywall): `upstreams-openalex` (`OpenAlex.locations`:
  `<acquire.openalex.url>/works/doi:<doi>`, `select` of the three open-access fields, `mailto` only with a non-blank
  `acquire.contact-email`; the best location's PDF, the open-access URL, every location's, once each, with its
  licence) and `upstreams-unpaywall` (`Unpaywall.locations`: `<acquire.unpaywall.url>/<doi>?email=…`; the best
  location's `url_for_pdf`, then the others'). Plugins `oa-openalex` (fetcher `openalex`) and `oa-unpaywall` (fetcher
  `unpaywall`, its own `contact-email` over `acquire.contact-email`; with neither it registers, asks nothing, and
  misses as `Unconfigured`) answer the locations as `Elsewhere` (`Downloads.elsewhere`: images and media dropped, no
  location a miss); the host downloads them. Grants: `api.openalex.org`, `api.unpaywall.org`. Unpaywall is tested on
  stubs only (no contact address in a recording); OpenAlex's recording is a real host download from PLOS through the
  pinned client.
- As built (M4 P2, HTTP/1.1): util.http's client speaks HTTP/1.1; the JDK's HTTP/2 fails against Europe PMC (`EOF
  reached while reading`), and on a cleartext URL it asked to upgrade to h2c.
- As built (M4 P2, budget SPI; owner decision): the fetch context lends `budgets.budget(upstream)` (SPI generation 4), an
  `UpstreamBudget` owned by the host. A plugin reserves `Lookup`, `Search` or `Download` before sending its metered
  request and reports its `Either[Plugin.Failure, Http.Answer]` exactly once afterwards. A refused reservation sends
  nothing; a failed request still spends its reservation because the upstream may have received it. Successful
  replies retain their rate headers; throttled failures retain the HTTP SPI's `Retry-After`. A missing budget is
  `Broken(Ungranted)`, never unlimited. The context extends `SharedCapability`, as the registration context does, so
  the capture-checked host can lend it. `FetchChain` takes the host's `UpstreamBudget.Lender`, reused across runs;
  `PluginHarness.Site.budgets` supplies the same facility in tests. No budget is constructed by a plugin generation
  or a chain run. CORE's per-minute pace, daily and search token caps, persistence in `upstream_quota`, and sharing
  with candidate search are host responsibilities: their implementation and the oa-core port follow this SPI slice.
- Implemented on the M4 lane (host CORE budget; Postgres execution pending): `library.acquisition.UpstreamQuotaService`
  has Postgres and in-memory implementations and one contract suite for both. The server keeps one instance in
  `Composition`, lends it as `CoreBudget.Lender`, and gives every chain it constructs that lender. Its hot limits come
  from `acquire.core`; reservations commit before a call may be sent, and pacing waits outside the transaction.
  The existing `upstream_quota` row keeps UTC spending and upstream backoff across restarts. Recent minute slots
  remain process-local, as on master. Candidate search must use the same service when that caller is implemented.
  SPI generation 5 preserves raw retry and rate headers on throttled failures and adds `Http.Header.Value.Bearer`:
  the host adds the scheme to the hidden credential, dropping it on a cross-host redirect. `upstreams-core` meters
  DOI lookup and API output downloads; its sanitized keyless response replays offline. The oa-core plugin preserves
  master's ordinary-copy-first order with `Fetched.AfterCopies`: the host tries its copies, then the guard calls its
  fallback once under the same identity and context. A nested fallback is rejected. The host resolves the plugin's
  own key reference, or its legacy host key, without exposing either to the plugin (ADR 0044).
- As built (M4 P1, the testkit; `plugin-testkit`): `PluginHarness.run(plugin, block, mode, site)(use)` loads a plugin
  from the test's class path and registers it through the real host (`Guarded`, `PluginsConfig` over the block and the
  jar's defaults, the manifest's grants), lends the harness to `use` and answers its result: `status`, `notes`, `log`
  (`LogLine`), `requests` (what reached the wire), `resolve` (a vault it registered). `HttpMode`: `Live` and `Record`
  open util.http's client for the call (`Record` writes `NNN.json`, an `Exchange` record with derived codecs, and
  `NNN.body`; only the answer's status, ten kept headers and body, never the request's headers), `Replay` answers
  from them offline (in order, the last again; an unrecorded request reaches the plugin as unreachable and the run
  answers `TestkitProblem.Unrecorded`), `Stub` by URL (404 otherwise); `HttpMode.chosen` picks one from the environment
  the test passes (`HISTMERSION_PLUGIN_HTTP`, a recording present, `HISTMERSION_PLUGIN_LIVE`). Files go through
  util.storage (`Location.Recordings`), the environment and clock come from the test (`PluginHarness.Site`). The
  testkit's own suites load `plugin-fixtures-testkit-probe`, a fixture on its test class path only. The fetcher runs
  arrive with P2 below. Not yet: catalogue, media, gazetteer and AI runs, publishing it to the install's `maven/`.
- As built (M4 P2, the testkit API listing): `project/enforcement/TestkitApi.scala` reads the public/protected JVM
  signatures from class files and compares them with `modules/plugin-testkit/api/public-api.txt` after every
  compile, including a cached one. A mismatch fails E-TESTKITAPI; `plugin-testkit/testkitApiUpdate` compiles and
  deliberately updates the record. The record's scope and commands are in `modules/plugin-testkit/api/README.md`.
- As built (M4 P2, first slice: the fetcher kind): plugin-api `SourceFetcher` (`access`, `fetch(work, context)` →
  `Fetched.Found(file) | Miss(absence, failure) | Refused(refusal, failure)`, ADR 0119's typed answers over the SPI's
  own `Plugin.Failure`; `Work` is master's `WorkKey` without `format`; `Context` holds only the log), registered through
  `Plugin.Context.sourceFetchers` under the grant `source-fetchers`; SPI generation 2. The host stages, carries and
  withdraws fetchers as it does vaults (`PluginSet.fetchers`), calls them through `Guarded.fetch`/`access`, and the
  testkit runs one (`PluginHarness.fetch`).
- As built (M4 P2, second slice: the chain): `FetchOrder.of(fetchers, chain)` (model) puts the fetchers
  `histmersion.acquire.chain` names first, in its order, then the other registered ones as registered, and names the
  ids the chain lists that no plugin registered; `FetchOrder.gate` is the legal gate (open and subscription fetchers
  always asked; an unauthorised one only when `histmersion.acquire.allow-unauthorised` is on and the fetch is not
  legal-only). `FetchChain.fetch(order, work, path, allowance)` (infra) asks each in turn through the guard and stops
  at the first `Found`, answering `FetchOutcome.Found(by, file, before)` or `Missing(answers)`, each answer the
  fetcher's `Missed`/`Refused`, `Withheld` by the gate, or `Failed` (the guard's problems: a throw, an overrun); an
  unauthorised fetcher asked is logged at WARN. The guard itself turns a copy named a PDF whose first KiB holds no
  `%PDF` (or is no longer than that) into `Miss(NotHeld, Broken(Garbled))`, logged, as master's chain did: the check
  reads the plugin's bytes, so it lives where E-PLUGINCALL allows that. `FetchChainConfig` (config) reads the two
  settings. Not yet: the chain's caller (A2's ingest by identifier). The later M4 slices add CORE quotas,
  the first-party upstreams and fetchers, and the per-run memo and registration view.
- The legacy `oa-index` mapping (#10) and the legacy installer flags (#9) are not carried. The owner dropped the
  mapping on 2026-12-23 and `oa-index` is not reserved; settings blocks naming no installed plugin are reported as a
  note (`plugin-ids-at-rest.md` §1, §3.5).
- Plugin operations (from #135 and the design review): a plugin may contribute **operations** to the registry
  (`features.md` §4) — they get authorisation, the session descriptor, MCP and CLI for free. The web shows plugin
  contributions only declaratively (a slot, a title, the operation supplying the data, a renderer from a closed set);
  no plugin JavaScript runs in the page.

- As built (M4 P2, landing SPI prerequisite): SPI generation 6 lends `Context.registered`, the successfully
  registered plugin ids of the whole generation, and `Context.memo`, a typed cache of HTTP replies by URL. The host
  creates one memo for each chain run, shared by every fetcher and its guarded fallback; successful and failed replies
  are computed once, with serialized access. A later work or chain run starts fresh. This keeps JSON and unchecked
  heterogeneous storage out of the SPI. `PluginHarness.acquire` exercises the real chain with those same semantics;
  its single-fetch helper also starts a fresh memo. `Composition.fetchChain` takes the generation and supplies its
  registered ids, including registered plugins outside the selected chain.
- The same prerequisite lends `Context.pages.read`: host-owned page retrieval over the existing bounded, pinned
  HTTPS/public-address policy, with no plugin headers or credentials and every redirect rechecked. It returns the
  effective URL so relative citations resolve against the final page. The plugin's own HTTP remains limited to its
  fixed manifest hosts. `Copy.md5`, when supplied by a repository record, is checked by the host after downloading.
  These two additions let landing preserve user-defined repository hosts and repository checksums without granting
  arbitrary-host HTTP to a plugin or downloading a discovered copy inside it.
- As built (M4 P2, oa-landing): `upstreams-landing` reads OpenAlex/Unpaywall landing candidates, DataCite and DOI handle
  targets, repository citation metadata, approved open-access publisher OJS galleys, and open Zenodo/Invenio file
  listings. It merges duplicate candidate signals in order. `oa-landing` registers `landing`, asks an index only while
  its plugin is registered, shares its HTTP record with the direct index fetcher, and respects `acquire.landing`'s
  allow/deny hosts, academic words, generators, publisher exception and page budget. Ordinary DOI resolver URLs are
  resolved by metadata APIs rather than followed blindly; handles are used only for open approved publisher targets.
  Repository HTML and configured Invenio APIs go through the host page reader; all discovered PDFs are `Elsewhere`.
  The existing one guarded fallback handles DataCite after the indexed copies fail, within the same page budget.
  The HTML prefix parsed is bounded by `acquire.landing.max-head-bytes` (default 400000); the response itself remains
  bounded by `acquire.download.max-bytes`. Tests use synthetic HTML/JSON fixtures, no live recording or personal data.
## 5. CLI-side collections (#135, E36)

The server owns every collection operation (`library <name> …` from descriptors). A collection that must run on the
user's machine (a local Calibre or Zotero library when the server is elsewhere) is a **client-side collection
provider** the CLI hosts: first-party providers compiled in and enabled by config; third-party ones as executables
speaking a small JSON protocol on stdio. No Calibre code is duplicated in the CLI (today's `cli/Calibre.scala`).

### Catalogue prerequisite (M6 S6, SPI generation 12)

`EventCatalogue` supplies its title, licence statement, citation, home, pacing interval, optional floor year,
stable import parts, paged event records and optional offline rederivation. `CatalogueEvent` carries the four
inclusive dating points, stated central year and uncertainty, location, historicity, magnitude/VEI/deaths,
Wikidata identity, alternate names, grouping and raw provider record. Gazetteer sources carry their rights and
ordered places, geometry and properties as JSON text, names, open period sides and hierarchy relations. These
records use API-owned values and immutable vectors. Licence statements remain provider text for the host to judge.

The host stages both registries under the `event-catalogues` and `gazetteer-sources` grants. Failed registration
or credential resolution withdraws both; targeted rebuilds retain the original contributions, contexts and grants.
`CatalogueCall` and `GazetteerCall` borrow their implementations for every metadata/read/rederive/fetch operation
and return only data. The testkit exposes those wrappers and sends its per-call HTTP through the owning plugin's
manifest grants and settled credentials, using the existing stub/record/replay transport.

`upstreams-wikidata` owns shared class mappings, entity URLs and ranked media claims, including Commons categories;
M7 reuses it. `upstreams-dating` preserves master's historical year arithmetic (no historical year zero),
astronomical ISO conversion, precision windows, uncertainty without an invented certain core, floor/present clamps
and rederived central dates. Main sources compile under the existing safe/separation/explicit-null policy. JSON
and URL encoding use the reviewed API facilities. Tests use crafted records and no upstream requests.

`FirstPartySettings` lends each `events-gvp`, `events-noaa` and `events-wikidata` plugin its own host settings group
and `events.min-year`; gazetteers read no host settings. The `plugins` operation reports the current generation's
registration status, host problems and contributed kinds through REST, MCP and CLI rendering. It does not expose
credentials. S6's `plugins.json` is a crafted registration contract; first-party registration and imports are S7.
The generation's JVM surface is recorded under `modules/plugin-api/spi/12` and checked by the host's snapshot suite.
