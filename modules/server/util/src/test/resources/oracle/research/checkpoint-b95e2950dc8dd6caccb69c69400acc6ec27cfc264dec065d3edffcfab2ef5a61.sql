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








INSERT INTO public.jobs (id, kind, citekey, status, progress, error, sha256, created_at, updated_at, acquire_item, detail, pipeline, pipeline_version, target_kind, target_id, model, budget_usd, budget_tokens, warnings, params, goal_slug, parent_job, origin, result, resume_at, dry_run, manager_id, manager_item, heartbeat_at, trace_id, creator) VALUES ('c4e601fe-c317-4596-9b9e-6727bb686969', 'merge-apply', NULL, 'done', NULL, NULL, 'a59ed59e9c55da84cc16b538047a32b4e8c9a89ac5054b8a0d6379b6aa6370e9', '2026-12-12 00:25:18.421002+01', '2026-12-12 00:25:18.657276+01', NULL, '{"init": null, "about": null, "media": null, "events": null, "vacuum": null, "recheck": null, "planHash": "d2930d70", "eventImport": null, "eventRederive": null, "skippedPeriods": [], "skippedPeriodCount": 0}', NULL, NULL, NULL, NULL, NULL, NULL, NULL, '{}', '{}', NULL, NULL, NULL, '{"from": {"id": "01a2676c-c268-7ed5-9bd9-899bddd74224", "label": null}, "notes": [], "tally": {"aliases": 0, "redirects": 0, "goalsMerged": 0, "queueMerged": 0, "articlesBoth": 0, "assetsMerged": 0, "eventsMerged": 0, "placesMerged": 0, "periodsMerged": 0, "sourcesMerged": 0, "findingsMerged": 0, "sourcesByScore": 0, "sourcesRenamed": 0, "articlesFromFile": 0, "articlesThreeWay": 0, "selfLoopsDropped": 0, "articlesFastForward": 0, "attestationsDropped": 0, "attestationsReanchored": 0}, "backup": "histmersion-20261211T232518Z.dump", "counts": [{"held": 0, "kind": "source", "deleted": 0, "updated": 0, "inserted": 0, "conflicts": 0, "keptLocal": 0, "unchanged": 5, "skippedDeleted": 0}, {"held": 0, "kind": "article", "deleted": 0, "updated": 2, "inserted": 1, "conflicts": 0, "keptLocal": 1, "unchanged": 0, "skippedDeleted": 0}, {"held": 0, "kind": "article-version", "deleted": 0, "updated": 0, "inserted": 2, "conflicts": 0, "keptLocal": 0, "unchanged": 0, "skippedDeleted": 0}], "issues": [], "applied": true, "mergeId": "01a2676c-e1aa-7aef-bea7-a098f3e2de87", "reviews": ["zr_walls"], "bundleId": "144f208e-d12c-8cc6-a40a-14c78482996a", "logEntry": 2, "planHash": "d2930d70", "problems": [], "replanChanges": 0}', NULL, false, NULL, NULL, NULL, '01a2676c-e0d1-7f61-9ace-065ae9ba593c', '{"kind": "unattributed", "surface": "rest"}');












INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_kings', 'Kings', 'timeline', '## Timeline

The kings [[zrgamma1975_kings]].
', NULL, '{zr-home}', NULL, '{}', '2026-12-12 00:25:16.21498+01', '01a2676c-cd94-7395-86e6-ca7f44bff9f3', '01a2676c-c268-7ed5-9bd9-899bddd74224', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:14.480645+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_home_only', 'Home''s', 'concept', '## Overview

Home [[zralpha1990_walls]].
', NULL, '{}', NULL, '{}', '2026-12-12 00:25:16.469687+01', '01a2676c-d936-71a8-bf7d-a4a30585a985', '01a2676c-c420-7eec-b351-c96ff8974605', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:16.469556+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_walls', 'The walls of Zrtown', 'concept', '## The question

