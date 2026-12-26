# M11 S9: documentation accounting

Compared with `origin/master` at `f232071fa7`, starting from `m11-plan` at `8e3daf63a7`.
All 50 textual user-guide files (49 Markdown pages and `llms.txt`) remain accounted for below.
No page is deleted. This is a prose/source audit, not a frozen-answer replay or UI acceptance.
Existing next additions in references and the M6–M8 guides are preserved.

## User-guide pages

Paths below are relative to `docs/user-guide/`. “Retained” means the section's research behavior
remains part of next's specification and its prose stays. It does not claim pending M9 integration,
M10 layouts or M11 packaging have passed. Those dependencies are named explicitly. User-facing
commands are ultimately checked against S8's generated catalogues; generated blocks are untouched.

| file | sections and disposition on next | source / remaining evidence |
|---|---|---|
| `index.md` | retain library introduction, tour and responsible-use warning; add preview and historical-picture notice | M3/M5/M6/M7 behavior; M10 replaces tour |
| `responsible-use.md` | retain legal acquisition, model fallibility, source checking, absence warning and publishing limits | rewrite principle 1; acquisition host licence checks |
| `legal.md` | retain AGPL, content ownership, restricted sources and sharing cautions | LICENSE/NOTICE; M8 export carries content |
| `getting-started/what-is-histmersion.md` | retain problem, concepts, source flow, audience and limits | library/research/catalogue model and wire parts |
| `getting-started/install.md` | port paths, explicit DB URL, running-server checks and removal distinction; retire master source-install/relink recipes, sizes and timing claims | M1 settings; S1 stage only; S3–S7 release commands pending |
| `getting-started/first-steps.md` | retain source/read/enrichment/search tour; replace absent config-path command; add release and legal-use notice | LibraryOperations/SearchOperations/SettingsOperations; M10 setup/captures pending |
| `getting-started/ai-optional.md` | retain no-model research and optional agent workflow; mark built-in matrix/defaults as pending integration | M9; no account or model required for docs |
| `getting-started/glossary.md` | retain source, finding, citekey, article, period and other research terms | domain/wire vocabulary; historical years have no zero |
| `exploring/web-ui.md` | retain filters/library/map/timeline/results/windows, editing, phone/tablet navigation specification | M10 acceptance/captures pending; not screenshot proof |
| `exploring/searching.md` | retain words, filters, facets, time/region counts, geo findings, read-only SQL and assistant workflow | SearchOperations/QueryOperations; M3 |
| `exploring/reading-sources.md` | retain source parts, passages, figures, OCR correction and original-page checking | LibraryOperations/IngestOperations; M3/M7 |
| `exploring/bookmarks-and-notes.md` | retain bookmarks, saved views, notes/map notes, read marks, library, menus, locks, start view, personal periods and result width | PersonalOperations; M10 UI details pending |
| `exploring/places-and-periods.md` | retain gazetteer ids/corrections, periods, layers and finding placement | PlacesOperations/PeriodsOperations/GazetteerOperations; M6 |
| `exploring/events.md` | retain viewing, providers, catalogue-vs-attested distinction and corrections, including existing next additions | EventsOperations/EventCataloguesOperations/EvidenceOperations; M6 |
| `exploring/media.md` | retain viewing/licence/reuse rules and existing next figure/IIIF additions | media wire catalogues; M7 |
| `exploring/citations-and-statuses.md` | retain edge kinds, statuses and checking whether a source stands | LibraryOperations and acquisition rechecks; M3/M4 |
| `exploring/who-created-what.md` | retain reading creators, creator kinds, named writes and moving provenance | creator wire/model; M8 cross-reading; M9 run attribution pending |
| `exploring/settings.md` | retain file preservation/locks, environment precedence and settings UI; port command examples, remove offline/unset fallback, require DB URL | SettingsOperations/LayeredSettings/UserSettings; M10 setup pending |
| `articles/index.md` | retain kinds, reading, coverage/Method, other page content and origins | ArticleOperations and M5 article views |
| `articles/writing-by-hand.md` | retain scope, note, filter/reasons, later edits and writing rules | M5 typed article inputs and coverage |
| `articles/goals.md` | retain saved goals/links; label planning and schedules pending | GoalOperations; M9 final runtime |
| `articles/compile-and-review.md` | retain compile/review panel, status, other pipelines, run control and own-assistant workflows; add integration notice | M9 integration; M10 run views |
| `articles/approvals.md` | retain proposal/decision/filter/automatic-mode specification; add manual/integration notice | M9 approval effects and automatic decisions pending |
| `articles/autopilot.md` | retain four manager kinds, steering, scheduler, article/goal limits, digest, stalls, drain and budgets; label whole runtime pending | M9 final managers/autopilot; no live control run |
| `ai-assistant.md` | port HTTP connection, permissions, source discipline and CLI credentials; remove fixed 73-tool/19-skill claims and master generation/install instructions | MCP projection, Shell/UserSettings; generated role/tool/skill distribution awaits M9/S8 |
| `how-to/access.md` | retain local/tailnet/proxy/public setups, refusal checks, browser origin protection and key delivery | M1 network/auth policy; cli token precedence checked in UserSettings |
| `how-to/credentials.md` | retain secret references, vaults, key locations and provider logins; replace absent just service commands; distinguish pending installer preservation | vault plugins/M4; S5 service preservation and M9 provider checks pending |
| `how-to/open-access-papers.md` | retain discovery/ingest, legal services, CORE budget, no-copy acquire queue, rechecks, archive and local files | M4 acquisition/discovery/recheck wire catalogues |
| `how-to/books-and-calibre.md` | retain library path, owned-book import, completeness, details sync and covers | plugins-calibre, CollectionCommands and M7 covers |
| `how-to/open-data.md` | retain shipped/requested/extracted places, size estimates, periods/events/pictures/base maps; preserve existing next additions | M6/M7 catalogues; old timings are historical estimates, not next measurements |
| `how-to/base-maps.md` | retain required layers, pause/cancel, page downloads, options, fonts/credits/GPU behavior and existing next download notes | util-basemap operations; M6; M10 UI acceptance pending |
| `how-to/offline.md` | retain local-vs-network boundary, one-time map downloads and offered-map settings | M6 cached/local map operations; M9 external provider integration pending |
| `how-to/ai-providers.md` | retain roles/chains, provider choices, prices, budgets, allowances, plan pools and concurrency; label matrix/defaults pending | M9 S4/S5/S15; no provider account touched |
| `how-to/backup-and-bundles.md` | retain readable export, backup/restore, maintenance, endpoints, pg_dump requirements and portable bundles; preserve all landed next merge-session additions | M8 acceptance and data wire catalogues |
| `plugins/installing.md` | port enabled/reload/report flow and grants/trust; retire absent master add/status/rebuild/rollback/repo CLI instructions | PluginsOperations, Plugin.Context; S3/S4/S5 packaging pending |
| `plugins/developing.md` | port SPI package, signature, resources/grants, fixtures, testkit callback and native/platform guidance | plugin-api/Plugin.scala, hello fixture, PluginHarness.run; S4 external templates pending |
| `reference/cli.md` | keep existing next corrections and generated marker bytes; add pending-generation notice | S8 registry generator, coverage and stale-output gate |
| `reference/rest-api.md` | keep existing next corrections and generated marker bytes; add pending-generation notice | S8 registry/OpenAPI projection |
| `reference/mcp-tools.md` | keep existing next corrections; add pending-generation notice instead of hand-editing tool inventory | S8 registry/role tool projection |
| `reference/configuration.md` | keep existing next corrections; add explicit DB/no-default and pending-generation notice | S8 setting catalogue |
| `reference/skills.md` | retain historical workflow inventory; assistant page labels its pending next distribution | M9 role/skill generation and S8 tables |
| `reference/formatting-lint.md` | retain rendering, issue fields, strict writes and safe fixes | M3/M5 shared formatting services |
| `reference/troubleshooting.md` | port server/settings/token/plugin checks, storage/maps/text guidance and contributor checks; retire master module pins, optional Sloth and absent just recipes | M1/M4; S2 native diagnostics in CI |
| `reference/media-providers.md` | moved from `docs/media-providers.md` (#51): retain the media providers, their licences and keys | media collection plugins and their settings |
| `contributing/index.md` | replace old toolchain/recipe/test/generated-file checklist with next sbt server, affected suites, safe DB, enforcement and stage commands | AGENTS, current build and common lane brief |
| `contributing/architecture.md` | replace master module/handler/map-adapter tables and research-note list with actual part boundaries, typed registry, capabilities and authoritative design links | rewrite/design; actual generated architecture |
| `contributing/native-image.md` | replace measured master sizes, tracing/Sloth assumptions and kit claims with Runtime task/output contract and CI evidence requirements | NativeImage/PartExtras; S2/S3 pending |
| `contributing/docs.md` | port actual local Justfile, strict+rendered checks, source links, generation ownership and screenshot handoff | scripts/docs/check.py, tests; M10 captures pending |
| `contributing/visualization.md` | moved from `docs/visualization-guide.md` (#51): retained, see *Writing and visualization guides* | M10 rendering and captures |
| `llms.txt` | port preview status, discovery/permission authority, no-year-zero, patch/revision/source rules and links; remove fixed tool count | same server registries; checker parses text links too |

No functionality is deliberately removed by this audit. Instructions retired above refer to
master-only tooling, unproved packaging or obsolete SPI signatures. Pending behavior is kept as
specification with a notice, rather than advertised as accepted next behavior. No migration §6
row is proposed by this documentation change.

## Writing and visualization guides

`docs/writing-guide.md` is retained byte-for-byte; the visualization guide moved into the site as
`docs/user-guide/contributing/visualization.md` (#51), its text unchanged but for its title and one link
to a removed document. The former supplies evidence extraction, coverage/reasons, drafting and review standards. The
latter supplies cited attestations, catalogue-only leads, date uncertainty, map/timeline encoding,
accessibility and honest absence. Contributing and `llms.txt` link both.
They are specifications, not generated reference tables. M9 owns consuming the writing rules
in its final roles/workflows; M10 owns rendering/capturing the visualization rules. Their old
command examples must be reconciled with S8 before release, without duplicating generated tables.

## Inherited ADRs

All 43 master decision files remain, including both records once numbered 0018 (now 0018 and 0119). There is no 0024. New next
ADRs are outside this inherited count. The authority is `rewrite/design/README.md`, “ADRs the
design inherits unchanged”; this audit records those existing decisions, not new owner choices.
The original Code sections remain historical master pointers. Current implementation owners
are mapped below instead of silently treating old paths as next's modules.

| master records | disposition and next implementation authority |
|---|---|
| 0001, 0002, 0003 | retain local link/fallback, local signing and startup provenance; M11 S3/S5 evidence pending |
| 0004, 0005, 0006, 0007, 0008 | retain Sloth verification, relocatable runtimes, setting preservation, Bash 3.2 isolation and bundle Maven authoring; M11 S2–S6 pending |
| 0009, 0010 | retain kernel/value conventions; domain-kernel/boundary parts and design/kernel; D5 replaces astronomical domain-year counting with historical no-zero years |
| 0011 | retain isolated test plugins; plugin-fixtures and plugin-testkit |
| 0012, 0013 | retain tooling and stateless Python converter; M11 S10 and M4/M7 converter boundaries |
| 0014, 0015, 0016 | retain CLI exits/following, web build identity and shared markup; cli-kernel, web/server composition and boundary-markdown |
| 0017 | superseded on next by rewrite/enforcement; no comment/newtype/test count baseline |
| 0119-research-state-from-stored-attempts, 0018-structured-log | retain both records; M9 typed attempts/state and util-log parts respectively |
| 0019 | retain wire codecs; boundary-json/text/cli parts |
| 0020 | superseded on next by rewrite/enforcement; no lifted-instance/type-name ratchet |
| 0021, 0022 | retain interrupt-before-kill watchdog and complete process-session output; M9 runtime and util-process |
| 0023 | historical supersession by 0032 remains; both are superseded on next by enforcement without metric baselines |
| 0025, 0026, 0027 | retain accessible canvas markers, one wire config and enum states; web, wire-kernel and boundary parts |
| 0028, 0029, 0030 | retain declared proxy address, creator provenance and problem decoding; M1 network, creator boundaries and domain-kernel problems |
| 0031 | retain Linux PR CI; on-demand platform/release evidence remains S10's handoff |
| 0032 | superseded on next by rewrite/enforcement; no in-source tolerance or suppression |
| 0033, 0034, 0035 | retain sbt-kubuszok, aligned dependencies and native/JDK constraints; project/enforcement, design/dependencies and M11 S2 |
| 0036, 0037, 0038, 0039, 0040 | retain JDBC/Magnum, security, upstream/browser/concurrency boundaries; util-database, domain infra, util-http/process/runtime and web |
| 0041 | historical only; its old SemanticDB rewrite tooling has nothing left to govern on next |
| 0042, 0043 | retain scripted-edit hook and base-map styles; owner hooks unchanged, M6 basemap/M10 page |

The ADR index identifies historical Code pointers and next status. 0017, 0020, 0032 and 0041 now
say that status on the record itself. 0023 already points to 0032, preserving its original history.

## Site proof boundary

`just -f docs/Justfile check` runs a clean strict Zensical build and rendered-target validation,
including `llms.txt`, followed by negative fixtures. It does not contact external websites or
validate a model account, an installer or a native image. GitHub next file links are resolved
against the checkout being built. Publication occurs only after the coordinator lands the changes.
The separate workflow commit enables this same command in CI; Read the Docs uses the Python entry
point after installing the same requirements. S8 must connect its stale-generation check when
its generator lands. Screenshots and final reference/automation examples remain release gates in
[acceptance.md](acceptance.md#5-s9-docs-evidence-and-screenshot-handoff).
