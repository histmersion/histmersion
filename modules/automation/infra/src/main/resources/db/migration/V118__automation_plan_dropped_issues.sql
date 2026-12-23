ALTER TABLE public.approvals DISABLE TRIGGER USER;
UPDATE public.approvals a
   SET proposal = jsonb_set(
       a.proposal,
       '{dropped}',
       (SELECT jsonb_agg(
                   CASE WHEN jsonb_typeof(d.entry) = 'string'
                        THEN jsonb_build_object('group', 'Content', 'case', 'Text', 'text', d.entry, 'data', 'null'::jsonb)
                        ELSE d.entry
                   END
                   ORDER BY d.position)
          FROM jsonb_array_elements(a.proposal -> 'dropped') WITH ORDINALITY AS d(entry, position)))
 WHERE a.kind = 'article-plan'
   AND jsonb_typeof(a.proposal -> 'dropped') = 'array'
   AND EXISTS (SELECT 1
                 FROM jsonb_array_elements(a.proposal -> 'dropped') AS s(entry)
                WHERE jsonb_typeof(s.entry) = 'string');
ALTER TABLE public.approvals ENABLE TRIGGER USER;
