# Modules, layers and the allowed-dependency graph

## 1. Areas and parts

An **area** is a domain (`automation`, `catalogue`, `media`, `library`, `research`, `personal`) or a supporting area
(`util.<x>`). Every area is split into up to four sbt projects, its **parts**. The part decides what the code may
touch; the area decides which other areas it may see.

| part | project id | holds | may use (libraries) | platform |
|---|---|---|---|---|
| **model** | `<area>-model` | the area's types (newtypes, enums, records, problems), its pure rules, its service traits with `Implementation` and `InMemory` in the companions, its ports (repository traits, store and client interfaces), its settings record, its contributions (workflows, tools, data rules) | Scala library, Iron, the kernel, ox (scopes only); no codec, schema, SQL, HTTP or file library | JVM |
| **infra** | `<area>-infra` | the ports' implementations: Postgres repositories and row types, `DbCodec`s, stored JSON shapes, file stores over `util.storage`, outbound clients over `util.http` and the plugin host; the public `<Feature>Store` facades that build a service from its ports | the model part, Magnum, `util.database`, the boundary instances for the database and stored JSON | JVM |
| **wire** | `<area>-wire` | the contract: wire records (`derives JsonCodec, KindlingsSchema`), the operation declarations (id, input, output, permission, surfaces, documentation), the Markdown renderers of its records | jsoniter-scala, Kindlings (codec and schema derivation), tapir core, the wire kernel | JVM + JS |
| **surface** | `<area>-surface` | the controllers: wire value → domain value (the one parse boundary), the service call with the principal's grant, domain → wire (Chimney); the handlers bound to its operations | the model and wire parts, Chimney (+ chimney-iron `% Provided`), the operations runtime | JVM |

A **verified** part (`<area>-verified`, JVM) holds the area's decisions proved by Stainless (`verification.md`): pure
code in Stainless's subset, visible only to the area's model part and to the verified parts of higher areas; it
depends on lower verified parts and the Stainless library only. Only the areas of `verification.md` §3.1 have one. The
enforcement plugin generates its check project `<area>-verified-check` (the same sources under Stainless's compiler and
plugin, output discarded, M-VERIFY), which nothing depends on.

