# M5 acceptance evidence

**R17 audit on 2026-12-15.** The research implementation and contribution handoff are present. The ledger now
records 162 `same`, 65 owner-decided `intended`, 200 `notYet`: of 225 R-owned entries, 161 are `same`, 64
`intended`. The owner accepted `articles:835`'s tool-error envelope on December 15. The open
entries are 24 M4 source-wire/integration entries and 176 M8 exchange/mirror/global-lint sections, each named in
the checked R17 handoff. The complete article scenario produces its own three final row checkpoints without
restoring later master states. `migration.md` §6's December 14 decision accepts the earlier proposed R2/R6/R7/
R9/R16 differences; the older slice paragraphs below predate that decision. The owner's December 15 decision
restores master's `article list --goal` filter through automation's public `SubjectService.links` and library's
source-membership port. The shared listing contract runs on both twins; the crafted oracle has no goal-filter
answer. Full restored-copy/density/cross-read and native-image
acceptance remain unmeasured by R17. See [the complete R17 handoff and audit](r17-handoff.md).

The sections below preserve each lane's original evidence and its limitations at the time. The R17 section at
the end records this branch's final validation and commit boundaries.

## R0: harness and dependency ledger

The pinned-master harness and dependency ledger are present. Database-backed replay now executes against the
scratch cluster; the R1 evidence below records the accepted read. Checkpoints do not prove prerequisite writes
or complete M5 acceptance. The initial capture and validation evidence follows.

