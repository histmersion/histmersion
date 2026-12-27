INSERT INTO sources (citekey, title, authors, year, period, ocr_markdown, status, doi, creator) VALUES
  ('zqmaster', 'Żółć and Γραφή at V116', ARRAY['Synthetic author'], 1987, '[-1200,-1100]'::int8range,
   E'first line\nsecond line', 'assessed', '10.1234/zqmaster', '{"kind":"unattributed","surface":"rest"}'),
  ('zqcited', 'Cited at V116', ARRAY['Second author'], 2001, NULL, NULL, 'unassessed', NULL,
   '{"kind":"unattributed","surface":"mcp"}');
INSERT INTO source_aliases (alias, citekey) VALUES ('zqmasterold', 'zqmaster');
INSERT INTO source_identifiers (source_uid, scheme, value)
  SELECT uid, 'isbn', '9780000000116' FROM sources WHERE citekey = 'zqmaster';
INSERT INTO source_chunks (citekey, ord, body) VALUES ('zqmaster', 0, 'first line second line');
INSERT INTO edges (src, dst, kind, creator) VALUES
  ('zqmaster', 'zqcited', 'cites', '{"kind":"unattributed","surface":"rest"}');
INSERT INTO places (id, label, kind, geom, period, dataset, creator) VALUES
  ('zq-place', 'Zq Harbour', 'settlement', ST_GeomFromText('POINT(23.7 37.9)', 4326), '[-1500,-500]'::int8range,
   'local', '{"kind":"unattributed","surface":"rest"}');
INSERT INTO place_names (place_id, name) VALUES ('zq-place', 'Ζκ Λιμάνι');
INSERT INTO findings (id, citekey, claim, region_name, period, significance, creator) VALUES
  ('zq-finding-1', 'zqmaster', 'A harbour was built.', 'Attica', '[-1200,-1150]'::int8range, 'analysis',
   '{"kind":"unattributed","surface":"rest"}');
INSERT INTO finding_places (finding_id, place_id) VALUES ('zq-finding-1', 'zq-place');
INSERT INTO periods (id, label, period, dataset, creator) VALUES
  ('zq-period', 'Zq Late Bronze', '[-1600,-1050]'::int8range, 'local', '{"kind":"unattributed","surface":"rest"}');
INSERT INTO events (id, label, place_id, citekey, scale, wikidata, creator) VALUES
  ('zq-event', 'Zq harbour founded', 'zq-place', 'zqmaster', 'local', 'Q42', '{"kind":"unattributed","surface":"rest"}');
INSERT INTO event_participants (event_id, actor) VALUES ('zq-event', 'Zq founders');
INSERT INTO attestations (citekey, target_type, target_id, creator) VALUES
  ('zqmaster', 'event', 'zq-event', '{"kind":"unattributed","surface":"rest"}');
INSERT INTO assets (citekey, name, mime, bytes, sha256, creator) VALUES
  ('zqmaster', 'fig-1.png', 'image/png', decode('89504e470d0a1a0a00ff', 'hex'),
   '4f0e1c5c5c4c5a5d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5', '{"kind":"unattributed","surface":"rest"}');
INSERT INTO asset_links (citekey, asset_name, relation, target_type, target_id, creator) VALUES
  ('zqmaster', 'fig-1.png', 'depicts', 'place', 'zq-place', '{"kind":"unattributed","surface":"rest"}');
INSERT INTO articles (slug, title, kind, body, creator) VALUES
  ('zq-article', 'Zq harbours', 'topic', E'# Zq harbours\n\nSee [[zqmaster]].', '{"kind":"unattributed","surface":"rest"}');
INSERT INTO article_versions (slug, body, updated_at, creator) VALUES
  ('zq-article', E'# Zq harbours\n\nDraft.', '2026-11-30T10:00:00Z', '{"kind":"unattributed","surface":"rest"}');
