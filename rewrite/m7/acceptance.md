# M7 acceptance skeleton (started 2026-12-13)

The M7 row of [the roadmap](../roadmap.md), slice by slice as [plan.md](plan.md) splits it: the evidence that
media holds on `next`, what is in flight, and what is missing and why. This is the initial skeleton, not a media
implementation acceptance. The audit base is `0d2a503418fcc9f667d93f429d5192135c9a987e` (`next-base` and this
lane's starting HEAD); master was inspected at `411ba5c21f77bb722d9e4423279904fb4d9ef256`.

No media implementation, replay ledger, copied media answer files, request/checkpoint captures or restored-copy
measurements exist at this base. Generated media project definitions and lower-area prerequisites are not proof
that a media operation works. No oracle was re-recorded, rule changed or behavioral difference accepted by this
planning change. “Met” below will require the named proof on the landed head; local branch results retain their
revision and limitations. CI means the required `next` workflow checks.

## 1. The slice state

| slice | state | evidence required before met |
|---|---|---|
| **S0** oracle fixture and harness | not started | unchanged five answers/hash manifest; pinned-master passing suite; capture provenance, request/binary/HTTP records, generated SQL checkpoints/identities and complete executable dependency ledger |
| **S1** records, pure rules and rights | partial kernel step; stopped at format-boundary prerequisite (§7) | complete `licences.txt`; pure reconciliation/matching/date/figure-choice cases and codec/row/parser laws; all existing stored shapes decoded |
| **S2** assets and picture reads/writes | not started; blocked on S1 and the same prerequisite (§7) | populated `AssetServiceContract` on both twins; named pictures upload/patch/list/facet/geo/file entries; refused-write rollback and total-order cases; read/write equivalence |
| **S3** semantic links and identity | not started | links' contract on both twins; five target kinds, repeated deletion and MCP reads/writes; conversion reconciliation; source/finding referrer tests, picture bookmark and library referrers oracle lines |
| **S4** IIIF/image boundary | not started; boundary prerequisite required | image grammar/codec tests; saved IIIF responses and digests; supplementary valid image/thumbnail routes; JVM and native runtime checks; bounds and permission cases |
| **S5** media SPI and host | not started | new SPI generation/signature record; real guarded calls; staged rollback, withheld grants, credentials, reload/generation retention and external plugin consumer/tests |
| **S6** ten first-party plugins | not started | all ten parser/testkit proofs and media traffic trace; manifests/grant refusal tests and E-PLUGINSCAN for every plugin; eight keyless defaults, two optional free-key controls |
| **S7** imports and jobs | not started | complete imports reports/traces/final rows; populated import contract on both twins; Own/searched fixtures; progress, partial failure, checkpoint, cancellation/restart and maintenance tests; copy write comparison |
| **S8** covers, figures and ingest hooks | not started | complete covers/Open Library/illustration/fill entries; populated cover/figure contracts on both twins; Calibre/converter fixtures; real source ingest/re-OCR/note-assets integration and copy comparison |
| **S9** cards and pictures' map | not started; needs real M6 tiles and target services | full tile section, catalogue media lines and source/place/event cards; equivalent-place twin cases; raw restored-copy tiles, invalidation and ≤100 ms live-density report |
| **S10** data contribution/M8 handoff | not started | media-licence contribution; carried entity/blob projections and merge decisions on both twins; registries/cache/job-kind proof; each remaining exchange section assigned to M8 |

Against the roadmap: none of `oracle/media/*`, media read/write equivalence, cross-reading or interactive
live-density measurements is established yet. The [M4 acceptance](../m4/acceptance.md) and
[M6 acceptance](../m6/acceptance.md) records distinguish landed prerequisites from unfinished acquisition,
catalogue and map work; implementation must inspect the current services before starting a dependent slice.

## 2. Oracle inventory and evidence ledger

All files below are at master's `modules/server/src/test/resources/oracle/media/`. The inspected master and
`4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21` have identical bytes. None is present on next at the audit base.
These hashes were read from git objects, not from a new scenario run.

| answer | lines | SHA-256 |
|---|---:|---|
| `pictures.txt` | 2,367 | `8ab71a2b90e79f21667126aa6f6062024b867d4469da7217b3f505f72f127fd4` |
| `imports.txt` | 2,356 | `0bd89402d663ecc0dc70349491f30d990378ca6dd8e72aa9ccf176e907de9c7a` |
| `covers.txt` | 197 | `af97e843e4473e72a5675ee251f7e30482c58ebc6d3084de33012b5c08cb94c7` |
| `licences.txt` | 110 | `9f3e596fe221b1180bbaa8b3d0237beb1f5f900f19634d68b0847a0c039a0a7b` |
| `exchange.txt` | 850 | `9a77ce6a21e006f972dae11aef5b7740512afa11a3617145cf4df0b1e9420229` |

S0 must turn this ownership outline into an executable ledger with one entry per actual heading/section and
stable identifiers. Initial status is `notYet`; do not invent step counts or mark an entry `same` from this table.

| answer sections / durable step names | owner and proof boundary |
|---|---|
| `licences`: classify, ofUrl, parse/firstKnown, allowList, collection defaults/configured, stated attribution, host statements | S1, including host licence-reader parity; no database needed |
| `pictures`: `figures`, `figures, again (left alone)`, refused/empty; patch fig-a/its end/fig-c, inverted and missing; source asset list/detail/file, media list/facets/show/geo | S2; M4/M6 setup writes restored only until they execute through the real owners |
| `pictures`: links to place/event/finding/source/article, missing/bad relation, delete/again, `asset_links` and `delete_asset_link`; `bookmark a picture` | S3 plus actual personal registry; later source rename/delete also closes library `referrers.txt` lines |
| `pictures`: IIIF info and image requests, including format/region/rotation/size refusals and binary answers | S4; record exact status, MIME, length and digest; supplementary valid sizes required |
| `pictures`: cover upload and four refusals, covers dry run, illustrations of one source, bulk non-job refusal, fill dry run/apply | S8; read after write and final four-table rows, not report-only tests |
| `pictures`: source/place/event JSON, `assets`/`patch_asset` tools, bookmark reads, tiles | S2/S3/S8/S9 with owner services; the tools mutate state before tiles/final rows, so preserve scenario order |
| `pictures`: GET lint and tool lint for `media-licence` | S10's real check via test-side runner; public global runner belongs to M8 |
| `imports`: providers; eleven built-in dry runs and imports; `zq-own` dry/place/event/refresh; `zq-search` dry/place; unknown and bulk refusal; stored/rows | S5/S6/S7, all ten plugins, both fixture collection modes, HTTP trace, rights and checkpoint state |
| `imports`: covers dry run, one with cover, one without, explicit ISBN | S8; stubbed Open Library answers plus state comparison |
| `covers`: dry run, every linked source, again nothing left, one refreshed, covers stored and rows | S8; captured CLI Calibre behavior plus collection-provider execution evidence |
| `exchange`: both sides' caption/figure/link changes | S2/S3 mutation proof on generated branch checkpoints; does not prove bundle or merge execution |
| `exchange`: shared bundle entries/blobs and later bundle media entries | S10 projection proof; full container/scope/incremental export is M8 |
| `exchange`: empty import/its rows, both plan rounds, applied, ledger, home's rows, incremental import/copy's rows | M8 real execution using S10's registered contributions; all sections remain visible and `notYet` until then |

The original pictures oracle asks the wrong binary prefix `/api/media/{uid}/thumb|file`, recording 404. Actual
master routes and emitted URLs use `/media/{uid}/…`. The original IIIF `full` size examples record 400. Preserve
those answers and add correct-URL/valid-size evidence; neither old section proves successful thumbnail delivery
or every advertised crop/scale. The old tile projection replaces UUID text before hashing; raw byte equality
also needs shared restored identities. Capture the precise original normalization, not a broad array sort.

New supporting artifacts must come from committed S0 tooling on pinned master: original comparisons all pass,
updates disabled, fixture-only HTTP/credentials, port-55473 scratch databases, generated checkpoints preserving
bytea and ids, request metadata and green JUnit reports. Provenance includes tool/patch/input/output hashes.
Restored checkpoints establish read preconditions, never completion of the writes that originally produced them.

## 3. Contracts, grants and surface gates

For each slice record its landed commit/PR, exact commands, counts and failures. The same service contract must
run on `Implementation` over Postgres and `InMemory`, with populated source/catalogue port fixtures. Master's
empty cover/figure contracts and empty in-memory `placeThumbs` do not satisfy this gate.

Required shared cases include atomic refusal/rollback, concurrent metadata/link updates, preserved identity and
creator, additive versus replace semantics, hash deduplication and renamed/deleted figures' links, half-period
patches, blank/unknown rights, refreshed revoked records, unanswered targets remaining eligible, and stable
paging/batch selection under ties. All sorted answers use the code-point comparator and unique final key;
test repeated same-state runs, case/accent/punctuation and supplementary Unicode on both twins.

| gate | evidence to attach |
|---|---|
| first-party plugins | wikidata, depicts, met, cleveland, aic, loc, pleiades, opencontext, smithsonian, europeana: per-plugin manifest, offline parser/testkit/traffic results and scan; no ungranted API/image/redirect host |
| free providers | default eight keyless registrations; two disabled optional free-key plugins; explicitly enabled missing-key refusal with zero HTTP; fake-key headers hidden and confined to their API hosts |
| rights | classification/attribution oracle; host allowlists cannot be widened by plugins; completed-record recheck; NC/ND/GFDL optional as master, unknown/ARR always refused; covers local and absent from exported assets/blobs |
| registry projections | OpenAPI, MCP, generated CLI/help, settings and plugin records; one operation/handler, correct read/write grant; no new MCP media import/covers tool asserted as master's behavior |
| actual HTTP | image/file/cache/IIIF routes and headers, admitted/refused callers, no internal data/state change on refusal; source view/page links and card URL resolution |
| jobs | `media-import` and `media-covers` detail/progress, one media run, prompt admission, maintained checkpoints and completed batches on cancellation/restart; maintenance gate and no duplicate work |
| compiler/architecture/native | affected project compile/test, uncached architecture tests, guard/scan canaries and SPI surface; CLI/server native builds and image/converter/plugin smoke where applicable; no rule/suppression change |

Reference pages and generated records change in the implementation commit that declares each operation or
setting. List any contract snapshot change and diff separately from oracle answer files; no answer file may be
re-recorded. The [inventory](../inventory/README.md) media rows include REST, CLI/MCP, config, plugins,
background jobs, binary storage and picture UI seams; the completed slice names which rows it proves.

## 4. Restored-copy equivalence and real-time UI

**Not run.** No backup was restored and no database or provider was contacted for this planning change.
Inventory asset counts are not current measurements. Each implementation evidence entry must include:

- Backup hash/date, master/next revisions, schema, actual table counts/bytea sizes and retained catalogue/source
  density; isolated configurations, runtime/machine and scratch database names, all on port 55473 ending `_test`.
- Read request inventory and counts, normalizations, binary/thumbnail/IIIF digests, facets/filter/paging/card
  cases and all differences; write scripts, final table and file comparisons, refusals and rollback results.
- Raw media tile comparisons over dense areas and zoom/filter combinations, etags/conditional reads and
  invalidation after patches/imports/rights/thumbnail/location/deletion changes.
- Cold and warm p50/p95/max, query counts, concurrency, sample sizes and response sizes for interactive list,
  facets/show/detail/geo, source/place/event hovers, thumbnails, interactive IIIF, tiles, job admission/progress.
  Include background import contention. **≤100 ms** is the required live-density budget; record and fix misses.
- Master's read suite/data check on next-written data, scratch cleanup and the exact scope not exercised.
  Bundle/backup bidirectional cross-reading is then completed with M8. Fixture reads and unit tests cannot
  replace restored-copy write, density or rollback evidence.

## 5. M8 handoff and accepted differences

M8 requires S10's registered four-table ownership, thumbnails cache, `media-licence` check, carried Asset and
AssetLink records/blob access, pure merge decisions, identity/tombstone effects and safe source-figure access
for the mirror. Provider assets, covers, derived thumbnails and media link/check tables retain master's exchange
exclusion; no extra carried kinds are inferred from table ownership. M8 must execute the full `exchange.txt`
sections, including both plan rounds, apply/ledger and final rows, plus backup/restore and maintenance.

**Accepted M7 differences: none added.** Existing owner decisions in [migration §6](../migration.md), including
total ordering and wire problems, still require precise assertions. New surface syntax, permission, image-bound
or provenance differences stay proposed until the owner decides them. A changed answer is not approved by
changing a ledger status. No requirement is waived or transferred beyond the roadmap's explicit M8/M10 work.

Implementation blockers to resolve with concrete evidence are the image-format/native boundary and media
edge, missing batched owner ports, descriptor-driven CLI collection/file/job flows, actual M6 tile integration
and access to restored data for final measurements. None blocks this documentation-only commit. A rule conflict
stops its slice for the milestone issue; no loosening or oracle update is an available workaround.

## 6. Planning-change verification (2026-12-13)

This documentation-only change contains `rewrite/m7/plan.md` and this file, in one commit titled
`Plan M7: media`. `bash scripts/enforcement/format-check.sh` passed both the unparseable-source canary and
the tracked-source check. `just -f docs/Justfile build` passed the strict Zensical build with “No issues found”.
Because that site excludes `rewrite/`, a separate local-target check also passed all 19 Markdown links in these
two files. Git whitespace checking passed. No Scala compile/test, architecture, native build or database suite
was run for this documentation change; those implementation gates remain unproved above. No planning blocker
or new owner decision is outstanding; the concrete implementation prerequisites are recorded in the plan.

## 7. S1 kernel step and format-boundary stop (2026-12-13)

Local work starts at `8c714a51d` on `m7-s1`; neither S1 nor S2 is complete. There was no WIP commit to replace.
The independent kernel step adds `Permission.MediaRead`/`MediaWrite`, their separately minted `Granted` cases,
and `domain.kernel.rights` licence/attribution records and pure rules. Names, versions, ports, translated licence
URLs, first-known name precedence, reusable-family allowlists, statement-before-URL precedence and trimmed
credit/author behavior were read from master's `Licence.scala`, `Attribution.scala`, `LicenceFamilySuite.scala`,
`LicencePolicySuite.scala` and `HostLicences.scala`. An absent unknown licence id is represented by `None` in the
domain. Canonical document URLs are supplied to host attribution constructors rather than embedded in model
code. The plugin host adapter, media settings, media records and complete oracle replay are still missing.
No `licences.txt` or other oracle answer has been copied, changed or re-recorded by this step; no ledger entry
has been marked `same` or `intended` and no migration difference has been accepted.

The first blocked port is S1's required `FiguresSuite` header-measurement case, also used by S2's upload decoder.
At inspected master `411ba5c21f77bb722d9e4423279904fb4d9ef256`:

- `modules/core/src/test/scala/com/histmersion/domain/media/figures/FiguresSuite.scala` builds a 24-byte PNG header
  and requires `Figures.of` to measure it as 40 × 30, filter empty/oversized/nonimage inputs and retain name order.
- `modules/core/src/main/scala/com/histmersion/domain/media/figures/Figures.scala` obtains those dimensions from
  `api.media.ImageSize.of`. That parser reads PNG/GIF/JPEG format identifiers and offsets; it does not require a
  complete decodable image. Substituting full PNG decode would change the required truncated-header case.
- `modules/core/src/main/scala/com/histmersion/domain/media/assets/NewFigure.scala` uses the same parser when an
  upload omits dimensions. Moving the work to a later IIIF slice would leave S2's stored metadata different.

[The format-part decision](../design/modules.md#2-the-kernel-projects) places binary codecs and their fixed
format identifiers/algorithm constants in `boundary-raster`. However,
[`Architecture.rasterWriters`](../../project/enforcement/Architecture.scala) contains only `util.basemap` and
`catalogue`; `areaParts` consequently gives `media-infra` no `boundary-raster` dependency. The existing
[`RasterEdgesSuite`](../../modules/architecture/src/test/scala/com/histmersion/architecture/RasterEdgesSuite.scala)
asserts exactly `Set("util-basemap-infra", "catalogue-infra")`. This is a source/graph finding, not a claimed
compiler failure for a media implementation that does not exist yet. No edge, enforcement source, architecture
test, canary or rule was edited to bypass it.

The proposed prerequisite is an enforcement-only change admitting `media-infra` to the format boundary, with
the corresponding architecture assertion, documentation and integrity proofs. A media-owned model port can
then take parsed dimensions from its infra adapter; format parsing stays out of model/wire/server code. Its
header parser must retain master's lenient measurement semantics independently of S4's bounded full-image
decoder. The task expressly forbids enforcement edits and requires stopping when a slice needs one, so this
prerequisite is reported for the owner instead of implemented. `m7-s2` has not been created from an incomplete S1.

### Local verification of the kernel step

The following sbt commands exited 0 with oracle updates disabled:

```sh
sbt --client "domain-kernel/compile; domain-kernel/testOnly *; Test/compile; media-model/testOnly *; media-infra/testOnly *; media-wire/testOnly *; media-wire-js/testOnly *; media-surface/testOnly *; media-config/testOnly *; architecture/testOnly *; server/testOnly *"
sbt --client "Test/compile; domain-kernel/testOnly *; architecture/testOnly *"
```

The second command verifies the final Scala sources after the committed `ImportConventions.scala` tool normalized
the package/import declarations in `Granted.scala`, `Permission.scala` and `GrantedSuite.scala`. New files were
written individually. No refactoring tool or enforcement file was changed.

| check | observed result and limit |
|---|---|
| Root `Test/compile` | passed twice; the final run took 32 seconds |
| `domain-kernel/testOnly *` | 40 cases in 9 suites, 0 failed/ignored; includes 10 new rights cases and 1 new media-grant case |
| `architecture/testOnly *` | 9 cases in 4 suites, 0 failed/ignored; the existing two-consumer raster assertion still passes |
| Six `media-*` test commands | exited 0; no media sources or suites exist, so these provide no media behavior proof |
| `server/testOnly *` | 681 cases passed in 66 reported suites, 0 failed, 1 ignored suite; **not a clean no-skips gate** |
| Test database | generated server/database test resources name only `127.0.0.1:55473/histmersion_test`; scratch databases are created by the existing `TestDatabase` fixture with `_test` suffixes |
| `bash scripts/enforcement/format-check.sh` | passed the unparseable-source canary and all tracked sources, including the staged new files |
| `scala-cli tools/refactor/ImportConventions.scala -- --check` with the eight changed Scala files | 8 inspected, 0 require changes |
| `git diff --cached --check` | passed |

`RealConverterDbSuite` reports `0 failed, 1 ignored, 0 total`: its checked-in `converter-fixture.conf` has
`enabled = false` unless `HISTMERSION_TEST_CONVERTER` is set. The real converter environment was not prepared or
enabled for this kernel step. Its ignore is recorded as an unmet database-suite gate, despite sbt exiting 0.
No S1 media parser/model/config/row law, full licence oracle, S2 contract, binary digest or restored-copy comparison
was run, and neither slice is marked met.

The tagless clone also prints `fatal: No names found, cannot describe anything.` during sbt loading; it does not
fail either command. Metals 2.0.0-RC1 was attempted over MCP stdio, but its automatic Bloop import generated
`project/metals.sbt`, rejected by the unchanged build with
`[E-GRAPH] project/metals.sbt: build definitions live in project/enforcement only`. Its generated files were
removed, the Metals process exited, and sbt supplied the successful compiler/test results above. Initial
`E-EMPTY`, `E-ARG` and `E-FQN` diagnostics in the new kernel code were corrected without changing any rule.

The kernel step was committed with `git commit -S`; its commit object contains a PGP signature. Independent
`git verify-commit` could not finish because the sandbox denied GPG access to its trust database (`Operation not
permitted`). The requested escalation failed with `Rejected("approval request failed")`. Signature presence is
established; local cryptographic verification is not claimed.
