SET session_replication_role = replica;
--
-- PostgreSQL database dump
--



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

--
-- Data for Name: goals; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: agent_managers; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: jobs; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: agent_steps; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: alias_tombstones; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: approvals; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: articles; Type: TABLE DATA; Schema: public; Owner: -
--

INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_lost', 'A lost report', 'report', '## Report

The report is lost [[zreps1999_lost]].
', NULL, '{}', NULL, '{}', '2026-12-07 09:23:06.368725+01', '01a24f99-7381-71c3-acc3-8ebcbf79b01f', '01a24f99-61f2-7c55-8598-f2faf5be102c', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:06.368594+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_culture', 'The Zr culture', 'culture', '## Overview

The Zr culture built walls [[zralpha1991_walls]].
', NULL, '{zr-art}', NULL, '{}', '2026-12-07 09:23:23.675675+01', '01a24f99-7764-7fe9-9b3c-cde1b3a6cda6', '01a24f99-61f2-7c55-8598-f2faf5be102c', NULL, '{}', '{"kind": "unattributed", "surface": "mcp"}', '2026-12-07 09:23:07.3644+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_imported', 'Imported', 'concept', '## Overview

Imported [[zralpha1991_walls]].', NULL, '{}', NULL, '{}', '2026-12-07 09:23:23.675675+01', '01a24f99-b2a0-71c1-925e-a961a74065e9', '01a24f99-61f2-7c55-8598-f2faf5be102c', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:22.527648+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_kings', 'Kings of Zrland, a timeline', 'timeline', '## Timeline

The kings reigned from Zrtown from 2000 BC [[zrgamma1975_kings]].

## Unresolved

The end of the dynasty [[zrgamma1975_kings]].', 'The kings [[zrgamma1975_kings]].', '{}', '[-2000,-1599)', '{}', '2026-12-07 09:23:22.289808+01', '01a24f99-72f7-763b-bd52-faf927422aee', '01a24f99-61f2-7c55-8598-f2faf5be102c', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:06.230823+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_harbour', 'The harbour myth', 'myths', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_city_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '{zr-art,founding,harbour}', '[-1350,-1149)', '{Zrland,Zrcoast}', '2026-12-07 09:23:22.782049+01', '01a24f99-71bc-712a-86d0-a1da822f6c36', '01a24f99-61f2-7c55-8598-f2faf5be102c', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:05.915325+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_index', 'Zr index', 'index', '- [[zr_city_walls]]
- [[zr_harbour]]
- [[zr_missing]]
', '- [[zr_city_walls]] - [[zr_harbour]] - [[zr_missing]]', '{zr-art}', NULL, '{}', '2026-12-07 09:23:22.782049+01', '01a24f99-7257-7d97-9baf-7b5c318f0d11', '01a24f99-61f2-7c55-8598-f2faf5be102c', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:06.071164+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_messy', 'Messy', 'concept', '## Overview

A list:
* one [[zralpha1991_walls]]
* two



End [[zralpha1991_walls]].   
', NULL, '{}', NULL, '{}', '2026-12-07 09:23:23.675675+01', '01a24f99-a96d-7cff-8e18-4ed538c61bc0', '01a24f99-61f2-7c55-8598-f2faf5be102c', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:20.173334+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_city_walls', 'The walls of Zrtown', 'concept', '## The question

When were the walls of Zrtown raised? The walls rose around 1500 BC [[zralpha1991_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1991_walls]].
', 'When the walls of Zrtown rose [[zralpha1991_walls]].', '{zr-art,walls,renamed}', '[-1600,-1399)', '{Zrland}', '2026-12-07 09:23:23.675675+01', '01a24f99-70d9-7702-a397-935a2c50ab94', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"tags": ["zr-oracle"], "places": [], "status": [], "topics": [], "authors": [], "extraQueries": ["harbour", "kings of zrland"]}', '{"zrdelta2010_survey": "Region-wide; no walls."}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:05.687059+01');


--
-- Data for Name: article_aliases; Type: TABLE DATA; Schema: public; Owner: -
--

