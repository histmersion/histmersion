# M4 plan: Library, write side and acquisition (written 2026-12-05, lane 1)

The M4 row of `../roadmap.md`: put, patch, rename, delete, lint and fix, import; ingest and re-OCR with the converter;
acquisition (discover, refs, assess, retractions, followups, ingest by identifier, archive, candidates, research
state, acquire why); collections; the plugin host, guard and grants; first-party fetchers, archive.org and Calibre
plugins; the acquire worklist; the YAML spike of D21 on the source notes. Acceptance:
`oracle/library/{written,referrers,exchange,lint}`, `oracle/acquisition/*`, the plugin testkit suites, write
equivalence for library writes, the allow-list scan on every first-party plugin.

D21's spike ran in M3 (the export, `boundary-yaml`, decided (b): `../m3/acceptance.md`); M4 adds its reading half
(W5). This file splits the rest into slices for two lanes, as `../m3/plan.md` did. Each slice is one pull request into `next`
(or a short stack) and carries the inventory lines it ticks, the oracle lines or snapshot it makes pass, its contract
suites on both twins, and its `../migration.md` §6 lines. `acceptance.md` beside this file records the evidence as
slices land.

## 1. What M4 writes, and what it reaches

The library's tables (`../design/modules.md` §3) M4 writes, all of them existing (no migration is planned; a slice
that finds it needs one adds `V117__library_<what>.sql`, rehearsed on a copy first, `../migration.md` §3):

| table | written by |
|---|---|
| `sources` (+ generated `tsv`), `source_identifiers` | W1 put/patch, W3 rename/delete, W5 import, W6 ingest, A1 assess (status), A3 collections (Calibre id, metadata) |
| `findings`, `finding_places` | W2 (numbering, the places through S6a's `Placement` port) |
| `edges`, `unresolved_edges` | W2 (parking an edge to a source not stored yet, resolving it when the source arrives, `/api/edges/resolve`) |
| `source_aliases`, `uid_aliases`, `tombstones` | W3 (through `util.identity`'s `RecordService`) |
| `source_chunks` | W6 (the body cut into chunks after a put, an ingest or a re-OCR) |
| `jobs` (OCR, fetch kinds) | W6, A2 (through `util.jobs`) |
| `assessments`, `retraction_watch` | A1 |
| `source_candidates`, `candidate_watches`, `upstream_quota` | A1 (quotas), A4 |
| `queue_items` (list `acquire`), `acquire_*` | A4 |

What the write side needs from areas it does not own, each through a port the library owns (`../design/features.md`
§6), implemented by the owner's milestone; until then the oracle lines that need it are `notYet`, named one by one:

- **Referrers** (`SourceReferrer`): a rename re-keys and a delete refuses or cascades the rows that name a source.
  M4 implements personal's (bookmarks, notes, read marks: M2's `Referable` owners) and the identity's (aliases,
  tombstones). Research (article links, M5), media (assets, asset links, M7), catalogue (attestations, events'
  sources, places' sources, M6) and automation (goals' links, the task worklist, M9) register theirs in their
  milestones; `referrers.txt`'s lines that need one stay `notYet` until then.
- **Formatting** (the strict gate of a put or patch, a source's `lint`, the page's notice): master asks research's
  prose lint (`SourceFormatting`). Research may depend on the library and not the reverse, so the rules are built in
  `library-model` (`library.formatting`) in W4 and research calls the same rules for its articles in M5: no new area
  or edge, and the strict gate needs no M5 port.
- **Places** (`finding_places`): S6a's `library.findings.Placement` (lane 2, M3) resolves a finding's regions and
  points to place ids; W2 writes the links with it.
- **Articles** (M5): "cited by an article" refuses a delete (`referrers.txt`); the `ArticleMentions` port of M3.
- **The lint runner** (M8): the library's rules are a data contribution's checks; `GET /api/lint` and its fixes over
  every area's rules are M8's. M4's W4 builds the library's rules and runs them through a test-side runner, so
  `lint.txt` replays without M8.

## 2. Lane split

Lane 1 continues where M3 left it, on the library's own model, store and operations, and starts M4 now. Lane 2
finishes its M3 slices (S6, S7, S8) first, then takes the plugin host and acquisition, which share no code with
lane 1's slices until A2 hands a fetched copy to W6's ingest.

### Lane 1: the library's writes

