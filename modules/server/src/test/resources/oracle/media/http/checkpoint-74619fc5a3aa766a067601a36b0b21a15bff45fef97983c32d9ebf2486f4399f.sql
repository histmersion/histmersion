SET session_replication_role = replica;



SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET transaction_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;











INSERT INTO public.agent_autopilot (id, enabled, changed_at, changed_by, paused, last_ensure_at, last_backup_at, last_lint_at, max_active_goals, scheduler_strategy, scheduler_by, scheduler_at, last_digest_at, drain_since, drain_by, drained_at) VALUES (true, false, '2026-12-13 21:36:12.802319+01', '', '{}', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL);














































































INSERT INTO public.places (id, label, kind, geom, period, source, properties, geom_clipped, uid, origin, dataset, updated_at, import_source, import_ref, import_version, start_unknown, site_type, site_type_checked_at, creator, created_at) VALUES ('zq_tell', 'Zqtell', 'site', '0101000020E6100000CDCCCCCCCC4C41400000000000004440', '[-1650,-1179)', NULL, NULL, NULL, '01a2711f-9822-79d4-8f23-474816c8c8b9', '01a2711f-92f3-7bae-9586-80a385da66a5', 'local', '2026-12-13 21:37:05.697494+01', NULL, NULL, NULL, false, NULL, NULL, '{"kind": "unattributed", "surface": "rest"}', '2026-01-02 04:04:05+01');
INSERT INTO public.places (id, label, kind, geom, period, source, properties, geom_clipped, uid, origin, dataset, updated_at, import_source, import_ref, import_version, start_unknown, site_type, site_type_checked_at, creator, created_at) VALUES ('zq_cove', 'Zqcove', 'site', '0101000020E61000000000000000C041409A99999999994340', '(,)', NULL, NULL, NULL, '01a2711f-982a-74ef-a7c0-bd40f1153a44', '01a2711f-92f3-7bae-9586-80a385da66a5', 'local', '2026-12-13 21:37:05.697494+01', NULL, NULL, NULL, false, NULL, NULL, '{"kind": "unattributed", "surface": "rest"}', '2026-01-02 04:04:05+01');



















































INSERT INTO public.instance (id, label, created_at, singleton) VALUES ('01a2711f-92f3-7bae-9586-80a385da66a5', NULL, '2026-12-13 21:37:04.370786+01', true);









INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-92f4-7f34-93d5-d55eec949df9', '2026-12-13 21:37:04.372956+01', '01a2711f-92f4-7fef-ac05-84814d87f845', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:04.372956Z", "id": "01a2711f-92f4-7f34-93d5-d55eec949df9", "what": {"Written": {"keys": ["01a2711f-92f3-7bae-9586-80a385da66a5"], "rows": 1, "table": "instance", "change": "Update"}}, "actor": "Database", "label": null, "trace": "01a2711f-92f4-7fef-ac05-84814d87f845", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('019b7ca9-8c88-7492-8bf2-8278fa35445b', '2026-01-02 04:04:05+01', '019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc', NULL, 'RequestAnswered', false, '{request:019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc}', '{"at": "2026-01-02T03:04:05.000000Z", "id": "019b7ca9-8c88-7492-8bf2-8278fa35445b", "what": {"RequestAnswered": {"ms": 13, "client": "127.0.0.1", "method": "POST", "search": null, "status": 200, "operation": "/api/places/import"}}, "actor": "Client", "label": null, "trace": "019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc", "subjects": [{"Request": {"key": "019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-9829-75a6-8c97-619d2728fc2c', '2026-12-13 21:37:05.705359+01', '019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:05.705359Z", "id": "01a2711f-9829-75a6-8c97-619d2728fc2c", "what": {"Written": {"keys": ["1"], "rows": 1, "table": "place_footprints", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-982a-7300-82e4-ed40d6dc5d4a', '2026-12-13 21:37:05.70619+01', '019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:05.706190Z", "id": "01a2711f-982a-7300-82e4-ed40d6dc5d4a", "what": {"Written": {"keys": ["zq_tell"], "rows": 1, "table": "places", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-982a-7a30-a841-144dcfd2b00d', '2026-12-13 21:37:05.706638+01', '019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:05.706638Z", "id": "01a2711f-982a-7a30-a841-144dcfd2b00d", "what": {"Written": {"keys": ["2"], "rows": 1, "table": "place_footprints", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-982a-7b82-afbd-15524e013db3', '2026-12-13 21:37:05.706719+01', '019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:05.706719Z", "id": "01a2711f-982a-7b82-afbd-15524e013db3", "what": {"Written": {"keys": ["zq_cove"], "rows": 1, "table": "places", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-982d-7236-bc90-845e04404653', '2026-12-13 21:37:05.709142+01', '019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:05.709142Z", "id": "01a2711f-982d-7236-bc90-845e04404653", "what": {"Written": {"keys": [], "rows": 1, "table": "place_names", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-982d-7541-883c-c2fa8aa830e5', '2026-12-13 21:37:05.70933+01', '019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:05.709330Z", "id": "01a2711f-982d-7541-883c-c2fa8aa830e5", "what": {"Written": {"keys": [], "rows": 1, "table": "place_names", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc", "subjects": []}');


















INSERT INTO public.map_changes (id, grp, weight) VALUES (1, 'places', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (2, 'media', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (3, 'events', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (4, 'corpus', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (5, 'places', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (6, 'places', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (7, 'undated', 1);

































INSERT INTO public.place_footprints (id, place_id, role, geom, period, certainty, accuracy_m, citekey) VALUES (1, 'zq_tell', 'extent', '0101000020E6100000CDCCCCCCCC4C41400000000000004440', '[-1650,-1179)', 'approximate', NULL, NULL);
INSERT INTO public.place_footprints (id, place_id, role, geom, period, certainty, accuracy_m, citekey) VALUES (2, 'zq_cove', 'extent', '0101000020E61000000000000000C041409A99999999994340', '(,)', 'approximate', NULL, NULL);






INSERT INTO public.place_names (place_id, name, lang, period, manual, import_source, import_ref, import_version, citation) VALUES ('zq_tell', 'Zqtell', '', '(,)', false, '', '', NULL, NULL);
INSERT INTO public.place_names (place_id, name, lang, period, manual, import_source, import_ref, import_version, citation) VALUES ('zq_cove', 'Zqcove', '', '(,)', false, '', '', NULL, NULL);

























































INSERT INTO public.ui_seen (board, seen_at) VALUES ('goals', '2026-12-13 21:36:12.802319+01');
INSERT INTO public.ui_seen (board, seen_at) VALUES ('tasks', '2026-12-13 21:36:12.802319+01');
INSERT INTO public.ui_seen (board, seen_at) VALUES ('approvals', '2026-12-13 21:36:12.802319+01');
INSERT INTO public.ui_seen (board, seen_at) VALUES ('acquire', '2026-12-13 21:36:12.802319+01');
INSERT INTO public.ui_seen (board, seen_at) VALUES ('log', '2026-12-13 21:36:12.802319+01');












SELECT pg_catalog.setval('public.acquire_attempts_id_seq', 1, false);



SELECT pg_catalog.setval('public.approvals_id_seq', 1, false);



SELECT pg_catalog.setval('public.article_versions_id_seq', 1, false);



SELECT pg_catalog.setval('public.asset_links_id_seq', 1, false);



SELECT pg_catalog.setval('public.attestations_id_seq', 1, false);



SELECT pg_catalog.setval('public.corrections_id_seq', 1, false);



SELECT pg_catalog.setval('public.land_id_seq', 1, false);



SELECT pg_catalog.setval('public.log_writes_seq_seq', 7, true);



SELECT pg_catalog.setval('public.manager_events_id_seq', 1, false);



SELECT pg_catalog.setval('public.manager_hints_id_seq', 1, false);



SELECT pg_catalog.setval('public.manager_items_id_seq', 1, false);



SELECT pg_catalog.setval('public.map_changes_id_seq', 7, true);



SELECT pg_catalog.setval('public.place_footprints_id_seq', 2, true);



SELECT pg_catalog.setval('public.plan_quota_refreshes_id_seq', 1, false);



SELECT pg_catalog.setval('public.queue_items_id_seq', 1, false);



SELECT pg_catalog.setval('public.source_candidates_id_seq', 1, false);




