package com.histmersion
package domain.catalogue.places

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.db.PeriodDb
import kernel.boundary.db.NewtypeDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.rows
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresPictureSites extends PictureSite.Repository:
  def find(kind: PictureSite.Kind, id: PictureSite.Id)(using ReadTx): Either[Problems, Option[PictureSite]] =
    val selected = kind match
      case PictureSite.Kind.Place =>
        sql"""SELECT period::text, ST_AsText(ST_PointOnSurface(coalesce(geom_clipped, geom)))
                 FROM places WHERE id = $id ORDER BY id"""
      case PictureSite.Kind.Event =>
        sql"""SELECT e.outer_span::text, ST_AsText(ST_PointOnSurface(coalesce(e.geom, p.geom)))
                 FROM events e LEFT JOIN places p ON e.place_id = p.id WHERE e.id = $id ORDER BY e.id"""
    selected.query[(Option[String], Option[PictureSite.Geometry])].rows.flatMap { found =>
      found.headOption match
        case None                    => Right(None)
        case Some((range, geometry)) =>
          val table = kind match
            case PictureSite.Kind.Place => Schema.Table("places")
            case PictureSite.Kind.Event => Schema.Table("events")
          val column = kind match
            case PictureSite.Kind.Place => Schema.Column("period")
            case PictureSite.Kind.Event => Schema.Column("outer_span")
          range
            .fold[Option[(Option[Year], Option[Year])]](Some(None -> None))(PeriodDb.bounds)
            .toRight(NonEmptyVector.one(DatabaseProblem.Unreadable(table = table, column = column)))
            .map { (start, end) =>
              Some(PictureSite(Place.Period(start = start, end = end), geometry))
            }
    }
