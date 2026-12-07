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

INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_filler', 'Filler', 'concept', '## Overview

It is important to note that the walls rose [[zralpha1990_walls]]. Needless to say, they fell.

A paragraph with no citation at all.
', 'Short.', '{}', NULL, '{}', '2026-12-07 09:23:27.775955+01', '01a24f99-c720-7b05-a315-e9d00a893fe8', '01a24f99-c0f7-7035-9ff3-d0fe44520d58', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:27.77574+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_escaped', 'Escaped', 'concept', '## Overview

The walls \[\[zralpha1990_walls\]\] and [[zr_nowhere]] and [[zralpha1990_walls]].
', 'A summary long enough to pass the thin-summary rule of the article lint, about the walls [[zralpha1990_walls]].', '{}', NULL, '{}', '2026-12-07 09:23:27.975362+01', '01a24f99-c7e7-7d83-bccd-cde5046bb4eb', '01a24f99-c0f7-7035-9ff3-d0fe44520d58', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:27.97523+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_unpaired', 'Unpaired', 'concept', '## Overview

The walls rose around 1500 BC [[zralpha1990_walls]].

## Elsewhere

The harbour traded tin [[zrbeta2001_harbour]], which Zrauthor (1975) disputes.
', 'A summary long enough to pass the thin-summary rule of the article lint, about the walls [[zralpha1990_walls]].', '{}', NULL, '{}', '2026-12-07 09:23:28.145278+01', '01a24f99-c892-71c5-bc7f-8ee9498ee8d0', '01a24f99-c0f7-7035-9ff3-d0fe44520d58', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:28.145131+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_format', 'Format', 'concept', '## Overview

* one [[zralpha1990_walls]]
* two [[zralpha1990_walls]]



Trailing   
', 'A summary long enough to pass the thin-summary rule of the article lint, about the walls [[zralpha1990_walls]].', '{}', NULL, '{}', '2026-12-07 09:23:28.342608+01', '01a24f99-c956-7f7c-be14-b6fe8df6ff46', '01a24f99-c0f7-7035-9ff3-d0fe44520d58', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:28.342467+01');


--
-- Data for Name: article_aliases; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: sources; Type: TABLE DATA; Schema: public; Owner: -
--

INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zralpha1990_walls', NULL, 'The Walls of Zrtown', '{"Zrauthor, Ann","Zrwriter, Bo"}', 1990, 'Journal of Zr Studies', 'current', '{"bronze age",fortification}', '{Zrland}', '{zr-walls,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Walls of Zrtown.', '# The Walls of Zrtown

The walls of Zrtown and its harbour, as The Walls of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:26.882959+01', NULL, '01a24f99-c3a3-7997-94c9-b40f20490b43', '01a24f99-c0f7-7035-9ff3-d0fe44520d58', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrbeta2001_harbour', NULL, 'The Harbour of Zrtown', '{"Zrwriter, Bo"}', 2001, 'Journal of Zr Studies', 'contested', '{"bronze age",trade}', '{Zrland}', '{zr-trade,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Harbour of Zrtown.', '# The Harbour of Zrtown

The walls of Zrtown and its harbour, as The Harbour of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:27.107277+01', NULL, '01a24f99-c483-7c14-bd00-362f2fd3cf80', '01a24f99-c0f7-7035-9ff3-d0fe44520d58', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrgamma1975_kings', NULL, 'Kings of Zrland', '{"Zrauthor, Ann"}', 1975, 'Journal of Zr Studies', 'superseded', '{kingship}', '{Zrland}', '{zr-kings,zr-oracle}', '[-2000,-1599)', NULL, NULL, 'A study of Kings of Zrland.', '# Kings of Zrland

The walls of Zrtown and its harbour, as Kings of Zrland tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:27.306691+01', NULL, '01a24f99-c54b-715e-9724-de38b0f42a8f', '01a24f99-c0f7-7035-9ff3-d0fe44520d58', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrdelta2010_survey', NULL, 'A Survey of Zrland', '{"Zrother, Cy"}', 2010, 'Journal of Zr Studies', 'current', '{"bronze age",survey}', '{Zrland}', '{zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of A Survey of Zrland.', '# A Survey of Zrland

The walls of Zrtown and its harbour, as A Survey of Zrland tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:27.480649+01', NULL, '01a24f99-c5f9-712f-b3a7-1232638c3177', '01a24f99-c0f7-7035-9ff3-d0fe44520d58', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zreps1999_lost', NULL, 'A Lost Report', '{"Zrother, Cy"}', 1999, 'Journal of Zr Studies', 'current', '{archive}', '{Zrland}', '{zr-lost}', '[-1700,-1099)', NULL, NULL, 'A study of A Lost Report.', '# A Lost Report

The walls of Zrtown and its harbour, as A Lost Report tells it.
', NULL, NULL, NULL, '2026-12-07', '2026-12-07 09:23:27.627736+01', NULL, '01a24f99-c68c-72cb-b4f7-f9259dbb1238', '01a24f99-c0f7-7035-9ff3-d0fe44520d58', NULL, '{"kind": "unattributed", "surface": "rest"}');


--
-- Data for Name: article_critique_reasons; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: article_links; Type: TABLE DATA; Schema: public; Owner: -
--

INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_filler', 'source', 'zralpha1990_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_escaped', 'source', 'zralpha1990_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_escaped', 'article', 'zr_nowhere');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_unpaired', 'source', 'zralpha1990_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_unpaired', 'source', 'zrbeta2001_harbour');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_format', 'source', 'zralpha1990_walls');


--
-- Data for Name: article_versions; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: edges; Type: TABLE DATA; Schema: public; Owner: -
--

INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrbeta2001_harbour', 'zralpha1990_walls', 'challenges', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:27.107277+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zralpha1990_walls', 'superseded_by', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:27.306691+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zrbeta2001_harbour', 'refutes', '{"kind": "unattributed", "surface": "rest"}', '2026-12-07 09:23:27.306691+01');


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

SELECT pg_catalog.setval('public.article_versions_id_seq', 1, false);


--
-- Name: manager_items_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.manager_items_id_seq', 1, false);


--
-- PostgreSQL database dump complete
--


