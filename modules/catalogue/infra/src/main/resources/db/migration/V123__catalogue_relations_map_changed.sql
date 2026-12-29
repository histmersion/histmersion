CREATE TRIGGER place_relations_map_changed AFTER INSERT OR DELETE OR UPDATE OR TRUNCATE ON public.place_relations
    FOR EACH STATEMENT EXECUTE FUNCTION public.histmersion_map_changed('places');
