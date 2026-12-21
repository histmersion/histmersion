# M8 S8 remaining import sections

The original handoff named 159 unproved sections. At the start of this lane, 51 of them already had execution credit from S13: 108 remained `notYet`, with 87 of 195 S8 sections `same`. The immutable answer hashes and section IDs are unchanged.

The list below preserves all 159 handoff sections, grouped by answer and scenario. An initial `same` means the section was already proved before this lane.

| Scenario group | Handoff sections | Unproved at lane start |
|---|---:|---:|
| Mixed import result, complete rows and global tables | 56 | 5 |
| Library shared import into home and inc (`273`) | 1 | 1 |
| Library whole import into an empty collection (`1434`–`1520`) | 13 | 13 |
| Library incremental import (`1522`–`1608`) | 13 | 13 |
| Research shared import into home and inc (`573`) | 1 | 1 |
| Research whole import into an empty collection (`1310`–`1395`) | 11 | 11 |
| Research incremental import (`1396`–`1469`) | 11 | 11 |
| Catalogue correction at home after import (`149`) | 1 | 1 |
| Catalogue correction at cat after import (`834`) | 1 | 1 |
| Catalogue incremental copy (`4363`–`4538`) | 22 | 22 |
| Separate empty catalogue import and auxiliary rows | 17 | 17 |
| Media empty import and home rows, including originals (`43`–`148`) | 6 | 6 |
| Media incremental copy, including originals (`780`–`850`) | 6 | 6 |
| Total | 159 | 108 |

At completion, all 159 handoff sections are exercised: 144 are `same` and 15 are `accepted` controlled
comparisons. Across all 195 S8 sections, the counts move from 87 `same` / 108 `notYet` to 180 `same` /
15 `accepted` / 0 `notYet`. Across the complete M8 ledger, they move from 1,015 `same` / 879 `notYet`
to 1,108 `same` / 15 `accepted` / 771 `notYet`. Those 771 sections belong to other slices.

| Scenario group | Newly same | Accepted differences | Still unproved |
|---|---:|---:|---:|
| Mixed import result and global tables | 0 | 5 | 0 |
| Library shared, empty whole and incremental imports | 24 | 3 | 0 |
| Research shared, empty whole and incremental imports | 20 | 3 | 0 |
| Catalogue corrections and incremental copy | 23 | 1 | 0 |
| Separate empty catalogue import | 16 | 1 | 0 |
| Media empty import and incremental copy | 10 | 2 | 0 |
| Total | 93 | 15 | 0 |

## Proof bindings and differences

`FrozenImportReplay` starts next's production HTTP server on an isolated test database for each recorded
receiver. It imports the original captured archive bytes, compares complete result sections, queries every
frozen table projection, and downloads exported originals to compare their bytes. Whole and incremental
receivers stay separate. Every repeated import must leave the raw projected rows unchanged; clocks present
in a projection are compared without normalization. The shared library and research result sections each
contain two replies; both replies are compared together as one complete frozen block.

`LibraryBundleReplaySuite`, `ResearchBundleReplaySuite`, `CatalogueBundleReplaySuite` and
`MediaBundleReplaySuite` bind their own scenarios. `CatalogueReplaySuite` also serves cat's original
correction request against the native setup. `MediaApplyReplaySuite` checks the earlier S8 home-row sections
independently against its final state. The mixed import uses `DataMergePlanReplaySuite` and the existing
`BundleImportReplaySuite` / `BundleImportRowsSuite` projections.

No frozen answer, archive, section hash, dependency or artifact hash was changed. `same` still requires
the original complete section bytes. `accepted` requires the scenario's controlled comparison and is
explicitly refused by `DataOracle.replay`; it cannot acquire exact hash credit.