Landed in #447. Two items below were resolved after they were written: the `generic-api-key` false positive is
allowed for those two synthetic citekeys only (bff76dd1d, owner-approved 2026-12-07), and the fixtures were
re-captured on pinned master with `source_chunks` (#482: 246 captures, 85 checkpoints, the answer files unchanged).
The statements below that the changes are uncommitted, or that the replay is unverified, describe the session that
wrote them.

The four answer files in `modules/server/src/test/resources/oracle/research/` are byte-identical to master
`4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21`. `answers.sha256` pins their bytes. The executable dependency
ledger accounts for 427 entries: 287 steps, 30 outer sections and 110 table sections, including every M8
section and empty bundle entry. See [dependencies.md](dependencies.md) and [pairing-scope.md](pairing-scope.md).
The owner's pairing decision is already resolved; R5 still owes its specification edit, proof and bridge.

Pinned master executed all four `ResearchOracleSuite` scenarios and the existing populated
`ArticleReviewHttpSuite` scenario: five tests passed, zero ignored. The capture patch only instruments these
suites and isolates the review fixture on its own scratch database and temporary filesystem paths. All
scenario answer comparisons passed unchanged, including both merge scenarios. PostgreSQL client tools must
be configured with both `HISTMERSION_PG_BIN` (capture) and `HISTMERSION_PG_BIN_DIR` (master's backup guard).
An initial capture missing the latter setting failed its two merge comparisons and was moved under `target/`;
it is not part of the delivered resources.

The delivered capture has 246 records and 85 distinct generated SQL checkpoints, four scenario identity maps
and six supplementary populated-review HTTP answers. `capture-provenance.json` records the full master pin,
answer/tool/patch hashes and the green master suite counts. The finalizer checks the actual JUnit reports,
every fixture digest, every named HTTP read checkpoint and the unchanged answer bytes. All fixture SQL is
`pg_dump` output, retaining IDs, timestamps, text, versions, links, aliases, reasons and ledger data. The
pre-rename fixture has 8 articles and 19 versions; post-rename/delete has 7 articles and 26 versions. The lint
fixture has zero versions. These are capture-integrity facts, not proof of next's writes.

The capture used PostgreSQL 18.6, schema V116, exclusively disposable databases on loopback port 55473.
Master's suites cleaned up their scratch databases. No restored backup or real-corpus comparison was used;
plan §5's restored-copy, density, write and cross-read evidence belongs to the later implementation slices.

Initial validation on next:

- `sbt --client "server/compile; server/test"`: compile passed. All thirteen existing/normalizer suites passed;
  the replay suite's metadata checks passed, while its four database-backed tests failed before any database
  connection with `no test database URL`. No suite is ignored. The sbt server's generated
  `histmersion/test-database.tsv` is empty without `HISTMERSION_TEST_DB_URL` in the server environment.
- `sbt --client "architecture/testOnly *"`: passed, five assertions/tests in `ConceptSuite`.
- `bash scripts/enforcement/format-check.sh`: passed, including the unparseable-source canary. The four added
  Scala files were also explicitly checked by scalafmt because git remains read-only and they are untracked.
- Final targeted run: `ResearchOracleReplaySuite` had 430 passing checks and four failures, zero ignored;
  the capture-cardinality check passed. `OracleAnswerSuite` passed all five tests.
- Python capture finalization, answer-byte comparisons, all 85 checkpoint hashes, shell syntax and rejection
  of disallowed database ports passed. No forbidden port was contacted.

The approval system rejected the environment-setting launch with `approval request failed`. No enforcement
rule or dependency policy was changed to bypass it. The coordinator must start this worktree's sbt server with
`HISTMERSION_TEST_DB_URL=jdbc:postgresql://127.0.0.1:55473/histmersion_test`, then run
`sbt --client "server/compile; server/testOnly *ResearchOracleReplaySuite *OracleAnswerSuite"` and the full
`server/test` check. The replay's SQL restoration and HTTP execution on next remain unverified until that run.
Register the real research services and lower-area ports in the test composition as their slices land; the
current composition has no research routes, so none of the fixture-producing writes or oracle answers has
been marked `same`.

The secret scan `gitleaks dir modules/server/src/test/resources/oracle/research --config .gitleaks.toml
--redact --no-banner` exits 1 with two `generic-api-key` findings in unchanged `links.txt` lines 634 and 635:
`newCitekey: zrdelta2011_survey` and `oldCitekey: zrdelta2010_survey`. These synthetic names are already in
master's answer file. No fixture or answer is altered and no allow-list is extended. `origin/m6-s1` carries
a separate `.gitleaks.toml` change for prefixed citekey field names, but it is not present on this base and
has not been imported here. This rule-policy item is stopped for the coordinator/owner; R0 cannot be marked
green until it is resolved through the permitted owner process.

## Adaptation to current next rules

The coordinator authorized the `research-infra` separation deferral for the same Magnum `DbCodec.cols`
IArray derivation capture mismatch as `personal-infra` (`DbCodec.scala:633,729`). Only that entry was added
to `SeparationChecking.deferred`; no other enforcement setting changed.

`scripts/dev/research-oracle-capture.py` now removes all SQL line comments and nested block comments,
and still removes pg_dump restriction directives. It preserves quoted values, including multiline text,
doubled quotes, escape strings and dollar-quoted values. Capture and the new `--sanitize` operation use
the same transformation. Sanitization checks the original content hashes and names before writing,
rewrites every manifest reference and removes superseded checkpoint files.

A fresh capture against the pinned master was attempted through
`bash scripts/dev/library-oracle-fixture.sh 55473 research`. The script exported the correct master and
applied the capture patch, but master sbt startup failed creating
`~/.config/sbt/2/staging/3e2d8df89eaeefede357/plugins` with `Operation not permitted`.
The escalation request was rejected with `approval request failed`. An attempted private PostgreSQL
initialization also failed with `could not create shared memory segment: Operation not permitted`
(`shmget`); an existing server on port 55473 was available, so no additional database server was needed
or started. No scenario was re-executed and no new capture-suite success is claimed.

The authorized fallback was run:

```bash
python3 scripts/dev/research-oracle-capture.py --sanitize modules/server/src/test/resources/oracle/research
```

All 246 original records and 85 distinct checkpoints remain. Their filenames and `sha256` fields now
identify the comment-free bytes. `capture-provenance.json` records the current tool hash and a
`sanitization` object containing the original tool, manifest and provenance hashes. Its five master
scenario results are retained evidence from R0, not a fresh run. The four pinned answers, identity maps,
review answers, ledger and answer-hash file are unchanged; every ledger entry remains `notYet`.
The enforcement comment parser independently reproduced the exact new bytes from every old fixture
by removing only its comments and found no comments in any new checkpoint or changed Python source.

Validation for this adaptation:

- `sbt --client "research-infra/Test/compile; server/Test/compile"`: passed after the deferral, before
  fixture sanitization. Both test source sets compiled under the current flags.
- `python3 -m unittest discover -s scripts/dev/tests -v`: seven tests passed, including quoted-value
  preservation, nested/inline comment removal, incomplete-dump refusal, manifest rehashing, original
  provenance retention, idempotency and refusal before writing when a repeated digest is invalid.
- Independent verification passed for all 246 manifest entries, all 85 content hashes and filenames,
  equality with comment removal by the enforcement parser, absence of orphan fixtures, the tool and
  patch hashes, and byte equality of the four answers with pinned master.
- `bash scripts/enforcement/format-check.sh`: passed, including the unparseable-source canary.
- `sbt --client "architecture/testOnly *"`: blocked at server startup by the same staging-directory
  permission error. A subsequent combined compile/architecture escalation was rejected with
  `approval request failed`; validation after fixture sanitization remains for the coordinator.
- `git diff --check`: passed. Changes are uncommitted; git was read-only throughout.

The proposed tool/fixture commit contains the capture script, its tests in `scripts/dev/tests/`, this
acceptance update, `captures.jsonl`, `capture-provenance.json` and all 85 checkpoint replacements.
Proposed subject: **`Remove comments from research oracle captures`**.
The separate enforcement-only commit contains only the added `research-infra` entry in
`project/enforcement/Flags.scala`.
Proposed subject: **`Defer research infra separation checking for Magnum`**.
The deferral is the coordinator's recorded decision; no additional owner rule change is proposed.

### Coordinator re-capture commands

Run from the lane worktree after sbt staging access is available. These commands use the pinned capture
driver, which sets the database URL in the forked master test JVM and checks both JUnit reports before
finalizing provenance. They save the previous generated resources under `target/` first. Use an existing
disposable test server on port 55473, or start the private server below if that port has no server.
Do not stop a server owned by another lane.

```bash
root="$PWD"
pixi install --manifest-path runtime/postgres/pixi.toml --locked
export HISTMERSION_PG_BIN="$root/runtime/postgres/.pixi/envs/default/bin"
export HISTMERSION_PG_BIN_DIR="$HISTMERSION_PG_BIN"
if ! "$HISTMERSION_PG_BIN/pg_isready" -h 127.0.0.1 -p 55473 -U histmersion -d histmersion_test; then
  bash scripts/dev/test-db.sh up 55473 "$root/target/m5-oracle-db"
fi
resources="$root/modules/server/src/test/resources/oracle/research"
backup="$(mktemp -d "$root/target/research-oracle-previous.XXXXXX")"
mv "$resources"/checkpoint-*.sql "$resources/captures.jsonl" \
  "$resources/review-answers.jsonl" "$resources/capture-provenance.json" "$backup/"
bash scripts/dev/library-oracle-fixture.sh 55473 research
python3 -m unittest discover -s scripts/dev/tests -v
sbt --client "research-infra/Test/compile; server/Test/compile; architecture/testOnly *"
bash scripts/enforcement/format-check.sh
git diff --check
```

If the master run fails, keep its partial output under `target/` and restore the saved generated resources
before proceeding. A successful fresh capture replaces the sanitization provenance with the newly
validated master run. Re-run the normal oracle replay checks separately; neither comment removal nor
master re-capture proves next's research writes or completes M5 acceptance.


## R1: independent records, storage reads and slugs (met; landed in #450 and #474)

R1 is met on branch `m5-r1-finish` (2026-12-11); the completion is recorded under "R1 completion" at the end of
this section. The first part landed in PR #450. That branch included the merged library interfaces, separation checking and
universal E-CAST. Its generated test-database resource and shared `TestDatabase` fixture are supplied by
the separate #449 edge. No restored-copy, density, cross-read or write-equivalence claim is made.

Implemented records preserve typed UIDs, origin, creator, nullable `created_at`, timestamps, arrays,
inclusive periods and coverage JSON. `ArticleService.Implementation` uses transactions and the private
repository port; `InMemory` reads one immutable `ResearchState` through its atomic reference. Reads cover
load, canonical names, slugs, refs, article/source-target backlinks, batched UID/title lookup and exact
unread paging. Research SQL references only its own tables. Corrupt stored filter/reasons/period/creator
shapes refuse rather than falling back to an absent value; JSON `null` reasons cannot decode as an empty map.

`ArticleReferable` supplies an owner to `util.identity.Referable.Recorded`, sharing the source references'
rename and record-fate mechanism. `ArticleReadable` uses the shared identity interface. Production and test
compositions register source and article owners for bookmarks, notes and reading. Tests cover current titles,
stable UIDs, aliases and unread exclusion after a fixture rename; no rename write is claimed. UID/title reads
and unread pages use compact projections without article bodies or coverage JSON.

`GET /api/article-slugs` is declared once as a REST-only operation, requires `research.read`, is wired to
the production Postgres service, and accepts an injected service in tests. It uses a typed exchange with its
original route and codec. R0's HTTP replay compares its complete answer from the database-backed service against
the unchanged pinned-master block. Entry `articles.txt:5623` is `same`; the other 426 entries remain `notYet`.
Master's OpenAPI snapshot omits this existing endpoint; next documents it and the comparison records that
documentation addition. No new MCP tool, CLI command or public write is introduced.

Validation on 2026-12-10, with E-CAST enabled:

- `research-infra/testOnly *`: all 15 tests pass, including the five shared contract cases on both twins and
  a database test of corrupt JSON/ranges, SQL NULL and absent rows. The contracts verify comma-bearing arrays,
  provenance, inclusive periods, aliases, batched stable UIDs and exact unread paging against PostgreSQL.
- `server/testOnly *`: all 33 suites pass, including the 434-check research replay, article personal/slugs
  tests, library and converter regressions, permissions and the complete OpenAPI comparison.
- `architecture/testOnly *`: all five checks pass. Only scratch `*_test` databases on port 55473 were used.
- The repository format check and both CLI/server native builds and self-checks pass.
- All four answer-file hashes still match R0. No checkpoint, oracle answer or fixture-producing write changed.

### R1 completion (2026-12-11)

Every R1 item now has a test that fails if it breaks:

| item | implementation | proof |
|---|---|---|
| cited-source records | `ArticleService.cites` (both twins: source targets only, dangling included, the twin's order); `Article.Cited.of` pairs each target with the library record of exactly that citekey (master's `LEFT JOIN sources`), through `SourceService.known` in one batched read | `ArticleServiceContract` +1 case on both twins (`InMemory` 6, Postgres 6); `ArticlesControllersSuite` (stored, dangling and non-citekey targets; a renamed source no longer matches its old target) |
| source existence check | `ArticlesControllers.sourceArticles`: the citekey is parsed (400 `research.Malformed`), checked by `SourceService.get` (404 `source.Missing`; a former citekey names its source), then research's backlinks of the current citekey | `ArticlesControllersSuite`; `ArticleSourcesSuite` (title order, empty, 404, 400, 403 without `research.read`) |
| source backlinks over HTTP | `source_articles`, `GET /api/sources/{citekey}/articles`, REST only (the reading pane; `get_source`'s view lists them for agents) | R0 replay: `articles.txt:5633`, `:5651` `same`; `:5654` `intended` (status 404 equal; the body is next's `Error{outcome, problems}`, migration.md §6's wire-Error line; the suite admits `intended` only for a refusal and checks the outcome) |
| source resolution | `resolve`, `GET /api/resolve/{id}`, a `server.views` operation (`ResolveControllers`): a source by citekey or former citekey (`SourceService.known`) first, else an article by slug or old slug, else neither | R0 replay: `:5669`, `:5678`, `:5694` `same`; `ArticleSourcesSuite` (former citekey after a rename, old slug, a slug that is also a source's citekey resolves to the source, an upper-case id names nothing) |
| the library naming articles | `server.views.ArticleTitles` implements `citations.Articles` (neighbors' article edges, source formatting's resolved wikilinks), wired in production and the test composition | `ArticleSourcesSuite`: a neighbor edge to `zr_walls` is `target: article` with its title; a source note's `[[zr_walls]]` is not unresolved while `[[zr_absent]]` is |
| bounded source-note backlinks | `server.views.ArticleMentioning` implements the library's `ArticleMentions` port (one backlinks read per source view) | `ArticleSourcesSuite`: the source view's "Mentioned in articles (3)" in title order |
| source-enriched article view | `ArticlesControllers.view`: the asked slug trimmed and lower-cased, a former slug followed, the article with its article backlinks (self links excluded) and cited records; unknown is `Article.Problem.Missing` | `ArticlesControllersSuite` (case, former slug, missing, malformed) |

Ledger: 6 entries `same`, 1 `intended`, 420 `notYet`. No answer file, checkpoint or capture changed (all four
answer hashes match). `resolve` is declared in research-wire (`api.research.resolve`) and implemented in
`server.views`, because no views wire part exists yet; moving the declaration there is an architecture change
for the coordinator. The OpenAPI comparison lists both new paths as only next's (master's snapshot omits them,
as it omits the slugs route). `docs/user-guide/reference/rest-api.md` names both. No restored-copy, density or
write-equivalence claim is made.

Validation on 2026-12-11: see the final report of this lane (compile of every part, main and test;
`research-*`, `library-surface`, `server` and `architecture` suites; the format check).

## R2: list and get surfaces (implemented; the tool's unknown-slug refusal owed to the replay policy)

Branch `m5-r2` (2026-12-12), stacked on `m5-r10`.

| item | implementation | proof |
|---|---|---|
| the list's rules | `Listing` (research-model): `Listing.kind` (trimmed, lower-cased, a word no kind names a kind of its own, blank none), `Listing.Text` (terms: folded words, quotes, `-exclusions` and `or`/`and` dropped; a match is every term a word of the title, summary or body, or the whole text a substring of the title, so an unfinished word finds a title; the twin's rank weighs a title word 1.0, a summary word 0.4, a body word 0.2, Postgres's default `ts_rank_cd` weights), `Listing.TitlePart` (a substring of the article's own title, any case), `Listing.Tally` (count, most first, then the kind's word), `Listing.Query.ordering` (kind, title by code point, slug; with a text the rank first) | `ListingSuite` (8) |
| the store | `ArticleService.listed` and `cited` on both twins; Postgres `PostgresArticleRepository.where` (`lower(a.kind) = ?`, `ILIKE` with `%`, `_` and `#` escaped, `tsv @@ websearch_to_tsquery('english', ?) OR` the title, `EXISTS` over research's own `article_links` with the selected citekeys as one array) and `ordered` (`ts_rank_cd … DESC` or `a.kind COLLATE "C"`, then `a.title COLLATE "C"`, `a.slug COLLATE "C"`), `count(*)` and `GROUP BY a.kind` over the same `WHERE`, `LIMIT`/`OFFSET` | `ArticleSqlSuite` (8: master's `ArticleSqlSuite` cases re-expressed on the fragments, both orders end with the slug, every statement planned by Postgres on the migrated schema) |
| the filter's sources | `ListingService` (both twins over `ArticleService` and the library's `SearchService`): a filter that narrows (`Filter.narrowing`, library-model; the title moved out by `Filter.untitled`) reads the citekeys research's links name (`ArticleService.cited`) and asks `SearchService.membership` once; research names no library table | `ListingServiceContract` on `InMemoryListingServiceSuite` and `PostgresListingServiceSuite` (6 each, the library's twin as the controlled lower area): kinds and exact totals, titles differing by case, accents, punctuation, a full-width mark and a non-BMP character on a scratch database with an ICU collation, a title tie by slug, a page and a page past the end, kind in any case, `%`/`_` literal, rank order and the unfinished word, tag/status filters and text with a filter; `FilterSuite` +1 |
| list operation | `list_articles`: REST `GET /api/articles` (master's parameters: search's filter, `kind`, `text`, `limit`/`offset` at search's page size), MCP (argument `text`), CLI `article list`, `research.read`; `ListControllers` parses the filter through the library's own parse (`ListControllers.Filtering`, implemented by `server.views.ArticleFilters` over `SearchControllers.parsed`), reads every row's review badge in one `ReviewService.badges` call (`ReviewControllers.badge`), answers master's `{articles, kinds, next, offset, total}` and master's Markdown (`Listing.markdown`) | `ListingMarkdownSuite` (8); server `ArticleReadsSuite` (4: in-memory composition, kind/title/text/paging, 403 for a reader) |
| get operation | `get_article`: REST `GET /api/articles/{slug}?brief&parts`, MCP, CLI `article get`, `research.read`; `GetControllers`: R1's view (any case, old slug), the full view through `PutControllers.shown` (formatting R12, coverage R3), `brief` the cheap path without either; `parts` selects master's sections in master's order (`Article.Shown.markdown(shown, parts)`: summary stripped of Markdown, body with its meta line, coverage, backlinks and cited as 200-character teasers, the formatting notice of the parts asked; an unknown part left out, none left is "no parts selected") | `ListingMarkdownSuite`, `ArticleReadsSuite` |
| source backlinks | `SourceService.noting` (library, both twins): the sources whose notes hold `[[slug]]` or `[[slug|…]]`, by citekey; the view lists them after the article backlinks with `kind` `source` (master's `UNION ALL … ORDER BY 1, 2`); the wire `Backlink.id` is its own newtype | `SourceServiceContract` +1 on both twins; `ArticlesControllersSuite`; `ArticleReadsSuite` |
| links | master's `ArticleLinksSuite` re-expressed over `Article.Body.targets` and `Article.Link.of`: labels and anchors, escaped links, embeds and anchor-only links, non-slug names, two on a line, a known name a source (a former citekey and a unique short form under the current citekey, a source winning over an article of the same name), else an article, dangling or not, no self link | `ArticleLinksSuite` (9) |

Oracle (`articles.txt`): every GET, `get_article` and `list_articles` step of 844–2969 but two is `same` (32): the
generic replay restores master's checkpoint and compares the whole answer, including `text=walls`'s rank order,
the tag/status/q/period/topic filters and both pages. `GET /api/articles/zr_nothing` (1580) is `intended` (404,
next's `Error`, `Missing`). `tool get_article unknown` (1700) stays `notYet`: next answers an MCP error result with
its problem sentence, but master's refusal is an italic line followed by the hint "Find a slug with
list_articles.", which the replay policy (an italic-only refusal or a 4xx) does not admit; extending the policy is
a decision for the coordinator. The brief GETs R9 left (5867, 6222, 6323) are `same` in the generic replay; the
R2/R9a and R2/R9c replay tests still compare them after next's own renames. The R10b replay now also compares the
populated review fixture's list answer whole over the route. The MCP list call renames master's `query` to `text`.

Not ported: master's `ArticleQuerySuite` tests page rendering (`ArticleHtml.toggle`, `matchNav`, highlighting a
rendered article), no list or get surface: the source page's toggle and marks are the library's
(`SourcePagesSuite`), the article page's highlighting is R16's. Proposed migration.md §6 line R2 (the tool's
arguments, the total order, the membership port, `brief`/`parts` on both surfaces, the refusals).

Ledger: 79 `same`, 27 `intended`, 321 `notYet`.

Validation on 2026-12-12: root `Test/compile` passed. `research-model`, `-wire`, `-surface`, `-infra`, `-config`,
`-verified` `testOnly *`: 39 suites, 260 tests, 0 failed, 0 ignored. `library-model` and `library-infra`
`testOnly *`: 48 suites, 379 tests; `PostgresSearchServiceSuite` failed six cases once on a scratch database another
lane's run was creating on the shared cluster (duplicate `pg_database` name, a closed connection) and passed 19 of 19
on its own re-run. `architecture` `testOnly *`: 2 suites, 7 tests. `server/testOnly *`: 58 suites, 644 tests, 0
failed, 1 ignored (`RealConverterDbSuite`), `ResearchOracleReplaySuite` 447 passing.
`scripts/enforcement/format-check.sh` passed. No answer file, checkpoint or capture changed.

## R3: coverage (landed in #476; two whole answers wait on the R0 capture)

Branch `m5-r3` (2026-12-11), stacked on `m5-r1-finish`. The re-capture with `source_chunks` that the two answers
wait on landed in #482; on 2026-12-12 `ResearchOracleReplaySuite` still leaves `searches` out of them (and out of
R6's and R7's), so whether they now equal master's is unverified until the replay compares that field.

| item | implementation | proof |
|---|---|---|
| library filter reads with exact totals | `SearchService.selection(filter, most)`: the exact count and at most `most` sources in the twin's citekey order (`COLLATE "C"`); `SearchService.membership(filter, citekeys)`: the exact count and which asked citekeys the filter selects; `CitationService.disagreeing(citekeys)`: challenges/refutes/updates/superseded_by edges at either end. Library-owned, both twins; research never names a library table | `SearchServiceContract` +2 cases and `CitationServiceContract` +1 case, each on InMemory and Postgres |
| research's own reads | `ArticleService.critiques(slug)` over `article_critique_reasons` (critic, criticised, text, setter), both twins; a stored article kind outside the seven named ones (master's open vocabulary: the oracle stores `myths`) is kept as `Article.Kind.Other` instead of a fault | `ArticleServiceContract` +1 case on both twins; `ResearchStoreSuite` (open kind kept, blank refused) |
| recorded filter and extra searches | `Coverage.selecting` (lists split at commas, bounds put in order, words trimmed; a stored status no source can have is refused, never dropped, since dropping widens the filter); `Coverage.searching` for each extra query | `CoverageSuite` |
| pure partition | `Coverage.computed`: cited / not used with reasons / cited outside, statuses in master's order, capped `checked` versus exact `total`, drift (unplaced, reason-for-cited, reason-outside only when not capped), edges sorted, reasons sorted; links read from the body with a hand-written Not used section cut (`Article.Body.withoutNotUsed`, `.targets`) and resolved through `SourceService.linked` (aliases, unique short forms) | `CoverageSuite`, `ArticleBodySuite` |
| critique checklist | `Critique.checklist` over prose units (`Article.Body.units`: paragraphs, list items and table rows apart, fences, headings and Not used skipped): addressed / reasoned / open, kinds per directed pair in master's order, self edges and pairs touching no cited work left out, a reason in either direction, blank reasons ignored. The pairing rule, ranking for prompts and the reasons' writes stay R4's | `CritiqueSuite` |
| `CoverageService` twins | `Implementation` and `InMemory` over the article service and controlled library services (the plan's "controlled lower-area services to both twins") | `CoverageServiceContract` (5 cases) on `InMemoryCoverageServiceSuite` and `PostgresCoverageServiceSuite` |
| wire, Markdown, operation | `api.research.articles.Coverage` (master's JSON fields), its Markdown and generated sections (`Coverage.markdown`, `Coverage.sections`), operation `article_coverage` on REST `GET /api/articles/{slug}/coverage`, MCP and CLI `article coverage`, requiring `research.read`; `CoverageControllers` (old slug followed, Missing / Unrecorded / Malformed refusals); `config.research.ResearchConfig` reads `limits.coverage-sources` | `CoverageMarkdownSuite`, `ResearchConfigSuite`, `ArticleSourcesSuite` (403, the three refusals), `McpSuite`/`McpContractSuite` (the tool added) |

Ledger: 6 `same`, 4 `intended`, 417 `notYet`. The three coverage refusals (`articles.txt:5070`, `:5091`,
`:5112`) are `intended`: status 404 equal, the body next's `Error{outcome, problems}` (migration.md §6
wire-Error line). Still `notYet`:

- `GET coverage of zr_walls` (`:4870`) and `tool article_coverage` (`:5127`): every field equals master's
  except the extra search `harbour` (master 5, next 1). Master counted its matches in `source_chunks`; the R0
  capture tool (`scripts/dev/research-oracle-capture.py`, its `tables`) dumps no `source_chunks`, so no
  checkpoint holds them. Needs a coordinator re-capture with `source_chunks` (and `findings`/`finding_places`,
  which a filter's tags and places also read) in the dumped tables. `ResearchOracleReplaySuite`'s "notYet R3"
  test compares both answers whole except the `searches` field and the Method line, so any other drift fails.
- `tool article_coverage (no filter)` (`:5157`): an MCP refusal; next answers with its problem's sentence where
  master wrapped its text in italics. Now `intended`: the owner accepted next's MCP refusal sentences on
  2026-12-11 (migration.md §6), and the replay checks that next's answer is an error result with a sentence.
- `eventLeads` is always empty: the catalogue has no article-lead service yet (plan §3 M6 → R3). The oracle's
  articles have no leads, so the comparison is unaffected; nonempty leads remain M6's integration case.

Behaviour difference: a capped selection reads its first sources in the twin's citekey order; master used the
database's collation (`ORDER BY s.citekey`). Only a filter returning more than `limits.coverage-sources` sources
can tell them apart. The owner's ordering rule (2026-12-11, below) decides it; migration.md §6 records it.

R2 after R3: the full GET's `coverage` and `get_article`'s `coverage` part can use `CoverageService.of` and
`CoverageControllers.wire`; the walls answers inherit the capture gap above, and the full GET still needs R12's
`formatting`. The list's filtered selection can use `SearchService.membership(filter, citekeys of the articles'
source links)` (exact, no paging). R2 is not started.

## R4: critique checklist and pairing inputs (landed in #478; its oracle steps belong to R6/R7/R13)

Branch `m5-r4` (2026-12-11), stacked on `m5-r3`. The pairing scope is the owner's (plan §2.3,
[pairing-scope.md](pairing-scope.md)). All text and Markdown work is in research-model; nothing is in
research-verified (R5).

| item | implementation | proof |
|---|---|---|
| prose units with their lines | `Article.Body.paragraphs`: paragraphs joined, list items and table rows apart, fences, headings and a hand-written Not used skipped, CRLF read; each `Article.Paragraph` keeps its first and last body line | `ArticleBodySuite` (master's two unit cases, line spans) |
| directed pairs, kinds grouped, precedence | R3's `Critique.checklist` (addressed / reasoned / open, a reason either way round, self edges and pairs touching no cited work left out) | `CritiqueSuite`, contracts below |
| critic, criticised, ranking, bearing pairs | `Critique.criticised`/`critic` (superseded_by points at the older work), `Critique.ranked` (open only: an uncited critic of a cited work first, refutes/superseded_by before challenges before updates, more mentions, then citekeys), `Critique.bearing` (ranked, criticised work cited, once per two sources), `Critique.find` | `CritiqueSuite` (master's ranking, criticised and bearing cases) |
| with or without a filter | `CritiqueService` (both twins over the library's `SourceService.linked`, `CitationService.disagreeing`, `SourceService.known` and research's reasons); `CoverageService` shares its reads | `CritiqueServiceContract` on `InMemoryCritiqueServiceSuite` and `PostgresCritiqueServiceSuite` (4 cases each): no filter gives coverage's checklist; a former citekey and a unique short form (upper case) cite the work, a short name no source continues cites nothing |
| author-name and year evidence | `Pairing.Prose.names` (the author word the citekey leads with, else the first author's surname; names under three letters dropped; folded Latin letters), `Pairing.Prose.mention` (strong: the work's year within 25 characters after the name; conflict: only other years; weak: no year) | `PairingSuite` (master's eight name cases, mention cases) |
| hits, ambiguous and shared names | `Pairing.of`: per paragraph, each uncited partner of a cited work by a disagreement edge whose name the prose bears; a conflict is no hit; mechanical only when the partner is cited elsewhere and the name is dated right or unshared (two partners, or a cited work, bear it) | `PairingSuite`: the live Achilles excerpt (byte-identical to master's fixture: three mechanical hits, Ballesteros none), shared name, dated, cited nowhere else, another year beside it, a work's own revision; contracts: the oracle's judged hit, then mechanical once the work is cited elsewhere |
| mechanical repair candidates | `Pairing.repaired`: each mechanical paragraph's missing citekeys after its last link, CRLF kept, applied hits by paragraph and citekey; judged hits never written | `PairingSuite` (the excerpt repaired exactly; the repaired body has no hit and every pair addressed; CRLF), `ArticleBodySuite` (`citing`), contracts (repair, then the pair is addressed) |
| wire and controllers | `api.research.articles.Pairing` (a hit and master's lint line), `CritiqueControllers` (`checklist`, `pairing` by slug, former slugs followed). No route or tool: R13 (lint) and M9 (review) register them | `PairingLineSuite` (master's judged and mechanical lines), `ArticlesControllersSuite` (former slug, missing, malformed) |

Oracle: `ResearchOracleReplaySuite` restores the pinned checkpoints and compares through these services on
Postgres. `lint.txt`'s `lint article-critique-pairing` (524) and `… after` (1060): next's pairing of every
article gives master's one item, line for line, and no mechanical hit, so the named fix adds zero citations
(`fix` 1041). zr_walls' checklist before the critique-reasons patch (`GET /api/articles/zr_walls`, 844:
`coverage.critiques`) and after it (`GET coverage of zr_walls`, 4870: `critiques`) equal master's, read without
the filter. These are fields inside answers R2, R3, R6, R7 and R13 own; no step became comparable as a whole
answer, so none is marked `same`.

Ledger: 6 `same`, 5 `intended`, 416 `notYet` (5157 moved to `intended`, below).

### Owner decisions applied (2026-12-11)

- MCP refusal text: next's problem sentences where master wrapped its text in italics, a migration.md §6 line;
  `articles.txt:5157` is `intended`, the replay checking an error result with a sentence.
- Ordering: every query is sorted by a total order with a unique final key, exactly as the in-memory twin sorts
  the fetched rows. Source backlinks: the twin orders titles by code point (`Article.Title.listed`), the query by
  `title COLLATE "C"` then slug; the coverage cap's citekey order (ASCII citekeys) already matched. Contract cases
  on both twins (titles differing by case, accents, punctuation, a full-width mark and a non-BMP character, a title
  tie; citekeys differing by punctuation and digits); the Postgres suites create their scratch databases with an
  ICU English collation, and removing either `COLLATE "C"` fails its case. Open: `ArticleService.unread` orders
  by `lower(title)` in SQL and by `Words.text` (per-character lower case, UTF-16 order) in the twin; they agree on
  the fixtures but not by construction. The operation summaries "in byte order" (`article_slugs`, `citekeys`) are
  in the contract snapshots, which this lane does not re-record.

Validation on 2026-12-11: root `Test/compile` passed. `research-model`, `-wire`, `-surface`, `-infra`, `-config`,
`-verified`, `library-infra`, `util-database-infra` and `architecture` `testOnly *`: 53 suites, 373 tests, 0 failed,
0 ignored. `server/testOnly *`: 47 suites, 583 tests, 0 failed, 1 ignored (`RealConverterDbSuite`, which needs the
real converter), `ResearchOracleReplaySuite` 437 passing. `scripts/enforcement/format-check.sh` passed. No answer
file, checkpoint or capture changed.

## R12: article formatting lint and repair (landed in #479; its put/patch answers belong to R6/R7)

Branch `m5-r12` (2026-12-11), stacked on `m5-r4`. The rules are M4 W4's `library.formatting.Format`, unchanged.

| item | implementation | proof |
|---|---|---|
| article context, page-equivalent resolution | `FormattingService.issues`: the body checked as `Purpose.Article`, the summary as master's "other" text (`Purpose.Source`); every `[[name]]` and citekey-shaped token looked up once: a source through `SourceService.linked` (citekey, former citekey, unique short form), an article through `ArticleService.known` (slug or old slug); the sources are also the bare-citekey set | `FormattingServiceContract` (escaped link, short form, article, old slug, unresolved in body and summary), on `InMemoryFormattingServiceSuite` and `PostgresFormattingServiceSuite` (7 cases each) |
| full-view `formatting` field | `FormattingControllers.shown(article)` for R2's full GET | `ResearchOracleReplaySuite` "notYet R2/R6": the `formatting` of master's `GET zr_walls` (full, brief, `ZR_WALLS`), `zr_harbour`, `zr_index` (unresolved `[[zr_missing]]` in body and summary), `put messy` and lint.txt's four puts (escaped, dangling, markdown problems) equal next's on their checkpoints |
| strict write gate | `FormattingService.strict(body, summary)`: `Format.Refused` with every error, warnings through | contract case (an error in the summary); `ArticleFormattingSuite`: `<div> never closed` in body and summary words as master's `put refused: strict` sentence (`FormatWording.refused`). R6/R7 call it; 807/4525 stay theirs |
| guarded repair | `FormattingService.repaired`: `Format.Text.fixed` on body (article) and summary (other), then `ArticleService.rewritten` (`Article.Rewrite`): the row locked, `updated_at` compared with the one read, the replaced body/summary saved in `article_versions` (creator, the write time), body/summary/`updated_at` written, `article_links` derived again (`Article.Link.of`: a source by citekey or former citekey, any other name an article, no self link; master's `linkRows`), all in one transaction; the lint re-run on the stored result | contract: version and links after a repair, repeat repair writes nothing, no safe repair writes nothing, a concurrent edit wins (`Article.Problem.Stale`, 409) and the refused repair leaves no version, missing article; `ArticleBodySuite` (`Article.Link.of`) |
| operations | `article_lint` (`GET /api/articles/{slug}/lint`, `research.read`) and `article_lint_fix` (`POST …/lint/fix`, new `research.write`), REST and CLI (`article lint <slug>`, `article lint fix <slug>`), no MCP tool (as `lint_source`); old slugs followed; `FormatReport` and its Markdown are the library's | `ArticleFormattingSuite`: master's three answers over the in-memory composition, 403 for a reader and for `research.read` without `research.write` (nothing written), 404 Missing, 400 Malformed |

Oracle (`articles.txt`): `lint messy` (5442), `lint/fix messy` (5461) and `lint messy after` (5471) are `same`: the
generic replay restores master's checkpoint and compares whole answers; `lint/fix messy` is next's own POST on the
state before it. The separate "R12" replay test runs the repair on that state and compares every research table
with master's state after it (articles with every column but zr_messy's `updated_at`; versions by slug, body,
summary and replaced `updated_at`; links; aliases; critique reasons), then the lint after and a second fix (no
change). `lint unknown` (5480) is `intended` (404 equal; next's `Error{outcome, problems}`, the §6 wire-Error line).
Two row differences are named, not hidden: the version's `creator` is `manual` with the surface unrecorded where
master wrote `unattributed`/`rest` (migration.md §6 line "a put or patch without `createdBy`", open for M9), and the
version's `origin` is the restoring instance (asserted equal to `instance.id`), as master's was its own.

Ledger: 9 `same`, 6 `intended`, 412 `notYet`. Still `notYet` and owned elsewhere: `put messy` (5387, R6), the
strict refusals `put refused: strict` (807, R6) and `patch … refused: strict` (4525, R7), whose gate R12 supplies.
The CLI differs from master's `article lint [--fix] <slug>` (two generated commands, as the library's `lint_source`
and `fix_source_format`); `docs/user-guide/reference/cli.md` is generated and still shows master's line, for R17's
CLI audit.

Validation on 2026-12-11: root `Test/compile` passed. `research-model`, `-wire`, `-surface`, `-infra`, `-config`,
`-verified`, `library-surface`, `library-wire`, `domain-kernel`, `operations`, `wire-kernel` and `architecture`
`testOnly *`: 61 suites, 329 tests, 0 failed, 0 ignored. `server/testOnly *`: 48 suites, 589 tests, 0 failed,
1 ignored (`RealConverterDbSuite`), `ResearchOracleReplaySuite` 439 passing. `scripts/enforcement/format-check.sh`
passed. No answer file, checkpoint or capture changed.

## R6: whole writes (landed in #480; whole answers wait on M9 attribution and the R3 capture gap)

Branch `m5-r6` (2026-12-11), stacked on `m5-r12`.

| item | implementation | proof |
|---|---|---|
| the put's rules | `Article.Put.of` (research-model): title trimmed and required, kind trimmed, lower-cased and `[a-z][a-z0-9_-]*` (the seven words, any other shaped word kept as `Other`), `periodStart`/`periodEnd` together and ordered, a stand-in summary refused, a missing one the body's lede (`Article.Body.lede`, master's), generated sections dropped (`Article.Body.withoutGenerated`), tags and regions trimmed and distinct, the filter tidied (`Article.Filter.normalised`: lists split at commas, statuses lower case and known, bounds ordered, further searches need an anchor, an empty filter is none), each reason's citekey cleaned of `[[ ]]` and case and its text collapsed, at most `limits.coverage-reason-chars` (500), an empty one removing it | `ArticlePutSuite` (lede, generated sections, summary, kind, filter, replacement rule); contract refusals below |
| write and replacement | `WritingService.put` (both twins over `ArticleService` and the library's `SourceService`): the slug's current name (an old slug writes the renamed article), reasons and `[[links]]` under each source's current citekey (`Source.Known.renamed`), the strict gate (`FormattingService.strict` on the body and summary as stored), then `ArticleService.written`: `Article.Written.over` keeps a replaced article's uid, origin, creator and creation time and versions its body and summary; `PostgresArticleRepository.put`: `INSERT … ON CONFLICT DO NOTHING`, else the row locked `FOR UPDATE`, the version inserted, the row updated, the links derived again, in one transaction | `WritingServiceContract` on `InMemoryWritingServiceSuite` and `PostgresWritingServiceSuite` (6 cases each): creation whole, replacement with exactly one version and the links replaced, an old slug, strict refusal writes nothing (lenient writes), ten refusals each naming its problem and writing nothing, empty filter and reason rules |
| stored filter | `CoverageStored.written` leaves out absent fields as master's `withoutNulls` did (arrays kept), so a put's `coverage_filter` equals master's jsonb | R6 replay row comparison |
| operation | `put_article`: REST `PUT /api/articles/{slug}?strict`, MCP (the article as argument `body`), CLI `article put`, `research.write`; `PutControllers` parses the wire body and answers the article's full view (`Article.Shown`: row, backlinks, sources cited, formatting, coverage) and master's Markdown for MCP (`Article.Shown.markdown`); the wire body refuses an unknown key | `ArticlePutSuite` (server): `put messy` over the in-memory composition equals master's answer but for `uid` and `creator`, a second put versions the first, `put_article` equals master's Markdown but for the `_Created by_` line, the six REST refusals answer master's status and write nothing, the MCP refusal is an error, a reader and a reader of the research get 403 and nothing is written; `McpSuite`, `McpContractSuite` (the tool added) |

Oracle: `ResearchOracleReplaySuite` "notYet R6" replays all 28 R6 steps (`articles.txt` 238–843 and 5387, `lint.txt`'s
four puts, `exchange.txt`'s and `links.txt`'s five each) on Postgres: each restores master's checkpoint before the
step, sends master's captured request (the MCP call with `article` renamed to `body`), compares the whole answer but
for named fields, and then compares the research tables with master's checkpoint after the step: every article with
every column (the written one without its uid, origin, creator and timestamps), every version, link, alias and
critique reason. All 28 pass. The six REST refusals (693, 714, 741, 763, 784, 807) are `intended`: master's status,
next's `Error{outcome, problems}` (migration.md §6 wire-Error line), nothing written, and the strict refusal's
problem text is master's sentence byte for byte. Still `notYet`, each compared whole but for named fields:

- every successful put (REST and the MCP `tool put_article (a culture)`): the article's `uid` is next's own (master's
  is a name in the capture's identity map) and its `creator` is `manual` with the surface unrecorded where master
  recorded `unattributed`/`rest` or `mcp` (migration.md §6, open for M9); the MCP answer differs only in its
  `_Created by_` line for the same reason;
- `put walls` (articles 238) also differs in `coverage.searches` (the R3 capture gap: master counted `harbour` in
  `source_chunks`, which no checkpoint holds);
- `tool put_article refused (an unknown key)` (835): master answered a JSON-RPC error; next answers an error too, but
  the replay policy admits `intended` only for an italic refusal or a 4xx;
- the MCP argument `body` (master: `article`) is a proposed migration.md §6 line (R6), as `put_source`'s.

Ledger: 9 `same`, 12 `intended`, 406 `notYet`. New setting `histmersion.limits.coverage-reason-chars` (master's
constant 500), listed in `SettingsContractSuite.added` and migration.md §6. `docs/user-guide/reference/cli.md` is
generated and does not show `article put` yet (R17's CLI audit). The creator's wire conversion is duplicated from
`LibraryControllers.wire` in `PutControllers`, because research-surface does not see library-surface; a shared one
belongs in a part both see (`operations`), an architecture change for the coordinator.

Validation on 2026-12-11: root `Test/compile` passed. `research-model`, `-wire`, `-surface`, `-infra`, `-config`,
`-verified` and `architecture` `testOnly *`: 23 suites, 120 tests, 0 failed, 0 ignored; `util-settings-config`
`testOnly *` passed. `server/testOnly *`: 49 suites, 595 tests, 0 failed, 1 ignored (`RealConverterDbSuite`),
`ResearchOracleReplaySuite` 440 passing. `scripts/enforcement/format-check.sh` passed. No answer file, checkpoint or
capture changed.

## R7: patch (landed in #481; three whole answers wait on the R3 capture gap)

Branch `m5-r7` (2026-12-12), stacked on `m5-r6`.

| item | implementation | proof |
|---|---|---|
| the patch's rules | `Article.Patch.of` (research-model) over `Article.Patch.Asked`: a blank title or summary keeps the stored one (`Title.kept`, `Summary.stated`; a stand-in is refused), the kind through `Kind.written` (the open vocabulary: `myths` is kept), the period through `Period.from`, the filter through `Filter.normalised` (`{}` clears), reasons through `Put.Reason.stated` (R6's citekey cleaning and length limit) merged into the stored ones by `Put.Reason.applied` under each source's current citekey, `tags{add, remove, replace}` (`Tag.changed`, master's list patch), regions replaced and trimmed; `bodyOver`: the body replaced (generated sections dropped), then `append` at the end or under a named section (`Body.appended`: the heading matched without its `#`s and case, inserted before the next heading of its level; a missing section is `Problem.Sectionless`, 404) | `ArticlePatchSuite` (model, 13 cases: master's patch and section cases, every field, refusals) |
| critique reasons | `Critique.named` (text collapsed and bounded by `limits.coverage-reason-chars`; names trimmed, lower-cased and parsed, else `Unsourced`), `Critique.changes` (both names a source's current citekey through `SourceService.known`, else `Unsourced`; the reason kept under the direction of the disagreement edge joining them, read through `CitationService.disagreeing`, the asked direction first, else `Undisputed`; an empty text clears the pair either way round; `by` the reason's own setter, else `person`), `Critique.changed` (the twin's rows) | `ArticlePatchSuite`; contract below |
| compare-and-set write | `WritingService.patch` (both twins): the slug's current name, the stored article, `Article.Patch.precondition` (`ifUpdatedAt` equal to the stored `updated_at`, else `Stale`, 409), the merge, the strict gate on the article as patched (`FormattingService.strict`), the critique changes, then `ArticleService.patched` with the time read as the expected one. The repository locks the row `FOR UPDATE`, compares `updated_at`, then (unless the patch names critique reasons only) saves the replaced body and summary as a version, writes every column and derives the links again (`relinked`, shared with the put), and applies the critique changes, in one transaction; the twin does the same in one `compareAndSet`. A lost race without a token is read and merged again; with a token it is `Stale`. The new `updated_at` is `Article.Time.following` (at least a microsecond after the replaced one), so the compare always sees a write | `WritingServiceContract` on both twins (+6 cases, 12 each): a patch by an old slug changes only the named parts, one version, links derived again; critique reasons alone keep the article, versions and time, and an empty one clears; seven refusals (stale token, missing section, unknown article, bad kind, unknown source, no edge, strict on the merged body) each write nothing; the current token writes once and is stale after; a rival write between the read and the write (`Racing`): without a token both land, with one the patch is stale and the rival's write stays; the retried patch writes its article and its critique reason together |
| operation | `patch_article`: REST `PATCH /api/articles/{slug}?strict`, MCP (the patch as argument `body`), CLI `article patch`, `research.write`; `PatchControllers` parses the wire patch (an unknown key refused by the wire codec) and answers R6's full view through `PutControllers.shown` | server `ArticlePatchSuite` (in-memory composition): named parts and a version, MCP append, seven REST refusals answer their status and write nothing, 403 for a reader and for `research.read` alone; `McpSuite`, `McpContractSuite` (the tool added) |

Oracle: `ResearchOracleReplaySuite` "R7" replays all 32 R7 steps (`articles.txt` 2970–4676 and 5945, `exchange.txt`'s
five patches) on Postgres: master's checkpoint before each step, master's captured request (a tool call with `patch`
renamed to `body`), the whole answer compared, then the research tables against master's checkpoint after the step
(every article column but the patched article's `updated_at`, which a critique-only patch keeps and is then compared
too; every version's slug, body, summary and replaced time, with the new version's creator `manual`; links, aliases,
critique reasons with their setter). All 32 pass. Ledger:

- `same` (21): the fourteen harbour patches and `filter cleared`, `with the current ifUpdatedAt`, `tool patch_article
  (append)` (the generic replay now renames the tool's argument too), and the five exchange patches;
- `intended` (6): `append to a missing section` (404), `strict` (400, master's sentence byte for byte), `an unknown
  key` (400), `a bad kind` (400), `unknown article` (404), `tool patch_article refused (stale)` (an error result);
- `notYet` (5): `patch zr_walls: reasons`, `critique reasons` and `by the old slug` equal master's answer but for
  `coverage.searches` (the R3 capture gap: master counted `harbour` in `source_chunks`); `a stale ifUpdatedAt` (next
  409, master 412) and `a malformed ifUpdatedAt` (next 400 because the body cannot be read, master 412), both writing
  nothing (the proposed migration.md §6 line R7).

Ledger totals: 30 `same`, 18 `intended`, 379 `notYet`. Not done here: master's MCP answer prefixes an alias note when
the slug named is an old one (`Aliases.note`); next's `patch_article` and `put_article` do not, and no oracle step
calls either tool by an old slug. `docs/user-guide/reference/cli.md` is generated and does not show `article patch`
yet (R17's CLI audit).

Validation on 2026-12-12: root `Test/compile` passed. `research-model`, `-wire`, `-surface`, `-infra`, `-config`,
`-verified` and `architecture` `testOnly *`: 24 suites, 145 tests, 0 failed, 0 ignored. `server/testOnly *`: 50 suites,
600 tests, 0 failed, 1 ignored (`RealConverterDbSuite`), `ResearchOracleReplaySuite` 441 passing.
`scripts/enforcement/format-check.sh` passed. No answer file, checkpoint or capture changed.

## R8: versions (landed in #484)

Branch `m5-r8` (2026-12-12), stacked on `m5-r7`.

| item | implementation | proof |
|---|---|---|
| saved versions with ids | `Article.Version.Saved(id, version)`; `Article.Version.Id` (the twin issues `Id.after(issued)`, a counter in `ResearchState.issued` that never reuses an id, as the sequence); every write that replaces text saves one, creation and a critique-only patch none | `ArticleVersionSuite` (ids), contracts below |
| newest first, bounded, total order | `ArticleService.versions(slug, most)`: Postgres `ORDER BY created_at DESC, id DESC LIMIT most`, the twin `Saved.newestFirst` (archive time, then id, both descending) and `Most.first`; `most` is the new setting `limits.article-versions` (20, master's constant) | `ArticleVersionSuite` (tie at one time), `WritingServiceContract` on both twins (+2 cases): 22 puts at one fixed time list the newest 20, ids strictly descending, 30 lists all 22, 0 none; `ResearchConfigSuite` |
| one version whole | `ArticleService.version(slug, id)` (a version of another article is none) | contract: each listed id reads back equal, the oldest keeps the whole replaced body, summary and times after a replacement PUT, a body patch and a critique-only patch (two versions, not three); another article's id and an unknown id read none |
| word count and summary preview | `Article.Body.wordCount` (spaces trimmed, any Unicode whitespace run splits, empty ends kept) and `Summary.preview` (200 code points), worked out in the domain for both twins | `ArticleVersionSuite`; `PostgresVersionTextSuite` compares both with master's SQL (`array_length(regexp_split_to_array(trim(body), '\s+'), 1)`, `left(summary, 200)`) on the test cluster, NBSP, em and ideographic spaces, a surrogate pair at the cut and accented letters included (the first run found NBSP splits there; the rule follows) |
| operations | `article_versions` (`GET /api/articles/{slug}/versions`) and `article_version` (`GET …/versions/{versionId}`), REST, MCP and CLI (`article versions`, `article version`), `research.read`; `VersionsControllers`: canonical slug (old slugs followed), the article known else `Missing` (404), an unknown version `Unversioned` (404); master's Markdown (`Article.Version.markdown`: the asked slug in the list heading, 120-character summaries, `saved …, archived …`) | server `ArticleVersionsSuite` (in-memory composition): creation saves none, three writes list three newest first, a version whole; both refusals with their own case; both tools; 403 for a reader; `McpSuite`, `McpContractSuite` |

Oracle: the six R8 steps (`articles.txt` 4677–4869). `GET versions of harbour` (exactly fifteen listed), `GET the first
version`, `tool article_versions` and `tool article_version` are `same` (the generic replay compares whole answers);
`GET an unknown version` and `GET versions of an unknown article` are `intended` (404 equal; next's `Error{outcome,
problems}`, migration.md §6). The separate "R8" replay test runs all six on master's checkpoint, compares the answers
whole, checks the two refusals name `Unversioned` and `Missing`, the fifteen versions, and that every research table
is unchanged after each read. Proposed migration.md §6 line R8 (the setting, the domain's text rules, the refusals).

Ledger: 34 `same`, 20 `intended`, 373 `notYet`.

Validation on 2026-12-12: root `Test/compile` passed. `research-model`, `-wire`, `-surface`, `-infra`, `-config`,
`-verified`, `util-settings-config`, `architecture` and `server` `testOnly *`: 87 suites, 821 tests, 0 failed, 1 ignored
(`RealConverterDbSuite`); of them research 24 suites/149 tests, architecture 2/7, server 51/605 with
`ResearchOracleReplaySuite` 442 passing. `scripts/enforcement/format-check.sh` passed. No answer file, checkpoint or
capture changed.

## R9a/R9b: article rename and delete (implemented; R9c not started)

Branch `m5-r9` (2026-12-12), stacked on `m5-r8`.

| item | implementation | proof |
|---|---|---|
| the rename's rules | `Article.Rename.of` (the same slug is `Taken`, as master's `AlreadyExists`), `Rename.after`, `Rename.mentions` (body, summary, reason keys and texts, any case: the store's candidate set), `Rename.retexted` (`Body.retargeted`: `[[old]]`, `[[Old|label]]`, `[[ old #anchor ]]` and master's escaped form point at the new slug with label, anchor and spacing kept; embeds, other slugs and prose left; a reason keyed by the old slug moves), `Rename.Retext.applied` (only over the time it read, the replaced text a version); `Slug.stated` trims the new slug but never lower-cases it (master's label check) | `ArticleRenameSuite` (5 cases) |
| rename through its service | `WritingService.rename`: an old slug followed, the article's mentioning set read, each rewrite's links derived again through the library (`Article.Link.of`), the plan handed to `ArticleService.renamed`; a `Stale` answer is planned again. The store (both twins) refuses `Missing`, `Taken`, `Aliased` (an old slug of another article), checks the mentioning set and every rewrite's `updated_at` unchanged, then moves the row (Postgres: one `UPDATE`, versions, links, critique reasons, review ledger and aliases following by their FK cascades; the twin the same maps), points other articles' article links at the new slug (a duplicate merged), drops an alias named like the new slug (renaming back), saves each rewritten article's replaced text as a version, writes body, summary, reasons and links, and keeps the old slug as an alias, in one transaction | `RenamingServiceContract` on `InMemoryRenamingServiceSuite` (7) and `PostgresRenamingServiceSuite` (8): rename by an old slug moves article, version, critique reason, links and aliases (uid kept), rewrites two articles each with one version, leaves a prose mention and an embed; five refusals change nothing; a stale planned rewrite and a changed mentioning set roll the whole rename back; renaming back to an own old slug and a chain keep every old slug resolving; a rival write between plan and rename is replanned and rewritten; Postgres: the review ledger follows |
| delete through its service | `WritingService.delete`: an old slug followed, `ArticleService.deleted` removes the article with its versions, outgoing links, aliases and critique reasons (Postgres: one `DELETE`, the cascades and the identity's tombstone triggers, `article` and `article-version`; the twin's maps, and `WritingService.InMemory` records the article's tombstone in the in-memory `RecordService`). Other articles' text and link rows are left as written; the twin's issued version ids are never reset | contract: delete by an old slug, everything gone, the tombstone recorded (Postgres: read from `tombstones`), a second delete and an unknown slug `Missing`, the next version id after the deleted ones; Postgres: the review ledger goes |
| operations | `rename_article` (`POST /api/articles/{slug}/rename`, body `{to}`, unknown key refused) and `delete_article` (`DELETE /api/articles/{slug}`), REST and CLI (`article rename`, `article delete`), no MCP tool (master's deliberate absence), `research.write`; `RenameControllers`, `DeleteControllers`; master's answers `{entity, from, to, rewritten}` and `{slug, deleted}` and their Markdown; `article`/`Taken`, `Aliased` in `ServerAnswers` | server `ArticleRenamesSuite` (in-memory composition, 4): master's rename record, the old slug patches and lists versions of the renamed article; six refusals answer their status and case, `Aliased` after a rename; delete by an old slug and again 404; neither in `tools/list`; 403 for a reader and for `research.read` alone, nothing written |
| personal and identity (G102) | `ArticleReferable`/`ArticleReadable` (R1) resolve a renamed article through its aliases and a deleted one through the identity's tombstone; no referrer is needed | `ReferrerSuite` (scratch database) now renames and deletes an article beside a source: every bookmark and read mark stays described (`Renamed` under the new slug, `Deleted`, the untouched `Live`), the article kind registered and covered; `ArticlePersonalSuite`: the same through the in-memory twins |

Oracle (`articles.txt`): `rename walls` (5806) and `delete the citing article` (6419) are `same` (the generic replay
compares the whole answers); `rename refused: taken` (5816, 409), `invalid` (5831, 400), `unknown` (5852, 404) and
`delete it again` (6424, 404) are `intended` (master's status, next's `Error{outcome, problems}`, migration.md §6). The
"R9a/R9b" replay test restores master's checkpoint before each step and sends master's request: after the rename every
research table equals master's checkpoint after it (articles with every column but the two rewritten articles'
`updated_at`; 21 versions by slug, body, summary and replaced time, the two new ones `manual`; 13 links; the alias;
the critique reason) and the identity tables (`tombstones`, `alias_tombstones`, `uid_aliases`) and `review_ledgers`
are unchanged; each refusal names `Taken`, `Malformed` or `Missing` and changes nothing; after the delete all research
and identity rows equal master's, its one `article` tombstone included (uid, kind, origin); the second delete names
`Missing` and changes nothing. A second test renames through `WritingService` on master's pre-rename checkpoint and
compares the brief views of `GET by the old slug` (5867) and `GET the index after the rename` (6222) whole with master's
answers; those two stay `notYet` for R2's GET route. `rows before the renames` (5748) and `rows after the renames and
deletes` (6467) stay `notYet`: the latter follows R9c's source rename and delete.

Ledger: 36 `same`, 24 `intended`, 367 `notYet`. Proposed migration.md §6 line R9 (CLI body projection, problem
entries, the clock and attribution of rewritten versions, replanning instead of overwriting, merged link rows).
`docs/user-guide/reference/cli.md` is generated and does not show the two commands yet (R17's CLI audit). Not done:
goal links following a renamed article (master's `UPDATE goal_links`) belong to the automation's tables; with no
automation goal service on `next` yet, M9 must register that follow-up (an article-rename port) when goals land.
R9c (`ArticleSourceReferrer`, source rename/delete through research): see its section below.

Validation on 2026-12-12: root `Test/compile` passed. `research-model`, `-wire`, `-surface`, `-infra`, `-config`,
`-verified` and `architecture` `testOnly *`: 29 suites, 176 tests, 0 failed, 0 ignored (research 27 suites/169 tests).
`server/testOnly *`: 52 suites, 612 tests, 0 failed, 1 ignored (`RealConverterDbSuite`), `ResearchOracleReplaySuite`
444 passing. `scripts/enforcement/format-check.sh` passed. No answer file, checkpoint or capture changed.

## The R3 capture gap closed

PR #482 re-captured master's research checkpoints with `source_chunks`, `findings` and `finding_places` (rebased onto
`next` with it). `GET coverage of zr_walls` (4870), `tool article_coverage` (5127), `patch zr_walls: reasons` (3775),
`patch zr_walls: critique reasons` (4051) and `patch zr_walls: by the old slug` (5945) now answer master's whole and are
`same`; the exclusions that covered the gap (`coverage.searches` in the R3 test, its `_Method:` filter, R7's
`searchless`) are gone. Ledger: 41 `same`, 24 `intended`, 362 `notYet`. `ResearchOracleReplaySuite`: 444 passing.

## R9c: source referrers and mentions (implemented; article citations for acquisition open)

Branch `m5-r9c` (2026-12-12), stacked on `m5-r9`, rebased onto `next` after PR #482.

| item | implementation | proof |
|---|---|---|
| the referrer | `ResearchReferrer` (research-model; the name `ArticleSourceReferrer` is refused by the prefix rule), research's `Source.Referrer`, registered by the composition (`histmersionServer`). Rename: the source link rows repointed (`article_links.target`, master's column count), the articles whose body, summary or coverage text holds the old citekey's leading word read in slug order, each one's `[[links]]` to the citekey or a short form resolving to it rewritten in body and summary (labels, anchors, spacing kept, embeds not; the library's `Rename.Text`), its coverage-reason keys moved, its links following (`ResearchReferrer.retexted`), saved with one version under a compare-and-set on `updated_at` (R9a's retext), inside the library's transaction; critique reasons follow by their foreign keys (Postgres) and in the twin. The answer's `articles`, `links` and column are master's. Delete: blockers are the articles citing the source by a link row, its citekey, an alias or a short form (no override), `coverage` the articles whose reasons name a key, with master's `coverage-reasons` count; an applied delete removes those keys (no version, `updated_at` moved); critique reasons go with the source | `ResearchReferrerSuite` (model, 6); `SourceReferralContract` on `InMemorySourceReferralSuite` and `PostgresSourceReferralSuite` (5 each): rename, rename back (the short form written whole), refused and planned deletes, coverage and critique cleanup without a version, a referrer failing after research's rolling the source and the articles back together |
| the library's port | `Source.Referrer.report` is given the short forms resolving to the source (`shortsOf`, as the rename had them); `SourceService.InMemory` runs the referrers through `Source.Referrer.Holding` (`Held` referrers save their state and are restored when one fails), and refuses an applied delete with blockers as the store does | the contract above on both twins; library suites unchanged and passing |
| G102 | no article names a renamed or deleted source | `ReferrerSuite` (scratch database): an article citing the renamed source and naming the deleted one in its coverage points at the new citekey in body, links and reasons, the deleted one gone |
| `ArticleMentions` (M3) | already implemented by `server.views.ArticleMentioning` and registered (R1/R2) | `LibraryReferrersReplaySuite` and the library's source views |

Oracle (`articles.txt`): `rename alpha (cited)` (6257) is `same` (the generic replay and the "R9c" test compare it whole);
`delete eps refused (cited)` (6402) is `intended` (409 equal, next's `Error`, `Referenced`); `delete eps` (6439) stays
`notYet` only for master's `logEntry` (the automation's log, M9). The "R9c" replay test restores master's checkpoint
before each step and sends master's request: after the rename every article column but the four rewritten articles'
`updated_at`, every version by slug, body, summary and replaced time (the four new ones `manual`), links, aliases,
critique reasons, the sources and source aliases and the identity tables equal master's checkpoint after it; the
refusal changes nothing; after `delete eps` the answer is master's but for `logEntry` and every row equals master's row
checkpoint `rows after the renames and deletes` (6467), its two tombstones included (the row entries stay `notYet`: row
checkpoints have no request). `notYet R2`: after next's own source rename, `GET walls after the source's rename`'s
brief view is master's (6323; the GET route is R2's). `library/referrers.txt`, reopened with research registered in the
library's oracle server: every rename answers master's `articles`, `links` and `article_links.target` (the other areas'
columns trimmed), `rename_source`'s tool text keeps its article lines, the deletes answer master's article blockers,
coverage and `coverage-reasons` counts, `delete zqeps1999_cited: refused` is replayed (409 as master; the event's blocker
is the catalogue's, M6), and the `articles`, `article_links` and `article_versions` rows equal master's after every
phase (rename, rename back, delete); only the resolve view stays skipped.

Ledger: 42 `same`, 25 `intended`, 360 `notYet`. Open: article citations for acquisition — `next` has no
acquisition consumer of article citations (master's `CandidateSearch` and its `ArticleCitations` port are not ported;
M4 A4), so there is no port for research to implement; registering `ArticleCitedSources` belongs with that port.

## R10a/R10b: review ledger, review state and `article_review` (implemented; page and list rows owed)

Branch `m5-r10` (2026-12-12), stacked on `m5-r9`.

| item | implementation | proof |
|---|---|---|
| ledger stored shape | `Ledger` (research-model, `articles.review`: entries, findings with evidence and pair, closures, lessons, task) over `stored.LedgerStored`: master's JSON exactly, master's defaulted fields (`status`, `claimed`, `reopened`, `notFixedCount`, `evidence`, `escalated`, `pair`, `lessons`, `entries`, `note`, `quote`) read with master's defaults, everything else (unknown status, reviewer, severity or lesson source, a missing round, an invalid slug, non-JSON) unreadable | `LedgerStoredSuite`: master's populated ledger read whole, read-back law over four ledgers, an older ledger with master's defaults, ten malformed documents refused |
| missing versus corrupt | `LedgerService` (`Implementation` over `PostgresLedgerRepository`, `InMemory` over `ResearchState.ledgers`): `None` without a ledger, `Ledger.Problem.Unreadable(slug)` (fault, `review`/`Unreadable`) for one that no longer decodes, every unreadable one kept | `ReviewServiceContract` on both twins; `PostgresReviewServiceSuite`: a corrupt row refuses the ledger read, the review and the page's badges, its neighbour still reads |
| review derivation | `Review.Badge.of` (master's `ArticleReviewStatus.badge`: unreviewed, queued, in review with the round, stopped/failed, majors open, passed; a cancelled item is no item, the ledger decides; waiting approvals named), `Review.Counts.of`, `Review.order` (known starts, unknown runs first, then ledger order), `Review.history` (by run and pass, each closure's run number) | `ReviewSuite` (16: master's `ArticleReviewStatusSuite` cases with their whole sentences, the history and order cases, unnamed runs) |
| twin ledger state | `ResearchState.ledgers`: a rename moves it (the stored JSON, its `slug` included, unchanged, as the Postgres FK cascade leaves it), a delete drops it | `RenamingServiceContract` "the review ledger follows a rename…" now on both twins (was Postgres only) |
| automation read seam | automation-model/-infra `subjects`: `SubjectService` (the item of a manager's kind per target, a run's round from its `snapshot-<n>` steps, agent runs' starts, goals linked by kind in code point order, approvals of given kinds waiting, by id); unknown item/goal statuses refused; `AgentRun` (the name `Run` is util.process's, `ConceptSuite`) | `SubjectServiceContract` on `InMemorySubjectServiceSuite` and `PostgresSubjectServiceSuite` (server tests: automation-infra has no test-database wiring yet), collation-sensitive goal slugs, a non-agent job, refused statuses |
| composition | `ReviewService` (research-model) over `ArticleService`, `LedgerService` and `SubjectService`: one article (old slug followed, missing refused) or many at once (the list badge's batched read) | `ReviewServiceContract` (7) on both ledger twins |
| operation | `article_review`: REST `GET /api/articles/{slug}/review`, MCP, CLI `article review`, `research.read`; `ReviewControllers` (`badge` for R2's rows); wire `api.research.articles.Review` and master's Markdown | `ReviewMarkdownSuite` (master's `ArticleReviewViewSuite`), server `ArticleReviewSuite` (in-memory: populated REST and MCP, 404, old slug after a rename, 403 for a reader), `McpSuite`, `McpContractSuite` |

Oracle: `GET review of zr_walls` (5159) and `tool article_review` (5196) are `same` (the generic replay compares the whole
answers); `GET review of zr_nothing` (5181) is `intended` (404 equal, next's `Error`, `Missing`). The "R10b" replay tests
restore master's populated-review checkpoint (three findings over two runs, round 2 active, one open major, a goal and a
waiting approval) and, over the Postgres ledger and automation projection, compare the REST reviews of `zzrev-running`
and `zzrev-fresh` whole, the MCP text whole, the 404's case, every review/automation row unchanged after the reads, and
both list rows' `review` badges (read through `ReviewService.badges`) whole against master's list answer. Owed: the list
route itself (R2) and the populated `/article` page (R16, `review-answers.jsonl`'s page entry). Proposed migration.md §6
line R10. No restored-copy or density claim is made.

Ledger: 44 `same`, 26 `intended`, 357 `notYet`.

## R11: check a draft (met)

Branch `m5-r11` (2026-12-12), stacked on `m5-r2`, both rebased onto `next` at `0beb593ec`.

| item | implementation | proof |
|---|---|---|
| exactly edits or body | `Draft.of` (research-model): `Draft.Edits` or `Draft.Whole`, a blank body counting as none; neither `Draft.Problem.Undrafted`, both `Overdrafted` (400, master's sentence "give exactly one of edits, body") | `DraftSuite` |
| edits on the stored body | `Draft.applied`: in order on the stored body (an old slug names its article), each anchor found exactly once, else with whitespace normalised over master's position map; `replace`/`insertBefore`/`insertAfter`/`delete` (master's joint rule for a cut); a missing anchor, an ambiguous one (its count), a replace without text, a missing anchor or insert text, and an edit whose text links to nothing (`Place.Refused`) are reported against that edit (`Draft.Result`, labelled `edit n (op "head")` with master's 48-character head) and skipped | `DraftSuite` (master's `ArticleEditsSuite` cases: each op, null/blank text, whitespace but not case, missing and ambiguous anchors with the third edit applied, sequential anchors, a refused text) |
| a new whole draft, the kind | `DraftService.checked`: edits to an article not stored are `Article.Problem.Missing` (404); a whole draft needs none (before is empty); the answer's kind is the one asked (trimmed), else the stored one, else `concept` (no check depends on it, as in master) | `DraftSuite`, `DraftServiceContract` |
| the checks | `Draft.checked`, master's `ReviewArticle.checkBody`: link problems (`[[x]]` neither a source by citekey, former citekey or unique short form nor an article or old slug, resolved once through `SourceService.linked` and `ArticleService.known`; escaped links), a hand-written Sources cited heading, a hand-written Not used section or `_Method` note when the article records a filter or is new, at most three uncited paragraphs (master's lint paragraphs: list lead-ins, fences, quotes, tables and `_notes_` apart; a citekey-shaped link cites), banned filler (master's 25 phrases), and the formatting errors (`FormattingService.issues`, R12's article rules) the draft brings that the stored body did not have, by rule, detail and excerpt; fatal: an empty body or a link problem the stored body did not have | `DraftSuite` (master's `ReviewArticleSuite` `checkBody` cases: a whole draft with a dangling link and a Sources cited heading, a clean draft, an old link problem not fatal, an emptied body, Not used and Method only with a filter); `DraftServiceContract` (old slug, missing, new draft, page resolution, a formatting error brought versus kept) |
| read only, both twins | `DraftService` (`Implementation` and `InMemory` over `ArticleService`, the library's `SourceService` and `FormattingService`): no transaction writes, no version, timestamp or ledger | `DraftServiceContract` on `InMemoryDraftServiceSuite` (the shared `ResearchState` unchanged after every case) and `PostgresDraftServiceSuite` (5 cases each): slugs, the stored article and its history unchanged after a check where one edit applies and another fails |
| wire and Markdown | `api.research.articles.Draft`: `Asked.Check` (`{edits, body, kind}`, an unknown key refused), `Checked` (master's `{body, edits[{anchor, index, op, problem, text}], fatal, kind, problems, slug, wordsAfter, wordsBefore}`), each problem `{group: draft, case, text}` with master's sentence (`Draft.Sentence`), master's Markdown (`Draft.Checked.markdown`) | `DraftMarkdownSuite` (every sentence, filler's "(+n more)", a formatting error's rule, message and excerpt, the three Markdown shapes) |
| operation | `check_edits`: REST `POST /api/articles/{slug}/check`, MCP (the request as argument `body`), CLI `article check <slug> --body '{…}'`, `research.read`; `DraftControllers` the parse boundary; the formatting error's words through `FormattingControllers.Wording` (`server.views.ArticleFormatWording`) | server `ArticleChecksSuite` (in-memory composition: a partial success writes nothing, the two refusals, a missing article, a new draft, an unknown key, MCP Markdown, 403 for a reader); `McpSuite`, `McpContractSuite` (the tool added) |

Oracle (`articles.txt` 5204–5386): `check walls: edits`, `a draft as an index`, `check a new article's draft` and `tool
check_edits` are `same` (the generic replay compares the whole answers; the MCP call is master's with its `edits`, `body`
and `kind` moved under the argument `body`); `refused: both`, `refused: neither` (400, master's sentence) and `check an
unknown article's edits` (404, `Missing`) are `intended`. `check walls: an anchor not found` and `a whole draft` are
`intended` under the owner's rule of 2026-12-12 (migration.md §6, problems inside a 200 answer): their problems are
next's `{group, case, text}` where master wrote its `Problem` ADT's `{case, data, group, text}`, and the generic replay
reduces exactly those two shapes to their sentences and compares the rest of the answer whole. The "R11" replay test restores master's checkpoint before each of the nine
steps, sends master's request, compares each answer whole with the problems' `case`, `data` and `group` left out (every
sentence compared, both `notYet` answers included), and shows the research tables, review ledgers and tombstones
unchanged after each step.

Not done here: the CLI's file inputs (`--edits-file`, `--body-file`, a note's frontmatter dropped) are R15b's. M9's
fixer validation (`checkFix`: majors decided, quoted rejections, the pairing repair and regressions) calls
`DraftService.checked`; it is not built.

Ledger: 83 `same`, 32 `intended`, 312 `notYet` (all slices on this branch).

Validation on 2026-12-12: root `Test/compile` passed. `research-model`, `-wire`, `-surface`, `-infra`, `-config`,
`-verified` and `architecture` `testOnly *`: 45 suites, 295 tests, 0 failed, 0 ignored. `server/testOnly *`: 59 suites,
649 tests, 0 failed, 1 ignored (`RealConverterDbSuite`), `ResearchOracleReplaySuite` 448 passing.
`scripts/enforcement/format-check.sh` passed. No answer file, checkpoint or capture changed.

## R5: verified pairing decision and bridge (proved; native image not rebuilt in this lane)

Branch `m5-r5` (2026-12-12), stacked on `m5-r11`. The specification is the owner's decision of 2026-12-07 (plan §2.3,
[pairing-scope.md](pairing-scope.md)); `../design/verification.md` §3.1 now states it.

| item | implementation | proof |
|---|---|---|
| the checklist decision | `research-verified` `critique.Checklist.of`/`decided` over opaque `Work` tokens, `Link(src, dst, Kind)`, prose units and reasons (`Pair`): the eligible links (a disagreeing kind, `src ≠ dst`, an end cited) gathered into an ascending list of `Check(src, dst, challenges, refutes, updates, superseded, state)` | Stainless: the result is strictly ascending and unique; every check is attested by an eligible link (`allAttested`); its four kinds are exactly those of its eligible links and its state is addressed (both in one unit) before reasoned (a reason either way round) before open (`allValid`); `complete`: a pair is listed iff an eligible link attests it; `kinded`: an attested pair has a kind; `at` reads an element proved valid and attested, `ordered` proves read order. A work may appear in several pairs |
| the repairs decision | `critique.Repairs.of`/`decided` per prose unit over the unit's works, the works cited anywhere, the cited works' names, the links and name evidence (`Evidence(partner, name, Strong/Weak)`, the first non-conflicting name, computed outside) | Stainless: hits strictly ascending by partner, unique; each hit's partner is eligible (not cited in the unit, joined by a disagreement to a work it cites, with evidence), its critic is in the unit, joined to it and is `criticOf`'s, its name the evidence's, mechanical exactly when cited elsewhere and strong or unshared (`allValid`); `complete`: a partner is named iff eligible; `lowest`: the critic is the lowest joined work the unit cites; `at`/`ordered` as above |
| M-VERIFY | the part's own task, as for every verified part | 949 verification conditions valid, termination included; re-run with the cache off (`-Dhistmersion.verify.fresh`, 32 s): 949 valid. No escape, no public `require` (invariants are class invariants, as `Bins`) |
| the bridge | `Critique.checklist` and `Pairing.of` (research-model) feed the verified builders (`Ranks`: citekeys in their sort order, so token order is the checklist's; names by first appearance) and read the decision back by index; titles, years, mentions, `where`, each hit's display links and the text analysis stay unverified. R4's algorithms are gone from production | `CritiqueBridgeSuite`: the shipped decisions equal R4's algorithms (kept in the test as the reference model) exhaustively: 60,236 checklists (every edge set of up to two of 27 links over three works and three kinds, duplicates, a four-kind reciprocal set; 37 unit sets; four reason sets, a blank reason among them) and 2,304 pairings (every subset of eight links: self, reciprocal, unrelated kinds; nine bodies: empty, an alias, shared names, two critics for one partner, several partners, list items) |
| M-LAW | `CritiqueLawSuite` (research-verified tests) | the shipped bytecode of both decisions against brute-force models on 2,000 generated inputs each |
| R3/R4 fields | unchanged contracts and replay | `CritiqueSuite`, `PairingSuite`, `CritiqueServiceContract`, `CoverageServiceContract` on both twins; `ResearchOracleReplaySuite`'s checklist (844, 4870) and `lint.txt` pairing (524, 1060) fields pass through the proved decision |

Not done here: the native image was not rebuilt in this lane, so "the native image uses the same source's product
bytecode" is owed to the next native build (the verified part is plain JVM bytecode without reflection, as the other
verified parts). Ranking for prompts (`Critique.ranked`, `bearing`)
is presentation, not part of the decision, and stays unverified.

Ledger: 83 `same`, 32 `intended`, 312 `notYet` (no step changes: R5 adds no surface).

Validation on 2026-12-12: root `Test/compile` passed. `research-model`, `-wire`, `-surface`, `-infra`, `-config`,
`-verified`, `architecture` and `server` `testOnly *`: 106 suites, 948 tests, 0 failed, 1 ignored
(`RealConverterDbSuite`), `ResearchOracleReplaySuite` 448 passing. `scripts/enforcement/format-check.sh` passed.

## R13: corpus research checks

Branch `m5-r13` (2026-12-12), stacked on R5 → R11 → R2. `Audit.Rule.all` and the wire rule vocabulary register
master's six checks in order: dangling-article-links, article-filler, article-uncited-paragraph,
article-thin-summary, article-critique-pairing, article-markdown. The composition supplies `AuditService` and
`AuditControllers` with its article, source and citation services, Markdown parser, summary threshold and clock.
M8 consumes this contribution through the controllers; the global lint HTTP dispatcher is still M8's.

| item | implementation | evidence |
|---|---|---|
| reports | `Audit.Corpus`, `AuditService` and `AuditControllers`; exact counts before the display limit, master's descriptions and detail sentences; source resolution through the library's public services | `AuditSuite`; `AuditServiceContract` on Postgres and InMemory; the twelve named GET/after answers in `lint.txt` compare whole in `ResearchOracleReplaySuite` through the test-side runner |
| the one corpus repair | only critique pairing, named explicitly (`Audit.When.Named`), rank 80; the R5 decision supplies mechanical repairs; each article goes through the guarded rewrite, recording its previous text and replacing its links atomically | both twins' contract: a positive repair adds exactly one citation and one version, leaves the judged hit, and is idempotent; no named rule or a rule without a repair writes nothing; a concurrent edit or deletion wins and contributes no successful citation/article |
| ordering | the corpus query ends in the unique slug with `COLLATE "C"`, matching InMemory; dangling targets sorted within each article | both twins' punctuation-sensitive slug case and a corpus containing case, accented, punctuation and non-BMP titles (slugs themselves permit only lower-case ASCII) |
| oracle scenario | the test-side runner reports all six, fixes each named rule, reports after each, applies every automatically chosen safe rule, and compares research's aggregate reports and final rows | master's judged pairing hit remains; its named pairing fix adds zero citations and zero article versions; all research rows equal the captured final checkpoint after each fix |

Ledger: 113 `same`, 32 `intended`, 282 `notYet`. All thirty R13 entries are `same`: twelve named GET/after answers,
six named fix answers and twelve final row/section entries. The test-side runner supplies the unrelated fixes'
neutral contribution explicitly (the two library applied lines and all eleven zero counters), compares the named
fix answers whole, and compares the eleven tables with master's final captured checkpoint after every fix. A
bijection between the runner's checked headings and R13's ledger entries prevents an unexecuted entry from being
marked `same`. No fixture is claimed to prove its prerequisite puts. The aggregate lint/fix/after entries and the
execution of unrelated rule reports/counters remain explicitly M8-owned; only research's fields are checked there.
Article formatting repair remains the explicit R12 operation, never a corpus safe fix.

The new summary threshold is `histmersion.limits.article-summary-chars` (default 80). Master's description says
"shorter than 0 characters" because its description was initialised before its constant; it stays byte-identical.
`migration.md` §6 records the setting and the resolution/repair policy differences as proposed, with no new
`intended` statuses. The owner still decides whether to change that description. No oracle answer, capture or
checkpoint is edited or re-recorded.

Validation on 2026-12-12: root `Test/compile` passed after the final ledger and replay changes. `research-model`,
`-infra`, `-config`, `-wire`, `-wire-js`, `-surface`, `-verified` and `architecture` `testOnly *`: 55 suites,
348 tests passing, none ignored. The full `server/testOnly *` executed 59 suites and 649 tests, with the existing
`RealConverterDbSuite` ignored. Each suite has passing evidence: 58 passed in the full isolated run, and the six
`PostgresSubjectServiceSuite` cases passed on their separate retry. The final replay of the strengthened
`ResearchOracleReplaySuite` passed all 448 tests. `scripts/enforcement/format-check.sh`, the import audit of all
22 touched Scala files and `git diff --check` passed. No oracle answer, checkpoint or capture changed.

Resource failures and retries are part of this evidence. The first parallel infra run had eight cases in the
existing writing and review suites time out with `java.util.concurrent.TimeoutException: test timed out after
30 seconds`; the complete infra rerun passed with `Test / parallelExecution := false`. The server's shared fork
ran out of descriptors (`java.lang.IllegalStateException: failed to create a child event loop`, caused by
`java.io.IOException: Too many open files`), including after trying `-XX:-MaxFDLimit`. Running the full server
selection in one fork per suite removed that failure. That run's sole failing suite was the subjects' shared
scratch database collision (`ERROR: duplicate key value violates unique constraint "pg_database_datname_index"`);
the subsequent separate retry passed. These are execution settings only; no test timeout, assertion, selection
or repository enforcement setting was changed.

The isolated full server run used `Test / parallelExecution := false`, a one-at-a-time `Tags.ForkedTestGroup`
limit, and the following transient grouping, preserving the project's fork options:

```scala
LocalProject("server") / Test / testGrouping := {
  val options = (LocalProject("server") / Test / forkOptions).value
  val tests = (LocalProject("server") / Test / definedTests).value
  Def.uncached(tests.map(test => Tests.Group(test.name, Seq(test), Tests.SubProcess(options))))
}
```

## R16: server article pages

Branch `m5-r16` (2026-12-12), stacked on R13 → R5 → R11 → R2. `server.views.ArticlePages` assembles
the article, formatting, coverage and review through the existing services/controllers. It uses R3's
`Coverage.sections`; neither the YAML boundary nor R14's note exporter is needed or changed.

| item | implementation | evidence |
|---|---|---|
| routes | `ArticleRoutes`, registered in `Composition.served`: `/article/{slug}` (including `index`), fragments and `q`; canonical reads through old slugs; full/fragment missing or malformed articles; `/articles` → 302 `/article/index`; `research.read` is included in the bundled anonymous role (owner decision, 2026-12-12); the shared CSP and build-versioned shell | `ArticlePagesSuite`; all eight captured page requests in `ResearchOracleReplaySuite`; `ServerPolicySuite` verifies the anonymous research-read grant and research-write refusal from bundled settings |
| page assembly | `ArticlePage`, `ArticleNotice`, `ArticleReview`; title heading before metadata; body, formatting notice, article/source backlinks, Sources cited and review history | `ArticleRenderSuite` compares the copied `pages/pages.txt` article models' renderable parts, the complete review history and the known goal's badge/meaning; the populated R10 page compares whole in `ResearchOracleReplaySuite` |
| links and numbering | `ArticleLinks`: one batched `sources.linked`, `sources.known` and `articles.known` lookup, source precedence, former/short citekeys, old article slugs, explicit labels and escaped links. Numbers follow canonical sources' first appearance; hand-written Not used and generated coverage have no numbers; missing stored citations remain in the footer. The shared `Article.Body.withoutSources` only strips a terminal source list, preserving prose and later sections | copied page models; eight HTTP captures; alias/precedence/escaped-link HTTP case; pure numbering and source-list cases. Regression cases cover a blank backlink title and footer bylines with an absent author/year |
| rendering boundary | existing `MarkdownHtml` and `Html`, `SourcePage.highlighted`; every written class is a generated `Class` case. Page rules live in the shared stylesheet; no enforcement code is changed | hostile Markdown, unsafe URL, escaped explicit label, attributes/entities left intact under search marking; the captured `q=walls` page retains all eight marks in order |
| review | R10's real read projection, typed reviewer/fate/stage wording shared with Markdown; goals' meanings and finding closures, deferred/reopened state and run dates | captured populated R10 page (three findings over two runs, round 2 active, goal and waiting-approval detail); copied synthetic review history |
| no GET writes | full before/after rows for articles, versions, links, aliases, critique reasons, ledger and sources; populated review also compares manager/run/goal/approval rows. HTTP memory cases compare the entire research state | both page replay cases and `ArticlePagesSuite`; source-page article backlinks rechecked after source rename |

The new server resource `oracle/pages/pages.txt` is a byte-for-byte copy of the existing capture, SHA-256
`673e4083811efe500eb8d14052697d523dd4aad33f3781eb821d35444ae00183`, asserted by the test. No capture is
re-recorded, and no existing answer, checkpoint or capture is edited.

The comparison projection changes only the shared shell and the five unstyled class hooks named in the R16
proposal in `../migration.md` §6. The synthetic `article page` also contains the deliberately unknown goal stage
`no-such-stage`: R10 refuses that word. Its article parts, complete history and valid goal are compared separately,
and the unknown stage's refusal is tested; this is not claimed as whole-answer equality. The populated captured
R10 page has no such invalid stage and compares whole under the shell/class projection.

Ledger: only the missing fragment and `/articles` redirect move to `same`, because their complete bytes match.
The other six R16 page entries remain `notYet` pending the owner's shell/class migration decision; no new
`intended` status is invented. Their projected comparisons run and pass independently of those statuses.
The resulting ledger is 115 `same`, 32 `intended`, 280 `notYet`.

Restored-copy read equivalence and density latency are still unmeasured: the available port-55473 test databases
contain no restored article corpus. The lane requested its backup or scratch-database location. The crafted
captures and in-memory cases do not establish the real-volume budget. R16 is not closed on that evidence alone.

Validation on 2026-12-12: the final root `Test/compile` passed with the Node dependencies installed.
`research-model`, `-infra`, `-config`, `-wire`, `-wire-js`, `-surface`, `-verified` and
`architecture` `testOnly *`: 55 suites, 348 tests passing, none ignored. The full `server/testOnly *`: 63 suites,
665 tests total, 664 passing and the existing `RealConverterDbSuite` case ignored; zero failures. This includes
all 450 `ResearchOracleReplaySuite` tests, seven `ArticleRenderSuite` tests and four `ArticlePagesSuite` tests.
Infra ran with `Test / parallelExecution := false`; server used the R13 per-suite fork grouping above, sequentially.
All database suites used port 55473 and scratch names ending `_test`. `scripts/enforcement/format-check.sh`,
the import audit of all fourteen touched Scala files, and both staged/unstaged `git diff --check` passed.

The first root compile printed `Error: Cannot find module 'jsdom'`: this fresh clone had no installed Node
dependencies. The locked install with `npm ci --cache target/npm-cache` resolved it without changing either
package manifest or lockfile. The default npm cache had refused a write with `EPERM`; its access was not widened.
The implementation commit was created with `git commit -S` and contains a PGP signature. Independent
`git verify-commit` could not read the local `trustdb.gpg` (`Operation not permitted`); the escalation request failed.

Coherent commit grouping (implementation: `19fd34b4a`):

- `Render server article pages through research services`: research-wire `Article.scala` and `Review.scala`;
  server `Composition.scala`, `ServerPages.scala`, views `ArticleLinks.scala`, `ArticleNotice.scala`,
  `ArticlePage.scala`, `ArticlePages.scala`, `ArticleReview.scala`, `ArticleRoutes.scala`; server test
  `ResearchOracleReplaySuite.scala`; test views `ArticleRenderSuite.scala`, `ArticlePagesSuite.scala`, `PageCapture.scala`;
  the copied `oracle/pages/pages.txt`, `oracle/research/ledger.tsv`, web-kernel `style.css`, and `rewrite/migration.md`.
- `Record R16 article-page acceptance evidence`: this file.

Anonymous-read follow-up (owner decision, 2026-12-12): the bundled
`histmersion.people.roles.anonymous` adds `research.read` alongside `instance.read`, at the shared role
definition. Research writes retain their existing permission. `ServerPolicySuite` loads the bundled roles
and proves that `Principal.Anonymous` receives the research-read grant and is refused the research-write
grant. `RolesConfigSuite` checks the default and that an explicit anonymous-role setting still replaces it.
`ArticlePagesSuite` sends requests with no credentials from an admitted loopback configured as
`trusted-as=anonymous`: both `/article/index` and `/article/zr_open`, full pages and fragments, answer 200
with the shared CSP; a PUT is refused 403 `NotPermitted` and the complete research state stays unchanged.
This HTTP test exercises the anonymous role through the existing network admission policy; it does not
claim that the HTTP authenticator produces `Principal.Anonymous` (it currently produces `Local` for
admitted requests). The follow-up changes the role definition only, not network admission.
The R16 proposal in `../migration.md` §6 no longer lists `research.read` as a difference from master.
No oracle answer, capture, checkpoint or ledger status changes.

One coherent follow-up commit, `Keep article reads open to the anonymous role`, contains the settings
`reference.conf` and `RolesConfigSuite.scala`; server tests `TestComposition.scala`, `ServerPolicySuite.scala`
and `views/ArticlePagesSuite.scala`; `rewrite/migration.md` and this acceptance evidence.

Follow-up validation (2026-12-12): final root `Test/compile` passed. `research-model`, `-infra`, `-config`,
`-wire`, `-wire-js`, `-surface`, `-verified`, `util-settings-config`, `operations` and `architecture`
`testOnly *`: 71 suites, 440 executed tests passing, none ignored. Full `server/testOnly *`: 64 suites,
667 executed tests passing, zero failures, with the existing `RealConverterDbSuite` case ignored.
The new HTTP case and bundled anonymous-principal policy case both passed. Infra ran sequentially;
server used the per-suite fork grouping above, sequentially. Every database suite used port 55473 and
scratch names ending `_test`. `scripts/enforcement/format-check.sh`, the import audit of all four
changed Scala files, and `git diff --check` passed.

The first settings run failed `SettingsContractSuite` with
`munit.FailException: histmersion.people.roles.anonymous` because the setting's inline documentation
had been removed; restoring the existing description fixed it. A thin-client attempt returned
`[error] failed to connect to server`; validation ran with `sbt --server -batch` to retain the test-database
environment. Neither failure required a rule change or a test exemption.

## R14: article note export (met)

Branch `m5-r14` (2026-12-12), stacked on R13 → R5 → R11 → R2. The first, enforcement-only commit applies the
owner's explicit 2026-12-12 approval ("add research"): `Architecture.yamlWriters` contains library and research.
`YamlEdgesSuite` checks the exact two infra consumers of `boundary-yaml`. No other enforcement, compiler-plugin,
workflow or canary change is part of this lane.

`Article.Note` and `articles.stored.Yaml` supply one pure renderer through `Article.Note.Format`.
`ExportControllers` resolves old slugs, loads the current article and its coverage, and supplies the marked R3
Not used and Method sections to that renderer. The registry declares `export_article` once: REST
`GET /api/articles/{slug}/export`, MCP `export_article`, CLI `article export <slug>`, all requiring `research.read`.
The future mirror can consume the same controller or renderer; no filesystem runner is introduced here. R15b owns
the directory commands. The CLI's catalogue now includes research's Markdown renderers, including this text response.

| item | evidence |
|---|---|
| stable frontmatter | `YamlSuite`: master's field order and YAML quoting; null summary/period; empty regions/tags; absent filter/reasons omitted; every filter field including `extra_queries`; extra queries alone; sorted reason keys; open article kind; changing timestamps leaves the note unchanged |
| body and generated coverage | `ArticleNoteSuite`: trimming and blank-part cases; `CoverageMarkdownSuite`: master's generated-block markers surrounding the same R3 sections; `ArticleExportSuite`: an empty corpus and extra query still generate one marked block |
| canonical exports and access | `ArticleServiceContract` on both twins supplies identical current/former-slug notes; HTTP/MCP `ArticleExportSuite` checks a two-rename chain, uppercase slug, identical notes, missing article, research.read refusals and unchanged article/history state; CLI `ArticleExportSuite` checks the generated command and verbatim text rendering |
| restored master notes | `ResearchOracleReplaySuite` compares the two successful REST exports and MCP export directly, before answer normalization; it restores all five `links.txt` home-note checkpoints and compares their exported bytes, without claiming M8's mirror traversal or exchange ran |

The four R14 ledger entries move to three `same` and one `intended` (the missing article's existing 404, with
next's accepted wire-problem shape under `migration.md` §6). Combined with R16's landed page entries, totals are
118 `same`, 33 `intended`, 276 `notYet`.
The five M8 mirror entries remain `notYet`: note-body equivalence is R14's evidence, filesystem/exchange execution
is M8's. No oracle answer, checkpoint or capture is edited or re-recorded. `migration.md` §6 records the CLI
projection as proposed; it introduces no additional `intended` entry.

Validation on 2026-12-12: root `Test/compile` passed. `research-model`, `-infra`, `-wire`, `-wire-js`, `-config`,
`-surface`, `-verified` and `architecture` `testOnly *` all have passing runs: 58 suites, 359 tests, none ignored.
The final complete `server/testOnly *` passed 62 suites and 656 tests, with the existing `RealConverterDbSuite`
ignored; its `ResearchOracleReplaySuite` passed all 449 tests. `cli/testOnly *` passed four suites and 25 tests.
The final format check, the package/import audit of all 18 touched application/test Scala files and
`git diff --check` passed. Database suites used only the configured port 55473 test cluster and `*_test` names.

The infra tests ran with `Test / parallelExecution := false`. The server used the R13 section's transient
one-fork-per-suite grouping and a one-at-a-time `Tags.ForkedTestGroup` limit, without changing repository test
settings. The first complete server run exposed an incorrect permission assertion in the new test: the registry
hides an unavailable tool (`-32601`, `Unknown tool: export_article`), rather than returning an `isError` tool result.
The corrected test and the entire server selection then passed. Earlier new-test request errors (excluding
`text/plain` from Accept and supplying an unanchored extra-query filter) were corrected without changing the product.
Architecture's duplicate `NoteYaml` name was corrected to the article-scoped `Yaml`; no rule changed for it.

The fresh checkout lacked `jsdom`. A default npm install failed with `EPERM` on its external cache, and the
escalation request returned `approval request failed`. No installation was needed for the passing checks:
`NODE_PATH` used the predecessor R13 checkout's existing dependencies read-only, after checking byte-identical
lockfiles and the versions of all 39 installed packages. The root/JavaScript run used `sbt --server -batch` to
preserve that environment. No file in the predecessor checkout was changed. No validation blocker remains.

Commit boundaries (paths below name files, not oracle re-records):

| subject | files |
|---|---|
| Allow research note rendering through the YAML boundary | `project/enforcement/Architecture.scala`; architecture's `YamlEdgesSuite.scala` |
| Render article notes through the shared YAML boundary | research model's `Article.scala`, `ArticleNoteSuite.scala`; infra's `articles/stored/Yaml.scala`, `articles/stored/YamlSuite.scala`, `ArticleServiceContract.scala`; wire's `Coverage.scala`, `CoverageMarkdownSuite.scala`; the package/import declarations of `YamlEdgesSuite.scala` |
| Expose article note export across REST, MCP and CLI | research surface's `ExportControllers.scala`, `ArticlesHandlers.scala`; wire's `ArticleOperations.scala`; server's `Composition.scala`, `McpSuite.scala`, `McpContractSuite.scala`, `ResearchOracleReplaySuite.scala`, `views/ArticleExportSuite.scala`; CLI's `CatalogueRendering.scala`, `rendering/ArticleExportSuite.scala`; `oracle/research/ledger.tsv`; the CLI/MCP/REST reference pages; `rewrite/migration.md` and this acceptance file |

## R15a: note import implementation; corpus and migration decisions outstanding

Branch `m5-r15`, stacked on R14. The existing infra dependency admits the reading as well as the writing half of
`boundary-yaml`; no enforcement file changed. The shared `Document` now exposes nested mappings and sorted typed
entries. Research's existing `articles.stored.Yaml` implements the reading half of `Article.Note.Format` through
that API, without another YAML parser or written casts.

| behaviour | evidence |
|---|---|
| frontmatter slug/type precede filename/kind fallbacks; `type` precedes `kind`; title comes from the first nonblank line's heading or the normalized slug; summary/question/lede precedence; legacy topics and cultures join tags | `YamlSuite`, `ArticleNoteSuite`; BOM/CRLF, scalar and list roots, scalar/list dimensions and inverted valid periods |
| absent/broken frontmatter is refused; malformed coverage filters are dropped; generated sections are stripped before writing | boundary `DocumentSuite`, research `YamlSuite`, HTTP `ArticleExportSuite` |
| only an mtime strictly older than the stored row skips; force bypasses that skip; old slugs are refused even with force; strict refuses formatting errors, while a stale note skips before the strict gate | pure `ArticleNoteSuite` mtime cases; HTTP `ArticleExportSuite` force/strict combinations, old-slug refusal, rollback and permission cases; the captured stale/forced imports run against Postgres |
| replacement, links and the old body/summary use R6's `WritingService.put` and atomic article service | `WritingServiceContract` export→parse→put law on both twins, including one archived version and stable article metadata; captured import row comparisons |
| one operation declaration supplies POST `/api/articles/import`, research-write authorization and the generated CLI's raw JSON-body command; no MCP import tool | `ArticlesHandlers`, composition, HTTP contract, CLI `rendering/ArticleExportSuite`; CLI and REST reference pages |

`ResearchOracleReplaySuite` executes the four existing import captures, restoring the state before each request.
It compares the three successful answers byte-for-byte after the existing answer layout normalization, verifies
that a stale import and missing-frontmatter refusal leave every research row unchanged, and compares successful
articles, links and version text with the next captured master state. As with R6/R7, generated identity/time and
creator metadata of a new row/version are outside that cross-run content projection; the twin contract separately
checks preservation of an existing article's identity, creator and creation time. No capture is regenerated.

Only the four ledger statuses move: three `same`, and missing frontmatter `intended` under the already accepted
`migration.md` §6 wire-Error policy (same 400 and sentence, next's outcome/problem shape). Request metadata and
all copied answers/checkpoints remain unchanged. The dedicated import replay supplies the write evidence for
these entries, whose ledger request columns were deliberately left empty. The resulting ledger has 121 `same`,
34 `intended` and 272 `notYet` entries.

R15a is not closed. No restored article corpus is available in this checkout; its actual article count has not
been measured. The plan's 1,315 is an inventory baseline, not a result of this lane. Export→parse→put over that
whole corpus and master reading next-imported real notes/rows remain unrun. The available crafted checkpoints
and two-twin laws do not replace that evidence. The owner was asked for the backup or port-55473 scratch-database
location. Two §6 proposals remain undecided: refusing complete periods that violate the existing historical-year
type, and using R6's existing summary/reason validation and canonicalization for imports. Neither proposal moves
an oracle step to `intended`.

Validation on 2026-12-13: root `Test/compile` passed. Every research part (`model`, `infra`, `wire`, `wire-js`,
`config`, `surface`, `verified`), CLI and architecture has passing `testOnly *` evidence: 63 suites and 396 tests,
zero failures or ignored tests, counting the latest runs of the updated suites. The final model/infra/CLI rerun
includes the later mtime, scalar/list-root, invalid-filter-year and import-rendering cases. Boundary YAML's two
suites passed all eight tests. The full `server/testOnly *` passed 65 suites and 673 tests total (672 passed;
the existing `RealConverterDbSuite` case ignored). All 452 `ResearchOracleReplaySuite` tests passed. After the
last reader and unknown-key test changes, both `ArticleExportSuite` and `ResearchOracleReplaySuite` passed again:
456 tests, none ignored. The unknown-key test sends an otherwise valid note and requires the key to be named.

Infra ran with transient `Test / parallelExecution := false`. Server used the R13 per-suite fork grouping and
one-at-a-time `Tags.ForkedTestGroup` restriction, without changing repository settings. Databases used only port
55473 and scratch names ending `_test`; HTTP servers bound port 0. `npm ci --cache target/npm-cache --ignore-scripts`
installed the existing lockfile's 39 packages for the JavaScript checks. The final format check, the package/import
audit of all 17 touched Scala files and `git diff --check` passed. The existing `ImportConventions` rule changed
the three boundary files' declarations and the import ordering in research's YAML reader and import controller.

Earlier test errors were corrected: the strict test initially used an unresolved link (a warning), and now uses
a broken wikilink (an error); the first row comparison included generated version metadata and now uses the
existing R6/R7 content projection with separate preservation laws. The initial transient sbt setting omitted
`LocalProject` around a hyphenated project id and failed with `Not found: research`; the corrected setting and
all required selections passed. No oracle was re-recorded to address a failure.

The lane commits contain PGP signatures. Local `git verify-commit` could not open `trustdb.gpg` (`Operation not
permitted`); the escalation request returned `approval request failed`. Signature verification remains a local
validation limitation, not a passed check.

R15a commit boundaries:

| subject | files |
|---|---|
| Expose typed nested mappings through the YAML reader | boundary-yaml's `Document.scala`, `Yaml.scala`, `DocumentSuite.scala`; their package/import declarations use the existing `ImportConventions` rule |
| Import article notes through the shared YAML boundary | research model's `Article.scala`, `ArticleNoteSuite.scala`; infra's `articles/stored/Yaml.scala`, `articles/stored/YamlSuite.scala`, `WritingServiceContract.scala`; wire's `Article.scala`, `ArticleOperations.scala`; surface's `ImportControllers.scala`, `ArticlesHandlers.scala`; server's `Composition.scala`, `ServerAnswers.scala`, `ResearchOracleReplaySuite.scala`, `views/ArticleExportSuite.scala`; CLI's `rendering/ArticleExportSuite.scala`; the four ledger status cells; CLI/REST reference pages; `rewrite/migration.md` and this acceptance file |

## R15b: CLI note/file projections (met)

Branch `m5-r15b`, 2026-12-13. This task authorizes building the previously missing platform dependency in this
clone before the article declarations. The generic dependency is the first proposed commit; article projections
follow it. There was no WIP commit to replace. Nothing is pushed or merged, and no enforcement file changes.

`Catalogue.projection` supplies serializable file/field descriptors in `Command.Listing`. The CLI kernel interprets
them through `Invocation`, `Fields`, `FileProjection` and `Shell`. File access is injected; `ProjectionFiles` supplies
the existing `util.storage` edge from the CLI part. No new dependency edge, database access, research model/infra
import, handwritten JSON codec or client YAML reader is introduced. Request member names, result member names,
lookup paths, skipped directories and kind vocabulary come from descriptors. `ProjectionSuite` exercises a separate
document command with different payload/result names and arbitrary nested file fields.

| behaviour | evidence |
|---|---|
| explicit put forces one note import with mtime, optional kind and strict, then asks for formatting by the resolved slug | `ArticleFilesSuite`; HTTP `ArticleExportSuite` checks the read-only note-placement operation using a folded YAML slug and quoted type; the shared server reader supplies the metadata without writing, with ordinary import answers unchanged |
| export gets all slugs and writes exact response bytes to kind/slug paths | `ArticleFilesSuite` checks empty output creation and continuation after a failed export; the descriptor uses the existing brief article read for placement, without parsing YAML on the client; the live catalogue test checks all dependency commands are offered |
| import visits sorted shallow `.md` paths, skips case-insensitive sources directories, sends filename/directory fallbacks, mtime and force | `ArticleFilesSuite`: top-level index, plural kind folders, uppercase extension and deeper descendants excluded, missing file/directory, safe versus explicit force, mixed imported/skipped/failed responses and continued progress |
| JSON baseline, file and flag precedence, group replacement and repeatable arguments | `ArticlePatchesSuite`: body/append files override JSON verbatim, tags and filter flags replace their whole groups, signed periods and CSV values, clear-filter conflict, repeated extra queries, appended coverage/critique reasons including removals, wiki keys and all three arrow spellings (`>`, `->`, `→`), strict retained in the HTTP query, malformed JSON and missing files; JSON output is distinct from patch's valued JSON baseline |
| check draft files preserve the body and do not write | `ArticlePatchesSuite`: a JSON edit list, exactly-one-file gate, malformed edits, body frontmatter removal, BOM/CRLF and plain drafts; the operation remains R11's dry-run HTTP operation |
| generic storage and wire projections | `ProjectionSuite`, existing kernel invocation/shell suites, and the CLI boundary's long-newtype law; all filesystem mutations are within temporary directories |

The five fixtures under CLI test resources `notes/` are byte-identical copies of the five existing mirror-note
answers in `oracle/research/links.txt`, with only the answer status prefix excluded. A byte comparison checked each
copy. The CLI fixture-tree test exports them to their exact master paths, compares each file, imports that tree,
and checks every payload and filename fallback in traversal order. R14's restored-checkpoint tests separately
prove the server renderer against those same captures; R15a proves the shared import reader and writes. This is
client file-projection evidence, not a claim that M8's mirror/exchange runner executed. No oracle answer, capture,
checkpoint or ledger cell is edited or re-recorded.

Master's CLI sources were read at `origin/master` (`411ba5c21`): `ArticleCli`, `ArticlePatches`, `ArticleArgs`,
`Articles.kindOfDir` and `FileFormat`. Unknown directory names remain open kind fallbacks, with a final plural
`s` removed unless already a known kind. Bulk import reports per-file failures and still finishes successfully,
as master; a partial export refuses the command. An explicit put preserves an HTTP failure's exit outcome.
The affected help lines expose file positions, switches and patch/check options through the descriptor.
The existing generated-help presentation and wire-body extensions follow the D5 output policy, recorded in
`migration.md` §6; there is no new data-format or write-policy decision for the owner.

Validation on 2026-12-13: root `Test/compile` passed. CLI: seven suites, 49 tests; CLI kernel: two suites, 14 tests;
CLI boundary: one suite, six tests. Every research part (`model`, `infra`, `wire`, `wire-js`, `config`, `surface`,
`verified`): 55 suites, 361 tests. Architecture: four suites, nine tests. Full `server/testOnly *`: 66 suites,
683 executed tests passing, including all 452 research oracle cases; the existing `RealConverterDbSuite` case
remains ignored. Total: 135 suite executions, 1,122 passing tests, zero failures, one existing ignored case.
After the final Unicode-arrow parser adjustment, root `Test/compile`, CLI, CLI kernel and architecture
`testOnly *` passed again. The final format check, the package/import audit of all 21 touched Scala files and
`git diff --check` passed.

Database suites used only port 55473 and scratch names ending `_test`; HTTP servers bound port 0. Infra and
server ran sequentially; server used R13's transient one-fork-per-suite grouping and one-at-a-time fork limit.
The lockfile's 39 npm packages were installed with a cache under `target/`. The build used `sbt --server -batch`
for the database environment, which the thin client drops. No test was re-recorded.

Earlier validation caught OpenAPI component-name collisions (`Field` and `Note`), fixed with supported schema
annotations on the new descriptor types, without changing contract expectations. The new HTTP tests initially
used the researcher's read-only role and answered 403; they now use the owner fixture without changing grants.
An attempted optional placement member changed an ordinary oracle answer by adding `placement: null`.
The attempted type-local JSON configuration failed with
`[E-SCHEMA] a second JsoniterConfig: codecs and schemas share the one in wire-kernel`.
Both changes were removed. The final design keeps import's count result unchanged and exposes note placement as
a separate read-only action through the same parser. An in-progress edit also tripped the format gate while a
combined build advanced to its next task; the final frozen-source checks passed. No enforcement edit or blocker
remains, and no new owner decision is needed for R15b.

Commit boundaries:

| subject | files |
|---|---|
| Add descriptor-driven CLI file projections | wire-kernel `Projection.scala`, `Command.scala`, `Catalogue.scala`; cli-kernel `FileAccess.scala`, `Fields.scala`, `FileProjection.scala`, `Invocation.scala`, `Shell.scala`, `InvocationSuite.scala`; CLI `ProjectionFiles.scala`, `histmersionCli.scala`, `files/ProjectionSuite.scala`; boundary-cli `NewtypeCli.scala`, `NewtypeCliLawSuite.scala` |
| Project article files through the shared CLI runtime | research-wire `Article.scala`, `ArticleOperations.scala`; research-surface `ImportControllers.scala`, `ArticlesHandlers.scala`; CLI `files/ArticleFilesSuite.scala`, `files/ArticlePatchesSuite.scala` and the five `notes/` fixtures; server `views/ArticleExportSuite.scala`; CLI/REST reference pages and `rewrite/migration.md` |
| Record R15b CLI file projection acceptance | this file |

## R17: contribution handoff and aggregate audit

Branch `m5-r17`, 2026-12-15; base `177d2fc5f6db0b01e809406843f85e4fb87bc581`. Master implementation
reads use `411ba5c21f77bb722d9e4423279904fb4d9ef256`; immutable oracle answers remain pinned to
`4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21`. There was no WIP commit. No enforcement file, master answer,
capture or checkpoint was changed, and nothing was pushed. All three lane commits have PGP signatures.

`ResearchData` gathers the ordered contribution declaration, inventory/aliases, existing corpus check/fix
controllers and note renderer. Composition uses that one instance. The inventory reads all six table counts
and aliases in one ordered SQL statement through the ambient transaction; its `SharedState` twin reads one
state. The shared `ArticleServiceContract` checks both implementations, including empty/populated counts,
punctuation ordering under ICU, staged-write visibility, commit and rollback. Derivable alias mappings use
Chimney. Existing audit/renderer tests exercise the composition after this gathering.

`Payload` declares article/version/alias wire records without an exchange implementation. Seven contract tests
pin the unchanged whole/since and link-collision goldens, real UTF-8 body hash/length, both version clocks,
inclusive period bounds, array values, parent UIDs and alias clocks. The checked M8 handoff names all 176
pending sections and their receiving slices. It explicitly requires lossless version UID/origin and alias-time
snapshots; the current public history/alias read models cannot supply these by themselves. S5c is not implemented.

The audit applies the **already recorded** December 14 migration decision to 30 entries, rather than asking
again about R2/R6/R7/R9/R16 proposals. Successful puts now compare their generated UID against the stored UID
and normalize that identity instead of dropping it; their creator is checked exactly against the accepted
representation. Coverage searches are no longer excluded. The branch article rename checks its own response,
UID, history and aliases before any merge. The complete article scenario starts with one base fixture and
executes all subsequent source/article requests through next. The valid token and stale-file mtime are rebound
to the current next row under the fixed clock. All eleven original table projections match at all three row
checkpoints; duplicate historical rows and deleted-UID/tombstone relationships are retained. No later master
checkpoint supplies next's state. Four empty branch markers are structural accounting only, not import proof.

Final ledger: **162 `same`, 65 `intended`, 200 `notYet`**. Among 225 R-owned entries, 161 are `same`, 64
owner-decided `intended` (including `articles:835`, accepted December 15). The open entries are 24 M4 entries
and 176 M8 entries. `ResearchHandoffSuite` checks the complete unresolved-heading and receiving-slice ledgers.
`ResearchOracleReplaySuite` passes all 454 cases. No M8 import/plan/apply/ledger/mirror section was promoted.

`CliHelpSnapshotSuite` pins the entire original master help unchanged (SHA-256
`180d76a4de79f4a70b14a43d89aba581691a55191a12538db59a0e87ad023628`) and the complete generated article
subtree. It checks all fourteen original command families, additional projections, JSON/failure exits and the
formatting repair's write route/grant. Coverage, review, versions, version and lint are restored under `article`;
the separate repair is `article lint fix`. Existing file/patch/projection contracts cover actual file semantics.
The option-level audit and the M5 plan §6 inventory mapping are in [r17-handoff.md](r17-handoff.md).

Validation on the implementation tree of `525420d993` (the closing amendment changes documentation only):

| check | suites | executed tests | result |
|---|---:|---:|---|
| root `Test/compile` | — | — | passed, including JavaScript linking and test compilation |
| all seven `research-*` parts, `testOnly *` | 55 | 369 | passed |
| all seven `util-data-*` parts, `testOnly *` | 7 | 26 | passed; surface/config/verified currently have no test suites |
| `architecture/testOnly *` | 10 | 20 | passed |
| `cli/testOnly *` | 11 | 79 | passed |
| full `server/testOnly *` | 112 | 985 | passed, including the enabled real converter database test |
| total test suites | **195** | **1,479** | **zero failures, zero ignored tests** |

The build used `.sdkmanrc`'s GraalVM CE `25.6.5.1-graalce` (Java `25.0.5.1`), sbt `2.1.2` and the build's
product compiler `3.10.2-RC2`. Commands used `sbt --server -batch` to retain the test-database environment;
every test selection used `testOnly *` to bypass result caching. Infra ran sequentially. Server retained the
R13 one-fork-per-suite grouping and one-at-a-time fork restriction, with transient
`Test / javaOptions += "-Djava.awt.headless=true"`. No repository build setting was changed.

An initial full server attempt stopped with `Forked test process exited with code 134`. The macOS diagnostic
reported `EXC_CRASH` / `SIGABRT` while `JRSAppKitAWT registerAWTAppWithOptions` registered a desktop application.
The complete headless retry passed all 112 suites. The optional converter suite was enabled with
`HISTMERSION_TEST_CONVERTER=true` and a temporary copy of this checkout's `converter/app.py`, using an existing
prepared interpreter with bytecode writes disabled. Runtime: Python `3.12.13`, FastAPI `0.141.1`, uvicorn
`0.52.4`, pymupdf4llm/PyMuPDF `1.28.2`, Pillow `12.3.0`. No Python packages were installed or upgraded.
That real asynchronous PDF-to-Postgres test passed and was not ignored. The converter stopped on completion;
all task-created databases were dropped, leaving the two databases present before validation.

An interrupted earlier compile left empty settings jars; cleaning only the affected settings targets and
recompiling resolved the resulting `value settings is not a member of com.histmersion.api` / `util` errors.
These are resolved execution failures, not remaining acceptance blockers. The final normal selections and
the complete retry have passing evidence. No assertion, timeout or test selection was weakened to pass them.

The additional explicit cache-off proof passed:

```bash
sbt --server -Dhistmersion.verify.fresh=true -batch 'research-verified/verify'
```

This passes `--vc-cache=false`: **949 verification conditions valid**, with termination checking, pinned
Stainless `0.11.2`, checker compiler `3.10.1-RC1-bin-20260903-e1f9361-NIGHTLY`, and `nativez3`. R17 adds no
verified algorithm or alternate production decision. `scripts/enforcement/format-check.sh` passed, including
the unparseable-source canary. The package/import audit inspected all 17 changed Scala files with zero required
changes. `git diff --check` passed. The four original research answer hashes and master CLI help hash were
checked independently and remain unchanged. The only new help snapshot is next's `contract/article-help.txt`.

Remaining acceptance and owner questions:

- `articles:835`: accepted intended difference, owner decision 2026-12-15, recorded in migration §6. Next keeps
  its tool result marked as an error with problem sentences, where master returned JSON-RPC `error` code
  `-32602`. The unchanged master call replays as `intended`; the refusal writes nothing.
- `article list --goal` is restored with master's source-link semantics, owner decision 2026-12-15. Automation's
  public `SubjectService.links` supplies links; library's membership port intersects the goal and other source
  criteria on the same existing source. REST, MCP and CLI share the declared optional `goal` parameter. The
  contract on both listing twins pins trimmed/blank/unknown/case-sensitive goals, source-only links, dangling
  sources, combined criteria, deduplication, kind counts and pagination. The crafted oracle has no goal-filter
  answer, so no master answer was re-recorded. The help snapshot changes only by adding `--goal <value>`.
- The repair spelling `article lint fix <slug>` versus master's `article lint <slug> --fix` is an accepted
  intended difference, owner decision 2026-12-15, recorded in migration §6. The typed separate write remains
  fully guarded and tested.
- M8 still owns S5c and every named import/merge/apply/ledger/mirror/global-lint join, including final rows in
  the two exchange scenarios. The exact 176 headings are in `r17-m8-handoff.tsv`; payload tests close none of them.
- M5 plan §5 restored-copy counts, density/query/latency measurements, full read/write/cross-read and real-note
  corpus evidence remain unavailable without a task-supplied restorable corpus. The inspected admin test database
  has no article schema; the other pre-existing scratch database belongs to M8. The 1,315-article inventory
  baseline is not a measurement. Native images were not rebuilt in R17. Full M5 cut-over acceptance stays open.

Signed commit boundaries (the final audit commit also carries this validation record):

| subject | files |
|---|---|
| Gather research data contributions and atomic inventory (`3b52fee762`) | research-model `ResearchInventory.scala`, `Article.scala`, `ArticleService.scala`; research-infra `PostgresArticleRepository.scala`, `ArticleServiceContract.scala`, `InMemoryArticleServiceSuite.scala`, `PostgresArticleServiceSuite.scala`, `WritingServiceContract.scala`; research-surface `ResearchData.scala`; server `Composition.scala`, `data/Contributions.scala` |
| Pin research exchange payload and handoff contracts (`dbbbf18407`) | research-wire `exchange/Payload.scala`; server `ResearchExchangeContractSuite.scala`, `ResearchHandoffSuite.scala`; `contract/research/{article,alias,version}.json`, `version-body.txt`; `oracle/research/r17-audit.tsv`, `r17-m8-handoff.tsv` |
| Audit research surfaces and apply recorded M5 decisions | research-wire `ArticleOperations.scala`; CLI `CliHelpSnapshotSuite.scala`, `contract/article-help.txt`, immutable `contract/master-4bbd94b98/cli-help.txt`; server `ResearchOracleReplaySuite.scala`, `ResearchHandoffSuite.scala`, `oracle/research/ledger.tsv`, updated `r17-audit.tsv`; `rewrite/migration.md`, `rewrite/m5/r17-handoff.md`, this acceptance file |

## R17 owner decisions applied, 2026-12-15

All three decisions are implemented. The invalid MCP article call keeps next's marked tool error with problem
sentences; `articles:835` is `intended` with the dated migration §6 decision cited in its ledger prerequisites.
The recorded master request is replayed with the already accepted `article` to `body` argument projection.
`ArticlePutSuite` requires `isError: true`, the unknown key in the problem sentence, no `-32602`, and no write.
The complete 454-case oracle replay passes without changing a master answer or checkpoint.

The goal filter follows master `ArticleArgs`, `FilterSql.where` and `FilterSql.articleWhere`: trim a goal,
ignore a blank one, match its exact source links, and require the same existing cited source to satisfy all
source criteria. `ListingService` reads only automation's public `SubjectService.links` and library's public
source membership port. Both listing twins run the same nine-case contract; its three added cases pin goal
semantics, combined filters, dangling links, counts, deduplication and paging. REST/MCP execution and the
generated CLI invocation are tested too. No goal-filter answer exists in the original research oracle, so
the added contracts pin the inspected master behavior. Only `--goal <value>` is added to next's help snapshot.

Next's `article lint fix <slug>` spelling is accepted in migration §6 with the owner decision 2026-12-15.
Its separate write operation, grant and guarded repair retain their existing contract evidence.

Signed commit boundaries for this follow-up:

| subject | files |
|---|---|
| Accept the article MCP refusal envelope decision (`664d172960`) | server `oracle/research/ledger.tsv`, `r17-audit.tsv`, `ResearchHandoffSuite.scala`, `ResearchOracleReplaySuite.scala`, `views/ArticlePutSuite.scala`; `rewrite/migration.md`, `rewrite/m5/r17-handoff.md`, this acceptance file |
| Restore the goal filter on article listings (`5994015ca4`) | automation-model `Goal.scala`, `GoalSuite.scala`; research-model `Listing.scala`, `ListingService.scala`; research-infra `ListingServiceContract.scala`; research-wire `Listing.scala`, `ArticleOperations.scala`; research-surface `ListControllers.scala`; server `Composition.scala`, `views/ArticleReadsSuite.scala`; CLI `CliHelpSnapshotSuite.scala`, `contract/article-help.txt`; `rewrite/m5/r17-handoff.md`, this acceptance file |
| Accept the article lint repair command spelling | `rewrite/migration.md`, `rewrite/m5/r17-handoff.md`, this acceptance file, including the follow-up validation record |

Validation uses the repository-pinned GraalVM CE 25.6.5.1 (Java 25.0.5.1), sbt 2.1.2 and product compiler
3.10.2-RC2. `sbt --server -batch` retains the scratch-database and converter environment; each test selection
uses `testOnly *`. Research infra is sequential; server retains R13's transient headless, one-suite-per-fork,
one-fork-at-a-time settings. No repository build or enforcement setting changes.

| check | suites | executed tests | result |
|---|---:|---:|---|
| root `Test/compile` | — | — | passed |
| all seven `research-*` parts, `testOnly *` | 55 | 375 | passed |
| all seven `automation-*` parts, `testOnly *` | 2 | 2 | passed; only model currently defines suites |
| `architecture/testOnly *` | 10 | 20 | passed |
| `cli/testOnly *` | 11 | 80 | passed |
| `server/testOnly *` | 112 | 986 | passed, including the enabled real converter database test |
| total | **190** | **1,463** | **zero failures, zero ignored tests** |

Every selection executed without cached test results. The converter used a temporary copy of this checkout's
`converter/app.py` and an existing prepared interpreter; no packages were installed. Its scope-stop assertion
passed. All database work used scratch `*_test` databases on `127.0.0.1:55473`; fixtures cleaned up their own
databases, and unrelated concurrently running scratch fixtures were left alone.

`scripts/enforcement/format-check.sh` passes, including the unparseable-source canary. The import audit
inspects all 14 changed Scala files with zero required changes. The four original research answer hashes and
the master CLI help hash remain unchanged; no enforcement file changes. The final validation log is
`target/r17-owner-final-validation-2.log`; formatting and import logs are `target/r17-owner-final-format.log`
and `target/r17-owner-imports.log`.

Preliminary attempts were corrected before this complete run: an in-progress compile saw
`value stated is not a member of object com.histmersion.domain.automation.subjects.Goal.Slug` and `E-FORMAT`
before the edits and formatting were complete. A formatter invocation using the shell's older JDK reported
`UnsupportedClassVersionError` (class version 67, runtime up to 66); setting both `JAVA_HOME` and `PATH` to the
pinned JDK resolved it. A transient sbt setting reported `Not found: research` until the project was referenced
as `LocalProject("research-infra")`. The final command executed all 18 requested compile/test selections and
exited successfully. No enforcement change, remaining blocker or further owner decision is needed for these
three decisions; the broader corpus/native M5 acceptance gaps above remain open.

## The M4 source writes of the four scenarios (2026-12-20)

R17 left 23 entries open on M4: the five source puts at the head of each of the four scenarios, `links.txt`'s
`lib: put zeta` and `home: put another zeta`, and `lib: rename delta (cited by walls' reasons)`. M4 W1–W3 have
landed, so `ResearchOracleReplaySuite`'s `M4 setup` test now sends each one through next on master's state before
it, compares the whole answer with master's (the new source's UID and its origin, the serving instance, named
as master's), checks the answer's UID and origin against the stored row, and compares the sources, edges, source
aliases, chunks and research rows with master's state after it (row clocks, chunk ids and the written source's
own identity left out). All 23 match; no production change was needed and no master answer or checkpoint was
changed. Ledger: **186 `same`, 65 `intended`, 176 `notYet`**; every open entry is M8's, named in
`r17-m8-handoff.tsv`. `ResearchOracleReplaySuite` 455 cases, `ResearchHandoffSuite` 3, all passing.

## M8's replays credited in the research ledger (2026-12-20)

M8's S6 and S9 replay 32 of the 176 handed-off `exchange.txt` headings through next and record them `same` in
`oracle/m8/ledger.jsonl` (the two plan rounds, applied, merges, the merge, the ledger, and the whole `home's rows`
and `lib's rows` sections, with the two earlier `review_ledgers` sections); `ResearchApplyReplaySuite` and
`DataMergePlanReplaySuite` execute them. The research ledger now marks exactly those 32 `same`: a research entry
owned by M8 may be `same` only when M8's ledger holds the same answer, line and heading as `same`
(`ResearchOracle.creditedByM8`), and `ResearchHandoffSuite` checks that the credited and the `same` sets are one.
`r17-m8-handoff.tsv` stays R17's record of what it handed over. Ledger: **218 `same`, 65 `intended`, 144
`notYet`**, all 144 M8's (S5c's imports, S7's links and mirror, S10/S11's lint and notes not yet credited there).

## M8 S8's import row replays credited in the research ledger (2026-12-22)

[M8 acceptance §73](../m8/acceptance.md#73-s8--complete-remaining-import-replay-sections-2026-12-21)
and `ResearchBundleReplaySuite` add exact credit for 20 row sections: ten each under the empty whole import
(`exchange.txt:1366`–`:1395`) and the incremental import (`:1441`–`:1469`). M8's replay ledger already records
these as `same`; the research ledger now follows it. The two empty `review_ledgers` sections at `:1385` and
`:1459` retain their earlier S9 credit. The three import result sections are only `accepted` in M8's ledger,
so they retain `notYet` here: `ResearchOracle.creditedByM8` still requires exact `same` credit by answer,
line and heading. R17's original handoff and every frozen answer remain unchanged.

`ResearchHandoffSuite` retains its exact set equality and now pins 52 M8 credits. The complete research
ledger is **238 `same`, 65 `intended`, 124 `notYet`**; all 124 open entries remain M8's.
