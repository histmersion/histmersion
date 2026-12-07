# M5 plan: Research (written 2026-12-07)

The M5 row of `../roadmap.md`: articles (all operations), versions, coverage, review state, check and lint,
export and import, the `/article` pages; `research-verified`: coverage and critique pairing. Acceptance:
`oracle/research/*`, read and write equivalence, `CliHelpSnapshotSuite`'s `article` lines, and the pairing proof.
The roadmap's dependency is M4; the read services, fixtures and pure decisions can start before all of M4 lands
(§3). M8 consumes research's data contribution; M9 consumes its article and checking services.

This follows the slice-and-proof format of `origin/m4-checks:rewrite/m4/plan.md` and
`origin/m6-plan:rewrite/m6/plan.md`. Each slice below is sized for one agent session and one PR into
`next` (R9a–c, R10a–b and R15a–b are separate sessions; R9/R10/R15 refer to those groups); it carries its inventory lines, its named oracle steps, contracts on both twins, and any proposed
`../migration.md` §6 differences. The implementation lane records actual evidence in `acceptance.md` beside this
file. No slice is complete on compilation alone. This is a plan, not an acceptance record.

## 1. Sources, ownership and boundaries

Behavioural sources, read on master rather than copied as Scala:

- `AGENTS.md`'s `domain.research` row; `ResearchWiring`, `ResearchState`, `ResearchData` and `ResearchExchange`.
- `domain.research.articles`: `ArticleService`, `ArticlesControllers`, `ArticleSearch`, `CoverageService`,
  `ArticleRepo`, `CoverageRepo`, `CritiqueRepo`, `ArticleCheckRepo`, `ArticleSourceReferrer`, `ArticleCitedSources`,
  `ArticleReferable`, `ArticleReadable`, `ArticleNote`, `ArticleMirrorNote`, routes, tools and `PageBuilder`.
- `api.research`: article inputs, views and Markdown; coverage, `Critiques`, `CritiquePairing`, critique reasons
  and review records. `ReviewArticle` supplies draft checks; `ArticleReviewStatus` and `ReviewLedger` supply
  review presentation and stored history. Their workflow execution belongs to M9.
- `ResearchOracleSuite` and its four files under `modules/server/src/test/resources/oracle/research/`;
  `ArticleServiceContract`, `ResearchStoreSuite`, `ArticleRepoSuite`, `ArticleSqlSuite`, `ArticlesHttpSuite`,
  `ArticleQuerySuite`, `ArticleCoverageHttpSuite`, `ArticleReviewHttpSuite`, `CritiqueReasonsSuite`,
  `ArticleNoteSuite`, `ArticlesSuite`, `ArticleLinksSuite`, `ArticleEditsSuite`, `ArticleCoverageSuite`,
  `CritiquesSuite`, `CritiquePairingSuite`, `ArticleReviewStatusSuite` and `ArticleReviewViewSuite`.
- `../inventory/`, `../design/{modules,features,persistence,verification,web,agents,dependencies}.md`,
  `../migration.md` and the safety spike on `origin/spike-safety` (§1.2).

The research oracle files on the inspected `origin/master` (`097d9e7d49180b4add395f3e21a9276f6ea7ffd6`)
are byte-identical to `4bbd94b98`'s. Pin the latter for answers, as M4/M6 do. All oracle names below are relative
to `modules/server/src/test/resources/oracle/`; line numbers refer to that pin. The step heading, not its line
number, is the durable identifier.

### 1.1 What research owns

| table or stored shape | responsibility |
|---|---|
| `articles`, including `coverage_filter` and `coverage_reasons` JSONB | R1/R6/R7: records, whole writes, patches; R3: coverage reads; R15: note import |
| `article_links` | R1/R6/R7: derive from the body, replacing old links; R9: retarget on rename and source-referrer callbacks |
| `article_versions` | R6/R7: snapshot the replaced body and summary atomically; R8: history reads; R9: move/delete history |
| `article_aliases` | R9: old slugs, identity contribution; M8 carries them in exchange |
| `article_critique_reasons` | R7: canonical directed source-pair reasons and attribution; R4: checklist reads; R9: rename/delete behaviour |
| `review_ledgers.ledger` | R10: stored shape and reads, missing versus corrupt distinguished; R9: article rename/delete; M9: review workflow mutations |
| identity's `uid_aliases`, `alias_tombstones`, `tombstones` | reached through `util.identity`, never research-owned SQL; R9 proves article identity and deletion effects |

No schema change is planned. Adopt V109–V116 byte-identically, decode every existing row and JSONB shape without
fallback, preserve UIDs, creator/provenance and inclusive periods. A refusal on the restored corpus is a
`../migration.md` §3 report for the owner, not a row skipped or silently repaired. Do not introduce a revision
column or any other migration for the cut-over; a needed data repair follows the current-app process in §3,
and a later schema change follows the post-rollback V117+ process.

Use the generated `research-{model,infra,wire,surface,config,verified}` parts. Feature packages are `articles`,
`articles.review` and, when M9 builds them, `workflows`. Services own transactions; repositories take their
transaction and stay feature-private. Each service has `Implementation` and `InMemory`, sharing one immutable
`ResearchState` through an `AtomicReference`; failure publishes no state. The same contract suite runs on both,
including links, versions, aliases, ledger movement and trigger effects. Master's reduced twin (no stored
sources) is not sufficient proof of cross-area behaviour: supply controlled lower-area services to both twins.

Research may call lower areas' model services, but its infra cannot join their tables or reach their repositories
(`../design/modules.md` §3, E-TABLE). In particular:

