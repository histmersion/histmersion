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

The article-slugs read (`articles.txt:5623`) has status `same`; the other 426 entries are `notYet`, with
their implementation owners and prerequisites. A passing named
`notYet` test proves that the debt remains accounted for, never that its response or prerequisite write is
implemented. The separate HTTP tests restore the matching read checkpoint and exercise next's composition;
each `same` entry compares the complete answer. The composition now registers the database-backed article
service alongside the library services. Register the remaining read adapters as their slices land. Do not mark a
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

Of R1's seven `articles.txt` entries (5623–5694), only the slugs answer is `same`. Its complete
database-backed HTTP answer passes the unchanged pinned-master comparison, and the shared article contract
runs on both memory and Postgres. No fixture-producing write is closed.

The merged library supplies `SourceService.current`, `linked`, `known` and its in-memory implementation.
Article referable/readable adapters use `util.identity`, and production/test compositions register both
source and article owners. Source-enriched views, cited-source records, source existence checks, source
resolution and bounded source-note backlinks remain implementation work through those available services.

The separate #449 edge supplies research's generated test-database resource and shared `TestDatabase`
fixture. Its Postgres contract and malformed-storage tests now run. The current ancestry includes separation
checking and universal E-CAST (#426); research, server and architecture validation passed under those rules.
See [acceptance.md](acceptance.md) and [r1-handoff.md](r1-handoff.md) for the evidence and remaining R1 scope.

## R3 dependency check

The ledger stands at 6 `same`, 4 `intended`, 417 `notYet`. R3 made the three coverage refusals `intended`.
Its two coverage answers (`articles.txt:4870`, `:5127`) now differ from master only in the extra search
`harbour`, which master answered from `source_chunks`: the capture tool dumps no `source_chunks`, so those two
entries name `R0-capture-source_chunks` as their prerequisite. The no-filter MCP refusal (`:5157`) needs a §6
decision on MCP refusal text. Article event leads stay with M6. See [acceptance.md](acceptance.md) "R3".