| Accepted section IDs | Controlled difference | Migration §6 |
|---|---|---|
| `data/import.txt:1`; `library/exchange.txt:273`, `:1434`, `:1522`; `research/exchange.txt:573`, `:1310`, `:1396`; `catalogue/data.txt:353`; `catalogue/exchange.txt:4363`; `media/exchange.txt:43`, `:780` | Require `ok: true`, then compare the entire remaining frozen result | Existing shared import verdict row |
| `data/import.txt:204` | Original migration history plus only V117 | Existing owner decision for V117 |
| `data/import.txt:220` | Each group's total map weight is exactly one less than master's coordinated import; compaction may combine rows | Existing coordinated map-change and compaction rows |
| `data/import.txt:263` | Only absent `report.mergeId` differs from master's explicit null; compare the entire completed row | Existing strict stored-JSON row |
| `data/import.txt:293` | The derived undated-site cache is populated by upkeep | Existing derived-cache row |

## Production fixes and lasting laws

- Carried source removal no longer writes a second receiver deletion log. Manual deletion still logs.
  `CarriedSourceContractSuite` checks both storage twins.
- Research import drops only newly generated duplicate preimages already represented by an incoming
  retained version; versions present before the import remain intact.
- Unchanged media content can still carry a newer update clock. Counts remain unchanged and no extra
  original is published. This intentional difference has a new accepted migration row.
- Catalogue remembers an alias generation rejected by a name collision. The first import's later removal
  of the occupant cannot make a repeat install that rejected alias. A newer alias generation can revive it.
  The new local removal clocks, targets and receiver origin are checked separately, including raw clock
  stability on repeat. This intentional difference has a new accepted migration row.

`ImportCompositionSuite` creates its own mixed source, article, catalogue, media and queue state through
production HTTP, including later updates, renames and deletion. It asserts import-twice equals import-once
and whole-then-since equals the final whole import, comparing every carried entity and original byte.
It consumes no frozen oracle input and remains after cut-over. `PlanMergeSuite` retains associative and
idempotent alias-omission composition checks over 64 combinations.

## Commit ownership

Each scenario commit updates only its ledger sections and the shared proof registry/count assertions.
The immutable answer files remain outside every commit.

| Commit | Subject | Files belonging to the step |
|---|---|---|
| `c9be35ba20` | Inventory the remaining S8 import replay sections | This document's initial 159-section inventory |
| `8e6d4aeb51` | Preserve carried state across whole and since imports | `SourceService.scala`, `CarriedSourceContractSuite.scala`, `ResearchImports.scala`, `MediaImports.scala`, `ImportCompositionSuite.scala`; media-clock migration row |
| `6eb4b8c2d5` | Prove the separate empty catalogue import | `FrozenImportReplay.scala`, `CatalogueBundleReplaySuite.scala`, `DataOracle.scala`, `DataOracleSuite.scala`, `ledger.jsonl` |
| `cfa807de36` | Keep rejected catalogue aliases stable across replay | `CatalogueImports.scala`, `CatalogueRelations.scala`, `CataloguePlan.scala`, `PlanMerge.scala`, `PlanMergeSuite.scala`, `ImportWiring.scala`, `CatalogueReplaySuite.scala`, catalogue bundle suite, shared registry/counts and ledger; alias-clock migration row |
| `821677ae33` | Prove library shared whole and incremental imports | `LibraryBundleReplaySuite.scala`, shared registry/counts and ledger |
| `e89a85658d` | Prove research shared whole and incremental imports | `ResearchBundleReplaySuite.scala`, shared registry/counts and ledger |
| `e1db4f91c9` | Prove media empty and incremental imports with originals | `MediaBundleReplaySuite.scala`, `MediaApplyReplaySuite.scala`, shared registry/counts and ledger |
| `142873b8e4` | Account for accepted mixed import result differences | `DataMergePlanReplaySuite.scala`, shared registry/counts and ledger |
| Final evidence | Record the completed S8 import proof coverage | This document and `rewrite/m8/acceptance.md` |

## Validation

