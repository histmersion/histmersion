INSERT INTO places (id, label, kind, geom, period, import_source, creator) VALUES
('tile_zero_a', 'Legacy numeric range A', 'site', ST_SetSRID(ST_MakePoint(34.6, 40), 4326), int8range(0, 300, '[]'), 'wikidata', '{"kind":"unknown"}'),
('tile_zero_b', 'Legacy numeric range B', 'site', ST_SetSRID(ST_MakePoint(34.6, 40), 4326), int8range(0, 300, '[]'), 'wikidata', '{"kind":"unknown"}');
