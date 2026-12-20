# M4 acceptance (started 2026-12-05, lane 1; audited against `next` on 2026-12-12)

The M4 row of `../roadmap.md`, slice by slice as `plan.md` splits it: the evidence that a slice holds on `next`, what
is in flight, and what is missing and why.

Status on 2026-12-12: lane 1's W1–W6 are on `next` (#457, one commit per slice: 6cbf000d8 W1–W3, ece9978f3 W5,
4226380ff W4, 5c56dd4e0 W6; W4b's wire and API in #418). Lane 2's P1 and P2 are on `next` (#349–#366, #370, #374,
#395, #397), and parts of A3 and A4 (the stack under #428). A1 (discovery, refs, assessment, retractions) and A2
(ingest by identifier) are recorded below on the stacked `m4-a2` branch, pending landing on `next`. Lane 2's rows are at the end of §1.

## 1. Slices

Database-free CLI host prerequisite (2026-12-13, `enf-cli-parts` from `next-base`, then `enf-cli-collections`):
the declaration branch adds empty parts and the infra dependencies before the implementation split. Empty
parts compile in the generated build. The host starts at `modules/util/plugins/host`; the split subsequently
assigns it the existing plugin infra source root so the generation canary's path stays valid.
`util-http-transport`, `util-process-launcher` and `util-plugins-host` hold the existing implementations;
the old infra parts depend on them. The plugin host retains its existing source and test paths so the unchanged
generation canary reads the real bracket; its tests run as `util-plugins-host`, while the generated infra wrapper
is based in `modules/util/plugins/persistence`. HTTP copies bytes at Java boundaries
and constructs immutable response content from iterators. Process readers return copied content before joining,
and the service's buffer stays local. These changes preserve requests, responses, limits and process lifecycle.
All three new parts compile with capture and separation checking; no deferral, annotation or generated policy
changed. `PluginHostStructureSuite` pins the split. `PluginEdgesSuite` pins the CLI's host/config compile edges,
its runtime-only `plugins-calibre` edge and the absence of plugin and database implementations in its compile graph.
`Architecture.databaseFree` is unchanged and the CLI's resolved library check passes.

Earlier validation (2026-12-12): root `Test/compile` passed with an 8 GB sbt server. Actual `testOnly *` runs passed
for every `util-http-*`, `util-process-*` and `util-plugins-*` part, `cli`, `plugins-calibre`, `server` and `architecture`:
851 cases passed, with the existing opt-in `server.RealConverterDbSuite` case ignored. Architecture passed ten
cases. The existing HTTP, process, plugin and Calibre tests are unchanged; `ByteCopySuite` adds two checks of
byte equality, empty input and independence from mutable input. Database suites used scratch `*_test` databases
on port 55473. The standalone format check passed, including its rejecting canary. Package/import conventions
were normalized with the existing refactor tool. All nine `GenerationSuite` cases also passed, verifying both
the retained generation bracket and its capture refusals at the original source path. No canary was edited.
No oracle or contract answer was re-recorded.

Strict-integrity validation (2026-12-13): replayed the declarations under `next-base`'s build and the split under
the declaration build, restoring the base architecture and architecture tests in test checkouts.
Both passed root `Test/compile`, `architecture/testOnly *` and all 153 enforcement canary cases. The declaration
branch also passed these checks under its own build. The final split passed root `Test/compile` and actual
`testOnly *` runs for architecture, compiler-plugin tests, enforcement canaries, CLI, all seven `util-plugins-*`
parts, HTTP transport/infra and process launcher/infra: 568 cases passed, none ignored. The final split, declaration
branch and staged-base judge passed the standalone format check; the import audit found no mismatch in the 17
changed Scala files. `SessionEscapes` still fails with a capture error and compiles without capture checking.
All eight build canaries passed through `scripts/enforcement/build-canaries.sh` under the final split.
The original CI failure was missing process types in the base-build judge, which did not know the launcher part.
No compiler plugin, canary, compiler-flag deferral, oracle or contract answer changed. The replays used the requested
compile and test scope rather than CI's complete root `testOnly *` run; no database suite was run.

| slice | state | evidence |
|---|---|---|
| W1 put and patch | landed (#457, 6cbf000d8) | `library-model`: `Put` (every field it carries replaces the stored one, absent ones cleared, the status unassessed when none is given; uid, creator, origin, date added, sha-256 and licence kept), `Patch` (the stored time asked for, a field cleared and set at once, a Calibre id that is no number, superseded without a `superseded_by` edge stored or parked; tags added, removed or replaced), `SourceService.put`/`patch` on both twins, taking `Granted.LibraryWrite`; `library-infra`: `insert`, `rewrite` (a compare-and-set on `updated_at`: a concurrent change is `Stale`), `outgoing`; `library-wire`: `Source.Put`, `Source.Patch` with `Metadata`, `Field`, `Span`, `Tags`; operations `put_source` (PUT) and `patch_source` (PATCH `/api/sources/{citekey}`) on REST, MCP and CLI (`put`, `patch`), permission `library.write`. Tests: `PutSuite` 3, `PatchSuite` 11, `SourceServiceContract` +5 on both twins (InMemory 21, Postgres 22), `LibraryHandlersSuite` +3, `McpSuite`, `McpContractSuite` (master's `put_source`/`patch_source` added to the excerpt, every difference named, `../migration.md` §6) |
| W2 findings, edges, body | landed (#457, 6cbf000d8): the body, the findings, the edges and `written.txt`'s put lines; `finding_places` still not written on 2026-12-12 (S6a's place scope is on `next`, #322, but no write places a finding: the library only counts `finding_places` rows); write equivalence on copies in §3 without places | the body: `Body.cut` (master's chunker; `CutSuite` 9, master's `ChunkerSuite` cases), a put stores `body` as the scan and its `source_chunks` (none clears both), a patch with one replaces them, `histmersion.limits.chunk-chars` read (`LibraryConfigSuite` +1). The findings: `Finding.Input`, `Numbered` (`<citekey>#n` from #0; an added one takes the smallest free number), `Replaced` (an id kept keeps its uid, creator and creation time; the rest dropped); a put replaces them all, a patch adds, removes by id or replaces (`NumberedSuite` 3); `SourceService.findings`; `library-infra` `refind` (master's delete-then-upsert on `findings`); wire `Finding.Input` (strict), `Put.findings`, `Patch.findings` (`add`/`remove`/`replace`). Tests: `SourceServiceContract` +4 on both twins (InMemory 25, Postgres 26), `LibraryHandlersSuite` (a put's finding with its point and confidence read back), `McpSuite` (the patch's keys). The edges: `Edge.Input` (a `src` naming a source other than the one written, or a former citekey of it on a put, the name asked under on a patch, is `StoredOn`; a `dst` naming the source itself is `ToItself`), `Put.outgoing`, `Patch.Edges` (`add`/`remove`, removed first; superseded checked against the edges the patch leaves, as master's `newEdges`), `Edge.Wired.settled` (a `dst` that is a stored citekey or a former one is stored to the source, any other name parked in `unresolved_edges`), every put and patch rewriting the source's outgoing edges and then promoting the parked edges whose `dst` is its citekey (master's `insertEdges`, `promote`), `Edge.Unresolved.moved` (master's `resolveEdges`: the trimmed lower-case target exact, former or the one citekey it begins, never the edge's own source); `SourceService.edges`, `SourceService.resolve`; operation `resolve_edges` (`POST /api/edges/resolve`, CLI `edges resolve`, no MCP tool, as master); wire `Edge.Input` (strict), `Put.edges`, `Patch.edges`, `Resolved`. Tests: `EdgeSuite` 5, `PutSuite` +1, `PatchSuite` +2, `SourceServiceContract` +5 on both twins (InMemory 30, Postgres 31), `LibraryHandlersSuite` +1, `LibraryOracleReplaySuite`: master's `edges resolve` written on the crafted fixture answers master's `{"resolved": 1}`. `written.txt` (copied unchanged from `4bbd94b98`) replayed by `LibraryWrittenReplaySuite` over HTTP on an empty scratch database with master's requests (`LibraryWrittenSteps`): the five puts answer master's answers without `formatting` (W4), `illustration` (M7), `creator` (M9's attribution, `../migration.md` §6) and `uid` (master named a uid by its record's last name, after the renames and deletes later in its run: W3); the three refusals answer master's status; afterwards `edges` and `unresolved_edges` hold what master's puts left (beta's put promoted alpha's parked edge; `zq_article` and gamma's short form stay parked); 19 steps `notYet`, each naming its owner (the places imports and attestations, events, places M6, the article M5, figures and asset links M7, goals and tasks M9, strict W4). Not yet: `finding_places` (S6a's `Placement` port is lane 2's; the coordinator's decision of 2026-12-05: those lines wait until S6a is on `next`, nothing is stacked on lane 2's branches; `written.txt`'s place lines stay `notYet`), write equivalence on copies |
| W3 rename and delete | landed (#457, 6cbf000d8; the files with W6, 5c56dd4e0) | Rename: `Rename.of` (`Same`, `NotLinkShaped`: master's `CitekeyUnchanged`, `CitekeyLinkShaped`), the store's refusals (`Taken`, `Aliased`, `Collides`; master's `OldKey` is never answered: a former citekey renames the source it names, as master's route did), the row moved with its findings renumbered, back to a former citekey drops that alias and writes its alias tombstone, parked edges promoted by the new citekey or a short form reaching it, `[[links]]` to the old citekey or a short form rewritten in every source's notes and summary (labels, anchors, spacing kept, embeds not), the alias written; `rename_source` (REST, MCP, CLI `rename`, master's tool text). Delete: `Deletion` (dry run, apply, the library's counts in master's part order, the referrers' blockers refusing per kind with `Referenced`), the edges into it parked under its citekey, the row removed with its cascades. `Source.Referrer` is the port (features.md §6), its registry empty until research, media, catalogue and automation register theirs; personal's rows name a source by uid and resolve a renamed or deleted one through the identity's records (alias, tombstone trigger), so they need no referrer. Tests: `RenameSuite` 6, `DeletionSuite` 2, contract +7 on both twins (InMemory 37, Postgres 38), `LibraryHandlersSuite` +2. `delete_source` (`POST /api/sources/{citekey}/delete` with `{"apply": bool}`, REST and CLI `delete`; master offered agents no tool) answers master's `Deletion` record and renders master's Markdown. `ReferrerSuite` (G102, scratch database): every referable kind the composition registers (the library's sources) renamed and deleted, every bookmark and read mark naming one still described (`Renamed` under the new citekey, `Deleted` through the identity's tombstone, the untouched `Live`); a kind registered without a case in the suite fails it. `referrers.txt` (copied unchanged from `4bbd94b98`) replayed by `LibraryReferrersReplaySuite` over HTTP on master's state before its referrers section (`fixture-referrers.sql`, from `scripts/dev/library-oracle-fixture.sh`, which now dumps it and re-dumps the crafted and resolved fixtures with `names.tsv`): the renames answer master's answers without the articles, links and other areas' columns (their `Source.Referrer`s, M5–M9), the refusals master's status, the reads by a former citekey and the aliases master's answers, `rename_source`'s tool text master's without its referrers' lines, the deletes master's answers on the library's parts (blockers, coverage, mentions, logEntry and the other areas' counts with their referrers; finding places with S6a's `Placement`), and the library's tables after each phase master's rows (an edge's creator aside: `manual` against master's `unattributed`, the §6 line for M9; the other areas' tombstones aside); two steps skipped with their reasons (the resolve view; the refused delete of a source an article and an event cite, which next would delete). Write equivalence on copies for W1–W3: §3. W6a completes the files: `Deletion.Service` plans originals and acquisition files outside a transaction, checks the source revision/hash and alias set in the deleting transaction, and removes only unshared originals after commit; source renames keep hash-named originals and aliases retain the former acquisition spool keys. A nested acquisition directory is retained and reported as a cleanup failure. `IngestSuite` covers dry runs, former keys, sharing, stale preflight and cleanup failure over both source twins; `OriginalsSuite` covers mounted and in-memory stores; `IngestReplaySuite` covers the HTTP rename/download/delete path |
| W5 import | landed (#457, ece9978f3; the body's normalisation with W6b); the 1,350-note copy comparison after the normalisation is not recorded (unverified) | `NoteYaml.read` (D21's reading half: `boundary-yaml`'s `Document`, SafeConstructor, a `!!binary` text read back as text; `NoteYamlSuite` +2, `DocumentSuite` 4) into `SourceNote.Read`, whose `imported` is master's `parseNote` (the front matter's citekey or the asked one, the title or the asked citekey, a reversed period turned round, a point only with both coordinates, the whole note's links as `references`, `superseded_by` and the relation topics as edges, other links as topics; `ReadSuite` 5, `LinkedSuite` 3); `SourceService.imported` on both twins (a former citekey refused, a note older than the stored `updated_at` skipped unless forced, else a put; `SourceServiceContract` +2); operation `import_source` (`POST /api/sources/import`, REST and CLI `import`, no MCP tool as master; `LibraryHandlersSuite` +2). Oracle: `sources.txt`'s "import a note", "import a note, refused" and "GET the imported note" replayed over HTTP (`LibraryImportReplaySuite`); `NoteRoundTripSuite`: every crafted source exported and imported back is the same source. Write equivalence on copies: §4. `exchange.txt`'s library lines need the bundle's import into the second library (M8) before their steps: not replayed here. W6b adds the import body's normalization in `Body.Text.normalized` without media: figure paths become safe `assets/` names, picture text collapses, title/boilerplate headings disappear and trailing line breaks are trimmed (`BodySuite`, `ReadSuite`). The 1,350-note copy comparison must be rerun by the coordinator. |
| W4a data checks | landed for the library's 19 rules (#457, 4226380ff) | The coordinator's decision (2026-12-05): `util.data` has no check contribution until M8, so the library's rules sit behind a library-owned port, `domain.library.checks.CheckService` (`report(rules)`, `fix`), with `InMemory` and Postgres twins and a test-side runner for `lint.txt`; M8's runner and `GET /api/lint`/`POST /api/lint/fix` will call it through `CheckControllers`. `library-model`: `Check.Rule` (master's report order: dangling-edges, unresolved-short-citekeys, no-findings, no-period, no-regions, empty-summary, unassessed-status, duplicate-doi, duplicate-sha256, orphan-sources, stale-chunks, undated-findings, unlocated-findings, legacy-figure-links, non-canonical-tag, missing-year, year-citekey-mismatch, author-pipe, superseded-without-edge), `Check.Detail` (structured: no text in the domain), `Shelf` (what the rules read: the sources, findings, edges, parked edges and each scanned body's length, chunk count and `figures/` links) whose `found` is every rule as one pure classifier both twins share (master's `CitationLint`, `Lint.suggest`, `duplicates`, `nonCanonicalTags`/`normaliseTag`, `yearCitekeyMismatch`, `authorPipe` and the SQL projections' WHERE clauses), `Shelf.budgeted` (master's `reindex-chars` budget, at least one source); the safe fixes: the edges' `resolve` (W2's) by the library's fixer (`automated`, plugin `library`, workflow `check-fix`, agent `code`, surface `internal`, master's creator) and the stale bodies re-cut through the new `SourceService.reindexed` (one transaction per source, best effort as master's). `library-infra`: `PostgresCheckRepository` (one read of the shelf; length and `figures/` links counted in SQL). `library-wire`: `api.library.checks.Check` (rule, description, count, items) and `Check.Fixed`; `library-surface`: `CheckControllers` (master's detail sentences, a title cut at 80 characters and a claim at 70 by code point as Postgres's `left`). `library-config`: `histmersion.limits.reindex-chars`, `histmersion.lint.suggestions`. Tests: `ShelfSuite` 7, `CheckServiceContract` 9 on both twins, `CheckControllersSuite` 4, `LibraryConfigSuite` +2. Oracle: `lint.txt` (copied unchanged from `4bbd94b98`) replayed by `LibraryLintReplaySuite`: master's 19 puts over HTTP (answers equal without `formatting`, `illustration`, `creator`, `uid`, as `written.txt`'s), the sha-256 and chunk edits master made by SQL, then the library's 19 reports before and after the safe fixes equal to master's entries, the fixes' library fields (`applied`'s resolve-edges and reindex lines, `edgesResolved`, `sourcesReindexed`, `chunksWritten`, `remaining`) equal, and `source_chunks`, `edges`, `unresolved_edges` afterwards equal to master's rows without the creator (M9's attribution, §6). Not yet, each named in the suite: the places' rules and their named fixes (finding-geocode, finding-unplaced, finding-placeholder: S6a/M6 through M8's runner), research's (M5), media's (M7), the events' (M6), the places imports (M6). Ordering: the rules sort by code point (`COLLATE "C"`), master by the database's collation; equal on every citekey the oracle has |
| W4b source formatting | landed (rules with #457, 4226380ff; wire and API #418, a6104e129); the `/source` page's notice is not built | `boundary-markdown` supplies neutral syntax nodes; `library-model` owns all 31 rules, stored-text offsets, issue details and safe non-overlapping repairs (at most three passes); `library-surface` adapts the parser and renders the wording. The corpus `note-markdown` check is complete on both twins, as recorded above. The wire/API half uses the parameterized `FormatRule(val wire: FormatRule.Word)` with Kindlings codecs and schemas after #394; `FormatIssue` and `FormatReport` state every field. `GET /api/sources/{citekey}/lint` resolves source/alias/short-form and article targets through the existing library ports, checks summary before notes, and excludes the scan. `POST …/lint/fix` applies only wording-safe repairs to changed fields, uses the loaded `updatedAt` as its patch guard, then reports remaining issues; a second fix does not write. Put and patch accept `strict` on REST/MCP/CLI; errors in supplied summary/notes refuse before any write, warnings pass, and unrelated patches do not rejudge untouched text. Source JSON carries `formatting`: empty on reads, computed on put/patch answers, as master did; write Markdown includes the formatting notice. Tests: all 31 wire rule words round-trip, both severities and all fields with/without fixes round-trip, reports preserve empty collections and text (`FormatWireSuite`); HTTP covers strict put/patch, scan exclusion, warnings, aliases, summary/notes repairs, idempotence, missing sources, permissions, first-five refusal wording and MCP (`LibraryFormatHttpSuite`); handler grants are checked separately. Oracles: `written.txt`'s strict refusal is replayed; `LibraryFormatReplaySuite` replays `sources.txt`'s initial source lint, strict refusal sentence, written formatting field, lint report and safe fix report exactly; it checks unchanged fields and a no-op second fix. Formatting is no longer excluded from the read, write, import or corpus-lint replays. The contract `differs` no longer defers strict; the two formatting REST paths postdate the frozen snapshot and are named in the OpenAPI comparison. Intended differences are in `migration.md` §6; combined lint dispatch belongs to M8, source-page notices are outside this wire/API slice, article-page notices to M5. |

| W6a ingest upload and originals | landed (#457, 5c56dd4e0); the coordinator's write-equivalence run on copies (`w6a.py`) is not recorded (unverified) | `Ingest.Queue` is the A2 port (`enqueue(Ingest, Upload, Creator)` under `Granted.LibraryWrite`, and `pending(job)`); uploads are immutable byte values, hash-named originals are stored through `util.storage.Files` before a queued `util.jobs.Job` is recorded, an existing source's hash refuses another citekey unless forced, and `acquireItem` must name an open acquisition item. `POST /api/ingest` supports both master's raw body/query request and multipart form parts (`file`, `citekey`, `force`, `acquireItem`, optional `filename`); `GET /api/sources/{citekey}/original` resolves aliases and returns the original bytes with master's attachment name. Job context (citekey, sha-256, acquisition item) survives Postgres reads and transitions. The store port, queue, handlers and composition retain their capabilities; runtime callbacks name the resource they capture. Proof: `ingest.txt` copied unchanged from master's acquisition oracle, its upload responses and original bytes/header replayed over HTTP, refusal statuses checked, and the jobs' non-worker context projected from their oracle lines; terminal OCR status/progress belong to W6b, jobs listing/control to M8. `IngestSuite` 12 tests, `OriginalsSuite` 4, `IngestReplaySuite` 2, `StoredIngestSuite` 1 (real Postgres source/jobs composition), `IngestWireSuite` 2, `IngestConfigSuite` 1, plus context in both `JobServiceContract` twins. Regression and architecture results are recorded in the lane handoff. Write-equivalence driver: `scripts/dev/write-equivalence/w6a.py`; the coordinator runs it on isolated copies, as requested. OCR/conversion/re-OCR remain W6b. |
| W6a transport hardening | headers landed (#457); early-refusal proof completed (2026-12-20) | The existing `limits.upload-bytes` setting caps raw and multipart transport bodies; decode failures retain Tapir's 413. `Composition.BodyLimit` requests one upstream chunk at a time and cancels at the first excess chunk before Tapir's multipart buffer can prefetch beyond the cap. `IngestUploadSuite` (7 tests) serves the production Netty routes on port 0 against Postgres source/jobs stores and mounted temporary originals. `EndlessUpload` sends raw and valid unfinished multipart bodies without a terminating chunk: both must answer 413 or close within five seconds, consume more than the 65,536-byte cap and at most 73,728 bytes (cap plus one 8 KiB buffer), leave the originals directory and all job counts empty, and then serve health checks and accept a valid upload. Four publisher tests cover empty/exact bodies, first-excess cancellation, release of queued/in-flight buffers and nonrecursive single-chunk demand. A ScalaCheck law runs 20 generated caps from 1 byte to 128 KiB against nonempty raw and encoded multipart bodies below, at and above each cap: fitting bodies are accepted, oversized bodies return 413 without changing originals or jobs. `EndlessUploadSuite` (5 tests) covers refusal, stalling, the safety ceiling and multipart-prefix byte accounting. Original downloads retain the stored extension's content type, attachment disposition and `X-Content-Type-Options: nosniff`; `IngestReplaySuite` retains its PDF, EPUB, unknown-extension and finite unknown-length upload coverage. |
| W6b OCR and re-OCR | landed (#457, 5c56dd4e0); figures/assets remain M7; `RealConverterDbSuite` is opt-in and ignored in the server suite runs M5 records | `boundary-converter` owns the protocol, derived JSON codecs and HTTP client; `HttpConversion` implements the library-owned port. `/inspect` chooses the text/scanned/quality page budget with the configured minimum as the fallback; HTTP refusals retain bounded details and timeouts name the budget. Production starts the configured OCR worker pool against the configured converter URL and fails queued/running ingest/re-OCR jobs from a prior process with structured `Run/Interrupted` errors. Converter and unexpected failures persist structured entries in the existing jobs `error` column. The body/hash/chunk and stub replay proof remains; figures/assets remain M7. `RealConverterDbSuite` is an explicit opt-in DB fixture against the unchanged Python sidecar and a valid synthetic PDF; prepare its frozen environment and enable it as described in the lane handoff. Bundled supervision now borrows a capture-checked `Directory^` from storage and passes its package-private JVM handle inside util infra. It uses master's working directory, uvicorn arguments, offline-model environment, appended logs, one-to-sixty-second restart backoff (reset after a minute of life), periodic health probes and ten-second shutdown grace. Standalone mode retains its configured converter URL. Storage/process tests prove containment and the real working directory; supervisor tests cover stub restarts, launch/health/log failures, missing Python and bundled command/environment/log parity; composition startup and the gated real PDF-to-Postgres suite verify startup and shutdown. Real compiler probes reject escaping, forged and publicly unwrapped directory handles. No enforcement rule or dependency edge changed; see ADR 0044 and the lane handoff. |
| P1 the SPI and the host (lane 2; rows added by the audit of 2026-12-12) | landed (#349–#357, #359–#361, #363–#366) | `plugin-api`, `util.plugins` (discovery, settings, staged registration, generations, the guard's time budget), E-PLUGINCALL (#349) and E-PLUGINSCAN (#354, a build canary under `canaries/builds/E-PLUGINSCAN`), manifest grants and the granted `Context` (#357, #361), `plugin-testkit` (#366; `PluginHarnessSuite`, `RecordingsSuite`; its public JVM API recorded and checked, #397). SPI generations continued in M6 (generation 12, #460) |
| P2 upstreams and fetchers | landed (#370, #374, #395, #397) | `plugins/fetchers`: archive-org, oa-unpaywall, oa-openalex, oa-core (on the host's CORE budget), oa-landing, pmc, arxiv, each with a testkit suite over recordings (`ArchiveOrgKitSuite`, `OpenAccessKitSuite`, `CoreKitSuite`, `LandingKitSuite`, `PmcKitSuite`, `FetcherPluginsKitSuite`); the fetch chain with its order and legal gate in `util.plugins`; `FirstPartyPluginsSuite` (server). The allow-list scan runs on each first-party plugin through E-PLUGINSCAN |
| A1 acquisition reads and assessment | landed on the `m4-a1` branch (2026-12-12); `licence.txt`'s fill-licences lines not built | `library-model`: `Identifier` (DOI, arXiv, citekey-shaped name), `Work` (the proposed citekey, folded and legacy; `Found.marked` by DOI then citekey), `Deposited.resolved` (a deposited reference by DOI, proposed citekey, one prefix), `Followup` (master's cue classification, ranking, `since`), `Assessment` (verdict, recommendation, status decision with `Force`), `Retraction` (the export's CSV, its `Mirror`: asked, run by the server's ticker, failure kept), `Wikirefs`, the `Scholarly` port, `Discovery` (search, meta, wikirefs, references and follow-ups with `Apply` through W1's patch and W2's edges, assess recording and applying a status), `AssessmentService` (`assessments`, `retraction_watch`) on both twins; `SourceService.holdingDois` on both twins. `library-infra`: `HttpScholarly` over `util.http` (OpenAlex, Crossref fallback with Unpaywall, Semantic Scholar with OpenAlex fallback, Wikipedia, the Retraction Watch export), `PostgresAssessmentRepository`, `StoredNotices`. `library-wire`/`library-surface`: `DiscoveryOperations` (`discover`, `work_meta`, `wikirefs`, `refs`, `followups`, `assess`, `retractions`, `update_retractions` on REST, MCP and CLI), master's Markdown, `DiscoveryWording`. `library-config`: `DiscoveryConfig`. Tests: `WorkSuite` 5, `RulesSuite` 7, `HttpScholarlySuite` 4, `AssessmentServiceContract` 2 on both twins, `SourceServiceContract` +1 on both twins, `DiscoveryConfigSuite` 2, `DiscoveryMarkdownSuite` 2, `DiscoveryHandlersSuite` 3. Oracle: `discovery.txt` (copied unchanged from master) replayed by `DiscoveryReplaySuite` over HTTP on a scratch database with master's fake upstreams scripted in-process (no network): 26 steps answer master's answer, the 5 puts without `illustration`/`creator`/`uid` (as `written.txt`), 7 refusals master's status, 2 MCP steps elsewhere (master's multi-argument tools, `../migration.md` §6), and every step asks the upstreams exactly as master asked them; afterwards `edges` holds the one `cites` edge `--apply` wrote and `assessments` 4 rows. Upstream quotas: the CORE budget (`UpstreamQuotaService`) was already on `next`; A1 calls no metered upstream. Not built: `POST /api/media/fill-licences` (`licence.txt`, needs A2's ingest of a licensed copy), Semantic Scholar's key (§6) |
| A2 ingest by identifier | implemented on `m4-a2` (2026-12-12); verification below | `Acquiring` reuses A1's `Discovery`, `Identifier.parse` and proposed citekeys. `ChainFetching` uses the hot plugin generation, configured order followed by other registrations, one memo and the shared CORE lender. Fetched bytes go to W6's `Ingest.Queue`, whose worker stores the original, body and chunks. Existing originals are kept unless refetched; metadata-only sources retain the drop-in instructions; reference edges, assessment and a copy's licence are stored. REST `POST /api/acquire/ingest`, MCP `ingest_doi` (`body`, legal-only even if the legacy agent switch is on), generated CLI `ingest --body …`, typed refusals and Markdown are wired in production. ADR 0038's per-fetcher miss logging is shared by every caller. `SourceServiceContract` runs licence recording on both twins; `AcquiringSuite` and `ChainFetchingSuite` cover the domain and adapter. `IdentifierIngestReplaySuite` uses first-party plugins, scripted HTTP, Postgres under an ICU collation, W6's worker and master's unchanged `ingest.txt`; §5 names the compared fields and differences. The media licence fill still needs M7's assets service, not another fetch operation. |
| A3 collections | implemented on `m4-a3`; verification in §7 | guarded Calibre previews and archive.org collections; collection metadata, imports, links, original push/replace, update, batch preview/apply, explicit fields, audit, gaps and sync; `/api/collections/*`, `/api/acquire/archive/*`, `/api/acquire/calibre/*`; unchanged `collections.txt` replay on Postgres. The database-free CLI hosts configured local providers through the guarded plugin host; see §7. |
| A4 the acquire worklist and candidates | implementation gaps closed on `m4-a4` (2026-12-13); shared wire limitation remains: §6 | acquire mutations, legal manual/scheduled rechecks and restart resumption; candidate sweeps, marks and watches; full research state and acquisition history on all three surfaces. Postgres/InMemory twins share contracts and total ordering. All 35 replayable acquire blocks pass unchanged; three goal writes are synthetic master prerequisites. All 454 restored-copy reads match except the recorded `Problem.data` omission; strict comparison still fails. §6 records evidence and required checks. |


Not yet in W1: `createdBy`/`via` (M9). Findings, edges and the body arrived with W2; `strict` with W4b. Until W2 a put keeps a source's stored findings and edges, where master replaced them.

A2's licence prerequisite is present: the fetched copy's declared licence is recorded in `sources.license` only
when it is blank. Master's `POST /api/media/fill-licences` previews and fills blank licences on extracted `assets`
with no external provider, grouped by source. There are no media implementation sources in this checkout; the
converter's images are still M7's (W6b above). A2 therefore does not close `licence.txt`'s two fill-licences lines.

The owner's decision 2 (2026-12-05) as built: a put or patch refuses an unknown key with master's sentence
(`unknown key 'nope' (one of: …)`, the nested object's path first, `'status' belongs under 'metadata'
(metadata.status)`), and a JSON `null` on `year`, `venue`, `doi`, `provenance` or `calibreId` clears it as `clear`
does; `null` on `title`, `authors` or `status` is refused with master's sentence (`../design/kernel.md`, the wire kernel's as-built note).
Tests: `WritesSuite` 3 (library-wire), `UndeclaredSuite` 5 (boundary-json), `LibraryHandlersSuite` +1, `McpSuite` +1
(the three sentences through MCP and the REST decoder).

## 2. End to end (2026-12-05)

`m4-source-write` on the JVM (`server/Runtime/fullClasspathAsJars`, `env -i`, scratch home and config folder) over an
empty scratch database `histmersion_l1w1_test` on the test cluster (Flyway applied the chain): `PUT
/api/sources/zqauthor2019_roads` created the source (200, the record and no findings); `PATCH` with `clear: ["doi"]`,
a status and a tag added answered the patched record, and `source_identifiers` lost the DOI (the trigger); a patch with
an old `ifUpdatedAt` answered 409 `source`/`Stale`; one with the stored time 200; superseded without the edge 400
`source`/`SupersededUnlinked`; an unknown citekey 404; MCP `tools/call patch_source` with `{citekey, body}` answered
the source's Markdown; `/api/commands` lists `put` and `patch` under `library.write`; `/api/session` holds
`library.write`. The database was dropped afterwards.

## 3. Write equivalence on copies: W1–W3 (2026-12-05)

The copies: `histmersion-20261205T025146Z.dump` restored twice on the test cluster (schema whole; data of
`flyway_schema_history`, `instance`, `sources`, `source_identifiers`, `findings`, `edges`, `unresolved_edges`,
`source_aliases`, `uid_aliases`, `tombstones`, `alias_tombstones`, `source_chunks`) as `histmersion_l1write_master_test`
and `histmersion_l1write_next_test`: 1,350 sources, 16,221 findings, 2,041 edges, 137,577 chunks, 78 aliases each. The
other areas' tables were left empty on both, so no referrer of research, media, catalogue or automation had rows to
follow (theirs come in M5–M9), and `finding_places`/`places` were left out (S6a's `Placement`: master's every patch
places a source's findings again, next does not yet). Master: the installed native binary, isolated (`env -i`, scratch
`HOME`, an empty `HISTMERSION_CONFIG`, `HISTMERSION_RUNTIME=false`, `HISTMERSION_INIT_AUTO=false`, agents off), port
18474. Next: `m4-source-rename` at a890e8366 on the JVM (its `Runtime/fullClasspathAsJars`, `env -i`, scratch home and
config folder), port 18475. Neither migrated anything (Flyway "up to date", history 116 on both).

The same 2,976 REST requests to both, in order: every live citekey patched with a tag added and then removed (2,700);
on ten sources every metadata field set, cleared, nulled, set and cleared at once, every status (superseded without
the edge refused, then with it), five periods (the kernel's earliest, BCE, around year 0, CE, reversed), a stale
`ifUpdatedAt`, summary/notes/topics/regions, tags replaced, a finding added, edges added and removed, read back; five
puts of new sources with findings, edges to live, new and unknown citekeys and a body; a refused put; `edges resolve`;
eight renames (new and live sources, back to a former citekey, taken, not link-shaped, the same, unknown); the source
aliases; dry runs and deletes of new and live sources, a former citekey's, an unknown one, each read back.

| answers (same order, status and JSON compared; `updatedAt`, `createdAt`, `uid`, `origin`, `creator`, `formatting`, `illustration` aside) | count |
|---|---:|
| equal | 2,918 |
| the same refusal status, next's problem body (`migration.md` §6) | 43 |
| a delete's `logEntry` (master's log item, next null until M9; `migration.md` §6) | 5 |
| a stale `ifUpdatedAt`: master 412, next 409 `source`/`Stale` (`migration.md` §6, now naming master's 412) | 10 |

The tables afterwards (`COPY … ORDER BY` the row, minus generated uids, `created_at`/`updated_at`, `added_date`,
`tsv`, a serial `id`, `creator`; long texts by MD5): `sources` (1,350), `source_identifiers` (2,310), `findings`
(16,213; again with their ids `<citekey>#n`), `edges` (2,045), `unresolved_edges` (36), `source_aliases` (80),
`uid_aliases` (0), `tombstones` (182), `source_chunks` (136,299) equal; `alias_tombstones` (1 row) equal but for the
source's uid (generated by each server's put). The creators differ as `migration.md` §6 records (`manual` against
master's `unattributed` with the surface, M9). No data directory was written (no ingest in W1–W3).

Cross-reading (§4.6): master's binary on next's written copy answered 200 to `/api/citekeys`, `/api/source-aliases`,
`/api/contradictions` and, for each of the 1,350 citekeys, the source's JSON, its view, its neighbors and its export.
Both copies and the servers' scratch folders were dropped afterwards.

## 4. Write equivalence on copies: W5 (2026-12-05)

Run with the committed tools: `scripts/dev/write-equivalence.sh` (`restore`, `master`, `next`, `compare`, `drop`;
master's server gets every service URL of its settings pointed at `127.0.0.1:9`, so nothing reaches a live service:
its logs name no other host) and `scripts/dev/write-equivalence/` (`w5.py` the scenario, `answers.py`, `crossread.py`;
`w1-w3.py` is §3's). The copies: `histmersion-20261205T025146Z.dump` restored twice as in §3 (1,350 sources, 16,221
findings, 2,041 edges, 137,577 chunks, 78 aliases each). Master: the installed binary, isolated, port 18474. Next:
`m4-source-import` at 05c88b779 on the JVM, port 18475; restarted at a8decd0b7 for the second pass.

The scenario: every live source's note exported by its own server and imported back (forced, its stored scan as the
body) and read back (2,700), then crafted notes: one with every field (a reversed period, `superseded_by`, relation
topics, links in the summary and the notes, a link to itself, a finding with half a point), imported again older,
newer and forced; no front matter, no closing line, no citekey, a citekey asked for, a byte-order mark, a malformed
citekey, an unknown status, a former citekey, a latitude out of range, an unknown key. The first pass's full note
carried a significance master's database refuses (master answered 500 to it and the five steps after it), so a second
pass (29 requests) repeated the crafted notes with a valid one and the unknown significance as a step of its own.

| answers (same order, status and JSON compared; `updatedAt`, `createdAt`, `uid`, `origin`, `creator`, `formatting`, `illustration` aside) | first pass (2,722) | second pass (29) |
|---|---:|---:|
| equal | 2,701 | 15 |
| the same refusal status, next's problem body (`migration.md` §6) | 8 | 5 |
| master 500 on an unknown significance, next drops the word (§6), and what follows from it | 6 | 1 |
| a latitude out of range, an unknown key: master 200, next 400 (§6) | 2 | 2 |
| a finding's region `'null'` kept as text (§6) | 2 | 2 |
| a venue the writer dumped as `!!binary`: master `[B@5f1f75ff`, next nothing (read as text since a8decd0b7, §6) | 1 | 1 |
| the full note's body: master's normalisation trims the line break (§6) | — | 1 |
| the citekeys and neighbors that differ by the notes one side refused | 2 | 2 |

The tables afterwards (§3's columns): `source_aliases` (78), `uid_aliases` (0), `tombstones` (158) and
`alias_tombstones` (0) equal; `edges` and `unresolved_edges` equal but for the crafted notes only one side stored
(both lose every edge a note does not carry, as master's import did: 457 and 17 left of 2,041 and 36);
`findings` equal but for those notes and the two `'null'` regions; `sources` equal but for those notes, the venue
above, and `ocr_markdown` on 1,285 sources (master's `normalizeBody`: 544 by the trailing line break alone), hence
`source_chunks` (master 136,981, next 137,577, unchanged). Next's copy also holds `zqbinary2026_venue`, put by hand to
check the `!!binary` round trip after the fix (its venue read back as written).

Cross-reading: master's binary on next's written copy answered 200 to `/api/citekeys`, `/api/source-aliases`,
`/api/contradictions` and, for each of the 1,358 citekeys, the source's JSON, its view, its neighbors and its export.
Both copies and the scratch folder were dropped afterwards.

## 5. A2: identifier ingest (2026-12-12)

`IdentifierIngestReplaySuite` copies `oracle/acquisition/ingest.txt` unchanged from `origin/master` (git blob
`8a84f903c8ca5ed167df2f504820cb15237fc864`). It runs the first-party plugin registrations and fetch chain over
scripted HTTP, with `oracle@example.org` as the contact and no captured request headers. The URLs are HTTPS at
the plugins' declared hosts, intercepted in-process; the fixture PDFs have master's exact bytes. REST binds port
0. The database is a scratch `*_test` database on port 55473, created with an ICU English collation and dropped
after the run. Sources, reference edges, assessments, CORE quotas, browser-download worklist items and attempts
use their Postgres services; the original files and job service use W6's in-memory fixtures, with a stub converter.

The scenario replays the twelve identifier-ingest REST lines (open DOI, repeat, refetch, licensed plugin copy and
refetch, arXiv, closed DOI, gold OA on a refusing host, legal-only with an explicit citekey, unknown DOI with and
without an explicit citekey, an existing citekey), the malformed citekey refusal, the stored source and converted
body, and the three MCP `ingest_doi` lines. Each fetched copy's queued job has the recorded SHA-256; processing it
writes the original and nonempty chunks. The source's reference edge remains single after repeated ingest. A gold
OA miss creates one browser-download item and records the no-copy attempt. CORE spends six lookup tokens and
sends six HTTP requests; later requests, including MCP, spend and send none. An unauthorised probe is registered,
both legacy switches are enabled in the fixture, and no legal-only request calls it. Both registry operations
refuse a principal holding only `library.read`.

The response comparisons retain all fields except the differences named in `../migration.md` §6: the local spool
path, the Unpaywall licence now preserved by P2, and the chain's typed reasons (the replay compares fetcher order;
`ChainFetchingSuite` separately compares the typed answers). The fixture's permitted HTTPS PDF URLs are mapped
to the captured loopback URLs for comparison. W1's inherited `illustration`, `creator` and `uid` differences are
excluded from the stored-source comparison. MCP compares the complete Markdown with the same typed-reason
projection; its refusal remains an error. The recorded oracle file is never edited or re-recorded.

Validation on 2026-12-12: root `Test/compile` passed. Actual `testOnly *` runs passed for `library-model`,
`library-infra`, `library-config`, `library-wire`, `library-wire-js`, `library-surface`, `library-verified`,
`util-plugins-model`, `util-plugins-config`, `util-plugins-infra`, `plugins-fetchers`, `plugin-testkit`, `cli`,
`server` and `architecture`. The final server run completed 643 tests with no failures and one existing opt-in
ignore (`RealConverterDbSuite`); architecture completed seven with no failures. The source contract completed
43 InMemory cases and 44 Postgres cases. A2's focused proofs include `BrowserRulesSuite` (3), `AcquiringSuite`
(9), `ChainFetchingSuite` (6), `IdentifierIngestReplaySuite` (1 replay), and `IngestedSuite` (2 on JVM and JS).
The standalone format check passed, including its rejecting canary. The import-conventions tool normalized only
the touched Scala files; its final audit passed. No enforcement file changed, and no oracle or contract answer
was re-recorded. The captured oracle retains its original Markdown line-break whitespace.

## 6. A4: acquire worklist and candidates (2026-12-13)

The A4 completion implements full research state, all four remaining replayable oracle blocks, scheduled
shared-allowance passes and restart resumption. Strict restored-copy equivalence still fails solely on the
recorded shared wire `Problem.data` omission. The Kindlings pin remains 0.4.1; no exemption was added.

`AcquireWorkflowReplaySuite` uses `oracle/acquisition/acquire.txt` unchanged from `origin/master`, blob
`2a7f964fd46e680e2316a363628ae6c691856b78`. It binds HTTP on port 0 and uses a scratch `*_test` database on
55473 with ICU English collation. Sources, candidates, watches, worklist items, attempts, quotas and goal
reads use Postgres. Originals and jobs use W6's in-memory fixtures, with a stub converter. Every upstream
response is scripted in process. CORE starts with six spent lookup tokens; sweeps and rechecks send no CORE
request and no request to the registered unauthorised probe.

The 35 exercised blocks are the ten queue writes; acquire list; dry recheck; dry recheck by id; the all-items
recheck job; nothing-due recheck; list with checks; export; empty candidates; dry/apply/missing-goal sweeps;
candidate list and paging; mark seen and invalid mark; seen and invalid-state lists; repeated sweep; MCP
candidates, dry sweep and mark; About's recheck and upstream quotas; MCP queue listing; and MCP sweep without
a goal. Queued recheck and conversion jobs must finish successfully; conversion
closes the linked item and matching DOI items. Successful watches advance their watermarks, and CORE's unread
watch retains its watermark. The replay also calls MCP `acquire_why` against the resulting attempt history.

The three goal-write blocks are prerequisites, supplied by `acquisition/goal-prerequisites.sql`, generated
with `scripts/dev/acquire-oracle-prerequisites.py` against an isolated native master and containing only the
synthetic goal and links. They are not claimed as next endpoint replays. No replayable acquire block remains
unproven. About reads live settings, retained attempts and the persisted shared CORE quota.

The oracle comparisons normalize timestamps, UUIDs and dates. Named projections are typed check rationale
(the registry's manual creator surface was projected away until M9 S1, which records master's `manual`/`rest`
for a plain REST queue addition; `AcquireOracleReplaySuite` and `AcquireWorkflowReplaySuite` now compare the
creator whole), vector watch errors, typed sweep notes, and the inherited nullable
`JobDetail.basemap`. MCP candidate Markdown is compared in full; dry-sweep Markdown projects only CORE's
unavailable note and unread-watch explanation. Refusals compare status and require nonempty typed problems.
No oracle answer was edited or re-recorded. The two tool additions are stated in `McpContractSuite` and
`migration.md` §6. The typed recheck detail closes the two old opaque-string OpenAPI differences; G64's
required `upTo`, `since` and `by` are recorded under `statedFields` rather than hidden in `notYet`.

`CandidateServiceContract` exercises non-ASCII, case, punctuation, private-use and supplementary Unicode
watch keys and provenance on both twins; the Postgres suite runs under ICU collation and queries explicitly
use `COLLATE "C"`. `SubjectServiceContract` checks the same goal/link ordering on both twins. Every touched
row-returning query has a total order; mutation results are selected through ordered CTEs. Pure recheck
tests cover first DOI, original versus metadata-only holders, retry boundaries, current generation,
never-checked ordering, id ties, uncapped closure, daily caps, forced single-id checks and UTC day counts.
`HttpCandidatesSuite` covers arXiv metadata/entities/lookback, CORE configuration/budget refusal without HTTP,
and forwarding Retry-After to the shared budget. Candidate settings include live storage limits for authors
and abstract length. Scheduled passes respect live switches, interval, UTC caps, shared allowance, watcher
backlog reserve and persistent drain. A running job survives draining and runner reconstruction; stored
detail and attempts resume its remaining work exactly once and preserve cumulative progress. The two
management tests use injected clocks and scripted legal-only fetches. Job pending reads and autopilot
allowance facts have shared Postgres/InMemory contracts. Open research work has its own twin contract,
including timestamp/id ties and C-collation Unicode ordering; structured approval projections cover every
proposal family and automatic-approval settings.

### Restored-copy reads

The newest dump selected on 2026-12-13 was `histmersion-20261212T025347Z.dump`. Full schema, schema history
and `instance` were restored into `histmersion_m4a4finish_master_test` and `histmersion_m4a4finish_next_test`
on **55473**. The restored data slice was `sources`, `source_identifiers`, `source_aliases`, `queue_items`,
`acquire_attempts`, `acquire_checks`, `goals`, `goal_links`, `approvals`, `jobs`, `candidate_watches`,
`source_candidates`, `upstream_quota`, `agent_managers`, `agent_autopilot`, `manager_items` and `manager_events`.
The source slice also included findings, edges and chunks. Original/media files were not needed. The copy held
1,378 sources, 450 open acquisitions, 105 open tasks, 201 open approvals and four paused runs.

The installed native master ran on loopback 18476 and next's JVM server on 18477, each against its own copy,
with isolated configuration and spool directories, runtime/init/agents disabled and the launcher's external-service
URL overrides pointed at loopback port 9. `scripts/dev/acquire-read-equivalence.py --summary-only` compared full state,
acquisition state, owner/agents filters and each open item's history. Bodies were compared in memory; only
endpoint ids, statuses, totals, attempt counts and SHA-256 digests were saved under `target/`. No source text,
private note, response body or database dump was committed. Both servers were stopped and both read copies
were dropped afterwards. A database-name query confirmed that both completion copies were absent. The prior
prerequisite/read copies had already been dropped. No live database or port 5432/55573 was used.

Final strict result: **`454 reads; 445 differences`**, exit 1. The three acquisition-state reads match exactly
after the request-time normalization. All 450 histories answer 200 and retain the same 1,529 attempt entries;
six histories match strictly, and 444 differ only in the shared wire `Problem.data` omission. The secondary
`sameWithoutProblemData` check matches **454/454** reads, including **450/450** histories and full state. It
does not change the strict comparison or its failed exit code. Both full states answer 200 with 760 items
(206 owner, 554 agents); their only difference is the same shared problem envelope on paused-run causes.
Nine additional actor/kind/absent-goal filter reads match after the same diagnostic projection. Decision and
task reads match strictly, as does the full agents filter. No response body or projection exemption was added.

Full state's canonical SHA-256 is `70678f7fa6ef3b77eef2e447cead98b0f6898a39201e68d471feac82bb28306c`
on master and `c619e881c2b81efac9a7501460826eae598f1176189b590c481e54100c6431d9` on next. The strict
digest difference retains the known missing `Problem.data` fields.

The acquisition state's canonical SHA-256 is
`1966680848dbafe9673a3db3650e5f2871109cc18df7d17b44dadd0461bc817b` on both copies. Its owner filter has one
item and digest `bd923a833762324a6571c64486a26fe8a4b8f3efade023e66c96f02e35fbac47`; its agent filter has 449
items and digest `97452fba05467a295fdd23c99c1eeaf8b5384b9e4a67675540cc8a66184efab3`. Each filter retains totals
of one owner and 449 agents before filtering.

The `Problem.data` limitation is already tracked as Kindlings #415 in `migration.md` §6. The current pin is
0.4.1 in `project/enforcement/Versions.scala`; changing that pin is outside this task's allowed edits.
No hand-written schema, suppression or enforcement change was introduced. Full equivalence remains a failed
acceptance condition, rather than a new exemption.

### Required checks

The final root `Test/compile` and actual `testOnly *` runs all returned success:

| project | tests | failures | ignored |
|---|---:|---:|---:|
| library-model | 155 | 0 | 0 |
| library-infra | 275 | 0 | 0 |
| library-config | 21 | 0 | 0 |
| library-wire | 40 | 0 | 0 |
| library-wire-js | 40 | 0 | 0 |
| library-surface | 80 | 0 | 0 |
| library-verified | 12 | 0 | 0 |
| cli | 25 | 0 | 0 |
| server | 660 | 0 | 1 |
| architecture | 7 | 0 | 0 |
| automation-model | 1 | 0 | 0 |
| util-jobs-infra | 47 | 0 | 0 |
| util-settings-surface | 17 | 0 | 0 |

The server ignore is the existing opt-in `RealConverterDbSuite`. The root compile's optional DOM-runner
initialization printed `Error: Cannot find module 'jsdom'`; compilation still returned success. DOM tests are
not claimed. The required library JS tests passed. The first root compile exhausted the 4 GB sbt heap
(`java.lang.OutOfMemoryError: Java heap space`); restarting the server with an 8 GB heap resolved it.

`bash scripts/enforcement/format-check.sh` passed, including the rejecting canary. The package/import audit
passed for the touched module sources. The Python read-equivalence tests passed three cases, including
request-time bounds, private-data-free summaries and a projection that cannot hide another problem change.
Both syntax refactor tools passed fixture and idempotence checks and were committed separately from their
results. No enforcement file or oracle/contract answer file changed. The contract test edits add two tool
declarations, replace the recheck opaque schema with its typed shape, and state G64's required fields.

The completion updates `ListenerSuite`'s inline About expectation only by adding `acquireRecheck` and
`upstreams`. `OpenApiContractSuite` removes their old unimplemented-property rows, states G64's required
`upstreams`, and explicitly checks that the unchanged frozen M2 excerpt lacks the two inspection schema
definitions while next supplies them. The 35-block acquire replay checks their response fields; no frozen
answer was edited or re-recorded.

## 7. A3: collection providers (2026-12-12)

The CLI now hosts the compiled-in Calibre provider through `CollectionProviders`, `ServiceLoader`, the normal
plugin configuration, manifest grants and generation-scoped `CollectionCall`s. It imports no Calibre implementation.
The database-free prerequisite and its validation are recorded in §1. The former eleven HTTP separation errors
are resolved by byte copies and scoped values; the process reader returns immutable content before joining.
No separation/capture deferral, compiler policy or `databaseFree` setting changed.

Local commands use `histmersion library calibre <action>`; server commands retain `library <action> calibre`.
`library local list` inventories local providers. Supported local actions are `info`, `search` (including
`--unlinked true`), `import`, `link`, `push`, `update`, `set`, `gaps`, `sync`, `audit` and `update-all`.
Options and JSON bodies are the existing collection descriptors; `--json` precedes `library`.
Calibre stays unconfigured until `histmersion.plugins.calibre.library-path` or `HISTMERSION_CALIBRE_LIBRARY_DIR`
names a library. `enabled = false` removes its local collection; `write-back = false` withholds writes. Tool
bounds come from the normal `histmersion.plugin-host` settings. There is no library discovery or new tool grant.

The local host has no network transport. Its source-side adapter uses authenticated server operations for
metadata, gaps, records and id acknowledgements. Push records an added id only after the plugin succeeds;
read-only refusal happens before downloading an original, and replacement does not rewrite the link.
Unlinked searches filter before limiting; sync previews write nothing and apply skips missing originals.
Batch metadata comparison remains in the plugin, with one library read per batch and shared links skipped.

Two REST-only helpers receive local metadata (`POST /api/acquire/calibre/receive`, library.write) and audit a
local snapshot (`POST /api/acquire/calibre/audit`, library.read). They work with no server collection registered.
The former uses the existing import proposal, volume suffix, collision, lending and preservation rules; local
file bytes then use W6's existing upload endpoint. The latter uses the existing audit classifier. Calibre
parsing, conservative updates, file access and process commands remain solely in the plugin. No oracle or
frozen contract is re-recorded for these additive helpers.

CLI tests create fixture libraries only with `Files.temporary`, use scripted processes and remote calls, and
never discover a personal library or contact a network service. Focused proofs cover runtime discovery,
disabled/unconfigured providers, original bytes, tool withholding, search rendering, write guards, push/ack
ordering, import/ingest ordering and refusal, sync preview/apply, batch previews and audit snapshots.
Both source-service twins cover metadata received from a CLI, including proposal, collision, lending refusal
and re-import preservation. Server handler tests exercise the helpers with an empty plugin set and verify
anonymous and lending refusals before writes. Final branch-wide validation is recorded below.

SPI generation 15 adds file names, advertised formats and byte sizes, explicit lending-only access, guarded
metadata previews and batch updates. `Text.bytes` copies immutable input in the existing reviewed in-memory SPI value facility;
no new trust annotation or host authority is introduced. Generation 12's signature record is unchanged.
Calibre's previews use its conservative metadata rules and never write. Author cleanup preserves the given name
Ed, removes editorial roles and life dates, and retains suffixes. Trimmed equal titles and case-insensitive equal
DOIs produce no write. Batch preview and apply read the library once, keep missing-entry results and write only
changed metadata. Applying while busy refuses without SQLite write fallback; the host refuses a read-only batch
before starting a process. Its fixture-library suite covers
machine reads, SQLite fallback, write-back, busy and read-only refusals, path confinement and withheld tools.
No test discovers or opens a personal Calibre library.

archive.org registers a read-only collection beside its fetcher under the manifest's `source-collections` grant.
Search enriches the ordered results with item metadata, retaining the search stub if metadata is unavailable,
as master did. Detail URLs resolve to opaque item ids. Original reads resolve the item again, refuse lending-only
items before download and use the granted HTTP handle. Creators, dates, descriptions and file details are parsed
through the SPI's JSON value facility; the existing fetcher remains covered by its replay suite.

Collection orchestration calls the existing source service, originals store and W6 ingest queue, with a guarded
adapter borrowing the current plugin generation for each operation. Pending and linked sources have one total
citekey order. Re-imports preserve findings, notes and a nonblank written summary; a blank summary can be filled.
Implicit Calibre citekey collisions refuse; explicit re-linking is reported. Generated volume citekeys retain
decimal or Roman volume suffixes. Sync previews write nothing; apply pushes only available originals. Batch
updates skip shared entries, and the audit judges a shared entry against its best matching source. CLI-side
metadata export and pushed-id acknowledgement work without a server-side Calibre registration.

The source service's ISBN read uses the existing `source_identifiers` table, ordered by value with `COLLATE "C"`;
the InMemory twin uses the same binary order. ISBNs stay attached to the source uid across renames and aliases,
survive metadata updates, and are removed with the source. Calibre pushes, updates and metadata exports use that
read. No migration is introduced. The source and collection contracts use an ICU English test database, so their
punctuation-sensitive order cases exercise a different default collation from the required binary order.

`CollectionsReplaySuite` copies `oracle/acquisition/collections.txt` byte-for-byte from `origin/master` and
exercises all 24 recorded blocks over HTTP against a scratch Postgres database on port 55473. Source fixtures
come from the frozen gap records. Calibre uses a temporary fixture root and a scripted process launcher;
archive.org uses in-process canned HTTP. The server binds port 0. The archive original has master's exact fixture
bytes and recorded SHA-256, enters the normal queue and is processed by a stub converter. The replay compares
successful JSON and MCP Markdown, and separately checks typed refusal outcomes and the absence of lending
downloads. It projects only the intended differences in `../migration.md` §6: opaque formats, the private-path-free
Calibre description and explicit capabilities, typed errors, descriptor tool names and the existing spool-path
and job-progress differences. No oracle or frozen REST/MCP contract answer is re-recorded. The plugin-listing
fixture also stays frozen; its comparison projects only the SPI generation fields to the current generation.
The MCP tool-list expectation adds the 18 descriptors explicitly, and the first-party boot assertion adds the
archive collection.

Earlier A3 validation, before the database-free CLI host (2026-12-12): root `Test/compile` passed.
Actual `testOnly *` runs passed for `plugin-api`,
`plugin-testkit`, `upstreams-archiveorg`, `plugins-calibre`, `plugins-fetchers`, `util-plugins-model`,
`util-plugins-infra`, `library-model`, `library-infra`, `library-wire`, `library-wire-js`, `library-surface`,
`cli`, `server` and `architecture`. The run completed 1,484 tests with no failures and one existing opt-in
ignore (`server.RealConverterDbSuite`). The server completed 645 tests, the CLI 25 and architecture seven.
All database contracts ran against scratch databases on port 55473; they were not skipped.

Focused proofs in that run: `CalibreSuite` seven, `CalibreCollectionSuite` five, `CalibreKitSuite` nine;
`CalibreAuditSuite` six; `ArchiveOrgCollectionSuite` four; `CollectionsContract` eight on each twin;
`SourceServiceContract` 45 InMemory and 46 Postgres cases; `CollectionsReplaySuite` one scenario covering all
24 blocks; `CollectionWireSuite` two on each platform; all 13 SPI tests and the SPI surface check.
The standalone format check passed, including its rejecting canary. The import-conventions audit passed on all
54 touched Scala files. No enforcement file changed. Generation 13 is a deliberate new SPI signature record;
generation 12 and every frozen REST/MCP contract answer are unchanged. The copied collection oracle matches
`origin/master` byte-for-byte. `git diff --check` reports only its four inherited whitespace lines (one blank
line and three Markdown line breaks); the diff excluding that frozen file is clean.

Final database-free CLI host validation (2026-12-12, `m4-a3` rebased onto the two
`enf-cli-collections` commits): root `Test/compile` passed with an 8 GB sbt server.
Actual `testOnly *` runs passed for every `util-http-*`, `util-plugins-*` and `util-process-*` part,
`cli`, `plugins-calibre`, `server` and `architecture`, plus `library-model`, `library-infra`,
`library-surface`, `library-wire` and `library-wire-js`. The final run also included
`enforcement-canaries/testOnly *GenerationSuite`: 1,510 cases, zero failures and one existing opt-in
ignore (`server.RealConverterDbSuite`). The CLI completed 41 cases (14 local-provider cases and two
remote-adapter cases), the server 656 (including two local-handoff handler cases), architecture ten,
and the unchanged generation canaries nine. `CollectionsContract` passed nine cases on each twin;
`CollectionWireSuite` passed four on JVM and four on JS, including local metadata/snapshot handoffs.

An earlier server attempt encountered scratch-database interference (`FATAL: terminating connection due
to administrator command`, SQL state `08006`, and `duplicate key value violates unique constraint
"pg_database_datname_index"`). The unchanged prerequisite server rerun and final full matrix passed.
All database suites used scratch `*_test` databases on port 55473. The standalone format script passed
with its rejecting canary; the package/import audit inspected 102 changed Scala files with zero findings.
The final working diff passes `git diff --check`. Evidence logs are `target/a3-final-verified.log` and
`target/a3-final-verified-format.log`; prerequisite evidence is `target/a3-enforcement-compatibility.log`,
`target/a3-enforcement-server-retry.log` and `target/a3-enforcement-compatibility-format.log`.
The collection oracle retains master blob `4184a3e3247aacdd3645902ccae6aef0d726c8fb`, and the identifier
oracle retains master blob `8a84f903c8ca5ed167df2f504820cb15237fc864`. No oracle or frozen contract was
re-recorded. The only enforcement edit is the authorized architecture structure and edges; compiler policy,
canary sources and `databaseFree` are unchanged. No capture/separation blocker or owner decision remains.

Rebase integration (2026-12-13): preserve next's generation 13 ZIP/text additions and generation 14 site-type
refiners, and record the collection additions as generation 15. The collection audit belongs to `Collection.Audit`;
its metadata comparisons and findings are unchanged. This keeps the collection-specific model beside its
collection and preserves research's landed top-level `Audit`, satisfying E-CONCEPT without a rule change.

Rebase verification (2026-12-13, `pr3-m4-a3` onto `next-base` at `d8373c4c8`): the seven collection commits
remain separate; the candidate-retention commit is already in the base. Shared acquisition code keeps both
`Work.richer` and `Work.propose`. Server registries and problem rendering keep collections alongside rechecks
and sweeps. The CLI keeps local collection hosting and projection-file support. The A4 acceptance row and
evidence remain in §6; the completed A3 row points to §7. Migration rows and MCP tool lists retain both lanes.

Root `Test/compile` passed. Actual `testOnly *` runs returned success for every project below, with no failures
or errors; counts are executed cases from this run, excluding the existing opt-in ignore.

| project | passed | ignored |
|---|---:|---:|
| plugin-api | 16 | 0 |
| plugin-testkit | 23 | 0 |
| upstreams-archiveorg | 0 (no tests defined) | 0 |
| plugins-calibre | 21 | 0 |
| plugins-fetchers | 63 | 0 |
| util-plugins-model | 11 | 0 |
| util-plugins-host | 74 | 0 |
| util-plugins-infra | 0 (no tests defined) | 0 |
| library-model | 162 | 0 |
| library-infra | 299 | 0 |
| library-wire | 44 | 0 |
| library-wire-js | 44 | 0 |
| library-surface | 80 | 0 |
| cli | 66 | 0 |
| architecture | 12 | 0 |
| server | 703 | 1 |

The ignore is `RealConverterDbSuite`. Database suites used `*_test` databases on port 55473.
`bash scripts/enforcement/format-check.sh` passed, including its rejecting canary. No merge-related code fix
was needed. No enforcement source or frozen oracle/contract answer changed; the collection oracle still
matches master's blob `4184a3e3247aacdd3645902ccae6aef0d726c8fb`. The sbt runs printed the non-fatal startup
diagnostic `fatal: No names found, cannot describe anything.` and all returned exit 0. Evidence logs are
`target/rebase-root-compile.log`, `target/rebase-plugin-tests.log`, `target/rebase-library-server-tests.log`
and `target/rebase-format-check.log`.