- The library owns source lookup, citekey/short-form resolution, filter selection/count/membership, source
  references and disagreement edges. R2/R3 use library-owned read services for these; source SQL stays in the
  library. Fix any missing public read port with its owner before the dependent slice, with a contract for exact
  totals, ordering and bounded reads. Do not transplant master's cross-area `CoverageRepo`/`ArticleRepo` SQL.
- Research implements M3's `ArticleMentions` and M4's article-citation/referrer ports; the composition registers
  them. The library never imports research. Mixed `/source`, `/resolve`, event/place cards and page models are
  assembled in `server.views` through services.
- Catalogue supplies article event leads through its service (M6). Review manager facts, runs/steps, goal links
  and approvals come from automation-owned read services, joined with research's ledger in the composition
  (R10). Research must not reproduce master's SQL over `manager_items`, `agent_steps`, `jobs`, `goals` or approvals.
- Files cross `util.storage`; parsing/rendering a note is separate from reading/writing a mirror tree. File/process/network I/O
  is outside transaction brackets. All writes use the maintenance permit and the operation's grant.

### 1.2 Safety policy applied to M5

Use `origin/spike-safety:rewrite/spikes/safety.md` (inspected at
`2c1416e25cca4dc43d94e23332e4a162c535cefa`), especially §§1–7. Its experiments support the following slice
requirements; they do not prove that a proposed flag or SPI migration has already landed on `next`:

- **Separation checking:** use the generated part/library policy for compatible research model, wire, surface
  and composition code, in addition to capture checking and strict warnings. Magnum's inline `IArray` derivation
  is a known infra blocker; explicit-null/Kindlings compatibility remains its own gate. Any flag-policy change
  needs an enforcement-only PR and compatibility canaries before feature code depends on it. No per-file flag
  bypass, suppression, nightly switch or local replacement for Kindlings/Hearth. Fix blockers upstream.
- **State and transactions:** keep immutable records and atomic publication, E-MUTABLE, transaction evidence,
  `Detached` and the supported scope/fork restrictions. Separation does not make Java atomics transactional or
  prove race freedom. R7/R9/R12/R13 test rollback and lost races explicitly. Do not introduce `update`/`consume`
  syntax until the formatter supports it, or add that syntax to source shared with Stainless's compiler.
- **E-CAST:** new research source and tests contain no written `asInstanceOf`, `isInstanceOf` or unchecked type
  patterns, including YAML readers and link classification. Use typed ASTs, ADTs and checked pattern matches.
  Casts produced by derivation are distinct from written casts, but Scala's unchecked warnings remain fatal.
  Universal E-CAST adoption waits on the existing boundary-adapter migration and its enforcement-only PR; M5
  supplies cast-free code from the outset and never creates an exception or a homegrown cast macro.
- **Safe plugins:** M5 adds no plugin or provider. Research services and the server are authority-bearing host
  code, not candidates for blanket `safe`. M4's fetchers and M9's AI providers retain guard/time budget,
  manifests, attenuation, grants and PluginScan. Safe first-party plugins additionally need honest retained
  capability types in the SPI, an approved trust policy and upstream support; `safe` does not imply separation,
  explicit nulls or E-CAST. Do not add `@assumeSafe` to research, libraries or SPI companions. Loading an external
  jar is not proof of its source safety, and a bytecode `checkcast` ban is not E-CAST.

These requirements supersede the old claim in the design that separation needs a nightly; they do not authorise
loosening enforcement. A rule/design conflict goes to the owner in the M5 issue with the proposed change.

## 2. Slices and their proof

Each row is one session's scope. R0 establishes the replay ledger; later rows change its named steps from
`notYet` to `same` (or to `intended` only with an owner-decided `../migration.md` §6 line). Fixture-backed reads
prove reads; they never stand in for the write that created their fixture. Operations have one declaration,
typed input/output, permission, documentation and Markdown, projected to the existing REST/MCP/CLI surfaces.
Creating descriptors state their idempotency rule; writes state their revision/precondition policy. Repeated
requests are tested for their effects on versions as well as the current row. Permission refusals and generated
OpenAPI/MCP/CLI differences are checked as each operation lands; changed retry/history behaviour needs a §6 decision.

### 2.1 Storage, reads and decisions

