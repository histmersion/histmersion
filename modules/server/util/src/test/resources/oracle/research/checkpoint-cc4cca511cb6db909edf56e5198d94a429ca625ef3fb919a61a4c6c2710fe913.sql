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




















INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_filler', 'Filler', 'concept', '## Overview

It is important to note that the walls rose [[zralpha1990_walls]]. Needless to say, they fell.

A paragraph with no citation at all.
', 'Short.', '{}', NULL, '{}', '2026-12-12 00:25:06.824522+01', '01a2676c-b389-7112-9a74-5c9c340ffe3d', '01a2676c-aee3-72ed-b4bf-314c713d4ebd', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:06.824351+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_escaped', 'Escaped', 'concept', '## Overview

The walls \[\[zralpha1990_walls\]\] and [[zr_nowhere]] and [[zralpha1990_walls]].
', 'A summary long enough to pass the thin-summary rule of the article lint, about the walls [[zralpha1990_walls]].', '{}', NULL, '{}', '2026-12-12 00:25:06.958854+01', '01a2676c-b40f-73e3-872d-f4f88afa0593', '01a2676c-aee3-72ed-b4bf-314c713d4ebd', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:06.958701+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_unpaired', 'Unpaired', 'concept', '## Overview

The walls rose around 1500 BC [[zralpha1990_walls]].

## Elsewhere

The harbour traded tin [[zrbeta2001_harbour]], which Zrauthor (1975) disputes.
', 'A summary long enough to pass the thin-summary rule of the article lint, about the walls [[zralpha1990_walls]].', '{}', NULL, '{}', '2026-12-12 00:25:07.093346+01', '01a2676c-b495-7bc3-9a24-bb902e2ba177', '01a2676c-aee3-72ed-b4bf-314c713d4ebd', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:07.093168+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zr_format', 'Format', 'concept', '## Overview

* one [[zralpha1990_walls]]
* two [[zralpha1990_walls]]



Trailing   
', 'A summary long enough to pass the thin-summary rule of the article lint, about the walls [[zralpha1990_walls]].', '{}', NULL, '{}', '2026-12-12 00:25:07.233274+01', '01a2676c-b522-739a-a1d0-3e80c9ddbab9', '01a2676c-aee3-72ed-b4bf-314c713d4ebd', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:07.233125+01');






INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zralpha1990_walls', NULL, 'The Walls of Zrtown', '{"Zrauthor, Ann","Zrwriter, Bo"}', 1990, 'Journal of Zr Studies', 'current', '{"bronze age",fortification}', '{Zrland}', '{zr-walls,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Walls of Zrtown.', '# The Walls of Zrtown

The walls of Zrtown and its harbour, as The Walls of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:06.102409+01', NULL, '01a2676c-b0b7-7046-a064-f6d45f75d2d1', '01a2676c-aee3-72ed-b4bf-314c713d4ebd', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrbeta2001_harbour', NULL, 'The Harbour of Zrtown', '{"Zrwriter, Bo"}', 2001, 'Journal of Zr Studies', 'contested', '{"bronze age",trade}', '{Zrland}', '{zr-trade,zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of The Harbour of Zrtown.', '# The Harbour of Zrtown

The walls of Zrtown and its harbour, as The Harbour of Zrtown tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:06.265683+01', NULL, '01a2676c-b15a-7327-adea-a8295a6b985d', '01a2676c-aee3-72ed-b4bf-314c713d4ebd', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrgamma1975_kings', NULL, 'Kings of Zrland', '{"Zrauthor, Ann"}', 1975, 'Journal of Zr Studies', 'superseded', '{kingship}', '{Zrland}', '{zr-kings,zr-oracle}', '[-2000,-1599)', NULL, NULL, 'A study of Kings of Zrland.', '# Kings of Zrland

The walls of Zrtown and its harbour, as Kings of Zrland tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:06.411889+01', NULL, '01a2676c-b1ec-7522-944f-5b15f04a1c4e', '01a2676c-aee3-72ed-b4bf-314c713d4ebd', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zrdelta2010_survey', NULL, 'A Survey of Zrland', '{"Zrother, Cy"}', 2010, 'Journal of Zr Studies', 'current', '{"bronze age",survey}', '{Zrland}', '{zr-oracle}', '[-1700,-1099)', NULL, NULL, 'A study of A Survey of Zrland.', '# A Survey of Zrland

The walls of Zrtown and its harbour, as A Survey of Zrland tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:06.555619+01', NULL, '01a2676c-b27c-7368-bbe9-dca103ab43b8', '01a2676c-aee3-72ed-b4bf-314c713d4ebd', NULL, '{"kind": "unattributed", "surface": "rest"}');
INSERT INTO public.sources (citekey, doi, title, authors, year, venue, status, topics, regions, tags, period, cited_by_count, influential_citations, summary, ocr_markdown, source, calibre_id, sha256, added_date, updated_at, notes, uid, origin, license, creator) VALUES ('zreps1999_lost', NULL, 'A Lost Report', '{"Zrother, Cy"}', 1999, 'Journal of Zr Studies', 'current', '{archive}', '{Zrland}', '{zr-lost}', '[-1700,-1099)', NULL, NULL, 'A study of A Lost Report.', '# A Lost Report

The walls of Zrtown and its harbour, as A Lost Report tells it.
', NULL, NULL, NULL, '2026-12-11', '2026-12-12 00:25:06.688662+01', NULL, '01a2676c-b301-785a-9110-c0846b89b3df', '01a2676c-aee3-72ed-b4bf-314c713d4ebd', NULL, '{"kind": "unattributed", "surface": "rest"}');






INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_filler', 'source', 'zralpha1990_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_escaped', 'source', 'zralpha1990_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_escaped', 'article', 'zr_nowhere');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_unpaired', 'source', 'zralpha1990_walls');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_unpaired', 'source', 'zrbeta2001_harbour');
INSERT INTO public.article_links (src_slug, target_kind, target) VALUES ('zr_format', 'source', 'zralpha1990_walls');






INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrbeta2001_harbour', 'zralpha1990_walls', 'challenges', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:06.265683+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zralpha1990_walls', 'superseded_by', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:06.411889+01');
INSERT INTO public.edges (src, dst, kind, creator, created_at) VALUES ('zrgamma1975_kings', 'zrbeta2001_harbour', 'refutes', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:25:06.411889+01');





















INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zralpha1990_walls', 0, 'The Walls of Zrtown', 'The walls of Zrtown and its harbour, as The Walls of Zrtown tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrbeta2001_harbour', 0, 'The Harbour of Zrtown', 'The walls of Zrtown and its harbour, as The Harbour of Zrtown tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrgamma1975_kings', 0, 'Kings of Zrland', 'The walls of Zrtown and its harbour, as Kings of Zrland tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zrdelta2010_survey', 0, 'A Survey of Zrland', 'The walls of Zrtown and its harbour, as A Survey of Zrland tells it.');
INSERT INTO public.source_chunks (citekey, ord, heading, body) VALUES ('zreps1999_lost', 0, 'A Lost Report', 'The walls of Zrtown and its harbour, as A Lost Report tells it.');












SELECT pg_catalog.setval('public.approvals_id_seq', 1, false);



SELECT pg_catalog.setval('public.article_versions_id_seq', 1, false);



SELECT pg_catalog.setval('public.manager_items_id_seq', 1, false);




