package com.histmersion
package domain.catalogue.places

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.db.Binary
import kernel.boundary.db.PeriodDb
import kernel.boundary.db.BinaryDb.given
import kernel.boundary.db.NewtypeDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.rows
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresPictureSites extends PictureSite.Repository:
  def canonical(kind: PictureSite.Kind, id: PictureSite.Id)(using ReadTx): Either[Problems, PictureSite.Id] =
    val selected = kind match
      case PictureSite.Kind.Place => sql"""SELECT place_id FROM place_aliases WHERE alias = $id
          AND NOT EXISTS (SELECT 1 FROM places WHERE id = $id) ORDER BY created_at DESC, place_id COLLATE "C" LIMIT 1"""
      case PictureSite.Kind.Event => sql"""SELECT event_id FROM event_aliases WHERE alias = $id
          AND NOT EXISTS (SELECT 1 FROM events WHERE id = $id) ORDER BY created_at DESC, event_id COLLATE "C" LIMIT 1"""
    selected.query[PictureSite.Id].rows.map(_.headOption.getOrElse(id))

  def find(kind: PictureSite.Kind, id: PictureSite.Id)(using ReadTx): Either[Problems, Option[PictureSite]] =
    val selected = kind match
      case PictureSite.Kind.Place =>
        sql"""SELECT period::text, ST_PointOnSurface(coalesce(geom_clipped, geom)), id
                 FROM places WHERE id = $id ORDER BY id"""
      case PictureSite.Kind.Event =>
        sql"""SELECT e.outer_span::text, ST_PointOnSurface(coalesce(e.geom, p.geom)), e.id
                 FROM events e LEFT JOIN places p ON e.place_id = p.id WHERE e.id = $id ORDER BY e.id"""
    val projected = sql"""SELECT period, ST_AsEWKB(geom), ST_Y(geom), ST_X(geom)
                         FROM ($selected) AS location(period, geom, id) ORDER BY id COLLATE "C""""
    projected
      .query[(Option[String], Option[Binary], Option[Place.Lat], Option[Place.Lon])]
      .rows
      .flatMap { found =>
        found.headOption match
          case None                                         => Right(None)
          case Some((range, geometry, latitude, longitude)) =>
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
                Some(
                  PictureSite(
                    Place.Period(start = start, end = end),
                    geometry.map(encoded =>
                      PictureSite
                        .Geometry(
                          PictureSite.Geometry.Wkb.lift.carried(encoded),
                          latitude.zip(longitude).map((lat, lon) => Place.Point(lat = lat, lon = lon))
                        )
                    )
                  )
                )
              }
      }
