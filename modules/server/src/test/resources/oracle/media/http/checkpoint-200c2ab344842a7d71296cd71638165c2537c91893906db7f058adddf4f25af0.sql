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
', NULL, NULL, NULL, '2026-01-02', '2026-12-13 21:37:05.842162+01', NULL, '01a2711f-98b2-787f-851c-0193b9e7196d', '01a2711f-92f3-7bae-9586-80a385da66a5', 'CC-BY-4.0', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zqbook1999_ships', NULL, 'Zq ships', '{"Doe, Jane"}', 1999, NULL, 'unassessed', '{"bronze age"}', '{Zqland}', '{}', NULL, NULL, NULL, NULL, '# Ships

No figures.
', NULL, '5', NULL, '2026-01-02', '2026-12-13 21:37:05.985041+01', NULL, '01a2711f-9941-763b-a31e-9377f264892e', '01a2711f-92f3-7bae-9586-80a385da66a5', NULL, '{"kind": "unattributed", "surface": "rest"}');




































INSERT INTO public.places (id, label, kind, geom, period, source, properties, geom_clipped, uid, origin, dataset, updated_at, import_source, import_ref, import_version, start_unknown, site_type, site_type_checked_at, creator, created_at) VALUES ('zq_tell', 'Zqtell', 'site', '0101000020E6100000CDCCCCCCCC4C41400000000000004440', '[-1650,-1179)', NULL, NULL, NULL, '01a2711f-9822-79d4-8f23-474816c8c8b9', '01a2711f-92f3-7bae-9586-80a385da66a5', 'local', '2026-12-13 21:37:05.697494+01', NULL, NULL, NULL, false, NULL, NULL, '{"kind": "unattributed", "surface": "rest"}', '2026-01-02 04:04:05+01');
INSERT INTO public.places (id, label, kind, geom, period, source, properties, geom_clipped, uid, origin, dataset, updated_at, import_source, import_ref, import_version, start_unknown, site_type, site_type_checked_at, creator, created_at) VALUES ('zq_cove', 'Zqcove', 'site', '0101000020E61000000000000000C041409A99999999994340', '(,)', NULL, NULL, NULL, '01a2711f-982a-74ef-a7c0-bd40f1153a44', '01a2711f-92f3-7bae-9586-80a385da66a5', 'local', '2026-12-13 21:37:05.697494+01', NULL, NULL, NULL, false, NULL, NULL, '{"kind": "unattributed", "surface": "rest"}', '2026-01-02 04:04:05+01');



INSERT INTO public.events (id, label, kind, not_before, begin_by, end_from, not_after, historicity, geom, place_id, parent_id, description, citekey, uid, origin, updated_at, scale, wikidata, catalogue, names, central, plus_minus, dating_method, creator, created_at) VALUES ('zq_siege', 'The siege of Zqtell', 'battle', -1300, NULL, NULL, -1290, 'attested', NULL, 'zq_tell', NULL, NULL, NULL, '01a2711f-99c6-7702-8f60-874983003a84', '01a2711f-92f3-7bae-9586-80a385da66a5', '2026-12-13 21:37:06.118292+01', NULL, NULL, NULL, '{}', NULL, NULL, NULL, '{"kind": "unattributed", "surface": "rest"}', '2026-01-02 04:04:05+01');



























INSERT INTO public.findings (id, citekey, claim, region_name, geom, period, period_name, tags, confidence, significance, uid, origin, updated_at, creator, created_at) VALUES ('zqfig2001_tell#0', 'zqfig2001_tell', 'the tell was settled', 'Zqland', '0101000020E6100000CDCCCCCCCC4C41400000000000004440', '[-1600,-1199)', NULL, '{oracle}', 'high', NULL, '01a2711f-98b6-77b5-8951-ee83f5dfba5d', '01a2711f-92f3-7bae-9586-80a385da66a5', '2026-12-13 21:37:05.842162+01', '{"kind": "unattributed", "surface": "rest"}', '2026-01-02 04:04:05+01');
INSERT INTO public.findings (id, citekey, claim, region_name, geom, period, period_name, tags, confidence, significance, uid, origin, updated_at, creator, created_at) VALUES ('zqfig2001_tell#1', 'zqfig2001_tell', 'the cove', 'Zqland', '0101000020E61000000000000000C041409A99999999994340', '[-1400,-1299)', NULL, '{oracle}', 'high', NULL, '01a2711f-98b7-7267-a54c-3bac20966b1b', '01a2711f-92f3-7bae-9586-80a385da66a5', '2026-12-13 21:37:05.842162+01', '{"kind": "unattributed", "surface": "rest"}', '2026-01-02 04:04:05+01');