| slice | scope | proof it must pass |
|---|---|---|
| **W1** put and patch (started) | wire `Source.Put`, `Source.Patch` (metadata with `clear`, summary, notes, topics, regions, tags as a list patch, period, `ifUpdatedAt`), the pure rules in `library-model` (`Source.Write`: the period, metadata `clear` beside a value, a Calibre id of digits, a superseded status with no `supersedes` edge, the precondition: `ifUpdatedAt` against the stored `updated_at`, a lost race `Conflict.Stale`), `SourceService.put`/`patch` on both twins (the row only: findings and edges kept as stored), the repository's upsert over `sources` and `source_identifiers` (compare-and-set on `updated_at`); REST `PUT`/`PATCH /api/sources/{citekey}`, MCP `put_source`/`patch_source`, CLI `put`/`patch` | `SourceWriteSuite` (every refusal, every field); `SourceServiceContract`'s write cases on both twins; write equivalence on a copy for metadata-only puts and patches |
| **W2** findings, edges and the body | the body (`ocr_markdown`) with its chunks (`source_chunks`, the chunker); `Finding.Input` numbered (`<citekey>#n`, ids kept across a replace, `add`/`remove`/`replace`), `finding_places` through `Placement`; `Edge.Input` (the source side checked, `src == dst` refused), parking in `unresolved_edges`, the resolve on every put and `POST /api/edges/resolve` | `oracle/library/written.txt`'s put lines (the places imports and the other areas' rows loaded as fixture SQL, as S0 did); `citations.txt`'s `edges resolve` |
| **W3** rename and delete | `Citekeys.renameTo` (taken, invalid, not link-shaped, the same, unknown, an old citekey), `source_aliases` and `uid_aliases`; delete's dry run, refusal and cascade with the `DeleteReport`; `SourceReferrer` with personal's and the identity's; the originals' files removed after the commit (`util.storage`) | `oracle/library/referrers.txt` (other areas' referrers `notYet`); `ReferrerSuite`: every registered referable kind deleted, no link dangles (G102) |
| **W4** lint and fix | the formatting rules (§1), the strict gate of W1's put and patch, `GET /api/sources/{citekey}/lint`, `POST …/lint/fix`; the library's data-check rules (`dangling-edges`, `unresolved-short-citekeys`, `no-findings`, … as `lint.txt` lists them) as a contribution | `oracle/library/lint.txt` through a test-side runner; `written.txt`'s "strict, a formatting error"; the source JSON's `formatting` (M3's §6 line closed) |
| **W5** import | `POST /api/sources/import` (a note: front matter through `boundary-yaml`, D21's reading half; stale by `mtime` unless `force`; an old citekey refused), the export's round trip (M3 S2's writer) | `exchange.txt`'s library lines (put, rename, patch in both libraries); `NoteRoundTripSuite` over the 1,350 notes the copy exported in M3 (§5 of `../m3/acceptance.md`) |
| **W6a** ingest: upload and originals | `POST /api/ingest` (multipart: the bytes, the citekey, `force`, `acquireItem`), the originals' store (`util.storage`: sha-256 named, duplicates refused unless `force`), `GET …/original`, the OCR job recorded through `util.jobs`; `IngestQueue` as the port A2 hands a fetched copy to | `ingest.txt`'s upload, original and job lines; write equivalence for an upload of a fixture PDF |
| **W6b** OCR and re-OCR | the converter (`converter/`, reused as is) through `util.process`, the spool, the body written and chunked (`source_chunks`), `POST …/reocr` (`quality`) | `ingest.txt`'s reocr lines with a stubbed converter; a real converter run on a fixture PDF in the DB suite group (gated as master's) |

### Lane 2: the plugin host and acquisition (after its M3 slices)

| slice | scope | proof it must pass |
|---|---|---|
| **P1** the SPI and the host | `plugin-api` (the kinds of `../design/plugins.md` §1, `PluginFailure`, its own newtypes), `util.plugins` (discovery, typed config with secret references, registration, generations), the guard `PluginCall.guarded` and E-PLUGINCALL (enforcement-only PR first), the manifest grants and the attenuated `Context`, the bytecode allow-list scan (a build check over every first-party plugin, E-PLUGINSCAN); `plugin-testkit` (live/record/replay HTTP) | the testkit suites (`PluginHarnessSuite`, `RecordingsSuite`, `TestkitApiSuite`); the guard's canaries; the scan refuses a fixture that names `java.io.File` |
| **P2** upstreams and fetchers | `upstreams-*` (openalex, crossref, unpaywall, core, pmc, europepmc, landing, jats, arxiv's), `plugins-fetchers` (archive-org, oa-unpaywall, oa-core, oa-openalex, oa-landing, pmc, arxiv) over recorded answers | `FetcherPluginsKitSuite` ported; the allow-list scan on each |
| **A1** acquisition reads and assessment | discover, meta, wikirefs, refs, followups (with `--apply` through W2's edges), assess (`assessments`, status through W1's patch, `--force-status`), the retraction mirror (`retraction_watch`, `GET`/`POST /api/acquire/retractions`), the upstream quotas | `oracle/acquisition/discovery.txt`; `licence.txt`'s fill-licences lines |
| **A2** ingest by identifier | the fetch chain (order, the legal gate, `--legal-only`, quotas, ADR 0038), `POST /api/acquire/ingest`, MCP `ingest_doi`, a fetched copy handed to W6a's `IngestQueue` | `ingest.txt`'s DOI and arXiv lines (needs W6a) |
| **A3** collections | `plugins-calibre` (calibredb, the sqlite3 fallback, write-back; files and processes through the `Context`), archive.org's collection; `/api/collections/*`, `/api/acquire/archive/*`, `/api/acquire/calibre/*`; the CLI-side collection provider (`../design/plugins.md` §5) | `oracle/acquisition/collections.txt`; `CalibreSuite`, `CalibreCollectionSuite`, `CalibreAuditSuite`, `ArchiveOrgCollectionSuite` ported |
| **A4** the acquire worklist and candidates | `queue_items` (acquire): add, done, rm, list, recheck, export; candidates (sweep, mark, states), `candidate_watches`; research state (`/api/research/state`, acquisitions by id), MCP `acquire_why` | `oracle/acquisition/acquire.txt`; read equivalence of research state on the copy |

### Order and the points where the lanes meet

```
lane 1:  W1 ─► W2 ─► W3 ─► W5 ─► W4 ─► W6a ─► W6b
lane 2:  (S6, S7, S8) ─► P1 ─► P2 ─► A1 ─► A2 ─► A3 ─► A4
                                          ▲      ▲
                         W1 (patch), W2 ──┘      └── W6a (IngestQueue)
```

- A1's assess writes a status through W1's `SourceService.patch`; its followups `--apply` writes edges through W2.
- A2 needs W6a's `IngestQueue`; W6a lands before lane 2 reaches A2 at the expected pace (lane 2 has three M3 slices
  and P1/P2 first). If it does not, A3 goes before A2.
- A3's Calibre import writes sources through W1 and originals through W6a.
- W1's strict gate is `notYet` until W4 builds the formatting rules.

## 3. Oracles

Master's oracle suites build their corpus through writes; M4 replays them **as written**, over HTTP against next's
composition on a scratch `*_test` database, as `LibraryOracleReplaySuite` replays M3's reads (S0's harness: the plan of
every step, `same`/`notYet`/`intended`, master's answer files copied unchanged from `4bbd94b98`). The steps that write
another area's rows (places imports, articles, assets, attestations, events, goals, tasks in `written.txt`) are loaded
as fixture SQL generated by S0's tool on master (`scripts/dev/library-oracle-fixture.sh`, extended with a fixture per
file), never hand-written; the answers they produce are compared only where the library renders them.

`exchange.txt` is the bundle's export and merge (M8); its library lines (puts, renames, patches in the two libraries,
the taken citekey, the work found by DOI and by fingerprint) are replayed in W5 and the rest stays `notYet` for M8.
Acquisition's oracles run master's fake upstreams (the recorded answers `oracle/acquisition` was made with) through
the testkit's replay; nothing reaches a real upstream in CI.

## 4. Write equivalence (`../migration.md` §4.5)

Per slice, on scratch copies only, never the live database:

1. Restore the newest backup twice on the test cluster (55473) with lane-specific names
   (`HISTMERSION_DATA_CHECK_COPY=histmersion_l1write_master_test` and `…_l1write_next_test` for lane 1,
   `…_l2acq_…` for lane 2), the slice's tables and `instance`.
2. Master's installed server, isolated as M3's §3 ran it, on the first copy; next's on the second (the instance hold
   allows one server per copy, so both can run at once on their own copies and ports: lane 1 18474/18475, lane 2
   18476/18477).
