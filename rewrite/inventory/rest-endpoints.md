# REST endpoints (237 paths, 283 operations)

Source: `modules/server/src/test/resources/contract/openapi.json` (`ContractSnapshotSuite`), master `4bbd94b98`.
Order is the snapshot's (`Api.all`), which is also route-matching order. Grouped here by the feature the design
(`../design/modules.md`) assigns it to; the group is the plan's, the paths and methods are the snapshot's.

Besides these, the server serves routes the OpenAPI document does not list: `/mcp` (the MCP endpoint, Chimp) and
`/mcp/agent` (the agent MCP endpoint behind the run-token gate, ADR 0037), `/` and `/web/*` (the Scala.js bundle,
`style.css`, `theme.js`, `boot.js`, base-map styles, vendored fonts and MapLibre), and the server-rendered pages
`/source/{citekey}` and `/article/{slug}` (ADR 0016) with `/article/index`. They are in `web.md`.

## server.instance (version, health, config, maintenance)

- [ ] `/api/version` GET
- [ ] `/api/health` GET
- [ ] `/api/about` GET
- [ ] `/api/config` GET
- [ ] `/api/config/reload` POST
- [ ] `/api/settings` GET POST
- [ ] `/api/server/restart` POST
- [ ] `/api/init` POST
- [ ] `/api/seed` POST
- [ ] `/api/reindex` POST
- [ ] `/api/instance` GET PUT
- [ ] `/api/ui/counters` GET
- [ ] `/api/ui/seen/{board}` POST
- [ ] `/api/resolve/{id}` GET
- [ ] `/api/log` GET
- [ ] `/api/problems/{id}` GET
- [ ] `/api/activity` GET

## library.sources, findings, citations, labels, search

- [ ] `/api/search` GET
- [ ] `/api/sources` GET
- [ ] `/api/facets` GET
- [ ] `/api/sources/{citekey}` GET PUT PATCH
- [ ] `/api/sources/{citekey}/articles` GET
- [ ] `/api/sources/{citekey}/view` GET
- [ ] `/api/sources/{citekey}/passages` GET
- [ ] `/api/sources/{citekey}/lint` GET
- [ ] `/api/sources/{citekey}/lint/fix` POST
- [ ] `/api/sources/{citekey}/rename` POST
- [ ] `/api/sources/{citekey}/delete` POST
- [ ] `/api/sources/{citekey}/export` GET
- [ ] `/api/sources/import` POST
- [ ] `/api/source-aliases` GET
- [ ] `/api/citekeys` GET
- [ ] `/api/edges/resolve` POST
- [ ] `/api/findings` GET
- [ ] `/api/findings/page` GET
- [ ] `/api/aggregate` GET
- [ ] `/api/neighbors/{citekey}` GET
- [ ] `/api/graph/{citekey}` GET
- [ ] `/api/contradictions` GET
- [ ] `/api/query` POST
- [ ] `/api/schema/tables` GET

## library.ingest

- [ ] `/api/ingest` POST
- [ ] `/api/sources/{citekey}/reocr` POST
- [ ] `/api/sources/{citekey}/original` GET
- [ ] `/api/jobs` GET
- [ ] `/api/jobs/{id}` GET
- [ ] `/api/jobs/{id}/{action}` POST

## library.acquisition and library.collections

- [ ] `/api/acquire/discover` GET
- [ ] `/api/acquire/meta` GET
- [ ] `/api/acquire/wikirefs` GET
- [ ] `/api/acquire/refs` POST
- [ ] `/api/acquire/assess` POST
- [ ] `/api/acquire/retractions` GET POST
- [ ] `/api/acquire/followups` POST
- [ ] `/api/acquire/ingest` POST
- [ ] `/api/acquire/archive/search` GET
- [ ] `/api/acquire/archive/info` GET
- [ ] `/api/acquire/archive/import` POST
- [ ] `/api/acquire/calibre/gaps` GET
- [ ] `/api/acquire/calibre/pushed` POST
- [ ] `/api/acquire/calibre/meta` GET
- [ ] `/api/acquire/candidates` GET
- [ ] `/api/acquire/candidates/sweep` POST
- [ ] `/api/acquire/candidates/mark` POST
- [ ] `/api/collections` GET
- [ ] `/api/collections/{name}` GET
- [ ] `/api/collections/{name}/search` GET
- [ ] `/api/collections/{name}/import` POST
- [ ] `/api/collections/{name}/link` POST
- [ ] `/api/collections/{name}/push` POST
- [ ] `/api/collections/{name}/update` POST
- [ ] `/api/collections/{name}/update-all` POST
- [ ] `/api/collections/{name}/set` POST
- [ ] `/api/collections/{name}/audit` GET
- [ ] `/api/collections/{name}/gaps` GET
- [ ] `/api/collections/{name}/sync` POST
- [ ] `/api/research/state` GET
- [ ] `/api/research/state/acquisitions/{id}` GET

