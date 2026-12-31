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




















INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_lost', 'A lost report', 'report', '## Report

The report is lost [[zreps1999_lost]].
', NULL, '{}', NULL, '{}', '2026-12-12 00:24:40.458032+01', '01a2676c-4c8a-7b61-960a-b7afd8bcb2fa', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:24:40.457848+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_culture', 'The Zr culture', 'culture', '## Overview

The Zr culture built walls [[zralpha1991_walls]].
', NULL, '{zr-art}', NULL, '{}', '2026-12-12 00:25:03.017128+01', '01a2676c-5519-7ad4-8dbc-79fb4e15a2ec', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', NULL, '{}', '{"kind": "unattributed", "surface": "mcp"}', '2026-12-12 00:24:42.648434+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_imported', 'Imported', 'concept', '## Overview

Imported [[zralpha1991_walls]].', NULL, '{}', NULL, '{}', '2026-12-12 00:25:03.017128+01', '01a2676c-9f44-7a81-a058-fa3b64d730d6', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:01.635974+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_kings', 'Kings of Zrland, a timeline', 'timeline', '## Timeline

The kings reigned from Zrtown from 2000 BC [[zrgamma1975_kings]].

## Unresolved

The end of the dynasty [[zrgamma1975_kings]].', 'The kings [[zrgamma1975_kings]].', '{}', '[-2000,-1599)', '{}', '2026-12-12 00:25:01.317581+01', '01a2676c-4b00-7706-860e-81ecc9f082ef', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:24:40.063103+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_harbour', 'The harbour myth', 'myths', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_city_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '{zr-art,founding,harbour}', '[-1350,-1149)', '{Zrland,Zrcoast}', '2026-12-12 00:25:01.964899+01', '01a2676c-48f4-7532-b3b5-fc65f425c96e', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:24:39.539207+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_index', 'Zr index', 'index', '- [[zr_city_walls]]
- [[zr_harbour]]
- [[zr_missing]]
', '- [[zr_city_walls]] - [[zr_harbour]] - [[zr_missing]]', '{zr-art}', NULL, '{}', '2026-12-12 00:25:01.964899+01', '01a2676c-4a1a-7041-b896-8f572e9635a5', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:24:39.833005+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_messy', 'Messy', 'concept', '## Overview

A list:
* one [[zralpha1991_walls]]
* two



End [[zralpha1991_walls]].   
', NULL, '{}', NULL, '{}', '2026-12-12 00:25:03.017128+01', '01a2676c-932c-742f-93c9-7fc58fec85da', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:24:58.539707+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_city_walls', 'The walls of Zrtown', 'concept', '## The question

When were the walls of Zrtown raised? The walls rose around 1500 BC [[zralpha1991_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1991_walls]].
', 'When the walls of Zrtown rose [[zralpha1991_walls]].', '{zr-art,walls,renamed}', '[-1600,-1399)', '{Zrland}', '2026-12-12 00:25:03.017128+01', '01a2676c-4720-7592-959b-50217943321d', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"tags": ["zr-oracle"], "places": [], "status": [], "topics": [], "authors": [], "extraQueries": ["harbour", "kings of zrland"]}', '{"zrdelta2010_survey": "Region-wide; no walls."}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:24:39.068634+01');



INSERT INTO public.article_aliases (alias, slug, created_at) VALUES ('zr_walls', 'zr_city_walls', '2026-12-12 00:25:01.964899+01');



INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrbeta2001_harbour', NULL, 'The Harbour of Zrtown', '{"Zrwriter, Bo"}', 2001, 'Journal of Zr Studies', 'contested', '{"bronze age",trade}', '{Zrland}', '{zr-trade,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Harbour of Zrtown.', '# The Harbour of Zrtown

The walls of Zrtown and its harbour, as The Harbour of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:24:37.813824+01', NULL, '01a2676c-4237-7371-aa75-61457ca6f1a7', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrgamma1975_kings', NULL, 'Kings of Zrland', '{"Zrauthor, Ann"}', 1975, 'Journal of Zr Studies', 'superseded', '{kingship}', '{Zrland}', '{zr-kings,zr-oracle}', '[-2000,-1599)', NULL, NULL, 'A study of Kings of Zrland.', '# Kings of Zrland

The walls of Zrtown and its harbour, as Kings of Zrland tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:24:38.154108+01', NULL, '01a2676c-438b-7425-9278-5b812bd2a5d8', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrdelta2010_survey', NULL, 'A Survey of Zrland', '{"Zrother, Cy"}', 2010, 'Journal of Zr Studies', 'current', '{"bronze age",survey}', '{Zrland}', '{zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of A Survey of Zrland.', '# A Survey of Zrland

The walls of Zrtown and its harbour, as A Survey of Zrland tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:24:38.462674+01', NULL, '01a2676c-44bf-7812-a8fa-63ecd4412092', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zreps1999_lost', NULL, 'A Lost Report', '{"Zrother, Cy"}', 1999, 'Journal of Zr Studies', 'current', '{archive}', '{Zrland}', '{zr-lost}', '[-1700,-1099)', NULL, NULL, 'A study of A Lost Report.', '# A Lost Report

The walls of Zrtown and its harbour, as A Lost Report tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:24:38.818741+01', NULL, '01a2676c-4623-7e9c-ad12-4141be912971', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zralpha1991_walls', NULL, 'The Walls of Zrtown', '{"Zrauthor, Ann","Zrwriter, Bo"}', 1990, 'Journal of Zr Studies', 'current', '{"bronze age",fortification}', '{Zrland}', '{zr-walls,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Walls of Zrtown.', '# The Walls of Zrtown

The walls of Zrtown and its harbour, as The Walls of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:03.017128+01', NULL, '01a2676c-3fb6-7d4c-9ad4-0510f8588d2e', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', NULL, '{"kind": "unattributed", "surface": "rest"}');



