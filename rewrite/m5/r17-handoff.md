# R17: research data contribution and M8 contracts

This handoff implements R17's research seam; it does not implement M8 S5c or claim an exchange replay.
The immutable specification is master `4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21`'s answers. The inspected
`origin/master` (`411ba5c21f77bb722d9e4423279904fb4d9ef256`) implementations of `ResearchData`, `ResearchExchange`, `ArticlesCarried`, `ArticleBundleRepo`,
`ArticleMergeRules`, `ArticleVersionMergeRules`, `ResearchPlan`, `BundleSql` and `Deps.data` were read directly.
No master Scala source was copied and no answer was re-recorded.

## The executable research seam

`ResearchData` gathers the inventory, `AuditControllers` (reports and the guarded named pairing fix) and
`ExportControllers` (the shared note renderer). Composition's existing article exports and audit controllers
are projections of this one instance. `Contributions` registers `ResearchData.contribution` once, after library
and before personal, in master's complete owner order. `DataContributionsSuite` compares that order, all six
tables, three carried entries, rules, mirror placement, checks and figures with the unchanged master registry.

`ArticleService.inventory` returns a detached `ResearchInventory`: every research table's count, the ordered
former/current article slugs, and the `articles` corpus figure. The database uses one SQL statement and the
ambient `Transactor.read`; aliases end in their unique key with `COLLATE "C"`. InMemory reads the shared state
once. The same `ArticleServiceContract` checks both, including an ICU database, nonzero history and ledger
counts, empty counts, deletion, visibility inside `atomically`, commit and rollback. No lower-area table is read.

S1's `OwnerPort`/`OwnerComposition` is a mandatory binding protocol, not a complete exchange dispatcher.
R17 does not fill the other ten owner positions with no-op adapters or add a research exchange writer.
S5c must supply its real detached export snapshot and atomic writes through that protocol. Research's
existing guarded article writes, checks and note codec remain the implementation seams.

## Typed payloads and pinned fixtures

`api.research.exchange.Payload` declares separate wire records; it has no repository, export service, importer,
planner or apply implementation. JSON codecs are derived by Kindlings. S5c maps domain/stored records with
Chimney where derivable. Do not map the whole domain `Article` into an envelope: it contains local-only fields.

| entry | exact carried fields | selection and order |
|---|---|---|
| `entities/articles.ndjson` | uid, origin, slug, title, kind, body, optional summary, tags, regions, optional period, updatedAt, rev, optional creator document | whole, strict `updated_at > since`, or selected stable UIDs; UID order |
| `entities/article-versions.ndjson` | uid, origin, articleUid, bodySha256, optional summary, versionOf, updatedAt, rev, optional creator document | parent article UID obtained within research; strict **created_at** > since, or version UIDs; version UID order |
| `entities/article-aliases.ndjson` | alias, articleUid, createdAt | strict alias created_at > since, or **parent article** UIDs; alias code-point order |

An article's period has inclusive optional `start`/`end` bounds; preserve SQL NULL separately from an unbounded
range. Arrays preserve values and order, including commas and Unicode. Creator is a carried JSON document,
not a new attribution inferred from the importing principal. Revisions use the bundle's canonical stamping,
not the HTTP `updatedAt` precondition or a re-recorded digest. Optional absent fields in master goldens remain
absence; the typed records do not license a different outgoing canonical envelope.

Version `versionOf` is the replaced row's `updated_at`; the envelope's `updatedAt` is the version row's
`created_at`. Stream the exact UTF-8 body separately, retaining its SHA-256 and byte length. It is not the
article's present body. The blob sink selects by version UID and localizes the parent through article UID.
Keep version UID/origin, summary, creator and both clocks on import and UID upsert. Keep historical text
unchanged when present article labels or source names move. Retained versions supply common ancestors.

The existing public history reader (`Article.Version.Saved`) exposes a numeric ID and omits the version's
UID/origin. `ResearchState.aliases` exposes former/current slugs and omits creation times. Neither is a lossless
exchange snapshot. S5c must extend the owner-owned stored/domain snapshot and twin to carry these values;
do not fabricate UIDs, reuse export time for aliases, or infer provenance from the numeric history ID.

`ResearchExchangeContractSuite` reads the existing goldens in place:

