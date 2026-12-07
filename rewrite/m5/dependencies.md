# R0 research oracle dependency ledger

The executable ledger is [`ledger.tsv`](../../modules/server/src/test/resources/oracle/research/ledger.tsv).
Its durable identifiers are `(file, heading, enclosing section)`; recorded source lines disambiguate repeated
bundle entries and table sections and are checked against the unchanged answers. `ResearchOracleReplaySuite`
checks the complete ordered ledger, including empty bundle entries and all eleven table sections at each row
checkpoint. Markdown headings inside tool answers and exported notes remain part of that answer.

| answer | steps | outer sections | table sections | total |
|---|---:|---:|---:|---:|
| articles | 145 | 1 | 33 | 179 |
| lint | 30 | 1 | 11 | 42 |
| exchange | 68 | 15 | 44 | 127 |
| links | 44 | 13 | 22 | 79 |

Every entry currently has status `notYet`, its implementation owner and prerequisites. A passing named
`notYet` test proves that the debt remains accounted for, never that its response or prerequisite write is
implemented. The separate HTTP tests restore the matching read checkpoint and exercise next's composition;
only a later `same` entry compares the complete answer. The current composition has no research services.
Register the real research services and lower-area ports there as the owning slices land. Do not mark a
write `same` on the strength of a loaded fixture. A write needs its real request, both-twin contracts,
rollback and row assertions from plan §5. `intended` needs an owner-decided migration §6 difference and an
explicit executor; R0 supplies none.

The answer pin is `4bbd94b98`. The four `.txt` files are unchanged. The generator runs that pin's four
`ResearchOracleSuite` scenarios and the existing populated `ArticleReviewHttpSuite` fixture, with capture
hooks only. It archives master into `target/`, applies the recorded patch and uses the sbt server. Git is
read-only. `captures.jsonl` records database branch, HTTP method, request path/body, oracle heading,
content-addressed fixture and SHA-256. `names-<scenario>.tsv` retains master's identity mapping, including
its final renamed labels. The fixture SQL comes from `pg_dump`; UIDs, origins, timestamps, body, history,
links, reasons and ledger data are retained. Nothing is reconstructed as fixture SQL.

Each named read is captured before its request. Preparatory reads are retained too. Pre-rename and
post-rename/delete row captures in `articles.txt` are distinct, as are final rows. Exchange branches
`xlib/xhome/xcopy/xinc` and link branches `llib/lhome` have independent checkpoints. A home checkpoint
that master produced by import permits testing a later research operation; the import remains owed to M8.
The populated review capture reuses master's three findings over two runs, active round 2, open major,
linked goal and waiting approval. Its recorded REST/MCP/list/page responses supplement the oracle's empty
review answer. This fixture proves no workflow write and does not replace R10b's real automation adapter.

Only loopback port 55473 and disposable `_test` names are accepted, before opening a test database. Servers
bind to port 0 and use the composition's trusted owner policy. Fixture loads are committed before HTTP reads
so real database services can observe them; cleanup and loading occur only inside the scratch database.

The M8 debt is deliberately retained in full:

- `lint`: aggregate report, unrelated rule results/counters, every-safe-rule fix and aggregate after-report;
  R13 supplies research contributions while M8 owns the real runner.
- `exchange`: initial home/inc import, whole/since exports including every empty entity entry, whole and
  incremental import and their rows, both plans, apply, merge listing/detail/ledger and final home/lib rows.
- `links`: initial import, whole bundle and empty entries, both plans, apply, merge listing/detail/ledger,
  all five mirror notes and final home/lib rows. R17 supplies payload/relink contracts and R14 the renderer.
- `articles`: no bundle deferral. M4 owns source writes, rename/delete and source/alias effects; research
  and identity retain the corresponding article/history/alias/tombstone assertions.

R9 also owes the research portions of `library/referrers.txt`; R16 owes the two article models in
`pages/pages.txt` and the populated review page. Nonempty catalogue event leads remain an M6 join. The
pairing decision is recorded separately in [`pairing-scope.md`](pairing-scope.md).

## R1 dependency check

R1's seven `articles.txt` entries (5623–5694) remain `notYet`. The independent article records,
repository, slugs route and personal adapters are described in [r1-handoff.md](r1-handoff.md); compilation and memory
contracts do not prove their HTTP answers. No fixture-producing write is closed.

This R0 base has no library Scala sources. The inspected lane 1 chain at
[PR #362](https://github.com/histmersion/histmersion/pull/362) defines `SourceService.current`, `linked`,
`known` and its `InMemory` implementation, following the M3 reads (including
[PR #293](https://github.com/histmersion/histmersion/pull/293)). Its model uses the personal contribution
interfaces moved into `util.identity`; this base still has them in `personal`. R1 has not copied that
chain into this worktree, replaced its services, or joined library tables. Source-enriched views,
cited-source records, source existence checks and `/resolve` composition stay stopped pending those
prerequisites. A bounded library read for source-note backlinks also needs agreement with lane 1.

`research-infra` is missing the test-database settings and shared `TestDatabase` fixture that
`PartExtras` gives personal, library and catalogue. An enforcement-only prerequisite is required before
its Postgres contracts can compile; the lane did not edit enforcement or replace that test facility.
The current compiler policy also predates separation [PR #419](https://github.com/histmersion/histmersion/pull/419)
and written-cast [PR #426](https://github.com/histmersion/histmersion/pull/426). The feature source is cast-free,
but the requested safety-policy validation is not claimed on this base.
