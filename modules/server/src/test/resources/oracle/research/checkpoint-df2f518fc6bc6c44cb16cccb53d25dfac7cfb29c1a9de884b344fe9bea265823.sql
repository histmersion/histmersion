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








INSERT INTO public.jobs (id, kind, citekey, status, progress, error, sha256, created_at, updated_at, acquire_item, detail, pipeline, pipeline_version, target_kind, target_id, model, budget_usd, budget_tokens, warnings, params, goal_slug, parent_job, origin, result, resume_at, dry_run, manager_id, manager_item, heartbeat_at, trace_id, creator) VALUES ('ee39bae4-e105-476d-8071-4d78e17b54d5', 'merge-apply', NULL, 'done', NULL, NULL, '02a5b28aa6bd26617ce7f373256eb041358fc3cec2a7be95b9b55e6e9fa42b65', '2026-12-12 00:25:24.388183+01', '2026-12-12 00:25:24.605081+01', NULL, '{"init": null, "about": null, "media": null, "events": null, "vacuum": null, "recheck": null, "planHash": "1f520671", "eventImport": null, "eventRederive": null, "skippedPeriods": [], "skippedPeriodCount": 0}', NULL, NULL, NULL, NULL, NULL, NULL, NULL, '{}', '{}', NULL, NULL, NULL, '{"from": {"id": "01a2676c-e760-7dbc-920e-6a6325c7fd69", "label": null}, "notes": [], "tally": {"aliases": 0, "redirects": 0, "goalsMerged": 0, "queueMerged": 0, "articlesBoth": 0, "assetsMerged": 0, "eventsMerged": 0, "placesMerged": 0, "periodsMerged": 0, "sourcesMerged": 0, "findingsMerged": 0, "sourcesByScore": 0, "sourcesRenamed": 1, "articlesFromFile": 0, "articlesThreeWay": 0, "selfLoopsDropped": 0, "articlesFastForward": 0, "attestationsDropped": 0, "attestationsReanchored": 0}, "backup": "histmersion-20261211T232524Z.dump", "counts": [{"held": 0, "kind": "source", "deleted": 0, "updated": 1, "inserted": 1, "conflicts": 0, "keptLocal": 0, "unchanged": 4, "skippedDeleted": 0}, {"held": 0, "kind": "article", "deleted": 0, "updated": 0, "inserted": 1, "conflicts": 0, "keptLocal": 0, "unchanged": 3, "skippedDeleted": 0}, {"held": 0, "kind": "article-version", "deleted": 0, "updated": 0, "inserted": 1, "conflicts": 0, "keptLocal": 0, "unchanged": 0, "skippedDeleted": 0}], "issues": [], "applied": true, "mergeId": "01a2676c-f8ee-78b7-ae2b-db00cd83da39", "reviews": [], "bundleId": "c18aa3ba-130d-8c0b-8e7e-531e2292a820", "logEntry": 1, "planHash": "1f520671", "problems": [], "replanChanges": 0}', NULL, false, NULL, NULL, NULL, '01a2676c-f822-758e-9480-a4acdb86a364', '{"kind": "unattributed", "surface": "rest"}');












INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_walls', 'The walls of Zrtown', 'concept', '## The question

When were the walls of Zrtown raised? The walls rose around 1500 BC [[zralpha1990_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1990_walls]].
', 'When the walls rose [[zralpha1990_walls]].', '{zr-art}', NULL, '{}', '2026-12-12 00:25:21.423084+01', '01a2676c-ec8f-7bd7-84d9-439952e0ee20', '01a2676c-e760-7dbc-920e-6a6325c7fd69', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:22.354797+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_harbour', 'Harbour', 'myth', '## The story

A hero [[zrbeta2001_harbour]]. See [[zr_walls]].
', NULL, '{}', NULL, '{}', '2026-12-12 00:25:21.555109+01', '01a2676c-ed13-787a-a197-6d13da2b2de7', '01a2676c-e760-7dbc-920e-6a6325c7fd69', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:22.354797+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_kings', 'Kings', 'timeline', '## Timeline

The kings [[zrgamma1975_kings]].
', NULL, '{}', NULL, '{}', '2026-12-12 00:25:21.677778+01', '01a2676c-ed8e-7220-9b4e-b819b4213cc6', '01a2676c-e760-7dbc-920e-6a6325c7fd69', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:22.354797+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_copper', 'Copper', 'concept', '## Overview

