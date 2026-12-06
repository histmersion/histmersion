# M4 acceptance (started 2026-12-05, lane 1)

The M4 row of `../roadmap.md`, slice by slice as `plan.md` splits it: the evidence that a slice holds on `next`, what
is in flight, and what is missing and why.

## 1. Slices

| slice | state | evidence |
|---|---|---|
| W1 put and patch | in flight (`m4-source-write`, stacked on the M4 plan and S9) | `library-model`: `Put` (every field it carries replaces the stored one, absent ones cleared, the status unassessed when none is given; uid, creator, origin, date added, sha-256 and licence kept), `Patch` (the stored time asked for, a field cleared and set at once, a Calibre id that is no number, superseded without a `superseded_by` edge stored or parked; tags added, removed or replaced), `SourceService.put`/`patch` on both twins, taking `Granted.LibraryWrite`; `library-infra`: `insert`, `rewrite` (a compare-and-set on `updated_at`: a concurrent change is `Stale`), `outgoing`; `library-wire`: `Source.Put`, `Source.Patch` with `Metadata`, `Field`, `Span`, `Tags`; operations `put_source` (PUT) and `patch_source` (PATCH `/api/sources/{citekey}`) on REST, MCP and CLI (`put`, `patch`), permission `library.write`. Tests: `PutSuite` 3, `PatchSuite` 11, `SourceServiceContract` +5 on both twins (InMemory 21, Postgres 22), `LibraryHandlersSuite` +3, `McpSuite`, `McpContractSuite` (master's `put_source`/`patch_source` added to the excerpt, every difference named, `../migration.md` §6) |
| W2 findings, edges, body | in flight (`m4-source-findings`, stacked on W1): the body, the findings, the edges and `written.txt`'s put lines done; `finding_places` and write equivalence not yet | the body: `Body.cut` (master's chunker; `CutSuite` 9, master's `ChunkerSuite` cases), a put stores `body` as the scan and its `source_chunks` (none clears both), a patch with one replaces them, `histmersion.limits.chunk-chars` read (`LibraryConfigSuite` +1). The findings: `Finding.Input`, `Numbered` (`<citekey>#n` from #0; an added one takes the smallest free number), `Replaced` (an id kept keeps its uid, creator and creation time; the rest dropped); a put replaces them all, a patch adds, removes by id or replaces (`NumberedSuite` 3); `SourceService.findings`; `library-infra` `refind` (master's delete-then-upsert on `findings`); wire `Finding.Input` (strict), `Put.findings`, `Patch.findings` (`add`/`remove`/`replace`). Tests: `SourceServiceContract` +4 on both twins (InMemory 25, Postgres 26), `LibraryHandlersSuite` (a put's finding with its point and confidence read back), `McpSuite` (the patch's keys). The edges: `Edge.Input` (a `src` naming a source other than the one written, or a former citekey of it on a put, the name asked under on a patch, is `StoredOn`; a `dst` naming the source itself is `ToItself`), `Put.outgoing`, `Patch.Edges` (`add`/`remove`, removed first; superseded checked against the edges the patch leaves, as master's `newEdges`), `Edge.Wired.settled` (a `dst` that is a stored citekey or a former one is stored to the source, any other name parked in `unresolved_edges`), every put and patch rewriting the source's outgoing edges and then promoting the parked edges whose `dst` is its citekey (master's `insertEdges`, `promote`), `Edge.Unresolved.moved` (master's `resolveEdges`: the trimmed lower-case target exact, former or the one citekey it begins, never the edge's own source); `SourceService.edges`, `SourceService.resolve`; operation `resolve_edges` (`POST /api/edges/resolve`, CLI `edges resolve`, no MCP tool, as master); wire `Edge.Input` (strict), `Put.edges`, `Patch.edges`, `Resolved`. Tests: `EdgeSuite` 5, `PutSuite` +1, `PatchSuite` +2, `SourceServiceContract` +5 on both twins (InMemory 30, Postgres 31), `LibraryHandlersSuite` +1, `LibraryOracleReplaySuite`: master's `edges resolve` written on the crafted fixture answers master's `{"resolved": 1}`. `written.txt` (copied unchanged from `4bbd94b98`) replayed by `LibraryWrittenReplaySuite` over HTTP on an empty scratch database with master's requests (`LibraryWrittenSteps`): the five puts answer master's answers without `formatting` (W4), `illustration` (M7), `creator` (M9's attribution, `../migration.md` §6) and `uid` (master named a uid by its record's last name, after the renames and deletes later in its run: W3); the three refusals answer master's status; afterwards `edges` and `unresolved_edges` hold what master's puts left (beta's put promoted alpha's parked edge; `zq_article` and gamma's short form stay parked); 19 steps `notYet`, each naming its owner (the places imports and attestations, events, places M6, the article M5, figures and asset links M7, goals and tasks M9, strict W4). Not yet: `finding_places` (S6a's `Placement` port is lane 2's; the coordinator's decision of 2026-12-05: those lines wait until S6a is on `next`, nothing is stacked on lane 2's branches; `written.txt`'s place lines stay `notYet`), write equivalence on copies |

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

Write equivalence on a copy (`plan.md` §4) has not run yet: it needs W2 for puts that carry findings.
