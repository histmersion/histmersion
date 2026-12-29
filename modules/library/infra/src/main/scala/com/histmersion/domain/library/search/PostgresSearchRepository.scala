package com.histmersion
package domain.library.search

import domain.catalogue.places.Place
import domain.kernel.database.ReadTx
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.findings.Finding
import domain.library.findings.stored.FindingRow
import domain.library.search.stored.AggregationRow
import domain.library.sources.Source
import domain.library.sources.stored.SourceRow
import kernel.Newtype
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.{sql, Frag}
import io.github.iltotore.iron.constraint.any.Pure

final class PostgresSearchRepository extends Search.Repository:
  import PostgresSearchRepository.*

  def sources(filter: Filter, scope: Search.Scope, page: Paging, words: Search.SnippetWords)(using
      ReadTx
  ): Either[Problems, Paging.Paged[Search.Row]] =
    for
      keyed <- listed(filter, scope, page).query[(Citekey, Boolean)].rows
      total <- counted(filter, scope).query[Paging.Total].rows
      keys = keyed.map((citekey, _) => citekey)
      found <-
        if keys.isEmpty then Right(Vector.empty)
        else
          sql"${SourceRow.selected} WHERE citekey = ANY($keys::text[])"
            .query[SourceRow.Columns]
            .rows
            .map(_.map(SourceRow.fromTuple))
            .flatMap(read => SourceRow.decoded(read.map(_.source)))
      hits = keyed.collect { case (citekey, true) => citekey }
      shown <- filter.words match
        case Some(asked) if hits.nonEmpty =>
          snippets(asked, words, hits, scope.chunks).query[(Citekey, Option[Search.Heading], Search.Snippet)].rows
        case Some(_) | None => Right(Vector.empty)
    yield
      val sources = found.map(source => source.citekey -> source).toMap
      val texts = shown.map((citekey, heading, snippet) => citekey -> (heading, snippet)).toMap
      Paging.Paged(
        items = keyed.flatMap((citekey, hit) =>
          sources
            .get(citekey)
            .map(source =>
              Search.Row(
                source = source,
                text =
                  if !hit then Search.Text.Unmatched
                  else
                    texts
                      .get(citekey)
                      .fold(Search.Text.Matched(snippet = None, heading = None))((heading, snippet) =>
                        Search.Text.Matched(snippet = Some(snippet), heading = heading)
                      )
              )
            )
        ),
        total = total.headOption.getOrElse(Paging.Total(0))
      )

  def selection(filter: Filter, scope: Search.Scope, most: Search.Selection.Most)(using
      ReadTx
  ): Either[Problems, Search.Selection] =
    for
      total <- counted(filter, scope).query[Paging.Total].rows
      found <- sql"""${SourceRow.selected}
                     WHERE citekey IN (SELECT s.citekey FROM sources s WHERE ${where(filter, scope)})
                     ORDER BY citekey COLLATE "C" LIMIT $most"""
        .query[SourceRow.Columns]
        .rows
        .map(_.map(SourceRow.fromTuple))
        .flatMap(read => SourceRow.decoded(read.map(_.source)))
    yield Search.Selection(total = total.headOption.getOrElse(Paging.Total(0)), sources = found)

  def membership(filter: Filter, scope: Search.Scope, citekeys: Vector[Citekey])(using
      ReadTx
  ): Either[Problems, Search.Membership] =
    for
      total <- counted(filter, scope).query[Paging.Total].rows
      members <-
        if citekeys.isEmpty then Right(Vector.empty)
        else
          sql"SELECT s.citekey FROM sources s WHERE ${where(filter, scope)} AND s.citekey = ANY($citekeys::text[])"
            .query[Citekey]
            .rows
    yield Search.Membership(total = total.headOption.getOrElse(Paging.Total(0)), members = members.toSet)

  def findings(citekeys: Vector[Citekey])(using ReadTx): Either[Problems, Vector[Search.Placed]] =
    for
      read <- sql"${FindingRow.selected} WHERE citekey = ANY($citekeys::text[]) ORDER BY citekey, id"
        .query[FindingRow.Columns]
        .rows
        .map(_.map(FindingRow.fromTuple))
        .flatMap(rows => FindingRow.decoded(rows.map(_.finding)))
      ids = read.map(_.id)
      links <- sql"""SELECT finding_id, place_id FROM finding_places WHERE finding_id = ANY($ids::text[])
                     ORDER BY finding_id, place_id"""
        .query[(Finding.Id, Place.Id)]
        .rows
    yield
      val placed = links.groupMap((finding, _) => finding)((_, place) => place)
      read.map(finding => Search.Placed(finding = finding, places = placed.getOrElse(finding.id, Vector.empty)))

  def spots(filter: Filter, scope: Search.Scope, page: Paging)(using ReadTx): Either[Problems, Paging.Paged[Spot]] =
    for
      keys <- spotted(filter, scope, page).query[Finding.Id].rows
      total <- spotCount(filter, scope).query[Paging.Total].rows
      found <-
        if keys.isEmpty then Right(Vector.empty)
        else
          sql"${FindingRow.selected} WHERE id = ANY($keys::text[])"
            .query[FindingRow.Columns]
            .rows
            .map(_.map(FindingRow.fromTuple))
            .flatMap(rows => FindingRow.decoded(rows.map(_.finding)))
      citekeys = found.map(_.citekey).distinct
      sources <-
        if citekeys.isEmpty then Right(Vector.empty)
        else
          sql"${SourceRow.selected} WHERE citekey = ANY($citekeys::text[])"
            .query[SourceRow.Columns]
            .rows
            .map(_.map(SourceRow.fromTuple))
            .flatMap(read => SourceRow.decoded(read.map(_.source)))
    yield
      val findings = found.map(finding => finding.id -> finding).toMap
      val bySource = sources.map(source => source.citekey -> source).toMap
      Paging.Paged(
        items = keys.flatMap(key =>
          findings.get(key).flatMap(finding => bySource.get(finding.citekey).map(source => Spot(finding, source)))
        ),
        total = total.headOption.getOrElse(Paging.Total(0))
      )

  def links(using ReadTx): Either[Problems, Vector[SourcePlaces.Link]] =
    sql"SELECT citekey, place_id FROM source_places ORDER BY citekey, place_id"
      .query[(Citekey, Place.Id)]
      .rows
      .map(_.map((citekey, place) => SourcePlaces.Link(citekey = citekey, place = place)))

  def facets(field: Facet.Field, filter: Filter, scope: Search.Scope)(using
      ReadTx
  ): Either[Problems, Vector[Facet.Counted]] =
    faceted(field, filter, scope)
      .query[(Facet.Value, Facet.Count)]
      .rows
      .map(_.map((value, count) => Facet.Counted(value = value, count = count)))

  def generation(using ReadTx): Either[Problems, Search.Generation] =
    sql"""SELECT coalesce(sum(weight), 0)::bigint FROM map_changes WHERE grp IN ('corpus', 'places')"""
      .query[Search.Generation]
      .rows
      .map(_.headOption.getOrElse(Search.Generation(0L)))

  def chunks(words: Filter.Words)(using ReadTx): Either[Problems, Vector[Search.Chunk]] =
    sql"""WITH matched AS MATERIALIZED (
            SELECT citekey, ord, heading, ts_rank_cd(tsv, ${query(words)}) AS rank FROM source_chunks
             WHERE tsv @@ ${query(words)})
          SELECT DISTINCT ON (m.citekey) m.citekey, m.ord::text AS ord_text, m.rank::text AS rank_text,
                 (max(m.rank) OVER (PARTITION BY m.citekey))::text AS top_text
            FROM matched m
           ORDER BY m.citekey,
                    CASE WHEN m.heading ~* 'references|bibliography|notes|index|acknowledg' THEN m.rank * 0.001
                         ELSE m.rank END DESC,
                    m.ord"""
      .query[(Citekey, Search.Ord, Search.Rank, Search.Rank)]
      .rows
      .map(_.map((citekey, ord, rank, top) => Search.Chunk(citekey = citekey, ord = ord, rank = rank, top = top)))

  def periods(unit: Histogram.Unit, filter: Filter, scope: Search.Scope)(using
      ReadTx
  ): Either[Problems, Vector[Histogram.Span]] =
    spanned(unit, filter, scope)
      .query[(Option[Year], Option[Year])]
      .rows
      .map(_.map((start, end) => Histogram.Span(start = start, end = end)))

  def rows(unit: Histogram.Unit, filter: Filter, scope: Search.Scope, places: Tree.Places)(using
      ReadTx
  ): Either[Problems, Vector[Tree.Row]] =
    grown(unit, filter, scope, places)
      .query[AggregationRow.Tuple]
      .rows
      .map(_.map(tuple => AggregationRow.fromTuple(tuple).row))

  def undated(unit: Histogram.Unit, filter: Filter, scope: Search.Scope)(using
      ReadTx
  ): Either[Problems, Histogram.Count] =
    counted(unit, filter, scope).query[Histogram.Count].rows.map(_.headOption.getOrElse(Histogram.Count.of(0)))