| slice | scope | proof it must pass |
|---|---|---|
| **R0** oracle harness and dependency ledger | Copy the four answer files unchanged; build `ResearchOracleReplaySuite` over HTTP against next's composition on scratch `*_test` databases. Extend the existing master-fixture tool to capture research scenarios at their read checkpoints, including the pre/post-rename states and review fixtures. Record each step's owner, prerequisites and status, including all M8 sections (§4). Draft the pairing-scope decision in §2.3 for the coordinator to take to the M5 issue. | Every step and final row section of all four files is accounted for; fixture generation is reproducible on pinned master, never hand-written SQL. The harness executes with named `notYet` steps, not ignored suites. No assertion claims a fixture proved a write. |
| **R1** article records and storage reads | Model records, constraints, repository port, Postgres row/stored shapes and `ArticleService` twins for load/view, canonical/slugs, refs, source backlinks and cited-source records; `ArticleReferable`/`ArticleReadable` contributions to personal. Library resolution supplied as a service, including controlled source fixtures for the memory twin. No public writes yet. | Read cases of `ArticleServiceContract`/`ResearchStoreSuite` on both twins; row/codec laws, real array values containing commas, inclusive period bounds, missing/corrupt stored shapes. `articles.txt`'s `article slugs` (5623), source `backlinks` (5633–5668) and `resolve` (5669–5699), via the composition's views. Personal unread/bookmark/note contracts cover article titles and stable UID resolution. |
| **R2** list and get surfaces | Article search/list with kind, title, body/summary FTS (`text`, including an unfinished word), and articles citing sources selected by library `q`, tags, topics, status and period; exact total with limit/offset and unique final sort key. Get full/brief, case normalisation, source/article backlinks, source precedence, aliases, unique short citekeys, dangling and escaped wikilinks. Batch lower-area reads; preserve brief's cheap path. | `articles.txt`'s GET/get_article/list_articles steps (844–2969): all parts (`all`, body, summary, coverage, cited, backlinks, body,cited), unknown part, uppercase slug, 404, all list filters and paging. R3/R4/R10/R12 own the unfinished coverage/badge/formatting fields; R0 records these dependencies per step, then compares the whole answer when ready. Port `ArticleSqlSuite`, `ArticleQuerySuite`, `ArticleLinksSuite`; exact total and deterministic ordering on both twins; read equivalence (§5). |
| **R3** coverage | `CoverageService` twins over library filter/count/membership/edge reads, normalised recorded filter and extra searches; pure partition into cited, not-used with reasons and cited-outside; statuses, capped `checked` versus exact `total`, drift (unplaced/reason-for-cited/reason-outside), generated Not used and Method sections. Strip generated blocks and exclude hand-written Not used from citation counts. Wire coverage reads and `get_article`'s coverage part. | `articles.txt`'s `GET coverage of zr_walls/harbour/kings/nothing` and both `tool article_coverage` steps (4870–5158); full get/put answers' coverage fields once writes land. `ArticleCoverageSuite` and `ArticleCoverageHttpSuite` cases, including empty/cleared filter, cap boundaries and extra queries without a filter; coverage contracts on both twins and bridge laws. Catalogue event-lead integration is an explicit M6 handoff (§3). |
| **R4** critique checklist and pairing inputs | Preserve master's directed `challenges`, `refutes`, `updates`, `superseded_by` pairs touching a cited source; group kinds, exclude self edges, stable pair order, addressed/reasoned/open precedence and ranked bearing pairs, with or without a filter. Extract prose units (headings/fences/Not used excluded; list items/table rows separate), canonical citations, author-name/year evidence, ambiguous/shared-name cases and mechanical-repair candidates. Keep text/regex processing outside verified code. | `articles.txt`'s walls coverage/checklist before and after `patch zr_walls: critique reasons` (4051) and coverage (4870); `lint.txt`'s `lint article-critique-pairing` (524) and its unchanged judged hit after fix (1060). Re-express `CritiquesSuite`, `CritiquePairingSuite`, `CritiqueReasonsSuite`, including the live Achilles excerpt, wrong-year and shared-name negatives, CRLF, aliases and unique short forms. The positive mechanical-repair tests are essential: the oracle's named fix adds zero citations. |
| **R5** verified pairing decision and bridge | After the owner resolves §2.3, put the agreed finite decision in `research-verified`, taking opaque source/unit tokens, typed edge kinds and precomputed name/year/citation evidence. Prove the agreed uniqueness, eligibility and maximality/completeness properties; connect the model's actual checklist/repair decisions through a small tested bridge. No alternate unverified production algorithm. | M-VERIFY: all VCs valid and termination proved, cache off in CI/integrity; no unknown/timeout accepted. Product compile and native image use the same source's product bytecode. Generated bridge laws compare the shipped decision with an exhaustive small reference model (duplicates, self edges, multiple kinds, reciprocal edges, aliases collapsed, shared names, ties, empty inputs and several eligible partners). Re-run R3/R4 oracle fields; do not mark pairing proved while §2.3 is unresolved. |

### 2.2 Writes and user surfaces

