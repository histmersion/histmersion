package com.histmersion
package domain.library.search

import hearth.kindlings.optics.syntax.*

import com.histmersion.util.database.given

import com.histmersion.domain.catalogue.places.PlaceScope

import com.histmersion.util.database.{joined, RangeSql}

import com.histmersion.api.{BBox, Markdown}
import com.histmersion.config.*
import com.histmersion.domain.*
import com.augustnagro.magnum.DbCodec
import com.histmersion.api.catalogue.Period
import com.histmersion.api.library.{Filter, SearchHit, Sort}
import com.histmersion.api.library.Source
import com.histmersion.api.library.Facet
import com.histmersion.api.library.Finding
import com.histmersion.util.database.NewtypeColumns.given
import com.histmersion.api.library.SourceColumns.given
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.util.database.LikePattern
import com.histmersion.domain.catalogue.Place
import com.histmersion.domain.Title
import com.histmersion.util.database.EnvelopeSql
import com.histmersion.domain.library.Citekey
import com.histmersion.api.catalogue.Year
import com.histmersion.api.library.Doi
import com.histmersion.domain.Highlight
import com.histmersion.api.library.Hit
import com.augustnagro.magnum.{sql, Frag}
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
@atBoundary(BoundaryKind.Sql, "turns a search filter into SQL fragments")
object FilterSql:

  type FacetPrefix = FacetPrefix.T
  object FacetPrefix extends Newtype[String, Pure]

  /** `\` is the escape character in every `LIKE`/`ILIKE` below, so a user's `%`/`_` is literal.
    *
    * Inside a Magnum `sql"…"` the clause must be spelt `ESCAPE '\\'`: the interpolator processes escapes like `s"…"`,
    * so a bare `'\'` reached Postgres as `ESCAPE ''` (no escape character at all), every `\_` in the pattern then
    * needed a literal backslash, and a search for `ZZR_` matched nothing (#769).
    */
  private val Esc = sql" ESCAPE '\\'"
  def escapeLike(s: String): String = LikePattern.escape(s)
  def contains(s: String): String = LikePattern.contains(s)
  def startsWith(s: String): String = LikePattern.startsWith(s)

  private val And = sql" AND "
  private def anyOf(parts: List[Frag]): Frag =
    if parts.sizeIs == 1 then parts.head else sql"(${parts.joined(sql" OR ")})"

  private def placeIdsSource(ids: List[Place.Id]): Frag =
    sql"s.citekey IN (SELECT f.citekey FROM findings f JOIN finding_places fp ON fp.finding_id = f.id WHERE fp.place_id = ANY($ids::text[]))"

  private def placeIdsFinding(ids: List[Place.Id], fa: Frag): Frag =
    sql"$fa.id IN (SELECT fp.finding_id FROM finding_places fp WHERE fp.place_id = ANY($ids::text[]))"

  private def placeNameSource(p: String): Frag =
    sql"(EXISTS (SELECT 1 FROM unnest(s.regions) x WHERE x ILIKE ${contains(p)}$Esc) OR EXISTS (SELECT 1 FROM findings f WHERE f.citekey = s.citekey AND f.region_name ILIKE ${contains(p)}$Esc) OR EXISTS (SELECT 1 FROM findings f JOIN finding_places fp ON fp.finding_id = f.id JOIN place_names pn ON pn.place_id = fp.place_id WHERE f.citekey = s.citekey AND pn.name ILIKE ${contains(p)}$Esc))"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  private def placeSource(p: Filter.Places, scope: PlaceScope): Frag =
    scope.idsFor(PlaceScope.IdsForValue(p.value)) match
      case Some(ids) => placeIdsSource(ids)
      case None      => placeNameSource(p.value)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  private def placeFinding(p: Filter.Places, scope: PlaceScope, fa: Frag): Frag =
    val byName = sql"$fa.region_name ILIKE ${contains(p.value)}$Esc"
    scope.idsFor(PlaceScope.IdsForValue(p.value)) match
      case Some(ids) =>
        placeIdsFinding(ids, fa)
      case None => byName

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def where(f: Filter, scope: PlaceScope = PlaceScope.empty): Frag =
    val ps = List.newBuilder[Frag]

    f.q.map(_.value.trim).filter(_.nonEmpty).foreach(q => ps += Search.ftsPredicate(Search.Query(q)))

    f.tags.foreach { t =>
      ps += sql"(EXISTS (SELECT 1 FROM unnest(s.tags) x WHERE lower(x) = lower($t)) OR EXISTS (SELECT 1 FROM findings f, unnest(f.tags) x WHERE f.citekey = s.citekey AND lower(x) = lower($t)))"
    }

    if f.authors.nonEmpty then
      ps += anyOf(
        f.authors.map(a => sql"EXISTS (SELECT 1 FROM unnest(s.authors) x WHERE x ILIKE ${contains(a.value)}$Esc)")
      )

    if f.places.nonEmpty then ps += anyOf(f.places.map(placeSource(_, scope)))

    f.topics.foreach { t =>
      ps += sql"EXISTS (SELECT 1 FROM unnest(s.topics) x WHERE lower(x) = lower($t))"
    }

    if f.status.nonEmpty then
      ps += sql"lower(s.status) IN (${f.status.map(x => sql"${x.value.trim.toLowerCase}").joined(sql", ")})"

    f.years.foreach(y => ps += sql"(s.year IS NOT NULL AND s.year BETWEEN ${y.start} AND ${y.end})")

    f.period.foreach(p =>
      ps += sql"(${RangeSql.overlaps(sql"s.period", p)} OR EXISTS (SELECT 1 FROM findings f WHERE f.citekey = s.citekey AND ${RangeSql.overlaps(sql"f.period", p)}))"
    )

    f.bbox.foreach(b =>
      ps += (sql"EXISTS (SELECT 1 FROM findings f WHERE f.citekey = s.citekey AND f.geom IS NOT NULL AND ${envelopes(sql"f.geom", b)})")
    )

    titleLike(f).foreach(t => ps += sql"s.title ILIKE ${contains(t.value)}$Esc")

    f.goal
      .map(_.value.trim)
      .filter(_.nonEmpty)
      .foreach(g => ps += sql"s.citekey IN (SELECT ref FROM goal_links WHERE goal_slug = $g AND kind = 'source')")

    val parts = ps.result()
    if parts.isEmpty then sql"TRUE" else parts.joined(And)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def titleLike(f: Filter): Option[Title] =
    f.title.map(_.value.trim).filter(_.nonEmpty).map(Title(_))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def sourceKeys(f: Filter, scope: PlaceScope = PlaceScope.empty): Frag =
    sql"SELECT s.citekey FROM sources s WHERE ${where(f, scope)}"

  /** [[sourceKeys]] as an ARRAY computed ONCE per statement (an init-plan): `x = ANY(…)` against it is
    * `x IN (sourceKeys)`. Written as `IN (sub-select)` the planner pulls the sources back into a nested loop and
    * evaluates the filter's correlated sub-plans once per ARTICLE LINK — 164 to 1 955 times instead of once per source;
    * a free-text place chip's article list took 240 ms, a polity's 15 s (2026-10-09). The set is at most the corpus'
    * citekeys, small by construction.
    */
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private def sourceKeySet(f: Filter, scope: PlaceScope): Frag =
    sql"ARRAY(${sourceKeys(f, scope)})"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def articleWhere(f: Filter, scope: PlaceScope = PlaceScope.empty): Frag =
    val set = f.sourceSet
    val ps = List.newBuilder[Frag]
    if !set.isEmpty then
      ps += (sql"EXISTS (SELECT 1 FROM article_links al WHERE al.src_slug = a.slug AND al.target_kind = 'source' AND al.target = ANY(${sourceKeySet(set, scope)}))")
    titleLike(f).foreach(t => ps += sql"a.title ILIKE ${contains(t.value)}$Esc")
    val parts = ps.result()
    if parts.isEmpty then sql"TRUE" else parts.joined(And)

  @tolerated(LintRule.Copy, "pending G19 (lenses instead of .copy)")
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def eventWhere(f: Filter, scope: PlaceScope = PlaceScope.empty): Frag =
    val set = f.sourceSet.copy(period = None)
    val ps = List.newBuilder[Frag]
    if !set.isEmpty then
      val keys = sourceKeySet(set, scope)
      ps += (sql"(e.citekey = ANY($keys) OR EXISTS (SELECT 1 FROM attestations ea WHERE ea.target_type = 'event' AND ea.target_id = e.id AND ea.citekey = ANY($keys)))")
    f.period.foreach(p => ps += RangeSql.overlaps(sql"e.outer_span", p))
    titleLike(f).foreach(t => ps += sql"e.label ILIKE ${contains(t.value)}$Esc")
    val parts = ps.result()
    if parts.isEmpty then sql"TRUE" else parts.joined(And)

  def envelopes(geom: Frag, b: BBox): Frag = EnvelopeSql.envelopes(geom, b)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def sourceOnly(f: Filter): Filter =
    f.modify(_.tags).setTo(Nil).modify(_.places).setTo(Nil).modify(_.period).setTo(None).modify(_.bbox).setTo(None)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def sourceWhere(f: Filter): Frag = where(sourceOnly(f))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def hasFindingPlaceCriteria(f: Filter): Boolean =
    f.tags.nonEmpty || f.places.nonEmpty || f.bbox.isDefined

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def findingPlaceWhere(f: Filter, fa: Frag = sql"f", sa: Frag = sql"s", scope: PlaceScope = PlaceScope.empty): Frag =
    val ps = List.newBuilder[Frag]

    f.tags.foreach { t =>
      ps += sql"(EXISTS (SELECT 1 FROM unnest($fa.tags) x WHERE lower(x) = lower($t)) OR EXISTS (SELECT 1 FROM unnest($sa.tags) x WHERE lower(x) = lower($t)))"
    }

    if f.places.nonEmpty then ps += anyOf(f.places.map(placeFinding(_, scope, fa)))

    f.bbox.foreach(b => ps += (sql"($fa.geom IS NOT NULL AND ${envelopes(sql"$fa.geom", b)})"))

    val parts = ps.result()
    if parts.isEmpty then sql"TRUE" else parts.joined(And)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def findingPeriodWhere(f: Filter, fa: Frag = sql"f"): Frag =
    f.period.fold(sql"TRUE")(p => RangeSql.overlaps(sql"$fa.period", p))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def findingWhere(f: Filter, fa: Frag = sql"f", sa: Frag = sql"s", scope: PlaceScope = PlaceScope.empty): Frag =
    val parts = List(findingPeriodWhere(f, fa), findingPlaceWhere(f, fa, sa, scope)).filter(_.sqlString != "TRUE")
    if parts.isEmpty then sql"TRUE" else parts.joined(And)

  @tolerated(LintRule.TotalOrder, "s is sources: citekey is its key")
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def orderBy(sort: Sort): Frag = sort match
    case Sort.Relevance | Sort.Cited => sql"ORDER BY s.cited_by_count DESC NULLS LAST, s.citekey"
    case Sort.PeriodStart            => sql"ORDER BY ${RangeSql.start(sql"s.period")} ASC NULLS LAST, s.citekey"
    case Sort.Year                   => sql"ORDER BY s.year DESC NULLS LAST, s.citekey"
    case Sort.Oldest                 => sql"ORDER BY s.year ASC NULLS LAST, s.citekey"
    case Sort.Title                  => sql"ORDER BY lower(s.title) ASC, s.citekey"

  @tolerated(LintRule.TotalOrder, "the relevance rank, then cited_by_count, then s.citekey, the sources' key")
  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def orderBySql(f: Filter, useCte: Boolean = false): Frag = (f.sort, text(f)) match
    case (Sort.Relevance, Some(q)) =>
      val rank = if useCte then Search.rankExprCte(q) else Search.rankExpr(q)
      sql"ORDER BY $rank DESC, s.cited_by_count DESC NULLS LAST, s.citekey"
    case _ => orderBy(f.sort)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def text(f: Filter): Option[Search.Query] =
    f.q.map(_.value.trim).filter(_.nonEmpty).map(Search.Query(_))

  private val rowCols =
    sql"s.citekey, s.title, s.year, s.status, s.topics, s.regions, ${RangeSql.cols(sql"s.period")}, s.summary, s.tags, s.authors, s.doi"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def sourcesQuery(f: Filter, snippetWords: Search.SnippetWords, scope: PlaceScope = PlaceScope.empty): Frag =
    val (cte, cols, join) = text(f) match
      case Some(q) =>
        (
          Search.bestChunkCte(q),
          sql"(bc.citekey IS NOT NULL) AS body_hit, NULL::text AS snippet, NULL::text AS heading",
          sql" LEFT JOIN best_chunks bc ON bc.citekey = s.citekey"
        )
      case None =>
        (sql"", sql"FALSE AS body_hit, NULL::text, NULL::text", sql"")
    sql"${cte}SELECT $rowCols, $cols FROM sources s$join WHERE ${where(f, scope)} ${orderBySql(f, useCte = text(f).isDefined)} LIMIT ${f.limit.value.max(0)} OFFSET ${f.offset.value.max(0)}"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def countQuery(f: Filter, scope: PlaceScope = PlaceScope.empty): Frag =
    sql"SELECT count(*)::int FROM sources s WHERE ${where(f, scope)}"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def snippetsQuery(q: Search.Query, snippetWords: Search.SnippetWords, citekeys: List[Citekey]): Frag =
    Search.snippetsQuery(q, snippetWords, citekeys)

  final case class SnippetRow(citekey: Citekey, heading: Option[SnippetRow.Heading], snippet: SnippetRow.Snippet)
      derives DbCodec

  object SnippetRow:
    type Heading = Heading.T
    object Heading extends Newtype[String, Pure]
    type Snippet = Snippet.T
    object Snippet extends Newtype[String, Pure]

  @tolerated(LintRule.TotalOrder, "finding_places of one finding (fp.finding_id = f.id): place_id completes the key")
  def findingsQuery(citekeys: List[Citekey]): Frag =
    sql"SELECT f.citekey, f.id, f.claim, f.region_name, ST_X(f.geom), ST_Y(f.geom), ${RangeSql.cols(sql"f.period")}, f.period_name, f.tags, ARRAY(SELECT p.label FROM finding_places fp JOIN places p ON p.id = fp.place_id WHERE fp.finding_id = f.id ORDER BY p.label, p.id), ARRAY(SELECT fp.place_id FROM finding_places fp WHERE fp.finding_id = f.id ORDER BY fp.place_id) FROM findings f WHERE f.citekey IN (${citekeys
        .map(c => sql"$c")
        .joined(sql", ")}) ORDER BY f.citekey, f.id"

  private val geoCols =
    sql"f.citekey, s.title, f.claim, f.region_name, ST_X(f.geom), ST_Y(f.geom), ${RangeSql.cols(sql"f.period")}, f.confidence, f.significance, s.doi, s.venue, s.source, s.tags, s.topics, EXISTS (SELECT 1 FROM media_links m WHERE m.target_type = 'source' AND m.target_id = s.citekey AND m.role = 'cover')"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def findingsFeedQuery(f: Filter, scope: PlaceScope = PlaceScope.empty): Frag =
    sql"SELECT $geoCols FROM findings f JOIN sources s ON s.citekey = f.citekey WHERE ${sourceWhere(f)} AND ${findingWhere(f, scope = scope)} ORDER BY ${RangeSql.start(sql"f.period")} NULLS LAST, f.citekey, f.id LIMIT ${f.limit.value.max(0)} OFFSET ${f.offset.value.max(0)}"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def findingsCountQuery(f: Filter, scope: PlaceScope = PlaceScope.empty): Frag =
    sql"SELECT count(*)::int FROM findings f JOIN sources s ON s.citekey = f.citekey WHERE ${sourceWhere(f)} AND ${findingWhere(f, scope = scope)}"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def selectionCountsQuery(f: Filter, scope: PlaceScope = PlaceScope.empty): Frag =
    sql"SELECT (${countQuery(f, scope)}), (${findingsCountQuery(f, scope)}), (SELECT count(*)::int FROM articles a WHERE ${articleWhere(f, scope)}), (SELECT count(*)::int FROM events e WHERE ${eventWhere(f, scope)})"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def facetValues(field: Facet.Field): Frag = field match
    case Facet.Field.Tags =>
      sql"SELECT x FROM unnest(s.tags) x UNION SELECT y FROM findings f, unnest(f.tags) y WHERE f.citekey = s.citekey"
    case Facet.Field.Authors => sql"SELECT x FROM unnest(s.authors) x"
    case Facet.Field.Places  =>
      sql"SELECT x FROM unnest(s.regions) x UNION SELECT f.region_name FROM findings f WHERE f.citekey = s.citekey AND f.region_name IS NOT NULL UNION SELECT p.label FROM findings f JOIN finding_places fp ON fp.finding_id = f.id JOIN places p ON p.id = fp.place_id WHERE f.citekey = s.citekey"
    case Facet.Field.Topics     => sql"SELECT x FROM unnest(s.topics) x"
    case Facet.Field.Status     => sql"SELECT s.status"
    case Facet.Field.Provenance => sql"SELECT coalesce(s.source, 'unknown')"

  @tolerated(LintRule.TotalOrder, "GROUP BY lower(v): one row per lower(v)")
  @tolerated(LintRule.TotalOrder, "mode() WITHIN GROUP (ORDER BY v): rows tied on v hold the same value")
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def facetsQuery(
      field: Facet.Field,
      prefix: Option[FacetPrefix],
      f: Filter,
      limit: PageSize,
      scope: PlaceScope = PlaceScope.empty
  ): Frag =
    val pre = prefix.map(_.value.trim).filter(_.nonEmpty) match
      case Some(p) => sql" AND replace(v, '_', ' ') ILIKE ${startsWith(p.replace('_', ' '))}$Esc"
      case None    => sql""
    def gazetteer(col: Frag) =
      sql"(SELECT $col FROM place_names pn JOIN places p ON p.id = pn.place_id WHERE lower(pn.name) = min(lower(v)) ORDER BY (lower(p.label) = min(lower(v))) DESC, p.id LIMIT 1)"
    val idCol =
      if field == Facet.Field.Places then
        sql", ${gazetteer(sql"pn.place_id")} AS place_id, coalesce(${gazetteer(sql"(p.properties->>'contested')::boolean")}, false) AS contested"
      else sql", NULL::text AS place_id, FALSE AS contested"
    sql"SELECT mode() WITHIN GROUP (ORDER BY v) AS value, count(DISTINCT s.citekey)::int AS count$idCol FROM sources s CROSS JOIN LATERAL (${facetValues(field)}) AS t(v) WHERE ${where(f, scope)} AND v IS NOT NULL AND v <> ''$pre GROUP BY lower(v) ORDER BY count(DISTINCT s.citekey) DESC, lower(v) ASC LIMIT ${limit.value.max(1)}"

  type SourceDoi = SourceDoi.T
  object SourceDoi extends Newtype[String, Pure]

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  final case class SourceRow(
      citekey: Citekey,
      title: com.histmersion.api.library.Title,
      year: Option[Year],
      status: Source.Status,
      topics: List[SearchHit.Topics],
      regions: List[SearchHit.Regions],
      periodStart: Option[Year],
      periodEnd: Option[Year],
      summary: Option[SearchHit.Summary],
      tags: List[Filter.Tags],
      authors: List[com.histmersion.api.library.AuthorName],
      doi: Option[SourceDoi] = None,
      bodyHit: Boolean,
      snippet: Option[SearchHit.Snippet] = None,
      matchedHeading: Option[SearchHit.MatchedHeading] = None
  ) derives DbCodec:
    @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
    @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
    def toHit: SearchHit =
      SearchHit(
        com.histmersion.api.library.Citekey(citekey.value),
        title,
        year,
        status,
        topics,
        regions,
        periodStart,
        periodEnd,
        summary,
        snippet,
        matchedHeading,
        doi.map(d => Doi(d.value)),
        authors
      )

  private def ci(a: String, b: String) = a.equalsIgnoreCase(b)
  private def has(values: List[String], v: String) = values.exists(ci(_, v))
  private def like(values: List[String], v: String) = values.find(_.toLowerCase.contains(v.toLowerCase))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def queryTerms(q: Search.Query): List[Highlight.Term] =
    q.value
      .split("\\s+")
      .toList
      .map(_.replace("\"", "").trim.toLowerCase)
      .filterNot(t => t.isEmpty || t.startsWith("-") || t == "or" || t == "and")
      .map(Highlight.Term(_))

  def overlaps(start: Option[Year], end: Option[Year], p: Period): Boolean =
    (start, end) match
      case (Some(a), Some(b)) => a <= p.end && b >= p.start
      case _                  => false

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def sourceWhy(f: Filter, r: SourceRow): List[Hit.Rationale] =
    val b = List.newBuilder[String]
    text(f).foreach { q =>
      val terms = queryTerms(q)
      def hits(s: String) = terms.nonEmpty && terms.forall(t => s.toLowerCase.contains(t.value))
      if hits(r.title.value) then b += s"title matches '${q.value}'"
      if r.summary.exists(x => hits(x.value)) then b += s"summary matches '${q.value}'"
      if r.bodyHit then b += s"full text matches '${q.value}'"
    }
    f.tags.foreach(t => if has(r.tags.map(_.value), t.value) then b += s"tag: ${t.value}")
    f.authors.foreach(a => like(r.authors.map(_.value), a.value).foreach(x => b += s"author: $x"))
    f.places.foreach(p => like(r.regions.map(_.value), p.value).foreach(x => b += s"region: $x"))
    f.topics.foreach(t => if has(r.topics.map(_.value), t.value) then b += s"topic: ${t.value}")
    f.status.foreach(s => if ci(r.status.wire.value, s.value) then b += s"status: ${r.status.wire.value}")
    f.years.foreach(y => r.year.foreach(x => if x >= y.start && x <= y.end then b += s"year: ${x.value}"))
    f.period.foreach(p =>
      if overlaps(r.periodStart, r.periodEnd, p) then
        b += s"period: ${Markdown.periodLabel(r.periodStart, r.periodEnd)}"
    )
    b.result().map((text => Hit.Rationale(text)))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def findingWhy(
      f: Filter,
      m: Finding.Match,
      placeIds: List[Place.Id] = Nil,
      scope: PlaceScope = PlaceScope.empty
  ): List[Hit.Rationale] =
    val b = List.newBuilder[String]
    f.period.foreach(p => if overlaps(m.periodStart, m.periodEnd, p) then b += "period")
    f.bbox.foreach(box =>
      (m.lon, m.lat) match
        case (Some(x), Some(y)) if box.contains(x, y) => b += "bbox"
        case _                                        => ()
    )
    f.places.foreach { p =>
      val byGazetteer = scope.idsFor(PlaceScope.IdsForValue(p.value)).exists(ids => placeIds.exists(ids.contains))
      if byGazetteer || m.regionName.exists(_.value.toLowerCase.contains(p.value.toLowerCase)) then
        b += s"place: ${scope.labelFor(PlaceScope.LabelForValue(p.value))}"
    }
    f.tags.foreach(t => if m.tags.exists(x => ci(x.value, t.value)) then b += s"tag: ${t.value}")
    b.result().map((text => Hit.Rationale(text)))
