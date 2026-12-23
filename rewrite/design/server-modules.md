# Splitting the server into parts by domain

Status: plan (2026-12-23), for the lane that does it once the M9 stack has landed. It supersedes
`rewrite/design/server-test-split.md` on the branch `plan-server-test-split`, which split only the server's tests into
eight test-only projects in one package.

The owner decided on 2026-12-23: "as far as I can, server can be split by the domains/subdomains/supplementary domains,
we'd set up a direction between them, tests would follow splitting domains into modules. However many modules we'll
get by following the relations within them is the right amount." The reason: `server/Test` (395 sources, 3.1 MiB, one
compiler run with capture checking) does not compile within the 4 GB sbt heap that is now mandatory on the owner's
Mac, and CI drops to 4 GB once the split is done.

Every count, size and file list was taken from `m9-stack` at `86f680f2b2` (the integrated M9 stack, 225 commits above
`origin/next` at `dc2065c47b`). `origin/next` alone has 84 main and 287 test sources in the server; M9 adds 30 and 108.
A source added after `86f680f2b2` is placed by the rules of §2.1 when the moves run (§7, C2 and C3–C10).

## 0. Decisions in brief

- **Ten parts replace the one `server` project.** Nine new parts and the composition root, in one fixed direction:
  `server-util` → `server-automation-runs` → `server-automation-agents` → `server-catalogue` → `server-media` →
  `server-library` → `server-research` → `server-personal` → `server-data` → `server`. Each part sees the parts to its
  left and never one to its right. Automation is the one domain split by subdomain (runs and approvals below; agents,
  managers, scheduler, autopilot, goals and AI above), because its tests alone are 663 KiB.
- **Main and tests both follow.** Each part has its main sources (the server's wiring of that domain) and its tests.
  The root `server` keeps `@main def histmersionServer`, the native image, the boot (`Serving`), the full composition
  and the tests that need every domain at once: the whole OpenAPI and MCP contracts, the workflow replays that boot the
  whole server, the whole-registry listings.
- **The biggest compile unit becomes the root's tests at about 650 KiB, against 805 KiB for `catalogue-model` main,**
  the largest unit outside the server, which compiles under the cap today. Today's `server/Test` is 3 179 KiB. The
  biggest domain unit is `server-library`'s tests at 526 KiB. §4.2 has every part; §8 has how the claim is proven.
- **Composition is split first; that is the real work.** `Composition` (134 KiB, about 170 constructor fields and 230
  members), `ServerAnswers` (74 KiB) and `TestComposition` (63 KiB) join every domain. 84 domain test files
  (879 KiB) build a `TestComposition` only to reach their own domain's controllers. They can move down only once
  each part owns a composition of its own domain. Moving files alone, as the superseded plan did, leaves those 97 in
  the root (§3.3, §5).
- **Thirteen references point against the direction.** The seven in main code are broken by the repository's
  existing pattern: the lower part owns a port or a value, and a higher part or the root supplies it. The six in the
  tests are broken by dividing two shared fixtures, carving two HTTP tests out of one contract and placing three
  groups of suites where they can see what they use (§3).
- **The package stays `com.histmersion.server`.** Moves are pure renames, `private[server]` keeps working, and the
  native-image metadata (keyed by class names) stays valid. All ten parts share the rules plugin's root, as an area's
  model, infra and surface parts share theirs.
- **Twelve pull requests, enforcement first and last** (§7): E1 declares the parts and edges, C1 breaks the upward
  references in place, C2 moves the main sources, C3–C10 give each part its composition and move its tests
  (bottom-up), and E2 removes the server's spare edges and lowers `.jvmopts` to `-Xmx4g`.

## 1. What was measured

### 1.1 Inventory

The server part is one project, `server` (`project/enforcement/Architecture.scala:654`, kind `Client`, root
`com.histmersion.server`, directory `modules/server`). It depends on every area's surface, infra and config parts and
on `operations`. Its test class path adds `cli`, `console`, `plugin-fixtures-media-trace`, `plugin-fixtures-hello-ai` and
`util-http-fixtures` (`Architecture.testEdges`), and its runtime class path adds every first-party plugin
(`Architecture.runtimeEdges`).

| sources | files | bytes | packages |
|---|---:|---:|---|
| `modules/server/src/main/scala` | 114 | 665 919 | 85 at the package root (`histmersionServer` among them), 20 in `views/`, 9 in `data/` |
| `modules/server/src/test/scala` | 395 | 3 254 992 | 374 at the package root (the nine `@main` test programs among them), 16 in `views/`, 4 in `logging/`, 1 in `data/` |
| `modules/server/src/main/resources` | | | `web/` (the page's static assets), `META-INF/native-image/com.histmersion/server/` |
| `modules/server/src/test/resources` | | 22 MiB | `oracle/` (m8, m9, research, web, merge, …), `contract/`, `periods/`, `events/`, `gazetteer/`, `ingest/`, `acquisition/`, two `*-fixture.conf` |

### 1.2 How the graph was derived

The graph is token-level and over-approximates, so it can report an edge that does not exist but cannot miss one that
does. That is the safe direction for a layering, and the compile of each part (§8) is the proof.

1. **Areas a file names.** Each import was read, multi-line brace imports included, and mapped to its area:
   `domain.<a>`, `api.<a>` and `config.<a>` map to the domain `<a>` or the supporting area `util.<a>`; `util.<a>` maps to
   itself; the kernels, `operations` and third-party imports map to none.
2. **Server files a file names.** Every top-level definition of the 509 sources was matched against every other
   source's unqualified identifiers, plus the names it imports from `server`. A use the file imports from another
   package (`domain.automation…Contributions`, `Gazetteer.Contributions`) does not count. No top-level name is
   defined twice in the server.
3. **What a test reaches through the composition.** For the 185 tests that build a `TestComposition` or name
   `Composition`, `Serving` or `ServerAnswers`, the `Composition` members they call (`composition.placesControllers`)
   were collected, through each value bound to a composition. Each member is classified by the areas of its declared
   type. The `"/api/<x>"` paths a test sends (a suite that tests catalogue routes over HTTP imports no catalogue type)
   were mapped to their operations' domains. A test that serves the whole composition (`.serving(`,
   `LibraryOracleServer.served`) or reads a whole-registry member (`listing`, `requirements`, `jobKinds`,
   `lentTools`) belongs to the root.
4. **Placement.** A file starts at the highest part its own areas need: util < automation (runs or agents by name) <
   catalogue < media < library < research < personal < data. It is then lifted to the highest part of any server file
   it names, until nothing moves. The four whole-server files (`Composition`, `Serving`, `ServerAnswers`,
   `TestComposition`) and `LibraryOracleServer` are split (§5), so a reference to them lifts nothing. The cycles of §3
   are the references that would otherwise have lifted a file to a part its domain does not belong in.

The scripts were throwaway and are not committed. The lists in Appendix A are their result, and C2's move tool reads
those lists (§7).

### 1.3 The reference unit for 4 GB

The largest compile units outside the server, on `m9-stack`, all capture-checked:

| unit | files | bytes |
|---|---:|---:|
| `catalogue-model` main | 79 | 824 861 |
| `automation-model` main | 150 | 791 819 |
| `library-model` main | 97 | 776 034 |
| `research-model` main | 49 | 522 441 |
| `catalogue-infra` main | 82 | 505 322 |
| `web` main (Scala.js) | 74 | 440 875 |
| `catalogue-infra` test | 65 | 431 051 |
| `automation-model` test | 53 | 393 576 |

The owner reports that only `server/Test` fails under the 4 GB cap. `catalogue-model` main, at 805 KiB, is therefore
the largest unit known to compile in 4 GB. This plan keeps every server unit at or below 700 KiB, a fixed ceiling
that an architecture suite then enforces (§6.6), about 13 % under the reference.

## 2. Groups and the graph between them

### 2.1 The classification rules

The order of the domain table (`modules.md` §3) is kept, with two server-only additions:

| part | holds | rule |
|---|---|---|
| `server-util` | the HTTP plumbing, authentication and sessions, the page shell (`WebPage` and the web assets), the log, settings and reload, the plugin boot, the identity, jobs, log and database data protocols, About; the shared test fixtures and oracle readers | names only supporting areas |
| `server-automation-runs` | runs, steps, leases, approvals, the run supervisor, storage, budgets and errors | automation, and the file is `Run*`, `Lease*`, `Step*`, `DurableWorker*`, `Approval*`, `AutoApproval*`, `Automation{Ledger,Capture,Transcript}*`, `QuotaPublication*` or `DrainSettling*` (with its `InMemory`/`Postgres` prefix) |
| `server-automation-agents` | managers, scheduler, autopilot, goals, focus, queues, subjects, hint book, model choice and spending, AI providers and runtimes, the agent trees | any other automation file |
| `server-catalogue` | places, periods, events, evidence, gazetteers, event catalogues, map tiles' events | catalogue |
| `server-media` | the media collections, imports, pictures, licences | media |
| `server-library` | sources, acquisition, ingest, collections, seed, covers and figures of sources, the library pages | library |
| `server-research` | articles and their pages, the research workflows, the agent registry, run targets | research |
| `server-personal` | bookmarks, notes, reading marks, and their owners resolved in every domain (`PersonalOwners`) | personal; it sits above research because an owner of a personal record is any domain's referable |
| `server-data` | backup, bundles, merges, maintenance, mirror, lint and the registry of every data contribution (`data/Contributions`) | joins every domain's data contribution |
| `server` | the boot, the full composition, the whole registry, the native image; the suites that need every domain | the rest |

A test follows its contract: the `InMemory…Suite` and `Postgres…Suite` twins go where their contract goes, except
where §3.2 (item 11) says otherwise.

### 2.2 The measured edges between groups

Counted after the cycle breaks of §3: how many files of the row's part name a file of the column's part. Every edge
points left. The direction holds over all 509 files, with no exception.

| from \ to (main, test) | util | runs | agents | catalogue | media | library | research | personal | data |
|---|---|---|---|---|---|---|---|---|---|
| runs | 10 t | | | | | | | | |
| agents | 3 m + 3 t | 8 m + 11 t | | | | | | | |
| catalogue | 8 m + 7 t | | | | | | | | |
| media | 7 m | | | | | | | | |
| library | 7 m + 9 t | 1 m + 4 t | 4 t | 1 m | 1 m + 11 t | | | | |
| research | 3 m + 18 t | 15 m + 27 t | | | | 1 m + 3 t | | | |
| personal | 1 t | | 1 t | | 1 m | 2 t | 5 m | | |
| data | 14 m + 36 t | 2 m + 3 t | 1 m | | | 9 t | 2 t | | |
| server | 44 m + 20 t | 19 m + 13 t | 8 m | 14 m | 1 m + 4 t | 35 m + 5 t | 24 m + 6 t | 3 m | 21 m + 1 t |

("m" counts references into the column part's main sources, "t" into its tests.) The measured graph is sparser than
the declared chain. Research reaches no catalogue, media or agents server code, and catalogue reaches no automation
server code. The declared edges still follow the chain (§4.1), so that a later reference in the domain direction never
needs an enforcement change.

## 3. Cycles found and how each is broken

The table lists every reference that points against the direction, before the breaks. Each one is broken the way
`modules.md` §3 prescribes: the lower part owns an interface and a higher part implements it. Either the code moves to
the side that already knows both, or a value is passed in rather than reached for.

### 3.1 Main code (seven)

| # | file (part) | references | break |
|---|---|---|---|
| 1 | `BodyCap` (util) | `Composition.BodyLimit` | the `BodyLimit` type moves from `Composition`'s companion to `BodyCap`'s companion; `Composition` names it there |
| 2 | `BackupWiring`, `MaintenanceWiring` (data) | `Composition.dataRegistry` | they call `data.Contributions.registry`, which `Composition.dataRegistry` already returns (same part, `server-data`) |
| 3 | `EventComponents` (catalogue) | `Composition.catalogueInfos` | `catalogueInfos(conf: EventsConfig)` moves to `EventComponents`' companion; `Composition` calls it there |
| 4 | `RunCheckClients` (runs) | `Serving.Bundled` | `Serving.Bundled` moves to a top-level `Bundled` in `server-util` (it is the bundled reference configuration, needed by every boot) |
| 5 | `ServerPages` (library), `views/ArticleRoutes` (research) | the `ServerAnswers` type | they take `operations`' `Answers`, the trait `ServerAnswers` extends; they call only `answers.error(problems)` |
| 6 | `RunErrors` (runs) | `domain.library.workflows.EnrichmentCheck` (its `QuoteNotInWindow` refusal, `RunErrors.scala:126–134`) | the library's refusal wording becomes a contribution: `RunErrors` takes a `RunErrors.Wording` (a partial function from a refusal to stored text) that `server-library` supplies and the root composes; the run tests use the empty one |
| 7 | `EventComponents` (catalogue) | `domain.library.search.PostgresEventSourceFilter`, `config.library.LibraryConfig` (paging) | `EventComponents` takes catalogue's own port `EventSourceFilter` (already the catalogue's interface that the library implements) and the paging record as parameters; `server-library` builds `PostgresEventSourceFilter` and the paging |

`MapTilesComponents` (library) names `EventComponents`. Once #7 lands it names a lower part, which is allowed.

### 3.2 Tests (six)

| # | file(s) | why it points up | break |
|---|---|---|---|
| 8 | `TestComposition` (root) | 209 tests name it: 103 build the whole composition, 106 read only its companion's constants (`clock` 109×, `owner` 102×, `origin` 32×, `reader` 23×, `offline` 21×, `researcher`, `passages`, …) | the companion's constants move to a fixture type in `server-util`'s tests; each part's tests get a test composition of their own part (§5.4); the full `TestComposition` stays in the root for the suites of §2.1's last row |
| 9 | `LibraryOracleServer` (root) | 113 uses of `.bundled`, 13 of `.stored`, 10 of `.settings`, 1 of `.checks`, 3 of `.Places` and 9 of `.served` (the whole server over HTTP) | `bundled` (the bundled configuration text) goes to `server-util`'s tests with #8's constants; `stored`, `settings`, `checks` and `Places` go to `server-library`'s tests; `served` stays in the root |
| 10 | `AssetServiceContract` (library, 147 KiB) | two of its tests (lines 584–766, 9.3 KB: "HTTP note import publishes…" and "HTTP seed imports only inside the corpus folder…") serve the whole composition | the two tests move into a new root suite; the contract and its twins stay in `server-library` |
| 11 | the `Postgres` twins of media's store contracts (`PostgresMediaStoreSuite`, `PostgresBuiltinImportSuite`, `PostgresImportsSurfaceSuite`, `PostgresOwnImportSuite`, `PostgresPluginMediaImportSuite`, `PostgresRegisteredMediaSuite`) | `PostgresMediaStoreSuite` builds media's `MediaSources` port from library-infra (`PostgresSourceFacts`, `PostgresSourceRepository`) | the port is media's and the library implements it, so the `Postgres` twins run in `server-library`, which sees both; the contracts and their `InMemory` twins stay in `server-media` |
| 12 | `CurrencyWorkflowContract` (library), `DataMergeLawSuite`, `DataTreeSuite`, `ImportCompositionSuite` (util/data) | they use `AcquisitionWorkflowReplay` and `DataWorkHarness`, which boot the whole server (`.serving(`) | they stay in the root with their harnesses. Contingency: if the root's tests outgrow the ceiling, a library-level boot (`server-library` building only the library's slice of `Serving`) moves the replay cluster down, about 171 KiB (§8.1) |
| 13 | `MediaJobsContract` (`production.composition.jobKinds`, one assertion), `MediaReadRoutesSuite` and `AssetLinkRoutesSuite` (`/api/bookmarks`) | one whole-registry member, a personal route | accepted as placed (root and `server-personal`). Optional: carve the bookmark and job-kind assertions, which moves `MediaJobsContract` and its twins (23 KiB) to `server-media`, and `MediaReadRoutesSuite`, `MediaWriteRoutesSuite`, `IiifHttpSuite` and `AssetLinkRoutesSuite` (45 KiB) back to `server-media` |