| immutable golden | payload checkpoints |
|---|---|
| `research/exchange.txt`, SHA-256 `36994a9cc3e2dcd46cdfa9c0f3c4395462ca55e9b9b6a8800aa56fe7cb3e9085` | `# lib, whole`: four articles, two versions, one alias; `# lib, since the shared history`: three articles, two versions, the same alias |
| `research/links.txt`, SHA-256 `8b180e837f48b2125f97404fb4734b5816cc9f78e546d86507a84e7e51c6a644` | `# lib, whole`: four articles, one version, zero article aliases; tin cites both zeta and the renamed delta |
| `contract/research/version.json` and `version-body.txt` | a synthetic contract fixture with distinct clocks and fixed UIDs, a 27-byte UTF-8 body and real SHA-256 `d9d4b7214590bf21aef59da1f84c3b00e3f7bc7ce59e243f36d64c939aed5967` |
| `contract/research/article.json` and `alias.json` | inclusive negative-year bounds, comma/Unicode array values, stable parent UID shared with the version, and an alias clock distinct from the current row |

The answer files already normalize UIDs, timestamps and hashes. The decoder test expands only these markers
deterministically in memory; it never writes them back or claims their normalized `DIGEST` proves a real blob.
The separate synthetic fixture checks actual bytes. These are payload contracts, not an exporter/importer test.

Do not carry `coverage_filter`, `coverage_reasons`, directed critique reasons, links or review ledgers as extra
article fields/kinds. Master exports none of them. Fresh imported rows receive the existing defaults; updating
an existing row does not overwrite its uncarried local filter/reasons. Backup ownership still includes all six
tables. No research disk store or carried ReviewLedger kind is added.

## Import, planning and relinking still owed to M8

1. S4/S5c: gather consistent detached article/version/alias records and immutable version-body references;
   stream/stamp outside transactions; test exact whole, strict-since and UID scopes, clocks, ordering, hashes,
   byte lengths, creator documents, inclusive periods and cross-reading. Source import precedes research.
2. S5c/S8: execute `Rows@40` article renames, `Rows@43` article rows and replaced-local snapshots,
   `Rows@44` aliases, `Rows@45` merged versions and the version-body sink. Localize all parent/redirected UIDs.
   Keep an alias only when it is not the canonical slug or another article's current slug; preserve its original
   creation time and master's existing-alias conflict policy. No partial rename, version or alias on refusal.
3. S5c/S6: implement article three-way text/field decisions, retained history/common ancestor, slug collisions,
   version decisions, Article's referable ledger label and inactive/non-referable ArticleVersion rule. The
   source-relabel map is a library-owned decision supplied through services. `ResearchPlan.relinked` retargets
   current **body** links with it; do not silently broaden this to historical text or other payload fields.
   Preserve labels/anchors, escaped wikilinks and figure syntax as the existing `Article.Body` primitive does.
4. S5c/S8/S9: after aliases, source rows and blob writes are available, execute `Derived@201` links. Rebuild
   all articles when sources were inserted or any merged rename exists; otherwise rebuild the written and
   copied articles only. Resolve source precedence, source aliases/short forms and article aliases through
   services. Test source citekey collision relabels, renamed delta, both zeta works and article link retargeting.
5. S6/S7/S8/S9: execute the two plans, answered plans, import/apply, history/ledger and final home/lib rows in
   the real composition on both twins, including rollback, retries, UID redirects and replan-to-zero. Replay
   earlier setup mutations rather than restoring later checkpoints. A stand-alone payload test closes none of it.
6. S10: export the five `links.txt` mirror notes through `ResearchData.renderer`, with by-kind placement,
   generated markers and alias-file cleanup; execute full seed/mirror traversal. R15b's client fixture tree
   and R14's restored-checkpoint renderer comparisons do not prove this server orchestration.
7. S11/S12: run the six research corpus checks through the public runner, the rank-80 `WhenNamed` pairing fix,
   exact/truncated totals and all unrelated counters; use inventory figures/counts in aggregated diagnostics.

The exact receiving slice and original heading for **every one of the 176 still-M8-owned sections**, including
empty entity entries and nested final tables, is pinned in
[`r17-m8-handoff.tsv`](../../modules/server/src/test/resources/oracle/research/r17-m8-handoff.tsv).
Its contract checks a bijection with the original research ledger; no M8 status becomes `same` here.

## Inventory and surface audit

