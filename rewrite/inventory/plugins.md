# Plugins and the SPI

Sources: `modules/server/src/test/resources/contract/plugins.json` (the plugin listing, SPI version 4),
`modules/plugin-api/plugin-api-api.txt` (the pinned SPI surface, `SpiSurfaceSuite`), `modules/plugin-api/plugin-platform.txt`
(the libraries the server provides to plugins), `modules/plugin-api/src/main/scala/com/histmersion/plugin/*.scala`,
build.sbt projects; master `4bbd94b98`.

## Plugins the install ships (33, `plugins.json`)

| plugin | provides |
|---|---|
| - [ ] `1password`, `bitwarden`, `keepassxc` | secret vaults (`plugin-vaults`) |
| - [ ] `ai-anthropic`, `ai-openai`, `ai-local` | AI providers over HTTP (`plugins/ai-http`) |
| - [ ] `ai-claude-code`, `ai-codex`, `ai-opencode` | AI providers over command-line runtimes (host code today, `HostProvided`; G40/SPI-9 and #162 move them to plugins) |
| - [ ] `archive-org` | source-fetcher `archive-org`, source-collection `archive-org` |
| - [ ] `arxiv`, `oa-core`, `oa-landing`, `oa-openalex`, `oa-unpaywall`, `pmc` (`pmc`, `pmc-text`) | source fetchers (`plugins/fetchers`) |
| - [ ] `calibre` | source-collection `calibre` (calibredb, sqlite3 fallback, write-back) |
| - [ ] `events-gvp`, `events-noaa`, `events-wikidata` | event catalogues |
| - [ ] `gazetteer-awmc`, `gazetteer-chronontology`, `gazetteer-cliopatria` | gazetteer sources |
| - [ ] `media-aic`, `media-cleveland`, `media-depicts`, `media-europeana`, `media-loc`, `media-met`, `media-opencontext`, `media-pleiades`, `media-smithsonian`, `media-wikidata` | media collections (europeana and smithsonian need a key; listed without `provides` until configured) |

Test fixtures (never on the server's class path, ADR 0011): `hello` (own reachability metadata reaches the image),
`hello-ai` (scripted AI provider), `hello-lib` + `hello-deps` (a plugin with its own dependency from a fixture repo).

## SPI surface (SPI 4)

The SPI types (`com.histmersion.plugin`): `Plugin`, `Plugin.Context`, `Registry`, `Spi`, `Secret` (+ vault), `EnvVar`,
`Processes`, `LocalFiles`, `Header`, `Access`, `UpstreamQuota`, `Licence`, `LicenceReader`, the plugin's own newtypes
(`Year`, `Period`, `Latitude`, `Longitude`, `Doi`, `WikidataId`, `WorkKey`, `CollectionId`) and per kind:

- [ ] source fetching: `SourceFetcher`, `Fetch` (typed `Miss(absence)` / `Refused(refusal)`, ADR 0119), `FetchedFile`
- [ ] source collections: `SourceCollection`, `CollectionQuery`, `CollectionItem`, `CollectionRecord`,
      `CollectionMetadata`, `CollectionFile`, `CollectionLink`, `CollectionChange`, `CollectionUpdateEntry`,
      `CollectionUpdateOutcome`, `CollectionIssue`, `CollectionFinding`, `CollectionCapability`
- [ ] event catalogues: `EventCatalogue`, `CatalogueQuery`, `CataloguePage`, `CatalogueEvent`
- [ ] gazetteers: `GazetteerSource`, `GazetteerPlace`, `GazetteerName`, `GazetteerRef`, `GazetteerRelation`,
      `GazetteerRights`, `GazetteerOpenSide`
- [ ] media: `MediaCollection`, `MediaItem`, `MediaFound`, `MediaTarget`, `MediaPlace`, `MediaEvent`, `MediaUse`,
      `MediaRendition`, `MediaRights`, `MediaMatchRule`, `MediaCompleted`
- [ ] AI providers: `AiProvider`, `AiHttp`, `AiMessage`, `AiTurn`, `AiTool`, `AiUsage`, `AiStop`, `AiCheck`,
      `AiCapabilities`

`plugin-api-api.txt` (4,643 lines) pins the exact signatures under the SPI version (G99); the new SPI is re-designed
(`../design/plugins.md`), so the acceptance for plugins is behavioural (the testkit suites and the oracles), not this
text.

## Plugin host and tooling

- [ ] discovery through `ServiceLoader` from the image's class path; reserved first-party names
- [ ] typed plugin config under `plugins.<id>.*`, first-party settings mapped from `histmersion.acquire.*`,
      `histmersion.events.<catalogue>.*`, `histmersion.media.*`, `histmersion.agents.providers.<name>.*`
      (`FirstPartySettings`); the legacy `oa-index` mapping (#10) is dropped (owner, 2026-12-23): a block
      naming no installed plugin is reported, not mapped (`design/plugin-ids-at-rest.md` §1, §3.5)
- [ ] secret references (`value:`, `env:`, vault) resolved by vault plugins
- [ ] the fetch chain (order, legal gate, `acquire.allow-unauthorised`, quotas; ADR 0038)
- [ ] the hot component graph rebuilds the plugins a settings change concerns (ADR 0040)
- [ ] `plugin-testkit`: load and run a plugin as the server does, with live/record/replay HTTP; shipped in `maven/`
- [ ] the install's Maven repository (`maven/`: plugin-api, plugin-platform POM, testkit), copied to `~/.m2` by the
      installer (ADR 0008); `histmersion plugin new` templates per kind, checked by `plugin-template-check.sh`
- [ ] `plugin-resolver` (coursier) resolves a user plugin's dependencies against the kit's modules; a newer version of a
      shipped library is refused; plugins never shade
- [ ] relink kit and `bin/histmersion-relink` (ADR 0001), JVM mode, rollback, optional GPG provenance (ADR 0003)
- [ ] `histmersion plugin add|rm|list|status|rebuild|rollback|new|repo|api-jar` (local machine only, §18 of the
      plugin research)
