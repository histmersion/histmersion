# M8 S8 remaining import sections

The original handoff named 159 unproved sections. At the start of this lane, 51 of them already had execution credit from S13: 108 remained `notYet`, with 87 of 195 S8 sections `same`. The immutable answer hashes and section IDs are unchanged.

The list below preserves all 159 handoff sections, grouped by answer and scenario. An initial `same` means the section was already proved before this lane.

| Scenario group | Handoff sections | Unproved at lane start |
|---|---:|---:|
| Mixed import result, complete rows and global tables | 56 | 5 |
| Library shared import, empty whole import and incremental import | 27 | 27 |
| Research shared import, empty whole import and incremental import | 23 | 23 |
| Catalogue corrections after import and incremental copy | 24 | 24 |
| Separate empty catalogue import and auxiliary rows | 17 | 17 |
| Media empty import and incremental copy, including originals | 12 | 12 |
| Total | 159 | 108 |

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