| M5 plan §6 inventory family | evidence / remaining owner |
|---|---|
| REST article list/slugs/get/put/patch/delete/rename/export/import/history/lint/check/coverage/review | one `ArticleOperations` declaration per operation; existing OpenAPI, HTTP and permission contracts; R17's CLI snapshot checks their generated CLI names |
| MCP ten research tools and deliberate absent delete/import/rename tools | `McpContractSuite`, `McpSuite`, research HTTP replay and common Markdown renderers; operation argument renames remain the §6 proposals below |
| CLI fourteen original article commands | `CliHelpSnapshotSuite` pins the entire immutable master help file and all fourteen command families, plus generated full usage/options for every article command; `ArticleFilesSuite`, `ArticlePatchesSuite` and `ProjectionSuite` cover files/JSON/precedence/failure exits |
| CLI additional projections | existing `article slugs` and `article note placement`; explicit `article lint fix` for the separate repair operation. Formatting repair remains absent from MCP. Master uses `article lint --fix`; rename uses master's positional pair there and the typed REST body here |
| database six tables, filters/reasons and populated review ledger | research store/writing/rename/review contracts on both twins; R17 inventory contract; full restored-copy/cross-read evidence below remains required |
| web article pages and source backlinks | R16 page/review/marking/permission/no-GET-write tests; six page answers apply the recorded December 14 shell decision; list/modal/Explore screens remain M10 |
| background carried kinds, alias, checks, mirror | unchanged registry comparison and this typed handoff; actual exchange S5c/S8/S9, mirror S10, global lint S11 |
| workflows/managers/approvals/agent tools | M9 consumes R3/R4/R10/R11; R10 populated review reads already execute, not an empty stub |
| settings | existing typed research limits/config contracts; lint runner settings M8, AI/workflow settings M9 |
| packaging/docs/plugins | no research plugin; native/build and restored-density evidence still required; guide/skills packaging M11/M12 |

The option-level audit, in addition to the complete two help snapshots:

| command/option | master | next / disposition |
|---|---|---|
| list's article prose query | optional positional `<query>` | `--text`; source-filter free text is the separate `--q`; descriptor/argument naming follows the existing registry policy |
| list's year and box options | `--year-from`, `--year-to`, one CSV `--bbox` | `--yearFrom`, `--yearTo`, `--minLon`, `--minLat`, `--maxLon`, `--maxLat`; generated REST parameter spellings |
| list's repeatable filters, paging and article kind/title | repeated tag/author/place/topic/status plus limit/offset/kind/title | same inputs; generated help lists repeatable parameters once, and the invocation contracts retain repeated values |
| list's `--sort` | accepted by the shared filter parser, but `ArticleRepo.list` chooses article order from presence of text and otherwise kind/title/slug, independently of filter sort | no sort flag; next retains its tested article order with the accepted code-point/unique-key policy |
| **list's `--goal`** | `ArticleArgs` passes `Filter.goal`; `FilterSql.articleWhere` uses its source set, whose query restricts sources through `goal_links` | restored by owner decision 2026-12-15 through automation's public `SubjectService.links` and library's source membership port. REST, MCP and CLI declare the optional goal parameter; all source criteria must match the same cited source |
| get | slug, parts, JSON | same positional slug/parts plus the existing brief option; JSON is a global shell option even where the generated usage line omits it |
| lint repair | `article lint <slug> --fix` | `article lint fix <slug>`; separate write descriptor and grant, selected by the CLI contract; accepted intended difference, owner decision 2026-12-15 in migration §6 |
| rename | `<old> <new>` | `<slug> --body '{"to":"…"}'`; the R9 migration row was accepted December 14 |
| version | `<slug> <id>` | `<slug> <versionId>`; the second positional value still identifies the saved version |
| put/export/import/patch/check | file/directory positions, strict/force, patch baseline and file flags, exactly one draft file | R15b's file contracts preserve these semantics; raw body input remains available, and patch's prefix `--json` selects JSON output while its valued `--json` is the input baseline |

The crafted research oracle has no `--goal` answer. The shared listing contract on both twins pins master's
source-link semantics, including empty/unknown/trimmed goals, source-only links, same-source conjunction,
dangling-source exclusion, counts, deduplication and pagination. REST/MCP execution and CLI invocation are
tested separately. The help snapshot changes only by adding `--goal <value>`; original master answers stay frozen.

## Aggregate M5 audit and owner decisions

