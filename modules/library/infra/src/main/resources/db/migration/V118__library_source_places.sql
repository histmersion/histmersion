CREATE TABLE public.source_places (
    citekey  text NOT NULL REFERENCES public.sources (citekey) ON UPDATE CASCADE ON DELETE CASCADE,
    place_id text NOT NULL REFERENCES public.places (id) ON UPDATE CASCADE ON DELETE CASCADE,
    label    text NOT NULL,
    PRIMARY KEY (citekey, place_id)
);

CREATE INDEX source_places_place ON public.source_places (place_id, citekey);

CREATE TABLE public.source_place_labels (
    citekey text    NOT NULL,
    label   text    NOT NULL,
    places  integer NOT NULL CHECK (places >= 0),
    PRIMARY KEY (citekey, label)
);

INSERT INTO public.source_places (citekey, place_id, label)
SELECT d.citekey, d.place_id, p.label
  FROM (SELECT DISTINCT f.citekey, fp.place_id
          FROM public.findings f JOIN public.finding_places fp ON fp.finding_id = f.id) d
  JOIN public.places p ON p.id = d.place_id;

INSERT INTO public.source_place_labels (citekey, label, places)
SELECT citekey, label, count(*)::int FROM public.source_places GROUP BY citekey, label;

CREATE FUNCTION public.histmersion_source_places_refresh(touched text[]) RETURNS void
    LANGUAGE sql
    AS $$
  DELETE FROM public.source_places sp
   WHERE sp.citekey = ANY (touched)
     AND NOT EXISTS (SELECT 1 FROM public.findings f JOIN public.finding_places fp ON fp.finding_id = f.id
                      WHERE f.citekey = sp.citekey AND fp.place_id = sp.place_id);
  INSERT INTO public.source_places (citekey, place_id, label)
  SELECT d.citekey, d.place_id, p.label
    FROM (SELECT DISTINCT f.citekey, fp.place_id FROM public.findings f
            JOIN public.finding_places fp ON fp.finding_id = f.id WHERE f.citekey = ANY (touched)) d
    JOIN public.places p ON p.id = d.place_id
  ON CONFLICT DO NOTHING;
$$;

CREATE FUNCTION public.histmersion_source_places_linked() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF TG_OP = 'TRUNCATE' THEN
    TRUNCATE public.source_places;
    RETURN NULL;
  END IF;
  IF TG_OP IN ('DELETE', 'UPDATE') THEN
    DELETE FROM public.source_places sp
     USING (SELECT DISTINCT f.citekey, o.place_id FROM old_rows o JOIN public.findings f ON f.id = o.finding_id) gone
     WHERE sp.citekey = gone.citekey AND sp.place_id = gone.place_id
       AND NOT EXISTS (SELECT 1 FROM public.findings f JOIN public.finding_places fp ON fp.finding_id = f.id
                        WHERE f.citekey = sp.citekey AND fp.place_id = sp.place_id);
  END IF;
  IF TG_OP IN ('INSERT', 'UPDATE') THEN
    INSERT INTO public.source_places (citekey, place_id, label)
    SELECT d.citekey, d.place_id, p.label
      FROM (SELECT DISTINCT f.citekey, n.place_id FROM new_rows n JOIN public.findings f ON f.id = n.finding_id) d
      JOIN public.places p ON p.id = d.place_id
    ON CONFLICT DO NOTHING;
  END IF;
  RETURN NULL;
END
$$;

CREATE FUNCTION public.histmersion_source_places_findings() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF TG_OP = 'DELETE' THEN
    PERFORM public.histmersion_source_places_refresh(ARRAY(SELECT DISTINCT o.citekey FROM old_rows o));
  ELSE
    PERFORM public.histmersion_source_places_refresh(ARRAY(
      SELECT DISTINCT moved.citekey
        FROM ((SELECT o.id, o.citekey FROM old_rows o EXCEPT SELECT n.id, n.citekey FROM new_rows n)
              UNION ALL
              (SELECT n.id, n.citekey FROM new_rows n EXCEPT SELECT o.id, o.citekey FROM old_rows o)) moved));
  END IF;
  RETURN NULL;
END
$$;