Appendix B lists the 71 test files that move above their own areas' part, and what moved each one.

### 3.3 The whole-server files

`Composition`, `Serving`, `ServerAnswers` and `TestComposition` are not cycles to break but joins to divide: each
names every domain. A domain part cannot depend on them, and the root cannot be made smaller without dividing them. §5
divides them by domain. The cycle analysis above assumes that division; without it, the 84 test files of §0 stay in
the root, and its tests grow to 1.5 MiB.

## 4. The module set

### 4.1 The DAG

```
server-util ─► server-automation-runs ─► server-automation-agents ─► server-catalogue ─► server-media
                                                                                             │
   server ◄─ server-data ◄─ server-personal ◄─ server-research ◄─ server-library ◄──────────┘
```

Each arrow means "the part to the right depends on the part to the left (compile and test support)". The chain is
linear, which is what "a direction between them" asks for. Within it, each part's compile edges are generated as:

| part | server parts it depends on | area parts it depends on (surface, infra, config) |
|---|---|---|
| `server-util` | — | every `util.*` area, `operations` |
| `server-automation-runs` | `server-util` | + automation |
| `server-automation-agents` | `server-automation-runs` | + automation |
| `server-catalogue` | `server-automation-agents` | + catalogue |
| `server-media` | `server-catalogue` | + media |
| `server-library` | `server-media` | + library |
| `server-research` | `server-library` | + research |
| `server-personal` | `server-research` | + personal |
| `server-data` | `server-personal` | — |
| `server` | `server-data` | everything, as today (`partsOf(Surface/Infra/Config)`, `operations`) |

Every part depends on the area parts its domain sees (`Architecture.domainAreas` order). An area part never depends on
a server part. `server` keeps its current edges and gains `server-data`. That edge is direct, and the others come
transitively, so `LoadCheck`'s expected set lists only the declared edge.

### 4.2 The parts, their sizes and their test class paths

Moved as they are (C2 and C3–C10 without the hub division). The estimate after §5's division is the last two
columns.

