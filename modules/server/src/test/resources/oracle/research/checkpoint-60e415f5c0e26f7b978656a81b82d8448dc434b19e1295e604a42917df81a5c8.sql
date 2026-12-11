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
', 'When the walls rose [[zralpha1990_walls]].', '{zr-art}', NULL, '{}', '2026-12-12 00:25:15.54576+01', '01a2676c-cc5c-79eb-9101-eaecb8594883', '01a2676c-c268-7ed5-9bd9-899bddd74224', '{"tags": ["zr-oracle"], "places": [], "status": [], "topics": [], "authors": [], "extraQueries": []}', '{"zrdelta2010_survey": "Region-wide."}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:13.179412+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_harbour', 'Harbour', 'myth', '## The story

A hero [[zrbeta2001_harbour]]. See [[zr_walls]].

## Unresolved

Who [[zrbeta2001_harbour]].', NULL, '{}', NULL, '{}', '2026-12-12 00:25:15.965383+01', '01a2676c-ccf8-75d6-83e4-fc5c61f680df', '01a2676c-c268-7ed5-9bd9-899bddd74224', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:13.335802+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_dynasty', 'Kings', 'timeline', '## Timeline

The kings [[zrgamma1975_kings]].
', NULL, '{}', NULL, '{}', '2026-12-12 00:25:13.491793+01', '01a2676c-cd94-7395-86e6-ca7f44bff9f3', '01a2676c-c268-7ed5-9bd9-899bddd74224', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:13.491626+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_lib_only', 'Lib''s', 'concept', '## Overview

Lib [[zralpha1990_walls]].
', NULL, '{}', NULL, '{}', '2026-12-12 00:25:16.343626+01', '01a2676c-d8b8-700c-96a1-76253695be40', '01a2676c-c268-7ed5-9bd9-899bddd74224', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:16.343489+01');



INSERT INTO public.article_aliases (alias, slug, created_at) VALUES ('zr_kings', 'zr_dynasty', '2026-12-12 00:25:16.088368+01');



INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zralpha1990_walls', NULL, 'The Walls of Zrtown', '{"Zrauthor, Ann","Zrwriter, Bo"}', 1990, 'Journal of Zr Studies', 'current', '{"bronze age",fortification}', '{Zrland}', '{zr-walls,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Walls of Zrtown.', '# The Walls of Zrtown

The walls of Zrtown and its harbour, as The Walls of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:12.379405+01', NULL, '01a2676c-c93b-7f3b-b209-d7b53c8f7867', '01a2676c-c268-7ed5-9bd9-899bddd74224', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrbeta2001_harbour', NULL, 'The Harbour of Zrtown', '{"Zrwriter, Bo"}', 2001, 'Journal of Zr Studies', 'contested', '{"bronze age",trade}', '{Zrland}', '{zr-trade,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Harbour of Zrtown.', '# The Harbour of Zrtown

The walls of Zrtown and its harbour, as The Harbour of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:12.533009+01', NULL, '01a2676c-c9d5-780a-bb5d-ee4dcbc70487', '01a2676c-c268-7ed5-9bd9-899bddd74224', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrgamma1975_kings', NULL, 'Kings of Zrland', '{"Zrauthor, Ann"}', 1975, 'Journal of Zr Studies', 'superseded', '{kingship}', '{Zrland}', '{zr-kings,zr-oracle}', '[-2000,-1599)', NULL, NULL, 'A study of Kings of Zrland.', '# Kings of Zrland

The walls of Zrtown and its harbour, as Kings of Zrland tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:12.682229+01', NULL, '01a2676c-ca6a-7b2c-a3c9-b6a01b096973', '01a2676c-c268-7ed5-9bd9-899bddd74224', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrdelta2010_survey', NULL, 'A Survey of Zrland', '{"Zrother, Cy"}', 2010, 'Journal of Zr Studies', 'current', '{"bronze age",survey}', '{Zrland}', '{zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of A Survey of Zrland.', '# A Survey of Zrland

The walls of Zrtown and its harbour, as A Survey of Zrland tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:12.864763+01', NULL, '01a2676c-cb21-730d-a775-fdac816a7100', '01a2676c-c268-7ed5-9bd9-899bddd74224', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zreps1999_lost', NULL, 'A Lost Report', '{"Zrother, Cy"}', 1999, 'Journal of Zr Studies', 'current', '{archive}', '{Zrland}', '{zr-lost}', '[-1700,-1099)', NULL, NULL, 'A study of A Lost Report.', '# A Lost Report

The walls of Zrtown and its harbour, as A Lost Report tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:13.016566+01', NULL, '01a2676c-cbb9-711a-aa36-582dde0a5f0d', '01a2676c-c268-7ed5-9bd9-899bddd74224', NULL, '{"kind": "unattributed", "surface": "rest"}');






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
', 'When the walls rose [[zralpha1990_walls]].', '2026-12-12 00:25:13.179606+01', '2026-12-12 00:25:15.545698+01', '01a2676c-d59e-7735-afe5-8059051040b0', '01a2676c-c268-7ed5-9bd9-899bddd74224', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (2, 'zr_harbour', '## The story

A hero [[zrbeta2001_harbour]]. See [[zr_walls]].
', NULL, '2026-12-12 00:25:13.33598+01', '2026-12-12 00:25:15.965339+01', '01a2676c-d73d-7fd0-add6-b566d045b0e1', '01a2676c-c268-7ed5-9bd9-899bddd74224', '{"kind": "unattributed", "surface": "rest"}');



INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrbeta2001_harbour', 'zralpha1990_walls', 'challenges', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:12.533009+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zralpha1990_walls', 'superseded_by', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:12.682229+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zrbeta2001_harbour', 'refutes', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:12.682229+01');





















INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zralpha1990_walls', 0, 'The Walls of Zrtown', 'The walls of Zrtown and its harbour, as The Walls of Zrtown tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrbeta2001_harbour', 0, 'The Harbour of Zrtown', 'The walls of Zrtown and its harbour, as The Harbour of Zrtown tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrgamma1975_kings', 0, 'Kings of Zrland', 'The walls of Zrtown and its harbour, as Kings of Zrland tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrdelta2010_survey', 0, 'A Survey of Zrland', 'The walls of Zrtown and its harbour, as A Survey of Zrland tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zreps1999_lost', 0, 'A Lost Report', 'The walls of Zrtown and its harbour, as A Lost Report tells it.');












SELECT pg_catalog.setval('public.approvals_id_seq', 1, false);



SELECT pg_catalog.setval('public.article_versions_id_seq', 2, true);



SELECT pg_catalog.setval('public.manager_items_id_seq', 1, false);