| Check | Result |
|---|---|
| Seven server replay/law suites | 11 tests passed, none cached |
| `CarriedSourceContractSuite` | 6 tests passed on the memory and PostgreSQL twins |
| Source-service regression contracts | 50 memory tests and 51 PostgreSQL tests passed |
| Existing mixed bundle import/rows and library/research apply replays | 4 suites, 7 tests passed |
| `architecture/testOnly *` | 13 suites, 26 tests passed, none cached |
| Root `Test/compile` | Passed |
| Fresh `server/Test/compile` after sbt reload | Passed; all 294 server test sources compiled |
| Fresh `DataOracleSuite` | 6 tests passed; final status registry, counts and pinned hashes checked |
| `PlanMergeSuite` and `MergePlannerSuite` | 16 tests passed, including the 64 omission-composition combinations |
| Format check | Every tracked Scala source formatted and parseable; malformed-source canary rejected |
| Import conventions | 21 changed Scala files inspected; no package/import changes required |
| Gitleaks over `origin/next..HEAD` | Passed; no leaks |

The broader `DataMergePlanReplaySuite` run has 2 passing tests and 1 environmental failure:
`munit.ComparisonFailException` at `DataMergePlanReplaySuite.scala:1150`. About's storage comparison expects
an empty `hints` array but the shared machine correctly reports `Low disk space` with 9.0 GB free, below
the frozen fixture's 10 GB floor. The S8 mixed-import result and all controlled global-row comparisons
passed before that unrelated storage assertion. No hint was discarded and no frozen answer was changed.
This prevents claiming a completely green broader harness run. CI and native image checks were not run.

## Reading the frozen scenarios

