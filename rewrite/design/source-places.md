# Where a source is: the derived `source_places` table (design, 2026-12-23)

Status: **implemented** (branch `source-places`, 2026-12-24; §11 records what was built and how it differs from the
proposal; the owner's answers to §10 are in §10). Follow-up to the M12 performance audit (`git show
perf-fixes:rewrite/m12/perf-audit.md`, §3.5, §3.6 and §7), whose fixes left two interactive paths over the 100 ms
budget: the **first** places-facet call for a filter (~1.4 s: `linked` + `faceted(Places)` union 1.94 M rows) and
the **regional** histogram groupings (`Region`, `TimeRegion`, `RegionTime`; 1.9 s cold: `grown` aggregates every
finding's places). Both read the same relation, "source *s* has a finding placed at place *p*", rebuilt from
1.92 M `finding_places` rows on every call. This document defines it as a stored, derived table, says how it is kept
current, rewrites the two statements over it and measures the gain on live without writing.

Base: `origin/next` at `3f4312d4db`, with the perf lane's statements (`perf-fixes` at `6cab5c66e5`,
`PostgresSearchRepository`, `SearchService`). Live volumes on 2026-12-23: findings 17 601, `finding_places`
1 923 613 (232 MB heap, 569 MB with indexes), sources 1 442 (1 310 with at least one placed finding), distinct placed
places 17 968.

## 1. Summary

| | today | over the derived tables | verdict |
|---|---|---|---|
| table size | — | `source_places` **515 136** rows (≈ 57 MB heap + ≈ 80 MB in two indexes); `source_place_labels` **98 980** rows (≈ 12 MB) | |
| building both from scratch (migration backfill, rebuild, restore) | — | 0.96 s for the pairs unloaded, 3.0 s under load; with labels and inserts ≈ 3–6 s | once |
| places facet, first call, all sources | 0.42 + 1.0 s (audit, unloaded); 5.6 s simulated under load | query part ≈ **240 ms** under load (est. 80–120 ms unloaded) | 4–6× faster; at the budget's edge for the unfiltered library only |
| places facet, first call, topic `aegean` (280 sources) | exceeded the query tool's statement timeout | query part ≈ **113 ms** under load, ~50 ms of it scanning the whole simulated table (a real table reads 28 064 rows by index); est. **40–60 ms** | meets |
| regional tree rows (sources unit, −3000…2000, no filter) | 1.93 s cold (audit) | query part ≈ **680 ms** under load; still ships 515 136 place ids in 1 085 rows | the statement alone does **not** meet the budget; §6 adds the in-memory placed index that does: as built, a warm request runs only `timedSources` (24 ms on live, §7) and grows the tree in memory |
| write: one source re-placed (largest, 11 130 links → 761 pairs) | — | 7.6 ms per refresh | |
| write: one place re-materialised (largest, `eastern_mediterranean`, 4 262 links) | — | 12 ms | |

All figures are database execution time from `EXPLAIN ANALYZE` on live through the read-only `query` tool (§7). The
machine was shared with other agents' builds (load average 11–24 on 14 cores while measuring), so absolute figures
run 2–3× above an idle machine; the same build statement took 0.96 s at load 11 and 3.0 s at load 23.

## 2. What "a source is at a place" means

The definition is exactly what next's statements compute today, nothing wider:

> `(c, p)` is in `source_places` **iff** some finding `f` with `f.citekey = c` has a row `(f.id, p)` in
> `finding_places`.

- **Direct places only.** `finding_places` is itself derived (the gazetteer's `insertAssignments`: by area, point,
  geocode, name, placeholder and resolution; `rebuildFindings`, `materialisePlaces`, `materialiseSources`), and
  whatever it holds counts, imported places included. Place-hierarchy **ancestors are not added**: the facet counts
  the labels of the direct places (`valued`, Places case), and the tree computes ancestors in memory from the
  gazetteer (`Tree.Regions.ancestors`). Adding ancestors would change both answers.
- **Not attestations, not `regions`, not `region_name`.** `attestations` play no part in either statement. A
  source's `regions` array and its findings' `region_name` strings stay separate inputs of the facet (two of its three
  `UNION` branches), read from `sources` and `findings` as today.
- **No time.** A finding's period does not gate the pair. The regional tree's window test (`fp.within`, the
  lateral's span) stays on `findings`, as today; `filter.spanning(Filter.Bounds.open)` already removes the span from
  the finding predicate whose places it lists.
- **Labels.** `source_place_labels` is `(c, label, n)`: `n` is the number of places of `c` whose `places.label` is
  exactly `label` (case kept: the facet's `mode()` picks the most frequent spelling among distinct `(citekey, value)`
  pairs, so `Rome` and `rome` stay distinct rows, as the `UNION` keeps them today).

What the table answers is therefore equal, row for row, to `SELECT DISTINCT f.citekey, fp.place_id FROM findings f
JOIN finding_places fp ON fp.finding_id = f.id`. That query is the table's **specification**, used by the migration's
backfill, the rebuild, the data check and the contract law (§4.4).

## 3. Schema (one forward migration)

The migration ships with the cut-over release (owner, Q1). New versions must be consecutive from V117 (`[E-MIG]`), so
it is **`V118__library_source_places.sql`** (in `modules/library/infra/src/main/resources/db/migration/`, beside
V117), the next free version on its base; the M9 stack's `V118__automation_plan_dropped_issues.sql` is not on that
base, and whichever of the two lands second renumbers. The rollback consequences are in §8.

```sql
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
```

- `PRIMARY KEY (citekey, place_id)` serves the per-source reads (facet restricted to the chosen citekeys, the tree's
  per-source list in place order, the refresh of one source). `source_places_place` serves the foreign keys' cascades
  from `places` (a place delete or id change must not scan 515 k rows), the relabel trigger and a future
  `placedAt` rewrite (§5.3).
- `label` is carried in `source_places` so that the labels table can be kept by counting changed rows alone, even when
  the place row is already gone (a place delete cascades: its label is no longer readable from `places`).
- `source_place_labels` has **no foreign key**. It has exactly one writer, the trigger on `source_places`; a cascade
  of its own would race that trigger on a citekey rename and count twice.

The migration backfills before it creates the triggers, in one transaction:

```sql
INSERT INTO public.source_places (citekey, place_id, label)
SELECT DISTINCT f.citekey, fp.place_id, p.label
  FROM public.findings f JOIN public.finding_places fp ON fp.finding_id = f.id JOIN public.places p ON p.id = fp.place_id;
INSERT INTO public.source_place_labels (citekey, label, places)
SELECT citekey, label, count(*)::int FROM public.source_places GROUP BY citekey, label;
ANALYZE public.source_places; ANALYZE public.source_place_labels;
```

(Join `places` after the `DISTINCT` if the planner hashes all 1.8 M places, as it did in §7's first facet attempt:
`SELECT d.citekey, d.place_id, p.label FROM (SELECT DISTINCT …) d JOIN places p …`.) Measured cost of the pairs: 0.96 s
unloaded; the whole backfill with the inserts, two indexes and the labels is estimated at 3–6 s on live. The data
check the migration rules require (`../migration.md` §3) is the specification query: after the migration, the table
and the query differ by zero rows.

## 4. Keeping it current

### 4.1 Why triggers, not repository code or a rebuild job

- **Cascades write `finding_places` without any repository seeing it.** `finding_places` references `findings` and
  `places` with `ON UPDATE CASCADE ON DELETE CASCADE`, and `findings` references `sources` the same way. A source
  delete or rename, a finding replaced by a source write, a place merged (`PostgresPlaceSourceReferrer`: `UPDATE
  finding_places SET place_id = …`) or deleted all change the relation through Postgres alone.
- **The writers belong to another area.** Nine statements in `catalogue` write `finding_places`
  (`PostgresGazetteerRepository` ×7, `PostgresPlaceCheckRepository`, `PlaceWriteQueries`), a table the library owns
  (`LibraryProtocol.tables`). Maintaining a library table from catalogue code would add a Direction violation
  (catalogue below library); a trigger keeps the coupling where it already is, in the foreign keys.
- **The schema already does this.** `map_changes` (`histmersion_map_changed`) and the undated-cells invalidation
  (`histmersion_undated_changed`, statement-level with transition tables on `places`) are trigger-maintained derived
  data in the adopted schema; the rewrite keeps triggers on (`../migration.md` §2, `features.md` §2: "the triggers'
  effects … are pure functions applied in the same step").
- **A rebuild job would serve stale facets.** The facet and tree caches are keyed by the `corpus`+`places`
  generation (`Search.Generation`), which the existing triggers bump in the writing transaction. Same-transaction
  maintenance keeps "generation N ⇒ table at N" true without a second version counter; a job would need one, and a
  request between the write and the job would cache a wrong answer under the new generation.
- Rollback benefit: the old application's writes keep the tables current too (§8).

### 4.2 The triggers

Every action is one of two shapes, both **idempotent and independent of the order** in which Postgres runs cascades
and statement triggers: *insert the pairs the specification now holds for these keys* (`ON CONFLICT DO NOTHING`) and
*delete the pairs of these keys the specification no longer supports* (`NOT EXISTS` against `findings` ⋈
`finding_places`). Transition tables require one trigger per event (`REFERENCING` is refused with several events or
with a column list), so each row below is its own `CREATE TRIGGER … FOR EACH STATEMENT`.

| table, event | keys | action |
|---|---|---|
| `finding_places` INSERT (`new_rows`) | pairs `(f.citekey, n.place_id)` of `new_rows ⋈ findings` | insert them with `places.label`, `ON CONFLICT DO NOTHING` |
| `finding_places` DELETE (`old_rows`) | pairs of `old_rows ⋈ findings` (a cascaded finding is already gone and contributes none: see `findings` DELETE) | delete those pairs that lack support |
| `finding_places` UPDATE (`old_rows`, `new_rows`) | both | DELETE's action on `old_rows`, then INSERT's on `new_rows` (place merges) |
| `finding_places` TRUNCATE | all | `TRUNCATE source_places` |
| `findings` DELETE (`old_rows`) | citekeys of `old_rows` | `histmersion_source_places_refresh(citekeys)` |
| `findings` UPDATE (`old_rows`, `new_rows`, paired by `uid`) | old and new citekeys of rows whose `citekey` or `id` changed; none for other updates | refresh those citekeys |
| `places` UPDATE (`new_rows`) | places in `new_rows` | `UPDATE source_places SET label = n.label … WHERE place_id = n.id AND label IS DISTINCT FROM n.label` |
| `source_places` INSERT / DELETE / UPDATE | `(citekey, label)` groups of the transition rows | `source_place_labels.places` ± the group's count; delete the groups that reach 0 |
| `source_places` TRUNCATE | all | `TRUNCATE source_place_labels` |

```sql
CREATE FUNCTION public.histmersion_source_places_refresh(touched text[]) RETURNS void LANGUAGE sql AS $$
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

CREATE FUNCTION public.histmersion_source_places_removed() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  DELETE FROM public.source_places sp
   USING (SELECT DISTINCT f.citekey, o.place_id FROM old_rows o JOIN public.findings f ON f.id = o.finding_id) gone
   WHERE sp.citekey = gone.citekey AND sp.place_id = gone.place_id
     AND NOT EXISTS (SELECT 1 FROM public.findings f JOIN public.finding_places fp ON fp.finding_id = f.id
                      WHERE f.citekey = sp.citekey AND fp.place_id = sp.place_id);
  RETURN NULL;
END $$;

CREATE FUNCTION public.histmersion_source_place_labels_counted() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP IN ('DELETE', 'UPDATE') THEN
    UPDATE public.source_place_labels l SET places = l.places - d.n
      FROM (SELECT citekey, label, count(*)::int AS n FROM old_rows GROUP BY citekey, label) d
     WHERE l.citekey = d.citekey AND l.label = d.label;
    DELETE FROM public.source_place_labels l USING (SELECT DISTINCT citekey, label FROM old_rows) d
     WHERE l.citekey = d.citekey AND l.label = d.label AND l.places = 0;
  END IF;
  IF TG_OP IN ('INSERT', 'UPDATE') THEN
    INSERT INTO public.source_place_labels (citekey, label, places)
    SELECT citekey, label, count(*)::int FROM new_rows GROUP BY citekey, label
    ON CONFLICT (citekey, label) DO UPDATE SET places = source_place_labels.places + EXCLUDED.places;
  END IF;
  RETURN NULL;
END $$;
```

The INSERT function for `finding_places` mirrors the refresh's second statement over `new_rows`; the `findings` and
`places` functions are the table's rows above. The support test (`NOT EXISTS`) is driven from `findings_citekey`
(≤ 24 findings per source on live, 12 on average) into `finding_places_pkey (finding_id, place_id)`, so it never
walks a polity's 41 k `finding_places` rows; the existing indexes suffice.

The counted labels table stays exact because every change to `source_places`, whatever its cause (these triggers,
the foreign keys' cascades from `sources` and `places`, the relabel), passes through `source_places`' own transition
tables exactly once. The only ways around that are `TRUNCATE` (covered) and `session_replication_role = replica`
(a data-only restore with `--disable-triggers`), which §4.4's check catches.

`source_places` is not added to `map_changes`: it changes only inside a statement on `finding_places`, `findings` or
`places`, all of which already bump the `corpus` or `places` group, so `Search.Generation` covers it.

### 4.3 The InMemory twin

`SearchService.InMemory` keeps no stored derivation: it computes from `placed: SharedState[Vector[Search.Placed]]` on
each read (`facets`: `linked.flatMap(_.places)` labelled through `site.places.labelled`; `treeRows`: the matched
findings' `links`). That already **is** the specification applied in the same step, so the twin needs no change in
behaviour. The slice adds one pure function to the model, `SourcePlaces.of(placed): Vector[(Citekey, Place.Id)]`
(distinct, ordered by citekey then place id), and both twins' places facet and tree use it, so the specification has
one Scala statement next to its one SQL statement.

### 4.4 Proof that it is current

- **Contract law (Postgres twin).** After every operation of the catalogue and library contract suites that writes
  sources, findings, places or `finding_places` (source put, patch, delete and rename; place merge, delete and label
  edit; `materialiseSources`, `materialisePlaces`, `rebuildFindings`), the suites compare `source_places` with the
  specification query and `source_place_labels` with `GROUP BY citekey, label` over it: both differences are empty.
  A generated-sequence law (G98) runs random write sequences and checks the same after each step.
- **The twins agree** on the facet and tree answers through the existing `SearchService` contract suite, now with
  fixtures in which two places share a label, a place is merged into another, a source is renamed and a finding is
  moved between sources.
- **Data check.** The library registers a `source-places-current` rule (difference counts against the specification)
  with a safe fix, the rebuild: `TRUNCATE source_places` (which empties the labels by trigger) and the backfill's two
  inserts, in one transaction under `LOCK TABLE finding_places IN SHARE MODE`.
- **Cache registration.** `LibraryProtocol.contribution` gains `CacheSpec(Name("source-places"), Label("sources by
  placed finding"), Holding.InTables(Vector(source_places, source_place_labels)), Vector(CacheSpec.Event.Restored))`
  and owns both tables (`OwnedTable`), like the catalogue's undated cells.

## 5. The rewritten statements

### 5.1 Places facet (`linked` + `faceted(Places)`)

`linked` is removed, and with it the `labelled` round trip that shipped 17 968 ids and two 18 k-element arrays.
`Search.Repository.facets` loses its `labels` parameter; the Places branch of `valued` reads the labels table:

```sql
WITH chosen AS MATERIALIZED (
       SELECT s.citekey, s.tags, s.authors, s.regions, s.topics, s.status, s.source FROM sources s WHERE <where>),
     valued(citekey, v) AS (
       SELECT c.citekey, x FROM chosen c, unnest(c.regions) x
       UNION SELECT f.citekey, f.region_name FROM findings f JOIN chosen c ON c.citekey = f.citekey
              WHERE f.region_name IS NOT NULL
       UNION SELECT l.citekey, l.label FROM source_place_labels l JOIN chosen c ON c.citekey = l.citekey)
SELECT mode() WITHIN GROUP (ORDER BY v), count(DISTINCT citekey)::int FROM valued
 WHERE v IS NOT NULL AND v <> ''
 GROUP BY lower(v) ORDER BY count(DISTINCT citekey) DESC, lower(v) ASC
```

Equal to today's: today's third branch is `(f.citekey, label of fp.place_id)` over the chosen sources' findings,
restricted to the labels of `linked`, which is the same filter's full set of placed places, so the restriction
removes nothing; `UNION` deduplicates `(citekey, v)`, which the labels table already is. The perf lane's remembered
list (per field, filter, scope and generation) stays: the derived table makes the first call cheap, the cache keeps
the following keystrokes free.

### 5.2 Regional tree rows (`grown`, `Tree.Places.Listed`, sources and starts units)

When the filter has no finding-level place criteria (`!filter.placeCriteria`: no tags, no places, no box), the
findings whose places `regionalSources` lists are all of the source's findings (`findingWhere(filter.spanning(open))`
is `TRUE`), so the list is the source's `source_places`:

```sql
SELECT NULL::text, s.citekey, s.title, coalesce(lower(s.period), fp.first),
       coalesce(upper(s.period) - 1, fp.last), coalesce(pl.places, '{}'::text[])
  FROM sources s
  LEFT JOIN LATERAL (
    SELECT min(lower(f.period)) AS first, max(upper(f.period) - 1) AS last, count(*) AS matched,
           count(*) FILTER (WHERE f.period && <window>) AS within
      FROM findings f WHERE f.citekey = s.citekey) fp ON true
  LEFT JOIN LATERAL (
    SELECT array_agg(sp.place_id ORDER BY sp.place_id) AS places
      FROM source_places sp WHERE sp.citekey = s.citekey) pl ON true
 WHERE <where(sourceOnly)> AND (s.period && <window> OR fp.within > 0) <ranked>
```

The first lateral is `timedSources`' own, unchanged. `array_agg(DISTINCT
l.place_id)` sorts by the column's collation, as `ORDER BY sp.place_id` does, so the arrays are identical. With
`placeCriteria` the statement stays as it is: the matched findings are then a subset whose places the derived table
does not hold, and the subset is small by construction. The findings unit (`ARRAY(SELECT fp.place_id … WHERE
fp.finding_id = f.id)`) lists places per finding and is not served by a per-source table; it stays.

### 5.3 Optional: the places filter

`placedAt` (`EXISTS (… findings f JOIN finding_places fp … AND fp.place_id = ANY($ids))`) can read
`EXISTS (SELECT 1 FROM source_places sp WHERE sp.citekey = s.citekey AND sp.place_id = ANY($ids))`. It already meets
the budget (32 ms with 407 ids, audit #16), so this is left to the slice's judgement; it would not change answers.

## 6. What the table does not fix, and the step that does

The regional tree still needs **every row's place list** (`Tree.Row.places`), because `Tree.Regions` computes each
row's live ancestors as of the asked year. Over the table the statement loses the 1.92 M-row join and the disk sort
of the aggregation, but it still returns 515 136 ids (17.8 MB spilled by the final sort in §7's run), and the request
then asks `places.gazetteer` for the 17 968 distinct ids (19 253 nodes with their ancestors: ≈ 140 ms under load once
the ids are known; the recursive statement as written hashes all 1.8 M places when its estimate is wrong, and timed
out in one run). Neither of those is under 100 ms, with or without the table.

The step that makes the regional tree interactive is the perf lane's own pattern (the sites snapshot, the remembered
chunks and facets): a **placed index per generation**, held in memory by `SearchService.Implementation`, built off the
request path when `Search.Generation` changes:

- `byCitekey: Map[Citekey, Vector[Place.Id]]` from one index-ordered scan of `source_places` (515 k rows, interned
  ids: a few MB), and
- `gazetteer: Place.Gazetteer` for all placed places, from the rewritten upward statement
  (`p.id = ANY(ARRAY(SELECT … FROM up))`, which keeps the index plan: 475 ms for the whole set under load, against
  the timeout of the join form).

A regional tree request then runs `timedSources` (25 ms warm, audit §7 #20) and attaches `byCitekey(row.citekey)`;
the gazetteer is the held one (`Regions` only reads the nodes the rows reach). The InMemory twin does the same over
`SourcePlaces.of(placed)`. Two risks to measure in the slice: `Tree.Regions.at` filters every row for every candidate
node (`rows.filter(…)`), which is O(nodes × rows) and must be indexed once per request; and the unfiltered facet
(≈ 240 ms under load, §7) — warm the remembered empty-filter facet off-request with the same generation trigger if
the slice's unloaded measurement is above 100 ms.

## 7. Measurements on live (read only)

Method: one `EXPLAIN (ANALYZE)` per statement through `mcp__histmersion__query`, pure `SELECT`s only, the derived
tables **simulated** as `MATERIALIZED` CTEs inside the same statement. The CTE node's `actual time` is the building
cost; the statement's execution time minus the moment the CTE was complete is the querying cost. A CTE is a
tuplestore without indexes, spilled to disk above `work_mem`, so the querying figures are upper bounds for a real
table: they include scanning the whole simulated table where a real one reads only the chosen citekeys by its primary
key.

| statement | load avg | building | querying | total |
|---|---|---|---|---|
| pairs: `SELECT DISTINCT f.citekey, fp.place_id …` (515 136 rows; HashAggregate, 64 MB temp) | ~11 | 962 ms | — | 962 ms |
| same | ~23 | 2 988 ms | — | 2 988 ms |
| sizes: 515 136 pairs; 98 980 `(citekey, label)`; 98 952 case-folded; 7 958 labels; 1 310 sources | | | | |
| per source: 1 310 placed; places per source p50 358, p99 1 302, max 2 585; links per source p99 7 006, max 11 130 | | | | |
| facet today, all sources (labels via `places` for the linked ids, then `faceted`): Append 1 941 322 rows, 7.69 M buffer hits | ~15 | 664 ms (`linked` + labels) | ≈ 4 920 ms | 5 587 ms |
| facet today, topic `aegean` | ~15 | | | statement timeout |
| facet over pairs, all sources, labels by hashing all `places` | ~11 | 852 ms | ≈ 2 590 ms | 3 439 ms |
| facet over pairs, all sources, labels for the 17 968 placed ids | ~11 | 852 ms | ≈ 1 650 ms | 2 507 ms |
| **facet over labels table, all sources** (10 468 values) | ~15 | 1 918 ms | **≈ 238 ms** | 2 156 ms |
| **facet over labels table, topic `aegean`** (280 sources, 4 044 values; 28 064 label rows chosen) | ~20 | 7 096 ms | **≈ 113 ms** to the sorted result | 7 271 ms |
| **regional rows over pairs** (sources unit, −3000…2000, no filter; 1 085 rows) | ~15 | 1 593 ms | **≈ 680 ms** | 2 275 ms |
| gazetteer of all placed places (19 253 nodes), index form | ~15 | 335 ms (distinct ids from `finding_places`) | ≈ 140 ms | 475 ms |
| gazetteer, `JOIN up` form | ~15 | | | 4.4 s (hashes all places); timeout with `ORDER BY` |
| refresh of the largest source (`chen2013_primeval`: 24 findings, 11 130 links → 761 pairs) | ~15 | — | 7.6 ms | 7.6 ms |
| pairs of the most linked place (`eastern_mediterranean`: 4 262 links → 669 `(citekey, label)`) | ~15 | — | 12 ms | 12 ms |
| 2026-12-24, as built: `timedSources`, the regional rows' statement once the places come from the held index (sources unit, −3000…2000, no filter; 1 085 rows) | ~14 | — | **24 ms** | 24 ms |
| 2026-12-24: gazetteer of all placed places, join form as shipped (ids distinct from `finding_places` in a CTE, nested loop into `places_pkey`) | ~14 | 101 ms (ids) | ≈ 32 ms | 133 ms |
| 2026-12-24: the same, `p.id = ANY(ARRAY(SELECT id FROM up))` form | ~14 | ≈ 100 ms (ids) | ≈ 380 ms | 480 ms |

Reading the facet rows: of the old statement's time, ≈ 90 % is the 1.94 M-row branch; the place-level table removes
the fan-out but still deduplicates 515 k pairs into 104 k `(citekey, label)` pairs per call (1.6–2.6 s); only the
label-level table brings the per-call volume down to the ~117 k values the facet actually groups (99 k labels, 12.8 k
`region_name`, 4.9 k `regions`). For the topic filter the real table reads 28 064 rows by index instead of scanning
98 980; scanning the simulated table was ≈ 50 ms of the 113 ms, so the expected query time is 40–60 ms at this load.

## 8. Write path, backups, bundles and rollback

**Write cost.** A source write (`materialiseSources` for one source: one `DELETE` and six `INSERT … SELECT`
statements on `finding_places`) fires the pair triggers seven times over at most that source's rows (≤ 11 130 links,
≤ 761 pairs; one refresh measured 7.6 ms) plus the label counter over the changed pairs: an estimated **20–60 ms**
added to a write that already runs the spatial matchers. A place edit (`materialisePlaces`) touches the place's pairs
only (the largest place: 12 ms for its pairs), plus one relabel pass when the label changes. A place merge or delete
cascades through `source_places_place`. The bulk paths pay once per statement over their transition tables:
`rebuildFindings` (delete all, six inserts) adds roughly one full build, **≈ 3–6 s**, to a job that runs for minutes;
a gazetteer import that updates many places pays one join of its `new_rows` with `source_places` per statement, the
same shape the existing `places_undated_update` trigger already pays.

**Backups.** Both tables are derived. `LibraryProtocol.backup.rowsLeftOut` lists them, so `pg_dump` writes their
definitions without rows (`Schema.Table.excludedRows`, `--exclude-table-data`; ~70 MB less per archive). A restore
creates triggers in the post-data section, after the rows of `finding_places` are loaded, so the triggers do not fire
during it; `CacheSpec.Event.Restored` marks the cache stale and the rebuild (§4.4) refills both tables (≈ 3–6 s)
before the server serves. The `source-places-current` check would also report the empty tables.

**Bundles.** Not carried. `finding_places` is not carried either (`LibraryProtocol.carried`): an import writes
sources and findings, the import's `materialiseSources` rebuilds their `finding_places`, and the triggers follow.
Nothing in the exchange format changes. The bundle stamp needs a decision: the migration creates tables and fills
rows, so under today's rule (`Migrator.lastDataChange`, `MigrationStampSuite`: index-only migrations do not raise the
stamp) it would raise `schemaVersion` from 116, and the current application would refuse the new application's
bundles. Decided (Q2): it is a **derived-only** migration beside the index-only ones (every table it creates is
registered as a `CacheSpec.Holding.InTables` cache with rows left out of backups; every other statement is a
function, a trigger or the backfill), declared in `Migrator.derivedOnly` and proven by `MigrationStampSuite`, so the
stamp stays 116.

**Rollback.** Since the owner decision of 2026-12-22 a rollback is a restore of the pre-cut-over backup into the old
application (`../migration.md` §5), so the migration needs no inverse and no drop script.

## 9. The slice

1. `V119__library_source_places.sql` (or V118, §3): tables, indexes, functions, triggers, backfill, `ANALYZE`; its
   data check; `MigrationStampSuite`'s derived-only declaration; the rollback script's drop.
2. Library model: `SourcePlaces.of` and its use in both twins' facet and tree; `LibraryProtocol`: owned tables,
   `rowsLeftOut`, `CacheSpec`, the `source-places-current` rule and its rebuild fix.
3. `PostgresSearchRepository`: drop `linked`, the facet's Places branch over `source_place_labels`, `regionalSources`
   over `source_places` when `!placeCriteria`; `SearchSqlSuite` snapshots.
4. Contract suites: the derived-equals-specification law after every writing operation (catalogue and library), the
   generated-sequence law, the twins' facet and tree fixtures of §4.4.
5. The placed index per generation for the regional tree (§6), with the `Tree.Regions.at` index.
6. Re-measure on a restored `*_test` copy at idle: the facet's first call (all sources, a topic, a words filter), each
   regional grouping, `materialiseSources` and `materialisePlaces` before and after, and `rebuildFindings`.

## 10. Owner questions

| # | question | proposal | owner, 2026-12-24 |
|---|---|---|---|
| Q1 | Ship at the cut-over (taking V118, moving goal history to V119) or after the rollback window as `../migration.md` requires? | after the window, unless the owner wants the facet fixed in the cut-over release; the rollback drop is ready either way | at the cut-over, next free version (V118 on its base) |
| Q2 | May a migration whose only tables are registered derived caches keep the bundle stamp (derived-only, like index-only)? | yes | yes |
| Q3 | Is the regional tree's in-memory placed index (§6) acceptable as the second half of this fix? | yes: the table alone leaves the tree at ~0.7 s under load | yes |

## 11. As built (2026-12-24)

Commits on `source-places`: the migration and the derived-only stamp; the facet and tree over the tables with the held
index; the check, rebuild, registration and laws; this record.

- **Migration.** `V118__library_source_places.sql` as §3–4.2, with one plpgsql function per table
  (`histmersion_source_places_linked` for the four `finding_places` events, `…_findings` for `findings` DELETE and
  UPDATE, `…_relabelled` for `places` UPDATE, `histmersion_source_place_labels_counted` for the four `source_places`
  events) plus `histmersion_source_places_refresh(text[])`: eleven triggers. A `findings` UPDATE refreshes only the
  citekeys of rows whose `(id, citekey)` changed; the relabel touches only places whose `(id, label)` is new.
- **Reads.** `Search.Repository.linked` is gone and `facets` takes no labels; the Places branch reads
  `source_place_labels`. `regionalSources` reads `source_places` when `!placeCriteria` (`placedSources`), the old
  statement otherwise. `SearchService.Implementation` holds `SourcePlaces.Indexed` (index + gazetteer of every placed
  place) per `Search.Generation`, read in one snapshot, and serves sources/starts regional rows as `timedSources` +
  the held places; it is built on the first regional request of a generation (not off the request path: nothing in
  the service runs in the background yet), so that request pays the build (≈ 1 s on live, §7) and the following ones
  do not. The InMemory twin uses `SourcePlaces.of` for the facet and the tree. `Tree.Regions` indexes rows by
  reached place once (`byPlace`) instead of filtering every row per candidate.
- **Gazetteer statement unchanged.** Measured again (§7, last rows), the join form planned as a nested loop once the
  ids arrive as a bound array (the real call), 133 ms for all 19 253 nodes, and the `= ANY(ARRAY(…))` form was slower
  (480 ms); the 4.4 s run of §7 came from the simulated CTE's wrong estimate. `PostgresPlaceScopeRepository` stays.
- **Check and rebuild.** `SourcePlacesService` (`drift`, `rebuild`, `restored`; `Implementation` over
  `PostgresSourcePlacesRepository`, `InMemory` that never drifts) and the library's `source-places-current` rule
  (order 34, safe fix rank 90, every fix; it rebuilds only when something drifted). The restore's `reconcile` in
  `Composition` rebuilds both tables. No new `Fixed.Counter` (the wire would change): the fix reports one applied line.
- **Laws.** `SourcePlacesLaw.held` (util-database test helper: both tables against the specification query) wraps
  every case of the Postgres suites that write `finding_places` (sources, places, gazetteer, finding and place
  checks, search); `PostgresSourcePlacesServiceSuite` runs 60 generated sequences of up to 24 writes (sources,
  findings, links, places: insert, delete, rename, move, swap, relabel, bulk relabel, merge, truncate) and checks after
  every statement; `SourcePlacesSuite` holds `SourcePlaces.of` and the index; `DerivedTablesSuite` ties
  `Migrator.derivedOnly` to the cache registration. Known gap: two concurrent transactions, one deleting the last
  support of a pair and the other adding a new one, can leave the pair missing (READ COMMITTED); the rule reports it
  and its fix repairs it.
- **Not done here.** The data check of `../migration.md` §3 (`--data-check`) has no `source_places` comparison yet (the
  lint rule is the check); the M12 rehearsal script still expects exactly V117; the re-measurement on an idle
  restored copy (§9 step 6) waits for the M12 runbook.