When were the walls of Zrtown raised? The walls rose around 1490 BC, as lib reads it, [[zralpha1990_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1990_walls]].
', 'When the walls rose [[zralpha1990_walls]].', '{zr-art}', NULL, '{}', '2026-12-12 00:25:15.54576+01', '01a2676c-cc5c-79eb-9101-eaecb8594883', '01a2676c-c268-7ed5-9bd9-899bddd74224', NULL, '{"zrdelta2010_survey": "Home''s reason."}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:14.480645+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_harbour', 'Harbour', 'myth', '## The story

A hero [[zrbeta2001_harbour]]. See [[zr_walls]].

## Unresolved

Who [[zrbeta2001_harbour]].', NULL, '{}', NULL, '{}', '2026-12-12 00:25:15.965383+01', '01a2676c-ccf8-75d6-83e4-fc5c61f680df', '01a2676c-c268-7ed5-9bd9-899bddd74224', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:14.480645+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_lib_only', 'Lib''s', 'concept', '## Overview

Lib [[zralpha1990_walls]].
', NULL, '{}', NULL, '{}', '2026-12-12 00:25:16.343626+01', '01a2676c-d8b8-700c-96a1-76253695be40', '01a2676c-c268-7ed5-9bd9-899bddd74224', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:18.427328+01');






INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrbeta2001_harbour', NULL, 'The Harbour of Zrtown', '{"Zrwriter, Bo"}', 2001, 'Journal of Zr Studies', 'contested', '{"bronze age",trade}', '{Zrland}', '{zr-trade,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Harbour of Zrtown.', '# The Harbour of Zrtown

The walls of Zrtown and its harbour, as The Harbour of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:12.533009+01', NULL, '01a2676c-c9d5-780a-bb5d-ee4dcbc70487', '01a2676c-c268-7ed5-9bd9-899bddd74224', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zralpha1990_walls', NULL, 'The Walls of Zrtown', '{"Zrauthor, Ann","Zrwriter, Bo"}', 1990, 'Journal of Zr Studies', 'current', '{"bronze age",fortification}', '{Zrland}', '{zr-walls,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Walls of Zrtown.', '# The Walls of Zrtown

The walls of Zrtown and its harbour, as The Walls of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:12.379405+01', NULL, '01a2676c-c93b-7f3b-b209-d7b53c8f7867', '01a2676c-c268-7ed5-9bd9-899bddd74224', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrdelta2010_survey', NULL, 'A Survey of Zrland', '{"Zrother, Cy"}', 2010, 'Journal of Zr Studies', 'current', '{"bronze age",survey}', '{Zrland}', '{zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of A Survey of Zrland.', '# A Survey of Zrland

The walls of Zrtown and its harbour, as A Survey of Zrland tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:12.864763+01', NULL, '01a2676c-cb21-730d-a775-fdac816a7100', '01a2676c-c268-7ed5-9bd9-899bddd74224', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zreps1999_lost', NULL, 'A Lost Report', '{"Zrother, Cy"}', 1999, 'Journal of Zr Studies', 'current', '{archive}', '{Zrland}', '{zr-lost}', '[-1700,-1099)', NULL, NULL, 'A study of A Lost Report.', '# A Lost Report

The walls of Zrtown and its harbour, as A Lost Report tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:13.016566+01', NULL, '01a2676c-cbb9-711a-aa36-582dde0a5f0d', '01a2676c-c268-7ed5-9bd9-899bddd74224', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrgamma1975_kings', NULL, 'Kings of Zrland', '{"Zrauthor, Ann"}', 1975, 'Journal of Zr Studies', 'superseded', '{kingship}', '{Zrland}', '{zr-kings,zr-oracle}', '[-2000,-1599)', NULL, NULL, 'A study of Kings of Zrland.', '# Kings of Zrland

The walls of Zrtown and its harbour, as Kings of Zrland tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:12.682229+01', NULL, '01a2676c-ca6a-7b2c-a3c9-b6a01b096973', '01a2676c-c268-7ed5-9bd9-899bddd74224', NULL, '{"kind": "unattributed", "surface": "rest"}');






INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_kings', 'source', 'zrgamma1975_kings');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_home_only', 'source', 'zralpha1990_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_walls', 'source', 'zralpha1990_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_walls', 'source', 'zrbeta2001_harbour');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_walls', 'source', 'zrgamma1975_kings');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_harbour', 'source', 'zrbeta2001_harbour');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_harbour', 'article', 'zr_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_lib_only', 'source', 'zralpha1990_walls');



INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (1, 'zr_walls', '## The question

When were the walls of Zrtown raised? The walls rose around 1500 BC [[zralpha1990_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1990_walls]].
', 'When the walls rose [[zralpha1990_walls]].', '2026-12-12 00:25:13.179606+01', '2026-12-12 00:25:15.700356+01', '01a2676c-d639-73c1-b473-60eaa3db83c2', '01a2676c-c420-7eec-b351-c96ff8974605', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (2, 'zr_walls', '## The question

When were the walls of Zrtown raised? The walls rose around 1510 BC, as home reads it, [[zralpha1990_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1990_walls]].
', 'When the walls rose [[zralpha1990_walls]].', '2026-12-12 00:25:15.700405+01', '2026-12-12 00:25:15.839287+01', '01a2676c-d6bf-7e62-abf8-cddf29e2c748', '01a2676c-c420-7eec-b351-c96ff8974605', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (3, 'zr_kings', '## Timeline

The kings [[zrgamma1975_kings]].
', NULL, '2026-12-12 00:25:13.491793+01', '2026-12-12 00:25:16.214925+01', '01a2676c-d837-792c-bdd2-f5cac8cb8759', '01a2676c-c420-7eec-b351-c96ff8974605', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (4, 'zr_harbour', '## The story

A hero [[zrbeta2001_harbour]]. See [[zr_walls]].
', NULL, '2026-12-12 00:25:13.33598+01', '2026-12-12 00:25:15.965339+01', '01a2676c-d73d-7fd0-add6-b566d045b0e1', '01a2676c-c268-7ed5-9bd9-899bddd74224', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (5, 'zr_walls', '## The question

When were the walls of Zrtown raised? The walls rose around 1500 BC [[zralpha1990_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1990_walls]].
', 'When the walls rose [[zralpha1990_walls]].', '2026-12-12 00:25:13.179606+01', '2026-12-12 00:25:15.545698+01', '01a2676c-d59e-7735-afe5-8059051040b0', '01a2676c-c268-7ed5-9bd9-899bddd74224', '{"kind": "unattributed", "surface": "rest"}');



INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrbeta2001_harbour', 'zralpha1990_walls', 'challenges', '{"kind": "unknown"}', '2026-12-12 00:25:14.484798+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zralpha1990_walls', 'superseded_by', '{"kind": "unknown"}', '2026-12-12 00:25:14.484798+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zrbeta2001_harbour', 'refutes', '{"kind": "unknown"}', '2026-12-12 00:25:14.484798+01');





















INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zralpha1990_walls', 0, 'The Walls of Zrtown', 'The walls of Zrtown and its harbour, as The Walls of Zrtown tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrbeta2001_harbour', 0, 'The Harbour of Zrtown', 'The walls of Zrtown and its harbour, as The Harbour of Zrtown tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrgamma1975_kings', 0, 'Kings of Zrland', 'The walls of Zrtown and its harbour, as Kings of Zrland tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrdelta2010_survey', 0, 'A Survey of Zrland', 'The walls of Zrtown and its harbour, as A Survey of Zrland tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zreps1999_lost', 0, 'A Lost Report', 'The walls of Zrtown and its harbour, as A Lost Report tells it.');












SELECT pg_catalog.setval('public.approvals_id_seq', 1, false);



SELECT pg_catalog.setval('public.article_versions_id_seq', 5, true);



SELECT pg_catalog.setval('public.manager_items_id_seq', 1, false);




