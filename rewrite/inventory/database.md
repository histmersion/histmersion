# Database: schema, stored shapes, live volumes

Sources: `modules/db/src/main/resources/db/migration/V109__schema.sql` … `V116__record_creators_required.sql` (master
`4bbd94b98`), `architecture/migrations.tsv` (the SHA-256 pins of the applied files, G93), and two read-only queries on
the live database on 2026-12-04 (`flyway_schema_history`, `pg_class` sizes).

## Migrations

| version | file | pinned sha256 (first 12) | live? |
|---|---|---|---|
| 109 | `V109__schema.sql` (the squash of 2026-11-02, `pg_dump --schema-only`) | `2e4fdc1fc6ff` | yes (baseline) |
| 110 | `V110__problems_as_entries.sql` | `f4fbd9f459b1` | yes |
| 111 | `V111__structured_log.sql` | `dbca31b4856a` | yes |
| 112 | `V112__acquire_attempts.sql` | `0cf3ac81192d` | yes |
| 113 | `V113__queue_creator_actor.sql` | `ddf236cd2458` | yes |
| 115 | `V115__record_creators.sql` | `7fdf7a46d284` | **not yet** |
| 116 | `V116__record_creators_required.sql` | `196ec271c5ba` | **not yet** |

The live database is at **V113**; master carries V115 and V116 (no V114 exists; the next free number is V117). The
squash replaced an older chain's history with a baseline at 109 (`Migrate.squashHistory`). Flyway reads migrations
from a generated `db/migration/index.txt` because class-path scanning fails under native-image.

## Extensions, functions, triggers, view

- [ ] extensions: `postgis`, `pg_trgm`, `btree_gist`
- [ ] functions (27 public): `clip_to_land`, `events_follow_corrections`, `histmersion_authors_text`,
      `histmersion_doi_key`, `histmersion_grid_centre`, `histmersion_importing`, `histmersion_instance_id`,
      `histmersion_log_count`, `histmersion_log_counted`, `histmersion_log_counts_on`, `histmersion_log_write`,
      `histmersion_log_writes_on`, `histmersion_map_changed`, `histmersion_place_key`,
      `histmersion_sync_source_identifiers`, `histmersion_tombstone`, `histmersion_touch_event`, `histmersion_touch_goal`,
      `histmersion_touch_place`, `histmersion_touch_source_of_edge`, `histmersion_touch_updated_at`, `histmersion_trace`,
      `histmersion_undated_changed`, `histmersion_untombstone`, `places_apply_override`, `places_clip_to_land`,
      `places_sync_extent_footprint` (+ three `pg_temp` helpers used only inside V110)
- [ ] 70 triggers: tombstone/untombstone on every carried kind, `touch_updated_at`, map-change and undated-cell
      maintenance, the place override/clip/footprint chain, source-identifier sync, edge/goal/place touch
- [ ] view `findings_flat`; generated column `sources.tsv` (weighted full-text)

## Tables (92) by owner

| owner | tables |
|---|---|
| automation | `agent_allowances` `agent_autopilot` `agent_leases` `agent_managers` `agent_messages` `agent_role_chains` `agent_role_fallthrough` `agent_state` `agent_steps` `approvals` `manager_events` `manager_hint_uses` `manager_hints` `manager_items` `plan_pools` `plan_quota_readings` `plan_quota_refreshes` `goals` `goal_aliases` `goal_focus` `goal_links` `goal_schedules` `queue_items` (tasks, log) |
| catalogue | `places` `place_aliases` `place_descriptions` `place_footprints` `place_links` `place_names` `place_overrides` `place_relations` `place_removals` `place_types` `gazetteer_sources` `land` `periods` `seed_versions` `events` `event_aliases` `event_catalogue` `event_datings` `event_edges` `event_import_parts` `event_link_candidates` `event_link_checks` `event_participants` `corrections` `attestations` `site_undated_build` `site_undated_cells` `map_changes` |
| media | `assets` `asset_links` `media_links` `media_checks` |
| library | `sources` `source_aliases` `source_chunks` `source_identifiers` `source_candidates` `findings` `finding_places` `edges` `unresolved_edges` `assessments` `retraction_watch` `candidate_watches` `acquire_checks` `acquire_attempts` `upstream_quota` `queue_items` (acquire) |
| research | `articles` `article_aliases` `article_critique_reasons` `article_links` `article_versions` `review_ledgers` |
| personal | `bookmarks` `notes` `read_marks` `ui_seen` (one mark per board, not per person, until accounts add its owner) |
| util.data | `merges` `merge_decisions` `merge_ledger` `merge_sessions` |
| util.jobs | `jobs` |
| util.identity | `instance` `uid_aliases` `tombstones` `alias_tombstones` |
| util.log | `log_events` `log_counts` `log_writes` |

Every carried record has `uid uuid DEFAULT uuidv7()` and `origin uuid DEFAULT histmersion_instance_id()` (record
identity across collections); deep time is `int8range` (`[a,b]` read back as `upper − 1`); geometry crosses as WKT;
`text[]` as real arrays (AGENTS.md "Magnum / SQL conventions").

## Stored JSON shapes (jsonb columns, 31) — each needs its own stored type (G91)

`acquire_attempts.answers` `acquire_attempts.failure` `acquire_attempts.oa` `agent_allowances.limits`
`agent_managers.config` `agent_managers.cursor` `agent_state.value` `agent_steps.output` `agent_steps.would_write`
`approvals.proposal` `articles.coverage_filter` `articles.coverage_reasons` `assessments.notices`
`corrections.upstream_now` `corrections.upstream_value` `corrections.value` `event_catalogue.record`
`event_link_candidates.passages` `goals.plan` `jobs.detail` `jobs.params` `jobs.result` `log_events.event`
`manager_hints.effect` `manager_items.hold` `manager_items.state` `merge_sessions.resolutions` `merges.report`
`merges.resolutions` `places.properties` `review_ledgers.ledger`

Problem entries `{"group","case","data","text"}` are stored in `jobs.error`, `agent_steps.error`,
`candidate_watches.last_error`, `plan_pools.refusal` and inside stored records; former cases are read through
`Answer.translations`, and `ReadBackSuite` reads every entry of the frozen `problem-entries-v1.json` (ADR 0030).
`agent_state.value` is free JSON by contract (an agent's scratch store). Creators (`domain.Creator`, ADR 0029) are
stored documents on every created record since V113/V115.

## Live volumes (2026-12-04, `pg_class`)

| table | rows (estimate) | size |
|---|---:|---:|
| place_names | 17.8 M | 7.2 GB |
| assets | 25.7 k | 6.1 GB (bytea) |
| places | 1.82 M | 2.3 GB |
| source_chunks | 137 k | 1.2 GB |
| place_links | 2.65 M | 1.1 GB |
| place_footprints | 1.82 M | 0.8 GB |
| agent_messages | 699 k | 0.8 GB |
| log_events | 964 k | 0.6 GB |
| finding_places | 1.75 M | 0.5 GB |
| agent_steps | 126 k | 0.5 GB |
| sources | 1,344 | 0.25 GB |
| articles | 1,315 | 46 MB |

These sizes decide the migration strategy (`../migration.md`): no copy of the data between schemas, the new app opens
the same database.