INSERT INTO public.article_aliases (alias, slug, created_at) VALUES ('zr_walls', 'zr_city_walls', '2026-12-07 09:23:22.782049+01');


--
-- Data for Name: sources; Type: TABLE DATA; Schema: public; Owner: -
--

INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrbeta2001_harbour', NULL, 'The Harbour of Zrtown', '{"Zrwriter, Bo"}', 2001, 'Journal of Zr Studies', 'contested', '{"bronze age",trade}', '{Zrland}', '{zr-trade,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Harbour of Zrtown.', '# The Harbour of Zrtown

The walls of Zrtown and its harbour, as The Harbour of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:05.119602+01', NULL, '01a24f99-6ea0-72e1-9768-a89ede4d7203', '01a24f99-61f2-7c55-8598-f2faf5be102c', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrgamma1975_kings', NULL, 'Kings of Zrland', '{"Zrauthor, Ann"}', 1975, 'Journal of Zr Studies', 'superseded', '{kingship}', '{Zrland}', '{zr-kings,zr-oracle}', '[-2000,-1599)', NULL, NULL, 'A study of Kings of Zrland.', '# Kings of Zrland

The walls of Zrtown and its harbour, as Kings of Zrland tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:05.269079+01', NULL, '01a24f99-6f35-7b53-8bdf-89f145740178', '01a24f99-61f2-7c55-8598-f2faf5be102c', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrdelta2010_survey', NULL, 'A Survey of Zrland', '{"Zrother, Cy"}', 2010, 'Journal of Zr Studies', 'current', '{"bronze age",survey}', '{Zrland}', '{zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of A Survey of Zrland.', '# A Survey of Zrland

The walls of Zrtown and its harbour, as A Survey of Zrland tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:05.409389+01', NULL, '01a24f99-6fc2-7000-8dca-2b7269272376', '01a24f99-61f2-7c55-8598-f2faf5be102c', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zreps1999_lost', NULL, 'A Lost Report', '{"Zrother, Cy"}', 1999, 'Journal of Zr Studies', 'current', '{archive}', '{Zrland}', '{zr-lost}', '[-1700,-1099)', NULL, NULL, 'A study of A Lost Report.', '# A Lost Report

The walls of Zrtown and its harbour, as A Lost Report tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:05.554543+01', NULL, '01a24f99-7053-7173-9031-66bf57126b5a', '01a24f99-61f2-7c55-8598-f2faf5be102c', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zralpha1991_walls', NULL, 'The Walls of Zrtown', '{"Zrauthor, Ann","Zrwriter, Bo"}', 1990, 'Journal of Zr Studies', 'current', '{"bronze age",fortification}', '{Zrland}', '{zr-walls,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Walls of Zrtown.', '# The Walls of Zrtown

The walls of Zrtown and its harbour, as The Walls of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:23.675675+01', NULL, '01a24f99-6d98-7887-bd66-ffdcce2d6d61', '01a24f99-61f2-7c55-8598-f2faf5be102c', NULL, '{"kind": "unattributed", "surface": "rest"}');


--
-- Data for Name: article_critique_reasons; Type: TABLE DATA; Schema: public; Owner: -
--

INSERT INTO public.article_critique_reasons (slug, src, dst, reason, set_by, set_at) VALUES ('zr_city_walls', 'zrgamma1975_kings', 'zrbeta2001_harbour', 'The refutation is about trade, not the walls.', 'person', '2026-12-07 09:23:14.508426+01');


--
-- Data for Name: article_links; Type: TABLE DATA; Schema: public; Owner: -
--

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


--
-- Data for Name: article_versions; Type: TABLE DATA; Schema: public; Owner: -
--

INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (1, 'zr_harbour', '## The story

The harbour was founded by a hero [[zrbeta2001_harbour]]. See [[zr_walls]] for the walls.
', 'A founding myth [[zrbeta2001_harbour]].', '2026-12-07 09:23:05.915526+01', '2026-12-07 09:23:12.409792+01', '01a24f99-8b1d-7228-81d7-5581cd7f2ed4', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (2, 'zr_harbour', '## The story

The harbour was founded by a hero [[zrbeta2001_harbour]]. See [[zr_walls]] for the walls.
', 'A founding myth [[zrbeta2001_harbour]].', '2026-12-07 09:23:12.409964+01', '2026-12-07 09:23:12.562835+01', '01a24f99-8bb3-7c59-9337-89a48bb1f6fd', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (3, 'zr_harbour', '## The story

The harbour was founded by a hero [[zrbeta2001_harbour]]. See [[zr_walls]] for the walls.
', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-07 09:23:12.562909+01', '2026-12-07 09:23:12.697601+01', '01a24f99-8c3a-73ec-8b2e-0420313ee13c', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (4, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].
', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-07 09:23:12.697646+01', '2026-12-07 09:23:12.819397+01', '01a24f99-8cb4-7457-aac1-d8dd928df486', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (5, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-07 09:23:12.819448+01', '2026-12-07 09:23:12.938093+01', '01a24f99-8d2b-78d1-8651-1e35ff018326', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (6, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-07 09:23:12.93814+01', '2026-12-07 09:23:13.176606+01', '01a24f99-8e19-7851-a1e1-c142e81ecf8e', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (7, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-07 09:23:13.176662+01', '2026-12-07 09:23:13.31461+01', '01a24f99-8ea3-72ea-a5c6-f5e322cfbe23', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (8, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-07 09:23:13.31466+01', '2026-12-07 09:23:13.467404+01', '01a24f99-8f3c-7254-bfd4-570886d388ae', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (9, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-07 09:23:13.467485+01', '2026-12-07 09:23:13.656209+01', '01a24f99-8ff8-7de8-bdd8-14e6c789a709', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (10, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-07 09:23:13.656263+01', '2026-12-07 09:23:13.797175+01', '01a24f99-9085-7e75-9710-c3deac22981b', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (11, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-07 09:23:13.797223+01', '2026-12-07 09:23:13.936735+01', '01a24f99-9111-745f-bc21-c1e68b2984ac', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (12, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-07 09:23:13.936782+01', '2026-12-07 09:23:14.069346+01', '01a24f99-9195-7f16-90a5-739b9ea8be4f', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (13, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-07 09:23:14.069387+01', '2026-12-07 09:23:14.200313+01', '01a24f99-9218-7e4b-812a-15a1118e4670', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (15, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-07 09:23:14.20036+01', '2026-12-07 09:23:15.083537+01', '01a24f99-958c-74e6-b952-da514f41fffc', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (16, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-07 09:23:15.083588+01', '2026-12-07 09:23:15.769206+01', '01a24f99-9839-7e28-bd96-803cf799f8c4', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (17, 'zr_kings', '## Timeline

The kings ruled from Zrtown from 2000 BC [[zrgamma1975_kings]].
', 'The kings [[zrgamma1975_kings]].', '2026-12-07 09:23:06.230981+01', '2026-12-07 09:23:15.90651+01', '01a24f99-98c3-7112-ba93-bf1b97b81ce7', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "mcp"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (18, 'zr_messy', '## Overview

A list:
* one [[zralpha1990_walls]]
* two



End \[\[zralpha1990_walls\]\].   
', NULL, '2026-12-07 09:23:20.173485+01', '2026-12-07 09:23:20.405422+01', '01a24f99-aa56-72af-b2e3-b184f359baf7', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (19, 'zr_kings', '## Timeline

The kings ruled from Zrtown from 2000 BC [[zrgamma1975_kings]].

## Unresolved

The end of the dynasty [[zrgamma1975_kings]].', 'The kings [[zrgamma1975_kings]].', '2026-12-07 09:23:15.90656+01', '2026-12-07 09:23:22.28963+01', '01a24f99-b1b1-7ebf-8985-e22bf8869a11', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (14, 'zr_city_walls', '## The question

When were the walls of Zrtown raised? The walls rose around 1500 BC [[zralpha1990_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1990_walls]].
', 'When the walls of Zrtown rose [[zralpha1990_walls]].', '2026-12-07 09:23:05.687624+01', '2026-12-07 09:23:14.349869+01', '01a24f99-92ae-77de-b7a8-c108d23b0dc4', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (20, 'zr_harbour', '## The story

A hero founded the harbour [[zrbeta2001_harbour]]. See [[zr_walls]].

A second version names no hero [[zrbeta2001_harbour]].

## Unresolved

Who the hero was [[zrbeta2001_harbour]].', 'The founding myth of the harbour [[zrbeta2001_harbour]].', '2026-12-07 09:23:15.769265+01', '2026-12-07 09:23:22.781885+01', '01a24f99-b3a3-75d1-af61-e1c1b6b21a3c', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (21, 'zr_index', '- [[zr_walls]]
- [[zr_harbour]]
- [[zr_missing]]
', '- [[zr_walls]] - [[zr_harbour]] - [[zr_missing]]', '2026-12-07 09:23:06.071346+01', '2026-12-07 09:23:22.781885+01', '01a24f99-b3a5-76d7-a483-b4ac86e85c03', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (22, 'zr_city_walls', '## The question

When were the walls of Zrtown raised? The walls rose around 1500 BC [[zralpha1990_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1990_walls]].
', 'When the walls of Zrtown rose [[zralpha1990_walls]].', '2026-12-07 09:23:14.349913+01', '2026-12-07 09:23:23.416277+01', '01a24f99-b618-7e9c-8a8d-22db98d42854', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (23, 'zr_city_walls', '## The question

When were the walls of Zrtown raised? The walls rose around 1500 BC [[zralpha1990_walls]]; the harbour
trade paid for them [[zrbeta2001_harbour]].

## What the sources say

An older reading put the walls under the kings of Zrland [[zrgamma1975_kings]].

## Unresolved

Whether the gate is older than the walls [[zralpha1990_walls]].
', 'When the walls of Zrtown rose [[zralpha1990_walls]].', '2026-12-07 09:23:23.416305+01', '2026-12-07 09:23:23.675374+01', '01a24f99-b726-7a1e-8868-1f5ec9f29867', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (24, 'zr_culture', '## Overview

The Zr culture built walls [[zralpha1990_walls]].
', NULL, '2026-12-07 09:23:07.364603+01', '2026-12-07 09:23:23.675374+01', '01a24f99-b728-778f-88cd-45be326d7ba6', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (25, 'zr_imported', '## Overview

Imported [[zralpha1990_walls]].', NULL, '2026-12-07 09:23:22.5278+01', '2026-12-07 09:23:23.675374+01', '01a24f99-b729-7863-9d81-bac72c7389da', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.article_versions (id, slug, body, summary, updated_at, created_at, uid, origin, creator) VALUES (26, 'zr_messy', '## Overview

A list:
* one [[zralpha1990_walls]]
* two



End [[zralpha1990_walls]].   
', NULL, '2026-12-07 09:23:20.40554+01', '2026-12-07 09:23:23.675374+01', '01a24f99-b72a-77f8-9606-119b7f0e5ea5', '01a24f99-61f2-7c55-8598-f2faf5be102c', '{"kind": "unattributed", "surface": "rest"}');


--
-- Data for Name: edges; Type: TABLE DATA; Schema: public; Owner: -
--

INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zrbeta2001_harbour', 'refutes', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:05.269079+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrbeta2001_harbour', 'zralpha1991_walls', 'challenges', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:05.119602+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zralpha1991_walls', 'superseded_by', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:05.269079+01');


--
-- Data for Name: goal_links; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: manager_items; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: review_ledgers; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: source_aliases; Type: TABLE DATA; Schema: public; Owner: -
--

INSERT INTO public.source_aliases (alias, citekey, created_at) VALUES ('zralpha1990_walls', 'zralpha1991_walls', '2026-12-07 09:23:23.675675+01');


--
-- Data for Name: tombstones; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: uid_aliases; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: unresolved_edges; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Name: approvals_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.approvals_id_seq', 1, false);


--
-- Name: article_versions_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.article_versions_id_seq', 26, true);


--
-- Name: manager_items_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.manager_items_id_seq', 1, false);


--
-- PostgreSQL database dump complete
--


