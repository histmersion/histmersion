# M12 — interactive SQL performance audit (next, measured on live data)

Base: `origin/next` at `dc2065c47b` (worktree `plan-perf-audit`). Budget: the owner's rule, **an interactive panel
updates within 100 ms** of a hover or keystroke (slow interactive endpoints are bugs).

## 1. Method

- The SQL behind each interactive endpoint was read out of next's repositories (`modules/*/infra`, every `sql"…"`),
  instantiated by hand with real ids, citekeys and words taken from the live data, and run on the **live** database
  through the read-only `query` tool: `EXPLAIN (ANALYZE, BUFFERS)` on pure `SELECT`s only, plain `EXPLAIN` otherwise.
  Nothing was written; no sbt or JVM was started.
- Live volumes (2026-12-23): places 1 818 744 (1 790 602 sites, 1 753 825 imported from wikidata/geonames/tgn,
  1 680 443 undated), place_names **17 841 486**, finding_places **1 923 576** (avg 109 places per finding: 1.78 M of
  them point at Cliopatria polities), findings 17 601, sources 1 442, source_chunks 141 021, articles 1 693, events
  4 247, assets 26 696 (3 140 with a geometry), jobs 15 002, queue_items 22 743 (20 672 on `log`).
- Every figure below is database execution time only. An endpoint also pays JDBC transfer, decoding, JSON and the
  HTTP hop; for result sets of a few rows that is a few ms, for the large ones it is noted. "Cold" is the first run
  (pages read from disk), "warm" a repeat. The owner's machine sees cold runs after a restart and after the
  OS evicts pages, so a query that is only fast warm is borderline.
- **V117 is not on live.** Its two indexes (`finding_places (place_id, finding_id)`, `findings (id) INCLUDE
  (citekey)`) turn the place→finding→citekey hops below into index-only scans; where a plan here shows heap fetches
  on `finding_places_place` or `findings_pkey`, V117 removes them on next. The figures are therefore upper bounds
  for those steps.

## 2. Summary

| # | endpoint | statement(s) | measured (DB) | verdict |
|---|---|---|---|---|
| 1 | map tiles, sites, cached tile | `TileCache` hit | 0 | meets |
| 2 | map tiles, sites, snapshot (first tile after any place write) | `SiteTileRepo.current` | 0.85 s warm, 4.2 s cold (+ site-type CASE per row) | **miss** (cold path, but every place edit triggers it) |
| 3 | map tiles, sites, new time window (time slider, playback) | `SiteTileRepo.candidates` window query | ~95 ms + binding 3×115 k array elements | **miss / borderline** |
| 4 | map tiles, sites with undated, z ≤ 6 | `site_undated_cells` | < 10 ms | meets |
| 5 | map tiles, sites with undated, z 7 dense tile | `UndatedSiteRepo.candidates` + `TileRepo.counted` | 49 ms (Italy) – 88 ms (Alps, 26.7 k sites) | borderline |
| 6 | map tiles, `versions` per request | `map_changes` sum | 12 ms cold, < 1 ms warm | meets |
| 7 | map tiles, events | `tileCandidates` / `tileRecords` | < 10 ms (4 247 events) | meets |
| 8 | map tiles, media | `MapRepo.candidates` world tile | 28 ms cold | meets |
| 9 | place search / autocomplete, specific word ("rome") | `PlaceQueries.search` | 12 ms warm, 219 ms cold | meets warm |
| 10 | place search / autocomplete, common 3-letter word ("san", as of −200) | `PlaceQueries.search` | **6.0 s cold**; candidate step alone 0.54 s warm | **miss** |
| 11 | place card | `PlaceQueries.get` + parents/children/types/links | 22 ms (largest polity) | meets |
| 12 | place card counts | `PlaceQueries.counts` | **189 ms** (`cliopatria_holy_roman_empire`) | **miss** |
| 13 | event card | `PostgresEventRepository.get` (≈20 statements) | each ≤ 18 ms; near findings 18 ms | meets (round trips add up; see §3.6) |
| 14 | source search, no words | `listed` + `counted` | ≤ 20 ms | meets |
| 15 | source search, common word ("site") | `listed` + `counted` + `snippets` | ~90 + ~15 + 32 ms warm; 1.56 s cold | **miss** |
| 16 | source search, place filter (407 descendant ids) | `where`/`placedAt` | 32 ms | meets |
| 17 | facets: tags/authors/topics, with prefix (chip autocomplete) | `faceted` | 41 ms | meets |
| 18 | facets: places (chip autocomplete, every keystroke) | `linked` + `faceted` | **0.42 s + 1.0 s** | **miss** |
| 19 | histogram bars (sources/starts) | `spanned` | 17 ms | meets |
| 20 | histogram tree rows (sources/starts) | `grown` | **1.93 s** cold | **miss** |
| 21 | source page | `find`, `body`, `wired`, `citing`, aliases | body of the largest source (2 549 chunks) 20 ms | meets |
| 22 | article list / text search ("roman") | `listed`: count + tallies + page | 21 ms each warm (×3), 368 ms cold | meets warm, borderline cold |
| 23 | jobs page counters | `counts` | 22 ms | meets |
| 24 | work lists (acquire, tasks) | `scoped` | < 5 ms | meets |
| 25 | work list `log` | `listed(log)` / `scoped(log)` | 30 ms DB, **20 673 rows unpaged** | **miss** (payload) |