Master renders the tables after the scenario's operations, even when their heading appears earlier in the
answer. Media's `# its rows` is the same post-apply home state as `# home's rows`; the native media apply replay
compares both sections independently. The separate empty catalogue import's rows include request 455's later
home edit. Its identity labels come from cat's later bundle (request 454): for example the imported `zz_port`
row is labelled `place:zz_harbour`, and the still-present fire is labelled `tombstone:event`. These labels change
only comparison names; the receiver is built by importing request 447's archive and replaying request 455.
Cat's own correction uses the native catalogue replay's original writes, rather than an import, because local
correction numbers allocated during an import differ from the sender's original numbers.

## data/import.txt (56 sections)

| Section ID | Frozen heading | Initial status |
|---|---|---|
| `data/import.txt:1` | `# the result` | notYet |
| `data/import.txt:145` | `# the rows` | same |
| `data/import.txt:146` | `## acquire_attempts 0 rows` | same |
| `data/import.txt:147` | `## agent_allowances 0 rows` | same |
| `data/import.txt:148` | `## agent_autopilot 1 rows` | same |
| `data/import.txt:150` | `## agent_leases 0 rows` | same |
| `data/import.txt:151` | `## agent_managers 0 rows` | same |
| `data/import.txt:152` | `## agent_messages 0 rows` | same |
| `data/import.txt:153` | `## agent_role_chains 0 rows` | same |
| `data/import.txt:154` | `## agent_role_fallthrough 0 rows` | same |
| `data/import.txt:155` | `## agent_state 0 rows` | same |
| `data/import.txt:156` | `## agent_steps 0 rows` | same |
| `data/import.txt:158` | `## approvals 0 rows` | same |
| `data/import.txt:160` | `## article_critique_reasons 0 rows` | same |
| `data/import.txt:179` | `## bookmarks 0 rows` | same |
| `data/import.txt:180` | `## candidate_watches 0 rows` | same |
| `data/import.txt:181` | `## corrections 0 rows` | same |
| `data/import.txt:188` | `## event_import_parts 0 rows` | same |
| `data/import.txt:189` | `## event_link_candidates 0 rows` | same |
| `data/import.txt:190` | `## event_link_checks 0 rows` | same |
| `data/import.txt:204` | `## flyway_schema_history 7 rows` | notYet |
| `data/import.txt:205` | `## gazetteer_sources 0 rows` | same |
| `data/import.txt:207` | `## goal_focus 0 rows` | same |
| `data/import.txt:208` | `## goal_links 0 rows` | same |
| `data/import.txt:209` | `## goal_schedules 0 rows` | same |
| `data/import.txt:212` | `## instance 1 rows` | same |
| `data/import.txt:214` | `## jobs 0 rows` | same |
| `data/import.txt:215` | `## land 0 rows` | same |
| `data/import.txt:216` | `## manager_events 0 rows` | same |
| `data/import.txt:217` | `## manager_hint_uses 0 rows` | same |
| `data/import.txt:218` | `## manager_hints 0 rows` | same |
| `data/import.txt:219` | `## manager_items 0 rows` | same |
| `data/import.txt:220` | `## map_changes 9 rows` | notYet |
| `data/import.txt:230` | `## media_checks 0 rows` | same |
| `data/import.txt:231` | `## media_links 0 rows` | same |
| `data/import.txt:232` | `## merge_decisions 0 rows` | same |
| `data/import.txt:233` | `## merge_ledger 28 rows` | same |
| `data/import.txt:262` | `## merge_sessions 0 rows` | same |
| `data/import.txt:263` | `## merges 1 rows` | notYet |
| `data/import.txt:265` | `## notes 0 rows` | same |
| `data/import.txt:269` | `## place_descriptions 0 rows` | same |
| `data/import.txt:275` | `## place_overrides 0 rows` | same |
| `data/import.txt:277` | `## place_removals 0 rows` | same |
| `data/import.txt:281` | `## plan_pools 0 rows` | same |
| `data/import.txt:282` | `## plan_quota_readings 0 rows` | same |
| `data/import.txt:283` | `## plan_quota_refreshes 0 rows` | same |
| `data/import.txt:289` | `## read_marks 0 rows` | same |
| `data/import.txt:290` | `## retraction_watch 0 rows` | same |
| `data/import.txt:291` | `## review_ledgers 0 rows` | same |
| `data/import.txt:292` | `## seed_versions 0 rows` | same |
| `data/import.txt:293` | `## site_undated_build 0 rows` | notYet |
| `data/import.txt:294` | `## site_undated_cells 0 rows` | same |
| `data/import.txt:298` | `## source_candidates 0 rows` | same |
| `data/import.txt:307` | `## spatial_ref_sys 8500 rows, 1393192e4e6499f0` | same |
| `data/import.txt:311` | `## ui_seen 5 rows` | same |
| `data/import.txt:320` | `## upstream_quota 0 rows` | same |

## library/exchange.txt (27 sections)

| Section ID | Frozen heading | Initial status |
|---|---|---|
| `library/exchange.txt:273` | `# home and inc imported lib` | notYet |
| `library/exchange.txt:1434` | `# the whole bundle imported into an empty collection` | notYet |
| `library/exchange.txt:1490` | `## sources 5 rows` | notYet |
| `library/exchange.txt:1496` | `## source_aliases 1 rows` | notYet |
| `library/exchange.txt:1498` | `## source_chunks 3 rows` | notYet |
| `library/exchange.txt:1502` | `## source_identifiers 2 rows` | notYet |
| `library/exchange.txt:1505` | `## findings 4 rows` | notYet |
| `library/exchange.txt:1510` | `## finding_places 0 rows` | notYet |
| `library/exchange.txt:1511` | `## edges 1 rows` | notYet |
| `library/exchange.txt:1513` | `## unresolved_edges 2 rows` | notYet |
| `library/exchange.txt:1516` | `## assessments 0 rows` | notYet |
| `library/exchange.txt:1517` | `## tombstones 1 rows` | notYet |
| `library/exchange.txt:1519` | `## uid_aliases 0 rows` | notYet |
| `library/exchange.txt:1520` | `## queue_items 1 rows` | notYet |
| `library/exchange.txt:1522` | `# the part since imported into inc` | notYet |
| `library/exchange.txt:1578` | `## sources 5 rows` | notYet |
| `library/exchange.txt:1584` | `## source_aliases 1 rows` | notYet |
| `library/exchange.txt:1586` | `## source_chunks 3 rows` | notYet |
| `library/exchange.txt:1590` | `## source_identifiers 2 rows` | notYet |
| `library/exchange.txt:1593` | `## findings 4 rows` | notYet |
| `library/exchange.txt:1598` | `## finding_places 0 rows` | notYet |
| `library/exchange.txt:1599` | `## edges 1 rows` | notYet |
| `library/exchange.txt:1601` | `## unresolved_edges 2 rows` | notYet |
| `library/exchange.txt:1604` | `## assessments 0 rows` | notYet |
| `library/exchange.txt:1605` | `## tombstones 1 rows` | notYet |
| `library/exchange.txt:1607` | `## uid_aliases 0 rows` | notYet |
| `library/exchange.txt:1608` | `## queue_items 1 rows` | notYet |

