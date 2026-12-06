# M4 acceptance (started 2026-12-05, lane 1)

The M4 row of `../roadmap.md`, slice by slice as `plan.md` splits it: the evidence that a slice holds on `next`, what
is in flight, and what is missing and why.

## 1. Slices

| slice | state | evidence |
|---|---|---|
| W1 put and patch | in flight (`m4-source-write`, stacked on the M4 plan and S9) | `library-model`: `Put` (every field it carries replaces the stored one, absent ones cleared, the status unassessed when none is given; uid, creator, origin, date added, sha-256 and licence kept), `Patch` (the stored time asked for, a field cleared and set at once, a Calibre id that is no number, superseded without a `superseded_by` edge stored or parked; tags added, removed or replaced), `SourceService.put`/`patch` on both twins, taking `Granted.LibraryWrite`; `library-infra`: `insert`, `rewrite` (a compare-and-set on `updated_at`: a concurrent change is `Stale`), `outgoing`; `library-wire`: `Source.Put`, `Source.Patch` with `Metadata`, `Field`, `Span`, `Tags`; operations `put_source` (PUT) and `patch_source` (PATCH `/api/sources/{citekey}`) on REST, MCP and CLI (`put`, `patch`), permission `library.write`. Tests: `PutSuite` 3, `PatchSuite` 11, `SourceServiceContract` +5 on both twins (InMemory 21, Postgres 22), `LibraryHandlersSuite` +3, `McpSuite`, `McpContractSuite` (master's `put_source`/`patch_source` added to the excerpt, every difference named, `../migration.md` §6) |
| W2 findings, edges, body | in flight (`m4-source-findings`, stacked on W1): the body, the findings, the edges and `written.txt`'s put lines done; `finding_places` and write equivalence not yet | the body: `Body.cut` (master's chunker; `CutSuite` 9, master's `ChunkerSuite` cases), a put stores `body` as the scan and its `source_chunks` (none clears both), a patch with one replaces them, `histmersion.limits.chunk-chars` read (`LibraryConfigSuite` +1). The findings: `Finding.Input`, `Numbered` (`<citekey>#n` from #0; an added one takes the smallest free number), `Replaced` (an id kept keeps its uid, creator and creation time; the rest dropped); a put replaces them all, a patch adds, removes by id or replaces (`NumberedSuite` 3); `SourceService.findings`; `library-infra` `refind` (master's delete-then-upsert on `findings`); wire `Finding.Input` (strict), `Put.findings`, `Patch.findings` (`add`/`remove`/`replace`). Tests: `SourceServiceContract` +4 on both twins (InMemory 25, Postgres 26), `LibraryHandlersSuite` (a put's finding with its point and confidence read back), `McpSuite` (the patch's keys). The edges: `Edge.Input` (a `src` naming a source other than the one written, or a former citekey of it on a put, the name asked under on a patch, is `StoredOn`; a `dst` naming the source itself is `ToItself`), `Put.outgoing`, `Patch.Edges` (`add`/`remove`, removed first; superseded checked against the edges the patch leaves, as master's `newEdges`), `Edge.Wired.settled` (a `dst` that is a stored citekey or a former one is stored to the source, any other name parked in `unresolved_edges`), every put and patch rewriting the source's outgoing edges and then promoting the parked edges whose `dst` is its citekey (master's `insertEdges`, `promote`), `Edge.Unresolved.moved` (master's `resolveEdges`: the trimmed lower-case target exact, former or the one citekey it begins, never the edge's own source); `SourceService.edges`, `SourceService.resolve`; operation `resolve_edges` (`POST /api/edges/resolve`, CLI `edges resolve`, no MCP tool, as master); wire `Edge.Input` (strict), `Put.edges`, `Patch.edges`, `Resolved`. Tests: `EdgeSuite` 5, `PutSuite` +1, `PatchSuite` +2, `SourceServiceContract` +5 on both twins (InMemory 30, Postgres 31), `LibraryHandlersSuite` +1, `LibraryOracleReplaySuite`: master's `edges resolve` written on the crafted fixture answers master's `{"resolved": 1}`. `written.txt` (copied unchanged from `4bbd94b98`) replayed by `LibraryWrittenReplaySuite` over HTTP on an empty scratch database with master's requests (`LibraryWrittenSteps`): the five puts answer master's answers without `formatting` (W4), `illustration` (M7), `creator` (M9's attribution, `../migration.md` §6) and `uid` (master named a uid by its record's last name, after the renames and deletes later in its run: W3); the three refusals answer master's status; afterwards `edges` and `unresolved_edges` hold what master's puts left (beta's put promoted alpha's parked edge; `zq_article` and gamma's short form stay parked); 19 steps `notYet`, each naming its owner (the places imports and attestations, events, places M6, the article M5, figures and asset links M7, goals and tasks M9, strict W4). Not yet: `finding_places` (S6a's `Placement` port is lane 2's; the coordinator's decision of 2026-12-05: those lines wait until S6a is on `next`, nothing is stacked on lane 2's branches; `written.txt`'s place lines stay `notYet`), write equivalence on copies |
| W3 rename and delete | done but the originals' files (`m4-source-rename`, stacked on W2) | Rename: `Rename.of` (`Same`, `NotLinkShaped`: master's `CitekeyUnchanged`, `CitekeyLinkShaped`), the store's refusals (`Taken`, `Aliased`, `Collides`; master's `OldKey` is never answered: a former citekey renames the source it names, as master's route did), the row moved with its findings renumbered, back to a former citekey drops that alias and writes its alias tombstone, parked edges promoted by the new citekey or a short form reaching it, `[[links]]` to the old citekey or a short form rewritten in every source's notes and summary (labels, anchors, spacing kept, embeds not), the alias written; `rename_source` (REST, MCP, CLI `rename`, master's tool text). Delete: `Deletion` (dry run, apply, the library's counts in master's part order, the referrers' blockers refusing per kind with `Referenced`), the edges into it parked under its citekey, the row removed with its cascades. `Source.Referrer` is the port (features.md §6), its registry empty until research, media, catalogue and automation register theirs; personal's rows name a source by uid and resolve a renamed or deleted one through the identity's records (alias, tombstone trigger), so they need no referrer. Tests: `RenameSuite` 6, `DeletionSuite` 2, contract +7 on both twins (InMemory 37, Postgres 38), `LibraryHandlersSuite` +2. `delete_source` (`POST /api/sources/{citekey}/delete` with `{"apply": bool}`, REST and CLI `delete`; master offered agents no tool) answers master's `Deletion` record and renders master's Markdown. `ReferrerSuite` (G102, scratch database): every referable kind the composition registers (the library's sources) renamed and deleted, every bookmark and read mark naming one still described (`Renamed` under the new citekey, `Deleted` through the identity's tombstone, the untouched `Live`); a kind registered without a case in the suite fails it. `referrers.txt` (copied unchanged from `4bbd94b98`) replayed by `LibraryReferrersReplaySuite` over HTTP on master's state before its referrers section (`fixture-referrers.sql`, from `scripts/dev/library-oracle-fixture.sh`, which now dumps it and re-dumps the crafted and resolved fixtures with `names.tsv`): the renames answer master's answers without the articles, links and other areas' columns (their `Source.Referrer`s, M5–M9), the refusals master's status, the reads by a former citekey and the aliases master's answers, `rename_source`'s tool text master's without its referrers' lines, the deletes master's answers on the library's parts (blockers, coverage, mentions, logEntry and the other areas' counts with their referrers; finding places with S6a's `Placement`), and the library's tables after each phase master's rows (an edge's creator aside: `manual` against master's `unattributed`, the §6 line for M9; the other areas' tombstones aside); two steps skipped with their reasons (the resolve view; the refused delete of a source an article and an event cite, which next would delete). Write equivalence on copies for W1–W3: §3. Not yet: the originals' files after the commit (W6a's store) |
| W5 import | done but the body's normalisation (`m4-source-import`, stacked on W3) | `NoteYaml.read` (D21's reading half: `boundary-yaml`'s `Document`, SafeConstructor, a `!!binary` text read back as text; `NoteYamlSuite` +2, `DocumentSuite` 4) into `SourceNote.Read`, whose `imported` is master's `parseNote` (the front matter's citekey or the asked one, the title or the asked citekey, a reversed period turned round, a point only with both coordinates, the whole note's links as `references`, `superseded_by` and the relation topics as edges, other links as topics; `ReadSuite` 5, `LinkedSuite` 3); `SourceService.imported` on both twins (a former citekey refused, a note older than the stored `updated_at` skipped unless forced, else a put; `SourceServiceContract` +2); operation `import_source` (`POST /api/sources/import`, REST and CLI `import`, no MCP tool as master; `LibraryHandlersSuite` +2). Oracle: `sources.txt`'s "import a note", "import a note, refused" and "GET the imported note" replayed over HTTP (`LibraryImportReplaySuite`); `NoteRoundTripSuite`: every crafted source exported and imported back is the same source. Write equivalence on copies: §4. `exchange.txt`'s library lines need the bundle's import into the second library (M8) before their steps: not replayed here. Not yet: master's `AssetLinks.normalizeBody` (M7 or W6b, `migration.md` §6) |
| W4a data checks | done for the library's 19 rules (`m4-checks`, stacked on W5) | The coordinator's decision (2026-12-05): `util.data` has no check contribution until M8, so the library's rules sit behind a library-owned port, `domain.library.checks.CheckService` (`report(rules)`, `fix`), with `InMemory` and Postgres twins and a test-side runner for `lint.txt`; M8's runner and `GET /api/lint`/`POST /api/lint/fix` will call it through `CheckControllers`. `library-model`: `Check.Rule` (master's report order: dangling-edges, unresolved-short-citekeys, no-findings, no-period, no-regions, empty-summary, unassessed-status, duplicate-doi, duplicate-sha256, orphan-sources, stale-chunks, undated-findings, unlocated-findings, legacy-figure-links, non-canonical-tag, missing-year, year-citekey-mismatch, author-pipe, superseded-without-edge), `Check.Detail` (structured: no text in the domain), `Shelf` (what the rules read: the sources, findings, edges, parked edges and each scanned body's length, chunk count and `figures/` links) whose `found` is every rule as one pure classifier both twins share (master's `CitationLint`, `Lint.suggest`, `duplicates`, `nonCanonicalTags`/`normaliseTag`, `yearCitekeyMismatch`, `authorPipe` and the SQL projections' WHERE clauses), `Shelf.budgeted` (master's `reindex-chars` budget, at least one source); the safe fixes: the edges' `resolve` (W2's) by the library's fixer (`automated`, plugin `library`, workflow `check-fix`, agent `code`, surface `internal`, master's creator) and the stale bodies re-cut through the new `SourceService.reindexed` (one transaction per source, best effort as master's). `library-infra`: `PostgresCheckRepository` (one read of the shelf; length and `figures/` links counted in SQL). `library-wire`: `api.library.checks.Check` (rule, description, count, items) and `Check.Fixed`; `library-surface`: `CheckControllers` (master's detail sentences, a title cut at 80 characters and a claim at 70 by code point as Postgres's `left`). `library-config`: `histmersion.limits.reindex-chars`, `histmersion.lint.suggestions`. Tests: `ShelfSuite` 7, `CheckServiceContract` 9 on both twins, `CheckControllersSuite` 4, `LibraryConfigSuite` +2. Oracle: `lint.txt` (copied unchanged from `4bbd94b98`) replayed by `LibraryLintReplaySuite`: master's 19 puts over HTTP (answers equal without `formatting`, `illustration`, `creator`, `uid`, as `written.txt`'s), the sha-256 and chunk edits master made by SQL, then the library's 19 reports before and after the safe fixes equal to master's entries, the fixes' library fields (`applied`'s resolve-edges and reindex lines, `edgesResolved`, `sourcesReindexed`, `chunksWritten`, `remaining`) equal, and `source_chunks`, `edges`, `unresolved_edges` afterwards equal to master's rows without the creator (M9's attribution, §6). Not yet, each named in the suite: the places' rules and their named fixes (finding-geocode, finding-unplaced, finding-placeholder: S6a/M6 through M8's runner), research's (M5), media's (M7), the events' (M6), the places imports (M6). Ordering: the rules sort by code point (`COLLATE "C"`), master by the database's collation; equal on every citekey the oracle has |
| W4b source formatting | rules and `note-markdown` done (`m4-format`, uncommitted on #378); the formatting API is blocked | `boundary-markdown`: `MarkdownSyntax`, the renderer's flexmark flavor projected into neutral nodes with stored-text offsets, ancestor kinds and parent/sibling indices; `library-model`: `Format.Parser`, structured `Format.Issue`/`Detail`/`Repair`, the 31 rules and the non-overlapping safe repairs (up to three passes), code exclusions and offset-preserving wikilink masking; `library-surface`: `MarkdownParser` adapts the neutral nodes, `FormatWording` renders master's report lines. `Check.Rule.NoteMarkdown`, `Check.Detail.Formatted`, `Shelf.found` over each source's summary then notes, both `CheckService` twins use the injected parser; the corpus check leaves resolution to the dangling-link checks as master did. Tests: `MarkdownSyntaxSuite` 5, `MarkdownFormattingSuite` 24 (master's pure-rule cases, rendered-HTML evidence, positions, safe fixes and idempotence; also nested-node indices, escaped padded links, wiki path labels and repair rounds), `CheckServiceContract` 10 on each twin, existing model/surface suites green. Oracle: `LibraryLintReplaySuite` 2 green on the port-55473 test cluster; `note-markdown` removed from `notYet`, all 20 library rules before/after the safe fixes equal master's entries. **Blocked:** deriving the parameterized wire `FormatRule(val wire: …)` with Kindlings 0.4.1 produces `[E-SUPPRESS] @unchecked is not allowed: fix the warning (rewrite/enforcement.md §1)` at the codec derivation. That item was stopped; no suppression or alternate codec. No formatting wire types are in active sources. The new source lint/fix API, `strict` and the source JSON's `formatting` field remain unfinished. The handoff records the reproducer and next steps. |

Not yet in W1: findings, edges and the body (W2's, above), `strict`
(W4), `createdBy`/`via` (M9). Until W2 a put keeps a source's stored findings and edges, where master replaced them.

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
