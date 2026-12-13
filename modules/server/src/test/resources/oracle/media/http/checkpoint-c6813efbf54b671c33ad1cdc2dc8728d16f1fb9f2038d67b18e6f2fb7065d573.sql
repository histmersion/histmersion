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










































INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zqcal1998_hittite', NULL, 'Hittite Myths', '{}', NULL, NULL, 'unassessed', '{}', '{}', '{}', NULL, NULL, NULL, NULL, NULL, NULL, '5', NULL, '2026-12-13', '2026-12-13 21:37:02.262949+01', NULL, '01a2711f-8ab7-730c-921b-3e0f73cecf37', '01a2711f-8628-748f-90ca-1520f65cd5f5', NULL, '{"kind": "unknown"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zqcal1956_linear', NULL, 'Linear B', '{}', NULL, NULL, 'unassessed', '{}', '{}', '{}', NULL, NULL, NULL, NULL, NULL, NULL, '2', NULL, '2026-12-13', '2026-12-13 21:37:02.267472+01', NULL, '01a2711f-8abb-7862-b4f4-f34e87e66afb', '01a2711f-8628-748f-90ca-1520f65cd5f5', NULL, '{"kind": "unknown"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zqcal2019_tin', NULL, 'Tin', '{}', NULL, NULL, 'unassessed', '{}', '{}', '{}', NULL, NULL, NULL, NULL, NULL, NULL, '1', NULL, '2026-12-13', '2026-12-13 21:37:02.267916+01', NULL, '01a2711f-8abb-7fe7-bf85-61620a015ee5', '01a2711f-8628-748f-90ca-1520f65cd5f5', NULL, '{"kind": "unknown"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zqcal0000_gone', NULL, 'Gone', '{}', NULL, NULL, 'unassessed', '{}', '{}', '{}', NULL, NULL, NULL, NULL, NULL, NULL, '99', NULL, '2026-12-13', '2026-12-13 21:37:02.268419+01', NULL, '01a2711f-8abc-7746-9f9c-be080b1e0975', '01a2711f-8628-748f-90ca-1520f65cd5f5', NULL, '{"kind": "unknown"}');















INSERT INTO public.assets (citekey, name, mime, bytes, sha256, width, height, kind, caption, license, geom, period, uid, origin, updated_at, provider, provider_key, source_url, original_url, author, credit, license_url, retrieved_at, thumb, thumb_mime, thumb_width, thumb_height, creator, created_at) VALUES (NULL, 'cover-calibre-5.jpeg', 'image/jpeg', '\xffd8ffe0636f7665722035', 'fbe96c8589348244368ee1e3bd72cf89012f3e3b46e33bc616fc31e950277566', NULL, NULL, 'photo', NULL, NULL, NULL, NULL, '01a2711f-8e8d-7f5d-ba62-33be8c3fd087', '01a2711f-8628-748f-90ca-1520f65cd5f5', '2026-12-13 21:37:03.245621+01', 'calibre', '5', 'calibre:book/5', NULL, NULL, 'Cover: the local Calibre library', NULL, '2026-12-13 21:37:03.245621+01', '\xffd8ff7468756d623a636f7665722d353a333330', 'image/jpeg', 330, 247, '{"kind": "unattributed", "surface": "rest"}', '2026-01-02 04:04:05+01');
INSERT INTO public.assets (citekey, name, mime, bytes, sha256, width, height, kind, caption, license, geom, period, uid, origin, updated_at, provider, provider_key, source_url, original_url, author, credit, license_url, retrieved_at, thumb, thumb_mime, thumb_width, thumb_height, creator, created_at) VALUES (NULL, 'cover-calibre-1.jpeg', 'image/jpeg', '\xffd8ffe0636f7665722031', '59b226443f3ddf145a96234b50bbfb484007c6b913526a8683981708746bb51a', NULL, NULL, 'photo', NULL, NULL, NULL, NULL, '01a2711f-8f18-7d21-94fb-3611476bf425', '01a2711f-8628-748f-90ca-1520f65cd5f5', '2026-12-13 21:37:03.849883+01', 'calibre', '1', 'calibre:book/1', NULL, NULL, 'Cover: the local Calibre library', NULL, '2026-12-13 21:37:03.849883+01', '\xffd8ff7468756d623a636f7665722d313a333330', 'image/jpeg', 330, 247, '{"kind": "unattributed", "surface": "rest"}', '2026-01-02 04:04:05+01');








































































INSERT INTO public.instance (id, label, created_at, singleton) VALUES ('01a2711f-8628-748f-90ca-1520f65cd5f5', NULL, '2026-12-13 21:37:01.059487+01', true);









INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-862c-73a0-ac45-069e73dacdd1', '2026-12-13 21:37:01.100239+01', '01a2711f-862c-7503-ac80-fd9382c1a264', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:01.100239Z", "id": "01a2711f-862c-73a0-ac45-069e73dacdd1", "what": {"Written": {"keys": ["01a2711f-8628-748f-90ca-1520f65cd5f5"], "rows": 1, "table": "instance", "change": "Update"}}, "actor": "Database", "label": null, "trace": "01a2711f-862c-7503-ac80-fd9382c1a264", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('019b7ca9-8c88-754a-96a8-1c03328cfbb3', '2026-01-02 04:04:05+01', '019b7ca9-8c88-7e8e-95fe-8298e9e638a5', NULL, 'RequestAnswered', false, '{request:019b7ca9-8c88-7e8e-95fe-8298e9e638a5}', '{"at": "2026-01-02T03:04:05.000000Z", "id": "019b7ca9-8c88-754a-96a8-1c03328cfbb3", "what": {"RequestAnswered": {"ms": 6, "client": "127.0.0.1", "method": "POST", "search": null, "status": 200, "operation": "/api/query"}}, "actor": "Client", "label": null, "trace": "019b7ca9-8c88-7e8e-95fe-8298e9e638a5", "subjects": [{"Request": {"key": "019b7ca9-8c88-7e8e-95fe-8298e9e638a5"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-8aba-7ed6-8572-aa53ffe37680', '2026-12-13 21:37:02.266932+01', '01a2711f-8aba-7f24-b68b-6a11e0deb86d', NULL, 'Written', false, '{source:zqcal1998_hittite}', '{"at": "2026-12-13T20:37:02.266932Z", "id": "01a2711f-8aba-7ed6-8572-aa53ffe37680", "what": {"Written": {"keys": ["zqcal1998_hittite"], "rows": 1, "table": "sources", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "01a2711f-8aba-7f24-b68b-6a11e0deb86d", "subjects": [{"Source": {"key": "zqcal1998_hittite"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-8abb-7baa-8a38-a42b775ea78f', '2026-12-13 21:37:02.267731+01', '01a2711f-8abb-7bbb-800d-dc57fc09672a', NULL, 'Written', false, '{source:zqcal1956_linear}', '{"at": "2026-12-13T20:37:02.267731Z", "id": "01a2711f-8abb-7baa-8a38-a42b775ea78f", "what": {"Written": {"keys": ["zqcal1956_linear"], "rows": 1, "table": "sources", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "01a2711f-8abb-7bbb-800d-dc57fc09672a", "subjects": [{"Source": {"key": "zqcal1956_linear"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-8abc-73a5-a92b-173787312390', '2026-12-13 21:37:02.26823+01', '01a2711f-8abc-73b4-8e56-7d5c1553bfc6', NULL, 'Written', false, '{source:zqcal2019_tin}', '{"at": "2026-12-13T20:37:02.268230Z", "id": "01a2711f-8abc-73a5-a92b-173787312390", "what": {"Written": {"keys": ["zqcal2019_tin"], "rows": 1, "table": "sources", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "01a2711f-8abc-73b4-8e56-7d5c1553bfc6", "subjects": [{"Source": {"key": "zqcal2019_tin"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-8abc-79e0-bb48-036298d7fa0e', '2026-12-13 21:37:02.268619+01', '01a2711f-8abc-79eb-8de7-b4dbc3c42103', NULL, 'Written', false, '{source:zqcal0000_gone}', '{"at": "2026-12-13T20:37:02.268619Z", "id": "01a2711f-8abc-79e0-bb48-036298d7fa0e", "what": {"Written": {"keys": ["zqcal0000_gone"], "rows": 1, "table": "sources", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "01a2711f-8abc-79eb-8de7-b4dbc3c42103", "subjects": [{"Source": {"key": "zqcal0000_gone"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('019b7ca9-8c88-7501-8a7a-178778e37b64', '2026-01-02 04:04:05+01', '019b7ca9-8c88-7535-9f71-f9113bb6ce35', NULL, 'RequestAnswered', false, '{request:019b7ca9-8c88-7535-9f71-f9113bb6ce35}', '{"at": "2026-01-02T03:04:05.000000Z", "id": "019b7ca9-8c88-7501-8a7a-178778e37b64", "what": {"RequestAnswered": {"ms": 1, "client": "127.0.0.1", "method": "POST", "search": null, "status": 200, "operation": "/api/query"}}, "actor": "Client", "label": null, "trace": "019b7ca9-8c88-7535-9f71-f9113bb6ce35", "subjects": [{"Request": {"key": "019b7ca9-8c88-7535-9f71-f9113bb6ce35"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('019b7ca9-8c88-7dce-9e27-971d69ca9a9d', '2026-01-02 04:04:05+01', '019b7ca9-8c88-7532-9580-58232f1c361e', NULL, 'RequestAnswered', false, '{request:019b7ca9-8c88-7532-9580-58232f1c361e}', '{"at": "2026-01-02T03:04:05.000000Z", "id": "019b7ca9-8c88-7dce-9e27-971d69ca9a9d", "what": {"RequestAnswered": {"ms": 7, "client": "127.0.0.1", "method": "PUT", "search": null, "status": 200, "operation": "/api/media/sources/{citekey}/cover"}}, "actor": "Client", "label": null, "trace": "019b7ca9-8c88-7532-9580-58232f1c361e", "subjects": [{"Request": {"key": "019b7ca9-8c88-7532-9580-58232f1c361e"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-8e90-7e72-a983-38b7a64ec6dd', '2026-12-13 21:37:03.248908+01', '019b7ca9-8c88-7532-9580-58232f1c361e', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:03.248908Z", "id": "01a2711f-8e90-7e72-a983-38b7a64ec6dd", "what": {"Written": {"keys": ["01a2711f-8e8d-7f5d-ba62-33be8c3fd087"], "rows": 1, "table": "assets", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7532-9580-58232f1c361e", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-8e92-7658-8793-1b53689acf2e', '2026-12-13 21:37:03.250405+01', '019b7ca9-8c88-7532-9580-58232f1c361e', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:03.250405Z", "id": "01a2711f-8e92-7658-8793-1b53689acf2e", "what": {"Written": {"keys": [], "rows": 1, "table": "media_links", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7532-9580-58232f1c361e", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('019b7ca9-8c88-7ae2-9613-2bd82253c2f6', '2026-01-02 04:04:05+01', '019b7ca9-8c88-74bc-8c0d-cadf225e8292', NULL, 'RequestAnswered', false, '{request:019b7ca9-8c88-74bc-8c0d-cadf225e8292}', '{"at": "2026-01-02T03:04:05.000000Z", "id": "019b7ca9-8c88-7ae2-9613-2bd82253c2f6", "what": {"RequestAnswered": {"ms": 3, "client": "127.0.0.1", "method": "PUT", "search": null, "status": 200, "operation": "/api/media/sources/{citekey}/cover"}}, "actor": "Client", "label": null, "trace": "019b7ca9-8c88-74bc-8c0d-cadf225e8292", "subjects": [{"Request": {"key": "019b7ca9-8c88-74bc-8c0d-cadf225e8292"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-8f19-717c-9868-9b04b44dda3e', '2026-12-13 21:37:03.385095+01', '019b7ca9-8c88-74bc-8c0d-cadf225e8292', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:03.385095Z", "id": "01a2711f-8f19-717c-9868-9b04b44dda3e", "what": {"Written": {"keys": ["01a2711f-8f18-7d21-94fb-3611476bf425"], "rows": 1, "table": "assets", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-74bc-8c0d-cadf225e8292", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-8f19-7df8-8488-278fda1fed1b', '2026-12-13 21:37:03.38588+01', '019b7ca9-8c88-74bc-8c0d-cadf225e8292', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:03.385880Z", "id": "01a2711f-8f19-7df8-8488-278fda1fed1b", "what": {"Written": {"keys": [], "rows": 1, "table": "media_links", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-74bc-8c0d-cadf225e8292", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('019b7ca9-8c88-79de-9c3b-3189df2fe518', '2026-01-02 04:04:05+01', '019b7ca9-8c88-76bb-87e1-0408438a85f8', NULL, 'RequestAnswered', false, '{request:019b7ca9-8c88-76bb-87e1-0408438a85f8}', '{"at": "2026-01-02T03:04:05.000000Z", "id": "019b7ca9-8c88-79de-9c3b-3189df2fe518", "what": {"RequestAnswered": {"ms": 1, "client": "127.0.0.1", "method": "POST", "search": null, "status": 200, "operation": "/api/query"}}, "actor": "Client", "label": null, "trace": "019b7ca9-8c88-76bb-87e1-0408438a85f8", "subjects": [{"Request": {"key": "019b7ca9-8c88-76bb-87e1-0408438a85f8"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('019b7ca9-8c88-7057-a632-83699f71348d', '2026-01-02 04:04:05+01', '019b7ca9-8c88-7bfd-b48a-b03bee763450', NULL, 'RequestAnswered', false, '{request:019b7ca9-8c88-7bfd-b48a-b03bee763450}', '{"at": "2026-01-02T03:04:05.000000Z", "id": "019b7ca9-8c88-7057-a632-83699f71348d", "what": {"RequestAnswered": {"ms": 1, "client": "127.0.0.1", "method": "POST", "search": null, "status": 200, "operation": "/api/query"}}, "actor": "Client", "label": null, "trace": "019b7ca9-8c88-7bfd-b48a-b03bee763450", "subjects": [{"Request": {"key": "019b7ca9-8c88-7bfd-b48a-b03bee763450"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('019b7ca9-8c88-7daf-b63c-270d6b9bfa51', '2026-01-02 04:04:05+01', '019b7ca9-8c88-72d7-ba24-6da0981af4fd', NULL, 'RequestAnswered', false, '{request:019b7ca9-8c88-72d7-ba24-6da0981af4fd}', '{"at": "2026-01-02T03:04:05.000000Z", "id": "019b7ca9-8c88-7daf-b63c-270d6b9bfa51", "what": {"RequestAnswered": {"ms": 3, "client": "127.0.0.1", "method": "PUT", "search": null, "status": 200, "operation": "/api/media/sources/{citekey}/cover"}}, "actor": "Client", "label": null, "trace": "019b7ca9-8c88-72d7-ba24-6da0981af4fd", "subjects": [{"Request": {"key": "019b7ca9-8c88-72d7-ba24-6da0981af4fd"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-90ea-750a-8d1b-86faa5ed9692', '2026-12-13 21:37:03.850316+01', '019b7ca9-8c88-72d7-ba24-6da0981af4fd', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:03.850316Z", "id": "01a2711f-90ea-750a-8d1b-86faa5ed9692", "what": {"Written": {"keys": ["01a2711f-8f18-7d21-94fb-3611476bf425"], "rows": 1, "table": "assets", "change": "Update"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-72d7-ba24-6da0981af4fd", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-90ea-7fa7-8d9d-e37336a2b619', '2026-12-13 21:37:03.850981+01', '019b7ca9-8c88-72d7-ba24-6da0981af4fd', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:03.850981Z", "id": "01a2711f-90ea-7fa7-8d9d-e37336a2b619", "what": {"Written": {"keys": [], "rows": 1, "table": "media_links", "change": "Update"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-72d7-ba24-6da0981af4fd", "subjects": []}');


















INSERT INTO public.map_changes (id, grp, weight) VALUES (1, 'places', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (2, 'media', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (3, 'events', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (4, 'corpus', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (5, 'places', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (6, 'corpus', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (7, 'corpus', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (8, 'corpus', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (9, 'corpus', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (10, 'media', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (11, 'media', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (12, 'media', 1);






INSERT INTO public.media_links (asset_uid, target_type, target_id, role, property, item, rank, created_at, basis) VALUES ('01a2711f-8e8d-7f5d-ba62-33be8c3fd087', 'source', 'zqcal1998_hittite', 'cover', 'calibre', NULL, 0, '2026-12-13 21:37:03.249464+01', NULL);
INSERT INTO public.media_links (asset_uid, target_type, target_id, role, property, item, rank, created_at, basis) VALUES ('01a2711f-8f18-7d21-94fb-3611476bf425', 'source', 'zqcal2019_tin', 'cover', 'calibre', NULL, 0, '2026-12-13 21:37:03.385498+01', NULL);


























































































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



SELECT pg_catalog.setval('public.log_writes_seq_seq', 11, true);



SELECT pg_catalog.setval('public.manager_events_id_seq', 1, false);



SELECT pg_catalog.setval('public.manager_hints_id_seq', 1, false);



SELECT pg_catalog.setval('public.manager_items_id_seq', 1, false);



SELECT pg_catalog.setval('public.map_changes_id_seq', 12, true);



SELECT pg_catalog.setval('public.place_footprints_id_seq', 1, false);



SELECT pg_catalog.setval('public.plan_quota_refreshes_id_seq', 1, false);



SELECT pg_catalog.setval('public.queue_items_id_seq', 1, false);



SELECT pg_catalog.setval('public.source_candidates_id_seq', 1, false);