3. Run the slice's script against both: every oracle write step of the slice, then generated inputs (for W1: every
   metadata field set, cleared and both, every status, periods across the kernel's range, a stale `ifUpdatedAt`, the
   1,350 live citekeys patched with a tag added and removed), recorded with its answers.
4. Compare the copies table by table: `COPY (SELECT … ORDER BY <primary key>) TO STDOUT` per table the slice writes,
   minus the volatile columns (generated uids, `created_at`/`updated_at`, the log's rows), and the data directories
   (originals, spool) file by file. Every difference is a defect or a `../migration.md` §6 line.
5. Cross-reading (§4.6): master's data check and its read oracles run on next's written copy.
6. Drop both copies and the scratch folders; record the run in `acceptance.md`.

Upstream calls in equivalence runs go to the recorded answers (the testkit's replay server), for both servers.

## 5. Risks and open questions

- The formatting rules (§1) leave research's package for the library's; if the owner prefers them in research, the
  strict gate and the source's `lint` wait for M5 behind a port.
- `ifUpdatedAt` is master's precondition (a timestamp string compared as text); the design's `Revision` (G85) is a
  compare-and-set on a revision column the schema does not have. W1 keeps master's wire field and makes the write a
  compare-and-set on `updated_at` (no migration); a `revision` column is a later forward migration if the owner wants
  it before the cut-over.
- The converter's run time and memory in CI (W6b): the DB group runs it once on a two-page fixture; the rest stub it.
- The Calibre plugin's tests need `calibredb`/`sqlite3` fakes (master's `fake-calibredb.py`): Python in the test
  resources, under E-ASSETCOMMENT.
- Plugin authority in JVM mode is not a security boundary (`../design/plugins.md` §2); the scan is the build's proof
  for first-party plugins only.
