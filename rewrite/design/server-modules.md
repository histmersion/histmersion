# Splitting the server into parts by domain

Status: plan (2026-12-23), revised the same day with the owner's answers to its three questions (§9), for the lane
that does it once the M9 stack has landed. It supersedes `rewrite/design/server-test-split.md` on the branch
`plan-server-test-split`, which split only the server's tests into eight test-only projects in one package.

The owner decided on 2026-12-23: "as far as I can, server can be split by the domains/subdomains/supplementary domains,
we'd set up a direction between them, tests would follow splitting domains into modules. However many modules we'll
get by following the relations within them is the right amount." The reason: `server/Test` (395 sources, 3.1 MiB, one
compiler run with capture checking) does not compile within the 4 GB sbt heap that is now mandatory on the owner's
Mac, and CI drops to 4 GB once the split is done.

Every count, size and file list was taken from `m9-stack` at `86f680f2b2` (the integrated M9 stack, 225 commits above
`origin/next` at `dc2065c47b`). `origin/next` alone has 84 main and 287 test sources in the server; M9 adds 30 and 108.
A source added after `86f680f2b2` is placed by the rules of §2.1 when the moves run (§7, C2–C10).

## 0. Decisions in brief

- **Ten parts replace the one `server` project.** Nine new parts and the composition root, in one fixed direction:
  `server-util` → `server-personal` → `server-automation-runs` → `server-automation-agents` → `server-catalogue` →
  `server-media` → `server-library` → `server-research` → `server-data` → `server`. Each part sees the parts to its
  left and never one to its right. Automation is the one domain split by subdomain (runs and approvals below; agents,
  managers, scheduler, autopilot, goals and AI above), because its tests alone are 663 KiB.
