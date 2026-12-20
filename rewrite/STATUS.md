# Status of the rewrite (2026-12-20, `origin/next` at 5bc03c3971)

Where `next` stands against each milestone's acceptance column (`roadmap.md`). The evidence is in
`m<N>/acceptance.md`; pull request numbers are those that landed on `next`. "Unverified" means the repository records
no evidence for it. The plan itself (`README.md`, `inventory/`, `design/`, `enforcement.md`, `migration.md`,
`roadmap.md`) is complete; the decisions taken while building it are logged below the summary.

## Milestones

| | state | done | left before acceptance |
|---|---|---|---|
| **M0** enforcement and kernel | nearly met | compile-time rules, canaries (all capture canaries on real types), `kernel-verified` proved in CI with the cache off, native hello images, every boundary, the kernel; the integrity job on every pull request into `next`; arch4s with M-ARCH-CONVERSION (#539) | a recorded pull request showing the integrity criterion's two cases; the rest of M-ARCH (unused members, permission matrix, contract suites, golden rows; no lane) |
| **M1** platform | nearly met | every criterion met (`m1/acceptance.md` §1): database, runtime, storage, process, HTTP, identity, jobs, log, settings, operations runtime, the three shells, the server on a restored copy; the CLI's job following (d1d03e2642) | the log's three open §6 rows (`ToolCalled`/`ProviderCalled`, resumed job traces, a problem id); 14 `notYet` OpenAPI differences, each with its owning area |
| **M2** personal | nearly met | bookmarks, notes, reading, seen (`POST /api/ui/seen/{board}`) on REST, MCP, CLI; contracts on both twins; read equivalence on the newest backup, both `Readable`s registered | the web pages (M10); one year-0 article row (D5) |
| **M3** library reads | nearly met | every slice (#457, #318, #319, #322, #337, #347, #472); filter and bins proved; replay 143 same, 1 not yet (the combined lint, M8); read equivalence on a copy for search, findings, facets, histogram, query and schema (§8) | `search-sql.txt`: build its generator or accept `SearchSqlSuite` |
| **M4** library writes, acquisition | nearly met | W1–W6, P1–P2, A1–A4 (#457, #418, #508, #515, A1/A2 commits); A4's replayable acquire blocks all replayed | W2's `finding_places`; `licence.txt`'s fill-licences lines; W5's note comparison and W6a's copy run (unverified); W6a's early-refusal proof; the `/source` page's format notice; Kindlings #415 (`Problem.data`) |
| **M5** research | nearly met | R0–R17 (#447–#518); ledger 218 same, 65 intended, 144 not yet (every R-owned entry same or intended; M4's source writes replayed and 32 of M8's replays credited, 2026-12-20) | the 144 entries waiting on M8 (S5c, S7, S10/S11); restored-copy, density, cross-read and native runs not measured |
| **M6** catalogue | nearly met | S1–S11 and the closure landed (#461, #460, #503, #504, #512, #536); 202 job starts; full tile run on the newest backup, sites/events first p95 57.46/61.55 ms under the 100 ms gate ([§13](m6/acceptance.md#13-accepted-job-starts-and-cold-tile-closure-2026-12-14)) | the owner's acceptance; first-read maxima (1.05 s sites, 1.84 s events) recorded apart from the p95 gate; media tiles are M7's, full lint/exchange M8's |
| **M7** media | in progress | S1–S3 (#521, #533), S4–S10 with #565 (cards, the map layer, media's exchange contribution); media apply replayed (M8 S9); IIIF info read from the header and measured on restored figures; the host's licence allowlists replayed (S7, #648 open) | S0's capture and replay; S1's full licence oracle (waits for a Kindlings release); the S6 grammar crash (drafted for the owner); S3's cold misses on a loaded host; restored-copy proofs |
| **M8** data management | in progress | S0–S11 (#525, #529, #530, #572, #582, #588–#592), S12 in part (counts, storage report); S13 partial (#606, #608, #616, and on `next` the settings file, the instance read, span correction and faster exchanges) | S13 complete equivalence (#619 open: bundle stamp, span correction; S8's remaining sections, the lint count and cold-read gaps of §70); S12's cache expiry and budgets |
| **M9** automation | in progress | S0–S3 (#593–#610), S4 parts 1–2 (AI SPI, guarded host, HTTP providers) | S4c (#617), S5 (#618, #621, #625), S6 (#628, #629) open; S7–S15 not started |
| **M10** web | planned | `m10/plan.md` and the acceptance ledger (every slice notYet); S0 (#650), S1 (#635), S3 (#649) open | S0's oracle capture; S2's browser harness waits for the owner's Q1 |
| **M11** packaging | in progress | [plan and inventory ledger](m11/plan.md); S1 stages next's native payload without building or running images, with isolated layout/refusal tests | complete images/metadata/Sloth, kit/JVM, Maven/templates, installers/signing, runtimes/bundle, smoke and docs; final composition waits for M9; native evidence CI-proved only ([acceptance](m11/acceptance.md)) |
| **M12**–**M13** | not started | — | — |

## Open owner decisions

Answered on 2026-12-20: every `migration.md` §6 row marked "proposed" on `next` is accepted in bulk (the owner may veto
any later; a veto becomes a lane's task; rows on open pull requests are accepted when they land), and landing is the
merge job's signed fast-forward with the checks required by name (the committed `ruleset-next.json` is not applied).
Still open:

- **§6 rows that are not accept/veto choices**: 8 "needed" (revisions, idempotency keys, typed MCP inputs,
  authentication, no GET writes, generated CLI, new problem cases, wire records without defaults), 4 "open" (the
  `body` argument of `put_source`/`patch_source`; the log's problem id, tool/provider events and job traces), the
  Semantic Scholar key (proposed, incomplete: it waits for secret references) and R13's summary-chars description.
- **Enforcement changes merged before the key existed** (#199–#209, `m0/acceptance.md` §4) and the coordinator's calls
  logged below, each "the owner may veto": no review is recorded.
- **`search-sql.txt`** (M3): build its generator, or accept `SearchSqlSuite` in its place.
- **M6's acceptance** on the evidence of #536.
- **Architecture changes asked for by M5**: a views wire part for `resolve` (declared in research-wire for now) and a
  part both research-surface and library-surface see for the creator's wire conversion (`m5/acceptance.md` R1, R6).

## Open pull requests into `next`

M9: #617 (S4c), #618, #621, #625 (S5), #628, #629, #631, #636, #647 (S6). M8: #619 (S13). M7: #648 (S7). M10: #650 (S0),
#635 (S1), #649 (S3). Tooling: #644 (Kindlings snapshot), #645 (server HTTP fixtures), #646 (test database on a RAM
disk), #634 (this change).

## Main risks

- **Copy-based gates lag the code.** Restored-copy equivalence is missing for M4's W5 and W6a, all of M5 and most of
  M7; A4's copy run fails strictly on Kindlings #415's `Problem.data` (454 reads, equal without it). M12 relies on
  these gates.
- **Stale replay classifications.** Steps stay `notYet` after their owner lands (the library's citing-articles and
  resolve steps, `map.txt`'s reads, the coverage `searches` after #482), so the counts understate what is done and may
  hide a difference.
- **M9's attribution** (S1, 2026-12-17): source and article writes, the queue additions, discovery's puts, the
  identifier ingest's source and the imported note now compare their creators whole; the catalogue's and
  acquisition's write bodies still lack master's `createdBy`/`via` (`m9/acceptance.md` §8.1).
- **M8 is the critical path**: 176 of research's ledger entries, every `exchange.txt` and the combined lint wait on its
  S13.
- **Integrity**: the required checks are matched by name only (the owner's choice, 2026-12-20), so a workflow of a
  pull request could post a status of the same name (`m0/integrity.md`).
- **Unowned scope**: M-ARCH's registries (M0) have no lane.

## Decision log

The decisions taken while building, oldest first. Other documents cite them as "`STATUS.md`".

## Changed on 2026-12-04 (the owner's three decisions)

- **Capture checking adopted** (D12 reversed), after the VirtusLab post on Ox's `fork` (read in full, its code
  blocks included): `design/capabilities.md` (new: what the post and the Scala reference say, compiler and flags,
  the capabilities, what they replace, the M0 spike, which projects, risks); `design/runtime.md` §2 (new: structured
  concurrency under capture checking; later sections renumbered); `design/persistence.md` §2 (the `Transactor` as a
  capability, no I/O in a transaction, no transaction in a fork); `design/kernel.md` (`Secret` with pure-only `map`);
  `design/features.md` §5 (`Granted[P]` a capability); `enforcement.md` (M-CAPTURE, the flag, E-IO, E-PURE, §5.8,
  examples); `roadmap.md` (M0, M1). New decisions D16 (stable compiler, no nightly) and D17 (which projects).
- **TACIT for the agents**, read from the repository (README, the library's `Interface.scala`, `build.sbt`, the
  validator, release 0.2.3): `design/agents.md` (new: tool grants as capabilities per role, agents read and people
  write, TACIT itself as a sidecar runtime later, the lanes); `enforcement.md` §5.8; `roadmap.md` (M9, M13+);
  `design/modules.md` (`agent-sandbox`, only if adopted). New decisions D18 and D19.
- **Kindlings first**: `design/dependencies.md` (new: the rule, every concern's choice, what stays outside the family
  and why, the checks); `design/modules.md` §5 (allow-lists: optics and parser in model parts, which the earlier draft
  missed although the kernel uses optics; `kindlings-di` in `server`; test-scope diff and pretty-printing);
  `enforcement.md` (E-ALTERNATIVE, the widened E-DERIVE, a review row); README principle 8. New decisions D20
  (upstream fixes, snapshots on `next` only) and D21 (YAML through `kindlings-yaml`).
- Estimate: 68–93 lane-weeks (was 66–90).

## Changed on 2026-12-04 (later): Stainless adopted

The owner: "adopt stainless" (D12 updated; Crema unchanged). Read first: the Stainless README, the documentation
site, the release notes v0.10.3–v0.11.2, its `build.sbt`, compiler plugin and library sources, its Scala 3 benchmarks
and issues, and the solvers' licences (`design/verification.md` §1 lists what each says and what none says).

- The finding that shapes the design: Stainless verifies code as compiled by **its own fork of the Scala 3 compiler,
  an exact 3.10.1-RC1 nightly** (`ch.epfl.lara`), and the plugin reports failed proofs as warnings. So the verified
  code is one source tree compiled twice: the product's stable 3.10.x builds what ships, a generated check project
  with the fork and the plugin proves the same files and its output is discarded (D16 holds); specifications come from
  `StaticChecks` and are no-ops at run time; the verdict is read from Stainless's JSON report.
- `design/verification.md` (new): sources, the two compiles, what is verified (deep time and the `int8range`
  encoding, lifecycles, histogram and page arithmetic, filter normalisation, coverage pairing, merge-planner decisions,
  automation policies and allowances) and what is not (I/O, macro output, Iron, capabilities, parsers, exit codes,
  floating point, strings, corpus-wide loops) with the reasons, the verified parts and their rules, the boundary
  through the kernel companions, running it (conf, verdict, cache, solvers), the M0 spike, risks.
- `enforcement.md`: M-VERIFY; §4 the check projects' compiler and options; §1 Stainless's escapes as suppressions;
  §5.9 (new) with a canary per rule (false postcondition, broken precondition, overflow, timeout, non-termination,
  vacuous precondition, each escape, `Predef.require`, a hand-made check project, a committed cache); §6 examples;
  §7 a review row; §8 the Stainless pins as enforcement code and the integrity job verifying with the cache off.
- `design/modules.md` (the `verified` part kind, `kernel-verified`, allow-lists), `design/kernel.md` (`Year`,
  `Period`, the kernel package), `design/capabilities.md` §6 (verified parts capture-checked in the product compile),
  `design/dependencies.md` §3 and §5 (new: artifacts, what ships, licences — all permissive, only `stainless-library`
  is distributed; provisioning), `design/README.md`, README principle 9.
- New decisions D22 (two compiles), D23 (what is verified), D24 (the run-time library: the jar or a source build),
  D25 (solvers: the bundled native Z3 first).
- `roadmap.md`: the verification skeleton and `kernel-verified` in M0; proofs in M1, M3, M5, M8, M9. Estimate:
  73–101 lane-weeks (was 68–93).

## Changed on 2026-12-04 (later): the M0 spikes (lane B)

Results in `spikes/`, sources on the branch `m0-spikes` (`spikes/<name>/`). What they change:

- **Capture checking** (`spikes/capture-checking.md`): stable compiler, no `-experimental`; every library's macro
  output compiles under it, Laminar on Scala.js included (web projects: on); bytecode identical; every designed escape
  fails. Untracked library types smuggle capabilities, so `Detached` stays for good and E-CAPABILITY-MEMBER is
  proposed (`design/capabilities.md` §4). scalafmt cannot parse `->{…}`/`.except[…]` and its `--check` passes files it
  cannot parse (handoff Q1, a canary for lane A). D16: pin 3.10.2 (3.10.1 rejects every `enum` under `-Wall -Werror`).
  D9: blocked in codec-deriving parts by a Kindlings jsoniter bug (upstream draft in the handoff).
- **Stainless** (`spikes/stainless.md`): works under sbt 2; D24 is (b); M-VERIFY runs the standalone command with its
  JSON verdict (`design/verification.md` §7 outcome); every §5.9 canary behaves; `@extern`, `forall` in a body and
  `Predef.require` verify, so only E-VERIFIED refuses them; the deep-time kernel is proved.
- **Derivation policy** (`spikes/derivation-policy.md`): works, marker import refused with `optInByImport=false`;
  scopes are prefixes, so the enforcement plugin lists one `domain.<area>.stored` per area.
- **`Detached`/`NotGiven`** (`spikes/detached-notgiven.md`): both work in plain types and are kept.
- **Literal newtypes** (`spikes/require-const.md`): `compiletime.requireConst` cannot take a generic `A`; the
  constructor is a macro (on Hearth in M0), proved feasible.
- **Inline traits** (`spikes/inline-traits.md`): not adopted.
- **GraalVM 25.6** (`spikes/graalvm-25.6.md`): no blocker for the M0 images.

## Decided on 2026-12-04 (after the spikes)

- **Owner:** Scala 3.10.2-RC2 on `next` with `-Wall` restored, 3.10.2 when released (D16); `-Yexplicit-nulls` off
  only in the parts deriving JSON codecs with `kindlings-jsoniter-derivation`, on everywhere else, until Kindlings is
  fixed (D9).
- **Coordinator, the owner may veto:** capture types only in the forms scalameta parses, `NotGiven` for "no transaction
  in a fork" and "no I/O in a transaction" (`design/capabilities.md` §3); the format check fails on a file scalafmt
  cannot parse; the package roots of `design/kernel.md` §1; lane A's choices (E-CONST exempts verified parts, E-FS and
  E-PROC allowed in tool projects, the supporting areas' order, the infra allow-lists accepting their generated
  dependencies); E-CAPABILITY-MEMBER (`enforcement.md` §5.8); E-VERIFIED's full list, a bare method-level `.ensuring`
  refused (`enforcement.md` §5.9).

## Decided on 2026-12-04 (M0 lane H; coordinator, the owner may veto)

- **CI resolves through a Maven Central mirror.** Central answers the shared runners with HTTP 429; every sbt job runs
  with `sbt.override.build.repos` over `.github/sbt-repositories` (local, Google's Central mirror, Central as the
  fallback) and the coursier CLI with `COURSIER_MIRRORS`; scalafmt is installed at the version `.scalafmt.conf` pins.
  The integrity jobs read the same files from the base checkout and restore no cache (`pull_request_target` runs the
  head's code). Both files are enforcement paths.
- **`boundary-config` may use `kindlings-sconfig-derivation`.** Its `ConfigReader` is Kindlings' type, not sconfig's:
  lifting a newtype's reader is that boundary's job, as a library belongs to the layer whose job it is
  (`design/dependencies.md`). The boundary derives nothing (no derivation scope); the config parts still do.
- **`Faults` is a boundary: `boundary-faults`** (`com.histmersion.kernel.boundary.faults`, JVM, over `domain-kernel`).
  Translating an outside failure into a `Problem` is a boundary's job, and only a kernel package may read
  `getMessage` (E-EXTERNAL), so `Faults` cannot live in `domain.kernel`. The cases `Fault` and `Unrecognised` stay in
  `domain.kernel.problem` (every layer matches on them); E-PROBLEM's second clause refuses building either outside a
  kernel package.
- **`boundary-dom`'s JS tests run on jsdom** (`scalajs-env-jsdom-nodejs`, the Scala.js environment for a DOM), with
  `jsdom` installed by npm in CI and in the dev setup. So do the JS tests of every part that uses Laminar
  (`web-kernel`, `web`; lane 2, 2026-12-05): the sink and the router reach the DOM.

## Decided on 2026-12-04 (M1 lane 2; coordinator, the owner may veto)

- **An I/O capability lives in its area's infra part.** E-IO refuses `Files`, `Processes`/`ProcessSession` and `Http`
  in a model or surface part, so the capability classes and their brackets are in `util-storage-infra`,
  `util-process-infra` and `util-http-infra`; the model parts hold the values (`Key`, `Root`, `Location`, `Tool`,
  `Argument`, `ExitCode`, `Url`, `Header`, `Status`, `Client`) and each area's problem enum.
- **A mechanism area's infra part is that area's boundary to the outside.** A model newtype whose raw value the area's
  own infra part must hand to the JDK (a path, a command line, a URL) exposes it only `private[<area>]` from its
  companion (`Key.text`, `Tool.text`, `Url.text`); no other area can reach it. Building such a value from another
  area's runtime value needs a boundary of its own (open).
- **The composition is wired with `kindlings-di`** (`spikes/kindlings-di.md`): a component that holds a capability
  extends `SharedCapability`; `autowire` loses an inferred capture set (upstream issue draft there).
- **The settings catalogue is read from `reference.conf`** (copied from master): its comments stay the settings'
  documentation, its `${?…}` lines their environment overrides; the set-once and credential classes are the model's
  pure rules (`Catalogue.change`, `Catalogue.credential`). `SettingsContractSuite` holds it to master's
  `settings.json`.
- **The instance operations live in `util.settings` for now** (`api.settings.instance`, `util.settings.instance`:
  version, health, session): it is the only util area that sees the database, the operations runtime and Chimney; an
  `instance` area of its own is an Architecture change, the owner's.
- **Interim policy until roles exist** (`server/ServerPolicy`): `Principal.Local` and a `Person` hold every grant,
  `Anonymous` only `instance.read`; roles from `people.roles.*` replace it. **Replaced (lane 2, 2026-12-05)**: the
  policy reads the roles (`util.settings.Roles`, an open block of settings, each a list of permission names or `["*"]`):
  a trusted or keyed request — `Principal.Local`, and a `Person` until people have roles of their own — holds
  `auth.trusted-as`'s role, `Anonymous` the `anonymous` role; a missing role or an unknown permission keeps the server
  from starting. Kindlings' sconfig derivation reads no `Map` with a newtype key (kubuszok/kindlings#416), so the
  roles are read as the open block's settings, each value through the derived reader.
- **`Scope.lending`** (util.runtime): how the server lends the scope's Ox to a library that needs one (tapir's netty
  start) without naming `ox.`.
- **Master's contract files are compared as excerpts.** The `openapi.json` comparison reads the paths it compares and
  their schemas' closure, cut verbatim from master's file at the pinned commit (`migration.md` §4.1, §6); each slice
  that compares more operations extends the excerpt from the same commit.
- **Open for the owner: where `Granted[P]` is minted.** `design/features.md` §5 gives it a `private[operations]`
  constructor, but services in model parts take `Granted[P]`, and model parts do not see `operations`; a
  `private[operations]` constructor is only possible if `Granted` lives in `operations`. Proposal, as E-TX does for
  transactions: `Granted` an abstract class with a protected constructor in `domain-kernel`, and a compiler rule
  E-GRANT refusing a subclass (an anonymous one included) outside the `operations` part, with its canary; `Permission`
  as marker types (`sealed trait Permission`, one member type per permission) so `Granted[Permission.SourcesWrite]`
  is a type.

## Decided on 2026-12-04 (M1 lane 1; coordinator, the owner may veto)

- **Runs are split from jobs in M9 (G95).** The `jobs` table's 58 `waiting` rows of the backup are agent runs; `Job`'s
  `Stage` is not widened for them. The data check counts every `agent` row as a run, read in M9, not as a refusal
  (`design/persistence.md` §4).
- **The advisory lock's keys are settings** (`histmersion.db.instance-lock-space`/`-server`); `SettingsContractSuite`
  holds master's 706 settings unchanged and lists the settings the new app adds once (`migration.md` §6).
- **`Creator` is a kernel value** (`domain.kernel.creator.Creator`, master's four cases with `Part.Unrecorded` for a
  part no record names; master's `Facts.Unreadable` is gone: a document no creator reads from is refused, never read
  as unknown). Its stored document is shared by every table that records one, so `StoredCreator` is in
  `util.database.stored` (util-database-infra, which every infra part sees). The new app writes every field, an
  unrecorded part as `null` (Kindlings' default configuration; E-SCHEMA keeps the one `JsoniterConfig` in
  wire-kernel), which master's reader reads as absent. Taking it from the `Principal` is lane 2's (`JobService.create`
  takes it explicitly until then).

## Decided on 2026-12-05 (M2 lane 1; coordinator, the owner may veto)

- **A page is a kernel value** (`domain.kernel.paging.Paging`, `design/kernel.md` §5): `Paging.Size` 1–1000 (master
  clamped a `limit` to 1–1000 and read a missing or non-positive one as 200; the clamp and the default belong to the
  surface that parses the limit, with 200 as a setting), `Paging.Offset` never negative, `Paging.Paged(items, total)`. Taking
  a page drops and takes, with no arithmetic; M3's `kernel-verified` proves the arithmetic clients need.
- **Words are searched in the kernel** (`com.histmersion.kernel.Words`, in the `newtype` project, beside `Secret`):
  the one way to match a query against text newtypes. It reads each text through the newtype's `Lift`, inside
  `com.histmersion.kernel`, so a domain never reads a raw string to search; master's substring match on lower-cased
  text (`Locale.ROOT`) is kept. This widens the `newtype` project from the trait and `Secret` to a third kernel
  value; the alternative (a `searched` given written in each text newtype's companion) repeats one line per type.
- **Personal lists filter and page in memory**, after the marks are described (master filtered the words after
  describing too): the personal tables hold a handful of rows per person. `Target.Shape` (an item's kind, a point, a
  view, a span) is master's `kind` filter over every shape; a note list also takes an item's key, matched against the
  key it was made on and the key it has now. `ReadMark.Show` (read, opened, all) orders by that time, latest first.
- **`Readable` is the unread port** (master `domain.personal.marks.Readable`): the library (sources) and research
  (articles) implement it in M3 and M5; `Readables` refuses a kind claimed twice, and a kind no owner keeps has
  nothing unread. An item read is matched by its key or, renamed since, by its uid; the unread are ordered by folded
  title, then key.

## Decided on 2026-12-05 (coordinator, the owner may veto; recorded by M2 lane 1)

- **Lane 1 writes the config watcher and the hot graph's nodes** (`util.runtime`, the watcher over `util.storage`, the
  composition's nodes); lane 2's `POST /api/config/reload` and restart call `Graph.reload` through what lane 1 exposes.
- **Lane 1 writes the personal wire half** on lane 2's template (a sealed-trait catalogue with typed `declare`s, both
  `endpoints` and `documented` in the composition, a `ServerAnswers` case per problem enum). The lists' default page
  size (master's literal 200) becomes a setting, `histmersion.personal.list-limit`, in `SettingsContractSuite.added`
  and `migration.md` §6; `personal` gets a config part for it (#269, the edge first).
- **The owner of a personal mark comes from the `Principal`**: `Personal.Owner` is `Local` or `Person(Id[User])`
  (`Anonymous` refused, outcome Refused), stored in `user_id` as `'local'` or the user's id; any other text is a
  malformed row (`user_id` column). A mark's `Creator` is `Manual` with an unrecorded surface until the registry hands
  the handlers the surface a request came by (lane 2's MCP and CLI projections).
- Lane 1 (M2), the owner may veto: the personal operations are one catalogue, `api.personal.PersonalOperations`, and
  one controller and handler pair, `MarksControllers` and `MarksHandlers` (E-PREFIX refuses `Personal…` beside
  `Personal`); writes are offered on REST and the CLI, reads everywhere (master's MCP had the read tools only); a
  closed vocabulary in a query parameter is read by its JSON wire word (`Operation.word`), a mismatch answered as
  Usage; wire ids are UUIDs and wire times instants (`boundary-json` gained their codecs).

## Decided on 2026-12-05 (M1 lane 2; coordinator, the owner may veto)

- **The CLI reads files through `util.storage` and its settings through `util-settings-config`** (#299, #300): the
  edges cli → `util-storage-infra` and cli → `util-settings-config` are accepted; `util.storage` no longer sees
  `util.database`, and E-LIB refuses a JDBC driver, pool or Flyway on the CLI's class path.
- **An MCP tool's input schema is composed from its parts' derived schemas** (`operations.registry.Tool`): each path
  capture, query parameter and body keeps the schema Kindlings derived for it, and the tool's input object only lists
  them; no tapir `Schema` is built by hand, so E-SCHEMA holds as written.
- **`GET /api/config` is not an MCP tool** (its `Surfaces.Only` rationale): the page's drawing values are no agent's
  concern, and master's `config` tool is the settings tools.
- **What a caller is offered follows its permissions**: every operation a catalogue declares `Requires` a permission
  (`Catalogue.declare` takes nothing else), each command and tool carries it, and `tools/list` and
  `GET /api/commands` list only the operations whose permission the caller holds; a call of a tool not listed is
  answered `Unknown tool`, the REST handler's own refusal stays behind it.
- **The web session is built now, for the owner alone** (G106): a page opened by a request the server admits (a trusted
  network, or the API key) sets an HttpOnly, SameSite=Strict session cookie (Secure when served over https, directly or
  through a declared proxy) naming `Principal.Local`, the one principal until accounts; the page carries the session's
  token (an HMAC of the cookie, synchroniser pattern, in a `<meta>` of the page served with `no-store`) and sends it as
  `X-Histmersion-Csrf` on every change. A change carrying the cookie without the token is refused (`ForgedRequest`),
  with a cookie of an earlier run refused as `StaleSession` (the signing secret lives as long as the process); a read
  with such a cookie falls back to the network's standing. A session lets a network that needs the key in; a refused
  network stays refused. Accounts extend the cookie with a `Person`. `GET /api/session` lists the operation ids the
  caller may call, from the same permission table as `tools/list` and `GET /api/commands`.

## Decided on 2026-12-05 (M4 lane 2; coordinator, the owner may veto)

- **A plugin reads its settings through `Settings` lookups** (#350, #353): plugin-api never sees sconfig, so there is no
  derived `Config` per plugin as on master; the host's `PluginBlock` answers typed lookups over the user's block layered
  on the jar's defaults, and a value of the wrong kind is `Invalid` naming the key.
- **A plugin never reads a credential** (#350, #353): `Settings.credential` answers a handle (`Credential`), the host
  resolves the reference (`env:`, `value:`, `<vault>:`) once every plugin of the generation has registered and fills
  it into the request (`Http.Header.Value.Hidden`); only a vault reveals a value, to the host.
- **util.plugins sees util.runtime** (#351, an enforcement-only PR first: a new edge, not a loosening): the guard's
  time budget is `util.runtime.Budget`; an overrunning plugin call is abandoned on its own virtual thread, interrupted,
  and answered at once (`design/plugins.md` §3).
- **The lent capabilities of plugin-api extend `SharedCapability`** (#357): `Plugin.Context` and `Http` (and the
  coming `Files`, `Processes`), so the capture-checked host can lend its capabilities; plugins are not capture-checked.
- **One grants manifest per plugin** (#357): `META-INF/histmersion/grants/<id>.conf`, since a jar may hold several
  plugins; the user's settings never widen it.

## Decided on 2026-12-05 (coordinator on #179, the owner may veto; recorded by M3 lane 1)

- **The item ports live in `util.identity`**, which both personal and every domain already see: `Reference` (an item's
  kind, key and uid), `Reference.Kind` (the closed vocabulary of item kinds: source, article, event, place, picture,
  goal — the identity area's, as master's `AliasKinds` was), `Readable`/`Readables` (what is unread) and
  `Referable`/`Referables` (how a kept item is resolved and described). Personal consumes them; a domain implements them
  in its model part (`Source.Readable`, `Source.Referable` in library-model) and the composition registers them
  (`server/PersonalOwners`). No new edge, no canary change. `Referable.Recorded` joins an owner's live records and
  former keys (`Referable.Owner`) with the identity's merges and deletions (`RecordService.fates` over `uid_aliases`
  and `tombstones`), so every domain describes a renamed, merged or deleted item the same way.
- Personal's `Target.Kind` is gone: personal names `Reference.Kind` (an `export` of the enum is refused by E-ALIAS;
  the newtypes `Target.Key` and `Target.Label` are exported from `Reference`).

## Decided on 2026-12-05 (coordinator, the owner may veto; recorded by M3 lane 1)

- **Markdown becomes HTML in `boundary-markdown`** (`com.histmersion.kernel.boundary.markdown`, JVM, over `newtype`
  and `wire-kernel`): flexmark with its tables extension, as master's pages render it, the result always through
  `Html.sanitised`. It is flexmark's only part (`design/modules.md` §5); every JVM surface part sees it, so a feature
  renders its own page, and the server sees it through them. The part lands unused, before the `/source` page (S9).
- **D21's spike, pulled forward into M3: (b), snakeyaml mapped by hand, until Kindlings writes the notes.** On the
  newest backup (`m3/acceptance.md` §5) master exported all 1,350 source notes. A record of the note's front matter
  (master's fields, `Option`s and lists), derived with `kindlings-yaml-derivation` 0.4.1 over scala-yaml 0.3.x, read
  1,345 of them to the values snakeyaml reads; the other five: four whose scalars hold a backslash (`85\%`, `\n`,
  `$$240\le …$$`), which scala-yaml reads doubled, and one whose venue master wrote as a `!!binary` (snakeyaml's
  choice for a string with a non-printable character), which scala-yaml reads as its base64 text. Written back, none
  of the 1,350 equals master's bytes: the fields come out in no declared order (a case class is written as a map), a
  `None` as `!!null` where snakeyaml writes `null`, a block list indented under its key with a space after the colon,
  and a string that reads as a number unquoted (`calibre_id: 2712`, which reads back as a number). So the note's front
  matter is written and read with snakeyaml (2.7, master's), by hand; the decision returns to (a) when a Kindlings
  release writes the notes byte for byte. The upstream issues (field order and nulls in kindlings-yaml; backslashes in
  scala-yaml's scalars) are drafted in lane 1's handoff.
- **YAML is written in `boundary-yaml`** (`com.histmersion.kernel.boundary.yaml`, JVM, over `newtype`; the coordinator's
  decision): writing a note's front matter is serialisation to an external format, so it is a boundary, and snakeyaml
  is that part's one library (`design/modules.md` §5). It reaches a newtype's raw value through its lift, as
  `boundary-json` and `boundary-db` do — no newtype of the kernel or the library gains a public accessor. The library's
  infra part sees it (the note's fields are chosen there, `yamlWriters` in the architecture table); research's and the
  mirror's stores join that list when they come.
## Decided on 2026-12-05 (M4 lane 2; the owner)

- **CORE's budget belongs to the host**: per-minute pacing, daily and search tokens survive reloads and restarts and
  are shared with candidate search. The fetch context lends it as `UpstreamBudget` through a host-owned `Lender`
  (SPI generation 4); the plugin only reserves requests and reports their answers. This SPI change precedes the
  oa-core port. Without a supplied budget, calls are withheld.
- **oa-landing gets `registered` and `memo` through its fetch context**: that SPI change precedes its port.
- **Upstreams read JSON through the Kindlings AST** (owner-approved 2026-12-05): the upstream parts and the plugins
  that read upstream answers (fetchers, events, media, gazetteers) may use jsoniter-scala core and
  `kindlings-jsoniter-json`, the AST only, with no derivation (`design/modules.md` §5). The other plugins keep scala,
  iron and sttp client core.

## The M4 lane's CORE budgeting (2026-12-05)

The host's CORE budget, SPI generation 5 (hidden bearer headers, retained retry and rate headers) and the oa-core
port, recorded here as uncommitted on 2026-12-05, landed with the plugin stack under #428 (997d3538a, 9937ef977,
01f25f2f7, 4c5677be1).
