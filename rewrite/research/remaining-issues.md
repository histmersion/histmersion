# Research: the open issues no research document covered yet (2026-12-31)

Status: **research**, read-only, at `origin/next` `0773b7fd1f`. No build or test was run for it. Every open issue in
`histmersion/histmersion` (94 on 2026-12-31) is mapped below to the document and section that researched it. The 11
issues that had only a one-line verdict in `post-cutover-roadmap.md` §1, or nothing at all, are researched in §2–§12.
§13 lists follow-ups recorded in the coordinator's notes that have no issue yet, each with a proposed issue text.

Sizes are lane-days: one lane working continuously, with tests and docs. "Recommend closing" is a recommendation for
the coordinator; no issue was commented on or closed.

## 1. Coverage: every open issue

Docs are under `rewrite/`. "roadmap" is `post-cutover-roadmap.md`, whose tables place every issue opened before
2026-12-23. A row naming a research section means that section gives the problem, an approach, a size and the
decisions. Two issues also carry a "Researched in …" comment (#865, #723).

| # | title (short) | researched in | state on next / recommendation |
|---:|---|---|---|
| 865 | Semantic search | `research/semantic-search.md` (whole doc; agent side §12) | accepted (D1–D11, A1–A6) |
| 860 | Interrupted sbt run caches an empty compile result | **this doc §2** | open; 1–1.5 days |
| 774 | Translation through a plugin | **this doc §3** | open; after cut-over, 9–13 days |
| 723 | General knowledge mode | `research/general-mode.md` | owner: later; two small fixes only |
| 697 | Artifacts | `design/post-cutover.md` §3; `research/agents-ai.md` §4 | designed |
| 696 | Chat with the corpus | `design/post-cutover.md` §2; `research/agents-ai.md` §3 | designed |
| 661 | Unused E-NULL map-facade exception | `research/web-wire.md` T7.11 | open |
| 626 | Retire the master oracle replays | **this doc §5** (and `m12/oracle-retirement.md`) | nearly done; close at the cut-over |
| 539 | arch4s architecture tests | `research/web-wire.md` T7.12 | partly done |
| 514 | Versioned migrations that upgrade old bundles | `research/web-wire.md` T7.13 | open |
| 475 | Goal kanban board | `design/post-cutover.md` §4; `research/goals-automation.md` §11 | designed |
| 255 | plugin-api POM needs histmersion-lint_3 | **this doc §9** | done on next; **recommend closing** |
| 179 | Re-implementation plan | **this doc §6** | closes at the cut-over |
| 176 | OA acquire items not fetched | `research/acquisition-data.md` §4 | open |
| 171 | Drop the netty override | **this doc §8** | done on next; **recommend closing** |
| 168 | People and access "one person for now" | `research/web-wire.md` T6.2 | open (M10 S7) |
| 164 | Host-path figure links in stored bodies | `research/acquisition-data.md` §2 | open (data migration) |
| 163 | Calibre gaps accepts no `storedOriginal` | `research/acquisition-data.md` §3 | open |
| 149 | Workflow floor | `design/workflow-floor.md`; `research/goals-automation.md` §10 | designed |
| 148 | "Needs your decision" split | `research/goals-automation.md` §5 | open |
| 139 | Bundle export streams from the first byte | `research/web-wire.md` T7.6 | partly done |
| 137 | Crema bugs upstream | `research/build-platform.md` §6 | open |
| 136 | Crema re-test per GraalVM release | `research/build-platform.md` §6 | open |
| 135 | CLI descriptors, local library, web panels | `research/acquisition-data.md` §7 | partly done |
| 133 | No GET writes | `research/web-wire.md` T7.5 | verify, then close |
| 131 | Off-topic auto-ingest links | `research/goals-automation.md` §14 | open |
| 130 | Scheduler tick blocks on searches | **this doc §4** | done on next; **recommend closing** after one check |
| 129 | Scheduler view and guide page | `research/goals-automation.md` §8 | open |
| 128 | Hold/drop/starve reasons on goals | `research/goals-automation.md` §7 | open |
| 127 | Dropped proposals become goal-linked work | `research/goals-automation.md` §13 | open |
| 126 | Done-definition per goal | `research/goals-automation.md` §15 | open |
| 125 | Unfinished-goals limit deadlock | `research/goals-automation.md` §9 | open |
| 124 | Goal status history and ETA | `research/goals-automation.md` §4 | open (V118) |
| 121 | Goals say why they are not finishing | `research/goals-automation.md` §12 | umbrella |
| 120 | GraalVM 25.6 | `research/build-platform.md` §2 | partly done |
| 117 | Agent runtimes on loopback MCP | `research/goals-automation.md` §2 | open |
| 116 | Switch AI providers from the web UI | `research/goals-automation.md` §3 | open |
| 114 | Development context in the repo | `research/agents-ai.md` §7 | open |
| 113 | Admin assistant | `research/agents-ai.md` §6 | open |
| 112 | Research assistant | `research/agents-ai.md` §5 | open |
| 111 | Stale reachability metadata entries | `research/build-platform.md` §5 | open |
| 110 | Docker images | `research/build-platform.md` §17 | open |
| 109 | OpenTelemetry | `research/build-platform.md` §18 | open |
| 108 | S3-compatible storage | `research/build-platform.md` §16 | open |
| 107 | OCR providers as plugins | `research/acquisition-data.md` §11 | open |
| 106 | Interactive tutorial | `research/web-wire.md` T6.6 | open |
| 105 | Outgoing HTTP through a proxy | `research/build-platform.md` §19 | open |
| 104 | Desktop wrapper | `research/build-platform.md` §20 | open |
| 103 | Existing PostgreSQL | `research/build-platform.md` §15 | open |
| 102 | Lists without pagination | `research/web-wire.md` T6.1 | open |
| 101 | OCR without Python | `research/acquisition-data.md` §10 | spike |
| 99 | Accounts and sign-in | `research/build-platform.md` §14 | open |
| 98 | Edited books, corporate and non-Latin authors | `research/acquisition-data.md` §5 | open |
| 97 | Fetched originals reach Calibre | `research/acquisition-data.md` §6 | open |
| 96 | Minimised-windows bar covers the timeline | `research/web-wire.md` T6.3 | partly done |
| 95 | Notifications | `research/goals-automation.md` §16 | open |
| 94 | Converter upgrade | `research/acquisition-data.md` §8 | open |
| 93 | Running heads leak into book text | `research/acquisition-data.md` §9 | open |
| 92 | Built-in gazetteers as plugins | `research/acquisition-data.md` §16 | open |
| 91 | Deterministic place merge | `research/acquisition-data.md` §15 | open |
| 90 | Gazetteer coverage | `research/acquisition-data.md` §17 | open |
| 89 | Pleiades keeps more | `research/acquisition-data.md` §18 | open |
| 88 | Period presets beyond Europe | `research/acquisition-data.md` §19 | open |
| 87 | Refresh the docs site last | **this doc §12** | keep open (repeats before a release) |
| 86 | MiMa on plugin-api | `research/build-platform.md` §10 | at the first release |
| 85 | GVP licence and citation | `research/acquisition-data.md` §14 | open |
| 84 | Semantic Scholar key how-to | `research/acquisition-data.md` §12 | open |
| 83 | Rijksmuseum media | `research/acquisition-data.md` §20 | open |
| 82 | Local models | `research/agents-ai.md` §8; `research/build-platform.md` §21 | open |
| 81 | One memory budget for Postgres | `research/build-platform.md` §11 | open |
| 80 | Snapshot publication and signing | `research/build-platform.md` §9 | needs credentials |
| 79 | Dependabot alerts | **this doc §11** | re-scan on day 1, then close |
| 78 | Deploy rehearsal follow-ups | `research/web-wire.md` T7.9 | re-triage |
| 77 | Windows bundles | `research/build-platform.md` §13 | open |
| 76 | PostgreSQL 19 | `research/build-platform.md` §12 | open |
| 75 | Mistral Vibe | `research/agents-ai.md` §9 | open |
| 74 | Named provenance slice 4 | `research/web-wire.md` T7.3 | partly done |
| 73 | StrictJson's typed problem | `research/web-wire.md` T7.1 | partly done |
| 72 | Held auto approval's decide-by date | `research/goals-automation.md` §6 | open |
| 71 | Runner flakes and budget figures | `research/web-wire.md` T7.10 | re-triage |
| 70 | CI builds the native image | `research/build-platform.md` §4 | partly done |
| 69 | sbt-kubuszok | `research/build-platform.md` §3 | partly done |
| 67 | Regenerate engine oracle transcripts | **this doc §7** | superseded; **recommend closing** |
| 66 | Data-safety follow-ups | `research/web-wire.md` T7.7 | re-triage |
| 65 | Structured log follow-ups | `research/web-wire.md` T6.5 | open |
| 64 | Web UI offline | `research/web-wire.md` T6.7 | open |
| 63 | CSP for plugin hosts | `research/web-wire.md` T6.4 | open |
| 54 | SQL readability follow-ups | `research/web-wire.md` T7.8 | re-triage |
| 52 | Purge history | `research/build-platform.md` §8 | owner session |
| 48 | Review Orca | `research/goals-automation.md` §17 | open |
| 14 | patch `--json` | `research/web-wire.md` T7.4 | functionally done |
| 11 | Runless manager items | `research/goals-automation.md` §1 | open |
| 10 | Legacy `oa-index` mapping | **this doc §10** | done on next; **recommend closing** |
| 9 | Legacy installer flags | `research/build-platform.md` §1 | open |

**Counts.** Researched before this document: **83** of 94. Newly researched here: **11** (#860, #774, #130, #626, #179,
#67, #171, #255, #10, #79, #87). Recommended for closing now or at the cut-over: **8** — now: #171, #255, #67, #10,
and #130 after one check (§4); at the cut-over: #179, #626, #79 (after its day-1 re-scan). #87 stays open on purpose.

## 2. #860 — an interrupted sbt run can store an empty compile result in the shared disk cache

### 2.1 The problem on next today

Still open. Next's build wraps every action-cache store so that a failed result is never stored or served
(`project/enforcement/SuccessfulResultsCache.scala:20-45`, installed for the whole build at
`project/enforcement/HistmersionBuild.scala:32`). The wrapper only looks at the **exit code**. A compile whose result
has exit code 0 but whose packed classes directory is empty passes through.

How sbt 2.1.2 caches a compile (`sbt/Defaults.scala`, `cachedCompileIncrementalTask`, in `main_3-2.1.2-sources.jar`):

- The classes directory is packed into `<classes>.sbtdir.zip`, which holds every file plus an `sbtdir_manifest.json`
  listing them with their hashes (`ActionCache.packageDirectory`, `util-cache` `ActionCache.scala:462-520`).
- If Zinc reports nothing modified **and** a zip from an earlier run exists, sbt does not repack. It declares that old
  zip as the output (`Defaults.scala` about line 2466: `if analysisResult.hasModified() || !Files.exists(dirZip) then
  declareOutputDirectory(vfDir) else declareOutput(dirZip)`).
- The result goes into the store with exit code 0 (`ActionCache.scala:175`). A later hit unpacks the zip into the
  classes directory and **deletes every file the manifest does not list** (`ActionCacheStore.scala` `unpackageDirZip`,
  "sync deleted files"). So an empty manifest, once served, empties a good classes directory too.

Two plausible ways an interrupted run gets there: a run killed after Zinc deleted the invalidated products but before
it wrote new ones, where the next run's Zinc sees no change and reuses a stale zip; or a zip written while the
directory was empty. The issue's incident (research-infra, 2026-12-30) fits either. The defence below does not depend on
which one it was.

**Which cache.** sbt's default `localCacheDirectory` is `~/Library/Caches/sbt` on macOS (`RemoteCache.scala:30`,
`SysProp.globalLocalCacheFrom`), shared by every worktree. `project/plugins.sbt:12` sets a per-checkout directory, but
only for the **meta-build**. The justfile's sbt goes through `scripts/dev/sbt.sh:5`, which passes
`-Dsbt.global.localcache=$root/target/sbt-cache`. A bare `sbt --client`, which the agents' sbt skill uses, does not, so
those runs share the global cache. One poisoned entry then reaches every worktree with the same inputs.

### 2.2 Recommended approach

1. **Refuse to store, and refuse to serve, a result with an empty packed directory.** In `SuccessfulResultsCache`, add
   a pure predicate `packedDirectoryEmpty(outputs)`: an output whose id ends in `.sbtdir.zip` and whose
   `sbtdir_manifest.json` lists no file. Apply it in `put` before delegating, as `successful` is applied now. Apply it
   in `get` for the disk store too, where the blob is local (`DiskActionCacheStore.toCasFile(Digest(ref))`), and
   answer `notFound` so the task runs again. That also heals entries already poisoned. For the remote store,
   `put` is enough: CI only uploads what passed `put`.
   - Cost for a configuration with no sources (the root project, `Test` of a module without tests): its empty result
     is never cached, so Zinc runs on zero sources each time. That takes milliseconds. Measure it once on a full
     `compile` and record the figure in the PR.
   - If the cost shows, refine the rule. A setting can record, per classes directory, whether its configuration has
     sources (`(conf / sources).value.nonEmpty`), and the predicate can then refuse only empty zips of directories
     that should hold classes. Do not start there.
2. **Make the main build's disk cache per checkout**, as `scripts/dev/sbt.sh` already does: add
   `Global / localCacheDirectory := (LocalRootProject / baseDirectory).value / "target" / "sbt-cache"` to
   `HistmersionBuild.globalSettings`. `cacheStores` is derived from it (`RemoteCache.scala:38-43`), and
   `SuccessfulResultsCache` wraps whatever `cacheStores` holds, so the wrapper keeps working. The `-D` in `sbt.sh` then
   becomes redundant; keep it or drop it in the same PR. This makes "the disk cache is per checkout" true for every
   way of starting sbt. Each worktree then compiles from scratch once.
3. **Tests.**
   - Unit tests of the predicate. It is pure over a list of virtual files and a manifest reader: an empty manifest is
     refused, a manifest with one `.class` is kept, a non-zip output is kept.
   - A scripted repro beside `scripts/enforcement/tests/cached-failure-test.sh`, using the same stand-in store
     (`cached-failure/project/RemoteStandIn.scala`). Compile a one-file fixture. Then replace the stored zip's blob
     with an empty-manifest zip under the same action digest, or `put` one directly through the stand-in. Run
     `compile` again and expect a recompile, a non-empty classes directory, and no hit. A second case simulates the
     interruption: delete the classes directory's contents, keep the zip and the analysis, run `compile`, and check
     that the stored result is not empty.
   - Do not try to reproduce the OOM itself: a killed JVM is not deterministic, and the project rules forbid
     synthetic load on the Mac.
4. **A one-off clean-up** for machines that already hold poisoned entries: `just cache-scrub`, a small Python
   script under `scripts/dev/`. It walks `ac/` under a cache directory, finds results whose dir-zip blob in `cas/` has
   an empty manifest, and deletes them. It runs without sbt, so it fits the no-JVM lane.

### 2.3 Alternatives

- **Validate in a wrapper task around `compile`** (fail when the classes directory is empty but the sources are not).
  This catches the symptom after the hit, but by then the bad entry is stored and served everywhere. Rejected as the
  only measure; it is a cheap second line if wanted.
- **Report it upstream** and wait for sbt to refuse empty packed outputs. Worth filing (the reuse-the-old-zip branch is
  sbt's), but the build should not wait for it.
- **Turn the disk cache off.** The project rules forbid it (`cacheStores := Seq.empty`).

### 2.4 Size, dependencies, questions

- Size: **1–1.5 lane-days.** Predicate, both stores, the setting, tests, the scrub script, and a line in
  `AGENTS.md`'s sbt table ("the main build's disk cache is `target/sbt-cache`").
- It is an enforcement/build change, so it goes in its own PR per the project's PR rule. It needs one sbt lane and a
  scripted sbt run, so schedule it when memory allows.
- Q1: refuse empty zips for every configuration, or only for ones with sources? **Default: every configuration.**
  Measure, and refine only if the cost shows.
- Q2: move the main build to a per-checkout cache (one cold compile per worktree)? **Default: yes.** It is what
  `scripts/dev/sbt.sh` and the docs already promise, and a poisoned entry then stays in one worktree.

## 3. #774 — translation of source text through an external API, by a plugin

### 3.1 The problem on next today

Not started, and nothing on next translates. The pieces it would use exist:

- **The SPI** is at generation 26 (`Plugin.Spi.current`, `modules/plugin-api/.../plugin/api/Plugin.scala:45`). The host
  offers eight generation-scoped registries (`Plugin.scala:61-68`), each with a manifest grant
  (`modules/util/plugins/model/.../Grants.scala:37-44`). Data-only kinds such as `SiteTypeRefiner`
  (`plugin/api/SiteTypeRefiner.scala`) show the pattern a translator needs: the host lends an `Http` per call within
  the plugin's granted endpoints, and the plugin returns typed data or a `Plugin.Failure`. Generations are pinned by
  `modules/plugin-api/spi/<n>/plugin-api-api.txt` and checked by `SpiSurfaceSuite` (`spi/README.md`).
- **The text to translate**: `SourceService.body`, `read(citekey, Body.Asked)` and
  `passages(citekey, Passages.Asked)` (`modules/library/model/.../sources/SourceService.scala:43-48`). The OCR text is
  `sources.ocr_markdown`, cut into `source_chunks(citekey, ord, heading, body)` (`V109__schema.sql:2207`). Summaries
  are `sources.summary`, and findings carry quotes.
- **No language anywhere.** `sources` has no language column (`V109__schema.sql:2232-2259`), and both the `tsv`
  columns are `to_tsvector('english', …)`. A translator that is told "detect" must report the language it detected,
  and the host should keep it.
- **Local models** are reachable through the existing `AiProvider` kind (`plugin/api/AiProvider.scala`;
  `plugins/ai-http`'s `ai-local`), with the engine's budgets.

The candidate the issue names, Polytranslator, was checked only from public listings ([MCP Market](https://mcpmarket.com/server/polytranslator),
[moge.ai](https://moge.ai/product/polytranslator)). They describe a document-translation service with ancient
languages (Ancient Greek, Coptic, Akkadian, Linear B and others), free use within daily limits, and a paid tier. The two
listings disagree on the language count, and there is no official developer documentation. Whether a free key covers
real use, and whether it reports the source language, is unknown. Under the no-paid-third-party rule it can only be an
optional plugin. It cannot be the default.

### 3.2 Recommended approach

1. **SPI: a `Translator` kind (generation 27).** `trait Translator { def title; def languages(http):
   Either[Plugin.Failure, Vector[Translator.Pair]]; def translate(request: Translator.Request, http: Http^):
   Either[Translator.Failure, Translator.Done] }`. `Request` holds the text (bounded, see below), an optional source
   language (`None` means detect) and the target language. `Done` holds the text, the detected or given source
   language and the provider's model or version. `Failure` is typed: `Unsupported(pair)`, `TooLong(limit)`,
   `Limited(until)`, `Upstream(status)`, `Unreachable`. Languages are BCP 47 tags as a `Plugin.Value[String]`
   newtype, with no refinement on the client side (rule 2). Ancient languages have ISO 639-3 tags (`grc`, `akk`,
   `cop`, `gmy`). Register as `translators`, with the grant `translators`. `Pacing` and `UpstreamBudget` already give
   the daily budget the issue asks for.
2. **Host: a `translations` feature in the library** (`domain.library.translations`): a service trait with
   `Implementation` and `InMemory`, and one contract suite on both (rule 13).
   - Table `source_translations(citekey, part, source_lang, target_lang, provider, plugin, text_sha256, body,
     translated_at, creator)`. The key is `(citekey, part, target_lang, provider, text_sha256)`, where `part` is the
     chunk ordinal, `summary` or a finding id.
   - The cache key is the issue's own proposal (text hash + language pair + provider), and it is the primary key, so
     a re-OCR invalidates naturally.
   - The original is never touched. Citations keep pointing at the original chunk: a translation is shown beside it,
     labelled with its provider and date, never quoted as the source.
   - It joins the plugin-ids convention (`design/plugin-ids-at-rest.md` §3.2): the `plugin` column names who answered.
   - Carried in backups. In bundles? Recommended no (it is derived and cheap to redo); see Q3.
3. **Granularity: per chunk** (`source_chunks.ord`). Chunks are already the unit of reading (`read`), of passages and,
   later, of embeddings (`research/semantic-search.md` §5). Paragraph granularity would need a new cut. Whole parts are
   too long for a call limit. A request translates the chunks one reading shows, never a whole book at once. A
   `translate source <citekey> --to en [--part N] [--provider P]` operation translates on demand, as REST, MCP and CLI
   per the one-implementation rule.
4. **Surfaces.** On the source page, a "Translate" toggle per shown chunk and per passage, with the cached translation
   when there is one. An MCP tool for agents. With the MCP redesign it becomes a `mode`/`view` of the reading tool,
   not a new tool (`design/mcp-redesign.md` §7 T2). Its result is attributed and labelled machine translation.
5. **First-party providers, keyless first.**
   - `translate-libre`: a LibreTranslate server the user runs, with its URL as a setting and the grant naming
     `endpoints`. LibreTranslate is AGPL-3.0 and self-hosted; check its language list. It covers modern languages,
     not ancient ones.
   - `translate-ai`: through an `AiProvider` the user already has (local `llama-server`, or their own model plan),
     with a fixed prompt. This is the only keyless route for Ancient Greek, Latin and Akkadian. It must be labelled
     model output, and should be spot-checked the way #82's trial checks the extractor.
   - Polytranslator, DeepL, Google and Azure: optional plugins whose key is a plugin secret reference. Write the
     Polytranslator plugin only after its terms, free limit and source-language reporting are confirmed.
6. **Search.** Not in v1. Translated text is not indexed. When semantic search lands, a multilingual embedder makes the
   originals findable across languages without indexing translations (`research/semantic-search.md` §4). That is
   the better route.

### 3.3 Alternatives

- **No new SPI kind: translation as an agent workflow on `AiProvider`.** Cheaper (no generation bump), but it closes
  the door on LibreTranslate and DeepL-style APIs, and it puts a model call where a plain HTTP API would do. It is
  kept as one provider (`translate-ai`), not as the design.
- **Store translations as article-like documents.** Versioned and reviewable, but far heavier, and it blurs "a source
  says". Rejected.
- **Translate at ingest.** Expensive and mostly wasted. On request with a cache is enough.

### 3.4 Size, dependencies, ordering

| slice | what | lane-days |
|---|---|---:|
| X1 | SPI generation 27: `Translator`, its values and failures, the registry, the grant, `SpiSurfaceSuite` record, testkit support, the plugin guide page | 2–3 |
| X2 | host feature: migration (the next free slot after V118, the plugin-ids column and #164, per the roadmap's order), service + twins + contract suite, budgets | 2–3 |
| X3 | operation on REST, MCP, CLI; source page toggle; reference pages | 2–3 |
| X4 | `translate-libre` and `translate-ai` plugins with recorded fixtures (plugin-testkit replay) | 2–3 |
| X5 | optional: Polytranslator plugin after the terms check | 1 |

Total: **9–13 lane-days.** It depends on the plugin-ids recording convention, on the migration order (roadmap §11
item 2), and for X3's MCP part on MCP T2. It fits after T4's acquisition items. It does not block anything.

### 3.5 Open questions (with recommended defaults)

- Q1 granularity: **per chunk.**
- Q2 should a source get a stored language (`sources.language`, set at ingest or from the first detection)? **Yes,
  nullable, filled from detection.** It is also what a non-English `tsvector` would need later.
- Q3 translations in bundles? **No. Backups yes.**
- Q4 the default provider when none is configured? **None.** The toggle says "no translator installed" and links the
  plugin page, the way #116 shows "no AI".
- Q5 may agents call it unattended (autopilot)? **Only within the provider's daily budget, and never to produce text
  an article quotes as the source.**

## 4. #130 — the scheduler tick blocks on candidate searches; a dry pass counts its own starts

**State on next: done.** M9 S12 built it as planned (`m9/s11-s13-plan.md` "Non-blocking tick (#130)").

- The tick reads state only, and a search is a job. The contract test
  `"#130 NonBlockingTick: a sweep waiting on its search job never holds the tick; the next item takes the place"`
  is in `modules/server/src/test/scala/com/histmersion/server/SupervisorContract.scala:432`, added in `92ab8c470c`
  ("Schedule manager items through SchedulerService, with its surfaces").
- The dry pass is `SchedulerService.dry = decision(Mode.Dry, Set.empty)`
  (`modules/automation/model/.../scheduler/SchedulerService.scala:224`). It starts from an empty occupied set, so it
  counts no hypothetical starts of its own.

What is missing is a test **named** for the dry half ("a dry pass writes, spends and starts nothing, and counts no
hypothetical start"). The m9 plan's evidence table asks for one (`m9/plan.md:316`), and none was found by name in the
automation suites.

**Recommendation:** close #130 once someone confirms the dry-pass law exists under another name, or adds it (0.5
lane-day: a law over the `InMemory` scheduler, two items under a cap of one, a dry pass, then a live pass that still
admits one). The roadmap's T1 row ("close with M9 S12") holds.

## 5. #626 — at cut-over, retire the master oracle replays; test the algebras instead

**State on next: nearly done.** The running record `rewrite/m12/oracle-retirement.md` §7 (closing summary, updated
through §2.54 in `a0044ce632`):

- 55 replay suites converted, reduced or retired, with 174 recorded mutations. Every capability row (§5, 64 rows) is
  held by functional, law or two-twin contract suites. About 350 s of suite time saved per full run.
- What remains, each for a stated reason:
  - `MasterArchiveImportSuite` and `MasterLibraryLoadSuite`: data-survival laws for master's archives and dumps,
    which hold until the cut-over.
  - `MediaTrafficSuite` and `RecordedAnswersSuite`: upstream fixtures, not master answers.
  - The ledger bookkeeping suites (`DataOracleSuite`, `DataCaptureOracleSuite`, `AutomationCaptureSuite`,
    `OracleAnswerSuite`) and the oracle helpers under `modules/server/src/test/.../server/*Oracle*.scala`.
- §2.54's mutations #171–#174 are recorded as still to run.

**Remaining work, at the cut-over (about 1–2 lane-days):**

1. Run mutations #171–#174 on the pre-push queue.
2. Delete the ledger bookkeeping suites and the oracle helpers when their last reader goes.
3. Decide the two data-survival suites' fate. They test master's data formats, so they must outlive the cut-over until
   no master archive or dump can still arrive. Recommended: keep them until the first release after the cut-over, then
   reduce them to the bundle-version upgrade path of #514.
4. Remove `oracle/` (the directory holds only `slices.json` now).

**Recommendation:** close #626 at the cut-over with steps 1, 2 and 4. Track step 3 under #514.

## 6. #179 — re-implementation plan

The plan's own tracking issue: the rewrite on `next`, milestones M0–M12 (`rewrite/roadmap.md`,
`rewrite/milestone-status.md`). One open owner question sits in its comments (M3 lane 1, slice S4: where the sources'
`Readable` and `Referable` live). Next has settled it: they are research's ports implemented for the library and
personal, as `AGENTS.md`'s table describes. **Recommendation:** close when `next` becomes `master`. Nothing to research.

## 7. #67 — regenerate the stale agent-engine oracle transcripts

**Superseded** by #626 and the functional parity bar. `milestone-status.md` M9 S0 says "no longer required (#626)".
The AI traffic suite's inputs moved into code (`m12/oracle-retirement.md` §2.14, §2.49), so no transcript is read as an
expected answer.

Two docs still ask for regeneration: `rewrite/migration.md` §4.2 and `rewrite/m9/acceptance.md:555` (noted in the
coordinator's issue audit of 2026-12-23). **Recommendation:** close #67, and fix the two lines in a docs-only commit
(0.1 lane-day, no-JVM lane).

## 8. #171 — drop the netty override once tapir depends on netty ≥ 4.2.21

**Done on next.** `project/enforcement/Versions.scala:10` pins tapir **1.14.2**. Neither `build.sbt` nor
`project/enforcement/*.scala` has a `dependencyOverrides` entry for netty. `Libraries.scala:153-166` only excludes the
native transports (kqueue, epoll, io_uring, the macOS DNS resolver, QUIC), which is the native-image rule, not a
version override. The roadmap cites `3a35472e24`, whose tapir POM brings `netty-all` 4.2.21.Final.

**Recommendation:** close. Drop the netty line from #79 at the same time (roadmap §10).

## 9. #255 — plugins can't build from the install's `maven/`: plugin-api's POM needs histmersion-lint_3

**Done on next** (roadmap T1: `c274c38939`, recorded in `dc2065c47b` for M11 S4). Generated plugin projects compile and
package against the installed `maven/` offline, and no `histmersion-lint` coordinate is named by plugin-api's POM or by
`project/enforcement/PluginRepository*.scala` on next.

**Recommendation:** close. The proof is M11 S4's acceptance (a plugin generated with `just plugin` built offline
against a bundle's `maven/`). If the coordinator wants a fresh run first, it is part of the bundle smoke
(`scripts/bundle/plugin-template-check.sh`).

## 10. #10 — the legacy `oa-index` plugin switch still maps onto its successors

**Done on next.** The owner decided on 2026-12-23 to drop the mapping (`design/plugin-ids-at-rest.md` §1). On next
`oa-index` is "a plugin like any unknown one":

- `PluginsConfigSuite.scala:186` — "the former oa-index is a plugin like any unknown one: it sets nothing for oa-core
  and the order notes it".
- `PluginHostSuite.scala:100` uses it as an unknown id.
- No main-code `LegacyPlugins` mapping is left.

The one remaining main-code mention is `scripts/bundle/handoff.py:21,417,465`. That is the master→next hand-off,
which reports a master config's `oa-index` block to the person moving over. That is the intended behaviour.

**Recommendation:** close.

## 11. #79 — clear the Dependabot alerts after the pilot reaches master

Open by design until the cut-over: master takes next's dependency set. Two inputs are already known:

- The netty item is gone with #171.
- The converter's Python dependencies were updated for security fixes on master (`411ba5c21f`, "Update the converter's
  Python dependencies for security fixes"). Check that next's `converter/` pins are at least as new before the
  cut-over, or the alerts come back on day 1.

**Recommendation:** at the cut-over, re-scan with `gh api repos/histmersion/histmersion/dependabot/alerts --jq
'.[] | select(.state=="open")'`. Open one issue per alert still open, then close #79. Size 0.5 lane-day, no-JVM lane.

## 12. #87 — last: refresh the docs site against the finished app

Open on purpose. M12 does a docs pass at the cut-over (`rewrite/roadmap.md` M12), and the issue repeats before the
first release (roadmap T1). On next, `docs/user-guide/` is still updated with features (for example `61b4a4f0ef`), and
the generated pages have their tools (`just cli-docs`, `just api-docs`).

**Recommendation:** keep open as the release-time task. Its body could list the checks that make "refreshed"
mechanical:

- `just docs-build` link check.
- The CLI and REST reference pages regenerated.
- `ReferencePagesSuite` green.
- Every screenshot retaken from the live app.
- Every how-to walked once against a bundle.

## 13. Follow-ups in the coordinator's notes that have no issue

Scanned: the last 150 lines of the coordinator's `wave2.txt` (2026-12-22 … 2026-12-31). Items already fixed on next
were dropped after checking:

- The Kindlings macro timeout is now 600 s (`project/enforcement/Flags.scala:75`).
- AI HTTP providers emit `AiFailure.Charged` (`plugins/ai-http/.../ChatAnswer.scala:25`, `AnthropicAnswer.scala:31`).
- `relink.sh` no longer calls the removed `pluginTool`; it runs the main class with `--plugins`
  (`scripts/bundle/relink.sh:67`).
- The web filter's year 0: `Year` is `Newtype[Long, Historical]` (`domain-kernel/.../time/Year.scala:11`), so a parse of
  0 is refused. Confirm with one request before treating it as closed.

Items that are local tooling outside the repository (the merge-train script) are left out. Proposed issue texts:

**F1. Scala.js tests: a time limit, so a suite whose constructor throws fails instead of hanging sbt.**
> A Scala.js suite whose constructor throws hangs `web/test` (#807, #813), so sbt never returns, and the queue's job
> sits until its outer timeout. The JS test environment (`HistmersionBuild.scala:102`, `JSDOMNodeJSEnv`) has no time
> limit. Wanted: a per-run limit on the JS test task (a setting, e.g. `histmersion.tests.js-timeout`), after which the
> run fails, naming the suite. Also a canary: a fixture suite that throws in its constructor must fail within the
> limit. Enforcement change (tightening), its own PR. 0.5–1 day.

**F2. Server test fork: a thread dump when a test times out.**
> `LabelRenameMcpSuite`, `InMemoryCurrencyWorkflowSuite` and `InMemoryResearchWorkflowSuite` time out at 30 s now and
> then. The suspicion is a starved server test JVM, but there is no evidence either way. Wanted: when a munit test
> exceeds its timeout in the forked server/db groups, write every thread's stack to the test log (a `ThreadMXBean` dump
> from a munit fixture, or `jcmd Thread.print` by the fork's runner). Then the next flake says where it waited. No
> retry is added. 0.5–1 day.

**F3. Bundle follow-ups from the personal-data bundle fix.**
> Found while fixing bundle export/import of personal data (2026-12-30). Each item needs a check on next first:
> (1) a figure's attribution fields are not carried in a bundle;
> (2) the review ledger's raw document is carried with `task = null`;
> (3) a place override does not re-place the findings it moves;
> (4) personal `target_uid` is not remapped when a merge folds two sources into one;
> (5) the in-memory twin applies an override only to places without geometry, which diverges from PostgreSQL.
> Each fix comes with a round-trip law in the owning domain's exchange suite (export → import → equal; merge fold →
> personal targets follow). 2–3 days.

**F4. Places facet and regional histogram over 100 ms on first use per filter.**
> At live density the first places-facet call per filter takes about 1.4 s, and the first regional histogram about
> 1.9 s cold (perf audit §3.5). Both break the ≤100 ms interactive rule. Proposed: a derived `(citekey, place_id)`
> table maintained with findings, which needs a migration slot, measured on a restored `*_test` copy before and after.
> Also: the web worklog shows only the newest 500 rows and has no "older" control. 3–4 days.

**F5. One broken event catalogue plugin hides the others.**
> `event_catalogues` answers with a problem when any installed plugin's describe fails. Wanted: list every catalogue,
> and mark the failing one broken with its reason, as the plugin listing does for refused plugins. 0.5–1 day.

**F6. M9 engine follow-ups.**
> From the M9 fix lane:
> (1) `CheckedDecisions.sweep` writes the worklog and the events outside the decision's transaction (L1's transactional
> half);
> (2) `SchedulerSnapshots` reads the full listing every pass, so it should read only what changed, or be measured at
> live density;
> (3) the `InMemory` managers twin does not enforce the goal foreign key that PostgreSQL does, so add the check and a
> law to `EngineStoreSuite`;
> (4) the scheduler and steering still see manager kinds whose workflow is not registered.
> Each needs a check on next first. 2–3 days.

**F7. Release kit: native metadata for every migration.**
> At rehearsal 2 (2026-12-30), a relink kit linked from installer jars lacked native metadata for the then-newest
> migrations, so the relinked binary's self-check failed. Wanted: a build check that every `db/migration/V*.sql` in
> the index is listed in the server's reachability metadata as a resource, run in CI's native job. Also a relink of the
> release kit with a plugin, then `--self-check`, in the bundle smoke. Check first whether M11 S2's generated metadata
> already covers this (#111 is related). 1 day.

**F8. Suites that clone a database per test pay the template build in their first test.**
> On a fresh CI runner the first test of each suite that clones a scratch database per test builds the template, and
> that test's timeout absorbs the cost. `PostgresAssetServiceSuite` and `PostgresAsciiAssetServiceSuite` take about
> 125 s each (`m12/oracle-retirement.md` §1). Wanted: build the template once per fork (`TestDatabase.Shared`) before
> the first suite, and measure CI wall time before and after. 1–2 days.

**F9. PostgreSQL: the pool size against `max_connections` is not checked.**
> Master refused a configuration whose connection pool (plus the background jobs' connections) exceeded the bundled
> server's `max_connections`. Next derives `max_connections` in `util/data/cluster/Tuning.scala`, but has no guard
> comparing it with the configured pool. Wanted: the guard at start and in `--self-check`, with a clear message.
> Related to #81's one memory budget. 0.5 day.

**F10. Bundled-cluster smoke check.**
> The bundle smoke (`scripts/bundle/smoke.py`) runs against the shared test database, so it never checks the bundled
> cluster itself. Wanted: a smoke step that starts the bundle with its own `db.url`, checks `pg_ctl status`, and checks
> the log line that says the bundled PostgreSQL is initialised. No-JVM lane. 0.5 day.

Priority, if lanes are short: F7 (a release blocker if real), F3 (data carried wrong), F4 (the interactive rule), F2
and F1 (they make flakes diagnosable and stop hangs), then the rest.
