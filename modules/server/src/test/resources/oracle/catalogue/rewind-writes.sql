DELETE FROM public.place_overrides;
DELETE FROM public.place_aliases;
DELETE FROM public.place_removals;
DELETE FROM public.finding_places;
DELETE FROM public.place_names WHERE place_id = 'zz_camp_north';
DELETE FROM public.place_footprints WHERE place_id = 'zz_camp_north';
DELETE FROM public.place_relations WHERE child_id = 'zz_camp_north' OR parent_id = 'zz_camp_north';
DELETE FROM public.places WHERE id = 'zz_camp_north';
INSERT INTO public.places (id, label, kind, geom, period, source, properties, geom_clipped, dataset, import_source, import_ref, import_version, start_unknown, site_type, creator) VALUES
  ('zz_mound_dup', 'Zzmound (again)', 'site', ST_GeomFromText('POINT(37.21 38.11)', 4326), '(,)', NULL, NULL, NULL, 'local', NULL, NULL, NULL, false, NULL, '{"kind": "unattributed", "surface": "rest"}'),
  ('zz_lonely', 'Zzlonely', 'site', ST_GeomFromText('POINT(25 32)', 4326), '(,)', NULL, NULL, NULL, 'local', NULL, NULL, NULL, false, NULL, '{"kind": "unattributed", "surface": "rest"}');
UPDATE public.places SET period = '(,)'::int8range WHERE id = 'zz_well';
UPDATE public.places SET geom = ST_GeomFromText('POINT(35.5 39.2)', 4326) WHERE id = 'zz_port';
DELETE FROM public.place_names WHERE place_id = 'zz_hill' AND name = 'Zzhill Höyük' AND manual;
DELETE FROM public.attestations;
SELECT pg_catalog.setval('public.attestations_id_seq', 1, false);
DELETE FROM public.event_link_candidates;
DELETE FROM public.event_link_checks;
DELETE FROM public.event_participants;
DELETE FROM public.event_edges;
DELETE FROM public.event_datings;
DELETE FROM public.event_aliases;
DELETE FROM public.event_catalogue;
DELETE FROM public.event_import_parts;
DELETE FROM public.corrections WHERE target_kind = 'event';
SELECT pg_catalog.setval('public.corrections_id_seq', 1, false);
DELETE FROM public.events;