| slice | scope | proof it must pass |
|---|---|---|
| **R6** whole writes | PUT article and `put_article`: create/replace all fields, slug/kind/title/period checks, inferred summary, tags/regions, filter/reasons, creator and stable UID. Strip exported generated sections. Replace body links and save the old body/summary on replacement in the same transaction. Use M4 W4's formatting rules for strict errors and non-strict issue responses. | `articles.txt`'s `put walls/harbour/index/kings/lost` (238–692), every `put refused` (693–820), `tool put_article` and its refusal (821–843); `put messy` (5387) is R12's fixture write replayed through this operation. Research setup puts in `links.txt`/`exchange.txt` (239–572) and `lint.txt` (238–447). Whole answers wait for their R3/R4/R10/R12 dependencies. Whole-write contract on both twins, refusal changes nothing, replacement creates exactly the expected version; write equivalence. |
| **R7** patch | Title, summary, body, append (whole and named section; missing section refusal), tags add/remove/replace, regions, period, open kind vocabulary, filter set/clear and merged/removed coverage reasons. Critique reasons validate both source keys, canonicalise aliases, preserve attribution and clear with empty text; critique-only patch has master's version/token behaviour. Atomic compare-and-set on stored `updated_at` for `ifUpdatedAt`; strict gate checks the actual merged result in the write decision. | All patch/tool steps (2970–4676), including stale, malformed/current token, strict, unknown key/kind/article, and old-slug patch (5945). `ArticlePatchesSuite`'s CLI input behaviour and pure `ArticlesSuite` cases; contract on both twins, including two writers racing and all-or-nothing row/links/version/reasons. Write equivalence includes every field, absent versus empty, no-op and failed patches. |
| **R8** versions | REST versions/version and MCP `article_versions`/`article_version`, canonical article lookup, newest-first limit of twenty, summary preview, word counts, full historical body and both timestamps, distinct unknown-article versus unknown-version refusal. Creation itself has no replaced version. | `articles.txt`'s `GET versions of harbour`, first/unknown version, unknown article and both version tools (4677–4869); exactly fifteen listed harbour versions at that checkpoint. Extend both twins' contracts with more than twenty writes, equal timestamps and deterministic ID tie-break, replacement PUT, critique-only patch, and preservation of old text. |
| **R9a** article rename | Rename an article through its service and identity alias contribution: validate taken/invalid/unknown/same/alias targets, keep old slugs, move links/versions/reasons/ledger, rewrite body/summary wikilinks and save affected articles' replaced text. Preserve UID and personal reference resolution. | `articles.txt`'s pre-rename rows (5748), `rename walls` and all refusals, old-slug GET/PATCH and index after rename (5806–6256). Rename chains and rollback contracts on both twins, including aliases, ledger movement and historical text; write equivalence including identity/personal effects. |
| **R9b** article delete | Delete canonical/old-slug article via identity over REST/CLI (preserve the deliberate absence of an MCP delete tool); clean its versions, outgoing links, aliases, critique reasons and ledger, record tombstone, and apply personal's referential policy. Do not silently rewrite other articles' historical text. Register/finish `ArticleReferable` and `ArticleReadable` with personal. | `articles.txt`'s `delete the citing article` and `delete it again` (6419–6438), owned-row/tombstone assertions (6467). Both twins' delete and G102 personal contracts: missing article, alias deletion, cleanup and refusal rollback; write equivalence. R9c supplies the surrounding source-delete scenario. |
| **R9c** source referrers and mentions | Implement/register `ArticleSourceReferrer`, M3's `ArticleMentions` and article citations for acquisition. Source rename retargets body/summary/reason keys, graph and expected versions inside M4 W3's transaction. Source delete reports article blockers (no override), cleans coverage reasons where allowed, and preserves master's report counts. | `articles.txt`'s `rename alpha`, walls after it (6257–6401), `delete eps refused (cited)` (6402), final `delete eps` (6439) and final rows. Reopen every research-dependent `library/referrers.txt` step: rename/rename-back/short/anchored/body/summary/reason cases, refusal even with cascade, reason cleanup and version rows. Cross-area contracts on both twins, forced callback failure rolls back the source and research changes together; write equivalence. |
| **R10a** ledger reads and review derivation | Ledger stored shape/read service with twins; distinguish missing from corrupt. Model manager facts and derive unreviewed, queued, in-review with round, stopped/failed, majors-open and passed; cancelled item falls back to ledger. Preserve run/round ordering, closure/rejection/reopen/defer details and waiting approvals. Define the required automation-owned read projection before R10b. | `ArticleReviewStatusSuite` and `ArticleReviewViewSuite` behaviour, ledger row/codec laws on both twins, nonempty/malformed restored ledger reads and deterministic history ordering. `articles.txt`'s empty review payload (5159) is a golden view fixture, not sufficient proof by itself. |
| **R10b** review facts integration and surfaces | Land the minimal read-only projection of existing manager items, run starts/steps, goal links and approvals in automation's own parts, through a dependency PR coordinated with that owner. Compose it with R10a's ledger service; batch facts for list badges; REST/MCP review and page model. This work needs no engine, AI provider or workflow execution. | `articles.txt`'s two review GETs and `tool article_review` (5159–5203), plus list badges. Port the nonempty `ArticleReviewHttpSuite` fixture: three findings over two runs, round 2 active, one open major, goal and approval on REST/MCP/list/page. Both twins' projection contracts and restored-copy read equivalence; missing adapter blocks this slice, not a reason to return empty facts until M9. |
| **R11** check a draft | Read-only check service shared with M9's future fixer validation: exactly edits or body, existing body for edits, new whole draft allowed, explicit/default/stored kind, replace/insertBefore/insertAfter/delete with normalised whitespace and sequential anchors, missing/ambiguous anchor reported and skipped. Prose/citation/formatting checks and generated-section policy match master; no version, timestamp or ledger write. | `articles.txt`'s every `check …` and `tool check_edits` step (5204–5386). `ArticleEditsSuite` and `ReviewArticleSuite`/`ReviewCritiqueSuite` behavioural cases, including index exemptions, filler, citations and ambiguous anchors. Contract on both twins; DB/state snapshots before/after prove no writes even for partial success. M9 calls this service, not a second checker. |
| **R12** article formatting lint and repair | Consume M4 W4's shared `library.formatting` rules with article body/summary context and page-equivalent link resolution. GET lint, POST lint/fix and CLI `article lint --fix`; guarded repair through article patch preserves version/link behaviour, re-lints, and refuses a lost race. Finish full-view formatting fields and strict write gates. | `articles.txt`'s `put messy`, `lint messy`, `lint/fix messy`, `lint messy after`, `lint unknown` (5387–5494), and strict PUT/PATCH refusals (807, 4525). Shared-rule cases cover warnings versus errors, malformed/escaped links and unknown targets. Contract on both twins: repeat fix idempotent, no safe repair means no write, concurrent edit wins. R6/R7 strict and non-strict answers replayed in full. |
| **R13** corpus research checks | Register six checks in master's order: dangling-article-links, article-filler, article-uncited-paragraph, article-thin-summary, article-critique-pairing, article-markdown. Only mechanical critique pairing is a corpus safe fix, `WhenNamed`, rank 80; preserve judged hits, guarded writes and counts. Article formatting repair remains R12's explicit operation. | `research/lint.txt` end to end through a test-side runner (§4), including each named rule/fix/after, aggregate reports and final rows. Global unrelated rule rows/counters are compared with the relevant contributions supplied, or separately named M8 steps. Positive mechanical repairs from R4, shared-name/no-other-citation negatives, stale-token skip, no-op and idempotence; contracts on both twins. `lint fix (every safe rule)` must not opt into a `WhenNamed` repair. |
| **R14** article note export | One note renderer for REST export, MCP `export_article`, CLI export and the future mirror; stable frontmatter order/quoting, body, filter including extra_queries, reasons, and marked generated coverage block. Export follows old slugs and returns the same 404. Pure render first, no mirror filesystem runner. | `articles.txt`'s `export zr_walls/index/nothing` and `tool export_article` (5495–5622); `ArticleNoteSuite` render cases, generated sections from R3, and byte comparisons with master's notes on the restored corpus. The same renderer supplies `links.txt`'s five mirror-note bodies to M8. |
| **R15a** note import | POST import using M4 W5's `boundary-yaml` reading half and D21's existing decision; text plus optional slug/kind fallbacks, frontmatter precedence and legacy question/topics/cultures mapping. Missing frontmatter refusal, stale mtime skip unless force, old-slug refusal, strict formatting and generated-block stripping; write via R6's atomic service. | All four import steps (5700–5747); `ArticleNoteSuite` parse cases and export→parse→put laws over every article exported from the restored copy (inventory baseline: 1,315, record the actual count). Include BOM/CRLF, scalar/list frontmatter, inverted note period bounds, malformed filter, missing frontmatter, old slug and force/strict combinations. Write equivalence and master reads of next-imported notes/rows; any changed legacy parsing refusal needs a §6 decision. |
| **R15b** CLI note/file projections | Complete the descriptor-driven file commands: `article put file.md` deliberately forces a single note import, then shows formatting; `article export dir` gets all slugs and writes `<dir>/<kind>/<slug>.md`; `article import dir` visits top-level and one-level child Markdown notes in order, skips sources, derives filename/kind fallbacks and sends mtimes/force. Patch file/JSON/flag precedence, repeatable reasons and filter flags, and check edits/body-file (drop frontmatter for the body draft) use shared CLI runtime machinery and `util.storage`, never research model/infra imports or per-command HTTP code. | CLI fixture tree round-trip compared file by file with master; plural kind directory fallback, top-level index, frontmatter override, missing paths, partial import/export failures, imported/skipped/failed progress, and explicit-put force versus safe import. `ArticlePatchesSuite` plus scripted-server CLI contracts; all article help/option lines unchanged or covered by an owner-decided §6 line. If generic file projections are missing, land the platform dependency first rather than bypassing the generated CLI. |
| **R16** server article pages | `server.views` assembles `/article/{slug}`, `/article/index`, fragments, `/articles` redirect, old-slug reads and missing article; wikilinks, backlinks, numbered Sources cited with statuses, generated coverage, formatting notices and review display. Search marking touches text only. Use existing typed/sanitised Html and CSP, batched link lookup, shared CSS/build identity. | Every `articles.txt` page step (6533–6617): full, fragment, fragment with q, old slug, index with dangling target, full/fragment 404, redirect. `pages/pages.txt`'s `article page` (90) and `article page, no review, nothing cited` (113); nonempty R10 review page. Hostile Markdown/unsafe URL and text-only highlighting cases; no GET writes; read equivalence and latency measurement on restored density. Recheck `/source` article backlinks after R9. |
| **R17** M8 contribution handoff and M5 audit | Gather research tables/counts, alias contribution, checks/safe fixes and note renderer in `ResearchData`, registered once in the composition's owner order. Give M8 the typed article/version/alias export/import and relink requirements in §3; pin golden payloads, contract fixtures and exact pending steps. Run the research CLI help/surface audit and aggregate M5 evidence. | `CliHelpSnapshotSuite`'s full `article` subtree and inventory mapping (§6); data/alias registry research entries; all M5-owned oracle steps `same` or owner-decided `intended`, all contracts/laws/proofs and §5 evidence recorded. `exchange.txt`/`links.txt` bundle/merge/mirror steps are still explicitly M8-owned until executed there; an isolated payload test is not a completed merge replay. |

