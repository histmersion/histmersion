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


























INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zralpha1990_walls', NULL, 'The Walls of Zrtown', '{"Zrauthor, Ann","Zrwriter, Bo"}', 1990, 'Journal of Zr Studies', 'current', '{"bronze age",fortification}', '{Zrland}', '{zr-walls,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Walls of Zrtown.', '# The Walls of Zrtown

The walls of Zrtown and its harbour, as The Walls of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:24:37.167214+01', NULL, '01a2676c-3fb6-7d4c-9ad4-0510f8588d2e', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrbeta2001_harbour', NULL, 'The Harbour of Zrtown', '{"Zrwriter, Bo"}', 2001, 'Journal of Zr Studies', 'contested', '{"bronze age",trade}', '{Zrland}', '{zr-trade,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Harbour of Zrtown.', '# The Harbour of Zrtown

The walls of Zrtown and its harbour, as The Harbour of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:24:37.813824+01', NULL, '01a2676c-4237-7371-aa75-61457ca6f1a7', '01a2676c-2c2e-74a1-87f0-df6b9111c32b', NULL, '{"kind": "unattributed", "surface": "rest"}');












INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrbeta2001_harbour', 'zralpha1990_walls', 'challenges', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:24:37.813824+01');





















INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zralpha1990_walls', 0, 'The Walls of Zrtown', 'The walls of Zrtown and its harbour, as The Walls of Zrtown tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrbeta2001_harbour', 0, 'The Harbour of Zrtown', 'The walls of Zrtown and its harbour, as The Harbour of Zrtown tells it.');












SELECT pg_catalog.setval('public.approvals_id_seq', 1, false);



SELECT pg_catalog.setval('public.article_versions_id_seq', 1, false);



SELECT pg_catalog.setval('public.manager_items_id_seq', 1, false);




