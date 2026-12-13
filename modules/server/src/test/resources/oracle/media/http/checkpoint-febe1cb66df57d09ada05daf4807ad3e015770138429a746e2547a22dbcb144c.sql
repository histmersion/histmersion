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










































INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zqfig2001_tell', NULL, 'Zqtell excavated', '{"Doe, Jane"}', 2001, NULL, 'unassessed', '{"bronze age"}', '{Zqland}', '{}', NULL, NULL, NULL, NULL, '# Zqtell

The tell of Zqtell is shown in ![the plan](assets/fig-a.png) and again in ![](assets/fig-a.png).
The cove is ![a photograph](assets/fig-c.jpg).
', NULL, NULL, NULL, '2026-01-02', '2026-12-13 21:36:18.653631+01', NULL, '01a2711e-e060-74b4-8e87-f44c40797070', '01a2711e-cfc5-7f0e-9439-f258a28b5c0c', 'CC-BY-4.0', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zqbook1999_ships', NULL, 'Zq ships', '{"Doe, Jane"}', 1999, NULL, 'unassessed', '{"bronze age"}', '{Zqland}', '{}', NULL, NULL, NULL, NULL, '# Ships

No figures.
', NULL, '5', NULL, '2026-01-02', '2026-12-13 21:36:19.030703+01', NULL, '01a2711e-e1d7-7880-aca5-0a46a987ca55', '01a2711e-cfc5-7f0e-9439-f258a28b5c0c', NULL, '{"kind": "unattributed", "surface": "rest"}');




































INSERT INTO public.places (id, label, kind, geom, period, source, properties, geom_clipped, uid, origin, dataset, updated_at, import_source, import_ref, import_version, start_unknown, site_type, site_type_checked_at, creator, created_at) VALUES ('zq_tell', 'Zqtell', 'site', '0101000020E6100000CDCCCCCCCC4C41400000000000004440', '[-1650,-1179)', NULL, NULL, NULL, '01a2711e-def2-7ed3-b79a-36830d4536ce', '01a2711e-cfc5-7f0e-9439-f258a28b5c0c', 'local', '2026-12-13 21:36:18.27425+01', NULL, NULL, NULL, false, NULL, NULL, '{"kind": "unattributed", "surface": "rest"}', '2026-01-02 04:04:05+01');
INSERT INTO public.places (id, label, kind, geom, period, source, properties, geom_clipped, uid, origin, dataset, updated_at, import_source, import_ref, import_version, start_unknown, site_type, site_type_checked_at, creator, created_at) VALUES ('zq_cove', 'Zqcove', 'site', '0101000020E61000000000000000C041409A99999999994340', '(,)', NULL, NULL, NULL, '01a2711e-deff-70f5-b9d7-71849b98c0ba', '01a2711e-cfc5-7f0e-9439-f258a28b5c0c', 'local', '2026-12-13 21:36:18.27425+01', NULL, NULL, NULL, false, NULL, NULL, '{"kind": "unattributed", "surface": "rest"}', '2026-01-02 04:04:05+01');



INSERT INTO public.events (id, label, kind, not_before, begin_by, end_from, not_after, historicity, geom, place_id, parent_id, description, citekey, uid, origin, updated_at, scale, wikidata, catalogue, names, central, plus_minus, dating_method, creator, created_at) VALUES ('zq_siege', 'The siege of Zqtell', 'battle', -1300, NULL, NULL, -1290, 'attested', NULL, 'zq_tell', NULL, NULL, NULL, '01a2711e-e2ab-7dbb-9c90-6f93341339ac', '01a2711e-cfc5-7f0e-9439-f258a28b5c0c', '2026-12-13 21:36:19.243538+01', NULL, NULL, NULL, '{}', NULL, NULL, NULL, '{"kind": "unattributed", "surface": "rest"}', '2026-01-02 04:04:05+01');



