Copper was mined inland [[zrzeta2020_tin]] [[zrdelta2011_survey]].
', NULL, '{}', NULL, '{}', '2026-12-12 00:25:24.391387+01', '01a2676c-f433-7c2a-a009-81cdc84dde72', '01a2676c-e8b6-702b-81f2-b8711973ae94', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:23.379086+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_tin', 'Tin', 'concept', '## Overview

Tin came by sea [[zrzeta2020_tinzrland]], as the survey shows [[zrdelta2011_survey]].

## Elsewhere

See [[zr_walls]] and [[zr_kings]].
', NULL, '{}', NULL, '{}', '2026-12-12 00:25:23.10124+01', '01a2676c-f31d-79d1-a48b-47e1c8e6951a', '01a2676c-e760-7dbc-920e-6a6325c7fd69', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:24.391325+01');






INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrbeta2001_harbour', NULL, 'The Harbour of Zrtown', '{"Zrwriter, Bo"}', 2001, 'Journal of Zr Studies', 'contested', '{"bronze age",trade}', '{Zrland}', '{zr-trade,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Harbour of Zrtown.', '# The Harbour of Zrtown

The walls of Zrtown and its harbour, as The Harbour of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:20.918574+01', NULL, '01a2676c-ea97-7135-84f8-048e9897db32', '01a2676c-e760-7dbc-920e-6a6325c7fd69', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zralpha1990_walls', NULL, 'The Walls of Zrtown', '{"Zrauthor, Ann","Zrwriter, Bo"}', 1990, 'Journal of Zr Studies', 'current', '{"bronze age",fortification}', '{Zrland}', '{zr-walls,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Walls of Zrtown.', '# The Walls of Zrtown

The walls of Zrtown and its harbour, as The Walls of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:20.769838+01', NULL, '01a2676c-ea02-7925-a458-9e53fc35c084', '01a2676c-e760-7dbc-920e-6a6325c7fd69', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zreps1999_lost', NULL, 'A Lost Report', '{"Zrother, Cy"}', 1999, 'Journal of Zr Studies', 'current', '{archive}', '{Zrland}', '{zr-lost}', '[-1700,-1099)', NULL, NULL, 'A study of A Lost Report.', '# A Lost Report

The walls of Zrtown and its harbour, as A Lost Report tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:21.300556+01', NULL, '01a2676c-ec14-7f79-ae7e-a6641d962cf4', '01a2676c-e760-7dbc-920e-6a6325c7fd69', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrgamma1975_kings', NULL, 'Kings of Zrland', '{"Zrauthor, Ann"}', 1975, 'Journal of Zr Studies', 'superseded', '{kingship}', '{Zrland}', '{zr-kings,zr-oracle}', '[-2000,-1599)', NULL, NULL, 'A study of Kings of Zrland.', '# Kings of Zrland

The walls of Zrtown and its harbour, as Kings of Zrland tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:21.047563+01', NULL, '01a2676c-eb17-7f80-ac77-5a8945f5c0cc', '01a2676c-e760-7dbc-920e-6a6325c7fd69', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrzeta2020_tin', NULL, 'Copper of Zrland', '{"Zrhome, Mo"}', 2020, 'Journal of Zr Studies', 'current', '{mining}', '{Zrland}', '{zr-copper}', '[-1700,-1099)', NULL, NULL, 'A study of Copper of Zrland.', '# Copper of Zrland

The walls of Zrtown and its harbour, as Copper of Zrland tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:23.232964+01', NULL, '01a2676c-f3a1-7718-b24a-3d2afbefce13', '01a2676c-e8b6-702b-81f2-b8711973ae94', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrdelta2011_survey', NULL, 'A Survey of Zrland', '{"Zrother, Cy"}', 2010, 'Journal of Zr Studies', 'current', '{"bronze age",survey}', '{Zrland}', '{zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of A Survey of Zrland.', '# A Survey of Zrland

The walls of Zrtown and its harbour, as A Survey of Zrland tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:22.813323+01', NULL, '01a2676c-eb9a-7889-a6c2-ab0154765183', '01a2676c-e760-7dbc-920e-6a6325c7fd69', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrzeta2020_tinzrland', NULL, 'Tin of Zrland', '{"Zrlib, Lu"}', 2020, 'Journal of Zr Studies', 'current', '{trade}', '{Zrland}', '{zr-tin}', '[-1700,-1099)', NULL, NULL, 'A study of Tin of Zrland.', '# Tin of Zrland

The walls of Zrtown and its harbour, as Tin of Zrland tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:22.971314+01', NULL, '01a2676c-f29b-7bd9-b463-7b70edd36306', '01a2676c-e760-7dbc-920e-6a6325c7fd69', NULL, '{"kind": "unattributed", "surface": "rest"}');






INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_copper', 'source', 'zrzeta2020_tin');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_copper', 'source', 'zrdelta2011_survey');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_harbour', 'source', 'zrbeta2001_harbour');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_harbour', 'article', 'zr_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_kings', 'source', 'zrgamma1975_kings');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_tin', 'source', 'zrzeta2020_tinzrland');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_tin', 'source', 'zrdelta2011_survey');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_tin', 'article', 'zr_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_tin', 'article', 'zr_kings');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_walls', 'source', 'zralpha1990_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_walls', 'source', 'zrbeta2001_harbour');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_walls', 'source', 'zrgamma1975_kings');



INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (1, 'zr_copper', '## Overview

Copper was mined inland [[zrzeta2020_tin]] [[zrdelta2010_survey]].
', NULL, '2026-12-12 00:25:23.37922+01', '2026-12-12 00:25:24.391325+01', '01a2676c-f8d7-7b7d-b77e-f1c6ee549dc5', '01a2676c-e8b6-702b-81f2-b8711973ae94', '{"kind": "unknown"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (2, 'zr_tin', '## Overview

Tin came by sea [[zrzeta2020_tin]], as the survey shows [[zrdelta2011_survey]].

## Elsewhere

See [[zr_walls]] and [[zr_kings]].
', NULL, '2026-12-12 00:25:23.10124+01', '2026-12-12 00:25:24.391325+01', '01a2676c-f8e2-78a7-b27b-1ce0e5444582', '01a2676c-e8b6-702b-81f2-b8711973ae94', '{"kind": "unknown"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (3, 'zr_walls', '## The question

When were the walls of Zrtown raised? The walls rose around 1500 BC [[zralpha1990_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1990_walls]].
', 'When the walls rose [[zralpha1990_walls]].', '2026-12-12 00:25:21.423084+01', '2026-12-12 00:25:22.813263+01', '01a2676c-f209-79f8-a16b-4d17a094d21a', '01a2676c-e760-7dbc-920e-6a6325c7fd69', '{"kind": "unattributed", "surface": "rest"}');



INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrbeta2001_harbour', 'zralpha1990_walls', 'challenges', '{"kind": "unknown"}', '2026-12-12 00:25:22.354845+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zralpha1990_walls', 'superseded_by', '{"kind": "unknown"}', '2026-12-12 00:25:22.354845+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zrbeta2001_harbour', 'refutes', '{"kind": "unknown"}', '2026-12-12 00:25:22.354845+01');


















INSERT INTO public.source_aliases (alias, citekey, created_at) VALUES ('zrdelta2010_survey', 'zrdelta2011_survey', '2026-12-12 00:25:24.391387+01');



INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zralpha1990_walls', 0, 'The Walls of Zrtown', 'The walls of Zrtown and its harbour, as The Walls of Zrtown tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrbeta2001_harbour', 0, 'The Harbour of Zrtown', 'The walls of Zrtown and its harbour, as The Harbour of Zrtown tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrgamma1975_kings', 0, 'Kings of Zrland', 'The walls of Zrtown and its harbour, as Kings of Zrland tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zreps1999_lost', 0, 'A Lost Report', 'The walls of Zrtown and its harbour, as A Lost Report tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrzeta2020_tin', 0, 'Copper of Zrland', 'The walls of Zrtown and its harbour, as Copper of Zrland tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrdelta2011_survey', 0, 'A Survey of Zrland', 'The walls of Zrtown and its harbour, as A Survey of Zrland tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrzeta2020_tinzrland', 0, 'Tin of Zrland', 'The walls of Zrtown and its harbour, as Tin of Zrland tells it.');












SELECT pg_catalog.setval('public.approvals_id_seq', 1, false);



SELECT pg_catalog.setval('public.article_versions_id_seq', 3, true);



SELECT pg_catalog.setval('public.manager_items_id_seq', 1, false);




