# R1 handoff — article records and storage reads

**Status 2026-12-11: R1 is met** on branch `m5-r1-finish`: source backlinks with the library's existence check,
`resolve` in `server.views`, cited-source records, the source-enriched view, and the library's `ArticleMentions`
and `citations.Articles` ports implemented by research. Six R1 answers are `same` and the unknown-citekey 404
`intended`; the evidence is [acceptance.md](acceptance.md) "R1 completion". The sections below are the earlier
checkpoints.

## Continuation of PR #450

R1 was **partially implemented, not accepted**, in PR #450, stacked on #447 and the separate
test-database edge #449. This continuation is rebased onto the merged library and universal E-CAST.

The article adapters now use `util.identity`, including `Referable.Recorded` for shared record fates.
Production and test compositions retain source owners and add article owners for personal operations.
The slugs operation uses the typed exchange while preserving its route, codec and permission.

The saved Postgres drafts were reviewed and resumed in the real test sources. All 15 research tests,
all 33 server suites and all five architecture checks pass under E-CAST. This includes the five service
contract cases on both twins, corrupt JSON/range and SQL NULL checks, and the complete database-backed HTTP
comparison of article slugs with pinned master. Ledger entry `articles.txt:5623` is `same`; 426 remain
`notYet`. Scratch databases were confined to port 55473. Oracle answers and checkpoints are unchanged.
Formatting and both CLI/server native builds and self-checks pass. Research rows use explicit tuple mappings;
this continuation adds no separation deferral, suppression or enforcement relaxation.

Next: integrate source-enriched article views, cited-source records, source existence checks, source
resolution and bounded source-note backlinks through the available library services. Prove the other six
R1 HTTP answers completely before accepting their ledger entries. No restored-copy, density, cross-read
or research-write proof is claimed. [acceptance.md](acceptance.md) records current evidence.

## Initial handoff (2026-12-07)

The original proposal below records the earlier checkpoint and its blockers. The continuation above
supersedes its uncommitted-work, missing-library, missing-test-database and missing-safety-policy statements.

### Proposed commits and files

1. **`Add article records and repository reads`**
   - `modules/research/model/src/main/scala/com/histmersion/domain/research/articles/`:
     `Article.scala`, `Slug.scala`, `ResearchState.scala`, `ArticleService.scala`.
     Typed article fields, kind and slug constraints, coverage filter/reason records, nullable creation time,
     provenance and stable UID, feature-private repository port and immutable memory state.
   - `modules/research/infra/src/main/scala/com/histmersion/domain/research/`:
     `articles/PostgresArticleRepository.scala` and `stored/{ArticleRow,CoverageStored,ReadingRow}.scala`.
     Load, canonical names, byte-ordered slugs, refs, article/source-target backlinks, batched UID/title
     lookup and exact unread paging. SQL names only research tables. Native text arrays preserve commas;
     inclusive periods go through the existing `PeriodDb`. SQL NULL and malformed stored shapes are distinct.
     Filter codecs use Kindlings derivation; the reasons map uses Kindlings' map API after a typed JSON-object
     shape check, so JSON `null` cannot silently become an empty map. No handwritten codec or custom config.
   - `modules/research/infra/src/test/scala/com/histmersion/domain/research/articles/`:
     `ArticleServiceContract.scala`, `InMemoryArticleServiceSuite.scala`, `ResearchFixture.scala`,
     `ResearchStoreSuite.scala`.
     Five shared service cases and four pure row/codec/constraint checks. These are memory and conversion
     evidence, not JDBC row/array laws or proof of the Postgres twin.

