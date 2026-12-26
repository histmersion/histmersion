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
| **S0** oracle fixture and harness | unchanged five answers and a passing pinned-master run recorded locally (§15); capture and replay unfinished | capture provenance, request/binary/HTTP records, generated SQL checkpoints/identities and complete executable dependency ledger |
| **S1** records, pure rules and rights | config-independent model/host work committed (§9); all 103 of `licences.txt`'s answer lines replayed and every collection allowlist read, per-collection map included, on the Kindlings snapshot (2026-12-20) | complete `licences.txt`; pure reconciliation/matching/date/figure-choice cases and codec/row/parser laws; all existing stored shapes decoded |
| **S2** assets and picture reads/writes | met locally (§40): both twins, storage, surfaces, original read/write checkpoints, restored owner effects, exact cross-reading and measured budgets; no CI claim or push | populated `AssetServiceContract` on both twins; named pictures upload/patch/list/facet/geo/file entries; refused-write rollback and total-order cases; read/write equivalence |
| **S3** semantic links and identity | **met + budget re-run** ("Open slices under the functional bar", 2026-12-26); implemented and validated (§§41–45); the §6 proposals accepted in bulk on 2026-12-20; the loaded-host cold miss is re-measured at M12 S1 | links' contract on both twins; five target kinds, repeated deletion and MCP reads/writes; conversion reconciliation; source/finding referrer tests, picture bookmark and library referrers oracle lines |
| **S4** IIIF/image boundary | implementation, original fixture replay and native codec smoke pass locally (§§47–48); header-only info and region decode bring every rendition of 60 restored live figures within the first-request and warm p95 bounds (2026-12-20 follow-up); synthetic figures over about 4 MP still miss | optimize large-image latency and complete restored-copy/native application coverage; no ≤100 ms acceptance claim |
| **S5** media SPI and host | implemented and validated locally (§49); no push or CI claim | generation 17 signatures, guarded calls, rollback/grants/credentials, retained and targeted generations, call budgets and API-only consumer all pass |
| **S6** ten first-party plugins | all ten implementations and offline proofs committed (§53–54); the entrypoint naming conflict is resolved and the scoped regression passes; LoC and Smithsonian dating grammars on Kindlings 0.4.2 match all 18,939 recorded master answers, and every grammar-dependent `imports.txt` line passes on both twins (2026-12-22, "S6 dating, S7 lease, S8 stored rows"); **met**, landed on `next` with its CI; native CI-proved ("Open slices under the functional bar", 2026-12-26) | — |
| **S7** imports and jobs | atomic core, catalogue snapshots, report rendering and standalone HTTP/MCP declarations validated locally (§§56–61); production worker, job-kind registration and populated lifecycle contracts on both twins supplied in §66; original unknown-provider refusal restored in §70; Own/searched replay passes in §§71–72 and eighteen builtin report/trace/store projections pass on both twins in §73; live pacing/timeouts/retries supplied in §74; provider policy and production operation registration on REST, MCP and the CLI supplied (2026-12-20, "S7 production import wiring"); all 22 builtin report/trace sections, their final rows and the bulk-apply refusal pass on both twins, and media jobs run under the maintenance write lease (2026-12-22); **met** ("Open slices under the functional bar", 2026-12-26): the restored-copy import write/latency comparison is copy equivalence, dropped, and imports at density are part of M12 S1's functional check | complete imports reports/traces/final rows; populated import contract on both twins; Own/searched fixtures; progress, partial failure, checkpoint, cancellation/restart and maintenance tests; copy write comparison |
| **S8** covers, figures and ingest hooks | licence filling and local uploads replayed (§§61–62); illustration choice, Calibre/Open Library acquisition, batched candidates and conversion publication supplied (§§63–65); note-file discovery/publication in §66; production batches/jobs in §69; named-source CLI and further original replay in §70; bounded oversized-cover classification in §71; local CLI note publication, absolute original-body image URLs and production post-ingest selection supplied in §74; creator attribution of the local CLI note import equals master's `via: cli` on a fixture copy (2026-12-20); the Open Library and Calibre replays compare every stored column with master's rows on the Postgres twins (2026-12-22); **met** ("Open slices under the functional bar", 2026-12-26): the restored-copy comparison is dropped, and ingest, re-OCR and note assets on a restored copy are part of M12 S1's functional check | complete covers/Open Library/illustration/fill entries; populated cover/figure contracts on both twins; Calibre/converter fixtures; real source ingest/re-OCR/note-assets integration and copy comparison |
| **S9** cards and pictures' map | not started; needs real M6 tiles and target services | full tile section, catalogue media lines and source/place/event cards; equivalent-place twin cases; raw restored-copy tiles, invalidation and ≤100 ms live-density report |
| **S10** data contribution/M8 handoff | **met** ("Open slices under the functional bar", 2026-12-26): delivered ("S10 contribution and S5d handoff"), executed by M8 S9 (M8 §62) | media-licence contribution; carried entity/blob projections and merge decisions on both twins; registries/cache/job-kind proof; each remaining exchange section assigned to M8 |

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

## 8. Continuation after #517: typed-map derivation stop (2026-12-13)

This section preserves the evidence from the unsplit continuation. Section 9 records the subsequent scope
decision, committed subset and verification after the blocked drafts were set aside.

`git rebase next-base` completed on `m7-s1`. Git dropped the already-applied planning commit `8c714a51d`;
the kernel step is now `000aef820`, above `next-base` at `3e23bbf55`. No WIP commit was present. The approved
`rasterWriters` includes `media`; this continuation makes no enforcement edit. No branch was pushed or stashed,
and `m7-s2` has not been created because S1 is incomplete.

The working changes add the following S1 pieces:

- `ImageHeader` in `boundary-raster` measures PNG, GIF and JPEG headers without requiring pixel decode. The
  media-infra `FigureHeader` adapter passes those dimensions into `NewFigure.File`. The figure test retains
  master's 24-byte, 40 × 30 PNG case, MIME/empty/byte-cap filtering and ordered safe names.
- Media records cover source/provider origins, figure bytes, optional rights fields, asset kinds, displayed-picture
  roles/targets and shared immutable `MediaState`. Pure functions implement safe names, SHA-256, first-surviving
  hash/name deduplication, one-to-one rename/delete reconciliation and code-point name ordering.
- `MediaRecord`/`MediaMatch` express conservative geography, ambiguity, museum/map dates and finer-geography
  precedence over broad external ids. Catalogue's `Geocode.Key.ofLabel` exposes its existing whole-name key,
  so media does not implement a second normalizer. Periods use the kernel's existing refusal of year zero.
- The host licence reader and stated-rights adapter use kernel rules. The SPI addition is deliberately generation
  16 with a new surface record; generations 1–15 are untouched. `Licence.AllowList.from` supplies runtime CSV
  construction, including an empty policy. No plugin registry, provider HTTP call or paid provider was added.
- Media-config declares master's media settings/defaults and both policy key families, with master's limit
  clamping. The config tests cover default/narrow collection policies, overrides, bounds and mistyped values.
  These settings and their tests are **blocked drafts**, not a working config reader.
- `oracle/media/licences.txt` was copied from pinned master
  `4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21`; its SHA-256 is still
  `9f3e596fe221b1180bbaa8b3d0237beb1f5f900f19634d68b0847a0c039a0a7b`.
  `MediaLicencesOracleSuite` is a comparison-only draft covering all seven sections: classification, URLs,
  parse/first-known, allowlists, both config key families, stated attributions and host statements. It contains
  no update path. Its execution is blocked by media-config compilation, so full licence equivalence is unproved.

### Upstream issue draft for the owner

**Title: Derive sconfig map readers using the available key reader**

Kindlings 0.4.1's `ConfigReader` cannot derive the typed per-collection policy map. The repository already
provides a scalar reader for `Asset.Provider` through `NewtypeConfig.given`; that does not make the collection
rule accept it as a map key. Reproduce in this worktree with:

```sh
sbt --client "media-config/compile"
```

The failed declaration is `MediaConfig.Collections.perCollection`:

```scala
final case class Collections(
    licences: Licence.AllowList,
    perCollection: Map[Asset.Provider, Licence.AllowList]
) derives ConfigReader
```

The compiler reports:

```text
The type scala.collection.immutable.Map[
  com.histmersion.domain.media.assets.Asset.Provider.T,
  com.histmersion.domain.kernel.rights.Licence.AllowList.T
] was not handled by any reader derivation rule
The rule handle as collection or map when possible was not applicable,
for the following reasons: Map key type
com.histmersion.domain.media.assets.Asset.Provider.T is not String
(media-config / Compile / compileIncremental) Compilation failed
```

The desired upstream change is to derive map keys using their available `ConfigReader`, preserving their
refusals and the offending key's config path. Upstream tests should include a Pure string newtype, a constrained
string key with a refusal, an empty map and unchanged `Map[String, A]` behavior. Reader/writer round trips should
agree for valid keyed maps. No hand-written map reader, wrapper, raw-key substitution, new library or suppression
has been added here to bridge this gap.

The [libraries skill](../../.agents/skills/libraries/SKILL.md) explicitly says “A gap is fixed upstream, never
worked around (draft the issue for the owner).” [The dependency policy](../design/dependencies.md#1-the-rule)
also requires the upstream fix. Consuming a fixed version would change the Kindlings pin in
`project/enforcement/Versions.scala`; this task forbids enforcement edits. The owner needs to supply that
prerequisite after the upstream fix is published. This draft has not been posted to another repository.

Neither S1 nor S2 is accepted. Row/codec laws, complete source-figure ingest integration, asset service twins,
storage, operations, total SQL order and the two-twin collation case, binary route digests, restored-copy writes
and live-density measurements remain unproved. No oracle step is marked `same` or `intended` by this continuation.

### Continuation verification

The following command exited 0 on the final Scala sources for this continuation; the test summaries report
271 cases across 46 suites, 0 failed and 0 ignored. These are unit/structure/host checks, not a restored-data run.
The media wire, JS wire and surface commands have no media suites yet; their successful exit proves no media
surface behavior.

```sh
sbt --client "media-model/testOnly *; media-infra/testOnly *; boundary-raster/testOnly *; domain-kernel/testOnly *; catalogue-model/testOnly *; architecture/testOnly *; media-wire/testOnly *; media-wire-js/testOnly *; media-surface/testOnly *; util-plugins-host/testOnly *; plugin-api/testOnly *"
```

| project/check | observed result |
|---|---|
| media-model | 13 cases across 4 suites, all passed |
| media-infra | `FiguresSuite`, 1 case passed, including the 24-byte header through the boundary |
| boundary-raster | 97 cases across 6 suites, all passed |
| domain-kernel | 40 cases across 9 suites, all passed |
| catalogue-model | 18 cases across 4 suites, all passed |
| architecture | 12 cases across 5 suites, all passed, including the approved media raster edge |
| util-plugins-host | 74 cases across 11 suites, all passed, including the generation-16 surface checks |
| plugin-api | 16 cases across 6 suites, all passed |
| root `Test/compile` | exited 1 after the aggregate compile; `media-config / Compile / compileIncremental` failed on the typed-map derivation above |
| `server/testOnly *` | exited 1 at the same media-config compile failure; no server suite or licence-oracle comparison ran |
| `media-config/testOnly *` | exited 1 at the same derivation failure, before the settings tests could compile or run |
| `bash scripts/enforcement/format-check.sh` | passed both the unparseable-source canary and all tracked sources |
| `scala-cli tools/refactor/ImportConventions.scala -- --check` on the changed Scala files | 34 inspected; 0 require changes |
| `git diff --cached --check` | passed |
| SPI surface record | generation 16 recorded with `scripts/dev/plugin-api-snapshot.py`; comparison with 15 adds licence-read and rights signatures only |
| oracle answer hash | pinned `licences.txt` SHA-256 unchanged; no answer was re-recorded |

No database or live provider was used by these checks. The tagless clone still logs
`fatal: No names found, cannot describe anything.` on sbt loading, without failing this command. No Metals MCP
tool was exposed for this continuation; the compiler evidence above came from sbt. Early E-ARG, E-PRIMITIVE,
E-FOLD, capture-checking, year-zero fixture and formatting diagnostics were corrected in the new code without
changing rules. The typed-map derivation failure remains unresolved.

The three failed gates were invoked separately, so a failed earlier command did not prevent the later attempts:

```sh
sbt --client "Test/compile"
sbt --client "server/testOnly *"
sbt --client "media-config/testOnly *"
```

Local logs are `target/m7-s1-independent.log`, `target/m7-s1-root-compile.log`,
`target/m7-s1-server-tests.log` and `target/m7-s1-config-tests.log`. They are build output, not committed
evidence or captured answers. Server database-suite execution, including the converter gate discussed in §7,
is still unproved. No test database, provider, restored backup or oracle-update mode was used.

### Proposed coherent commits

No new commit has been made by this continuation. The working changes are grouped as follows; the two blocked
draft groups are not ready to commit as a completed slice.

| proposed subject | files |
|---|---|
| `Measure figure headers in the raster boundary` | `modules/boundary-raster/`'s new `ImageHeader.scala` and `ImageHeaderSuite.scala` |
| `Model media figures and conservative matching decisions` | all new `modules/media/model/` files; `modules/media/infra/`'s `FigureHeader.scala` and `FiguresSuite.scala`; catalogue's `Geocode.scala`; kernel rights' `Licence.scala` runtime allowlist constructor |
| `Add host licence reads and the unchanged media licence oracle` | plugin-api's `Licence.scala`, `LicenceReader.scala`, `MediaRights.scala`, `Plugin.scala` and new `spi/16/plugin-api-api.txt`; util-plugins' `HostLicences.scala`; server's `MediaLicencesOracleSuite.scala` and pinned `oracle/media/licences.txt`; oracle test execution remains blocked |
| `Read media settings with typed collection licence policies` | the three new `modules/media/config/` files: `reference.conf`, `MediaConfig.scala`, `MediaConfigSuite.scala`; blocked on upstream derivation |
| `Record the M7 continuation evidence and Kindlings blocker` | this `rewrite/m7/acceptance.md` update |

## 9. Commit the config-independent subset (2026-12-13)

The coordinator narrowed scope without changing a rule: commit the work that compiles independently of media
config, and wait for an upstream Kindlings release for the typed policy map. No WIP commit was present and no
history reset was needed. The Kindlings pin, enforcement rules and generations 1–15 remain unchanged. No
hand-written reader, raw-key substitution or other derivation workaround was introduced. Nothing was pushed.

| commit | subject | files |
|---|---|---|
| `8785f307b` | Measure figure headers in the raster boundary | `modules/boundary-raster/`: `ImageHeader.scala`, `ImageHeaderSuite.scala` |
| `d22a8beb1` | Model media figures and conservative matching decisions | all 20 new files under `modules/media/model/`; `modules/media/infra/`: `FigureHeader.scala`, `FiguresSuite.scala`; catalogue `Geocode.scala`; kernel rights `Licence.scala` |
| `8c17f696a` | Add host licence reads | `modules/plugin-api/`: `Licence.scala`, `LicenceReader.scala`, `MediaRights.scala`, `Plugin.scala`, `spi/16/plugin-api-api.txt`; `modules/util/plugins/infra/`: `HostLicences.scala` |
| this record | Record the M7 continuation evidence and Kindlings blocker | `rewrite/m7/acceptance.md` |

All three implementation commits were made with `git commit -S`; their commit objects contain PGP signatures.
Independent verification encountered `gpg: Fatal: can't open` the local trust database, followed by
`Operation not permitted`. Retrying `git verify-commit` with escalation returned
`Rejected("approval request failed")`. Signature presence is established; independent cryptographic verification
is not claimed.

### Files waiting for the release

Before restoring their clone paths to committed HEAD, all five drafts were copied byte-for-byte into the
lane's external notes directory `m7-blocked-config/`, preserving the following repository-relative paths.
Its README lists every target and the blocker; each copy was compared with its original. These files were all
new additions, so restoring HEAD removes them from the clone and the committed branch.

| saved file and restoration target | reason it waits |
|---|---|
| `modules/media/config/src/main/resources/reference.conf` | defaults travel with their blocked typed reader |
| `modules/media/config/src/main/scala/com/histmersion/config/media/MediaConfig.scala` | Kindlings 0.4.1 rejects the typed `perCollection` map (§8) |
| `modules/media/config/src/test/scala/com/histmersion/config/media/MediaConfigSuite.scala` | settings and policy tests require that reader |
| `modules/server/src/test/scala/com/histmersion/server/MediaLicencesOracleSuite.scala` | the full comparison requires default/configured media policies |
| `modules/server/src/test/resources/oracle/media/licences.txt` | unchanged pinned answer retained with its comparison suite |

The saved answer retains SHA-256 `9f3e596fe221b1180bbaa8b3d0237beb1f5f900f19634d68b0847a0c039a0a7b`.
No oracle was re-recorded. The generation-16 surface record compared with generation 15 adds 111 lines of
licence-read and media-rights signatures and removes none. This is a new SPI generation, not a change to an
earlier generation's contract.

The upstream error remains exactly the typed-map failure recorded in §8: `Map key type
com.histmersion.domain.media.assets.Asset.Provider.T is not String`. The owner prerequisite is a published
Kindlings fix and a separately authorized pin update; the lane makes no rule-change request. Full licence
oracle parity, config decoding and S1 acceptance remain unproved. S2 remains blocked on completing S1.

### Verification of the committed subset

The implementation tree at `8c17f696a` passed root `Test/compile` after removing the five blocked drafts.
Only this acceptance record changed afterward. The exact commands were:

```sh
sbt --client "Test/compile"
sbt --client "media-model/testOnly *; media-infra/testOnly *; media-config/testOnly *; media-wire/testOnly *; media-wire-js/testOnly *; media-surface/testOnly *; boundary-raster/testOnly *; plugin-api/testOnly *; architecture/testOnly *; util-plugins-host/testOnly *; domain-kernel/testOnly *; catalogue-model/testOnly *; server/testOnly *"
bash scripts/enforcement/format-check.sh
```

For the test run, the lane started its own foreground sbt server with
`HISTMERSION_TEST_CONVERTER=true`, `HISTMERSION_TEST_CONVERTER_DIR` pointing to
`target/m7-s1-converter`, and `PYTHONDONTWRITEBYTECODE=1`, then sent the test commands through the client.
That scratch fixture uses this clone's unchanged `converter/app.py` and the already-installed converter
environment. The test database URL was `jdbc:postgresql://127.0.0.1:55473/histmersion_test`; all database suites
used `_test` scratch names. No provider, restored backup or oracle-update mode was used.

| project/check | observed result |
|---|---|
| root `Test/compile` | passed, exit 0 |
| media-model | 13 cases across 4 suites, all passed |
| media-infra | 1 case in `FiguresSuite`, passed |
| media-config, media-wire, media-wire-js, media-surface | exited 0; no suites remain in these projects, so no settings/wire/surface behavior is proved |
| boundary-raster | 97 cases across 6 suites, all passed |
| plugin-api | 16 cases across 6 suites, all passed |
| architecture | 12 cases across 5 suites, all passed |
| util-plugins-host | 74 cases across 11 suites, all passed |
| domain-kernel | 40 cases across 9 suites, all passed |
| catalogue-model | 18 cases across 4 suites, all passed |
| server | 704 cases across 74 suites, all passed; `RealConverterDbSuite` ran and passed its 1 case |
| format check | passed the unparseable-source canary and every tracked source |
| import-conventions check | 31 changed Scala files inspected; 0 require changes |
| diff whitespace check | passed |

The combined `testOnly *` command exited 0: 975 cases across 120 suites, 0 failed and 0 ignored. The empty
media projects above reported no suites; the remaining summaries reported `cached 0`. The real converter
database gate that remained unproved in §7 was enabled and passed in this run. This does not execute the
set-aside media licence oracle or establish S1 acceptance. The lane's sbt server was shut down afterward;
the existing shared test cluster was left running.

The tagless clone still prints `fatal: No names found, cannot describe anything.` during sbt loading; it does
not fail the build. No Metals MCP tool was exposed; no Scala source correction or symbol lookup was required
for this split. Local build logs are `target/m7-s1-scoped-root-compile.log`, `target/m7-s1-scoped-tests.log`,
`target/m7-s1-scoped-format.log` and `target/m7-s1-scoped-imports.log`.

## 10. S2 storage attempt stopped at separation checking (2026-12-13)

The S2/S3 task started from `58123e00d4c8c798aac7e53b54ecf6617275abfc` on `m7-s3`, with a clean
worktree and no WIP commit. S2 is not accepted and S3 was not started. The lane stopped the storage design at
the task's explicit enforcement boundary; the failures below are additional to the known collections-config gap.
No media oracle step is promoted to `same` or `intended` by this attempt.

### Independent config subset

The three new files under `modules/media/config/` provide a derived reader, reference defaults and tests for
six settings that need no typed-key map: `histmersion.limits.asset-bytes` and media's `default-limit`,
`max-limit`, `display-px`, `thumb-px` and `max-bytes`. Defaults and environment names follow master's
`modules/config/src/main/resources/reference.conf`: 16,777,216 upload bytes, 50/500 import limits,
1280/330 rendition pixels and 8,000,000 rendition bytes. Limit selection preserves the saved S1 draft's
fallback/minimum/cap behavior. This config subset supplies settings only; no new upload or picture route is wired.

`MediaConfig.Collections` remains set aside. The typed
`Map[Asset.Provider, Licence.AllowList]` still needs the upstream Kindlings fix and a separately authorized pin
update recorded in §8–9 and `m7-blocked-config/README.md` in the lane's external notes. There is no substitute
reader, raw-key map, changed pin or hand-written derivation. Restoring the saved full config later requires
merging its independent fields with this subset, rather than overwriting it blindly.

### Storage failure and preserved draft

The attempted conventional `AssetRow` product codec failed with Scala 3.10.2-RC2 and Magnum 2.0.0:

```text
AssetRow.scala:50, derives DbCodec
[E007] Type Mismatch Error
Found:    (iArrays : Seq[IArray[Int]])
Required: Seq[Array[? <: Int]^{any.rd}]
where: any is a root capability classified as Unscoped created in value cols
when checking argument to parameter xss of method concat
This location contains code that was inlined from DbCodec.scala:729
```

The draft's direct byte-array SQL arguments at `AssetRepo.scala:41` and `:60` also failed:

```text
Found:    com.augustnagro.magnum.DbCodec.ByteArrayCodec.type
Required: com.augustnagro.magnum.DbCodec[Array[Byte]^{any.rd}]
Note that capability `any.rd` cannot flow into capture set {}.
```

Both `sbt --client "media-infra/compile"` and the draft root `Test/compile` exited 1. The aggregate also
reported generated byte-array capture failures at `DbCodec.scala:640`, `:814` and `:815`; it ended with
`(media-infra / Compile / compileIncremental) Compilation failed`. The generated-code failure was observed
under media-infra's active separation checking. `project/enforcement/Flags.scala` records the related
Magnum product-derivation deferral for personal-infra, util-identity-infra and util-jobs-infra; it has no
media-infra deferral. No flag, deferral, rule, canary, dependency pin or owner file was edited, and no replacement
product codec was written to bypass the failure.

The owner needs to settle persistence derivation under active separation checking, or supply an upstream
Magnum/compiler fix through a separately authorized prerequisite. These diagnostics establish a failure of the
attempted representation; they do not prove that every compliant representation is blocked. Direct mutable
byte arrays also need an appropriate immutable binary boundary. S2's remaining implementation is paused under
the task's stop instruction, and S3's links/identity work depends on that implementation.

Before restoring their paths to committed HEAD, all eleven draft files were saved in the external notes as
`m7-s2-blocked-storage/draft.patch`, with a README listing paths, reproduction and unfinished work. The patch
was compared byte-for-byte with the staged diff; `git apply --check` passed after restoration. Its SHA-256 is
`337614ac28f18102cffb196aab7e4c8600e4730e7a4e05f632e335be584d612b`.

| proposed coherent step | files and status |
|---|---|
| Read independent media limits without collection policies | `modules/media/config/`'s `MediaConfig.scala`, `reference.conf`, `MediaConfigSuite.scala`; this acceptance record |
| Complete source-figure persistence under separation checking | uncommitted archived draft: media's `Asset.scala`, `NewFigure.scala`, `AssetService.scala`, `SourceFacts.scala`, `AssetRepo.scala`, `AssetStore.scala`, `stored/AssetRow.scala`; library's `LibraryState.scala`, `sources/Source.scala`, `sources/PostgresSourceFacts.scala`; boundary-db's `PeriodDb.scala`; not ready to commit |
| Add semantic asset links and picture identity | S3; no implementation or proposed file changes yet |

The archived service, row and source-facts/touch changes have no new service contracts and are unaccepted.
Provider storage, internal displayed-picture links, media listing/facets/geo, all S2 surfaces and registry checks,
the total-order/collation contract, binary digests, restored-copy equivalence and density measurements remain
unimplemented or unproved. No captured answer was added or re-recorded. Nothing was pushed or stashed.

### Verification of the independent subset

After restoring the eleven archived paths, root `Test/compile` exited 0 on the final Scala sources. The
following `testOnly *` run exited 0 with 1,201 cases across 148 suites, 0 failed and 0 ignored. These checks
exercise the existing services and the new config reader; they do not exercise the archived S2 storage draft.

```sh
sbt --client "Test/compile"
sbt --client "media-model/testOnly *; media-infra/testOnly *; media-config/testOnly *; media-wire/testOnly *; media-wire-js/testOnly *; media-surface/testOnly *; boundary-db/testOnly *; library-model/testOnly *; library-infra/testOnly *; architecture/testOnly *; server/testOnly *"
bash scripts/enforcement/format-check.sh
```

| project/check | observed result |
|---|---|
| root `Test/compile`, independent config subset | passed, exit 0 |
| media-model | 13 cases across 4 suites, all passed |
| media-infra | 1 case in `FiguresSuite`, passed |
| media-config | 3 cases in the new `MediaConfigSuite`, all passed |
| media-wire, media-wire-js, media-surface | exited 0, no suites; no media surface behavior proved |
| boundary-db | 7 cases across 2 suites, all passed; the draft's open-range additions were restored to HEAD |
| library-model | 162 cases across 26 suites, all passed |
| library-infra | 299 cases across 35 suites, all passed |
| architecture | 12 cases across 5 suites, all passed |
| server | 704 cases across 74 suites, all passed, including `RealConverterDbSuite`'s 1 case |
| format check | passed both the unparseable-source canary and every tracked source, including the staged config files |
| import-conventions check | 2 new Scala files inspected; 0 require changes |
| staged and unstaged whitespace checks | passed |

The test summaries reported `cached 0`. A lane-owned sbt server was started with
`HISTMERSION_TEST_CONVERTER=true`, `PYTHONDONTWRITEBYTECODE=1`, the converter directory set to
`target/m7-s2-converter`, and the test database URL set to
`jdbc:postgresql://127.0.0.1:55473/histmersion_test`. The scratch converter uses this clone's unchanged
`converter/app.py` and the installed converter environment. All database suites used `_test` scratch names;
the existing test cluster was left running. No restored live copy, provider or oracle-update mode was used.

The tagless clone still logs `fatal: No names found, cannot describe anything.` on sbt loading; some success
lines retain `1 error` from that diagnostic. The client exited 0 and the suite summaries above report no failed
or ignored test. No Metals MCP tool was exposed; compiler diagnostics came from sbt. Local logs are
`target/m7-s2-draft-root-compile.log`, `target/m7-s2-scoped-root-compile.log`,
`target/m7-s2-scoped-tests.log`, `target/m7-s2-format.log` and `target/m7-s2-imports.log`.

## 11. Immutable binary boundary prerequisite

`boundary-db` now owns `Binary`, an immutable `ArraySeq[Byte]` newtype, and its single-column bytea codec
in `BinaryDb`. Reads copy JDBC arrays into immutable storage; writes copy into fresh JDBC arrays. The codec
does not derive a product codec or expose a captured array to its callers. No compiler flag, rule, canary,
dependency pin or separation-checking deferral changed; `boundary-db` retains its existing flags.

`BinaryDbSuite` checks the binary column representation, all byte values, empty values, defensive reads and
the distinction between SQL NULL and an empty value. `BinaryDbRoundTripSuite` exercises actual PostgreSQL
binding and reading, mutates the source array after binding, and checks present and absent optional SQL
arguments under util-database-infra's separation checking. These laws establish the boundary prerequisite;
they do not establish S2 storage, surfaces or oracle equivalence. The Kindlings collections-map gap in §8
remains upstream work.

Before the boundary commit, root `Test/compile` passed. Uncached `testOnly *` runs passed for boundary-db,
util-database-infra, every media and library JVM part, media-wire-js, library-wire-js, architecture and server:
1,439 cases across 191 suites, 0 failed and 0 ignored. The real converter test was enabled against the scratch
converter; database suites used port 55473 and `_test` names. The format canary and tracked-source check
passed, as did the package/import audit of all four new Scala files. The validation log is
`target/m7-binary-validation.log`. The tagless-clone diagnostic described in §10 still appears at build load;
the build process exited 0 and all suite summaries report success.

## 12. Source-figure storage with explicit row assembly

The saved storage draft has been restored without its failed IArray conversion. `AssetRepo` reads nested
tuples of at most four elements and assembles the thirty stored columns explicitly. Both original and optional
thumbnail bytes use the boundary's `Binary` codec under media-infra's unchanged separation checking.
No product codec, compiler exception, rule change or dependency update was added.

`AssetService` supplies additive upload, conversion replacement, detail/show and atomic metadata patches.
PostgreSQL and the shared-state in-memory twin retain identity and creator, deduplicate incoming figures,
follow source facts, touch the source on upload and invalidate old revisions on replacement. Library implements
the source-facts/touch port and carries `MediaState` alongside its own state. The repository uses binary text
collation and a final uid for source-figure reads. Undated inserts retain master's SQL NULL representation;
metadata rewrites preserve existing open-range representation. Optional period bounds have round-trip laws.

The shared `AssetServiceContract` runs six cases on each twin: additive preservation and source touch,
replacement/rename/delete identity and stale revisions, one-sided patches and atomic inversion refusal,
code-point order including supplementary Unicode under an ICU database collation, rollback after a source-touch
refusal, and missing/empty inputs. Pure `AssetRowSuite` laws cover populated provider fields, absent creation
dates, malformed rows, every kind and undated serialization. `AssetStoredRowSuite` reads a populated PostgreSQL
row through the public service and compares every field, including binary data and thumbnail dimensions; a
corrupt stored digest refuses the whole read. This stored-row fixture is a decoder law, not provider-write proof.

The import-conventions tool normalized only the declarations in `PeriodDb.scala`, `Source.scala`,
`AssetRepo.scala` and the new stored-row integration suite. No oracle answer, registry snapshot or contract
capture was re-recorded. S2 still needs provider operations, displayed-picture persistence, picture queries,
facets/geo/files, surfaces/authorization/registries and oracle read/write comparisons. S3 has not begun.

Before the source-storage commit, root `Test/compile` and uncached `testOnly *` runs passed for boundary-db,
every media and library JVM part, media-wire-js, library-wire-js, architecture and server. The real converter
test was enabled, database suites used port 55473 and `_test` names, and no suite was ignored. The final log
is `target/m7-source-figure-validation.log`. Both format gates and the import audit of all 17 changed Scala
files passed. An earlier root compile correctly failed E-FORMAT on the new SQL interpolation; the file was
formatted and the complete validation was rerun successfully. The tagless-clone load diagnostic remains
unchanged and the final build process exited 0.

## 13. Provider storage and catalogue target facts

`PictureService` and both twins store provider pictures under their provider/key identity. Refreshes require
the expected revision, preserve creation provenance, retain an existing kind and first location, and update the
rendition, thumbnail, rights and source URLs. Rights-only refresh retains bytes even for revoked rights; a
thumbnail setter retains the original figure. File reads return the immutable figure, and thumbnail reads use
the stored thumbnail or master's source/Calibre/Open Library fallback. Missing targets refuse the whole write.
Known-provider reads fetch metadata and revisions without loading binary columns. Insert races return a
conflict rather than leaking a unique-constraint exception.

The media-owned target-facts port is implemented by `CatalogueTargetFacts` over catalogue's `PictureSite.Repository`.
`PostgresPictureSites` owns the place/event SQL: clipped place points, an event's own geometry or its place's,
and the event's outer span. It shares the media transaction without a cross-area join or nested transaction.
Fully open target periods remain undated; covers do not inherit source geography or dates. The catalogue
integration law uses the real land-clipping trigger and checks event fallback/override, open dates, missing
targets and unreadable stored ranges.

The shared asset contract now has ten cases on each twin, including populated provider refreshes, revoked
rights, thumbnail/file fallbacks and two scoped competing refreshes from the same revision. Exactly one refresh
commits and the other answers a conflict. The scoped test explicitly lends its authority through the runtime
resource API; no capture conversion or concurrency exemption was introduced. Target/role vocabulary and
target-fixture laws run in media-model. No enforcement, migration, dependency pin or oracle answer changed.

A period retains whether it was unspecified or explicitly stated. The stored-row laws and restored-state
regression distinguish SQL NULL from `(,)`: a provider refresh can fill the former and preserves the latter,
matching master's coalesce behavior. Metadata-only source patches also retain the stated range and preserve
existing source/original URL columns, which provider updates may change. The representation changes no schema
or wire record.

Final provider validation passed root `Test/compile` and uncached `testOnly *` for boundary-db, every media
and library JVM part, their wire JS twins, catalogue-model, catalogue-infra, architecture and server. The real
converter test was enabled and every database suite used port 55473 with `_test` names. Both format gates
passed, as did the import audit of all 19 changed Scala files. The final process exited 0; its log is
`target/m7-provider-validation.log`. Initial primitive-visibility, exhaustive-match and scoped-authority errors
were fixed in code, and the land-clipping fixture was corrected to exercise the real trigger. No capture error
remains in the codec or its application callers.

## 14. Displayed-picture storage and selection

`DisplayService` and both twins own `media_links` reads, metadata upserts and source picture selection.
Upserts replace property/item/rank and retain an existing matching basis when the new basis is absent.
Selecting a source picture removes other assets only for that source/role; updating the selected picture's
property preserves its existing item, rank and basis. Conversion retains links across figure renames and
cascades deleted assets in PostgreSQL and the shared in-memory state.

Source figure writes, source-targeted provider saves and display selection now use the same source-row locks.
Display writes resolve canonical source keys, lock them in a deterministic order, and lock the asset before
publishing links. The in-memory twin publishes the corresponding state with compare-and-set. Two concurrent
source selections both finish while publishing exactly one selected asset; the shared contract exercises this
alongside the metadata-refresh race. The contract now has fifteen cases on each twin.

Displayed rows use explicit nested tuple assembly and refuse unknown target/role vocabulary without a partial
result. SQL uses binary collation for target/role text and a unique composite ordering. Model ordering compares
target keys by code point and UUIDs by unsigned bytes. Pure and actual PostgreSQL laws cover both signed-long
boundaries, supplemented by an ICU-collation contract with case, accents, private-use and supplementary text.
No schema, enforcement, library pin, suppression, oracle answer or snapshot changed. These are displayed
pictures; S3's semantic links and identity/referrer contribution remain separate work.

Final displayed-picture validation passed root `Test/compile` and uncached `testOnly *` for domain-kernel,
boundary-db, util-database-infra, every media and library JVM part, their wire JS twins, architecture and server.
The real converter test was enabled; no database suite skipped and all scratch databases used port 55473 and
`_test` names. Both format gates and the import audit of all 20 changed Scala files passed. The final process
exited 0; its log is `target/m7-display-validation.log`. Initial test-only Java null assertions were replaced by
non-null UUID constructors without changing a rule or flag.

## 15. Original media answers and provenance

The five original answer files are installed unchanged under server's `oracle/media` test resources.
`scripts/dev/media-oracle-answers.py --verify` compares every byte with pinned master
`4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21` and checks the inventory, byte counts and SHA-256 manifest.
`--install` refuses to overwrite a different answer. No scenario was re-recorded or normalized anew.

The original unmodified master suite passed all four scenarios uncached, with 0 failures and 0 skipped.
The run used GraalVM 25.0.5.0.3 on macOS aarch64, headless AWT, the required test database on port 55473
and oracle updating disabled. The first run's test JVM exited 134; a headless run completed successfully
without source or rule edits. All five answers and the detached checkout remained unchanged.
`--record-master TREE LOG` requires a clean checkout at the exact pin, checks its answer bytes, JUnit counts,
headless runtime property and successful uncached log, and records their hashes in `master-run-provenance.json`.
The successful run log is `target/m7-media-master-headless.log`.

This establishes original answer provenance and the original master execution. Request captures, generated
checkpoints, replay ledger, next comparisons and restored-density measurements remain S0/S2 requirements.
The existing original 404 binary routes and 400 IIIF answers remain intact.

## 16. Picture metadata queries and immutable geometry

`ReadService` and both twins implement picture list/show, provider and licence facets, and geo metadata.
PostgreSQL projects byte counts and thumbnail presence without fetching original or thumbnail payloads.
Displayed targets are fetched in one batch per page. Paging retains its total past the final page. Listing uses
retrieved time descending with nulls last, source key with nulls last, name and a final unsigned uid; text keys
use binary collation. Facets use count descending and code-point keys, and geo uses period start with nulls
last and uid. Every stored metadata row is parsed before the service returns a result.

The shared contract has twenty-one cases on each twin, run under both C and English ICU database collations.
The memory read twin receives the restored collation's folding rule explicitly; PostgreSQL retains its native
ILIKE behavior. Tests cover wildcard escapes, supplementary characters, accented letters, dotted/dotless i,
Greek final sigma, tied pages, target filters, licence/provider facets and exclusive geo windows. The kernel's
matcher has separate ASCII and Unicode laws. No database collation was changed.

Source ownership now retains existing source/original URL metadata in memory as well as PostgreSQL.
Geometry carries an immutable EWKB value and the database owner's point-on-surface projection; ordinary
two-dimensional point inputs use typed coordinates. Both binary forms use the unchanged boundary bytea
codec. A regression retains a polygon vertex at 1e-100 byte for byte through a provider refresh, avoiding
WKT rounding during an unrelated metadata update. Both twins refuse empty geometry in a selected geo result
instead of silently dropping a row or inventing coordinates. Pure geometry and metadata-row laws supplement
the populated stored-row integration tests.

Final validation passed root `Test/compile` and uncached `testOnly *` for newtype, boundary-db, every media
and library JVM part, their wire JS twins, catalogue-model, catalogue-infra, architecture and server:
1,652 cases across 213 suites, 0 failed and 0 ignored. The converter was enabled and every database used
port 55473 with `_test` names. Both format gates, the import audit of all 28 changed Scala files and the
refactor tool's fixture/idempotence check passed. The log is `target/m7-read-acceptance.log`; its process
exited 0. No enforcement, migration, suppression or dependency pin changed. No oracle answer was re-recorded.

These are internal services; S2 still requires wire/surface registration, authorization, reference pages and
the original oracle read/write comparisons. Restored-copy density and cross-reading have not been established.
The pinned-master capture prerequisites are being recovered separately. S2 is not complete and S3 has not begun.

## 17. Strict write inputs preserve omission on encoding

The shared `WireConfig.Strict` now omits an absent outer `None` when encoding a write input, while retaining
`Some(None)` as an explicit JSON null. This completes the existing M4 null-clearing policy: a client can decode
and re-encode a patch without turning every omitted field into a clear. Unknown fields are still refused.
`PatchCodecSuite` proves all three states and strict rejection on JVM and Scala.js. Configuration stays in
wire-kernel; no local codec configuration, hand-written codec, rule exception or enforcement edit was added.

Validation passed root `Test/compile` and uncached `testOnly *` for wire-kernel and its JS twin, boundary-db,
every media and library JVM part and their JS wire twins, catalogue/research/personal wire on both platforms,
architecture and server: 1,726 cases across 251 suites, 0 failed and 0 ignored. The converter was enabled,
databases used port 55473 and `_test` names, and both format checks passed. The log is
`target/m7-shared-write-policy-final.log`, exit 0. The run includes the source-metadata and media-wire work
described in the following sections; it is not S2 surface or equivalence acceptance.

## 18. Source metadata and explicit field clearing

`ReadService.figures` and `detail` project source figure metadata, hashes, inclusive dates, point-on-surface
coordinates and creation provenance without selecting bytea payloads. `SourceRow` assembles sixteen columns
explicitly and refuses malformed kind, period, point or creator data without a partial result. Canonical source
facts are read through the library port. A missing source returns an empty metadata list, matching master's
REST read; detail remains not found. The original MCP tool differs on an unknown source, so its shared-surface
policy still requires the pending explicit decision before equivalence can be claimed.

`Asset.Patch` now represents omission, clearing and replacement with nested options. Both twins retain an
omitted field, clear an explicitly absent value, preserve the other date bound, and reject stale revisions.
The repository writes the complete period value assembled by the service, allowing a deliberate clear to
restore SQL NULL while an omitted patch preserves an existing stated-open range. Identity, original bytes,
creation provenance and source-touch behavior are retained. The shared contract now has twenty-three cases
on each twin under both C and ICU, including full metadata reads and explicit clearing. The complete validation
in §17 passed these cases and the new stored-metadata laws. Wire/surface registration is still unfinished.

## 19. Media wire records and immutable binary transfer

Media wire records now describe source details, upload inputs, revisioned patches, picture pages, facets,
targets and geo results. Write inputs use the shared strict policy, including omission versus explicit null.
Kind and target words derive JSON and schema from the same enum definitions. Binary transfer copies the
remaining bytes of a received buffer into an immutable value and copies again when producing an outgoing
buffer. Laws cover defensive copying, empty buffers, strict input rejection and patch round trips on JVM
and Scala.js. The complete validation in §17 includes these laws and architecture checks. These records
are not yet registered endpoints; surface and oracle acceptance remain outstanding.

## 20. Reproducible master HTTP checkpoint capture

`scripts/dev/media-oracle-capture.py --run DIRECTORY` applies the committed test-only fixture patch to the
pinned detached master checkout and runs the original suite with comparisons enabled. It refuses unrelated
checkout changes and existing capture output, isolates configuration and temporary paths, and permits only
loopback port-55473 test databases. Each HTTP exchange retains a pre-request generated SQL checkpoint,
request and response body hashes, status and headers. Secret headers are hidden; isolated temporary paths
use a replay placeholder. Artifact verification rejects changed bytes and unbound local paths.

The runner validation exited 0: all four original scenarios passed, all five answer files matched the pinned
master, and all 209 HTTP exchanges and artifact digests verified. Supporting output is in
`target/m7-media-capture-run3`; it is not committed as a completed replay corpus. Direct controller calls,
provider fixture traces, the complete executable ledger, supplementary correct binary URLs and replay against
next are still required by S0/S2. This evidence does not establish restored-copy density or cross-reading.

## 21. Supporting fixture installation checks

`scripts/dev/media-oracle-fixtures.py` checks the pinned master, the exact capture patch, all five unchanged
answers, the successful uncached log and a JUnit report containing four passes with no skips. It records
runtime and artifact provenance, refuses replacement of different evidence, and verifies a complete artifact
inventory, hashes and lengths. The verifier rejects unlisted files and paths outside the fixture directory.
Three Python tests passed for tampering, unlisted data and path traversal. A read-only check of capture run 3
confirmed four passing original scenarios and 343 supporting artifacts. Installation is a separate generated-data
step; this tool does not classify the full oracle ledger or establish replay equivalence.

## 22. Retained generated HTTP checkpoints

The verified run-3 artifacts are installed under `oracle/media/http`: 209 HTTP exchanges and 343 supporting
files totaling 14,907,761 bytes, plus their provenance manifest. Installation and a full digest/inventory check
passed. The original five answer files remain unchanged. The retained SQL was generated before each request;
request and response bodies, statuses, headers and original body hashes are retained. The isolated temporary
root uses the documented replay placeholder. This is supporting HTTP evidence, not the complete S0 executable
ledger: direct controller/provider traces, supplementary binary requests, sequence write replay and the
restored-density evidence remain outstanding.

## 23. JSON boundary byte decoding and canonical identities

The JSON boundary decodes basic base64 into immutable bytes and retains a typed decoder refusal. It accepts
padded/unpadded input and outer whitespace, preserves an empty value, and refuses invalid characters and MIME
whitespace. A separate canonical UUID parser preserves master's 404 behavior for malformed picture references
while accepting uppercase hex and outer whitespace. Both sets of laws passed on JVM and Scala.js. No codec,
schema, flag, dependency pin or enforcement rule was replaced or relaxed.

The surface validation passed root `Test/compile` and uncached boundary-json on both platforms, boundary-db,
every media/library JVM part and their JS wire twins, architecture and server. The first architecture run found
a duplicate `Wording` name; the committed rename tool changed the new object to `MediaWording`, and the rerun
passed root compilation, media-surface, architecture and all 82 server suites. Across the completed checks,
1,573 cases in 210 suite executions passed with no ignored tests. Logs are `target/m7-media-surfaces-acceptance.log`
and `target/m7-media-surfaces-acceptance-final.log`. Later Markdown usability laws are checked separately below.

## 24. Upload admission stays with the source owner

`AssetService.admitted` asks the library-owned source port to parse and resolve an upload's source before any
payload is decoded. The in-memory and PostgreSQL owners share the distinction between an invalid citekey
(usage error), an unknown valid citekey (not found) and a canonical existing key. Read behavior is retained.
The shared contract now has twenty-four cases on each of the four C/ICU twins; admission leaves the source
and figure state unchanged. These cases and the existing ordering, rollback and stored-row laws passed in §23.

## 25. Registered picture reads and revisioned figure writes

The shared registry now serves picture list/show/facets/geo, binary originals/thumbnails, source detail/file,
base64 uploads and revisioned metadata patches. `media.read` and `media.write` are independently lent before
service calls. REST, MCP, generated CLI declarations, wording and reference pages are composed together;
binary responses and legacy base64 upload retain their written HTTP-only reasons. Metadata pages retain
master's field names, offsets, filters and total ordering. Binary reads retain MIME and cache headers, including
figure/cover fallback and the old incorrect API binary URLs' 404s. Malformed picture references remain 404.

Uploads check the source before decoding, retain supplied MIME, compute the actual digest, measure missing
dimensions through the raster port and refuse the whole batch on a bad payload. The legacy accepted-input
count is retained. Patches retain omission, clear explicit nulls, refuse stale revisions with 409 and leave all
metadata unchanged on an inverted period. Read Markdown exposes identifiers, revisions, licences and credit.
Two additional wire laws passed on JVM/JS, and the focused HTTP/MCP suites passed. A composition regression
first reproduced the two same-seeded ID generators' collision, then passed with one shared media ID source.
The final rerun passed root `Test/compile`, architecture and all 83 server suites with no failures or ignores;
logs are `target/m7-media-markdown-validation.log` and `target/m7-media-composition-acceptance.log`.
The final import audit and format gate passed. No rule, flag, pin, suppression or original answer changed.

S2 is still incomplete: the source-list MCP policy question remains open, the original read/write sequences
have not yet been replayed against next, and restored-copy cross-reading and density timings remain unproven.
The source metadata list service/controller is implemented, but its shared operation is held for that policy.
S3 has not begun. Current nightly backups were subsequently located through the deployment notes; their
archive and capacity checks precede any isolated port-55473 restoration.

## 26. Identified restored-copy source and resource guard

The newest available archive is `histmersion-20261213T025359Z.dump`, 8,516,865,210 bytes, SHA-256
`e7bb95afe1becbc71a9eebfe0396e7c3cdadf1ef9afe92b0503e362832ea7aaa`. Its custom-format TOC records
PostgreSQL 18.6 and 1,098 entries; database creation specifies UTF-8 with libc C collation. The seven retained
migration-history rows run from the version-109 baseline through version 116. A read-only streamed data extraction counted 19,880,311,091 SQL
bytes without retaining private rows. The initial local disk check showed 42 GiB available.

`scripts/dev/media-restored-copy.py` fixes all connections to loopback port 55473, permits only `_test` names,
refuses an existing database, restores in one transaction and checks disk headroom throughout. It terminates
only its own restore process and removes only a database it created if restoration fails. Diagnostics are
retained as a byte count and hash rather than private row text. Three tests passed for unsafe names,
exhausted/disabled headroom and preserving a pre-existing database. Copies are restored and measured one at
a time; this source inspection is not evidence that a restored copy or the density comparisons have passed.

## 27. First restored copy and independent native-copy support

The guarded restoration of that archive to `histmersion_m7_s3_master_test` succeeded in 807.073 seconds with
no diagnostic output. Logical database size was 18,942,138,047 bytes; measured free space afterward was
25,412,452,352 bytes. It contains 26,217 assets: 22,891 source figures and 3,326 provider pictures, with
6,049,428,592 original-byte and 172,391,484 thumbnail-byte totals. Counts are 4,827 media links, zero semantic
asset links and 60,800 checks. Asset period bounds at year zero and empty asset geometries both counted zero.
Only aggregate metadata was retained; private rows were not exported.

A second full physical restore would not retain the 10 GiB reserve. PostgreSQL 18 offers
[`file_copy_method=clone` with `CREATE DATABASE ... STRATEGY=FILE_COPY`](https://www.postgresql.org/docs/18/runtime-config-resource.html#GUC-FILE-COPY-METHOD).
The helper now exposes this as an explicit test-to-test copy, using a connection-local option. Four guard
tests passed. A live tiny-database probe succeeded: changing the clone's value from 1 to 2 left its source
at 1; both probe databases were then removed. The full second baseline will use that native independent
copy of the restored state, rather than a second archive replay, and will record size and space measurements.
This establishes neither read/write equivalence nor latency acceptance yet.

## 28. Independent restored baselines and complete media fingerprints

The native independent copy to `histmersion_m7_s3_next_test` succeeded in 0.545 seconds, with a logical size
of 18,945,201,855 bytes and 25,259,323,392 bytes free afterward. The method was one complete archive restore
followed by PostgreSQL's native `CLONE FILE_COPY`, not two archive replays. Both copies use port 55473 and
retain the adopted version-116 schema. Neither application had written to them when these baselines were measured.

`scripts/dev/media-restored-fingerprint.py` reads every column of the four owned tables in primary-key order.
It includes original and thumbnail lengths and SHA-256 digests, distinguishes NULL from empty bytes and retains
all metadata in the row digest. Connections are read-only; only counts, schema and aggregate digests are emitted.
Both baselines matched, including the counts and byte totals in §27:

| table | rows | aggregate SHA-256 |
|---|---:|---|
| assets | 26,217 | `fd6191386f4fe2f97ac976e2da53a7119e3cbeea9d997dc8f38fdf3584c92c65` |
| media_links | 4,827 | `111e02046d18a1d7e0bdd28e946911565d54ba38392f856736aff2b5024159da` |
| asset_links | 0 | `e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855` |
| media_checks | 60,800 | `2aada3eeb6f23570aa7cb751a3590c9468468ec8781c0b5fc96a202a8d30811f` |

Fingerprinting took 9.213 and 9.068 seconds. The synthetic integration check passed primary-key ordering,
same-length byte-change detection, NULL/empty distinction and restoring the original state; its own database
was removed afterward. Four restore-guard tests passed, including refusal of names PostgreSQL would truncate.
No private rows or payloads were exported. Baseline equality establishes the starting state only; HTTP
equivalence, mutations, cross-reading and density timings remain outstanding.

## 29. Original source and picture HTTP reads replayed

`MediaOracleReadSuite` restores the generated pre-request state and compares all 33 retained S2 HTTP reads
against next's PostgreSQL-backed composition. It checks statuses, content types, cache headers, binary bytes
and JSON field values without sorting arrays. Only the required additive identity/revision fields and the
shared problem envelope are projected; equivalent instant spellings retain their full precision.

The first application comparison found missing facet `allowed` fields, fractional retrieval timestamps where
master emits whole seconds, different missing-file sentences and plain-text unknown API responses. The code
now preserves those observable answers. All 33 comparisons passed, including original incorrect binary-prefix
404s and both source file reads. The five original answers remain byte-identical to pinned master.

Source listing is registered once for REST, MCP `assets` and CLI `assets`, with `media.read` authorization and
the retained file-table Markdown. It follows REST's empty-list behavior for a missing source across projections;
the difference from master's MCP refusal is recorded as proposed in migration §6. The earlier policy question
does not hold the implementation. Reference pages and the explicit MCP declaration expectations were updated.

The complete required gate passed root `Test/compile`, uncached boundary-db, every media/library part, both JS
wire twins, architecture and all 84 server suites: 1,589 cases in 206 suite executions, with no failures or ignores. The format gate and the
17-file import audit passed. Logs are `target/m7-media-read-replay-acceptance.log`,
`target/m7-media-read-replay-format.log` and `target/m7-media-read-replay-imports.log`.
This establishes captured reads, not the writes that originally produced their checkpoints. Sequential write
replay, restored-copy application comparisons, cross-reading and density measurements still precede S2 completion.

## 30. Original source writes replayed in sequence

`MediaOracleWriteSuite` restores only the generated checkpoint before the first source upload, then executes
the nine original POST/PATCH requests (captures 4–12). It compares their original answers and the generated
post-sequence checkpoint, preserving array order and every stored field except generated asset identity,
origin and update time and source touch time. All four refusals compare complete snapshots of the four owned
tables and sources. Separate checks retain immutable identity, creator and byte fields between writes.

The original inverted-bound refusal requires source, filename and both signed years in the problem; the
service now carries that information before either twin can mutate state. All four twins assert the rich
problem and rollback. A missing provider thumbnail retains master's `No picture` sentence, with a surface
regression test. The focused run passed 99 cases in seven suite executions, without failures or ignores
(`target/m7-sql-observation-validation3.log`), including the sequential replay, four service twins and two
boundary/surface checks. This is focused evidence, not a replacement for the complete slice gate.

## 31. Restored source writes and compact creator storage

The first nine-request replay on the real copies matched every HTTP answer and refusal snapshot but failed
the final-row comparison: `ValueError: final owned rows differ beyond generated probe identities and update
times`. Redacted column comparison isolated `creator`: master stored only `kind` and `surface`, while next
also stored four null optional keys. `StoredCreator.column` now translates the shared derived creator JSON
with PostgreSQL `jsonb_strip_nulls` at the database boundary. The shared JSON codec and its existing null
policy remain unchanged. All six creator variants round-trip through the compact column test. The focused
creator/storage/figure run passed 111 cases (`target/m7-creator-storage-validation.log`).

The guarded reset tool verified the identified archive and the three probe payloads before removing only
those probes from the two copies. It restored the affected source's exact archived touch time and verified
all four original media fingerprints from §28. Fixture reset used transaction-local replica mode so cleanup
did not create artificial deletion effects. It does not claim that unrelated audit tables were replayed from
the archive.

After the fix, the complete restored nine-request write replay passed (`target/m7-restored-write-comparison2.json`):
three added assets per copy, all original answers equal, all four refusals unchanged, all pre-existing assets
unchanged and the other three owned tables unchanged. The final normalized asset aggregate matched on both
copies: `d0aacd7d71d8f38c59ea9ce83f8cc7089c9f2953021b2dc6182431578e84a2ab`. Only the new probes' `uid`, `origin`
and `updated_at` were excluded; source fields were retained except touch time. No private source keys or
payloads were exported into the report.

## 32. Restored reads measured with SQL and service counters

The observed fresh-server run compared 101 data-derived read cases with twenty warm samples per case and
side (`target/m7-restored-read-observed-comparison.json`). It matched 100 answers. The only difference was
the empty page at offset 999999: master total 0, next total 26217. The precise assertion is recorded as a
proposed migration difference, not an accepted `intended` oracle result.

The next first list request took 159.467 ms: service 48.878 ms, including three SQL calls totaling 27.608 ms.
Its twenty warm samples had p50 14.615, p95 19.541 and max 20.008 ms. Facets used two SQL calls and took
10.917 ms first request; geo used two and took 32.323 ms. All other first requests and all warm samples stayed
within 100 ms in this run. The first list miss fails the interactive gate; this run does not complete S2.
Earlier fresh runs also retain their misses rather than being replaced by the faster observed run.

Counters observe application SQL boundary calls, not driver protocol exchanges. They expose no SQL text,
parameters or database handles, and bracket exceptions as well as successful reads, writes and streams.
The SQL observer law passed on PostgreSQL. First-request measurements do not evict operating-system caches.
Attaching JFR to the isolated server failed with `java.io.IOException: Operation not permitted`; the required
escalation was rejected with `approval request failed`. No recording was made. Ordinary source counters
provide the measurements above without privileged attachment.

## 33. Cross-reading the written copies

Pinned master read next's written database and next read master's written database, using both application
versions against the same copy each time. This preserves the stored identities during read comparison.
The next-written comparison covered 101 cases; the master-written comparison covered 119. The reader samples
the first four source figures and unions the three known replay probes, so a probe already among the first
four is measured once. Both directions include the newly written figure metadata, original bytes and
thumbnail fallback, plus old source URLs and the provider/filter cases. Status, MIME, cache behavior, bytes,
timestamps and ordered JSON arrays matched apart from the precisely asserted proposed empty-page total.

Reports are `target/m7-cross-read-next-written.json` and `target/m7-cross-read-master-written.json`.
The latter used a fresh next process and retained its 181.243 ms first-list miss: request-phase counters
measured 30.169 ms decoding, 69.077 ms handling/encoding and 110.398 ms through body completion. The service
occupied 48.340 ms, including three SQL calls totaling 21.545 ms. The already-running next process passed
the 100 ms timing assertion in the former report. These results establish cross-read compatibility, while
the proposed pagination difference keeps full parity acceptance open.

## 34. HTTP readiness and the first media request

A diagnostic unmatched-root request before publishing the next server's port returned 404 and performed
zero application SQL and zero media service calls. Its subsequent first media list took 80.171 ms, including
three SQL calls; twenty warm samples had p50 14.097, p95 17.871 and max 18.933 ms. All 101 cases stayed within
100 ms, with largest warm sample 24.402 ms (`target/m7-startup-probe-experiment.json`). This is explicitly a
diagnostic experiment rather than acceptance of a test-only warm-up.

[ADR 0066](../../docs/adr/0066-http-readiness-before-listener-announcement.md) applies HTTP readiness to
production startup. The server checks its existing health operation through the configured HTTP client before
announcing the actual bound port; failure stops the binding. The health answer or a configured authentication
refusal verifies the HTTP security path. The fixture uses the same implementation and asserts that HTTP
readiness performed no application SQL or media reads. Dynamic listener URIs use the URI constructor with the
configured host and actual port, including IPv6 authorities. No URL destination or timeout is added in code.
The original startup misses remain recorded. Fresh-process measurements and the complete required gate
must validate this production change before S2 can complete.

The restored reader keeps `same: false` for an unaccepted total difference and exits unsuccessfully even when
its precise proposed-difference assertion and latency checks pass. A regression checks that this proposal
cannot silently become an accepted oracle result. The restored-tool tests passed 24 cases, including bounded
fresh-process repetition. Each repeated next process must announce a distinct JVM pid.

## 35. Repeated startup measurements and database-session readiness

The unmatched-404 readiness implementation was measured in three fresh JVMs, with distinct pids checked by
the launcher. Reports `target/m7-readiness-fresh-{1,2,3}.json` retain first-list times 181.865, 92.180 and
104.736 ms; the second run also had a 105.172 ms first geo read. All answers still matched apart from the
proposed total. A single faster diagnostic sample did not establish the budget.

The geo query's fresh-backend plan had no JIT, 67.950 ms total execution and only 4.269 ms inside its plan
nodes. Calling `postgis_lib_version()` first reduced execution to 2.391 ms, with 2.306 ms in plan nodes.
[ADR 0067](../../docs/adr/0067-initialize-postgis-in-database-sessions.md) establishes the library when each
physical application-pool connection is created. Empty databases open before the extension exists; successful
migration replaces bootstrap connections and borrows an initialized replacement. The separate advisory-lock
pool retains its ownership. There are no schema, index or global PostgreSQL configuration changes.

The focused PostgreSQL/session/health/oracle run passed 41 cases in five suites, with no failures or ignores
(`target/m7-session-readiness-validation.log`). It checks empty bootstrap, connection replacement, geometry
reads and each newly allocated physical session, as well as actual HTTP oracle reads/writes. The earlier full
required gate passed 1,642 cases in 221 suites, including all 86 server suites, before these session changes
(`target/m7-s2-final-acceptance2.log`); it must be repeated for the final implementation.

Three subsequent session-ready processes retained all answers in `target/m7-session-fresh-{1,2,3}.json`.
The first list/geo times were 67.583/28.593, 179.841/49.692 and 64.649/27.167 ms. The first run also retained
a 192.728 ms warm page at offset 10000; 190.304 ms was within its three SQL calls. Every measured request
in the third run stayed within 100 ms. Another lane's compilation was observed consuming about 9.7 CPU cores
during this measurement period; no other process was stopped. These runs retain their misses. Subsequent
reports record load averages and logical CPU count explicitly.

## 36. Page keys before fetching wide metadata

The deep-page query sorted a projected row of estimated width 554. Its plan reported 277 temporary blocks
written and 248 read. A materialized page of identifiers reduced the pagination sort's width to 88 with zero
temporary blocks; the final metadata sort covered only the selected rows. The isolated plan observations took
17.788 and 28.920 ms respectively under shared-machine load, so they establish spill removal rather than a
latency improvement by themselves.

`MediaRepo.list` now pages identifiers with the complete existing order before joining the selected assets
back to their metadata. The final order repeats all keys, including uid. Counts remain a separate exact query
and display targets remain one batched query. The change reads only media-owned tables and adds no schema
object, index, result cache or PostgreSQL setting. Contracts, original HTTP comparisons and fresh restored-copy
timings must validate this shape before S2 completes.

## 37. Repeated first-media and warm budgets after the fixes

`target/m7-keypage-fresh-{1,2,3}.json` records three distinct next JVMs against the next-written copy,
cross-read by pinned master. Each run covered 101 cases, included all three newly written figures and
measured twenty warm samples per case and side. All 303 next first requests and 6,060 next warm requests
stayed within 100 ms. The largest first request was 86.275 ms and the largest warm request was 65.566 ms.
Only the precise proposed empty-page-total difference remained; it still makes parity acceptance fail.

| operation | first-media samples | cold p50 / p95 / max ms | warm p95 range ms | warm max ms | application SQL calls |
|---|---:|---|---|---:|---:|
| list | 3 | 67.547 / 86.275 / 86.275 | 14.686–15.973 | 18.221 | 3 |
| facets | 3 | 11.669 / 11.943 / 11.943 | 8.152–9.464 | 11.474 | 2 |
| geo | 3 | 29.033 / 30.140 / 30.140 | 11.989–33.827 | 36.993 | 2 |
| page at offset 10000 | 3 | 15.140 / 15.401 / 15.401 | 15.075–15.996 | 17.863 | 3 |

Warm p95 ranges summarize the three independent twenty-sample distributions; they are not a pooled percentile.
The host reported 14 logical CPUs, Darwin/arm64. The one-minute load averages at run starts were 6.413,
4.292 and 3.159 after the observed heavy compilation had finished. Reports retain first/warm response sizes,
hashes, SQL/service/HTTP phase measurements and load averages. SQL counts exclude pool lifecycle and driver
protocol; every measured media request executes its own queries. Cold here means the first request for that
case after production HTTP and database-session readiness. Operating-system caches were not evicted.

## 38. Source-touch and map-invalidation checkpoints

The sequential write replay now restores all ten generated states around the nine writes and checks the
stored result after every request, not only the final state. It additionally compares ordered map records
(only their generated id is excluded), complete tombstones and source-touch occurrence. Refusals retain
the exact map records and source timestamps as well as all owned media rows.

This found a missing media invalidation on capture 5: skipping persistence for an already-stored figure
omitted master's map event. Retained figures now go through the ordinary conflict-safe insert attempt;
zero affected rows is required, so stored identity, bytes, metadata and provenance remain intact. The
adopted trigger emits the transaction's media invalidation. The next check found that repeating a source
touch under a fixed clock reused its timestamp. Both source-facts twins now advance it monotonically at
microsecond precision. [ADR 0069](../../docs/adr/0069-retain-duplicate-figure-write-effects.md) records the
decision and its checks.

The extended replay and all four service twins plus the stored-row suite passed 98 cases in six suites,
with no failures or ignores (`target/m7-source-effects-validation3.log`). The shared contract checks a fresh
source revision on a repeated upload. The guarded real-copy reset again restored all four original media
fingerprints and the source's exact archived touch time (`target/m7-restored-reset-result2.json`). It retains
earlier map-event history; the new real-copy replay checks each side's unchanged prior owner records and
compares newly appended ordered events, rather than claiming that this reset replayed every owner table.

## 39. Restored write replay with owner effects

The final source-writer replay on both real copies passed all nine requests and every refusal
(`target/m7-restored-write-comparison3.json`). It checks complete prior map records and tombstones remain
unchanged, compares newly appended map records in order with their weights, and checks whether each source
touch occurred. Both versions touched the source at captures 4 and 5. Their per-step new map-record counts
were `2, 2, 0, 0, 1, 1, 1, 0, 0`; each ordered delta matched exactly after excluding only generated map ids.
All four refused requests preserved the exact owner state as well as media rows and the source.

Each copy gained three assets. All pre-existing assets and the other three owned media tables stayed
unchanged. The final normalized asset aggregate again matched on both sides:
`d0aacd7d71d8f38c59ea9ce83f8cc7089c9f2953021b2dc6182431578e84a2ab`. Only new probe `uid`, `origin` and
`updated_at` were excluded. Existing source fields were retained except touch time; its occurrence is now
checked separately. Reports contain response sizes/hashes and owner-effect hashes, not private records.

`SourceTimeSuite` adds a deterministic law for a repeated clock, a backward clock and a later offered clock.
The final import audit passed all 106 changed Scala files, and the complete format gate passed, including
its required failing canary. The 24 restored-tool tests passed. No protected enforcement path differs from
the task's starting revision.

## 40. Exact final S2 cross-reads and legacy page totals

The proposed empty-page count correction was not adopted. `PictureControllers` projects an empty domain page
to master's `total: 0`, retaining the requested offset and absent next page. The service keeps the exact full
count required by kernel paging. A route regression checks the legacy response, and the proposed migration
line was removed. The earlier pagination question therefore does not block this task or imply acceptance of
a behavioral change.

After the final source-write replay, pinned master and next cross-read each written copy:

| written copy | cases | newly written figures included | exact answers | largest first request ms | largest warm request ms |
|---|---:|---:|---|---:|---:|
| next | 101 | 3 | all equal | 60.386 | 16.435 |
| master | 119 | 3 | all equal | 62.498 | 15.803 |

Both runs used a fresh next JVM after production HTTP/database-session readiness, with twenty warm samples
per case and side. All measured next requests stayed within 100 ms. Status, ordered JSON values, binary bytes,
timestamps, MIME and cache headers matched; only the required added identity/revision fields and shared error
envelope were projected. Reports are `target/m7-s2-cross-read-next-final.json` and
`target/m7-s2-cross-read-master-final.json`; both commands exited successfully. All five original answer files
remain unchanged. The earlier failing measurements and intermediate proposed count difference remain visible
above as diagnostic evidence, not final exceptions.

The final required gate passed root `Test/compile` and uncached `testOnly *` for boundary-db, every media and
library part (including both JS wire twins), architecture and all 86 server suites. The SQL-owner suite was
also run uncached. Total: 1,647 cases in 223 suite executions, zero failures or ignores
(`target/m7-s2-finished-gate.log`). The format gate, its failing canary and the 106-file import audit passed
(`target/m7-s2-finished-format.log`, `target/m7-s2-finished-imports.log`). The 24 restored-tool tests passed.
No rule, compiler flag, canary, dependency pin or applied migration changed. S2 is complete locally; no push,
CI result or completion of the other M7 slices is implied.

## 41. Semantic links, owner referrers and picture identity

S3 adds a transactional semantic-link service and explicit stored-row assembly for the adopted
`asset_links` table. The shared contract runs on PostgreSQL and the in-memory twin. It covers all five
target kinds, stable numeric ordering, blank filters, source and target aliases, identical concurrent
creates, repeated deletion, retained creator and UUID, conversion filename reconciliation, source/finding
rename and deletion, later-referrer refusal rollback, and create versus source-rename races. Stored-row
laws exercise every relation/target vocabulary combination and refuse unreadable vocabulary or creator
data as a whole read. No migration, enforcement rule, compiler flag or dependency pin changes.

Picture identities contribute UUID and optional caption to the actual personal registry through a
metadata-only batch. Figure rename preserves identity; figure removal and source deletion expose the
stored removal fate. HTTP and MCP tests exercise the real registry, rights, alias filters, creator
surface and a picture bookmark. The operation registry carries an authenticated caller surface and
declared tool argument names, so MCP attribution and camel-case filters survive its HTTP forwarding.
[ADR 0070](../../docs/adr/0070-operation-caller-surfaces-and-tool-arguments.md) and
[ADR 0071](../../docs/adr/0071-semantic-link-storage-and-picture-identities.md) explain the design.

The S3 composition review found that S2's figure and picture command declarations were missing from the
server's generated CLI listing and entitlement inventory. Both now register once, with a regression
checking the descriptors. The three semantic-link commands use that same composition. The original
MCP names for reading and deleting remain; explicit creation and its generated CLI syntax are proposed
in migration §6. Invalid relation input now returns typed 400 before SQL, whereas the pinned original
returns an unhandled 500. That difference is asserted explicitly; neither it nor the command split is
claimed accepted or an exact answer match.

`MediaLinkOracleSuite` replays original HTTP captures 13–22 and MCP captures 141–145 against their
stored checkpoints. It checks ordered link rows, preserved owner state, exact refused-write state,
creator surface, deletion identity and existing tombstones. Only new generated numeric ids, UUID,
origin and update time are mapped; stored creation time, creator and annotations remain checked.
`MediaOracleReadSuite` now checks 38 original reads, including semantic links and picture bookmarks.
`LibraryReferrersReplay` also compares media column reports, owned rows, counts and identity fates.
Its initial failure exposed reversed referrer registration order; registering media before research
restored the original column order. All original answer files remain unchanged.

The first full gate failed `ConceptSuite` with `[E-CONCEPT] Controllers is defined twice among the
surface parts` and the corresponding `Handlers` conflict. `AssetLinkControllers` now owns nested
handlers; no architecture exception or rule edit was introduced. The corrected full gate and the
real-copy measurements are recorded below after their commands finish.

## 42. Restored semantic-link writes

The guarded `media-restored-links.py` replay ran original HTTP captures 13–22 through pinned master and
next on their independent restored copies, using the three retained S2 figure probes. All ten requests
completed. Valid answers and ordered stored rows matched; every refusal preserved all four media tables,
the source, map records and tombstones. Existing media rows and owner history remained unchanged. Both
copies now contain five semantic links and the new deletion tombstone with the deleted link's UUID and
origin. The normalized link aggregate is
`1965b8635399b4d3fd8b591da99e36140336c022fe6329fc1304c4d4762e27db`.

The report (`target/m7-s3-restored-links.json`) has `stored_contract: true` and `within_100ms: true`;
the largest next request was 93.606375 ms. It deliberately has `same: false` and exits 1 because capture
19 returns master's 500 and next's typed 400. The comparison does not convert an unaccepted proposal
into a passing exact replay. New generated link numeric ids, UUID, origin and update time are mapped;
creator, creation time, annotations and all existing records remain checked. Original deleted numeric
ids are mapped independently on each copy because rejecting before SQL does not consume a sequence value.

Both owned server launchers exited 0 after their explicit shutdown endpoint. No live database, backup,
original answer file or protected enforcement path was changed. The restored-tool tests passed all 27
cases, including a guard that refuses to accept a report containing a proposed status difference.

## 43. Atomic in-memory owner publication

Review found a source-rename window in the initial in-memory referrer: it moved media before the source's
atomic update. A deterministic later callback creates a real link during that window, without sleeps or
thread timing. Before the fix it failed with `NonEmptyVector(MissingFigure(zqfig2001_tell,a.png))`
(`target/m7-s3-interleaved-before4.log`). The test fixture first exposed a captured grant in its stored
callback (`capability grant³ cannot flow into capture set {}`); the fixture now constructs its local test
grant at use instead of storing a capability. No capture flag or rule changed.

The media state now owns pure rename/delete transformations. In-memory source referrers contribute those
transformations to the source's final atomic state update, after every referrer admits the write. A refused
rename publishes neither source nor media changes and cannot restore a stale media snapshot over a link
created independently during the callback. The regression checks successful and refused renames; the same
publication mechanism carries source deletion and removal identities. Native storage and the restored
write replay in §42 are unchanged by this in-memory correction.

The first callback traversal failed `[E-FOLD] foldLeft rebuilds a
com.histmersion.domain.library.LibraryState per element: write a @tailrec loop`; it now uses explicit
tail recursion. Initial separate default callback parameters failed `[E198] unused explicit parameter`
under `-Werror`. The callback protocol now carries one closed `Source.Referrer.Update` record containing
the current state and rename/deletion event; media handles both cases, and independent referrers retain
the current state. No warning suppression, dummy argument use or compiler-setting change was added.

The focused validation passed 31 cases across five suites, with no failures or ignores
(`target/m7-s3-atomic-owner-validation3.log`). The subsequent full gate passed root `Test/compile` and
all required uncached parts plus the changed boundary-json, wire-kernel twins, operations and SQL-owner
parts: 1,869 cases in 276 suite executions, zero failures or ignores (`target/m7-s3-finished-gate.log`).
Its 91 server suites include the new atomic-publication regression. The earlier MCP contract inventory
failure named exactly the three newly offered link commands; those additions are now listed explicitly.
The frozen contract resource and all original media/library answer files remain unchanged.

## 44. Source-filter compatibility and native picture bookmark writes

The first cross-read on the next-written copy checked 112 cases with twenty warm samples per side
(`target/m7-s3-cross-read-next.json`). Every next request met 100 ms, but the command exited 1:
`blank-semantic-links` differed at `$.links:length` and `$.total`. Master's controller rejects a supplied
blank source spelling before its service trims other blank filters; next had treated it as no source
filter and returned all links. The wire source spelling parser now preserves an empty page for blank or
padded source filters. Filename and target blanks retain their absent-filter behavior, and the internal
service keeps its original trimming contract. An HTTP/MCP regression checks the distinction, and the
restored read inventory also includes a padded actual source key. This compatibility fix adds no proposed
behavioral difference. The parser returns `Option[Source]`; its initial public Boolean form failed
`[E-PRIMITIVE] a public definition of a wire part takes or returns Boolean for a concept: use a newtype`.
No primitive-type exception was introduced.

The native bookmark replay uses original POST capture 33 and its following generated checkpoint. It
creates through the real personal registry and PostgreSQL bookmark repository, checks the picture title
and target UUID, and compares all stored bookmark columns except the new bookmark id and origin. It also
checks that all media rows, source state, map history and existing tombstones remain unchanged. The original
GET remains in the 38-read suite; this is additional write evidence rather than a restored read standing
in for a write.

The additional replay found two implementation gaps. POST initially returned the UUID
`01a2711e-e3c0-78dc-903c-13478901927c` as `title` instead of `The cove`. After resolving the view, its stored
creator still differed: next wrote `{"kind":"manual","surface":null,...}`, while the original wrote
`{"kind":"unattributed","surface":"rest"}`. Creation now returns a resolved `Listed[Bookmark]` view and
uses the authenticated caller surface. Native descriptions are prepared before the write transaction;
the in-memory twin resolves before publishing its compare-and-set update. A shared personal contract checks
that a refused description preserves both a new bookmark's absence and an existing bookmark's label/time.
[ADR 0072](../../docs/adr/0072-resolve-created-bookmark-views-before-writing.md) records the design.

The initial test used the generic harness clock (`2026-12-05T10:15:30Z`) instead of the original
`2026-01-02T03:04:05Z`; the replay now supplies the original clock explicitly. The creator handler's initial
delegation wildcard failed `[E-WILDCARD] case _ on PersonalOperations hides a case added later: name every
case`; all delegated cases are now named. The original answers and stored checkpoint are unchanged, and
creator, title or timestamp fields were not dropped from comparison to conceal these failures.

The next stored-row check also exposed extra null creator members. Bookmark insertion had used
`StoredCreator.written` directly; it now uses the existing `StoredCreator.column` writer, which emits the
original sparse JSON shape. The comparison still checks the complete creator document. Metadata descriptions
are prepared before borrowing the write connection, and the natural key is rechecked in the write transaction.

## 45. Final S3 gates and measured cross-reads

The focused personal/surface/oracle validation passed 89 cases in 14 suite executions
(`target/m7-s3-bookmark-views-validation4.log`). The expanded required gate then passed root `Test/compile`
and uncached `testOnly *` for all requested parts, plus boundary-json, both wire-kernel twins, operations,
SQL ownership and the changed personal parts: 1,967 cases in 292 suite executions, zero failures or ignores
(`target/m7-s3-finished-gate2.log`). The fully staged tree also passed root `Test/compile`, including the
tracked non-Scala comment check (`target/m7-s3-staged-test-compile.log`). The final format gate and its
negative canary passed (`target/m7-s3-finished-format.log`); the import audit found no changes needed in
69 Scala files. All 27 restored-tool tests passed. No protected enforcement file or original answer changed.

The first final cross-read on next-written data matched all 113 cases exactly, including blank and padded
source filters, but missed the timing gate on its first list: 158.56725 ms, with a largest warm list request
of 17.759 ms (`target/m7-s3-cross-read-next-final.json`, exit 1). The cold list recorded three SQL calls
taking 47.430667 ms, service time 105.77725 ms and handled time 139.598125 ms. Host load at the start was
15.24462890625 on 14 logical CPUs. Every other cold and warm next request stayed within 100 ms. This report
remains a failed timing measurement; exact answers do not turn it into a passing budget result.

Additional measurements use distinct fresh next JVMs, with no application read or metadata query before
the production readiness announcement. They retain twenty warm samples per case and side. The ordinary
media-list implementation is unchanged from the S2 paging fix; no endpoint warm-up or comparison exception
was added. Results on both written copies are recorded below after the repeated processes complete.

| written copy / fresh next run | cases | exact answers | within 100 ms | largest first request ms | largest warm request ms | starting host load |
|---|---:|---|---|---:|---:|---:|
| next / initial final measurement | 113 | all equal | no | 158.567250 | 17.759 | 15.245 |
| next / repeated process 1 | 113 | all equal | no | 141.360916 | 20.941 | 15.363 |
| next / repeated process 2 | 113 | all equal | yes | 66.684167 | 15.823 | 10.759 |
| next / repeated process 3 | 113 | all equal | yes | 57.935500 | 15.965 | 6.767 |
| master / final process | 131 | all equal | yes | 68.103500 | 17.549 | 13.840 |

The repeated reports are `target/m7-s3-cross-read-next-repeat1.json` through `repeat3.json`; master-written
data is in `target/m7-s3-cross-read-master-final.json`. Repeated process 1 failed the first list only;
its SQL time was 36.341667 ms and service time 97.147791 ms. All passing commands exited 0; failed timing
commands exited 1. This establishes exact cross-reading of both written copies and passing measured budgets
in three fresh processes; it does not establish a universal cold budget under host contention. No endpoint
pre-warming, source change between samples, operating-system cache eviction or background-import claim is
made. The distinct next PIDs and clean exits are recorded by the server launchers. All owned servers exited 0.

Each inventory includes the three S2 probe figures, five newly stored semantic links, filtered link reads
for all five target kinds, missing/blank/padded source cases and picture bookmark reads. The real archive
had zero semantic links; five probes are the measured semantic-link density, alongside 26,220 assets and
the retained live source/catalogue density. The original archive hash, restore/copy method, schema and
byte totals remain those in §§33–34. No second archive replay or live-database change is implied.

S2 is complete locally and S3's implementation, shared contracts, native storage, actual surfaces and
original media/library comparisons are validated locally. The unknown-relation status and split MCP/CLI
creation syntax remain explicit proposed migration differences, not accepted `intended` oracle entries.
The S2 missing-source tool-list proposal also remains visible in migration §6. The Kindlings collections-map
gap remains upstream; no workaround, rule change or new deferral was introduced. No push or CI claim is made.

## 46. S4 implementation and compiler report

S4 is unfinished. The branch contains the task-authorized Chimney prerequisite, cherry-picked from
`enf-chimney-everywhere` (`3de18706331f51075d6e852edc0cd916fdcb9b00`, local commit `357ce7ade`).
Only its two files, `project/enforcement/Architecture.scala` and `rewrite/design/modules.md`, change
enforcement or its prerequisite documentation. No further enforcement change, dependency pin change,
warning suppression or replacement for a required derivation was added. S5 has not started.

The pending S4 implementation supplies pure region/size/format parsing, clipping and sizing; bounded
image decoding, crop, bilinear rendering and JPEG/PNG encoding; a Chimney adapter; HTTP operation
declarations and media-read authorization; public-URL encoding, CORS and immutable image cache headers;
strictly positive input-byte, source-pixel, output-pixel and output-byte budgets, rebuilt with the public URL.
The fixed protocol identifiers live in the raster format part. Encoding uses a bounded seekable memory
stream; the boundary does not change ImageIO's process-wide cache settings or expose mutable pixels.
The existing header parser moves unchanged under `Image.Header`, as required by E-PREFIX after adding
`Image`. The existing `RenameType` tool performed the mechanical rename after its fixture and idempotence
test passed; nesting and the two consumer imports were then adjusted explicitly.

The mandatory crop conversion fails with the current Scala `3.10.2-RC2`, Hearth `0.4.6` and Chimney `2.1.2`:

```text
ImageRenderer.scala: region.transformInto[Image.Crop]
Missing symbol position (defaulting to position 0): method extent
This is a compiler bug. Please report it.
No warnings can be incurred under -Werror
(media-infra / Compile / compileIncremental) Compilation failed
```

`sbt --client "media-infra/compile"` is the project reproducer. The diagnostic is recorded in
`target/m7-s4-compile.log` and the initial root `Test/compile` report,
`target/m7-s4-root-test-compile.log`. The latter also recorded initial boundary-test and handler-placement
errors; those were corrected with the required lenses and nested handler, rather than exemptions.
The required crop derivation remains present. No getter was removed or rewritten to conceal its diagnostic.

Draft upstream report, not submitted: **Chimney derivation under `-Xcheck-macros` reads separately compiled
product members without symbol positions.** A two-stage standalone reproduction first packages a four-field
`Crop` with an `extent` method, then compiles a consumer deriving `Crop` to a matching `ImageCrop`, with
Chimney `2.1.2`, Scala `3.10.2-RC2`, `-Xcheck-macros` and `-Werror`. Without this repository's pre-existing
tuple-accessor warning matcher, that reproduction first reports the same missing-position diagnostic for
`_1` (`target/m7-s4-symbol-output.log`); compiling both sources together does not reproduce it. The project
reproduction above reports `extent`. The appropriate prerequisite is a corrected compiler/derivation
release or an explicit owner decision about the diagnostic. This task does not authorize changing pins or flags.

There is a separate acceptance conflict requiring the owner's answer: the original capture for
`pct:10,10,50,50/30,20/0/default.png` is a refusal, while S4 asks for valid percentage crops. The proposed
grammar supports percentages, but that does not make the saved refusal equivalent. The capture remains
unchanged, its read is now selected by the oracle suite, and no normalizer hides the status difference.
The alternatives are an explicit documented behavior change, or retaining the HTTP refusal while testing
percentage calculations internally. No acceptance decision is inferred from this implementation.

The first ordinary JVM raster test run aborted its fork with exit 134 before the new image suite completed
(`target/m7-s4-available-gate2.log`). With headless AWT and the installed GraalVM `25.0.5.0.3`, all 111 raster
cases passed, including six new image cases: PNG/JPEG determinism and dimensions, transparent-to-white JPEG,
bilinear midpoint and cropped origin, corrupt/truncated bytes, pre-decode budgets and output limits.
All 26 model cases and four config cases also passed (`target/m7-s4-available-gate4.log`). Its wire test
found that the default URI path encoder retains `&`; the URL builder now uses the same complete form-encoding
semantics as master, replacing only encoded spaces with `%20`. The failing report remains recorded.

No live-size IIIF measurement, native image proof or passing HTTP/oracle replay is claimed. Those checks
require a compiling media adapter. The installed JVM is not the newer `.sdkmanrc` pin, so the headless
fixture run is JVM evidence only. The Kindlings collections-map gap remains on hold: collection-policy
config, its full licence oracle and later provider import wiring still depend on it; independent image
budgets do not use that map. No paid provider, captured answer or restored/live database row was changed.

Proposed coherent S4 commits, still pending validation:

| subject | files |
|---|---|
| `Define bounded IIIF grammar and raster transformations` | `boundary-raster`: `Image.scala`, `IiifProfile.scala`, removed `ImageHeader.scala`, `ImageHeaderSuite.scala`, `ImageSuite.scala`; media model `Iiif.scala` and its suite; media infra `ImageRenderer.scala`, `FigureHeader.scala` |
| `Expose IIIF routes with live image budgets` | media wire `Iiif.scala`, `IiifOperations.scala` and wire suite; media surface `IiifControllers.scala`, `MediaWording.scala`; media config `IiifConfig.scala`, `MediaConfig.scala`, its suite and `reference.conf`; settings `reference.conf`; server `Composition.scala`, `ServerAnswers.scala`, `histmersionServer.scala`, `TestComposition.scala`, `MediaOracle.scala`; REST/config reference pages and this evidence |

The prerequisite is committed. The S4 code remains staged and uncommitted; neither S4 nor S5 is marked met.

Final independent validation passed 305 cases in 59 suite executions, with zero failures or ignores:
111 raster, 26 media model and four media config cases in `target/m7-s4-available-gate4.log`; the other
164 cases in `target/m7-s4-available-gate5.log`. The latter runs uncached `testOnly *` for both media wire
platforms, media surface, plugin-api, every util-plugins part (including host and both wire platforms), and
architecture. Parts with no test classes reported zero tests; none is counted as a passing case. The URL
encoding regression passes on both JVM and Scala.js. This is additional independent proof, not an accepted
IIIF oracle or performance result.

The final root `Test/compile` exits 1 with `media-infra / Compile / compileIncremental` as its sole failing
task (`target/m7-s4-final-root-test-compile.log`); its crop conversion still reports the `extent` diagnostic
above. The staged source tree passed `scripts/enforcement/format-check.sh`, including its failing canary
(`target/m7-s4-finished-format.log`), and the package/import audit passed all 21 changed Scala files
(`target/m7-s4-finished-imports.log`). The existing header parser's four cases still pass after nesting it;
its width/height conversion now uses Chimney as required. Original media captures and answer files are
unchanged. No S4 behavior is marked `intended`, no S5 SPI surface is recorded, and nothing was pushed.

The explicit `server/testOnly *` and `media-infra/testOnly *` attempts also exit 1 at that same dependency
conversion (`target/m7-s4-server-test.log`, `target/m7-s4-media-infra-test.log`), before any cases in those
parts run. Test launchers use only the existing test
cluster on port 55473 and a `_test` database. Metals `2.0.0-RC1` could start, but importing this build
generated `project/metals.sbt`, which fails E-GRAPH; the generated file was removed. Its module list
contained only the meta-build, and its compile-file request returned `Compilation cancelled.` The diagnostics
above are from sbt. No Metals symbol or compile success is claimed.

## 47. S4 owner decisions and resumed validation (2026-12-14)

The owner identifies the `extent` diagnostic in §46 as the harmless Hearth warning already covered by the
suppression policy. PR #534's single `wconf-any-method` commit `a8ccc6ef984d836cf2eccb1f491c7937f1636dfa`
is cherry-picked as `054b8e099b`; only `project/enforcement/Flags.scala` changes. The Chimney crop derivation
remains intact. Root `Test/compile` now passes (`target/m7-s4-resumed-root-compile.log`). The earlier diagnostic
is historical, not a remaining blocker.

The owner chooses master's percentage-region refusal. S4 accepts only full/square and pixel regions; the pure
parser regression includes `pct:10,10,50,50`. HTTP returns 400 with
`'pct:10,10,50,50' is not an IIIF region (e.g. full, 10,20,300,400)`.
**Percentage regions** are a possible later feature, outside S4. The plan and REST reference reflect this
decision; original captures and answer files are unchanged.

Supplementary HTTP coverage exercises valid max, width, height, exact and best-fit sizes, clipped pixel
regions, PNG/JPEG, dimensions, CORS/cache/MIME headers and the percentage refusal. The timing runner uses
deterministic textured PNGs at 1280 × 960, 2048 × 1536 and 4096 × 3072, actual source upload and IIIF HTTP,
one caller and stable response SHA-256 checks. It reports first-request and warm p50/p95/max separately.
It uses the in-memory service twin and cannot establish restored database, background-import contention
or native-image performance.

Database validation currently cannot run: port 55473 refuses connections, and initializing an isolated
cluster fails with `FATAL: could not create shared memory segment: Operation not permitted` at `shmget`.
The required escalation was rejected with `approval request failed`. No other database port was used.
The installed validation JVM is GraalVM 25.0.5.0.3, older than the coordinated pin; native proof remains open.

The resumed root `Test/compile` and uncached independent gate pass on that JVM: 306 cases in 60 suite
executions, zero failures or ignores (`target/m7-s4-resumed-gate2.log`). The gate includes every media part
except infra, raster, plugin-api, every util-plugins part, architecture and the supplementary IIIF HTTP suite.
The full server `testOnly *` attempt exits 1: 744 cases pass and 188 database-dependent cases fail with
`Connection to 127.0.0.1:55473 refused. Check that the hostname and port are correct and that the postmaster
is accepting TCP/IP connections.` The real-converter suite was disabled in that attempt (one ignore), so
the server gate is not met (`target/m7-s4-resumed-server.log`).

The separate `media-infra/testOnly *` passes all 15 cases in six suites
(`target/m7-s4-resumed-media-infra2.log`). Its contract twins live in the server and remain among the
database-dependent failures above. A thin-client attempt first failed to connect to the batch server;
the recorded passing retry uses `--server -batch` to retain the supplied test environment.

The tracked-source format gate and its negative canary pass (`target/m7-s4-resumed-format2.log`). The
package/import audit passes all 23 changed Scala files (`target/m7-s4-resumed-imports.log`). The timing
script passes Python bytecode compilation. No original media capture, answer or snapshot was re-recorded.

## 48. S4 live-size HTTP timing (2026-12-14)

The two proposed S4 implementation steps are signed commits `7aa9c55a6` and `d58cf1847`. The timing run
uses the verified pinned GraalVM 25.0.5.1 archive (SHA-256
`19ef5175f18fe2a957a5ec4cc3dd263a164e88ae621cf80ee1c715ede72469f0`), headless AWT, one process, one caller,
30 warm requests per case and complete response-body reads over loopback HTTP. Synthetic textured RGB PNGs
have 1,257,014, 3,510,809 and 13,020,122 input bytes at the three dimensions below. Every repeated response
has the initial response's SHA-256. No cache eviction, parallel-import or restored-density claim is made.
The first request is the first of that rendition in this process, not a separately restarted JVM for every row.

| source pixels | rendition | first ms | warm p95 ms | warm max ms |
|---|---|---:|---:|---:|
| 1280 × 960 | info | 104.5 | 26.3 | 28.3 |
| 1280 × 960 | JPEG width 330 | 107.9 | 24.7 | 25.5 |
| 1280 × 960 | JPEG width 1280 | 45.2 | 69.3 | 69.3 |
| 1280 × 960 | PNG crop 800 × 600 to width 640 | 75.5 | 70.9 | 87.7 |
| 2048 × 1536 | info | 108.5 | 89.4 | 104.5 |
| 2048 × 1536 | JPEG width 330 | 80.4 | 101.1 | 122.0 |
| 2048 × 1536 | JPEG width 1280 | 123.2 | 153.5 | 164.3 |
| 2048 × 1536 | PNG crop 800 × 600 to width 640 | 128.6 | 136.3 | 139.5 |
| 4096 × 3072 | info | 201.9 | 198.9 | 312.5 |
| 4096 × 3072 | JPEG width 330 | 171.9 | 239.3 | 277.8 |
| 4096 × 3072 | JPEG width 1280 | 175.1 | 191.5 | 215.4 |
| 4096 × 3072 | PNG crop 800 × 600 to width 640 | 184.2 | 237.2 | 349.2 |

The runner exits 0 (`target/m7-s4-iiif-timing3.jsonl`, server log with the same stem). **The ≤100 ms target is
not met.** S4 remains open for image-path optimization and restored-copy proof. Supporting S5 API work
is independent of that performance result. No budget or acceptance criterion is relaxed.

The initial runner reached only the first image: larger uploads returned 400 with
`the json data at body cannot be read — too long string exceeded 'maxCharBufSize'` before IIIF executed
(`target/m7-s4-iiif-timing-errors.log`). The corrected test server seeds the same media service directly
through a test-only binary fixture endpoint; production IIIF requests and all image budgets remain unchanged.
This establishes large stored-image rendering, not successful large JSON/base64 uploads. The failed run and
the intervening compile/format failures remain in their numbered logs. Its first cold info/JPEG-330 requests
were 294.9/314.4 ms; they are not discarded from the performance evidence.

The test cluster subsequently became available on port 55473. The final gate executes the original HTTP
captures, including percentage refusals and successful IIIF byte answers: `MediaOracleReadSuite` passes all
49 cases. The full server run also executes both contract twins, original writes, links and the real converter;
its 933 cases pass without an ignore. The earlier connection refusals and disabled converter are superseded
by this completed run, not hidden. No capture, oracle answer or normalization was changed.

Native validation uses `server/Test/runMain com.histmersion.server.iiifNativeSmoke` and a native executable
built from that compiled test entry point and the resolved server test classpath. The same fixture crops,
scales, encodes and decodes PNG and JPEG, checking output dimensions. Both runs print `IIIF_NATIVE_OK PNG JPEG`.
The initial native binary built but exited 1 at
`java.lang.NoSuchMethodError: sun.java2d.Disposer.addRecord(Ljava/lang/Object;JJ)V`.
The pinned JVM tracing agent ran the complete smoke and generated unified metadata; `native-image-utils
generate` merged it with the existing server record. Every old reflection type and resource entry is retained,
and the record contains no test-class reference. The merged record has 351 reflection and 48 resource entries.
The native rebuild and runtime smoke exit 0 (`target/m7-s4-iiif-native-build3.log`,
`target/m7-s4-iiif-native-smoke2.log`); two builder warnings concern deprecated no-fallback options.

This is native image-codec execution with the builder's adjacent JDK libraries, not an installed bundle or
native HTTP server smoke. Whole-application/bundle verification remains separate. No handwritten JNI record,
new dependency, reflection in application code, compiler flag change or enforcement edit was needed.

The follow-up validation commit owns `scripts/dev/media-iiif-timing.py`, server test entry points
`iiifTimingServer.scala` and `iiifNativeSmoke.scala`, the generated server `reachability-metadata.json` and
this evidence. Its subject is `Measure IIIF latency and verify native rendering`.

## 49. S5 media SPI and guarded host (2026-12-14)

Generation 17 adds `MediaCollection`, item/rendition/matching records, place/event targets, Own search and
completion reports, and `Plugin.Context.mediaCollections`. Existing generation-16 `MediaRights` and licence
reading are reused. The SPI carries its own values and `Plugin.Failure`; it acquires no host authority.
The host stages the registry behind the `media-collections` manifest grant, reserves the ten first-party ids,
checks duplicate registrations, includes media in credential settlement/rollback and retains old generations
while targeted reloads replace selected contributions. Plugin reports expose `media-collection:<id>`.

Metadata, readiness, place/event searches, Own batches and single/batch completion execute through the
existing guard and budget journal. Metadata access stays inside the generation loan; only its pure tuple
leaves the loan for Chimney conversion to the host description. This fixes the builder's capability capture
without an unchecked cast, manual DTO conversion or suppression. HTTP pacing is lent around a caller's import;
the testkit uses the contribution owner's HTTP grants and resolved credentials. Host matching, rights admission
and writes remain host decisions for S7, rather than callbacks added to the SPI.

The API-only testkit fixture registers searched and Own collections. Tests execute their real guarded calls,
retain relevance/ranks, per-item unreadability and unanswered targets, complete batches, and prove registration
rollback, withheld grants, reserved/duplicate ids, unresolved secret references, retained old generations,
targeted reload/disable, metadata exceptions and call overruns. Every media member is checked in the call journal;
duplicate target inputs are refused before invoking the collection. First-party settings route `histmersion.media`
changes to all ten media plugins and target a plugin's own settings separately. `upstreams-media` supplies
master-compatible HTML text, tracking-parameter and safe filename helpers under safe mode and explicit nulls.
The collections-map Kindlings gap recorded in §8 remains upstream; no handwritten reader or pin change was added.

The new SPI record contains 3,242 JVM signature lines and matches the compiled generation 17 API. Previous
generation records are unchanged. The deliberate `plugin-testkit/testkitApiUpdate` adds 31 signature lines,
removes none, and covers the four wrappers and `NoMedia` problem; its check passes. No oracle or contract
answer was re-recorded. The public SPI/testkit records and plugin developer documentation change together.

The final required command runs root `Test/compile`, uncached `testOnly *` for all media parts, raster,
plugin-api, every util-plugins part, architecture and server, plus plugin-testkit and upstreams-media.
It exits 0 on pinned GraalVM 25.0.5.1: **1,292 cases in 174 suite executions, zero failures or ignores**
(`target/m7-s5-full-gate5.log`). Non-server parts account for 359 cases; server accounts for 933, including
49 original media HTTP reads and the enabled real converter. Every database uses port 55473 and a `_test`
name. The post-metadata root compile, architecture tests and testkit API check also pass
(`target/m7-s5-final-compile.log`). The format gate and negative canary pass
(`target/m7-s5-final-format2.log`), and the package/import audit passes 36 Scala files
(`target/m7-s5-final-imports.log`). The final helper parity adjustment passes a separate root compile,
all three helper cases and architecture tests (`target/m7-s5-final-text-check.log`).

No new owner decision or accepted behavior difference is introduced. S4's measured latency misses remain
open; the 100 ms criterion is unchanged. S6's ten provider implementations and S7's policy/import execution
are not claimed by the S5 host or its synthetic external consumer.

The coherent S5 commit is `Add the media SPI and guard collection calls`, with this file manifest:

| area | changed files, relative to its source/resource root unless stated |
|---|---|
| plugin-api | `Plugin.scala`; new `MediaCollection.scala`, `MediaCompleted.scala`, `MediaEvent.scala`, `MediaFound.scala`, `MediaItem.scala`, `MediaMatchRule.scala`, `MediaPlace.scala`, `MediaRendition.scala`, `MediaTarget.scala`, `MediaUse.scala`; test `MediaSpiSuite.scala`; `spi/README.md` and `spi/17/plugin-api-api.txt` |
| util-plugins model | `Grants.scala`, `PluginSet.scala`, `ProviderCalled.scala`, `Staged.scala` |
| util-plugins host | `PluginContext.scala`, `PluginHost.scala`, `guard/Guarded.scala`, new `guard/MediaCall.scala`; tests `MediaHostSuite.scala` and `guard/probe/MediaProbe.scala` |
| util-plugins config | `FirstPartySettings.scala`; test `PluginsConfigSuite.scala` |
| util-plugins wire/surface | `PluginsReport.scala`, its suite, and `PluginsControllers.scala` |
| plugin-testkit | `PluginHarness.scala`, `TestkitProblem.scala`, new test `PluginMediaSuite.scala`; `api/README.md` and generated `api/public-api.txt` |
| API-only fixture | `TestkitProbePlugin.scala`, new `MediaProbe.scala`, `META-INF/histmersion/grants/testkit-probe.conf` |
| upstreams-media | new `MediaText.scala` and `MediaTextSuite.scala` |
| documentation | `docs/user-guide/plugins/developing.md` and this acceptance record |

## 50. S6 scan prerequisite and library-boundary blocker (2026-12-14)

This section records the inherited attempt. Section 51 supersedes its library-boundary blocker after the
owner's explicit approval; its test results describe that earlier tree only.

The S6 branch starts clean at `a897e4e892ae60bbcf2f8a25613f12a036334356`. There is no WIP commit to
replace. Master supplies the behavior specification; none of its Scala was copied. The ten provider
implementations, manifests, grant/replay suites and native reachability are **not implemented or accepted**
by this prerequisite. No provider traffic was sent and no recording, oracle, SPI or testkit API was changed.

The explicitly authorized enforcement edit adds exactly the ten media entrypoint class names to
`PluginScan.firstPartyEntrypoints`, retaining all existing entries and world-access checks. `Canary` now
injects the existing forbidden `java.io.File` class into `plugins-media` as well. The E-PLUGINSCAN build
canary compiles that part and requires its own `[E-PLUGINSCAN] plugins-media:` diagnostic alongside the
three existing diagnostics. The enforcement inventory describes that additional coverage; no other
enforcement implementation changes.

The required shared free-text date grammar cannot be compiled under the current library boundary.
`Architecture.upstreamServices` generates `upstreams-media` with `L.sttpClient +: upstreamJson` and allows
only `pluginAllowed`, sttp and those JSON libraries. `pluginLibraries("media")` has the same dependency
set. Neither includes or admits `L.parser` or `L.chimney`. The successful sbt query
`show plugins-media / libraryDependencies; show upstreams-media / libraryDependencies` confirms Scala,
sttp core, jsoniter core and Kindlings JSON AST as the main dependencies; the remaining entries are test
libraries. Both parts retain safe mode, capture/separation checking and explicit nulls.
Commons completion also needs a Chimney transformation of the existing SPI item's thumbnail and
rendition fields, as required by the task's conversion policy.

The concrete prerequisite proposal is to add `L.parser` to the dependency and allowed-library sets of
**upstreams-media only**, and `L.chimney` to those sets of **plugins-media only**, with admitted coverage
and the existing refusal coverage elsewhere. This is an edit to `project/enforcement/Architecture.scala`,
which the S6 brief explicitly excludes from its permitted enforcement changes. It has not been made.
The owner was asked directly for this narrow prerequisite; no answer or authorization is assumed.
The [libraries skill](../../.agents/skills/libraries/SKILL.md) says “Adding a library to an allow-list is
the owner's decision.” The [changing-rules skill](../../.agents/skills/changing-rules/SKILL.md) requires
an enforcement prerequisite before dependent code. A different parser or manual conversion is not a
substitute for the requested Kindlings/Chimney design.

The Kindlings collections-map issue in §8 remains on hold. Typed per-collection licence-family overrides,
their derived config reader and the full settings/licence-policy replay still depend on that upstream fix
and a separately authorized version-pin change. This prerequisite does not introduce a handwritten reader,
string-keyed replacement, library-version change or policy exception.

Root `Test/compile` passes on pinned GraalVM 25.0.5.1 (`target/m7-s6-root-compile.log`). The format gate
and its negative canary pass (`target/m7-s6-format2.log`). The first formatter invocation used Java 22
and stalled with `UnsupportedClassVersionError`: `IsTerminal` requires class-file version 67, while that
runtime supports at most 66. The initial test command also failed at `media-model-js/testOnly *` with
`Not a valid command: media-model-js`; the corrected command names only generated projects. Neither
failed attempt establishes a passing check. The local Metals endpoint was unreachable; the approval
request to retry its connection was rejected with `approval request failed`.

The corrected uncached gate exits 0 (`target/m7-s6-full-gate2.log`): **1,352 cases in 174 suite
executions, zero failures or ignores**. It runs `testOnly *` for `plugins-media`, every generated media
part (including wire JS), all twelve upstream parts, plugin-testkit, every util-plugins part (including
wire JS), architecture, server and all four enforcement-canary suites. The latter execute 153 cases;
the server executes 933, including the 49 original media HTTP reads and the enabled real converter.
Database tests use only the port-55473 test cluster and `_test` names. `plugins-media` currently has no
test suite or implementation; its successful empty task is not evidence for the ten plugins.

All eight build canaries pass (`target/m7-s6-build-canaries.log`, individual logs in
`target/build-canaries/`). In particular, the media scan emits
`[E-PLUGINSCAN] plugins-media: ... names java/io/File (files)` and the existing three scan refusals
remain present. Attempts to terminate the stalled first formatter were denied; the escalation request
returned `approval request failed`. That process could not be cleaned up through the permitted tools.
The post-canary root `Test/compile` and final format gate both exit 0
(`target/m7-s6-final-compile.log`, `target/m7-s6-final-format.log`).

Proposed coherent commits, with their complete changed-file ownership:

| subject | files |
|---|---|
| `Approve the ten media plugin entrypoints` | `project/enforcement/PluginScan.scala`, `project/enforcement/Canary.scala`, `modules/enforcement-canaries/canaries/builds/E-PLUGINSCAN/{command,required}`, `rewrite/enforcement.md` |
| `Record the S6 prerequisite evidence and boundary blocker` | `rewrite/m7/acceptance.md` |

No branch other than `m7-s6` was touched, no commit was rewritten, and nothing was pushed or published.

## 51. S6 library approval, licence-reader connection and safe-mode blockers (2026-12-14)

The owner approved `kindlings-parser` for `upstreams-media` and Chimney for `plugins-media` on
2026-12-14. The local `next-base` was refreshed to `c307e0aa50` before creating `enf-media-plugin-libs`.
Its signed commit `dfaaa4294` changes only `Architecture.scala`, the architecture-test resource generator
in `PartExtras.scala`, and `MediaPluginLibrariesSuite.scala`. The new generated table pins the dependency
and allowed-library sets of every plugin/upstream part, including the negative scope outside media.
The existing Provided-edge mechanism supplies `chimney-iron` only to `plugins-media` among those parts.
No version, compiler flag, suppression or other library allowance changes.

The prerequisite passes root `Test/compile`, all seven architecture suites (14 cases), the four
enforcement-canary suites (153 cases), all eight build canaries and the format gate with its negative
canary. Logs: `target/m7-s6-libraries-gate.log`, `target/m7-s6-libraries-build-canaries.log` and
`target/m7-s6-libraries-format-gate.log`. The library commit is cherry-picked on `m7-s6` as `5ba9dab576`;
the prepared additive entrypoint/scanner coverage is committed as `594a11f78`.

Inspecting S5 found an independent missing connection: `LicenceReader` and `HostLicences` existed, but
`Plugin.Context` exposed no reader to a plugin. Signed commit `4296ecf47` lends the existing pure reader
through `Context.licences`. SPI generation 18 is recorded deliberately: comparing its 3,243 signature
lines with generation 17 adds exactly `method 1025 licences ()Lcom/histmersion/plugin/api/LicenceReader;`
on `Plugin.Context`. Every earlier SPI record remains unchanged. The external API-only fixture receives
the reader at registration and proves that `CC0` becomes the host's canonical `CC0-1.0` through the
guarded testkit. No testkit public API is re-recorded. The uncached host/testkit run passes 104 cases
in 17 suite executions, without failures or ignores (`target/m7-s6-licence-reader-gate.log`).

The required free-text grammar still cannot enter product sources. With pinned Kindlings 0.4.1 and
Scala 3.10.2-RC2, `upstreams-media/compile` refuses both the date-grammar draft and the independently
reduced `tools/m7/probes/SafeMediaParser.scala` under the generated safe-mode flags:

```text
Cannot refer to method grammar in object Grammar from safe code since it is neither compiled in safe mode nor tagged with @assumedSafe
Cannot refer to value option in object ParserEngine from safe code since it is neither compiled in safe mode nor tagged with @assumedSafe
```

Both runs exit 1 with those two errors (`target/m7-s6-date-compile2.log` and
`target/m7-s6-safe-parser-probe.log`). The first date draft also exposed missing `CanEqual` derivations
on its enums; those were corrected before the two safe-mode errors were reproduced. No grammar/parser
test has run successfully. The failing minimal source is retained as a dependency reproducer outside
product sources; it supplies no application behavior. The full date draft and its master-derived cases
are retained locally, without committing uncompilable product sources.

The independent `tools/m7/probes/SafeMediaTransform.scala` tests the approved Chimney 2.1.2 dependency
with the actual SPI item and a thumbnail-field update. `plugins-media/compile` exits 1 with two errors
in `target/m7-s6-safe-transform-probe.log`:

```text
Cannot refer to method into in the top-level definitions in package dsl from safe code since it is neither compiled in safe mode nor tagged with @assumedSafe
Cannot refer to value default in object TransformerConfiguration from safe code since it is neither compiled in safe mode nor tagged with @assumedSafe
```

The dependency policy requires upstream fixes. No safety annotation, alternative parser,
custom engine, compiler-flag change or placement in plugin-api bypasses this refusal. The owner was
asked whether to prepare an upstream safe-mode fix for review, with a later dependency-pin approval
kept separate. Approval is pending. The separate collections-map gap remains on hold. The connected
GitHub release query still identifies [0.4.1](https://github.com/kubuszok/kindlings/releases/tag/0.4.1)
as the latest release; the parser/safe issue search returned no matching issue. Nothing was posted.

Manual keyless public-API captures succeeded for Met search/object, Cleveland, Chicago, Wikidata,
Commons imageinfo/depicts, Pleiades and Open Context search/item. They contain no saved request/response
headers or credentials and are not used by tests. LoC returned 403; no alternative route was tried.
No keyed provider was contacted. No recording, oracle answer or traffic file was committed or
re-recorded. These temporary captures establish no provider parity.

The first final regression passes root `Test/compile` and all requested non-server tasks, including
architecture. The server fork aborts with code 134 after 114 completed suite executions across the run
(475 cases, no reported test failures or ignores). This is an incomplete run, not a passing server gate;
the subsequent enforcement-canary task did not run. The macOS report identifies SIGABRT during
`JRSAppKitAWT registerAWTAppWithOptions`, while registering a graphical application. The retry uses
`JAVA_TOOL_OPTIONS=-Djava.awt.headless=true`, explicitly enables the existing real converter fixture,
and runs server `testOnly *` followed by all enforcement-canary suites. Logs:
`target/m7-s6-approved-libraries-full-gate.log` and
`target/m7-s6-approved-libraries-server-canaries.log`. Database URLs were checked for port 55473 and
`_test` names before execution. No test fixture or assertion was changed for the runtime retry.

The package/import audit inspects all eight changed Scala files and reports zero mismatches
(`target/m7-s6-approved-libraries-imports.log`). The format gate and its negative canary pass
(`target/m7-s6-approved-libraries-final-format.log`).

The headless retry exits 0: all 933 server cases in 101 suites and all 153 compiler-canary cases in
four suites pass, without failures or ignores. This includes all 49 original media HTTP reads and
the explicitly enabled real converter. Together with the 267 cases in 70 completed non-server suites
from the first run, the requested project checks cover 1,353 cases in 175 suite executions. These
counts exclude the aborted server attempt and the separate 104-case connection check. No test ran
live provider traffic.

The requested uncached project scopes are `plugins-media`, `media-{model,infra,wire,wire-js,surface,config}`,
all twelve generated `upstreams-*` parts, `plugin-testkit`,
`util-plugins-{model,infra,host,wire,wire-js,surface,config}`, `architecture`, `server` and
`enforcement-canaries`. Each uses `testOnly *`; root uses `Test/compile`. The initial non-server
tasks all pass before the server abort; server and canaries pass in the corrected runtime run.

All eight build canaries pass on the lane tree
(`target/m7-s6-approved-libraries-build-canaries.log`). The scan canary emits its own
`[E-PLUGINSCAN] plugins-media:` forbidden-file diagnostic alongside the three existing part diagnostics.
Metals' local endpoint was unreachable; the approval request for a connection retry failed with
`approval request failed`. Cellar's installed launcher points to a missing executable. Source reads,
cached dependency source archives and sbt compiler diagnostics supplied the inspection evidence.

The final post-canary root `Test/compile`, plugin-api `testOnly *` and architecture `testOnly *` all
exit 0 (`target/m7-s6-approved-libraries-final-compile.log`). The architecture pin and SPI generation
remain intact. These are additional checks after the requested regression scopes above.

The ten plugin implementations, manifests/defaults, native reachability, per-plugin parser/replay/grant
suites and media traffic comparison remain unimplemented. Successful empty `plugins-media/testOnly *`
tasks are not evidence for them. The regression, format, build-canary and compile/API checks validate
only the committed prerequisites and existing behavior.

| signed commit / proposed subject | complete file ownership |
|---|---|
| `5ba9dab576` — `Allow the parser in media upstreams and Chimney in media plugins` | `project/enforcement/Architecture.scala`, `project/enforcement/PartExtras.scala`, `modules/architecture/src/test/scala/com/histmersion/architecture/MediaPluginLibrariesSuite.scala` |
| `594a11f78` — `Approve the ten media plugin entrypoints` | `project/enforcement/PluginScan.scala`, `project/enforcement/Canary.scala`, `modules/enforcement-canaries/canaries/builds/E-PLUGINSCAN/{command,required}`, `rewrite/enforcement.md` |
| `4296ecf47` — `Lend the host licence reader to media plugins` | `modules/plugin-api/src/main/scala/com/histmersion/plugin/api/Plugin.scala`, `modules/plugin-api/spi/{README.md,18/plugin-api-api.txt}`, `modules/util/plugins/infra/src/main/scala/com/histmersion/util/plugins/PluginContext.scala`, `modules/plugin-fixtures/testkit-probe/src/main/scala/com/histmersion/fixtures/testkitprobe/{MediaProbe,TestkitProbePlugin}.scala`, `modules/plugin-testkit/src/test/scala/com/histmersion/plugin/testkit/PluginMediaSuite.scala`, `docs/user-guide/plugins/developing.md` |
| `Record the S6 library gates and safe-mode blockers` | this acceptance record, `tools/m7/probes/{README.md,SafeMediaParser.scala,SafeMediaTransform.scala}` |

There was no WIP commit to replace. Nothing was pushed, no stash or verification bypass was used,
and only the task's named branches were changed.

## 52. S6 reviewed external trust and grammar action compatibility (2026-12-14)

`next-base` and the refreshed `origin/next` both resolve to `c307e0aa50`. The independent
`enf-safe-library-trust` branch starts there. Its signed enforcement-only commit `f56e72ee8`
implements the owner's 2026-12-14 decision, and is cherry-picked on `m7-s6` as `b9e3662cf0`.

The pinned compiler supports external symbol annotations through its plugin API. A standard plugin
phase runs after `typer` and before `posttyper`, where Scala checks safe references. For plugin and
upstream main compilations, `SafeLibraryPhase` adds the compiler's safety annotation to exactly
four module classes: `hearth.kindlings.parser.Grammar`, `hearth.kindlings.parser.ParserEngine`,
`io.scalaland.chimney.dsl.dsl$package`, and `io.scalaland.chimney.dsl.TransformerConfiguration`.
It neither edits library artifacts nor changes the right to write source annotations. No enclosing
package prefix or other entry is admitted. No dependency pin or other enforcement policy changes.

Real dependency fixtures compile the terminal grammar and transformer DSL with the generated plugin
policy, and fail without the trust phase. Unlisted parser and Chimney entries and an unrelated
ScalaCheck entry still fail in safe mode. The prerequisite passes root `Test/compile`, all 237
enforcement-rule cases, all 158 enforcement canaries in four suites, all 13 architecture cases in
six suites, all eight build canaries, and the format gate with its negative canary. The package/import
audit passes for all eight changed Scala files. Logs: `target/m7-s6-trust-gate.log`,
`target/m7-s6-trust-final-compile.log`, `target/m7-s6-trust-build-canaries.log`,
`target/m7-s6-trust-format.log` and `target/m7-s6-trust-import-check.log`.

Signed commit `8b0ac297e` adds `Text.decodeForm` to the existing reviewed pure API facility. It uses
the JDK UTF-8 form decoder and returns `None` for malformed escapes, so Pleiades file names and
Europeana preview parameters need no global Java decoder in safe plugin code. It obtains no host
authority and retains no grant or callback. SPI generation 19 is recorded deliberately: the surface
comparison with generation 18 adds only the instance method on `Text$` and its static forwarder on
`Text`, two signature lines. All 20 API cases in seven suites pass, including Unicode, plus signs and
malformed escapes (`target/m7-s6-url-api-gate.log`). Regeneration after the build reload matches all
3,245 signature lines. Generation 18 and all older records remain unchanged.

The full free-text date draft reaches macro expansion after the trust decision, then
`upstreams-media/compile` exits 1 with:

```text
Exception occurred while executing macro expansion.
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)
```

`tools/m7/probes/SafeGrammarAction.scala` reduces this to one production,
`all(token).pure(value => value)`, with no Histmersion API or compiler plugin. On Scala 3.10.2-RC2
and Kindlings 0.4.1/Hearth 0.4.6, the same source compiles without capture checking (exit 0) and
crashes with capture checking alone (exit 1). Safe mode plus separation checking, explicit nulls and
the reviewed trust phase also crashes at that line. This isolates an upstream compatibility gap;
the simple terminal `.map` grammar used by the trust canary passes. Logs:
`target/m7-s6-date-grammar-gate.log`, `target/m7-s6-action-without-capture.log`,
`target/m7-s6-action-capture-only.log` and `target/m7-s6-safe-action-probe.log`.

The library skill requires an upstream fix rather than an application workaround. The complete
[issue draft](../../tools/m7/probes/KindlingsGrammarAction-issue.md) records the source, commands,
expected result and actual stack. The connected issue searches for the crash text and parser/capture
checking found no matches, including the Hearth type-argument search. The latest release queries
still identify [Kindlings 0.4.1](https://github.com/kubuszok/kindlings/releases/tag/0.4.1) and
[Hearth 0.4.6](https://github.com/kubuszok/hearth/releases/tag/0.4.6). Nothing was posted. No alternate
parser, changed safety flag, local artifact replacement or pin change has been made; the task permits
no other enforcement edits. Resuming the full S6 row needs an upstream fix/release and a separately
authorized dependency-pin slice.
The independent collections-map gap remains on hold. The unfinished grammar and plugin drafts were
removed from product sources; only the minimal failing dependency probe is retained.

The ten plugin implementations, manifests/defaults, native reachability, per-plugin parser/replay/grant
suites and media traffic comparison remain unimplemented. Successful empty `plugins-media/testOnly *`
tasks do not establish any of them. No provider traffic was captured, no keyed API was contacted,
and no recording or oracle was re-recorded in this step.

Both original dependency probes now compile in their real product scopes: `SafeMediaParser.scala`
in `upstreams-media`, and `SafeMediaTransform.scala` in `plugins-media`, including its thumbnail
field update. Each was temporarily added to that part's `Compile / unmanagedSources`; no compiler
flag or source policy changed. A subsequent `reload` discarded those session settings, and root
`Test/compile` and all 20 API cases passed again. Log: `target/m7-s6-trust-product-probes.log`.

The lane regression passes root `Test/compile`, the media scopes and all remaining generated upstream,
testkit, util-plugins and architecture scopes. Those non-server suites contain 267 cases in 70 suite
executions. Both enforcement test scopes pass another 395 cases in seven suites (237 rules and 158
canaries), without failures or ignores. The first command stopped after the successful media tasks
because `upstreams-arxiv` is a source directory rather than a generated sbt project; no test failed.
The corrected command runs all twelve generated upstream parts: `openalex`, `crossref`, `archiveorg`,
`core`, `pmc`, `europepmc`, `wikidata`, `jats`, `landing`, `dating`, `media` and `unpaywall`.
Logs: `target/m7-s6-trust-lane-regression.log` and
`target/m7-s6-trust-lane-upstream-host-canaries.log`. The final format gate and its negative canary
pass (`target/m7-s6-trust-lane-format.log`); all four additional Scala files pass the package/import
audit (`target/m7-s6-trust-lane-imports.log`).

The final server run exits 0: all 933 cases in 101 suites pass, with no failures or ignores,
including the explicitly enabled real converter. Its environment enables headless AWT and disables
Python bytecode writes to the converter checkout. Test database configuration was verified as
`127.0.0.1:55473` with an admin database ending `_test`; scratch names retain that suffix. No oracle
update variable was set. Log: `target/m7-s6-trust-lane-server.log`. Together, the requested project
regression and both enforcement scopes pass 1,595 cases in 178 suite executions, without failures
or ignores. The additional API checks pass 20 cases in seven suites. The final format gate and its
negative canary also pass (`target/m7-s6-trust-lane-final-format.log`). These results validate the
prerequisites and existing behavior, not the unimplemented S6 provider row.

There was no WIP commit to replace. Nothing was pushed, no issue was published, no stash or verification
bypass was used, and only the task's named branches were changed. The new commits are signed.

| signed commit / proposed subject | complete file ownership |
|---|---|
| `f56e72ee8` / cherry-pick `b9e3662cf0` — `Trust reviewed library entries in safe plugin compilations` | `modules/enforcement-rules/src/main/scala/com/histmersion/enforcement/rules/{HistmersionRules,SafeLibraryPhase}.scala`; `modules/enforcement-canaries/src/test/scala/com/histmersion/enforcement/canaries/PluginSafetySuite.scala`; `modules/enforcement-canaries/canaries/plugin-safety/{TrustedParser/TrustedParser,TrustedTransformer/TrustedTransformer,UnlistedParser/UnlistedParser,UnlistedChimney/UnlistedChimney,UnrelatedLibrary/UnrelatedLibrary}.scala`; `rewrite/enforcement.md`; `rewrite/design/plugins.md` |
| `8b0ac297e` — `Expose pure URL decoding to safe media plugins` | `modules/plugin-api/src/main/scala/com/histmersion/plugin/api/{Text,Plugin}.scala`; `modules/plugin-api/src/test/scala/com/histmersion/plugin/api/TextSuite.scala`; `modules/plugin-api/spi/{README.md,19/plugin-api-api.txt}` |
| `Record safe-library trust and the grammar action blocker` | `rewrite/m7/acceptance.md`; `tools/m7/probes/{README.md,SafeGrammarAction.scala,KindlingsGrammarAction-issue.md}` |

## 53. S6 provider implementation and entrypoint naming conflict (2026-12-14)

This continuation starts at `7663b60721` on `m7-s6`, with no WIP commit and a clean working tree.
The owner's revised scope explicitly leaves the Kindlings grammar and the collections-map derivation gap
waiting upstream. No replacement date parser, release request, library pin, suppression, compiler option,
enforcement source, canary or `.github/` file was added or changed.

`modules/plugins/media` now implements all ten collections: Wikidata, depicts, Met, Cleveland, AIC, LoC,
Pleiades, Open Context, Smithsonian and Europeana. Each has defaults, a media-only manifest, its approved
ServiceLoader class and native constructor/resource metadata. Eight defaults are keyless and enabled;
Smithsonian and Europeana are disabled until explicitly enabled with optional free keys. Missing keys explain
the refusal without HTTP, unresolved secrets withdraw staged contributions, and credentials remain hidden
headers confined to the API host. The manifests grant the API/rendition hosts in plan §3, no wildcards,
local roots, tools, fixture hosts or arbitrary provider URLs. Per-plugin tests exercise redirected refusals.

The implementations preserve statement ranks and roles, Commons normalization/categories/credit, P1299
before P180, Pleiades record order and untaken links, museum record-level open-access flags, LoC JPEG
selection and final access refusal, Open Context numeric dating/site identities/context and human-remains
withholding, and portal provider/type exclusions and completed-record licence rechecks. Numeric Met dates
reuse `CatalogDating`'s astronomical conversion; Wikidata claims and image ranks reuse their existing upstream.
Chimney updates completed records and thumbnails. Collection match rules are SPI metadata for the existing
host-owned matching rules; S7's importer, reports, downloads and durable checks are not claimed here.
The host retains the licence policy: plugins return stated rights and cannot widen host family allowlists.
The typed collections-map gap in §8 is unchanged.

Two host connections were necessary. Lent host settings now outrank plugin defaults while explicit plugin
settings still win; a focused config test covers all three layers. The ownership check recognizes the ten
exact media class/id pairs only in the host classloader, retaining external plugins' reserved-id refusal.
Server tests exercise eight default contributions, two disabled optional-key entries, full media rebuilds,
retained old generations, retained credentials and unrelated fetcher generations. Product descriptions and
all ten dry-run API request sequences are checked against the unchanged master traffic input.

### Recorded inputs and date-dependent answers

`tools/m7/media-fixtures.py oracle` imports 18 JSON inputs and `traffic/media.txt` unchanged from pinned
master `411ba5c21f77bb722d9e4423279904fb4d9ef256`. Each digest is in
`modules/plugins/media/src/test/resources/media/provenance.json`. `work-images.json` is supplementary crafted
JSON for master's two work-image responses. No Scala source or original oracle answer was copied as an
implementation, changed or re-recorded.

The tool's explicit `record` action captured eight keyless public GET answers on 2026-12-14, with no email,
credentials, cookies or saved request/response headers. Wikidata, depicts, Met, Cleveland, AIC, Pleiades and
Open Context answered 200; LoC answered its 403 bot challenge, which is retained without bypass. No keyed API
was contacted. Smithsonian and Europeana suites use master's labeled fixtures only. Tests load recordings
through `plugin-testkit.Recordings` and use stub/replay transports; none selects live mode. Attribution files
separate original oracle inputs, supplementary crafted input and new public recordings.

The SPI has no raw record date field. Its `MediaUse.statement` carries a Wikidata property, not date text.
Consequently the following parsed periods remain `None`, the same representation as an unsuccessful master
parse. The source statements remain in the unchanged JSON fixtures; no partial parser was written.

| plugin / record field | unfinished grammar-dependent oracle evidence |
|---|---|
| Smithsonian `content.freetext.date[].content`, for master's date/date-made/date-created/creation-date/production-date/object-date labels | `imports.txt` lines 689–749 and 1477–1543: matching/rejections/samples and the imported Egyptian bead; its stored/table/link/check rows at 2244, 2265, 2286, 2310, 2329 and 2349 |
| LoC `item.date`, else first `item.dates[]` | `imports.txt` lines 495–550 and 1250–1311: dated rights, map match/basis, downloads and counts; stored/table/link/check rows at 2238, 2259, 2279, 2301, 2323 and 2344 |

LoC keeps the advisory check but refuses `no date` while dating is empty; it never infers public-domain status
from an undated advisory. Smithsonian keeps the image's CC0 and the host's maximum-year/matching metadata,
with no invented period. Met `objectDate`, AIC `date_display`, Cleveland display dates, Open Context publication
year and Europeana labels are not fallback date grammars: their structured numeric periods remain available.
Commons/Wikidata/depicts/Pleiades do not acquire a new date parser. Full `imports.txt` and job/report sections of
the traffic oracle still belong to S7, including the rows affected by these two date gaps. None was marked
`same` or `intended` by this work.

### Architecture decision required

Root `Test/compile` passes, and the scoped suites reached architecture after passing the plugin, media,
upstream, testkit and plugin-host tests. Architecture then fails with the exact diagnostic:

```text
[E-CONCEPT] WikidataPlugin is defined twice among the plugin parts: one concept, one type per layer
(plugins-events: .../plugins/events/.../WikidataPlugin.scala,
 plugins-media: .../plugins/media/.../WikidataPlugin.scala)
```

`project/enforcement/PluginScan.scala:14` approves the media entrypoint specifically as
`com.histmersion.plugins.media.WikidataPlugin`. The events entrypoint already exists with the same simple
name. Renaming only the new class therefore fails E-PLUGINSCAN; retaining it fails E-CONCEPT. Neither rule
has been weakened, suppressed or avoided. The concrete proposed fix is to name the media class
`PicturesPlugin`, change its ServiceLoader/native/host-ownership references and replace only that exact
approved scan entry in a separate enforcement step. The owner was asked directly in this session because
the current brief forbids that enforcement edit. No permission is inferred from silence and no issue/comment
was posted under the owner's name.

### Verification and commit ownership

The first server invocation omitted the opt-in converter and aborted
with `Forked test process exited with code 134`; macOS's crash report identifies
`+[JRSAppKitAWT registerAWTAppWithOptions:]` / `+[AWTStarter starter:headless:]`. The repeat uses headless AWT,
the existing isolated converter fixture with bytecode writes disabled, pinned GraalVM 25.0.5.1 and only
`jdbc:postgresql://127.0.0.1:55473/histmersion_test` / scoped `_test` databases.

| check | result / local evidence |
|---|---|
| root `Test/compile` | passed, including the final source state in `target/m7-s6-final-focused.log` |
| `plugins-media/testOnly *` | final 81 cases across nine suites, zero failed/ignored; `target/m7-s6-final-focused.log` |
| `testOnly *` for all `media-*`, `upstreams-*`, `plugin-testkit` and `util-plugins-*` projects | passed in `target/m7-s6-full-regression.log`; the chain then stopped at architecture |
| `architecture/testOnly *` | one failure, E-CONCEPT above; no rule change or bypass |
| `server/testOnly *` with the converter opted in | 934 cases across 101 suites, zero failed/ignored, including `RealConverterDbSuite`; `target/m7-s6-finished-regression.log` |
| `enforcement-canaries/testOnly *` | 158 cases across four suites, zero failed/ignored; `target/m7-s6-finished-regression.log` |
| `scripts/enforcement/build-canaries.sh` | all eight passed: E-ALTERNATIVE, E-ASSETCOMMENT, E-FORMAT, E-GRAPH, E-LIB, E-MIG, E-PLUGINSCAN, E-STYLESHEET; `target/m7-s6-build-canaries-final.log` |
| package/import declarations | 43 changed Scala files inspected, none require changes; `target/m7-s6-last-imports.log` |
| `scripts/enforcement/format-check.sh` | unparseable canary rejected and all tracked sources formatted/parseable; `target/m7-s6-format-final.log` |
| final host discovery/reload and JVM smoke | four `FirstPartyPluginsSuite` cases passed; `MEDIA_NATIVE_OK eight keyless collections; two optional-key plugins`; `target/m7-s6-final-focused.log` |
| native discovery/resource smoke | pinned `native-image`, exported 265-jar `server/Test/fullClasspath`, 6 GiB heap/four threads; built in 45.6 seconds with 3.08 GiB peak RSS; `target/m7-media-native` exits zero with the same `MEDIA_NATIVE_OK` marker; `target/m7-s6-native-{build,smoke}.log` |

The full server regression preceded the final Commons boolean/thumbnail, Smithsonian location-order and
Open Context credit fallback edge fixes. The final focused plugin/host run covers those changes. The native
smoke runs the actual host's ServiceLoader discovery, registration and collection metadata with an HTTP
transport that throws on every send. This proves these constructors and resources in the executable; it
does not claim S7 import execution or a full production bundle. No full traffic/import oracle answer was
re-recorded or claimed as accepted. Final whitespace and enforcement-path diff checks are clean.

| actual or proposed subject | files |
|---|---|
| `8892fa182` — `Preserve host settings over first-party plugin defaults` | `modules/util/plugins/config/src/main/scala/com/histmersion/config/plugins/PluginsConfig.scala`; its `PluginsConfigSuite.scala` and test `media-met.conf`; the existing import-conventions tool normalized only the changed config source |
| `dde5c653f` — `Prefer ranked Wikidata works when reading entity claims` | `modules/upstreams/wikidata/.../WikidataEntities.scala` and `WikidataEntitiesSuite.scala` |
| `bfdb204de` — `Capture keyless media answers and pin master inputs` | `modules/plugins/media/src/test/{resources,recordings}/**`; `tools/m7/media-fixtures.py` |
| proposed `Build the ten first-party media collection plugins` | `modules/plugins/media/src/main/**` and `src/test/scala/**`; `modules/util/plugins/infra/.../guard/Guarded.scala`; server `FirstPartyPluginsSuite.scala` and `mediaNativeSmoke.scala` |
| `Record S6 proofs and grammar-dependent oracle lines` (this evidence commit) | this acceptance record |

All four completed commits are local and signed. There was no WIP reset, stash, push, merge, other-branch change
or remote publication. The provider implementation remains reviewable in the working tree while the naming
decision is pending; S6 is not represented as fully accepted.

## 54. S6 entrypoint rename and final regression (2026-12-14)

The coordinator resolved §53's naming conflict with `WikidataMediaPlugin`, replacing the earlier proposed
`PicturesPlugin` name. The media class file, ServiceLoader entry, native constructor metadata and host ownership
mapping use that name. The plugin id remains master's `media-wikidata`, and the collection id remains `wikidata`.
Only the exact approved media entry in `project/enforcement/PluginScan.scala` changed; the list still contains
ten media entrypoints. No other enforcement source, canary or `.github/` path changed in this continuation.

The implementation is committed, and `[E-CONCEPT]` is clear: all five `ConceptSuite` cases pass, alongside all
14 architecture cases in seven suites. The complete requested regression exits zero with **1,442 cases in
184 suite executions, zero failures and zero ignores**. Every requested test task uses `testOnly *`.

| check | result / local evidence |
|---|---|
| root `Test/compile` | passed; `target/m7-s6-rename-gates.log` |
| `plugins-media/testOnly *` | 81 cases in nine suites passed; same log |
| all six generated `media-*` parts, all twelve generated `upstreams-*` parts, `plugin-testkit`, all seven generated `util-plugins-*` parts and architecture | passed; same log |
| `server/testOnly *` | 934 cases in 101 suites passed, including the enabled real converter and four first-party discovery/reload cases; same log |
| `enforcement-canaries/testOnly *` | 158 cases in four suites passed; same log |
| all eight build canaries | passed; `target/m7-s6-rename-build-canaries.log` and `target/build-canaries/` |
| post-canary root `Test/compile` and architecture `testOnly *` | passed, including the five concept cases again; `target/m7-s6-rename-final-compile.log` |
| package/import audit | 39 implementation Scala files inspected, none require changes; `target/m7-s6-rename-imports.log` |
| format gate | negative canary rejected and all tracked sources formatted/parseable; `target/m7-s6-rename-final-format.log` |

The E-PLUGINSCAN build canary still emits its required `plugins-media` diagnostic for forbidden `java/io/File`
access alongside the three existing part diagnostics. ServiceLoader and native metadata name the same ten
distinct classes. Validation uses pinned GraalVM 25.0.5.1, headless AWT, the existing isolated converter fixture
with bytecode writes disabled, and only port-55473 test databases with `_test` names. No fixture, snapshot or
oracle answer was re-recorded. The grammar-dependent oracle lines in §53 remain open; the rename does not
claim those upstream-dependent dates or S7's importer/report behavior as accepted.

| signed commit / subject | complete file ownership |
|---|---|
| `d5729cc020` — `Rename the approved Wikidata media entrypoint` | `project/enforcement/PluginScan.scala` only |
| `73c3496417` — `Build the ten first-party media collection plugins` | all 59 implementation/resource/test files under `modules/plugins/media/src/main/` and `src/test/scala/`; `modules/util/plugins/infra/src/main/scala/com/histmersion/util/plugins/guard/Guarded.scala`; server `FirstPartyPluginsSuite.scala` and `mediaNativeSmoke.scala` |
| `Record the Wikidata media rename validation` | this acceptance record |

No WIP commit was present to replace. All work remains local on `m7-s6`; no push, merge, stash, verification
bypass or other-branch change was used. The naming blocker requires no further owner decision.

## 55. S7 import decisions and checkpoint groundwork (2026-12-14)

This work on `m7-s7` implements the import checkpoint twins and pure import decisions. It does **not**
establish S7 import equivalence or complete S7. S8 has not started. The S7 and S8 acceptance lines above
remain unaccepted; no oracle or dependency-ledger status was promoted by these steps.

`ImportService` stores checks in the shared immutable `MediaState` or the existing `media_checks` table.
An update replaces the found count and checked time, retaining the previous QID when the incoming QID is
absent. Provider checkpoints stay independent. The stored row is parsed, and Chimney maps it to the domain
record. SQL orders by target type and target id with `COLLATE "C"`; the memory comparator uses code points.
The contract exercises case, punctuation, accents, private-use and supplementary Unicode under a linguistic
Postgres collation. Both twins execute the same six populated contract cases, twelve executions total.

Target selection accepts a batched candidate snapshot, without importing a catalogue repository. Its pure
decisions preserve event-first order, site/feature preference, source and finding counts, the final target
key, and Wikidata place deduplication by source support before site preference. Tests cover checkpoint reuse,
QID scope, refresh cutoffs, explicit checked targets, incompatible kinds, and required Wikidata/carried ids.
This is not yet a catalogue snapshot adapter or a measured real-density interactive query.

`MediaImporter` supplies pure Own and searched-record decisions. Own statements retain their roles and
order; searched records retain provider relevance before the per-target cap. Withholding, missing credit
and host licence policy precede matching. Completed records are judged again, including their final rights
and provider key. A stored picture with newly refused rights is reported for review; a geography rejection
alone does not revoke it. Five database-free tests exercise these decisions. No provider, downloader,
converter or network transport is substituted into these tests.

### Atomic composition prerequisite

The owner's separately assigned ambient transaction implementation is absent from this branch. Its current
`domain.kernel.database.Transactor` still has these transaction-opening signatures:

```scala
def read[A](work: ReadTx ?=> A)(using NotGiven[ReadTx]): A
def write[A](work: WriteTx ?=> Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, A]
```

There is no `SharedTransactor.atomically` implementation here. Asset, displayed-picture, checkpoint and
catalogue-category writes need the accepted ambient service composition before the import store can
publish them atomically through their owning services. No foreign repository access, nested-transaction
escape or replacement transaction mechanism was added. The other lane's uncommitted implementation was
not copied. The prerequisite commit is needed to continue that integration; no rule change is requested.

The executable collection import loop, store/download adapters, catalogue service adapters, provider
surfaces, import job runner, 202 acknowledgements, stop/restart proof and 300-event job remain unimplemented
in this continuation. Their absence is not attributed entirely to the prerequisite, and the pure decision
tests are not presented as those acceptance proofs. S8's covers, figure services and ingest integration
remain the next requested slice after S7.

The existing Kindlings holds are unchanged: the typed collections-map gap still prevents the complete host
per-collection configuration, and the date-grammar gap still affects the Smithsonian and LoC lines listed
in §53. No replacement parser or manual collections-map reader was introduced. No paid provider, external
test traffic, oracle re-recording, enforcement edit or schema change was introduced.

### Verification

The final command completed all 23 requested tasks: root `Test/compile`, then `testOnly *` for all six
`media-*` parts, `plugins-media`, all six `util-jobs-*` parts, all seven `library-*` parts, architecture and
server. It ran **1,840 cases in 251 suite executions, zero failures and zero ignores**. The server accounted
for 946 cases in 103 suites, including the enabled real converter. Database fixtures used only the existing
port-55473 test cluster and scoped names ending `_test`; HTTP fixtures used loopback servers.

| check | result / local evidence |
|---|---|
| root `Test/compile` and every requested `testOnly *` task | passed; `target/m7-s7-final-gates.log` |
| `ImportServiceContract` on both twins | six cases each, twelve passed; same log |
| pure `MediaImporterSuite` | five cases passed; same log |
| architecture | fourteen cases in seven suites passed; same log |
| `scripts/enforcement/format-check.sh` | negative canary rejected and all tracked sources formatted/parseable; `target/m7-s7-format.log` |
| package/import declarations | twelve changed Scala files inspected, none require changes; `target/m7-s7-import-audit-final.log` |
| whitespace and protected-path/oracle diffs | clean; no enforcement or oracle path changed |

The first flat six-column Magnum tuple failed with `Found: IArray[DbCodec[?]]^{any}; Required:
IArray[DbCodec[?]]`. The stored representation now uses the existing nested-tuple pattern, two groups of
three columns, and explicit Chimney field selection; no compiler flag or dependency was changed. The first
test compile also exposed a grant captured by a suite field; grants now live inside each contract invocation.
Those diagnostics are resolved. An early full run stopped at `E-FORMAT` after the final target-error fix;
the complete final run above followed formatting and staging of all new sources. The standalone formatter's
initial Java-22 launcher rejected class-file version 67; the final format/audit commands used the cached
GraalVM 25 JDK. The sbt build/test server reported GraalVM Community Java 22.0.2. Server tests ran with
headless AWT, the existing isolated converter fixture opted in, and Python bytecode writes disabled.

Both source commits were created with `git commit -S` and contain `gpgsig` headers. Local verification
could not read the GPG trust database: `gpg: Fatal: can't open '<trust database>': Operation not permitted`
(local path redacted). The approval request for `git verify-commit HEAD` was rejected with `approval request
failed`; no further reason was supplied. Signature presence is established; cryptographic verification is
not claimed. No approval or verification bypass was used.

### Commit ownership

Paths below are relative to the repository. Under each Scala source root, the package path is
`com/histmersion/`.

| subject | complete file ownership |
|---|---|
| `a53b4039d7` — `Persist media checks and select pending import targets` | `modules/media/model/src/main/scala/`: `domain/media/MediaState.scala`, `domain/media/imports/{ImportCheck,ImportService,ImportTarget}.scala`; `modules/media/infra/src/main/scala/`: `domain/media/imports/{ImportRepo,ImportStore}.scala`, `domain/media/imports/stored/ImportCheckRow.scala`; `modules/server/src/test/scala/`: `server/{ImportServiceContract,InMemoryImportServiceSuite,PostgresImportServiceSuite}.scala` |
| `a2e6a5c816` — `Judge media records with the host licence policy` | `modules/media/model/src/main/scala/`: `domain/media/imports/MediaImporter.scala`; its `src/test/scala/`: `domain/media/imports/MediaImporterSuite.scala` |
| `Record S7 groundwork and the atomic composition prerequisite` | `rewrite/m7/acceptance.md` |

No WIP commit was present. All work remains local on `m7-s7`; there was no push, merge, stash, other-branch
change or remote publication.

## 56. S7 ambient composition, import parts and job controls (2026-12-14)

The ambient prerequisite in §55 is resolved locally. S7 remains incomplete and S8 has not started. No oracle
or acceptance-ledger entry was promoted. The production plugin/download and catalogue snapshot adapters,
provider/import surfaces and their 202 acknowledgement, report rendering, original import replay and
restored-copy write/latency proofs still need implementation. The library covers, figures and ingest work
in S8 remains requested. These are remaining work, not new exemptions or claims of dependency blockage.

The main clone's local `shared-transaction` branch was stale. The GitHub branch for PR #543 supplied the
requested commits: `df5dd6f052` became `10fb956d29`, and `abea4ed546` became `df100c42ad`. No arch4s commit was
cherry-picked. Resolution retained this lane's finding rematerialization, tile-cache rebuild and job-fixture
capture changes. The accepted ADR referenced by the imported persistence design is retained. The additional
M7 fixtures and checkpoint twin now use shared state, with ambient rollback and read-only contract cases.

`CollectionImport` runs the common Own/searched decision pipeline over a media-owned collection port.
It completes and rejudges new records, downloads outside the write bracket, preserves revoked stored
pictures for review, reuses known files and retains each Own statement's role/property/item/rank once.
Its port is not yet a production SPI adapter; the offline fixtures do not establish all ten providers'
reports, traces or original oracle results.

`MediaStore` publishes prepared pictures, display links, answered checkpoints and Commons categories in
one ambient scope through `PictureService`, `DisplayService`, `ImportService` and the catalogue-owned
`PictureCategoryService`. Its memory twin enlists media and catalogue cells in the same scope. Contracts
prove retry identity, expected-revision refresh, unanswered and empty answers, refusal rollback after a
picture save, enclosing-scope rollback and catalogue refusal after an earlier category write. Category
retries preserve the existing link's provenance. The tests exposed and fixed `PlaceQueries.links` dropping
all three provenance fields; the stored projection now retains them and uses Chimney for both mappings.

`MediaJobs` partitions selected targets into parts and retains the exact remaining cursor on pause.
`MediaJobRunner` publishes admission/progress/terminal state through `JobService`, admits one queued or
running media job including covers, and implements pause/resume/cancel through `Job.Control`. Resuming a
paused import rechecks admission against both job kinds without losing its cursor on refusal. Resume after a
different runner's restart is refused; a new run skips completed import checkpoints. Seven offline tests
exercise 300 events, part boundaries, concurrent runner controls, queued cancellation, duplicate admission,
progress, restart selection and stale resume. They are not HTTP 202 or production-worker integration proofs.

### Validation and limitations

The final checks used the existing loopback port-55473 cluster, with scoped database names ending `_test`.
All tests below used uncached `testOnly *` tasks; zero cases failed or were ignored in the successful runs.

| check | result / local evidence |
|---|---|
| root `Test/compile` | passed in the broad continuation gate and again after the resume admission fix |
| every requested media, plugins-media, util-jobs and library test task, plus architecture | all 21 tasks passed; 899 cases in 150 suite executions; `target/m7-s7-final-continuation-gates.log` before its server task |
| complete server suite with explicit forked headless AWT and converter opt-in | passed, 998 cases in 112 suites including the real converter DB case; `target/m7-s7-server-headless-gate.log` |
| catalogue owner and shared transaction contracts | 73 cases in six suite executions passed; `target/m7-s7-owner-contracts.log` |
| category/store/loop/jobs focused gate | one stored-row case, fourteen store contract cases, five loop cases and seven job cases passed; `target/m7-s7-category-contracts.log` |
| resume admission regression after the last source change | seven job cases passed; `target/m7-s7-resume-gate.log` |
| `scripts/enforcement/format-check.sh` after the last source change | negative canary rejected; every tracked source formatted and parseable |
| import declarations | 214 changed Scala files inspected, none require changes |
| whitespace and protected enforcement/oracle paths | clean; no protected path changed |

The first broad server run ended with `Forked test process exited with code 134`; macOS diagnosed an AWT
registration `SIGABRT`. The successful complete rerun applied `-Djava.awt.headless=true` to the server's
forked JVM through temporary sbt settings, and opted the converter fixture in through its forked environment.
It changed no tracked build settings or compiler flags. An initial settings command used a nonexistent
generated-build `server` value (`Not found: server`); using `LocalProject("server")` resolved that command error.

No paid provider, live provider traffic, schema change,
oracle re-recording, enforcement edit, push or other-branch change was introduced. The collections-map and
date-grammar Kindlings holds in §§8/53 remain unchanged. No additional owner decision or rule change is
requested by these committed core steps.

Metals 2.0.0-RC1 could not import this generated build: `[E-GRAPH] project/metals.sbt: build definitions live
in project/enforcement only`. Its generated files were removed; compilation used the authorized sbt client.
An interrupt sent to that failed session also cancelled an early broad sbt test run; the final run is separate.
Stopping the failed Metals process was denied with `operation not permitted`; the escalation request returned
`Rejected("approval request failed")` without a stated reason. A later reconnect request was rejected with the
same error. The mandatory Metals workflow remains unavailable; no approval or enforcement bypass was used.

### Commit ownership

All commits are local on `m7-s7`, created with signing enabled. No WIP commit was present. Paths below omit
`src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the owning part is given.

| subject / commit | complete ownership of this continuation's steps |
|---|---|
| `Implement ambient shared transactions with twin contracts` — `10fb956d29` | the requested upstream implementation commit's 30 files; persistence conflict resolution retains the ambient design section |
| `Compose cross-feature operations through owning services` — `df100c42ad` | the requested upstream composition commit's 188 files; overlapping catalogue and server files retain the lane's newer behavior |
| `Integrate shared transactions with the M7 lane` — `b65f1037dc` | `docs/adr/0073-ambient-shared-transactions.md`; catalogue-infra test `domain/catalogue/places/FindingPlacesSuite.scala`; media-model `domain/media/imports/ImportService.scala`; server tests `server/{CopyCatalogue,ImportServiceContract,InMemoryImportServiceSuite,PostgresImportServiceSuite}.scala` |
| `Commit collection import parts through owning media services` — `e4f3ad699c` | media-model `domain/media/imports/{CollectionImport,MediaStore}.scala`; server tests `server/{CollectionImportSuite,MediaStoreContract,InMemoryMediaStoreSuite,PostgresMediaStoreSuite}.scala` |
| `Run stoppable media jobs at import part boundaries` — `ae2428f0b0` | media-model `domain/media/imports/MediaJobs.scala`; media-surface `domain/media/imports/MediaJobRunner.scala`; server test `server/MediaJobsSuite.scala` |
| `Commit Commons categories through the catalogue owner` — `cbeec98ad4` | catalogue-model `domain/catalogue/places/PictureCategoryService.scala`; catalogue-infra `domain/catalogue/places/{PlaceQueries,PostgresPictureCategories}.scala` and `stored/LinkRow.scala`; its test `stored/LinkRowSuite.scala`; media-model `domain/media/imports/{CollectionImport,MediaStore}.scala`; server tests `server/{MediaStoreContract,InMemoryMediaStoreSuite,PostgresMediaStoreSuite}.scala` |
| `Normalize imports after the transaction cherry-picks` — `87cd2451a1` | catalogue-infra test `domain/catalogue/places/InMemoryPlaceServiceSuite.scala`, one blank line; listed in `.git-blame-ignore-revs` |
| `Guard media job resume with the shared admission check` — `2d00a1627c` | media-surface `domain/media/imports/MediaJobRunner.scala`; server test `server/MediaJobsSuite.scala` |
| `Record the S7 atomic import and job continuation` | this acceptance record and `.git-blame-ignore-revs` |

## 57. S7 guarded collection and rendition adapters (2026-12-14)

This continuation adds infrastructure bridges for S7. It does **not** finish S7 or start S8. No original
answer, dependency-ledger status or acceptance requirement was changed. The adapters are not yet assembled
into the production server: catalogue snapshots, provider resolution/configuration, admission and background
worker registration, HTTP surfaces and their 202 job response, generated surface records, import report
rendering, original write replay and restored-copy write/latency proofs remain unfinished. Those independent
implementation tasks are not attributed entirely to the parser hold below. S8 remains requested after S7.

`PluginCollection` connects `CollectionImport.Collection` to a retained, guarded `MediaCall`. It handles Own
batches and searched places/events, preserves statement roles/properties/items/ranks and category inputs,
and completes the searched SPI items before downloading them. Searched links take their ranks from the
host-kept provider order, so rejected records leave no rank gaps; Own statement ranks remain unchanged.
A provider or per-item access refusal stops the searched batch; unanswered targets remain uncheckpointed.
Completion results are processed in request
order, independently of the plugin's result-map iteration order. Chimney maps the record, geography and
external-id shapes. Invalid domain dates are reported rather than silently discarded. Provider rights
failures retain their original typed problem, and reports retain asked targets, read counts, untaken notes
and failure context. The populated `PluginMediaImportContract` is shared by the database store and memory
twin; the database adapter suite uses its own scratch scope.

`PluginRenditions` checks advertised and actual byte limits, image MIME, safe provider filenames and image
headers. A provider thumbnail precedes the converter fallback port; failed thumbnails can leave the stored
picture without a thumbnail, as master does. `NewFigure.Thumbnails` keeps that port in media-model so library
infra can implement it through its permitted converter boundary. This is a fallback **port**, not the
production converter adapter or S8 converter proof. The guarded host records rendition calls as
`media.download`. `GrantedHttp` offers a
bounded mode using the pinned downloader, checking the originating grants at every redirect and retaining
the existing credential-stripping rule across hosts. No provider authority was widened. No external provider
traffic, paid provider, schema change, oracle re-recording or enforcement edit was introduced.

### Reconfirmed upstream prerequisite

The committed grammar reproducer still fails against the build's pinned Kindlings 0.4.1 with capture checking:

```text
Exception occurred while executing macro expansion.
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)
```

Command: `scala-cli compile tools/m7/probes/SafeGrammarAction.scala --scala 3.10.2-RC2
--dependency com.kubuszok::kindlings-parser:0.4.1 --server=false
--scalac-option -language:experimental.captureChecking`.
Evidence: `target/m7-s7-grammar-prerequisite.log` (exit 1). The existing
[upstream issue draft](../../tools/m7/probes/KindlingsGrammarAction-issue.md) remains the owner handoff.
The grammar-dependent provider answers needed for complete import replay remain unproved. An upstream fix
and a separately authorized dependency-pin change are needed; this task forbids enforcement edits. No parser
substitute, compiler-option change or local dependency override was added. The collections-map hold in §8
was not re-investigated or bypassed.

### Verification

The broad sweep passed all sixteen tasks: root `Test/compile`, `testOnly *` for all six media parts and all
six catalogue parts, util-plugins-host, architecture and server. It executed **1,665 cases in 224 suite
executions, zero failures and zero ignores** (`target/m7-s7-final-adapter-gates2.log`). After the final rank
and thumbnail-port changes, root compilation and all media tests passed again. Architecture then hit its
existing 30-second timeout while importing the compiled application/test models; the unchanged rerun passed,
followed by the entire server suite. No timeout or enforcement setting was changed.

| check on the final source state | result / local evidence |
|---|---|
| root `Test/compile` | passed; `target/m7-s7-final-adapter-affected.log` |
| all six media `testOnly *` tasks | 88 cases in 27 suite executions passed; same log |
| all six catalogue `testOnly *` tasks | 464 cases in 62 suite executions passed; broad-sweep log above; catalogue sources and dependencies were unchanged by the final media changes |
| util-plugins-host `testOnly *` | 82 cases in twelve suite executions passed; broad-sweep log; host sources were unchanged by the final media changes |
| architecture `testOnly *` | nineteen cases in nine suite executions passed; `target/m7-s7-final-adapter-architecture-server.log` |
| server `testOnly *` | 1,012 cases in 114 suite executions passed, including the enabled real-converter DB case; same log |
| shared `PluginMediaImportContract` | seven cases on each twin, fourteen passed; same log |
| `scripts/enforcement/format-check.sh` | negative canary rejected and all tracked sources formatted/parseable; `target/m7-s7-adapter-format-final.log` |
| package/import declarations | 21 changed Scala files inspected, none require changes; `target/m7-s7-adapter-imports-final.log` |
| whitespace, protected-path diffs and original answers | clean; all five answer hashes still match §2 |

The timeout was `java.util.concurrent.TimeoutException: test timed out after 30 seconds` in
`TastyImportSuite.the compiled inputs include application services and their contract suites`
(`target/m7-s7-final-adapter-affected.log`). The unchanged retry completed that suite in 26.244 seconds.
Comparison with master exposed the searched-rank gap. The shared regression now proves on both twins
that rejecting an earlier provider record leaves the first kept picture at rank zero.
The host journal expectation explicitly adds `media.download`; no snapshot or oracle was re-recorded.

All database fixtures used the existing loopback port-55473 test cluster and scoped names ending `_test`.
HTTP fixtures used loopback servers. The existing real converter was enabled from a temporary project
directory; the server's fork used headless AWT. The sbt foreground server used the explicit test environment
and the cached GraalVM 25.0.1 JDK. No tracked build settings or compiler flags were changed.

Early thin-client runs disconnected after sbt logged cache-storage `Operation not permitted` errors.
The request for an unrestricted retry was rejected with `approval request failed`, with no reason supplied.
The sandboxed foreground runs above completed. Their launcher also reported a missing runtime `rt.jar`
cache and the untagged clone's `fatal: No names found, cannot describe anything` before executing the
successful build tasks; those diagnostics were not silenced. The source commits were created with
`git commit -S` and both contain `gpgsig` headers. No WIP commit was present, and no push, merge, stash,
verification bypass or other-branch change was used.

### Commit ownership

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.

| subject | complete ownership |
|---|---|
| `4129350c7f` — `Bridge collection imports through the guarded media host` | media-model `domain/media/assets/DisplayedPicture.scala`, `domain/media/imports/{CollectionImport,MediaImporter,MediaRecord}.scala`; media-infra `domain/media/imports/PluginCollection.scala`; server tests `server/{CollectionImportSuite,PluginMediaImportContract,InMemoryPluginMediaImportSuite,PostgresPluginMediaImportSuite,PostgresMediaStoreSuite}.scala` |
| `13ff204626` — `Bound granted media downloads and retain thumbnail fallbacks` | media-model `domain/media/assets/{Mime,Name,NewFigure}.scala` and test `domain/media/assets/AssetSuite.scala`; media-infra `domain/media/imports/PluginRenditions.scala` and test `domain/media/imports/PluginRenditionsSuite.scala`; util-plugins-model `util/plugins/ProviderCalled.scala`; util-plugins-host `util/plugins/guard/{GrantedHttp,MediaCall}.scala` and tests `util/plugins/MediaHostSuite.scala`, `util/plugins/guard/GrantedHttpSuite.scala` |
| `Record the S7 adapter checks and remaining parser hold` | `rewrite/m7/acceptance.md` |

## 58. S7 catalogue snapshot continuation (2026-12-14)

This continuation supplies catalogue snapshots and assembles media's import-target reader in the production
composition. S7 is still incomplete, and S8 has not been implemented. No original answer or executable-ledger
status was changed. The grammar-dependent replay lines in §53 remain held for a Kindlings release, with the
known `java.lang.UnsupportedOperationException: init of empty list` in `GrammarExtractor` unchanged. The typed
collections-map gap in §8 is also unchanged. No parser substitute, handwritten config reader, dependency-pin
change or enforcement edit was introduced.

`PictureCatalogueService` owns one batched snapshot of places, events, names, external links and finding
placements. Its PostgreSQL repository reads catalogue-owned tables only. Its shared populated contract runs
on PostgreSQL and the memory twin, including an ICU database collation and private-use/supplementary Unicode
ties. Every result query has an explicit total `COLLATE "C"` order, matched by code-point ordering in memory.
Names are deduplicated across language rows. Place points use clipped geometry before the original geometry;
invalid memory geometry is reported. The snapshot preserves open periods and the `start_unknown` flag, so
a stored lower bound hidden by that flag cannot become a picture's known start date.

Library's `FindingService.forIds` supplies finding records in one owner query, deduplicating requested ids and
omitting missing ids. Both library read methods now match PostgreSQL's code-point order in memory. The existing
shared contract includes duplicate/missing requests and supplementary Unicode ids.

`ImportCatalogue` composes those two services inside the ambient shared read-only transaction. Both the main
server composition and the test composition receive this adapter. Its shared server contract runs against
PostgreSQL and memory. `ImportSnapshot` derives distinct source/finding counts, mapped eligibility, exact and
owned gazetteer ids, Wikidata preference, name-key ambiguity sets and effective dates. A fully bounded place
period precedes the bounded finding span; a partially open place uses the finding span. Unmapped places do not
enter the global name/id matching maps. Empty normalized names are excluded, preserving master's refusal
to match punctuation-only geography. Events retain their own Wikidata and bounded outer dates. Seven pure
tests cover these decisions. Chimney handles the derivable snapshot and evidence projections.

The context now carries target facts for the collection bridge. Production provider resolution/settings,
retained-generation collection assembly, rendition/converter assembly, background-worker registration,
HTTP/MCP import operations and the 202 job response, generated registry/CLI snapshots, report rendering,
original replay and restored-copy write/latency proofs remain unfinished. S8's covers, illustration selection,
figure discovery/converter integration, licence fill, surfaces and proofs all remain unfinished. These tasks
are independent work still to do; they have not been attributed to the grammar hold.

### Verification

The focused gate passed root `Test/compile`, six `ImportSnapshotSuite` cases, twelve finding-service cases
across both twins (including the PostgreSQL decode cases), and the two server import-catalogue contract cases.
Evidence: `target/m7-s7-assembled-snapshot-gate.log`. The earlier snapshot-owner gate passed all six cases on
both twins (`target/m7-s7-owner-snapshot-contracts4.log`); the final sweep below includes the unknown-start
regression added afterward.

The final sweep passed all fifteen requested tasks on the committed source state: root `Test/compile` and
uncached `testOnly *` for all six media parts, all six catalogue parts, architecture and server. It executed
**1,598 cases in 217 suite executions, zero failures and zero ignores**. Evidence:
`target/m7-s7-snapshot-final-gates3.log`.

| final check | result |
|---|---|
| root `Test/compile` | passed |
| six media and six catalogue `testOnly *` tasks | 565 cases in 92 suite executions passed |
| architecture `testOnly *` | nineteen cases in nine suite executions passed |
| server `testOnly *` | 1,014 cases in 116 suites passed; the enabled real-converter DB case ran and passed |
| `scripts/enforcement/format-check.sh` | negative canary rejected; every tracked source formatted and parseable; `target/m7-s7-snapshot-format-final4.log` |
| package/import declarations | 25 changed Scala files inspected, none require changes; `target/m7-s7-snapshot-imports-final3.log` |
| whitespace and protected enforcement/oracle paths | clean |

The server fork used headless AWT and the enabled converter fixture from a temporary project directory.
The foreground sbt server used GraalVM Community Java 25.0.5.1 and the explicit test-database environment.
These were transient invocation settings. The untagged clone still reports
`fatal: No names found, cannot describe anything.` while loading the successful build.

Earlier sweeps stopped at formatting checks, an incorrect `placeNameId` projection (the field is `citation`),
and `[E-PRIMITIVE] a public definition of a model part takes or returns Boolean for a concept: use a newtype`.
The final key filter returns an optional key. These code errors were corrected under the unchanged rules;
no suppression, compiler-option change or enforcement adjustment was used.

An initial formatter process under Java 22 failed with `UnsupportedClassVersionError` (class-file version
67.0 versus runtime maximum 66.0) and remained waiting. Stopping that process was denied with
`operation not permitted`; the escalation request returned `Rejected("approval request failed")` without a
reason. It could not be cleaned up. The later formatter and final format check above completed with the
newer JDK. No new owner decision or rule change is requested by these commits.

All database fixtures use scoped names ending `_test` on the existing loopback port-55473 cluster. No live
provider traffic, paid provider, schema change, oracle re-recording, push, stash or other-branch change occurred.
No WIP commit was present. Commits use `git commit -S`.

### Commit ownership

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.

| subject / commit | complete ownership |
|---|---|
| `3f7e6b58e9` — `Expose catalogue snapshots for media imports` | catalogue-model `domain/catalogue/places/{FindingPlaces,PictureCatalogue,PictureCatalogueService}.scala`; catalogue-infra `domain/catalogue/places/PostgresPictureCatalogue.scala` and tests `domain/catalogue/places/{PictureCatalogueContract,InMemoryPictureCatalogueSuite,PostgresPictureCatalogueSuite}.scala` |
| `0887dd1e23` — `Read batched finding facts for media discovery` | library-model `domain/library/findings/{Finding,FindingService}.scala`; library-infra `domain/library/findings/PostgresFindingRepository.scala` and test `domain/library/findings/FindingServiceContract.scala` |
| `2d8236f0fb` — `Assemble media import targets through owning services` | catalogue-model `domain/catalogue/gazetteer/Geocode.scala`, `domain/catalogue/places/PictureCatalogueService.scala`; catalogue-infra `domain/catalogue/places/PostgresPictureCatalogue.scala` and the three snapshot contract/suite files above (unknown-start regression and Chimney projections); media-model `domain/media/imports/{CollectionImport,ImportCheck,ImportSnapshot,ImportTarget,MediaRecord}.scala` and test `domain/media/imports/ImportSnapshotSuite.scala`; server `server/{Composition,ImportCatalogue,histmersionServer}.scala` and tests `server/{TestComposition,ImportCatalogueContract,InMemoryImportCatalogueSuite,PostgresImportCatalogueSuite}.scala` |
| `Record the S7 catalogue snapshot continuation` | `rewrite/m7/acceptance.md` |

## 59. S7 collection resolution and import boundary continuation (2026-12-14)

This continuation adds retained collection resolution, import declarations/controllers and report rendering.
It **does not complete S7 or start S8**. The declarations are exercised by real HTTP/MCP test servers but
are not registered in the production `Composition`. Production policy/configuration and retry/backoff assembly, converter
thumbnail assembly, worker/job-kind registration, generated production registry/CLI snapshots and the legacy
positional import/apply/follow flow remain unfinished. Original import execution/final-row replay and
restored-copy write/latency proofs also remain unfinished. These independent tasks have not been attributed
to the held date grammar. No executable-ledger line or original answer was changed.

`ImportProvider` preserves master's canonical names, aliases, first-party order and separate stored/check
provider identities. Wikidata, depicts and Pleiades share `wikimedia-commons` assets while recording checks
under `wikimedia-commons`, `wikimedia-commons-depicts` and `pleiades` respectively. Custom discovery ties use
code-point order. `CollectionImport` now passes the separate check provider into the shared atomic store.
The populated plugin import contract checks this on both twins. `PluginCollection` records only targets
actually asked before an access refusal stops a searched batch, with the same shared regression.

`RegisteredMedia` retains one `PluginSet`, guards metadata/check/search/completion, resolves the generation's
keyring and declared grants, and supplies paced metadata HTTP plus bounded rendition HTTP. Host allowlists
are explicit typed inputs, independent of plugin rights claims. This is a tested assembly adapter, not a
completed production settings reader. Chimney projects catalogue facts to SPI places/events. Coordinates,
external ids, bounded periods, host licence refusal and distinct checkpoint names run through one contract
on PostgreSQL and memory. Domain/SPI year incompatibilities are refused rather than silently discarded.

The shared import declarations cover provider discovery, synchronous preview/single-target apply and job
start. HTTP job start uses `JobInfo.started`, returning **202 Accepted** with its queued job; MCP uses that
same operation. Both mutations require `media.write`, discovery requires `media.read`, and strict Kindlings
JSON decoding refuses unexpected keys by name. Missing provider/dry-run/refresh fields retain their defaults
at the controller boundary. Bulk synchronous applies, dry-run jobs and simultaneous place/event targets
are refused. The generated JSON-body CLI declarations are documented as awaiting registration, not as
completion of master's positional import/follow action. MCP imports are the additional surface explicitly
requested in this brief; master has no import tool.

The new populated surface contract runs on both media/job implementations. It observes the queued
acknowledgement before checkpoint writes, drains the worker, checks permission and unknown-key refusals,
and checks requester provenance separately from the importing plugin's `media-import` workflow provenance.
The latter stays internal/automated as on master; the queued job retains its requester.
`MediaJobRunner.exclusive` reserves the same admission gate as queued imports and active covers jobs.
Provider work runs outside the lifecycle lock, so a competing request is refused without waiting for it.
The latch-driven regression also verifies that the reservation is released after completion; no sleeping test
or timeout-policy change was introduced.

Reports preserve Own read/file/statement accounting, licence/role/rejection tallies, matching samples,
revoked-rights visibility, failures and pending counts. Tied tallies and revoked keys use code-point order.
Licence-table allowedness follows the host policy independently of withheld or unmatched records. Refresh
previews count genuinely unchecked targets as pending, rather than counting their refresh selection again.
The report suite decodes and round-trips all **28 import reports** in the unchanged `imports.txt` and checks
the first Commons preview's Markdown. The four Open Library cover reports belong to S8 and are not passed
off as import reports. Schema round trips and that rendering check do not prove original import execution.

### Holds and scope

The owner's date-grammar decision remains unchanged: wait for a Kindlings release. The grammar-dependent
replay lines in §53 remain held with the existing error:

```text
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)
```

The typed per-collection settings-map gap in §8 is also unchanged:

```text
Map key type com.histmersion.domain.media.assets.Asset.Provider.T is not String
```

No handwritten parser/config reader, raw-key substitution, dependency-pin change, compiler-option change
or enforcement edit was added. Neither hold was reclassified as passed. S8's covers, illustration selection,
figure discovery/converter integration, licence fill, ingest hooks, surfaces and equivalence proofs remain
unimplemented by this continuation. No new owner decision or rule change is requested here.

### Verification and commit ownership

The final sweep passed all fifteen required tasks on the final Scala source state: root `Test/compile`
and uncached `testOnly *` for all six media parts, all six catalogue parts, architecture and server.
It executed **1,616 cases in 223 suite executions, zero test failures and zero ignores**.
Evidence: `target/m7-s7-import-final-gates4.log`.

| final check | result |
|---|---|
| root `Test/compile` | passed |
| six media and six catalogue `testOnly *` tasks | 569 cases in 93 suite executions passed |
| architecture `testOnly *` | nineteen cases in nine suite executions passed |
| server `testOnly *` | 1,028 cases in 121 suites passed, including the enabled real-converter DB case |
| shared `RegisteredMediaContract` and `ImportsSurfaceContract` | passed on PostgreSQL and memory, including HTTP/MCP, strict JSON, provenance and refresh-pending regressions |
| `scripts/enforcement/format-check.sh` | negative canary rejected; every tracked source formatted and parseable; `target/m7-s7-import-format-final2.log` |
| package/import declarations | 29 changed Scala files inspected; none require changes; `target/m7-s7-continuation-imports-final3.log` |
| whitespace, protected paths and original answers | clean; all five answer hashes still match §2 |

The first broad server run found four failures across the two new surface suites. The unexpected-key case
obtained `Vector(202, 400, 400, 409)` instead of `Vector(202, 400, 400, 400)`: permissive JSON decoding had
let the request reach the busy gate. The import records now use the existing strict wire configuration.
The refusal fixture obtained `Vector(403, 403)` instead of `Vector(200, 403)` because the existing reader
role has catalogue grants but no media grants. The corrected contract tests a granted provider read as well
as both refused operations. No role, permission or enforcement policy was widened. The second and third
full sweeps passed; the final sweep above also includes the subsequent policy-versus-withholding correction.

Early compile attempts rejected wire defaults/public primitive accessors, argument naming, capture/type
errors and unused imports. They were corrected under the unchanged rules. An early thin-client run also
logged cache storage `Operation not permitted`. An unrestricted sbt retry was rejected with
`Rejected("approval request failed")`, without a reason supplied. The sandboxed foreground runs completed.
The untagged clone still logs `fatal: No names found, cannot describe anything.` during successful loading.

Database fixtures used scoped `_test` names on loopback port 55473. HTTP/MCP fixtures used loopback servers
on port 0. The converter fixture ran from a temporary project directory, with offline model access; the
server fork used headless AWT. The sbt foreground server used GraalVM Community Java 25.0.5.0.3 and explicit
test environment variables. These were transient invocation settings, not tracked compiler/build changes.

All source commits are local and signed on `m7-s7`. The incoming clean head was `5a55721cba`, ahead of the
older head in the brief; no WIP commit was present. No push, reset, stash, merge, other-branch change, live
provider traffic, paid provider, schema change, oracle re-recording or enforcement edit was performed.

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.

| subject / commit | complete ownership |
|---|---|
| `f2d0a7bfe7` — `Resolve media collections and guard import admission` | media-model `domain/media/imports/{CollectionImport,ImportProvider,ImportProviders,ImportTarget,MediaJobs}.scala` and test `domain/media/imports/ImportProviderSuite.scala`; media-infra `domain/media/imports/PluginCollection.scala`; media-surface `domain/media/imports/MediaJobRunner.scala`; server `server/RegisteredMedia.scala`; server tests `server/{CollectionImportSuite,InMemoryMediaStoreSuite,InMemoryRegisteredMediaSuite,MediaJobsSuite,MediaStoreContract,PluginMediaImportContract,PostgresMediaStoreSuite,PostgresRegisteredMediaSuite,RegisteredMediaContract}.scala` |
| `b7bfe602b0` — `Declare media import operations and render their reports` | media-wire `api/media/imports/{ImportOperations,MediaImport}.scala`; media-surface `domain/media/imports/{ImportHandlers,ImportReports,ImportWording,ImportsControllers}.scala`; server `server/ServerAnswers.scala`; server tests `server/{ImportReportsSuite,ImportsSurfaceContract,InMemoryImportsSurfaceSuite,PostgresImportsSurfaceSuite}.scala`; `docs/user-guide/reference/{cli,mcp-tools,rest-api}.md` |
| `Record the S7 import boundary checks and remaining scope` | `rewrite/m7/acceptance.md` |

## 60. S7 retained workers and converter thumbnails; S8 cover choice (2026-12-14)

The incoming clean head was `7cfdb975f9` on `m7-s7`, newer than the head in the continuation brief. No WIP
commit was present. This continuation adds three components; it does **not** complete S7 or S8, register
imports in the production composition, or change any executable replay-ledger status. The production
registration, policy/settings and retry/backoff assembly, job presentation and worker scheduling, generated
registry/CLI snapshots and positional import/follow action remain unfinished. Original import execution
and final-row replay, restored-copy writes and latency proofs remain unfinished too. These independent
implementation tasks have not all been attributed to an upstream hold.

`MediaJobRunner` now stores each admitted request together with its own `MediaJobs` worker. The import
controller supplies the worker over that request's collection resolver and target reader, rather than
letting a later drain select the runner's default worker. Paused cursors resume through the same retained
worker. The latch-driven regression supplies distinct default and admitted workers, pauses after forty
events and resumes to all three hundred, proving that the default worker is never called. This prepares
generation retention for production assembly; it is not itself a plugin-reload or production-worker proof.
The existing HTTP/MCP surface contract still runs on both stores and checks queued HTTP 202 acknowledgements
before checkpoint writes.

The converter boundary now exposes `/thumbnail`, with a Kindlings-derived response, the original multipart
file, configured pixel budget and an explicitly supplied timeout. It sends no document inspection request.
The library-infra `HttpConversion.Thumbnails` adapter implements media's `NewFigure.Thumbnails` port through that
boundary; `HttpConversion.thumbnails` lends the same converter client. Chimney projects the result into the
media record. The existing base64 boundary handles decoding; malformed or empty bytes, nonpositive
dimensions and nonimage MIME are typed refusals. The media filename and the converter's returned bytes,
MIME and dimensions are retained. The scripted request proof uses master's sixty-second thumbnail timeout
independently of the document-conversion minimum; no new default was embedded in model code or silently substituted for it.
Production settings still need to supply that budget when the adapter is assembled.

The enabled real-converter/PostgreSQL ingest fixture additionally sends a 48 by 24 PNG through the actual
thumbnail endpoint, requests sixteen pixels, checks both reported and measured 16 by 8 output dimensions,
and checks refusal of corrupt input. This is a real converter bridge proof, not a proof of stored provider
thumbnails, completed covers or figure ingestion. The four touched converter-boundary files were normalized
with the existing `ImportConventions` tool; no refactoring rule was changed.

S8's pure `CoverChoice` selects an already available Calibre cover, then the first usable ISBN, then OCLC.
Checking a local cover's existence remains the owning collection/filesystem adapter's responsibility; this
pure decision opens no file. The four cases preserve master's identifier normalization, including its length
policy without adding an ISBN-checksum refusal. Cover acquisition, the populated cover/figure service twins,
source-facts composition, illustration selection, licence filling, Calibre adapter, ingest hooks, surfaces,
cover jobs and original S8 replay remain unimplemented by this continuation.

### Unchanged upstream holds

The owner's date-grammar decision remains in force: wait for a Kindlings release. The grammar-dependent
replay lines in §53 stay held with the existing Kindlings 0.4.1 failure:

```text
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)
```

The separate typed per-collection licence-map derivation failure in §8 also prevents completing the
production host settings reader:

```text
Map key type com.histmersion.domain.media.assets.Asset.Provider.T is not String
```

These are the existing recorded errors, not newly rerun reproducers. The library policy requires the fixes
upstream; consuming a fixed release would require the dependency-pin edit forbidden by this brief. No raw-key
replacement, handwritten reader/parser, dependency override or enforcement edit was introduced. The full
production settings reader is stopped at that prerequisite. Neither hold was changed to a passing result.

### Verification

The final sweep passed all seventeen tasks on the final Scala sources: the fifteen required tasks (root
`Test/compile`, uncached `testOnly *` for all six media parts, all six catalogue parts, architecture and
server), the converter boundary suite and a dedicated real-converter run. It executed **1,630 cases in
227 suite executions, zero failures and zero ignores**. The dedicated real-converter case also ran in the
complete server suite. Evidence: `target/m7-s7-worker-final-gates6.log`.

| final check | result |
|---|---|
| root `Test/compile` | passed |
| six media and six catalogue `testOnly *` tasks | 573 cases in 94 suite executions passed |
| converter boundary `testOnly *` | six cases in one suite passed |
| architecture `testOnly *` | nineteen cases in nine suite executions passed |
| server `testOnly *` | 1,031 cases in 122 suites passed, including the enabled real-converter/PostgreSQL case |
| dedicated real-converter run | one case passed |
| `scripts/enforcement/format-check.sh` after source commits | negative canary rejected; every tracked source formatted and parseable; `target/m7-s7-worker-format-check-committed.log` |
| package/import declarations after source commits | fourteen changed Scala files inspected; none require changes; `target/m7-s7-worker-import-check-committed.log` |
| whitespace, protected paths and original answers | clean; no enforcement or original answer file changed |

Earlier unsuccessful gates found enum-case shadowing, dynamic literal-only newtype construction in test
tables, an in-progress constructor signature mismatch, a private MIME predicate, `E-PREFIX`/`E-FQN`, and a
test scope that did not own both workers. The final code fixes those under the unchanged rules; a composed
fixture now owns both workers. The first converter opt-in used `1` and failed with
`ConfigException$WrongType: env variables: enabled has type STRING rather than BOOLEAN` before running
the fixture. The corrected invocation uses `true`; no reader or test was weakened. The successful loader
still emits the untagged clone's `fatal: No names found, cannot describe anything.` diagnostic.

The foreground sbt server used GraalVM Community Java 25.0.5.1 and explicit test environment variables. The
server fork used headless AWT and the enabled converter from a temporary project directory, with offline
model access. These are transient invocation settings. Database scopes end in `_test` on loopback port
55473; HTTP surface fixtures use port zero. No Metals session, paid provider, live provider request,
schema change, oracle re-recording, dependency-pin change, enforcement edit, push, merge, reset, stash or
other-branch change was used. Source commits use `git commit -S` and contain signature headers.

### Commit ownership

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.

| subject | complete ownership |
|---|---|
| `e3276d9c3a` — `Retain the worker selected for each media import` | media-surface `domain/media/imports/{ImportsControllers,MediaJobRunner}.scala`; server test `server/MediaJobsSuite.scala` |
| `4355ba5228` — `Generate media thumbnails through the converter boundary` | boundary-converter `kernel/boundary/converter/{Conversion,ConverterHttp,Protocol}.scala` and test `kernel/boundary/converter/ConverterHttpSuite.scala`; library-infra `domain/library/ingest/HttpConversion.scala`; media-model `domain/media/assets/Mime.scala` and test `domain/media/assets/AssetSuite.scala`; server tests `server/{ConverterThumbnailsSuite,RealConverterDbSuite}.scala` |
| `907cd82073` — `Choose Calibre and Open Library cover keys` | media-model `domain/media/covers/CoverChoice.scala` and test `domain/media/covers/CoverChoiceSuite.scala` |
| `Record the S7 worker and thumbnail continuation` | `rewrite/m7/acceptance.md` |

## 61. S7 job presentation and S8 figure-licence filling (2026-12-14)

The incoming clean head was `ccb0d4551e` on `m7-s7`, newer than the head in the brief. No WIP commit was
present. This continuation adds decodable import-job presentation and production figure-licence filling.
It **does not complete S7 or S8**. Import production registration, policy/settings and retry/backoff assembly,
background scheduling, generated import catalogue snapshots, positional import/apply/follow, original import
execution/final-row replay and restored-copy import writes/latency remain unfinished. S8 cover acquisition,
cover candidates and jobs, illustration selection, figure discovery, Calibre integration and the ingest hook
also remain unfinished. These independent tasks have not been attributed entirely to the date-grammar hold.

`ImportJobPresentation` stores the provider and optional target in a complete `JobDetail` envelope, so the
existing jobs API can decode `detail.media` for queued and completed imports. Completed details include
part, target, stored/refreshed, link and failure counts. The existing HTTP/MCP surface contract uses this
presenter on both stores and checks queued HTTP 202 acknowledgements, decoded details, final status and
progress after draining the retained worker. This is a presentation proof, not production worker registration.

`FigureService` now previews and fills blank source-figure licences. PostgreSQL and memory use the same
decisions and report order: count descending, then source key in code-point order. Source citekeys are
restricted to ASCII by their existing type. The library-owned `PostgresFigureSources` supplies a single
ordered source-licence snapshot; media queries only its own `assets`. Applying takes the maintenance/write
transaction, locks the source facts and candidate figures, then writes all eligible licences in **one** SQL
statement. This preserves master's statement-level map-change notification count. The update rechecks
blank licences, preserves provider pictures and explicit figure rights, and advances asset timestamps and
revisions. The memory twin samples the clock once per apply and publishes through the shared atomic state.
No source metadata, attribution, picture bytes, identities or semantic/display links are rewritten.

Inherited statements use PostgreSQL's space-only `btrim` semantics and retain the source's wording rather
than reclassifying it. Kernel and media pure tests cover trimming and timestamp advancement. The populated
`AssetServiceContract` carries three licence-fill cases across both stores and both existing collation
variants: preview/apply/idempotence, explicit/provider-rights preservation, missing source rights, shared
transaction rollback (including the library write) and tied report counts. Chimney projects stored rows,
library memory facts and wire tallies.

Production `Composition` and `histmersionServer` register `POST /api/media/fill-licences?apply=...` and the
generated `media fill-licences` CLI operation. Both require `media.write`; preview is the default. The wire
report preserves master's `candidates`, `updated`, `applied` and `bySource[{key,n,allowed}]` fields. The
operation returns Markdown and supports the shared CLI JSON mode. REST/CLI reference pages were updated;
no new MCP licence-fill tool was added, matching S8's surface plan.

`MediaLicenceReplaySuite` restores the captured pre-preview checkpoint **once**, then executes master's
original preview and apply requests against the assembled HTTP server. Both response bodies match the
unchanged captures. After each request it compares actual stored assets (excluding generated update times),
complete source rows, semantic/display links and checks, plus map-change counts, against master's next
checkpoint. This establishes that sequence's writes rather than just reading restored final rows. It also
checks repeated requests, invalid `apply` parsing and both 403 refusals under the reader role. It does not
establish cover/illustration equivalence, all-source live-density latency or original import execution.

### Unchanged upstream holds

The owner's date-grammar decision remains to wait for a Kindlings release. The grammar-dependent replay
lines recorded in §53 stay held with the existing Kindlings 0.4.1 failure:

```text
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)
```

The independently recorded typed per-collection licence-map derivation failure in §8 also remains:

```text
Map key type com.histmersion.domain.media.assets.Asset.Provider.T is not String
```

These are previously captured errors, not newly rerun reproducers. The production host settings reader
remains stopped at the typed-map prerequisite. The [libraries skill](../../.agents/skills/libraries/SKILL.md)
requires that “A gap is fixed upstream, never worked around”; the task also expressly forbids parser
substitutes, dependency-pin changes and enforcement edits. No handwritten reader/parser, raw-key replacement,
pin override or enforcement edit was introduced. No original answer or executable-ledger status was changed.
No new owner decision or rule change is requested by this continuation.

### Verification

All fifteen required tasks passed: root `Test/compile` and uncached `testOnly *` for all six media parts,
all six catalogue parts, architecture and server. The sweep executed **1,637 cases in 226 suite executions,
zero failures and zero ignores**. Evidence: `target/m7-s8-licence-final-gates2.log`.

| check | result / evidence |
|---|---|
| root `Test/compile` on the final source state | passed again; `target/m7-s8-licence-confirmation.log` |
| six media and six catalogue `testOnly *` tasks | 574 cases in 94 suite executions passed; broad-sweep log |
| architecture `testOnly *` | nineteen cases in nine suite executions passed; broad-sweep log |
| server `testOnly *` | 1,044 cases in 123 suite executions passed, including the enabled real converter; broad-sweep log |
| final targeted confirmation | both import-surface suites, all four asset-service suites, licence-write replay and kernel licence suite: 120 cases in eight suite executions passed; confirmation log |
| `scripts/enforcement/format-check.sh` | negative canary rejected; every tracked source formatted and parseable; `target/m7-s8-licence-format-final2.log` |
| package/import declarations | 24 changed Scala files inspected; none require changes; `target/m7-s8-licence-import-check-final.log` |
| whitespace, protected paths and original answers | clean; no enforcement or original answer file changed |

The final root/targeted confirmation followed the review corrections that made the source-facts reader decode
the owning library's constrained citekey type and made memory sample one offered timestamp per apply. Neither
correction changes the oracle projection. The original source-licence write sequence passed through the
assembled production routes in both the broad run and the final confirmation. No snapshot was re-recorded.

Earlier compile attempts found `E-ARG` (same-typed report counts needed argument names), a capture-checking
`E007` on grouped vectors, a missing Tapir query codec import, an unused import under `-Werror`, and an
inaccessible private `Job.Written.lifted` method. Those were corrected under the unchanged rules; grouping
now reduces directly to typed counts and job ids use the existing lifted boundary. The first direct formatter
invocation selected Java 22 and reported `UnsupportedClassVersionError` (class-file version 67, supported
through 66); running it with the explicit Java 25 home succeeded. An initial broad command stopped before
the gates with `Not found: server` in its transient `set server / Test / javaOptions` expression. The successful
run supplies headless AWT through the child process environment, without editing build/compiler settings.

The successful loader still emits the untagged clone's `fatal: No names found, cannot describe anything.`
diagnostic. Automatic approval review rejected an inspection pipeline intended to identify the earlier hung
formatter invocation with `Rejected("approval request failed")`, without a reason supplied. That optional
cleanup inspection was not retried through another route; it did not prevent the build or checks above.

The foreground sbt server used GraalVM Community Java 25.0.5.1 and explicit test environment variables. The
converter ran from the existing temporary project directory with offline model access. Test scopes used
names ending `_test` on loopback port 55473; HTTP fixtures used loopback port-zero servers. No Metals session,
paid provider, live provider request, schema change, dependency-pin change, enforcement edit, push, merge,
reset, stash or other-branch change was used. Source commits were created with `git commit -S`.

### Commit ownership

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.

| subject | complete ownership |
|---|---|
| `576c895dd8` — `Present media import jobs through the jobs API` | media-surface `domain/media/imports/ImportJobPresentation.scala`; server test `server/ImportsSurfaceContract.scala` |
| `ae20a9103d` — `Fill source figure licences through the owning facts port` | domain-kernel `domain/kernel/rights/Licence.scala` and test `LicenceSuite.scala`; media-model `domain/media/assets/Asset.scala`, `domain/media/figures/FigureService.scala` and test `domain/media/assets/AssetSuite.scala`; media-infra `domain/media/figures/FigureStore.scala`; library-model `domain/library/sources/Source.scala`; library-infra `domain/library/sources/PostgresFigureSources.scala`; media-wire `api/media/figures/{FigureLicenceFill,FigureOperations}.scala`; media-surface `domain/media/figures/{LicenceControllers,LicenceHandlers}.scala`; server `server/{Composition,ServerAnswers,histmersionServer}.scala`; server tests `server/{AssetServiceContract,InMemoryAssetServiceSuite,PostgresAssetServiceSuite,MediaLicenceReplaySuite,MediaOracleServer,MediaRegistriesSuite,TestComposition}.scala`; `docs/user-guide/reference/{cli,rest-api}.md` |
| `Record the S7 presentation and S8 licence-fill evidence` | this acceptance record |

## 62. S8 local cover uploads and original write replay (2026-12-14)

The incoming clean head was `aadbe65d37` on `m7-s7`, newer than the head in the continuation brief.
No WIP commit was present. Two signed source commits add local cover uploads; they do **not** finish S7
or S8, change an executable-ledger status, or establish restored-live-density equivalence or latency.
The existing S7 declarations still await production registration, the host policy/settings reader and
retry/backoff assembly, worker scheduling and job-kind registration, registry/CLI snapshots and the
positional import/apply/follow action. Original import execution/final-row replay and restored-copy import
writes and timing remain required. S8 still requires Open Library acquisition, cover candidates and jobs,
the actual Calibre collection adapter, illustration selection, converted-figure discovery and the
ingest/re-OCR/source-note round trip. These are unfinished requirements, not new exemptions, and are not
all attributed to the date-grammar hold.

`CoverService` publishes a local provider picture and its source's cover selection through `PictureService`
and `DisplayService` in the same ambient shared transaction. Its public memory twin uses the same decisions
over those services' memory implementations. File preparation is borrowed for each upload, so the service
retains only its database collaborators. Provider/key/byte/image checks precede source lookup; thumbnails
are prepared after the source exists and before the write bracket. Committing rechecks the source and
picture revisions through the owners. Replacing a cover preserves the illustration and previous picture
bytes; refreshing the same Calibre id retains its identity. Covers receive local credit, no reuse licence,
no map point and no target period. A thumbnail refusal leaves original-byte fallback available.

Four added cases in `AssetServiceContract` run on PostgreSQL and memory, including the existing second
collation variants: stable identity and trimmed inputs, replacement without illustration loss, surrounding
shared-transaction rollback, and invalid uploads without publication. Raster tests preserve master's
lenient JPEG/PNG/GIF/WebP signatures. `CoverFiles` measures the existing headers and uses Chimney for
the derivable figure projection. Converter filenames remain `cover-<key>` while stored names use master's
safe `cover-calibre-<key>.<extension>` form.

Production `Composition` and `histmersionServer` register
`PUT /api/media/sources/{citekey}/cover?key=...`, with `media.write` and binary input. The optional provider
defaults to Calibre; other providers are refused. Its REST-only rationale preserves the existing binary
upload surface; collection acquisition is still required separately. REST/configuration reference pages
are updated. A graph node rebuilds `media.max-bytes`, `media.thumb-px` and the new
`media.thumbnail-timeout-seconds` setting together. The timeout defaults to master's sixty seconds,
independently of document conversion, with `HISTMERSION_MEDIA_THUMBNAIL_TIMEOUT_SECONDS` as its override.
The reload regression checks changed budgets and retention of the complete prior settings after refusal.

`MediaCoverReplaySuite` restores the captured pre-upload checkpoint once and executes the original upload
and four refusals against the assembled server. Responses match unchanged captures after mapping the
generated cover uid and removing the added revision/generated retrieval time. Each step compares the
stored assets, full source rows, semantic/display links, checks and map-change count with master's next
checkpoint. Asset uid/origin/times and display-link creation times are excluded from that stored projection;
the cover uid in links is mapped to the original identity. All other fields, including actual original and
thumbnail bytes, hashes, dimensions and creator, are compared. JSON object keys are canonicalized on both
sides; array order is preserved. Refusals additionally compare the complete before/after projection and
their original problem text. Only the valid upload calls the fixture converter. A reader's upload is refused
with 403 without writes. This is the original fixture sequence, not a restored-live-copy proof.

The enabled real-converter/PostgreSQL fixture additionally uploads a 48 by 24 PNG through that same route
using the actual converter adapter, downloads its stored JPEG thumbnail and measures 16 by 8 output. It
supplies a mismatching request MIME to prove signature-based recognition. This extends the converter bridge
proof to stored cover bytes; it does not claim Calibre collection discovery or cover-job execution.

### Unchanged upstream holds

The owner's date-grammar decision remains to wait for a Kindlings release. The grammar-dependent replay
lines in §53 stay held with the previously captured Kindlings 0.4.1 failure:

```text
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)
```

The independent typed per-collection settings-map gap in §8 still blocks the production host-policy reader:

```text
Map key type com.histmersion.domain.media.assets.Asset.Provider.T is not String
```

These are existing recorded errors, not newly rerun reproducers. No parser/config-reader substitute,
raw-key replacement, dependency-pin change, compiler-option change or enforcement edit was introduced.
No new owner decision or rule change is requested. The five original answers and captured artifacts are
unchanged. No push, merge, reset, stash, other-branch change, Metals session or live provider request was used.

### Verification

All seventeen final tasks passed: root `Test/compile`, uncached `testOnly *` for all six media parts,
all six catalogue parts, boundary-raster, plugins-media, architecture and server. The sweep executed
**1,854 cases in 247 suite executions, zero failures and zero ignored tests**.
Evidence: `target/m7-s8-cover-final-gates.log`.

| check on the final Scala source state | result |
|---|---|
| root `Test/compile` | passed |
| six media `testOnly *` tasks | 109 cases in 32 suite executions passed |
| six catalogue `testOnly *` tasks | 470 cases in 64 suite executions passed |
| boundary-raster `testOnly *` | 112 cases in eight suite executions passed |
| plugins-media `testOnly *` | 81 cases in nine suite executions passed |
| architecture `testOnly *` | nineteen cases in nine suite executions passed |
| server `testOnly *` | 1,063 cases in 125 suite executions passed, including original cover replay, the real converter and all four 31-case asset-service contract variants |
| `scripts/enforcement/format-check.sh` | negative canary rejected; every tracked source formatted and parseable; `target/m7-s8-cover-format-final.log` |
| package/import declarations | 27 changed Scala files inspected; none require changes; `target/m7-s8-cover-import-check.log` |
| whitespace and protected paths | clean; no enforcement or original fixture path changed |
| five original media answers | byte-identical to pinned master `4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21` |

Earlier compile attempts caught missing service-twin and named-argument requirements, capability lifetime
mistakes in the new fixtures, and an unsupported no-argument pure-function spelling in scalafmt. The final
service borrows preparation per call; fixtures retain a plain service rather than an impure factory.
No compiler/formatter setting was changed. The first executed target run also exposed two test-harness
mistakes: order-sensitive JSON-object equality and an endpoint-name assertion where Tapir exposes route
shapes. Canonicalizing object keys on both sides and checking the assembled route corrected those checks;
no response array or original answer was reordered or re-recorded. The corrected original replay passed
separately (`target/m7-s8-cover-replay-confirmation.log`) and again in the complete sweep.

The foreground sbt server used GraalVM Community Java 25.0.5.1, explicit headless AWT and the enabled real
converter fixture from a temporary directory, with offline model access. Every database scope used a name
ending `_test` on loopback port 55473. The loader still reports the untagged clone's
`fatal: No names found, cannot describe anything.` diagnostic before its successful tasks. Both source
commits contain `gpgsig` headers. The final working changes after those commits are this acceptance record.

### Commit ownership

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.

| subject / commit | complete ownership |
|---|---|
| `e76f84cce5` — `Store local Calibre covers through the owning media services` | boundary-raster `kernel/boundary/raster/Image.scala` and test `ImageEncodingSuite.scala`; media-model `domain/media/assets/{Asset,Bytes,Name}.scala`, `domain/media/covers/CoverService.scala` and test `domain/media/assets/AssetSuite.scala`; media-infra `domain/media/covers/CoverFiles.scala` and test `CoverFilesSuite.scala`; server tests `server/{AssetServiceContract,InMemoryAssetServiceSuite,PostgresAssetServiceSuite}.scala` |
| `8f326d4b05` — `Expose atomic Calibre cover uploads in the production server` | media-config `reference.conf`, `config/media/CoverConfig.scala` and test `CoverConfigSuite.scala`; media-wire `api/media/covers/CoverOperations.scala`; media-surface `domain/media/assets/MediaWording.scala`, `domain/media/covers/{CoverControllers,CoverHandlers}.scala`; server `server/{Composition,ServerAnswers,histmersionServer}.scala`; server tests `server/{CoverReloadingSuite,MediaCoverReplaySuite,MediaOracleServer,MediaRegistriesSuite,RealConverterDbSuite,TestComposition}.scala`; `docs/user-guide/reference/{configuration,rest-api}.md` |
| `Record the S8 cover-upload checks and remaining scope` | this acceptance record |

## 63. S8 illustration selection and guarded Calibre acquisition (2026-12-15)

The incoming clean head was `8ba37a5080` on `m7-s7`, newer than the head in the continuation brief.
No WIP commit was present. Five signed source commits add illustration selection, its production service
assembly and live settings, and a guarded Calibre cover adapter. S7 and S8 remain incomplete. No executable
ledger status or original answer was changed, and this continuation establishes no restored-live-copy
write equivalence or latency result.

`FigurePick` preserves master's rejection precedence for missing dimensions, strips, small sides/areas,
repeated text references and repeated portrait page-scan sizes. Ranking uses weighted area, converter page
or sequence order, first reference position and the existing code-point name order. Page-scan clustering
retains master's asymmetric two-percent comparison and minimum of two figures. The six illustration
thresholds retain master's defaults; their configuration is derived through Kindlings. All six now have
environment overrides documented in the configuration reference. Eight pure cases cover the decisions,
boundary sizes, name/reference recognition, clustering, changed rules, empty/rejected sets and Unicode ties.

`IllustrationService` composes `AssetService`, `PictureService` and `DisplayService` over the ambient shared
transaction. `SourceIllustrations` obtains the complete stored converted Markdown through library's
`SourceService.scan`. Chimney projects figure candidates. Preview performs no thumbnail work or writes.
Apply prepares a missing thumbnail before its write bracket, acquires the owning source/asset locks through
the display service, and reranks the current figures and text before publishing. A changed selection or
revision rolls back the proposed display link. Thumbnail refusal retains original-byte fallback. A prior
cover is retained, a replaced illustration's bytes remain stored, and an existing thumbnail is reused.
Rejected figures leave the previous illustration selected. The typed stale-selection problem now has a
source-specific retry message and conflict outcome through `ServerAnswers`.

The populated `AssetServiceContract` adds six illustration cases across PostgreSQL and memory, including
the existing second folding/collation variants: preview, replacement with thumbnail/cover preservation,
thumbnail refusal, absent/rejected candidates, enclosing-transaction rollback and a changed converted body
during thumbnail preparation. Both service variants use the same decisions over their owning service twins.

Production `Composition` and `histmersionServer` assemble this service, the library adapter and the converter
thumbnail adapter. The internal `illustrate` entry reads the current rules. A `media.illustrations` graph
node rebuilds all six thresholds together; a malformed reload retains the complete prior policy. The
composition and reload regressions pass. This adds an internal composition entry, not the unfinished
public covers-run operation or an ingest completion hook.

`CalibreCover` retains the selected `PluginSet` and uses its guarded collection `reach` and `cover` calls.
It reuses the actual Calibre collection's file boundary and `CoverService.upload`; no additional Calibre
reader, SQL parser or filesystem traversal was introduced. File validation and thumbnail preparation happen
before the write bracket. The publisher receives prepared bytes, then the adapter rechecks the source's
Calibre id in that same shared transaction. A changed id rolls back all picture/display writes while
retaining the independently changed source. Missing ids, unavailable collections and absent covers return
no selection for the later fallback orchestration; plugin refusals remain typed problems. Retrying retains
the picture identity and local rights/credit policy.

Five further shared cases cover that adapter, including the actual Calibre plugin loaded by the host. The
actual-plugin case grants a temporary library containing a cover and readable metadata file, supplies the
fixture `calibredb list` answer, and imports the actual granted cover bytes. It checks the stored local cover
identity/page and one collection command; no host path enters the asset. The other cases cover guarded
acquisition/retry, missing ids/covers, plugin refusal and a Calibre-id change during preparation. This is a
tested adapter; its registration in the production covers selection/job flow remains required.

### Unchanged upstream holds and remaining scope

The owner's date-grammar decision remains to wait for a Kindlings release. The grammar-dependent replay
lines in §53 stay held with the previously captured Kindlings 0.4.1 failure:

```text
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)
```

The independent typed per-collection settings-map gap in §8 still blocks the production host-policy reader:

```text
Map key type com.histmersion.domain.media.assets.Asset.Provider.T is not String
```

These are existing captured errors, not newly rerun reproducers. The
[libraries skill](../../.agents/skills/libraries/SKILL.md) requires that “A gap is fixed upstream, never worked
around”; the task also forbids dependency-pin and enforcement changes. No date-parser substitute,
handwritten config reader, raw-key substitution, dependency override or enforcement edit was introduced.
No new owner decision or rule change is requested by these commits.

S7 still requires production provider-policy/pacing/retry assembly, import worker scheduling and job-kind
registration, registration of the existing HTTP/MCP/CLI import declarations and 202 acknowledgement in the
production catalogue, the positional import/apply/follow action, original import execution/final-row replay,
and restored-copy writes and latency. Its catalogue snapshots, standalone surface contracts and report
rendering were already supplied by earlier continuations; they have not been mistaken for those remaining
production/execution proofs.

S8 still requires Open Library acquisition, batched cover/illustration candidates, covers-run/job surfaces
and Calibre-first/fallback orchestration, converted-figure discovery/publication and the ingest/re-OCR/
source-note round trip. Original covers/illustration sequence execution and restored-copy write/latency
proofs remain required. These independent implementation and proof tasks are unfinished; they are not
attributed entirely to either upstream hold. The previous upload and licence-fill replay proofs remain
unchanged and passed again in the server sweep.

### Verification

All sixteen final tasks passed: root `Test/compile`, uncached `testOnly *` for all six media parts and all
six catalogue parts, plugins-calibre, architecture and server. The sweep executed **1,739 cases in 237 suite
executions, zero failures and zero ignores**. Evidence: `target/m7-s8-illustration-calibre-gates3.log`.

| check on the final Scala source state | result |
|---|---|
| root `Test/compile` | passed |
| six media `testOnly *` tasks | 119 cases in 34 suite executions passed |
| six catalogue `testOnly *` tasks | 470 cases in 64 suite executions passed |
| plugins-calibre `testOnly *` | 21 cases in three suite executions passed |
| architecture `testOnly *` | nineteen cases in nine suite executions passed |
| server `testOnly *` | 1,110 cases in 127 suite executions passed; all four 42-case asset-service variants and the enabled real converter passed |
| `scripts/enforcement/format-check.sh` | negative canary rejected; every tracked source formatted and parseable; `target/m7-s8-illustration-calibre-format-final.log` |
| package/import declarations | seventeen changed Scala files inspected across `target/m7-s8-illustration-calibre-import-check.log` and `target/m7-s8-illustration-calibre-import-final.log`; none require changes |
| whitespace and protected paths | clean; no enforcement or original fixture path changed |
| five original media answers | byte-identical to pinned master `4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21` |

The focused illustration gate first passed all four 37-case asset-service variants plus the reload case
(`target/m7-s8-illustration-confirmation.log`). The first pure gate passed eight ranking and two config
cases (`target/m7-s8-pick-seventh.log`), and the assembled composition/reload gate passed separately
(`target/m7-s8-illustration-assembly.log`). The final sweep above includes all subsequent corrections and
the added five Calibre cases on each variant.

Earlier compile attempts caught newtype literal construction, explicit-null regex groups, named arguments,
exhaustive test matching, the fixture's namespace, a fully qualified assertion reference and a suite capture
in the scripted process callback. These were corrected under the unchanged rules. The process callback
uses the assertion module directly, and the fixture belongs to the contract companion. No compiler setting,
suppression, timeout or dependency was changed. The loader still reports the untagged clone's
`fatal: No names found, cannot describe anything.` diagnostic before its successful tasks.

The foreground sbt server used GraalVM Community Java 25.0.5.1, explicit headless AWT and the enabled real
converter fixture from a temporary directory, with offline model access. Every database scope used a name
ending `_test` on loopback port 55473. No live provider request, paid provider, schema change, oracle
re-recording, push, merge, reset, stash, other-branch change or Metals session was used. Source commits use
`git commit -S` and contain `gpgsig` headers.

### Commit ownership

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.

| subject / commit | complete ownership |
|---|---|
| `e6e2ee89f0` — `Rank source illustrations with the configured figure rules` | media-model `domain/media/figures/FigurePick.scala` and test `FigurePickSuite.scala`; media-config `reference.conf`, `config/media/IllustrationConfig.scala` and test `IllustrationConfigSuite.scala`; `docs/user-guide/reference/configuration.md` |
| `9a6483f423` — `Select source illustrations through the owning media services` | media-model `domain/media/figures/IllustrationService.scala`; server `server/SourceIllustrations.scala`; server tests `server/{AssetServiceContract,InMemoryAssetServiceSuite,PostgresAssetServiceSuite}.scala` |
| `1629277ed0` — `Assemble source illustration selection and reload its rules` | server `server/{Composition,histmersionServer}.scala`; server tests `server/{IllustrationCompositionSuite,IllustrationReloadingSuite,MediaOracleServer,TestComposition}.scala` |
| `0c11d48f47` — `Acquire local covers through the guarded Calibre collection` | server `server/CalibreCover.scala`; server test `server/AssetServiceContract.scala` |
| `c5ed793886` — `Explain stale illustration selections at the server boundary` | server `server/ServerAnswers.scala`; server test `server/IllustrationCompositionSuite.scala` |
| `Record the S8 illustration and Calibre bridge evidence` | this acceptance record |

## 64. S8 Open Library acquisition and live assembly (2026-12-15)

The incoming clean head was `3b96b52023` on `m7-s7`, newer than the head in the continuation brief.
No WIP commit was present. This continuation adds Open Library acquisition, its HTTP adapter and production
service assembly. S7 and S8 remain incomplete. No executable-ledger status, original answer or captured
artifact was changed; these contracts do not establish original sequence replay or restored-copy equivalence.

`OpenLibraryService` uses `AssetService`, `PictureService`, `DisplayService` and `ImportService` in the same
ambient shared transaction. Its public memory twin uses the same decisions over the owning service twins.
Identifier selection prefers the first usable ISBN, then normalized OCLC. Preview checks the source but
performs no HTTP calls or writes. Apply snapshots the existing provider revision before downloading,
rechecks source admission in the write bracket, and publishes bytes, cover selection and checkpoint together.
Missing covers and upstream failures retain an existing selection and record a zero-result checkpoint.
A changed provider revision refuses stale publication. Surrounding transaction failure or a refused checkpoint
rolls back the picture, display link and checkpoint. A successful refresh preserves picture identity
and an existing illustration. Covers retain local-only credit, blank licence, no geometry and an open period.

Seven added cases in the populated `AssetServiceContract` run over PostgreSQL and memory, including the
existing second folding/collation variants. They cover preview and unusable identifiers, acquisition and
refresh, missing/failed covers, enclosing rollback, concurrent refresh, OCLC fallback and checkpoint refusal.
The pure URL/identity case retains master's ISBN/OCLC request paths, size letters, page URLs, provider keys,
filenames and the stored original URL without `default=false`.

`CoverFiles.Remote` supplies the Open Library download port, retaining original and provider-thumbnail bytes,
header dimensions, normalized MIME and master's JPEG fallback for a missing or blank content type.
A refused or empty thumbnail leaves the original available. Empty original responses are not mislabeled
oversized. The derivable figure projection uses Chimney. Four adapter cases exercise these decisions and
upstream/byte-boundary refusals without live provider traffic.

`MediaHttp` resolves and pins each download and redirect, bounds response bytes, applies the request timeout,
and retains a per-host pacing gate across calls. Its policy is read once per request; reload replaces a
host's pacing gate when its interval changes. Retry decisions preserve master's 429/502/503/504 set,
exponential waits, numeric and RFC HTTP-date Retry-After handling, retry count and maximum wait.
Network failures are not retried. Four tests use scripted HTTP, a fixed clock and an injected wait port;
no test sleeps. They also prove that bounded requests never fall back to the unbounded send path.
This client is assembled for Open Library; it is not the still-unfinished S7 provider retry assembly.

`Composition` and `histmersionServer` assemble the acquisition service over the database owners and retain
the remote adapter across requests. The internal `acquireCover` entry takes explicit source identifiers.
The `media.open-library` graph node rebuilds both URLs, both rendition sizes, pacing, byte cap, timeout,
retry count, wait cap and redirect cap together. A malformed reload retains the prior complete policy.
Defaults preserve master's endpoint, size, interval, timeout and retry values; the redirect budget is now
explicitly configurable, defaulting to 32. Both sizes gain environment overrides. The configuration
reference and the composition/reload regressions accompany the assembly. The shared HTTP transport still
owns its User-Agent; the remaining media-specific identity/settings audit is not claimed complete.

The central bundled `reference.conf` now also declares these settings. This closes the missing central
thumbnail-timeout declaration and the six central illustration environment substitutions from earlier steps;
the new regression loads the same bundled reference as the server. `SettingsContractSuite` enumerates exactly
the two added keys and compares the eight changed environment-variable fields while retaining every other
field of the original settings capture. The additions and overrides are proposed in migration §6; no original
settings snapshot was re-recorded. The two inline HOCON descriptions are functional settings-page metadata
consumed by `ReferenceDocs`, alongside the existing setting descriptions.

### Unchanged upstream holds and remaining scope

The owner's date-grammar decision remains to wait for a Kindlings release. The grammar-dependent replay
lines in §53 stay held with the previously captured Kindlings 0.4.1 failure:

```text
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)
```

The independent typed per-collection settings-map gap in §8 still blocks the production host-policy reader:

```text
Map key type com.histmersion.domain.media.assets.Asset.Provider.T is not String
```

These are existing captured errors, not newly rerun reproducers. The
[libraries skill](../../.agents/skills/libraries/SKILL.md) requires that “A gap is fixed upstream, never worked
around.” No parser substitute, handwritten settings reader, raw-key substitution, dependency-pin change,
compiler-option change or enforcement edit was introduced.

S7 still requires production provider-policy/pacing/retry assembly, import worker scheduling and job-kind
registration, registration of its existing HTTP/MCP/CLI declarations and 202 acknowledgement in the production
catalogue, the positional import/apply/follow action, original import execution/final-row replay, and
restored-copy writes and latency. Its earlier catalogue snapshots, standalone surfaces and report rendering
remain implemented; this continuation does not convert those proofs into production registration evidence.

S8 still requires batched cover/illustration candidates, covers-run/job surfaces and Calibre-first/fallback
orchestration, converted-figure discovery/publication and the ingest/re-OCR/source-note round trip. The new
Open Library service and adapter need their original covers/imports sequence execution and stored-row
comparisons through those flows. Restored-copy write and latency proofs remain required. Bounded HTTP aborts
currently retain a typed download failure instead of master's fully buffered oversized-cover diagnostic;
that report classification/wording must be reconciled before covers-run equivalence is accepted.
These independent implementation and proof requirements remain unfinished, beyond either library hold.

### Verification

The broad sweep passed all seventeen tasks: root `Test/compile`, a focused server gate, uncached
`testOnly *` for all six media parts and all six catalogue parts, util-settings-config, architecture and
the complete server suite. It executed **1,928 cases in 255 suite executions, zero failures and zero
ignored tests** (`target/m7-s8-openlibrary-gates2.log`). This includes the focused gate's 101 cases; the
required complete tasks plus util-settings-config account for 1,827 cases in 251 suite executions.

After the final configuration projections were changed to Chimney and the bundled-default assertions were
strengthened, root test compilation, all media-config tests and the entire server suite passed again:
**1,151 cases in 133 suite executions, zero failures and zero ignores**
(`target/m7-s8-openlibrary-affected-final.log`). No production source changed afterward. The other media
parts, all catalogue parts, central settings and architecture were unchanged by those final edits.

| check | result / local evidence |
|---|---|
| root `Test/compile` | passed in the broad gate, the bundled-default check and the final affected gate |
| six media `testOnly *` tasks | 131 cases in 38 suite executions passed; broad gate; the ten media-config cases passed again in the final affected gate |
| six catalogue `testOnly *` tasks | 470 cases in 64 suite executions passed; broad gate |
| util-settings-config `testOnly *` | 66 cases in eleven suite executions passed, including the exact settings metadata contract; broad gate |
| architecture `testOnly *` | nineteen cases in nine suite executions passed; broad gate |
| server `testOnly *` | 1,141 cases in 129 suites passed twice, including all four 49-case asset-service variants, both original cover/licence replay suites and the enabled real converter |
| final bundled-default assertions | two cases passed; `target/m7-s8-openlibrary-defaults-final.log`; included again in the final full server run |
| `scripts/enforcement/format-check.sh` | negative canary rejected; every tracked source formatted and parseable; `target/m7-s8-openlibrary-format-final4.log` |
| package/import declarations | 21 changed Scala files inspected; none require changes; `target/m7-s8-openlibrary-imports-final2.log` |
| whitespace and protected paths | clean; no enforcement or original fixture path changed |
| five original media answers | byte-identical to pinned master `4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21` |

The first broad server run failed 257 cases because the central reference did not yet declare
`max-redirects` (`KeyNotFound: Key not found: 'max-redirects'. (at histmersion.media)`), and because an
added rollback test incorrectly assumed cover selection touches the source. The central declaration and
the remaining central settings omissions were fixed, and the test now injects a checkpoint refusal after
the checkpoint write, proving rollback of all three owning services. The corrected full sweep and final
affected sweep above have no failures. Earlier compilation caught fixture API mistakes, qualified imports,
named arguments, wildcard matches and capability lifetime annotations; all were corrected under the
unchanged compiler rules. The infrastructure adapter is grouped as `CoverFiles.Remote`.

An initial thin-client build disconnected during server compilation; subsequent foreground sbt servers
completed. An initial standalone formatter used the shell's older JDK and failed with
`UnsupportedClassVersionError` (class version 67.0, runtime maximum 66.0). Formatting then completed with
the same cached GraalVM Community Java 25.0.5.1 used for the successful builds. Stopping that failed idle
formatter was refused with `operation not permitted`; the escalation returned
`Rejected("approval request failed")` without a stated reason. No alternative route was used to stop it.
The untagged clone still prints `fatal: No names found, cannot describe anything.` during successful loading.

All database fixtures used scoped names ending `_test` on loopback port 55473. HTTP fixtures used loopback
servers or scripted transport; the actual converter used its existing temporary project directory and
headless AWT, with offline model access. No live provider request, paid provider, schema change, oracle
re-recording, dependency-pin change, enforcement edit, push, merge, reset, stash, other-branch change or
Metals session was used. Source commits use `git commit -S` and contain `gpgsig` headers. The final settings
projection and regression changes were folded into this continuation's own unpushed assembly commit.

### Commit ownership

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.

| subject / commit | complete ownership |
|---|---|
| `30e3db9b9f` — `Acquire Open Library covers through the owning media services` | media-model `domain/media/covers/{OpenLibrary,OpenLibraryService}.scala` and test `OpenLibrarySuite.scala`; server tests `server/{AssetServiceContract,InMemoryAssetServiceSuite,PostgresAssetServiceSuite}.scala` |
| `695a35ac27` — `Fetch Open Library cover renditions with bounded media HTTP` | media-model `domain/media/assets/Bytes.scala`, `domain/media/imports/MediaRequests.scala` and test `domain/media/assets/AssetSuite.scala`; media-infra `domain/media/covers/CoverFiles.scala`, `domain/media/imports/MediaHttp.scala` and tests `domain/media/covers/RemoteCoverSuite.scala`, `domain/media/imports/MediaHttpSuite.scala` |
| `a5447ecf66` — `Assemble Open Library covers and reload their settings` | media-config `reference.conf`, `config/media/OpenLibraryConfig.scala` and test `OpenLibraryConfigSuite.scala`; util-settings-config `reference.conf` and test `config/settings/SettingsContractSuite.scala`; server `server/{Composition,histmersionServer}.scala`; server tests `server/{TestComposition,OpenLibraryCompositionSuite,OpenLibraryReloadingSuite}.scala`; `docs/user-guide/reference/configuration.md`; `rewrite/migration.md` |
| `Record Open Library acquisition checks and remaining M7 work` | this acceptance record |

## 65. S8 batched candidates and atomic conversion publication (2026-12-15)

The incoming clean head was `14f3f0ab20` on `m7-s7`, newer than the head in the continuation brief.
No WIP commit was present. This continuation adds candidate selection and conversion publication;
S7 and S8 remain incomplete. No executable-ledger status, original answer or captured artifact was
changed. These contracts do not establish original sequence execution or restored-copy equivalence.

`CoverCandidates` obtains source identifiers through the library-owned `PostgresCoverSources` port
and reads only media-owned tables in its own repository. The fixed batch of reads runs in the ambient
read-only scope. PostgreSQL uses total `COLLATE "C"` orders, including the minimum ISBN/OCLC choice;
the memory twin uses the same code-point decisions. Source citekeys obey the existing ASCII grammar;
identifier ties exercise private-use and supplementary Unicode. One populated eight-case contract
runs on PostgreSQL with linguistic collation and on memory. It covers punctuation, duplicate
identifiers, exact filters, limits, ambient rollback, independent cover/illustration roles and checkpoints.

Cover reuse excludes selected covers and Open Library source checkpoints. An explicit source retries
its checkpoint; refresh includes already selected and checked sources. Illustration candidates require
stored image figures and exclude existing illustration selections unless refreshed. Limits are applied
after ordering and eligibility. Sources without identifiers can still supply illustrations. Alias
canonicalization belongs to the calling flow, as on master; the candidate filter itself is exact.
The production server and the PostgreSQL oracle composition now receive the database candidate service.
The composition regression checks the memory assembly over populated library and media state.

Library's immutable state now retains OCLC identifiers alongside ISBNs. The shared fixture seeder writes
them into the existing identifiers table. Their UID association survives a source rename, and source
deletion counts and removes them on both twins. No schema migration was added.

`Converter.Document` carries prepared figures as well as the original image count. `HttpConversion.Figures`
decodes inline payload bytes and enforces the inclusive asset-upload byte cap before publication.
It preserves input order, MIME and supplied dimensions, measures missing dimensions and sanitizes names.
Malformed base64, empty bytes or an oversized payload refuse the whole conversion. Hashes come from
the actual bytes. Note-file discovery has a separate filename/MIME filter, media cap and total name order;
its pure `NewFigure.select` now sanitizes retained names. Chimney projects the derivable records.
Four offline cases cover both policies, order, safe names, cap replacement, refusal and the complete
HTTP adapter. The production inline adapter uses the existing startup `limits.asset-bytes` budget,
matching asset uploads. No setting, default, parser or dependency pin was added.

`ConversionService` publishes the converted body, original digest and replacement figures through
`SourceService` and `AssetService` in one ambient shared transaction. Its memory twin makes the same
calls over the owning memory services. Media's dedicated conversion entry accepts the library write
grant for this source-integrity effect, as documented in [ADR 0074](../../docs/adr/0074-publish-converted-source-figures.md).
It reuses the established hash reconciliation, source touch and removed-link effects. No grant is minted
or borrowed. The worker's production assembly supplies the publisher; an unwired worker refuses a result
containing prepared figures before storing its body. Existing body-only worker fixtures retain their path.

Five added cases in the populated `AssetServiceContract` run over PostgreSQL and memory, including the
existing second folding/collation variants. They prove worker ingest and re-OCR, unwired refusal,
hash-rename identity and metadata retention, removal of missing figures and display links, rollback after
a refused figure write, enclosing-transaction rollback, and exclusion of nonimage attachments from
illustration choice. The actual converter fixture is wired to the
same database publication service. Conversion HTTP, original-file reads and figure preparation finish
before the write bracket. The source-note `md_path` flow and post-ingest illustration/cover selection
are still separate unfinished integrations.

### Unchanged upstream holds and remaining scope

The owner's date-grammar decision remains to wait for a Kindlings release. The grammar-dependent replay
lines in §53 stay held with the previously captured Kindlings 0.4.1 failure:

```text
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)
```

The separate typed per-collection settings-map gap in §8 still blocks the production host-policy reader:

```text
Map key type com.histmersion.domain.media.assets.Asset.Provider.T is not String
```

These are existing captured errors, not newly rerun reproducers. No parser substitute, handwritten settings
reader, raw-key substitution, dependency-pin change, compiler-option change or enforcement edit was made.
No new owner decision or rule change is requested by these steps.

S7 still requires production provider-policy/pacing/retry assembly, import worker scheduling and job-kind
registration, registration of its existing HTTP/MCP/CLI declarations and 202 acknowledgement in the production
catalogue, the positional import/apply/follow action, original import execution/final-row replay, and
restored-copy writes and latency. Its earlier standalone HTTP/MCP, report and snapshot proofs remain
implemented; they do not establish the remaining production registration and original execution proofs.

S8 still requires covers-run/job surfaces and Calibre-first/fallback orchestration, source-note `md_path`
discovery and figure publication, the source-note round trip and original-body asset URLs, and the
post-ingest cover/illustration hook.
Original covers/imports sequence execution and stored-row comparisons remain required through those flows.
Restored-copy write and latency proofs remain required. Bounded oversized-cover refusals still need their
report classification/wording reconciled before covers-run equivalence is accepted. These independent
implementation and proof tasks remain unfinished beyond either library hold.

### Verification and commit ownership

The final focused gate passed **221 cases in six suite executions, zero failures and zero ignores**:
all four 54-case asset-service variants, four converter-image cases and the original re-OCR replay.
Evidence: the first task in `target/m7-s8-candidates-conversion-final-gates3.log`.

The first complete server sweep found one failure in `OcrReplaySuite`: the expected source revision was
`2026-12-05T10:15:30Z`, and the obtained revision was `2026-12-05T10:15:30.000001Z`.
Master's `AssetRepo.replace` always touches the source, including for an empty batch. The replay's local
whole-record equality predated that media effect. It now asserts the exact revision required by ADR 0069
under the injected clock and checks every other source field unchanged. No saved answer or normalizer
was changed. The successful focused gate above includes this assertion.

Reading master's `IngestQueue.decode` also confirmed that inline payloads use `limits.asset-bytes`,
preserve input order/MIME/supplied dimensions and refuse the whole batch. Filename/MIME filtering and
the media cap belong to note-file discovery. The adapter and its tests now enforce both policies
separately. Nonimage inline attachments are retained as assets and excluded from illustration choice.

Earlier compilation caught `[E-ARG] pass width by name` and the corresponding height argument, followed
by an attempted use of the private `Asset.Time.advanced` helper in the replay test. The test now uses
the public clock-based source-time constructor; no visibility or rule was widened. The first candidate
database gate caught `Unterminated identifier started at position 350` in a new SQL string; its closing
quote was corrected and both twins passed. An early broad run overlapped unfinished source edits and
reported missing `converted`/`ConversionService` members; it is not validation evidence. Final gates
use a fixed source state. The import tool's four initial mismatches were corrected with the committed
`ImportConventions` tool, followed by the exact-site import-order correction in the asset contract.

An optional process-list escalation returned `Rejected("approval request failed")`, without a reason
supplied. Build logs provided progress; no alternative process-control route was used. Successful sbt
loads still print the untagged clone's `fatal: No names found, cannot describe anything.` diagnostic.
No warning or compiler/formatter flag was silenced.

All **seventeen complete final tasks passed** on the final Scala source state: root `Test/compile`,
uncached `testOnly *` for all six media parts and all six catalogue parts, library-model, library-infra,
architecture and server. They executed **2,270 cases in 307 suite executions, zero failures and zero
ignores**. The preceding focused task adds the 221 cases above: the eighteen-task invocation totals
2,491 cases in 313 suite executions. Evidence: `target/m7-s8-candidates-conversion-final-gates3.log`.

| final check | result |
|---|---|
| root `Test/compile` | passed |
| six media `testOnly *` tasks | 131 cases in 38 suite executions passed |
| six catalogue `testOnly *` tasks | 470 cases in 64 suite executions passed |
| library-model and library-infra `testOnly *` | 468 cases in 63 suite executions passed |
| architecture `testOnly *` | nineteen cases in nine suite executions passed |
| server `testOnly *` | 1,182 cases in 133 suites passed, including original cover/licence replay and the enabled real converter |
| shared candidate contract and composition case | seventeen cases passed in the full server sweep and in the earlier focused candidate gate |
| four populated asset-service variants | all 54 cases in each variant passed, including the five new publication/attachment cases |
| `scripts/enforcement/format-check.sh` | negative canary rejected; every tracked source formatted and parseable; `target/m7-s8-candidates-conversion-format-final2.log` |
| package/import declarations | 31 changed Scala files inspected; none require changes; `target/m7-s8-candidates-conversion-imports-final4.log` |
| whitespace and protected paths | clean; no enforcement or original fixture path changed |
| five original media answers | byte-identical to pinned master `4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21` |

The foreground sbt server used GraalVM Community Java 25.0.4.1.1, headless AWT and the enabled converter
fixture from its existing temporary project directory, with offline model access. Every database fixture
used a scoped name ending `_test` on loopback port 55473. HTTP fixtures used loopback servers or scripted
transports. No update-oracle environment variable was set. No live provider request, paid provider,
schema change, oracle re-recording, dependency-pin change, enforcement edit, push, merge, reset, stash,
other-branch change or Metals session was used. Source commits use `git commit -S` and contain `gpgsig`
headers. No new owner decision or rule change is requested. S7 and S8 remain incomplete as listed above.

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.

| subject / commit | complete ownership |
|---|---|
| `74f8e7aaa5` — `Select batched source picture candidates through owning facts` | media-model `domain/media/covers/CoverCandidates.scala`; media-infra `domain/media/covers/CoverCandidateStore.scala`; library-model `domain/library/LibraryState.scala`, `domain/library/sources/{Source,SourceService}.scala`; library-infra `domain/library/sources/PostgresCoverSources.scala` and test `SourceSeed.scala`; server tests `server/{CoverCandidatesContract,InMemoryCoverCandidatesSuite,PostgresCoverCandidatesSuite}.scala` |
| `9de86c592f` — `Assemble batched cover and illustration candidate reads` | server `server/{Composition,histmersionServer}.scala`; server tests `server/{TestComposition,MediaOracleServer,CoverCandidatesCompositionSuite}.scala` |
| `8571682cd9` — `Normalize candidate-store imports` | media-infra `domain/media/covers/CoverCandidateStore.scala`; this format-only commit is listed in `.git-blame-ignore-revs` |
| `439b361a72` — `Publish converted bodies and figures in one shared transaction` | library-model `domain/library/ingest/{Converter,ConversionService}.scala`; library-infra `domain/library/ingest/{Worker,WorkerErrors}.scala`; media-model `domain/media/assets/AssetService.scala`; media-surface test `domain/media/assets/FigureUploadsSuite.scala`; server tests `server/{AssetServiceContract,InMemoryAssetServiceSuite,PostgresAssetServiceSuite}.scala`; ADR 0074 and the ADR index |
| `467c2eb4a9` — `Retain converter figures and assemble atomic ingest publication` | library-model `domain/library/ingest/Converter.scala`; library-infra `domain/library/ingest/{HttpConversion,WorkerErrors}.scala`; media-model `domain/media/assets/{Name,NewFigure}.scala`, `domain/media/figures/IllustrationService.scala`; server `server/histmersionServer.scala`; server tests `server/{AssetServiceContract,ConvertedFiguresSuite,MediaOracleServer,OcrReplaySuite,RealConverterDbSuite,TestComposition}.scala`; ADR 0074; `docs/user-guide/exploring/media.md` |
| `Record S8 candidate and conversion publication evidence` | this acceptance record and `.git-blame-ignore-revs` |

## 66. S7 production worker and S8 source-note publication (2026-12-15)

The incoming clean head was `97c8f04341` on `m7-s7`, newer than the continuation brief. No WIP commit
was present. This continuation supplies the production import worker and source-note preparation/publication
components. **S7 and S8 remain incomplete.** No original answer, capture or executable-ledger status was changed.

`MediaJobRunner` no longer requires a default provider worker. Every admission retains its exact worker
and the caller's lent media-write grant. The controller now requires that grant when admitting a job;
the background consumer neither mints a grant nor substitutes a server principal. A blocking queue wakes
the scoped consumer for new and resumed work. Paused cursors keep their original worker and authority.
Provider faults become persisted failed jobs, and the same consumer can process a later admission.
Interruption still escapes the fault boundary so scope shutdown can stop the consumer.

Production `Composition` registers `media-import` with the jobs controls/recovery catalogue and forks its
consumer after successful recovery. This assembly is independent of provider-policy decoding. It does not
register the import operations or supply their unresolved settings. The existing HTTP/MCP contract still
checks a queued HTTP **202 Accepted** response before checkpoint writes.

The former memory-only job suite is now one populated `MediaJobsContract`, running against the database
fixture and memory twin. Its twelve cases on each twin include 300 events, part boundaries, admission,
pause/resume, queued and running cancellation, restart/checkpoint selection, retained workers, production
startup recovery, background execution and survival of a provider fault. Queue and completion coordination
uses latches and bounded blocking reads; no sleeping test or polling loop was added.

`NoteFiles` reads a note through the existing YAML boundary. A relative `md_path` resolves inside the supplied
corpus root; its parent supplies `figures/`. Without that field, figures come from `md/<citekey>/figures/`.
An absent converted body or figures directory remains optional, as on master. Invalid relative paths fail.
The existing source-note import decision normalizes body image links to `assets/…` and applies the file
mtime guard. No date grammar, settings reader or replacement parser was introduced.

Image preparation filters by the existing filename/MIME policy, checks file size before reading an exact
bounded range, and checks the file version again before accepting its bytes. Empty, oversized, unreadable
or changed images are omitted. `NewFigure.select` supplies the existing name sanitation and code-point
order. Four discovery cases each run on memory storage and a real temporary directory. They cover quoted
`md_path`, canonical body URLs, filename fallback, source-declared names, limits, missing files and traversal.

`NoteImportService` publishes prepared input through `SourceService.imported` and `AssetService.addFigures`
in one ambient shared transaction. Its memory implementation calls the same owning memory services. The
caller supplies both existing write grants; no authority was widened. A stale note publishes no figures.
The additive operation preserves previous figures; an empty batch does not replace them. The returned source
includes the revision after media's touch. File/YAML/image preparation completes before this transaction.

Five new cases in the populated `AssetServiceContract` run in all four existing database/memory and
collation variants. They prove the `md_path` preparation-to-publication and note-export round trip,
canonical body asset names and original bytes, preservation of earlier figures, stale skips, same-transaction
visibility of a newly imported source, refusal rollback and enclosing rollback. These are service/file
proofs, not an already registered seed/CLI/HTTP file flow or an original-oracle sequence replay.

### Remaining scope and unchanged holds

The owner's date-grammar decision remains to wait for a Kindlings release. The grammar-dependent replay
lines in §53 stay held with the previously captured Kindlings 0.4.1 failure:

```text
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)
```

The independent typed per-collection settings-map gap in §8 still blocks the production host-policy reader:

```text
Map key type com.histmersion.domain.media.assets.Asset.Provider.T is not String
```

These are existing captured errors, not newly rerun reproducers. No dependency-pin change, raw-key
substitution, handwritten settings/date parser, compiler-option change or enforcement edit was made.
The [libraries skill](../../.agents/skills/libraries/SKILL.md) requires that “A gap is fixed upstream, never
worked around”; this keeps the typed-map production reader unresolved rather than substituting a reader.
No additional owner decision or rule change is requested by these commits.

S7 still needs production provider-policy/pacing/retry settings, registration of its HTTP/MCP/CLI declarations
and generated registry/CLI snapshots, the positional import/apply/follow action, original import reports/traces/final-row
execution, and restored-copy write/latency proofs. Production import worker scheduling and job-kind
registration are now supplied; these do not stand in for the remaining surface or replay proofs.

S8 still needs covers-run/job surfaces and Calibre-first/fallback orchestration, seed/CLI/HTTP assembly of
the note-file preparation and publication components, the original-body file route round trip through that
flow, and post-ingest cover/illustration selection. Original covers/imports sequence execution and stored-row
comparisons, bounded oversized-cover report classification/wording, and restored-copy write/latency proofs
remain required. These independent tasks have not been attributed entirely to either library hold.

### Verification and commit ownership

The focused S7 worker/surface/startup gate passed **32 cases in five suite executions**, zero failures or
ignores (`target/m7-s7-blocking-worker-contracts5.log`). The focused S8 discovery/asset gate passed
**240 cases in five suite executions**, zero failures or ignores (`target/m7-s8-note-import-contracts3.log`).
Both results use the final source state for their respective steps.

All **seventeen final tasks passed** on the committed Scala source state: root `Test/compile`, uncached
`testOnly *` for all six media parts and all six catalogue parts, library-model, library-infra, architecture
and server. The successful final task executions total **2,309 cases in 309 suite executions, zero failures
and zero ignores**. The first sixteen passed in `target/m7-s7-s8-worker-note-final-gates.log`; the corrected
complete server run passed in `target/m7-s7-s8-worker-note-server-final.log`.

| final check | result |
|---|---|
| root `Test/compile` | passed |
| six media `testOnly *` tasks | 131 cases in 38 suite executions passed |
| six catalogue `testOnly *` tasks | 470 cases in 64 suite executions passed |
| library-model and library-infra `testOnly *` | 472 cases in 64 suite executions passed |
| architecture `testOnly *` | nineteen cases in nine suite executions passed |
| server `testOnly *` | 1,217 cases in 134 suite executions passed, including both worker contracts, all four 59-case asset variants, existing original replay suites and the enabled real converter |
| `scripts/enforcement/format-check.sh` | negative canary rejected; every tracked source formatted and parseable; `target/m7-s7-s8-worker-note-format-final.log` |
| package/import declarations | thirteen changed Scala files inspected; none require changes; `target/m7-s7-s8-worker-note-import-audit.log` |
| whitespace and protected paths | clean; no enforcement or original fixture path changed |
| five original media answers | byte-identical to pinned master `4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21` |

The first complete server run failed only while initializing `RealConverterDbSuite`:

```text
org.ekrich.config.ConfigException$WrongType: env variables: enabled has type STRING rather than BOOLEAN
```

The invocation supplied `HISTMERSION_TEST_CONVERTER=1`; the corrected full server invocation supplies
`true`. The other 133 server suites passed in that first run, but it is not a clean server gate. The complete
rerun above includes the actual converter case (11.429 seconds). No source, tracked test configuration,
compiler flag, timeout or dependency changed for that correction. All final invocations used GraalVM
Community Java 25.0.5.1 and headless AWT, with no oracle-update environment variable set.

Early validation found capture-checking errors in the new abstract job contract; its fixture now lives in
the companion and assertions run outside scoped callbacks. The first file-discovery test found that
`Files.readRange` requires an exact range rather than an upper bound; size/version checks and exact reads
fixed that failure on both storage implementations. These failures were corrected under the unchanged rules.

The initial thin client launched a Java 22 server. Its overlap with the first Java 25 foreground retry
produced missing generated class/Scala.js files and `sjsonnew.SerializationException: error while writing
the field outputFiles`; neither run is validation evidence. Subsequent sbt runs were sequential. A formatter
started under Java 22 failed with `UnsupportedClassVersionError` (class version 67.0, runtime maximum 66.0).
The Java 25 formatter completed successfully. Stopping only that identified stalled formatter was denied
with `operation not permitted`; the escalation returned `Rejected("approval request failed")` without a
stated reason. No alternative process-control route was used. Successful sbt loads still print the untagged
clone's `fatal: No names found, cannot describe anything.` diagnostic; no warning or flag was silenced.

All database fixtures used scoped `_test` names on loopback port 55473. Filesystem discovery used memory
storage or temporary directories. The enabled converter fixture used its existing temporary project with
offline model access. No live provider request, paid provider, schema change, oracle re-recording, push,
merge, reset, stash, other-branch change or Metals session was used. Both source commits contain `gpgsig`
headers and were created with `git commit -S`.

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.

| subject / commit | complete ownership |
|---|---|
| `5b0ac518db` — `Run retained media imports in the production worker scope` | media-surface `domain/media/imports/{MediaJobRunner,ImportsControllers}.scala`; server `server/Composition.scala`; server tests `server/{MediaJobsContract,MediaJobsSuite,PostgresMediaJobsSuite,ImportsSurfaceContract}.scala` |
| `286d0b6595` — `Prepare source-note files and publish additive figures atomically` | library-model `domain/library/notes/NoteImportService.scala`; library-infra `domain/library/notes/NoteFiles.scala` and test `NoteFilesSuite.scala`; server tests `server/{AssetServiceContract,InMemoryAssetServiceSuite,PostgresAssetServiceSuite}.scala` |
| `Record media worker and source-note publication evidence` | this acceptance record |

## 67. S7 CLI job projection and S8 single-source cover selection (2026-12-15)

The incoming clean head was `094307185f` on `m7-s7`, newer than the continuation brief. No WIP commit
was present. This continuation adds the descriptor-driven import action and Calibre-first single-source
cover selection. **S7 and S8 remain incomplete.** No original answer, capture, registry snapshot or
executable-ledger status was changed.

### S7 import action and report rendering

The shared `Projection.Job` declares the apply switch, preview body field, target command, following
switch and defaults. `JobProjection` selects a command from the server's permitted listing, requires
the same permission on both declarations, projects the positional argument into the request body and
delegates following to the existing bounded follower. It refuses incompatible preview/apply settings,
a follow without an applied job, and an unavailable or differently authorized target before sending
a mutation. Local switches do not become HTTP query parameters. The existing transport carries the
same authentication key on dispatch and progress reads; no feature HTTP implementation was added.

`ImportOperations` uses that projection for `media import <provider>`. Master's defaults are retained:
the action starts and follows a job, `--dry-run` previews synchronously and `--no-wait` returns its
acknowledgement. `--apply` and `--follow` can state the action explicitly. Limit, place, event and
refresh retain their wire inputs. JSON output and the operation catalogue's Markdown work for both
the report and job acknowledgement. `CatalogueRendering` also registers the existing picture, asset,
link and figure operation renderers. The provider and import operations still await production
registration; these CLI proofs use their actual declarations in a supplied command listing.

Six shared projection cases, one generic bounded-follower case and five media-action cases exercise
the declared inputs, default job behavior, preview, acknowledgement, JSON, following, no-wait,
permission mismatch and missing destinations. They complement the existing HTTP/MCP contract's queued
**202 Accepted** response; they do not establish production HTTP/MCP availability or original import
sequence/final-row equivalence.

### S8 Calibre-first single-source selection

`SourcePictures.cover` admits the source through its media owner, asks the supplied retained Calibre
collection first and uses Open Library only when the local cover is absent. Local refusals stop the
action. `CalibreCover.acquire` adds a preview that checks the guarded collection without preparing a
thumbnail, publishing a picture or recording a checkpoint. Its apply path retains the existing shared
transaction and Calibre-id recheck. The old `store` entry delegates to the same apply path.

`Composition.acquireSourceCover` assembles the current plugin generation, guarded Calibre adapter,
owning services and live cover files/remote settings. Filesystem/provider preparation stays before
the publishing transaction. No grant is minted. Missing local ids and covers leave the supplied
ISBN/OCLC fallback available; the Open Library owner still normalizes the keys and publishes its
picture, display link and checkpoint atomically.

Six new populated cases run in all four existing database/memory and collation variants of
`AssetServiceContract`: local preview, local apply taking precedence, absent-cover fallback, OCLC
preview with no local id, local refusal and missing-source admission. The production composition
test now exercises this fallback entry point. This is a single-source dispatch over supplied fallback
keys, not a completed covers batch/job or a Calibre-metadata discovery proof.

### Unchanged holds and remaining scope

The owner's date-grammar decision remains to wait for a Kindlings release. The grammar-dependent replay
lines in §53 remain held with the previously captured Kindlings 0.4.1 diagnostic:

```text
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)
```

The independent typed per-collection settings-map gap in §8 still blocks the production host-policy reader:

```text
Map key type com.histmersion.domain.media.assets.Asset.Provider.T is not String
```

These are existing captured failures, not new reproducer runs. No parser substitute, handwritten settings
reader, raw-key substitution, dependency-pin change, compiler-option change or enforcement edit was made.
No additional owner decision or rule change is requested by these commits.

S7 still needs production provider-policy/pacing/retry settings, registration of its HTTP/MCP/CLI declarations
and production registry/CLI snapshots, original import report/trace/final-row execution and restored-copy
write/latency proofs. The positional import action and CLI report rendering are now supplied. The remaining
original replay and restored-copy proofs are not represented as passing because these action tests pass.

S8 still needs covers-run/job surfaces and batch orchestration, Calibre-only candidate selection and
fallback keys from collection metadata, seed/CLI/HTTP assembly of note-file publication, the original-body
file route through that flow, and post-ingest illustration/cover selection. Original covers/imports sequence
execution, stored-row comparisons, bounded oversized-cover classification/wording and restored-copy
write/latency proofs remain required. These independent tasks have not been attributed entirely to either
library hold.

### Verification and commit ownership

The focused four-task gate passed **377 cases in 22 suite executions, zero failures and zero ignores**:
CLI-kernel, media-wire, CLI and all four 65-case asset-service variants. Evidence:
`target/m7-s7-s8-action-source-cover-gate.log`.

All fifteen required gates passed on the committed Scala source state: root `Test/compile`, uncached
`testOnly *` for all six media parts and all six catalogue parts, architecture and server. They executed
**1,861 cases in 245 suite executions, zero failures and zero ignores**. Evidence:
`target/m7-s7-s8-cli-source-covers-final-gates.log`.

| final check | result |
|---|---|
| root `Test/compile` | passed |
| six media `testOnly *` tasks | 131 cases in 38 suite executions passed |
| six catalogue `testOnly *` tasks | 470 cases in 64 suite executions passed |
| architecture `testOnly *` | nineteen cases in nine suite executions passed |
| server `testOnly *` | 1,241 cases in 134 suites passed, including all four 65-case asset variants, the composition fallback and the enabled real converter |
| `scripts/enforcement/format-check.sh` | negative canary rejected; every tracked source formatted and parseable; `target/m7-s7-s8-cli-source-covers-format.log` |
| package/import declarations | twenty changed Scala files inspected; none require changes; `target/m7-s7-s8-cli-source-covers-imports.log` |
| whitespace and protected paths | clean; no enforcement or original fixture path changed |
| five original media answers | byte-identical to pinned master `4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21` |

Initial focused invocations caught an unsupported direct JSON equality, a test-only optics import unavailable
in CLI-kernel, dynamic uses of literal-only newtype constructors, a JSON object field-order assertion and
`[E-ARG] pass place by name` / `pass event by name`. The fixtures now use literal declarations, compare
object fields by key and name both target arguments. No response array was sorted and no library boundary
or enforcement rule changed. Staging the new files also exposed their formatting differences; the ordinary
formatter corrected them before the successful gate.

All database fixtures use scoped `_test` names on loopback port 55473. Provider traffic is scripted. The
foreground sbt server uses GraalVM Community Java 25.0.5.1 and headless AWT. The full server gate enables
the existing converter fixture from its temporary project with offline model access. No update-oracle
environment variable is set. No live provider request, paid provider, schema change, oracle re-recording,
push, merge, reset, stash, other-branch change or Metals session was used. The three source commits contain
`gpgsig` headers and were created with `git commit -S`.

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.

| subject / commit | complete ownership |
|---|---|
| `14d4ff4212` — `Project preview and apply actions through listed job commands` | wire-kernel `api/kernel/operation/Projection.scala`; cli-kernel `cli/kernel/{FileProjection,Invocation,JobProjection,Shell}.scala` and test `JobProjectionSuite.scala`; cli `cli/JobFollowing.scala` and test `JobFollowingSuite.scala` |
| `a7af9ab384` — `Project media import jobs and render their CLI reports` | wire-kernel `api/kernel/operation/Projection.scala`; cli-kernel `cli/kernel/JobProjection.scala` and test `JobProjectionSuite.scala`; media-wire `api/media/imports/ImportOperations.scala`; cli `cli/CatalogueRendering.scala` and test `MediaImportCommandSuite.scala`; `docs/media-providers.md`; `docs/user-guide/how-to/open-data.md` |
| `a27fd1d292` — `Prefer guarded Calibre covers before remote acquisition` | media-model `domain/media/covers/SourcePictures.scala`; server `server/{CalibreCover,Composition,histmersionServer}.scala`; server tests `server/{AssetServiceContract,InMemoryAssetServiceSuite,PostgresAssetServiceSuite,OpenLibraryCompositionSuite,TestComposition}.scala` |
| `Record media CLI and source-cover continuation evidence` | this acceptance record |

## 68. S8 Calibre candidates and guarded metadata fallback (2026-12-15)

This continues §67 on `m7-s7`. Calibre-only candidate selection and collection-metadata fallback are now
supplied. **S7 and S8 remain incomplete.** No original answer, capture or executable-ledger status was changed.

`CoverCandidates.calibre` selects linked books independently of ISBN/OCLC availability and remote checkpoints.
It excludes sources that already have a cover unless refreshed, applies the named-source filter and ordered
limit, and preserves master's exact ASCII numeric-id predicate without trimming or accepting Unicode digits.
The Calibre id is a separate media-owned value, carried by library's existing batched facts port. The same
library query now also selects `calibre_id`; it still reads only library-owned tables and orders by the unique
citekey with `COLLATE "C"`. Chimney maps the additional tuple field. No media/library SQL join or per-source
facts query was added.

Three new cases in the populated `CoverCandidatesContract` run on PostgreSQL and memory. They cover local-only
books, identifier filtering, order/limit, selected-cover reuse and refresh, remote-checkpoint independence and
visibility/rollback of a library write in the ambient transaction. The numeric-id policy also has a pure test.
The focused media-model/candidate/composition gate passed before the next step; evidence is
`target/m7-s8-calibre-candidates-gate.log`.

When a linked Calibre book has no cover, `CalibreCover.acquire` reads that retained collection's item through
the guard. The host consumes the SPI's already parsed identifiers using newtype lifts. A usable collection
ISBN precedes source fallback keys; OCLC is used after unusable ISBNs. Collection metadata refusals stop the
action. An available local cover does not read metadata, and the legacy direct `store` path still performs no
metadata lookup. Single-source selection now uses the same strict numeric-id predicate as the batch candidate
selector. No second Calibre parser or local path is introduced.

The fallback carries an owning-service check of the source's Calibre link. `OpenLibraryService.acquireChecked`
downloads before its publishing bracket, locks source admission through `AssetService` and the existing
library-owned `SourceFacts.locked` callback, then checks the link in that same ambient transaction before
saving a picture, display link or checkpoint. The memory twin holds its corresponding shared transaction.
The explicit remote-only `acquire` operation uses the same implementation with no additional link condition.
Locking admission does not touch source metadata. A stale automatic fallback answers the typed
`SourcePictures.Problem.Changed` conflict with server wording naming the changed Calibre link.

The shared asset contract adds collection ISBN/OCLC fallback, metadata refusal, no unnecessary metadata read,
source-lock behavior, strict-id consistency and a deterministic preparation race. The race changes Calibre id
42 to 43 during a successful, missing or failed download. All three refuse publication, retain the independently
committed library change and publish no cover, display link or zero-result checkpoint. There is no sleeping test.
These are service and transaction proofs, not a completed covers batch/job or original sequence replay.

### Holds and remaining scope

The owner's date-grammar decision remains to wait for a Kindlings release. The §53 grammar-dependent replay
lines stay held with the previously captured Kindlings 0.4.1 failure:

```text
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)
```

The independent §8 production policy-reader hold remains:

```text
Map key type com.histmersion.domain.media.assets.Asset.Provider.T is not String
```

Neither reproducer was rerun in these steps. No dependency-pin change, replacement parser, handwritten settings
reader, raw-key substitution, suppression or enforcement edit was made. The
[libraries skill](../../.agents/skills/libraries/SKILL.md) requires that “A gap is fixed upstream, never worked
around”; the typed-map production reader remains held under that rule. No new owner decision or rule change
is requested by the completed steps.

S7 still needs production provider-policy/pacing/retry assembly, registration of its HTTP/MCP/CLI operations
and production registry/CLI snapshots, original report/trace/final-row import execution and restored-copy
write/latency proofs. The existing HTTP/MCP contract proves a queued 202 response on both stores; it does not
make an unregistered production endpoint available.

S8 still needs covers-run/job surfaces and batch orchestration, seed/CLI/HTTP assembly of note-file publication,
the original-body file route through that flow and post-ingest illustration/cover selection. Original
covers/imports sequence execution, stored-row comparisons, bounded oversized-cover classification/wording
and restored-copy write/latency proofs remain required. These independent tasks are not marked passing or
attributed entirely to the library holds.

### Verification

Every required final check passed. The full seventeen-task sweep in
`target/m7-s8-calibre-fallback-atomic-gates.log` passed root `Test/compile`, uncached tests for all six media
parts, all six catalogue parts, library-model, library-infra, architecture and server. It also begins with
the focused **282-case, five-suite** asset/composition gate. The final strict-id refinement changed only
server implementation/test sources; root compilation, architecture and the complete server suite passed
again in `target/m7-s8-calibre-id-final-gates.log`. The earlier lower-part results apply to their unchanged
final sources and dependencies. No case failed or was ignored in these successful executions.

The latest complete task executions for each part total **2,365 cases in 309 suite executions**:

| final check | result |
|---|---|
| root `Test/compile` | passed after the final server-only change |
| six media `testOnly *` tasks | 132 cases in 38 suite executions passed |
| six catalogue `testOnly *` tasks | 470 cases in 64 suite executions passed |
| library-model and library-infra `testOnly *` | 472 cases in 64 suite executions passed |
| architecture `testOnly *` | nineteen cases in nine suite executions passed, including the final rerun |
| server `testOnly *` | 1,272 cases in 134 suites passed, including all four 71-case asset variants, both composition cases and the enabled real converter |
| `scripts/enforcement/format-check.sh` | negative canary rejected; every tracked source formatted and parseable; `target/m7-s8-calibre-id-final-format-check.log` |
| package/import declarations | 29 changed Scala files inspected; none require changes; `target/m7-s8-calibre-id-imports-final.log` |
| whitespace and protected paths | clean; no enforcement or original fixture path changed |
| five original media answers | byte-identical to pinned master `4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21` |

The source-lock and metadata-fallback changes required no compiler, library, formatter, timeout or
authorization waiver. The final server-only refinement aligns previously inspected source-id selection
with the exact batch predicate; the new shared regression covers whitespace and Unicode digits. Successful
sbt loads still print the untagged clone's `fatal: No names found, cannot describe anything.` diagnostic;
it was not silenced. No original answer or registry snapshot was re-recorded.

All database fixtures used scoped `_test` names on loopback port 55473. Provider traffic was scripted;
Calibre files and converter fixtures used temporary directories. The foreground sbt server used GraalVM
Community Java 25.0.5.1 and headless AWT, with the converter enabled and model downloads disabled. No
update-oracle environment variable, live provider request, paid provider, schema change, dependency-pin
change, enforcement edit, push, merge, reset, stash, other-branch change or Metals session was used.
Both source steps were committed with `git commit -S` and contain `gpgsig` headers.

### Commit ownership

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.

| subject / commit | complete ownership |
|---|---|
| `ca6a3c9e2b` — `Select Calibre-only cover candidates through library facts` | media-model `domain/media/covers/CoverCandidates.scala` and test `CoverChoiceSuite.scala`; library-model `domain/library/sources/Source.scala`; library-infra `domain/library/sources/PostgresCoverSources.scala`; server test `server/CoverCandidatesContract.scala` |
| `9d8b15643a` — `Recheck Calibre fallback identities before publishing covers` | media-model `domain/media/assets/AssetService.scala`, `domain/media/covers/{OpenLibraryService,SourcePictures}.scala`; media-surface test `domain/media/assets/FigureUploadsSuite.scala`; server `server/{CalibreCover,ServerAnswers}.scala`; server tests `server/{AssetServiceContract,OpenLibraryCompositionSuite}.scala` |
| `Record Calibre candidate and fallback publication evidence` | this acceptance record |

## 69. S8 source picture batches and production job surfaces (2026-12-15)

This continues the clean `m7-s7` head `c63f09ff10`, which was newer than the brief's starting revision.
No WIP commit was present. **S7 and S8 remain incomplete.** These steps supply the source pictures batch
and its production operation projections; they do not establish original sequence or restored-copy equivalence.
No original answer, capture or executable-ledger status was changed. The MCP discovery contracts add only
the two new tool names against their unchanged master fixture.

`CoverRun` combines the existing Calibre and remote candidate services, deduplicates sources and applies
the code-point name order before cover work, followed by the independently ordered illustration candidates.
It resolves a named source through its owner, retains refresh/limit behavior, supplies a named source's
explicit ISBN fallback and keeps provider and role exclusions independent. The retained Calibre adapter
precedes Open Library. Disabling Open Library prevents both remote preparation and remote checkpoints.
Every publication still goes through the existing owning services and ambient shared transaction; the
batch introduces no SQL, cross-feature table join, network client or filesystem traversal.

The immutable cursor retains pending source operations and completed entries. Pause and cancel take effect
between complete operations. A resume keeps its selected candidates and completed cover, then continues the
illustration without downloading or publishing the cover again. Individual typed refusals become report
entries and permit later work; admission, selection and progress-storage failures remain failures of the run.
The populated asset contract adds five batch cases on the database implementation and memory twin, including
preview without writes, a named ISBN on a Calibre candidate, pause/resume, continuation after failed cover
acquisition, cancellation before preparation and remote-provider exclusion.

`MediaJobRunner` shares its admission lock, queue, retained grant, failure handling and controls between
`media-import` and `media-covers`. The import adapter retains its existing cursor behavior. Covers get their
own registered control and master's `Fetch source covers` name. Queued cancellation executes no work;
paused covers cannot resume while an import is active. The shared job contract runs on PostgreSQL and memory,
including the existing 300-event import and production-worker proofs and the additional covers lifecycle case.

`CoverOperations` now declares the run and job alongside the HTTP binary upload. `Composition` and the real
server bootstrap assemble the existing source, candidate, Calibre, cover, illustration, thumbnail and live
Open Library settings services. HTTP and MCP use those same declarations. Previews and mutations require
`media.write`; a synchronous apply names one source and a bulk apply uses the job. A started job answers
**202 Accepted** with its queued `JobInfo`. MCP records the MCP caller surface; its permission-filtered discovery
hides the write tools from readers. No worker runs before its acknowledgement in the route fixtures.

The generated `media covers` action starts and follows a job by default, previews with `--dry-run`, and
returns its acknowledgement with `--no-wait`. It supports named-source/ISBN/limit/refresh inputs and
`--no-calibre`, `--no-open-library`, `--no-covers` and `--no-illustrations`. The shared descriptor parser now
accepts negative spellings only for declared boolean switches. No feature argument parser or HTTP client
was added. Report Markdown retains master's heading, singular/plural wording, provider titles, source links
and skipped/failure sections; Calibre success lines say `Calibre id …`. Skip tallies retain `allowed: true`
and sort by count descending and code-point key ties. The source count is distinct across cover and
illustration entries. Original combined Calibre/remote report equivalence remains unproved.

### Holds and remaining scope

The owner's date-grammar decision remains to wait for a Kindlings release. The §53 grammar-dependent replay
lines stay held with their previously captured Kindlings 0.4.1 diagnostic:

```text
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)
```

The separate §8 typed-map production policy-reader hold remains:

```text
Map key type com.histmersion.domain.media.assets.Asset.Provider.T is not String
```

Neither reproducer was rerun. No parser substitute, handwritten settings reader, raw-key substitution,
dependency-pin change, compiler-option change or enforcement edit was made. The repository's
[libraries skill](../../.agents/skills/libraries/SKILL.md) requires that “A gap is fixed upstream, never worked
around”; production import policy loading remains held under that rule. The two added MCP projections are
proposed in migration §6 for owner review; no rule change is requested.

S7 still needs production provider-policy/pacing/retry assembly, import operation registration and its
production registry/CLI snapshots, original report/trace/final-row import execution, and restored-copy
write/latency proofs. The existing two-store import HTTP/MCP contract's queued 202 proof does not establish
availability of an unregistered production import operation.

S8 still needs seed/CLI/HTTP assembly of source-note file publication, the original-body file route through
that flow and post-ingest illustration/cover selection. Named-source CLI applies still dispatch through the
job projection; master's synchronous named-source action and its detailed report remain to be projected.
Original covers/imports sequence execution and
stored-row comparisons remain required, including Calibre missing-book/no-cover report categories and
combined report counts. Bounded oversized-cover classification/wording and restored-copy write/latency
proofs also remain required. These independent tasks are not marked passing or attributed to the library holds.

### Verification and commit ownership

All required final gates passed. The full fifteen-task run in
`target/m7-s8-covers-final-gates2.log` passed root compilation, all six media tasks, all six catalogue tasks
and architecture before the two MCP expectation failures described below. The final change touched only
the two server test expectations and the migration record. Root `Test/compile`, architecture and the entire
server suite passed again in `target/m7-s8-covers-server-final.log`. The earlier lower-part results apply to
their unchanged final sources and dependencies.

The latest complete required task executions total **1,929 cases in 249 suite executions**, zero failures
and zero ignores:

| final check | result |
|---|---|
| root `Test/compile` | passed after the MCP contract additions |
| six media `testOnly *` tasks | 140 cases in forty suite executions passed, including JavaScript |
| six catalogue `testOnly *` tasks | 470 cases in 64 suite executions passed |
| architecture `testOnly *` | nineteen cases in nine suite executions passed, including the final rerun |
| server `testOnly *` | 1,300 cases in 136 suites passed, including all four 76-case asset variants and the enabled real converter |
| `scripts/enforcement/format-check.sh` | negative canary rejected; every tracked source formatted and parseable |
| package/import declarations | 25 changed Scala files inspected; none require changes |
| whitespace and protected paths | clean; no enforcement or original fixture path changed |

The focused final feature gate passed **208 cases in thirteen suite executions**, zero failures and zero
ignores (`target/m7-s8-cover-run-gate12.log`). This includes both 76-case asset contracts, both thirteen-case
job contracts, all three production HTTP/MCP route cases, four registry cases, two report cases, three CLI
action cases and all media-wire tests. The earlier complete CLI-kernel run passed its seven projection
cases and the other kernel suites (`target/m7-s8-cover-run-gate9.log`).

The first broad sweep passed root compilation and its initial media tasks, then the JavaScript wire linker
rejected the new tally sorter's JVM-only stream API:

```text
Referring to non-existent method java.lang.String.codePoints()java.util.stream.IntStream
```

The portable comparator reads code points directly and advances by their UTF-16 widths, preserving the
same ordering. Shared regressions cover supplementary characters, equal prefixes and unequal lengths.
The corrected JVM and JavaScript wire runs passed **36 cases in ten suite executions**, zero failures and
zero ignores (`target/m7-s8-covers-portable-order-final.log`). No compiler flag, dependency or rule changed.

The next broad sweep passed all media, catalogue and architecture tasks, then its complete server run
found exactly two discovery-contract failures: `McpSuite` and `McpContractSuite` still expected the listing
before `media_covers` and `media_covers_job` existed. Their reviewed diff adds those two tool names in the
declared order and names those two additions against the unchanged frozen master listing. It removes no
tool, field or assertion. The additive MCP projections are recorded as proposed in migration §6. The
focused MCP rerun passed eleven cases in two suites (`target/m7-s8-covers-mcp-contracts.log`).

The final package/import audit inspected 25 changed Scala files and found none requiring changes
(`target/m7-s8-covers-final-imports.log`). `scripts/enforcement/format-check.sh` rejected its negative
canary and passed every tracked source (`target/m7-s8-covers-final-format.log`). Whitespace and protected-path
diffs are clean. All five original media answers remain byte-identical to pinned master
`4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21`.

All database fixtures used scoped `_test` names on loopback port 55473. Provider traffic was scripted;
Calibre files and converter fixtures used temporary directories. The foreground sbt server used GraalVM
Community Java 25.0.5.1 and headless AWT, with the converter enabled and model downloads disabled. No
update-oracle environment variable, live provider request, paid provider, schema change, push, merge,
reset, stash, other-branch change or Metals session was used. The six code commits were created with
`git commit -S` and contain `gpgsig` headers.

An early standalone formatter inherited Java 22 and failed with `UnsupportedClassVersionError` (class-file
version 67, supported up to 66). Subsequent formatter invocations used Java 25. Two failed formatter helpers
remained idle; targeted cleanup of those task-owned processes was refused with `operation not permitted`,
and the escalation request returned `Rejected("approval request failed")` without a stated reason. No
permission refusal was bypassed, and those failed sessions are not part of the successful verification.

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.

| subject / commit | complete ownership |
|---|---|
| `1144a92868` — `Parse negative spellings of declared CLI switches` | cli-kernel `cli/kernel/Invocation.scala` and test `JobProjectionSuite.scala` |
| `b24496166c` — `Run source picture batches through their owning services` | media-model `domain/media/covers/CoverRun.scala`; server tests `server/{AssetServiceContract,InMemoryAssetServiceSuite,PostgresAssetServiceSuite}.scala` |
| `b0f7b5459c` — `Share retained media job admission and controls with covers` | media-surface `domain/media/imports/MediaJobRunner.scala`; server test `server/MediaJobsContract.scala` |
| `f505a9cf4b` — `Expose source picture batches and jobs on shared surfaces` | media-wire `api/media/covers/{CoverOperations,MediaCovers}.scala` and test `MediaCoversSuite.scala`; media-surface `domain/media/covers/{CoverHandlers,CoverReports,CoversControllers}.scala`; cli `cli/CatalogueRendering.scala` and test `MediaCoversCommandSuite.scala`; server `server/{Composition,ServerAnswers,histmersionServer}.scala` and tests `server/{CoverReportsSuite,CoversRoutesSuite,MediaRegistriesSuite,TestComposition}.scala`; `docs/user-guide/reference/{cli,mcp-tools,rest-api}.md` |
| `bb4b6461c8` — `Preserve code point tally ordering in shared wire builds` | media-wire `api/media/covers/MediaCovers.scala` and shared test `MediaCoversSuite.scala` |
| `18404732e1` — `Record source picture tools in the MCP surface contracts` | server tests `server/{McpContractSuite,McpSuite}.scala`; `rewrite/migration.md` §6 |
| `Record source picture batch and surface verification` | this acceptance record |

## 70. S7 refusal parity and S8 named actions and original sequences (2026-12-15)

The incoming clean head was `d3c195a3fa` on `m7-s7`, newer than the handoff revision. No WIP commit was
present. **S7 and S8 remain incomplete.** These steps restore an import refusal, project named cover applies
synchronously and extend original source-picture, Open Library and Calibre replay. No original answer,
captured artifact, registry snapshot or executable-ledger status was changed.

### Import refusal and shared CLI projection

`RegisteredMedia` distinguishes an unknown name from a known collection that is unavailable. Unknown-name
errors retain master's complete builtin catalogue followed by the registered additional names in code-point
order; aliases do not duplicate entries. This path does not describe plugins, read licence policies or send
HTTP requests. The shared `RegisteredMediaContract` compares its sentence with the unchanged `imports.txt`
refusal on PostgreSQL and memory, and retains the separate unavailable-Wikidata result for `commons`.
Pure tests cover canonical names, all ten builtins and supplementary-character ordering.

`Projection.Job.single` lets a declaration name fields whose nonblank text makes an apply synchronous.
The shared `JobProjection` selects that declaration's report operation without requiring a job descriptor;
bulk work keeps the job target, permission check and following behavior. An explicit `--follow` selects
the job even for one target. Null, blank and nontext values do not qualify as a named target. This changes
no command's behavior until its declaration supplies the field. The covers declaration supplies `citekey`.
Its generated CLI now returns the detailed report for a named apply in plain text and JSON, with no polling;
bulk applies still start and follow jobs. The CLI reference documents that behavior. No feature argument
parser, filesystem walker or HTTP client was introduced.

### Original source-picture and acquisition sequences

`MediaCoverReplaySuite` restores the checkpoint before master's source-picture preview once, then executes
the original preview, named illustration apply and bulk refusal through the assembled HTTP server. The two
successful bodies match the unchanged captures; the refusal retains its original sentence under the accepted
problem envelope. After each request, actual asset, source, semantic-link, display-link and checkpoint rows
and map-change counts match master's next checkpoint. Reader-role preview and apply requests both refuse
with 403 and preserve those rows. This adds to the existing original local-upload/four-refusal sequence.

`OpenLibraryOracle` runs the four `imports.txt` cover scenarios through `CoverRun`, the real remote downloader,
owning services and report renderer in the shared asset contract. Every report and requested URL matches the
original, including the missing-cover result and explicitly named ISBN. Original JPEG input bytes are supplied
by a scripted HTTP port. The final image/thumbnail digests, names, MIME, rights, URLs, geography, creator,
display-link roles/properties/ranks and positive/zero checkpoints are asserted on both stores. Preview sends
no request and publishes no cover or checkpoint; source metadata remains unchanged. Candidate keys for this
test are fixture facts supplied through the candidate port; it does not prove production identifier loading
or the full builtin-import sequence's SQL fingerprints.

`CalibreCover` now retains distinct missing-book and missing-cover outcomes from the guarded collection.
They reach the original report categories instead of collapsing into a generic no-key skip. Usable source
ISBN/OCLC fallback remains available; remote preview, success, missing-cover and failure outcomes retain
their meaning. Local failure to select a cover alone publishes no asset, display link or remote checkpoint.
Shared contracts cover both reasons in preview/apply and source-identifier fallback. The pure report case
compares both categories and their order with the unchanged `covers.txt` report.

`CalibreOracle` runs that file's original preview, every-linked-source apply, repeated apply and named refresh
through the retained guarded collection and the real candidate services on both stores. Its cover inputs
come from the unchanged captured Calibre upload bodies. Report counts, source order, success lines and skip
categories match the four original reports. Repeating leaves the stored covers unchanged; refreshing retains
their identities. Final image/thumbnail digests, metadata, creator and complete display-link values match the
original rows, and no Open Library checkpoint or request is produced. The collection and thumbnail ports
are scripted fixtures; this does not replace the real collection filesystem/converter or restored-copy proofs.

### Unchanged upstream holds and remaining scope

The owner's date-grammar decision remains to wait for a Kindlings release. The §53 grammar-dependent replay
lines stay held with their previously captured Kindlings 0.4.1 diagnostic:

```text
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)
```

The separate §8 production policy-reader hold remains:

```text
Map key type com.histmersion.domain.media.assets.Asset.Provider.T is not String
```

Neither reproducer was rerun. No parser substitute, handwritten settings reader, raw-key substitution,
dependency-pin change, compiler-option change or enforcement edit was made. The repository's
[libraries skill](../../.agents/skills/libraries/SKILL.md) requires that “A gap is fixed upstream, never worked
around”; the typed-map production reader still requires the upstream prerequisite described in §8.
No additional owner decision or rule change is requested by these completed steps.

S7 still needs production provider-policy/pacing/retry assembly, import operation registration and its
production registry/CLI snapshots, original builtin and Own/searched report/trace/final-row execution, and
restored-copy write/latency proofs. The existing HTTP/MCP contract's queued 202 proof does not establish
availability of an unregistered production import operation. The restored refusal is one independent line,
not acceptance of the entire import oracle.

S8 still needs seed/CLI/HTTP assembly of source-note file publication, the original-body file route through
that flow and post-ingest illustration/cover selection. Complete sequence SQL fingerprints, the real
collection/converter acquisition flow, bounded oversized-cover classification/wording and restored-copy
write/latency proofs remain required. These independent tasks are not marked passing or attributed to the
library holds. The named-source CLI and Calibre report-category gaps recorded in §69 are resolved here.

### Verification environment and commit ownership

The foreground sbt server used GraalVM Community Java 25.0.5.1 and headless AWT, with the converter
enabled from a temporary project directory and model downloads disabled. Database scopes end in `_test`
on loopback port 55473; HTTP fixtures bind port zero. Provider and collection traffic in the new cases is
scripted. No update-oracle variable, live provider request, paid provider, schema change, push, merge,
reset, stash, other-branch change or Metals session was used.

The first focused invocation passed the five provider tests, then stopped at `[E-FORMAT] server (test)`.
Formatting corrected that failure. An early CLI test fixture used record `copy`, which failed with
`[E-COPY] Projection.copy rebuilds a record`; trying the optics import reported
`value optics is not a member of hearth.kindlings`. The final fixture constructs its declared variants
directly, without adding a dependency or changing enforcement. Two original-row URL assertions initially
failed with `No given instance of type ... Newtype.Lift[String, String, D]`; comparing their existing typed
values' shown text corrected those assertions. A focused invocation whose source discovery preceded the
new Calibre helper reported `Not found: CalibreOracle`; the subsequent stable source set contains the helper.
Successful sbt loads still print the untagged clone's `fatal: No names found, cannot describe anything.`
diagnostic; it was not silenced. None of these diagnostics required a rule change or suppression.

The earlier completed focused run passed 162 cases in five suite executions, zero failures and ignores
(`target/m7-s7-s8-focused-continuation-gate4.log`): both registered-provider contracts, both 77-case asset
contracts and the two captured HTTP replay cases. The final gate below includes the later Calibre additions.
The shared CLI projection's nine cases and covers command's five cases also passed separately in
`target/m7-s7-s8-focused-continuation-gate3.log` before that invocation's original-row assertion compile error.

Every required final gate passed on the completed source state. The seventeen-task sweep in
`target/m7-s7-s8-continuation-final-gates.log` passed root `Test/compile`, uncached tests for cli-kernel and
cli, all six media parts, all six catalogue parts, architecture and server. It executed **2,061 cases in
264 suite executions, zero failures and zero ignores**:

| final check | result |
|---|---|
| root `Test/compile` | passed |
| cli-kernel and cli `testOnly *` | 111 cases in fifteen suite executions passed |
| six media `testOnly *` tasks | 141 cases in forty suite executions passed, including JavaScript |
| six catalogue `testOnly *` tasks | 470 cases in 64 suite executions passed |
| architecture `testOnly *` | nineteen cases in nine suite executions passed |
| server `testOnly *` | 1,320 cases in 136 suites passed, including all four 80-case asset variants, both provider contracts, the original HTTP replay and the enabled real converter |
| `scripts/enforcement/format-check.sh` | negative canary rejected; every tracked source formatted and parseable; `target/m7-s7-s8-continuation-format-final.log` |
| package/import declarations | twenty changed Scala files inspected; none require changes; `target/m7-s7-s8-continuation-imports-final.log` |
| whitespace and protected paths | clean; no enforcement or original fixture path changed |
| five original media answers | byte-identical to pinned master `4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21` |

No timeout, compiler, library, formatter or authorization setting was changed. All five source commits
were created with `git commit -S` and contain signature headers. The final acceptance record is a separate
signed documentation commit. No source was changed after the successful full sweep.

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.

| subject / commit | complete ownership |
|---|---|
| `c36d529eeb` — `Preserve the original unknown media provider refusal` | media-model `domain/media/imports/ImportProvider.scala` and test `ImportProviderSuite.scala`; media-surface `domain/media/imports/ImportWording.scala`; server `server/RegisteredMedia.scala` and test `RegisteredMediaContract.scala` |
| `c068f46e09` — `Project named actions through synchronous listed operations` | wire-kernel `api/kernel/operation/Projection.scala`; cli-kernel `cli/kernel/JobProjection.scala` and test `JobProjectionSuite.scala` |
| `2d1fdbb5f9` — `Return named source cover reports synchronously in the CLI` | media-wire `api/media/covers/CoverOperations.scala`; cli test `cli/MediaCoversCommandSuite.scala`; `docs/user-guide/reference/cli.md` |
| `5b5d5f2ea9` — `Replay source picture and Open Library writes against master` | server tests `server/{MediaCoverReplaySuite,OpenLibraryOracle,AssetServiceContract}.scala`, including the shared Open Library replay entry |
| `32f982be96` — `Retain Calibre skip categories in source picture batches` | media-model `domain/media/covers/{SourcePictures,CoverRun}.scala`; media-surface `domain/media/covers/CoverReports.scala`; server `server/CalibreCover.scala`; server tests `server/{AssetServiceContract,CalibreOracle,CoverReportsSuite,OpenLibraryCompositionSuite}.scala`, including the shared Calibre replay and missing-local regressions; `docs/user-guide/reference/rest-api.md` |
| `Record import refusal and source picture replay evidence` | this acceptance record |

## 71. S7 Own report/store parity and S8 bounded cover refusals (2026-12-15)

The incoming clean head was `d0a152a705` on `m7-s7`, newer than the handoff revision. No WIP commit was
present. **S7 and S8 remain incomplete.** Two signed source steps restore Own import behavior and the
oversized-cover skip category. No original answer, captured artifact, registry snapshot or executable-ledger
status was changed. The required final sweep passed on source head `b5d9bb4877`.

### Own collection reports and checked stored projections

`CollectionImport` completes and downloads Own records in total key order. The ordering uses code points,
including supplementary Unicode, and retains the distinct provider order for searched records. Own
filenames derive from their statement keys, including master's `File:` stripping and ASCII safe-name rule.
`RegisteredMedia` selects that naming behavior and supplied thumbnails for Own collections; searched
collections retain their converter fallback.

`MediaImporter.Use` carries a statement note separately from its matching basis. Own report samples show
the note, while display links retain the basis. A refresh reports newly inserted display links only;
updating an existing link no longer increases `linked`.

`OwnImportOracleContract` runs the original preview, named-place apply, named-event apply and named-place
refresh on PostgreSQL and the memory twin. All four complete reports match the unchanged `imports.txt`,
including sample order, licence/role/rejection tallies, pending counts and the refresh's zero new links.
The contract also compares rendition request order, filenames, MIME, byte digests, licence statements,
credits and creator values with the original stored projections. It checks display ranks/properties,
positive checkpoints and retention of identities and figure bytes on refresh. The target-facts and
collection-search inputs are scripted fixtures; this does not establish production catalogue/provider
assembly, full metadata HTTP traces or complete sequence SQL fingerprints.

The first attempt to put the fixture's metadata HTTP call in the server suite was rejected:

```text
[E-PLUGINCALL] com.histmersion.plugin.api.Http.get calls into a plugin outside the guard:
make the call inside util.plugins.guard.PluginCall.guarded
```

The final contract scripts collection search and exercises rendition calls through the existing guarded
host. It makes no claim to the missing batch metadata GET. A faithful HTTP-using fixture belongs in the
API-only plugin-fixture part; the proposed server test dependency on that part requires an enforcement
change. This task forbids that edit, so the complete fixture metadata trace remains blocked for owner
review. No package impersonation, reflection, suppression or enforcement edit was used.

### Bounded oversized covers

`CoverFiles.Remote` classifies the bounded downloader's oversized-original refusal as a skipped cover.
The shared asset contract runs that actual downloader path on both stores, proving a zero-result
checkpoint, retention of the previous cover's bytes/identity/selection, one original request and no
retry or thumbnail request. Oversized thumbnails retain the downloaded original. Mixed failures retain
their original problems rather than being mislabeled oversized.

When the transport stops before the full length is known, the report says
`cover is larger than media.max-bytes`. It does not invent the number of unread bytes. Master's fully
downloaded oversized-body sentence remains available when the length is known. The wording difference
is proposed explicitly in migration §6 for owner review; no original answer was updated.

### Existing holds and remaining scope

The owner's date-grammar decision remains to wait for a Kindlings release. The §53 grammar-dependent
replay lines stay held with their previously captured Kindlings 0.4.1 diagnostic:

```text
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)
```

The separate §8 production policy-reader hold also remains:

```text
Map key type com.histmersion.domain.media.assets.Asset.Provider.T is not String
```

Neither reproducer was rerun. No parser substitute, handwritten settings reader, raw-key substitution,
dependency-pin change or compiler-option change was introduced.

S7 still needs production provider-policy/pacing/retry assembly, import operation registration and its
production registry/CLI snapshots, complete builtin and Own/searched metadata/report/final-row execution,
and restored-copy write/latency proofs. The existing two-store queued HTTP/MCP 202 proof does not make
the unregistered production import operations available. The four matching Own reports above are
additional scoped evidence, not acceptance of the full import sequence.

S8 still needs seed/CLI/HTTP assembly of source-note file publication, the original-body file route through
that flow and post-ingest illustration/cover selection. Complete sequence SQL fingerprints, the combined
real collection/converter acquisition flow and restored-copy write/latency proofs also remain required.
These independent implementation tasks are not marked passing or attributed to the date-grammar hold.
The bounded oversized-cover classification/wording gap recorded in §70 is resolved by this continuation.

### Verification and commit ownership

Every required final gate passed: root `Test/compile` and uncached `testOnly *` for all six media parts,
all six catalogue parts, architecture and server. The fifteen-task sweep executed **1,960 cases in
251 suite executions, zero failures and zero ignores**. Evidence:
`target/m7-s7-s8-final-original-cover-gates.log`.

| final check | result |
|---|---|
| root `Test/compile` | passed |
| six media `testOnly *` tasks | 144 cases in forty suite executions passed, including JavaScript |
| six catalogue `testOnly *` tasks | 470 cases in 64 suite executions passed |
| architecture `testOnly *` | nineteen cases in nine suite executions passed |
| server `testOnly *` | 1,327 cases in 138 suites passed, including all four 81-case asset variants, both Own contracts and the enabled real converter |
| `scripts/enforcement/format-check.sh` | negative canary rejected; every tracked source formatted and parseable; `target/m7-s7-s8-final-original-cover-format.log` |
| package/import declarations | all 23 changed Scala files inspected; none require changes; `target/m7-s7-s8-final-imports.log` and `target/m7-s7-s8-final-imports-additional.log` |
| captured fixtures | all 209 HTTP exchanges and every artifact digest verified unchanged; `target/m7-s7-s8-final-fixtures.log` |
| whitespace and protected paths | clean; no enforcement or original fixture path changed |

The bounded-cover focused gate passed 171 cases in four suite executions, zero failures and ignores
(`target/m7-s7-s8-bounded-cover-focused2.log`). The final Own focused gate passed 22 cases in seven suite
executions, zero failures and ignores (`target/m7-s7-own-original-focused4.log`).

Early invocations exposed a mistaken `Asset.Known`/`Asset` assertion and test-fixture errors under
E-INIT, E-FQN, E-WILDCARD and E-ARG. The final code uses revision assertions, definitions for fixture
construction, imported names, exhaustive cases and named period bounds. Two existing test sites now
construct `ImportReports` explicitly after diagnostics that its companion did not take parameters.
An invocation whose model compilation preceded the added statement-note field was cancelled and rerun
on the stable source set. None of these diagnostics required a suppression or rule change.

All database fixtures used scoped `_test` names on loopback port 55473. Provider traffic was scripted;
converter fixtures used a temporary project directory with model downloads disabled. The foreground sbt
server used GraalVM Community Java 25.0.5.1 and transient headless AWT for the server test fork. Successful
loads still print the untagged clone's `fatal: No names found, cannot describe anything.` diagnostic.
No timeout, compiler, dependency, formatter or authorization setting changed. No update-oracle variable,
live provider request, paid provider, schema change, push, merge, reset, stash, other-branch change or
Metals session was used. No Scala source changed after the successful full sweep.

Both source commits contain signature headers. The final acceptance record is a separate signed
documentation commit. Paths below omit `src/main/scala/com/histmersion/` or
`src/test/scala/com/histmersion/` where the owning part is given.

| subject / commit | complete ownership |
|---|---|
| `83fe83ca3f` — `Classify bounded oversized covers as skipped acquisitions` | media-model `domain/media/covers/OpenLibrary.scala`; media-infra `domain/media/covers/CoverFiles.scala` and test `RemoteCoverSuite.scala`; media-surface `domain/media/covers/CoverReports.scala`; server tests `server/{AssetServiceContract,CoverReportsSuite}.scala`; `docs/user-guide/reference/rest-api.md`; `rewrite/migration.md` §6 |
| `b5d9bb4877` — `Restore Own import names, samples and refresh reports` | media-model `domain/media/assets/{Asset,Name}.scala`, `domain/media/imports/{CollectionImport,MediaImporter}.scala` and test `domain/media/assets/AssetSuite.scala`; media-infra `domain/media/imports/{PluginCollection,PluginRenditions}.scala` and test `PluginRenditionsSuite.scala`; media-surface `domain/media/imports/ImportReports.scala`; server `server/RegisteredMedia.scala`; server tests `server/{ImportReportsSuite,ImportsSurfaceContract,InMemoryMediaStoreSuite,PostgresMediaStoreSuite,OwnImportOracleContract,InMemoryOwnImportOracleSuite,PostgresOwnImportOracleSuite}.scala`; `docs/user-guide/reference/rest-api.md` |
| `Record Own replay and bounded cover verification` | this acceptance record |

## 72. Guarded metadata replay and fixture-edge formatting stop (2026-12-15)

The incoming clean head was `9e7cd7e6b8` on `m7-s7`; there was no WIP commit. The supplied
`dd316ca97e` prerequisite was cherry-picked with signing as `4bf07e13dd`. Two further signed steps
implement the real fixture and read the independent import settings. **S7 and S8 remain incomplete.**
No original answer, captured HTTP artifact or executable-ledger status was changed.

### Own and searched collections through the guard

`plugin-fixtures-media-trace` now contains an API-only `MediaTrace` plugin. Its guarded registration
contributes Own and searched collections. URLs come from its fixture settings; its manifest grants only
the two fixture hosts and the media registry. The server contract supplies this plugin explicitly to
`PluginHost`, rather than adding a fixture to normal ServiceLoader discovery. Production plugin discovery
and production grants are unchanged.

The Own collection makes the original batch metadata GET through the SPI. The searched collection makes
the original per-place metadata GETs. Both then use the real `RegisteredMedia` adapter, guarded calls,
grant checks and bounded rendition path. The shared `OwnImportOracleContract` runs Own preview, named-place
apply, named-event apply and refresh, plus searched preview and named-place apply, on PostgreSQL and the
memory twin. All six reports match the unchanged `imports.txt`. The contract compares the complete
effective trace text: request order, configured User-Agent, response status and body length, including
metadata requests on preview and refresh. Provider transport is scripted; this is not live HTTP traffic.

The existing Own stored projections remain checked. The searched proof adds original-byte digest,
converter thumbnail bytes and dimensions, filename, rights, target geometry/period, display role/rank/basis
and the positive checkpoint. Preview leaves assets and checks empty. Catalogue facts remain scripted
inputs; this is not production catalogue assembly, a full builtin sequence or complete SQL fingerprints.

The replay exposed and corrected two production differences. Searched licence refusals omit the provider
suffix that Own refusals retain. Converter thumbnail filenames use the safe statement key with `.jpg`,
independently of the stored provider/title filename. Both changes carry checks against original answers.

SPI generation 20 adds `Plugin.Failure.Unreadable(reason)`: an individual record's diagnostic survives
the guard without turning it into an access refusal that stops the collection. The host classifies it
as a fault and continues other records. Fetching adapters retain their existing broken-record outcome.
`ServerAnswers` renders the retained diagnostic, including master's searched fixture sentence. The new
surface record adds only the 27 signatures for this case; every older record is unchanged. The SPI and
guard suites passed, including `SpiSurfaceSuite` and `PluginCallSuite`.

### Independent import settings

`ImportConfig` uses Kindlings derivation for request pacing, timeout, retries, Retry-After, redirects,
default/max target limits, batch size, report samples and byte budget. The host reference adds the
500 ms interval, batch 50 and samples 20, with environment overrides. Tests check defaults, override
resolution and each malformed scalar path. The record does not replace the held provider-keyed policy
reader and does not make production import operations registered.

### Stop and owner action

The prerequisite's `modules/architecture/.../FixtureEdgesSuite.scala` fails the clone's formatter.
The required format check reports this exact change at its first `collect`:

```diff
-        .collect { case Vector(part, _, "test", fixture) if fixture.startsWith("plugin-fixtures-") =>
-          part -> fixture
+        .collect {
+          case Vector(part, _, "test", fixture) if fixture.startsWith("plugin-fixtures-") =>
+            part -> fixture
```

The final diagnostic is:

```text
[E-FORMAT] a tracked source is not formatted, or scalafmt cannot parse it (rewrite/enforcement.md §5.7)
```

The task says “Do not change its enforcement files” and “no further enforcement edits (stop and report if
one is needed).” The supplied suite is unchanged from `dd316ca97e`, and no enforcement path was changed
after the cherry-pick. The owner needs to supply the formatted prerequisite, or authorize this exact
formatting correction. No rule relaxation is proposed. Evidence: `target/m7-s7-trace-format.log`.

The two previously held Kindlings lines remain held, without rerunning their reproducers:
`UnsupportedOperationException: init of empty list` in `GrammarExtractor`, and
`Map key type com.histmersion.domain.media.assets.Asset.Provider.T is not String`. No handwritten
replacement, raw-key substitution, dependency pin or compiler setting changed.

The remaining S7 work includes the builtin import sequence and final rows, production policy/retry
assembly and operation registration/snapshots, and restored-copy write/latency proofs. The independent
settings reader above is not a claim that those are complete. S8's note-file/CLI/HTTP assembly,
original-body asset flow, post-ingest selection and replay/restored-copy work remain uncompleted.
They are not attributed to the two library holds; this continuation stopped in S7 at the supplied
enforcement prerequisite. No S8 source change is retained.

### Commit ownership

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.

| commit / subject | complete ownership |
|---|---|
| `4bf07e13dd` — `Let the server's tests see a media trace plugin fixture` | supplied prerequisite only: architecture `FixtureEdgesSuite.scala`; fixture placeholder; `project/enforcement/{Architecture,PartExtras}.scala`; `rewrite/design/modules.md` |
| `e06541f513` — `Replay Own and searched imports through a guarded trace fixture` | plugin-api `plugin/api/Plugin.scala`, `spi/20/plugin-api-api.txt`, `spi/README.md`; fixture `fixtures/mediatrace/MediaTrace.scala` and `META-INF/histmersion/{plugins,grants}/zq-own.conf`; util plugin host `util/plugins/FetchChain.scala`, `guard/{HostDownload,PluginCall}.scala` and test `guard/PluginCallSuite.scala`; fetchers `plugins/fetchers/{Downloads,LandingPlugin}.scala`; library-infra `domain/library/acquisition/ChainFetching.scala`; media-model `domain/media/assets/Name.scala` and test `AssetSuite.scala`; media-infra `domain/media/imports/{PluginCollection,PluginRenditions}.scala` and test `PluginRenditionsSuite.scala`; media-surface `domain/media/imports/ImportReports.scala`; server `server/ServerAnswers.scala` and tests `server/{MediaTraceFixture,OwnImportOracleContract}.scala` |
| `6e52fe691f` — `Derive import pacing, batch and report settings` | media-config `config/media/ImportConfig.scala`, test `ImportConfigSuite.scala`, `src/main/resources/reference.conf` |
| `Record guarded import replay and prerequisite format stop` | this acceptance record; plugin-api `spi/README.md` current-generation pointer |

### Verification

The root and independent architecture commands both exited 1 with:

```text
[E-FORMAT] architecture (test): a source is not formatted, or scalafmt cannot parse it; format it with scalafmt and write only syntax scalafmt reads (rewrite/enforcement.md §5.7)
(architecture / Test / compile) [E-FORMAT] architecture (test)
```

Root evidence is `target/m7-s7-trace-final-gates.log`. Since the root failure prevents later tasks in
that sbt command from starting, the required target tasks were then invoked separately from the root
aggregate, with architecture last (`target/m7-s7-trace-target-gates.log`).

| check | observed result |
|---|---|
| root `Test/compile` | all aggregate sources reached compilation; failed at the supplied architecture suite's format guard |
| six media `testOnly *` tasks, including JavaScript | 147 cases in 41 suite executions passed; zero failures and ignores |
| six catalogue `testOnly *` tasks, including JavaScript | 470 cases in 64 suite executions passed; zero failures and ignores |
| `plugin-fixtures-media-trace/testOnly *` | passed; no standalone suite in the API-only fixture part; behavioral coverage is in the two server contracts |
| corrected full `server/testOnly *` | 1,329 cases in 138 suite executions passed, including the real converter; zero failures and ignores; `target/m7-s7-trace-server-enabled.log` |
| `architecture/testOnly *` | failed at the same format guard before any architecture test ran |
| `scripts/enforcement/format-check.sh` | negative syntax canary rejected; failed on the supplied suite's layout; `target/m7-s7-trace-format.log` |
| package/import declarations | all twenty changed Scala files inspected; zero require changes; `target/m7-s7-trace-imports.log` |
| original media fixtures | five original answer hashes and all 627 artifacts across 209 HTTP exchanges verified unchanged; `target/m7-s7-trace-fixtures.log` |
| SPI and guard checks | 82 cases in twelve plugin-host suites passed, including the new surface record and failure outcome; `target/m7-s7-spi-import-config.log` |
| plugin API checks | seventeen cases in seven suites passed; `target/m7-s7-trace-focused.log` |
| final focused replay | four cases in the two store suites passed, executing the six report/trace scenarios on each store; `target/m7-s7-trace-focused2.log` |
| independent settings checks | thirteen cases in five suites passed after correcting the test's HOCON resolution setup; `target/m7-s7-import-config2.log` |

The first full server invocation passed 1,328 cases but ignored `RealConverterDbSuite`: its optional
fixture had not been enabled. That invocation is not a clean database gate. The corrected invocation
enables it with the literal Boolean `true`, uses a fresh temporary copy of this clone's `converter/app.py`
and the existing installed Python environment, and disables bytecode writes and model downloads.
It exited 0 with the real converter case passing. Together, the required media, catalogue and corrected
server runs executed **1,946 cases in 243 suite executions, zero failures and zero ignores**. The fixture
part's target succeeded without standalone tests. Architecture remains blocked before test execution;
this is not an all-green final gate.

Reported gates use GraalVM Community Java 25.0.5.1 and headless AWT. An early unqualified client launch
selected the shell's older JDK and was interrupted; it is not counted as verification. Early fixture
diagnostics for capture-checking, constant URLs and captured assertions were corrected through the
language import, fixture settings and static test assertions. The successful sbt loads retain the
tagless clone's `fatal: No names found, cannot describe anything.` diagnostic. No timeout, dependency,
compiler option or test enablement source changed.

All database fixtures used `_test` names on loopback port 55473. Provider traffic was scripted; HTTP
servers used port 0. No restored-copy rehearsal or latency claim is added by this continuation. No
Metals, update-oracle variable, live provider, paid provider, schema change, push, merge, reset, stash
or other-branch change was used. Source commits contain signature headers. Whitespace checks are clean,
and the post-prerequisite diff contains no enforcement path.

## 73. Supported builtin import replay and the note-file boundary (2026-12-15)

The continuation starts at clean `a3c2250fdf` on `m7-s7`, without a WIP commit. **S7 and S8 remain
incomplete.** The two initial owner instructions are separate signed commits:

- `ddb0bf7ad5`, `Take #554's formatted FixtureEdgesSuite`: only
  `modules/architecture/src/test/scala/com/histmersion/architecture/FixtureEdgesSuite.scala`, byte-identical
  to `562638e2f5` on `server-trace-fixture-edge`. No other enforcement file changes.
- `a8892fa985`, `Accept the source pictures MCP tools`: only `rewrite/migration.md` §6, recording the
  owner's 2026-12-15 acceptance of `media_covers` and `media_covers_job`.

### Builtin reports, requests and stored projections

`BuiltinImportOracleContract` runs one sequence on each store: preview and apply for Wikidata's place and
event, depicts, Met, Cleveland, AIC, Pleiades, Open Context and Europeana. All eighteen reports match the
unchanged `imports.txt`. The contract uses the production builtin plugins discovered through `Guarded`,
real staged registration, secret-reference resolution, `RegisteredMedia`, collection adapters, bounded
rendition reads and the owning catalogue category service. Transport and catalogue facts are fixture inputs.
This does not register imports in the production server or exercise its HTTP composition.

The complete effective traces match request order, configured User-Agent, status and response-body length,
including Commons completion, per-record completion and image/thumbnail requests. The Europeana transport
checks the supplied fixture key through the HTTP secret boundary and renders the already public fixture
literal; it never renders a credential from user configuration. Only the test configuration adds the two
fixture rendition hosts. Production manifests and discovery remain unchanged.

The new supplemental input files group the existing plugin fixtures without importing plugin implementation
classes. Their copied provenance verifies all eighteen recorded JSON input digests. The additional generated
Commons/work responses reproduce master's fixture data and byte lengths. The original five answer files,
all 209 captured exchanges and their 627 artifacts remain unchanged; both committed verification scripts pass.
No executable-ledger status was promoted by these tests.

The contract compares stored asset projections: safe names, MIME, original and thumbnail sizes/digests,
dimensions, rights, author/credit, source/original URLs, geometry, period, kind, caption and creator. It checks
display targets, roles, ranks, basis, property and item, the complete final checkpoint maps for the supported
providers, and the Commons category's name and Wikidata reference. It applies only master's UUID text
normalization; response arrays are never sorted. These are service/store projections, not complete SQL
fingerprints on restored copies.

Replay exposed and corrected these production differences:

- Retain stated open-access refusals, including false and missing fields, and the unknown-licence wording.
  Preserve the provider prefix for withheld searched records.
- Retain a missing metadata response's actual status, request URL and body through a typed HTTP diagnostic.
  Met preserves the object id. The metadata adapter opts in; default missing responses and access/rate-limit
  failures keep their existing classifications. No SPI signature changes.
- Preserve Own originals' and thumbnails' rendition dimensions; searched collections continue to measure
  their bytes. The two paths have a focused rendition regression.
- Complete and download each searched record before completing the next, while retaining Own batch
  completion. All network/converter preparation stays outside the atomic publishing transaction.
- Store a Wikidata checkpoint id for Own collections only. Searched checkpoints retain master's null id;
  the shared plugin-import contract checks this on both stores.

LoC and Smithsonian's four report/trace scenarios stay held on the previously recorded Kindlings grammar
failure. The provider-keyed policy reader also stays held:

```text
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)

Map key type com.histmersion.domain.media.assets.Asset.Provider.T is not String
```

Neither reproducer was rerun. No replacement grammar/reader, raw-key substitution, dependency pin or compiler
setting changed. The fixture's explicit policy function is test data, not a production settings reader.

### S8 stop: local source-note preparation needs a reviewed dependency

The existing server-side `NoteFiles` prepares a source note, its `md_path` body and sibling figures, and
`NoteImportService` publishes through the owning services. The generated CLI's `FileAccess.Note` currently
carries only text, mtime, name and parent. Its local preparation must resolve `md_path` before sending the
body and figures to the server. The CLI cannot import library-infra's `NoteFiles`, and has no edge to the
existing `boundary-yaml` reader.

A small local preparation draft reused `Document.note` and `Key` parsing. With root imports correctly scoped
around the CLI's shadowing `kernel` package, `sbt --client "cli/compile"` exits 1 with:

```text
import kernel.boundary.yaml.{Document, Yaml}
value yaml is not a member of com.histmersion.kernel.boundary
(cli / Compile / compileIncremental) Compilation failed
```

Evidence: `target/m7-s8-note-boundary-compile2.log`. The earlier draft's import-shadowing diagnostics were
corrected before this result. The uncompiled draft was removed; no CLI source change remains.

The owner needs a separate enforcement prerequisite for the local YAML preparation boundary, for example
the narrow `cli` to `boundary-yaml` dependency with its architecture proof, or a supplied shared preparation
seam. This continuation changes neither the architecture table nor an allow-list. The brief says “no other
enforcement edits (stop and report if one is needed)”; work stops at that boundary, without a handwritten
YAML reader or another route around the missing edge.

Remaining S7 work includes production policy/pacing/retry assembly, import operation registration and
production registry/CLI snapshots, complete SQL fingerprints and restored-copy write/latency checks.
Remaining S8 work includes the note-file seed/CLI/HTTP assembly, original-body file-route round trip,
post-ingest cover/illustration selection, complete replay fingerprints and restored-copy checks. The
independent assembly and restored-copy work is not marked complete or attributed entirely to Kindlings.

### Verification and source ownership

The focused builtin/HTTP/plugin gate passed **131 cases in eighteen suite executions**, zero failures and ignores
(`target/m7-s7-builtin-contract14.log`): the two builtin store suites, fixture digest check, collection and
plugin-import contracts, rendition regression, HTTP/guard regressions and all first-party plugin suites.
The final aggregate sweep also covers the later configured-User-Agent and category-reference assertions.
All sixteen requested tasks pass on the retained final source state
(`target/m7-s7-builtin-final-gates2.log`), with **1,971 cases in 256 suite executions, zero failures and ignores**:

| check | result |
|---|---|
| root `Test/compile` | passed |
| all six media `testOnly *` tasks, including JavaScript | 148 cases, 41 suite executions passed |
| all six catalogue `testOnly *` tasks, including JavaScript | 470 cases, 64 suite executions passed |
| `plugin-fixtures-media-trace/testOnly *` | passed; no standalone suite in the API-only fixture part |
| `architecture/testOnly *` | 21 cases, ten suite executions passed |
| `server/testOnly *`, with the real converter enabled | 1,332 cases, 141 suite executions passed; real converter case passed |
| `scripts/enforcement/format-check.sh` | negative syntax canary rejected; every tracked source formatted and parseable |
| import/package audit | 23 Scala files inspected; zero require changes |
| original answers and supporting capture integrity | both `--verify` scripts passed; no old fixture differs |

Final formatter and import evidence is in `target/m7-s7-builtin-final-format2.log` and
`target/m7-s7-builtin-final-imports.log`. No Scala source changed after the successful aggregate sweep.

The first full sweep (`target/m7-s7-builtin-final-gates.log`) caught an existing Own accounting regression:
the new searched withheld prefix also affected Own, producing `fixture (rejected): withdrawn` instead of
`withdrawn`. The implementation now limits that prefix to searched collections. The existing assertion
was preserved. The successful final sweep above reruns every required target after this correction.

An early standalone formatter invocation selected the shell's older JDK and failed with
`UnsupportedClassVersionError`; it was interrupted and rerun with the pinned JDK. An early thin-client
focused invocation ended with `sbt server disconnected`; the successful focused sweep uses the foreground
sbt server. Successful loads retain the tagless clone's `fatal: No names found, cannot describe anything.`
diagnostic. No formatter, test enablement source, dependency or compiler setting was changed.

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.
The signed source commit is `efd468c9cc`, `Replay builtin imports and preserve provider metadata` (27 files).

| owning part | complete source-commit ownership |
|---|---|
| media-model | `domain/media/imports/CollectionImport.scala` |
| media-infra | `domain/media/imports/{PluginCollection,PluginRenditions}.scala`; test `PluginRenditionsSuite.scala` |
| media-surface | `domain/media/imports/ImportReports.scala` |
| plugins-media | `plugins/media/{ArtInstituteCollection,ClevelandCollection,MediaRecord,MetCollection}.scala`; test `CollectionParsersSuite.scala` |
| server | `server/{RegisteredMedia,ServerAnswers}.scala`; tests `server/{BuiltinImportOracleContract,BuiltinMediaFixture,BuiltinMediaFixtureSuite,InMemoryBuiltinImportOracleSuite,PostgresBuiltinImportOracleSuite,PluginMediaImportContract}.scala`; resources `oracle/media/builtin-{generated.json,inputs.json,inputs.md,provenance.json}` |
| util-http-model/transport/infra | `util/http/Status.scala`, `util/http/Response.scala`, test `util/http/ResponseSuite.scala` |
| util-plugins-host | `util/plugins/guard/GrantedHttp.scala`, test `util/plugins/guard/GrantedHttpSuite.scala` |

This acceptance record is a separate documentation commit. No source comment, suppression, schema change,
oracle update, live provider, paid provider, Metals session, push, merge, reset, stash or other-branch change
was used. Database fixtures use scoped `_test` names on 127.0.0.1:55473. The required full sweep uses the
pinned GraalVM Community Java 25.0.5.1, headless AWT and the enabled real converter in a fresh temporary
project with bytecode writes and model downloads disabled. No restored-copy measurement is claimed.

## 74. Local note publication, post-ingest selection and import budgets (2026-12-15)

This continuation starts at clean `79ff902c7a` on `m7-s7`, without a WIP commit. The first signed commit,
`19b8633a23`, cherry-picks the owner's supplied `4b1f8ff56f` from PR #556 unchanged. It permits the CLI's
local YAML preparation through `boundary-yaml`; no other enforcement file changes in this continuation.
**S7 and S8 remain incomplete.** No original answer, supporting capture or executable-ledger status changes.

### S8 behavior

The generated source-import CLI now prepares a local file or directory on the caller's machine. Its generic
file projection carries a descriptor for local YAML preparation rather than a source-specific CLI command.
It reads front matter through `Document.note`, resolves `md_path` within the collection root, reads the body,
discovers sibling figures (or the citekey fallback directory), filters image extensions and sizes, and emits
figures in code-point order. Relative paths use the existing confined `Key`/`Files` boundary. The request sends
body text and base64 figure bytes, never a path for the server to open. Raw `--body` input remains available.

The HTTP source importer admits image bytes before publication, then calls the existing `NoteImportService`
and the owning source/asset services within the shared ambient transaction. A refused figure leaves the source
and assets unchanged. Figure imports require the caller's library-write and media-write grants; metadata-only
imports retain library-write admission. This proposed request/permission difference is recorded in migration
§6, not treated as an owner-accepted oracle difference. The existing local `NoteFiles` preparation has contract
coverage; no separate production seed entry point calls it yet. That assembly remains unfinished. The new
CLI import prepares local files and uses HTTP publication, without a second seed publisher.

Original-body Markdown views now emit absolute figure image URLs under the configured public prefix,
including encoded citekeys. Stored Markdown and JSON bodies retain their original text. The HTTP contract
follows the emitted URL to the figure bytes on both implementations and both database collations.

After successful conversion publication, the production ingest worker asks the owning illustration and cover
services to select pictures, in that order. Re-OCR reselects an illustration from the replacement figure set.
Existing covers are reused; absent covers use the source's ISBN/OCLC keys with Open Library. This is master's
server-side hook, without adding the CLI's Calibre-first behavior to it. Media authority is re-lent from the
original caller, not elevated. Optional picture failure is reported while conversion remains successful;
failed conversion never runs the hook. Shared asset contracts exercise reselection, cover reuse and denied
media authority against the in-memory twin and Postgres.

### S7 behavior and held assembly

Registered collections now receive live request settings for metadata and bounded renditions. Each logical
request reads current settings, each attempt observes the greater host/collection interval, and retries reuse
`MediaHttp.retry` for 429/502/503/504 with the configured attempt and Retry-After limits. Transport failures
are retained without replay. Both paths share the collection's pacing gate. The adapter exposes only a timeout
override to retries; URLs, plain/hidden headers, byte bounds and redirect host checks stay in `GrantedHttp`.
The focused transport/guard/registered-store gate passes **31 cases in five suite executions**, zero failures
or ignores (`target/m7-s7-import-transport3.log`).

Production provider-policy loading and import registration remain held by the previously recorded Kindlings
map-key reader gap. Explicit fixture settings/policy functions remain test data. No production default reader,
raw-key map, handwritten replacement or pin change was introduced. The two held errors remain:

```text
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)

Map key type com.histmersion.domain.media.assets.Asset.Provider.T is not String
```

Neither reproducer was rerun. LoC/Smithsonian's grammar-dependent lines remain held. Import operation
registration and its production registry/CLI snapshots still need the real policy reader. Complete SQL
fingerprints for original S7/S8 sequences are also unfinished; current report/trace/store projections are
not promoted to complete SQL or restored-copy equivalence.

### Restored-copy stop

The existing restore helper's read-only headroom preflight fails before a restore:

```text
ValueError: insufficient disk headroom for an isolated media restore
```

Evidence: `target/m7-s8-restored-preflight.log`. The filesystem has approximately 9 GiB available, below
the helper's existing 10 GiB reserve. No reserve was lowered, other lane's data removed, or database restored.
The prior M7 master/next scratch copies are absent. Restored source-note/ingest and import write comparison,
cross-reading, cold/warm latency and density checks remain unmeasured. They require sufficient storage and
the identified backup; the small scratch contract databases do not establish this evidence.

### Signed source steps and file ownership

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.
Every behavior change carries tests. The source steps are already signed commits, not proposed uncommitted
groups; the subjects below are the proposed review units.

| commit and subject | files owned by that step |
|---|---|
| `19b8633a23` Let the CLI read a local note's YAML through boundary-yaml | supplied prerequisite only: `project/enforcement/Architecture.scala`, architecture `YamlEdgesSuite.scala`, `rewrite/design/modules.md` |
| `5a5fe69c7e` Import local source notes with their bodies and figures | boundary-json `Base64.scala` and suite; cli-kernel `FileAccess.scala`, `FileProjection.scala`, `Invocation.scala`; cli `NotePreparation.scala`, `ProjectionFiles.scala`, `files/NotePreparationSuite.scala`; library-surface `LibraryHandlers.scala`, `WritingControllers.scala`, `notes/NotePublication.scala`, `LibraryHandlersSuite.scala`; library-wire `api/library/SourceFiles.scala`, `api/library/sources/Import.scala`; server `Composition.scala`, `ServerAnswers.scala`, tests `AssetServiceContract.scala`, `TestComposition.scala`; util-api `api/kernel/operation/Projection.scala`; CLI/REST reference docs and `rewrite/migration.md` |
| `1c9b9c104b` Make source-body image URLs absolute in Markdown views | library-surface `LibraryControllers.scala`, `LibraryHandlersSuite.scala`; media-wire `api/media/assets/FigureText.scala` and suite; server `Composition.scala`, `AssetServiceContract.scala`; REST reference |
| `be34159032` Select source pictures after successful conversion | library-infra `ingest/Worker.scala`, library-model `ingest/Ingest.scala`; server `Composition.scala`, `IngestPictures.scala`, `AssetServiceContract.scala`; REST reference |
| `398fccdfea` Apply live request budgets to registered media imports | media-infra `imports/ImportTransport.scala` and suite; server `RegisteredMedia.scala`, tests `BuiltinMediaFixture.scala`, `MediaTraceFixture.scala`, `MediaTrafficFixture.scala`, `RegisteredMediaContract.scala`; util-plugins-host `guard/GrantedHttp.scala` and suite; REST reference |

This record is a separate documentation commit. No push, merge, other-branch edit, stash, suppression,
Metals session or source comment was used. Tests use only scoped `_test` databases on 127.0.0.1:55473.

### Final verification

All **23 requested sbt tasks pass** on source commit `398fccdfea`: **2,744 cases in 369 suite executions**,
zero failures or ignores (`target/m7-s7-s8-final-gates.log`). Every test target uses `testOnly *`, including
JavaScript and the real converter; no Scala source changes after this successful sweep.

| check | result |
|---|---|
| root `Test/compile` | passed |
| media-model/infra/wire/wire-js/surface/config | 157 cases in 44 suite executions passed |
| catalogue-model/infra/wire/wire-js/surface/config | 470 cases in 64 suite executions passed |
| library-model/infra/wire/wire-js/surface/config | 662 cases in 97 suite executions passed |
| cli | 90 cases in thirteen suite executions passed |
| plugin-fixtures-media-trace | task passed; API-only fixture has no standalone suite |
| architecture | 21 cases in ten suite executions passed |
| server | 1,344 cases in 141 suite executions passed; real converter passed |
| `scripts/enforcement/format-check.sh` | negative syntax canary rejected; all tracked sources formatted and parseable, with new files staged |
| package/import audit | 36 Scala files inspected; zero require changes |
| original answers | all five byte-identical to pinned master |
| supporting fixture integrity | all 209 exchanges and every artifact digest verified |

The focused local-note/projection/asset gate passed 357 cases in eight suite executions
(`target/m7-s8-notes-focused.log`); the body-URL gate passed 354 in six
(`target/m7-s8-body-urls.log`); the post-ingest gate passed eight in four
(`target/m7-s8-post-ingest.log`). All have zero failures and ignores. The final sweep includes the later
single-file/raw-body CLI assertions and both post-ingest cases on all four asset-contract executions.
Boundary-json's Base64 round-trip and library-surface's conditional permissions also passed focused checks.

Formatter/import evidence: `target/m7-s7-s8-final-format.log`, `target/m7-s7-s8-final-imports.log`.
Fixture/answer evidence: `target/m7-s7-s8-final-fixtures.log`, `target/m7-s7-s8-final-answers.log`.
No snapshot or contract was re-recorded. Earlier interactive sbt attempts were canceled after terminal
prompt spinning; they are not counted as verification. The foreground server's successful loads retain the
tagless clone diagnostic `fatal: No names found, cannot describe anything.` The final run uses the pinned
GraalVM Community Java 25.0.5.1, headless AWT and a fresh temporary converter project, with Python bytecode
writes and model downloads disabled. No restored-copy measurement is claimed.

The owner's supplied YAML decision is applied. No further enforcement change is requested. Remaining
prerequisites are a Kindlings release for the two held lines and sufficient isolated-restore storage.
The new source-import request/conditional media permission proposal remains for owner review in migration
§6. Separate seed assembly, complete SQL fingerprints, production import registration/snapshots and
restored-copy/latency work remain unfinished; passing small contract fixtures does not close those tasks.

## 75. Seed assembly, complete import rows and restored S7/S8 proofs (2026-12-15)

This continuation starts at clean `005162d8ef` on `m7-s7`, without a WIP commit. The owner's 2026-12-15
local-note/figure decision is accepted in migration §6 in its own signed commit, `1e3e83c00a`.
**S7 and S8 remain incomplete:** production provider-policy loading and import registration still need
Kindlings; full source-note SQL write equivalence still needs the M9 attribution decision below.

### Completed implementation and SQL proofs

`Composition.noteSeed(files)` now assembles a mounted-files batch through `NoteFiles` and the existing
atomic `NoteImportService`. It preserves per-note refusals, continues with later notes, lists direct
Markdown children in code-point order and resolves edges through the source owner after the batch.
The contract exercises malformed notes, supplementary Unicode, refused-figure rollback and the body/figure
round trip on both implementations and both database collations. Its four executions pass 344 cases.

The Own, searched and supported builtin replay contracts now also compare actual SQL rows with every
column in the unchanged master's asset, display-link and checkpoint answers. They check the empty semantic
link table and recompute original-byte hashes. Generated identities, instance labels and timestamps retain
the existing oracle projections; creator fields and nested agent fields are compared. HTTP response arrays
are not reordered. The same service contracts still run on the in-memory twin. This covers the six
Own/searched sequences and eighteen builtin preview/apply sequences; LoC and Smithsonian remain held.

These comparisons exposed recursive null removal inside stored automated agents. The shared creator-column
boundary now omits absent outer fields while retaining the complete nested `agent` shape, as master stores it.
New source insertion now uses that same boundary. A direct SQL source-insertion regression passes under both
collations. The creator-column and replay gate passes eleven cases in six suite executions
(`target/m7-s7-sql-rows4.log`); the source-insertion regression passes two cases
(`target/m7-s8-restored-ingest.log`). No stored data, schema, answer or codec derivation was rewritten.

### Restored source, isolation and disk reserve

The headroom stop in §74 is cleared. The guarded restore starts with 60,505,792,512 bytes free against the
unchanged 10,737,418,240-byte reserve. The December 13 archive recorded earlier is no longer available.
This run uses the available `histmersion-20261215T025420Z.dump`, 8,573,094,197 bytes, SHA-256
`906a4631a4965f17c480032deaf1cfe1c3dff257a337bba38229b06dec5a895e`.

The restore to `histmersion_m7_s7_master_test` takes 932.173 seconds, with zero diagnostic bytes and a
19,055,564,479-byte logical database. Free space afterward is 40,579,006,464 bytes. Its independent native
`CLONE FILE_COPY` to `histmersion_m7_s7_next_test` takes 0.429 seconds. The complete four-table media
fingerprints agree before either application writes (`target/m7-s7-resumed-baselines.json`). The live
fingerprint canary also passes primary-key ordering, same-length byte changes and NULL/empty distinction.

The restored density is 26,349 assets: 23,023 source figures and 3,326 provider pictures; 4,841 display links,
zero semantic links, 60,800 checks and 1,406 sources. Original bytes total 6,078,153,574; thumbnail bytes total
172,588,613. The library has 139,847 chunks and 2,436 identifiers. Only aggregates, hashes and synthetic probe
diagnostics are retained.

After the early probes, space approached the reserve. The owned master copy was dropped and recreated from
the quiescent next scratch copy, retaining the reserve and restoring more than 27 GB of headroom. The media
rows still match the initial restored fingerprint. Cleanup's deletion triggers created synthetic tombstones;
those owned cleanup rows were removed before the next proof. The actual publication proof continues to
compare all pre-existing tombstones. Its compact materialized row hashes run with a 64 MiB SQL temporary-file
limit; an earlier unmaterialized query hit that limit before publication. No reserve or rule was lowered.
Both owned scratch databases were removed after the completed proofs; more than 55 GB was then free.

### Actual local CLI, body/file reads and post-ingest

`scripts/dev/media-restored-notes.py` runs the compiled generated CLI against the isolated next server,
using sbt's compiled classpath and an empty temporary configuration directory. Both
`import <file> --force` and `import <directory> --force` exit 0. They read a temporary note, its relative
`md_path` body and sibling PNG; the temporary files are removed before the HTTP round-trip assertions.
The original master protocol publishes the corresponding source and figure on the other copy.

The body URLs return the original PNG bytes on both copies. Source, chunk, asset and display-link rows are
compared in full apart from the stated generated identity/instance/time projections. A refused next import
preserves the complete probe source, figures and map effects. Hashes of all pre-existing assets, semantic
links, display links, checks, sources, chunks, identifiers and tombstones remain unchanged. Illustration
selection also runs on both copies. Evidence: `target/m7-s8-restored-cli-notes2.json`.

The comparison deliberately exits **1** because these four differences remain:

```text
$.assets[0].creator.kind
$.assets[0].creator.surface
$.source.creator.kind
$.source.creator.surface
```

Next records `manual` with an unrecorded surface; master REST records `unattributed` with surface `rest`.
Migration §6 records this separate open M9 decision. The owner-accepted note/figure protocol does not close
attribution. No creator field is removed by the comparison. An earlier `added_date` difference was a harness
clock mismatch: the library fixture now receives the same fixed clock as media and master. The new source
column boundary also closes the earlier absent-versus-null outer creator differences.

`mediaRestoredIngest` reuses the same direct case functions as `AssetServiceContract` on the two restored
stores. Both cases pass: successful ingest selects the illustration before its cover, re-OCR reselects an
illustration and reuses the cover, and denied media authority keeps conversion successful with its optional
failure note. Converter and cover answers are the existing controlled contract fixtures; this is a restored
persistence/worker proof, not a live-provider run. Evidence: `target/m7-s8-restored-ingest.log`.

### Interactive read measurements

Three completed fresh next JVMs pass all read comparisons and the 100 ms budget, with twenty warm samples
per case. The first run covers the original 105 cases; the later runs add the imported body's Markdown and
original-file route. The synthetic figure is sampled through its source/name routes, while the existing-row
UID samples retain their shared restored identities. Arrays are compared in their returned order.

| evidence under `target/` | cases | cold maximum | largest per-case warm p50 | largest per-case warm p95 | warm maximum |
|---|---:|---:|---:|---:|---:|
| `m7-s7-resumed-reads1.json` | 105 | 74.104 ms | 15.555 ms | 15.853 ms | 15.877 ms |
| `m7-s7-resumed-reads3.json` | 107 | 53.251 ms | 15.602 ms | 16.259 ms | 16.315 ms |
| `m7-s8-final-reads.json` | 107 | 90.492 ms | 15.968 ms | 17.034 ms | 18.345 ms |

The distinct next JVM pids are 22141, 37172 and 86263. Cold means the first request per case after HTTP and
database-session readiness; operating-system caches were not evicted. The artifacts include SQL/service
counts, response sizes, phase timings and machine load. This proves these reads at restored density;
production import acknowledgement/progress endpoints still await the held production assembly.

An intermediate measurement that sampled the independently generated probe UIDs was replaced with explicit
source/name probes. Another run was interrupted by an early owned-server shutdown and is discarded. Master's
fifteen-minute and the multi-run launcher's twenty-minute lifetime guards also stopped owned processes;
master was restarted for the final successful comparison. The final comparison process exited 0 before its
launcher timeout. These lifecycle stops are not counted as successful measurements or test cases.

### Signed steps and file ownership

Paths below omit `src/main/scala/com/histmersion/` or `src/test/scala/com/histmersion/` where the part is given.
All six implementation/decision steps are signed commits on `m7-s7`.

| commit and subject | files owned by that step |
|---|---|
| `1e3e83c00a` Accept local note imports with atomic figure publication | `rewrite/migration.md`: owner decision only |
| `17ba3b21df` Assemble source-note seeds through the atomic publisher | server `server/{Composition,NoteSeed}.scala`; test `AssetServiceContract.scala` |
| `50e6626aca` Preserve nested agent fields in stored creator documents | util-database-infra `util/database/stored/StoredCreator.scala`; test `StoredCreatorColumnSuite.scala` |
| `1538aaf9c7` Compare every stored column in supported media import replays | server tests `server/{ImportRows,PostgresBuiltinImportOracleSuite,PostgresOwnImportOracleSuite,PostgresMediaStoreSuite}.scala` |
| `efb6b79589` Store compact creator documents when inserting sources | library-infra `domain/library/sources/PostgresSourceRepository.scala`; server test `PostgresAssetServiceSuite.scala` |
| `591ffd5b13` Replay local note imports and ingest on restored copies | server tests `server/{AssetServiceContract,IngestProof,LibraryOracleServer,MediaOracleServer,MediaRestoredIngest}.scala`; `scripts/dev/media-restored-{notes,read}.py`, `scripts/dev/tests/test_media_restored_notes.py`; open attribution row in `rewrite/migration.md` |

The two Kindlings holds are unchanged and were not rerun:

```text
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)

Map key type com.histmersion.domain.media.assets.Asset.Provider.T is not String
```

Production policy loading, import registration and production registry/CLI snapshots remain held by the
map-key reader; LoC/Smithsonian's grammar-dependent replay rows remain held by `GrammarExtractor`.
Complete production import write/latency equivalence still requires those lines. S8's complete source-note
row equivalence requires the explicit M9 creator decision. Restored storage is no longer a blocker.
No enforcement file, dependency pin, original answer or supporting capture changed.

### Final verification

All **24 sbt tasks pass** on signed source commit `591ffd5b13`: **2,843 cases in 386 suite executions**,
zero failures and ignores (`target/m7-s7-s8-resumed-final-gates.log`). This includes the 23 requested tasks
(2,754 cases in 369 suite executions) and the additional full database-infra sweep. Every test task uses
`testOnly *`; no Scala source changes after this successful sweep.

| check | result |
|---|---|
| root `Test/compile` | passed |
| media-model/infra/wire/wire-js/surface/config | 157 cases in 44 suite executions passed |
| catalogue-model/infra/wire/wire-js/surface/config | 470 cases in 64 suite executions passed |
| library-model/infra/wire/wire-js/surface/config | 662 cases in 97 suite executions passed |
| cli | 90 cases in thirteen suite executions passed |
| plugin-fixtures-media-trace | task passed; API-only fixture has no standalone suite |
| architecture | 21 cases in ten suite executions passed |
| server | 1,354 cases in 141 suite executions passed; real converter passed |
| util-database-infra | 89 cases in seventeen suite executions passed |
| format check | negative syntax canary rejected; all tracked sources formatted and parseable |
| package/import audit | fifteen Scala files inspected; zero require changes |
| restore-tool tests | 32 passed |
| original answers and supporting capture integrity | all five byte-identical answers and all 209 exchanges/artifact digests verified |

Final evidence is under `target/m7-s7-s8-resumed-final-{gates,format,imports,tools,answers,fixtures}.log`.
New Scala files were staged for the format check. Builds use pinned GraalVM Community Java 25.0.5.1,
headless AWT and a fresh converter project with bytecode writes and model downloads disabled. The converter
scratch files remain in `target/m7-s7-s8-final-converter.MvBcmS/`: `app.py`, the `.venv` symlink and
`:memory:.ses`. Automatic approval rejected the combined command, explicit-path cleanup and an escalated
cleanup request with `approval request failed`. Setup and the complete gate ran successfully as separate
commands; no alternate deletion tool was used to bypass that refusal.

The restored runner's initial `Await` draft was rejected by E-THREAD. The finished runner calls shared direct
case functions and needs no concurrency adapter or enforcement exception. Successful build loads retain the
tagless clone's `fatal: No names found, cannot describe anything.` diagnostic. No test or snapshot was
re-recorded, no Metals session was used, and no push, merge, other-branch edit, reset or stash was performed.
This acceptance record is a separate documentation commit.

## S7/S8 rebase onto the landed M8 base (2026-12-15)

Rebased `m7-s7` from `451b25a4db` onto `next-base` at `8bc9a95d03`. The nine
patch-equivalent S6 commits, the two shared-transaction cherry-picks from #543,
the two fixture-edge commits from #554, the boundary-YAML commit from #556 and
the now-empty transaction import-formatting commit are absent from the replayed
range. The 89 retained commits contain GPG signatures. The enforcement directories,
compiler plugin, canaries and `.github` have no difference from `next-base`.

Conflict resolutions retain M8's admitted REST handlers, backup and maintenance
workers, exchange settings, alias clocks and maintenance admission. M7's figure
publication, picture jobs and source import behavior compose with them. M8's
`Projection.Job` and `JobProjection` still poll submitted jobs; M7's preview/apply
descriptor and interpreter are named `Projection.Action` and `ActionProjection`.
Renamed fields and action controls are excluded from generic switch insertion so
the wire request contains `dryRun` and `openLibrary` rather than duplicated CLI
spellings. The three media settings form one nested tuple in the server's live
settings assembly.

Signed follow-up `770e59ab36`, **Adapt M7 composition to the landed M8 APIs**, owns
these exact-site corrections:

| part | files |
|---|---|
| cli-kernel | `Fields.scala` |
| library-infra | `ingest/Worker.scala` |
| library-wire | `SourceFiles.scala` |
| server main | `Composition.scala`, `histmersionServer.scala` |
| server tests | `MediaOracleServer.scala`, `MediaRegistriesSuite.scala`, `TestComposition.scala` |

All final checks pass on these sources with pinned GraalVM Community Java
25.0.5.1, headless AWT and scratch databases on loopback port 55473:

| check | result |
|---|---|
| root `Test/compile` | passed, including a final run after the CLI correction |
| `testOnly *` for all media, catalogue and library parts, including JS wire parts | passed |
| `testOnly *` for cli-kernel and cli | passed |
| `testOnly *` for plugin-fixtures-media-trace | passed; no standalone suite |
| `testOnly *` for every util-data part, including verified and JS wire | passed |
| architecture | 22 cases in eleven suites passed |
| server | 1,438 cases in 161 suites passed, zero ignores; real converter included |
| format check with corrections staged | negative syntax canary rejected; all tracked sources formatted |
| package/import audit | twelve files inspected; zero require changes |
| whitespace and enforcement diffs | clean |

Logs are `target/m7-rebase-{compile,tests,tests-continuation,tests-final,format,imports}.log`.
The initial CLI run rejected duplicated `dry-run` and `apply` JSON fields; the
shared projection correction above fixes those cases, and both CLI suites pass.
The initial util-data-infra run could not launch `pg_dump`; the successful rerun
uses the installed Postgres tools on `PATH`. Initial compile diagnostics about
explicit projection fields, the worker argument, fixture clock, descriptor name,
settings tuple and formatting were resolved before the successful final checks.

The converter used a fresh scratch project with an existing virtual environment,
offline model access and bytecode writes disabled. Its copied application,
virtual-environment symlink and generated session file were deleted after the
successful run, and its empty directory was removed. No answers, captures, pins
or enforcement files changed. No Metals session, push, stash or other branch
mutation was used.

Cryptographic verification of the signatures could not read the GPG trust database:
`gpg: Fatal: can't open` the trust database, `Operation not permitted`. The
escalation failed with `approval request failed`; signature headers were checked
for the complete rebased range instead. An initial formatter launched under the
shell's older JDK stalled with `UnsupportedClassVersionError` (class version 67,
runtime supports up to 66). Stopping only that owned formatter and its shell was
refused with `operation not permitted`, and escalation failed with `approval request failed`.
The pinned-JDK formatter completed successfully; the stalled processes were not
stopped through another mechanism. These are tooling limitations, not accepted
design exceptions. The existing Kindlings and M9 attribution holds above remain
unchanged. S9 and S10 are not claimed by this rebase evidence.

## S9 implementation and local evidence (2026-12-15)

The implementation is on `m7-s9`, branched from the validated `m7-s7` at
`28c5b6845b`. S9 is not accepted yet: the current restored-data proof and its
100 ms gate fails on two first requests and on the concurrent stress workload
below. Restored card/tile answers now match. S10's contribution and M8 handoff
remain undone.

Media supplies card selection and the media map layer through owning services.
Catalogue supplies aliases, exact Wikidata references and same-name point or
MultiPoint equivalents at the configured same-site distance. PostgreSQL and the
memory twin share card selection contracts, including nonempty equivalent-place
cards, role preference, own-place preference, rank, UID, thumbnail dimensions,
source thumbnail fallback and ambient transaction rollback. Display writes that
change nothing preserve the map generation in both implementations.

Mixed source/place/event display records are assembled in `server.views` through
an operations presentation port. The catalogue's card picture wire contract is
imported directly by consumers; no cross-package re-export is introduced. Source
JSON keeps the original Markdown, while the full source page projects its figure
URLs through the asset routes. Existing illustration and picture referable
contributions remain registered.

The database map layer reads lightweight, totally ordered candidates, clusters
them before reading full metadata, and loads metadata only for selected singleton
keys. The memory layer shares the cell algorithm and observes its owner's media
generation. Both implementations retain the media path, inclusive time filters,
kind/provider/licence filters, finite date midpoints and conditional tags. The
tile envelope includes polar points before Mercator projection clamps them.

`media.card-pictures` makes master's fixed four-picture budget configurable with
the same default, a `HISTMERSION_MEDIA_CARD_PICTURES` override and `1..1000`
bounds. It and the existing same-site distance rebuild one live card policy.
The setting is present in media's own defaults and the complete server defaults;
its proposed migration difference and user reference are recorded together.

### Files for the S9 implementation commit

The proposed subject is **Add card pictures and the media map layer**. All files
in the following groups belong to that single S9 implementation step. Paths in
the file column are relative to the indicated part's Scala source package unless
the resource or document path is written explicitly.

| part | files |
|---|---|
| catalogue-model | `maptiles/{MapLayer,MapTileService,TileCell,TileCoord,TileFeatures}.scala`; `places/PictureEquivalentsService.scala` |
| catalogue-infra main | `places/PostgresPictureEquivalents.scala` |
| catalogue-infra tests | `places/{PictureEquivalentsContract,InMemoryPictureEquivalentsSuite,PostgresPictureEquivalentsSuite}.scala` |
| catalogue-surface | `events/EventsHandlers.scala`; `places/PlacesHandlers.scala` |
| catalogue-wire | `events/Event.scala`; `pictures/CardPicture.scala`; `places/Place.scala` |
| library-model | `sources/Source.scala` |
| library-surface | `LibraryControllers.scala`; `LibraryHandlers.scala`; `WritingControllers.scala`; `page/SourcePages.scala` |
| library-wire | `sources/Source.scala` |
| media-model | `MediaState.scala`; `assets/{Asset,CardPicture,CardService,DisplayedPicture,MediaMapLayer}.scala` |
| media-infra | `assets/{CardRepo,MapRepo,MediaRepo,PictureFilter}.scala`; `assets/stored/PictureRow.scala` |
| media-surface | `assets/{PictureControllers,PictureMapProjection}.scala` |
| media-wire | `pictures/Picture.scala` |
| media-config | `CardConfig.scala`; test `CardConfigSuite.scala`; `modules/media/config/src/main/resources/reference.conf` |
| operations | `registry/Presentation.scala` |
| server main | `Composition.scala`; `MapTilesComponents.scala`; `histmersionServer.scala`; `views/PictureViews.scala` |
| server tests | `{BuiltinImportOracleContract,CapturedTileOrder,CapturedTileOrderSuite,CardReloadingSuite,CardServiceContract,CatalogueOracle,CatalogueOracleSuite,InMemoryCardServiceSuite,MediaCardReplaySuite,MediaOracle,MediaOracleReadSuite,MediaOracleServer,PostgresCardServiceSuite,TestComposition}.scala`; `{LibraryImportReplaySuite,LibraryLintReplaySuite,LibraryOracleReplay,LibraryReferrersReplay,LibraryWrittenReplay,OpenApiContractSuite}.scala` |
| settings | `modules/util/settings/config/src/main/resources/reference.conf`; test `SettingsContractSuite.scala` |
| documentation | `docs/user-guide/reference/configuration.md`; `rewrite/migration.md`; this acceptance record |

The signed prerequisite `3d56e50977`, **Add a scoped refactor for card picture
wire names**, owns `tools/refactor/RenameCardPictureWire.scala` and its five
before/after fixture pairs under `tools/refactor/card-picture-wire-fixture/`
(`owner`, `consumer`, `aliased`, `role`, `unrelated`). All five fixtures and
idempotence pass. Architecture rejected calling the card projection `Picture`
because the full media wire item already owns that name. The tool changes the
card concept to `CardPicture` in the eight declaring/importing sources, retaining
the existing media item and aliases. Its implementation changes follow in the
S9 commit, separately from the tool.

The committed package/import tool performed only declaration normalization where
needed. Other semantic edits were made at their exact sites. No enforcement code,
compiler plugin, canary, dependency pin, original answer or capture changed.

### Local validation

Root `Test/compile` passes before and after the final server sweep. The focused run passes all
97 original media HTTP reads, including 48 tile requests with captured ETags;
the six differing multi-picture tiles satisfy the existing owner-approved
feature-order rule with every decoded field and geometry retained. The ordering
comparator's media-identity canary passes. Six original card/page cases pass,
including the nonempty source cover projection and actual full-page figure URLs.
The complete touched-part sweep passes media, catalogue and library parts,
including their JS/verified parts, operations and util-settings-config. Architecture
passes 22 cases in 11 suites. The final server sweep passes 1,518 cases in 166
suites, zero failures or ignores, including the real converter. The full format
check passes its negative canary and every tracked source; the final package/import
audit inspects 69 Scala sources and reports zero changes. The touched-part sweep
is in `target/m7-s9-gates.log`; final follow-up validation is in
`m7-s9-{final-gates,final-formatted,imports-complete}.log` under `target/`.

Source replay now compares the original illustration field rather than dropping
it: the main library replay has 145 exact rows. The remaining M9 identity and
attribution projections retain their existing scope. The three OpenAPI card schema
differences replace the old empty placeholder with the actual role enum reference,
UUID format and card type name; the precise proposal is in migration §6. No
original answer, snapshot or capture was re-recorded.

The catalogue replay now includes its 91 media tile lines. Its synthetic
generation reset needs the original media marker of one as well as the existing
place/corpus/event markers; zero produced `554e93af7fb9020357047c0e` instead of
the captured `e785d6d4be16a124965b3136`. The marker is restored in the fixture,
without changing the original answer or the production tag algorithm.

An initial run without the required headless image environment ended with
`Forked test process exited with code 134`. The headless rerun completes all
97 media reads. Initial fixture mistakes selected the source's pre-creation
checkpoint and omitted page endpoints; both are corrected. A repeated-display
test initially assumed every upsert advanced the generation; the actual database
contract establishes that an identical update preserves it, and the twin follows
that behavior. Compiler refusals concerning imports, type re-exports, named
arguments, type tests, interpolation and capture declarations were resolved
without suppressions or enforcement changes.

### Restored S9 proof and remaining acceptance hold

The earlier restored `histmersion_m7_*_test` copies were removed after S8.
The recorded `histmersion-20261215T025420Z.dump` was found in the application's
backup directory after the repository and indexed searches missed it. Its SHA-256
is `906a4631a4965f17c480032deaf1cfe1c3dff257a337bba38229b06dec5a895e`, matching
S8. A fresh restore to `histmersion_m7_s9_master_test` on port 55473 completed
in 907.573 seconds, with a logical size of 19,055,556,287 bytes and the unchanged
10 GiB reserve. A quiescent `CLONE FILE_COPY` created the next copy. Initial
vacuuming caused copy-on-write growth; both servers were stopped, the next copy
dropped, and master vacuumed with `FREEZE, ANALYZE` before cloning again. All
four media-table fingerprints match after that maintenance.

| restored state | count or bytes |
|---|---:|
| assets | 26,349: 23,023 source figures and 3,326 provider pictures |
| original / thumbnail bytes | 6,078,153,574 / 172,588,613 |
| display links / semantic links / checks | 4,841 / 0 / 60,800 |
| sources / events | 1,406 / 4,247 |
| places / names / links / aliases | 1,818,744 / 17,841,486 / 2,647,893 / 23 |

The comparison uses pinned master `4bbd94b987` and the S9 code from `5539798e0c`
with the follow-up files below. The media and view sources were also checked
against `origin/master` at `411ba5c21f`; those relevant sources have no difference.
The SHA-256 of `git diff --binary m7-s7 -- modules scripts tools` for the tested
code is `f447fc4520d7effc9f69ea44d95c48a27bf946549bf4443ce6a8f32bfdbd43ed`.
The runtime is the pinned GraalVM CE 25.6.5.1, Java 25.0.5.1, on Darwin arm64
with 14 logical CPUs. Operating-system caches were not evicted. Load averages
are retained in the artifact.

The first 103-case comparison found five default place reads with extra pictures.
Master includes place pictures only with `counts=true`. The presentation now
keeps uncounted responses empty and the probe explicitly samples populated
hovers. Event PUT and PATCH also use the presentation's write transaction,
matching master's event-card responses. A route regression checks both writes.

The final **88 cases all match**: five ordinary place reads, five populated
place hovers, five events, five source illustrations and 68 media tiles across
data-derived dense points, zooms and filters. All 68 conditional requests match.
Thirty-three raw tile differences satisfy the existing owner-approved decoded
field, dictionary, multiplicity, geometry and item/grid ordering rules. No answer
or capture was re-recorded.

The comparison exits **1** because `within_100ms` is false:

| measurement | result |
|---|---:|
| first ordinary place read | 114.447 ms; 13 SQL calls, 55.952 ms in SQL |
| first populated hover | 140.850 ms; 18 SQL calls, 103.636 ms in SQL |
| largest per-case warm p50 / p95 / max, 20 samples each | 23.153 / 28.009 / 37.186 ms |

A separate equivalent-place query plan measured 23.463 ms planning and 1.645 ms
execution, without a JIT section. That diagnostic does not establish the cause
of every first-request miss. Further per-query and application profiling is
needed; the cold budget is not accepted on warm measurements.

The original nine figure upload/patch requests also match master. Each copy gains
three probe figures; all preexisting assets and unrelated owned tables remain
unchanged. The comparison normalizes only generated probe UID, origin and update
time, and permits the selected source's touch time. Refusals preserve state;
ordered map effects agree. The final normalized asset digest is
`54d2e7cb91c2a86e67674757c839bb05998aeb5dbb8d946fa54aeb7c4f69846a` on both copies.
Both tiles invalidate and six distinct next media tags are observed.

The concurrent reader runs throughout the write replay **and its full row/byte
hash audits**. All 39,668 reads return 200 without read errors. This stress probe
also exits **1** because the maximum exceeds 100 ms:

| read | samples | p50 | p95 | max |
|---|---:|---:|---:|---:|
| world media tile | 19,834 | 0.893 ms | 1.895 ms | 216.310 ms |
| populated place hover | 19,834 | 19.171 ms | 30.739 ms | 807.626 ms |

This is not a completed production-provider import or licence/thumbnail-update
latency proof. Production import assembly still waits on Kindlings. Rights,
thumbnail dimensions, polar/open-date figure updates, deletion and no-op display
generation behavior pass the shared 22-case database/memory contract.

Evidence is under `target/m7-s9-{restore-master,clone-frozen-next,master-freeze}.log`,
`m7-s9-{backup.sha256,density.json,frozen-fingerprints.json,restored-final.json,concurrent-writes.json,equivalence-plan.json}`
and the server launch artifacts. Final gates are `m7-s9-final-gates.log`
(root compile; catalogue-surface 69 cases; architecture 22 cases; server 1,518
cases), `m7-s9-hover-gates.log` (media-model 70 cases),
`m7-s9-final-formatted.log` and `m7-s9-imports-complete.log`. All test suites
have zero failures or ignores on their final runs. The real converter passes.
One earlier converter run failed with `set HISTMERSION_TEST_CONVERTER_DIR to the
converter project` because the thin client retained a cleaned scratch path;
the fresh server-mode reruns use the correct environment. The proof tool's
36 tests pass in `m7-s9-proof-tools-complete.log`.

Both comparison servers exit 0. Both owned restored databases and both owned
converter scratch directories are removed; the final database-name query
returns zero. Approximately 54 GiB is free. The earlier pinned master worktree
and its preexisting capture patch are retained.

The signed S9 follow-up subject is **Match card response boundaries and measure
restored media**. Its files are:

| part | files |
|---|---|
| catalogue-surface | `events/EventsHandlers.scala` |
| server main | `views/PictureViews.scala` |
| server tests | `CardServiceContract.scala`; `PictureViewsSuite.scala` |
| proof tooling | `scripts/dev/media-restored-cards.py`; `scripts/dev/tests/test_media_restored_cards.py` |
| evidence | this acceptance record |

S9 remains held on cold and concurrent latency and the remaining production
mutation coverage. S10's exchange contribution and M8 handoff remain undone.
The two Kindlings release holds and M9 attribution hold recorded earlier remain
unchanged.

## S10 pure preparation and enforcement prerequisite (2026-12-15)

The signed preparation subject is **Plan source figure and semantic link folds**.
It owns exactly these files, plus this evidence section:

| part | files |
|---|---|
| media-model assets | `assets/AssetPlan.scala`; test `assets/AssetPlanSuite.scala` |
| media-model links | `links/AssetLinkPlan.scala`; test `links/AssetLinkPlanSuite.scala` |

The pure asset plan matches equal hashes one to one when sources fold, preserves
known/local identities, reserves names in code-point order and emits safe rename
decisions. Source-body rename decisions are emitted only when the incoming body
is retained. Semantic links deduplicate after asset and referable-target identity
folds, with deterministic local UID preference. These are preparation for the
owner adapter, not an implemented exchange contribution or apply engine.
The focused plan run passes 12 cases in two suites; the complete media-model run
passes 70 cases in 15 suites. Root compilation, architecture and the final full
server run also pass with these sources, as recorded above.

S10 stops at its required EWKB dependency under this task's explicit instruction:
**"no enforcement edits (stop and report if one is needed)"**. The media bundle
must preserve EWKB geometry on both twins, including points created in memory.
Passing through stored database bytes alone cannot supply that memory behavior.
The shared codec already lives in `boundary-geometry`, but
`project/enforcement/Architecture.scala` declares
`geometryWriters = Seq("catalogue")`; only those infra parts receive the edge.
`rewrite/enforcement.md` §5.1 explicitly says the geometry boundary
**"is used by `catalogue-infra` only"**. The contribution implementation stopped
at dependency review before adding an import outside that graph.

The concrete owner proposal is a separate enforcement prerequisite,
**Grant media the shared EWKB boundary**: review adding `media` alongside
`catalogue` in the geometry-writer edge, retaining the shared codec and all other
rules and canaries. It must follow the integrity process; no exception or change
to that enforcement was made here. After that prerequisite, the implementation
subject is **Contribute media figures and semantic links to exchange**.

Remaining S10 work is the owned metadata/read-write and streaming-blob ports,
the asset/link carried codecs and contribution binding through util-data, scope
and since selection, source/target identities through owning services,
metadata-only updates and tombstones, the media-licence check and its test-side
runner, generated-checkpoint projections and database/memory contracts, mirror
byte/name access, registry/data-tree/storage/job-kind evidence and the M8 handoff
ledger. Full exchange execution remains M8's. M8 S5d still waits on this handoff.
Neither Kindlings hold was worked around or repinned. No enforcement, compiler
plugin, canary, workflow, original answer or snapshot changed.

## S10 contribution and S5d handoff (2026-12-15)

The approved geometry prerequisite `3d21bd1b99` is cherry-picked as
`74664015b8`, before the implementation. Its only conflict was adjacent console
documentation from a later base: this branch's console entry is retained. The
media geometry edge, its architecture test and its documentation are the
approved change. There is no further enforcement change.

**Contribute media figures and semantic links to exchange** supplies the
media-owned `MediaExchange` metadata/byte port and its database and memory
implementations, `AssetsCarried`, `AssetLinksCarried`, their stored line types,
the shared EWKB adapter, `AssetMergeRules`, `AssetLinkMergeRules` and the real
production `BundleWiring.media` binding. The pre-existing pure `AssetPlan` and
`AssetLinkPlan` now have owner-created records exercising their decisions on
both twins. Source and referable-target identities in production go through
owning services in the ambient shared transaction; media SQL reads only media's
tables. Places remain labelled targets, matching master.

Only source figures and semantic links are carried. Provider assets, Calibre and
Open Library covers, thumbnails, display `media_links` and `media_checks` are
excluded. Metadata pages use a total UID order and strict updated-time cutoffs.
Blobs are read separately in bounded chunks; metadata enumeration does not read
image bytes from Postgres. A missing blob remains absent and a changed byte
length refuses the snapshot. In-memory points and stored shapes use the shared
EWKB codec. Caption-only patches retain the original blob digest and bytes.
The new cutoff regression requires a same-clock memory patch to advance its
update time, matching the database's monotonic update behavior.

`LicenceCheck` supplies media's existing `media-licence` registration with its
owner implementation and memory twin. Its contract includes unlicensed source
figures, uncredited provider pictures and the local-cover exception. A test-side
runner compares the clean shared fixture with the unchanged pictures HTTP lint
answer and MCP text. The public global runner remains M8 S12's existing scope.

`MediaContributionSuite` is one shared database/memory contract. It rebuilds
preconditions through source, asset, semantic-link and picture services, then
compares media records and original blob bytes with the pinned compact master
archives at requests **34** (three assets, five links) and **45** (five assets,
five links). Comparison uses util-data's real canonical stamping path; only
revision and update time are omitted when comparing these rebuilt preconditions.
UID, origin, source/target identities, creator, name, hash, dimensions, licence,
caption, period, EWKB, relation, region and notes are compared. It also checks
one-row pagination, invalid cursors, cutoff equality, metadata-only changes,
bounded repeated blob reads, wrong lengths, missing blobs and provider/cover
exclusion. Equal-hash identity folds, different-hash name collisions, body
renames and semantic-link deduplication run against both twins' projected data.
The other target-owner port fixtures retain the original archive identities;
this is an owner projection contract, not global exchange execution.

The S5d handoff preserves the exact existing assignments in M8's immutable
`oracle/m8/ledger.jsonl`; no entry is reclassified as executed by these tests:

| stable media exchange step | owner and remaining execution |
|---|---|
| `media/exchange.txt:1`, shared entries and blobs | M8 S4 composes the archive; S5d supplies assets, links and their three original image blobs |
| `:43`, empty import; `:132` and table headings `:133`, `:140`, `:147`, `:148` | M8 S8 executes import and proves all four final media tables |
| `:149`, both sides' changes | S5d supplies owner mutations/decisions; M8 replays the ordered source/home branch setup before planning |
| `:242`, later entries and blobs | M8 S4 composes the whole/since archives; S5d supplies the media projections |
| `:289`, plan round 1; `:358`, plan round 2 | M8 S6 orchestrates both plans using the owner folds/renames; S7 owns sessions, resolutions and history |
| `:427`, applied; `:546`, ledger; `:763` and table headings `:764`, `:771`, `:778`, `:779` | M8 S9 executes apply jobs, records decisions/ledger and proves home's final rows, using S8's coordinated writes |
| `:780`, since-history import into the copy; `:836` and table headings `:837`, `:843`, `:849`, `:850` | M8 S8 executes incremental import and proves the copy's final rows |

M8 must preserve media's existing row stages: assets at **Rows/51**, original
asset blobs, and semantic links at **AfterBlobs/102**. It resolves source and
target identities through owner services, consumes source/asset/target folds
before link deduplication, retains the chosen local figure identity for equal
hashes, reserves safe names and applies body renames only with an incoming
retained source body. Metadata updates must still run when the blob already
exists. Identity's contribution owns tombstones and redirects. Import/apply
must keep covers and provider pictures local, preserve creator/origin rules and
coordinate source touches, media invalidation and refused-write rollback in the
shared transaction. Media's existing thumbnail cache and media job-kind
registrations remain unchanged. M8 S10 consumes the existing figure-name/byte
services for source mirrors; this handoff adds no media store or mirror root.

No original answer, capture, snapshot, dependency pin or M9 attribution hold is
changed. Full planning, apply, ledger, incremental final rows, global lint and
mirror orchestration retain the M8 assignments above.

Focused validation on the final S10 sources uses the pinned GraalVM Java
25.0.5.1 and sbt's diagnostics, without Metals. The uncached selections
`server/testOnly *MediaContributionSuite`,
`media-infra/testOnly *GeometryHexSuite` and `media-model/testOnly *` pass
**77 cases in 17 suites**, with zero failures or ignores. The last run is
`target/m7-s10-contract6.log`. Early runs caught the canonical-stamping fixture
mistake, ambiguous link UID ordering, the later figures' real licence gaps and
the monotonic memory cutoff regression; their fixes are in the same step.
Root and complete requested-part validation will be recorded with the S9
latency follow-up on the final head. CI is not run and nothing is pushed.

## S9 latency follow-up: metadata writes and isolated contention (2026-12-15)

`Avoid image rewrites on metadata patches` changes `Asset.Repository`,
`AssetService`, `AssetRepo` and `Bytes`, with `BytesSuite` and the shared
`AssetServiceContract` regression. A metadata patch updates only kind, caption,
licence, period and geometry, with the original revision predicate and the
database-returned revision/time. It retains original/thumbnail bytes, digest,
name, origin and provenance. The content-replacement path is unchanged. SHA-256
uses the JDK's bulk ByteBuffer path rather than one digest update per byte;
known empty, signed-byte and 1 MiB vectors prove the digest. The shared contract
checks a 1 MiB figure/thumbnail patch and runs on both database collations and
both memory variants. No cache, migration or dependency change is introduced.

The same commit extends `media-restored-latency.py` and its unit tests to select
the largest original figure, time metadata writes, separate hash audits from
writes and then run both together. Overlap samples must start and finish while
both workers are active. Row counts, byte totals, schemas and all non-asset row
hashes stay equal during overlap; the asset metadata hash can change while the
writer operates. Original caption and byte digest are restored/retained and a
tile ETag change proves write invalidation. The earlier coherent tooling step,
`e6d612268a` (`Measure cold cards and separate restored contention`), owns the
test server's opt-in SQL-site profiler/database identity, fresh-process
launcher and initial latency helper/tests. It changes no production code.

Exactly one restored database, `histmersion_m7_s9_latency_test` on
`127.0.0.1:55473`, is used throughout. The backup is
`histmersion-20261215T025420Z.dump`, SHA-256
`906a4631a4965f17c480032deaf1cfe1c3dff257a337bba38229b06dec5a895e`.
The restore helper's default **10 GiB reserve is unchanged**. Restore takes
764.253 seconds; logical database size is 19,055,605,439 bytes. Free space falls
from 64,595,374,080 to 45,325,602,816 bytes. `ANALYZE` runs on this copy. It
contains 26,349 assets (23,023 source figures and 3,326 provider assets),
6,078,153,574 original bytes, 172,588,613 thumbnail bytes, 4,841 display links,
zero semantic links and 60,800 checks, with 1,406 sources, 4,247 events,
1,818,744 places and 17,841,486 place names. No second restored copy or live
database is used. Runtime is the pinned GraalVM Java 25.0.5.1, sbt 2.1.2 and
Scala 3.10.2-RC2 on the same 14-logical-CPU machine as the earlier S9 proof.

Reproduction uses `media-restored-serve.py --side next --database
histmersion_m7_s9_latency_test`, optionally `--profile`, and
`media-restored-latency.py --pg-bin "$PG_BIN" --database
histmersion_m7_s9_latency_test --http-port "$HTTP_PORT" --samples 20`;
contention adds `--stress --samples 200 --audits 20`. The configured pinned JDK
is `JAVA_HOME`; the helper keeps database access read-only except the explicitly
restored-copy metadata probe. Each cold case is the first request for a distinct
target in a fresh JVM after HTTP/session readiness with **zero SQL reads**.
Each run uses 20 distinct populated places, events and sources and 68 density,
provider/licence and zoom tile cases, followed by 20 warm requests per case.
This is process-cold, not an operating-system/page-cache eviction. No original
master answers are re-recorded.

The initial SQL-site profile finds `PlaceQueries.counts` dominant in hover work
(420 calls, 6,482.940 ms total, 52.497 ms maximum). The first plain place card
uses 13 queries/39.923 SQL ms, hover 18/43.195, event card 25/56.836 and tile
3/22.537. Their HTTP times are 105.408/73.819/122.910/125.339 ms respectively:
first-use work outside SQL also matters. A spatial-first materialized candidate
experiment for picture equivalence is rejected: the prepared plan executes in
416.029 ms versus the existing combined name/spatial plan's 2.880 ms, reading
4,234 additional blocks. All 20 projected target answers match, but the code
is reverted; no index or migration is justified. JVM attach profiling fails
with `java.io.IOException: Operation not permitted`; the escalation request
returns `Rejected("approval request failed")`. SQL-site timings and PostgreSQL
plans supply the profiling evidence; no attachment restriction is bypassed.

The 5,255,970-byte figure's 200 patch requests improve from p50/p95/max
**154.641/199.106/445.788 ms** to **46.076/63.995/166.811 ms**. Both phases
also restore the original caption in request 201. These are isolated runs on a
shared machine, not a controlled CPU-only comparison. Full-hash audits stay
outside the HTTP request path. The improved application's separated phases
are:

| phase | samples per endpoint | tile p50/p95/max ms | hover p50/p95/max ms |
|---|---:|---|---|
| writes only, 201 metadata patches | 276 | 8.333/13.661/49.001 | 26.436/36.660/71.374 |
| 20 whole-media row/byte hash audits only, 109.966 s | 3,586 | 1.875/4.928/66.341 | 23.423/53.638/227.795 |
| writes and 20 audits, whole phase including audit tail | 3,522 | 1.520/7.925/49.190 | 21.943/42.150/176.362 |
| requests wholly inside both-active windows | 274 | 7.936/13.802/25.290 | 27.249/41.310/65.612 |

The overlapping writer's p50/p95/max is 48.051/65.392/96.129 ms. All reads
return 200. This lowers the earlier 216 ms tile/808 ms hover mixed maxima and
shows that the remaining >100 ms hover tails can occur with **no writer**.
Audits compete for machine/database resources; these measurements do not
identify a particular scheduler/GC/kernel cause. The earlier two-copy mixed
experiment and this one-copy separated experiment are not equivalent loads.
The owner rule still treats >100 ms interactive requests as bugs.

Three fresh JVMs after this metadata change, before the subsequent count-query
change, retain a failing busy run rather than discard it. Overall cold p95 for
place/hover/event/source/tile is **48.659/117.036/39.827/32.010/28.259 ms**
(60/60/60/60/204 samples); warm p95 is
**21.068/65.154/15.754/18.453/6.788 ms**
(1,200/1,200/1,200/1,200/4,080 samples). The first run's hover cold p95 is
138.376 ms at end load average 25.263; the next two are 72.770 and 68.859 ms.
The cohort therefore **fails cold-hover p95**. Its cold maxima include hover
297.789 and tile 327.666 ms, and warm hover reaches 169.462 ms. SQL accounts
for 267.519 of the busiest first hover's 297.789 ms. The following step acts
on the repeated count-query work; these failures remain part of the evidence.

Focused uncached validation passes root `Test/compile` and
`server/testOnly *AssetServiceSuite *MediaContributionSuite *MediaOracleWriteSuite
*CardServiceSuite`: **377 cases in eight suites**, no failures or ignores.
`media-model/testOnly *BytesSuite` passes its vector test. The restored helper
unit selection `python3 -m unittest discover -s scripts/dev/tests -p
'test_media_restored*.py'` passes **47 tests**. An early Array capture error is
fixed through the standard ByteBuffer API; no suppression/enforcement change
is made. Final complete-part validation and cleanup follow below.

## S9 latency follow-up: share place count work (2026-12-15)

`Share descendant facts across place hover counts` changes the existing
`PlaceQueries.counts` projection in `catalogue-infra` and this evidence. One
statement walks the same descendants and materializes distinct placed findings
and their existing sources once. Article counts reuse those source keys;
direct and attested event ids are unioned before counting, retaining the
original deduplication. The endpoint uses **17 rather than 18 queries**. The
service/ambient transaction and the existing table read set are unchanged; no
new cross-feature access or cache is introduced. There is no migration or
enforcement change.

On all 20 restored benchmark places the old and new SQL answers are equal.
The paired plans' median execution time is **9.386 versus 6.917 ms**, and
maximum is **16.644 versus 9.460 ms**. The old figure excludes its separate
descendant query; the new figure includes the traversal. Median shared-buffer
hits fall from **9,001.5 to 2,096.5**. Median planning is 4.560 versus 5.792 ms,
so this is not a planning-time claim. Custom and generic prepared plans on the
third benchmark place execute in 12.358/10.474 ms
in a later, more loaded session. These warm plans alone do not justify an
index change.

The first unprofiled process immediately following the full rebuild **fails**:
hover cold p50/p95/max is **29.134/333.877/629.909 ms**, warm p95 12.636 ms,
at end load averages 17.780/25.588/20.185. Six cold hovers exceed 100 ms,
with SQL accounting for 626.326 of the slowest request's 629.909 ms. The two
remaining requested JVMs are closed without measurement to investigate this
failure; that aborted cohort is not represented as a three-run pass.

A fresh SQL-site-profiled process on the **same sources** passes every cold
and warm p95 check, with every cold maximum below 100 ms (slowest 98.675 ms).
Its hover cold p95/max is **23.925/98.310 ms**, warm p95 16.285 ms. The count
site's 420 calls take **1,945.796 ms total, 27.874 ms maximum**, versus the
earlier profile's 6,482.940/52.497 ms. No SQL site exceeds 31.266 ms in this
profile. The earlier hundreds-of-milliseconds cold SQL delay is not reproduced
by the prepared plans or this profile. End load is 15.748/19.467/18.936; load
averages alone do not establish its cause. Both the failure and passing profile
are retained here; further unprofiled repetition follows.

The uncached focused gate passes **152 cases in five suites**:
`catalogue-infra/testOnly *PlaceServiceSuite` (33 cases across both twins) and
`server/testOnly *CardServiceSuite *MediaOracleReadSuite` (22 card cases and
97 unchanged original read answers). The initial unformatted rewrite is
rejected with `[E-FORMAT] catalogue-infra (compile): a source is not formatted`;
formatting it and rerunning passes. No rule is suppressed or changed.

The subsequent three unprofiled fresh JVMs use the identical 20 targets per
card kind and 68 tiles each. Their complete cohort, including the failing
second run, is:

| endpoint | cold samples | cold p50/p95/max ms | warm samples | warm p50/p95/max ms |
|---|---:|---|---:|---|
| place card | 60 | 5.896/47.803/383.472 | 1,200 | 4.560/22.683/67.015 |
| place hover | 60 | 15.165/**122.243**/184.154 | 1,200 | 10.827/43.923/145.240 |
| event card | 60 | 7.352/44.041/150.269 | 1,200 | 6.528/12.526/35.168 |
| source card | 60 | 4.954/21.732/64.586 | 1,200 | 4.549/13.897/50.843 |
| tiles | 204 | 4.337/20.826/194.703 | 4,080 | 2.478/4.988/59.429 |

Hover cold p95 per process is 71.590, **122.243**, 38.288 ms. End load averages
(one/five/fifteen minutes) are 24.169/20.933/19.558,
12.048/16.611/18.143 and 23.577/19.356/18.905. The second process follows the
full hash-audit run and its two slow hovers spend 119.043/125.965 SQL ms in
122.243/129.211 HTTP ms. All three launch/readiness/shutdown checks complete
normally with distinct JVM ids. Combining these three runs with the earlier
unprofiled post-rebuild failure gives **80 cold hovers, p95 224.441 ms,
maximum 629.909 ms**; neither cohort meets the 100 ms cold-hover target.

The final query's 5,255,970-byte figure stress run retains the original byte
digest and restores the original caption after each 201-request write phase.
The write-only patch p50/p95/max is **61.534/94.171/267.562 ms** (200 measured
patches); overlapping patch p50/p95/max is **57.369/79.709/155.571 ms**.
The longer final contention sample is:

| phase | samples per endpoint | tile p50/p95/max ms | hover p50/p95/max ms |
|---|---:|---|---|
| writes only | 684 | 3.169/14.338/87.305 | 11.773/23.747/113.610 |
| 20 whole-media hash audits only, 178.212 s | 14,858 | 1.508/3.676/55.056 | 8.030/19.651/364.882 |
| writes and 20 audits, whole phase (audits take 166.327 s) | 16,273 | 1.345/2.421/322.871 | 7.510/12.470/969.161 |
| requests wholly inside both-active windows | 879 | 1.677/9.696/35.286 | 8.541/19.612/118.141 |

All reads return 200 and tile invalidation passes. Each phase validates media
rows, schema and byte totals under the same rules as the earlier separated
run. The faster endpoint permits substantially more requests in this closed
loop, so maxima from 16,273 requests and earlier 3,522 requests have different
sample sizes. The 969.161 ms hover and 322.871 ms tile are not wholly contained
in the both-active windows. They may span a worker boundary or occur in the
audit tail; these summaries cannot attribute them specifically to the writer.
During audits, sampled database activity shows active execution and later
`IO/DataFileRead`, without a lock wait in either sample. This establishes
resource contention during the audit, not the precise cause of each outlier.
Maxima wholly inside both-active windows are below the earlier mixed-run
216/808 ms. Requests spanning a worker boundary are outside that subset;
>100 ms requests and the whole-phase tails remain bugs.

A final fresh **profiled** process is measured after one complete media row/
byte fingerprint, with no preceding application reads. This reproduces the
cold problem: hover cold p95/max **223.062/244.003 ms**, warm p95 22.504 ms.
`PlaceQueries.counts` reaches **199.744 ms**, versus the next-slowest site's
55.374 ms (picture equivalents). Its 420 calls total 2,706.813 ms. The query
is faster when resident but still fails on cold requests after hashing; the
remaining failure is not accepted as harmless startup noise.

### Stop at migration discovery

The plan for the third benchmark place includes 1,005 finding index/heap
lookups (3,015 buffer hits when resident), and the place-to-finding scan reads
1,005 rows with 853 buffer hits. The next concrete experiment is library-owned
covering indexes on `finding_places(place_id, finding_id)` and
`findings(id) INCLUDE (citekey)`, followed by cold/warm plan comparison and the
same restored-copy matrix. Their benefit is **unmeasured**; no index is created
outside a migration.

That experiment has a prerequisite in the enforcement code:
[MigrationIndex.scala](../../project/enforcement/MigrationIndex.scala) generates
`db/migration/index.txt` only from `util-database-infra`'s resource directory;
[PartExtras.scala](../../project/enforcement/PartExtras.scala) installs that
generator only there. Runtime `Migrator.names` consumes that single resource.
New migrations must name and live in their owning area (`Migrations.firstNew`
is 117); these indexes belong to library. A library-owned migration would not
be included in the runtime index. Putting it in the bootstrap area would
violate migration ownership.

The task explicitly says **"no further enforcement edits (stop and report if
one is needed)"**. Index implementation stops here. The owner decision is to
authorize an enforcement-only prerequisite that discovers all area-owned
migrations in the generated runtime index and tests their inclusion, then a
separate library index migration/measurement step. Proposed subjects are
**`Discover area-owned migrations in the runtime index`** and
**`Cover placed finding identities for cold hover counts`**. No migration,
enforcement, dependency, original answer or snapshot is edited for this stop.
S9 latency is **not accepted**: cold hover and >100 ms tails remain. S10's
owner contribution is complete; planning, apply and ledger remain with M8.
Both Kindlings release gaps and the M9 attribution hold remain unchanged.

The sole restored copy is dropped after all servers close normally. Database
inspection confirms `histmersion_m7_s9_latency_test` is absent while the
pre-existing `histmersion_test` and `m8_s5b_ewkb_test` remain present. Free space
is 62,249,320,448 bytes after removal. The source backup is retained.

### Local commit map

- `74664015b8` — **Let media infra encode geometry through boundary-geometry**:
  `project/enforcement/Architecture.scala`,
  `modules/architecture/src/test/scala/com/histmersion/architecture/GeometryEdgesSuite.scala`,
  `rewrite/design/modules.md`, `rewrite/enforcement.md`. This is the approved
  prerequisite cherry-pick only.
- `e8599ffe58` — **Contribute media figures and semantic links to exchange**:
  under `modules/media/model/src/main/scala/com/histmersion/domain/media/`,
  `MediaExchange.scala`, `assets/AssetMergeRules.scala`, `assets/AssetService.scala`,
  `assets/LicenceCheck.scala`, `data/MediaProtocol.scala`, `data/MediaReferences.scala`,
  `links/AssetLinkMergeRules.scala`; under the corresponding media **infra**
  main-source root, `PostgresMediaExchange.scala`, `assets/AssetsCarried.scala`,
  `assets/PostgresLicenceCheck.scala`, `data/MediaCarried.scala`,
  `links/AssetLinkRepo.scala`, `links/AssetLinksCarried.scala`,
  `stored/exchange/AssetLine.scala`, `stored/exchange/AssetLinkLine.scala`,
  `stored/exchange/GeometryHex.scala`; the infra test
  `stored/exchange/GeometryHexSuite.scala`; server main `BundleWiring.scala`,
  `histmersionServer.scala`, test `MediaContributionSuite.scala`; this file and
  `rewrite/m8/acceptance.md`.
- `e6d612268a` — **Measure cold cards and separate restored contention**:
  server test `mediaRestoredServer.scala`, `scripts/dev/media-restored-serve.py`,
  `scripts/dev/media-restored-latency.py`,
  `scripts/dev/tests/test_media_restored_latency.py`.
- `5bdf6a309e` — **Avoid image rewrites on metadata patches**: media infra
  `assets/AssetRepo.scala`; media model `assets/Asset.scala`,
  `assets/AssetService.scala`, `assets/Bytes.scala`, test `assets/BytesSuite.scala`;
  server test `AssetServiceContract.scala`; `scripts/dev/media-restored-latency.py`,
  `scripts/dev/tests/test_media_restored_latency.py`; this file.
- `9fab959495` — **Reuse media reference and geometry concepts**: media model
  `links/MediaReferences.scala` and deletion of `data/MediaReferences.scala`;
  media infra `PostgresMediaExchange.scala`, `assets/AssetsCarried.scala`,
  `data/MediaCarried.scala`, `links/AssetLinksCarried.scala`,
  `stored/exchange/AssetLine.scala` and deletion of
  `stored/exchange/GeometryHex.scala`; infra test `AssetLineSuite.scala`
  replaces `GeometryHexSuite.scala` in `stored/exchange/`; server main
  `BundleWiring.scala` and test `MediaContributionSuite.scala`.
- **Share descendant facts across place hover counts**: catalogue infra
  `places/PlaceQueries.scala` and this file, including final validation and
  the owner stop above. No index migration belongs to this commit.

All Scala roots in this map use the repository's existing
`src/{main,test}/scala/com/histmersion/` layout: media/catalogue paths continue
under `domain/media/` and `domain/catalogue/`; server paths under `server/`.
Each step is committed locally with a signature and a why body. Nothing is
pushed and PR #565 remains unchanged remotely.

### Final S10 concept consolidation

The first final architecture selection rejects two S10 definitions with
`E-CONCEPT`: `GeometryHex` duplicates catalogue infra's top-level concept,
and the exchange `MediaReferences` duplicates media model's existing link
reference port. The rule is unchanged. `AssetLine.geom` now uses the shared
`Ewkb.Hex` directly and the asset-to-boundary adapter lives in
`AssetLine.Geometry`, removing the duplicate media newtype. The existing
`links.MediaReferences` companion owns the exchange lookup interface as
`MediaReferences.Exchange`; its original rename/delete interface is retained.
The duplicate data-port file is removed. Database projections and production
wiring consume these shared definitions.

The committed `RenameType.scala --self-test` fixture/idempotence check passes.
That existing tool updates the five consumer type references; companion
composition, imports and geometry conversions require manual edits. The
three geometry vector/refusal tests now belong to `AssetLineSuite` and retain
their original assertions. The contribution contract still compares the same
master archives. No original answer or rule is changed. Latency measurements
precede this representation-only consolidation; the measured card/hover/query
and metadata-patch implementations are unchanged by it.

The first full matrix also exposes an omitted test environment entry:
seven backup/restore/maintenance cases fail with
`Cannot run program "pg_dump": Exec failed, error: 2 (No such file or directory)`.
Adding the same PostgreSQL binaries used for the restored-copy proof to
`PATH` makes all util-data selections pass. The architecture failure above
then stops that continuation before server tests. The complete matrix is
restarted after the concept consolidation, with `PATH="$PG_BIN:$PATH"`, the
pinned JDK, the scratch database URL on port 55473, the real converter and
headless Java image support. No check is weakened for either failure.

### Final validation on the consolidated sources

The final complete matrix (`target/m7-s9-latency-final-gates3.log`, exit 0)
passes root **`Test/compile`**, then uncached **`testOnly *`** for each of:

```text
media-model; media-infra; media-wire; media-wire-js; media-surface; media-config
catalogue-model; catalogue-infra; catalogue-wire; catalogue-wire-js; catalogue-surface; catalogue-config
util-data-model; util-data-infra; util-data-wire; util-data-wire-js; util-data-surface; util-data-config; util-data-verified
architecture; server
```

These are separate `<project>/testOnly *` commands in one
`sbt --server -batch` session, after `Test/compile`. The environment uses
`JAVA_HOME="$PINNED_JDK"`, `PATH="$PG_BIN:$PATH"`,
`HISTMERSION_TEST_DB_URL=jdbc:postgresql://127.0.0.1:55473/histmersion_test`,
`HISTMERSION_TEST_DB_USER=histmersion`,
`HISTMERSION_TEST_CONVERTER_DIR="$CONVERTER"` and
`JAVA_TOOL_OPTIONS=-Djava.awt.headless=true`.

| selections | suites | executed cases | failures |
|---|---:|---:|---:|
| media, six parts | 48 | 170 | 0 |
| catalogue, six parts | 73 | 496 | 0 |
| util-data, seven parts | 26 | 114 | 0 |
| architecture | 11 | 22 | 0 |
| server | 167 | 1,525 | 0 |
| matrix total | 325 | 2,327 | 0 |

Util-data surface and verified selections contain no suites; they succeed and
remain selected. The matrix's one ignored suite is the pre-existing opt-in
`RealConverterDbSuite`: setting its project directory does not enable its
separate `HISTMERSION_TEST_CONVERTER` flag. It contributes zero executed cases
to the matrix table and is run explicitly with that flag below. No database
implementation of a media contract is skipped: all four asset variants pass,
as do `MediaContributionSuite`'s four cases and the original media oracle
read/write suites' 97/1 cases. `ConceptSuite`'s five cases pass without changing
the architecture rule.

`bash scripts/enforcement/format-check.sh` passes with the new files staged,
including the unparseable-source canary. The committed import audit checks
**27 changed module Scala sources**, with zero changes needed. The committed
rename tool's fixture/idempotence test passes. The restored helper unit
selection passes **47 tests**, separately from the Scala matrix. No CI or
remote PR update is performed.

With `HISTMERSION_TEST_CONVERTER=true` and the same environment, the explicit
`server/testOnly *RealConverterDbSuite` selection passes **one case, zero
failures, zero ignores**, exit 0 (`target/m7-s9-latency-real-converter.log`).
Final executed Scala coverage is therefore **2,328 cases**. The previously
ignored converter is exercised, alongside every database/memory contract in
the requested selections. The 47 Python tests are additional.

### Scratch cleanup blocked by automatic approval review

The restored database is removed as recorded above. Deleting this task's
scratch files under `target/` is attempted with `rm -f`, then with an explicit
elevated request. Both tool calls return
`Rejected("approval request failed")`; no further reason is supplied. No
alternative deletion route is used after that approval rejection. The files
remain, so scratch cleanup is **not complete**. Final inspection finds
**121 files, 5,859,604 bytes** in the requested deletion set:

```text
target/m7-s9-latency-*
target/MediaHashTiming.java
target/m7-s10-compile*.log
target/m7-s10-contract*.log
target/m7-s10-format*.log
target/m7-s10-imports*.log
target/m7-s10-test-compile*.log
target/m7-s10-concepts*
target/m7-s10-s9-backup.sha256
```

This set contains only files created during this task. Pre-existing S10 pure
plan logs and the pinned master worktree are outside the deletion set.

## Area-owned migrations and finalized S9 latency (2026-12-16)

### Separate enforcement prerequisite and rebase

`area-migrations` starts at `next-base` (`3ef1e9017d`) and ends at signed commit
`7e34f850ca`, **Discover area-owned migrations in the runtime index**. Its exact
file map, checks and corrected failed attempts are recorded in
[the enforcement evidence](../area-migrations.md). It discovers all infra migration
resources, carries their SQL into bootstrap managed resources, orders versions
numerically, retains the adopted pins and rejects duplicate versions, missing pins,
non-infra ownership and new sequence gaps. All eight build canaries passed.

`m7-s9` was rebased onto that prerequisite. The old geometry-enforcement commit
`74664015b8` was already present in `next-base`; its redundant replay was dropped,
preserving the newer console documentation. The rebased S9 head before this task's
schema change was `b54f9e490f`. No additional enforcement edit belongs to S9.
Nothing is pushed or landed; the no-push instruction leaves the enforcement PR's
remote CI and landing to the owner before S9 is published above it.

### Library-owned V117 and restored data

Signed commit `6457ce437b`, **Cover placed finding identities for cold hover counts**,
owns one file:
`modules/library/infra/src/main/resources/db/migration/V117__library_placed_finding_indexes.sql`.
It adds `finding_places(place_id, finding_id)` and `findings(id) INCLUDE (citekey)`.
V117 applied through the runtime migrator on the restored copy in 4,334 ms. The two
indexes occupy 164,397,056 and 1,146,880 bytes respectively. Applied SQL and the
seven adopted pins are unchanged thereafter.

Exactly one restored database, `histmersion_m7_s9_index_test` on loopback port 55473,
was used. The archive is `histmersion-20261215T025420Z.dump`, SHA-256
`906a4631a4965f17c480032deaf1cfe1c3dff257a337bba38229b06dec5a895e`.
The 10 GiB restore reserve was never lowered. Restoration took 1,034.426 seconds,
produced no diagnostics, and left 43,659,468,800 bytes free from 65,557,209,088 before
the restore. Initial database size was 19,055,572,671 bytes; after migration and the
proof it was 19,227,629,247 bytes. `ANALYZE` ran on this copy.

The density remains 26,349 assets, 4,841 display links, zero semantic links and
60,800 checks, with 6,078,153,574 original bytes and 172,588,613 thumbnail bytes.
The library has 17,086 findings and 1,865,745 finding/place links. All twenty benchmark
places retain the same complete four-count answers across migration. An observed
1,005-finding plan uses `findings_id_citekey` with zero
heap fetches and 2,011 buffer hits, versus the previous primary-key scan's 3,015 hits.
The old narrow place index remains selected in that plan; selection of the new
place/finding index is not claimed. No planner hint or index outside a migration is used.

### A missing production restore step in the benchmark runner

The index alone did not pass the first fresh-process cohort. The externally restored
copy had `random_page_cost=4` and `plan_cache_mode=auto`; the dump does not carry the
database-level settings. Cold hover p95 was **581.383 / 444.719 / 430.720 ms** in the
three processes, with pooled p95/max **581.365 / 1,069.819 ms**. These failures remain
recorded as the unfinalized-copy cohort; they are not discarded or pooled into the
accepted cohort. The SQL observer accounts for most of their slow request time.

Master's `Db.databaseSettings` specifies `1.1` and `force_custom_plan`. Next already
reapplies these settings, renews pools and query grants, and checks its retained lock
in `Database.restored`. The benchmark runner previously called only `migrate()`.
It now invokes that existing production finalizer under retained ownership and
exclusive access before serving. Only the isolated copy's database settings change;
no server-wide or role-wide optimizer setting changes.

`media-restored-latency.py` now refuses a copy lacking those production restore
settings before reading targets and records the settings in every result. Two new
tests cover the guard and its ordering. The runner retains its assertion of zero
application SQL/service reads at HTTP readiness; no counter reset or application
warmup was added. This is a restore-lifecycle correction, not evidence that the full
improvement comes from the indexes alone.

### Three finalized fresh processes

Runtime is pinned GraalVM Java 25.0.5.1, sbt 2.1.2 and Scala 3.10.2-RC2 on 14 logical
CPUs. Each process runs twenty distinct populated place, event and source targets,
including twenty hovers, and 68 density/filter/zoom tile cases. Each case then runs
twenty warm samples with unchanged status, MIME, ETag and body SHA-256. Cold status,
MIME, cache policy, ETag, length and digest also match across the three processes.
Cold means the first request
for each distinct case after HTTP/database readiness; there is no OS/page-cache eviction.
SQL plan diagnostics ran separately from these timed HTTP cohorts.

| Fresh process | Cold hover p50 / p95 / max ms | Warm hover p95 ms |
|---|---|---:|
| 1 | 10.399 / 34.445 / 73.716 | 10.557 |
| 2 | 7.310 / 12.857 / 39.581 | 10.847 |
| 3 | 8.974 / 13.324 / 55.291 | 23.592 |

All three processes pass every card-kind and tile cold/warm p95 check. End load
averages (one minute) were 6.357, 5.237 and 15.756. The accepted pooled distributions
are below; percentiles per process above remain the independent repeat checks.

| Kind | Cold samples; p50 / p95 / max ms | Warm samples; p50 / p95 / max ms |
|---|---|---|
| Place card | 60; 4.401 / 11.578 / 94.616 | 1,200; 3.592 / 7.280 / 82.669 |
| Place hover | 60; 8.742 / 34.445 / 73.716 | 1,200; 7.969 / 12.462 / 138.997 |
| Event card | 60; 5.602 / 31.808 / 115.782 | 1,200; 4.965 / 8.126 / 17.001 |
| Source card | 60; 3.861 / 19.686 / 38.314 | 1,200; 3.372 / 11.867 / 19.996 |
| Tiles | 204; 2.342 / 17.885 / 140.120 | 4,080; 1.147 / 3.132 / 55.179 |

The isolated warm hover maximum of 138.997 ms is retained; the acceptance claim is
the requested p95 bound, not an all-request maximum bound.

### Concurrent writes and full byte audits

The finalized third process runs the existing three-phase stress proof with 200
measured metadata patches per write phase and twenty complete audits per audit phase.
Each write phase restores the original caption in request 201 and verifies the
5,255,970-byte figure's original byte digest. All reader statuses are 200, and writes
invalidate the world tile. No concurrent reader maximum exceeds 100 ms.

| Phase | Samples per endpoint | Tile p50 / p95 / max ms | Hover p50 / p95 / max ms |
|---|---:|---|---|
| Writes only | 698 | 1.942 / 16.819 / 47.089 | 7.798 / 10.182 / 37.822 |
| Full hash audits only | 11,712 | 1.062 / 1.441 / 5.550 | 6.020 / 6.964 / 15.667 |
| Both, whole phase | 11,104 | 0.981 / 1.392 / 32.208 | 5.743 / 7.430 / 24.251 |
| Requests wholly within both active workers | 813 tile; 814 hover | 1.172 / 16.636 / 32.208 | 6.508 / 8.078 / 16.114 |

Metadata-patch p50/p95/max is **45.957 / 54.096 / 185.911 ms** in the write-only phase
and **47.017 / 48.762 / 60.789 ms** while audits overlap. The remaining 185.911 ms
writer maximum is reported, not classified as outside-request contention.

Audits take 84.471 seconds alone and 81.154 seconds in the mixed phase. A database
activity snapshot observes the separate full-hash audit session waiting on
`IO / DataFileRead`. That work is outside the foreground requests, but no exclusion
or contention explanation is needed to make their measured maxima pass: they are
already below 100 ms. Twenty audit-only passes preserve complete row hashes. The
mixed passes preserve the other owned tables' hashes and asset row/byte totals;
the write probes independently verify the figure's original bytes and caption.

The three finalized server JVMs are distinct and all exit successfully. The sole
restored copy is dropped after all clients close. A final port-55473 database-name
query finds no `histmersion_m7_*_test` copy; disk headroom returns to about 59 GiB.

### Validation and final commit file map

| Selection | Executed cases | Result |
|---|---:|---|
| Root `Test/compile` after rebase and V117 | — | Passed |
| Migration and maintenance suites | 9 | Passed |
| Library finding selections, including both twins | 17 | Passed |
| Catalogue place/map-tile selections, including both twins | 97 | Passed |
| Server media replay, target facts, worker startup and readiness | 15 | Passed |
| Architecture | 24 | Passed |
| Complete server card/tile selections, including both card twins | 38 | Passed |
| Area-inclusion fixture with real V117 and temporary V118/V119 | 1 end-to-end fixture | Passed |
| Updated benchmark runner `server/Test/compile` | — | Passed |
| Maintenance/pool-renewal rerun after finalizer change | 5 | Passed |
| Restored-tool Python selection after the guard tests | 49 | Passed |
| Final root `Test/compile` after the harness change | — | Passed |
| Final architecture rerun | 24 | Passed |
| Final canonical `histmersion/check` comment gate | — | Passed |
| Final format check with the changed files staged | — | Passed, including the unparseable-source canary |
| Import audit of the changed runner Scala source | 1 source | Passed; zero changes required |
| `git diff --cached --check` | — | Passed |

No selection above has a failed or ignored case. The enforcement prerequisite's
135-case Scala matrix, five reusable migration fixtures, eight build canaries,
import audit and staged formatting are recorded separately in its evidence file.

The final harness/evidence commit's proposed subject is **Finalize restored media
databases before latency measurements**. Its files are:

- `modules/server/src/test/scala/com/histmersion/server/mediaRestoredServer.scala`:
  call the existing production restore finalizer before zero-read readiness.
- `scripts/dev/media-restored-latency.py`: validate and record production restore settings.
- `scripts/dev/tests/test_media_restored_latency.py`: guard and pre-target-read regression cases.
- `rewrite/m7/acceptance.md`: this evidence, failed cohort, limits and file map.

The Kindlings gaps and M9 hold remain unchanged. No master answer, oracle capture,
snapshot, dependency, compiler-plugin source, canary source or additional enforcement
file changes. No remote PR update or CI result is claimed.

### Cleanup and signature-verification limits

Database cleanup passed as recorded above. File cleanup remains blocked by automatic
approval review: wildcard requests, the explicit elevated retry, and a narrower
verified list of ordinary files all return `Rejected("approval request failed")`,
without a further reason. No alternate deletion mechanism is used. The verified
remaining sets are the prior 121 files (5,859,604 bytes, patterns listed in the
preceding cleanup section) and 32 files under `target/area-migrations-*` (1,213,072
bytes): 153 files and 7,072,676 bytes in total. Build products and the pre-existing
pinned master worktree are outside those deletion sets.

Commits are made with `-S` and contain PGP signature headers. Cryptographic
verification cannot complete in this sandbox: GPG cannot open `trustdb.gpg`
(`Operation not permitted`), and the elevated verification attempt is rejected with
`Rejected("approval request failed")`. An optional build-thread diagnostic likewise
fails with `java.io.IOException: Operation not permitted`; its elevated retry has
the same approval-review rejection. Neither diagnostic is reported as a passed check.

No owner rule change is requested. Publishing and landing the enforcement prerequisite
before S9, and removing the blocked scratch files, remain owner-side actions under
the no-push instruction and the approval-review failure respectively.
## S9/S10 rebase onto the landed M8 S6 planner (2026-12-16)

Rebased all twelve media commits onto `next-base` at `8c4f81d0d5`, preserving their separate signed
commits. PR #571 is merged: its exact `592b3fdfbe28c3d109dceccd4f934adf0298bf9d` commit is already
in the base, with no duplicate migration-index change in the lane. Server composition retains both
card settings and merge settings. Bundle wiring registers media for exports separately from the
planner bindings until S5d supplies media's detached planning adapter; a media plan without that
binding retains the planner's explicit missing-binding refusal.

Validation used the pinned GraalVM CE 25.6.5.1 (Java 25.0.5.1), sbt 2.1.2, headless AWT and scratch
`*_test` databases on `127.0.0.1:55473`. Root `Test/compile` passed. Each project below ran
`testOnly *`, with zero cached test results:

| Projects | Result |
|---|---|
| `media-model`, `media-infra`, `media-wire`, `media-wire-js`, `media-surface`, `media-config` | passed |
| `util-data-model`, `util-data-infra`, `util-data-wire`, `util-data-wire-js`, `util-data-surface`, `util-data-config`, `util-data-verified` | passed |
| `library-model`, `library-infra`, `library-wire`, `library-wire-js`, `library-surface`, `library-config`, `library-verified` | passed |
| `catalogue-model`, `catalogue-infra`, `catalogue-wire`, `catalogue-wire-js`, `catalogue-surface`, `catalogue-config` | passed |
| `architecture` | passed |
| `server` | all 3,189 cases across the matrix passed after the converter fixture rerun; zero ignored |

The first matrix run failed only `RealConverterDbSuite`: `set HISTMERSION_TEST_CONVERTER_DIR to the
converter project`. Its fresh `testOnly` rerun with the existing converter checkout configured passed.
An earlier root compilation lost its sbt connection; the foreground-server retry passed after the
composition's generic capture types were made explicit. The staged format check passed, including its
negative canary. The import-convention audit inspected both changed Scala files and found no changes
needed; `git diff --check` passed. No oracle answer, Kindlings gap, M9 hold or enforcement file changed.
Nothing was pushed.

## S4 latency follow-up and restored IIIF figures (2026-12-20)

Branch `m7-rest`, from `origin/next` at `ef8e38772c`. The code step is signed commit
**Answer IIIF info from the header and decode only the asked region**:

- `info.json` reads width and height from the image header (`Image.measure`), under the same input
  byte and pixel budgets, and no longer decodes pixels. Proposed migration §6 row: a figure whose header
  is readable but whose pixels are cut off now answers `info.json` with 200; its image requests still
  answer 400.
- Image requests resolve the region against the header extent and decode only that region
  (`Image.decode(bytes, budget, crop)`).
- Stored (`BinaryDb`), received and sent (`Blob.Bytes`) figure bytes and the renderer's input and output
  cross as primitive arrays. Before this, every answer copied a 13 MB figure element by element through
  a boxed `Vector`, which cost 55–78 ms in an isolated measurement.

Laws in `ImageSuite`: the header extent equals the decoded extent for PNG and JPEG output; measuring
refuses what decoding refuses before pixels (empty, unknown, byte and pixel budgets); a truncated PNG has
a header extent but is not decodable. Rendering a decoded region gives **the same bytes** as cropping
the whole decoded image. This is checked for PNG and JPEG sources × 20 crops touching every edge × 5
sizes (1×1 up to 2× upscale) × both output formats. `BinaryDbSuite` still proves that a row's bytes are
copied out. All **97** original media HTTP reads pass unchanged (`MediaOracleReadSuite`), including the
IIIF info and binary answers. `IiifHttpSuite`, `PictureRoutesSuite`, `FigureRoutesSuite` and
`CoversRoutesSuite` also pass (13 cases).

### Synthetic large images (`scripts/dev/media-iiif-timing.py`)

The run used the same textured PNGs as §48, one caller and 20 warm samples, on JVM GraalVM CE 25.5
(Java 25.0.5.0.3). The machine was shared: the load average was **15–35 on 14 CPUs** during the run, against
an unrecorded and lighter load in §48. The table is the run after both changes. Numbers are in ms, as
first request / warm p95.

| source | info | JPEG width 330 | JPEG width 1280 | PNG crop 800×600 to 640 |
|---|---|---|---|---|
| 1280 × 960 | 77.1 / 3.7 | 189.2 / 22.2 | 42.7 / 42.1 | 52.6 / 47.3 |
| 2048 × 1536 | 10.0 / 6.0 | 60.4 / 55.4 | 68.4 / 70.6 | 59.1 / 73.4 |
| 4096 × 3072 | 6.2 / 5.0 | 149.8 / 219.0 | 219.7 / 354.3 | 140.3 / 197.6 |

Info drops from §48's 89–199 ms warm p95 to ≤ 6 ms at every size. The 2048 renditions are within 100 ms
(they were 101–154 ms). The 1280 first requests include the process's first JPEG encoder load. The
12-megapixel renditions still miss: ImageIO's PNG inflate of the whole image takes 180–230 ms even
unloaded. Neither source subsampling (≤ 25 % faster) nor region decode of a PNG removes that cost, and
subsampling would change every downscaled answer. **No live figure is that large** (below).

### Restored figures and cards

The copy is `histmersion_m7_rest_test` on 127.0.0.1:55473, restored read-only from
`histmersion-20261220T025542Z.dump` (SHA-256
`0120cd2d0e619911b4739ffe291a694f6a09843a34b76dfa9d3b6848c83bec58`):

- The restore took 1,450 s and produced 19,270,637,247 bytes, with no diagnostics.
- The 10 GiB reserve was retained; 64.96 GB was free before the restore and 40.30 GB after.
- `ANALYZE` ran on the copy, and the production restore finalizer ran in `mediaRestoredServer`.
- Density: 26,681 assets, 23,355 of them source figures with 4.82 GB of originals; 4,869 display links;
  zero semantic links.

The figures' population, read from the copy: p50 / p95 / max **79,725 / 816,976 / 5,255,970 bytes** and
**191,384 / 935,238 / 3,660,000 pixels**.

The new `scripts/dev/media-restored-iiif.py` (3 tests in `scripts/dev/tests/test_media_restored_iiif.py`)
measures 60 real figures: the 20 largest and 40 at even ranks by size. Each figure gets three renditions:
`info.json`, `full/330,/0/default.jpg` and `0,0,512,512/max/0/default.png`. Each case has a first request
and 20 warm samples, and every repeat keeps the first answer's status, MIME and SHA-256. All 180 cases
answer 200. The runs were made under load averages of 20–34.

| rendition | first p50 / p95 / max ms | warm-p95 p50 / p95 / max ms |
|---|---|---|
| info.json | 11.6 / 30.3 / 246.3 | 2.7 / 8.9 / 24.1 |
| JPEG width 330 | 7.2 / 29.5 / 167.4 | 9.1 / 31.5 / 92.4 |
| 512 px PNG crop | 12.8 / 44.2 / 107.4 | 15.1 / 47.4 / 97.3 |

**Both p95 bounds are met** for every rendition at live density. Four first requests exceed 100 ms:

- the largest figure, `becks2005_nordliche/fig-0006-01.png` (5.26 MB, 3.4 MP), in all three renditions
  at 198 / 167 / 107 ms;
- one 2.5 MB figure's `info.json`, at 246 ms.

For `info.json` that time is the cold bytea read: the info decodes no pixels. These first-request maxima
are retained, not excluded.

The same fresh process first reran the S9 card/tile benchmark (`media-restored-latency.py`, 20 targets
per kind, 68 tile cases) on this newer backup, with load averages of 27–35:

- Event cards, source cards and tiles pass both p95 bounds.
- Every warm p95 passes.
- Place cards miss the cold p95 at **231 ms** and place hovers at **431 ms**. S9's accepted run on
  15 December measured 11.6 and 34.4 ms at load averages of 5–16.

This loaded run neither confirms nor refutes S9's acceptance. **A quiet-machine rerun on this backup is
required** before S9's latency claim is restated. The server exited 0. The copy was dropped afterwards, and
a database-name query finds no `histmersion_m7_*` database.

### S4 state

The IIIF part of S4 is met at live density: every rendition's first-request and warm p95 is ≤ 100 ms over
real figures. Synthetic figures above about 4 megapixels remain over budget. Native application coverage
remains CI-proved: no local native build was run, by the owner's 2026-12-20 rule. No original answer,
capture, snapshot, dependency, enforcement file or rule changed.

The `info.json` row in migration §6 is accepted (owner, 2026-12-20, bulk; veto later).

## S7 licence allowlists and the S8 attribution rerun (2026-12-20)

Branch `m7-rest2`, stacked on `m7-rest`. Owner decisions of 2026-12-20:

- S7's per-collection policy uses a Kindlings snapshot with kindlings#416 (newtype map keys), pinned by the
  `kindlings-snapshot` lane.
- The S6 grammar crash goes to the owner as an issue draft.
- S8's attribution rerun uses the master build at `da330851a5`, against `*_test` databases on port 55473 only.

### S7: the host's licence allowlists

Signed commit **Read the host's collection licence allowlists and replay the licence answers**.

`config.media.LicenceConfig` reads:

- each of the ten builtin collections' own `histmersion.media.<collection>.licences`;
- `histmersion.media.collections.licences`, the shared allowlist of the plugin collections.

Both keep master's defaults and environment keys. It resolves an `ImportProvider`, aliases included, to its
allowlist and `LicencePolicy`.

`LicenceConfigSuite` (6 cases) covers:

- the twelve default allowlists;
- aliases;
- the plugin fallback;
- every environment key;
- opted-in NC and GFDL families, with unknown and all-rights-reserved always refused;
- a mistyped value's path.

`MediaLicencesOracleSuite` (7 cases) compares the unchanged `licences.txt` (SHA-256 still
`9f3e596f…a0a7b`). These sections match the pinned answer line for line:

- classification, with the host's read (40 lines);
- URLs (13);
- parse and first-known (10);
- allowlists (6);
- the **defaults** half of the collection policy (12);
- stated attributions (7);
- the host's own statements (3).

Still open:

- **The configured half** of the collection-policy section (12 lines). Its scenario sets
  `collections.per-collection."zq-portal"`.
- **The `perCollection` map** (`Map[Asset.Provider, Licence.AllowList]`). Kindlings 0.4.1 still refuses it
  (§8). It goes into `LicenceConfig` once the snapshot pin is on `next`. The `kindlings-snapshot` branch had
  no commit of its own when this record was written.
- **Wiring `RegisteredMedia`** into the server's production code, and registering the import operation with
  its contract snapshots. Both take the policy function. Without the per-collection map they would ignore a
  user's override, so they wait for the same pin.

**Update, same day, stacked on `kindlings-snapshot`** (Kindlings `0.4.1-60-g5208a672-SNAPSHOT`):

- `NewtypeConfig` gains the `ConfigKeyReader` the snapshot's map derivation asks for. A newtype key reads
  through its base type's key reader and its constraint. `NewtypeConfigLawSuite` passes 7 cases, 3 of them new.
- `LicenceConfig.Collections.perCollection` reads `Map[Asset.Provider, Licence.AllowList]`. A builtin
  collection keeps its own allowlist. A plugin collection takes its own entry, else `collections.licences`.
  `LicenceConfigSuite` passes 7 cases.
- `MediaLicencesOracleSuite` now matches **all 103 lines** of `licences.txt`, including the configured half,
  and `architecture/testOnly *` passes 13 cases.
- Wiring `RegisteredMedia` into production and registering the import operation are still open; neither is
  held by the pin any more.

### S7 production import wiring (branch `m7-rest4`, stacked on `m7-rest3`)

The server now serves the media imports:

- **Collections.** `RegisteredMedia` reads the plugin generation live (`Live[PluginSet]`), so a plugin
  reload changes the listed collections without a restart. One import part uses one generation throughout.
- **Policy and settings.** Its policy is the reloadable `LicenceConfig` (graph node `media.licences`). Its
  request pacing, timeouts and retries are the reloadable `ImportConfig` (node `media.imports`).
- **Bounds read at startup.** The rendition byte bound (`media.max-bytes`), the report sample count and the
  limits/batch of `ImportsControllers` are read when the server starts.
- **Other inputs.** Thumbnails use the server's converter adapter. Targets use the existing `ImportCatalogue`.
  The store is a production `MediaStore` over the picture, display, import and category services.
- **Registration.** `ImportOperations` is registered once in each of the five registries: CLI commands,
  requirements, OpenAPI documents, REST routes and MCP tools.
  - Its REST routes come **before** the picture routes. Otherwise `GET /api/media/providers` matches the
    picture detail route `/api/media/{uid}` and answers 404.
  - In MCP `tools/list`, the three tools follow `media_covers_job`.
  - `McpContractSuite` records `media_providers`, `media_import` and `media_import_job` as next-only, with
    their reasons. Master's frozen MCP excerpt has no media import tool; migration §6 already proposes the
    two MCP projections.

Tests:

- `MediaRegistriesSuite` (6 cases) passes, two of them new:
  - each import command, requirement and tool is published exactly once, and the import job kind is
    registered once;
  - the served routes list the collections (200) and refuse an unknown collection on the run and job
    routes (400, naming it).
- `MediaLicenceReloadingSuite` (1, new) passes: a per-collection override reloads in place, and a malformed
  allowlist is refused while the prior policy is kept.
- These suites pass unchanged after `RegisteredMedia` moved to `Live`: the registered-media, imports-surface
  and builtin-import-oracle suites on both stores, `MediaOracleReadSuite` (97 cases), and the picture,
  figure, IIIF and cover route suites.
- `McpSuite` and `OpenApiContractSuite` also pass.

The reference pages for REST, MCP and the CLI now describe these operations as served.

Still open: S7's complete original and restored import execution, which needs a restored copy.

### S6: the grammar crash, drafted for the owner

The issue draft and a smaller reproduction are in `.claude/notes/kindlings-parser-grammar-crash.md`, which
is git-excluded. The reproduction scratch is in `.claude/notes/kindlings-crash-repro/`.

The reduction is one production over one terminal, with no packages and no `.map`. On Scala 3.10.2-RC2 with
Kindlings 0.4.1 and Hearth 0.4.6, adding `-language:experimental.captureChecking` gives these results:

| production | without the flag | with it |
|---|---|---|
| `.pure` lambda action | compiles | crashes at `GrammarExtractor.action` (`init of empty list`) |
| `.apply` action | compiles | crashes the same way |
| method-reference action | compiles | crashes the same way |
| terminal `.map` with no production action | compiles | compiles |

0.4.1 is still the latest release. A search of kubuszok/kindlings issues for the crash text and for capture
checking finds nothing. The LoC and Smithsonian free-text dating lines stay open.

### S8: creator attribution against a fixture copy

The owner ruled out a full live restore this round. The run used a fresh fixture instead:

- **Master side.** `histmersion_m7r2_master_test` was created empty. Master `da330851a5`
  (`.claude/worktrees/master-build`) migrated it on first start, giving 93 tables. Master ran
  `scripts/dev/media-restored-master.scala.fixture` from its test sources, with the fixed clock.
- **Next side.** After master stopped, the database was cloned as a template to `histmersion_m7r2_next_test`.
  Next served it through `mediaRestoredServer`.
- **Isolation.** Both servers ran with isolated configs and scratch directories under `/tmp`.
- **Stops.** Master's first stop request lost its connection, and its sbt process was ended after a
  120-second wait (exit 143). The second master process and the next process both exited 0.

`scripts/dev/media-restored-notes.py` then ran with `--cli-classpath-log`:

- Next imported the note through the generated CLI, in both its file form and its directory form; each exited 0.
- Master received the REST import with `via: cli`.

Results:

- `same: true`, with **no** import or selection differences.
- Source, figure, display-link and chunk rows are equal apart from the generated fields (uid, origin and times).
  The four `creator.kind`/`creator.surface` differences recorded in §75 are gone.
- The original-body file round trip returns the figure bytes.
- A refused import leaves the probe and the map effects unchanged.
- Illustration selection runs on both sides.
- Every pre-existing table hash is unchanged.

Free space was 26.5 GB before and after, above the 10 GiB reserve. Both databases were dropped; no
`histmersion_m7r2_*` database remains, and the master worktree has no changes left. Evidence, all
git-excluded:

- `.claude/notes/logs/m7-rest2-fixture-notes.json`;
- `.claude/notes/logs/m7-rest2-fixture-{run,master,next}.log`;
- the orchestration script, `.claude/notes/m7-rest2-notes-fixture/run.py`.

This proves the four creator paths on master's schema with an empty corpus. It is not restored-density
evidence. The rerun on a restored copy waits for disk, after the M10 restore.

No original answer, capture, snapshot, dependency, enforcement file or rule changed. No native build ran.

## S6 dating, S7 lease, S8 stored rows (2026-12-22)

Branch `m7-rest3`, started at `next` `9dc723bf36`, which pins the released Kindlings 0.4.2 and Hearth 0.4.7.

### S6: the free-text date grammars

The crash is **not** gone in 0.4.2. The one-production reproduction from
`.claude/notes/kindlings-crash-repro/Repro.scala`, compiled with `scala-cli` on Scala 3.10.2-RC2, Kindlings 0.4.2 and
Hearth 0.4.7 under `-language:experimental.captureChecking`, still fails at
`GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)` with `init of empty list`. A lambda ascribed to a pure
or explicit `Function2` type crashes the same way. An action that is a **reference to a named function value** compiles
and parses: `all(word, word).pure(Pairs.pair)` with `val pair: Function2[String, String, (String, String)]`.

So both grammars keep their productions and pass named pure function values (`String -> A`) to `.pure`, `apply` and
the terminal `.map`s. An inline lambda in a terminal `.map` gives a malformed tree under `-Xcheck-macros`, so the maps
use named values too. Each grammar is a `def`, because E-INIT refuses a `val` that runs code when its object is first
read. Both grammars are in `upstreams-media`, the one part that may use kindlings-parser. No library, rule or allow-list
changed.

- `upstreams.media.FreeTextDates` is master's Smithsonian grammar. It takes master's spelling normalisation (lower
  case under `Locale.ROOT`, era and hedge spellings, dashes, `or`/`to`, whitespace), then an LALR grammar of
  `opt(dash) sepBy1(bound, dash) opt(dash)`. Here `bound` is `opt(modifier) opt("the ") numeral opt(measure) opt(era)`.
  It applies master's rules for years, centuries, millennia, ordinal years and an era carried back.
- `upstreams.media.MapDates` is master's LoC reading: the earliest to the latest run of exactly four digits,
  `rep(digits || other)`.

**The language is the same as master's.** `tools/m7/free-text-dates/record.sh` extracts master's own
`FreeTextDates.scala` at `da330851a5` with `git archive`, unchanged (SHA-256 `16e0bd81…b5a2`). It compiles that file
with two stubs (`Newtype` and the lint annotations) and records the answers for 18,939 generated phrases:

- every combination of hedges, numbers, units and eras;
- 6,000 random ranges;
- 12,000 random sequences of 85 pieces, including `?`, a non-breaking space, `b.c.e.` variants and malformed spellings.

6,036 of those phrases are dated. The output is `upstreams-media` `media/free-text-dates.tsv`, SHA-256
`fa7afbc0…f939`. `FreeTextDatesSuite` matches **every one of the 18,939 answers**, as well as master's two
`KeyedParsersSuite` case lists. `MapDatesSuite` covers the four-digit rule.

In `plugins-media`:

- Smithsonian dates a record from its first readable `freetext.date` entry under master's six labels.
- LoC dates a map from `item.date`, else the first `item.dates` entry. It refuses `no date` and
  `made after <max-year> (may be in copyright)`. Otherwise it states public-domain rights: master's credit, the first
  contributor as author, and master's rights page.
- The rights page is the new plugin setting `licence-url` in `media-loc.conf`. Migration §6 has this as proposed.

`BuiltinImportOracleContract` now replays **all 22** builtin dry-run and import sections of `imports.txt` on both
twins. That includes:

- LoC: lines 495–550 and 1250–1311;
- Smithsonian: lines 689–749 and 1477–1543;
- their stored, table, link and check rows.

`ImportRows.builtins` compares every stored column of LoC and Smithsonian too. The fixture's Smithsonian key is
revealed only for `api.si.edu`.

### S7: the maintenance gate and the bulk refusal

`MediaJobRunner` now takes the composition's `maintenance.admission`. It holds a write lease around each execution, as
the ingest worker does. A lease refused while maintenance runs fails the job with that problem and imports nothing.
This covers import and cover jobs. Migration §6 has this as proposed.

- A new `MediaJobsContract` case runs on both twins and proves both the lease and the refusal. Both twins now pass
  14 cases.
- `ImportsSurfaceContract` compares the apply without a target with master's `## many, not as a job` sentence.

### S8: stored rows of the cover replays

On the Postgres twins, the Open Library and Calibre replays now compare every `assets`, `media_links` and
`media_checks` column of their provider with master's raw rows: `imports.txt` for `open-library` and `covers.txt` for
`calibre`. A provider-scoped comparison is used because the contract's world holds other pictures. The generated
instance label is normalised like the UUIDs, and an empty expectation fails the check. The in-memory twins keep the
service projection.

### Still open

- **S7:** restored-copy import write and latency equivalence.
- **S8:** restored-copy checks: ingest, re-OCR and note assets at density, and copy comparison.

Both wait for the restore that the owner deferred until disk allows.

### Verification

All runs use the pinned GraalVM 25.0.5.1, headless AWT, `HISTMERSION_TEST_DB_URL` on 127.0.0.1:55473 with `_test`
names, and `testOnly *`.

| check | result |
|---|---|
| root `Test/compile` | passed |
| `upstreams-media`, `plugins-media`, `plugin-testkit`, the six `media-*` parts, `architecture` and `server` | 310 suite runs, 2,193 cases; 4 failed, all in `server` (below) |
| the four failed server suites (`BackupOracleSuite`, `BundleImportReplaySuite`, `DataMergePlanReplaySuite`, `RestoreReplaySuite`) | `ToolMissing`: `pg_dump` was not on the sbt server's `PATH`. Rerun with the 55473 cluster's PostgreSQL binaries on `PATH`: 8 cases in 4 suites passed |
| `scripts/enforcement/format-check.sh` | canary rejected; every tracked source formatted and parseable |
| `ImportConventions.scala --check` | 13 + 4 + 3 changed files, none need changes |

The real converter was not opted in. No original answer, capture or contract snapshot was re-recorded, and no
enforcement file, dependency or native build changed.

## Open slices under the functional bar (2026-12-26)

A documentation audit at `next` `f37925be4d`; no code or test changed. Under the owner's decision of 2026-12-22
(`../roadmap.md`, "What parity means"; `../migration.md`, "Owner decisions of 2026-12-22") parity is functional:
every capability exists, no data is lost, research in flight continues. Master's recorded answers are scaffolding
(#626, retired by `../m12/oracle-retirement.md`) and restored-copy equivalence is replaced by M12 S1's functional
check on a restored copy (`../m12/plan.md` S1). Each item §1 still listed as open for S3, S6, S7, S8 and S10 is
classified as **met** (an existing test proves it), **dropped** (open only for exact equality) or a **real gap**
(capability or data safety); latency misses are **budget re-runs**, which M12 S1 measures and the owner accepts or
not. The media replays (`MediaOracleReadSuite`, `MediaLinkOracleSuite`, `MediaCardReplaySuite`, the three media write
replays, `MediaContributionSuite`, the import oracle contracts) are retired or converted: oracle-retirement §2.1–§2.4,
§2.8, §2.27, §2.45, §2.54, with the capability table in its §5.

| slice | item still open in §1 | class | evidence |
|---|---|---|---|
| S3 | links' contract on both twins: five target kinds, repeated deletion, conversion reconciliation, source/finding referrers, picture bookmarks | met | `AssetLinkServiceContract` (both twins: all five kinds, delete once, conversion refusal keeps links and figures, referrer rename/delete/rollback, bookmark identity through a rename), `PostgresAssetLinkServiceSuite` |
| S3 | REST and MCP reads/writes and the picture bookmark and library referrers oracle lines | dropped (replays); capability met | retired replays (§2.1, §2.2); `AssetLinkRoutesSuite`, `MediaReadRoutesSuite` (MCP) |
| S3 | migration §6 proposals unaccepted | met | accepted in bulk by the owner on 2026-12-20 (`../migration.md` §6) |
| S3 | the cold first list on a loaded host (158.6 ms, §45) | budget re-run | three quiet-host runs passed (§45); re-measured in M12 S1 |
| S6 | "met locally; no CI claim" | met | landed on `next`, CI green; `FreeTextDatesSuite` (all 18,939 master answers as a law over master's language), `MapDatesSuite`, the `plugins-media` parser suites, `BuiltinImportContract` (both twins); native is CI-proved by the `native` job |
| S7 | complete import reports, traces and final rows | met | `BuiltinImportContract` and `OwnImportContract` (both twins: a preview predicts its import and writes nothing, the import stores what it reports), `ImportsSurfaceContract`, `MediaImporterSuite` |
| S7 | progress, partial failure, checkpoint, cancellation/restart, maintenance | met | `MediaJobsContract` on both twins (`MediaJobsSuite`, `PostgresMediaJobsSuite`): 300-event import in eight parts with checkpoints, provider fault then the next job, pause/resume of the exact remaining targets, queued cancellation, restart recovery, the maintenance write lease and its refusal |
| S7 | restored-copy import write and latency comparison | dropped | copy equivalence; imports at density are in M12 S1's functional check. No owner data is at stake: an import adds provider pictures, and `MediaImporterSuite` proves a later rejection does not revoke a stored picture |
| S8 | covers, Open Library, illustration choice and licence filling | met | `AssetServiceContract` (both twins: cover runs, previews, checkpoints, the Calibre batch), `MediaWriteRoutesSuite`, `CoverChoiceSuite`, `AssetStoredRowSuite` |
| S8 | ingest, re-OCR and note-asset hooks | met | `ReocrSuite` (re-OCR keeps the enrichment), `ConvertedFiguresSuite`, `NoteRoundTripSuite`, `SourcePageSuite`; `RealConverterDbSuite` with the real converter |
| S8 | restored-copy checks and copy comparison | dropped | copy equivalence; ingest, re-OCR and note assets on a restored copy are in M12 S1's functional check |
| S10 | media-licence contribution, carried projections and merge decisions on both twins | met | delivered ("S10 contribution and S5d handoff"), executed by M8 S9 (M8 §62): `MediaMergeApplySuite`, `MediaCarriedContractSuite`, `AssetPlanSuite`, `DataMergeLawSuite` |
| S10 | each remaining exchange section assigned to M8 | dropped | the exchange sections were ledger credit for exact answers; M8's bundle and merge laws hold the capability |

**Counts.** Met 8, dropped 4, real gap 0, budget re-run 1. Media's data-safety paths (figures surviving a
refused write, a conversion, a referrer rename or delete, a merge) are each held by a two-twin contract above;
none relies on a retired replay.

Outside these slices and unchanged: S0 (no longer required), S4's large synthetic figures and S9's place cards (budget
re-runs), S5's CI/native proof, as `../milestone-status.md` records.

