DO $$
DECLARE
    outside text;
BEGIN
    SELECT string_agg(violations.unknown, ', ' ORDER BY violations.unknown) INTO outside
      FROM (SELECT DISTINCT 'agent_managers.state ' || quote_literal(state) AS unknown
              FROM public.agent_managers
             WHERE state <> ALL (ARRAY['active', 'paused', 'stopped'])
            UNION
            SELECT DISTINCT 'manager_items.status ' || quote_literal(status)
              FROM public.manager_items
             WHERE status <> ALL (ARRAY['pending', 'held', 'active', 'done', 'stopped', 'failed', 'cancelled'])
            UNION
            SELECT DISTINCT 'manager_items.origin ' || quote_literal(origin)
              FROM public.manager_items
             WHERE origin <> ALL (ARRAY['selection', 'person', 'chain', 'hint', 'ingest', 'cron'])
            UNION
            SELECT DISTINCT 'manager_events.kind ' || quote_literal(kind)
              FROM public.manager_events
             WHERE kind <> ALL (ARRAY['started', 'settled', 'evaluated', 'stopped', 'escalated', 'held', 'hint',
                                      'paused', 'stall', 'starved', 'swept', 'ingested', 'cron', 'migrated',
                                      'approval', 'autopilot'])) AS violations;
    IF outside IS NOT NULL THEN
        RAISE EXCEPTION 'the managers'' stored vocabularies hold words Histmersion does not know: %', outside
            USING HINT = 'correct or remove those rows, then start the server again';
    END IF;
END
$$;
ALTER TABLE public.agent_managers
    DROP CONSTRAINT IF EXISTS agent_managers_state_check,
    ADD CONSTRAINT agent_managers_state_check
    CHECK (state = ANY (ARRAY['active'::text, 'paused'::text, 'stopped'::text]));
ALTER TABLE public.manager_items
    DROP CONSTRAINT IF EXISTS manager_items_status_check,
    ADD CONSTRAINT manager_items_status_check
    CHECK (status = ANY (ARRAY['pending'::text, 'held'::text, 'active'::text, 'done'::text, 'stopped'::text,
                               'failed'::text, 'cancelled'::text]));
ALTER TABLE public.manager_items
    DROP CONSTRAINT IF EXISTS manager_items_origin_check,
    ADD CONSTRAINT manager_items_origin_check
    CHECK (origin = ANY (ARRAY['selection'::text, 'person'::text, 'chain'::text, 'hint'::text, 'ingest'::text,
                               'cron'::text]));
ALTER TABLE public.manager_events
    DROP CONSTRAINT IF EXISTS manager_events_kind_check,
    ADD CONSTRAINT manager_events_kind_check
    CHECK (kind = ANY (ARRAY['started'::text, 'settled'::text, 'evaluated'::text, 'stopped'::text,
                             'escalated'::text, 'held'::text, 'hint'::text, 'paused'::text, 'stall'::text,
                             'starved'::text, 'swept'::text, 'ingested'::text, 'cron'::text, 'migrated'::text,
                             'approval'::text, 'autopilot'::text]));
