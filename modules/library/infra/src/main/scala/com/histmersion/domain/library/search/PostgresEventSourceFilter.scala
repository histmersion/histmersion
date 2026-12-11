package com.histmersion
package domain.library.search

import domain.catalogue.events.Event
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
    if filter.q.isEmpty && filter.tags.isEmpty && filter.places.isEmpty then Right(None)
    else
      val where = sourcesWhere(filter, scope)
      sql"SELECT s.citekey FROM sources s WHERE $where ORDER BY s.citekey".query[Event.Citekey].rows.map(Some(_))

  private def sourcesWhere(filter: Event.Query.Filter, scope: Place.Scope): Frag =
    val ps = List.newBuilder[Frag]
    filter.q.foreach { q =>
      ps += sql"(s.tsv @@ websearch_to_tsquery('english', $q) OR EXISTS (SELECT 1 FROM source_chunks p WHERE p.citekey = s.citekey AND p.tsv @@ websearch_to_tsquery('english', $q)))"
    }
    filter.tags.foreach { tag =>
      ps += sql"(EXISTS (SELECT 1 FROM unnest(s.tags) x WHERE lower(x) = lower($tag)) OR EXISTS (SELECT 1 FROM findings f, unnest(f.tags) x WHERE f.citekey = s.citekey AND lower(x) = lower($tag)))"
    }
    val places = filter.places.map(p =>
      placeSource(p, scope, filter.namedPlaces.getOrElse(Place.Name.Value.lift.carried(p), Vector.empty))
    )
    places.reduceLeftOption((a, b) => sql"($a OR $b)").foreach(ps += _)
    ps.result().reduceLeftOption((a, b) => sql"($a AND $b)").getOrElse(sql"TRUE")

  private def placeSource(p: Event.Query.Filter.Places, scope: Place.Scope, named: Vector[Place.Id]): Frag =
    scope.within(Place.Id.lift.carried(p)) match
      case Some(ids) =>
        sql"s.citekey IN (SELECT f.citekey FROM findings f JOIN finding_places fp ON fp.finding_id = f.id WHERE fp.place_id = ANY($ids::text[]))"
      case None =>
        val pattern = sql"'%' || replace(replace(replace($p, '#', '##'), '%', '#%'), '_', '#_') || '%'"
        sql"(EXISTS (SELECT 1 FROM unnest(s.regions) x WHERE x ILIKE $pattern ESCAPE '#') OR EXISTS (SELECT 1 FROM findings f WHERE f.citekey = s.citekey AND f.region_name ILIKE $pattern ESCAPE '#') OR EXISTS (SELECT 1 FROM findings f JOIN finding_places fp ON fp.finding_id = f.id WHERE f.citekey = s.citekey AND fp.place_id = ANY($named::text[])))"
