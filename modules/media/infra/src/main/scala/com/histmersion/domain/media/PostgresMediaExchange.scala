package com.histmersion
package domain.media

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.{Id, Revision}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.rights.Licence
import domain.media.assets.{Asset, AssetRepo, Bytes, Mime, Name, NewFigure}
import domain.media.links.{AssetLink, AssetLinkRepo}
import domain.media.stored.exchange.AssetLine
import kernel.boundary.db.{Binary, PeriodDb}
import kernel.boundary.db.BinaryDb.given
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.geometry.Ewkb
import util.data.exchange.{Bundle, Carried, Kind}
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record, Tombstone}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresMediaExchange extends MediaExchange.Repository:
  def store(asset: Asset, expected: Option[Revision[Asset]], creator: Creator)(using
      WriteTx,
      Granted.SettingsWrite
  ): Either[Problems, Unit] =
    val _ = creator
    AssetRepo().carried(asset, expected)
  def link(value: AssetLink.Prepared, expected: Option[Bundle.Time], creator: Creator)(using
      WriteTx,
      Granted.SettingsWrite
  ): Either[Problems, Unit] =
    val _ = creator
    AssetLinkRepo().store(value, expected)
  def remove(value: Tombstone, expected: Bundle.Time, creator: Creator)(using
      WriteTx,
      Granted.SettingsWrite
  ): Either[Problems, Unit] =
    val _ = creator
    val count =
      if value.kind == Kind.Asset.record then
        sql"DELETE FROM assets WHERE uid = ${value.record} AND updated_at = $expected".update.written
      else if value.kind == Kind.AssetLink.record then
        sql"DELETE FROM asset_links WHERE uid = ${value.record} AND updated_at = $expected".update.written
      else 0
    Either.cond(count == 1, (), NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))

  private type Columns = (
      (Id[Record], Id[Origin], Asset.Source, Name),
      (Mime, Bundle.Digest, Bundle.Bytes, Option[NewFigure.Width]),
      (Option[NewFigure.Height], Option[AssetLine.Kind], Option[Asset.Caption], Option[Licence.Statement]),
      (Option[Ewkb.Hex], Option[String], Bundle.Time, String)
  )

  def figures(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[MediaExchange.Figure]] =
    sql"""SELECT uid, origin, citekey, name, mime, sha256, octet_length(bytes)::bigint, width, height,
      kind, caption, license, encode(ST_AsEWKB(geom), 'hex'), period::text, updated_at, creator::text
      FROM assets WHERE citekey IS NOT NULL
      AND (${scope.since}::timestamptz IS NULL OR updated_at > ${scope.since})
      AND ($after::uuid IS NULL OR uid > $after::uuid) ORDER BY uid LIMIT $size""".query[Columns].rows.flatMap { rows =>
      rows.foldLeft[Either[Problems, Vector[MediaExchange.Figure]]](Right(Vector.empty)) { (done, row) =>
        def invalid(column: Schema.Column): Problems =
          NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("assets"), column))
        for
          found <- done
          by <- StoredCreator.read(row._4._4).toRight(invalid(Schema.Column("creator")))
          kind <- row._3._2.fold[Either[Problems, Option[Asset.Kind]]](Right(None))(
            _.model
              .map(Some(_))
              .toRight(invalid(Schema.Column("kind")))
          )
          geometry <- row._4._1
            .fold[Either[Problems, Option[Asset.Geometry]]](Right(None))(AssetLine.Geometry.geometry(_).map(Some(_)))
          period <- row._4._2.fold[Either[Problems, Asset.Period]](Right(Asset.Period.open))(value =>
            PeriodDb
              .bounds(value)
              .flatMap((start, end) => Asset.Period.stated(start = start, end = end).toOption)
              .toRight(invalid(Schema.Column("period")))
          )
        yield found :+ MediaExchange.Figure(
          Carried.Mark(row._1._1, row._1._2, row._4._3, by),
          row._1._3,
          row._1._4,
          row._2._1,
          row._2._2,
          row._2._3,
          row._2._4,
          row._3._1,
          kind,
          row._3._3,
          row._3._4,
          geometry,
          period
        )
      }
    }

  def links(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[MediaExchange.Link]] =
    AssetLinkRepo().carried(scope, after, size)

  def bytes(blob: Bundle.Blob, offset: MediaExchange.Offset, chunk: Bundle.Chunk)(using
      ReadTx
  ): Either[Problems, Option[Vector[Byte]]] =
    sql"""SELECT substring(bytes FROM ${MediaExchange.Offset.index(offset) + 1} FOR $chunk), octet_length(bytes)::bigint
      FROM assets WHERE citekey IS NOT NULL AND sha256 = ${blob.sha256}
      ORDER BY uid LIMIT 1"""
      .query[(Binary, Bundle.Bytes)]
      .rows
      .flatMap(_.headOption match
        case None                                  => Right(None)
        case Some((_, size)) if size != blob.bytes => Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
        case Some((bytes, _))                      => Right(Some(Bytes.vector(Bytes.lift.carried(bytes)))))