- **Personal sits low, directly above util,** because the domain `personal` depends only on supporting areas. It owns
  the bookmark-target port (`PersonalOwners.Targets`); each domain's part supplies its own targets, and the root
  composition assembles the resolution from them (§3.1 #8, §5.2), as the library's `SourceReferrer` is implemented
  by the domains above it.
- **Main and tests both follow.** Each part has its main sources (the server's wiring of that domain) and its tests.
  The root `server` keeps `@main def histmersionServer`, the native image, the boot (`Serving`), the full composition
  and the tests that need every domain at once: the whole OpenAPI and MCP contracts, the workflow replays that boot the
  whole server, the whole-registry listings.
- **The biggest compile unit becomes the root's tests at about 650 KiB, against 805 KiB for `catalogue-model` main,**
  the largest unit outside the server, which compiles under the cap today. Today's `server/Test` is 3 179 KiB. The
  biggest domain unit is `server-library`'s tests at 533 KiB. §4.2 has every part; §8 has how the claim is proven.
- **Composition is split first; that is the real work.** `Composition` (134 KiB, about 170 constructor fields and 230
  members), `ServerAnswers` (74 KiB) and `TestComposition` (63 KiB) join every domain. 84 domain test files
  (879 KiB) build a `TestComposition` only to reach their own domain's controllers. They can move down only once
  each part owns a composition of its own domain. Moving files alone, as the superseded plan did, leaves those 97 in
  the root (§3.3, §5).
- **Fourteen references point against the direction.** The eight in main code are broken by the repository's
  existing pattern: the lower part owns a port or a value, and a higher part or the root supplies it. The six in the
  tests are broken by dividing two shared fixtures, carving two HTTP tests out of one contract and placing three
  groups of suites where they can see what they use (§3).
- **Every new part passes separation checking on its own, from its first source.** No server part joins the
  deferral map. The existing `"server"` entry covers only what remains in the root project and shrinks as each part
  moves out; E2 removes it, or narrows its reason to what the root still holds (§6.4). Each C-PR carries its part's
  fixes, estimated in §8.5 at five main files and about 30 test files outside the root.
- **The package stays `com.histmersion.server`.** Moves are pure renames, `private[server]` keeps working, and the
  native-image metadata (keyed by class names) stays valid. All ten parts share the rules plugin's root, as an area's
  model, infra and surface parts share theirs.
- **Twelve pull requests, enforcement first and last** (§7): E1 declares the parts and edges, C1 breaks the upward
  references in place, C2–C10 move one part each, bottom-up (its main sources, its composition, its tests and its
  separation fixes), and E2 removes the server's spare edges, settles the root's deferral and lowers `.jvmopts` to
  `-Xmx4g`.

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
4. **Placement.** A file starts at the highest part its own areas need: util < personal < automation (runs or agents
   by name) < catalogue < media < library < research < data. It is then lifted to the highest part of any server file
   it names, until nothing moves. The four whole-server files (`Composition`, `Serving`, `ServerAnswers`,
   `TestComposition`) and `LibraryOracleServer` are split (§5), so a reference to them lifts nothing. The cycles of §3
   are the references that would otherwise have lifted a file to a part its domain does not belong in.

The scripts were throwaway and are not committed. The lists in Appendix A are their result, and the C-PRs' move tool
reads those lists (§7). The revision of 2026-12-23 re-placed the six tests the first version had put in
`server-personal` by the same steps, with personal moved below automation in step 4's order.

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
| `server-personal` | bookmarks, notes, reading marks; the bookmark-target port `PersonalOwners.Targets` and the resolution `PersonalOwners` builds from the targets it is given | personal; directly above util, because personal depends only on supporting areas (`modules.md` §3) |
| `server-automation-runs` | runs, steps, leases, approvals, the run supervisor, storage, budgets and errors | automation, and the file is `Run*`, `Lease*`, `Step*`, `DurableWorker*`, `Approval*`, `AutoApproval*`, `Automation{Ledger,Capture,Transcript}*`, `QuotaPublication*` or `DrainSettling*` (with its `InMemory`/`Postgres` prefix) |
| `server-automation-agents` | managers, scheduler, autopilot, goals, focus, queues, subjects, hint book, model choice and spending, AI providers and runtimes, the agent trees | any other automation file |
| `server-catalogue` | places, periods, events, evidence, gazetteers, event catalogues, map tiles' events | catalogue |
| `server-media` | the media collections, imports, pictures, licences | media |
| `server-library` | sources, acquisition, ingest, collections, seed, covers and figures of sources, the library pages | library |
| `server-research` | articles and their pages, the research workflows, the agent registry, run targets | research |
| `server-data` | backup, bundles, merges, maintenance, mirror, lint and the registry of every data contribution (`data/Contributions`) | joins every domain's data contribution |
| `server` | the boot, the full composition, the whole registry, the native image; the suites that need every domain | the rest |

A test follows its contract: the `InMemory…Suite` and `Postgres…Suite` twins go where their contract goes, except
where §3.2 (item 12) says otherwise.

### 2.2 The measured edges between groups

Counted after the cycle breaks of §3: how many files of the row's part name a file of the column's part. Every edge
points left. The direction holds over all 509 files, with no exception.

| from \ to (main, test) | util | personal | runs | agents | catalogue | media | library | research | data |
|---|---|---|---|---|---|---|---|---|---|
| personal | | | | | | | | | |
| runs | 10 t | | | | | | | | |
| agents | 3 m + 3 t | | 8 m + 11 t | | | | | | |
| catalogue | 8 m + 7 t | | | | | | | | |
| media | 7 m + 1 t | | | | | | | | |
| library | 7 m + 9 t | | 1 m + 4 t | 4 t | 1 m | 1 m + 11 t | | | |
| research | 3 m + 18 t | 2 m | 15 m + 27 t | 1 t | | | 1 m + 4 t | | |
| data | 14 m + 36 t | | 2 m + 3 t | 1 m | | | 9 t | 2 t | |
| server | 44 m + 20 t | 3 m | 19 m + 13 t | 8 m | 14 m | 1 m + 4 t | 35 m + 5 t | 24 m + 6 t | 21 m + 1 t |

("m" counts references into the column part's main sources, "t" into its tests.) The measured graph is sparser than
the declared chain. Personal names no server file once §3.1 #8 lands, research reaches no catalogue or media server
code, and catalogue reaches no automation server code. The two references into personal from research are
`ReferrerSuite` and `views/ArticlePersonalSuite`, which build a `PersonalOwners` from research's and the lower parts'
targets. The declared edges still follow the chain (§4.1), so that a later reference in the domain direction never
needs an enforcement change.

## 3. Cycles found and how each is broken

The table lists every reference that points against the direction, before the breaks. Each one is broken the way
`modules.md` §3 prescribes: the lower part owns an interface and a higher part implements it. Either the code moves to
the side that already knows both, or a value is passed in rather than reached for.

### 3.1 Main code (eight)

| # | file (part) | references | break |
|---|---|---|---|
| 1 | `BodyCap` (util) | `Composition.BodyLimit` | the `BodyLimit` type moves from `Composition`'s companion to `BodyCap`'s companion; `Composition` names it there |
| 2 | `BackupWiring`, `MaintenanceWiring` (data) | `Composition.dataRegistry` | they call `data.Contributions.registry`, which `Composition.dataRegistry` already returns (same part, `server-data`) |
| 3 | `EventComponents` (catalogue) | `Composition.catalogueInfos` | `catalogueInfos(conf: EventsConfig)` moves to `EventComponents`' companion; `Composition` calls it there |
| 4 | `RunCheckClients` (runs) | `Serving.Bundled` | `Serving.Bundled` moves to a top-level `Bundled` in `server-util` (it is the bundled reference configuration, needed by every boot) |
| 5 | `ServerPages` (library), `views/ArticleRoutes` (research) | the `ServerAnswers` type | they take `operations`' `Answers`, the trait `ServerAnswers` extends; they call only `answers.error(problems)` |
| 6 | `RunErrors` (runs) | `domain.library.workflows.EnrichmentCheck` (its `QuoteNotInWindow` refusal, `RunErrors.scala:126–134`) | the library's refusal wording becomes a contribution: `RunErrors` takes a `RunErrors.Wording` (a partial function from a refusal to stored text) that `server-library` supplies and the root composes; the run tests use the empty one |
| 7 | `EventComponents` (catalogue) | `domain.library.search.PostgresEventSourceFilter`, `config.library.LibraryConfig` (paging) | `EventComponents` takes catalogue's own port `EventSourceFilter` (already the catalogue's interface that the library implements) and the paging record as parameters; `server-library` builds `PostgresEventSourceFilter` and the paging |
| 8 | `PersonalOwners` (personal) | `views/PictureReferable` (media), `views/ArticleReferable` and `views/ArticleReadable` (research), and through its three `of` overloads the services of agents (`GoalService`), catalogue (`EventService`, `Event.Referable.Reading`), media (`IdentityService`), library (`SourceService`) and research (`ArticleService`) | personal owns the bookmark-target port (§5.2): `PersonalOwners.Targets(owners: Vector[Referable.Owner], referables: Vector[Referable], readables: Vector[Readable])`, over `util.identity` types only, and one `PersonalOwners.of(targets: Vector[Targets], records: RecordService)` replaces the three overloads. Each domain part supplies its own targets: agents `GoalReferable`, catalogue `Event.Referable`, media `PictureReferable`, library `Source.Referable` and `Source.Readable`, research `ArticleReferable` and `ArticleReadable`. The root assembles them (`Serving.scala:826`, `Composition`), and so do the four tests that build owners (`TestComposition.scala:550`, `MediaOracleServer.scala:88`, `ReferrerSuite.scala:225`, `views/ArticlePersonalSuite.scala:172`) |

`MapTilesComponents` (library) names `EventComponents`. Once #7 lands it names a lower part, which is allowed.

The domain half of #8's port exists already and does not move. `util.identity.Referable`, `Referable.Owner` and
`Readable` are a supporting area's interfaces, which every domain sees, and the domains implement them in their own
model parts (`Source.Referable`, `Event.Referable`, `GoalReferable`). It cannot move into `domain.personal`: no domain
may see personal (`modules.md` §3), and media's asset links use `Referable` too. What #8 adds is the server half, the
`Targets` record a part hands upward. A domain part's main code names only that record, never `domain.personal`
(`ServerPartsSuite` (g), §6.6).

### 3.2 Tests (six)

| # | file(s) | why it points up | break |
|---|---|---|---|
| 9 | `TestComposition` (root) | 209 tests name it: 103 build the whole composition, 106 read only its companion's constants (`clock` 109×, `owner` 102×, `origin` 32×, `reader` 23×, `offline` 21×, `researcher`, `passages`, …) | the companion's constants move to a fixture type in `server-util`'s tests; each part's tests get a test composition of their own part (§5); the full `TestComposition` stays in the root for the suites of §2.1's last row |
| 10 | `LibraryOracleServer` (root) | 113 uses of `.bundled`, 13 of `.stored`, 10 of `.settings`, 1 of `.checks`, 3 of `.Places` and 9 of `.served` (the whole server over HTTP) | `bundled` (the bundled configuration text) goes to `server-util`'s tests with #9's constants; `stored`, `settings`, `checks` and `Places` go to `server-library`'s tests; `served` stays in the root |
| 11 | `AssetServiceContract` (library, 147 KiB) | two of its tests (lines 584–766, 9.3 KB: "HTTP note import publishes…" and "HTTP seed imports only inside the corpus folder…") serve the whole composition | the two tests move into a new root suite; the contract and its twins stay in `server-library` |
| 12 | the `Postgres` twins of media's store contracts (`PostgresMediaStoreSuite`, `PostgresBuiltinImportSuite`, `PostgresImportsSurfaceSuite`, `PostgresOwnImportSuite`, `PostgresPluginMediaImportSuite`, `PostgresRegisteredMediaSuite`) | `PostgresMediaStoreSuite` builds media's `MediaSources` port from library-infra (`PostgresSourceFacts`, `PostgresSourceRepository`) | the port is media's and the library implements it, so the `Postgres` twins run in `server-library`, which sees both; the contracts and their `InMemory` twins stay in `server-media` |
| 13 | `CurrencyWorkflowContract` (library), `DataMergeLawSuite`, `DataTreeSuite`, `ImportCompositionSuite` (util/data) | they use `AcquisitionWorkflowReplay` and `DataWorkHarness`, which boot the whole server (`.serving(`) | they stay in the root with their harnesses. Contingency: if the root's tests outgrow the ceiling, a library-level boot (`server-library` building only the library's slice of `Serving`) moves the replay cluster down, about 171 KiB (§8.1) |
| 14 | `MediaJobsContract` (`production.composition.jobKinds`, one assertion) | one whole-registry member | accepted as placed (root). Optional: carve the job-kind assertion, which moves `MediaJobsContract` and its twins (23 KiB) to `server-media` |

The bookmark routes no longer lift anything. With personal below every domain part, a part's test composition
serves `/api/bookmarks` over its own and the lower parts' targets (§5.2), so `MediaReadRoutesSuite`,
`MediaWriteRoutesSuite` and `IiifHttpSuite` sit in `server-media`, `AssetLinkRoutesSuite` in `server-library` (it
reads `AssetServiceContract`'s source and figure fixtures), and `ReferrerSuite` and `views/ArticlePersonalSuite` in
`server-research`.

Appendix B lists the 70 test files that move above their own areas' part, and what moved each one.

### 3.3 The whole-server files

`Composition`, `Serving`, `ServerAnswers` and `TestComposition` are not cycles to break but joins to divide: each
names every domain. A domain part cannot depend on them, and the root cannot be made smaller without dividing them. §5
divides them by domain. The cycle analysis above assumes that division; without it, the 84 test files of §0 stay in
the root, and its tests grow to 1.5 MiB.

## 4. The module set

### 4.1 The DAG

```
server-util ─► server-personal ─► server-automation-runs ─► server-automation-agents ─► server-catalogue
                                                                                               │
   server ◄─ server-data ◄─ server-research ◄─ server-library ◄─ server-media ◄────────────────┘
```

Each arrow means "the part to the right depends on the part to the left (compile and test support)". The chain is
linear, which is what "a direction between them" asks for. Within it, each part's compile edges are generated as:

| part | server parts it depends on | area parts it depends on (surface, infra, config) |
|---|---|---|
| `server-util` | — | every `util.*` area, `operations` |
| `server-personal` | `server-util` | + personal |
| `server-automation-runs` | `server-personal` | + automation |
| `server-automation-agents` | `server-automation-runs` | + automation |
| `server-catalogue` | `server-automation-agents` | + catalogue |
| `server-media` | `server-catalogue` | + media |
| `server-library` | `server-media` | + library |
| `server-research` | `server-library` | + research |
| `server-data` | `server-research` | — |
| `server` | `server-data` | everything, as today (`partsOf(Surface/Infra/Config)`, `operations`) |

Every part depends on the area parts its domain sees (`Architecture.domainAreas` order). An area part never depends on
a server part. `server` keeps its current edges and gains `server-data`. That edge is direct, and the others come
transitively, so `LoadCheck`'s expected set lists only the declared edge.

Through `server-personal`, every higher part also has personal's area parts on its class path. That is the price of
a linear chain in which personal owns a port the domain parts implement. The domain table's rule that no domain sees
personal still holds for the server's main code: only `server-personal`, `server-data` (which registers
`PersonalProtocol`) and `server` may name `domain.personal`, `api.personal` or `config.personal` in main sources, and
`ServerPartsSuite` (g) checks it (§6.6). Tests are exempt, because a test of the bookmark resolution exercises both
sides.

### 4.2 The parts, their sizes and their test class paths

Moved as they are (C2–C10 without the hub division). The estimate after §5's division is the last two columns.

| part | directory | main files / bytes | test files / bytes | largest test source | main after §5 (est.) | tests after §5 (est.) |
|---|---|---|---|---|---:|---:|
| `server-util` | `modules/server/util` | 27 / 66 412 | 52 / 275 320 | `ListenerSuite` 26 942 | ≈ 110 KiB | ≈ 300 KiB |
| `server-personal` | `modules/server/personal` | 1 / 2 162 | 0 / 0 | — | ≈ 10 KiB | ≈ 5 KiB |
| `server-automation-runs` | `modules/server/automation-runs` | 12 / 31 522 | 39 / 268 701 | `RunSurfaceContract` 24 914 | ≈ 60 KiB | ≈ 270 KiB |
| `server-automation-agents` | `modules/server/automation-agents` | 7 / 19 347 | 68 / 410 397 | `AiTrafficSuite` 46 121 | ≈ 45 KiB | ≈ 410 KiB |
| `server-catalogue` | `modules/server/catalogue` | 7 / 34 249 | 16 / 107 495 | `EventReadSuite` 22 648 | ≈ 50 KiB | ≈ 115 KiB |
| `server-media` | `modules/server/media` | 2 / 14 788 | 32 / 183 647 | `MediaReadRoutesSuite` 26 496 | ≈ 26 KiB | ≈ 185 KiB |
| `server-library` | `modules/server/library` | 22 / 56 026 | 68 / 546 270 | `AssetServiceContract` 150 785 | ≈ 87 KiB | ≈ 540 KiB |
| `server-research` | `modules/server/research` | 24 / 56 824 | 39 / 353 387 | `ReviewWorkflowContract` 37 278 | ≈ 75 KiB | ≈ 350 KiB |
| `server-data` | `modules/server/data` | 8 / 52 745 | 31 / 446 847 | `ResearchContributionSuite` 49 603 | ≈ 60 KiB | ≈ 440 KiB |
| `server` | `modules/server` | 4 / 331 844 | 50 / 662 928 | `TestComposition` 64 516 | ≈ 140 KiB | ≈ 650 KiB |
| **total** | | **114 / 665 919** | **395 / 3 254 992** | | | |

How the estimates were made. `Composition`, `ServerAnswers` and `Serving` were cut into their members, and each member
was assigned to the highest domain its text names. In `Composition`, util takes 23 KiB, automation 34, catalogue 4,
media 10, library 19, research 12, and 18 KiB of members name every domain (they stay in the root). `ServerAnswers`
splits as util 19 KiB, personal 4, automation 11, catalogue 13, media 2, library 13 and research 8. Of `Serving`,
92 KiB is one boot method that names every domain; only 14 KiB divides now. `TestComposition` is a 35 KiB class and a
22 KiB companion; the companion's constants go down (#9), and the per-part test compositions are new code of 5–15 KiB
each. The two root numbers include the carve of #11 (+9 KiB). `server-personal` keeps no test of today's: the six
files once placed there go to media (three), library (one) and research (two) (§3.2), and its tests hold only the new
`TestPersonalComposition`.

Test class path, beyond the generated chain:

| part | test-only edges (`test->compile`) | runtime edges (`runtime->compile`) |
|---|---|---|
| every server part | `plugin-fixtures-hello-ai`, `plugin-fixtures-media-trace` (§6.2) | every first-party plugin (§6.2) |
| `server-automation-runs` | `cli` (`RunSurfaceContract` imports `cli.kernel`) | |
| `server-catalogue` | `console` (`liveTileOrder`) | |
| `server` | `cli` (`ReferencePages`, `ReferencePagesSuite`), `util-http-fixtures` (`UploadIngestSuite`'s `EndlessUpload`) | |

The owner approved these test edges on 2026-12-23 (§9): each stays test-only and `FixtureEdgesSuite` pins it.

Test support (the compiled tests and resources of lower parts, `Test / exportedProducts`): each part gets every part
to its left, plus `util-database-infra` and `library-infra` as `server` has them today (`PartExtras.scala:130`). The
measured need is narrower (§2.2), but the closure keeps the rule one line, and sbt shares products, not test
class paths, so no test library or fixture travels with it.

## 5. Dividing the whole-server files

The division follows one shape for every part `P`, bottom-up:

- **`<P>Composition`** (in `server-<p>` main) holds the members of `Composition` that belong to `P` (Appendix C), and
  takes the composition of the domain part below it as a constructor parameter (`RunsComposition` takes
  `UtilComposition`; personal is outside that chain, §5.2). It is built from services, and it implements none, like
  `Composition` today. `Composition` (root) keeps the members that name every domain (`registry`, `listing`,
  `requirements`, `answers`, `jobKinds`, the boot hooks) and delegates the rest to the part compositions. It holds one
  value per part, and member names do not change.
- **`<P>Answers`** (in `server-<p>` main) is the slice of `ServerAnswers.wire` for `P`'s problems, chained: each one
  extends `operations`' `Answers` and passes what it does not know to the lower part's (`RunsAnswers` to
  `PersonalAnswers`, `PersonalAnswers` to `UtilAnswers`). `ServerAnswers` becomes the top of the chain (`DataAnswers`
  plus the root's few cases).
- **`Serving`** keeps its one boot method in the root for now. Each part takes the Postgres wiring of its own services
  out of it (14 KiB today) into its composition's companion (`<P>Composition.stored(…)`). Dividing the 92 KiB boot
  method itself is not needed for the 4 GB goal and is left for later (it is §3.2 #13's contingency).
- **`Test<P>Composition`** (in `server-<p>` tests) builds `<P>Composition` over `InMemory` services, with the lower
  part's test composition. A moved test changes one line, `TestComposition(…)` → `Test<P>Composition(…)`, because the
  member names it calls stay the same.
- **Separation checking.** Every `<P>Composition`, `<P>Answers` and `Test<P>Composition` is new code written in a part
  that is separation-checked from its first source (§6.4), so none of it is ever covered by the root's deferral.

### 5.1 Order and size

| PR | part | `Composition` members (Appendix C) | `ServerAnswers` cases |
|---|---|---:|---|
| C2 | util | ≈ 70 | settings, storage, database, identity, jobs, log, plugin, maintenance permits |
| C3 | personal | 7 | owners, targets, bookmarks, notes, reading marks, seen |
| C4 | runs | ≈ 32 | runs, steps, approvals, run storage |
| C5 | agents | ≈ 55 | managers, scheduler, autopilot, goals, models |
| C6 | catalogue | 41 | places, periods, events, evidence, gazetteer |
| C7 | media | ≈ 45 | assets, covers, figures, imports, licences |
| C8 | library | ≈ 80 | sources, acquisition, ingest, collections, search, query |
| C9 | research | ≈ 45 | articles, reviews, drafts |
| C10 | data | ≈ 25 | backup, bundle, merge, mirror, lint |

The member counts come from Appendix C, after correcting by hand the members whose types the classifier could not
place. The compiler decides the final split: a member that fails to compile in its part moves up one part, never down.
Each domain composition from agents to research also gains one member, `bookmarkTargets` (§5.2).

### 5.2 The bookmark-target port

Personal is the one part whose composition the domain parts do not build on. `PersonalComposition` holds the seven
personal members (`bookmarks`, `notes`, `reading`, `seen`, `noteLength`, `marksControllers`, `marksHandlers`) and is
built from `UtilComposition`, the `RecordService` and a `Vector[PersonalOwners.Targets]`:

- **Each domain part supplies its targets.** `AgentsComposition.bookmarkTargets` holds `GoalReferable(goals)`,
  `CatalogueComposition`'s `Event.Referable(events, reading)`, `MediaComposition`'s `PictureReferable(pictures)`,
  `LibraryComposition`'s `Source.Referable(sources)` and `Source.Readable(sources)`, and `ResearchComposition`'s
  `ArticleReferable(articles)` and `ArticleReadable(articles)`. Runs has no target. A part names only
  `PersonalOwners.Targets`, never `domain.personal` (`ServerPartsSuite` (g)).
- **The root assembles the resolution.** `Composition` builds `PersonalComposition` last, from every part's
  `bookmarkTargets`, and the restore's reconcile keeps calling `bookmarks.restored`, `notes.restored` and
  `reading.restored` through it. Nothing else in main code reads a personal member, so no domain composition
  waits for personal's. `Serving`'s owners (`Serving.scala:826`) are built the same way from the stored services.
- **A part's tests assemble their own.** `Test<P>Composition` builds a `PersonalComposition` from the targets of `P`
  and the parts below it, so `P`'s tests can serve the bookmark, note and reading-mark routes over the kinds they
  know (the media route suites bookmark a picture, `ReferrerSuite` follows a renamed source, article, event and goal).

This is the library's `SourceReferrer` pattern, `Deps.sourceReferrers`: the lower side owns the interface, the domains
above implement it, and the composition lists the implementations.

### 5.3 `ServerAnswers` and the registry

`Registry(authentication, authorizer, log.answers(answers))` is generic: `operations` binds any operation set to its
handlers. Each part's composition builds its registry over its own `<P>Answers` chain, so a part's routes and tools
can be served in its own tests (`registry.rest(RunOperations, handlers)` is already how `RunSurfaceContract` does it).
Only the root's registry knows every operation, and the whole OpenAPI and MCP contracts are compared there.

As built (2027-01-01), the first compositions:

- `UtilComposition` (server-util) holds the util constructor values and the members built only from them: the page,
  the policy and authorizer, the registry, the settings, credit, basemap and log controllers and handlers, the storage
  cache, the fetch chain, the server's options and, in its companion, the response interceptors and the MCP and storage
  readers. `Composition` takes it first and `export util.{options as _, *}`. Its answers are a constructor value: the
  root passes `ServerAnswers`, `TestUtilComposition` a part's chain (`UtilAnswers` by default). Its clock stays private
  and `Composition` keeps a private clock of its own, because the rules refuse a public member of an untracked library
  type (`E-CAPABILITY-MEMBER`: `Clock`, `NettySyncServerOptions`); `options` is `private[server]` in both. An anonymous
  class in `Composition` that reads an exported value now captures `Composition.this`, so it reads a local copy
  (`pluginsControllers`' fetch order, `storageControllers`' budgets).
- The page theme (`PageTheme`, from next's Explore work) lives in server-util beside `WebPage`, which fills it in. Its
  live value is a `UtilComposition` constructor value (`pageTheme`, read by `UtilComposition.pageTheme`), so the
  source pages in server-library and the article routes in server-research reach it through the exports.
- `PersonalComposition` (server-personal) is built last, inside `Composition`, from the four personal services, the
  note length, the board tallies, the list limit and the authorizer, and `Composition` exports only its marks
  controllers and handlers. It does not export util's members, so it and the domain chain never both export a name.
  `TestPersonalComposition` builds one from the targets a part's tests know.
- Each part's settings readers moved from `Composition`'s companion to its composition's companion
  (`tools/refactor/MoveCompanionMembers.py`). `decisionModes` reads the library's `OpenWorkConfig`, so its reader
  is `LibraryComposition`'s, and the caller hands the value to `RunsComposition`.
- The run contract chain (`StepJournalContract` to `RunControlContract`, and `RunSurfaceContract` to
  `InMemoryStepSuite` and `PostgresStepSuite` below it) lives in server-automation-runs' tests and builds a
  `TestUtilComposition`: runs has the `cli` test edge `RunSurfaceContract` needs.
- The domain chain is complete (2027-01-01): `Composition` takes `DataComposition` (field `dataPart`), which wraps
  `ResearchComposition` (`researching`: the root's `research` is the research settings), `LibraryComposition`,
  `MediaComposition`, `CatalogueComposition`, `AgentsComposition` and `RunsComposition` in turn, each exporting the one
  below (`export x.{options as _, *}`) and taking the private clock (and the media transactor where a member needs it)
  as a copy of the root's (`SplitComposition.py --copy`). A member moved to the highest part whose types and members it
  names; what reads the run engine or the personal services (the run, manager and model controllers, the compile
  workflow, the manager tick, the maintenance service, the instance controllers) stays in the root.
- The values that join every domain reach `AgentsComposition` as a contribution, `AgentsComposition.Contributed`: the
  approval effects, the manager kinds, the registry's objectives and offered tools, and the goal link titles and
  limits. The root builds them; `Serving` and `TestComposition` hand them down through a forwarder over the
  composition under construction (a lazy value, aliased by a strict one for the scope that serves it), and
  `TestAgentsComposition` passes `Contributed.none` unless a suite gives its own. Nothing built while `Composition` is
  constructed may read a contribution, or the boot recurses: the strict run supervisor builds the run engine, so the
  run approvals (which read the approval effects) are built beside the effects, in `ResearchComposition`, not in agents.
- A value read through several export forwarders can name a lower part's capability in its type, which a local value
  or lambda in the root cannot hold: the job kinds read their runners through `dataPart.researching.library.…`, the
  root's engine builds its pinned model clients with `AgentsComposition.pinnedModels`, and the agent registry is
  built by `ResearchComposition.agentRegistryWith` over the root's compile workflow.
- `Composition.Unconfigured` is `AgentsComposition.Unconfigured`, worded by `AgentsAnswers`, and the data registry is
  `DataComposition.dataRegistry`.
- Most remaining root suites serve the whole server (`served`, `endpoints`, `tools`, `references`, `listing`,
  `requirements`) even when they exercise one domain's routes; they move with the per-part registries of this section.
- The per-part registries (2027-01-02): every part composition from util to data has `endpoints`, `tools`,
  `references`, `listing`, `requirements` and `served`, each the part below it's plus its own catalogues (the ones
  whose handlers it holds), and excludes them from its export of the part below. The root's are `dataPart`'s plus the
  nine catalogues whose handlers stay in the root (instance, about, plugins, personal, jobs, maintenance, runs,
  managers, models). `admitted` and `servedWith` live in `UtilComposition`; each part forwards them with a
  `private[server]` definition of its own, because an export forwarder of a member that hands out a `ServerEndpoint`
  fails `E-CAPABILITY-MEMBER`. The request admission is `RequestAdmission` in server-util, a `UtilComposition`
  constructor value the boot builds from `opened.workers` (the maintenance wiring's admission) and `TestComposition`
  from its maintenance wiring; a part's test composition uses `Admission.open`.
- Joining the registries by part changed the endpoints' order, and a lower part's parametric route then shadowed a
  higher part's fixed one (`GET /api/media/{id}` before `GET /api/media/providers`). `RouteShape` (server-util) orders
  the served endpoints and the root's `endpoints` specific first: segment by segment, a fixed segment before a capture
  before the rest, same-shaped routes keeping their order. The MCP tool order now follows the parts (`McpSuite`), and
  the OpenAPI contract's generated schema suffixes (`Kind8`, `Row4`, …) follow the references' new order.
- The middle parts' test compositions (2027-01-02): `TestAgentsComposition.of`, `TestCatalogueComposition.of` and
  `TestMediaComposition.of` build their part over the part below it and a shared `SharedMemory`, each with the
  overrides `TestComposition` took for it; each part's `apply(reference, trusted, trustedAs)` builds one alone.
  `TestMediaComposition` is generic over the state its services keep (`TestMediaComposition.State`: `MediaState` alone,
  `LibraryState` through `Source.Media()` in the library's). `TestLibraryComposition.Boot` is `TestComposition`'s
  library slice (`composition`, the `composition(…)` overloads, `converting`, `supervising`, `serving(…)`, returning a
  `LibraryComposition`), with the article mentions and titles as parameters (`ArticleMentions.none`, `Articles.none`)
  and the agents' contribution `Contributed.none` unless a suite gives one. `LibraryStores` (server-library tests)
  holds the library's settings, lint settings and Postgres `stored` source service; `LibraryOracleServer` delegates to
  it and adds the research referrer. The companion defaults moved down to the part that names them
  (`TestCatalogueDefaults`: periods, gazetteer, place and finding checks, event links and jobs, tiles, event limits;
  `TestMediaDefaults`; `TestLibraryDefaults`: converter, copies, items, policy, query).
- Moving a suite: `git mv` it into the part, then `tools/refactor/UsePartComposition.py` (the simple form, `Boot` for
  the library, companion defaults, `LibraryOracleServer.{bundled,settings,checks,stored}`, `Composition` in type
  position) and `UsePartAnswers.py`; the part's test compile then names what separation checking refuses.
  `tools/refactor/FoldFailedGets.py` rewrites the `getOrElse(fail(…))` sites a compile log reports (E057, a lower bound)
  as `fold`; explicit field types and no tuple lambdas are fixed by hand.
- The root's test sources, after each batch: 177 files, 1 911 KB before; 156 files, 1 595 KB after the asset, card,
  cover-candidate and recheck suites (20 files to server-library, `MediaCarriedContractSuite` to server-data, which
  has the merge oracle fixture); 139 files, 1 468 KB after the library's route and ingest suites (17 files to
  server-library: collections, discovery, identifier ingest, figures, periods, imports, format, OCR, seeding). A suite
  stays in the root when it serves an endpoint only the root's registry holds (about, commands, jobs, data storage,
  the personal marks, the mirror), or the events, places and lint catalogues, whose handlers are above the library;
  `testOnly` over several parts' suites takes their full names (a list of `*` patterns ran only the first).
  127 files, 1 391 KB after the article views and the label and place MCP suites (12 files to server-research over
  `TestResearchComposition.Boot`, the library's `Boot` with the articles' mentions and titles, and the articles,
  ledgers and rename follower). The suites that take `Boot`'s other parameters at the research level (plugins,
  events, `serving`) and the page suites (`ServerPagesSuite` and the two article suites built on it) stay for now;
  so do the media route suites, whose byte bodies need `ByteFixture` throughout.
- The root's tests under the ceiling (2027-01-02): 65 files, 698 KB (from 127 files, 1 391 KB).
  - `TestResearchComposition.Boot` forwards every library `Boot` parameter and keeps the library `Boot` as `part`,
    typed with the capture set of the capabilities it was given (`contributed`, `relinkRecord`, `upstreams`,
    `outbound`, `fetching`, `candidateSearching`); a suite serves stored services with
    `boot.over(boot.part.serving(…))` and the catalogue overloads with `boot.over(boot.part.composition(…))`.
  - `TestDataComposition` (`apply`, and `Boot` with the articles, the storage roots, those capabilities and the backup,
    maintenance and bundle wirings) builds `DataComposition` over the research `Boot`; the library `Boot`'s
    `storageRegistry` takes `DataComposition.dataRegistry`, so a data part's storage report knows every store.
    `TestDataDefaults` (an object: a trait's member handing out a wiring hides the trait's instance under
    separation checking) holds `backups`, `bundles`, `merges` and `maintenance`, which `TestComposition` calls.
  - The settings readers `spendingSettings`, `planSettings`, `stepLimits`, `planProbe` and `modelDefaults` moved to
    `AgentsComposition`'s companion (`MoveCompanionMembers.py`), so `RunRestoreSuite` reads them in server-data.
  - A research-level suite reads the agent registry as `composition.agentRegistryWith(None)`, held in a value typed
    `AgentRegistry^`; the root's registry adds only the compile workflow, which the test compositions never build.
  - Moved: to server-research the workflow contracts and their twins (compile, review, propose, research, kinds, run
    start, autopilot facts, `MasterWaitingRuns`, which now owns `Recorded`), the page and view suites, the events,
    evidence, picture-view and catalogue-plugin suites, the agent suites, the illustration and Open Library
    compositions, `CopyCatalogue`, the asset-link route suite, `PipelineRegistrationSuite` (over
    `AgentsComposition`'s readers); to server-data the merge-apply, bundle, volume, lint, queue, goals-export,
    restore, backup, covers, installed-stores and basemap-storage suites, and the media read and write route and IIIF
    suites (their seeding uploads a cover, and the cover operations are the data part's); to
    server-library the basemap routes, picture routes, IIIF timing server and the Postgres plugin-import twin; to
    server-media the plugin-import contract; to server-catalogue `liveTileOrder`; to server-util the session,
    first-party plugins, credits, build stamp and spike suites.
  - What needs a root-only route was split off rather than kept whole: the picture bookmark tests (the personal
    routes) are the root's `PictureBookmarkSuite` over `MediaReadRoutesSuite.seeded`; the basemap-storage and
    credits suites read the CLI catalogue from their part's `listing` instead of `GET /api/commands`; the basemap
    routes suite serves the jobs operations over the library part itself, with the basemap kind as the only
    `Job.Kinds`, and `AgentMcpSuite` serves `/mcp/agent` over the research part's own registry
    (`agentRegistryWith(None)`).
  - Byte bodies in a part cross as `Vector[Byte]` (`ByteFixture.of`, `text`, `owned`, `digest`, `base64`,
    `streamed`, `gunzipped`; `tools/refactor/UseByteVectors.py`, `ReadBytesAsText.py`); a tuple lambda over a
    literal vector is written with one parameter. `tools/refactor/DropObjectMembers.py` removes members that moved
    or lost their last caller (`TestComposition`'s catalogue overloads and `site`, `LibraryOracleServer.netty`).
  - Still in the root beyond §5.4: suites that serve personal, about, commands, instance, managers or plugin routes
    or start the workers (`ListenerSuite`, `McpSuite`, `UnknownParameterSuite`, `ServerPolicySuite`,
    `PluginsListingSuite`, `AboutViewSuite`, `PageConfigSuite`, `ManagerOperationsSuite`, `WorkerStartupSuite`,
    `BackgroundTickHttpSuite`, `CliRenderingCoverageSuite`), the ones that read the root's web resources
    (`WebPageSuite`, `ThemeTokensSuite`), the wire samples (the root's test edge), `SkillSurfaceSuite` (the reference
    pages), `ServingListenedSuite`, and `DataWorkHarness` with `DataMergeLawSuite`, which boot the real server.

### 5.4 What stays in the root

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
  "server-personal"          -> Seq("personal"),
  "server-automation-runs"   -> Seq("automation"),
  "server-automation-agents" -> Seq("automation"),
  "server-catalogue"         -> Seq("catalogue"),
  "server-media"             -> Seq("media"),
  "server-library"           -> Seq("library"),
  "server-research"          -> Seq("research"),
  "server-data"              -> Seq.empty
)
```

Each row is `single(id, Client, Seq("com.histmersion.server"), deps, …, directory = Some(s"modules/server/${suffix}"))`
with `area = "server"` (set with `.copy`, as `databaseFreeMechanisms` does), `captureChecked = true` and
`rulesPlugin = true`. No row is a key of `SeparationChecking.deferred`, so each part compiles main and tests with
`-language:experimental.separationChecking` from E1 on (§6.4). `deps` is the previous row's id, plus the surface, infra and config parts of the row's areas and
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

The three test-edge rows (`cli`, `console`, the two plugin fixtures) are the owner's decision of 2026-12-23 (§9),
replacing the "on the server's test class path" decisions of 2026-12-19 (`cli`) and 2026-12-15 (`console`).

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
  holds `WebPage` and whose `WebPageSuite` reads them. As built, it cannot move: sbt 2 compiles a part against its
  dependencies' jars, resources included, and `web`'s compile checks the stylesheet against every part that names a
  style class, compiling them first. Generated in `server-util`, the assets would make `web`'s compile wait on
  `server`'s, `server`'s on `server-util`'s jar and that jar on `web`'s linked page; sbt did not report the cycle, it
  stopped with no task running. So the generator and the static `web/` files stay on `server`, the one part no other
  compiles against, and `BuildStampReadSuite`, `ThemeTokensSuite` and `WebPageSuite`, which read them, stay in the root's
  tests. At run
  time the assets are on `server`'s class path through `server-util`, and the native image's resource globs
  (`reachability-metadata.json`) name paths, not jars.
- `NativeImage.settings`, `PluginRepository.server` (`pluginRepo`, `pluginPlatformCheck` over `server`'s `Runtime /
  update`), `Libraries.apispecSchemes` and the native-image metadata stay on `server`.

### 6.4 Flags (`Flags.scala`)

`SeparationChecking.deferred` has a `"server"` entry today ("SessionKey Java crypto arrays require empty captures; WebPage
fresh.rd asset result escapes"), which covers the server's main and test sources. Under it, none of the 3.2 MiB of
server tests has been separation-checked. The owner decided on 2026-12-23 that the deferral does not spread (§9):

- **The lookup does not change.** `enabled(part)` keeps reading `!deferred.contains(part.id)`. The nine new ids are
  not keys, so every new part is separation-checked, main and tests, from E1 on. E1 declares them empty, so they
  pass trivially; from C2 on, each part passes with the sources it receives and the fixes its PR carries (§8.5).
- **The `"server"` entry keys only the root project.** It covers whatever has not moved yet, and shrinks with each
  C-PR. E1 rewords its reason to name what it waits for: "the root's sources until they move to their server parts
  (rewrite/design/server-modules.md §7); SessionKey's Java crypto arrays and WebPage's escaping asset bytes until C2".
- **E2 settles it.** With C10 landed, the root holds its four main files and the 50 test files of §5.4. E2 compiles
  the root with the flag. If it passes, E2 deletes the entry, and the map shrinks. If not, E2 replaces the reason
  with the root's own compiler finding, and §8.5's root row becomes the next tightening. Either way the entry names
  only root code.
- **A check keeps it that way.** `ServerPartsSuite` (f) (§6.6) fails if a server part other than `server` is a key of
  the map or lacks the flag in its main or test options. It reads the flag rows `PartExtras` writes
  (`PartExtras.scala:47–48`).

Apart from the separation flag, the capture-checking and other flags of each part come out equal to `server`'s, which
`LoadCheck.verified` compares.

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

- **`FixtureEdgesSuite`.** E1 adds the rows of §6.2, which the owner approved on 2026-12-23, and keeps the server's. Its first test's name becomes "only the
  plugin testkit's and the server parts' tests see a plugin fixture". Its second test's set gains the `cli` and `console`
  rows. Its third test (util.http's fixtures reach only `server` and `util-http-infra` tests) is unchanged. E2 removes
  `server -> console`.
- **`PluginEdgesSuite`.** The runtime set becomes `plugins.flatMap(p => serverParts.map(_ -> p)) + ("cli" -> "plugins-calibre")`.
  "The server's compile graph cannot reach plugins" is checked from every server part.
- **New `ServerPartsSuite`**, over `project-edges.tsv`, `source-layout.tsv` and a generated `test-layout.tsv` (each part's
  test source roots and their byte counts, written beside `source-layout.tsv`). It checks:
  - (a) each server part's compile edges to other server parts are exactly its predecessor, and `server` depends on
    `server-data`;
  - (b) no server part other than `server` holds a main-scope `@main` or native-image metadata
    (`src/main/resources/META-INF/native-image`); the native image and plugin repository tasks are `server`'s alone in
    `PartExtras`;
  - (c) every server part's `src/main/scala` and `src/test/scala` are each at most 700 KiB. The ceiling is a constant,
    not a baseline: a part that outgrows it is split again. As built, E1 checks the nine new parts; E2 adds the root;
  - (d) every `test-support` row of a server part points to a part to its left or to the two database fixture parts,
    and the closure is complete;
  - (e) (E2) the root's tests hold no source whose own areas and composition use (§1.2) place it in a lower part. It
    is a stateless rule over the same imports, `/api/` paths and whole-registry members, kept as a source scan, not a
    list;
  - (f) every server part other than `server` carries `-language:experimental.separationChecking` in its main and test
    flag rows and is not a key of `SeparationChecking.deferred` (§6.4);
  - (g) no main source of a server part other than `server-personal`, `server-data` and `server` imports
    `domain.personal`, `api.personal` or `config.personal`: a domain part reaches personal only through
    `PersonalOwners.Targets` (§5.2). A source scan, like (e).
- **Unchanged.** `ConceptSuite` (the names were unique within kind `Client` before the moves), `TastyImportSuite` and
  `TastyModel` (the `architecture` part's test edges already reach every rules-plugin JVM part, so the new parts' TASTy
  joins in without a change), `OperationsEdgesSuite`, the canaries (`canaries/compatibility/ArrayBoundaries/server` uses
  `server`'s main flags, which do not change).

### 6.7 CI, scripts and documents

- As built, `scripts/enforcement/suites.sh` compiles every project in one sbt and runs the shard's suites in a second,
  fresh one: `next`'s shards already left 0.2 GB of the 8 GB heap free while their suites ran, the compiler's and
  Zinc's state still held, and E1's nine projects ran it out.
- As built, `WebAssets.releasedAfterLinking` tags `web`'s `fullLinkJS` with `server-compile` and, once it has linked,
  clears the linker and frees its IR cache. The stylesheet check puts `web` after the server projects, so the root's
  resources link the page inside the same sbt as the root's test compile; the linker then kept ≈ 770 MB (1 471 MB
  retained after the link against 706 MB with the release), and the pre-push queue's 6 GB run of E1 ran out while
  compiling the root's 432 test sources. With the release, the same `web/clean; server/clean; server/Test/compile`
  passes at 6 GB, the live heap after a full collection at most 4.9 GB during the compile.
- As built, `scripts/enforcement/suites.sh` and the pre-push queue compile the root's tests in an sbt of their own
  before compiling every project. One sbt compiling every project holds Zinc's analyses of all of them until the command
  ends (1.15 M analysed classes in E1 against 729 K on `next`, the nine parts adding ≈ 420 K even while empty), and the
  root's test compile on top of that ran out of 6 GB; alone it peaks at 4.4 GB.
- As built, `scripts/enforcement/suites.sh` then runs each shard's suites in four fresh sbt processes, one per group of
  projects (`testOnlyIn server-parts|server|jvm|js <filter>`, `project/enforcement/SuiteGroups.scala`): the server parts
  of the chain, the root, the other JVM projects and the Scala.js projects. The groups partition the projects the root
  aggregates, so every suite still runs once. One `testOnly` over every project kept every project's Zinc analysis, test
  loaders and Scala.js linker state until it ended, and C2–C11's test files filled the 8 GB heap there in CI; a failing
  group does not stop the next, and the script fails after the last. Measured at 8 GB on E1–C11 (live heap after a full
  collection, sampled every 20 s, at most): `server` shard 3.2 GB (server parts), 3.8 GB (root), 5.2 GB (JVM), 2.8 GB
  (Scala.js); `others` shard 1.7 GB (root), 5.2 GB (JVM), 2.9 GB (Scala.js), its server parts holding no suite of the
  shard. The JVM and Scala.js groups together in one sbt reached 8.0 GB, seven compaction pauses in a row.
- `scripts/enforcement/suites.sh` shards by package (`com.histmersion.server.*` in the `server` shard). The package stays,
  so the shards do not change. Root `testOnly` finds each suite in its new project.
- `.jvmopts`: `-Xmx8g` → `-Xmx4g` in E2. CI honours it through `sbt --server -batch`, so every pull request then proves
  the build fits. `NativeImage`'s `-J-Xmx16g` runs in a separate process and is unaffected.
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
| E1 | enforcement-only | §6.1–6.6 (the nine parts, empty and separation-checked; the chain, runtime, test and test-support edges; `TestDatabase` per part; `WebAssets.server` on `server-util`; the compile tag; the `"server"` deferral's reason reworded (§6.4); `FixtureEdgesSuite` with old and new rows; `PluginEdgesSuite`; `ServerPartsSuite` (a)–(d), (f), (g)); `modules.md`, `README.md` | the new parts have no sources; `server`'s sources and edges are unchanged except the added `server-data` edge and the web assets now arriving through `server-util` |
| C1 | code | the eight main breaks of §3.1, in place in `modules/server` (no move), #8's `PersonalOwners.Targets` among them | a refactor inside one project; every test still in `server` |
| C2 | code | util: its 27 main sources and `src/main/resources/web/`; `UtilComposition`, `UtilAnswers`, the util slice of `Serving`; #9's constants and #10's `bundled` into `server-util`'s tests; its 52 tests; **all test resources** to `modules/server/util/src/test/resources`; util's separation fixes (§8.5: `SessionKey`, `WebPage`, `BodyCap`, the new `ByteFixture`, 8 test files) | the moved code passes separation checking; higher tests read the fixtures and resources through test support |
| C3 | code | personal: `PersonalOwners`; `PersonalComposition`, `PersonalAnswers`, `TestPersonalComposition`; no test of today's moves | as for C2; nothing to fix expected (§8.5) |
| C4 | code | runs: 12 main sources; `RunsComposition`, `RunsAnswers`; 39 tests | as for C2 |
| C5 | code | agents: 7 main sources; `AgentsComposition` (with `bookmarkTargets`), `AgentsAnswers`; 68 tests | as for C2 |
| C6 | code | catalogue: 7 main sources; its composition and answers; 16 tests; 3 test files' fixes | as for C2 |
| C7 | code | media: 2 main sources; its composition and answers; 32 tests (§3.2 #12's `Postgres` twins wait for C8); the two media route suites' fixes | as for C2 |
| C8 | code | library: 22 main sources; its composition and answers; #10's `stored`/`settings`/`checks`/`Places`; #11's carve (the new root suite); #12's `Postgres` twins; 68 tests; `NoteSeed` and 6 test files' fixes | as for C2 |
| C9 | code | research: 24 main sources; its composition and answers; 39 tests | as for C2 |
| C10 | code | data: 8 main sources; its composition and answers; 31 tests; `HistoryNames` and 10 test files' fixes | as for C2; the root's 4 main and 50 test files remain |
| E2 | enforcement-only | `server` drops `console`; `ServerPartsSuite` (e); the `"server"` deferral deleted, or its reason narrowed to the root's own finding (§6.4); `.jvmopts` to `-Xmx4g` | removals, a narrowed reason and a new check only, which tighten |

As built (2026-12-31): C1 landed as listed, with one more break found on `next` (`ServerLog` read
`ServerAnswers.unclassified`; the unclassified answer is now `ServerLog`'s). C2 is landing in two steps: C2a moves
util's main sources (30 files, Appendix A's 27 plus `Bundled`, `DeclaredPluginSettings` and `PluginInventory`) with
their separation fixes (ADR 0125), leaving the web assets, the test resources and util's tests in the root; C2b moves
the tests once `UtilComposition` and the test constants exist, after a small enforcement change moves
`WebAssets.server` to `server-util`. The root's test compile cannot be run under the 4 GB cap (measured on C1: the heap
held 3.7 GB live after full collections before the error), so until C2b the root's tests are checked by the pre-push
queue and CI.

Every C-PR moves its part with `tools/refactor/SplitServer.py <part>`, a committed tool that reads Appendix A, refuses
an unlisted or missing source and runs `git mv`. After C1, no main file names a part to its right (§2.2), so moving one
part's main sources while the higher parts' still sit in the root breaks nothing: the root sees every part.

Rules for every C-PR. One part per PR, bottom-up, because a part's main and tests read the parts to its left. Three
commits, in this order: (1) the separation fixes of §8.5, made in place in `modules/server`, where they compile under
the deferral and change no test's result; (2) the renames only (`git show -M100% --stat` lists renames only); (3) the
composition, the answers and the one-line construction changes. The PR is green only at (3). Acceptance:

- the part compiles main and tests with `-language:experimental.separationChecking` (its flag rows show it, and
  `ServerPartsSuite` (f) passes), with no key added to `SeparationChecking.deferred` and no suppression, cast,
  unchecked capture annotation or `@nowarn` added (`tools/lint/count.sh` shows no rise);
- the suite count of `testOnly *` is the same before and after (the PR body gives both numbers);
- the PR body records §8.1's measurement for its part.

A separation finding that no change to our own sources can fix (a library signature that rejects every array we can
build, for example) stops the PR. The lane asks the owner with the compiler's message rather than deferring.

E1 lands first, as AGENTS.md requires: `integrity-base-rules` runs the base's enforcement on the pull request's code,
so a C-PR that put sources into an undeclared part would compile under no rules. The same rule makes the separation
flag binding: from E1 on, the base's enforcement compiles every new part with it. E2 only removes, narrows and adds
checks, so `integrity-base-canaries` accepts it. The owner approved E1's changes to the pinned test edges on
2026-12-23 (§9).

## 8. Risks

### 8.1 The 4 GB claim

Source bytes are a proxy. The root's tests are the riskiest unit: about 650 KiB, against an 805 KiB reference, and
built around the largest types in the build (`Composition`, `Serving`). Proof and guard:

- **Measured in every C-PR.** `sbt --server -batch -mem 4096 -J-Xlog:gc:file=target/gc-<part>.log "<part>/clean;
  <part>/Test/compile"` on the lane's worktree, with the free-memory check the shared machine requires. The PR body
  records the peak heap after GC and the wall time, and the same for `catalogue-model/compile` once as the reference.
  If the root's tests exceed the reference's peak, the §3.2 #13 contingency moves the replay cluster (171 KiB) to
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

All 22 MiB of resources go to `server-util` (C2). `DataOracle` reads `oracle/<name>` for callers in every part, and
test support carries `exportedProducts` (classes and copied resources) up the chain. There is one copy, so resource
names cannot collide. The shared fixtures (`DataOracle`, `DataReplay`, `OracleAnswer`, `PostgresFixture`,
`CatalogueOracle`, `ResearchOracle`, `AutomationCapture`, `AutomationLedger`, #9's constants, the new `ByteFixture` of
§8.5) are `server-util`'s test
sources, not a separate test kit part. A main-scope test kit would put munit in a main configuration, and that is an
allow-list change the owner has not made. The contracts that higher parts extend (`RunServiceContract`,
`LeaseServiceContract`, `SupervisorContract`, `AssetServiceContract`, `SourceReferralContract`, `ApprovalEffectsContract`,
…) stay with their own parts and reach higher parts through test support. A later move of area-only resources (for
example `contract/run-*.json` to `server-automation-runs`) is optional.

### 8.5 Separation checking: the fixes each part needs

The owner decided on 2026-12-23 that every new part passes separation checking on its own (§6.4). The 509 sources
under the `"server"` entry have never been compiled with the flag, and this revision runs no compiler, so the exact
findings are known only when each C-PR compiles its part. The estimate below comes from reading the code against the
failures the repository has already met and fixed elsewhere:

- **Scala-allocated arrays handed to Java or to an unchecked library.** These are the recorded reasons of the current
  deferrals: "Java crypto arrays require empty captures" (`server`), "Java String/Files array arguments reject fresh
  array captures" (`util-storage-infra`), and "sttp request array argument … rejects fresh byte-array captures"
  (`util-http-infra`). The typical sites are `String(bytes.toArray, UTF_8)`,
  `ImageIO.read(ByteArrayInputStream(bytes.toArray))`, `new Array[Byte](n)` filled by `SecureRandom`, and sttp's
  `body(Array[Byte])` with `asByteArrayAlways`. Arrays a Java method returns pass in checked parts today
  (`text.getBytes(UTF_8).toVector` in `util-basemap-infra`, `MessageDigest.digest(text.getBytes(UTF_8))` in
  `util-data-model`), so those sites were not counted.
- **A fresh result escaping its scope.** WebPage's asset bytes are read inside `try … finally stream.close()` and
  returned out of it ("fresh.rd asset result escapes").
- **Scala mutable collections** (`mutable.`, `ArrayBuffer`, `ListBuffer`, Scala's `StringBuilder`), which the
  capture-checked standard library tracks. Java's atomics and concurrent queues, which the runs and agents tests use
  heavily, are not tracked.
- **Not a risk:** Magnum queries in the server tests read single columns or precompiled tuples, which the
  separation-checked infra parts already do (ADR 0101).
- **Not visible to a scan:** hidden-set overlaps, a capability passed both in a callback and in the function's prefix
  (the S8 failure, `rewrite/m8/acceptance.md` §55). The server's wiring passes `Http^`, `Scope` and `Transactor`
  through compositions, so some may appear. The new compositions of §5 are written under the flag from the start.

| PR | part | main sources to change | test files / sites | the fixes |
|---|---|---|---|---|
| C2 | util | 3: `SessionKey`, `WebPage`, `BodyCap` | 8 / 17, plus 1 mutable collection | `SessionKey` holds a `javax.crypto.SecretKey` built by `KeyGenerator` over the given `SecureRandom`, and draws nonces through a Java call that returns its own value, so no Scala array reaches `Mac` or `SecretKeySpec` (an ADR records the choice). `WebPage` serves an asset as an input-stream body that tapir closes, instead of returning bytes out of the stream's scope. `BodyCap.Refusal` carries immutable bytes. A new test fixture in `server-util`, `ByteFixture`, turns immutable bytes into text, a digest, an image and an HTTP body by the routes above (a stream or `ByteBuffer` the method owns, `ByteArrayOutputStream.toString(UTF_8)` as `util.basemap.VectorTiles` does, ADR 0045's buffers). `AutomationCapture`, `DataReplay`, `DataOracle`, `BundleListing`, `StreamedResponseSuite`, `BasemapRoutesSuite`, `VectorTileFeature` and `OracleAnswer` use it |
| C3 | personal | 0 | 0 | none expected |
| C4 | runs | 0 | 0 | none expected beyond hidden-set findings |
| C5 | agents | 0 | 0 | none expected beyond hidden-set findings |
| C6 | catalogue | 0 | 3 / 9 | `CapturedTileOrder`, `GridTileOrder` and `CataloguePluginsHostSuite` decode tile bytes through `ByteFixture` |
| C7 | media | 0 | 2 / 19 | `MediaReadRoutesSuite` and `MediaWriteRoutesSuite` draw their pictures with `ImageIO` into a stream they own, hash and Base64-encode through `ByteFixture`, and send bodies through it, not as `Array[Byte]` |
| C8 | library | 1: `NoteSeed` | 6 / 14, plus 3 mutable collections | `NoteSeed` (and `HistoryNames` in C10) compares and rebuilds code points without `new String(points.toArray, …)`, by `Character.toString` joined or `java.lang.StringBuilder.appendCodePoint`. `AssetServiceContract`, `FigureRoutesSuite`, `PictureRoutesSuite`, `StoredIngestSuite`, `StoredOcrSuite` and `WorkerStartupSuite` move to `ByteFixture` and immutable collections |
| C9 | research | 0 | 0 | none expected beyond hidden-set findings |
| C10 | data | 1: `HistoryNames` | 10 / 37 | as `NoteSeed`; `LibraryContributionSuite`, `ResearchContributionSuite`, `MasterArchiveImportSuite`, `MediaDomainPlanSuite`, `BundleHttpSuite` and five more decode bundle entries through `ByteFixture` |
| (root) | `server` | `Composition`, possibly `Serving` | 9 / 30 | stays under the `"server"` entry. E2 compiles it with the flag and either deletes the entry or narrows its reason (§6.4). The largest are `UploadIngestSuite` (12 sites), `DataWorkHarness` and `RealConverterDbSuite` |

In total, outside the root: five main sources, 29 test files, about 105 sites, four mutable collections and one new
fixture. By size of change, util is about a day (the session-key design and its ADR, WebPage's body, the fixture),
media, library and data about half a day each, and catalogue an hour. Hidden-set findings, which no scan can count,
add a margin of one to two days across the lane. That makes about four to five days on top of the moves and the
composition division. The sttp sites carry the one real risk: `util-http-infra` is deferred precisely because sttp's
byte-array request argument rejects fresh arrays. The tests therefore send bodies as streams or text and read answers
as streams. If sttp rejects even that, the PR stops and the lane asks the owner (§7), rather than adding a key.

### 8.6 The composition division

C2–C10 change real code, unlike a pure move. Members referencing each other across parts (`approvalEffects` reads the
library's and research's effects; `managerKinds` joins library and research kinds) stay in the root or are passed down as
contributions, the pattern of `ManagerKindDefinition` and `ApprovalEffect`. Personal's members take their targets the
same way (§5.2); they are read only by the marks handlers and the restore's reconcile, so building
`PersonalComposition` last in the root reorders nothing else. Where a member's types reach higher than
expected, it moves up one part (§5.1). The risk is effort, not correctness: every moved test keeps its assertions and
runs against the same `InMemory` services.

### 8.7 Nested directories

The nine parts live under `modules/server/<suffix>` while `server` keeps `modules/server`. sbt 2 writes outputs per
project name (`target/out/jvm/<scala>/<name>/`), so nothing overlaps, and `server`'s sources stay
`modules/server/src`. `project/` names no server path. The oracle-capture scripts in `scripts/dev/` do name the test
resources (`m8-oracle-capture.py`, `m9-oracle-capture.py`, `research-oracle-capture.py`, `media-oracle-answers.py`,
`catalogue-copy-equivalence.py`, `write-equivalence/w6a.py` and the two test files in `scripts/dev/tests/`). C2 points them
at `modules/server/util/src/test/resources` in the same PR that moves the resources.

### 8.8 Concurrency with other lanes

Any lane touching `modules/server` while C2–C10 run conflicts with the moves. The renames-only commits rebase cleanly
(git follows 100 % renames), and the construction-line commits are small. The lane lands its PRs back to back and
announces each C-PR's window to the coordinator.

## 9. Decided by the owner (2026-12-23)

The first version of this plan asked three questions. The owner answered them on 2026-12-23, and the plan now follows
the answers throughout.

1. **Test edges: moved as listed.** `cli` goes on the test class paths of `server-automation-runs` and `server`,
   `console` on `server-catalogue`'s, and both plugin fixtures on every server part's. All stay `test->compile` only,
   and `FixtureEdgesSuite` pins them (§4.2, §6.2, §6.6).
2. **Personal stays low.** In the domain table, personal depends only on supporting areas, so `server-personal` sits
   directly above `server-util`, below every domain part (§2.1, §4.1). Personal owns the bookmark-target port,
   `PersonalOwners.Targets`. Each domain's part implements it with its own targets: agents (goals), catalogue
   (events), media (pictures), library (sources) and research (articles). The root composition assembles the
   resolution (§3.1 #8, §5.2). `PersonalOwners` loses its references to media's and research's views, and that adds
   main break #8. The six personal-part tests move to media (3), library (1) and research (2). The bookmark-route
   cycle (the first version's #13) disappears, and `ServerPartsSuite` (g) keeps domain parts off `domain.personal`
   in main code.
3. **No deferral spread.** Each new part passes separation and capture checking on its own, from its first source.
   The `"server"` entry covers only what remains in the root and shrinks as parts move. E2 deletes it or narrows it
   to the root's own finding (§6.4). Each C-PR carries its part's fixes and a "passes separation checking"
   criterion (§7), and `ServerPartsSuite` (f) checks it. §8.5 estimates the fixes: five main sources, 29 test files,
   about four to five days.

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

**`server-personal` main** (1 file, 2,162 bytes)

```
PersonalOwners.scala
```

**`server-personal` test** (no file of today's; C3 adds `TestPersonalComposition`)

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

**`server-media` test** (32 files, 183,647 bytes; the six `Postgres` twins of §3.2 #12 are in `server-library`'s list)

```
BuiltinImportContract.scala BuiltinMediaFixture.scala BuiltinMediaFixtureSuite.scala CardReloadingSuite.scala
CollectionImportSuite.scala CoverReloadingSuite.scala IiifHttpSuite.scala IllustrationReloadingSuite.scala
ImportReportsSuite.scala ImportServiceContract.scala ImportsSurfaceContract.scala InMemoryBuiltinImportSuite.scala
InMemoryImportServiceSuite.scala InMemoryImportsSurfaceSuite.scala InMemoryMediaStoreSuite.scala
InMemoryOwnImportSuite.scala InMemoryPluginMediaImportSuite.scala InMemoryRegisteredMediaSuite.scala
MediaLicenceReloadingSuite.scala MediaLicencesSuite.scala MediaReadRoutesSuite.scala MediaStoreContract.scala
MediaTraceFixture.scala MediaTrafficFixture.scala MediaWriteRoutesSuite.scala OpenLibraryReloadingSuite.scala
OwnImportContract.scala PluginMediaImportContract.scala PostgresImportServiceSuite.scala
RegisteredMediaContract.scala iiifNativeSmoke.scala iiifTimingServer.scala
```

**`server-library` main** (22 files, 56,026 bytes)

```
AcquisitionAbout.scala AcquisitionQueueItems.scala AcquisitionWiring.scala CalibreCover.scala CoreBudget.scala
CoreBudgetBoot.scala GoalPlanningWiring.scala HeldSources.scala IdentitySources.scala ImportCatalogue.scala
IngestAuthority.scala IngestPictures.scala ManagedEnrichment.scala MapTilesComponents.scala NoteSeed.scala
ProbeSubjects.scala RunEnrichmentDispatch.scala SeedControllers.scala SeedHandlers.scala ServerPages.scala
SourceIllustrations.scala views/PictureViews.scala
```

**`server-library` test** (68 files, 546,270 bytes)

```
AcquireReplayFixture.scala AgentToolboxSuite.scala AssetLinkRoutesSuite.scala AssetLinkServiceContract.scala
AssetServiceContract.scala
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

**`server-research` test** (39 files, 353,387 bytes)

```
ApprovalEffectsContract.scala ApprovalReplayContract.scala AutomationReferrerContract.scala
AutopilotFactsContract.scala CompileWorkflowContract.scala InMemoryApprovalEffectsSuite.scala
InMemoryAutomationReferrerSuite.scala InMemoryResearchWorkflowSuite.scala InMemoryRunApprovalSuite.scala
InMemorySourceReferralSuite.scala LabelRenameMcpSuite.scala PostgresApprovalEffectsSuite.scala
PostgresAutomationReferrerSuite.scala PostgresResearchWorkflowSuite.scala PostgresRunApprovalSuite.scala
PostgresSourceReferralSuite.scala ProposeWorkflowContract.scala ReferrerSuite.scala RequestAttributionSuite.scala
ResearchKindsContract.scala ResearchWorkflowContract.scala ReviewWorkflowContract.scala RunApprovalContract.scala
RunStartContract.scala SourceReferralContract.scala views/AboutViewSuite.scala views/ArticleChecksSuite.scala
views/ArticleFormattingSuite.scala views/ArticlePagesSuite.scala views/ArticlePatchSuite.scala
views/ArticlePersonalSuite.scala views/ArticlePutSuite.scala views/ArticleReadsSuite.scala
views/ArticleRenamesSuite.scala views/ArticleRenderSuite.scala views/ArticleReviewSuite.scala
views/ArticleSlugsSuite.scala views/ArticleSourcesSuite.scala views/ArticleVersionsSuite.scala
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
`Postgres` twins of a contract go with the contract unless §3.2 #12 applies.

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
| `MediaStoreContract`, `PostgresMediaStoreSuite` (media contract, library twin; §3.2 #12) | `PostgresOwnImportSuite`, `PostgresPluginMediaImportSuite`, `PostgresRegisteredMediaSuite`, `PostgresBuiltinImportSuite`, `PostgresImportsSurfaceSuite` (util → library) |
| `AssetServiceContract` (library) | `CoverCandidatesCompositionSuite`, `CoverReportsSuite`, `AssetLinkRoutesSuite` (media → library); its twins `InMemoryAsciiAssetServiceSuite`, `PostgresAsciiAssetServiceSuite` (util → library) |
| `LibraryKindsContract` (library) | `InMemorySupervisorSuite`, `PostgresSupervisorSuite` (agents → library) |
| `AcquireReplayFixture`, `MergeOracleView` (library) | `CollectionsFixture`, `DomainPlanOracle` (util → library) |
| `ApprovalEffectsContract`, `ApprovalReplayContract`, `SourceReferralContract` (research) | `ApprovalReplayContract`, `AutomationReferrerContract` and its twins (library → research), `RunApprovalContract` and its twins (runs → research) |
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
- **personal (7):** bookmarks, marksControllers, marksHandlers, noteLength, notes, reading, seen (built last in the
  root from every part's `bookmarkTargets`, §5.2)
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
- **data (6 before corrections):** answers, backups, bundles, limit, maintenance, merges
