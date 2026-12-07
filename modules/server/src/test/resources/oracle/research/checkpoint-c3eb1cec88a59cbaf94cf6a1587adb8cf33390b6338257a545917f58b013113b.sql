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




















INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_walls', 'The walls of Zrtown', 'concept', '## The question

When were the walls of Zrtown raised? The walls rose around 1490 BC, as lib reads it, [[zralpha1990_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1990_walls]].
', 'When the walls rose [[zralpha1990_walls]].', '{zr-art}', NULL, '{}', '2026-12-07 09:23:39.520551+01', '01a24f99-ebc1-7b1c-acc5-e0204a958d0f', '01a24f99-e235-7928-b4b7-c2531d8df304', '{"tags": ["zr-oracle"], "places": [], "status": [], "topics": [], "authors": [], "extraQueries": []}', '{"zrdelta2010_survey": "Region-wide."}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:37.152771+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_harbour', 'Harbour', 'myth', '## The story

A hero [[zrbeta2001_harbour]]. See [[zr_walls]].

## Unresolved

Who [[zrbeta2001_harbour]].', NULL, '{}', NULL, '{}', '2026-12-07 09:23:40.066006+01', '01a24f99-ec53-76f0-8d98-62b33d81d619', '01a24f99-e235-7928-b4b7-c2531d8df304', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:37.298823+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_dynasty', 'Kings', 'timeline', '## Timeline

The kings [[zrgamma1975_kings]].
', NULL, '{}', NULL, '{}', '2026-12-07 09:23:37.444492+01', '01a24f99-ece4-7eb1-a30a-18aa0a24af98', '01a24f99-e235-7928-b4b7-c2531d8df304', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:37.444352+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_lib_only', 'Lib''s', 'concept', '## Overview

Lib [[zralpha1990_walls]].
', NULL, '{}', NULL, '{}', '2026-12-07 09:23:40.528018+01', '01a24f99-f8f0-784c-8408-a98328ee2247', '01a24f99-e235-7928-b4b7-c2531d8df304', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:40.52781+01');



INSERT INTO public.article_aliases (alias, slug, created_at) VALUES ('zr_kings', 'zr_dynasty', '2026-12-07 09:23:40.219219+01');



INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zralpha1990_walls', NULL, 'The Walls of Zrtown', '{"Zrauthor, Ann","Zrwriter, Bo"}', 1990, 'Journal of Zr Studies', 'current', '{"bronze age",fortification}', '{Zrland}', '{zr-walls,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Walls of Zrtown.', '# The Walls of Zrtown

The walls of Zrtown and its harbour, as The Walls of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:36.392153+01', NULL, '01a24f99-e8c8-7bb7-8596-f1ac5c3f0f90', '01a24f99-e235-7928-b4b7-c2531d8df304', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrbeta2001_harbour', NULL, 'The Harbour of Zrtown', '{"Zrwriter, Bo"}', 2001, 'Journal of Zr Studies', 'contested', '{"bronze age",trade}', '{Zrland}', '{zr-trade,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Harbour of Zrtown.', '# The Harbour of Zrtown

The walls of Zrtown and its harbour, as The Harbour of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:36.558153+01', NULL, '01a24f99-e96e-79aa-bec1-e6d8381db241', '01a24f99-e235-7928-b4b7-c2531d8df304', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrgamma1975_kings', NULL, 'Kings of Zrland', '{"Zrauthor, Ann"}', 1975, 'Journal of Zr Studies', 'superseded', '{kingship}', '{Zrland}', '{zr-kings,zr-oracle}', '[-2000,-1599)', NULL, NULL, 'A study of Kings of Zrland.', '# Kings of Zrland

The walls of Zrtown and its harbour, as Kings of Zrland tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:36.70843+01', NULL, '01a24f99-ea04-7ddd-a3db-e1147afd31b8', '01a24f99-e235-7928-b4b7-c2531d8df304', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrdelta2010_survey', NULL, 'A Survey of Zrland', '{"Zrother, Cy"}', 2010, 'Journal of Zr Studies', 'current', '{"bronze age",survey}', '{Zrland}', '{zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of A Survey of Zrland.', '# A Survey of Zrland

The walls of Zrtown and its harbour, as A Survey of Zrland tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:36.851237+01', NULL, '01a24f99-ea93-7c89-9eab-f4acc5c12ac5', '01a24f99-e235-7928-b4b7-c2531d8df304', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zreps1999_lost', NULL, 'A Lost Report', '{"Zrother, Cy"}', 1999, 'Journal of Zr Studies', 'current', '{archive}', '{Zrland}', '{zr-lost}', '[-1700,-1099)', NULL, NULL, 'A study of A Lost Report.', '# A Lost Report

The walls of Zrtown and its harbour, as A Lost Report tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:37.003643+01', NULL, '01a24f99-eb2c-70db-b2d2-6c432d924565', '01a24f99-e235-7928-b4b7-c2531d8df304', NULL, '{"kind": "unattributed", "surface": "rest"}');






INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_walls', 'source', 'zralpha1990_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_walls', 'source', 'zrbeta2001_harbour');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_walls', 'source', 'zrgamma1975_kings');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_harbour', 'source', 'zrbeta2001_harbour');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_harbour', 'article', 'zr_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_dynasty', 'source', 'zrgamma1975_kings');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_lib_only', 'source', 'zralpha1990_walls');



INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (1, 'zr_walls', '## The question

When were the walls of Zrtown raised? The walls rose around 1500 BC [[zralpha1990_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1990_walls]].
', 'When the walls rose [[zralpha1990_walls]].', '2026-12-07 09:23:37.15295+01', '2026-12-07 09:23:39.520467+01', '01a24f99-f508-7a34-934d-0a9d2bc4a668', '01a24f99-e235-7928-b4b7-c2531d8df304', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (2, 'zr_harbour', '## The story

A hero [[zrbeta2001_harbour]]. See [[zr_walls]].
', NULL, '2026-12-07 09:23:37.299005+01', '2026-12-07 09:23:40.065946+01', '01a24f99-f722-7f38-96cb-d53531834f73', '01a24f99-e235-7928-b4b7-c2531d8df304', '{"kind": "unattributed", "surface": "rest"}');



INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrbeta2001_harbour', 'zralpha1990_walls', 'challenges', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:36.558153+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zralpha1990_walls', 'superseded_by', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:36.70843+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zrbeta2001_harbour', 'refutes', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:36.70843+01');
























SELECT pg_catalog.setval('public.approvals_id_seq', 1, false);



SELECT pg_catalog.setval('public.article_versions_id_seq', 2, true);



SELECT pg_catalog.setval('public.manager_items_id_seq', 1, false);