The ledger at R17 entry had 427 entries: 121 `same`, 34 `intended`, 272 `notYet`. Migration §6's opening
**owner decision of 2026-12-14 accepts every row then marked proposed**, including R2, R6, R7, R9 and R16.
R17 applies that existing decision to 21 successful puts, the two precondition refusals, the MCP missing-article
refusal and six page answers; the branch rename has its own new response/identity/history/alias replay.
The complete article scenario now starts with one base fixture and replays its own source/article writes,
imports, patches, renames and deletions. Only the valid conditional-write token and stale-file mtime are
rebound to next's current row, preserving the original request's meaning under the fixed test clock.
All eleven original table projections match at all three row checkpoints, including history cardinality,
content, links, aliases, critique attribution and the relationship between deleted UIDs and tombstones.
Queries have total orders; canonical row projections retain duplicate rows. R8 independently proves history
ordering. No later checkpoint replaces next's state. This closes all 36 combined row/section entries.

The resulting ledger is 162 `same`, 65 `intended`, 200 `notYet`. Of 225 entries owned by R slices, 161 are
`same`, 64 `intended`; `articles:835` is accepted by the owner's December 15 decision in migration §6.
A further 24 open entries belong to M4 source setup/referrers; 176 belong to M8. Four empty branch section
markers are structural equality only: their local writes have separate replay, and no marker is counted as
proof of an M8 import. A bijection test checks these exact four empty markers. R17 does not certify the full
restored-copy/native M5 acceptance gates complete.

The explicit unresolved-heading audit is `oracle/research/r17-audit.tsv`, checked against every non-M8
`notYet` entry. All 24 now belong to M4. Decisions already recorded on December 14 and 15 are not returned
to the owner as new questions.

| recorded decision / remaining question | master | next / affected evidence |
|---|---|---|
| attribution and operation arguments (R6/R7/R9; accepted December 14) | puts record `unattributed` with REST/MCP surface; tool arguments are `article`/`patch`; replacement/rename versions preserve master's creator conventions | `manual` with unrecorded surface; tools use `body`. Successful put replies retain and normalize the actual stored UID instead of dropping it, compare all other answer fields, and assert the accepted creator separately. The complete scenario compares every original final-row projection |
| conditional patch status (R7; accepted December 14) | both stale and malformed `ifUpdatedAt` answer 412 `precondition_failed`, comparing master's rendered text | stale answers 409 `article/Stale`, malformed answers 400; instants compare by value. `articles:4327` and `4344` are `intended` with real refusal/no-write replay |
| missing article MCP refusal (R2; accepted December 14) | italic refusal followed by `Find a slug with list_articles.` | error tool result without that hint; `articles:1700` is `intended` under the exact R2 migration row |
| JSON-RPC envelope (`articles:835`; accepted December 15) | refused `put_article` is a JSON-RPC `error` with code -32602 | next keeps its tool result marked as an error with problem sentences. Migration §6 records the owner decision 2026-12-15; the unchanged recorded call replays as `intended` |
| goal filter, restored December 15; not exercised by the oracle | `article list --goal` restricts cited sources through the goal's source links | implemented through automation's public service and library's membership port; one listing contract runs on both twins, plus REST/MCP/CLI projection tests |
| article page shell and review refusal (R16; accepted December 14) | original favicon/theme/page scripts and class hooks; unknown review words tolerated in the synthetic page fixture | shared CSP/build-versioned shell and generated classes; unreadable review/unknown goal stage refuses. Six page entries are `intended` under the exact shell/class projection; immutable raw answers remain unchanged |

Settings and corpus-resolution/repair rows already marked proposed on December 14 are covered by that decision;
new rows remain proposals. The explicit CLI repair spelling is accepted separately by the owner on 2026-12-15
in migration §6. The R15a complete-year
and whole-write import policies are **already accepted by the owner on 2026-12-13** (`migration.md` §6), despite
the older R15a acceptance paragraph calling them undecided. The R5 directed-pair specification is owner-decided
(2026-12-07); R17 does not reopen it or replace its production proof with a second algorithm.

The remaining M4 source-referrer steps retain their original owner. No skipped write or unexecuted row assertion
is promoted on the strength of a payload test. Source setup mutations execute in the complete article scenario,
but their own full source-wire acceptance remains M4's; the accepted research projections do not close it.

M5 plan §5 is still an external acceptance gate: no task-supplied restorable corpus/backup is available in this
clone or on the inspected test cluster. The test-cluster inventory contains the admin test database and an
unrelated M8 scratch database, not two restored article corpora. Actual corpus counts, newest-backup identity,
full article/note read/write cross-reading, density latency/query counts and both native images have not been
measured by R17. The inventory baseline of 1,315 articles is not a measurement. Crafted contracts and 949 valid
research proof conditions cannot stand in for these gates.
