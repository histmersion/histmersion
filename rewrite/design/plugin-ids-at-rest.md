# Plugin and provider ids at rest

Owner decision, 2026-12-23: the legacy `oa-index` settings mapping is dropped. Plugins are rebuilt, and old settings
are edited by hand. The requirement that comes with it: **data a plugin produced stays meaningful when that plugin is
not loaded.** "Fetched by `oa-xyz`" must still read back and show its id. Nothing may fail to read, or disappear from a
page, because a plugin is absent, disabled or renamed.

This audit covers `next` at `dc2065c47b`, the M9 stack (`m9-s9-snap`) where it adds repositories, and the live
database, read through the read-only `query` tool on 2026-12-23 (SELECT only). It has three parts: the removal list
(§1), every stored id with its type and what happens today (§2), and the change list with its laws (§3–§5).

## 0. One distinction runs through everything

Almost no row stores a **plugin id** (`Plugin.Info.Id`: `oa-unpaywall`, `events-gvp`, `media-wikidata`, `ai-codex`).
Rows store the id of what the plugin **contributed** (`Registry.Id`: fetcher `unpaywall`, catalogue `gvp`, collection
`wikidata`, AI provider `codex`). Some store a **host vocabulary word** derived from that contribution: media's stored
provider (`wikimedia-commons`, from the collection `wikidata`, in `ImportProvider.builtins`), or a gazetteer's
`import_source`. The contribution id is the right identity at rest. It is what the plugin chose, it survives a plugin
rename that keeps its contributions, and the host already reserves the first-party ones per kind
(`Staged.Kind.parse`, `modules/util/plugins/model/.../Staged.scala:46-74`).

The plugin id is the right thing to show *beside* it, when it is known. For first-party contributions it can be
looked up from a static table. For a live generation it comes from `Staged.Contribution.plugin`. For a third-party
plugin that is gone, it is known only where the row recorded it. Today that happens in one place: the `why.data.plugin`
of a plugin-side failure in `acquire_attempts.answers`, e.g. `"plugin": "oabooks"`. §3.2 records it from now on
where it is cheap.

## 1. The legacy `oa-index` mapping: what is left to remove

`next` never carried `LegacyPlugins` (master: `modules/server/.../util/plugins/LegacyPlugins.scala`, 128 lines;
`rewrite/design/plugins.md:454` "not carried"). What remains are references:

| where | what | action |
|---|---|---|
| `modules/util/settings/config/src/main/resources/reference.conf:2249-2250` | comment "(the former oa-index's settings still apply to the four oa-*, with a deprecation warning)" | delete the parenthesis. It is false on `next`, where nothing applies them |
| `scripts/bundle/smoke.sh:89-97` | writes a `legacy.conf` with `oa-index.enabled = false`, expects the four `oa-*` disabled and the line "histmersion.plugins.oa-index is deprecated" | delete the block. Not run on `next` today (neither `next.yml` nor the justfile calls `smoke.sh`), but it fails as soon as M11 wires the smoke run in. If a check is wanted, replace it with §3.5's note: the block is reported as naming no installed plugin |
| `rewrite/inventory/plugins.md:52` | "legacy `oa-index` mapping (#10, to be dropped)" | mark it dropped, citing the owner decision of 2026-12-23 |
| `rewrite/design/plugins.md:454` | "not carried" | add the decision date and point to this document |
| `rewrite/migration.md` (user configuration row, l. 17) | the user file is "read … unchanged" | add a row: a `histmersion.plugins.oa-index { … }` block, `oa-index` in `plugins.order`, and `HISTMERSION_PLUGIN_OA_INDEX_ENABLED` are accepted and ignored. The four successors take only their own blocks. §3.5's self-check names the dead block |
| `docs/research-plugins.md` §16/§25, `docs/research-domain-model*.md` | master's design history | no change. These are master's research documents, not `next`'s reference |

What `next` does today with a legacy block (checked):

