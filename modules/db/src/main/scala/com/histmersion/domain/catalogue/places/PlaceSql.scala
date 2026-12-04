package com.histmersion
package domain.catalogue.places

import com.histmersion.util.database.{literal, RangeSql}
import com.histmersion.domain.catalogue.Place
import com.histmersion.domain.DeepTime
import com.augustnagro.magnum.{sql, Frag}
import com.histmersion.util.database.NewtypeColumns.given
import com.histmersion.lint.{tolerated, LintRule}

/** The places' SQL other queries embed, over a `places` row by its alias (a fragment: `sql"p"`): what an import brought
  * in, how a place is dated, its time basis and the time rule of a view at a year or over a window, the base layers'
  * predicates, the labels that name nothing.
  */
@tolerated(LintRule.Visibility, "pending G11 (what only its (sub)domain names is package-private)")
object PlaceSql:

  type DefaultModernFrom = DefaultModernFromValue
  export DeepTime.SignedYear as DefaultModernFromValue
  export DeepTime.SignedYear as TimeWindowCteModernFrom
  export Place.Kind.Wire as InTimeSqlKind

  /** A place GeoNames or Wikidata brought in (#1064), over a `places` row aliased `alias`. Such a place is for finding
    * a name and placing a finding, and for an explicit pick: it is no part of the hierarchy (a filter's scope, the
    * tree, a place's children), gets no findings by proximity or containment — only the finding the geocoder put on its
    * very point — and is drawn on the base map only with a finding (2026-10-09: 1.2 M points had made every region's
    * subtree and hover counts enormous).
    */
  def importedSql(alias: Frag): Frag =
    sql"coalesce($alias.import_source, '') IN $ImportedList"

  /** `('wikidata', 'geonames', 'tgn')` — `Gazetteer.ImportedSources` as an SQL list, written into the text: the partial
    * indexes of V075/V076/V080 (rebuilt by V093 when TGN joined) spell it word for word, and the planner matches them
    * only on the literal. `TileRepoSuite` holds it equal to `Gazetteer.ImportedSources`.
    */
  val ImportedList: Frag = sql"('wikidata', 'geonames', 'tgn')"

  /** A place whose source states NO date (GeoNames, Wikidata — [[PlaceDating.Unknown]]): the open range there means
    * "unknown", not "always". Findable and placeable by name; never on a time-sliced map. Over a `places` row aliased
    * `p`.
    */
  val UndatedImportSql: Frag =
    sql"(coalesce(p.import_source, '') IN $ImportedList AND lower_inf(p.period) AND upper_inf(p.period))"

  /** [[PlaceDating]] of a `places` row aliased `p` (V074). */
  val datingCol: Frag =
    sql"CASE WHEN p.start_unknown THEN 'end-only' WHEN $UndatedImportSql THEN 'unknown' ELSE 'stated' END"

  /** The STATED start: `NULL` when it is unknown (the stored lower bound is then only the window the time filters use,
    * V074).
    */
  val startCol: Frag = sql"CASE WHEN p.start_unknown THEN NULL ELSE ${RangeSql.start(sql"p.period")} END"

  /** Which source wins when two describe the same state at the same time: 1 = OpenHistoricalMap, 2 = every other real
    * dataset (Cliopatria/Seshat, Pleiades, Natural Earth), 3 = the agent-drawn sketches of `db/places/polities` — shown
    * only where nothing better covers them.
    */
  val sourceTierSql: Frag =
    sql"CASE WHEN p.properties->>'method' = 'ohm-import' THEN 1 WHEN p.properties->>'method' = 'agent-drawn' THEN 3 ELSE 2 END"

  /** A label reduced to what identifies the state: lower case, no parentheses, no filler words (of/the/and), no
    * punctuation — so "Old Kingdom of Egypt" and "Old Kingdom Egypt" meet. `value` is any SQL expression: a column, or
    * a label bound as a parameter.
    */
  def normLabel(value: Frag): Frag =
    sql"regexp_replace(regexp_replace(lower($value), '\\m(of|the|and)\\M', '', 'g'), '[^a-z0-9]+', '', 'g')"

  /** Share of the SMALLER outline covered by the other above which two same-kind shapes from different sources are
    * taken to be the same state (different names, e.g. "Palatial Minoan Crete" vs "Minoan civilization").
    */
  val SameStateOverlap = 0.5

  /** Labels that name nothing: Pleiades records a site with no known ancient name as "Untitled", "Unnamed place",
    * "Unnamed villa"… Drawn on the map they are noise ("Unnamed place" beside Misrata), so the map skips them; the
    * records stay (findings may be assigned to them). A label that says more — "Unnamed Gate of the Themistoklean Wall"
    * — is kept.
    */
  val UninformativeLabel = """^\s*(untitled|unnamed(\s+\w+)?)\s*$"""

  /** A PRESENT-DAY place (`properties.modern`, the Natural Earth cities and physical features, #987): undated, so valid
    * at every year — kept for finding a name and placing a finding. A view at a time shows a city only from
    * `places.modern-from` ("Kraków" would sit among the sites of 1400 BCE) and a physical feature at any time
    * ([[inTimeSql]]); the map across all time draws neither.
    */
  val ModernSql: Frag = modernSql(sql"p")

  /** [[ModernSql]] over a `places` row aliased `alias`. */
  def modernSql(alias: Frag): Frag = sql"coalesce(($alias.properties->>'modern')::boolean, false)"

  // ── the time rule (2026-10-09): what a view AT A TIME shows ─────────────────────────────────────

  /** The configured `places.modern-from` for callers that hold no config (the tests). It MUST equal `reference.conf`;
    * `PlaceTimeSuite` asserts it. Every production read passes the configured value.
    */
  val DefaultModernFrom: DefaultModernFrom = DefaultModernFromValue(1500L)

  /** A stored period open on both sides: the source states no date. An unknown start (V074) is not — it stores a
    * window.
    */
  private def undatedSql(alias: Frag): Frag = sql"(lower_inf($alias.period) AND upper_inf($alias.period))"

  /** A physical feature of the seed: there at any time ([[PlaceTimeBasis.Timeless]]). */
  private def timelessSql(alias: Frag): Frag =
    sql"(NOT ${importedSql(alias)} AND ($alias.kind = 'feature' OR ($alias.kind = 'region' AND ${modernSql(alias)})))"

  /** [[PlaceTimeBasis.of]] in SQL, over a `places` row aliased `alias`: the basis's wire name. */
  def timeBasisSql(alias: Frag): Frag =
    sql"CASE WHEN ${timelessSql(alias)} THEN 'timeless' WHEN ${modernSql(alias)} THEN 'modern' WHEN ${undatedSql(alias)} AND $alias.geom IS NULL THEN 'grouping' WHEN ${undatedSql(alias)} THEN 'findings' ELSE 'dated' END"

  /** The window of a time view as a one-row CTE `tw(w, modern_on)` for the year `asOf`: `w` the window (`NULL` = no
    * time, nothing is filtered), `modern_on` whether it reaches `modern-from`. [[inTimeSql]] reads it; every
    * time-filtered place query starts with it.
    */
  @tolerated(LintRule.G47Self, "pending G47 (no FQN noise)")
  def timeWindowCte(asOf: Option[DeepTime.SignedYear], modernFrom: PlaceSql.TimeWindowCteModernFrom): Frag =
    windowCte(asOf.map(y => (y, y)), modernFrom)

  /** [[timeWindowCte]] for the inclusive window `lo..hi` (the map's area layer over a whole range, [[GeoTime.Within]]):
    * `modern_on` when its END reaches `modern-from`. A year is the window `y..y`.
    */
  def windowCte(window: Option[(DeepTime.SignedYear, DeepTime.SignedYear)], modernFrom: DeepTime.SignedYear): Frag =
    window.fold(sql"tw AS (SELECT NULL::int8range AS w, false AS modern_on)")((lo, hi) =>
      sql"tw AS (SELECT int8range($lo::bigint, $hi::bigint, '[]') AS w, $hi::bigint >= $modernFrom::bigint AS modern_on)"
    )

  /** [[PlaceTimeBasis.visible]] in SQL, over a `places` row aliased `alias`, at the year `asOf` against the window of
    * the `tw` CTE ([[timeWindowCte]]); no time filters nothing. A dated place overlaps the window; a physical feature
    * is always there; a present-day place only from `modern-from`; an undated node with no shape is kept (a tree goes
    * on through it); any other undated place only when a finding or an event DATED within the window is attached to it
    * — in [[timeBasisSql]]'s order.
    *
    * Led by an overlap with the year as a LITERAL (`n.literal`, a number: nothing to escape): every place the rule
    * shows overlaps the window (an undated one is open on both sides) except a physical feature dated outside it, so
    * `period && [y, y]` — OR'ed with "physical" only where `kind` can be one — is implied by the rule. Read from the
    * CTE (`(SELECT tw.w FROM tw)`, an init-plan whose value the planner cannot see) the overlap was estimated at 13 000
    * rows and `places_period_gist` was AND'ed into every candidate scan — 1.19 M rows, 40 ms of a place search's 47,
    * because every undated import overlaps every year (2026-10-09). With the year visible the planner knows the overlap
    * keeps nearly everything and finds the candidates by what does narrow them: the trigram index of a search, the
    * (kind, period) GiSTs of a map layer (V076).
    */
  @tolerated(LintRule.G47Self, "pending G47 (no FQN noise)")
  def inTimeSql(
      alias: Frag,
      asOf: Option[DeepTime.SignedYear],
      kind: Option[PlaceSql.InTimeSqlKind] = None
  ): Frag =
    inWindowSql(alias, asOf.map(y => (y, y)), kind)

  /** [[inTimeSql]] over the inclusive window `lo..hi` ([[windowCte]]): shown at ANY year of it. With `modernFrom` the
    * rule reads the window and whether it reaches `modern-from` as literals instead of from the `tw` CTE, which then
    * need not head the statement: a map tile's query (`TileRepo`), where the planner, seeing the window, probes the
    * findings of each undated place through its `finding_places` rows — through the CTE's init-plan it read every
    * finding of the window for each of them (2.5 s of a sites tile over -3000..2000, 2026-10-27).
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def inWindowSql(
      alias: Frag,
      window: Option[(DeepTime.SignedYear, DeepTime.SignedYear)],
      kind: Option[Place.Kind.Wire] = None,
      modernFrom: Option[DeepTime.SignedYear] = None
  ): Frag =
    window.fold(sql"true") { (lo, hi) =>
      val (from, to) = (sql"${lo.literal}::bigint", sql"${hi.literal}::bigint")
      val w = modernFrom.fold(sql"(SELECT tw.w FROM tw)")(_ => sql"int8range($from, $to, '[]')")
      val modernOn = modernFrom.fold(sql"(SELECT tw.modern_on FROM tw)")(m => if hi >= m then sql"true" else sql"false")
      val modern = modernSql(alias)
      val undated = undatedSql(alias)
      val timeless = timelessSql(alias)
      val overlap = RangeSql.overlaps(sql"$alias.period", from, to)
      val physicalKind = kind.forall(k => k.value == Place.Kind.Feature || k.value == Place.Kind.Region)
      val lead = if physicalKind then sql"($overlap OR $timeless)" else overlap
      val byFindings =
        sql"EXISTS (SELECT 1 FROM finding_places fp JOIN findings f ON f.id = fp.finding_id WHERE fp.place_id = $alias.id AND f.period && $w AND NOT (lower_inf(f.period) AND upper_inf(f.period)))"
      val byEvents =
        sql"EXISTS (SELECT 1 FROM events e WHERE e.place_id = $alias.id AND e.outer_span && $w AND NOT (lower_inf(e.outer_span) AND upper_inf(e.outer_span)))"
      sql"($lead AND ($timeless OR ($modern AND $modernOn) OR (NOT $undated AND NOT $modern) OR (NOT $modern AND $undated AND $alias.geom IS NULL) OR (NOT $modern AND $undated AND $alias.geom IS NOT NULL AND ($byFindings OR $byEvents))))"
    }

  /** The BASE layers (polity, region, site, feature) draw the curated gazetteer: the bundled seed, a person's own
    * places and LPF datasets. A GeoNames or Wikidata place is drawn only once a finding is attached to it
    * (`finding_places`) — a picked or searched place is drawn by the place API instead. Explicit here, not left to
    * ranking: 1.2 M imported points would otherwise fill the map with dots that are neither sites nor boundaries. Over
    * a `places` row aliased `p`.
    */
  val BaseLayerSql: Frag =
    sql"(p.import_source IS NULL OR p.import_source NOT IN $ImportedList OR EXISTS (SELECT 1 FROM finding_places fp WHERE fp.place_id = p.id))"

  /** The curated half of [[BaseLayerSql]] — word for word the predicate of the partial index `places_base_layer`
    * (V075), which is what lets the planner use it.
    */
  val CuratedSql: Frag = sql"(p.import_source IS NULL OR p.import_source NOT IN $ImportedList)"

  /** NOT a present-day GeoNames/Wikidata place — word for word the predicate of the partial indexes
    * `places_before_modern` and `places_before_modern_label_trgm` (V076). A view at a year before `places.modern-from`
    * never shows such a place ([[inTimeSql]]: it is neither a physical feature, being imported, nor shown by findings,
    * being present-day), so there this is implied by the time rule and only tells the planner which indexes hold the
    * candidates.
    */
  val ShownBeforeModernSql: Frag = sql"NOT (${importedSql(sql"p")} AND ${modernSql(sql"p")})"

  /** A DATED GeoNames/Wikidata place — word for word the predicate of the partial index `places_dated_import` (V076).
    * At a year the imported half of a base layer is exactly these (an undated import is never drawn then), and saying
    * so lets the planner read the few hundred alive that year instead of every imported place a finding is attached to.
    */
  val DatedImportSql: Frag =
    sql"(p.import_source IN $ImportedList AND NOT (lower_inf(p.period) AND upper_inf(p.period)))"

  /** Not an undated polity known only by a point, over a `places` row aliased `p`: a map at a year never draws one,
    * findings or not (region-cleanup, 2026-10-09) — a state is not "always". The dimension is the stored `shape_dim`
    * (V090): `ST_Dimension(p.geom)` decompressed every polity alive.
    */
  val UndatedPolityPointSql: Frag =
    sql"NOT (p.kind = 'polity' AND p.shape_dim = 0 AND lower_inf(p.period) AND upper_inf(p.period))"