## research.articles

- [ ] `/api/articles` GET
- [ ] `/api/article-slugs` GET
- [ ] `/api/articles/import` POST
- [ ] `/api/articles/{slug}` GET PUT DELETE PATCH
- [ ] `/api/articles/{slug}/rename` POST
- [ ] `/api/articles/{slug}/export` GET
- [ ] `/api/articles/{slug}/versions` GET
- [ ] `/api/articles/{slug}/versions/{versionId}` GET
- [ ] `/api/articles/{slug}/lint` GET
- [ ] `/api/articles/{slug}/lint/fix` POST
- [ ] `/api/articles/{slug}/check` POST
- [ ] `/api/articles/{slug}/coverage` GET
- [ ] `/api/articles/{slug}/review` GET

## catalogue.places

- [ ] `/api/places` GET POST
- [ ] `/api/places/geo` GET
- [ ] `/api/places/names` GET
- [ ] `/api/places/overrides` GET
- [ ] `/api/places/sources` GET
- [ ] `/api/places/{id}` GET
- [ ] `/api/places/{id}/children` GET
- [ ] `/api/places/{id}/tree` GET
- [ ] `/api/places/{id}/footprints` GET
- [ ] `/api/places/{id}/links` GET
- [ ] `/api/places/{id}/names` POST
- [ ] `/api/places/{id}/names/remove` POST
- [ ] `/api/places/{id}/override` POST
- [ ] `/api/places/{id}/merge` POST
- [ ] `/api/places/{id}/remove` POST
- [ ] `/api/places/{id}/rename` POST
- [ ] `/api/places/import` POST
- [ ] `/api/places/rebuild` POST
- [ ] `/api/places/fetch` POST
- [ ] `/api/places/load` POST
- [ ] `/api/places/build-hierarchy` POST
- [ ] `/api/site-types/refine` POST

## catalogue.periods

- [ ] `/api/periods` GET
- [ ] `/api/periods/{id}` GET
- [ ] `/api/periods/seed` POST
- [ ] `/api/periods/import` POST
- [ ] `/api/periods/fetch` POST

## catalogue.events and catalogue.evidence

- [ ] `/api/events` GET
- [ ] `/api/events/geo` GET
- [ ] `/api/events/{id}` GET PUT DELETE PATCH
- [ ] `/api/events/{id}/rename` POST
- [ ] `/api/events/{id}/links` GET POST
- [ ] `/api/events/import` POST
- [ ] `/api/events/rederive` POST
- [ ] `/api/events/corrections` GET
- [ ] `/api/events/catalogues` GET
- [ ] `/api/events/leads` GET
- [ ] `/api/events/candidates` POST
- [ ] `/api/attestations` GET POST
- [ ] `/api/attestations/{id}` GET DELETE PATCH

## catalogue.maptiles and util.basemap

- [ ] `/api/tiles/{layer}/{z}/{x}/{y}` GET
- [ ] `/api/basemap` GET DELETE
- [ ] `/api/basemap/fetch` POST
- [ ] `/api/basemap/{layer}/{z}/{x}/{y}` GET

## media

- [ ] `/api/sources/{citekey}/assets` GET POST
- [ ] `/api/sources/{citekey}/assets/{name}/detail` GET
- [ ] `/api/sources/{citekey}/assets/{name}` PATCH
- [ ] `/source/{citekey}/assets/{name}` GET
- [ ] `/api/media-geo` GET
- [ ] `/api/asset-links` GET POST
- [ ] `/api/asset-links/{id}` DELETE
- [ ] `/api/media` GET
- [ ] `/api/media/{uid}` GET
- [ ] `/api/media/facets` GET
- [ ] `/api/media/providers` GET
- [ ] `/api/media/import` POST
- [ ] `/api/media/import/job` POST
- [ ] `/api/media/covers` POST
- [ ] `/api/media/covers/job` POST
- [ ] `/api/media/sources/{citekey}/cover` PUT
- [ ] `/api/media/fill-licences` POST
- [ ] `/media/{uid}/thumb` GET
- [ ] `/media/{uid}/file` GET
- [ ] `/iiif/{citekey}/{name}/info.json` GET
- [ ] `/iiif/{citekey}/{name}/{region}/{size}/{rotation}/{filename}` GET

## util.data (backup, bundle, merge, lint, maintenance)

