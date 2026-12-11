package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.Place
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.{sql, Frag}

final class PostgresEventSourceFilter extends Event.Query.SourceFilter:
  def sourceKeys(filter: Event.Query.Filter, scope: Place.Scope)(using
      ReadTx
  ): Either[Problems, Option[Vector[Event.Citekey]]] =
    val setEmpty =
      filter.q.forall(q => Event.Query.Filter.Q.rawOf(q).trim.isEmpty) &&
        filter.tags.isEmpty && filter.places.isEmpty &&
        filter.title.forall(t => Event.Query.Filter.Title.rawOf(t).trim.isEmpty)
    if setEmpty then Right(None)
    else
      val where = sourcesWhere(filter, scope)
      sql"SELECT s.citekey FROM sources s WHERE $where"
        .query[Event.Citekey]
        .rows
        .map(keys => Some(keys))

  private def sourcesWhere(filter: Event.Query.Filter, scope: Place.Scope): Frag =
    val ps = List.newBuilder[Frag]
    filter.q.map(q => Event.Query.Filter.Q.rawOf(q).trim).filter(_.nonEmpty).foreach { q =>
      ps += sql"(s.tsv @@ websearch_to_tsquery('english', $q) OR EXISTS (SELECT 1 FROM source_chunks fts_p WHERE fts_p.citekey = s.citekey AND fts_p.tsv @@ websearch_to_tsquery('english', $q)))"
    }
    filter.tags.foreach { t =>
      val tag = Event.Query.Filter.Tags.rawOf(t)
      ps += sql"(EXISTS (SELECT 1 FROM unnest(s.tags) x WHERE lower(x) = lower($tag)) OR EXISTS (SELECT 1 FROM findings f, unnest(f.tags) x WHERE f.citekey = s.citekey AND lower(x) = lower($tag)))"
    }
    if filter.places.nonEmpty then ps += placeSourceAny(filter.places.toList, scope)
    filter.title.map(t => Event.Query.Filter.Title.rawOf(t).trim).filter(_.nonEmpty).foreach { t =>
      ps += sql"s.title ILIKE ${contains(t)} ESCAPE '\'"
    }
    val parts = ps.result()
    if parts.isEmpty then sql"TRUE" else parts.reduceLeft((a, b) => sql"($a AND $b)")

  private def placeSourceAny(places: List[Event.Query.Filter.Places], scope: Place.Scope): Frag =
    val parts = places.map(placeSource(_, scope))
    if parts.size == 1 then parts.headOption.getOrElse(sql"FALSE")
    else sql"(${parts.map(p => sql"$p").reduceLeft((a, b) => sql"($a OR $b)")})"

  private def placeSource(p: Event.Query.Filter.Places, scope: Place.Scope): Frag =
    val raw = Event.Query.Filter.Places.rawOf(p)
    scope.within(Place.Id.lifted(raw)) match
      case Some(ids) =>
        sql"s.citekey IN (SELECT f.citekey FROM findings f JOIN finding_places fp ON fp.finding_id = f.id WHERE fp.place_id = ANY($ids::text[]))"
      case None =>
        val c = contains(raw)
        sql"(EXISTS (SELECT 1 FROM unnest(s.regions) x WHERE x ILIKE $c ESCAPE '\') OR EXISTS (SELECT 1 FROM findings f WHERE f.citekey = s.citekey AND f.region_name ILIKE $c ESCAPE '\') OR EXISTS (SELECT 1 FROM findings f JOIN finding_places fp ON fp.finding_id = f.id JOIN place_names pn ON pn.place_id = fp.place_id WHERE f.citekey = s.citekey AND pn.name ILIKE $c ESCAPE '\'))"

  private def contains(raw: String): String = "%" + escapeLike(raw.trim) + "%"

  private def escapeLike(raw: String): String =
    raw.flatMap {
      case '\\' => "\\\\"
      case '%'  => "\\%"
      case '_'  => "\\_"
      case c    => c.toString
    }