INSERT INTO article_links (src_slug, target_kind, target) VALUES ('zq-article', 'source', 'zqmaster');
INSERT INTO article_aliases (alias, slug) VALUES ('zq-article-old', 'zq-article');
INSERT INTO goals (slug, title, status, creator) VALUES
  ('zq-goal', 'Zq harbours goal', 'active', '{"kind":"unattributed","surface":"rest"}');
INSERT INTO goal_links (goal_slug, kind, ref, creator) VALUES
  ('zq-goal', 'source', 'zqmaster', '{"kind":"unattributed","surface":"rest"}');
INSERT INTO jobs (id, kind, status, citekey, goal_slug, params, creator) VALUES
  ('zq-job-1', 'enrich-source', 'done', 'zqmaster', 'zq-goal', '{"depth":1}', '{"kind":"unattributed","surface":"rest"}');
INSERT INTO agent_steps (job_id, seq, attempt, name, kind, status) VALUES ('zq-job-1', 1, 1, 'read', 'agent', 'done');
INSERT INTO agent_state (key, value) VALUES ('zq-key', '{"cursor":7}');
INSERT INTO agent_managers (id, kind, goal_slug, state, creator) VALUES
  ('zq-manager', 'enrich', 'zq-goal', 'active', '{"kind":"unattributed","surface":"rest"}');
INSERT INTO manager_items (manager_id, kind, target, status, origin, run_id) VALUES
  ('zq-manager', 'source', 'zqmaster', 'done', 'selection', 'zq-job-1'),
  ('zq-manager', 'source', 'zqcited', 'pending', 'person', NULL);
INSERT INTO manager_events (manager_id, kind, text) VALUES ('zq-manager', 'started', 'Started at V116.');
INSERT INTO approvals (job_id, kind, proposal, subject, creator) VALUES
  ('zq-job-1', 'article-plan', '{"articles":[],"dropped":["a dropped topic",{"group":"Content","case":"Text","text":"kept","data":null}]}',
   'zq-goal', '{"kind":"unattributed","surface":"rest"}'),
  ('zq-job-1', 'source-patch', '{"fields":{"title":"Zq"}}', 'zqmaster', '{"kind":"unattributed","surface":"rest"}');
INSERT INTO queue_items (list, text, topic, actor, creator) VALUES
  ('acquire', 'Find 10.1234/zqwanted', 'zq', 'agents', '{"kind":"unattributed","surface":"rest"}'),
  ('tasks', 'Check Zq harbour', 'zq', 'person', '{"kind":"unattributed","surface":"rest"}');
INSERT INTO acquire_attempts (item_id, at, trigger, generation, outcome, failure)
  SELECT id, '2026-12-01T08:00:00Z', 'recheck', 'g1', 'failed', '{"kind":"unreachable","upstream":"openalex"}' FROM queue_items WHERE list = 'acquire';
INSERT INTO bookmarks (target_kind, target_id, label, creator) VALUES
  ('source', 'zqmaster', 'Read later', '{"kind":"unattributed","surface":"rest"}');
INSERT INTO notes (target_kind, target_id, body, creator) VALUES
  ('place', 'zq-place', 'A note at V116.', '{"kind":"unattributed","surface":"rest"}');
INSERT INTO read_marks (target_kind, target_id) VALUES ('article', 'zq-article');
INSERT INTO tombstones (uid, kind, origin) VALUES
  ('00000000-0000-0000-0000-00000000a116', 'source', '00000000-0000-0000-0000-000000000001');
INSERT INTO merges (bundle_id, bundle_sha256, from_instance, from_label) VALUES
  ('00000000-0000-0000-0000-00000000b116', 'abc116', '00000000-0000-0000-0000-000000000002', 'Another laptop');
INSERT INTO upstream_quota (upstream, day) VALUES ('openalex', '2026-12-01');
INSERT INTO seed_versions (name, version) VALUES ('zq-seed', 3);