### 2.3 Pairing proof: resolve the specification before R5

**Decided by the owner (2026-12-07):** today's behaviour is right and the specification is corrected. R5 proves what
the app does: every relevant directed disagreement between cited sources is listed exactly once, with no self pairs,
in a stable order, and every such edge is covered; a source may appear in several pairs. `../design/verification.md`
§3.1's "each source is paired at most once" is replaced accordingly (R5 makes that edit); the oracle answers stay as
they are.

`../design/verification.md` §3.1 requires “each source is paired at most once” and a maximal pairing. This is
not master's critique checklist. In `research/articles.txt`'s `put walls` and `GET coverage of zr_walls`, the
three pairs are beta→alpha (`challenges`), gamma→alpha (`superseded_by`) and gamma→beta (`refutes`). Alpha,
beta and gamma each occur twice. `Critiques.build` enumerates relevant directed pairs; `CritiquePairing.hits`
deduplicates a missing work within a prose unit, not globally across the article. A one-to-one matching would
drop disagreements and fail these answers.

R0 prepares this example for the owner in the M5 issue. Proposed clarification: prove uniqueness of each
canonical directed checklist pair and each `(unit, missing source)` repair, pair eligibility and completeness
over eligible candidates; retain addressed-before-reasoned-before-open and the mechanical-repair conditions.
If the owner instead means a separate one-to-one coverage decision, specify its input, eligibility rule,
tie-breaking, production caller and maximal (not necessarily maximum-cardinality) property separately; it
cannot replace the checklist. If visible behaviour changes, list it in `../migration.md` §6 before changing
an expected answer. This plan does not decide either interpretation or weaken a rule.

The agreed R5 contract must state precisely which domain is quantified over: all eligible checklist edges,
repair candidates per prose unit, or an explicitly separate matching. Prove uniqueness, soundness and the
agreed maximality/completeness, not just output length or absence of duplicates. Text/name/Markdown analysis
and corpus iteration stay outside Stainless; the bridge carries the finite evidence the proved decision uses.
Public verified functions are total, have postconditions and no public preconditions; specs use StaticChecks,
and there are no axioms, externs, suppressions or unchecked results. Follow the actual standalone verification
task described by `../design/verification.md` §7's outcome, not its superseded check-project sketch.