INSERT INTO public.article_critique_reasons (slug, src, dst, reason, set_by, set_at) VALUES ('zr_city_walls', 'zrgamma1975_kings', 'zrbeta2001_harbour', 'The refutation is about trade, not the walls.', 'person', '2026-12-12 00:24:52.311291+01');



INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_lost', 'source', 'zreps1999_lost');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_kings', 'source', 'zrgamma1975_kings');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_harbour', 'source', 'zrbeta2001_harbour');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_harbour', 'article', 'zr_city_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_index', 'article', 'zr_city_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_index', 'article', 'zr_harbour');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_index', 'article', 'zr_missing');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_city_walls', 'source', 'zralpha1991_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_city_walls', 'source', 'zrbeta2001_harbour');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_city_walls', 'source', 'zrgamma1975_kings');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_culture', 'source', 'zralpha1991_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_imported', 'source', 'zralpha1991_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_messy', 'source', 'zralpha1991_walls');



INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (1, 'zr_harbour', '## The story

The harbour was founded by a hero [[zrbeta2001_harbour]]. See [[zr_walls]] for the walls.
', 'A founding myth [[zrbeta2001_harbour]].', '2026-12-12 00:24:39.539471+01', '2026-12-12 00:24:48.993374+01', '01a2676c-6deb-75df-9480-7d77d2a4d4ea', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (2, 'zr_harbour', '## The story

The harbour was founded by a hero [[zrbeta2001_harbour]]. See [[zr_walls]] for the walls.
', 'A founding myth [[zrbeta2001_harbour]].', '2026-12-12 00:24:48.993667+01', '2026-12-12 00:24:49.535812+01', '01a2676c-7002-726b-a725-102e52e9d4ce', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (3, 'zr_harbour', '## The story

The harbour was founded by a hero [[zrbeta2001_harbour]]. See [[zr_walls]] for the walls.
', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-12 00:24:49.53641+01', '2026-12-12 00:24:49.855453+01', '01a2676c-7143-7721-8e4b-9b55beb252dc', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (4, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].
', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-12 00:24:49.855841+01', '2026-12-12 00:24:50.156755+01', '01a2676c-726f-7431-bfd0-f03b565b60cd', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (5, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-12 00:24:50.156814+01', '2026-12-12 00:24:50.38582+01', '01a2676c-7355-726f-8a79-3bbbaaac5a42', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (6, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-12 00:24:50.385929+01', '2026-12-12 00:24:50.731891+01', '01a2676c-74ad-767a-9e8e-6faf07778e69', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (7, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-12 00:24:50.731963+01', '2026-12-12 00:24:50.896946+01', '01a2676c-7551-7a65-881e-94ccc762be8e', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (8, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-12 00:24:50.896998+01', '2026-12-12 00:24:51.055278+01', '01a2676c-75f0-70f8-b7d7-aafcef11019d', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (9, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-12 00:24:51.055326+01', '2026-12-12 00:24:51.278516+01', '01a2676c-76cf-7744-a707-e0af5d20db0a', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (10, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-12 00:24:51.278575+01', '2026-12-12 00:24:51.44558+01', '01a2676c-7776-75f6-b77d-67a328611263', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (11, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-12 00:24:51.445629+01', '2026-12-12 00:24:51.613845+01', '01a2676c-781e-78b5-a747-155eaf1fa61e', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (12, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-12 00:24:51.613894+01', '2026-12-12 00:24:51.77717+01', '01a2676c-78c2-7189-8610-cdd6305111c1', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (13, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-12 00:24:51.777233+01', '2026-12-12 00:24:51.958625+01', '01a2676c-7977-77b2-8549-586624be9585', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (15, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-12 00:24:51.958671+01', '2026-12-12 00:24:52.966651+01', '01a2676c-7d67-7786-848f-28b0aec39c98', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (16, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-12 00:24:52.966705+01', '2026-12-12 00:24:53.728966+01', '01a2676c-8061-7b74-9528-b4b126e39811', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (17, 'zr_kings', '## Timeline

The kings ruled from Zrtown from 2000 BC [[zrgamma1975_kings]].
', 'The kings [[zrgamma1975_kings]].', '2026-12-12 00:24:40.063515+01', '2026-12-12 00:24:53.876884+01', '01a2676c-80f5-7bb0-8df8-4569595a5f92', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "mcp"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (18, 'zr_messy', '## Overview

A list:
* one [[zralpha1990_walls]]
* two



End \[\[zralpha1990_walls\]\].   
', NULL, '2026-12-12 00:24:58.539882+01', '2026-12-12 00:24:58.84502+01', '01a2676c-945d-7f62-9609-1a4f9d5ff3d5', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (19, 'zr_kings', '## Timeline

The kings ruled from Zrtown from 2000 BC [[zrgamma1975_kings]].

## Unresolved

The end of the dynasty [[zrgamma1975_kings]].', 'The kings [[zrgamma1975_kings]].', '2026-12-12 00:24:53.876923+01', '2026-12-12 00:25:01.317368+01', '01a2676c-9e05-7b98-9e4d-06e28cdf439c', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (14, 'zr_city_walls', '## The question

When were the walls of Zrtown raised? The walls rose around 1500 BC [[zralpha1990_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1990_walls]].
', 'When the walls of Zrtown rose [[zralpha1990_walls]].', '2026-12-12 00:24:39.069185+01', '2026-12-12 00:24:52.140606+01', '01a2676c-7a2d-76bf-b596-a8ebb8b91e73', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (20, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-12 00:24:53.729027+01', '2026-12-12 00:25:01.964669+01', '01a2676c-a096-7020-8fe1-796a8b480862', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (21, 'zr_index', '- [[zr_walls]]
- [[zr_harbour]]
- [[zr_missing]]
', '- [[zr_walls]] - [[zr_harbour]] - [[zr_missing]]', '2026-12-12 00:24:39.833289+01', '2026-12-12 00:25:01.964669+01', '01a2676c-a098-79a1-bbe7-a97f9690bbb8', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (22, 'zr_city_walls', '## The question

When were the walls of Zrtown raised? The walls rose around 1500 BC [[zralpha1990_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1990_walls]].
', 'When the walls of Zrtown rose [[zralpha1990_walls]].', '2026-12-12 00:24:52.140662+01', '2026-12-12 00:25:02.724863+01', '01a2676c-a385-789d-8c6e-ac90dfc4e6a8', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (23, 'zr_city_walls', '## The question

When were the walls of Zrtown raised? The walls rose around 1500 BC [[zralpha1990_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1990_walls]].
', 'When the walls of Zrtown rose [[zralpha1990_walls]].', '2026-12-12 00:25:02.724903+01', '2026-12-12 00:25:03.016752+01', '01a2676c-a4b6-7348-b504-818feb36bee0', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (24, 'zr_culture', '## Overview

The Zr culture built walls [[zralpha1990_walls]].
', NULL, '2026-12-12 00:24:42.648723+01', '2026-12-12 00:25:03.016752+01', '01a2676c-a4b8-754a-bead-81776e952335', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (25, 'zr_imported', '## Overview

Imported [[zralpha1990_walls]].', NULL, '2026-12-12 00:25:01.636188+01', '2026-12-12 00:25:03.016752+01', '01a2676c-a4b9-7811-b27e-b066ca17c21b', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (26, 'zr_messy', '## Overview

A list:
* one [[zralpha1990_walls]]
* two



End [[zralpha1990_walls]].   
', NULL, '2026-12-12 00:24:58.845133+01', '2026-12-12 00:25:03.016752+01', '01a2676c-a4ba-78fd-a662-a69cc3ce7134', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', '{"kind": "unattributed", "surface": "rest"}');



INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zrbeta2001_harbour', 'refutes', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:24:38.154108+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrbeta2001_harbour', 'zralpha1991_walls', 'challenges', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:24:37.813824+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zralpha1991_walls', 'superseded_by', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:24:38.154108+01');


















INSERT INTO public.source_aliases (alias, citekey, created_at) VALUES ('zralpha1990_walls', 'zralpha1991_walls', '2026-12-12 00:25:03.017128+01');



INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrbeta2001_harbour', 0, 'The Harbour of Zrtown', 'The walls of Zrtown and its harbour, as The Harbour of Zrtown tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrgamma1975_kings', 0, 'Kings of Zrland', 'The walls of Zrtown and its harbour, as Kings of Zrland tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrdelta2010_survey', 0, 'A Survey of Zrland', 'The walls of Zrtown and its harbour, as A Survey of Zrland tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zreps1999_lost', 0, 'A Lost Report', 'The walls of Zrtown and its harbour, as A Lost Report tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zralpha1991_walls', 0, 'The Walls of Zrtown', 'The walls of Zrtown and its harbour, as The Walls of Zrtown tells it.');












SELECT pg_catalog.setval('public.approvals_id_seq', 1, false);



SELECT pg_catalog.setval('public.article_versions_id_seq', 26, true);



SELECT pg_catalog.setval('public.manager_items_id_seq', 1, false);




