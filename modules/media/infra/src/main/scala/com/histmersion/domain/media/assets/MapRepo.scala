package com.histmersion
package domain.media.assets

import domain.catalogue.maptiles.{MapTileService, TileCell, TileCoord, TileFeatures}
import domain.catalogue.places.Place
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import domain.media.assets.stored.PictureRow
import kernel.boundary.db.PeriodDb
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.rows
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final private[histmersion] class MapRepo extends MediaMapLayer.Repository:
  def candidates(filter: MediaMapLayer.Filter, envelope: TileCoord.Envelope)(using
      ReadTx
  ): Either[Problems, Vector[TileCell.Candidate]] =
    sql"""SELECT a.uid::text, ST_Y(ST_PointOnSurface(a.geom)), ST_X(ST_PointOnSurface(a.geom)),
      (lower(a.period)::double precision + (upper(a.period) - 1)::double precision) / 2 FROM assets a
      WHERE a.geom IS NOT NULL AND a.geom && ST_MakeEnvelope(${envelope.west}, ${envelope.south}, ${envelope.east}, ${envelope.north}, 4326)
        AND (${filter.kind}::text IS NULL OR a.kind = ${filter.kind}::text)
        AND ((${filter.from}::bigint IS NULL AND ${filter.to}::bigint IS NULL) OR a.period && int8range(${filter.from}, ${filter.to}, '[]'))
        AND ${PictureFilter(provider = filter.provider, licence = filter.licence).fragment}
      ORDER BY a.uid"""
      .query[(TileCell.Key, Place.Lat, Place.Lon, Option[TileFeatures.Real])]
      .rows
      .map(
        _.map((key, lat, lon, middle) =>
          TileCell.Candidate(key, lat, lon, middle, MapTileService.Undated.Exclude, Vector.empty)
        )
      )

  def pictures(keys: Vector[TileCell.Key])(using ReadTx): Either[Problems, Vector[MediaItem.Geo]] =
    if keys.isEmpty then Right(Vector.empty)
    else
      sql"""SELECT ${PictureRow.selected}, a.period::text,
      ST_Y(ST_PointOnSurface(a.geom)), ST_X(ST_PointOnSurface(a.geom)) FROM assets a
      WHERE a.geom IS NOT NULL AND a.uid = ANY($keys::uuid[]) ORDER BY a.uid"""
        .query[(PictureRow.Columns, Option[String], Place.Lat, Place.Lon)]
        .rows
        .flatMap { rows =>
          val parsed = rows.map { (columns, dates, latitude, longitude) =>
            for
              picture <- PictureRow(columns)
                .picture(Vector.empty)
                .left
                .map(column => NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("assets"), column)))
              period <- dates.fold[Either[Problems, Asset.Period]](Right(Asset.Period.open))(document =>
                PeriodDb
                  .bounds(document)
                  .flatMap((start, end) => Asset.Period.stated(start = start, end = end).toOption)
                  .toRight(
                    NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("assets"), Schema.Column("period")))
                  )
              )
            yield MediaItem.Geo(picture, Place.Point(lat = latitude, lon = longitude), period)
          }
          NonEmptyVector
            .from(parsed.collect { case Left(problems) => problems.toVector }.flatten)
            .toLeft(parsed.collect { case Right(picture) => picture })
        }
