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

































































































































INSERT INTO public.instance (id, label, created_at, singleton) VALUES ('01a2711e-cfc5-7f0e-9439-f258a28b5c0c', NULL, '2026-12-13 21:36:14.404708+01', true);









INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711e-cfc7-73c6-9b77-935eb62f3d55', '2026-12-13 21:36:14.407242+01', '01a2711e-cfc7-7467-b9e7-11d5734c9762', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:36:14.407242Z", "id": "01a2711e-cfc7-73c6-9b77-935eb62f3d55", "what": {"Written": {"keys": ["01a2711e-cfc5-7f0e-9439-f258a28b5c0c"], "rows": 1, "table": "instance", "change": "Update"}}, "actor": "Database", "label": null, "trace": "01a2711e-cfc7-7467-b9e7-11d5734c9762", "subjects": []}');


















INSERT INTO public.map_changes (id, grp, weight) VALUES (1, 'places', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (2, 'media', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (3, 'events', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (4, 'corpus', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (5, 'places', 1);
































































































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



SELECT pg_catalog.setval('public.log_writes_seq_seq', 1, true);



SELECT pg_catalog.setval('public.manager_events_id_seq', 1, false);



SELECT pg_catalog.setval('public.manager_hints_id_seq', 1, false);



SELECT pg_catalog.setval('public.manager_items_id_seq', 1, false);



SELECT pg_catalog.setval('public.map_changes_id_seq', 5, true);



SELECT pg_catalog.setval('public.place_footprints_id_seq', 1, false);



SELECT pg_catalog.setval('public.plan_quota_refreshes_id_seq', 1, false);



SELECT pg_catalog.setval('public.queue_items_id_seq', 1, false);



SELECT pg_catalog.setval('public.source_candidates_id_seq', 1, false);