R5's one-session allowance is for one resolved decision and its bridge. If it cannot be proved within the M5
allowance (roadmap: 0.5–1 lane-week for verification), return the concrete cost/specification to the owner (D23).
Other independent slices can continue; M5 cannot claim its pairing acceptance until the decision is resolved
and the proof passes.

## 3. Order and where slices meet

The table gives the default order for one lane. Dependencies, rather than a requirement to finish all of M4,
determine when work can begin:

```text
R0 → R1 → R2 → R3 → R4 → R5 (owner's pairing decision)
          │         │     │
          └─────────┴─────┴─→ R6 → R7 → R8 → R9
          │                    │           │
          ├→ R10               ├→ R11      ├→ R16
          │                    ├→ R12 → R13│
          └────────── R3 + R6 ──→ R14 → R15┘
                                      all → R17 → M8 integration
```

R5 is required for pairing acceptance, not for unrelated storage and operations. R6/R7 can proceed while the
owner settles R5, but may not bypass a failing proof with a second implementation. Full oracle answers close
only when their coverage, critique, review and formatting dependencies have landed.

| meeting point | required handoff and what may run early |
|---|---|
| **M3 reads → R1–R4** | Agree on source refs, canonical/unique-short resolution, filter counts/membership and edge reads, plus `ArticleMentions`. R0 fixtures permit all research read and pure work before M4 writes; final full scenarios replay the real source setup writes after W1/W2. No dependency on ingest, OCR, fetchers or collections. |
| **M4 W1/W2 → R6/R7 and full replay** | Source puts, edges, source-note article mentions and later source changes are real integration steps, not fixture substitutions. R1/R2 already expose research's side; R6/R7 never write sources or edges directly. |
| **M4 W4 → R6/R7/R11/R12/R13** | One shared formatting implementation in `library-model` (`library.formatting`), with article context supplied by research. Pure article write/storage contracts may start earlier; strict/full response acceptance waits for W4. Do not fork master's research prose lint or add a reverse dependency from library to research. |
| **M4 W3 → R9** | SourceReferrer transaction contract, report counts, alias keys, text retargeting and delete refusal/cleanup. R9's article rename/delete contracts can start with controlled identity/personal services; real source-rename/delete/referrers replay waits for W3. Acquisition's article-citation port is registered here as well. |
| **M4 W5 → R15** | Reuse the adopted YAML boundary, not a second parser decision. D21 covers articles as well as sources: test existing article notes, legacy frontmatter and native image. R14's renderer can start before W5. A gap goes upstream under D20. |
| **M6 → R3/R16** | Catalogue article-event leads use canonical cited/filter sources and article period. Empty leads in the crafted research corpus are not proof for real linked events; use M6 evidence fixtures and restored-copy cases. Record nonempty integration cases until the catalogue service lands. |
| **Automation read seam → R10a/R10b** | Agree on batched manager facts, current snapshot round, run starts, linked goals and waiting approvals. R10a builds the derivation and real ledger reader; R10b lands the minimal automation-owned read adapter now. M9 consumes this seam when it builds the engine. Deferring the adapter to M9 would make the milestone dependencies cyclic; M5 review acceptance requires its real restored-copy proof. |
| **M5 → M8 lint** | R13 contributes checks and `WhenNamed` safe fix/rank; M8 owns `/api/lint`, `/api/lint/fix`, generic Markdown lint, global limits/suggestions, orchestration, unrelated fixes and counters. Re-run `research/lint.txt` over M8's actual runner when it lands. |
| **M5 → M8 mirror/seed** | R14/R15 supply the exact note codec, path placement `wiki/<kind>/<slug>.md`, staleness/old-slug rules and generated-block markers. M8 owns server mirror traversal, file writes, cleanup after rename/delete and seed orchestration; R15b owns the existing client-side article directory commands; replay `links.txt`'s five mirror notes there with the same renderer. |
| **M5 → M8 exchange** | Preserve `Article`, `ArticleVersion` and article aliases, whole/since clocks, stable UIDs, version-body blobs with hash/length, alias-before-link derivation ordering and source-before-article import. M8 owns `ArticlesCarried`/`ArticleBundleRepo`, `ArticleMergeRules`, `ArticleVersionMergeRules`, `ResearchPlan.relinked` and their apply orchestration, implemented in research's parts against util.data's interfaces. R17 supplies contracts/goldens; M8 proves whole/incremental import, conflicts, ledger and source relinking. Do not assume critique reasons or review ledgers are carried merely because research owns their tables; match master's payload explicitly. |
| **M5 → M9 workflows** | Keep article reads/writes, coverage/filter reach, open critiques, draft checks and ledger types reusable. M9 registers review-article, compile-article, infer-filter, propose-articles, review/seed managers, article-filter approval, objectives and the three research agent tools with role grants. The review endpoint does not execute a review or call an AI provider. |
| **M5 → M10/M11** | M5 owns server `/article` pages and wire operations. M10 owns Articles lists/modals/windows, Explore's Articles tab and Research screens; M11 owns CLI/reference/user-guide and skills packaging. New article help and generated descriptors remain M5 acceptance; do not mark those later UI/docs inventory lines done. |

**What can start before M4 fully lands:** R0–R5, R8's fixture-backed history reads, R10's ledger/presentation
work, R11's pure edit checks and R14's renderer. R6/R7's storage contracts can start too, with strict/full answer
closure waiting on W4. Only specific integration points wait on W1/W2, W3 or W5; M4's acquisition tail does not
block research implementation. This is a scheduling refinement, not removal of the roadmap's final M4 gate.

## 4. Oracle replay ledger

