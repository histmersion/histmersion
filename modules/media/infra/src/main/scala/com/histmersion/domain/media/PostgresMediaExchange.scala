package com.histmersion
package domain.media

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.{Id, Revision}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.rights.{Attribution, Licence}
import domain.media.assets.{Asset, AssetRepo, Bytes, DisplayedRepo, Mime, Name, NewFigure, Rights}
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
      (
          (Id[Record], Id[Origin], Asset.Source, Name),
          (Mime, Bundle.Digest, Bundle.Bytes, Option[NewFigure.Width]),
          (Option[NewFigure.Height], Option[AssetLine.Kind], Option[Asset.Caption], Option[Licence.Statement])
      ),
      (
          (Option[Ewkb.Hex], Option[String], Bundle.Time, String),
          (Option[Asset.Url], Option[Asset.Url], Option[Licence.Url]),
          (Option[Attribution.Author], Option[Attribution.Credit], Option[Asset.Retrieved])
      )
  )

  def figures(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[MediaExchange.Figure]] =
    sql"""SELECT uid, origin, citekey, name, mime, sha256, octet_length(bytes)::bigint, width, height,
      kind, caption, license, encode(ST_AsEWKB(geom), 'hex'), period::text, updated_at, creator::text,
      source_url, original_url, license_url, author, credit, retrieved_at
      FROM assets WHERE citekey IS NOT NULL
      AND (${scope.since}::timestamptz IS NULL OR updated_at > ${scope.since})
      AND ($after::uuid IS NULL OR uid > $after::uuid) ORDER BY uid LIMIT $size""".query[Columns].rows.flatMap { rows =>
      rows.foldLeft[Either[Problems, Vector[MediaExchange.Figure]]](Right(Vector.empty)) { (done, row) =>
        def invalid(column: Schema.Column): Problems =
          NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("assets"), column))
        val ((uid, origin, source, name), (mime, sha256, bytes, width), (height, word, caption, license)) = row._1
        val ((geom, range, updated, creator), (page, original, licenceUrl), (author, credit, retrieved)) = row._2
        for
          found <- done
          by <- StoredCreator.read(creator).toRight(invalid(Schema.Column("creator")))
          kind <- word.fold[Either[Problems, Option[Asset.Kind]]](Right(None))(
            _.model
              .map(Some(_))
              .toRight(invalid(Schema.Column("kind")))
          )
          geometry <- geom
            .fold[Either[Problems, Option[Asset.Geometry]]](Right(None))(AssetLine.Geometry.geometry(_).map(Some(_)))
          period <- range.fold[Either[Problems, Asset.Period]](Right(Asset.Period.open))(value =>
            PeriodDb
              .bounds(value)
              .flatMap((start, end) => Asset.Period.stated(start = start, end = end).toOption)
              .toRight(invalid(Schema.Column("period")))
          )
        yield found :+ MediaExchange.Figure(
          Carried.Mark(uid, origin, updated, by),
          source,
          name,
          mime,
          sha256,
          bytes,
          width,
          height,
          kind,
          caption,
          license,
          geometry,
          period,
          page = page,
          original = original,
          licenceUrl = licenceUrl,
          author = author,
          credit = credit,
          retrieved = retrieved
        )
      }
    }

  private type Pictured = (
      (
          (Id[Record], Id[Origin], Asset.Provider, Asset.Key),
          (Option[Asset.Url], Option[Asset.Url], Name, Mime),
          (Bundle.Digest, Bundle.Bytes, Option[NewFigure.Width], Option[NewFigure.Height])
      ),
      (
          (Option[AssetLine.Kind], Option[Asset.Caption], Option[Licence.Statement], Option[Licence.Url]),
          (Option[Attribution.Author], Option[Attribution.Credit], Option[Ewkb.Hex], Option[String]),
          (Option[Asset.Retrieved], Bundle.Time, String, Option[Asset.Time])
      )
  )

  def pictures(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[MediaExchange.Picture]] =
    sql"""SELECT uid, origin, provider, provider_key, source_url, original_url, name, mime, sha256,
      octet_length(bytes)::bigint, width, height, kind, caption, license, license_url, author, credit,
      encode(ST_AsEWKB(geom), 'hex'), period::text, retrieved_at, updated_at, creator::text, created_at
      FROM assets WHERE citekey IS NULL AND provider IS NOT NULL AND provider_key IS NOT NULL
      AND (${scope.since}::timestamptz IS NULL OR updated_at > ${scope.since})
      AND ($after::uuid IS NULL OR uid > $after::uuid) ORDER BY uid LIMIT $size""".query[Pictured].rows.flatMap { rows =>
      rows.foldLeft[Either[Problems, Vector[MediaExchange.Picture]]](Right(Vector.empty)) { (done, row) =>
        def invalid(column: Schema.Column): Problems =
          NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("assets"), column))
        val ((uid, origin, provider, key), (page, original, name, mime), (sha256, bytes, width, height)) = row._1
        val (
          (kind, caption, license, licenceUrl),
          (author, credit, geom, range),
          (retrieved, updated, creator, created)
        ) =
          row._2
        for
          found <- done
          by <- StoredCreator.read(creator).toRight(invalid(Schema.Column("creator")))
          known <- kind.fold[Either[Problems, Option[Asset.Kind]]](Right(None))(
            _.model.map(Some(_)).toRight(invalid(Schema.Column("kind")))
          )
          geometry <- geom
            .fold[Either[Problems, Option[Asset.Geometry]]](Right(None))(AssetLine.Geometry.geometry(_).map(Some(_)))
          period <- range.fold[Either[Problems, Asset.Period]](Right(Asset.Period.open))(value =>
            PeriodDb
              .bounds(value)
              .flatMap((start, end) => Asset.Period.stated(start = start, end = end).toOption)
              .toRight(invalid(Schema.Column("period")))
          )
        yield found :+ MediaExchange.Picture(
          Carried.Mark(uid, origin, updated, by),
          provider,
          key,
          page = page,
          original = original,
          name,
          mime,
          sha256,
          bytes,
          width,
          height,
          known,
          caption,
          Rights(statement = license, url = licenceUrl, author = author, credit = credit),
          geometry,
          period,
          retrieved,
          created
        )
      }
    }

  def displays(using ReadTx): Either[Problems, Vector[MediaExchange.Display]] =
    DisplayedRepo().everything.map(_.map(MediaExchange.Display.apply))

  def picture(asset: Asset, expected: Option[Revision[Asset]])(using
      WriteTx,
      Granted.SettingsWrite
  ): Either[Problems, Unit] =
    val repository = AssetRepo()
    for
      held <- repository.find(asset.uid)
      _ <- Either.cond(held.map(_.revision) == expected, (), NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
      _ <- Either.cond(
        MediaExchange.Picture.of(asset).nonEmpty && held.forall(MediaExchange.Picture.of(_).nonEmpty),
        (),
        NonEmptyVector.one(Bundle.Refused.InvalidPage)
      )
      _ <- expected.fold(repository.insert(asset))(revision => repository.rewrite(asset, revision))
      _ =
        sql"""UPDATE assets SET origin = ${asset.provenance.origin}, updated_at = ${asset.provenance.updated},
              creator = ${StoredCreator.column(asset.provenance.creator)}, created_at = ${asset.provenance.created}
              WHERE uid = ${asset.uid}""".update.written
    yield ()

  def display(value: MediaExchange.Display)(using WriteTx, Granted.SettingsWrite): Either[Problems, Unit] =
    DisplayedRepo().write(value.picture, value.created).map(_ => ())

  def links(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[MediaExchange.Link]] =
    AssetLinkRepo().carried(scope, after, size)

  def bytes(blob: Bundle.Blob, offset: MediaExchange.Offset, chunk: Bundle.Chunk)(using
      ReadTx
  ): Either[Problems, Option[Vector[Byte]]] =
    sql"""SELECT substring(bytes FROM ${MediaExchange.Offset.index(offset) + 1} FOR $chunk), octet_length(bytes)::bigint
      FROM assets WHERE (citekey IS NOT NULL OR provider IS NOT NULL) AND sha256 = ${blob.sha256}
      ORDER BY uid LIMIT 1"""
      .query[(Binary, Bundle.Bytes)]
      .rows
      .flatMap(_.headOption match
        case None                                  => Right(None)
        case Some((_, size)) if size != blob.bytes => Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
        case Some((bytes, _))                      => Right(Some(Bytes.vector(Bytes.lift.carried(bytes)))))
