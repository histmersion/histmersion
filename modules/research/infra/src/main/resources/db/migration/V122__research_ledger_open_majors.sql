CREATE FUNCTION public.research_ledger_open_majors(ledger jsonb) RETURNS integer
    LANGUAGE sql IMMUTABLE PARALLEL SAFE
    AS $$
SELECT count(*)::integer
  FROM jsonb_array_elements(
         CASE WHEN jsonb_typeof(ledger -> 'entries') = 'array' THEN ledger -> 'entries' ELSE '[]'::jsonb END
       ) AS entry
 WHERE coalesce(entry ->> 'status', 'open') = 'open'
   AND entry -> 'finding' ->> 'severity' = 'major'
$$;

ALTER TABLE public.review_ledgers
    ADD COLUMN open_majors integer GENERATED ALWAYS AS (public.research_ledger_open_majors(ledger)) STORED;