CREATE FUNCTION public.histmersion_source_places_relabelled() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  UPDATE public.source_places sp SET label = n.label
    FROM new_rows n
   WHERE sp.place_id = n.id AND sp.label IS DISTINCT FROM n.label
     AND NOT EXISTS (SELECT 1 FROM old_rows o WHERE o.id = n.id AND o.label = n.label);
  RETURN NULL;
END
$$;

CREATE FUNCTION public.histmersion_source_place_labels_counted() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF TG_OP = 'TRUNCATE' THEN
    TRUNCATE public.source_place_labels;
    RETURN NULL;
  END IF;
  IF TG_OP IN ('DELETE', 'UPDATE') THEN
    UPDATE public.source_place_labels l SET places = l.places - d.n
      FROM (SELECT o.citekey, o.label, count(*)::int AS n FROM old_rows o GROUP BY o.citekey, o.label) d
     WHERE l.citekey = d.citekey AND l.label = d.label;
    DELETE FROM public.source_place_labels l USING (SELECT DISTINCT o.citekey, o.label FROM old_rows o) d
     WHERE l.citekey = d.citekey AND l.label = d.label AND l.places = 0;
  END IF;
  IF TG_OP IN ('INSERT', 'UPDATE') THEN
    INSERT INTO public.source_place_labels (citekey, label, places)
    SELECT n.citekey, n.label, count(*)::int FROM new_rows n GROUP BY n.citekey, n.label
    ON CONFLICT (citekey, label) DO UPDATE SET places = source_place_labels.places + EXCLUDED.places;
  END IF;
  RETURN NULL;
END
$$;

CREATE TRIGGER finding_places_source_places_insert AFTER INSERT ON public.finding_places
    REFERENCING NEW TABLE AS new_rows FOR EACH STATEMENT EXECUTE FUNCTION public.histmersion_source_places_linked();

CREATE TRIGGER finding_places_source_places_delete AFTER DELETE ON public.finding_places
    REFERENCING OLD TABLE AS old_rows FOR EACH STATEMENT EXECUTE FUNCTION public.histmersion_source_places_linked();

CREATE TRIGGER finding_places_source_places_update AFTER UPDATE ON public.finding_places
    REFERENCING OLD TABLE AS old_rows NEW TABLE AS new_rows
    FOR EACH STATEMENT EXECUTE FUNCTION public.histmersion_source_places_linked();

CREATE TRIGGER finding_places_source_places_truncate AFTER TRUNCATE ON public.finding_places
    FOR EACH STATEMENT EXECUTE FUNCTION public.histmersion_source_places_linked();

CREATE TRIGGER findings_source_places_delete AFTER DELETE ON public.findings
    REFERENCING OLD TABLE AS old_rows FOR EACH STATEMENT EXECUTE FUNCTION public.histmersion_source_places_findings();

CREATE TRIGGER findings_source_places_update AFTER UPDATE ON public.findings
    REFERENCING OLD TABLE AS old_rows NEW TABLE AS new_rows
    FOR EACH STATEMENT EXECUTE FUNCTION public.histmersion_source_places_findings();

CREATE TRIGGER places_source_places_relabel AFTER UPDATE ON public.places
    REFERENCING OLD TABLE AS old_rows NEW TABLE AS new_rows
    FOR EACH STATEMENT EXECUTE FUNCTION public.histmersion_source_places_relabelled();

CREATE TRIGGER source_places_labels_insert AFTER INSERT ON public.source_places
    REFERENCING NEW TABLE AS new_rows FOR EACH STATEMENT EXECUTE FUNCTION public.histmersion_source_place_labels_counted();

CREATE TRIGGER source_places_labels_delete AFTER DELETE ON public.source_places
    REFERENCING OLD TABLE AS old_rows FOR EACH STATEMENT EXECUTE FUNCTION public.histmersion_source_place_labels_counted();

CREATE TRIGGER source_places_labels_update AFTER UPDATE ON public.source_places
    REFERENCING OLD TABLE AS old_rows NEW TABLE AS new_rows
    FOR EACH STATEMENT EXECUTE FUNCTION public.histmersion_source_place_labels_counted();

CREATE TRIGGER source_places_labels_truncate AFTER TRUNCATE ON public.source_places
    FOR EACH STATEMENT EXECUTE FUNCTION public.histmersion_source_place_labels_counted();

ANALYZE public.source_places;

ANALYZE public.source_place_labels;