The **config** reader of an area is a small fifth part (`<area>-config`, sconfig + Kindlings config derivation) only
where the area has settings; it depends on the model part (it builds the area's settings record) and nothing else.

Composition and clients:

| project | holds | depends on |
|---|---|---|
| `server-util` | the server's wiring of the supporting areas: HTTP plumbing, authentication and sessions, the page shell, the log, settings and reload, the plugin boot, the identity, jobs, log and database data protocols, About; the shared test fixtures and oracle readers (`server-modules.md` §2.1) | every `util.*` `-surface`, `-infra`, `-config`, the operations runtime |
| `server-personal` | bookmarks, notes, reading marks; the bookmark-target port `PersonalOwners.Targets` the domain parts implement | `server-util`; personal's `-surface`, `-infra`, `-config` |
| `server-automation-runs` | runs, steps, leases, approvals, the run supervisor, storage, budgets and errors | `server-personal`; automation's parts |
| `server-automation-agents` | managers, scheduler, autopilot, goals, focus, queues, model choice and spending, AI providers and runtimes | `server-automation-runs`; automation's parts |
| `server-catalogue` | places, periods, events, evidence, gazetteers, event catalogues | `server-automation-agents`; catalogue's parts |
| `server-media` | the media collections, imports, pictures, licences | `server-catalogue`; media's parts |
| `server-library` | sources, acquisition, ingest, collections, seed, the library pages | `server-media`; library's parts |
| `server-research` | articles and their pages, the research workflows, the agent registry, run targets | `server-library`; research's parts |
| `server-data` | backup, bundles, merges, maintenance, mirror, lint, the registry of every data contribution | `server-research` |
| `server` | `@main def histmersionServer`, the composition (builds every service, controller and registry; implements none), `server.views` (operations joining domains), `server.instance` (version, health, about, the page's config and counters, restart); the native image; the suites that need every domain at once | `server-data`, every `*-surface`, `*-infra`, `*-config`, the operations runtime, the HTTP and MCP adapters, the plugin host |
| `cli` | `@main def histmersionCli`, the command line generated from the operation catalogue, the console adapters; also on the test class path only of `server-automation-runs` and `server`, so the end-to-end harness drives the CLI against a served composition (owner decision 2026-12-19, `Architecture.testEdges`, pinned by `FixtureEdgesSuite`; the CLI itself stays database-free) | every `*-wire` (JVM), `cli-kernel`, `console`, the boundary instances for scallop; `util-storage-infra` (the files it reads: the user's settings file and the token file, through `Files` as the server reads them) and `util-settings-config` (`reference.conf` and the layers that resolve `cli.*`) — never another model, infra or surface part, never `util.database` |
| `web` | `@main def histmersionWeb`, the Laminar page | every `*-wire` (JS), `web-kernel` — nothing else |

The ten server parts share the package `com.histmersion.server` and the area `server` (`Architecture.serverChain`,
`server-modules.md`). Each one's tests also read the compiled tests of every part before it and of `util-database-infra`
and `library-infra` (`Architecture.testSupport`, the `test-support` rows of `project-edges.tsv`). Every part but the root
is separation-checked from its first source; `ServerPartsSuite` checks the chain, the test support, the flags, the
700 KiB ceiling per source root and that no domain part's main code names personal. sbt compiles one server unit at a
time (the `server-compile` tag, `HistmersionBuild`).

## 2. The kernel projects

| project | holds | depends on | platform |
|---|---|---|---|
| `newtype` | `Newtype[A, C]`: opaque over Iron, no public unwrap (`kernel.md` §1); `Entity`-parameterised newtypes | Iron | JVM + JS |
| `nonempty` | `NonEmptyVector` | — | JVM + JS |
| `nonempty-derivation` | a Hearth `IsCollection` provider: Kindlings derives a `NonEmptyVector`'s codec and schema as a list refused when empty (`minItems: 1`); compile time only, a `% Provided` edge of every part that derives codecs or schemas, never in a binary | nonempty, Hearth | JVM + JS |
| `kernel-verified` | the kernel's decisions proved by Stainless (`verification.md` §3.1): historical and astronomical years, periods, the `int8range` encoding, page arithmetic; its check project `kernel-verified-check` | the Stainless library | JVM |
| `domain-kernel` | the shared kernel of the domain: `Principal`, `Permission`, `Granted[P]`, `Self`, `Creator`, `Licence`, `Attribution`, `Year`, `Period`, `LatLon`, `Revision`, `Problem` and `Outcome`, `Clock`, `IdSource`, `Transactor` and the transaction capabilities | newtype, nonempty, kernel-verified | JVM |
| `wire-kernel` | the client copies of the shared values (all `Pure`), `Html` and `html"…"`, `Markdown`, the JSON AST, `Operation` and `Surfaces` (descriptors only), the problem entry and `Outcome` on the wire | newtype, nonempty, boundary-json, boundary-text (a renderer's text), jsoniter, Kindlings, tapir core | JVM + JS |
| `boundary-json`, `boundary-db`, `boundary-config`, `boundary-cli`, `boundary-dom`, `boundary-text`, `boundary-faults`, `boundary-http` | the lifted instances that translate a newtype to and from the outside (`kernel.md` §2); the only code that can reach a newtype's raw value; `boundary-faults` turns an outside failure into a `Problem`; `boundary-http` reveals a `Secret` into an outgoing header (seen by `util-http-infra` only) | newtype + their one library (config: sconfig and its Kindlings reader; faults: domain-kernel; http: sttp client) | JSON, text: JVM + JS; DOM: JS; others JVM |
| `boundary-markdown` | Markdown → `Html` (flexmark with its tables extension, master's options), the result always through `Html.sanitised`: the server pages' rendered notes and full text | newtype, wire-kernel, flexmark | JVM |
| `boundary-yaml` | a newtype written into YAML through its lift (`Yaml[A]`, ordered fields, `null` for an absent value) and a note's front matter with its body, by snakeyaml with master's options: the source note (`library-infra`), later research's and the mirror's; the canonical agent definitions' front matter, which `automation-infra` reads to generate the agent trees (owner decision 2026-12-18); the CLI reads a local note's front matter with it to resolve `md_path` and sibling figures before sending them (owner decision 2026-12-15) | newtype, snakeyaml | JVM |
| `boundary-converter` | the converter HTTP protocol and its derived JSON codecs, `/health`, `/inspect` and `/convert`; page budgets and bounded refusal details; library uses its own `Converter` port through the infra adapter | newtype, domain-kernel, boundary-json, util-http-infra, jsoniter and Kindlings JSON derivation | JVM |
| `operations` | the registry runtime: binds each operation to its handler, projects REST (Tapir), MCP (Chimp) and the CLI descriptor, resolves the principal, grants permissions, maps problems to outcomes | domain-kernel, wire-kernel, tapir server, Chimp | JVM |
| `boundary-raster` | binary raster and vector-tile codecs; fixed file-format identifiers and algorithm constants belong here under the owner's format-part decision; `util-basemap-infra` uses it at the tile and elevation-file boundary | newtype, domain-kernel; no HTTP, storage or application area | JVM |
| `boundary-geometry` | binary geometry codecs (EWKB and WKB, as master's bundle archives carry them); fixed format masks, flags and SRIDs belong here under the owner's format-part decision; only `catalogue-infra` and `media-infra` (located figures in bundles, owner decision 2026-12-15) use it | newtype, domain-kernel; no HTTP, storage or application area | JVM |
| `console` | the `Console` interface and stream adapters (as today); also on the test class path only of `server` and `server-catalogue` (`liveTileOrder`; owner decision 2026-12-23), for test programs whose stdout is a protocol a dev script reads (owner decision 2026-12-15, `Architecture.testEdges`, pinned by `FixtureEdgesSuite`) | — | JVM |
| `util-http-fixtures` | HTTP test fixtures in main scope: `Loopback` (a port-0 loopback `com.sun.net.httpserver` with its routes, started and stopped) and `EndlessUpload` (a raw-socket chunked request body sent until the peer answers, closes or stalls, or a ceiling is reached, reporting the whole chunks sent and how it ended); on the test class path only of `util-http-infra` and `server` (the ingest replay's never-ending upload, M4 W6a; owner decision 2026-12-20, `Architecture.testEdges`, `test->compile`, pinned by `FixtureEdgesSuite`); never on a main or runtime class path | util-http-model and the JDK | JVM |
| `wire-samples` | sample wire records in main scope (`com.histmersion.api.samples.<domain>`): each record built once from the real `api.*` types, its variants derived by optics, so a new required field fails compilation once, there; the server's tests export chosen samples as JSON for the browser tests (`modules/web/test/fixtures/wire/`); on the test class path only of `server`, every domain surface and (as `wire-samples-js`) `web` (owner decision 2026-12-27, `Architecture.testEdges`, `test->compile`, pinned by `FixtureEdgesSuite`); never on a main or runtime class path | wire-kernel and every wire part | JVM + JS |
| `cli-kernel` | the CLI's runtime: command tree from operation descriptors, exit codes from outcomes, job following | wire-kernel, console, sttp client | JVM |
| `web-kernel` | the page's runtime: the one request type, typed state keys, the DOM facade, entitlements | wire-kernel (JS), Laminar | JS |
| `enforcement-rules` | the compiler plugin (`../enforcement.md` §3); a build input, never a run-time dependency | the Scala 3 compiler | JVM |
| `agent-sandbox` (only if D18's runtime is adopted) | the Histmersion capability library a TACIT-style runtime compiles agent code against (`agents.md` §3); the one part where `@assumeSafe` is allowed | domain-kernel, the read operations' wire types | JVM, run in a sidecar |

## 3. The areas and what each may see

The order of the current design (ADR 0077) is kept; it is a DAG, so a cycle cannot be
expressed.

| area | may see (model parts) | owns tables (`../inventory/database.md`) |
|---|---|---|
| `util.database` | — (domain-kernel only) | — (Flyway history) |
| `util.runtime` (threads, workers, brackets, the hot component graph), `util.storage`, `util.process`, `util.http`, `util.log`, `util.identity`, `util.jobs`, `util.settings` | other `util.*` lower in this list, except that `util.storage` sees only `util.runtime` (the CLI reads files through it and never reaches `util.database`) | identity: `instance`, `uid_aliases`, `tombstones`, `alias_tombstones`; jobs: `jobs`; log: `log_*` |
| `util.plugins` (the host) | `util.runtime` (the guard's time budget), `util.http`, `util.storage`, `util.process`, `util.settings`, `util.log` | — |
| `util.data` (backup, bundle, merge, checks, mirror, maintenance) | every `util.*` | `merges`, `merge_*` |
| `util.ocr`, `util.basemap` | `util.*` | — |
| `automation` | `util.*` | `agent_*`, `approvals`, `manager_*`, `plan_*`, `goals`, `goal_*`, `queue_items` (tasks, log) |
| `catalogue` | `util.*`, automation | `places`, `place_*`, `gazetteer_sources`, `land`, `periods`, `seed_versions`, `events`, `event_*`, `corrections`, `attestations`, `site_undated_*`, `map_changes` |
| `media` | `util.*`, automation, catalogue | `assets`, `asset_links`, `media_links`, `media_checks` |
| `library` | `util.*`, automation, catalogue, media | `sources`, `source_*`, `findings`, `finding_places`, `edges`, `unresolved_edges`, `assessments`, `retraction_watch`, `source_candidates`, `candidate_watches`, `acquire_*`, `upstream_quota`, `queue_items` (acquire) |
| `research` | `util.*`, automation, catalogue, media, library | `articles`, `article_*`, `review_ledgers` |
| `personal` | `util.*` | `bookmarks`, `notes`, `read_marks`, `ui_seen` (the boards' seen marks: the server implements no repository) |
| `server` | everything | — |

A lower area reaches a higher one only through an interface the lower one owns and the higher one implements
(`features.md` §6): `WorkflowDefinition`, `ToolContribution`, `ManagerKindDefinition`, `ObjectiveProgress` (automation),
`DataContribution` (util.data), `MapLayer` and `PassageSource` (catalogue), `SourceReferrer` (library), `Referable`
(personal). The higher area's implementation lives in its own model part; the composition registers it.

The same order holds within each part kind: `library-wire` may depend on `catalogue-wire`, never the reverse;
`library-infra` on `catalogue-infra` never (infra parts do not see each other: a feature reaches another's data only
through that feature's service, G12).

## 4. The edges, generated

The project list and every `dependsOn` edge are **generated** from one table in the build's enforcement plugin
(`project/enforcement/Architecture.scala`, `../enforcement.md` §2): areas, their order, their parts and the extra
interface edges. `build.sbt` declares no `dependsOn` and no `libraryDependencies` for an area part; it may only add
settings the plugin does not own (a module's description, its resources). A hand-written edge is a load error.

```
                 server ─────────────────────────────────────────────┐
                   │  (every surface, infra, config)                  │
   cli ── *-wire(JVM)            web ── *-wire(JS)                    │
                                                                      ▼
  research-surface ──► research-model ──► library-model ──► media-model ──► catalogue-model ──► automation-model ──► util.*-model ──► domain-kernel
        │                    ▲                                                                                                      ▲
        └──► research-wire ──┼──► library-wire ──► … ──► wire-kernel                                                                   │
  research-infra ────────────┘──► util.database ──► boundary-db ──────────────────────────────────────────────────────────────────────┘
```

## 5. Libraries per part (allow-list, by part kind, in the plugin)

| part | allowed third-party organisations (and nothing transitive outside them) |
|---|---|
| verified | `org.scala-lang`, `ch.epfl.lara:stainless-library` (decision D24; named in code only here, E-VERIFIED); its check project: Stainless's pinned compiler (`ch.epfl.lara` scala3-compiler and library) and `stainless-dotty-plugin`, never on any other class path |
| model | `org.scala-lang`, `io.github.iltotore` (iron), `com.softwaremill.ox` (core; named in code by `util.runtime` only, `capabilities.md` §3.2), `kindlings-optics`, `kindlings-parser`, `io.scalaland` (chimney) with chimney-iron `% Provided` for every data transformation (owner decision 2026-12-14: Chimney is the only way to convert between layers, and is used for any other mapping it can derive); `stainless-library` only through the area's verified part |
| infra | the above + `com.augustnagro` (magnum), `org.postgresql`, `com.zaxxer` (Hikari), `org.flywaydb` (util.database only), `com.softwaremill.sttp.client4` (util.http only); snakeyaml through `boundary-yaml` only (`library-infra`, the source note; research's and the mirror's stores when they come; `util-data-infra`, the merge resolution file, owner decision 2026-12-15) |
| wire | the above minus ox + `com.github.plokhotnyuk.jsoniter-scala`, Kindlings and Hearth (`com.kubuszok`, compile-time derivation modules `% Provided`), `com.softwaremill.sttp.tapir` (core and tapir-jsoniter-scala, the JSON body over the derived codecs) |
| surface | the model and wire sets + `io.scalaland` (chimney), chimney-iron `% Provided`; flexmark through `boundary-markdown` only |
| `boundary-markdown` | the wire set + `com.vladsch.flexmark` (`flexmark`, `flexmark-ext-tables` and the `flexmark-util-*` they bring), `org.jetbrains:annotations` |
| `boundary-yaml` | iron + `org.yaml:snakeyaml` (D21 (b), its spike on 2026-12-05), mapped by hand |
| config | the model set + sconfig and its Kindlings derivation |
| boundary-json (JVM and JS) | iron, jsoniter-scala-core, tapir-core, `kindlings-jsoniter-derivation` and its `kindlings-jsoniter-json` AST; Kindlings derivation is permitted in `com.histmersion.kernel.boundary.json` (owner decision 2026-12-07) |
| cli | wire set + scallop (in `boundary-cli` and `cli` only), sttp client; what `util-storage-infra` and `util-settings-config` bring (no JDBC driver, pool or Flyway: `util.storage` sees no `util.database`) |
| web | wire set (JS) + Laminar, scala-js-dom |
| server | everything above (flexmark included) + tapir netty-sync, Chimp, scribe with its SLF4J 2 provider `scribe-slf4j2`, `kindlings-di`; test scope: `tapir-openapi-docs` (without quicklens) and `kindlings-tapir-openapi-jsoniter`, the OpenAPI document compared with master's (sttp-apispec 0.12 evicts Chimp's 0.11, as on master) |
| upstreams, and the plugins that read upstream answers (fetchers, events, media, gazetteers) | `org.scala-lang`, iron, sttp client core, jsoniter-scala core with `kindlings-jsoniter-json` (the AST only, no derivation: an upstream's answer is JSON no record of ours describes; owner, 2026-12-05) |
| plugins-calibre | `org.scala-lang`, iron, sttp client core, jsoniter-scala core with `kindlings-jsoniter-json` (AST only, no derivation, for calibredb machine JSON and sqlite3 JSON; owner, 2026-12-06) |
| the other plugins (ai-http, ai-cli, vaults), plugin-api, plugin fixtures | `org.scala-lang`, iron (and sttp client core, the plugins) |
| every part, test scope | munit, scalacheck, `kindlings-scalacheck-derivation`, `kindlings-diff-derivation`, `kindlings-fast-show-pretty` |

A library a part does not list fails dependency resolution of that part (`../enforcement.md` E-LIB). Adding one is an
edit of the protected plugin, i.e. an owner decision. Where a concern has a Kindlings module, that module is the only
one listed (`dependencies.md`); a known alternative on any class path is E-ALTERNATIVE.

## 6. Plugins

| project | depends on | never sees |
|---|---|---|
| `plugin-api` | `newtype` (its own `Pure` newtypes), the Scala library | every area, the kernel's problems, JSON, the database |
| `plugin-host` (= `util.plugins` model + infra) | plugin-api, `util.runtime`, `util.http`, `util.storage`, `util.process`, `util.settings` | domains |
| `upstreams-<service>` (openalex, crossref, archiveorg, core, pmc, europepmc, wikidata, jats, landing, dating, media, unpaywall) | plugin-api, sttp core, the JSON AST (`kindlings-jsoniter-json`) | the host, every area |
| `plugins-<kind>` (fetchers, events, media, gazetteers, ai-http, ai-cli, calibre, vaults) | plugin-api, their upstreams; `plugin-testkit` on their test class path only (`Architecture.testEdges`), as a plugin author's tests have it | the host, every area |
| `plugin-testkit` | plugin-host | areas |
| `plugin-fixtures/*` | plugin-api only; never on the server's class path (`testkit-probe` is on `plugin-testkit`'s test class path only, and `media-trace` on the test class path only of every server part, for the media import's HTTP trace through the plugin guard (owner decisions 2026-12-15 and 2026-12-23), and `hello-ai` on the test class path only of every server part, a third-party AI provider through the server's real factory (owner decisions 2026-12-19 and 2026-12-23): `Architecture.testEdges`, `test->compile` edges pinned by `FixtureEdgesSuite`) | everything else |
| `plugin-resolver` | console, coursier, `util-storage-infra` (every file through `util.storage`; owner-approved 2026-12-21) | everything else |

`Architecture.runtimeEdges` adds every first-party `Plugin` part to every server part with `runtime->compile`
mappings, so each part's suites discover the plugin set the server discovers. They and their upstreams are absent
from every server part's compile class path. No other part gets a runtime edge;
fixtures and the testkit stay off the server's runtime class path. `LoadCheck` checks the configuration mapping
as well as each target, so changing a runtime edge to a compile edge fails E-GRAPH. The architecture suite checks
the runtime targets and the server's transitive compile graph.

## 7. What this costs and why it is worth it

About 70 sbt projects (6 domains × 4 parts, 13 supporting areas × 2–3, the kernel, the plugins), plus about a
dozen for the verified parts and their check projects (kernel, `util.jobs`, `util.data`, library, research, automation), against 30 today.
sbt 2 builds independent projects in parallel and caches per project, so a change to `library-model` recompiles
library and research only. The cost is the project count in the IDE and a longer cold load; the gain is that the
three most expensive classes of violation today (G7 layers, G12 feature boundaries, G24 client dependencies — together
more than half of the tolerated findings) cannot be written at all. The alternative (one project per layer, the
direction checked by the compiler plugin) is a fallback recorded as decision D2 in `../README.md`.
