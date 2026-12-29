package com.histmersion
package domain.library.search

import domain.catalogue.events.Event
import domain.catalogue.places.Place
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.sql

final class PostgresEventSourceFilter(goals: Search.Goals) extends Event.Query.SourceFilter:
  private val sources = EventSources(goals)

  def sourceKeys(filter: Event.Query.Filter, scope: Place.Scope)(using
      ReadTx
  ): Either[Problems, Option[Vector[Event.Citekey]]] =
    sources.asked(filter, scope).flatMap {
      case None        => Right(None)
      case Some(asked) =>
        sql"SELECT s.citekey FROM sources s WHERE ${PostgresSearchRepository.where(asked.filter, asked.scope)} ORDER BY s.citekey"
          .query[Event.Citekey]
          .rows
          .map(Some(_))
    }