## research/exchange.txt (23 sections)

| Section ID | Frozen heading | Initial status |
|---|---|---|
| `research/exchange.txt:573` | `# home and inc imported lib` | notYet |
| `research/exchange.txt:1310` | `# the whole bundle imported into an empty collection` | notYet |
| `research/exchange.txt:1366` | `## articles 4 rows` | notYet |
| `research/exchange.txt:1371` | `## article_versions 2 rows` | notYet |
| `research/exchange.txt:1374` | `## article_links 7 rows` | notYet |
| `research/exchange.txt:1382` | `## article_aliases 1 rows` | notYet |
| `research/exchange.txt:1384` | `## article_critique_reasons 0 rows` | notYet |
| `research/exchange.txt:1386` | `## alias_tombstones 0 rows` | notYet |
| `research/exchange.txt:1387` | `## tombstones 0 rows` | notYet |
| `research/exchange.txt:1388` | `## uid_aliases 0 rows` | notYet |
| `research/exchange.txt:1389` | `## sources 5 rows` | notYet |
| `research/exchange.txt:1395` | `## source_aliases 0 rows` | notYet |
| `research/exchange.txt:1396` | `# the part since imported into inc` | notYet |
| `research/exchange.txt:1441` | `## articles 4 rows` | notYet |
| `research/exchange.txt:1446` | `## article_versions 2 rows` | notYet |
| `research/exchange.txt:1449` | `## article_links 7 rows` | notYet |
| `research/exchange.txt:1457` | `## article_aliases 0 rows` | notYet |
| `research/exchange.txt:1458` | `## article_critique_reasons 0 rows` | notYet |
| `research/exchange.txt:1460` | `## alias_tombstones 0 rows` | notYet |
| `research/exchange.txt:1461` | `## tombstones 0 rows` | notYet |
| `research/exchange.txt:1462` | `## uid_aliases 0 rows` | notYet |
| `research/exchange.txt:1463` | `## sources 5 rows` | notYet |
| `research/exchange.txt:1469` | `## source_aliases 0 rows` | notYet |

## catalogue/exchange.txt (24 sections)