Run the scenarios as written, over authenticated HTTP for REST/MCP/pages and the generated CLI for CLI checks,
on the test cluster (55473), never on the live database. Reuse M3/M4's fixture generator and replay normaliser.
When a dependency is absent, generate a checkpoint fixture by executing pinned master's scenario on a scratch
database and dumping the relevant rows; retain the exact sequence and record the step still owed. Do not load
one final-state dump for every earlier read. Source setup steps (the five `put alpha` through `put eps`) belong
to M4 and are fixture-backed only until its real writes replay.

| file/sections | closes in M5 | closes with another milestone |
|---|---|---|
| `research/articles.txt` (6,683 lines) | R1–R16 own all research writes, reads, refusals, Markdown, HTML and research row sections. Pre-rename (5748), post-rename/delete (6467) and final rows (6618) are separate assertions over article, versions, links, aliases, critique reasons, ledger and identity effects; no masking content or version counts. | Source puts/rename/delete are M4 integration steps; final source/source_alias/tombstone assertions are checked with M4 and identity. No bundle deferral in this file. |
| `research/lint.txt` (1,491 lines) | R6 crafts the four articles; R13 checks each research rule/fix/after and research row sections. Its judged pairing hit remains after the zero-citation fix; article_versions stays zero in this scenario. | Full aggregate `lint` (560), every unrelated safe-fix result/counter, `lint fix (every safe rule)` (1114), `lint after` (1132) over HTTP are M8's real-runner replay. Until then a test-side runner verifies research contributions with explicit supplied dependencies. |
| `research/exchange.txt` (2,145 lines) | Craft `put walls/harbour/kings`; `lib: walls, the first paragraph`, `home: walls, the same paragraph`, `home: walls, another reason`, `lib: harbour, another paragraph only`, `lib: rename kings`, `home: patch kings`, both new articles (663–1242): R6/R7/R9 against separately generated branch checkpoints. R17 pins research payload expectations. | `home and inc imported lib` (573), whole/since entity exports (1243/1277), whole import (1310), incremental import (1396), both merge plans (1470/1594), apply (1718), merges/merge/ledger (1805/1836/1951), final home/lib rows (2080/2115) need M8. A fixture allowing a later patch does not close the preceding import. |
| `research/links.txt` (1,735 lines) | Craft articles; `lib: rename delta (cited by walls' reasons)` (619: M4+R9), source zetas (M4), lib/home article writes (722/822: R6). R4/R9 prove alias/reason/text behaviour locally; R17 pins the relinking cases. | Initial home import (573), whole bundle (876), first/answered plans (908/1057), apply (1206), merges/merge/ledger (1292/1323/1438), mirror notes copper/harbour/kings/tin/walls (1567) and final home/lib rows (1662/1702) are M8's. Prove citekey collision relabels, renamed-source alias resolution and article link retargeting there. |

The bundle files' empty entries for other kinds also belong to the full M8 transcript; do not remove them from
expected answers. Record staged coverage separately from end-to-end equivalence. At M5 completion every step
has an owner and evidence or an explicit dependency; the full `oracle/research/*` milestone claim remains open
for the identified M8 joins. M8's acceptance closes these named sections rather than introducing a new oracle.

Cross-file regressions: R9 replays research portions of `library/referrers.txt` and M3's source mentions/citation
views; R16 replays `pages/pages.txt`'s two article models, including a nonempty review fixture. Where an oracle
is weaker than the feature (review state, mechanical pairing repair), the cited contracts/HTTP tests are mandatory.

## 5. Read/write equivalence and rollback proof

Follow `../migration.md` §4.1–4.7 on scratch copies only. For each slice:

1. Restore the same newest backup twice to distinct lane-specific `*_test` names (for example
   `histmersion_m5_master_test` and `histmersion_m5_next_test`) on the test cluster. Isolate all config/data/spool/
   mirror paths and background workers; disable automatic acquisition/automation. Use separate ports (or port 0)
   and one held instance lock per database. Record the backup identity and schema version in `acceptance.md`.
2. Read every research row through the new stored types, including all versions, filters, reasons and ledgers.
   Inventory baseline: 1,315 articles, 46 MB. Record actual restored counts, refusals and owner decisions;
   do not assume the baseline is today's count or skip populated ledger data because workflows are M9.
3. Run all inventory research reads against both servers: every article slug and old slug, full/brief and MCP
   parts, all list/filter fields with combinations/paging, versions, coverage/no-filter, review, lint, export,
   source backlinks and full/fragment/index/404 pages. Include real filter caps, short/ambiguous citekeys,
   stored review histories, and requests drawn from logged parameters where available. Record latency alongside
   master at the same density; do not turn an N+1 query into acceptable behaviour behind the tiny oracle corpus.
4. Replay each slice's writes on both copies, then generated field/constraint/patch/reason combinations, stale
   token races, whole replacements, rename chains, old-slug operations, deletes, safe repairs and note imports.
   Assert that failed writes and all check/read operations change nothing. `ifUpdatedAt` remains the wire
   precondition; compare stored timestamps as typed values with the existing precision. Any new required
   Revision/idempotency/authentication or error/status behaviour is a proposed §6 line, never a new oracle baseline.
5. Compare sorted `COPY (SELECT … ORDER BY <primary key>) TO STDOUT` from all six research tables and touched
   identity/library/personal tables, with only the established volatile fields normalised. Preserve relationships
   when mapping generated IDs; compare version cardinality and order, content, link targets, aliases, reasons,
   attribution and ledger data. Compare exported note bytes; M8 later adds mirror files and bundle blobs. Never
   hide a changed reason, lost history, UID relationship or alias as a volatile difference.
6. Run master's reads/data check over next-written rows and next's over master-written rows; exchange exported
   notes both ways. M8 adds backup/bundle cross-reading in both directions. No restored-data refusal or unexplained
   diff is accepted. Drop the scratch databases and directories after recording results.

