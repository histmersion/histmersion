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




















INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_harbour', 'Harbour', 'myth', '## The story

A hero [[zrbeta2001_harbour]]. See [[zr_walls]].
', NULL, '{}', NULL, '{}', '2026-12-07 09:23:46.588438+01', '01a24f9a-109c-7cb2-8613-edc14787b190', '01a24f9a-0aae-7bf9-b23a-c360d63b536a', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:46.588327+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_kings', 'Kings', 'timeline', '## Timeline

The kings [[zrgamma1975_kings]].
', NULL, '{}', NULL, '{}', '2026-12-07 09:23:46.718197+01', '01a24f9a-111e-786a-b2d3-16d776705cf8', '01a24f9a-0aae-7bf9-b23a-c360d63b536a', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:46.718086+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_walls', 'The walls of Zrtown', 'concept', '## The question

When were the walls of Zrtown raised? The walls rose around 1500 BC [[zralpha1990_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1990_walls]].
', 'When the walls rose [[zralpha1990_walls]].', '{zr-art}', NULL, '{}', '2026-12-07 09:23:47.865572+01', '01a24f9a-0ffd-7ccf-a62e-ff1377ddc701', '01a24f9a-0aae-7bf9-b23a-c360d63b536a', '{"tags": ["zr-oracle"], "places": [], "status": [], "topics": [], "authors": [], "extraQueries": []}', '{"zrdelta2011_survey": "Region-wide."}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:46.42901+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_tin', 'Tin', 'concept', '## Overview

Tin came by sea [[zrzeta2020_tin]], as the survey shows [[zrdelta2011_survey]].

## Elsewhere

See [[zr_walls]] and [[zr_kings]].
', NULL, '{}', NULL, '{}', '2026-12-07 09:23:48.179568+01', '01a24f9a-16d3-7eda-a8c3-778b40240c7c', '01a24f9a-0aae-7bf9-b23a-c360d63b536a', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:48.179453+01');






INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zralpha1990_walls', NULL, 'The Walls of Zrtown', '{"Zrauthor, Ann","Zrwriter, Bo"}', 1990, 'Journal of Zr Studies', 'current', '{"bronze age",fortification}', '{Zrland}', '{zr-walls,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Walls of Zrtown.', '# The Walls of Zrtown

The walls of Zrtown and its harbour, as The Walls of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:45.77361+01', NULL, '01a24f9a-0d6e-7380-b8c5-5918de5c716e', '01a24f9a-0aae-7bf9-b23a-c360d63b536a', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrbeta2001_harbour', NULL, 'The Harbour of Zrtown', '{"Zrwriter, Bo"}', 2001, 'Journal of Zr Studies', 'contested', '{"bronze age",trade}', '{Zrland}', '{zr-trade,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Harbour of Zrtown.', '# The Harbour of Zrtown

The walls of Zrtown and its harbour, as The Harbour of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:45.912989+01', NULL, '01a24f9a-0df9-75ac-8d70-875453d55991', '01a24f9a-0aae-7bf9-b23a-c360d63b536a', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrgamma1975_kings', NULL, 'Kings of Zrland', '{"Zrauthor, Ann"}', 1975, 'Journal of Zr Studies', 'superseded', '{kingship}', '{Zrland}', '{zr-kings,zr-oracle}', '[-2000,-1599)', NULL, NULL, 'A study of Kings of Zrland.', '# Kings of Zrland

The walls of Zrtown and its harbour, as Kings of Zrland tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:46.051139+01', NULL, '01a24f9a-0e83-78f3-b043-7b5db4e75ff6', '01a24f9a-0aae-7bf9-b23a-c360d63b536a', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zreps1999_lost', NULL, 'A Lost Report', '{"Zrother, Cy"}', 1999, 'Journal of Zr Studies', 'current', '{archive}', '{Zrland}', '{zr-lost}', '[-1700,-1099)', NULL, NULL, 'A study of A Lost Report.', '# A Lost Report

The walls of Zrtown and its harbour, as A Lost Report tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:46.290252+01', NULL, '01a24f9a-0f72-7aac-bc46-1fac39543b02', '01a24f9a-0aae-7bf9-b23a-c360d63b536a', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrdelta2011_survey', NULL, 'A Survey of Zrland', '{"Zrother, Cy"}', 2010, 'Journal of Zr Studies', 'current', '{"bronze age",survey}', '{Zrland}', '{zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of A Survey of Zrland.', '# A Survey of Zrland

The walls of Zrtown and its harbour, as A Survey of Zrland tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:47.865572+01', NULL, '01a24f9a-0eff-79a1-a268-7e6905ed05e8', '01a24f9a-0aae-7bf9-b23a-c360d63b536a', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrzeta2020_tin', NULL, 'Tin of Zrland', '{"Zrlib, Lu"}', 2020, 'Journal of Zr Studies', 'current', '{trade}', '{Zrland}', '{zr-tin}', '[-1700,-1099)', NULL, NULL, 'A study of Tin of Zrland.', '# Tin of Zrland

The walls of Zrtown and its harbour, as Tin of Zrland tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:48.039397+01', NULL, '01a24f9a-1647-7cb7-86d4-a888865d4a24', '01a24f9a-0aae-7bf9-b23a-c360d63b536a', NULL, '{"kind": "unattributed", "surface": "rest"}');






INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_harbour', 'source', 'zrbeta2001_harbour');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_harbour', 'article', 'zr_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_kings', 'source', 'zrgamma1975_kings');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_walls', 'source', 'zralpha1990_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_walls', 'source', 'zrbeta2001_harbour');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_walls', 'source', 'zrgamma1975_kings');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_tin', 'source', 'zrzeta2020_tin');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_tin', 'source', 'zrdelta2011_survey');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_tin', 'article', 'zr_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_tin', 'article', 'zr_kings');



INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (1, 'zr_walls', '## The question

When were the walls of Zrtown raised? The walls rose around 1500 BC [[zralpha1990_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1990_walls]].
', 'When the walls rose [[zralpha1990_walls]].', '2026-12-07 09:23:46.429172+01', '2026-12-07 09:23:47.865517+01', '01a24f9a-15a9-78e9-b57d-465a668c082e', '01a24f9a-0aae-7bf9-b23a-c360d63b536a', '{"kind": "unattributed", "surface": "rest"}');



INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrbeta2001_harbour', 'zralpha1990_walls', 'challenges', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:45.912989+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zralpha1990_walls', 'superseded_by', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:46.051139+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zrbeta2001_harbour', 'refutes', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:46.051139+01');












INSERT INTO public.source_aliases (alias, citekey, created_at) VALUES ('zrdelta2010_survey', 'zrdelta2011_survey', '2026-12-07 09:23:47.865572+01');












SELECT pg_catalog.setval('public.approvals_id_seq', 1, false);



SELECT pg_catalog.setval('public.article_versions_id_seq', 1, true);



SELECT pg_catalog.setval('public.manager_items_id_seq', 1, false);