2. **`Wire article slugs and personal references`**
   - `modules/domain-kernel/src/main/scala/com/histmersion/domain/kernel/grant/{Permission,Granted}.scala`,
     `modules/wire-kernel/src/main/scala/com/histmersion/api/kernel/operation/Permission.scala`,
     `modules/operations/src/main/scala/com/histmersion/operations/grant/Grant.scala`: `research.read` and its
     usual registry-minted grant; no new grant-minting mechanism.
   - `modules/research/wire/src/main/scala/com/histmersion/api/research/articles/{Slug,ArticleOperations}.scala`,
     `modules/research/surface/src/main/scala/com/histmersion/domain/research/articles/ArticlesHandlers.scala`:
     one authenticated REST-only `GET /api/article-slugs` declaration and handler. The operation has Markdown
     and a stated REST-only rationale; it adds no MCP tool, CLI command or public write.
   - `modules/server/src/main/scala/com/histmersion/server/views/{ArticleReferable,ArticleReadable}.scala`:
     personal's current interfaces, through article services, including alias and stable UID/title lookup,
     unread exclusion by key/UID and exact paging. The production bookmark/note sites register the referable.
     UID/title lookup and unread projection do not load article bodies or coverage JSON.
   - `modules/server/src/main/scala/com/histmersion/server/{Composition,histmersionServer}.scala`,
     `modules/server/src/test/scala/com/histmersion/server/{TestComposition,ResearchOracleReplaySuite,OpenApiContractSuite}.scala`:
     real service injection, operation registration and the R0 replay using the scratch database's article
     service. The OpenAPI comparison records that the existing slugs route now appears in the generated
     spec (master's snapshot omits it). Other research routes remain absent; no substitute source implementation is registered.
   - `modules/server/src/test/scala/com/histmersion/server/views/{ArticlePersonalSuite,ArticleSlugsSuite}.scala`:
     personal bookmark/note titles and UIDs, rename/unread behavior, HTTP slugs versus the unchanged R0 answer
     block on controlled memory records, and permission refusals. The memory HTTP answer does not close
     the R0 database replay entry.

3. **`Record R1 prerequisites and remaining proof`**
   - `rewrite/m5/{acceptance,dependencies,r1-handoff}.md`.
   - `modules/server/src/test/resources/oracle/research/ledger.tsv`: only the seven R1 prerequisite annotations
     changed. All 427 entries remain `notYet`; answer bytes, checkpoint fixtures and every other ledger field
     are unchanged. No write is proved by a fixture.

### Stopped items and exact prerequisites

- **Library integration:** this base has no library Scala sources. The inspected lane 1 chain at
  [PR #362](https://github.com/histmersion/histmersion/pull/362) defines `SourceService.current`, `linked`,
  `known` and `InMemory`; the preceding reads include
  [PR #293](https://github.com/histmersion/histmersion/pull/293). Use that service chain once available here.
  It already moves the personal contribution interfaces to `util.identity`, whereas this base has them
  in `personal`; rehome these server adapters when integrating it. No lane 1 implementation was copied.
  Full `view`, cited-source metadata/records, controlled library fixtures, source-existence validation,
  library resolution and `/api/resolve` remain stopped. A bounded library service for source-note backlinks
  still needs coordination with lane 1. Research has not scanned or joined library tables to replace it.
- **Postgres contract provisioning:** `research-infra` lacks both `TestDatabase.settings` and
  `TestDatabase.sharedWith("util-database-infra")`. Compilation of the drafted twin failed with:
  `value TestDatabase is not a member of com.histmersion.util.database` and `Not found: TestDatabase`.
  `project/enforcement/PartExtras.scala` provides those settings to personal, library and catalogue, but not
  research. The needed prerequisite is an enforcement-only PR adding the corresponding research-infra
  case, following library's existing provision. This lane did not edit it or implement a replacement fixture.
  Drafts are preserved only under `target/r1-blocked-postgres/` for the coordinator: `PostgresArticleServiceSuite.scala`,
  `PostgresResearchStoreSuite.scala` and `ResearchFixture-with-postgres.scala`. They are outside delivery,
  uncompiled and unverified, not ignored suites or proof. After the prerequisite, resume those tests in the
  proper test source directory; the fixture draft replaces `ResearchFixture.scala`. Its SQL mutations are
  test setup only. Check it before relying on its results.
- **Safety-policy ancestry:** this base's `Flags.scala` enables capture checking, but has no separation flag;
  its rules also predate universal E-CAST. Integrate the policies from
  [PR #419](https://github.com/histmersion/histmersion/pull/419) and
  [PR #426](https://github.com/histmersion/histmersion/pull/426) through the coordinator's normal chain.
  Written feature code is cast-free and uses named same-type/Boolean arguments. Compilation on this base
  is not evidence that the requested separation/E-CAST policy has run. No flag, allow-list or suppression changed.
- **Oracle acceptance:** `articles.txt` lines 5623, 5633, 5651, 5654, 5669, 5678 and 5694 remain `notYet`.
  The slugs route is ready in the database composition, but has not replayed there. The other six entries
  still need the real library service/composition. Do not mark any of them `same` until its complete answer
  passes the R0 harness and its relevant twin contracts. This also leaves real-corpus/read-density proof open.

No new migration difference or behavior decision is proposed. Coordinator action is needed on the prerequisite
chains and test provision, plus agreement with lane 1 on bounded source-note backlinks. These are not requests
to loosen any rule. No tests claim fixtures prove writes.

### Validation

Compilation passed for research model/infra/wire/surface and server. The nine memory/stored checks,
41 selected server tests (including the four new personal/slugs tests), six operations suites and five
architecture tests passed, with zero ignored tests. The final slugs OpenAPI comparison records its added
documentation: master serves this endpoint in the oracle but omits it from its OpenAPI snapshot. Format
checks and the unparseable-source canary passed; untracked sources were checked explicitly. All four answer
hashes match, and all 427 ledger statuses remain `notYet`. These are not database or full-milestone proof.

The initial attempt to start sbt inside the sandbox could not create
sbt's staging `plugins` directory under the user config (`Operation not permitted`). The required `sbt --client` compile
was rerun with the existing sbt approval and succeeded. No database variable was set. Metals MCP is not
available in this session; compile errors came from sbt. Master behavior was read through read-only git;
master Scala code was not copied into these sources.

### Coordinator Postgres commands

First land the research test-database provision and resume/compile the drafted Postgres suites; absent suites
must not be mistaken for passing tests. Use only a disposable `_test` database on port 55473. Start this
worktree's sbt server with the database URL in **the server environment**, since the client drops its own environment:

```bash
HISTMERSION_TEST_DB_URL=jdbc:postgresql://127.0.0.1:55473/histmersion_test sbt --server -batch "research-infra/compile; research-infra/testOnly *PostgresArticleServiceSuite *PostgresResearchStoreSuite; server/compile; server/testOnly *ResearchOracleReplaySuite *OracleAnswerSuite"
```

For an already configured server:

```bash
sbt --client "research-infra/compile; research-infra/testOnly *PostgresArticleServiceSuite *PostgresResearchStoreSuite; server/compile; server/testOnly *ResearchOracleReplaySuite *OracleAnswerSuite"
```

After the library/personal/identity prerequisites and remaining R1 routes land, replay all seven entries, update
only proven entries to `same`, then run full `research-infra/test`, `server/test`, `architecture/testOnly *` and
`bash scripts/enforcement/format-check.sh`. The slugs memory HTTP test is not a substitute for that replay.
