CREATE INDEX finding_places_place_finding ON public.finding_places (place_id, finding_id);

CREATE INDEX findings_id_citekey ON public.findings (id) INCLUDE (citekey);