INSERT INTO public.findings (id, citekey, claim, region_name, geom, period, period_name, tags, confidence, significance, uid, origin, updated_at, creator, created_at) VALUES ('zqfig2001_tell#0', 'zqfig2001_tell', 'the tell was settled', 'Zqland', '0101000020E6100000CDCCCCCCCC4C41400000000000004440', '[-1600,-1199)', NULL, '{oracle}', 'high', NULL, '01a2711e-e073-7be7-a4c7-51b08894b2e6', '01a2711e-cfc5-7f0e-9439-f258a28b5c0c', '2026-12-13 21:36:18.653631+01', '{"kind": "unattributed", "surface": "rest"}', '2026-01-02 04:04:05+01');
INSERT INTO public.findings (id, citekey, claim, region_name, geom, period, period_name, tags, confidence, significance, uid, origin, updated_at, creator, created_at) VALUES ('zqfig2001_tell#1', 'zqfig2001_tell', 'the cove', 'Zqland', '0101000020E61000000000000000C041409A99999999994340', '[-1400,-1299)', NULL, '{oracle}', 'high', NULL, '01a2711e-e07a-7b63-8b08-b90f34f6cccc', '01a2711e-cfc5-7f0e-9439-f258a28b5c0c', '2026-12-13 21:36:18.653631+01', '{"kind": "unattributed", "surface": "rest"}', '2026-01-02 04:04:05+01');



INSERT INTO public.finding_places (finding_id, place_id) VALUES ('zqfig2001_tell#0', 'zq_tell');
INSERT INTO public.finding_places (finding_id, place_id) VALUES ('zqfig2001_tell#1', 'zq_cove');


















INSERT INTO public.instance (id, label, created_at, singleton) VALUES ('01a2711e-cfc5-7f0e-9439-f258a28b5c0c', NULL, '2026-12-13 21:36:14.404708+01', true);









INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711e-cfc7-73c6-9b77-935eb62f3d55', '2026-12-13 21:36:14.407242+01', '01a2711e-cfc7-7467-b9e7-11d5734c9762', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:36:14.407242Z", "id": "01a2711e-cfc7-73c6-9b77-935eb62f3d55", "what": {"Written": {"keys": ["01a2711e-cfc5-7f0e-9439-f258a28b5c0c"], "rows": 1, "table": "instance", "change": "Update"}}, "actor": "Database", "label": null, "trace": "01a2711e-cfc7-7467-b9e7-11d5734c9762", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('019b7ca9-8c88-7390-a5f5-e9852ff4b99b', '2026-01-02 04:04:05+01', '019b7ca9-8c88-7c1f-ab5f-131decf1cd92', NULL, 'RequestAnswered', false, '{request:019b7ca9-8c88-7c1f-ab5f-131decf1cd92}', '{"at": "2026-01-02T03:04:05.000000Z", "id": "019b7ca9-8c88-7390-a5f5-e9852ff4b99b", "what": {"RequestAnswered": {"ms": 155, "client": "127.0.0.1", "method": "POST", "search": null, "status": 200, "operation": "/api/places/import"}}, "actor": "Client", "label": null, "trace": "019b7ca9-8c88-7c1f-ab5f-131decf1cd92", "subjects": [{"Request": {"key": "019b7ca9-8c88-7c1f-ab5f-131decf1cd92"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711e-defd-725d-99fc-a1f8f63969c6', '2026-12-13 21:36:18.301159+01', '019b7ca9-8c88-7c1f-ab5f-131decf1cd92', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:36:18.301159Z", "id": "01a2711e-defd-725d-99fc-a1f8f63969c6", "what": {"Written": {"keys": ["1"], "rows": 1, "table": "place_footprints", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7c1f-ab5f-131decf1cd92", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711e-defe-7e3a-835c-72b5a25f2fd2', '2026-12-13 21:36:18.302896+01', '019b7ca9-8c88-7c1f-ab5f-131decf1cd92', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:36:18.302896Z", "id": "01a2711e-defe-7e3a-835c-72b5a25f2fd2", "what": {"Written": {"keys": ["zq_tell"], "rows": 1, "table": "places", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7c1f-ab5f-131decf1cd92", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711e-deff-77e3-9b7e-f8d2ccd39b9f', '2026-12-13 21:36:18.303494+01', '019b7ca9-8c88-7c1f-ab5f-131decf1cd92', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:36:18.303494Z", "id": "01a2711e-deff-77e3-9b7e-f8d2ccd39b9f", "what": {"Written": {"keys": ["2"], "rows": 1, "table": "place_footprints", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7c1f-ab5f-131decf1cd92", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711e-deff-797f-8d7f-340ddd744ed5', '2026-12-13 21:36:18.303594+01', '019b7ca9-8c88-7c1f-ab5f-131decf1cd92', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:36:18.303594Z", "id": "01a2711e-deff-797f-8d7f-340ddd744ed5", "what": {"Written": {"keys": ["zq_cove"], "rows": 1, "table": "places", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7c1f-ab5f-131decf1cd92", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711e-df09-719b-b8db-977d3c059817', '2026-12-13 21:36:18.313106+01', '019b7ca9-8c88-7c1f-ab5f-131decf1cd92', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:36:18.313106Z", "id": "01a2711e-df09-719b-b8db-977d3c059817", "what": {"Written": {"keys": [], "rows": 1, "table": "place_names", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7c1f-ab5f-131decf1cd92", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711e-df09-74d7-bc34-a72080c7e682', '2026-12-13 21:36:18.313304+01', '019b7ca9-8c88-7c1f-ab5f-131decf1cd92', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:36:18.313304Z", "id": "01a2711e-df09-74d7-bc34-a72080c7e682", "what": {"Written": {"keys": [], "rows": 1, "table": "place_names", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7c1f-ab5f-131decf1cd92", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('019b7ca9-8c88-741e-8a6f-7421c76e6aef', '2026-01-02 04:04:05+01', '019b7ca9-8c88-7a21-95d7-d34944d37a6e', NULL, 'RequestAnswered', false, '{request:019b7ca9-8c88-7a21-95d7-d34944d37a6e}', '{"at": "2026-01-02T03:04:05.000000Z", "id": "019b7ca9-8c88-741e-8a6f-7421c76e6aef", "what": {"RequestAnswered": {"ms": 172, "client": "127.0.0.1", "method": "PUT", "search": null, "status": 200, "operation": "/api/sources/{citekey}"}}, "actor": "Client", "label": null, "trace": "019b7ca9-8c88-7a21-95d7-d34944d37a6e", "subjects": [{"Request": {"key": "019b7ca9-8c88-7a21-95d7-d34944d37a6e"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711e-e06a-7c62-b163-b6ee4705ae00', '2026-12-13 21:36:18.666784+01', '019b7ca9-8c88-7a21-95d7-d34944d37a6e', NULL, 'Written', false, '{source:zqfig2001_tell}', '{"at": "2026-12-13T20:36:18.666784Z", "id": "01a2711e-e06a-7c62-b163-b6ee4705ae00", "what": {"Written": {"keys": ["zqfig2001_tell"], "rows": 1, "table": "sources", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7a21-95d7-d34944d37a6e", "subjects": [{"Source": {"key": "zqfig2001_tell"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711e-e078-7dc2-b5bd-49e5b15f6e34', '2026-12-13 21:36:18.680872+01', '019b7ca9-8c88-7a21-95d7-d34944d37a6e', NULL, 'Written', false, '{source:zqfig2001_tell}', '{"at": "2026-12-13T20:36:18.680872Z", "id": "01a2711e-e078-7dc2-b5bd-49e5b15f6e34", "what": {"Written": {"keys": ["zqfig2001_tell#0"], "rows": 1, "table": "findings", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7a21-95d7-d34944d37a6e", "subjects": [{"Source": {"key": "zqfig2001_tell"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711e-e07c-76d9-965d-b49bc338c1f0', '2026-12-13 21:36:18.684435+01', '019b7ca9-8c88-7a21-95d7-d34944d37a6e', NULL, 'Written', false, '{source:zqfig2001_tell}', '{"at": "2026-12-13T20:36:18.684435Z", "id": "01a2711e-e07c-76d9-965d-b49bc338c1f0", "what": {"Written": {"keys": ["zqfig2001_tell#1"], "rows": 1, "table": "findings", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7a21-95d7-d34944d37a6e", "subjects": [{"Source": {"key": "zqfig2001_tell"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711e-e0a1-734a-9df5-ddd5f295738f', '2026-12-13 21:36:18.721215+01', '019b7ca9-8c88-7a21-95d7-d34944d37a6e', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:36:18.721215Z", "id": "01a2711e-e0a1-734a-9df5-ddd5f295738f", "what": {"Written": {"keys": [], "rows": 2, "table": "finding_places", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7a21-95d7-d34944d37a6e", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('019b7ca9-8c88-7efd-b219-e57ce4947750', '2026-01-02 04:04:05+01', '019b7ca9-8c88-7b4f-94d1-32eb5bd5b1fc', NULL, 'RequestAnswered', false, '{request:019b7ca9-8c88-7b4f-94d1-32eb5bd5b1fc}', '{"at": "2026-01-02T03:04:05.000000Z", "id": "019b7ca9-8c88-7efd-b219-e57ce4947750", "what": {"RequestAnswered": {"ms": 15, "client": "127.0.0.1", "method": "PUT", "search": null, "status": 200, "operation": "/api/sources/{citekey}"}}, "actor": "Client", "label": null, "trace": "019b7ca9-8c88-7b4f-94d1-32eb5bd5b1fc", "subjects": [{"Request": {"key": "019b7ca9-8c88-7b4f-94d1-32eb5bd5b1fc"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711e-e1d8-710a-9329-d603f3a098ef', '2026-12-13 21:36:19.032069+01', '019b7ca9-8c88-7b4f-94d1-32eb5bd5b1fc', NULL, 'Written', false, '{source:zqbook1999_ships}', '{"at": "2026-12-13T20:36:19.032069Z", "id": "01a2711e-e1d8-710a-9329-d603f3a098ef", "what": {"Written": {"keys": ["zqbook1999_ships"], "rows": 1, "table": "sources", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7b4f-94d1-32eb5bd5b1fc", "subjects": [{"Source": {"key": "zqbook1999_ships"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('019b7ca9-8c88-7cf4-aee4-6eb90e035af2', '2026-01-02 04:04:05+01', '019b7ca9-8c88-7bd5-87d3-430c1a515c7e', NULL, 'RequestAnswered', false, '{request:019b7ca9-8c88-7bd5-87d3-430c1a515c7e}', '{"at": "2026-01-02T03:04:05.000000Z", "id": "019b7ca9-8c88-7cf4-aee4-6eb90e035af2", "what": {"RequestAnswered": {"ms": 93, "client": "127.0.0.1", "method": "PUT", "search": null, "status": 200, "operation": "/api/events/{id}"}}, "actor": "Client", "label": null, "trace": "019b7ca9-8c88-7bd5-87d3-430c1a515c7e", "subjects": [{"Request": {"key": "019b7ca9-8c88-7bd5-87d3-430c1a515c7e"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711e-e1e8-7b68-bc29-9cd80d7bfb97', '2026-12-13 21:36:19.048732+01', '01a2711e-e1e8-7c03-86b9-7118e8430746', NULL, 'Written', false, '{source:zqfig2001_tell}', '{"at": "2026-12-13T20:36:19.048732Z", "id": "01a2711e-e1e8-7b68-bc29-9cd80d7bfb97", "what": {"Written": {"keys": ["zqfig2001_tell"], "rows": 1, "table": "sources", "change": "Update"}}, "actor": "Database", "label": null, "trace": "01a2711e-e1e8-7c03-86b9-7118e8430746", "subjects": [{"Source": {"key": "zqfig2001_tell"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711e-e1ea-799c-b973-0d5a83686516', '2026-12-13 21:36:19.050611+01', '01a2711e-e1ea-79dc-94a4-4ff77bb4dfec', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:36:19.050611Z", "id": "01a2711e-e1ea-799c-b973-0d5a83686516", "what": {"Written": {"keys": [], "rows": 1, "table": "source_identifiers", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "01a2711e-e1ea-79dc-94a4-4ff77bb4dfec", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711e-e1eb-7683-b314-3dc02f0dff25', '2026-12-13 21:36:19.051413+01', '01a2711e-e1eb-76a4-9648-2f670fcdff55', NULL, 'Written', false, '{source:zqbook1999_ships}', '{"at": "2026-12-13T20:36:19.051413Z", "id": "01a2711e-e1eb-7683-b314-3dc02f0dff25", "what": {"Written": {"keys": ["zqbook1999_ships"], "rows": 1, "table": "sources", "change": "Update"}}, "actor": "Database", "label": null, "trace": "01a2711e-e1eb-76a4-9648-2f670fcdff55", "subjects": [{"Source": {"key": "zqbook1999_ships"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711e-e2ad-74f4-bba8-45657af16e33', '2026-12-13 21:36:19.245321+01', '019b7ca9-8c88-7bd5-87d3-430c1a515c7e', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:36:19.245321Z", "id": "01a2711e-e2ad-74f4-bba8-45657af16e33", "what": {"Written": {"keys": ["zq_siege"], "rows": 1, "table": "events", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7bd5-87d3-430c1a515c7e", "subjects": []}');


















INSERT INTO public.map_changes (id, grp, weight) VALUES (1, 'places', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (2, 'media', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (3, 'events', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (4, 'corpus', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (5, 'places', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (6, 'places', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (7, 'undated', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (8, 'corpus', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (9, 'corpus', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (10, 'corpus', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (11, 'corpus', 1);
INSERT INTO public.map_changes (id, grp, weight) VALUES (12, 'events', 1);

































INSERT INTO public.place_footprints (id, place_id, role, geom, period, certainty, accuracy_m, citekey) VALUES (1, 'zq_tell', 'extent', '0101000020E6100000CDCCCCCCCC4C41400000000000004440', '[-1650,-1179)', 'approximate', NULL, NULL);
INSERT INTO public.place_footprints (id, place_id, role, geom, period, certainty, accuracy_m, citekey) VALUES (2, 'zq_cove', 'extent', '0101000020E61000000000000000C041409A99999999994340', '(,)', 'approximate', NULL, NULL);






INSERT INTO public.place_names (place_id, name, lang, period, manual, import_source, import_ref, import_version, citation) VALUES ('zq_tell', 'Zqtell', '', '(,)', false, '', '', NULL, NULL);
INSERT INTO public.place_names (place_id, name, lang, period, manual, import_source, import_ref, import_version, citation) VALUES ('zq_cove', 'Zqcove', '', '(,)', false, '', '', NULL, NULL);
















































INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zqfig2001_tell', 0, 'Zqtell', 'The tell of Zqtell is shown in ![the plan](assets/fig-a.png) and again in ![](assets/fig-a.png).
The cove is ![a photograph](assets/fig-c.jpg).');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zqbook1999_ships', 0, 'Ships', 'No figures.');



INSERT INTO public.source_identifiers (source_uid, scheme, value) VALUES ('01a2711e-e1d7-7880-aca5-0a46a987ca55', 'isbn', '9780000000002');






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



SELECT pg_catalog.setval('public.log_writes_seq_seq', 16, true);



SELECT pg_catalog.setval('public.manager_events_id_seq', 1, false);



SELECT pg_catalog.setval('public.manager_hints_id_seq', 1, false);



SELECT pg_catalog.setval('public.manager_items_id_seq', 1, false);



SELECT pg_catalog.setval('public.map_changes_id_seq', 12, true);



SELECT pg_catalog.setval('public.place_footprints_id_seq', 2, true);



SELECT pg_catalog.setval('public.plan_quota_refreshes_id_seq', 1, false);



SELECT pg_catalog.setval('public.queue_items_id_seq', 1, false);



SELECT pg_catalog.setval('public.source_candidates_id_seq', 1, false);