Every slice runs its relevant contracts/laws/oracles through the sbt server; targeted `testOnly *` runs bypass
sbt 2's result cache when fresh proof is needed. Normal required CI, architecture checks, safety canaries and
both native images remain required. R5 additionally records a cache-off proof verdict. This documentation slice
does not run implementation tests or contact a database.

## 6. Inventory accounting and completion

| inventory lines | M5 owner/evidence or later owner |
|---|---|
| `rest-endpoints.md` research.articles: list, slugs, get/put/patch/delete, rename, export/import, versions/version, lint/fix, check, coverage, review | R1–R16, each named in §2; R17 checks the generated surface snapshot |
| `/api/sources/{citekey}/articles`, source article mentions and resolve/rename_label article cases | R1/R2/R9 via library/personal/identity ports and server views; M4 keeps source-write ownership |
| `mcp-tools.md`: list_articles, get_article, put_article, patch_article, check_edits, article_coverage, article_review, export_article, article_versions, article_version | R2/R3/R6/R7/R8/R10/R11/R14; same service and Markdown as the corresponding operation |
| `cli.md`: article list/get/put/patch/lint/check/coverage/review/delete/export/import/versions/version/rename | R2–R16; R17 compares `modules/cli/src/test/resources/contract/cli-help.txt` through `CliHelpSnapshotSuite`, including subcommand options, JSON/failure exits and file input semantics |
| `database.md`: six research tables, articles.coverage_filter/coverage_reasons, review_ledgers.ledger | R1/R7/R9/R10 and §5 data checks; M9 owns workflow writes to the ledger |
| `web.md`: server `/article/{slug}`, `/article/index`, Sources cited, generated coverage, sanitised Markdown/CSP | R16; source-page backlinks completed in R9. Library Articles list, article modal/window, Explore Articles sidebar and Research sections/activity/goals stay M10/M9 |
| `background.md`: research owner, Article/ArticleVersion carried kinds, article alias table, merge rules, mirror/seed, six research lint rules | R9/R13/R14/R15/R17 build the research seams; M8 runs full exchange/mirror/seed/global lint. Owner ordering is tested once in composition |
| `background.md` research workflows/managers/approvals/objectives; `mcp-tools.md` research agent tools and role allowlists | M9, consuming R3/R4/R10/R11 services. Research-state/acquisitions endpoints are M4 A4, despite the word “research”; no M5 replacement |
| `config.md`: research settings within agents.*, coverage/list limits and lint settings | M5 reads existing typed limits needed by its services; M9 owns ResearchAgentsConfig/ResearchManagersConfig, AI and workflow settings; M8 owns lint-runner settings. Preserve names/defaults, no invented research plugin settings |
| `plugins.md`, `packaging.md`, `planned.md` research-related entries | No M5 plugin. Provider/plugin safety handoff is M4/M9. Writing guide, article user-guide pages and canonical review skills/agents are reused assets; packaging/docs refresh is M11/M12. Accounts, assistants and other “after” items remain after cut-over; M5 adds no new workflows/UI features |

R17 records every remaining dependency by oracle heading and receiving milestone, the surface snapshot results,
both-twin contracts, read/write/cross-read evidence, and the owner-decided pairing contract/proof. No TODO,
pending owner decision, fixture-only write, empty review stub or unnamed `notYet` may be reported as completed
M5 acceptance. Full M8 integration is recorded when the real contributions execute; R10b
must already prove populated review reads before M5 accepts them. M9 later proves workflow writes against that seam.

## 7. Risks and decisions

- **Pairing scope is inconsistent today (§2.3).** The proposed owner clarification is a prerequisite for R5,
  not permission to drop relevant edges or prove a different unused function. Keep unrelated work moving.
- **Master's cross-area SQL is not the rewrite architecture.** Filtered article search, source referrers and
  review facts need owner-area services and transaction-safe ports. Settle them before a blocked slice; retain
  exact totals, batched reads and live-density measurements. Missing ports do not authorise E-TABLE exceptions.
- **Revision/strict races and history loss.** A controller pre-check followed by an unguarded write is insufficient.
  R7/R12/R13 test compare-and-set in the committing decision; source rename callbacks share W3's transaction.
  Keep the existing timestamp wire contract; any stronger required token is an owner-decided §6 difference.
- **Review is under-specified by the research oracle alone.** Its ledger is empty. R10's nonempty fixtures and
  stored-copy checks are required; M9's absent engine must not erase or misreport stored review history.
- **YAML and generated prose can silently change stored text.** Reuse D21's selected boundary, test all restored
  article notes, drop only the known generated block, and preserve legacy mappings deliberately. A typed parser
  that rejects formerly accepted notes needs an owner decision, not a cast or fallback decoder.
- **Staged oracles can conceal missing integration.** Keep M8 imports/plans/apply/ledger/mirror sections visible,
  including final rows. The test-side lint runner and branch fixtures are temporary proof boundaries with named
  owners, not an alternative production path.
- **Safety adoption has real prerequisites (§1.2).** Magnum, formatter, typed boundary adapters and reviewed SPI
  trust work belong in their own upstream/enforcement slices. No flag disable, annotation waiver, new allow-list
  entry or copied master tolerance is a way to make research compile. Safe plugins supplement runtime protection.

## Summary and proposed commit subject

M5 is split into twenty-two session-sized slices with named oracle proof, an early start on M3-backed reads and
pure work, precise M4 write/formatting/YAML joins, and explicit M8 exchange/mirror/lint and M9 review/workflow
handoffs. The pairing-specification conflict needs the owner's decision before its proof can be accepted.

Proposed subject: `Plan M5 research slices and their acceptance proofs`