INSERT INTO public.finding_places (finding_id, place_id) VALUES ('zqfig2001_tell#0', 'zq_tell');
INSERT INTO public.finding_places (finding_id, place_id) VALUES ('zqfig2001_tell#1', 'zq_cove');


















INSERT INTO public.instance (id, label, created_at, singleton) VALUES ('01a2711f-92f3-7bae-9586-80a385da66a5', NULL, '2026-12-13 21:37:04.370786+01', true);









INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-92f4-7f34-93d5-d55eec949df9', '2026-12-13 21:37:04.372956+01', '01a2711f-92f4-7fef-ac05-84814d87f845', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:04.372956Z", "id": "01a2711f-92f4-7f34-93d5-d55eec949df9", "what": {"Written": {"keys": ["01a2711f-92f3-7bae-9586-80a385da66a5"], "rows": 1, "table": "instance", "change": "Update"}}, "actor": "Database", "label": null, "trace": "01a2711f-92f4-7fef-ac05-84814d87f845", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('019b7ca9-8c88-7492-8bf2-8278fa35445b', '2026-01-02 04:04:05+01', '019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc', NULL, 'RequestAnswered', false, '{request:019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc}', '{"at": "2026-01-02T03:04:05.000000Z", "id": "019b7ca9-8c88-7492-8bf2-8278fa35445b", "what": {"RequestAnswered": {"ms": 13, "client": "127.0.0.1", "method": "POST", "search": null, "status": 200, "operation": "/api/places/import"}}, "actor": "Client", "label": null, "trace": "019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc", "subjects": [{"Request": {"key": "019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-9829-75a6-8c97-619d2728fc2c', '2026-12-13 21:37:05.705359+01', '019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:05.705359Z", "id": "01a2711f-9829-75a6-8c97-619d2728fc2c", "what": {"Written": {"keys": ["1"], "rows": 1, "table": "place_footprints", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-982a-7300-82e4-ed40d6dc5d4a', '2026-12-13 21:37:05.70619+01', '019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:05.706190Z", "id": "01a2711f-982a-7300-82e4-ed40d6dc5d4a", "what": {"Written": {"keys": ["zq_tell"], "rows": 1, "table": "places", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-982a-7a30-a841-144dcfd2b00d', '2026-12-13 21:37:05.706638+01', '019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:05.706638Z", "id": "01a2711f-982a-7a30-a841-144dcfd2b00d", "what": {"Written": {"keys": ["2"], "rows": 1, "table": "place_footprints", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-982a-7b82-afbd-15524e013db3', '2026-12-13 21:37:05.706719+01', '019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:05.706719Z", "id": "01a2711f-982a-7b82-afbd-15524e013db3", "what": {"Written": {"keys": ["zq_cove"], "rows": 1, "table": "places", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-982d-7236-bc90-845e04404653', '2026-12-13 21:37:05.709142+01', '019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:05.709142Z", "id": "01a2711f-982d-7236-bc90-845e04404653", "what": {"Written": {"keys": [], "rows": 1, "table": "place_names", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-982d-7541-883c-c2fa8aa830e5', '2026-12-13 21:37:05.70933+01', '019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:05.709330Z", "id": "01a2711f-982d-7541-883c-c2fa8aa830e5", "what": {"Written": {"keys": [], "rows": 1, "table": "place_names", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7a02-b3c2-e9bc5cafc1cc", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('019b7ca9-8c88-7bca-bd7d-5cacf4764ffd', '2026-01-02 04:04:05+01', '019b7ca9-8c88-7723-9548-7b3e09bbc3e7', NULL, 'RequestAnswered', false, '{request:019b7ca9-8c88-7723-9548-7b3e09bbc3e7}', '{"at": "2026-01-02T03:04:05.000000Z", "id": "019b7ca9-8c88-7bca-bd7d-5cacf4764ffd", "what": {"RequestAnswered": {"ms": 26, "client": "127.0.0.1", "method": "PUT", "search": null, "status": 200, "operation": "/api/sources/{citekey}"}}, "actor": "Client", "label": null, "trace": "019b7ca9-8c88-7723-9548-7b3e09bbc3e7", "subjects": [{"Request": {"key": "019b7ca9-8c88-7723-9548-7b3e09bbc3e7"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-98b5-7a36-bb8f-3c8aaa031d4e', '2026-12-13 21:37:05.845643+01', '019b7ca9-8c88-7723-9548-7b3e09bbc3e7', NULL, 'Written', false, '{source:zqfig2001_tell}', '{"at": "2026-12-13T20:37:05.845643Z", "id": "01a2711f-98b5-7a36-bb8f-3c8aaa031d4e", "what": {"Written": {"keys": ["zqfig2001_tell"], "rows": 1, "table": "sources", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7723-9548-7b3e09bbc3e7", "subjects": [{"Source": {"key": "zqfig2001_tell"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-98b6-7eba-8539-8f0ef7112975', '2026-12-13 21:37:05.846922+01', '019b7ca9-8c88-7723-9548-7b3e09bbc3e7', NULL, 'Written', false, '{source:zqfig2001_tell}', '{"at": "2026-12-13T20:37:05.846922Z", "id": "01a2711f-98b6-7eba-8539-8f0ef7112975", "what": {"Written": {"keys": ["zqfig2001_tell#0"], "rows": 1, "table": "findings", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7723-9548-7b3e09bbc3e7", "subjects": [{"Source": {"key": "zqfig2001_tell"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-98b7-7443-b6f8-a501cd4cd31e', '2026-12-13 21:37:05.847267+01', '019b7ca9-8c88-7723-9548-7b3e09bbc3e7', NULL, 'Written', false, '{source:zqfig2001_tell}', '{"at": "2026-12-13T20:37:05.847267Z", "id": "01a2711f-98b7-7443-b6f8-a501cd4cd31e", "what": {"Written": {"keys": ["zqfig2001_tell#1"], "rows": 1, "table": "findings", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7723-9548-7b3e09bbc3e7", "subjects": [{"Source": {"key": "zqfig2001_tell"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-98c4-71c5-8c4c-b13f778707ca', '2026-12-13 21:37:05.860123+01', '019b7ca9-8c88-7723-9548-7b3e09bbc3e7', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:05.860123Z", "id": "01a2711f-98c4-71c5-8c4c-b13f778707ca", "what": {"Written": {"keys": [], "rows": 2, "table": "finding_places", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7723-9548-7b3e09bbc3e7", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('019b7ca9-8c88-75c1-a234-8d716c42a461', '2026-01-02 04:04:05+01', '019b7ca9-8c88-7a1e-af49-d342aefb9dd5', NULL, 'RequestAnswered', false, '{request:019b7ca9-8c88-7a1e-af49-d342aefb9dd5}', '{"at": "2026-01-02T03:04:05.000000Z", "id": "019b7ca9-8c88-75c1-a234-8d716c42a461", "what": {"RequestAnswered": {"ms": 6, "client": "127.0.0.1", "method": "PUT", "search": null, "status": 200, "operation": "/api/sources/{citekey}"}}, "actor": "Client", "label": null, "trace": "019b7ca9-8c88-7a1e-af49-d342aefb9dd5", "subjects": [{"Request": {"key": "019b7ca9-8c88-7a1e-af49-d342aefb9dd5"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-9941-7b7b-bb40-434e00291bca', '2026-12-13 21:37:05.985719+01', '019b7ca9-8c88-7a1e-af49-d342aefb9dd5', NULL, 'Written', false, '{source:zqbook1999_ships}', '{"at": "2026-12-13T20:37:05.985719Z", "id": "01a2711f-9941-7b7b-bb40-434e00291bca", "what": {"Written": {"keys": ["zqbook1999_ships"], "rows": 1, "table": "sources", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7a1e-af49-d342aefb9dd5", "subjects": [{"Source": {"key": "zqbook1999_ships"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('019b7ca9-8c88-7a11-8c21-396f8bd36df7', '2026-01-02 04:04:05+01', '019b7ca9-8c88-7fbe-b4c2-aa75f43d9b45', NULL, 'RequestAnswered', false, '{request:019b7ca9-8c88-7fbe-b4c2-aa75f43d9b45}', '{"at": "2026-01-02T03:04:05.000000Z", "id": "019b7ca9-8c88-7a11-8c21-396f8bd36df7", "what": {"RequestAnswered": {"ms": 8, "client": "127.0.0.1", "method": "PUT", "search": null, "status": 200, "operation": "/api/events/{id}"}}, "actor": "Client", "label": null, "trace": "019b7ca9-8c88-7fbe-b4c2-aa75f43d9b45", "subjects": [{"Request": {"key": "019b7ca9-8c88-7fbe-b4c2-aa75f43d9b45"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-9949-7ac3-86a6-ac82ff811734', '2026-12-13 21:37:05.99369+01', '01a2711f-9949-7b50-ae8a-9198c6c9bcd9', NULL, 'Written', false, '{source:zqfig2001_tell}', '{"at": "2026-12-13T20:37:05.993690Z", "id": "01a2711f-9949-7ac3-86a6-ac82ff811734", "what": {"Written": {"keys": ["zqfig2001_tell"], "rows": 1, "table": "sources", "change": "Update"}}, "actor": "Database", "label": null, "trace": "01a2711f-9949-7b50-ae8a-9198c6c9bcd9", "subjects": [{"Source": {"key": "zqfig2001_tell"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-994a-7c7f-96a5-76c0790da549', '2026-12-13 21:37:05.994785+01', '01a2711f-994a-7c9a-994c-4c1057e5d1fd', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:05.994785Z", "id": "01a2711f-994a-7c7f-96a5-76c0790da549", "what": {"Written": {"keys": [], "rows": 1, "table": "source_identifiers", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "01a2711f-994a-7c9a-994c-4c1057e5d1fd", "subjects": []}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-994b-7086-9930-26deeee9820c', '2026-12-13 21:37:05.995034+01', '01a2711f-994b-7090-b255-5358208873b7', NULL, 'Written', false, '{source:zqbook1999_ships}', '{"at": "2026-12-13T20:37:05.995034Z", "id": "01a2711f-994b-7086-9930-26deeee9820c", "what": {"Written": {"keys": ["zqbook1999_ships"], "rows": 1, "table": "sources", "change": "Update"}}, "actor": "Database", "label": null, "trace": "01a2711f-994b-7090-b255-5358208873b7", "subjects": [{"Source": {"key": "zqbook1999_ships"}}]}');
INSERT INTO public.log_events (id, at, trace, label, kind, problem, subjects, event) VALUES ('01a2711f-99c7-73ac-bf81-f7c0e9ab28b9', '2026-12-13 21:37:06.119232+01', '019b7ca9-8c88-7fbe-b4c2-aa75f43d9b45', NULL, 'Written', false, '{}', '{"at": "2026-12-13T20:37:06.119232Z", "id": "01a2711f-99c7-73ac-bf81-f7c0e9ab28b9", "what": {"Written": {"keys": ["zq_siege"], "rows": 1, "table": "events", "change": "Insert"}}, "actor": "Database", "label": null, "trace": "019b7ca9-8c88-7fbe-b4c2-aa75f43d9b45", "subjects": []}');


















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



INSERT INTO public.source_identifiers (source_uid, scheme, value) VALUES ('01a2711f-9941-763b-a31e-9377f264892e', 'isbn', '9780000000002');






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