| part | directory | main files / bytes | test files / bytes | largest test source | main after §5 (est.) | tests after §5 (est.) |
|---|---|---|---|---|---:|---:|
| `server-util` | `modules/server/util` | 27 / 66 412 | 52 / 275 320 | `ListenerSuite` 26 942 | ≈ 110 KiB | ≈ 300 KiB |
| `server-automation-runs` | `modules/server/automation-runs` | 12 / 31 522 | 39 / 268 701 | `RunSurfaceContract` 24 914 | ≈ 60 KiB | ≈ 270 KiB |
| `server-automation-agents` | `modules/server/automation-agents` | 7 / 19 347 | 68 / 410 397 | `AiTrafficSuite` 46 121 | ≈ 45 KiB | ≈ 410 KiB |
| `server-catalogue` | `modules/server/catalogue` | 7 / 34 249 | 16 / 107 495 | `EventReadSuite` 22 648 | ≈ 50 KiB | ≈ 115 KiB |
| `server-media` | `modules/server/media` | 2 / 14 788 | 29 / 145 994 | `OwnImportContract` 16 857 | ≈ 26 KiB | ≈ 145 KiB |
| `server-library` | `modules/server/library` | 22 / 56 026 | 67 / 538 177 | `AssetServiceContract` 150 785 | ≈ 87 KiB | ≈ 530 KiB |
| `server-research` | `modules/server/research` | 24 / 56 824 | 37 / 323 079 | `ReviewWorkflowContract` 37 278 | ≈ 75 KiB | ≈ 320 KiB |
| `server-personal` | `modules/server/personal` | 1 / 2 162 | 6 / 76 054 | `MediaReadRoutesSuite` 26 496 | ≈ 5 KiB | ≈ 75 KiB |
| `server-data` | `modules/server/data` | 8 / 52 745 | 31 / 446 847 | `ResearchContributionSuite` 49 603 | ≈ 60 KiB | ≈ 440 KiB |
| `server` | `modules/server` | 4 / 331 844 | 50 / 662 928 | `TestComposition` 64 516 | ≈ 140 KiB | ≈ 650 KiB |
| **total** | | **114 / 665 919** | **395 / 3 254 992** | | | |

How the estimates were made. `Composition`, `ServerAnswers` and `Serving` were cut into their members, and each member
was assigned to the highest domain its text names. In `Composition`, util takes 23 KiB, automation 34, catalogue 4,
media 10, library 19, research 12, and 18 KiB of members name every domain (they stay in the root). `ServerAnswers`
splits as util 19 KiB, automation 11, catalogue 13, media 2, library 13 and research 8. Of `Serving`, 92 KiB is one boot
method that names every domain; only 14 KiB divides now. `TestComposition` is a 35 KiB class and a 22 KiB companion; the
companion's constants go down (#8), and the per-part test compositions are new code of 5–15 KiB each. The two root
numbers include the carve of #10 (+9 KiB).

Test class path, beyond the generated chain:

| part | test-only edges (`test->compile`) | runtime edges (`runtime->compile`) |
|---|---|---|
| every server part | `plugin-fixtures-hello-ai`, `plugin-fixtures-media-trace` (§6.2) | every first-party plugin (§6.2) |
| `server-automation-runs` | `cli` (`RunSurfaceContract` imports `cli.kernel`) | |
| `server-catalogue` | `console` (`liveTileOrder`) | |
| `server` | `cli` (`ReferencePages`, `ReferencePagesSuite`), `util-http-fixtures` (`UploadIngestSuite`'s `EndlessUpload`) | |

Test support (the compiled tests and resources of lower parts, `Test / exportedProducts`): each part gets every part
to its left, plus `util-database-infra` and `library-infra` as `server` has them today (`PartExtras.scala:130`). The
measured need is narrower (§2.2), but the closure keeps the rule one line, and sbt shares products, not test
class paths, so no test library or fixture travels with it.

## 5. Dividing the whole-server files

The division follows one shape for every part `P`, bottom-up:

- **`<P>Composition`** (in `server-<p>` main) holds the members of `Composition` that belong to `P` (Appendix C), and
  takes the lower part's composition as a constructor parameter. It is built from services, and it implements none,
  like `Composition` today. `Composition` (root) keeps the members that name every domain (`registry`, `listing`,
  `requirements`, `answers`, `jobKinds`, the boot hooks) and delegates the rest to the part compositions. It holds one
  value per part, and member names do not change.
- **`<P>Answers`** (in `server-<p>` main) is the slice of `ServerAnswers.wire` for `P`'s problems, chained: each one
  extends `operations`' `Answers` and passes what it does not know to the lower part's. `ServerAnswers` becomes the
  top of the chain (`DataAnswers` plus the root's few cases).
- **`Serving`** keeps its one boot method in the root for now. Each part takes the Postgres wiring of its own services
  out of it (14 KiB today) into its composition's companion (`<P>Composition.stored(…)`). Dividing the 92 KiB boot
  method itself is not needed for the 4 GB goal and is left for later (it is §3.2 #12's contingency).
- **`Test<P>Composition`** (in `server-<p>` tests) builds `<P>Composition` over `InMemory` services, with the lower
  part's test composition. A moved test changes one line, `TestComposition(…)` → `Test<P>Composition(…)`, because the
  member names it calls stay the same.

### 5.1 Order and size

| PR | part | `Composition` members (Appendix C) | `ServerAnswers` cases |
|---|---|---:|---|
| C3 | util | ≈ 70 | settings, storage, database, identity, jobs, log, plugin, maintenance permits |
| C4 | runs | ≈ 32 | runs, steps, approvals, run storage |
| C5 | agents | ≈ 55 | managers, scheduler, autopilot, goals, models |
| C6 | catalogue | 41 | places, periods, events, evidence, gazetteer |
| C7 | media | ≈ 45 | assets, covers, figures, imports, licences |
| C8 | library | ≈ 80 | sources, acquisition, ingest, collections, search, query |
| C9 | research + personal | ≈ 45 + 7 | articles, reviews, drafts; bookmarks, notes |
| C10 | data | ≈ 25 | backup, bundle, merge, mirror, lint |

The member counts come from Appendix C, after correcting by hand the members whose types the classifier could not
place. The compiler decides the final split: a member that fails to compile in its part moves up one part, never down.

### 5.2 `ServerAnswers` and the registry

`Registry(authentication, authorizer, log.answers(answers))` is generic: `operations` binds any operation set to its
handlers. Each part's composition builds its registry over its own `<P>Answers` chain, so a part's routes and tools
can be served in its own tests (`registry.rest(RunOperations, handlers)` is already how `RunSurfaceContract` does it).
Only the root's registry knows every operation, and the whole OpenAPI and MCP contracts are compared there.

### 5.3 What stays in the root

`histmersionServer`, `Serving` (the boot), `Composition` (the join and the whole-registry members), `ServerAnswers`
(the top of the chain), and in the tests the 50 files of Appendix A's last list: the OpenAPI and MCP contracts against
master, the reference pages, the workflow replays that boot the server, `DataWorkHarness` and its suites, the job
listings, the native checks, and the full `TestComposition`, `LibraryOracleServer.served` and `MediaOracleServer`.

## 6. Enforcement changes (`project/enforcement`, `modules/architecture`)

All in E1, except where E2 is named.

### 6.1 Part declarations (`Architecture.scala`)

A `serverParts` table beside `clients` (`Architecture.scala:653`):

```scala
val serverChain: Seq[(String, Seq[String])] = Seq(
  "server-util"              -> Architecture.utilAreas.map(_.name),
  "server-automation-runs"   -> Seq("automation"),
  "server-automation-agents" -> Seq("automation"),
  "server-catalogue"         -> Seq("catalogue"),
  "server-media"             -> Seq("media"),
  "server-library"           -> Seq("library"),
  "server-research"          -> Seq("research"),
  "server-personal"          -> Seq("personal"),
  "server-data"              -> Seq.empty
)
```

Each row is `single(id, Client, Seq("com.histmersion.server"), deps, …, directory = Some(s"modules/server/${suffix}"))`
with `area = "server"` (set with `.copy`, as `databaseFreeMechanisms` does), `captureChecked = true` and
`rulesPlugin = true`. `deps` is the previous row's id, plus the surface, infra and config parts of the row's areas and
of every area those areas see, plus `operations`. `libraries` and `allowed` are the server's own
(`L.tapirServer, L.chimp, L.scribe, L.di`; allowed `everyLibrary`). `L.openApiForTests` and `Libraries.apispecSchemes`
stay with `server` only, because `OpenApiContractSuite`, `ReferencePages` and `ReferencePagesSuite` stay there. `server`'s
`dependsOn` gains `"server-data"`. No library is added to any allow-list.

The rules plugin then receives what the server receives today (`area=server`, `part=client`,
`roots=com.histmersion.server`), so `mayDefineMain` (the test programs `RunContractCapture` and
`ApprovalContractCapture` in runs, `liveTileOrder` and `copyCatalogueServer` in catalogue, `iiifTimingServer` and
`iiifNativeSmoke` in media, `mediaNativeSmoke` in util, `generateReferencePages` and `generatePlugin` in the root), the package rule
and E-CONCEPT behave as before. E-CONCEPT covers every part of one kind, so the new `<P>Composition`, `<P>Answers` and
`Test<P>Composition` names have to be unique among the `Client` parts (`cli`, `web` included). They are unique today.

### 6.2 Edges

| relation | rows | where |
|---|---|---|
| compile chain and area parts | §4.1 | `serverParts` |
| `runtime->compile` first-party plugins | every server part | `Architecture.runtimeEdges`: `if part.area == "server"` instead of `part.id == "server"` |
| `test->compile` `plugin-fixtures-hello-ai`, `plugin-fixtures-media-trace` | every server part | `Architecture.testEdges` |
| `test->compile` `cli` | `server-automation-runs`, `server` | `testEdges` |
| `test->compile` `console` | `server-catalogue` (E1); dropped from `server` in E2 | `testEdges` |
| `test->compile` `util-http-fixtures` | `server` (unchanged) | `testEdges` |
| test support | every server part: the parts to its left, `util-database-infra`, `library-infra` | new `Architecture.testSupport(part)` |

Why each server part gets the plugins and both fixtures. The plugin set is discovered from the run-time class path
(`PluginBoot`, `RegisteredGazetteers`, `RegisteredCatalogues`, `RegisteredMedia`), so registry answers depend on what is
present. `FirstPartyPluginsSuite` (util) expects `hello-ai` to be present and disabled, `AiProvidersSuite` (agents)
expects it registered, and the media suites trace through `media-trace`. Every suite was recorded against the
server's class path, so every part keeps that class path. The first-party plugins stay off every compile class path
(`runtime->compile`, as `LoadCheck` checks today). The native image is built from `server`'s runtime class path only,
so nothing new is shipped.

In `HistmersionBuild.project` (`HistmersionBuild.scala:100–105`) nothing changes but the tables it reads. `LoadCheck.projects`
(`LoadCheck.scala:81–89`) gains the test-support rows, so a hand edge stays an E-GRAPH failure. `LibraryCheck.inheritedByTests`
(`LibraryCheck.scala:24`) gains the libraries reached through `testSupport`. `PartExtras`' architecture resource
generator (`PartExtras.scala:88`) writes a `test-support` row per entry into `project-edges.tsv`.

### 6.3 Test database, web assets, plugin repository (`PartExtras.scala`)

- Each server part gets `TestDatabase.settings ++ Architecture.testSupport(part).flatMap(TestDatabase.sharedWith)`. Each part
  writes its own identical `histmersion/test-database.tsv`. Suites take their scratch databases by suite name, and suite
  names are unique across the parts.
- `WebAssets.server` (the linked page, `style.css`, `build-id.txt`) moves from `server` to `server-util`, the part that
  holds `WebPage` and whose `WebPageSuite` reads them. C2 moves the static `src/main/resources/web/` with it. At run
  time the assets are on `server`'s class path through `server-util`, and the native image's resource globs
  (`reachability-metadata.json`) name paths, not jars.
- `NativeImage.settings`, `PluginRepository.server` (`pluginRepo`, `pluginPlatformCheck` over `server`'s `Runtime /
  update`), `Libraries.apispecSchemes` and the native-image metadata stay on `server`.

### 6.4 Flags (`Flags.scala`)

`SeparationChecking.deferred` has a `"server"` entry today ("SessionKey Java crypto arrays require empty captures; WebPage
fresh.rd asset result escapes"), which covers the server's main and test sources. Under it, none of the 3.2 MiB of
server tests has been separation-checked. E1 changes the lookup, not the map: `enabled(part)` reads
`!deferred.contains(if part.area == "server" then "server" else part.id)`. The one entry then covers the same code in its
new parts, the map does not grow, and no source is newly exempted. Lifting the deferral, one part at a time from the
bottom, is a tightening that each part's owner may land later. The capture-checking and other flags come out equal to
`server`'s, which `LoadCheck.verified` compares.

### 6.5 Compile limit (`HistmersionBuild.scala`)

sbt compiles independent units in parallel inside one JVM, so two server units would share the 4 GB heap. In a linear
chain, `server-<n+1>/compile` and `server-<n>/Test/compile` are independent. One tag covers every server unit:

```scala
val serverCompile: Tags.Tag = Tags.Tag("server-compile")
// per server part:  Compile / compile / tags += (serverCompile -> 1),  Test / compile / tags += (serverCompile -> 1)
// global:           Global / concurrentRestrictions += Tags.limit(serverCompile, 1)
```

Other projects still compile alongside a server unit, as they do alongside `server/Test` today.

### 6.6 Architecture suites

- **`FixtureEdgesSuite`.** E1 adds the rows of §6.2 and keeps the server's. Its first test's name becomes "only the
  plugin testkit's and the server parts' tests see a plugin fixture". Its second test's set gains the `cli` and `console`
  rows. Its third test (util.http's fixtures reach only `server` and `util-http-infra` tests) is unchanged. E2 removes
  `server -> console`.
- **`PluginEdgesSuite`.** The runtime set becomes `plugins.flatMap(p => serverParts.map(_ -> p)) + ("cli" -> "plugins-calibre")`.
  "The server's compile graph cannot reach plugins" is checked from every server part.
- **New `ServerPartsSuite`**, over `project-edges.tsv`, `source-layout.tsv` and a generated `test-layout.tsv` (each part's
  test source roots and their byte counts, written beside `source-layout.tsv`). It checks:
  - (a) each server part's compile edges to other server parts are exactly its predecessor, and `server` depends on
    `server-data`;
  - (b) no server part other than `server` holds a main-scope `@main`, the native image or the plugin repository task;
  - (c) every server part's `src/main/scala` and `src/test/scala` are each at most 700 KiB. The ceiling is a constant,
    not a baseline: a part that outgrows it is split again;
  - (d) every `test-support` row of a server part points to a part to its left or to the two database fixture parts,
    and the closure is complete;
  - (e) (E2) the root's tests hold no source whose own areas and composition use (§1.2) place it in a lower part. It
    is a stateless rule over the same imports, `/api/` paths and whole-registry members, kept as a source scan, not a
    list.
- **Unchanged.** `ConceptSuite` (the names were unique within kind `Client` before the moves), `TastyImportSuite` and
  `TastyModel` (the `architecture` part's test edges already reach every rules-plugin JVM part, so the new parts' TASTy
  joins in without a change), `OperationsEdgesSuite`, the canaries (`canaries/compatibility/ArrayBoundaries/server` uses
  `server`'s main flags, which do not change).

### 6.7 CI, scripts and documents

- `scripts/enforcement/suites.sh` shards by package (`com.histmersion.server.*` in the `server` shard). The package stays,
  so the shards do not change. Root `testOnly` finds each suite in its new project.
- `.jvmopts`: `-Xmx8g` → `-Xmx4g` in E2. CI honours it through `sbt --server -batch`, so every pull request then proves
  the build fits. `NativeImage`'s `-J-Xmx10g` runs in a separate process and is unaffected.
- The pre-push queue (`.claude/notes/prepush.sh`, outside the repository; the coordinator changes it when E2 lands):
  `-mem 6144` → `-mem 4096` at lines 39, 94 and 98. Its OOM-retry stays: a root `testOnly` of suite names still works.
- `rewrite/design/modules.md`, in E1: §1 (`server`'s row and the `cli` row: "on the test class path of
  `server-automation-runs` and `server`"), §2 (`console` on `server-catalogue`'s; `util-http-fixtures` unchanged), §4
  (the chain and the test-support rows), §6 (the fixtures on every server part's test class path), and a new §1 table
  row per server part. `rewrite/design/README.md` lists this file.

## 7. Landing sequence

One lane, twelve pull requests, after M9 has landed on `next`. M9 rewrites the automation wiring (`Composition`, `Run*`,
`Autopilot*`, `Housekeeping`) and adds 108 server tests. Starting earlier would mean rebasing the move lists through
it, so the lane starts by refreshing Appendix A by the rules of §1.2 and §2.1 on the post-M9 tip.

| PR | kind | content | green because |
|---|---|---|---|
| E1 | enforcement-only | §6.1–6.6 (the nine parts, empty; the chain, runtime, test and test-support edges; `TestDatabase` per part; `WebAssets.server` on `server-util`; the compile tag; the deferral lookup; `FixtureEdgesSuite` with old and new rows; `PluginEdgesSuite`; `ServerPartsSuite` (a)–(d)); `modules.md`, `README.md` | the new parts have no sources; `server`'s sources and edges are unchanged except the added `server-data` edge and the web assets now arriving through `server-util` |
| C1 | code | the seven main breaks of §3.1, in place in `modules/server` (no move) | a refactor inside one project; every test still in `server` |
| C2 | code | the 110 main sources of Appendix A to their parts (the four root files stay) and `src/main/resources/web/` to `server-util`, by a committed tool `tools/refactor/SplitServer.py` that reads Appendix A, refuses an unlisted or missing source and runs `git mv` (one renames-only commit, `git show -M100% --stat` lists renames only) | after C1 no main file names a part to its right; the tests in `server` see every part |
| C3 | code | `UtilComposition`, `UtilAnswers`, the util slice of `Serving`; #8's constants and #9's `bundled` into `server-util`'s tests; `server-util`'s 52 tests (renames commit, then the one-line construction changes); **all test resources** to `modules/server/util/src/test/resources` | higher tests read the fixtures and resources through test support |
| C4 | code | runs: `RunsComposition`, `RunsAnswers`; 39 tests | |
| C5 | code | agents: `AgentsComposition`, `AgentsAnswers`; 68 tests | |
| C6 | code | catalogue; 16 tests | |
| C7 | code | media; 29 tests (§3.2 #11's `Postgres` twins wait for C8) | |
| C8 | code | library; #9's `stored`/`settings`/`checks`/`Places`; #10's carve (the new root suite); #11's `Postgres` twins; 67 tests | |
| C9 | code | research and personal; 37 + 6 tests | |
| C10 | code | data; 31 tests | the root's 50 test files remain |
| E2 | enforcement-only | `server` drops `console`; `ServerPartsSuite` (e); `.jvmopts` to `-Xmx4g` | removals and a new check only, which tighten |

Rules for every C-PR. One part per PR, bottom-up, because a part's tests read the fixtures of the parts to its left.
The renames go in their own commit (`-M100%`), and the code changes in a second one. The suite count of `testOnly *` is
the same before and after (the PR body gives both numbers). Every C-PR also records §8.1's measurement for its part.

E1 lands first, as AGENTS.md requires: `integrity-base-rules` runs the base's enforcement on the pull request's code,
so a C-PR that put sources into an undeclared part would compile under no rules. E2 only removes and adds checks, so
`integrity-base-canaries` accepts it. E1 changes owner-pinned test edges (`FixtureEdgesSuite`: `cli` and `console` were
the owner's decisions of 2026-12-19 and 2026-12-15 "on the server's test class path"), so §9 asks the owner first.

## 8. Risks

### 8.1 The 4 GB claim

Source bytes are a proxy. The root's tests are the riskiest unit: about 650 KiB, against an 805 KiB reference, and
built around the largest types in the build (`Composition`, `Serving`). Proof and guard:

- **Measured in every C-PR.** `sbt --server -batch -mem 4096 -J-Xlog:gc:file=target/gc-<part>.log "<part>/clean;
  <part>/Test/compile"` on the lane's worktree, with the free-memory check the shared machine requires. The PR body
  records the peak heap after GC and the wall time, and the same for `catalogue-model/compile` once as the reference.
  If the root's tests exceed the reference's peak, the §3.2 #12 contingency moves the replay cluster (171 KiB) to
  `server-library` before E2.
- **Guarded after E2.** CI at `-Xmx4g`, `ServerPartsSuite` (c), and the compile tag (§6.5).
- **Other 4 GB consumers.** Lowering `.jvmopts` affects every task, not only the server: `web`'s `fullLinkJS`, the
  Stainless verification, `architecture`'s TASTy import (in its own forked JVM, `-Xmx2g`), and sbt's own load of about
  120 projects. E2's CI run is the test. A task that fails there is the next finding to fix, and it does not keep 8 GB.

### 8.2 Native image and class path

The image is built from `server`'s `Runtime / fullClasspath`, which now includes the nine parts' jars. Class names do
not change (same package), so `reachability-metadata.json` stays valid. Resource globs (`web/**`) match whichever jar
holds the file. The tracing-agent rule still applies. After C2 and once more after E2, run `sbt server/run` under the
agent with the pinned JDK, hit every page and asset, and expect no metadata diff. A diff is committed with the PR.
`NativeCheckSuite`/`NativeRunCheckSuite` stay in the root.

### 8.3 ServiceLoader and plugins

The server ships no `META-INF/services`. Plugins and the two fixtures are discovered at run time, so the uniform
runtime and fixture edges of §6.2 keep every part's discovered set equal to today's. A part that dropped them would
change recorded answers (`AutomationRegistrySuite`, `MediaRegistriesSuite`, `CataloguePluginsHostSuite`,
`DataContributionsSuite`'s `registries/data.txt`, `PluginsListingSuite`). `AssetServiceContract` and `CollectionsFixture`
import `plugins.calibre` in test code. `Test` extends `Runtime`, so the runtime edge makes it visible to
`server-library`'s tests, as it is to `server`'s today.

### 8.4 Test resources and shared fixtures

All 22 MiB of resources go to `server-util` (C3). `DataOracle` reads `oracle/<name>` for callers in every part, and
test support carries `exportedProducts` (classes and copied resources) up the chain. There is one copy, so resource
names cannot collide. The shared fixtures (`DataOracle`, `DataReplay`, `OracleAnswer`, `PostgresFixture`,
`CatalogueOracle`, `ResearchOracle`, `AutomationCapture`, `AutomationLedger`, #8's constants) are `server-util`'s test
sources, not a separate test kit part. A main-scope test kit would put munit in a main configuration, and that is an
allow-list change the owner has not made. The contracts that higher parts extend (`RunServiceContract`,
`LeaseServiceContract`, `SupervisorContract`, `AssetServiceContract`, `SourceReferralContract`, `ApprovalEffectsContract`,
…) stay with their own parts and reach higher parts through test support. A later move of area-only resources (for
example `contract/run-*.json` to `server-automation-runs`) is optional.

### 8.5 Separation checking

§6.4 keeps today's exemption on the moved code. Lifting it is real work on code that has never been checked. It is
not part of a mechanical move, and owner decision is needed only if the lane is asked to lift it within this plan.

### 8.6 The composition division

C3–C10 change real code, unlike a pure move. Members referencing each other across parts (`approvalEffects` reads the
library's and research's effects; `managerKinds` joins library and research kinds) stay in the root or are passed down as
contributions, the pattern of `ManagerKindDefinition` and `ApprovalEffect`. Where a member's types reach higher than
expected, it moves up one part (§5.1). The risk is effort, not correctness: every moved test keeps its assertions and
runs against the same `InMemory` services.

### 8.7 Nested directories

The nine parts live under `modules/server/<suffix>` while `server` keeps `modules/server`. sbt 2 writes outputs per
project name (`target/out/jvm/<scala>/<name>/`), so nothing overlaps, and `server`'s sources stay
`modules/server/src`. `project/` names no server path. The oracle-capture scripts in `scripts/dev/` do name the test
resources (`m8-oracle-capture.py`, `m9-oracle-capture.py`, `research-oracle-capture.py`, `media-oracle-answers.py`,
`catalogue-copy-equivalence.py`, `write-equivalence/w6a.py` and the two test files in `scripts/dev/tests/`). C3 points them
at `modules/server/util/src/test/resources` in the same PR that moves the resources.

### 8.8 Concurrency with other lanes

Any lane touching `modules/server` while C2–C10 run conflicts with the moves. The renames-only commits rebase cleanly
(git follows 100 % renames), and the construction-line commits are small. The lane lands its PRs back to back and
announces C2's window to the coordinator.

## 9. For the owner

1. **The edges you pinned.** `cli` moves from `server`'s test class path to `server-automation-runs`' and stays on
   `server`'s; `console` moves to `server-catalogue`'s; both plugin fixtures go to every server part's. Each part's
   suites then see exactly the class path the server's suites see today. Is this the edge list you want pinned in
   `FixtureEdgesSuite`?
2. **The separation-checking entry.** The `"server"` entry keeps covering the same code across the ten parts (a lookup
   change, no new entry). Lifting it is not in this plan. Do you agree?
3. **Personal above research.** `server-personal` sits above `server-research` because `PersonalOwners` resolves a
   bookmark's target in every domain. The domain `personal` itself still sees only `util.*`. Do you agree?

## Appendix A. The files of each part

Paths are relative to `src/main/scala/com/histmersion/server/` or `src/test/scala/com/histmersion/server/` of the part's
directory (§4.2). Today they are relative to `modules/server/src/{main,test}/scala/com/histmersion/server/`.

**`server-util` main** (27 files, 66,412 bytes)

```
ApiFallback.scala BasemapMounts.scala BodyCap.scala HttpReadiness.scala PluginBoot.scala Reloading.scala
Sentence.scala ServerAuthentication.scala ServerExit.scala ServerLog.scala ServerPolicy.scala ServerStop.scala
ServerText.scala SessionKey.scala SpanCorrecting.scala StoredSettingsFile.scala SystemContext.scala WebPage.scala
data/DatabaseProtocol.scala data/IdentityContribution.scala data/IdentityImports.scala data/IdentityProtocol.scala
data/InstalledStores.scala data/JobsProtocol.scala data/LogProtocol.scala views/AboutControllers.scala
views/AboutHandlers.scala
```

**`server-util` test** (52 files, 275,320 bytes)

```
AliasHistoryContractSuite.scala AutomationCapture.scala AutomationCaptureSuite.scala AutomationLedger.scala
AutomationLedgerSuite.scala BasemapCreditsSuite.scala BasemapRoutesSuite.scala BasemapStorageSuite.scala
BundleImportRows.scala BundleImportRowsSuite.scala BundleListing.scala BundleListingSuite.scala
BundleManifestSuite.scala CatalogueOracle.scala CheckpointRestoreLockSuite.scala CompositionSpikeSuite.scala
DataCaptureOracleSuite.scala DataOracle.scala DataOracleSuite.scala DataReplay.scala FirstPartyPluginsSuite.scala
HttpReadinessSuite.scala ImportRows.scala IngestProof.scala ListenerSuite.scala McpSuite.scala
MergePlanSurfaceSuite.scala MergeSessionContractSuite.scala OpenApiComparison.scala OpenApiComparisonSuite.scala
OracleAnswer.scala OracleAnswerSuite.scala PlanningFoundationContractSuite.scala PluginBootSuite.scala
PluginsListingSuite.scala PostgresFixture.scala ReloadingSuite.scala ResearchHandoffSuite.scala
ResearchOracle.scala SentenceSuite.scala ServerExitSuite.scala ServerPolicySuite.scala SessionSuite.scala
SharedTransactionScopeSuite.scala StreamedResponseSuite.scala VectorTileFeature.scala WebPageSuite.scala
logging/InMemoryLogServiceSuite.scala logging/LogServiceContract.scala logging/LogTablesDbSuite.scala
logging/PostgresLogServiceSuite.scala mediaNativeSmoke.scala
```

**`server-automation-runs` main** (12 files, 31,522 bytes)

```
ApprovalDigestTick.scala AutoApprovals.scala DrainSettling.scala RunBudgetClients.scala RunCheckClients.scala
RunErrors.scala RunGenerations.scala RunMaintenance.scala RunOwners.scala RunStarters.scala RunStorage.scala
RunWhole.scala
```

**`server-automation-runs` test** (39 files, 268,701 bytes)

```
ApprovalContractCapture.scala ApprovalServiceContract.scala AutomationTranscript.scala
AutomationTranscriptSuite.scala DurableWorkerContract.scala InMemoryApprovalSuite.scala InMemoryLeaseSuite.scala
InMemoryQuotaPublicationSuite.scala InMemoryRunPredecessorSuite.scala InMemoryRunSuite.scala
InMemoryStepSuite.scala LeaseServiceContract.scala PostgresApprovalSuite.scala PostgresLeaseSuite.scala
PostgresQuotaPublicationSuite.scala PostgresRunPredecessorSuite.scala PostgresRunSuite.scala
PostgresStepSuite.scala QuotaPublicationContract.scala RunContractCapture.scala RunControlContract.scala
RunFailureContract.scala RunFoldReplay.scala RunGenerationContract.scala RunPredecessorContract.scala
RunReadContract.scala RunReplayContract.scala RunRetryContract.scala RunServiceContract.scala
RunStepErrorsContract.scala RunStorageJsonContract.scala RunSupervisionReloadSuite.scala
RunSupervisorContract.scala RunSupervisorFixture.scala RunSurfaceContract.scala RunWatchdogContract.scala
RunWatchdogFixture.scala RunWholeSuite.scala StepJournalContract.scala
```

**`server-automation-agents` main** (7 files, 19,347 bytes)

```
FocusFacts.scala Housekeeping.scala ModelChoiceWiring.scala ModelSpending.scala ModelStandingCell.scala
SchedulerSnapshots.scala SchedulerStanding.scala
```

**`server-automation-agents` test** (68 files, 410,397 bytes)

```
AgentGatewayToolsSuite.scala AgentGenerateSuite.scala AgentMcpSuite.scala AgentStateServiceContract.scala
AiProvidersSuite.scala AiTrafficSuite.scala ApprovalDigestTickSuite.scala AutomationContributionSuite.scala
AutomationOperationsRoutesSuite.scala AutomationRegistrySuite.scala AutopilotControllersSuite.scala
AutopilotServiceContract.scala AutopilotWorkContract.scala CheckedDecisionsContract.scala CliRuntimesSuite.scala
FocusServiceContract.scala GenerationConfigSuite.scala GoalServiceContract.scala HintBookContract.scala
HousekeepingSuite.scala HouseworkContract.scala InMemoryAgentStateSuite.scala InMemoryAutopilotServiceSuite.scala
InMemoryAutopilotWorkSuite.scala InMemoryCheckedDecisionsSuite.scala InMemoryFocusSuite.scala
InMemoryGoalRecordSuite.scala InMemoryHintBookSuite.scala InMemoryHouseworkSuite.scala InMemoryManagerSuite.scala
InMemoryModelSettingsSuite.scala InMemoryOpenWorkServiceSuite.scala InMemoryPlanPoolSuite.scala
InMemoryQueueOperationsSuite.scala InMemoryScheduleServiceSuite.scala InMemorySteeringSuite.scala
InMemorySubjectServiceSuite.scala ManagerContinuationSuite.scala ManagerServiceContract.scala
ModelSettingsServiceContract.scala ModelStandingCellSuite.scala OpenWorkServiceContract.scala
PlanPoolServiceContract.scala PostgresAgentStateSuite.scala PostgresAutopilotServiceSuite.scala
PostgresAutopilotWorkSuite.scala PostgresCheckedDecisionsSuite.scala PostgresFocusSuite.scala
PostgresGoalRecordSuite.scala PostgresHintBookSuite.scala PostgresHouseworkSuite.scala PostgresManagerSuite.scala
PostgresModelSettingsSuite.scala PostgresOpenWorkServiceSuite.scala PostgresPlanPoolSuite.scala
PostgresQueueOperationsSuite.scala PostgresScheduleServiceSuite.scala PostgresSpendHistorySuite.scala
PostgresSteeringSuite.scala PostgresSubjectServiceSuite.scala QueueServiceContract.scala
ScheduleServiceContract.scala SchedulerFixture.scala SchedulerOperationsSuite.scala SchedulerServiceContract.scala
SteeringContract.scala SubjectServiceContract.scala SupervisorContract.scala
```

**`server-catalogue` main** (7 files, 34,249 bytes)

```
CatalogueProviderHandlers.scala EventComponents.scala EventReading.scala GazetteerMounts.scala RefineSites.scala
RegisteredCatalogues.scala RegisteredGazetteers.scala
```

**`server-catalogue` test** (16 files, 107,495 bytes)

```
BackgroundTickHttpSuite.scala CapturedTileOrder.scala CapturedTileOrderSuite.scala CataloguePluginsHostSuite.scala
CopyCatalogue.scala EventReadSuite.scala EvidenceHttpSuite.scala GridTileOrder.scala GridTileOrderSuite.scala
PeriodsRoutesSuite.scala PlaceCurationMcpSuite.scala RegisteredCataloguesSuite.scala VectorTileFeatureSuite.scala
copyCatalogueServer.scala data/InstalledStoresSuite.scala liveTileOrder.scala
```

**`server-media` main** (2 files, 14,788 bytes)

```
RegisteredMedia.scala views/PictureReferable.scala
```

**`server-media` test** (29 files, 145,994 bytes; the six `Postgres` twins of §3.2 #11 are in `server-library`'s list)

```
BuiltinImportContract.scala BuiltinMediaFixture.scala BuiltinMediaFixtureSuite.scala CardReloadingSuite.scala
CollectionImportSuite.scala CoverReloadingSuite.scala IllustrationReloadingSuite.scala ImportReportsSuite.scala
ImportServiceContract.scala ImportsSurfaceContract.scala InMemoryBuiltinImportSuite.scala
InMemoryImportServiceSuite.scala InMemoryImportsSurfaceSuite.scala InMemoryMediaStoreSuite.scala
InMemoryOwnImportSuite.scala InMemoryPluginMediaImportSuite.scala InMemoryRegisteredMediaSuite.scala
MediaLicenceReloadingSuite.scala MediaLicencesSuite.scala MediaStoreContract.scala MediaTraceFixture.scala
MediaTrafficFixture.scala OpenLibraryReloadingSuite.scala OwnImportContract.scala PluginMediaImportContract.scala
PostgresImportServiceSuite.scala RegisteredMediaContract.scala iiifNativeSmoke.scala iiifTimingServer.scala
```

**`server-library` main** (22 files, 56,026 bytes)

```
AcquisitionAbout.scala AcquisitionQueueItems.scala AcquisitionWiring.scala CalibreCover.scala CoreBudget.scala
CoreBudgetBoot.scala GoalPlanningWiring.scala HeldSources.scala IdentitySources.scala ImportCatalogue.scala
IngestAuthority.scala IngestPictures.scala ManagedEnrichment.scala MapTilesComponents.scala NoteSeed.scala
ProbeSubjects.scala RunEnrichmentDispatch.scala SeedControllers.scala SeedHandlers.scala ServerPages.scala
SourceIllustrations.scala views/PictureViews.scala
```

**`server-library` test** (67 files, 538,177 bytes)

```
AcquireReplayFixture.scala AgentToolboxSuite.scala AssetLinkServiceContract.scala AssetServiceContract.scala
AssetStoredRowSuite.scala BodyCapSuite.scala CardServiceContract.scala CatalogueTargetFactsSuite.scala
CollectionsFixture.scala ConvertedFiguresSuite.scala ConverterThumbnailsSuite.scala CoreBudgetSuite.scala
CoverCandidatesCompositionSuite.scala CoverCandidatesContract.scala CoverReportsSuite.scala CoversRoutesSuite.scala
DiscoveryUpstream.scala DomainPlanOracle.scala FigureRoutesSuite.scala IdentitySourcesSuite.scala
IllustrationCompositionSuite.scala ImportCatalogueContract.scala InMemoryAsciiAssetServiceSuite.scala
InMemoryAssetLinkServiceSuite.scala InMemoryAssetServiceSuite.scala InMemoryCardServiceSuite.scala
InMemoryCoverCandidatesSuite.scala InMemoryImportCatalogueSuite.scala InMemorySupervisorSuite.scala
LibraryEvidenceContributionSuite.scala LibraryFormatHttpSuite.scala LibraryKindsContract.scala
LibraryPlanningContractSuite.scala LocalCollectionsSuite.scala ManagerOperationsSuite.scala
MediaCompositionSuite.scala MediaExchangeContractSuite.scala MergeOracleView.scala
OpenLibraryCompositionSuite.scala OpenLibraryOracle.scala PictureRoutesSuite.scala
PostgresAsciiAssetServiceSuite.scala PostgresAssetLinkServiceSuite.scala PostgresAssetServiceSuite.scala
PostgresAttestationSourceReferrerSuite.scala PostgresBuiltinImportSuite.scala PostgresCardServiceSuite.scala
PostgresCoverCandidatesSuite.scala PostgresEventSourceReferrerSuite.scala PostgresImportCatalogueSuite.scala
PostgresImportsSurfaceSuite.scala PostgresMediaStoreSuite.scala PostgresOwnImportSuite.scala
PostgresPluginMediaImportSuite.scala PostgresRegisteredMediaSuite.scala PostgresSupervisorSuite.scala
ProposalProjectionSuite.scala RecheckManagementSuite.scala ReocrSuite.scala RunErrorsSuite.scala
SearchRefusalHttpSuite.scala ServerPagesSuite.scala SourcePlacementSuite.scala StoredIngestSuite.scala
StoredOcrSuite.scala WorkerStartupSuite.scala views/PageCapture.scala
```

**`server-research` main** (24 files, 56,824 bytes)

```
AgentRegistry.scala ArticleCandidates.scala AutopilotWiring.scala EnrichmentLookup.scala EnrichmentWiring.scala
LibraryKindPorts.scala ResearchWorkflowsWiring.scala ServerRunTargets.scala views/ArticleFilters.scala
views/ArticleFormatWording.scala views/ArticleLinks.scala views/ArticleMentioning.scala views/ArticleNotice.scala
views/ArticlePage.scala views/ArticlePages.scala views/ArticleReadable.scala views/ArticleReferable.scala
views/ArticleReview.scala views/ArticleRoutes.scala views/ArticleTitles.scala views/GoalLinkTitles.scala
views/LintSubjects.scala views/ResolveControllers.scala views/ResolveHandlers.scala
```

**`server-research` test** (37 files, 323,079 bytes)

```
ApprovalEffectsContract.scala ApprovalReplayContract.scala AutomationReferrerContract.scala
AutopilotFactsContract.scala CompileWorkflowContract.scala InMemoryApprovalEffectsSuite.scala
InMemoryAutomationReferrerSuite.scala InMemoryResearchWorkflowSuite.scala InMemoryRunApprovalSuite.scala
InMemorySourceReferralSuite.scala LabelRenameMcpSuite.scala PostgresApprovalEffectsSuite.scala
PostgresAutomationReferrerSuite.scala PostgresResearchWorkflowSuite.scala PostgresRunApprovalSuite.scala
PostgresSourceReferralSuite.scala ProposeWorkflowContract.scala RequestAttributionSuite.scala
ResearchKindsContract.scala ResearchWorkflowContract.scala ReviewWorkflowContract.scala RunApprovalContract.scala
RunStartContract.scala SourceReferralContract.scala views/AboutViewSuite.scala views/ArticleChecksSuite.scala
views/ArticleFormattingSuite.scala views/ArticlePagesSuite.scala views/ArticlePatchSuite.scala
views/ArticlePutSuite.scala views/ArticleReadsSuite.scala views/ArticleRenamesSuite.scala
views/ArticleRenderSuite.scala views/ArticleReviewSuite.scala views/ArticleSlugsSuite.scala
views/ArticleSourcesSuite.scala views/ArticleVersionsSuite.scala
```

**`server-personal` main** (1 file, 2,162 bytes)

```
PersonalOwners.scala
```

**`server-personal` test** (6 files, 76,054 bytes)

```
AssetLinkRoutesSuite.scala IiifHttpSuite.scala MediaReadRoutesSuite.scala MediaWriteRoutesSuite.scala
ReferrerSuite.scala views/ArticlePersonalSuite.scala
```

**`server-data` main** (8 files, 52,745 bytes)

```
BackupWiring.scala BundleWiring.scala HistoryNames.scala ImportWiring.scala MaintenanceWiring.scala
MergeWiring.scala data/Contributions.scala data/OwnerComposition.scala
```

**`server-data` test** (31 files, 446,847 bytes)

```
BackupRetentionSuite.scala BundleHttpSuite.scala CatalogueContributionSuite.scala
CataloguePlanningContractSuite.scala CatalogueReferenceSuite.scala DataContributionsSuite.scala
DataOwnershipSuite.scala DataServiceContract.scala GoalsExportSuite.scala HistoryNamesContractSuite.scala
InMemoryDataServiceSuite.scala LibraryContributionSuite.scala LibraryMergeApplySuite.scala
LibraryMergePlanSuite.scala LintRoutesSuite.scala LintTextHttpSuite.scala MasterArchiveImportSuite.scala
MediaCarriedContractSuite.scala MediaDomainPlanSuite.scala MediaMergeApplySuite.scala
MergeHistoryProjectionSuite.scala MergeHttpSuite.scala MergeMetadataSuite.scala MergeOracleFixture.scala
MergePlanScenariosSuite.scala MergeProjectionSuite.scala PostgresDataServiceSuite.scala QueueFilesSuite.scala
ResearchContributionSuite.scala ResearchExchangeContractSuite.scala RunRestoreSuite.scala
```

**`server` main** (4 files, 331,844 bytes)

```
Composition.scala ServerAnswers.scala Serving.scala histmersionServer.scala
```

**`server` test** (50 files, 662,928 bytes)

```
AcquireWorkflowSuite.scala AcquisitionWorkflowReplay.scala ApprovalSurfaceSuite.scala ArticleEventLeadsSuite.scala
ArticleObjectivesContract.scala AutoEnrichmentReplay.scala BackupWiringSuite.scala CatalogueLintSuite.scala
CollectionsRoutesSuite.scala CurrencyWorkflowContract.scala DataMergeLawSuite.scala DataTreeSuite.scala
DataWorkHarness.scala DiscoveryRoutesSuite.scala EnrichWorkflowReplay.scala GoalWorkflowReplay.scala
IdentifierIngestSuite.scala ImportCompositionSuite.scala InMemoryCurrencyWorkflowSuite.scala JobSubjectsSuite.scala
LibraryOracleServer.scala MaintenanceWiringSuite.scala McpContractSuite.scala MediaJobsContract.scala
MediaJobsSuite.scala MediaOracleServer.scala MediaRegistriesSuite.scala NativeCheckSuite.scala
NativeRunCheckSuite.scala NoteRoundTripSuite.scala OpenApiContractSuite.scala OriginalEnrichmentReplay.scala
PictureViewsSuite.scala PostgresCurrencyWorkflowSuite.scala PostgresMediaJobsSuite.scala QueryRoleSuite.scala
RealConverterDbSuite.scala ReferencePages.scala ReferencePagesSuite.scala RestoreRoundTripSuite.scala
RunCatalogueSuite.scala RuntimeWorkflowReplay.scala ServerLogSuite.scala SourceFormattingSuite.scala
TestComposition.scala UploadIngestSuite.scala WorkflowModelReplay.scala generatePlugin.scala
generateReferencePages.scala views/ArticleExportSuite.scala
```

A source added after `86f680f2b2` is placed by §1.2's steps: it starts at the highest part its imports, composition
members and `/api/` paths need, and is then lifted to the highest part of any server file it names. The `InMemory` and
`Postgres` twins of a contract go with the contract unless §3.2 #11 applies.

## Appendix B. Tests that sit above their own areas' part, and why

Each row gives the file that lifts the others, with its part, and the files it lifts ("from → to"). The suite twins
follow their contracts.

| lifted by | files lifted |
|---|---|
| `BundleWiring` (data) | `BundleHttpSuite` (util → data), `CatalogueContributionSuite`, `LibraryMergeApplySuite`, `LibraryMergePlanSuite`, `MediaMergeApplySuite`, `ResearchContributionSuite` (research → data), `LibraryContributionSuite` (library → data) |
| `data/Contributions` (data) | `DataContributionsSuite`, `DataOwnershipSuite` (util → data), `DataServiceContract` (library → data), `MergeOracleFixture`, `ResearchExchangeContractSuite` (research → data) |
| `CatalogueContributionSuite` (data) | `CataloguePlanningContractSuite`, `CatalogueReferenceSuite`, `HistoryNamesContractSuite` (library → data) |
| `MergeOracleFixture` (data) | `MediaCarriedContractSuite`, `MediaDomainPlanSuite` (library → data), `MergeMetadataSuite`, `MergePlanScenariosSuite`, `MergeProjectionSuite` (util → data) |
| `DataServiceContract` (data) | `InMemoryDataServiceSuite`, `PostgresDataServiceSuite` (library → data) |
| `BackupWiring` (data) | `BackupRetentionSuite` (util → data), `RunRestoreSuite` (runs → data) |
| `DataWorkHarness` (root, serves) | `DataMergeLawSuite` (data → root), `DataTreeSuite`, `ImportCompositionSuite` (util → root) |
| `AcquisitionWorkflowReplay` (root, serves) | `CurrencyWorkflowContract` (library → root), then through it `ArticleObjectivesContract`, `GoalWorkflowReplay`, `WorkflowModelReplay` (research → root), `InMemoryCurrencyWorkflowSuite`, `PostgresCurrencyWorkflowSuite`, `AutoEnrichmentReplay` (library → root) |
| `MediaJobsContract` (root, `jobKinds`) | `MediaJobsSuite`, `PostgresMediaJobsSuite` (util → root) |
| `MediaOracleServer` (root, serves) | `RealConverterDbSuite` (library → root) |
| `ReferencePages` (root) | `generateReferencePages` (util → root) |
| `InMemoryMediaStoreSuite`, `BuiltinImportContract`, `ImportsSurfaceContract` (media) | `InMemoryOwnImportSuite`, `InMemoryPluginMediaImportSuite`, `InMemoryRegisteredMediaSuite`, `InMemoryBuiltinImportSuite`, `InMemoryImportsSurfaceSuite` (util → media) |
| `MediaStoreContract`, `PostgresMediaStoreSuite` (media contract, library twin; §3.2 #11) | `PostgresOwnImportSuite`, `PostgresPluginMediaImportSuite`, `PostgresRegisteredMediaSuite`, `PostgresBuiltinImportSuite`, `PostgresImportsSurfaceSuite` (util → library) |
| `AssetServiceContract` (library) | `CoverCandidatesCompositionSuite`, `CoverReportsSuite` (media → library); its twins `InMemoryAsciiAssetServiceSuite`, `PostgresAsciiAssetServiceSuite` (util → library) |
| `LibraryKindsContract` (library) | `InMemorySupervisorSuite`, `PostgresSupervisorSuite` (agents → library) |
| `AcquireReplayFixture`, `MergeOracleView` (library) | `CollectionsFixture`, `DomainPlanOracle` (util → library) |
| `ApprovalEffectsContract`, `ApprovalReplayContract`, `SourceReferralContract` (research) | `ApprovalReplayContract`, `AutomationReferrerContract` and its twins (library → research), `RunApprovalContract` and its twins (runs → research) |
| `MediaReadRoutesSuite` (personal, `/api/bookmarks`) | `IiifHttpSuite`, `MediaWriteRoutesSuite` (media → personal) |
| `AutopilotServiceContract` (agents) | `ApprovalDigestTickSuite` (runs → agents) |
| `AutomationTranscript` (runs) | `AutomationTranscriptSuite` (util → runs) |
| `CopyCatalogue`, `CapturedTileOrder`, `GazetteerMounts` (catalogue) | `copyCatalogueServer`, `liveTileOrder`, `data/InstalledStoresSuite` (util → catalogue) |

## Appendix C. `Composition`'s members by part (first assignment)

From each member's declared type, before the hand corrections. The compiler settles the rest (§5.1). Corrections
already known: `articlePages`, `articleRoutes`, `resolveControllers` and `resolveHandlers` go to research;
`pictureViews` goes to library; `assetLinkHandlers` and `iiifHandlers` go to media; the backup, bundle, merge, history,
import, maintenance, vacuum, mirror and lint members go to data; `managerTick` and `generateAgentTrees` go to agents;
`stopRuns` goes to runs; `registry`, `listing`, `requirements`, `answers`, `jobKinds` and `recoveredKinds` stay in the
root.

- **util (96 before corrections):** aboutControllers, aboutHandlers, access, agentHomes, articlePages, articleRoutes,
  assetLinkHandlers, authentication, authorizer, backupControllers, backupHandlers, basemap, basemapControllers,
  basemapHandlers, basemapRunner, basemapSite, build, bundleControllers, bundleHandlers, converterSupervisor, corpus,
  creditControllers, creditHandlers, credits, diagnostics, generateAgentTrees, historyControllers, ids, iiifHandlers,
  importControllers, info, inspections, instanceControllers, instanceHandlers, jobKinds, jobs, jobsControllers,
  jobsHandlers, lentTools, lintControllers, lintHandlers, lintLimit, lintService, listLimit, listing, log,
  logControllers, logHandlers, maintenanceControllers, maintenanceHandlers, maintenanceService, managerTick, mcpLimits,
  mergeApplyJobs, mergeControllers, mergeHandlers, mirror, mirrorControllers, mirrorHandlers, origin, page,
  physicalStats, pictureViews, pluginGuard, pluginHttp, plugins, pluginsControllers, pluginsHandlers, policy,
  recoveredKinds, registry, reloading, requestAdmission, requirements, resolveControllers, resolveHandlers, restarter,
  roles, runGraph, schema, sessions, settings, settingsControllers, settingsHandlers, settingsService, stopRuns,
  storageBudgets, storageCache, storageControllers, storageHandlers, storageReports, systemRoles, ui, upstreamBudgets,
  vacuumJobs, webBuild
- **runs (30):** admissions, agentGeneration, agentStateControllers, agentStateHandlers, agentStateLimits, agentStates,
  agentsAtStart, approvalControllers, approvalEffects, approvalHandlers, approvalPolicy, approvalProposals,
  approvalSettings, approvals, decisionModes, managerDecisions, modelAdmissions, promptDirectories, runAdmission,
  runApprovals, runControllers, runEngine, runHandlers, runReading, runStorage, runSupervision, runSupervisor, runTokens,
  runWatchdog, toolResultCaps
- **agents (52):** agentHandlers, agentTreeControllers, agentTrees, autoApprovalSettings, autopilotControllers,
  autopilotHandlers, autopilotSettings, autopilotStore, autopilotUpkeep, autopilotUpkeepWork, autopilotWork,
  focusSettings, focusStore, goalControllers, goalHandlers, goalObjectives, goalRecords, goalWorkflow, goals, hintBook,
  hintWorkflow, housekeeping, housekeepingJobs, libraryManagerKinds, managerControllers, managerHandlers, managerKinds,
  managerStore, managersSettings, modelChoice, modelHandlers, modelListening, modelRuntimes, modelSpending,
  modelStanding, modelStandingRefresh, models, openWork, pluginModels, queueControllers, queueHandlers, queues,
  quotaGuard, researchManagerKinds, scheduleStore, scheduler, schedulerControllers, schedulerHandlers,
  schedulerPoolCaps, schedulerSettings, schedulerStore, subjects
- **catalogue (41):** attestations, eventCatalogues, eventControllers, eventJobs, eventLinks, eventRendering,
  eventWrites, events, eventsControllers, eventsHandlers, eventsLimits, eventsRunner, evidenceControllers,
  evidenceHandlers, findingChecks, findingPlacements, gazetteer, gazetteerControllers, gazetteerFiles,
  gazetteerHandlers, gazetteerLimits, gazetteerSettings, liveEvents, mapTiles, mapTilesControllers, mapTilesHandlers,
  periods, periodsBounds, periodsControllers, periodsHandlers, periodsSources, placeChecks, placeScope, places,
  placesControllers, placesHandlers, placesLimits, refinement, registeredGazetteers, runner, siteTypes
- **media (43):** assetLimit, assetLinkControllers, assetLinks, assets, cardPictures, cardSettings, coverCandidates,
  coverControllers, coverFiles, coverHandlers, coverRun, covers, coversControllers, figureControllers, figureHandlers,
  figureLicences, figureMeasure, figureUploads, iiifControllers, illustrationRules, illustrationThumbnails,
  illustrations, imageSettings, importHandlers, importsControllers, licenceControllers, licenceHandlers, licences,
  mediaImportSettings, mediaImports, mediaLicences, mediaReads, mediaRunner, mediaStore, openLibrary,
  openLibrarySettings, pictureControllers, pictureHandlers, pictureLimits, pictures, registeredMedia, remoteCovers,
  sourceDisplays
- **library (78):** acquireControllers, acquireHandlers, acquirePolicy, acquiring, acquisitionAbout,
  acquisitionControllers, acquisitionGeneration, acquisitionHandlers, acquisitionPlan, acquisitionWorkflow, attempts,
  autoEnrichSettings, candidateLimits, candidates, citations, collections, collectionsControllers, collectionsHandlers,
  coreLimits, currencySettings, currencyWorkflow, discovery, discoveryControllers, discoveryHandlers, doiResolver,
  enrichWorkflow, fetching, findings, formatting, goalPlanning, ingestControllers, ingestEnrichment, ingestHandlers,
  ingestPictures, ingestQueue, libraryAgentTools, libraryControllers, libraryHandlers, mediaImportTargets,
  noteImports, notePublication, noteSeed, ocrParallelism, originals, pages, promptSource, query, queryControllers,
  queryHandlers, recheckControllers, recheckHandlers, recheckSchedule, recheckSettings, rechecking, retractions, search,
  searchControllers, searchHandlers, searchLimits, searching, seedControllers, seedHandlers, sourceArticles,
  sourceChecks, sourceImages, sourceNotes, sourcePages, sources, sweepHandlers, sweepSettings, sweeping, timeline,
  uploadLimit, upstreamQuotas, verdictSettings, watchSettings, worklist, writingControllers
- **research (39):** agentRegistry, articleExports, articleFollower, articleFormatting, articleFormattingControllers,
  articleHandlers, articleImports, articleWriting, articles, articlesControllers, auditControllers, audits,
  compileArticleWorkflow, coverage, coverageControllers, coverageNearby, deleteControllers, draftControllers, drafts,
  enrichment, getControllers, inferFilterWorkflow, ledgers, listControllers, listings, patchControllers,
  proposeArticlesWorkflow, putControllers, renameControllers, research, researchAgentTools, researchData,
  researchManagers, researchWorkflows, reviewArticleWorkflow, reviewControllers, reviews, runChildren,
  versionsControllers
- **personal (7):** bookmarks, marksControllers, marksHandlers, noteLength, notes, reading, seen
- **data (6 before corrections):** answers, backups, bundles, limit, maintenance, merges