| Section ID | Frozen heading | Initial status |
|---|---|---|
| `catalogue/exchange.txt:149` | `== home: imported event corrected` | notYet |
| `catalogue/exchange.txt:834` | `== cat: imported event corrected` | notYet |
| `catalogue/exchange.txt:4363` | `# the changes since the shared history imported into a copy` | notYet |
| `catalogue/exchange.txt:4443` | `# the copy's rows` | notYet |
| `catalogue/exchange.txt:4444` | `## places 9 rows` | notYet |
| `catalogue/exchange.txt:4454` | `## place_names 13 rows` | notYet |
| `catalogue/exchange.txt:4468` | `## place_relations 7 rows` | notYet |
| `catalogue/exchange.txt:4476` | `## place_links 0 rows` | notYet |
| `catalogue/exchange.txt:4477` | `## place_types 0 rows` | notYet |
| `catalogue/exchange.txt:4478` | `## place_aliases 3 rows` | notYet |
| `catalogue/exchange.txt:4482` | `## periods 8 rows` | notYet |
| `catalogue/exchange.txt:4491` | `## events 8 rows` | notYet |
| `catalogue/exchange.txt:4500` | `## event_aliases 2 rows` | notYet |
| `catalogue/exchange.txt:4503` | `## event_datings 1 rows` | notYet |
| `catalogue/exchange.txt:4505` | `## event_edges 1 rows` | notYet |
| `catalogue/exchange.txt:4507` | `## event_participants 1 rows` | notYet |
| `catalogue/exchange.txt:4509` | `## event_catalogue 1 rows` | notYet |
| `catalogue/exchange.txt:4511` | `## event_link_candidates 2 rows` | notYet |
| `catalogue/exchange.txt:4514` | `## event_link_checks 2 rows` | notYet |
| `catalogue/exchange.txt:4517` | `## corrections 2 rows` | notYet |
| `catalogue/exchange.txt:4520` | `## attestations 5 rows` | notYet |
| `catalogue/exchange.txt:4526` | `## finding_places 10 rows` | notYet |
| `catalogue/exchange.txt:4537` | `## uid_aliases 0 rows` | notYet |
| `catalogue/exchange.txt:4538` | `## tombstones 4 rows` | notYet |

## catalogue/data.txt (17 sections)

| Section ID | Frozen heading | Initial status |
|---|---|---|
| `catalogue/data.txt:353` | `# imported into an empty collection` | notYet |
| `catalogue/data.txt:443` | `## places 8 rows` | notYet |
| `catalogue/data.txt:452` | `## place_names 12 rows` | notYet |
| `catalogue/data.txt:465` | `## place_relations 9 rows` | notYet |
| `catalogue/data.txt:475` | `## place_aliases 2 rows` | notYet |
| `catalogue/data.txt:478` | `## place_overrides 0 rows` | notYet |
| `catalogue/data.txt:479` | `## periods 6 rows` | notYet |
| `catalogue/data.txt:486` | `## events 5 rows` | notYet |
| `catalogue/data.txt:492` | `## event_aliases 1 rows` | notYet |
| `catalogue/data.txt:494` | `## event_datings 1 rows` | notYet |
| `catalogue/data.txt:496` | `## event_edges 1 rows` | notYet |
| `catalogue/data.txt:498` | `## event_participants 1 rows` | notYet |
| `catalogue/data.txt:500` | `## event_catalogue 1 rows` | notYet |
| `catalogue/data.txt:504` | `## corrections 2 rows` | notYet |
| `catalogue/data.txt:507` | `## attestations 3 rows` | notYet |
| `catalogue/data.txt:511` | `## finding_places 11 rows` | notYet |
| `catalogue/data.txt:523` | `## tombstones 3 rows` | notYet |

## media/exchange.txt (12 sections)

| Section ID | Frozen heading | Initial status |
|---|---|---|
| `media/exchange.txt:43` | `# imported into an empty collection` | notYet |
| `media/exchange.txt:132` | `# its rows` | notYet |
| `media/exchange.txt:133` | `## assets 6 rows` | notYet |
| `media/exchange.txt:140` | `## asset_links 6 rows` | notYet |
| `media/exchange.txt:147` | `## media_links 0 rows` | notYet |
| `media/exchange.txt:148` | `## media_checks 0 rows` | notYet |
| `media/exchange.txt:780` | `# the changes since the shared history imported into a copy` | notYet |
| `media/exchange.txt:836` | `# the copy's rows` | notYet |
| `media/exchange.txt:837` | `## assets 5 rows` | notYet |
| `media/exchange.txt:843` | `## asset_links 5 rows` | notYet |
| `media/exchange.txt:849` | `## media_links 0 rows` | notYet |
| `media/exchange.txt:850` | `## media_checks 0 rows` | notYet |