- **The user file loads.** `histmersion.plugins` is an open block (`Catalogue.openBlocks`; `Layers.declared`,
  `modules/util/settings/config/.../Layers.scala:243`). An `oa-index { enabled = false }` block is no undeclared key,
  so it does not trigger the start refusal of `migration.md` l. 310 (`LayersSuite`, "an open block's keys … are no
  unknown keys").
- **It is ignored without a word.** `PluginsConfig.block` reads `histmersion.plugins.<id>` only for discovered
  plugins (`modules/util/plugins/config/.../PluginsConfig.scala:29-46`).
- **`oa-index` in `plugins.order` is only a note.** `Lineup.of` adds `PluginSet.Problem.NotInstalled(oa-index)` to
  the notes (`Lineup.scala:20`), and `PluginHost.refusal` maps `NotInstalled` to no entry (`PluginHost.scala:232`).
  Start-up goes on.
- **The legacy variable is not read.** The environment layer reads only declared variables. `PluginsConfig.variables`
  lends variables to defaults resolution only.

The owner's live `~/.config/histmersion/histmersion.conf` has no `oa-index` block, order or variable. It sets
`plugins.oa-core.api-key` and the AI runtime switches directly. Nothing needs editing there for this decision.

Should `oa-index` stay reserved? Master reserved it (`RelinkPlugins.hostIds`); `next` reserves only `order`
(`Lineup.scala:30`). Recommendation: do not reserve it. Instead, the dead-block note of §3.5 tells the owner that a
block names no installed plugin. A future third-party `oa-index` would legitimately own its block.

## 2. Every stored plugin or provider id

Columns are from `V109__schema.sql`…`V116` (`modules/util/database/infra/src/main/resources/db/migration/`). Live
values are counted in the owner's database on 2026-12-23. "Read type" is the type `next`'s repository decodes into.
"Absent plugin" is what happens today when no loaded plugin owns the id.

### 2.1 Acquisition

| stored | live values | read type (next) | rendered | absent plugin today |
|---|---|---|---|---|
| `acquire_attempts.answers[].fetcher` (jsonb) | `archive-org arxiv core landing openalex pmc pmc-text unpaywall`, plus **`doab oapen`** (1 415 each, from the owner's own plugin `oabooks`, not first-party on `next`) | `Attempt.Provider`, open `Newtype[String, Pure]` (`modules/library/model/.../acquisition/Attempt.scala:34`). Decoded by `AttemptRow.Answer` (`.../library/stored/AttemptRow.scala:82`) | REST/MCP `acquire_why` and the worklist (`AcquisitionMarkdown.scala:37`, `Worklist.scala:52`, `AcquireWording.scala:80`) as the plain id | **reads and renders**: the id is carried as text |
| `acquire_attempts.answers[].why.data.plugin` | `oabooks` | `AcquisitionIssue.Value` (open JSON tree, `IssueRow.scala`) | as part of the issue's text | reads and renders |
| `acquire_attempts.source` (the fetcher that found the copy) | `openalex repository core europepmc pmc publisher` | `Attempt.Provider` (open) | as above | reads and renders |
| `acquire_attempts.answers[].said` | the nine host words | **closed** `Attempt.Said`. One unknown word makes `AttemptRow.answers` refuse the row, and `AttemptRow.decoded` then refuses the whole batch of items (`AttemptRow.scala:126-137`) | — | not a plugin id: the SPI's answers are closed, so a plugin cannot add a word. All live values are known. Listed because a single bad row hides every item's attempts (§3.4) |
| `histmersion.acquire.chain` (config, not DB) | live: the eight first-party fetchers, then `oapen,doab` and further ids of the owner's own plugins | `FetchChainConfig.Chain` → `Registry.Id` | the chain's notes | ids no plugin registered land in `FetchOrder.unregistered` (`FetchOrder.scala:19-23`). The run goes on |
| `source_candidates.found_by[]` | `crossref …` 278 614, `openalex …` 10 021, `core …` 32 | `Candidate` index words (host-coded searches, `HttpCandidates.scala:110-131`) | candidate list | not plugin ids. `candidate_watches.index_name` (`openalex europepmc crossref arxiv core`) is read open (`Candidate.Index`, `WatchRow.scala`). An index no code serves answers `Searching.Problem.Unknown` for that watch only |
| `upstream_quota.upstream` | `core` | host constant `CoreQuota.upstream` | quota page | not a plugin id |
| `sources.source` (provenance) | `openalex calibre oa repository europepmc unpaywall pmc ocr archive_org …` | `Source.Provenance`, open (`Source.scala:383`) | source page; `Spot.bookProvenances` (`library/wire/.../search/Spot.scala:63`) classifies four words as books, everything else as not a book | reads and renders, including words written by the owner's own plugins, which are absent on `next` |
| `sources.calibre_id` | 253 sources | `Source.CalibreId` | source page, notes | reads. The Calibre actions refuse without the plugin (`CalibreCover.scala:55`), which is right: it is an action |

### 2.2 Media

| stored | live values | read type | rendered | absent plugin today |
|---|---|---|---|---|
| `assets.provider` | `wikimedia-commons` 3 070, `calibre` 186, `open-context` 34, `cleveland-museum` 24, `europeana` 11, `met-museum` 1 | `Asset.Provider`, open (`media/model/.../assets/Asset.scala:53`). `AssetRow` refuses only an inconsistent owner (`AssetRow.scala:57-61`) | picture pages and credits from the row's own `author/credit/license/license_url/source_url` | **reads and renders**: attribution is stored, not looked up. The facets come from stored data (`MediaRepo.scala:90-99`), so an absent provider keeps its facet |
| `media_checks.provider` | 8 values (`art-institute-chicago` … `wikimedia-commons-depicts`) | `Asset.Provider` (`ImportCheckRow.scala`) | import progress | reads |
| media import listing | — | `RegisteredMedia.providers` lists only registered collections (`server/.../RegisteredMedia.scala:126-134`) | media import page | an absent collection is **not listed**, and its stored checks and pictures have no row there. Not data loss, but the page offers no "not installed" line (§3.3) |
| `jobs.detail.media` | a label ("Europeana images of …") | text | job page | reads |

The stored provider is a host word mapped from the collection id (`ImportProvider.builtins`,
`media/model/.../imports/ImportProvider.scala:80-90`; `pleiades` checks as `pleiades` and stores pictures as
`wikimedia-commons`). A third-party collection stores its own id (`ImportProvider.of`, l. 64-68).

### 2.3 Catalogue

| stored | live values | read type | rendered | absent plugin today |
|---|---|---|---|---|
| `events.catalogue` | `gvp` 2 604, `wikidata` 1 391, `noaa` 202 | `Event.Catalogue`, open (`catalogue/model/.../events/Event.scala:139`) | event page, map, link checks | reads. Nothing filters events by registered catalogues (`PostgresEventRepository.scala:713-716`, `PostgresEventLinkRepository.scala:160`) |
| `event_catalogue.provider` (+ `record` jsonb) | `gvp noaa wikidata` | `Event.Catalogue`. Title, licence and citation are looked up from the registered catalogues and **fall back to the bare id with empty licence and citation** (`PostgresEventRepository.scala:470-495`; InMemory twin `EventImportService.scala:454-468`) | event page's catalogue references | reads. When the plugin is gone, its **licence and citation disappear from the page** (§3.3) |
| `event_import_parts.provider` | `gvp noaa wikidata` | `Event.Catalogue` | import state | reads |
| `jobs.result` of `events-import` | carries `provider`, `licence`, `citation` | `api.jobs.EventReports.Provider`, open | job page | reads and renders, self-contained |
| re-derive (`events-rederive`) | — | `catalogues.registered(provider)` → `None` | — | an absent catalogue's records are re-derived from what is stored, without a floor (`EventJobs.scala:312-339`). Right |
| catalogue listing | — | `EventService.catalogues` = registered only (`EventService.scala:443`, `902`) | catalogues page | an absent catalogue with stored records is **not listed** (§3.3) |
| `corrections.upstream` | no rows | text | corrections page | reads |
| `places.import_source`, `place_names.import_source`, `place_links.import_source` | `wikidata geonames tgn ''`, plus `media:wikidata` (links) | text keys (`PostgresGazetteerRepository.scala`) | place page, imports | reads. A gazetteer plugin's contribution id is the key (`RegisteredGazetteers.scala:34,71`). Rows stay when the plugin is gone, and only an import of that key sweeps them |
| `gazetteer_sources.kind` | `geonames tgn wikidata` | **closed** `Gazetteer.Kind` behind a DB `CHECK`. An unknown kind reads as **`Lpf`, silently** (`PostgresGazetteerRepository.scala:112`) | gazetteer page | not a plugin id: the CHECK admits four words, and plugin gazetteers are not recorded here. The silent fallback is the §3.4 pattern |
| `places.source` | attribution sentences | text | place page | reads |

### 2.4 Automation and AI

| stored | live values | read type | rendered | absent plugin today |
|---|---|---|---|---|
| `agent_role_chains.models[]` | `codex:gpt-6-luna`, `claude-code:haiku`, … | `ModelRef.Wire` → `ModelRef(provider, model)`, both open (`automation/model/.../models/ModelRef.scala`) | models page, picks | reads. A model whose provider is not registered stands `Unready`/`Unavailable` (`ModelPicker.scala:37-53`, `Problem.Unpicked`), and the chain passes over it |
| `agent_steps.model`, `.actual_model` | `codex:gpt-6-luna` … (`actual_model` also `claude-opus-5 + claude-opus-5-5`) | `ModelRef.Wire` (`SpendRow`; M9 `agents/stored/AttemptRow.scala`, `SummaryRow.scala`) | spend, run pages | reads. The wire is never parsed for spend |
| `jobs.model`, `jobs.params.modelFor[].model` | NULL / `claude-code:sonnet` … | M9 `PostgresRunJobRepository`: wire text | run page | reads |
| `plan_pools.pool`, `plan_quota_readings` | `claude-plan`, `chatgpt-plan` | **closed** `PlanPool`, tied to runtime ids `claude-code`/`codex`/`opencode` (`PlanPool.scala:24-31`) | quota page | a pool row is read only for a known pool, and an absent runtime means a missing login (`migration.md` l. 379). Unknown `source`/`mode`/`trigger` words read as a default **silently** (`PostgresPlanPoolRepository.scala:152-169`, §3.4) |
| `*.creator` jsonb (`agent.provider`, `agent.model`, `plugin`) | provider `codex`; `plugin` = `library`/`research`/`engine` (the contributing domain, not a plugin jar) | `Creator.Provider`, `Creator.Plugin`: **refined** `Match["[a-z][a-z0-9_-]*"]`, checked on read by `NewtypeJson.value` (`boundary-json/.../NewtypeJson.scala:16`). `StoredCreator.read` returns `None` on a refusal (`StoredCreator.scala:99-101`) | "by" lines | reads every live value. The AI registry admits ids matching `[a-z0-9][a-z0-9-]*` (`Staged.scala:70`), so an AI provider called `1min` registers but cannot be recorded as a creator: the header parse refuses it (`RequestedCreator.scala:147`). §3.4 aligns the two rules |
| `agent_managers.config`, `agent_state`, `approvals.proposal`, `manager_events.text` | no structural plugin ids (prose mentions only) | — | — | nothing to do |
| secret references | config only (`keepassxc:…`) | `PluginSet.Reference.Vault` | self-check | an absent vault leaves the asking plugin `Failed(NoVault)`. A note, not a start failure |

### 2.5 Bundles and backups

A backup is a `pg_dump`: every column above survives as stored. A `.hmx` bundle carries `assets.provider`,
`events.catalogue` and `event_catalogue` records as open text (`PostgresCatalogueAuxiliary.scala:56-73,176-185`;
`PostgresMediaExchange`). Import validates no id against the registry. Nothing to change. §3.6 adds one law per
carried kind.

### 2.6 Verdict

**No stored plugin or contribution id is read into a closed type today.** Every one is an open newtype, so no row
becomes unreadable because a plugin is absent or renamed. The live data already contains the case:
`doab`/`oapen` (`oabooks`) and some provenance words belong to the owner's own plugins, which `next` does not ship.

What falls short of the requirement:

1. **Pages that list only what is registered.** The event catalogues list, the media import list and the plugins
   report drop stored-but-absent ids. The data is reachable per row but has no line, and so no "not installed"
   marker.
2. **Metadata looked up live.** An event's catalogue reference loses its title, licence and citation when the
   plugin is absent.
3. **The plugin id is not recorded.** Only the contribution id is stored, so "fetched via plugin X" is reconstructible
   for first-party ids and lost for a gone third-party plugin, except in failure details.
4. **Silent fallbacks on closed host vocabularies** (gazetteer kind → `Lpf`, plan reading source/mode/trigger → a
   default). These are not plugin ids, but they are the same failure shape in reverse: a misread is shown as a fact.
5. **Batch refusal**: one unreadable `acquire_attempts` row refuses every item's attempts in the batch.

## 3. Change list

### 3.1 One kernel concept: a contribution reference

In `util.plugins` (model part):

```
final case class ContributionRef(kind: ContributionRef.Kind, id: Registry.Id)
enum ContributionRef.Kind: Fetcher, Collection, Catalogue, Gazetteer, Refiner, Media, Ai, Vault
enum ContributionRef.Standing: Installed(plugin: Plugin.Info.Id, version), Known(plugin: Plugin.Info.Id), NotInstalled
```

`ContributionDirectory.of(set: PluginSet, known: KnownContributions): ContributionRef => Standing` is a pure function.
It answers `Installed` from the live generation's `Staged.Contribution.plugin`. Otherwise it answers `Known` from a
static host table of first-party contributions: the same lists as `Staged.Kind.parse`'s reserved sets, extended with
fetchers `archive-org unpaywall core openalex landing pmc pmc-text arxiv` → their plugins. Otherwise `NotInstalled`.
The table is one source: `Staged.Kind.parse` reads its reserved sets from it, so the two cannot drift. Fetchers gain
the reservation they lack today (`Kind.Other` reserves nothing, `Staged.scala:68`): a third-party plugin cannot take
`unpaywall` while `oa-unpaywall` is switched off and make 14 000 stored answers ambiguous.

Surfaces render a stored id as `id` + standing: `unpaywall (oa-unpaywall)`, `doab (not installed)`. The wire records
that show ids gain an optional `standing` field. Markdown, CLI and web render it from that field. No surface hides a
row because of its standing.

### 3.2 Record the plugin id where it is cheap (new rows only)

- `acquire_attempts.answers[]` gains `"plugin"` (JSON: no migration). `AttemptRow.Answer.plugin: Option[Plugin]`,
  `None` on old rows, which then fall back to §3.1. The fetcher that found the copy is not among the answers
  (`FetchOutcome.Found(by, file, before)` keeps only the misses before it), so its plugin goes in a nullable
  `acquire_attempts.source_plugin text` column. This is the next forward migration, rehearsed on a restored copy
  (`persistence.md` §1). It has no backfill, and its `CHECK` is `source_plugin IS NULL OR source IS NOT NULL`.
- `jobs.result` of `events-import` and `media-import` gains `plugin` beside `provider`. The report already carries
  its licence and citation.
- No new column on `assets`, `events` or `event_catalogue`. Their stored word is a host or contribution id with
  self-contained attribution (`assets`) or a record (`event_catalogue.record`). §3.3 stops the lookup from erasing
  what the page showed.

### 3.3 Pages: list stored ids, mark the absent ones

| page / operation | change |
|---|---|
| event catalogues list (`EventsControllers.catalogues`, `EventService.catalogues`) | union of registered catalogues and distinct stored `event_catalogue.provider` / `event_import_parts.provider`. An absent one shows its id, record count and `NotInstalled`, without import or re-import actions. Re-derive stays offered (it needs no plugin) |
| event catalogue reference (`catalogueRefsOf`, `EventImportService.upserted`) | when no catalogue is registered, take title/licence/citation from the latest `events-import` report for that provider (§3.2 / existing `licence`, `citation` fields). Otherwise show the id with "licence unknown: plugin not installed", never an empty licence |
| media import list (`RegisteredMedia.providers`) | add stored providers from `media_checks` and `assets` with no registered collection, as `NotInstalled` lines with their counts and no import action. Pictures stay in every gallery, facet and map |
| acquisition (`acquire_why`, worklist, chain notes) | each answer's fetcher with its standing. `FetchOrder.unregistered` ids shown as "in the chain, not installed" on the acquisition settings page |
| models page, doctor | a chained model whose provider is not registered: "provider `X` not installed" (from `ModelPicker`'s `Unpicked`), kept in the chain as written |
| plugins report (`PluginsReport`) | a third section, "named but not installed": ids from `plugins.order`, `acquire.chain`, the chains' providers, and settings blocks with no discovered plugin (§3.5) |

### 3.4 Make the remaining reads total

- `AttemptRow.decoded`: refuse per item, not per batch. An unreadable row becomes an `Attempt` with an `Unreadable`
  outcome naming the column, so the other items keep their history. Same rule for any `decoded` that folds rows of
  several owners.
- `PostgresGazetteerRepository` l. 112 and `PostgresPlanPoolRepository.sourceOf/modeOf/triggerOf`: an unknown word is
  a `DatabaseProblem.Unreadable` for that row (or an explicit `Unknown(word)` case shown as such), never a default.
- `Creator.NameRule` vs registry ids: give `Creator.Provider` the registry's rule `[a-z0-9][a-z0-9-]*`, or make the AI
  registry refuse what a creator cannot record. Recommendation: the former. A stored creator naming a provider must
  never be refused on read for a rule a later version tightened, so the read side takes the widest rule that ever
  wrote.

### 3.5 Settings that name an absent plugin

`--self-check`, `POST /api/config/reload` and the settings page report, as a note and never a failure, every
`histmersion.plugins.<id>` block whose id no discovered plugin has: "settings for `oa-index`, which no installed plugin
has: ignored." Today these blocks are silent (§1). This is the owner's tool for the hand edit the decision calls for.
`PluginsConfig` exposes the block ids (`root.getConfig("histmersion.plugins").root.keySet - "order"`), and
`PluginHost` adds `PluginSet.Problem.UnclaimedSettings(id)` (Outcome.Usage) to `notes`.

### 3.6 Where the work goes

One slice, in the plugin host's owner lane (util.plugins with the surfaces it names), after M9's stack lands. It
touches `AttemptRow` (M4 area), `EventsControllers`/`PostgresEventRepository` (M6), `RegisteredMedia` (M7) and
`ModelPicker` (M9). Its one migration is §3.2's nullable column. It is a functional requirement, so it is cut-over relevant; the owner's
side-by-side check (`roadmap.md` "What parity means") should include `acquire_why` on a `doab` item.

## 4. Laws to add (one per stored kind)

Each law seeds a row naming a contribution id that no plugin registers, `zq-gone`, in the style of `LineupSuite`. Each
runs on the Postgres store and on the InMemory twin, through the existing contract suites. Each asserts that the row
reads back equal and renders, and, where §3.3 applies, that the page lists it as not installed.

| kind | suite (existing, extend) | law |
|---|---|---|
| acquisition answer + fetched source | `PostgresAttemptServiceSuite`, `InMemoryAttemptServiceSuite` | an attempt with `answers[].fetcher = zq-gone`, `source = zq-gone`, no `plugin` key and no `source_plugin`, reads back, and `AcquisitionMarkdown` renders `zq-gone (not installed)`. A batch with one unreadable row still answers the other items (§3.4) |
| fetch chain | `FetchOrderSuite` | already holds `unregistered`. Add: the acquisition settings page lists it |
| picture | `AssetRowSuite`, `PostgresMediaStoreSuite`, `InMemoryMediaStoreSuite` | an asset with `provider = zq-gone` reads, keeps its credit and licence, and appears in its facet |
| media check / import list | `PostgresRegisteredMediaSuite`, `InMemoryRegisteredMediaSuite` | stored checks for `zq-gone` give a `NotInstalled` line with its count and no import action |
| event + catalogue reference | `PostgresEventImportServiceSuite`, `InMemoryEventImportServiceSuite`, `RegisteredCataloguesSuite` | an event with `catalogue = zq-gone` and a record reads. Its reference keeps the licence and citation of the last import report. The catalogues list shows `zq-gone` as not installed. Re-derive leaves the record's dating unchanged |
| gazetteer rows | `PostgresGazetteerServiceSuite`, `InMemoryGazetteerServiceSuite` | places, names and links with `import_source = zq-gone` read and survive an import of another key. An unknown `gazetteer_sources.kind` is unreadable, not `Lpf` |
| model chain + steps | `PostgresModelSettingsSuite`, `InMemoryModelSettingsSuite`, `PostgresSpendHistorySuite` | a chain `zq-gone:m` reads back as written, stands "provider not installed", and is passed over. A step with `model = zq-gone:m` counts in spend |
| creator | `StoredCreatorSuite` | a creator with `agent.provider = 1min` (a valid AI registry id) round-trips (§3.4) |
| settings block | `PluginsConfigSuite`, plugin host suite | `histmersion.plugins.oa-index.enabled = false` loads, registers the four `oa-*` as their own blocks say, and yields exactly one `UnclaimedSettings(oa-index)` note |
| bundle | `CarriedCatalogueContractSuite`, media's carried suite | a bundle carrying `zq-gone` pictures and catalogue records exports and imports unchanged |
| reservation | `LineupSuite` / a `Staged` suite | a third-party plugin registering fetcher `unpaywall` is refused (`Invalid(id)`), and the reserved sets equal the `KnownContributions` table |

## 5. Not changed, on purpose

- Contribution ids stay the stored identity. Rows keep the ids they hold, with no backfill of plugin ids into 14 000
  JSON answers: §3.1's table answers the first-party ones at read time.
- An action that needs the plugin (import, refresh, Calibre push, a model call) keeps refusing with
  `NotInstalled`/`Unavailable`. The requirement is about data at rest, not about running absent code.
- Host vocabularies that are not plugin ids (`Said`, candidate indexes, `CoreQuota`, `PlanPool`) stay closed where the
  SPI or the host fixes them. They only lose their silent fallbacks (§3.4).