Seven clear misses (2, 10, 12, 15, 18, 20, 25), two borderline (3, 5). One migration is proposed (§4), the rest
are query rewrites and caches.

## 3. Per endpoint

### 3.1 Map tiles (`TileRepo`, `SiteTileRepo`, `UndatedSiteRepo`, `MapRepo`, events)

Whole tiles are cached by `MapTileService` (`TileCache`, keyed by the layer's versions), so a repeated pan or hover
over the same tile costs nothing. The cost is in what makes the cache miss.

**Snapshot (#2).** `SiteTileRepo.current` reloads every dated site whenever the `places` version changes, i.e. after
any place write. The statement (without the site-type CASE) is a parallel seq scan of `places`:

```
Gather Merge … rows=114712  ->  Parallel Seq Scan on places p  Rows Removed by Filter: 568011 (×3)
Execution Time: 840 ms (warm)   |   4 229 ms with an index-ordered plan, cold
```

The planner estimates 1.19 M rows for the `NOT (imported AND undated)` predicate (actual 115 k), so it never uses
the matching partial gist `places_site_map`, even when forced to touch it. Then the site-type expression
(`SiteTypesSql.expr`: jsonb parsing, regexp, array overlaps) runs on each of the 115 k rows on top.
**Fix:** do not rebuild synchronously on the request path. Keep serving the previous snapshot and rebuild it
off-request (or patch it: a place write knows its place ids, so the snapshot can replace those rows). A partial
btree on the same predicate (§4, candidate) gives the planner a correct row count; whether that beats the seq scan
must be measured on a restored `*_test` copy before it is adopted.

**New time window (#3).** With a `from/to` window the selection is recomputed by sending the whole snapshot back to
Postgres as three text arrays (`unnest($ids, $periods, $modern)`, 115 k elements each) and re-parsing each period.
Simulated with the arrays built server-side, the unnest + filter part costs ~95 ms (`Function Scan on raw
rows=114712`, then two hashed EXISTS sub-plans over finding_places/events), before the cost of binding ~350 k array
elements over JDBC. Playback widens windows to whole buckets, so each bucket is a fresh miss.
**Fix:** decide the window in memory. Only undated, non-modern rows need the findings/events EXISTS; in the
snapshot that is 709 rows. Load, once per snapshot, the dated spans of the findings and events linked to those 709
places (one query, keyed by place), and evaluate `PlaceSql.inWindow` in Scala over the snapshot. No round trip per
window.

**Undated at z 7 (#5).** Below the kept zoom, undated sites are counted live: 8 447 sites in a z7 Italy tile take
49 ms, the densest z7 tile (26 629 sites, Alps; the densest z6 tile holds 58 451) 88 ms, mostly the
`ST_PointOnSurface`/projection over every candidate. **Fix:** raise `undated-kept-zoom` from 6 to 7 or 8 (the
pre-counted `site_undated_cells` answer in < 10 ms); the cells table grows ×4 per zoom level (it is small: one row
per occupied cell and site type).

Events (#7: 4 247 rows) and media (#8: world tile, 3 140 candidates, 28 ms cold) are cheap at live density.

### 3.2 Place search and autocomplete (`PlaceQueries.search`, #9–#10)

```
cand: places.label ILIKE '%san%'  ∪  place_names.name ILIKE '%san%' (17.8 M rows, trigram GIN)
Bitmap Heap Scan on place_names … rows=497846 … Heap Blocks: exact=46826
HashAggregate cand rows=75854; then per candidate: count(finding_places), inTimeSql EXISTS
Execution Time: 6 027 ms (cold); candidate union alone 537 ms (warm)
```

A specific word is fine (12 ms warm), but every short, common prefix the user types on the way ("san", "ber",
"new") matches hundreds of thousands of imported names, and the ranking then visits each distinct place.
**Fix (query rewrite):** build candidates in stages that follow the `ORDER BY` (exact match, then prefix, then
substring), each capped, before ranking:

```sql
(SELECT place_id FROM place_names WHERE lower(name) = $q)                                      -- place_names_name_ci
UNION (SELECT p.id FROM places p WHERE p.import_source IS NULL AND p.label ILIKE $contains)      -- curated tier
UNION (SELECT place_id FROM place_names WHERE lower(name) LIKE $prefix ORDER BY lower(name), place_id LIMIT 200)
UNION (SELECT place_id FROM place_names WHERE name ILIKE $contains LIMIT 200)
```

Measured for "san": candidates 30 ms, whole query 137 ms partly cold, of which ~100 ms is the per-candidate
`count(finding_places)` on 972 candidates; with V117's `(place_id, finding_id)` index that count is index-only and
warm it is a few ms. The ranking changes only in which low-tier substring matches can appear behind the first
page, which the functional-parity rule allows. The time filter (`inTimeSql`) is then evaluated on ≤ ~1 000
candidates instead of 75 k.

### 3.3 Place card counts (`PlaceQueries.counts`, #12)

For a large polity the descendants (407 places) fan out to 41 379 `finding_places` rows that collapse to 714
findings; the statement joins `findings` and `sources` *before* deduplicating:

```
Index Scan using findings_pkey on findings f (loops=41379) … Buffers: shared hit=124270
CTE matched … Unique … rows=714   Execution Time: 189 ms
```

**Fix (query rewrite):** deduplicate finding ids first, then join:

```sql
ids AS MATERIALIZED (SELECT DISTINCT fp.finding_id FROM descendants d JOIN finding_places fp ON fp.place_id = d.id),
matched AS MATERIALIZED (SELECT f.id, f.citekey FROM ids JOIN findings f ON f.id = ids.finding_id
                         JOIN sources s ON s.citekey = f.citekey)
```

Measured: sources + findings part 41 ms instead of ~160 ms; the remaining cost is the heap fetch of
`finding_places_place` (47 k buffers), which V117's `(place_id, finding_id)` index removes. The articles count
(28 ms cold) and events count are unchanged. Expected total ≈ 40–60 ms.

### 3.4 Source search with words (`PostgresSearchRepository.listed/counted/snippets`, #15)

```
CTE matched: ts_rank_cd over every matching chunk  rows=16256  Buffers: shared hit=61933 read=8934
Execution Time: 1 565 ms (cold) | ranking alone 64 ms warm; list ~90 ms + count ~15 ms + snippets 32 ms warm
```

The list ranks *every* matching chunk to choose each source's best chunk (16 k for "site", 7.4 k for "pottery"),
detoasting each chunk's `tsv`; `counted` repeats the chunk match; `snippets` re-ranks the page's chunks; and the
facets and histogram fired by the same filter change each run the `EXISTS (… source_chunks … @@ …)` again. For a
specific word it meets the budget (pottery: 64 ms warm), for a common one it does not.
**Fix:** compute a filter's matching citekeys with their best-chunk rank **once** per (normalised filter, library
data version) and reuse it in list, count, snippets, facets, histogram and membership: a small in-process cache in
`SearchService` (1 442 sources → at most 1 442 pairs per entry). The relevance order and the snippets' choice of
chunk stay the same. Also merge `count` into the list statement (`count(*) OVER ()`), and select only the columns
the facets need instead of `chosen AS MATERIALIZED (SELECT s.* …)`, which drags `tsv` through the CTE.

### 3.5 Places facet and its chip autocomplete (`linked` + `faceted(Places)`, #18)

The Places facet first fetches every place linked to the filtered sources (`linked`: 1.92 M joined rows → 17 968
ids, **420 ms**), sends their labels back as two 18 k-element arrays, and then the facet statement unions
`findings × finding_places × labels` (**1.94 M rows**) and groups:

```
Append … rows=1941285   HashAggregate (citekey, label) rows=104460   Execution Time: 1 589 ms (incl. labels)
```

The chip's prefix is applied after that union, so every keystroke in the places chip pays the full cost.
**Fix (cache):** the facet's counted list does not depend on the prefix. Cache the full counted list (≈ 10 k labels)
per (field, normalised filter, library version) and filter by prefix in memory: the first keystroke pays once,
the rest are < 1 ms. **Fix (rewrite, for the first call):** count per place id over `DISTINCT (citekey, place_id)`
(515 108 pairs) and join `places` for labels inside the statement instead of shipping 18 k labels in and out. An
attempt to fold the dedup into one statement without a cap was slower (3.0 s, the planner hashed all of `places`),
so this needs the cache, and a derived table `(citekey, place_id)` maintained on finding writes is the lasting
option if the uncached first call must also be < 100 ms.

Tags, authors and topics facets are cheap (41 ms with prefix).

### 3.6 Histogram tree rows (`grown`, #20)

```
Index Only Scan using finding_places_pkey (loops=17601) rows=109 … Heap Fetches: 542683
Sort Method: external merge Disk: 17848kB    Execution Time: 1 930 ms
```

For the sources/starts units every source's row carries `array_agg(DISTINCT place_id)` over its findings' places:
515 k (citekey, place) pairs are aggregated, sorted on disk and shipped, then `places.gazetteer` is asked for all of
them. The bars (`spanned`, the same lateral without places) take 17 ms.
**Fix (rewrite):** select the places column only when `asked.grouping.regional` (otherwise `'{}'::text[]`: the
statement drops to the 17 ms shape). For regional grouping, restrict the places to the kinds the tree groups by, or
group in SQL by the gazetteer parent instead of shipping every polity id, and cache per (filter, version) as in
§3.4. The findings unit's `ARRAY(SELECT fp.place_id …)` per finding has the same fan-out (1.9 M ids) and needs the
same gate.

### 3.7 Endpoints within budget

- Place card (`get`, #11): 22 ms for the largest polity; the `g` CTE is evaluated twice (the `ST_Union` sub-plan
  appears twice) — mark it `MATERIALIZED`.
- Event card (#13): ≈ 20 sequential statements, each a primary-key or small-index lookup; `nearFindings` 18 ms
  (`bronze_age_collapse`, 150 km / ±100 y). `names`, `catalogue`, `wikidata` and the creator are four extra round
  trips to the same `events` row as the head query and can be folded into it.
- Source search with a place filter (#16): 32 ms with the 407 descendant ids of the largest polity as an
  array parameter. (Passing the array as an opaque CTE value instead makes the planner hash all 1.9 M
  `finding_places` rows: 4.9 s. Keep it a bound parameter.)
- Article list / text search (#22): three seq scans of 1 693 articles (count, tallies by kind, page), 21 ms each
  warm, 368 ms cold for the first. Fold count into tallies (`sum(count) OVER ()`) to save one pass.
- Source page (#21), jobs counters (#23), acquire/tasks work lists (#24): all ≤ 22 ms.

### 3.8 Work list `log` (#25)

`listed(log)` and `scoped(log, …)` return the whole list ordered by id: 20 673 rows of 16 columns in 30 ms of DB
time, then decoded, encoded and rendered, which alone exceeds the budget at this size. A paging index
(`queue_items_log_page (created_at, id) WHERE list = 'log' AND status <> 'note'`) exists in the adopted schema and
no next statement uses it. **Fix:** page the log list (keyset on `(created_at, id)`, the existing partial index); keep the unpaged read
for the exchange only.

### 3.9 Not found in next

No SQL lists jobs for a jobs page (only `counts`, `find`, `unfinished`); the runs list is reached through
`PostgresOpenWorkRepository` (paused runs) and `PostgresSubjectRepository.runs`. If the jobs page needs a paged list
of jobs it has no statement yet; the indexes it would use (`jobs_kind_status_page`, `jobs_created_page`) exist.

## 4. Proposed migration

Only one index is proposed, and it is conditional: the measured misses above are fixed by rewrites and caches, not
by indexes. V117's two indexes are already counted on (§3.2, §3.3).

`V118__site_snapshot_index.sql` (candidate, adopt only if a restored `*_test` copy shows the snapshot reload using
it and beating the 840 ms seq scan):

```sql
CREATE INDEX places_site_snapshot ON public.places (id)
  WHERE kind = 'site' AND geom IS NOT NULL
    AND NOT (coalesce(import_source, '') IN ('wikidata', 'geonames', 'tgn') AND lower_inf(period) AND upper_inf(period));
```

Evidence for it: the planner's estimate for this predicate is 1.19 M against 115 k actual, so without an index
whose row count it knows it always seq-scans the 1.8 M-row table. Evidence against: the index scan still fetches 115
k heap tuples scattered over the table; the cold index-ordered plan measured 4.2 s. The asynchronous snapshot
rebuild (§3.1) is the primary fix either way.

## 5. ORDER BY not a total order

Every list in the interactive paths above ends in a unique key except these:

| place | statement | why not total | fix |
|---|---|---|---|
| `PostgresSearchRepository.grown`, unit Findings (via `ranked` → `ordered`) | `ORDER BY … s.citekey` over **finding** rows | several findings per source tie | append `, f.id` |
| same, `ranked` relevance case for Findings | `… s.cited_by_count DESC NULLS LAST, s.citekey` | same | append `, f.id` |
| `PlaceQueries.descriptionsOf` | `ORDER BY (lang = 'en') DESC, lang, <tier CASE>, import_ref` | key is `(place_id, lang, import_source, import_ref)`; two non-listed import sources share tier 4 | append `, import_source` |
| `CardRepo` (`chosen`, `DISTINCT ON (a.uid)`) | `ORDER BY a.uid, own DESC, array_position(roles, role), rank, target_id` | two roles not in `$roles` (position NULL) with equal rank on the same target tie, so the kept role is arbitrary | append `, m.role COLLATE "C"` |

Checked and total: event lists (`…, e.label, e.id`), leads (`…, e.id`), place search (`…, p.id`), facets (grouped by
`lower(v)`), source lists (`…, s.citekey`), spots (`…, f.id`), chunk picks (`…, ord`), article lists (`…, a.slug`),
work lists (`id`), event datings/edges/participants (their primary keys).

## 6. Reproducing

Every plan above was produced with the statement as written in the cited repository method, parameters inlined:
place `cliopatria_holy_roman_empire`, event `bronze_age_collapse`, words `site`, `pottery`, `roman`, place search
`rome` / `san` (as of −200), time window −500…−300, z7 tiles (68, 47) and (68, 44) with extent 4096, cell 256,
modern-from 1500. Re-run them on a restored `*_test` copy after V117 to confirm the index-only steps, and after
each fix to confirm the budget.

## 7. Fixes (perf lane, branch `perf-fixes`, 2026-12-23)

Each rewritten statement was re-run on live with `EXPLAIN (ANALYZE, BUFFERS)` (pure `SELECT`s, parameters inlined as
in §6). The machine was shared with other agents' builds while measuring and the live cache was being evicted, so
some "after" figures carry disk reads; the buffer counts are the steadier comparison. V117 is still not on live.

| # | fix | before (audit) | after (live) |
|---|---|---|---|
| 2 | the sites snapshot is reloaded by the map-tiles worker's `rebuild` (every second), never on a request once one is held; a request serves the held snapshot and keys the tile by the versions it was built from, so a place write shows at the next rebuild (§6 row) | 0.84 s warm / 4.2 s cold on the first tile after any place write | 0 ms on the request path; the worker's reload (now without the per-row `inWindow` column) measured 5.8 s cold, off-request |
| 3 | a time window is decided in memory (`SiteWindow`, the rule `PlaceSql.inWindow` states, now also the InMemory twin's) over the snapshot's spans and the dated spans of the findings and events at its undated, non-modern sites, loaded with the snapshot | ~95 ms + binding 3 × 115 k array elements per new window | no statement per window; the evidence statement (once per corpus/events change) 4 297 spans, ~100 ms cold, ~20 ms warm |
| 5 | `undated-kept-zoom` 6 → 7 (§6 row) | 49–88 ms at z7 | not measurable on live until the new app builds the z7 cells; expected as z ≤ 6 (< 10 ms, the same indexed read); ~260 k more cell rows (126 782 at z6 today) |
| 10 | staged place-search candidates: names equal to the words, labels with their key, non-imported labels containing them, the first `places.search-candidates` (200) names starting with them, and names containing them only when those give fewer places than asked (§6 row) | 6.0 s cold, candidates 0.54 s warm (`san`, as of −200) | 102 ms whole statement (planning 56 ms, the key function), candidates 44 ms; the gated substring stage not executed |
| 12 | place card counts deduplicate finding ids before joining findings and sources | 189 ms, 170 k buffers for the findings part | 52.7 k buffers for the whole statement; 378 ms and 406 ms measured under load against 2.75 s for the old statement in the same minute |
| 15 | the best chunk per source for the words is read once per (words, corpus+places generation) and carried in the scope; list, count, snippets, facets, histogram and membership test membership and read the ranks from it | list ~90 + count ~15 + snippets 32 ms warm per request; 1.56 s cold | hits 188 ms once per words (16 256 chunks ranked, 1 008 sources); the page statement 8 ms given the hits; count and snippets no longer rank chunks |
| 18 | a facet's whole counted list is remembered per (field, filter, scope, generation) and narrowed in memory (§6 row); the facet statement selects only the columns it reads | 0.42 s + 1.0 s on every chip keystroke | < 1 ms per keystroke after the first; the first call unchanged (~1.4 s, see below) |
| 20 | the tree's rows read their findings' places only for a regional grouping | 1.93 s cold | 25 ms warm (sources unit, time grouping); the regional grouping keeps the old statement |
| 25 | the log is paged by the partial index `queue_items_log_page` (newest `limits.max-page` entries, `before` cursor) | 20 673 rows unpaged | 501 rows, 0.2–39 ms |
| §5 | total orders: card pictures (`m.role`), place descriptions (`import_source`, code-point order on both twins), the findings unit of the tree (`f.id`) | — | — |

Left as they were:

- The first call of the places facet for a filter is still ~1.4 s (`linked` + `faceted`): the remembered list makes the
  following keystrokes free, but the first answer needs the derived `(citekey, place_id)` table §3.5 names.
- The first source search for a common word pays the chunk ranking once (188 ms measured under load, 64 ms warm in
  the audit); every statement after it, for that word and generation, is cheap.
- The regional histogram (`Region`, `TimeRegion`, `RegionTime`) still aggregates every finding's places (1.9 s cold);
  §3.6's grouping by gazetteer parent in SQL is not done.
- The candidate V118 snapshot index (§4) was not added. The place card's `g` CTE, the event card's round trips and the
  article list's three passes (§3.7) are within budget and unchanged.