object PostgresSearchRepository:
  def counted(unit: Histogram.Unit, filter: Filter, scope: Search.Scope): Frag = unit match
    case Histogram.Unit.Findings =>
      sql"""SELECT count(*)::int FROM findings f JOIN sources s ON s.citekey = f.citekey
             WHERE ${where(filter.sourceOnly, scope)} AND ${findingWhere(filter, scope)} AND f.period IS NULL"""
    case Histogram.Unit.Sources | Histogram.Unit.Starts =>
      val gate = if filter.placeCriteria then sql" AND fp.matched > 0" else sql""
      sql"""SELECT count(*)::int FROM sources s LEFT JOIN LATERAL (
              SELECT count(*) AS matched, count(f.period) AS dated
                FROM findings f
               WHERE f.citekey = s.citekey AND ${findingWhere(filter, scope)}) fp ON true
            WHERE ${where(filter.sourceOnly, scope)}$gate AND s.period IS NULL AND fp.dated = 0"""

  def grown(unit: Histogram.Unit, filter: Filter, scope: Search.Scope, places: Tree.Places): Frag = unit match
    case Histogram.Unit.Findings =>
      val placed = places match
        case Tree.Places.Listed =>
          sql"ARRAY(SELECT fp.place_id FROM finding_places fp WHERE fp.finding_id = f.id ORDER BY fp.place_id)"
        case Tree.Places.Omitted => sql"'{}'::text[]"
      sql"""SELECT f.id, f.citekey, s.title, lower(f.period), upper(f.period) - 1, $placed
              FROM findings f JOIN sources s ON s.citekey = f.citekey
             WHERE ${where(filter.sourceOnly, scope)} AND ${findingWhere(filter, scope)} ${ranked(filter, scope)},
                   f.id COLLATE "C""""
    case Histogram.Unit.Sources | Histogram.Unit.Starts =>
      places match
        case Tree.Places.Listed  => regionalSources(filter, scope)
        case Tree.Places.Omitted => timedSources(filter, scope)

  private def regionalSources(filter: Filter, scope: Search.Scope): Frag =
    if filter.placeCriteria then matchedRegionalSources(filter, scope) else placedSources(filter, scope)

  private def placedSources(filter: Filter, scope: Search.Scope): Frag =
    sql"""SELECT NULL::text, s.citekey, s.title, coalesce(lower(s.period), fp.first),
                 coalesce(upper(s.period) - 1, fp.last), coalesce(pl.places, '{}'::text[])
          FROM sources s LEFT JOIN LATERAL (
            SELECT min(lower(f.period)) AS first, max(upper(f.period) - 1) AS last,
                   count(*) FILTER (WHERE f.period && ${window(filter.span)}) AS within
              FROM findings f WHERE f.citekey = s.citekey) fp ON true
          LEFT JOIN LATERAL (
            SELECT array_agg(sp.place_id ORDER BY sp.place_id) AS places
              FROM source_places sp WHERE sp.citekey = s.citekey) pl ON true
          WHERE ${where(filter.sourceOnly, scope)}
            AND (s.period && ${window(filter.span)} OR fp.within > 0) ${ranked(filter, scope)}"""

  private def matchedRegionalSources(filter: Filter, scope: Search.Scope): Frag =
    sql"""SELECT NULL::text, s.citekey, s.title, coalesce(lower(s.period), fp.first),
                 coalesce(upper(s.period) - 1, fp.last), coalesce(fp.places, '{}'::text[])
          FROM sources s LEFT JOIN LATERAL (
            SELECT min(lower(f.period)) AS first, max(upper(f.period) - 1) AS last,
                   count(DISTINCT f.id) AS matched,
                   count(DISTINCT f.id) FILTER (WHERE f.period && ${window(filter.span)}) AS within,
                   array_agg(DISTINCT l.place_id) FILTER (WHERE l.place_id IS NOT NULL) AS places
              FROM findings f LEFT JOIN finding_places l ON l.finding_id = f.id
             WHERE f.citekey = s.citekey AND ${findingWhere(filter.spanning(Filter.Bounds.open), scope)}) fp ON true
          WHERE ${where(filter.sourceOnly, scope)} AND fp.matched > 0
            AND (s.period && ${window(filter.span)} OR fp.within > 0) ${ranked(filter, scope)}"""

  private def timedSources(filter: Filter, scope: Search.Scope): Frag =
    val gate = if filter.placeCriteria then sql" AND fp.matched > 0" else sql""
    sql"""SELECT NULL::text, s.citekey, s.title, coalesce(lower(s.period), fp.first),
                 coalesce(upper(s.period) - 1, fp.last), '{}'::text[]
          FROM sources s LEFT JOIN LATERAL (
            SELECT min(lower(f.period)) AS first, max(upper(f.period) - 1) AS last, count(*) AS matched,
                   count(*) FILTER (WHERE f.period && ${window(filter.span)}) AS within
              FROM findings f
             WHERE f.citekey = s.citekey AND ${findingWhere(filter.spanning(Filter.Bounds.open), scope)}) fp ON true
          WHERE ${where(filter.sourceOnly, scope)}$gate
            AND (s.period && ${window(filter.span)} OR fp.within > 0) ${ranked(filter, scope)}"""

  private def ranked(filter: Filter, scope: Search.Scope): Frag = (filter.sort, filter.words, scope.chunks) match
    case (Filter.Sort.Relevance, Some(words), Search.Chunks.Read(best)) =>
      val keys = best.map(_.citekey)
      val tops = best.map(_.top)
      sql"""ORDER BY (ts_rank_cd(s.tsv, ${query(words)}) + coalesce((SELECT t.top FROM unnest($keys::text[],
                        $tops::text[]::real[]) AS t(citekey, top) WHERE t.citekey = s.citekey), 0)) DESC,
                     s.cited_by_count DESC NULLS LAST, s.citekey"""
    case (Filter.Sort.Relevance, Some(words), Search.Chunks.Unread) =>
      sql"""ORDER BY (ts_rank_cd(s.tsv, ${query(words)}) + coalesce((SELECT max(ts_rank_cd(c.tsv, ${query(words)}))
                        FROM source_chunks c WHERE c.citekey = s.citekey AND c.tsv @@ ${query(words)}), 0)) DESC,
                     s.cited_by_count DESC NULLS LAST, s.citekey"""
    case _ => ordered(filter)

  def spanned(unit: Histogram.Unit, filter: Filter, scope: Search.Scope): Frag = unit match
    case Histogram.Unit.Findings =>
      sql"""SELECT lower(f.period), upper(f.period) - 1 FROM findings f JOIN sources s ON s.citekey = f.citekey
             WHERE ${where(filter.sourceOnly, scope)} AND ${findingWhere(filter, scope)}"""
    case Histogram.Unit.Sources | Histogram.Unit.Starts =>
      val gate = if filter.placeCriteria then sql" AND fp.matched > 0" else sql""
      sql"""SELECT coalesce(lower(s.period), fp.first), coalesce(upper(s.period) - 1, fp.last)
            FROM sources s LEFT JOIN LATERAL (
              SELECT min(lower(f.period)) AS first, max(upper(f.period) - 1) AS last, count(*) AS matched,
                     count(*) FILTER (WHERE f.period && ${window(filter.span)}) AS within
                FROM findings f
               WHERE f.citekey = s.citekey AND ${findingWhere(filter.spanning(Filter.Bounds.open), scope)}) fp ON true
            WHERE ${where(filter.sourceOnly, scope)}$gate
              AND (s.period && ${window(filter.span)} OR fp.within > 0)"""

  private def valued(field: Facet.Field): Frag = field match
    case Facet.Field.Tags =>
      sql"""SELECT c.citekey, x FROM chosen c, unnest(c.tags) x
            UNION SELECT f.citekey, y FROM findings f JOIN chosen c ON c.citekey = f.citekey, unnest(f.tags) y"""
    case Facet.Field.Authors => sql"SELECT c.citekey, x FROM chosen c, unnest(c.authors) x"
    case Facet.Field.Places  =>
      sql"""SELECT c.citekey, x FROM chosen c, unnest(c.regions) x
            UNION SELECT f.citekey, f.region_name FROM findings f JOIN chosen c ON c.citekey = f.citekey
                   WHERE f.region_name IS NOT NULL
            UNION SELECT l.citekey, l.label FROM source_place_labels l JOIN chosen c ON c.citekey = l.citekey"""
    case Facet.Field.Topics     => sql"SELECT c.citekey, x FROM chosen c, unnest(c.topics) x"
    case Facet.Field.Status     => sql"SELECT c.citekey, c.status FROM chosen c"
    case Facet.Field.Provenance => sql"SELECT c.citekey, coalesce(c.source, 'unknown') FROM chosen c"

  def faceted(field: Facet.Field, filter: Filter, scope: Search.Scope): Frag =
    sql"""WITH chosen AS MATERIALIZED (
            SELECT s.citekey, s.tags, s.authors, s.regions, s.topics, s.status, s.source FROM sources s
             WHERE ${where(filter, scope)}),
              valued(citekey, v) AS (${valued(field)})
          SELECT mode() WITHIN GROUP (ORDER BY v), count(DISTINCT citekey)::int FROM valued
           WHERE v IS NOT NULL AND v <> ''
           GROUP BY lower(v) ORDER BY count(DISTINCT citekey) DESC, lower(v) ASC"""

  type StatusWord = StatusWord.T
  object StatusWord extends Newtype[String, Pure]

  def word(status: Source.Status): StatusWord = status match
    case Source.Status.Foundational => StatusWord("foundational")
    case Source.Status.Current      => StatusWord("current")
    case Source.Status.Contested    => StatusWord("contested")
    case Source.Status.Superseded   => StatusWord("superseded")
    case Source.Status.Debunked     => StatusWord("debunked")
    case Source.Status.Retracted    => StatusWord("retracted")
    case Source.Status.Unassessed   => StatusWord("unassessed")

  private def query(words: Filter.Words): Frag = sql"websearch_to_tsquery('english', $words)"

  private def like(part: Frag): Frag =
    sql"('%' || replace(replace(replace($part, '#', '##'), '%', '#%'), '_', '#_') || '%')"

  private def all(parts: Vector[Frag]): Frag = parts.reduceLeftOption((one, other) => sql"$one AND $other") match
    case Some(joined) => joined
    case None         => sql"TRUE"

  private def any(parts: Vector[Frag]): Frag = parts.reduceLeftOption((one, other) => sql"$one OR $other") match
    case Some(joined) => sql"($joined)"
    case None         => sql"TRUE"

  private def placedAt(ids: Vector[Place.Id]): Frag =
    sql"""EXISTS (SELECT 1 FROM findings f JOIN finding_places fp ON fp.finding_id = f.id
                   WHERE f.citekey = s.citekey AND fp.place_id = ANY($ids::text[]))"""

  private def namedAs(word: Filter.PlaceWord): Frag =
    val pattern = like(sql"$word")
    sql"""(EXISTS (SELECT 1 FROM unnest(s.regions) x WHERE x ILIKE $pattern ESCAPE '#')
           OR EXISTS (SELECT 1 FROM findings f WHERE f.citekey = s.citekey AND f.region_name ILIKE $pattern ESCAPE '#'))"""

  private def place(word: Filter.PlaceWord, scope: Search.Scope): Frag = scope.places.get(word) match
    case Some(Search.Reach.Within(_, ids)) => placedAt(ids)
    case Some(Search.Reach.Named(ids))     => sql"(${namedAs(word)} OR ${placedAt(ids)})"
    case None                              => namedAs(word)

  private def window(bounds: Filter.Bounds): Frag =
    sql"int8range(${bounds.lower}::bigint, ${bounds.upper}::bigint, '[]')"

  private def envelope(box: Filter.Box): Frag =
    if box.crossesAntimeridian then sql"""(f.geom && ST_MakeEnvelope(${box.west}, ${box.south}, 180, ${box.north}, 4326)
             OR f.geom && ST_MakeEnvelope(-180, ${box.south}, ${box.east}, ${box.north}, 4326))"""
    else sql"f.geom && ST_MakeEnvelope(${box.west}, ${box.south}, ${box.east}, ${box.north}, 4326)"

  def where(filter: Filter, scope: Search.Scope): Frag =
    val statuses = filter.statuses.map(word)
    all(
      filter.words.toVector.map(words => sql"(s.tsv @@ ${query(words)} OR ${chunked(words, scope.chunks)})") ++
        filter.tags.map(tag => sql"""(EXISTS (SELECT 1 FROM unnest(s.tags) x WHERE lower(x) = lower($tag))
                                      OR EXISTS (SELECT 1 FROM findings f, unnest(f.tags) x
                                                 WHERE f.citekey = s.citekey AND lower(x) = lower($tag)))""") ++
        Option
          .when(filter.authors.nonEmpty)(
            any(
              filter.authors.map(author =>
                sql"EXISTS (SELECT 1 FROM unnest(s.authors) x WHERE x ILIKE ${like(sql"$author")} ESCAPE '#')"
              )
            )
          )
          .toVector ++
        Option.when(filter.places.nonEmpty)(any(filter.places.map(word => place(word, scope)))).toVector ++
        filter.topics.map(topic => sql"EXISTS (SELECT 1 FROM unnest(s.topics) x WHERE lower(x) = lower($topic))") ++
        Option.when(statuses.nonEmpty)(sql"s.status = ANY($statuses::text[])").toVector ++
        filter.years.lower.map(lower => sql"(s.year IS NOT NULL AND s.year >= $lower::bigint)").toVector ++
        filter.years.upper.map(upper => sql"(s.year IS NOT NULL AND s.year <= $upper::bigint)").toVector ++
        Option
          .when(filter.span.bounded)(sql"""(s.period && ${window(filter.span)}
                 OR EXISTS (SELECT 1 FROM findings f WHERE f.citekey = s.citekey AND f.period && ${window(
              filter.span
            )}))""")
          .toVector ++
        filter.box
          .map(box => sql"""EXISTS (SELECT 1 FROM findings f
                                    WHERE f.citekey = s.citekey AND f.geom IS NOT NULL AND ${envelope(box)})""")
          .toVector ++
        filter.title.map(part => sql"s.title ILIKE ${like(sql"$part")} ESCAPE '#'").toVector ++
        linked(scope.linked)
    )

  private def linked(restriction: Search.Linked): Vector[Frag] = restriction match
    case Search.Linked.Anything       => Vector.empty
    case Search.Linked.Only(citekeys) => Vector(sql"s.citekey = ANY($citekeys::text[])")

  private def chunked(words: Filter.Words, chunks: Search.Chunks): Frag = chunks match
    case Search.Chunks.Read(best) =>
      val keys = best.map(_.citekey)
      sql"s.citekey = ANY($keys::text[])"
    case Search.Chunks.Unread =>
      sql"EXISTS (SELECT 1 FROM source_chunks c WHERE c.citekey = s.citekey AND c.tsv @@ ${query(words)})"

  private def bestChunks(words: Filter.Words, chunks: Search.Chunks): Frag = chunks match
    case Search.Chunks.Read(best) =>
      val keys = best.map(_.citekey)
      val ranks = best.map(_.rank)
      sql"WITH best_chunks AS (SELECT * FROM unnest($keys::text[], $ranks::text[]::real[]) AS b(citekey, rank))"
    case Search.Chunks.Unread => matchedChunks(words)

  private def matchedChunks(words: Filter.Words): Frag =
    sql"""WITH matched AS MATERIALIZED (
            SELECT citekey, ord, heading, ts_rank_cd(tsv, ${query(words)}) AS rank FROM source_chunks
             WHERE tsv @@ ${query(words)}),
          best_chunks AS (
            SELECT DISTINCT ON (citekey) citekey, rank FROM matched
             ORDER BY citekey,
                      CASE WHEN heading ~* 'references|bibliography|notes|index|acknowledg' THEN rank * 0.001
                           ELSE rank END DESC,
                      ord)"""

  def ordered(filter: Filter): Frag = (filter.sort, filter.words) match
    case (Filter.Sort.Relevance, Some(words)) =>
      sql"""ORDER BY (ts_rank_cd(s.tsv, ${query(words)}) + coalesce(bc.rank, 0)) DESC,
                     s.cited_by_count DESC NULLS LAST, s.citekey"""
    case (Filter.Sort.Relevance | Filter.Sort.Cited, _) => sql"ORDER BY s.cited_by_count DESC NULLS LAST, s.citekey"
    case (Filter.Sort.PeriodStart, _)                   => sql"ORDER BY lower(s.period) ASC NULLS LAST, s.citekey"
    case (Filter.Sort.Newest, _)                        => sql"ORDER BY s.year DESC NULLS LAST, s.citekey"
    case (Filter.Sort.Oldest, _)                        => sql"ORDER BY s.year ASC NULLS LAST, s.citekey"
    case (Filter.Sort.Title, _)                         => sql"ORDER BY lower(s.title) ASC, s.citekey"

  def listed(filter: Filter, scope: Search.Scope, page: Paging): Frag = filter.words match
    case Some(words) =>
      sql"""${bestChunks(words, scope.chunks)}
            SELECT s.citekey, bc.citekey IS NOT NULL FROM sources s LEFT JOIN best_chunks bc ON bc.citekey = s.citekey
             WHERE ${where(filter, scope)} ${ordered(filter)} LIMIT ${page.size} OFFSET ${page.from}"""
    case None =>
      sql"""SELECT s.citekey, FALSE FROM sources s
             WHERE ${where(filter, scope)} ${ordered(filter)} LIMIT ${page.size} OFFSET ${page.from}"""

  private def foundAt(word: Filter.PlaceWord, scope: Search.Scope): Frag = scope.places.get(word) match
    case Some(Search.Reach.Within(_, ids)) =>
      sql"EXISTS (SELECT 1 FROM finding_places fp WHERE fp.finding_id = f.id AND fp.place_id = ANY($ids::text[]))"
    case Some(Search.Reach.Named(_)) | None => sql"f.region_name ILIKE ${like(sql"$word")} ESCAPE '#'"

  def findingWhere(filter: Filter, scope: Search.Scope): Frag =
    all(
      filter.tags.map(tag => sql"""(EXISTS (SELECT 1 FROM unnest(f.tags) x WHERE lower(x) = lower($tag))
                                    OR EXISTS (SELECT 1 FROM unnest(s.tags) x WHERE lower(x) = lower($tag)))""") ++
        Option.when(filter.places.nonEmpty)(any(filter.places.map(word => foundAt(word, scope)))).toVector ++
        filter.box.map(box => sql"(f.geom IS NOT NULL AND ${envelope(box)})").toVector ++
        Option.when(filter.span.bounded)(sql"f.period && ${window(filter.span)}").toVector
    )

  def spotted(filter: Filter, scope: Search.Scope, page: Paging): Frag =
    sql"""SELECT f.id FROM findings f JOIN sources s ON s.citekey = f.citekey
           WHERE ${where(filter.sourceOnly, scope)} AND ${findingWhere(filter, scope)}
           ORDER BY lower(f.period) NULLS LAST, f.citekey, f.id LIMIT ${page.size} OFFSET ${page.from}"""

  def spotCount(filter: Filter, scope: Search.Scope): Frag =
    sql"""SELECT count(*)::int FROM findings f JOIN sources s ON s.citekey = f.citekey
           WHERE ${where(filter.sourceOnly, scope)} AND ${findingWhere(filter, scope)}"""

  def counted(filter: Filter, scope: Search.Scope): Frag =
    sql"SELECT count(*)::int FROM sources s WHERE ${where(filter, scope)}"

  def snippets(
      words: Filter.Words,
      most: Search.SnippetWords,
      citekeys: Vector[Citekey],
      chunks: Search.Chunks
  ): Frag =
    val chosen = chunks match
      case Search.Chunks.Read(best) =>
        val wanted = citekeys.toSet
        val picked = best.filter(chunk => wanted.contains(chunk.citekey))
        val keys = picked.map(_.citekey)
        val ords = picked.map(_.ord)
        sql"unnest($keys::text[], $ords::text[]::int[]) AS best(citekey, ord)"
      case Search.Chunks.Unread =>
        sql"""(SELECT DISTINCT ON (citekey) citekey, ord FROM source_chunks
                WHERE citekey = ANY($citekeys::text[]) AND tsv @@ ${query(words)}
                ORDER BY citekey,
                         CASE WHEN heading ~* 'references|bibliography|notes|index|acknowledg'
                              THEN ts_rank_cd(tsv, ${query(words)}) * 0.001
                              ELSE ts_rank_cd(tsv, ${query(words)}) END DESC,
                         ord) best"""
    sql"""SELECT sc.citekey, sc.heading,
                 ts_headline('english', sc.body, ${query(words)},
                   format('MaxFragments=1, MaxWords=%s, MinWords=%s, StartSel=**, StopSel=**, HighlightAll=false',
                          greatest(2, $most::int), greatest(1, least(8, greatest(2, $most::int) - 1))))
            FROM source_chunks sc
            JOIN $chosen ON best.citekey = sc.citekey AND best.ord = sc.ord"""