- [ ] `/api/backup` POST
- [ ] `/api/backup/status` GET
- [ ] `/api/backups` GET
- [ ] `/api/backups/{file}` GET
- [ ] `/api/restore` POST
- [ ] `/api/maintenance/vacuum` POST
- [ ] `/api/bundle` GET
- [ ] `/api/bundle/verify` POST
- [ ] `/api/bundle/import` POST
- [ ] `/api/bundle/upload` POST
- [x] `/api/merge/plan` POST — M8 S7
- [ ] `/api/merge/import` POST
- [ ] `/api/merge/apply` POST
- [ ] `/api/merge/apply/{job}` GET
- [x] `/api/merge/sessions/{bundle}` GET PUT — M8 S7, revision-checked writes
- [x] `/api/merge/resolutions` POST — M8 S7
- [x] `/api/merges` GET — M8 S7
- [x] `/api/merges/ledger` GET — M8 S7
- [x] `/api/merges/{id}` GET — M8 S7
- [ ] `/api/lint` GET
- [ ] `/api/lint/fix` POST
- [ ] `/api/lint/markdown` POST

## automation.goals and automation.worklists

- [ ] `/api/goals` GET
- [ ] `/api/goals/{slug}` GET PUT DELETE PATCH
- [ ] `/api/goals/{slug}/rename` POST
- [ ] `/api/goals/{slug}/view` GET
- [ ] `/api/goals/{slug}/links` POST DELETE
- [ ] `/api/goals/{slug}/schedules/{kind}` PUT DELETE
- [ ] `/api/goals/areas` POST
- [ ] `/api/export/goals` GET
- [ ] `/api/queue/{list}` GET POST
- [ ] `/api/queue/{list}/export` GET
- [ ] `/api/queue/{list}/import` POST
- [ ] `/api/queue/items/{id}` DELETE PATCH
- [ ] `/api/queue/acquire/recheck` POST

## automation.agents, approvals, managers, scheduler, autopilot

- [ ] `/api/agent-state` GET
- [ ] `/api/agent-state/{key}` GET PUT DELETE
- [ ] `/api/agents/generate` POST
- [ ] `/api/agents/quota` GET
- [ ] `/api/agents/quota/fallthrough/{role}` PUT
- [ ] `/api/agents/quota/refresh` POST
- [ ] `/api/agents/quota/claude` POST
- [ ] `/api/agents/quota/{pool}` PUT
- [ ] `/api/agents/models` GET
- [ ] `/api/agents/models/{role}` PUT DELETE
- [ ] `/api/agents/allowances` PUT DELETE
- [ ] `/api/agents/doctor` GET
- [ ] `/api/agents/probe` POST
- [ ] `/api/agents/runs` GET POST
- [ ] `/api/agents/runs/{id}` GET
- [ ] `/api/agents/runs/{id}/{action}` POST
- [ ] `/api/agents/compare` GET
- [ ] `/api/agents/approvals` GET
- [ ] `/api/agents/approvals/{id}/{decision}` POST
- [ ] `/api/agents/approvals/digest` GET
- [ ] `/api/agents/approvals/decide` POST
- [ ] `/api/agents/schedules` GET
- [ ] `/api/agents/managers` GET POST
- [ ] `/api/agents/managers/{id}` GET PUT DELETE
- [ ] `/api/agents/managers/{id}/items` GET POST
- [ ] `/api/agents/managers/{id}/items/{item}` PATCH
- [ ] `/api/agents/managers/{id}/hints` GET POST
- [ ] `/api/agents/managers/{id}/hints/{hint}` DELETE
- [ ] `/api/agents/managers/{id}/events` GET
- [ ] `/api/agents/managers/{id}/{action}` POST
- [ ] `/api/agents/enqueue` POST
- [ ] `/api/agents/autopilot` GET POST
- [ ] `/api/agents/autopilot/mode` POST
- [ ] `/api/agents/autopilot/repair-acquire` POST
- [ ] `/api/agents/autopilot/focus` GET POST
- [ ] `/api/agents/autopilot/drain` POST
- [ ] `/api/agents/scheduler` GET POST
- [ ] `/api/agents/scheduler/why/{item}` GET
- [ ] `/api/agents/stalls` GET

## personal

- [ ] `/api/bookmarks` GET POST
- [ ] `/api/bookmarks/{id}` DELETE PATCH
- [ ] `/api/notes` GET POST
- [ ] `/api/notes/{id}` GET DELETE PATCH
- [ ] `/api/reading` GET PUT
- [ ] `/api/reading/opened` POST
- [ ] `/api/reading/unread` GET
